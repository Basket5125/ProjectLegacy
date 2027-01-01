package main

import (
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"
)

const alice, group = "1@s.whatsapp.net", "9@g.us"

func TestReceiptsCarryTheOldIdAndComeOnce(t *testing.T) {
	s := testStore(t)
	if _, err := s.Exec(`INSERT INTO local(chat,id,local,ts) VALUES(?,?,?,?)`, group, "E1", "old-1", time.Now().Unix()); err != nil {
		t.Fatal(err)
	}
	for range 2 { // WhatsApp repeats receipts it has no answer for.
		if err := s.addReceipts(group, []string{"E1", "E2"}, alice, stateRead, 50); err != nil {
			t.Fatal(err)
		}
	}
	list, next, err := s.receiptsAfter(0)
	if err != nil || len(list) != 2 || list[0].Local != "old-1" || list[1].Local != "" || list[0].Who != alice || list[0].Time != 50 {
		t.Fatalf("%+v %v", list, err)
	}
	if list, again, _ := s.receiptsAfter(next); len(list) != 0 || again != next {
		t.Fatal(list, again)
	}
	if list, again, _ := s.receiptsAfter(next + 1000); len(list) != 0 || again != next {
		t.Fatal("a number from another database", list, again)
	}
	var state int
	if s.QueryRow(`SELECT state FROM delivery WHERE id='E1'`).Scan(&state); state != stateRead {
		t.Fatal(state)
	}
}

func TestOnlyLiveUnreadMessagesAreReported(t *testing.T) {
	s := testStore(t)
	add := func(chat, id, origin, sender string, ts int) {
		if _, err := s.Exec(`INSERT INTO unread(chat,id,origin,sender,ts) VALUES(?,?,?,?,?)`, chat, id, origin, sender, ts); err != nil {
			t.Fatal(err)
		}
	}
	add(alice, "A", "77@lid", "77@lid", 1)
	add(alice, "B", "77@lid", "77@lid", 2)
	add(group, "C", group, "88@lid", 3)
	add(group, "D", group, "99@lid", 4)
	if err := s.markRead(alice, []string{"A", "B", "from-history"}, 1); err != nil {
		t.Fatal(err)
	}
	if err := s.markRead(group, []string{"C", "D"}, 1); err != nil {
		t.Fatal(err)
	}
	list, err := s.toReport()
	if err != nil || len(list) != 3 || len(list[0].ids) != 2 || list[0].origin != "77@lid" || list[1].sender == list[2].sender {
		t.Fatalf("%+v %v", list, err)
	}
	for _, b := range list {
		if err = s.reported(b); err != nil {
			t.Fatal(err)
		}
	}
	_ = s.markRead(alice, []string{"A"}, 1)
	if list, _ = s.toReport(); len(list) != 0 {
		t.Fatal("reported twice", list)
	}
	_ = s.markRead(alice, []string{"A"}, 2)
	if list, _ = s.toReport(); len(list) != 1 || list[0].want != 2 {
		t.Fatal("played comes after read", list)
	}
}

func TestUpdatesWaitForNews(t *testing.T) {
	e := &engine{db: testStore(t), live: newLive()}
	srv := httptest.NewServer(http.HandlerFunc(e.getUpdates))
	defer srv.Close()
	type answer struct {
		Receipts []receipt
		People   []online
		After    int64
		Presence int64
	}
	ask := func(query string) (a answer) {
		r, err := http.Get(srv.URL + "/updates?" + query)
		if err != nil {
			t.Error(err)
			return
		}
		defer r.Body.Close()
		if err = json.NewDecoder(r.Body).Decode(&a); err != nil {
			t.Error(err)
		}
		return
	}
	if a := ask("wait=0"); a.Receipts == nil || a.People == nil {
		t.Fatalf("%+v", a)
	}
	got := make(chan answer)
	go func() { got <- ask("wait=20") }()
	time.Sleep(50 * time.Millisecond)
	e.live.set(online{JID: alice, Last: 123})
	a := <-got
	if len(a.People) != 1 || a.People[0].Last != 123 || a.People[0].Online {
		t.Fatalf("%+v", a)
	}
	if err := e.db.addReceipts(alice, []string{"X"}, alice, stateDelivered, 9); err != nil {
		t.Fatal(err)
	}
	if b := ask("wait=20&presence=" + jsonInt(a.Presence)); len(b.Receipts) != 1 || len(b.People) != 0 {
		t.Fatalf("%+v", b)
	}
}

func jsonInt(n int64) string {
	b, _ := json.Marshal(n)
	return string(b)
}

func TestTypingEndsByItself(t *testing.T) {
	defer func(d time.Duration) { typingEnds = d }(typingEnds)
	typingEnds = 100 * time.Millisecond
	l := newLive()
	from := l.seq
	l.setTyping(typing{Chat: group, Who: alice, Active: true, Audio: true})
	if list := l.typingAfter(from); len(list) != 1 || !list[0].Active || !list[0].Audio {
		t.Fatalf("%+v", list)
	}
	_, seq, changed := l.after(0)
	select {
	case <-changed:
	case <-time.After(2 * time.Second):
		t.Fatal("never stopped")
	}
	if list := l.typingAfter(seq); len(list) != 1 || list[0].Active {
		t.Fatalf("%+v", list)
	}
	time.Sleep(150 * time.Millisecond)
	if list := l.typingAfter(0); len(list) != 0 {
		t.Fatalf("an old one is repeated: %+v", list)
	}
}

func TestADeadTransferFailsAndIsTriedAgain(t *testing.T) {
	calls := 0
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if calls++; calls == 1 {
			time.Sleep(600 * time.Millisecond) // Longer than a transfer may stand still.
		}
		for range 5 { // Slow, but alive.
			_, _ = w.Write([]byte("x"))
			w.(http.Flusher).Flush()
			time.Sleep(80 * time.Millisecond)
		}
	}))
	defer srv.Close()
	c := mediaClient(200 * time.Millisecond)
	err := tries(t.Context(), 3, func() error {
		r, err := c.Get(srv.URL)
		if err != nil {
			return err
		}
		defer r.Body.Close()
		_, err = io.ReadAll(r.Body)
		return err
	})
	if err != nil || calls != 2 {
		t.Fatal(err, calls)
	}
}
