/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern.proto;

import java.util.List;

/**
 * The bar of channel pictures over the Subscriptions feed, as YouTube 12.45.56 reads it (field
 * numbers from its smali): the section list's subMenu (sectionListRenderer afdh field 5, a union
 * afdi) holds channelListSubMenuRenderer (abza, 48479645), whose contents (field 1, union abzb)
 * are channelListSubMenuAvatarRenderer entries (abyy, 48474525): thumbnail = 1, navigation
 * endpoint = 3, title = 8. The app draws them with layout channel_list_sub_menu(_avatar).
 * Style = 2 (abyz {1}): 3 draws each title under its picture. Field 3 is the endpoint of the
 * "ALL" link at the end of the bar (hlf shows it only when there is one).
 */
public final class ChannelBarProto extends ProtoMessage {

    /** One channel of the bar. */
    public static final class Channel {
        final String id;
        final String name;
        final String avatar;
        final String params;

        public Channel(String id, String name, String avatar) {
            this(id, name, avatar, null);
        }

        /** An entry opening browse {@code id} with {@code params} (a Trending category). */
        public Channel(String id, String name, String avatar, String params) {
            this.id = id;
            this.name = name;
            this.avatar = avatar;
            this.params = params;
        }
    }

    private final List<Channel> channels;
    private int style;
    private String allBrowseId;
    private String pinnedLabel;
    private String pinnedBrowseId;

    public ChannelBarProto(List<Channel> channels) {
        this.channels = channels;
    }

    /**
     * Use the text-labelled horizontal channel row (style 2): larger avatars with each
     * channel name beside its avatar, matching the classic Subscriptions page layout.
     */
    public ChannelBarProto withTitles() {
        style = 2;
        return this;
    }

    /**
     * The largest style (raw 3, client 15.33.34 Lavxu.a(3) = 4): 60dp pictures with each name
     * under its picture (Lmsi shows the title only for this style); the client copies the bar's
     * style into every avatar. Raw 2 (withTitles) is the 40dp style without names.
     */
    public ChannelBarProto withLargerTitles() {
        style = 3;
        return this;
    }

    /**
     * The client's own pinned button at the right edge of the bar (15.33.34 layout channel_list_sub_menu:
     * `channels_button`, outside the scrolling list so it is always visible). Bar field 6 =
     * Lavpt {65153809: buttonRenderer Lavpo}; field 3 would be the arrow instead (Lmst.a: oneof case 3 shows
     * the `show_channels` arrow, case 6 binds the button). Button fields: 5 = text, 9 = endpoint.
     */
    public ChannelBarProto withPinnedButton(String label, String browseId) {
        pinnedLabel = label;
        pinnedBrowseId = browseId;
        return this;
    }

    /** An "ALL" link at the end of the bar, opening {@code browseId}. */
    public ChannelBarProto withAll(String browseId) {
        allBrowseId = browseId;
        return this;
    }

    @Override
    public void writeTo(ProtoWriter writer) {
        ProtoWriter menu = new ProtoWriter();                    // abza
        for (Channel channel : channels) {
            ProtoWriter avatar = new ProtoWriter();              // abyy
            ProtoWriter size = new ProtoWriter();
            size.writeString(1, channel.avatar);
            // 192 px is the real size of the pictures the proxy serves for the Subscriptions
            // bar (ChannelAvatarEndpoint); the Trending category pictures are close to it.
            size.writeInt32(2, 192);
            size.writeInt32(3, 192);
            ProtoWriter thumbnails = new ProtoWriter();          // afov
            thumbnails.writeBytes(1, size.toByteArray());
            avatar.writeBytes(1, thumbnails.toByteArray());
            VideoListProto.BrowseNavigation.BrowseData browse =
                    new VideoListProto.BrowseNavigation.BrowseData().setBrowseId(channel.id);
            if (channel.params != null) browse.setParams(channel.params);
            if (channel.id.startsWith("UC")) browse.setCanonicalBaseUrl("/channel/" + channel.id);
            avatar.writeMessage(3, new VideoListProto.BrowseNavigation().setData(browse));
            ProtoWriter run = new ProtoWriter();
            run.writeString(1, channel.name);
            // The final FEchannels entry replaces the separate arrow affordance.  Its
            // title uses the same addp TextRun textColor field as the blue Library links.
            if ("FEchannels".equals(channel.id)) run.writeUInt32(8, 0xFF167AC6);
            ProtoWriter title = new ProtoWriter();               // addp {runs = 1}
            title.writeBytes(1, run.toByteArray());
            avatar.writeBytes(8, title.toByteArray());
            ProtoWriter entry = new ProtoWriter();               // abzb
            entry.writeBytes(48474525, avatar.toByteArray());
            menu.writeBytes(1, entry.toByteArray());
        }
        if (style != 0) {
            ProtoWriter styleMessage = new ProtoWriter();        // abyz
            styleMessage.writeInt32(1, style);
            menu.writeBytes(2, styleMessage.toByteArray());
        }
        if (allBrowseId != null) {
            VideoListProto.BrowseNavigation.BrowseData browseData =
                    new VideoListProto.BrowseNavigation.BrowseData().setBrowseId(allBrowseId);
            VideoListProto.BrowseNavigation browseNav =
                    new VideoListProto.BrowseNavigation().setData(browseData);

            menu.writeMessage(3, browseNav);

            net.ple.tweaks.ytmodern.proto.ProtoWriter button = new net.ple.tweaks.ytmodern.proto.ProtoWriter();
            button.writeMessage(9, browseNav);
            menu.writeBytes(3, rawField(65153809, button.toByteArray()));
        }
        if (pinnedLabel != null) {
            ProtoWriter run = new ProtoWriter();
            run.writeString(1, pinnedLabel);
            run.writeUInt32(8, 0xFF3EA6FF);                      // the blue of the screenshot's "All"
            ProtoWriter text = new ProtoWriter();
            text.writeBytes(1, run.toByteArray());
            VideoListProto.BrowseNavigation.BrowseData data =
                    new VideoListProto.BrowseNavigation.BrowseData().setBrowseId(pinnedBrowseId);
            ProtoWriter button = new ProtoWriter();              // Lavpo
            button.writeBytes(5, text.toByteArray());
            button.writeMessage(9, new VideoListProto.BrowseNavigation().setData(data));
            menu.writeBytes(6, rawField(65153809, button.toByteArray()));
        }
        writer.writeBytes(48479645, menu.toByteArray());         // afdi
    }

    private static byte[] rawField(int field, byte[] value) {
        ProtoWriter writer = new ProtoWriter();
        writer.writeBytes(field, value);
        return writer.toByteArray();
    }

    @Override
    public void mergeFrom(ProtoReader reader) throws java.io.IOException {
        while (reader.hasMore()) reader.skip(reader.readTag());
    }
}
