package main

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	whatsmeow "github.com/polymorfa/hypermeow"
	"github.com/polymorfa/hypermeow/proto/waCompanionReg"
	"github.com/polymorfa/hypermeow/proto/waE2E"
	"github.com/polymorfa/hypermeow/proto/waSyncAction"
	wastore "github.com/polymorfa/hypermeow/store"
	"github.com/polymorfa/hypermeow/store/sqlstore"
	"github.com/polymorfa/hypermeow/types"
	waevents "github.com/polymorfa/hypermeow/types/events"
	waLog "github.com/polymorfa/hypermeow/util/log"
	"github.com/purpshell/meowcaller"
	"github.com/rs/zerolog"
	"google.golang.org/protobuf/proto"
)

type engine struct {
	ctx context.Context
	db  *store
	log zerolog.Logger
	out *events

	container *sqlstore.Container
	mu        sync.Mutex // guards wa while a logged-out device is replaced
	wa        *whatsmeow.Client
	calls     *callManager
	pairReady atomic.Bool
	active    atomic.Bool

	groupMu sync.Mutex
	groups  map[types.JID]*groupEntry
	listed  time.Time
	avatarM sync.Mutex
	live    *live
	sync    syncState
}

func (e *engine) open(path string) (err error) {
	wastore.DeviceProps.Os = proto.String("Linux")
	wastore.DeviceProps.PlatformType = waCompanionReg.DeviceProps_CHROME.Enum()
	e.container, err = sqlstore.New(e.ctx, "sqlite", "file:"+path+"?_pragma=foreign_keys(1)&_pragma=busy_timeout(10000)&_pragma=synchronous(NORMAL)&_pragma=cache_size(-1024)",
		waLog.Zerolog(e.log).Sub("db"))
	if err != nil {
		return fmt.Errorf("open session: %w", err)
	}
	e.groups = map[types.JID]*groupEntry{}
	return e.newClient()
}

func (e *engine) newClient() error {
	device, err := e.container.GetFirstDevice(e.ctx)
	if err != nil {
		return fmt.Errorf("load session: %w", err)
	}
	wa := whatsmeow.NewClient(device, waLog.Zerolog(e.log).Sub("wa"))
	wa.SetMediaHTTPClient(mediaClient(mediaStall))
	wa.InitialAutoReconnect = true
	wa.AutomaticMessageRerequestFromPhone = true
	// The call library must see the connection before it opens: its handlers take part in the first exchange.
	calls := newCallManager(e, wa, meowcaller.NewClient(wa, meowcaller.WithLogger(e.log.Level(zerolog.InfoLevel))))
	wa.AddEventHandler(e.event)
	e.mu.Lock()
	e.wa, e.calls = wa, calls
	e.mu.Unlock()
	return nil
}

func (e *engine) client() *whatsmeow.Client {
	e.mu.Lock()
	defer e.mu.Unlock()
	return e.wa
}

func (e *engine) callManager() *callManager {
	e.mu.Lock()
	defer e.mu.Unlock()
	return e.calls
}

func (e *engine) paired() bool { return e.client().Store.ID != nil }

func (e *engine) close() {
	e.callManager().hangUpAll()
	e.client().Disconnect()
	_ = e.container.Close()
}

// connect opens the connection, and for a device that is not linked yet keeps it open for a pairing code.
func (e *engine) connect() {
	for wait := 5 * time.Second; e.ctx.Err() == nil; wait = min(wait*2, 5*time.Minute) {
		wa := e.client()
		if wa.Store.ID != nil {
			if err := wa.ConnectContext(e.ctx); err == nil || errors.Is(err, whatsmeow.ErrAlreadyConnected) {
				return // From here on the library reconnects by itself.
			}
		} else if e.offerPairing(wa) {
			return
		}
		select {
		case <-e.ctx.Done():
		case <-time.After(wait):
		}
	}
}

// offerPairing returns true once the device is linked; the codes for scanning run out after a few minutes.
func (e *engine) offerPairing(wa *whatsmeow.Client) bool {
	defer e.pairReady.Store(false)
	qr, err := wa.GetQRChannel(e.ctx)
	if err != nil {
		return wa.Store.ID != nil
	}
	if err = wa.ConnectContext(e.ctx); err != nil {
		wa.Disconnect()
		return false
	}
	for ev := range qr {
		if ev.Event == "code" {
			e.pairReady.Store(true) // The first scan code means the server is ready for a pairing code as well.
		} else if ev.Event == "success" {
			return true
		}
	}
	wa.Disconnect()
	return wa.Store.ID != nil
}

