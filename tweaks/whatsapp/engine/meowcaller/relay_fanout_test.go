package meowcaller

import (
	"net"
	"testing"
	"time"

	"github.com/purpshell/meowcaller/rtp"
	"github.com/rs/zerolog"
)

type fakeRelay struct {
	in     chan []byte
	sent   chan []byte
	closed chan struct{}
}

func newFakeRelay() *fakeRelay {
	return &fakeRelay{make(chan []byte, 8), make(chan []byte, 8), make(chan struct{})}
}
func (r *fakeRelay) Send(p []byte) (int, error) { r.sent <- p; return len(p), nil }
func (r *fakeRelay) Recv(b []byte) (int, error) {
	select {
	case p := <-r.in:
		return copy(b, p), nil
	case <-r.closed:
		return 0, net.ErrClosed
	}
}
func (r *fakeRelay) BufferedAmount() uint64 { return 0 }
func (r *fakeRelay) Close() error           { close(r.closed); return nil }

func isClosed(r *fakeRelay) bool {
	select {
	case <-r.closed:
		return true
	case <-time.After(200 * time.Millisecond):
		return false
	}
}

func TestInboundMediaIsFoundOnAnotherRelay(t *testing.T) {
	preferred, right, idle := newFakeRelay(), newFakeRelay(), newFakeRelay()
	f := newRelayFanout(preferred, zerolog.Nop())
	state := newGroupRelayAllocateStateWithHBHFEC(nil, []byte("key"), [2]uint32{})
	if !f.add(right, "right", state) || !f.add(idle, "idle", state) {
		t.Fatal("relay refused")
	}
	stream := rtp.NewVideoRtpStream(7, 100)
	header := stream.NextPacket(true, 0)
	video := append(rtp.EncodeRtpHeader(&header), make([]byte, 40)...)
	header.PayloadType = 120
	audio := append(rtp.EncodeRtpHeader(&header), make([]byte, 40)...)

	_, _ = f.Send(audio)
	_, _ = f.Send(video)
	if len(preferred.sent) != 2 || len(right.sent) != 1 || len(idle.sent) != 1 {
		t.Fatal("audio goes to every relay, video to one:", len(preferred.sent), len(right.sent), len(idle.sent))
	}
	right.in <- audio
	buf := make([]byte, 1500)
	if n, err := f.Recv(buf); err != nil || n != len(audio) {
		t.Fatal(n, err)
	}
	if !isClosed(idle) || isClosed(right) || isClosed(preferred) {
		t.Fatal("only the relay without media is closed")
	}
	if f.add(newFakeRelay(), "late", state) {
		t.Fatal("a relay joined after the media was found")
	}
	_ = f.Close()
	if _, err := f.Recv(buf); err == nil || !isClosed(right) || !isClosed(preferred) {
		t.Fatal("not closed")
	}
}

func TestExtraRelaysAreEachAddressOnce(t *testing.T) {
	at := func(ip string, fna bool) relayEndpoint {
		return relayEndpoint{relayName: ip, isFNA: fna, addresses: []relayAddress{{ipv4: ip, port: 3478}}}
	}
	rd := &relayData{endpoints: []relayEndpoint{at("1.1.1.1", false), at("2.2.2.2", true), at("1.1.1.1", false), at("3.3.3.3", false)}}
	got := extraRelayEndpoints(rd, getMediaRelayEndpoint(rd, true))
	if len(got) != 2 || got[0].relayName != "1.1.1.1" || got[1].relayName != "3.3.3.3" {
		t.Fatal(got)
	}
}
