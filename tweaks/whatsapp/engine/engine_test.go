package main

import (
	"bufio"
	"bytes"
	"encoding/binary"
	"image"
	"image/color"
	"image/jpeg"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"testing"

	"github.com/polymorfa/hypermeow/proto/waCommon"
	"github.com/polymorfa/hypermeow/proto/waE2E"
	"github.com/purpshell/meowcaller"
	"google.golang.org/protobuf/proto"
)

func testStore(t *testing.T) *store {
	t.Helper()
	s, err := openStore(filepath.Join(t.TempDir(), "messages.db"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { s.Close() })
	return s
}

func TestMessagesAreStoredOnceInOrder(t *testing.T) {
	s := testStore(t)
	photo, _ := proto.Marshal(&waE2E.Message{ImageMessage: &waE2E.ImageMessage{Caption: proto.String("cat")}})
	list := []message{
		{Chat: "1@s.whatsapp.net", ID: "B", Text: "[Photo] cat", Time: 20, payload: photo},
		{Chat: "1@s.whatsapp.net", ID: "A", Text: "hello", Time: 10, Mine: true, Delivery: 1},
	}
	if fresh, err := s.save(list); err != nil || !fresh[0] || !fresh[1] {
		t.Fatal(fresh, err)
	}
	if fresh, err := s.save(list[:1]); err != nil || fresh[0] {
		t.Fatal("stored twice", err)
	}
	if err := setDelivery(s, "1@s.whatsapp.net", "A", 3); err != nil {
		t.Fatal(err)
	}
	if err := setDelivery(s, "1@s.whatsapp.net", "A", 2); err != nil {
		t.Fatal(err)
	}
	got, err := s.messages("1@s.whatsapp.net", 10, 0)
	if err != nil || len(got) != 2 {
		t.Fatal(got, err)
	}
	if got[0].ID != "A" || got[0].Delivery != 3 || got[1].ID != "B" || !got[1].Photo || got[0].Photo {
		t.Fatalf("%+v", got)
	}
	if newest, _ := s.messages("1@s.whatsapp.net", 1, 0); len(newest) != 1 || newest[0].ID != "B" {
		t.Fatal("limit keeps the newest", newest)
	}
	var last string
	if s.QueryRow(`SELECT last FROM chats`).Scan(&last); last != "[Photo] cat" {
		t.Fatal(last)
	}
}

func TestCallLogKeepsWhatThisDeviceKnows(t *testing.T) {
	s := testStore(t)
	own := callRow{ID: "X", JID: "1@s.whatsapp.net", Time: 100, State: "ended", Direction: "outgoing", Connected: 105, Ended: 130}
	elsewhere := callRow{ID: "Y", JID: "1@s.whatsapp.net", Time: 200, State: "answered_elsewhere", Direction: "incoming", Ended: 205}
	for _, c := range []callRow{own, elsewhere} {
		if err := s.saveCall(c); err != nil {
			t.Fatal(err)
		}
	}
	for _, c := range []callRow{
		{ID: "X", JID: own.JID, Time: 100, State: "ended", Direction: "outgoing", Connected: 100, Ended: 125},
		{ID: "Y", JID: own.JID, Time: 200, State: "ended", Direction: "incoming", Connected: 200, Ended: 260},
	} {
		if err := s.logCall(c); err != nil {
			t.Fatal(err)
		}
	}
	list, err := s.calls(10)
	if err != nil || len(list) != 2 {
		t.Fatal(list, err)
	}
	if list[0].ID != "Y" || list[0].Ended-list[0].Connected != 60 || list[0].State != "answered_elsewhere" {
		t.Fatalf("%+v", list[0])
	}
	if list[1] != own {
		t.Fatalf("%+v", list[1])
	}
}

func TestTextOf(t *testing.T) {
	for want, m := range map[string]*waE2E.Message{
		"hi":               {Conversation: proto.String("hi")},
		"[Photo] cat":      {ImageMessage: &waE2E.ImageMessage{Caption: proto.String("cat")}},
		"[Sticker]":        {StickerMessage: &waE2E.StickerMessage{}},
		"[Document] a.pdf": {DocumentMessage: &waE2E.DocumentMessage{FileName: proto.String("a.pdf")}},
		"":                 {ReactionMessage: &waE2E.ReactionMessage{Text: proto.String("+")}},
	} {
		if got := textOf(m); got != want {
			t.Errorf("%q, want %q", got, want)
		}
	}
}

func box(kind string, body ...[]byte) []byte {
	b := append([]byte(kind), bytes.Join(body, nil)...)
	return append(binary.BigEndian.AppendUint32(nil, uint32(len(b)+4)), b...)
}

func TestMP4Info(t *testing.T) {
	mvhd := make([]byte, 100)
	binary.BigEndian.PutUint32(mvhd[12:], 1000)
	binary.BigEndian.PutUint32(mvhd[16:], 12400)
	tkhd := make([]byte, 84)
	binary.BigEndian.PutUint32(tkhd[44:], 0x10000) // b of the matrix: a quarter turn
	binary.BigEndian.PutUint32(tkhd[76:], 640<<16)
	binary.BigEndian.PutUint32(tkhd[80:], 480<<16)
	file := append(box("ftyp", []byte("isom")), box("moov", box("mvhd", mvhd), box("trak", box("tkhd", tkhd)))...)
	if s, w, h := mp4Info(file); s != 12 || w != 480 || h != 640 {
		t.Fatal(s, w, h)
	}
	for i := range file {
		mp4Info(file[:i]) // A cut file must not crash.
	}
}

func TestThumbnail(t *testing.T) {
	p := image.NewRGBA(image.Rect(0, 0, 400, 200))
	for i := range p.Pix {
		p.Pix[i] = 255
	}
	p.Set(0, 0, color.White)
	var b bytes.Buffer
	jpeg.Encode(&b, p, nil)
	small, err := jpeg.Decode(bytes.NewReader(thumbnail(b.Bytes(), 100)))
	if err != nil || small.Bounds().Dx() != 100 || small.Bounds().Dy() != 50 {
		t.Fatal(err)
	}
	if r, _, _, _ := small.At(50, 25).RGBA(); r>>8 < 250 {
		t.Fatal("white became", r>>8)
	}
	if thumbnail([]byte("no picture"), 100) != nil {
		t.Fatal("made something of nothing")
	}
}

func TestAPINeedsTheToken(t *testing.T) {
	h := (&engine{db: testStore(t), live: newLive()}).handler("secret")
	for token, want := range map[string]int{"": 401, "Bearer wrong": 401, "Bearer secret": 200} {
		r := httptest.NewRequest(http.MethodGet, "/calls", nil)
		r.Header.Set("Authorization", token)
		w := httptest.NewRecorder()
		h.ServeHTTP(w, r)
		if w.Code != want {
			t.Errorf("%q: %d", token, w.Code)
		}
	}
}

func TestSoundDoesNotPileUp(t *testing.T) {
	k := &call{voice: make(chan []float32, maxWaiting)}
	frame := make([]byte, meowcaller.FrameSamples*2)
	for i := 1; i <= 10; i++ {
		binary.LittleEndian.PutUint16(frame, uint16(i*1000))
		k.said(frame)
	}
	f, _ := k.ReadFrame()
	if got := int(f[0]*32768 + .5); got != 7000 {
		t.Fatal("the newest frames stay, first is", got)
	}
	for i := 0; i < maxWaiting; i++ {
		f, _ = k.ReadFrame()
	}
	if len(f) != meowcaller.FrameSamples || f[0] != 0 {
		t.Fatal("silence when nothing waits")
	}
}

func TestVideoResumesAtACompletePicture(t *testing.T) {
	a, b := net.Pipe()
	defer b.Close()
	s := &mediaStream{conn: a, out: make(chan []byte, 1), done: make(chan struct{})}
	key, delta := []byte{0, 0, 0, 1, 0x67, 1}, []byte{0, 0, 0, 1, 0x41, 1}
	s.put(frameVideo, key)
	if len(s.out) != 0 {
		t.Fatal("video sent to an app that did not ask for it")
	}
	s.video = true
	s.put(frameVideo, delta) // Fills the queue.
	s.put(frameVideo, delta) // Lost.
	<-s.out
	s.put(frameVideo, delta) // Useless now.
	if len(s.out) != 0 {
		t.Fatal("a picture that needs the lost one was sent")
	}
	s.put(frameVideo, key)
	go s.write()
	defer s.close()
	r := bufio.NewReader(b)
	head := make([]byte, 5)
	if _, err := io.ReadFull(r, head); err != nil || head[0] != frameVideo || binary.BigEndian.Uint32(head[1:]) != uint32(len(key)) {
		t.Fatal(head, err)
	}
}

func TestNewestMessageOfEachChat(t *testing.T) {
	s := testStore(t)
	if _, err := s.save([]message{{Chat: "1@s.whatsapp.net", ID: "B", Time: 20, Mine: true}, {Chat: "1@s.whatsapp.net", ID: "A", Time: 10},
		{Chat: "2@g.us", ID: "C", Time: 30}, {Chat: "3@s.whatsapp.net", ID: "D", Time: 5}}); err != nil {
		t.Fatal(err)
	}
	list, err := s.newest(2)
	if err != nil || len(list) != 2 || list[0].ID != "C" || list[1].ID != "B" || !list[1].Mine {
		t.Fatal(list, err)
	}
}

func TestHDCopiesAreNoMessagesOfTheirOwn(t *testing.T) {
	image := func(kind waE2E.MessageAssociation_AssociationType, parent string) *waE2E.Message {
		return &waE2E.Message{ImageMessage: &waE2E.ImageMessage{}, MessageContextInfo: &waE2E.MessageContextInfo{
			MessageAssociation: &waE2E.MessageAssociation{AssociationType: kind.Enum(),
				ParentMessageKey: &waCommon.MessageKey{ID: proto.String(parent)}}}}
	}
	plain := &waE2E.Message{ImageMessage: &waE2E.ImageMessage{ContextInfo: &waE2E.ContextInfo{
		PairedMediaType: waE2E.ContextInfo_SD_IMAGE_PARENT.Enum()}}}
	hd := image(waE2E.MessageAssociation_HD_IMAGE_DUAL_UPLOAD, "SD")
	lost := image(waE2E.MessageAssociation_HD_IMAGE_DUAL_UPLOAD, "GONE")
	album := image(waE2E.MessageAssociation_MEDIA_ALBUM, "SD")
	paired := &waE2E.Message{ImageMessage: &waE2E.ImageMessage{ContextInfo: &waE2E.ContextInfo{
		PairedMediaType: waE2E.ContextInfo_HD_IMAGE_CHILD.Enum()}}}
	for m, want := range map[*waE2E.Message]bool{plain: false, hd: true, album: false, paired: true, {}: false} {
		if _, ok := copyOf(m); ok != want {
			t.Errorf("copy %v, want %v: %v", ok, want, m)
		}
	}
	s := testStore(t)
	var list []message
	for id, m := range map[string]*waE2E.Message{"SD": plain, "HD": hd, "LOST": lost, "ALBUM": album} {
		b, _ := proto.Marshal(m)
		list = append(list, message{Chat: "1@s.whatsapp.net", ID: id, Text: "[Photo]", Time: 10, payload: b})
	}
	if _, err := s.save(list); err != nil {
		t.Fatal(err)
	}
	if n, err := s.dropCopies(); n != 1 || err != nil {
		t.Fatal(n, err)
	}
	if s.has("1@s.whatsapp.net", "HD") || !s.has("1@s.whatsapp.net", "SD") || !s.has("1@s.whatsapp.net", "LOST") ||
		!s.has("1@s.whatsapp.net", "ALBUM") {
		t.Fatal("wrong messages removed")
	}
	if n, err := s.dropCopies(); n != 0 || err != nil {
		t.Fatal("not only once", n, err)
	}
}