func (e *engine) pair(ctx context.Context, phone string) (string, error) {
	if e.paired() {
		return "", errors.New("already linked")
	}
	for i := 0; !e.pairReady.Load(); i++ {
		if i > 100 {
			return "", errors.New("no connection to WhatsApp yet")
		}
		select {
		case <-ctx.Done():
			return "", ctx.Err()
		case <-time.After(200 * time.Millisecond):
		}
	}
	return e.client().PairPhone(ctx, phone, true, whatsmeow.PairClientChrome, "Chrome (Linux)")
}

// ---- people ---------------------------------------------------------------------------------------------------

// person is a chat partner by phone number when it is known: WhatsApp increasingly names people by an id ("lid").
func (e *engine) person(jid types.JID, alt ...types.JID) types.JID {
	jid = jid.ToNonAD()
	if jid.Server != types.HiddenUserServer {
		return jid
	}
	for _, a := range alt {
		if a.Server == types.DefaultUserServer {
			return a.ToNonAD()
		}
	}
	if !e.paired() {
		return jid
	}
	if pn, err := e.client().Store.LIDs.GetPNForLID(e.ctx, jid); err == nil && !pn.IsEmpty() {
		return pn.ToNonAD()
	}
	return jid
}

func (e *engine) name(jid types.JID) string {
	if jid.Server == types.GroupServer {
		e.groupMu.Lock()
		defer e.groupMu.Unlock()
		if g := e.groups[jid]; g != nil {
			return g.name
		}
		return ""
	}
	s := e.client().Store
	if s.Contacts == nil {
		return ""
	}
	name, push := "", ""
	look := func(j types.JID) {
		if c, err := s.Contacts.GetContact(e.ctx, j); err == nil && c.Found {
			name = first(name, c.FullName, c.FirstName)
			push = first(push, c.PushName, c.BusinessName)
		}
	}
	look(jid)
	if name == "" {
		var other types.JID
		if jid.Server == types.HiddenUserServer {
			other, _ = s.LIDs.GetPNForLID(e.ctx, jid)
		} else if jid.Server == types.DefaultUserServer {
			other, _ = s.LIDs.GetLIDForPN(e.ctx, jid)
		}
		if !other.IsEmpty() {
			look(other.ToNonAD())
		}
	}
	return first(name, push)
}

func first(s ...string) string {
	for _, x := range s {
		if x != "" {
			return x
		}
	}
	return ""
}

// ---- events ---------------------------------------------------------------------------------------------------

func (e *engine) event(raw any) {
	switch ev := raw.(type) {
	case *waevents.Message:
		e.incoming(ev)
	case *waevents.HistorySync:
		e.history(ev)
	case *waevents.Receipt:
		e.receipt(ev)
	case *waevents.Presence:
		e.seen(ev)
	case *waevents.ChatPresence:
		e.typing(ev)
	case *waevents.Connected:
		go e.connected()
	case *waevents.LoggedOut:
		e.log.Warn().Msg("logged out by the main phone")
		go e.startOver()
	case *waevents.ClientOutdated:
		e.log.Error().Msg("WhatsApp no longer accepts this engine: it needs an update")
	case *waevents.JoinedGroup:
		e.forgetGroup(ev.JID)
	case *waevents.GroupInfo:
		e.forgetGroup(ev.JID)
	case *waevents.Picture:
		_, _ = e.db.Exec(`DELETE FROM avatars WHERE jid IN (?,?)`, ev.JID.ToNonAD().String(), e.person(ev.JID).String())
	case *waevents.DeleteChat:
		if err := e.db.deleteChat(e.person(ev.JID).String()); err != nil {
			e.log.Warn().Err(err).Msg("chat not deleted")
		}
	case *waevents.AppState:
		if a := ev.SyncActionValue.GetCallLogAction(); a != nil {
			e.logCalls([]*waSyncAction.CallLogRecord{a.GetCallLogRecord()})
		}
	}
	e.callManager().event(raw)
}

func (e *engine) connected() {
	go e.report()
	wa := e.client()
	if wa.Store.PushName == "" {
		return // Comes with the first sync; without it the server refuses a presence.
	}
	e.presence(e.active.Load())
	if _, err := e.groupList(e.ctx, true); err != nil {
		e.log.Warn().Err(err).Msg("groups not read")
	}
}

