/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern.proto;

/**
 * A row of the app's own Notifications page: the app's bdan, the notificationRenderer that sits
 * at field 65099882 of an item section's contents (the same union as a feed video's 89018663).
 * Field numbers come from the app's own message descriptor:
 * 1 = channel picture, 2 = video thumbnail, 4 = message ("X uploaded: Title"),
 * 5 = sent time ("3 hours ago"), 6 = what a tap opens (a watch or a browse endpoint),
 * 19 = the notification's id.
 */
public final class NotificationProto extends ProtoMessage {
    public static final int CONTENTS_FIELD = 65099882;

    private VideoListProto.Thumbnails mAvatar;
    private VideoListProto.Thumbnails mThumbnail;
    private VideoListProto.TextRuns mMessage;
    private VideoListProto.TextRuns mSentTime;
    private ProtoMessage mNavigation;
    private String mId = "";

    public NotificationProto setAvatar(VideoListProto.Thumbnails value) { mAvatar = value; return this; }
    public NotificationProto setThumbnail(VideoListProto.Thumbnails value) { mThumbnail = value; return this; }
    public NotificationProto setMessage(VideoListProto.TextRuns value) { mMessage = value; return this; }
    public NotificationProto setSentTime(VideoListProto.TextRuns value) { mSentTime = value; return this; }
    public NotificationProto setNavigation(ProtoMessage value) { mNavigation = value; return this; }
    public NotificationProto setId(String value) { mId = value == null ? "" : value; return this; }

    @Override
    public void writeTo(ProtoWriter writer) {
        if (mAvatar != null) writer.writeMessage(1, mAvatar);
        if (mThumbnail != null) writer.writeMessage(2, mThumbnail);
        if (mMessage != null) writer.writeMessage(4, mMessage);
        if (mSentTime != null) writer.writeMessage(5, mSentTime);
        if (mNavigation != null) writer.writeMessage(6, mNavigation);
        if (mId.length() > 0) writer.writeString(19, mId);
    }

    @Override
    public void mergeFrom(ProtoReader reader) throws java.io.IOException {
        while (reader.hasMore()) reader.skip(reader.readTag());
    }
}
