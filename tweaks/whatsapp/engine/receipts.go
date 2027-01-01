package main

import (
	"context"
	"net/http"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/polymorfa/hypermeow/types"
	waevents "github.com/polymorfa/hypermeow/types/events"
)

// Who got and read the user's messages, what the user read, and who is online.
//
// local names the old app's own id of a message, stored before the message leaves so that no receipt can overtake it.
// unread holds received messages with the address they really came from: a read receipt must go back to exactly that.
// want and done are 0 nothing, 1 read, 2 played; a receipt that cannot be sent now goes out after reconnecting.
const receiptSchema = `
CREATE TABLE IF NOT EXISTS receipts(seq INTEGER PRIMARY KEY AUTOINCREMENT,chat TEXT NOT NULL,id TEXT NOT NULL,who TEXT NOT NULL,state INTEGER NOT NULL,ts INTEGER NOT NULL,UNIQUE(chat,id,who,state));
CREATE TABLE IF NOT EXISTS local(chat TEXT NOT NULL,id TEXT NOT NULL,local TEXT NOT NULL,ts INTEGER NOT NULL,PRIMARY KEY(chat,id));
CREATE TABLE IF NOT EXISTS unread(chat TEXT NOT NULL,id TEXT NOT NULL,origin TEXT NOT NULL,sender TEXT NOT NULL,ts INTEGER NOT NULL,want INTEGER NOT NULL DEFAULT 0,done INTEGER NOT NULL DEFAULT 0,PRIMARY KEY(chat,id));
`

const (
	stateDelivered = 2
	stateRead      = 3
	statePlayed    = 4

	keepReceipts = 60 * 24 * time.Hour
	maxUpdates   = 500
)

func (s *store) openReceipts(now time.Time) error {
	if _, err := s.Exec(receiptSchema); err != nil {
		return err
	}
	for _, table := range []string{"receipts", "local", "unread"} {
		if _, err := s.Exec(`DELETE FROM `+table+` WHERE ts<?`, now.Add(-keepReceipts).Unix()); err != nil {
			return err
		}
	}
	return nil
}

// receipt is one person's receipt for one of the user's messages.
type receipt struct {
	seq   int64
	Chat  string `json:"chat"`
	ID    string `json:"id"`
	Local string `json:"local,omitempty"`
	Who   string `json:"who"`
	State int    `json:"state"`
	Time  int64  `json:"ts"`
}

func (s *store) addReceipts(chat string, ids []string, who string, state int, ts int64) error {
	tx, err := s.Begin()
	if err != nil {
		return err
	}
	defer tx.Rollback()
	for _, id := range ids {
		if _, err = tx.Exec(`INSERT OR IGNORE INTO receipts(chat,id,who,state,ts) VALUES(?,?,?,?,?)`, chat, id, who, state, ts); err != nil {
			return err
		}
		if err = setDelivery(tx, chat, id, min(state, stateRead)); err != nil {
			return err
		}
	}
	return tx.Commit()
}

// receiptsAfter returns the receipts newer than after and the number to ask with next time. A number from another
// (deleted) database starts again.
func (s *store) receiptsAfter(after int64) ([]receipt, int64, error) {
	var newest int64
	if err := s.QueryRow(`SELECT COALESCE(MAX(seq),0) FROM receipts`).Scan(&newest); err != nil {
		return nil, 0, err
	}
	if after > newest {
		return []receipt{}, newest, nil
	}
	rows, err := s.Query(`SELECT r.seq,r.chat,r.id,COALESCE(l.local,''),r.who,r.state,r.ts FROM receipts r
		LEFT JOIN local l ON l.chat=r.chat AND l.id=r.id WHERE r.seq>? ORDER BY r.seq LIMIT ?`, after, maxUpdates)
	if err != nil {
		return nil, 0, err
	}
	defer rows.Close()
	list := []receipt{}
	for rows.Next() {
		var r receipt
		if err = rows.Scan(&r.seq, &r.Chat, &r.ID, &r.Local, &r.Who, &r.State, &r.Time); err != nil {
			return nil, 0, err
		}
		after = r.seq
		list = append(list, r)
	}
	return list, after, rows.Err()
}