func (e *engine) presence(active bool) {
	e.live.subM.Lock()
	defer e.live.subM.Unlock()
	p := types.PresenceUnavailable
	if active {
		p = types.PresenceAvailable
	}
	ctx, cancel := context.WithTimeout(e.ctx, 10*time.Second)
	defer cancel()
	if err := e.client().SendPresence(ctx, p); err != nil {
		e.log.Info().Err(err).Msg("presence not sent")
		return
	}
	e.watch()
}

// startOver replaces a device the main phone removed with a new one that can be linked.
func (e *engine) startOver() {
	old := e.client()
	old.Disconnect()
	if old.Store.ID != nil {
		if err := old.Store.Delete(e.ctx); err != nil {
			e.log.Warn().Err(err).Msg("old session not deleted")
		}
	}
	if err := e.newClient(); err != nil {
		e.log.Error().Err(err).Msg("no new session")
		return
	}
	e.connect()
}

// stored turns a received or synced message into its stored form; ok is false for what no chat shows.
func (e *engine) stored(ev *waevents.Message) (m message, ok bool) {
	info := &ev.Info
	switch info.Chat.Server {
	case types.GroupServer, types.DefaultUserServer, types.HiddenUserServer:
	default:
		return m, false // Statuses, channels and broadcast lists.
	}
	text := textOf(ev.Message)
	if text == "" {
		return m, false
	}
	chat := info.Chat.ToNonAD()
	sender := ""
	if info.Chat.Server != types.GroupServer {
		alt := info.SenderAlt
		if info.IsFromMe {
			alt = info.RecipientAlt
		}
		chat = e.person(info.Chat, alt)
	}
	if !info.IsFromMe {
		sender = chat.String()
		if info.Chat.Server == types.GroupServer {
			sender = info.Sender.ToNonAD().String()
		}
	}
	payload, err := proto.Marshal(ev.Message)
	if err != nil {
		return m, false
	}
	m = message{Chat: chat.String(), ID: info.ID, Sender: sender, Text: text, Mine: info.IsFromMe,
		Time: info.Timestamp.Unix(), PushName: info.PushName, payload: payload}
	m.describe()
	return m, true
}

func (e *engine) incoming(ev *waevents.Message) {
	if p := ev.Message.GetProtocolMessage(); p != nil {
		e.change(ev, p)
		return
	}
	if ev.IsEdit {
		return // Arrives as a protocol message too.
	}
	m, ok := e.stored(ev)
	if !ok {
		return
	}
	if parent, ok := copyOf(ev.Message); ok && (parent == "" || e.db.has(m.Chat, parent)) {
		e.log.Info().Msg("HD copy of a photo or video left out")
		return
	}
	chat, _ := types.ParseJID(m.Chat)
	m.Name = e.name(chat)
	if m.Mine {
		m.Delivery = 1
	}
	fresh, err := e.db.save([]message{m})
	if err != nil {
		e.log.Error().Err(err).Msg("message not stored")
		return
	}
	if fresh[0] {
		e.received(ev, m) // Before the announcement: the user may read it at once.
		e.announce(m)
	}
}

func (e *engine) announce(m message) {
	b, _ := json.Marshal(m)
	e.out.line("NEW_MESSAGE " + string(b))
}

