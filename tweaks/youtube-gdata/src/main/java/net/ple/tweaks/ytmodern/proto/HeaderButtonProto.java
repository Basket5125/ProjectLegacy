/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern.proto;

/**
 * One button of a channel header (YouTube 17.03.38). The channel header message (class aepb,
 * extension 46407682 of the browse response header) has a repeated field 48 whose entries (class
 * aeox) hold a single extension, 65153809: a buttonRenderer (class aeoh). The signed-in account's
 * own channel page draws two of them under the name, EDIT CHANNEL and MANAGE VIDEOS. A
 * buttonRenderer carries the label as text runs in field 5 (same layout as android_full_next's
 * buttonRenderer); style (field 1, NOT field 2: field 2 is the size enum 0..5) is set to
 * BLUE_OUTLINE_STYLE so the buttons draw with the blue outline.
 *
 * <p>A tap opens a web page: field 9 (navigationEndpoint) carries a urlEndpoint (extension
 * 49679253, field 1 = url), which the app opens with an ACTION_VIEW intent.
 */
public final class HeaderButtonProto extends ProtoMessage {

    /** buttonRenderer style enum (field 1) for the blue outlined look. Verified on device: style 20 draws the blue outline (found with the style finder). */
    public static final int BLUE_OUTLINE_STYLE = 20;

    /** browseEndpoint extension number (abwg {browseId = 2}), as in the top bar buttons. */
    private static final int BROWSE_ENDPOINT = 48687626;

    /** urlEndpoint extension of a NavigationEndpoint (17.03.38). */
    private static final int URL_ENDPOINT = 49679253;

    private final VideoListProto.TextRuns text;
    private final int style;
    private final int iconType;
    private final String browseId;
    private final String label;
    private final String url;

    public HeaderButtonProto(VideoListProto.TextRuns text) {
        this(text, BLUE_OUTLINE_STYLE, null);
    }

    /** Blue outlined text button that opens the given web page when tapped. */
    public HeaderButtonProto(VideoListProto.TextRuns text, String url) {
        this(text, BLUE_OUTLINE_STYLE, url);
    }

    /** A text button drawn with the given buttonRenderer style number (the style finder uses this). */
    public HeaderButtonProto(VideoListProto.TextRuns text, int style) {
        this(text, style, null);
    }

    /** A text button with the given style that opens {@code url} when tapped (url may be null). */
    public HeaderButtonProto(VideoListProto.TextRuns text, int style, String url) {
        this.text = text;
        this.url = url;
        this.style = style;
        this.iconType = 0;
        this.browseId = null;
        this.label = null;
    }

    /** A text button that opens one of the proxy's own browse pages. */
    public static HeaderButtonProto browse(VideoListProto.TextRuns text, int style, String browseId) {
        return new HeaderButtonProto(text, style, browseId, true);
    }

    private HeaderButtonProto(VideoListProto.TextRuns text, int style, String browseId, boolean browse) {
        this.text = text;
        this.url = null;
        this.style = style;
        this.iconType = 0;
        this.browseId = browseId;
        this.label = null;
    }

    private HeaderButtonProto(int iconType, String browseId, String label) {
        this.text = null;
        this.url = null;
        this.style = 0;
        this.iconType = iconType;
        this.browseId = browseId;
        this.label = label;
    }

    /**
     * An icon-only header button (the own channel's cogwheel): buttonRenderer icon = field 8
     * {iconType = 1}, navigationEndpoint = field 9 {browseEndpoint {browseId}}, accessibility label =
     * field 10 (same layout as the top bar buttons in YoutubeiEndpoint.topbar).
     */
    public static HeaderButtonProto icon(int iconType, String browseId, String label) {
        return new HeaderButtonProto(iconType, browseId, label);
    }

    /** YouTube Studio page that edits the channel's name, picture and layout. */
    public static String editChannelUrl(String channelId) {
        return "https://studio.youtube.com/channel/" + channelId + "/editing/details";
    }

    /** YouTube Studio list of the channel's videos. */
    public static String manageVideosUrl(String channelId) {
        return "https://studio.youtube.com/channel/" + channelId + "/videos";
    }

    @Override
    public void writeTo(ProtoWriter writer) {
        ProtoWriter button = new ProtoWriter();            // aeoh buttonRenderer
        if (text != null) {
            button.writeInt32(1, style);                   // style (field 2 would be size)
            button.writeMessage(5, text);
            if (url != null && !url.isEmpty()) {
                ProtoWriter urlEndpoint = new ProtoWriter();
                urlEndpoint.writeString(1, url);
                ProtoWriter navigation = new ProtoWriter();
                navigation.writeBytes(URL_ENDPOINT, urlEndpoint.toByteArray());
                button.writeBytes(9, navigation.toByteArray());   // navigationEndpoint
            } else if (browseId != null) {
                ProtoWriter browse = new ProtoWriter();
                browse.writeString(2, browseId);
                ProtoWriter endpoint = new ProtoWriter();
                endpoint.writeBytes(BROWSE_ENDPOINT, browse.toByteArray());
                button.writeBytes(9, endpoint.toByteArray());
            }
        } else {
            ProtoWriter icon = new ProtoWriter();
            icon.writeInt32(1, iconType);
            button.writeBytes(8, icon.toByteArray());
            ProtoWriter browse = new ProtoWriter();
            browse.writeString(2, browseId);
            ProtoWriter endpoint = new ProtoWriter();
            endpoint.writeBytes(BROWSE_ENDPOINT, browse.toByteArray());
            button.writeBytes(9, endpoint.toByteArray());
            ProtoWriter accessibility = new ProtoWriter();
            accessibility.writeString(1, label);
            button.writeBytes(10, accessibility.toByteArray());
        }
        writer.writeBytes(65153809, button.toByteArray()); // aeox
    }

    @Override
    public void mergeFrom(ProtoReader reader) throws java.io.IOException {
        while (reader.hasMore()) reader.skip(reader.readTag());
    }
}
