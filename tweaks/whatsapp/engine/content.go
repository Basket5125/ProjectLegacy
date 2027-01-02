package main

import (
	"strings"

	whatsmeow "github.com/polymorfa/hypermeow"
	"github.com/polymorfa/hypermeow/proto/waE2E"
	"google.golang.org/protobuf/proto"
)

// textOf is what a message reads as: its text, or a label in brackets and the caption. Empty for messages that show
// nothing themselves, such as reactions and key exchanges.
func textOf(m *waE2E.Message) string {
	label := func(l, caption string) string { return strings.TrimSpace("[" + l + "] " + caption) }
	switch {
	case m == nil:
		return ""
	case m.GetConversation() != "":
		return m.GetConversation()
	case m.ExtendedTextMessage != nil:
		return m.ExtendedTextMessage.GetText()
	case m.ImageMessage != nil:
		return label("Photo", m.ImageMessage.GetCaption())
	case m.VideoMessage != nil:
		return label("Video", m.VideoMessage.GetCaption())
	case m.PtvMessage != nil:
		return label("Video", "")
	case m.AudioMessage != nil:
		return label("Audio", "")
	case m.StickerMessage != nil:
		return label("Sticker", "")
	case m.DocumentMessage != nil:
		name := m.DocumentMessage.GetCaption()
		if name == "" {
			name = m.DocumentMessage.GetFileName()
		}
		return label("Document", name)
	case m.ContactMessage != nil:
		return label("Contact", m.ContactMessage.GetDisplayName())
	case m.ContactsArrayMessage != nil:
		return label("Contacts", m.ContactsArrayMessage.GetDisplayName())
	case m.LocationMessage != nil:
		return label("Location", m.LocationMessage.GetName())
	case m.LiveLocationMessage != nil:
		return label("Live location", m.LiveLocationMessage.GetCaption())
	}
	for _, p := range []*waE2E.PollCreationMessage{m.PollCreationMessage, m.PollCreationMessageV2, m.PollCreationMessageV3} {
		if p != nil {
			return label("Poll", p.GetName())
		}
	}
	return ""
}

// describe fills in what kind of file the message carries.
func (m *message) describe() {
	if len(m.payload) == 0 || !strings.HasPrefix(m.Text, "[") {
		return
	}
	var w waE2E.Message
	if proto.Unmarshal(m.payload, &w) != nil {
		return
	}
	m.Photo = w.ImageMessage != nil
	m.Video = w.VideoMessage != nil || w.PtvMessage != nil
	m.Audio = w.AudioMessage != nil
	m.Sticker = w.StickerMessage != nil
}

// file is the downloadable part of a message of the given kind ("photo", "video", "audio", "sticker" or "file"),
// with its type and the small preview that came along.
func file(m *waE2E.Message, kind string) (f whatsmeow.DownloadableMessage, mime string, thumb []byte) {
	switch {
	case kind == "photo" && m.ImageMessage != nil:
		return m.ImageMessage, m.ImageMessage.GetMimetype(), m.ImageMessage.GetJPEGThumbnail()
	case kind == "video" && m.VideoMessage != nil:
		return m.VideoMessage, m.VideoMessage.GetMimetype(), m.VideoMessage.GetJPEGThumbnail()
	case kind == "video" && m.PtvMessage != nil:
		return m.PtvMessage, m.PtvMessage.GetMimetype(), m.PtvMessage.GetJPEGThumbnail()
	case kind == "audio" && m.AudioMessage != nil:
		return m.AudioMessage, m.AudioMessage.GetMimetype(), nil
	case kind == "sticker" && m.StickerMessage != nil:
		return m.StickerMessage, m.StickerMessage.GetMimetype(), m.StickerMessage.GetPngThumbnail()
	case kind == "file" && m.DocumentMessage != nil:
		return m.DocumentMessage, m.DocumentMessage.GetMimetype(), m.DocumentMessage.GetJPEGThumbnail()
	}
	return nil, "", nil
}

// copyOf tells whether a message is the second upload of a photo or video that was sent already: the phone sends one
// in normal quality and then the same in HD, or as a moving picture, each with an id of its own. The app showed both.
// parent is the id of the first one when it is named. Pictures of an album are linked in the same way but are no copies.
func copyOf(m *waE2E.Message) (parent string, ok bool) {
	a := m.GetMessageContextInfo().GetMessageAssociation()
	switch a.GetAssociationType() {
	case waE2E.MessageAssociation_HD_IMAGE_DUAL_UPLOAD, waE2E.MessageAssociation_HD_VIDEO_DUAL_UPLOAD,
		waE2E.MessageAssociation_HEVC_VIDEO_DUAL_UPLOAD, waE2E.MessageAssociation_MOTION_PHOTO:
		return a.GetParentMessageKey().GetID(), true
	}
	for _, c := range []*waE2E.ContextInfo{m.GetImageMessage().GetContextInfo(), m.GetVideoMessage().GetContextInfo()} {
		switch c.GetPairedMediaType() {
		case waE2E.ContextInfo_HD_IMAGE_CHILD, waE2E.ContextInfo_HD_VIDEO_CHILD, waE2E.ContextInfo_HEVC_VIDEO_CHILD,
			waE2E.ContextInfo_AV1_VIDEO_CHILD, waE2E.ContextInfo_STREAMED_VIDEO_CHILD, waE2E.ContextInfo_MOTION_PHOTO_CHILD:
			return a.GetParentMessageKey().GetID(), true
		}
	}
	return "", false
}
