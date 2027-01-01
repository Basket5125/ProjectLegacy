package main

import (
	"context"
	"crypto/subtle"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"regexp"
	"sort"
	"strconv"
	"time"

	whatsmeow "github.com/polymorfa/hypermeow"
	"github.com/polymorfa/hypermeow/proto/waE2E"
	"github.com/polymorfa/hypermeow/types"
	"google.golang.org/protobuf/proto"
)

func (e *engine) handler(token string) http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /status", e.getStatus)
	mux.HandleFunc("POST /pair", e.postPair)
	mux.HandleFunc("POST /activity", e.postActivity)
	mux.HandleFunc("POST /sync", e.linked(e.postSync))
	mux.HandleFunc("GET /sync", e.getSync)
	mux.HandleFunc("GET /chats", e.getChats)
	mux.HandleFunc("GET /contacts", e.getContacts)
	mux.HandleFunc("GET /messages", e.getMessages)
	mux.HandleFunc("GET /groups", e.getGroups)
	mux.HandleFunc("GET /avatar", e.linked(e.getAvatar))
	mux.HandleFunc("GET /updates", e.getUpdates)
	mux.HandleFunc("POST /read", e.postRead)
	mux.HandleFunc("POST /watch", e.linked(e.postWatch))
	mux.HandleFunc("POST /typing", e.linked(e.postTyping))
	mux.HandleFunc("POST /send", e.linked(e.postSend))
	mux.HandleFunc("POST /send-media", e.linked(e.postMedia))
	mux.HandleFunc("GET /photo", e.serveFile([]string{"photo", "sticker"}, false))
	mux.HandleFunc("GET /video", e.serveFile([]string{"video"}, false))
	mux.HandleFunc("GET /audio", e.serveFile([]string{"audio"}, false))
	mux.HandleFunc("GET /file", e.serveFile([]string{"file"}, false))
	mux.HandleFunc("GET /thumb", e.serveFile([]string{"photo", "video", "sticker", "file"}, true))
	mux.HandleFunc("GET /calls", e.getCalls)
	mux.HandleFunc("POST /start-call", e.linked(e.postCall))
	mux.HandleFunc("GET /call-status", e.getCall)
	mux.HandleFunc("POST /call-action", e.postCallAction)
	mux.HandleFunc("GET /call-media", func(w http.ResponseWriter, r *http.Request) { e.callManager().serveMedia(w, r) })
	want := []byte("Bearer " + token)
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if subtle.ConstantTimeCompare([]byte(r.Header.Get("Authorization")), want) != 1 {
			http.Error(w, "not allowed", http.StatusUnauthorized)
			return
		}
		mux.ServeHTTP(w, r)
	})
}

// linked refuses at once what cannot work before the device is linked.
func (e *engine) linked(h http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !e.paired() {
			http.Error(w, "not linked", http.StatusServiceUnavailable)
			return
		}
		h(w, r)
	}
}

func reply(w http.ResponseWriter, v any) {
	w.Header().Set("Content-Type", "application/json")
	_ = json.NewEncoder(w).Encode(v)
}

// fail tells the tweak what went wrong; the details stay in the engine's log.
func (e *engine) fail(w http.ResponseWriter, code int, what string, err error) {
	e.log.Warn().Err(err).Msg(what)
	http.Error(w, what, code)
}

func body(w http.ResponseWriter, r *http.Request, v any) bool {
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<20)).Decode(v); err != nil {
		http.Error(w, "bad request", http.StatusBadRequest)
		return false
	}
	return true
}

func (e *engine) getStatus(w http.ResponseWriter, _ *http.Request) {
	wa := e.client()
	reply(w, map[string]any{"paired": wa.Store.ID != nil, "pairReady": e.pairReady.Load(),
		"connected": wa.IsConnected() && wa.IsLoggedIn(), "engine": "ple"})
}

var notDigit = regexp.MustCompile(`\D`)

func (e *engine) postPair(w http.ResponseWriter, r *http.Request) {
	var q struct{ Phone string }
	if !body(w, r, &q) {
		return
	}
	code, err := e.pair(r.Context(), notDigit.ReplaceAllString(q.Phone, ""))
	if err != nil {
		e.fail(w, http.StatusBadGateway, "no pairing code", err)
		return
	}
	reply(w, map[string]string{"code": code})
}

func (e *engine) postActivity(w http.ResponseWriter, r *http.Request) {
	var q struct{ Active bool }
	if !body(w, r, &q) {
		return
	}
	e.active.Store(q.Active)
	if e.paired() {
		go e.presence(q.Active)
	}
	reply(w, map[string]bool{"ok": true})
}

