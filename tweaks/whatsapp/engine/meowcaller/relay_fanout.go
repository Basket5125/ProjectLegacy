package meowcaller

// PLE addition, not part of upstream meowcaller.

import (
	"context"
	"crypto/rand"
	"net"
	"sync"
	"time"

	"github.com/purpshell/meowcaller/relay"
	"github.com/purpshell/meowcaller/rtp"
	"github.com/purpshell/meowcaller/stun"
	"github.com/rs/zerolog"
)

// maxExtraRelays bounds how many relays an inbound call is awaited on besides the preferred one.
const maxExtraRelays = 5

// relayFanout is the relay channel of an inbound 1:1 call. The caller's media arrives on the relay the caller chose,
// which the callee is not told: a callee on another relay is heard but hears nothing. So the call is allocated on every
// relay of the offer. All of them get our audio, since a relay passes nothing on before it has seen our stream; the
// first one that delivers media is kept beside the preferred one and the others are closed.
type relayFanout struct {
	primary relayChannel
	log     zerolog.Logger
	in      chan []byte
	done    chan struct{}
	once    sync.Once

	mu      sync.Mutex
	err     error
	extras  map[relayChannel]string
	settled bool
}

func newRelayFanout(primary relayChannel, log zerolog.Logger) *relayFanout {
	f := &relayFanout{primary: primary, log: log, in: make(chan []byte, 256), done: make(chan struct{}),
		extras: make(map[relayChannel]string)}
	go func() {
		err := f.read(primary, nil)
		f.mu.Lock()
		f.err = err
		f.mu.Unlock()
		_ = f.Close()
	}()
	return f
}

// add starts receiving from another relay; it reports whether the relay is still wanted.
func (f *relayFanout) add(ch relayChannel, name string, state *groupRelayAllocateState) bool {
	f.mu.Lock()
	select {
	case <-f.done:
		f.mu.Unlock()
		return false
	default:
	}
	if f.settled {
		f.mu.Unlock()
		return false
	}
	f.extras[ch] = name
	f.mu.Unlock()
	go func() {
		_ = f.read(ch, state)
		f.drop(ch)
	}()
	return true
}

func (f *relayFanout) drop(ch relayChannel) {
	f.mu.Lock()
	_, known := f.extras[ch]
	delete(f.extras, ch)
	f.mu.Unlock()
	if known {
		_ = ch.Close()
	}
}

func (f *relayFanout) has(ch relayChannel) bool {
	f.mu.Lock()
	defer f.mu.Unlock()
	_, ok := f.extras[ch]
	return ok
}

// read passes on what ch delivers. An extra relay (state is set) has its own allocation, so its STUN is answered here.
func (f *relayFanout) read(ch relayChannel, state *groupRelayAllocateState) error {
	buf := make([]byte, 1500)
	for {
		n, err := ch.Recv(buf)
		if err != nil {
			return err
		}
		packet := append([]byte(nil), buf[:n]...)
		kind := relay.ClassifyRelayPacket(packet)
		if state != nil && kind != relay.RelayPacketRtp && kind != relay.RelayPacketRtcp {
			_, _, err = state.SendBindingSuccess(packet, func(b []byte) error {
				_, sendErr := ch.Send(b)
				return sendErr
			})
			if err != nil {
				return err
			}
			continue
		}
		if kind == relay.RelayPacketRtp {
			f.settle(ch)
		}
		select {
		case f.in <- packet:
		case <-f.done:
			return net.ErrClosed
		}
	}
}

// settle keeps only the relays the call needs, once media has arrived from one of them.
func (f *relayFanout) settle(from relayChannel) {
	f.mu.Lock()
	if f.settled {
		f.mu.Unlock()
		return
	}
	f.settled = true
	name, extra := f.extras[from]
	var idle []relayChannel
	for ch := range f.extras {
		if ch != from {
			idle = append(idle, ch)
			delete(f.extras, ch)
		}
	}
	f.mu.Unlock()
	f.log.Info().Bool("preferred_relay", !extra).Str("other_relay", name).Msg("inbound media found")
	for _, ch := range idle {
		_ = ch.Close()
	}
}

func (f *relayFanout) Send(packet []byte) (int, error) {
	n, err := f.primary.Send(packet)
	if header, ok := rtp.ParseRtpHeader(packet); !ok || header.PayloadType == rtp.RtpPayloadTypeH264 ||
		relay.ClassifyRelayPacket(packet) != relay.RelayPacketRtp {
		return n, err
	}
	f.mu.Lock()
	extras := make([]relayChannel, 0, len(f.extras))
	for ch := range f.extras {
		extras = append(extras, ch)
	}
	f.mu.Unlock()
	for _, ch := range extras {
		_, _ = ch.Send(packet)
	}
	return n, err
}

func (f *relayFanout) Recv(buf []byte) (int, error) {
	select {
	case packet := <-f.in:
		return copy(buf, packet), nil
	case <-f.done:
		f.mu.Lock()
		defer f.mu.Unlock()
		if f.err != nil {
			return 0, f.err
		}
		return 0, net.ErrClosed
	}
}

func (f *relayFanout) BufferedAmount() uint64 { return f.primary.BufferedAmount() }

func (f *relayFanout) Close() error {
	var err error
	f.once.Do(func() {
		close(f.done)
		f.mu.Lock()
		extras := f.extras
		f.extras = make(map[relayChannel]string)
		f.mu.Unlock()
		for ch := range extras {
			_ = ch.Close()
		}
		err = f.primary.Close()
	})
	return err
}

// extraRelayEndpoints lists the offer's other relays, each address once.
func extraRelayEndpoints(rd *relayData, preferred *relayEndpoint) []*relayEndpoint {
	seen := make(map[relayAddress]bool)
	if preferred != nil && len(preferred.addresses) > 0 {
		seen[preferred.addresses[0]] = true
	}
	var out []*relayEndpoint
	for i := range rd.endpoints {
		ep := &rd.endpoints[i]
		if len(ep.addresses) == 0 || seen[ep.addresses[0]] || len(out) == maxExtraRelays {
			continue
		}
		seen[ep.addresses[0]] = true
		out = append(out, ep)
	}
	return out
}

// joinExtraRelays allocates the call on the offer's other relays, all at once and without holding up the call.
func (e *engine) joinExtraRelays(ctx context.Context, f *relayFanout, rd *relayData, preferred *relayEndpoint, streamSsrcs [9]uint32, hbhFEC [2]uint32) {
	for _, ep := range extraRelayEndpoints(rd, preferred) {
		go func() {
			ch, allocate, err := e.connectAndAllocateAt(ctx, rd, ep, streamSsrcs)
			if err != nil {
				e.c.log.Info().Err(err).Str("relay_name", ep.relayName).Msg("other relay not joined")
				return
			}
			state := newGroupRelayAllocateStateWithHBHFEC(allocate, rd.relayKeyASCII, hbhFEC)
			if !f.add(ch, ep.relayName, state) {
				_ = ch.Close()
				return
			}
			t := time.NewTicker(time.Second)
			defer t.Stop()
			for first := true; f.has(ch); first = false {
				var tx [12]byte
				_, _ = rand.Read(tx[:])
				ping := stun.BuildWhatsappPing(tx, e.c.log)
				if !first {
					_ = state.SendCurrent(func(b []byte) error {
						_, sendErr := ch.Send(b)
						return sendErr
					})
				}
				if _, err = ch.Send(ping[:]); err != nil {
					f.drop(ch)
					return
				}
				select {
				case <-ctx.Done():
					f.drop(ch)
					return
				case <-t.C:
				}
			}
		}()
	}
}
