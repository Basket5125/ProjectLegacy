package main

import (
	"bytes"
	"context"
	"database/sql"
	"encoding/binary"
	"errors"
	"image"
	"image/jpeg"
	_ "image/png"
	"io"
	"net"
	"net/http"
	"os"
	"strconv"
	"time"

	whatsmeow "github.com/polymorfa/hypermeow"
	"github.com/polymorfa/hypermeow/proto/waE2E"
	"github.com/polymorfa/hypermeow/types"
	"google.golang.org/protobuf/proto"
)

const maxUpload = 64 << 20

// serveFile sends the photo, video, voice note, sticker or document of a message, or only its preview.
func (e *engine) serveFile(kinds []string, preview bool) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		chat, id := r.URL.Query().Get("chat"), r.URL.Query().Get("id")
		payload, err := e.db.payload(chat, id)
		if errors.Is(err, sql.ErrNoRows) || err == nil && len(payload) == 0 {
			http.Error(w, "no such message", http.StatusNotFound)
			return
		}
		var m waE2E.Message
		if err != nil || proto.Unmarshal(payload, &m) != nil {
			http.Error(w, "message not readable", http.StatusInternalServerError)
			return
		}
		var f whatsmeow.DownloadableMessage
		var mime string
		var thumb []byte
		for _, k := range kinds {
			if f, mime, thumb = file(&m, k); f != nil {
				break
			}
		}
		if f == nil {
			http.Error(w, "no file of this kind", http.StatusNotFound)
			return
		}
		if preview {
			if len(thumb) == 0 {
				http.Error(w, "no preview", http.StatusNotFound)
				return
			}
			w.Header().Set("Content-Type", http.DetectContentType(thumb))
			_, _ = w.Write(thumb)
			return
		}
		// Through a file: a long video does not fit into the memory of an old phone.
		t, err := os.CreateTemp("", "ple-media-*")
		if err != nil {
			http.Error(w, "no space", http.StatusInternalServerError)
			return
		}
		defer os.Remove(t.Name())
		defer t.Close()
		ctx, cancel := context.WithTimeout(r.Context(), 2*time.Minute)
		defer cancel()
		if err = e.client().DownloadToFile(ctx, f, t); err != nil {
			code := http.StatusBadGateway
			if errors.Is(err, whatsmeow.ErrMediaDownloadFailedWith403) || errors.Is(err, whatsmeow.ErrMediaDownloadFailedWith404) ||
				errors.Is(err, whatsmeow.ErrMediaDownloadFailedWith410) {
				code = http.StatusNotFound // WhatsApp's servers keep files for some weeks only.
			}
			http.Error(w, "file not downloaded", code)
			return
		}
		size, err := t.Seek(0, io.SeekEnd)
		if err == nil {
			_, err = t.Seek(0, io.SeekStart)
		}
		if err != nil {
			http.Error(w, "file not readable", http.StatusInternalServerError)
			return
		}
		if mime == "" {
			mime = "application/octet-stream"
		}
		w.Header().Set("Content-Type", mime)
		w.Header().Set("Content-Length", strconv.FormatInt(size, 10))
		_, _ = io.Copy(w, t)
	}
}

// avatar returns a profile picture, nil when there is none. Both answers are remembered for a day.
func (e *engine) avatar(ctx context.Context, jid types.JID) ([]byte, string, error) {
	e.avatarM.Lock() // One at a time: a chat list asks for all of them at once.
	defer e.avatarM.Unlock()
	key := jid.String()
	var data []byte
	var mime string
	var expires int64
	err := e.db.QueryRow(`SELECT data,mime,expires FROM avatars WHERE jid=?`, key).Scan(&data, &mime, &expires)
	known := err == nil
	if known && expires > now() {
		return data, mime, nil
	}
	old, oldMime := data, mime
	info, err := e.client().GetProfilePictureInfo(ctx, jid, &whatsmeow.GetProfilePictureParams{})
	data, mime = nil, ""
	switch {
	case errors.Is(err, whatsmeow.ErrProfilePictureNotSet), errors.Is(err, whatsmeow.ErrProfilePictureUnauthorized), err == nil && info == nil:
	case err == nil:
		data, err = fetch(ctx, info.URL)
		mime = http.DetectContentType(data)
	}
	if err != nil && !errors.Is(err, whatsmeow.ErrProfilePictureNotSet) && !errors.Is(err, whatsmeow.ErrProfilePictureUnauthorized) {
		if known {
			return old, oldMime, nil
		}
		return nil, "", err
	}
	_, err = e.db.Exec(`INSERT OR REPLACE INTO avatars(jid,data,mime,expires) VALUES(?,?,?,?)`, key, data, mime, now()+86400)
	return data, mime, err
}