func (e *engine) getChats(w http.ResponseWriter, _ *http.Request) {
	type chat struct {
		JID  string `json:"jid"`
		Name string `json:"name"`
		Last string `json:"last"`
		Time int64  `json:"ts"`
	}
	rows, err := e.db.Query(`SELECT jid,name,last,ts FROM chats ORDER BY ts DESC`)
	if err != nil {
		e.fail(w, http.StatusInternalServerError, "chats not read", err)
		return
	}
	list := []chat{}
	for rows.Next() {
		var c chat
		if err = rows.Scan(&c.JID, &c.Name, &c.Last, &c.Time); err != nil {
			break
		}
		list = append(list, c)
	}
	rows.Close()
	if err = errors.Join(err, rows.Err()); err != nil {
		e.fail(w, http.StatusInternalServerError, "chats not read", err)
		return
	}
	for i := range list {
		if jid, err := types.ParseJID(list[i].JID); err == nil {
			list[i].Name = first(e.name(jid), list[i].Name)
		}
	}
	reply(w, list)
}

func (e *engine) getContacts(w http.ResponseWriter, r *http.Request) {
	if !e.paired() {
		reply(w, []struct{}{})
		return
	}
	all, err := e.client().Store.Contacts.GetAllContacts(r.Context())
	if err != nil {
		e.fail(w, http.StatusInternalServerError, "contacts not read", err)
		return
	}
	names := map[string]string{}
	for jid, c := range all {
		p := e.person(jid)
		if p.Server == types.DefaultUserServer {
			names[p.String()] = first(c.FullName, c.FirstName, names[p.String()], c.PushName, c.BusinessName)
		}
	}
	type contact struct {
		JID  string `json:"jid"`
		Name string `json:"name"`
	}
	list := make([]contact, 0, len(names))
	for jid, name := range names {
		list = append(list, contact{jid, name})
	}
	sort.Slice(list, func(i, j int) bool { return list[i].JID < list[j].JID })
	reply(w, list)
}

func (e *engine) getMessages(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query()
	limit, _ := strconv.Atoi(q.Get("limit"))
	if limit <= 0 {
		limit = 60
	}
	before, _ := strconv.ParseInt(q.Get("before"), 10, 64)
	list, err := e.db.messages(q.Get("chat"), min(limit, 500), before)
	if err != nil {
		e.fail(w, http.StatusInternalServerError, "messages not read", err)
		return
	}
	names := map[string]string{}
	for i := range list {
		m := &list[i]
		if m.Mine || m.Sender == "" {
			continue
		}
		n, known := names[m.Sender]
		if !known {
			if jid, err := types.ParseJID(m.Sender); err == nil {
				n = e.name(jid.ToNonAD())
			}
			names[m.Sender] = n
		}
		m.PushName = n
	}
	reply(w, list)
}

// ---- groups ---------------------------------------------------------------------------------------------------

type groupEntry struct {
	name    string
	created int64
	info    *types.GroupInfo // members; nil until asked for
}

type groupRow struct {
	JID     string `json:"jid"`
	Name    string `json:"name"`
	Created int64  `json:"created"`
}

func (e *engine) forgetGroup(jid types.JID) {
	e.groupMu.Lock()
	defer e.groupMu.Unlock()
	if g := e.groups[jid]; g != nil {
		g.info = nil
	}
	e.listed = time.Time{}
}

func (e *engine) groupList(ctx context.Context, fresh bool) ([]groupRow, error) {
	e.groupMu.Lock()
	old := fresh || time.Since(e.listed) > time.Hour
	e.groupMu.Unlock()
	if old && e.client().IsLoggedIn() {
		ctx, cancel := context.WithTimeout(ctx, 25*time.Second)
		defer cancel()
		all, err := e.client().GetJoinedGroups(ctx)
		if err != nil {
			return nil, err
		}
		e.groupMu.Lock()
		e.groups = make(map[types.JID]*groupEntry, len(all))
		for _, g := range all {
			e.groups[g.JID] = &groupEntry{name: g.Name, created: g.GroupCreated.Unix(), info: g}
		}
		e.listed = time.Now()
		e.groupMu.Unlock()
	}
	e.groupMu.Lock()
	defer e.groupMu.Unlock()
	list := make([]groupRow, 0, len(e.groups))
	for jid, g := range e.groups {
		list = append(list, groupRow{jid.String(), g.name, g.created})
	}
	sort.Slice(list, func(i, j int) bool { return list[i].JID < list[j].JID })
	return list, nil
}

