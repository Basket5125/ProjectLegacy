package main

import (
	"bufio"
	"context"
	"encoding/binary"
	"encoding/json"
	"errors"
	"io"
	"net"
	"net/http"
	"sync"
	"time"

	whatsmeow "github.com/polymorfa/hypermeow"
	"github.com/polymorfa/hypermeow/types"
	waevents "github.com/polymorfa/hypermeow/types/events"
	"github.com/purpshell/meowcaller"
)

// Frames of the /call-media stream: a type, a length (4 bytes, big endian) and the data.
const (
	frameSound    = 1 // both ways: PCM, 16 kHz, mono, 16 bit little endian, 60 ms
	frameVideo    = 2 // both ways: one H.264 picture, Annex B
	frameKey      = 3 // to the app: send a complete picture now
	frameAlive    = 4 // to the engine: nothing, the app is still there
	frameRotation = 5 // both ways: one byte, clockwise quarter turns to show the video upright
	frameCamera   = 6 // to the app: one byte, 1 when the other side's camera is on, 2 when it asks to add video

	maxFrame = 1 << 20
	// Sound waiting to be sent. More than this is delay the other side would hear for the rest of the call.
	maxWaiting = 4
	ringLimit  = 90 * time.Second
)

// callManager holds the one call this device can have.
type callManager struct {
	e  *engine
	wa *whatsmeow.Client
	mc *meowcaller.Client

	mu   sync.Mutex
	call *call
}

type call struct {
	m     *callManager
	c     *meowcaller.Call
	voice chan []float32

	mu       sync.Mutex
	row      callRow
	accepted bool
	muted    bool
	turns    byte
	ringing  *time.Timer
	media    *mediaStream
}

func newCallManager(e *engine, wa *whatsmeow.Client, mc *meowcaller.Client) *callManager {
	m := &callManager{e: e, wa: wa, mc: mc}
	mc.OnIncomingCall(m.incoming)
	return m
}

func (r *callRow) over() bool {
	return r.State != "calling" && r.State != "ringing" && r.State != "connecting" && r.State != "active"
}

func (m *callManager) current() *call {
	m.mu.Lock()
	defer m.mu.Unlock()
	return m.call
}

// event logs calls the call library does not offer: those that ended before this device was online.
func (m *callManager) event(raw any) {
	switch ev := raw.(type) {
	case *waevents.CallOffer:
		if !ev.GroupJID.IsEmpty() || ev.Data == nil {
			return
		}
		from := ev.CallCreator
		if from.IsEmpty() {
			from = ev.From
		}
		peer := m.e.person(from, ev.CallCreatorAlt)
		_, video := ev.Data.GetOptionalChildByTag("video")
		err := m.e.db.logCall(callRow{ID: ev.CallID, JID: peer.String(), Name: m.e.name(peer), Video: video,
			Time: ev.Timestamp.Unix(), State: "missed", Direction: "incoming"})
		if err != nil {
			m.e.log.Warn().Err(err).Msg("call not logged")
		}
	case *waevents.CallTerminate:
		if ev.Reason == "accepted_elsewhere" {
			_, _ = m.e.db.Exec(`UPDATE calls SET state='answered_elsewhere',reason=?,ended=? WHERE id=? AND state='missed'`,
				ev.Reason, ev.Timestamp.Unix(), ev.CallID)
		}
	}
}

func (m *callManager) incoming(c *meowcaller.Call) {
	peer := m.e.person(c.Peer())
	k := m.adopt(c, callRow{ID: c.ID(), JID: peer.String(), Name: m.e.name(peer), Video: c.IsVideo(), Time: now(),
		State: "ringing", Direction: "incoming"})
	if k == nil {
		return // Already in a call: the other devices go on ringing.
	}
	b, _ := json.Marshal(map[string]any{"id": k.row.ID, "chat": k.row.JID, "name": k.row.Name, "video": k.row.Video,
		"ts": k.row.Time, "answerable": true})
	m.e.out.line("CALL_EVENT " + string(b))
}