func fetch(ctx context.Context, url string) ([]byte, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
	if err != nil {
		return nil, err
	}
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return nil, errors.New("picture: " + resp.Status)
	}
	return io.ReadAll(io.LimitReader(resp.Body, 4<<20))
}

// outgoing builds the message for a file of the given kind.
// mediaStall is how long a file transfer may stand still before it counts as dead.
const mediaStall = 20 * time.Second

// mediaClient opens a new connection for every file. A phone's Wi-Fi sleeps, and a file sent over a connection that
// died meanwhile hangs for minutes: nobody answers and nothing fails.
func mediaClient(stall time.Duration) *http.Client {
	d := &net.Dialer{Timeout: 10 * time.Second}
	return &http.Client{Transport: &http.Transport{
		Proxy:               http.ProxyFromEnvironment,
		DisableKeepAlives:   true,
		TLSHandshakeTimeout: 10 * time.Second,
		DialContext: func(ctx context.Context, network, addr string) (net.Conn, error) {
			c, err := d.DialContext(ctx, network, addr)
			if err != nil {
				return nil, err
			}
			return stallConn{c, stall}, nil
		},
	}}
}

// stallConn fails when nothing moves for a while, however long the whole transfer takes.
type stallConn struct {
	net.Conn
	stall time.Duration
}

func (c stallConn) Read(b []byte) (int, error) {
	_ = c.SetReadDeadline(time.Now().Add(c.stall))
	return c.Conn.Read(b)
}

func (c stallConn) Write(b []byte) (int, error) {
	_ = c.SetDeadline(time.Now().Add(c.stall)) // The answer is awaited from the start of an upload.
	return c.Conn.Write(b)
}

// tries runs f again after a failure, as long as there is time.
func tries(ctx context.Context, n int, f func() error) error {
	for i := 1; ; i++ {
		err := f()
		if err == nil || i == n || ctx.Err() != nil {
			return err
		}
	}
}

func (e *engine) outgoing(ctx context.Context, kind string, data []byte, caption string, seconds uint32) (*waE2E.Message, error) {
	upload := func(t whatsmeow.MediaType) (u whatsmeow.UploadResponse, err error) {
		err = tries(ctx, 3, func() (err error) {
			if u, err = e.client().Upload(ctx, data, t); err != nil {
				e.log.Info().Err(err).Msg("upload failed")
			}
			return err
		})
		return u, err
	}
	switch kind {
	case "photo":
		size, _, err := image.DecodeConfig(bytes.NewReader(data))
		if err != nil {
			return nil, errors.New("not a picture")
		}
		small := make(chan []byte, 1)
		go func() { small <- thumbnail(data, 100) }()
		u, err := upload(whatsmeow.MediaImage)
		if err != nil {
			return nil, err
		}
		return &waE2E.Message{ImageMessage: &waE2E.ImageMessage{URL: &u.URL, DirectPath: &u.DirectPath, MediaKey: u.MediaKey,
			FileEncSHA256: u.FileEncSHA256, FileSHA256: u.FileSHA256, FileLength: &u.FileLength, Mimetype: proto.String(http.DetectContentType(data)),
			Width: proto.Uint32(uint32(size.Width)), Height: proto.Uint32(uint32(size.Height)), JPEGThumbnail: <-small,
			Caption: optional(caption)}}, nil
	case "video":
		u, err := upload(whatsmeow.MediaVideo)
		if err != nil {
			return nil, err
		}
		length, width, height := mp4Info(data)
		return &waE2E.Message{VideoMessage: &waE2E.VideoMessage{URL: &u.URL, DirectPath: &u.DirectPath, MediaKey: u.MediaKey,
			FileEncSHA256: u.FileEncSHA256, FileSHA256: u.FileSHA256, FileLength: &u.FileLength, Mimetype: proto.String("video/mp4"),
			Seconds: positive(max(length, seconds)), Width: positive(width), Height: positive(height), Caption: optional(caption)}}, nil
	case "audio":
		u, err := upload(whatsmeow.MediaAudio)
		if err != nil {
			return nil, err
		}
		mime := "audio/mp4"
		if bytes.HasPrefix(data, []byte("OggS")) {
			mime = "audio/ogg; codecs=opus"
		}
		return &waE2E.Message{AudioMessage: &waE2E.AudioMessage{URL: &u.URL, DirectPath: &u.DirectPath, MediaKey: u.MediaKey,
			FileEncSHA256: u.FileEncSHA256, FileSHA256: u.FileSHA256, FileLength: &u.FileLength, Mimetype: &mime,
			Seconds: positive(seconds), PTT: proto.Bool(true)}}, nil
	case "mention-proto": // A finished message; the tweak knows whom a mention means.
		var m waE2E.Message
		if err := proto.Unmarshal(data, &m); err != nil || m.ExtendedTextMessage == nil {
			return nil, errors.New("not a text message")
		}
		return &waE2E.Message{ExtendedTextMessage: m.ExtendedTextMessage}, nil
	}
	return nil, errors.New("unknown kind")
}