func (e *engine) getGroups(w http.ResponseWriter, r *http.Request) {
	chat := r.URL.Query().Get("chat")
	if chat == "" {
		list, err := e.groupList(r.Context(), false)
		if err != nil {
			e.fail(w, http.StatusBadGateway, "groups not read", err)
			return
		}
		reply(w, list)
		return
	}
	jid, err := types.ParseJID(chat)
	if err != nil || jid.Server != types.GroupServer {
		http.Error(w, "not a group", http.StatusBadRequest)
		return
	}
	e.groupMu.Lock()
	g := e.groups[jid]
	var info *types.GroupInfo
	if g != nil {
		info = g.info
	}
	e.groupMu.Unlock()
	if info == nil || len(info.Participants) == 0 {
		if info, err = e.client().GetGroupInfo(r.Context(), jid); err != nil {
			e.fail(w, http.StatusBadGateway, "group not read", err)
			return
		}
		e.groupMu.Lock()
		e.groups[jid] = &groupEntry{name: info.Name, created: info.GroupCreated.Unix(), info: info}
		e.groupMu.Unlock()
	}
	type member struct {
		JID   string `json:"jid"`
		Phone string `json:"phone,omitempty"`
		Name  string `json:"name"`
		Self  bool   `json:"self"`
		Admin bool   `json:"admin"`
		Owner bool   `json:"owner"`
	}
	s := e.client().Store
	members := make([]member, 0, len(info.Participants))
	for _, p := range info.Participants {
		m := member{JID: p.JID.ToNonAD().String(), Name: e.name(p.JID.ToNonAD()), Admin: p.IsAdmin || p.IsSuperAdmin, Owner: p.IsSuperAdmin}
		if phone := e.person(p.JID, p.PhoneNumber); phone.Server == types.DefaultUserServer {
			m.Phone = phone.String()
		}
		if s.ID != nil {
			m.Self = p.JID.User == s.ID.User && p.JID.Server == types.DefaultUserServer ||
				p.JID.User == s.GetLID().User && p.JID.Server == types.HiddenUserServer
		}
		members = append(members, m)
	}
	reply(w, map[string]any{"jid": jid.String(), "name": info.Name, "topic": info.Topic, "created": info.GroupCreated.Unix(), "participants": members})
}

func (e *engine) getAvatar(w http.ResponseWriter, r *http.Request) {
	jid, err := types.ParseJID(r.URL.Query().Get("jid"))
	if err != nil {
		http.Error(w, "whose?", http.StatusBadRequest)
		return
	}
	ctx, cancel := context.WithTimeout(r.Context(), 25*time.Second)
	defer cancel()
	data, mime, err := e.avatar(ctx, jid.ToNonAD())
	if err != nil {
		e.fail(w, http.StatusBadGateway, "picture not read", err)
		return
	}
	if len(data) == 0 {
		http.Error(w, "no picture", http.StatusNotFound)
		return
	}
	w.Header().Set("Content-Type", mime)
	_, _ = w.Write(data)
}

// ---- sending --------------------------------------------------------------------------------------------------

// send hands a message to WhatsApp and stores it once the server has it. local is the old app's id for it, or "".
func (e *engine) send(ctx context.Context, chat, local string, m *waE2E.Message) (message, error) {
	to, err := types.ParseJID(chat)
	if err != nil || to.Server != types.GroupServer && to.Server != types.DefaultUserServer && to.Server != types.HiddenUserServer {
		return message{}, errors.New("no such chat")
	}
	to = e.person(to)
	wa := e.client()
	id := wa.GenerateMessageID()
	if local != "" {
		if _, err = e.db.Exec(`INSERT INTO local(chat,id,local,ts) VALUES(?,?,?,?)`, to.String(), id, local, time.Now().Unix()); err != nil {
			e.log.Warn().Err(err).Msg("old id not stored") // Only costs the ticks.
		}
	}
	resp, err := wa.SendMessage(ctx, to, m, whatsmeow.SendRequestExtra{ID: id})
	if err != nil {
		return message{}, err
	}
	payload, _ := proto.Marshal(m)
	s := message{Chat: to.String(), ID: resp.ID, Text: textOf(m), Mine: true, Time: resp.Timestamp.Unix(), Delivery: 1,
		Name: e.name(to), Local: local, payload: payload}
	s.describe()
	if _, err = e.db.save([]message{s}); err != nil {
		e.log.Error().Err(err).Msg("sent message not stored") // It did go out: reporting a failure would send it twice.
	}
	return s, nil
}

