package main

import (
	"database/sql"
	"fmt"
	"time"

	"github.com/polymorfa/hypermeow/proto/waE2E"
	"google.golang.org/protobuf/proto"
	_ "modernc.org/sqlite"
)

// store keeps messages, chats, calls and pictures. The tables are those of the engine used before, so an existing
// messages.db goes on working. The journal stays a rollback journal: the tweak reads the file while it is open here.
type store struct{ *sql.DB }

const schema = `
CREATE TABLE IF NOT EXISTS chats(jid TEXT PRIMARY KEY,name TEXT NOT NULL,last TEXT NOT NULL,ts INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS messages(id TEXT NOT NULL,chat TEXT NOT NULL,sender TEXT NOT NULL,text TEXT NOT NULL,mine INTEGER NOT NULL,ts INTEGER NOT NULL,PRIMARY KEY(chat,id));
CREATE INDEX IF NOT EXISTS chat_time ON messages(chat,ts);
CREATE TABLE IF NOT EXISTS message_details(chat TEXT NOT NULL,id TEXT NOT NULL,payload BLOB,quote TEXT NOT NULL DEFAULT '{}',edited INTEGER NOT NULL DEFAULT 0,edited_at INTEGER NOT NULL DEFAULT 0,PRIMARY KEY(chat,id));
CREATE TABLE IF NOT EXISTS delivery(chat TEXT NOT NULL,id TEXT NOT NULL,state INTEGER NOT NULL,PRIMARY KEY(chat,id));
CREATE TABLE IF NOT EXISTS avatars(jid TEXT PRIMARY KEY,data BLOB,mime TEXT NOT NULL,expires INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS calls(id TEXT PRIMARY KEY,jid TEXT NOT NULL,name TEXT NOT NULL,video INTEGER NOT NULL DEFAULT 0,ts INTEGER NOT NULL,state TEXT NOT NULL, direction TEXT NOT NULL DEFAULT 'incoming', connected INTEGER NOT NULL DEFAULT 0, ended INTEGER NOT NULL DEFAULT 0, reason TEXT NOT NULL DEFAULT '');
`

func openStore(path string) (*store, error) {
	db, err := sql.Open("sqlite", "file:"+path+"?_pragma=busy_timeout(10000)&_pragma=journal_mode(DELETE)&_pragma=synchronous(NORMAL)&_pragma=cache_size(-1024)")
	if err != nil {
		return nil, err
	}
	db.SetMaxOpenConns(1)
	if _, err = db.Exec(schema); err != nil {
		db.Close()
		return nil, fmt.Errorf("open messages: %w", err)
	}
	// What was still going on when the engine stopped is over.
	_, err = db.Exec(`UPDATE calls SET state='ended', ended=CASE WHEN connected>0 THEN MAX(connected,ts) ELSE 0 END
		WHERE state IN ('calling','ringing','connecting','active')`)
	if err != nil {
		db.Close()
		return nil, err
	}
	s := &store{db}
	if err = s.openReceipts(time.Now()); err != nil {
		db.Close()
		return nil, fmt.Errorf("open receipts: %w", err)
	}
	return s, nil
}

// message is one stored message as the API shows it.
type message struct {
	Chat     string `json:"chat"`
	ID       string `json:"id"`
	Sender   string `json:"sender"`
	Name     string `json:"name,omitempty"`
	PushName string `json:"pushName,omitempty"`
	Text     string `json:"text"`
	Mine     bool   `json:"mine"`
	Time     int64  `json:"ts"`
	Delivery int    `json:"delivery"`
	Local    string `json:"local,omitempty"` // The old app's id of a message it sent.
	Edited   bool   `json:"edited,omitempty"`
	Photo    bool   `json:"photo,omitempty"`
	Video    bool   `json:"video,omitempty"`
	Audio    bool   `json:"audio,omitempty"`
	Sticker  bool   `json:"sticker,omitempty"`

	payload []byte
}