func optional(s string) *string {
	if s == "" {
		return nil
	}
	return &s
}

func positive(n uint32) *uint32 {
	if n == 0 {
		return nil
	}
	return &n
}

// thumbnail is a small JPEG of a picture, at most side pixels wide and high.
func thumbnail(data []byte, side int) []byte {
	src, _, err := image.Decode(bytes.NewReader(data))
	if err != nil {
		return nil
	}
	b := src.Bounds()
	w, h := b.Dx(), b.Dy()
	if w <= 0 || h <= 0 {
		return nil
	}
	tw, th := side, max(1, h*side/w)
	if h > w {
		tw, th = max(1, w*side/h), side
	}
	dst := image.NewRGBA(image.Rect(0, 0, tw, th))
	for y := 0; y < th; y++ {
		for x := 0; x < tw; x++ {
			// The mean of up to 4x4 points of the area each small pixel covers.
			var r, g, bl, n uint32
			for i := 0; i < 4; i++ {
				for j := 0; j < 4; j++ {
					cr, cg, cb, _ := src.At(b.Min.X+(4*x+i)*w/(4*tw), b.Min.Y+(4*y+j)*h/(4*th)).RGBA()
					r, g, bl, n = r+cr>>8, g+cg>>8, bl+cb>>8, n+1
				}
			}
			o := dst.PixOffset(x, y)
			dst.Pix[o], dst.Pix[o+1], dst.Pix[o+2], dst.Pix[o+3] = uint8(r/n), uint8(g/n), uint8(bl/n), 255
		}
	}
	var out bytes.Buffer
	if jpeg.Encode(&out, dst, &jpeg.Options{Quality: 60}) != nil {
		return nil
	}
	return out.Bytes()
}

// mp4Info reads the length in seconds and the picture size from an MP4's headers; 0 for what is not there.
func mp4Info(data []byte) (seconds, width, height uint32) {
	var walk func([]byte)
	walk = func(b []byte) {
		for len(b) >= 8 {
			size, head := uint64(binary.BigEndian.Uint32(b)), uint64(8)
			if size == 1 && len(b) >= 16 {
				size, head = binary.BigEndian.Uint64(b[8:]), 16
			} else if size == 0 {
				size = uint64(len(b))
			}
			if size < head || size > uint64(len(b)) {
				return
			}
			body := b[head:size]
			switch string(b[4:8]) {
			case "moov", "trak":
				walk(body)
			case "mvhd":
				if len(body) >= 20 && body[0] == 0 {
					if scale := binary.BigEndian.Uint32(body[12:]); scale > 0 {
						seconds = (binary.BigEndian.Uint32(body[16:]) + scale/2) / scale
					}
				} else if len(body) >= 32 && body[0] == 1 {
					if scale := uint64(binary.BigEndian.Uint32(body[20:])); scale > 0 {
						seconds = uint32(binary.BigEndian.Uint64(body[24:]) / scale)
					}
				}
			case "tkhd":
				if n := len(body); n >= 84 {
					if w, h := binary.BigEndian.Uint32(body[n-8:])>>16, binary.BigEndian.Uint32(body[n-4:])>>16; w > 0 && h > 0 {
						width, height = w, h
						// A quarter turn in the display matrix swaps the sides.
						if m := body[n-44:]; binary.BigEndian.Uint32(m) == 0 && binary.BigEndian.Uint32(m[4:]) != 0 {
							width, height = h, w
						}
					}
				}
			}
			b = b[size:]
		}
	}
	walk(data)
	return
}