// adopt makes c the current call, or returns nil when there is one already.
func (m *callManager) adopt(c *meowcaller.Call, row callRow) *call {
	k := &call{m: m, c: c, row: row, voice: make(chan []float32, maxWaiting)}
	m.mu.Lock()
	if old := m.call; old != nil {
		if s := old.snapshot(); !s.over() {
			m.mu.Unlock()
			return nil
		}
	}
	m.call = k
	m.mu.Unlock()
	k.save()
	c.Play(k)
	c.Receive(meowcaller.SinkFunc(k.heard))
	c.ReceiveVideo(k)
	c.OnVideoKeyframeRequest(func() { k.send(frameKey, nil) })
	c.OnVideoState(func(s meowcaller.VideoState) {
		// Its orientation is how the phone is held, not how the picture must be turned: that comes with the pictures.
		state := byte(0)
		if s.Upgrade {
			state = 2
			// Seeing the other side costs nothing: the own camera stays off until the user turns it on.
			go func() {
				if err := c.AcceptVideo(); err != nil {
					m.e.log.Warn().Err(err).Msg("video not accepted")
				}
			}()
		} else if s.Active {
			state = 1
		}
		k.send(frameCamera, []byte{state})
	})
	c.OnPeerAccept(func() {
		k.mu.Lock()
		k.accepted = true
		k.mu.Unlock()
		k.phase(c.State())
		k.send(frameKey, nil)
	})
	c.OnStateChange(k.phase)
	c.OnEnd(func(reason string) { k.finish(reason) })
	k.mu.Lock()
	k.ringing = time.AfterFunc(ringLimit, func() {
		if s := k.snapshot(); s.Connected == 0 && !s.over() {
			k.stop("timeout")
		}
	})
	k.mu.Unlock()
	return k
}

func (m *callManager) start(ctx context.Context, jid string, video bool) (*call, error) {
	peer, err := types.ParseJID(jid)
	if err != nil || peer.Server != types.DefaultUserServer && peer.Server != types.HiddenUserServer {
		return nil, errors.New("not a person")
	}
	if k := m.current(); k != nil {
		if s := k.snapshot(); !s.over() {
			return nil, errors.New("already in a call")
		}
	}
	c, err := m.mc.CallWithOptions(ctx, peer.String(), meowcaller.CallOptions{Video: video})
	if err != nil {
		return nil, err
	}
	peer = m.e.person(peer)
	k := m.adopt(c, callRow{ID: c.ID(), JID: peer.String(), Name: m.e.name(peer), Video: video, Time: now(),
		State: "calling", Direction: "outgoing"})
	if k == nil {
		_ = c.Hangup()
		return nil, errors.New("already in a call")
	}
	k.phase(c.State())
	return k, nil
}

func (m *callManager) hangUpAll() {
	if k := m.current(); k != nil {
		k.stop("local_hangup")
	}
}

// ---- one call -------------------------------------------------------------------------------------------------

func (k *call) snapshot() callRow {
	k.mu.Lock()
	defer k.mu.Unlock()
	return k.row
}

func (k *call) save() {
	if err := k.m.e.db.saveCall(k.snapshot()); err != nil {
		k.m.e.log.Warn().Err(err).Msg("call not stored")
	}
}

// phase follows the library. Its media runs before the other side answers, so "active" waits for the answer.
func (k *call) phase(p meowcaller.CallPhase) {
	k.mu.Lock()
	if k.row.over() {
		k.mu.Unlock()
		return
	}
	old := k.row.State
	switch p {
	case meowcaller.CallPhaseRinging:
		k.row.State = "ringing"
	case meowcaller.CallPhaseConnecting:
		k.row.State = "connecting"
	case meowcaller.CallPhaseActive:
		k.row.State = "active"
		if k.row.Direction == "outgoing" && !k.accepted {
			k.row.State = "connecting"
		} else if k.row.Connected == 0 {
			k.row.Connected = now()
		}
	}
	changed := k.row.State != old
	k.mu.Unlock()
	if changed {
		k.save()
		k.publish()
	}
}

func (k *call) publish() {
	b, _ := json.Marshal(k.status())
	k.m.e.out.line("CALL_UPDATE " + string(b))
}

func (k *call) status() map[string]any {
	s := k.snapshot()
	k.mu.Lock()
	accepted, muted := k.accepted, k.muted
	k.mu.Unlock()
	return map[string]any{"id": s.ID, "chat": s.JID, "jid": s.JID, "name": s.Name, "video": k.c.IsVideo(),
		"sendingVideo": k.c.IsSendingVideo(), "receivingVideo": k.c.IsReceivingVideo(), "ts": s.Time, "state": s.State,
		"direction": s.Direction, "connected": s.Connected, "ended": s.Ended, "reason": s.Reason, "accepted": accepted,
		"muted": muted}
}

