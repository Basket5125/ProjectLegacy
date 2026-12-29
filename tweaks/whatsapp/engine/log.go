package main

import (
	"os"
	"regexp"
	"sync"
)

const maxLog = 512 << 10

// logFile keeps what the engine did, for the next time something went wrong. Numbers that may be phone numbers or
// accounts are left out, and it starts anew when it is full.
type logFile struct {
	mu   sync.Mutex
	f    *os.File
	size int
}

func openLog(path string) *logFile {
	f, err := os.OpenFile(path, os.O_CREATE|os.O_WRONLY|os.O_APPEND, 0o600)
	if err != nil {
		return &logFile{}
	}
	l := &logFile{f: f}
	if s, err := f.Stat(); err == nil {
		l.size = int(s.Size())
	}
	return l
}

var longNumber = regexp.MustCompile(`\d{8,}`)

func (l *logFile) Write(p []byte) (int, error) {
	l.mu.Lock()
	defer l.mu.Unlock()
	if l.f == nil {
		return len(p), nil
	}
	if l.size > maxLog {
		if l.f.Truncate(0) == nil {
			l.size = 0
		}
	}
	n, _ := l.f.Write(longNumber.ReplaceAll(p, []byte("N")))
	l.size += n
	return len(p), nil // A full disk must not stop the engine.
}
