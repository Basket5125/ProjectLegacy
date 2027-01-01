package main

import (
	"context"
	"errors"
	"net/http"
	"sync"
	"time"

	"github.com/polymorfa/hypermeow/proto/waHistorySync"
	"github.com/polymorfa/hypermeow/types"
)

// "Synchronize now" of the tweak: asks the main phone again for the last messages of the newest chats. The phone
// answers one chat at a time, while it is online, with events of the type ON_DEMAND (see history).

const (
	syncChats    = 40 // The newest ones.
	syncMessages = 50 // The phone sends no more than this for one request.
	syncWait     = 20 * time.Second
)

type syncState struct {
	mu      sync.Mutex
	running bool
	Chats   int    `json:"chats"` // To ask for.
	Done    int    `json:"done"`
	Added   int    `json:"added"` // Messages that were not here before.
	Problem string `json:"problem,omitempty"`
	answer  chan struct{}
}

func (e *engine) postSync(w http.ResponseWriter, _ *http.Request) {
	s := &e.sync
	s.mu.Lock()
	if !s.running {
		s.running, s.Chats, s.Done, s.Added, s.Problem = true, 0, 0, 0, ""
		s.answer = make(chan struct{}, 1)
		go e.syncNow()
	}
	s.mu.Unlock()
	e.getSync(w, nil)
}

func (e *engine) getSync(w http.ResponseWriter, _ *http.Request) {
	s := &e.sync
	s.mu.Lock()
	defer s.mu.Unlock()
	reply(w, map[string]any{"running": s.running, "chats": s.Chats, "done": s.Done, "added": s.Added, "problem": s.Problem})
}

func (e *engine) syncNow() {
	err := e.syncAll()
	s := &e.sync
	s.mu.Lock()
	defer s.mu.Unlock()
	s.running = false
	if err != nil {
		s.Problem = err.Error()
	}
	e.log.Info().Int("chats", s.Done).Int("added", s.Added).Str("problem", s.Problem).Msg("synchronized on request")
}

func (e *engine) syncAll() error {
	anchors, err := e.db.newest(syncChats)
	if err != nil {
		return errors.New("chats not read")
	}
	e.sync.mu.Lock()
	e.sync.Chats = len(anchors)
	e.sync.mu.Unlock()
	silent := 0
	for _, a := range anchors {
		ok, err := e.askHistory(a)
		if err != nil {
			return errors.New("the request could not be sent")
		}
		if !ok {
			// Two chats without an answer: the phone is off or offline. It would answer later, which is fine too.
			if silent++; silent == 2 {
				return errors.New("the main phone does not answer")
			}
			continue
		}
		silent = 0
		e.sync.mu.Lock()
		e.sync.Done++
		e.sync.mu.Unlock()
	}
	return nil
}

// askHistory requests the messages before the newest known one of a chat and waits for the answer. Chats exist on the
// phone under the number or under the hidden id (LID) of the person; the second one is tried when the first is silent.
func (e *engine) askHistory(a message) (bool, error) {
	chat, err := types.ParseJID(a.Chat)
	if err != nil {
		return false, nil
	}
	wa := e.client()
	names := []types.JID{chat}
	if chat.Server == types.DefaultUserServer {
		if lid, err := wa.Store.LIDs.GetLIDForPN(e.ctx, chat); err == nil && !lid.IsEmpty() {
			names = []types.JID{lid.ToNonAD(), chat}
		}
	}
	for _, jid := range names {
		select { // A late answer to an earlier request.
		case <-e.sync.answer:
		default:
		}
		info := &types.MessageInfo{ID: a.ID, Timestamp: time.Unix(a.Time, 0)}
		info.Chat, info.IsFromMe = jid, a.Mine
		ctx, cancel := context.WithTimeout(e.ctx, syncWait)
		_, err := wa.SendPeerMessage(ctx, wa.BuildHistorySyncRequest(info, syncMessages))
		cancel()
		if err != nil {
			e.log.Warn().Err(err).Msg("history not requested")
			return false, err
		}
		select {
		case <-e.sync.answer:
			return true, nil
		case <-time.After(syncWait):
		case <-e.ctx.Done():
			return false, e.ctx.Err()
		}
	}
	return false, nil
}

// synced counts what an answer of the main phone brought.
func (e *engine) synced(kind waHistorySync.HistorySync_HistorySyncType, added int) {
	s := &e.sync
	s.mu.Lock()
	defer s.mu.Unlock()
	if !s.running || kind != waHistorySync.HistorySync_ON_DEMAND {
		return
	}
	s.Added += added
	select {
	case s.answer <- struct{}{}:
	default:
	}
}

// newest returns the last message of each of the newest chats.
func (s *store) newest(limit int) ([]message, error) {
	rows, err := s.Query(`SELECT c.jid,m.id,m.mine,m.ts FROM chats c JOIN messages m ON m.rowid=(SELECT rowid FROM messages
		WHERE chat=c.jid ORDER BY ts DESC, rowid DESC LIMIT 1) ORDER BY c.ts DESC LIMIT ?`, limit)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var list []message
	for rows.Next() {
		var m message
		if err = rows.Scan(&m.Chat, &m.ID, &m.Mine, &m.Time); err != nil {
			return nil, err
		}
		list = append(list, m)
	}
	return list, rows.Err()
}
