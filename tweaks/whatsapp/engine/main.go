// Command ple-engine is the linked WhatsApp device behind the net.ple.whatsapp tweak. It keeps the session and the
// messages, and serves them to the tweak over HTTP on 127.0.0.1. Lines on standard output announce what happened:
// ENGINE_READY, NEW_MESSAGE, CALL_EVENT and CALL_UPDATE; everything else goes to standard error.
package main

import (
	"context"
	"flag"
	"fmt"
	"net"
	"net/http"
	"os"
	"os/signal"
	"path/filepath"
	"strings"
	"sync"
	"sync/atomic"
	"syscall"
	"time"

	"github.com/rs/zerolog"
)

func main() {
	data := flag.String("data", ".", "folder of session.db and messages.db")
	listen := flag.String("listen", "127.0.0.1:0", "address of the local API")
	dns := flag.String("dns", "", "DNS servers, host:port, separated by commas")
	verbose := flag.Bool("verbose", false, "log more; the log may then hold phone numbers")
	flag.Parse()
	token := os.Getenv("PLE_ENGINE_TOKEN")
	if token == "" {
		token = os.Getenv("LEGACYCHAT_TOKEN") // The name the tweak has always passed.
	}
	os.Unsetenv("PLE_ENGINE_TOKEN")
	os.Unsetenv("LEGACYCHAT_TOKEN")
	level := zerolog.WarnLevel
	if *verbose {
		level = zerolog.InfoLevel
	}
	syscall.Umask(0o077)
	log := zerolog.New(zerolog.MultiLevelWriter(
		zerolog.ConsoleWriter{Out: os.Stderr, NoColor: true, TimeFormat: "15:04:05"},
		zerolog.ConsoleWriter{Out: openLog(filepath.Join(*data, "engine.log")), NoColor: true, TimeFormat: "01-02 15:04:05"},
	)).Level(level).With().Timestamp().Logger()
	if err := run(*data, *listen, *dns, token, log); err != nil {
		log.Fatal().Err(err).Msg("engine stopped")
	}
}

func run(data, listen, dns, token string, log zerolog.Logger) error {
	if len(token) < 32 {
		return fmt.Errorf("no access token in the environment")
	}
	host, _, err := net.SplitHostPort(listen)
	if ip := net.ParseIP(host); err != nil || ip == nil || !ip.IsLoopback() {
		return fmt.Errorf("the API listens on this device only, not on %q", listen)
	}
	useDNS(dns)
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	db, err := openStore(filepath.Join(data, "messages.db"))
	if err != nil {
		return err
	}
	defer db.Close()
	if n, err := db.dropCopies(); err != nil {
		log.Warn().Err(err).Msg("HD copies not looked for")
	} else if n > 0 {
		log.Info().Int("messages", n).Msg("doubled photos and videos removed")
	}
	e := &engine{ctx: ctx, db: db, log: log, out: newEvents(os.Stdout), live: newLive()}
	if err = e.open(filepath.Join(data, "session.db")); err != nil {
		return err
	}
	defer e.close()

	ln, err := net.Listen("tcp", listen)
	if err != nil {
		return err
	}
	srv := &http.Server{Handler: e.handler(token), ReadHeaderTimeout: 10 * time.Second}
	go func() {
		<-ctx.Done()
		end, cancel := context.WithTimeout(context.Background(), 2*time.Second)
		defer cancel()
		_ = srv.Shutdown(end)
		_ = srv.Close()
	}()
	go e.connect()
	e.out.line("ENGINE_READY " + ln.Addr().String())
	if err = srv.Serve(ln); err != http.ErrServerClosed {
		return err
	}
	return nil
}

// useDNS replaces the resolver: old Android has no resolv.conf. Servers are tried in turn, starting with the last
// one that answered.
func useDNS(list string) {
	var servers []string
	for _, s := range strings.Split(list, ",") {
		if s = strings.TrimSpace(s); s != "" {
			servers = append(servers, s)
		}
	}
	if len(servers) == 0 {
		return
	}
	var turn atomic.Uint32
	net.DefaultResolver = &net.Resolver{PreferGo: true, Dial: func(ctx context.Context, network, _ string) (net.Conn, error) {
		// The resolver dials again when a server does not answer: each dial takes the next one.
		s := servers[int(turn.Add(1)-1)%len(servers)]
		d := net.Dialer{Timeout: 3 * time.Second}
		return d.DialContext(ctx, network, s)
	}}
}

// events writes whole lines to the tweak.
type events struct {
	mu sync.Mutex
	w  *os.File
}

func newEvents(w *os.File) *events { return &events{w: w} }

func (o *events) line(s string) {
	o.mu.Lock()
	defer o.mu.Unlock()
	_, _ = o.w.WriteString(s + "\n")
}