func (k *call) finish(reason string) {
	k.mu.Lock()
	if k.row.over() {
		k.mu.Unlock()
		return
	}
	switch {
	case reason == "accepted_elsewhere":
		k.row.State = "answered_elsewhere"
	case k.row.Connected == 0 && k.row.Direction == "incoming" && reason != "local_reject":
		k.row.State = "missed"
	case reason == "rejected" || reason == "local_reject":
		k.row.State = "declined"
	default:
		k.row.State = "ended"
	}
	k.row.Reason, k.row.Ended = reason, now()
	if k.ringing != nil {
		k.ringing.Stop()
	}
	media := k.media
	k.media = nil
	k.mu.Unlock()
	k.save()
	k.publish()
	if media != nil {
		media.close()
	}
}

// stop ends the call from this side.
func (k *call) stop(reason string) {
	s := k.snapshot()
	if s.over() {
		return
	}
	var err error
	if reason == "local_reject" {
		k.finish(reason) // First: the library reports its own word for it.
		err = k.c.Reject()
	} else {
		k.finish(reason)
		err = k.c.Hangup()
	}
	if err != nil {
		k.m.e.log.Warn().Err(err).Msg("the other side may not know the call is over")
	}
}

func (k *call) act(action string, value bool) error {
	switch action {
	case "answer":
		s := k.snapshot()
		if s.Direction != "incoming" || s.State != "ringing" {
			return errors.New("nothing to answer")
		}
		if err := k.c.Answer(); err != nil {
			k.finish("answer_failed")
			return err
		}
		k.mu.Lock()
		k.accepted = true
		k.mu.Unlock()
		k.phase(k.c.State())
		if k.c.IsSendingVideo() { // A video call starts with both cameras on; this one waits for its user.
			if err := k.c.SetVideoEnabled(false); err != nil {
				k.m.e.log.Warn().Err(err).Msg("camera not announced as off")
			}
		}
		return nil
	case "reject":
		k.stop("local_reject")
	case "hangup":
		k.stop("local_hangup")
	case "mute":
		k.mu.Lock()
		k.muted = value
		k.mu.Unlock()
		return k.c.SetMuted(value)
	case "video": // The own camera. In a call that has video it goes on and off; otherwise it asks to add video.
		switch {
		case value == k.c.IsSendingVideo():
			return nil
		case k.c.IsReceivingVideo():
			err := k.c.SetVideoEnabled(value)
			if err == nil && value {
				k.send(frameKey, nil) // The other side sees nothing before a complete picture.
			}
			return err
		case value:
			return k.c.StartVideo()
		default:
			return k.c.StopVideo()
		}
	default:
		return errors.New("unknown action")
	}
	return nil
}

// ReadFrame gives the call library 60 ms of the microphone. It asks at an even pace, so it never waits here.
func (k *call) ReadFrame() ([]float32, error) {
	select {
	case f := <-k.voice:
		return f, nil
	default:
		return make([]float32, meowcaller.FrameSamples), nil
	}
}

func (k *call) said(pcm []byte) {
	for len(pcm) >= meowcaller.FrameSamples*2 {
		f := make([]float32, meowcaller.FrameSamples)
		for i := range f {
			f[i] = float32(int16(binary.LittleEndian.Uint16(pcm[2*i:]))) / 32768
		}
		pcm = pcm[meowcaller.FrameSamples*2:]
		for {
			select {
			case k.voice <- f:
			default:
				select {
				case <-k.voice: // Too much waits: the oldest goes.
				default:
				}
				continue
			}
			break
		}
	}
}

func (k *call) heard(f []float32) {
	pcm := make([]byte, 2*len(f))
	for i, v := range f {
		binary.LittleEndian.PutUint16(pcm[2*i:], uint16(int16(max(-32768, min(32767, v*32767)))))
	}
	k.send(frameSound, pcm)
}

// WriteVideo and Close make the call a sink for the other side's video.
func (k *call) WriteVideo(picture []byte) error {
	k.send(frameVideo, append([]byte(nil), picture...))
	return nil
}

func (k *call) Close() error { return nil }

// SetOrientation is told with the pictures how they are turned; the app knows how to show them upright.
func (k *call) SetOrientation(turns int) {
	k.mu.Lock()
	k.turns = byte(turns & 3)
	k.mu.Unlock()
	k.send(frameRotation, []byte{byte(turns & 3)})
}

func (k *call) send(kind byte, data []byte) {
	k.mu.Lock()
	s := k.media
	k.mu.Unlock()
	if s != nil {
		s.put(kind, data)
	}
}

// ---- sound and video to and from the app ----------------------------------------------------------------------

type mediaStream struct {
	conn net.Conn
	out  chan []byte
	// The app asked for video. One that did not gets sound only: it may refuse frames as large as a picture.
	video bool
	done  chan struct{}
	once  sync.Once
	// Pictures build on each other: after a dropped one they are useless until the next complete one.
	mu   sync.Mutex
	lost bool
}