// save stores messages at once and reports which of them were new.
func (s *store) save(list []message) ([]bool, error) {
	tx, err := s.Begin()
	if err != nil {
		return nil, err
	}
	defer tx.Rollback()
	fresh := make([]bool, len(list))
	for i, m := range list {
		r, err := tx.Exec(`INSERT OR IGNORE INTO messages(id,chat,sender,text,mine,ts) VALUES(?,?,?,?,?,?)`,
			m.ID, m.Chat, m.Sender, m.Text, m.Mine, m.Time)
		if err != nil {
			return nil, err
		}
		n, _ := r.RowsAffected()
		if fresh[i] = n > 0; !fresh[i] {
			continue
		}
		if _, err = tx.Exec(`INSERT OR IGNORE INTO message_details(chat,id,payload) VALUES(?,?,?)`, m.Chat, m.ID, m.payload); err != nil {
			return nil, err
		}
		if m.Delivery > 0 {
			if err = setDelivery(tx, m.Chat, m.ID, m.Delivery); err != nil {
				return nil, err
			}
		}
		if _, err = tx.Exec(`INSERT INTO chats(jid,name,last,ts) VALUES(?,?,?,?) ON CONFLICT(jid) DO UPDATE SET
			name=CASE WHEN excluded.name<>'' THEN excluded.name ELSE name END, last=excluded.last, ts=excluded.ts WHERE excluded.ts>=ts`,
			m.Chat, m.Name, m.Text, m.Time); err != nil {
			return nil, err
		}
	}
	return fresh, tx.Commit()
}

func (s *store) has(chat, id string) bool {
	n := 0
	return s.QueryRow(`SELECT COUNT(*) FROM messages WHERE chat=? AND id=?`, chat, id).Scan(&n) == nil && n > 0
}

// dropCopies removes, once, the HD copies that were stored as messages of their own before copyOf was there. The app's
// own database follows with the next import. A copy whose first upload is not here stays.
func (s *store) dropCopies() (int, error) {
	version := 0
	if err := s.QueryRow(`PRAGMA user_version`).Scan(&version); err != nil || version > 0 {
		return 0, err
	}
	rows, err := s.Query(`SELECT m.chat,m.id,x.payload FROM messages m JOIN message_details x ON x.chat=m.chat AND x.id=m.id
		WHERE m.text LIKE '[Photo]%' OR m.text LIKE '[Video]%'`)
	if err != nil {
		return 0, err
	}
	var found [][3]string
	for rows.Next() {
		var chat, id string
		var payload []byte
		if err = rows.Scan(&chat, &id, &payload); err != nil {
			rows.Close()
			return 0, err
		}
		var m waE2E.Message
		if proto.Unmarshal(payload, &m) != nil {
			continue
		}
		if parent, ok := copyOf(&m); ok && parent != "" {
			found = append(found, [3]string{chat, id, parent})
		}
	}
	rows.Close()
	if err = rows.Err(); err != nil {
		return 0, err
	}
	dropped := 0
	for _, f := range found {
		if !s.has(f[0], f[2]) {
			continue
		}
		for _, q := range []string{`DELETE FROM messages WHERE chat=? AND id=?`, `DELETE FROM message_details WHERE chat=? AND id=?`} {
			if _, err = s.Exec(q, f[0], f[1]); err != nil {
				return dropped, err
			}
		}
		dropped++
	}
	_, err = s.Exec(`PRAGMA user_version=1`)
	return dropped, err
}

type execer interface {
	Exec(string, ...any) (sql.Result, error)
}

// setDelivery only goes up: 1 sent, 2 delivered, 3 read.
func setDelivery(x execer, chat, id string, state int) error {
	_, err := x.Exec(`INSERT INTO delivery(chat,id,state) VALUES(?,?,?) ON CONFLICT(chat,id) DO UPDATE SET state=MAX(state,excluded.state)`,
		chat, id, state)
	return err
}

