/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern.proto;

/**
 * videoCardRenderer (extension 120168182): the vertical card the app draws in a horizontal
 * carousel - thumbnail on top, title and channel under it, duration over the thumbnail. It is
 * what the 15.33 Library's own "Recent" shelf is made of (layout video_card_item, presenter
 * ljz, message bhlj). Field numbers were read from the 15.33.34 binary:
 * 2 thumbnail, 3 title, 4 author (channel), 5 details, 7 navigation (watch endpoint),
 * 12 thumbnail overlays (repeated; the time status carries the duration).
 */
public final class VideoCardProto extends ProtoMessage {

    /** Extension number of the renderer inside a list item. */
    public static final int EXTENSION = 120168182;
    /**
     * The time status's field in the card's overlay wrapper (17.03.38 Lakoo.k, the one Leek.V
     * reads). 115279480 is a different member there and drew faded text beside a "LIVE" badge.
     */
    private static final int OVERLAY_TIME_STATUS = 121720768;

    private VideoListProto.Thumbnails mThumbnail;
    private VideoListProto.TextRuns mTitle;
    private VideoListProto.TextRuns mAuthor;
    private VideoListProto.TextRuns mDetails;
    private VideoListProto.NavigationData mNavigation;
    /** Any other endpoint message (a browse endpoint for the Explore tiles); wins over the watch endpoint. */
    private ProtoMessage mEndpoint;
    private VideoListProto.TextRuns mDuration;
    private int mPercentWatched;
    /** The resume-playback overlay {percent = 1}: 17.03.38 Lakoo.f, drawn by Lizn.t. */
    private static final int OVERLAY_RESUME_PLAYBACK = 110282477;

    public VideoCardProto setThumbnail(VideoListProto.Thumbnails value) { mThumbnail = value; return this; }
    public VideoCardProto setTitle(VideoListProto.TextRuns value) { mTitle = value; return this; }
    public VideoCardProto setAuthor(VideoListProto.TextRuns value) { mAuthor = value; return this; }
    public VideoCardProto setDetails(VideoListProto.TextRuns value) { mDetails = value; return this; }
    public VideoCardProto setNavigation(VideoListProto.NavigationData value) { mNavigation = value; return this; }
    public VideoCardProto setEndpoint(ProtoMessage value) { mEndpoint = value; return this; }
    /** The text of the duration badge on the thumbnail (\"3:52\"). */
    public VideoCardProto setDuration(VideoListProto.TextRuns value) { mDuration = value; return this; }

    /** The app's own red progress bar under the thumbnail; 0 draws none. */
    public VideoCardProto setPercentWatched(int value) { mPercentWatched = value; return this; }

    @Override
    public void writeTo(ProtoWriter writer) {
        if (mThumbnail != null) writer.writeMessage(2, mThumbnail);
        if (mTitle != null) writer.writeMessage(3, mTitle);
        if (mAuthor != null) writer.writeMessage(4, mAuthor);
        if (mDetails != null) writer.writeMessage(5, mDetails);
        if (mEndpoint != null) writer.writeMessage(7, mEndpoint);
        else if (mNavigation != null) writer.writeMessage(7, mNavigation);
        if (mDuration != null) {
            ProtoWriter status = new ProtoWriter();
            // Field 1 is the badge's text. A non-zero field 2 draws LIVE instead, and the text
            // in field 4 came out as faded text over a dark gradient, so neither is sent.
            status.writeMessage(1, mDuration);
            ProtoWriter overlay = new ProtoWriter();
            overlay.writeBytes(OVERLAY_TIME_STATUS, status.toByteArray());
            writer.writeBytes(12, overlay.toByteArray());
        }
        if (mPercentWatched > 0) {
            ProtoWriter resume = new ProtoWriter();
            resume.writeInt32(1, Math.min(100, mPercentWatched));
            ProtoWriter overlay = new ProtoWriter();
            overlay.writeBytes(OVERLAY_RESUME_PLAYBACK, resume.toByteArray());
            writer.writeBytes(12, overlay.toByteArray());
        }
    }

    /** Only written, never read back. */
    @Override
    public void mergeFrom(ProtoReader reader) throws java.io.IOException {
        while (reader.hasMore()) reader.skip(reader.readTag());
    }
}