// change applies an edit or a deletion to the stored message.
func (e *engine) change(ev *waevents.Message, p *waE2E.ProtocolMessage) {
	info := &ev.Info
	chat := info.Chat.ToNonAD()
	if chat.Server != types.GroupServer {
		alt := info.SenderAlt
		if info.IsFromMe {
			alt = info.RecipientAlt
		}
		chat = e.person(chat, alt)
	}
	id := p.GetKey().GetID()
	var err error
	// Only the author changes a message, except that a group's admins may delete others'.
	author := `mine=1`
	args := []any{chat.String(), id}
	if !info.IsFromMe {
		author = `mine=0`
		if chat.Server == types.GroupServer {
			author += ` AND sender IN (?,?)`
			args = append(args, info.Sender.ToNonAD().String(), info.SenderAlt.ToNonAD().String())
		}
	}
	switch p.GetType() {
	case waE2E.ProtocolMessage_REVOKE:
		if chat.Server == types.GroupServer {
			author, args = `1=1`, args[:2]
		}
		_, err = e.db.Exec(`UPDATE messages SET text='[Deleted]' WHERE chat=? AND id=? AND `+author, args...)
		if err == nil {
			_, err = e.db.Exec(`UPDATE message_details SET payload=NULL WHERE chat=? AND id=? AND EXISTS
				(SELECT 1 FROM messages m WHERE m.chat=message_details.chat AND m.id=message_details.id AND m.text='[Deleted]')`,
				chat.String(), id)
		}
	case waE2E.ProtocolMessage_MESSAGE_EDIT:
		text := textOf(p.GetEditedMessage())
		if text == "" {
			return
		}
		r, x := e.db.Exec(`UPDATE messages SET text=? WHERE chat=? AND id=? AND `+author, append([]any{text}, args...)...)
		if err = x; err == nil {
			if n, _ := r.RowsAffected(); n > 0 {
				_, err = e.db.Exec(`UPDATE message_details SET edited=1,edited_at=? WHERE chat=? AND id=?`,
					info.Timestamp.Unix(), chat.String(), id)
			}
		}
	}
	if err != nil {
		e.log.Warn().Err(err).Msg("message not changed")
	}
}

// history stores what the main phone sends after linking, in pieces so that little of it is in memory twice.
func (e *engine) history(ev *waevents.HistorySync) {
	wa := e.client()
	added := 0
	defer func() { e.synced(ev.Data.GetSyncType(), added) }()
	for _, c := range ev.Data.GetConversations() {
		jid, err := types.ParseJID(c.GetID())
		if err != nil {
			continue
		}
		var list []message
		flush := func() {
			fresh, err := e.db.save(list)
			if err != nil {
				e.log.Error().Err(err).Msg("history not stored")
			}
			for _, new := range fresh {
				if new {
					added++
				}
			}
			list = list[:0]
		}
		for _, h := range c.GetMessages() {
			parsed, err := wa.ParseWebMessage(jid, h.GetMessage())
			if err != nil {
				continue
			}
			if _, copied := copyOf(parsed.Message); copied {
				continue
			}
			m, ok := e.stored(parsed)
			if !ok {
				continue
			}
			m.Name = first(c.GetName(), c.GetDisplayName())
			if m.Mine {
				m.Delivery = min(3, max(1, int(h.GetMessage().GetStatus())-1)) // 2 server, 3 delivered, 4 read, 5 played.
			}
			if list = append(list, m); len(list) == 200 {
				flush()
			}
		}
		flush()
	}
	e.logCalls(ev.Data.GetCallLogRecords())
}

// logCalls adds calls from the main phone's own log.
func (e *engine) logCalls(records []*waSyncAction.CallLogRecord) {
	for _, r := range records {
		c, ok := e.callOf(r)
		if !ok {
			continue
		}
		if err := e.db.logCall(c); err != nil {
			e.log.Warn().Err(err).Msg("call not logged")
		}
	}
}

func (e *engine) callOf(r *waSyncAction.CallLogRecord) (c callRow, ok bool) {
	if r.GetCallID() == "" || r.GetGroupJID() != "" || len(r.GetParticipants()) > 2 {
		return c, false
	}
	wa := e.client()
	own := func(j types.JID) bool {
		return wa.Store.ID != nil && (j.User == wa.Store.ID.User || j.User == wa.Store.GetLID().User)
	}
	var peer types.JID
	ids := []string{r.GetCallCreatorJID()}
	for _, p := range r.GetParticipants() {
		ids = append(ids, p.GetUserJID())
	}
	for _, s := range ids {
		if j, err := types.ParseJID(s); err == nil && j.User != "" && !own(j) {
			peer = e.person(j)
			break
		}
	}
	if peer.IsEmpty() {
		return c, false
	}
	at := r.GetStartTime()
	if at > 1e11 { // Milliseconds on some phones.
		at /= 1000
	}
	if at <= 0 {
		return c, false
	}
	c = callRow{ID: strings.ToUpper(r.GetCallID()), JID: peer.String(), Name: e.name(peer), Video: r.GetIsVideo(), Time: at,
		State: "ended", Direction: "outgoing", Reason: "elsewhere"}
	if r.GetIsIncoming() {
		c.Direction = "incoming"
	}
	if r.GetCallResult() == waSyncAction.CallLogRecord_CONNECTED && r.GetDuration() > 0 {
		c.Connected, c.Ended = at, at+r.GetDuration()
	}
	return c, true
}