func (s *store) messages(chat string, limit int, before int64) ([]message, error) {
	if before <= 0 {
		before = 1 << 60
	}
	rows, err := s.Query(`SELECT m.id,m.sender,m.text,m.mine,m.ts,COALESCE(d.state,0),COALESCE(x.edited,0),x.payload,COALESCE(l.local,'')
		FROM messages m LEFT JOIN local l ON l.chat=m.chat AND l.id=m.id LEFT JOIN delivery d ON d.chat=m.chat AND d.id=m.id
		LEFT JOIN message_details x ON x.chat=m.chat AND x.id=m.id
		WHERE m.chat=? AND m.ts<? ORDER BY m.ts DESC, m.rowid DESC LIMIT ?`, chat, before, limit)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	list := []message{}
	for rows.Next() {
		m := message{Chat: chat}
		if err = rows.Scan(&m.ID, &m.Sender, &m.Text, &m.Mine, &m.Time, &m.Delivery, &m.Edited, &m.payload, &m.Local); err != nil {
			return nil, err
		}
		m.describe()
		m.payload = nil
		list = append(list, m)
	}
	// Oldest first.
	for i, j := 0, len(list)-1; i < j; i, j = i+1, j-1 {
		list[i], list[j] = list[j], list[i]
	}
	return list, rows.Err()
}

func (s *store) payload(chat, id string) ([]byte, error) {
	var b []byte
	err := s.QueryRow(`SELECT payload FROM message_details WHERE chat=? AND id=?`, chat, id).Scan(&b)
	return b, err
}

func (s *store) deleteChat(jid string) error {
	tx, err := s.Begin()
	if err != nil {
		return err
	}
	defer tx.Rollback()
	for _, q := range []string{`DELETE FROM messages WHERE chat=?`, `DELETE FROM message_details WHERE chat=?`,
		`DELETE FROM delivery WHERE chat=?`, `DELETE FROM chats WHERE jid=?`} {
		if _, err = tx.Exec(q, jid); err != nil {
			return err
		}
	}
	return tx.Commit()
}

// callRow is one call as the API shows it; times in seconds, 0 when it never happened.
type callRow struct {
	ID        string `json:"id"`
	JID       string `json:"jid"`
	Name      string `json:"name"`
	Video     bool   `json:"video"`
	Time      int64  `json:"ts"`
	State     string `json:"state"`
	Direction string `json:"direction"`
	Connected int64  `json:"connected"`
	Ended     int64  `json:"ended"`
	Reason    string `json:"reason"`
}

func (s *store) saveCall(c callRow) error {
	_, err := s.Exec(`INSERT INTO calls(id,jid,name,video,ts,state,direction,connected,ended,reason) VALUES(?,?,?,?,?,?,?,?,?,?)
		ON CONFLICT(id) DO UPDATE SET video=excluded.video,state=excluded.state,connected=MAX(connected,excluded.connected),
		ended=excluded.ended,reason=excluded.reason`,
		c.ID, c.JID, c.Name, c.Video, c.Time, c.State, c.Direction, c.Connected, c.Ended, c.Reason)
	return err
}

// logCall adds a call another device made or took. Details the main phone knows better, such as the length of a call
// answered there, replace ours; a call this device had itself stays as it was.
func (s *store) logCall(c callRow) error {
	_, err := s.Exec(`INSERT INTO calls(id,jid,name,video,ts,state,direction,connected,ended,reason) VALUES(?,?,?,?,?,?,?,?,?,?)
		ON CONFLICT(id) DO UPDATE SET connected=excluded.connected,ended=excluded.ended WHERE connected=0 AND excluded.connected>0`,
		c.ID, c.JID, c.Name, c.Video, c.Time, c.State, c.Direction, c.Connected, c.Ended, c.Reason)
	return err
}

func (s *store) calls(limit int) ([]callRow, error) {
	rows, err := s.Query(`SELECT id,jid,name,video,ts,state,direction,connected,ended,reason FROM calls ORDER BY ts DESC LIMIT ?`, limit)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	list := []callRow{}
	for rows.Next() {
		var c callRow
		if err = rows.Scan(&c.ID, &c.JID, &c.Name, &c.Video, &c.Time, &c.State, &c.Direction, &c.Connected, &c.Ended, &c.Reason); err != nil {
			return nil, err
		}
		list = append(list, c)
	}
	return list, rows.Err()
}

func now() int64 { return time.Now().Unix() }