// markRead notes that the user read messages; only ones that came in live and were not reported yet count.
func (s *store) markRead(chat string, ids []string, want int) error {
	for _, id := range ids {
		if _, err := s.Exec(`UPDATE unread SET want=MAX(want,?) WHERE chat=? AND id=?`, want, chat, id); err != nil {
			return err
		}
	}
	return nil
}

// readBatch is one receipt to send: the messages of one sender.
type readBatch struct {
	chat, origin, sender string
	want                 int
	ids                  []string
}

func (s *store) toReport() ([]*readBatch, error) {
	rows, err := s.Query(`SELECT chat,id,origin,sender,want FROM unread WHERE want>done ORDER BY ts`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var list []*readBatch
	for rows.Next() {
		var b readBatch
		var id string
		if err = rows.Scan(&b.chat, &id, &b.origin, &b.sender, &b.want); err != nil {
			return nil, err
		}
		var to *readBatch
		for _, x := range list {
			if x.chat == b.chat && x.origin == b.origin && x.sender == b.sender && x.want == b.want && len(x.ids) < 100 {
				to = x
			}
		}
		if to == nil {
			to = &b
			list = append(list, to)
		}
		to.ids = append(to.ids, id)
	}
	return list, rows.Err()
}

func (s *store) reported(b *readBatch) error {
	for _, id := range b.ids {
		if _, err := s.Exec(`UPDATE unread SET done=MAX(done,?) WHERE chat=? AND id=?`, b.want, b.chat, id); err != nil {
			return err
		}
	}
	return nil
}

// ---- live state -----------------------------------------------------------------------------------------------

type online struct {
	JID    string `json:"jid"`
	Online bool   `json:"online"`
	Last   int64  `json:"last"` // 0: hidden by that person.
	seq    int64
}

// live tells waiting requests about new receipts and keeps who is online.
type live struct {
	mu      sync.Mutex
	changed chan struct{}
	people  map[string]online
	typists map[string]typing
	seq     int64

	subM    sync.Mutex // One at a time: WhatsApp answers a subscription only after our own presence.
	watched types.JID

	reportM sync.Mutex
}

func newLive() *live {
	// Starting at the time keeps the numbers growing over a restart.
	return &live{changed: make(chan struct{}), people: map[string]online{}, typists: map[string]typing{}, seq: time.Now().UnixMilli()}
}

func (l *live) wake() {
	l.mu.Lock()
	defer l.mu.Unlock()
	l.wakeLocked()
}

func (l *live) wakeLocked() {
	close(l.changed)
	l.changed = make(chan struct{})
}

func (l *live) set(o online) {
	l.mu.Lock()
	defer l.mu.Unlock()
	l.seq++
	o.seq = l.seq
	l.people[o.JID] = o
	l.wakeLocked()
}

// typing says that somebody writes (or records) in a chat, or stopped.
type typing struct {
	Chat   string `json:"chat"`
	Who    string `json:"who"`
	Active bool   `json:"active"`
	Audio  bool   `json:"audio"`
	seq    int64
	at     time.Time
}

// typingEnds is how long somebody counts as typing without a sign of it: whoever loses the connection never says
// that they stopped.
var typingEnds = 25 * time.Second

func (l *live) setTyping(t typing) {
	l.mu.Lock()
	defer l.mu.Unlock()
	key := t.Chat + "|" + t.Who
	l.seq++
	t.seq, t.at = l.seq, time.Now()
	l.typists[key] = t
	l.wakeLocked()
	if !t.Active {
		return
	}
	time.AfterFunc(typingEnds, func() {
		l.mu.Lock()
		still := l.typists[key].seq == t.seq
		l.mu.Unlock()
		if still {
			t.Active = false
			l.setTyping(t)
		}
	})
}

// typingAfter leaves out what is too old to matter: a new session of the old app asks from the start.
func (l *live) typingAfter(seq int64) []typing {
	l.mu.Lock()
	defer l.mu.Unlock()
	list := []typing{}
	for _, t := range l.typists {
		if t.seq > seq && time.Since(t.at) < typingEnds {
			list = append(list, t)
		}
	}
	return list
}

func (l *live) after(seq int64) ([]online, int64, <-chan struct{}) {
	l.mu.Lock()
	defer l.mu.Unlock()
	list := []online{}
	for _, o := range l.people {
		if o.seq > seq {
			list = append(list, o)
		}
	}
	return list, l.seq, l.changed
}

// ---- WhatsApp's side ------------------------------------------------------------------------------------------

func (e *engine) receipt(ev *waevents.Receipt) {
	chat := ev.Chat.ToNonAD()
	switch chat.Server {
	case types.GroupServer:
	case types.DefaultUserServer, types.HiddenUserServer:
		chat = e.person(chat, ev.SenderAlt)
	default:
		return
	}
	if ev.IsFromMe {
		if ev.Type == types.ReceiptTypeRead || ev.Type == types.ReceiptTypeReadSelf {
			// Read on another device of the user, which told the sender already.
			for _, id := range ev.MessageIDs {
				_, _ = e.db.Exec(`UPDATE unread SET done=MAX(done,1) WHERE id=?`, id)
			}
		}
		return
	}
	state := 0
	switch ev.Type {
	case types.ReceiptTypeDelivered:
		state = stateDelivered
	case types.ReceiptTypeRead:
		state = stateRead
	case types.ReceiptTypePlayed:
		state = statePlayed
	default:
		return
	}
	who := chat
	if chat.Server == types.GroupServer {
		who = e.person(ev.Sender, ev.SenderAlt)
	}
	if err := e.db.addReceipts(chat.String(), ev.MessageIDs, who.String(), state, ev.Timestamp.Unix()); err != nil {
		e.log.Warn().Err(err).Msg("receipt not stored")
		return
	}
	e.live.wake()
}

// received remembers where a message came from, for the read receipt.
func (e *engine) received(ev *waevents.Message, m message) {
	if m.Mine {
		return
	}
	if _, err := e.db.Exec(`INSERT OR IGNORE INTO unread(chat,id,origin,sender,ts) VALUES(?,?,?,?,?)`, m.Chat, m.ID,
		ev.Info.Chat.ToNonAD().String(), ev.Info.Sender.ToNonAD().String(), m.Time); err != nil {
		e.log.Warn().Err(err).Msg("sender not stored")
	}
}

// report sends the read receipts that are due. MarkRead itself keeps to the user's privacy setting.
func (e *engine) report() {
	e.live.reportM.Lock()
	defer e.live.reportM.Unlock()
	list, err := e.db.toReport()
	if err != nil {
		e.log.Warn().Err(err).Msg("read messages not listed")
		return
	}
	for _, b := range list {
		wa := e.client()
		if !wa.IsConnected() || !wa.IsLoggedIn() {
			return // connected() comes back here.
		}
		chat, err := types.ParseJID(b.origin)
		if err != nil {
			_ = e.db.reported(b)
			continue
		}
		sender, _ := types.ParseJID(b.sender)
		kind := types.ReceiptTypeRead
		if b.want == 2 {
			kind = types.ReceiptTypePlayed
		}
		ctx, cancel := context.WithTimeout(e.ctx, 15*time.Second)
		err = wa.MarkRead(ctx, b.ids, time.Now(), chat, sender, kind)
		cancel()
		if err != nil {
			e.log.Info().Err(err).Msg("read receipt not sent")
			return
		}
		if err = e.db.reported(b); err != nil {
			e.log.Warn().Err(err).Msg("read receipt not noted")
		}
	}
}

func (e *engine) seen(ev *waevents.Presence) {
	o := online{JID: e.person(ev.From).String(), Online: !ev.Unavailable}
	if !ev.LastSeen.IsZero() {
		o.Last = ev.LastSeen.Unix()
	}
	e.log.Info().Bool("online", o.Online).Bool("last", o.Last > 0).Msg("presence")
	e.live.set(o)
}

func (e *engine) typing(ev *waevents.ChatPresence) {
	if ev.IsFromMe {
		return
	}
	chat, who := ev.Chat.ToNonAD(), e.person(ev.Sender, ev.SenderAlt)
	if chat.Server != types.GroupServer {
		chat = who
	}
	e.live.setTyping(typing{Chat: chat.String(), Who: who.String(), Active: ev.State == types.ChatPresenceComposing,
		Audio: ev.Media == types.ChatPresenceMediaAudio})
}

// address is where WhatsApp expects what is not a message: a subscription to a phone number gets no answer.
func (e *engine) address(jid types.JID) types.JID {
	if jid.Server == types.DefaultUserServer {
		if lid, err := e.client().Store.LIDs.GetLIDForPN(e.ctx, jid); err == nil && !lid.IsEmpty() {
			return lid.ToNonAD()
		}
	}
	return jid
}

// watch asks for the presence of the person whose chat is open. The caller holds subM.
func (e *engine) watch() {
	if e.live.watched.IsEmpty() || !e.active.Load() {
		return // Asked again once the user is back.
	}
	ctx, cancel := context.WithTimeout(e.ctx, 10*time.Second)
	defer cancel()
	if err := e.client().SubscribePresence(ctx, e.address(e.live.watched)); err != nil {
		e.log.Info().Err(err).Msg("presence not asked for")
	}
}

// ---- API ------------------------------------------------------------------------------------------------------

// getUpdates answers as soon as there is something newer than after (receipts) or presence (who is online), or
// empty after wait seconds.
func (e *engine) getUpdates(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query()
	after, _ := strconv.ParseInt(q.Get("after"), 10, 64)
	presence, _ := strconv.ParseInt(q.Get("presence"), 10, 64)
	wait, _ := strconv.Atoi(q.Get("wait"))
	timeout := time.NewTimer(time.Duration(min(max(wait, 0), 60)) * time.Second)
	defer timeout.Stop()
	for last := false; ; {
		people, seen, changed := e.live.after(presence) // Before the receipts: one stored in between wakes us.
		writing := e.live.typingAfter(presence)
		receipts, next, err := e.db.receiptsAfter(after)
		if err != nil {
			e.fail(w, http.StatusInternalServerError, "receipts not read", err)
			return
		}
		if last || len(people) > 0 || len(writing) > 0 || len(receipts) > 0 {
			reply(w, map[string]any{"receipts": receipts, "after": next, "people": people, "typing": writing, "presence": seen})
			return
		}
		select {
		case <-changed:
		case <-timeout.C:
			last = true
		case <-r.Context().Done():
			return
		}
	}
}

func (e *engine) postRead(w http.ResponseWriter, r *http.Request) {
	var q struct {
		Chat   string
		IDs    []string
		Played bool
	}
	if !body(w, r, &q) {
		return
	}
	want := 1
	if q.Played {
		want = 2
	}
	if err := e.db.markRead(q.Chat, q.IDs, want); err != nil {
		e.fail(w, http.StatusInternalServerError, "read messages not noted", err)
		return
	}
	go e.report()
	reply(w, map[string]bool{"ok": true})
}

func (e *engine) postTyping(w http.ResponseWriter, r *http.Request) {
	var q struct {
		JID           string
		Active, Audio bool
	}
	if !body(w, r, &q) {
		return
	}
	jid, err := types.ParseJID(q.JID)
	if err != nil || jid.Server != types.DefaultUserServer && jid.Server != types.HiddenUserServer && jid.Server != types.GroupServer {
		http.Error(w, "no such chat", http.StatusBadRequest)
		return
	}
	state, media := types.ChatPresencePaused, types.ChatPresenceMediaText
	if q.Active {
		state = types.ChatPresenceComposing
		if q.Audio {
			media = types.ChatPresenceMediaAudio
		}
	}
	ctx, cancel := context.WithTimeout(e.ctx, 5*time.Second)
	defer cancel()
	if err = e.client().SendChatPresence(ctx, e.address(jid), state, media); err != nil {
		e.fail(w, http.StatusBadGateway, "typing not sent", err)
		return
	}
	reply(w, map[string]bool{"ok": true})
}

func (e *engine) postWatch(w http.ResponseWriter, r *http.Request) {
	var q struct{ JID string }
	if !body(w, r, &q) {
		return
	}
	jid, err := types.ParseJID(strings.TrimSpace(q.JID))
	if err != nil || jid.Server != types.DefaultUserServer && jid.Server != types.HiddenUserServer && jid.Server != types.GroupServer {
		http.Error(w, "no such person", http.StatusBadRequest)
		return
	}
	go func() {
		e.live.subM.Lock()
		defer e.live.subM.Unlock()
		e.live.watched = jid
		e.watch()
	}()
	reply(w, map[string]bool{"ok": true})
}