func (e *engine) postSend(w http.ResponseWriter, r *http.Request) {
	var q struct{ Chat, Text, ReplyTo, Local string }
	if !body(w, r, &q) {
		return
	}
	if q.Text == "" {
		http.Error(w, "nothing to send", http.StatusBadRequest)
		return
	}
	m := &waE2E.Message{Conversation: &q.Text}
	if q.ReplyTo != "" {
		c, err := e.quote(q.Chat, q.ReplyTo)
		if err != nil {
			http.Error(w, "no such message to answer", http.StatusNotFound)
			return
		}
		m = &waE2E.Message{ExtendedTextMessage: &waE2E.ExtendedTextMessage{Text: &q.Text, ContextInfo: c}}
	}
	ctx, cancel := context.WithTimeout(e.ctx, 28*time.Second) // Not the request's: a caller who left must not cut it off.
	defer cancel()
	s, err := e.send(ctx, q.Chat, q.Local, m)
	if err != nil {
		e.fail(w, http.StatusBadGateway, "message not sent", err)
		return
	}
	reply(w, s)
}

func (e *engine) quote(chat, id string) (*waE2E.ContextInfo, error) {
	payload, err := e.db.payload(chat, id)
	if err != nil {
		return nil, err
	}
	var m waE2E.Message
	if err = proto.Unmarshal(payload, &m); err != nil {
		return nil, err
	}
	var sender string
	var mine bool
	if err = e.db.QueryRow(`SELECT sender,mine FROM messages WHERE chat=? AND id=?`, chat, id).Scan(&sender, &mine); err != nil {
		return nil, err
	}
	if mine {
		sender = e.client().Store.ID.ToNonAD().String()
	} else if sender == "" {
		sender = chat
	}
	return &waE2E.ContextInfo{StanzaID: &id, Participant: &sender, QuotedMessage: &m}, nil
}

func (e *engine) postMedia(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query()
	data, err := io.ReadAll(http.MaxBytesReader(w, r.Body, maxUpload))
	if err != nil || len(data) == 0 {
		http.Error(w, "no file, or too large", http.StatusBadRequest)
		return
	}
	seconds, _ := strconv.ParseUint(q.Get("seconds"), 10, 32)
	ctx, cancel := context.WithTimeout(e.ctx, 115*time.Second)
	defer cancel()
	start := time.Now()
	m, err := e.outgoing(ctx, q.Get("kind"), data, q.Get("caption"), uint32(seconds))
	if err != nil {
		e.fail(w, http.StatusBadGateway, "file not prepared", err)
		return
	}
	uploaded := time.Now()
	s, err := e.send(ctx, q.Get("chat"), q.Get("local"), m)
	if err != nil {
		e.fail(w, http.StatusBadGateway, "file not sent", err)
		return
	}
	e.log.Info().Str("kind", q.Get("kind")).Int("bytes", len(data)).Dur("upload_ms", uploaded.Sub(start)).
		Dur("send_ms", time.Since(uploaded)).Msg("file sent")
	reply(w, s)
}

// ---- calls ----------------------------------------------------------------------------------------------------

func (e *engine) getCalls(w http.ResponseWriter, _ *http.Request) {
	list, err := e.db.calls(200)
	if err != nil {
		e.fail(w, http.StatusInternalServerError, "calls not read", err)
		return
	}
	reply(w, list)
}

func (e *engine) postCall(w http.ResponseWriter, r *http.Request) {
	var q struct {
		JID   string
		Video bool
	}
	if !body(w, r, &q) {
		return
	}
	ctx, cancel := context.WithTimeout(e.ctx, 40*time.Second)
	defer cancel()
	k, err := e.callManager().start(ctx, q.JID, q.Video)
	if err != nil {
		e.fail(w, http.StatusBadGateway, "call not started", err)
		return
	}
	reply(w, k.status())
}

func (e *engine) getCall(w http.ResponseWriter, _ *http.Request) {
	k := e.callManager().current()
	if k == nil {
		reply(w, map[string]string{"state": "idle"})
		return
	}
	reply(w, k.status())
}

func (e *engine) postCallAction(w http.ResponseWriter, r *http.Request) {
	var q struct {
		ID, Action string
		Value      bool
	}
	if !body(w, r, &q) {
		return
	}
	k := e.callManager().current()
	if k == nil || k.snapshot().ID != q.ID {
		http.Error(w, "no such call", http.StatusNotFound)
		return
	}
	if err := k.act(q.Action, q.Value); err != nil {
		e.fail(w, http.StatusConflict, "not done", err)
		return
	}
	reply(w, k.status())
}