func (s *mediaStream) put(kind byte, data []byte) {
	if kind != frameSound && !s.video {
		return
	}
	if kind == frameVideo {
		s.mu.Lock()
		if s.lost && !completePicture(data) {
			s.mu.Unlock()
			return
		}
		s.lost = false
		s.mu.Unlock()
	}
	b := make([]byte, 5+len(data))
	b[0] = kind
	binary.BigEndian.PutUint32(b[1:], uint32(len(data)))
	copy(b[5:], data)
	select {
	case s.out <- b:
	default:
		if kind == frameVideo {
			s.mu.Lock()
			s.lost = true
			s.mu.Unlock()
		}
	}
}

func (s *mediaStream) close() {
	s.once.Do(func() {
		close(s.done)
		_ = s.conn.Close()
	})
}

// completePicture finds an IDR slice or the parameters that precede one.
func completePicture(b []byte) bool {
	for i := 0; i+3 < len(b); i++ {
		if b[i] == 0 && b[i+1] == 0 && b[i+2] == 1 {
			if t := b[i+3] & 31; t == 5 || t == 7 {
				return true
			}
			i += 2
		}
	}
	return false
}

func (m *callManager) serveMedia(w http.ResponseWriter, r *http.Request) {
	k := m.current()
	if k == nil || k.snapshot().ID != r.URL.Query().Get("id") {
		http.Error(w, "no such call", http.StatusNotFound)
		return
	}
	if s := k.snapshot(); s.over() {
		http.Error(w, "the call is over", http.StatusGone)
		return
	}
	h, ok := w.(http.Hijacker)
	if !ok {
		http.Error(w, "no stream", http.StatusInternalServerError)
		return
	}
	conn, rw, err := h.Hijack()
	if err != nil {
		return
	}
	_ = conn.SetDeadline(time.Time{})
	s := &mediaStream{conn: conn, out: make(chan []byte, 64), done: make(chan struct{}),
		video: r.URL.Query().Get("video") == "1"}
	defer s.close()
	if _, err = io.WriteString(conn, "HTTP/1.1 101 Switching Protocols\r\nConnection: Upgrade\r\nUpgrade: ple-call\r\n\r\n"); err != nil {
		return
	}
	k.mu.Lock()
	old := k.media
	k.media = s
	k.mu.Unlock()
	if old != nil {
		old.close()
	}
	defer func() {
		k.mu.Lock()
		if k.media == s {
			k.media = nil
		}
		k.mu.Unlock()
	}()
	go s.write()
	k.mu.Lock()
	turns := k.turns
	k.mu.Unlock()
	s.put(frameRotation, []byte{turns}) // It may have been said before the app connected.
	if err = k.read(rw.Reader, conn); err != nil && !errors.Is(err, net.ErrClosed) {
		m.e.log.Info().Err(err).Msg("call stream closed")
	}
}

func (s *mediaStream) write() {
	defer s.close()
	for {
		select {
		case b := <-s.out:
			_ = s.conn.SetWriteDeadline(time.Now().Add(5 * time.Second))
			if _, err := s.conn.Write(b); err != nil {
				return
			}
		case <-s.done:
			return
		}
	}
}

func (k *call) read(r *bufio.Reader, conn net.Conn) error {
	var head [5]byte
	var last time.Time
	for {
		// The app says something every two seconds at least; when it is gone the call must not go on without it.
		_ = conn.SetReadDeadline(time.Now().Add(15 * time.Second))
		if _, err := io.ReadFull(r, head[:]); err != nil {
			return err
		}
		n := binary.BigEndian.Uint32(head[1:])
		if n > maxFrame {
			return errors.New("frame too large")
		}
		data := make([]byte, n)
		if _, err := io.ReadFull(r, data); err != nil {
			return err
		}
		switch head[0] {
		case frameSound:
			k.said(data)
		case frameVideo:
			if !k.c.IsSendingVideo() || n == 0 {
				continue
			}
			t, step := time.Now(), time.Second/15
			if !last.IsZero() {
				step = max(time.Second/60, min(time.Second/2, t.Sub(last)))
			}
			last = t
			if err := k.c.SendVideoWithDuration(data, step); err != nil {
				k.m.e.log.Debug().Err(err).Msg("picture not sent")
			}
		case frameRotation:
			if n == 1 {
				_ = k.c.SetVideoOrientation(int(data[0] & 3))
			}
		}
	}
}
