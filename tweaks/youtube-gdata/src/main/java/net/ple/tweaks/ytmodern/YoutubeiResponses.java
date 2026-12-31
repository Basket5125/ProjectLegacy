/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.text.DateFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.ple.tweaks.ytmodern.ChannelEndpoint;
import net.ple.tweaks.ytmodern.InnertubeEndpoint;
import net.ple.tweaks.ytmodern.PlaylistEndpoint;
import net.ple.tweaks.ytmodern.proto.AndroidFullNextProto;
import net.ple.tweaks.ytmodern.proto.AndroidGuideProto;
import net.ple.tweaks.ytmodern.proto.AndroidPlayerProto;
import net.ple.tweaks.ytmodern.proto.AndroidResolveProto;
import net.ple.tweaks.ytmodern.proto.AndroidSearchProto;
import net.ple.tweaks.ytmodern.proto.ChannelBarProto;
import net.ple.tweaks.ytmodern.proto.HeaderButtonProto;
import net.ple.tweaks.ytmodern.proto.LikeProto;
import net.ple.tweaks.ytmodern.proto.NotificationProto;
import net.ple.tweaks.ytmodern.proto.ProtoMessage;
import net.ple.tweaks.ytmodern.proto.ProtoReader;
import net.ple.tweaks.ytmodern.proto.ProtoWriter;
import net.ple.tweaks.ytmodern.proto.RawFieldsMessage;
import net.ple.tweaks.ytmodern.proto.SortMenuProto;
import net.ple.tweaks.ytmodern.proto.VideoCardProto;
import net.ple.tweaks.ytmodern.proto.VideoListProto;

public final class YoutubeiResponses {
    private static final String ADD_ICON_URL = "http://gdata.youtube.com/proxy/icon/add.png";
    private static final int ADD_TO_PLAYLIST_ENDPOINT = 69487224;
    static final String ALL_CHANNELS = "FEchannels";
    private static final int AUTOPLAY_SECONDS = 8;
    static final int AUTOPLAY_SWITCH_VERSION = 11;
    private static final int BUTTON_RENDERER = 65153809;
    private static final String CAROUSEL_ITEM = "172660663,1,168777401,5,408379376,1,2,11,33561759,7,1178";
    static final String CHANNEL_SETTINGS_BROWSE_ID = "FEchannel_settings";
    private static final int CHIP_CLOUD_CHIP = 91394224;
    private static final int CHIP_DIVIDER = 325920579;
    private static final int CHIP_STYLE_HOME_FILTER = 6;
    static final String COMMENTS_PANEL_ID = "comment-item-section";
    private static final int COMMENT_PREVIEW_MAX_CODE_POINTS = 44;
    static final int COMMUNITY_TAB_VERSION = 11;
    private static final int CREATE_COMMENT_ENDPOINT = 68212148;
    private static final int CREATE_COMMENT_REPLY_ENDPOINT = 66712070;
    private static final int CREATE_PLAYLIST_ENDPOINT = 85650004;
    static final String DEFAULT_AVATAR = "https://yt3.ggpht.com/a/default-user=s88-c-k-c0x00ffffff-no-rj";
    private static final String DEFAULT_PLAYLIST_THUMB = "https://i.ytimg.com/img/no_thumbnail.jpg";
    static final String DESCRIPTION_PANEL_ID = "engagement-panel-structured-description";
    private static final int DOWNLOADS_PAGE_ENDPOINT = 167315449;
    private static final int DOWNLOAD_BUTTON_VERSION = 14;
    private static final int FEED_FILTER_CHIP_BAR = 213380311;
    private static final int FEED_VIDEO_RENDERER = 89018663;
    private static final int GRID_VIDEO_RENDERER = 60373625;
    private static final int HEADER_FAB_RENDERER = 95228729;
    static final String HISTORY_SEARCH_PARAMS = "dnRoaXN0b3J5";
    private static final int ICON_ADDTO = 46;
    private static final int ICON_CHANNEL_SETTINGS = 44;
    private static final int ICON_CLOSE = 215;
    private static final int ICON_COMMENT = 243;
    private static final int ICON_CREATE = 740;
    private static final int ICON_DISLIKE = 51;
    private static final int ICON_DISLIKE_SELECTED = 302;
    private static final int ICON_DOWNLOAD = 147;
    private static final int ICON_FAB_VIDEOCAM = 141;
    private static final int ICON_LIKE = 160;
    private static final int ICON_LIKES_PLAYLIST = 16;
    private static final int ICON_LIKE_SELECTED = 301;
    private static final int ICON_MIX = 17;
    private static final int ICON_NOTIFICATIONS = 264;
    private static final int ICON_NOTIFICATIONS_NONE = 269;
    private static final int ICON_OFFLINE_DOWNLOAD = 147;
    private static final int ICON_PIVOT_ADD = 734;
    private static final int ICON_PIVOT_EXPLORE = 292;
    private static final int ICON_PIVOT_HOME = 406;
    private static final int ICON_PIVOT_LIBRARY = 410;
    private static final int ICON_PIVOT_LIBRARY_1533 = 483;
    private static final int ICON_PIVOT_LIBRARY_16 = 410;
    private static final int ICON_PIVOT_NOTIFICATIONS = 355;
    private static final int ICON_PIVOT_NOTIFICATIONS_16 = 534;
    private static final int ICON_PIVOT_SHORTS = 769;
    private static final int ICON_PIVOT_SUBSCRIPTIONS = 408;
    private static final int ICON_PIVOT_TRENDING = 407;
    private static final int ICON_PLAY = 247;
    private static final int ICON_PLAYLIST_ADD = 46;
    private static final int ICON_SHARE = 100;
    private static final int ICON_SHORTS_RED = 773;
    private static final int ICON_TAB_ACCOUNT = 69;
    private static final int ICON_TAB_SHORTS = 776;
    private static final int ICON_TAB_TRENDING = 67;
    private static final int ICON_V11_TAB_SUBSCRIPTIONS = 66;
    private static final int ICON_WATCH_LATER = 3;
    private static final int LABEL_GREY = -5592406;
    static final String LIBRARY_SORT_ADDED = "vtplib:added";
    static final String LIBRARY_SORT_AZ = "vtplib:az";
    private static final int LIKE_ENDPOINT = 63158558;
    private static final int OFFLINE_ENDPOINT = 51958981;
    private static final int PANEL_DRAGGABLE_FIELD = 13;
    private static final int PANEL_DRAGGABLE_VALUE = 1;
    private static final int PANEL_SECTION_LIST = 49399797;
    private static final int PANEL_TITLE_HEADER = 138681548;
    private static final int PANEL_UNION = 138681066;
    private static final int PERFORM_COMMENT_ACTION = 65929205;
    static final int PIVOT_BAR_VERSION = 12;
    static final int PREVIEW_SIMPLEBOX_STYLE = 3;
    private static final String PROXY_BASE = "http://gdata.youtube.com/proxy/";
    private static final String PURCHASES_URL = "https://www.youtube.com/paid_memberships";
    static final int RECENT_SHELF_SIZE = 10;
    private static final int REEL_COMMENTS_OVERLAY_COMMAND = 206635851;
    private static final int REEL_ITEM_RENDERER = 158884182;
    private static final int REEL_PIVOT_RENDERER = 309756362;
    private static final int REEL_SHELF_RENDERER = 187049775;
    private static final int REEL_STYLE_SHORTS_VIDEO = 9;
    private static final int REEL_SUBSCRIBE_RENDERER = 55419609;
    private static final int REPLY_ROW_AVATAR_PX = 24;
    static final int REPLY_SIMPLEBOX_STYLE = 2;
    private static final float SHORTS_ASPECT = 0.5625f;
    private static final float SHORTS_GRID_LANDSCAPE = 0.19f;
    private static final float SHORTS_GRID_PORTRAIT = 0.31f;
    private static final int SHORTS_PER_ROW = 3;
    private static final int SHORTS_SHELF_SIZE = 10;
    private static final float SHORTS_WIDTH_LANDSCAPE = 0.23f;
    private static final float SHORTS_WIDTH_PORTRAIT = 0.41f;
    private static final int SHOW_COMMENT_REPLIES = 141942083;
    private static final int SHOW_ENGAGEMENT_PANEL = 138681778;
    private static final int SLIM_VIDEO_METADATA_SECTION = 216561405;
    static final String SORT_PARAMS = "vtpsort:";
    static final int SORT_SUBMENU_VERSION = 14;
    private static final int STYLE_NORMAL = 0;
    private static final int STYLE_PANEL_PARENT = 1;
    private static final int STYLE_PANEL_REPLY = 2;
    private static final int URL_ENDPOINT = 49548181;
    private static final int WATCH_ENDPOINT = 48687757;
    private static final String WIDTH_CHARS = "0123456789 .,KMBLVDNJFASOikesacvwyonulpbrgt";
    private static volatile int chevronIcon;
    private static volatile boolean chevronWanted;
    private static volatile boolean smallAvatarWanted;
    static final ThreadLocal EXTRA_CHIP_ROW = new ThreadLocal();
    static final ThreadLocal SEARCH_CHIP_ROW = new ThreadLocal();
    static final ThreadLocal ACTIVE_CHIP = new ThreadLocal();
    static final String[] DEFAULT_HOME_CHIPS = {"Music", "Gaming", "News", "Sports", "Live", "Comedy", "Entertainment"};
    private static final ThreadLocal LANGUAGE = new ThreadLocal();
    private static final Pattern COMPACT_AGE = Pattern.compile("\\d+\\s*(?:s|m|h|d|w|mo|y) ago");
    private static final Map NO_AVATARS = Collections.unmodifiableMap(new HashMap());
    static final ThreadLocal HOME_POSTS = new ThreadLocal();
    private static final String[][] EXPLORE_TILES = {new String[]{"Trending", "Trending", "Trending"}, new String[]{"Music", "Music", "Music"}, new String[]{"Gaming", "Gaming", "Gaming"}, new String[]{"News", "News", "News"}, new String[]{"Movies & shows", "Movies", "Movies"}, new String[]{"Fashion & beauty", "Fashion", "Fashion & beauty"}, new String[]{"Learning", "Learning", "Learning"}, new String[]{"Live", "Live", "Live"}};
    private static final Pattern LINK = Pattern.compile("(?i)\\b(?:https?://|www\\.)[^\\s<>\"]+|\\b[a-z0-9][a-z0-9.-]*\\.[a-z]{2,6}/[^\\s<>\"]*");
    private static final Pattern TIMESTAMP = Pattern.compile("(?<![\\d:])(?:(\\d{1,2}):)?([0-5]?\\d):([0-5]\\d)(?![\\d:])");
    private static final double[] COLUMN_CENTRES = {6.9d, 22.0d, 38.9d};
    private static final double[] WIDTHS = {1.0d, 1.0d, 1.0d, 1.0d, 1.0d, 1.0d, 1.0d, 1.0d, 1.0d, 1.0d, 0.44d, 0.47d, 0.35d, 1.12d, 1.55d, 1.11d, 0.96d, 1.13d, 1.17d, 1.27d, 0.98d, 0.98d, 1.16d, 1.06d, 1.23d, 0.43d, 0.9d, 0.94d, 0.92d, 0.97d, 0.93d, 0.86d, 1.34d, 0.84d, 1.02d, 0.98d, 0.98d, 0.43d, 1.0d, 1.0d, 0.6d, 1.0d, 0.58d};
    private static final int[] ZERO_STATE_TEXT = {172660663, 3, 1, 168777401, 5, 267389848, 2};
    static volatile String shortsVideoId = "";

    private static byte[] filterChip(String str, String str2, String str3, boolean z) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeInt32(1, CHIP_STYLE_HOME_FILTER);
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(1, protoWriter.toByteArray());
        protoWriter2.writeBytes(2, formattedBytes(str));
        protoWriter2.writeBytes(3, browseNavigation(str2, str3, null).toByteArray());
        protoWriter2.writeBool(4, z);
        return rawField(CHIP_CLOUD_CHIP, protoWriter2.toByteArray());
    }

    private static byte[] exploreChip() {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeInt32(1, CHIP_STYLE_HOME_FILTER);
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeInt32(1, ICON_PIVOT_EXPLORE);
        ProtoWriter protoWriter3 = new ProtoWriter();
        protoWriter3.writeBytes(1, protoWriter.toByteArray());
        protoWriter3.writeBytes(2, formattedBytes(tr("Explore")));
        protoWriter3.writeBytes(3, browseNavigation("FEexplore", null, null).toByteArray());
        protoWriter3.writeBool(4, false);
        protoWriter3.writeBytes(CHIP_STYLE_HOME_FILTER, protoWriter2.toByteArray());
        return rawField(CHIP_CLOUD_CHIP, protoWriter3.toByteArray());
    }

    private static void addChipRow(VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs tabs, byte[] bArr) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBool(5, true);
        byte[] byteArray = protoWriter.toByteArray();
        byte[] copyOf = Arrays.copyOf(bArr, bArr.length + byteArray.length);
        System.arraycopy(byteArray, 0, copyOf, bArr.length, byteArray.length);
        tabs.getTabRender(0).getContentsEntry(0).getContentArray(0).prependC(new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData().setChipCloud(new EncodedProtoMessage(copyOf)));
    }

    public static byte[] subscriptionsChipRow(boolean z) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(1, filterChip(tr("All"), "FEsubscriptions", "", !z));
        protoWriter.writeBytes(1, filterChip(tr("Shorts"), "FEsubscriptions", "vtpshorts", z));
        return protoWriter.toByteArray();
    }

    private static byte[] searchChip(String str, String str2, String str3, boolean z) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeString(1, str2);
        if (str3 != null && !str3.isEmpty()) {
            protoWriter.writeString(2, str3);
        }
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(48687709, protoWriter.toByteArray());
        ProtoWriter protoWriter3 = new ProtoWriter();
        protoWriter3.writeInt32(1, CHIP_STYLE_HOME_FILTER);
        ProtoWriter protoWriter4 = new ProtoWriter();
        protoWriter4.writeBytes(1, protoWriter3.toByteArray());
        protoWriter4.writeBytes(2, formattedBytes(str));
        protoWriter4.writeBytes(3, protoWriter2.toByteArray());
        protoWriter4.writeBool(4, z);
        return rawField(CHIP_CLOUD_CHIP, protoWriter4.toByteArray());
    }

    public static byte[] searchChipRow(String str, boolean z) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(1, searchChip(tr("All"), str, "", !z));
        protoWriter.writeBytes(1, searchChip(tr("Shorts"), str, "dnRzaG9ydHM=", z));
        protoWriter.writeBool(5, true);
        return protoWriter.toByteArray();
    }

    private static byte[] homeChipCloud() {
        List<String[]> homeChips = InnertubeEndpoint.homeChips();
        String str = ACTIVE_CHIP.get() != null ? (String) ACTIVE_CHIP.get() : "";
        ProtoWriter protoWriter = new ProtoWriter();
        if (AppVersion.current().atLeast(ICON_MIX, 33) && Modern.shortsTab(Config.peek())) {
            protoWriter.writeBytes(1, exploreChip());
            protoWriter.writeBytes(1, rawField(CHIP_DIVIDER, new byte[0]));
        }
        protoWriter.writeBytes(1, filterChip("All", "FEwhat_to_watch", "", str.isEmpty()));
        if (homeChips.isEmpty()) {
            for (String str2 : DEFAULT_HOME_CHIPS) {
                protoWriter.writeBytes(1, filterChip(tr(str2), "FEwhat_to_watch", "vtpchip:cat:" + str2, str.equals("cat:" + str2)));
            }
        }
        for (String[] strArr : homeChips) {
            protoWriter.writeBytes(1, filterChip(strArr[0], "FEwhat_to_watch", "vtpchip:" + strArr[1], str.equals(strArr[1])));
        }
        return protoWriter.toByteArray();
    }

    private YoutubeiResponses() {
    }

    public static void setLanguage(String str) {
        LANGUAGE.set(str != null ? str.toLowerCase(Locale.US) : "");
    }

    private static boolean isPolish() {
        String str = (String) LANGUAGE.get();
        return str != null && str.startsWith("pl");
    }

    private static boolean isSpanish() {
        String str = (String) LANGUAGE.get();
        return str != null && str.startsWith("es");
    }

    private static String notificationText(String str) {
        if (isSpanish()) {
            if ("Notifications".equals(str)) {
                return "Notificaciones";
            }
            if ("Activity".equals(str)) {
                return "Actividad";
            }
            if ("Latest comments".equals(str)) {
                return "Comentarios más recientes";
            }
            if ("More notifications".equals(str)) {
                return "Más notificaciones";
            }
            if ("Here you'll find notifications".equals(str)) {
                return "Aquí encontrarás las notificaciones";
            }
            if ("Subscribe to your favorite channels to receive notifications about their latest videos.".equals(str)) {
                return "Suscríbete a tus canales favoritos para recibir notificaciones sobre sus videos más recientes.";
            }
            if ("Subscribe to your favorite channels to get notifications about their latest videos.".equals(str)) {
                return "Suscríbete a tus canales favoritos para obtener notificaciones sobre sus videos más recientes.";
            }
        }
        return !isBritish() ? tr(str) : str.replace("favorite", "favourite");
    }

    private static boolean isBritish() {
        String str = (String) LANGUAGE.get();
        return str != null && str.replace('_', '-').toLowerCase(Locale.US).startsWith("en-gb");
    }

    public static String tr(String str) {
        return isPolish() ? !"Sort by".equals(str) ? !"Upload".equals(str) ? !"Save to playlist".equals(str) ? !"Play all".equals(str) ? !"Videos only".equals(str) ? !"Music".equals(str) ? !"Subscriptions".equals(str) ? !"Gaming".equals(str) ? !"News".equals(str) ? !"Movies".equals(str) ? !"Top comments".equals(str) ? !"Add a public comment...".equals(str) ? !"Add a public reply...".equals(str) ? !"All replies".equals(str) ? !"Newest first".equals(str) ? !"Playlists".equals(str) ? !"Recent".equals(str) ? !"History".equals(str) ? !"Latest comments".equals(str) ? !"More notifications".equals(str) ? !"Notifications".equals(str) ? !"Your videos".equals(str) ? !"Purchases".equals(str) ? !"Recently added".equals(str) ? !"A-Z".equals(str) ? !"New playlist".equals(str) ? !"Watch later".equals(str) ? !"Liked videos".equals(str) ? !"Search".equals(str) ? !"My channel".equals(str) ? !"Switch account".equals(str) ? !"Settings".equals(str) ? !"Sign out".equals(str) ? !"Uploads".equals(str) ? !"Most popular".equals(str) ? !"Date added (oldest)".equals(str) ? !"Date added (newest)".equals(str) ? !"views".equals(str) ? !"view".equals(str) ? !"Up next".equals(str) ? !"Comments".equals(str) ? !"Autoplay".equals(str) ? !"Like".equals(str) ? !"Dislike".equals(str) ? !"Share".equals(str) ? !"Download".equals(str) ? !"likes".equals(str) ? !"About".equals(str) ? !"Channels".equals(str) ? !"dislikes".equals(str) ? !"comments".equals(str) ? str : "komentarzy" : "nie lubię" : "Kanały" : "Informacje" : "polubień" : "Pobierz" : "Udostępnij" : "Nie lubię" : "Lubię" : "Autoodtwarzanie" : "Komentarze" : "Następny" : "wyświetlenie" : "wyświetleń" : "Data dodania (najnowsze)" : "Data dodania (najstarsze)" : "Najpopularniejsze" : "Przesłane" : "Wyloguj się" : "Ustawienia" : "Przełącz konto" : "Mój kanał" : "Szukaj" : "Filmy, które mi się podobają" : "Do obejrzenia" : "Nowa playlista" : "A-Z" : "Ostatnio dodane" : "Zakupy" : "Twoje filmy" : "Powiadomienia" : "Więcej powiadomień" : "Najnowsze komentarze" : "Historia" : "Ostatnie" : "Playlisty" : "Najpierw najnowsze" : "Wszystkie odpowiedzi" : "Dodaj publiczną odpowiedź..." : "Dodaj publiczny komentarz..." : "Najlepsze komentarze" : "Filmy" : "Wiadomości" : "Gry" : "Subskrypcje" : "Muzyka" : "Tylko filmy" : "Odtwórz wszystko" : "Zapisz na playliście" : "Prześlij" : "Sortuj według" : str;
    }

    static String shortCount(long j, String str) {
        String tr = tr(str);
        return j < 1000000000 ? j < 1000000 ? j < 1000 ? j + " " + tr : oneDecimal(j / 1000.0d) + "K " + tr : oneDecimal(j / 1000000.0d) + "M " + tr : oneDecimal(j / 1.0E9d) + "B " + tr;
    }

    static String shortNumber(long j) {
        return shortCount(j, "").trim();
    }

    private static String oneDecimal(double d) {
        String format = String.format(Locale.US, "%.1f", Double.valueOf(d));
        return !format.endsWith(".0") ? format : format.substring(0, format.length() - 2);
    }

    static String fullCount(long j, String str, String str2) {
        return String.format(Locale.US, "%,d", Long.valueOf(j)) + " " + tr(j != 1 ? str2 : str);
    }

    public static long parseCount(String str) {
        try {
            return Long.parseLong(InnertubeEndpoint.numericCount(str));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    static String lengthText(String str) {
        int durationSecondsPublic = InnertubeEndpoint.durationSecondsPublic(str);
        if (durationSecondsPublic <= 0) {
            return "";
        }
        int i = durationSecondsPublic / 3600;
        int i2 = (durationSecondsPublic % 3600) / 60;
        int i3 = durationSecondsPublic % 60;
        return i <= 0 ? String.format(Locale.US, "%d:%02d", Integer.valueOf(i2), Integer.valueOf(i3)) : String.format(Locale.US, "%d:%02d:%02d", Integer.valueOf(i), Integer.valueOf(i2), Integer.valueOf(i3));
    }

    public static byte[] reelOverlay(InnertubeEndpoint.WatchPage watchPage, String str, List list) {
        byte[] tracked;
        InnertubeEndpoint.Video video = watchPage.video;
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeString(1, str);
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(1, protoWriter.toByteArray());
        int i = !"LIKE".equals(watchPage.likeStatus) ? !"DISLIKE".equals(watchPage.likeStatus) ? 2 : 1 : 0;
        protoWriter2.writeInt32(2, i);
        long parseCount = parseCount(video.likes);
        protoWriter2.writeInt32(3, (int) Math.min(parseCount, 2147483647L));
        if (parseCount == 0) {
            for (int i2 = 4; i2 <= CHIP_STYLE_HOME_FILTER; i2++) {
                protoWriter2.writeBytes(i2, reelText(tr("Like")));
            }
        } else {
            long j = i != 0 ? parseCount : parseCount - 1;
            protoWriter2.writeBytes(4, reelText(countText(parseCount)));
            protoWriter2.writeBytes(5, reelText(countText(j + 1)));
            protoWriter2.writeBytes(CHIP_STYLE_HOME_FILTER, reelText(countText(j)));
        }
        long parseCount2 = parseCount(video.dislikes);
        if (parseCount2 > 0) {
            long j2 = i != 1 ? parseCount2 : parseCount2 - 1;
            protoWriter2.writeInt32(7, (int) Math.min(parseCount2, 2147483647L));
            protoWriter2.writeBytes(AUTOPLAY_SECONDS, reelText(countText(parseCount2)));
            protoWriter2.writeBytes(REEL_STYLE_SHORTS_VIDEO, reelText(countText(j2 + 1)));
            protoWriter2.writeBytes(10, reelText(countText(j2)));
        }
        String str2 = (parseCount2 > 0 && Config.peek().getBool("shorts_dislikes_title", true)) ? "👎 " + countText(parseCount2) + " · " + video.title : video.title;
        boolean fullReelButtons = fullReelButtons();
        if (fullReelButtons || AppVersion.current().hasShortsPivot()) {
            protoWriter2.writeInt32(PANEL_DRAGGABLE_FIELD, 1);
            for (int i3 : new int[]{0, 1, 2}) {
                protoWriter2.writeBytes(15, new LikeProto.Endpoint(i3, str).toByteArray());
            }
        }
        ProtoWriter protoWriter3 = new ProtoWriter();
        protoWriter3.writeString(1, avatarOrDefault(!watchPage.ownerAvatar.isEmpty() ? watchPage.ownerAvatar : video.channelAvatar));
        protoWriter3.writeInt32(2, 88);
        protoWriter3.writeInt32(3, 88);
        ProtoWriter protoWriter4 = new ProtoWriter();
        protoWriter4.writeBytes(1, protoWriter3.toByteArray());
        ProtoWriter protoWriter5 = new ProtoWriter();
        protoWriter5.writeBytes(1, reelText(str2));
        protoWriter5.writeBytes(2, reelText(!video.published.isEmpty() ? relativeTime(video.published, System.currentTimeMillis()) : watchPage.dateText));
        protoWriter5.writeBytes(4, reelText(video.channel));
        protoWriter5.writeBytes(5, protoWriter4.toByteArray());
        ProtoWriter protoWriter6 = new ProtoWriter();
        protoWriter6.writeBytes(1, rawField(60091038, protoWriter2.toByteArray()));
        protoWriter6.writeBytes(2, reelText(str2));
        protoWriter6.writeBytes(3, rawField(150475697, protoWriter5.toByteArray()));
        if (AppVersion.current().hasShortsPivot()) {
            addModernReelFields(protoWriter6, watchPage, str, protoWriter4.toByteArray(), reelCommentsCommand(str, list));
            return protoWriter6.toByteArray();
        }
        AndroidFullNextProto.ButtonRenderer icon = new AndroidFullNextProto.ButtonRenderer().setText(nextRuns(tr("Comments"))).setIcon(new AndroidFullNextProto.IconContainer().setIconType(ICON_COMMENT));
        if (fullReelButtons) {
            tracked = tracked(icon.toByteArray(), "comments", reelCommentsCommand(str, list));
        } else {
            tracked = tracked(icon.toByteArray(), "comments");
        }
        protoWriter6.writeBytes(AUTOPLAY_SECONDS, rawField(BUTTON_RENDERER, tracked));
        protoWriter6.writeBytes(REEL_STYLE_SHORTS_VIDEO, rawField(BUTTON_RENDERER, tracked(new AndroidFullNextProto.ButtonRenderer().setText(nextRuns(tr("Share"))).setIcon(new AndroidFullNextProto.IconContainer().setIconType(ICON_SHARE)).toByteArray(), "share")));
        if (fullReelButtons && AppVersion.current().hasNewReelButtons()) {
            addModernReelFields(protoWriter6, watchPage, str, protoWriter4.toByteArray(), reelCommentsCommand(str, list));
        }
        return protoWriter6.toByteArray();
    }

    static String countText(long j) {
        if (j < 1000) {
            return String.valueOf(j);
        }
        long j2 = j >= 1000000 ? j >= 1000000000 ? 1000000000L : 1000000L : 1000L;
        String str = j2 != 1000 ? j2 != 1000000 ? "B" : "M" : "K";
        long j3 = j / (j2 / 10);
        return (j3 < 100 && j3 % 10 != 0) ? (j3 / 10) + "." + (j3 % 10) + str : (j3 / 10) + str;
    }

    public static boolean fullReelButtons() {
        return !"basic".equals(Config.peek().getString("shorts_buttons", "full"));
    }

    private static void addModernReelFields(ProtoWriter protoWriter, InnertubeEndpoint.WatchPage watchPage, String str, byte[] bArr, byte[] bArr2) {
        InnertubeEndpoint.Video video = watchPage.video;
        String str2 = video.channelId;
        if (str2 != null && !str2.isEmpty() && !ownChannel(str2)) {
            ProtoWriter protoWriter2 = new ProtoWriter();
            protoWriter2.writeInt32(3, 53);
            ProtoWriter protoWriter3 = new ProtoWriter();
            protoWriter3.writeBytes(1, protoWriter2.toByteArray());
            ProtoWriter protoWriter4 = new ProtoWriter();
            protoWriter4.writeRawBytes(nextSubscribeButton(str2, "", true).toByteArray());
            protoWriter4.writeBytes(35, protoWriter3.toByteArray());
            protoWriter.writeBytes(11, rawField(REEL_SUBSCRIBE_RENDERER, protoWriter4.toByteArray()));
        }
        protoWriter.writeInt32(PIVOT_BAR_VERSION, 11);
        protoWriter.writeBytes(4, videoMenu(str, video.title));
        protoWriter.writeBytes(CHIP_STYLE_HOME_FILTER, new byte[0]);
        protoWriter.writeBytes(PANEL_DRAGGABLE_FIELD, rawField(BUTTON_RENDERER, tracked(new AndroidFullNextProto.ButtonRenderer().setText(nextRuns((watchPage.commentCount == null || watchPage.commentCount.isEmpty()) ? tr("Comments") : watchPage.commentCount)).setIcon(new AndroidFullNextProto.IconContainer().setIconType(ICON_COMMENT)).toByteArray(), "comments", bArr2)));
        protoWriter.writeInt32(18, 3);
        AndroidFullNextProto.ButtonEndpoint shareEndpoint = shareEndpoint(str, video.title);
        protoWriter.writeBytes(19, rawField(BUTTON_RENDERER, tracked(new AndroidFullNextProto.ButtonRenderer().setText(nextRuns(tr("Share"))).setIcon(new AndroidFullNextProto.IconContainer().setIconType(ICON_SHARE)).setServiceEndpoint(shareEndpoint).setNavigationEndpoint(shareEndpoint).toByteArray(), "share")));
        ProtoWriter protoWriter5 = new ProtoWriter();
        protoWriter5.writeBytes(1, bArr);
        protoWriter5.writeString(3, "reel-pivot");
        protoWriter.writeBytes(22, rawField(REEL_PIVOT_RENDERER, protoWriter5.toByteArray()));
        ProtoWriter protoWriter6 = new ProtoWriter();
        protoWriter6.writeInt32(1, 1);
        protoWriter.writeBytes(23, protoWriter6.toByteArray());
        protoWriter.writeBytes(25, rawField(BUTTON_RENDERER, tracked(new AndroidFullNextProto.ButtonRenderer().toByteArray(), "camera")));
    }

    private static byte[] reelCommentsCommand(String str, List list) {
        AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer sectionHeader = nextSection().setSectionHeader(commentsHeader(str, false));
        long currentTimeMillis = System.currentTimeMillis();
        Iterator it = list.iterator();
        while (it.hasNext()) {
            sectionHeader.addContent(nextSectionContents().addCommentThread(commentThread((InnertubeEndpoint.Comment) it.next(), currentTimeMillis, str)));
        }
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(PANEL_SECTION_LIST, sectionListOf(listEntry().addItemSectionRender(sectionHeader)));
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(1, protoWriter.toByteArray());
        return rawField(REEL_COMMENTS_OVERLAY_COMMAND, protoWriter2.toByteArray());
    }

    private static byte[] tracked(byte[] bArr, String str, byte[] bArr2) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(19, bArr2);
        byte[] byteArray = protoWriter.toByteArray();
        byte[] copyOf = Arrays.copyOf(bArr, bArr.length + byteArray.length);
        System.arraycopy(byteArray, 0, copyOf, bArr.length, byteArray.length);
        return tracked(copyOf, str);
    }

    private static byte[] tracked(byte[] bArr, String str) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeString(PANEL_DRAGGABLE_FIELD, "reel-" + str);
        byte[] byteArray = protoWriter.toByteArray();
        byte[] copyOf = Arrays.copyOf(bArr, bArr.length + byteArray.length);
        System.arraycopy(byteArray, 0, copyOf, bArr.length, byteArray.length);
        return copyOf;
    }

    private static byte[] reelText(String str) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeString(1, str);
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(1, protoWriter.toByteArray());
        return protoWriter2.toByteArray();
    }

    static String relativeTime(String str, long j) {
        if (str == null || str.trim().isEmpty()) {
            return "";
        }
        String trim = str.trim();
        if (!COMPACT_AGE.matcher(trim).matches() && !trim.matches("\\d{4}-\\d{2}-\\d{2}.*")) {
            return trim;
        }
        long parseAtomDate = parseAtomDate(InnertubeEndpoint.toAtomDate(trim));
        if (parseAtomDate <= 0) {
            return "";
        }
        long max = Math.max(0L, (j - parseAtomDate) / 60000);
        if (max < 60) {
            return ago(Math.max(1L, max), "minute");
        }
        long j2 = max / 60;
        if (j2 < 24) {
            return ago(j2, "hour");
        }
        long j3 = j2 / 24;
        return j3 >= 7 ? j3 >= 30 ? j3 >= 365 ? ago(j3 / 365, "year") : ago(j3 / 30, "month") : ago(j3 / 7, "week") : ago(j3, "day");
    }

    private static String ago(long j, String str) {
        String str2;
        if (!isPolish()) {
            return j + " " + str + (j != 1 ? "s" : "") + " ago";
        }
        if ("minute".equals(str)) {
            str2 = "min";
        } else if ("hour".equals(str)) {
            str2 = "godz.";
        } else if ("day".equals(str)) {
            str2 = j != 1 ? "dni" : "dzień";
        } else if ("week".equals(str)) {
            str2 = "tyg.";
        } else {
            str2 = !"month".equals(str) ? "lat" : "mies.";
        }
        return j + " " + str2 + " temu";
    }

    static String publishedOn(String str, String str2) {
        if (str != null && str.matches("\\d{4}-\\d{2}-\\d{2}.*")) {
            long parseAtomDate = parseAtomDate(InnertubeEndpoint.toAtomDate(str));
            if (parseAtomDate > 0) {
                SimpleDateFormat simpleDateFormat = new SimpleDateFormat("MMM d, yyyy", Locale.US);
                simpleDateFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
                return "Published on " + simpleDateFormat.format(new Date(parseAtomDate));
            }
        }
        if (str2 == null || str2.isEmpty()) {
            return "";
        }
        return !str2.matches("[A-Z][a-z]{2} \\d{1,2}, \\d{4}") ? str2 : "Published on " + str2;
    }

    private static long parseAtomDate(String str) {
        try {
            return ((SimpleDateFormat) InnertubeEndpoint.ATOM_DATE.get()).parse(str).getTime();
        } catch (Exception e) {
            return 0L;
        }
    }

    private static String hqThumbnail(String str) {
        return "https://i.ytimg.com/vi/" + str + "/hqdefault.jpg";
    }

    private static String maxresThumbnail(String str) {
        return "https://i.ytimg.com/vi/" + str + "/maxresdefault.jpg";
    }

    private static String avatarOrDefault(String str) {
        return (str == null || str.isEmpty()) ? DEFAULT_AVATAR : str;
    }

    public static String largeAvatar(String str) {
        return str != null ? str.replaceFirst("([=/])s\\d+(-|$|/)", "$1s240$2") : "";
    }

    private static String compactAvatar(String str) {
        return str != null ? str.replaceFirst("([=/])s\\d+(-|$|/)", "$1s64$2") : "";
    }

    private static VideoListProto.TextRuns browseRunsBold(String str) {
        return new VideoListProto.TextRuns().addRun(new VideoListProto.TextRuns.TextRun().setText(str).setBold(1));
    }

    private static VideoListProto.TextRuns browseRuns(String str) {
        return new VideoListProto.TextRuns().addRun(new VideoListProto.TextRuns.TextRun().setText(str));
    }

    private static VideoListProto.Thumbnails browseThumbnails(String str, int i, int i2) {
        return new VideoListProto.Thumbnails().addThumb(new VideoListProto.Thumbnails.Thumbnail().setUrl(str).setWidth(i).setHeight(i2));
    }

    private static VideoListProto.BrowseNavigation browseNavigation(String str, String str2, String str3) {
        VideoListProto.BrowseNavigation.BrowseData browseId = new VideoListProto.BrowseNavigation.BrowseData().setBrowseId(str);
        if (str2 != null && !str2.isEmpty()) {
            browseId.setParams(str2);
        }
        if (str3 != null && !str3.isEmpty()) {
            browseId.setCanonicalBaseUrl(str3);
        }
        return new VideoListProto.BrowseNavigation().setData(browseId);
    }

    private static VideoListProto.AuthorData browseAuthor(String str, String str2) {
        VideoListProto.AuthorData.AuthorDataContent authorDisplayName = new VideoListProto.AuthorData.AuthorDataContent().setAuthorDisplayName(str);
        if (str2 != null && !str2.isEmpty()) {
            authorDisplayName.setNavigation(browseNavigation(str2, null, "/channel/" + str2));
        }
        return new VideoListProto.AuthorData().setAc(authorDisplayName);
    }

    static VideoListProto.CompactVideoRenderer browseVideo(InnertubeEndpoint.Video video, String str, long j) {
        long parseCount = parseCount(video.views);
        VideoListProto.AuthorData browseAuthor = browseAuthor(video.channel, video.channelId);
        VideoListProto.CompactVideoRenderer compactVideoRenderer = new VideoListProto.CompactVideoRenderer();
        if (video.id != null && !video.id.isEmpty() && AppVersion.current().atLeast(11, 0)) {
            compactVideoRenderer.setRawMenu(videoMenu(video.id, video.title));
        }
        return compactVideoRenderer.setVideoId(video.id).setThumblist(browseThumbnails(hqThumbnail(video.id), 480, 360)).setTitleData(browseRuns(video.title)).setPublishedTimeText(browseRuns(relativeTime(video.published, j))).setViewCountText(browseRuns(fullCount(parseCount, "view", "views"))).setLengthText(browseRuns(lengthText(video.duration))).setShortViewCounts(browseRuns(shortCount(parseCount, "views"))).setShortAuthorData(browseAuthor).setLongAuthorData(browseAuthor).setNavData(new VideoListProto.NavigationData().setNavProperties(new VideoListProto.NavigationData.NavData().setNavId(video.id))).setAuthorAvatar(browseThumbnails(avatarOrDefault(str), 88, 88));
    }

    static VideoListProto.PlaylistRenderer browsePlaylist(String str, String str2, String str3, String str4, String str5, String str6, String str7) {
        String absoluteUrl;
        if (str6 == null || str6.isEmpty()) {
            absoluteUrl = (str7 == null || str7.isEmpty()) ? DEFAULT_AVATAR : InnertubeEndpoint.absoluteUrl(str7);
        } else {
            absoluteUrl = hqThumbnail(str6);
        }
        String str8 = absoluteUrl;
        VideoListProto.AuthorData browseAuthor = browseAuthor(str3, str4);
        String str9 = str5 + " videos";
        return new VideoListProto.PlaylistRenderer().setId(str).setPlaylistName(browseRuns(str2)).setThumbnail(browseThumbnails(str8, 480, 360)).setSeparatedThumbnail(browseThumbnails(str8, 480, 360)).setShortOwner(browseAuthor).setLongOwner(browseAuthor).setVideoCount(browseRuns(str9)).setVideoCount2(browseRuns(str9)).setPlaylistBrowse(browseNavigation("VL" + str, null, null)).setBareVideoCount(browseRuns(str5)).setWebUrl("https://www.youtube.com/playlist?list=" + str);
    }

    private static VideoListProto.ShelfRenderer tvMixesShelf(List list) {
        VideoListProto.ShelfRenderer.Contents.ShelfContents shelfContents = new VideoListProto.ShelfRenderer.Contents.ShelfContents();
        int i = 0;
        Iterator it = list.iterator();
        while (it.hasNext()) {
            InnertubeEndpoint.Video video = (InnertubeEndpoint.Video) it.next();
            int i2 = i;
            i++;
            if (i2 >= 10) {
                break;
            }
            shelfContents.addContent(new VideoListProto.ShelfRenderer.Contents.ShelfContents.ShelfContentsContents().addPlaylist(browsePlaylist("RDAMVM" + video.id, "Mix - " + video.title, video.channel, video.channelId, "50", video.id, video.thumbnail)));
        }
        return new VideoListProto.ShelfRenderer().setHeader(new VideoListProto.ShelfRenderer.ShelfHeader().addContent(new VideoListProto.ShelfRenderer.ShelfHeader.Contents().setShelfName("YouTube Mixes"))).setContent(new VideoListProto.ShelfRenderer.Contents().setHorizontalList(shelfContents));
    }

    private static VideoListProto.ShelfRenderer tvVideoShelf(String str, List list, long j) {
        VideoListProto.ShelfRenderer.Contents.ShelfContents shelfContents = new VideoListProto.ShelfRenderer.Contents.ShelfContents();
        int i = 0;
        Iterator it = list.iterator();
        while (it.hasNext()) {
            InnertubeEndpoint.Video video = (InnertubeEndpoint.Video) it.next();
            int i2 = i;
            i++;
            if (i2 >= 10) {
                break;
            }
            shelfContents.addContent(new VideoListProto.ShelfRenderer.Contents.ShelfContents.ShelfContentsContents().addVideo(browseVideo(video, video.channelAvatar, j)));
        }
        return new VideoListProto.ShelfRenderer().setHeader(new VideoListProto.ShelfRenderer.ShelfHeader().addContent(new VideoListProto.ShelfRenderer.ShelfHeader.Contents().setShelfName(str))).setContent(new VideoListProto.ShelfRenderer.Contents().setHorizontalList(shelfContents));
    }

    private static VideoListProto.Root browseRoot() {
        return new VideoListProto.Root().addContext(new VideoListProto.Root.ContextType().addClient(new VideoListProto.Root.ContextType.ClientType().setService(CHIP_STYLE_HOME_FILTER).addParam(new VideoListProto.Root.ContextType.ClientType.ClientParam().setName("client.name").setValue("ANDROID")).addParam(new VideoListProto.Root.ContextType.ClientType.ClientParam().setName("client.version").setValue("1.0"))).setMaxAgeSeconds(300));
    }

    private static VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs tab(String str, String str2, boolean z, int i, VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData contentActualData) {
        return tab(str, str2, z, i, contentActualData, null);
    }

    private static VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs tab(String str, String str2, boolean z, int i, VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData contentActualData, String str3) {
        return tab(str, str2, z, i, contentActualData, null, str3);
    }

    private static VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs tab(String str, String str2, boolean z, int i, VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData contentActualData, ChannelBarProto channelBarProto, String str3) {
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData sectionList = sectionList(contentActualData, str3);
        if (channelBarProto != null) {
            sectionList.setSubMenu(channelBarProto);
        }
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer tabTitle = new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer().addContentsEntry(new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry().addContentArray(sectionList)).setSelected(!z ? 0 : 1).setTabIdentifier(str).setTabTitle(str2);
        if (i > 0) {
            tabTitle.addIconData(new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.Icon().setIconType(i));
        }
        if (str != null && !str.isEmpty()) {
            tabTitle.addNavigationData(browseNavigation(str, null, null));
        }
        return new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs().addTabRender(tabTitle);
    }

    private static VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs lazyTab(String str, String str2, int i) {
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer tabTitle = new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer().addNavigationData(browseNavigation(str, null, null)).setSelected(0).setTabIdentifier(str).setTabTitle(str2);
        if (i > 0) {
            tabTitle.addIconData(new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.Icon().setIconType(i));
        }
        return new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs().addTabRender(tabTitle);
    }

    private static VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData sectionList(VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData contentActualData, String str) {
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData addC = new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData().addC(contentActualData);
        if (str != null && !str.isEmpty()) {
            addC.addLoadCommand(new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.LoadData().addNext(new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.LoadData.NextContinuationData().setToken(str)));
        }
        return addC;
    }

    private static VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData videoSection(List list, String str, long j) {
        VideoListProto.ItemSectionRenderer itemSectionRenderer = new VideoListProto.ItemSectionRenderer();
        Iterator it = list.iterator();
        while (it.hasNext()) {
            itemSectionRenderer.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addVideo(browseVideo((InnertubeEndpoint.Video) it.next(), str, j)));
        }
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
        tabContent.addSection(itemSectionRenderer);
        return tabContent;
    }

    static byte[] browseVideosContinuation(List list, String str, long j, String str2) {
        return new VideoListProto.Root().setContinuation(new VideoListProto.Root.ContinuationContents().addSectionListContinuation(sectionList(videoSection(list, str, j), str2))).toByteArray();
    }

    static SortMenuProto sortMenu(String str, int i) {
        ProtoMessage[] protoMessageArr = new ProtoMessage[3];
        for (int i2 = 0; i2 < 3; i2++) {
            protoMessageArr[i2] = browseNavigation(str, SORT_PARAMS + i2, "/channel/" + str);
        }
        return new SortMenuProto(tr("Sort by"), new String[]{tr("Date added (newest)"), tr("Most popular"), tr("Date added (oldest)")}, protoMessageArr, i);
    }

    public static byte[] browseVideosContinuation(List list, String str, long j, String str2, ProtoMessage protoMessage) {
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData sectionList = sectionList(videoSection(list, str, j), str2);
        if (protoMessage != null) {
            sectionList.getC(0).getSection(0).setHeader(protoMessage);
        }
        return new VideoListProto.Root().setContinuation(new VideoListProto.Root.ContinuationContents().addSectionListContinuation(sectionList)).toByteArray();
    }

    public static byte[] communityContinuation(List list, String str) {
        VideoListProto.ItemSectionRenderer itemSectionRenderer = new VideoListProto.ItemSectionRenderer();
        Iterator it = list.iterator();
        while (it.hasNext()) {
            itemSectionRenderer.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addPost(communityPost((ChannelEndpoint.Post) it.next())));
        }
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
        tabContent.addSection(itemSectionRenderer);
        return new VideoListProto.Root().setContinuation(new VideoListProto.Root.ContinuationContents().addSectionListContinuation(sectionList(tabContent, str))).toByteArray();
    }

    public static byte[] playlistsContinuation(List list, String str, String str2, String str3) {
        VideoListProto.ItemSectionRenderer itemSectionRenderer = new VideoListProto.ItemSectionRenderer();
        Iterator it = list.iterator();
        while (it.hasNext()) {
            ChannelEndpoint.PlaylistSummary playlistSummary = (ChannelEndpoint.PlaylistSummary) it.next();
            itemSectionRenderer.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addPlaylist(browsePlaylist(playlistSummary.id, playlistSummary.title, str, str2, playlistSummary.count, playlistSummary.firstVideoId, playlistSummary.thumbnail)));
        }
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
        tabContent.addSection(itemSectionRenderer);
        return new VideoListProto.Root().setContinuation(new VideoListProto.Root.ContinuationContents().addSectionListContinuation(sectionList(tabContent, str3))).toByteArray();
    }

    private static VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent() {
        return new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData();
    }

    static VideoListProto.VideoWithContextRenderer browseFeedVideo(InnertubeEndpoint.Video video, String str, long j) {
        return wideCard(video, str, j, " • ", true, true);
    }

    private static byte[] wideCardBytes(InnertubeEndpoint.Video video, boolean z, long j, boolean z2) {
        return wideCard(video, video.channelAvatar, j, " · ", z, z2).toByteArray();
    }

    private static VideoListProto.VideoWithContextRenderer wideCard(InnertubeEndpoint.Video video, String str, long j, String str2, boolean z, boolean z2) {
        StringBuilder sb = new StringBuilder();
        if (!video.channel.isEmpty()) {
            sb.append(video.channel);
        }
        long parseCount = parseCount(video.views);
        if (parseCount > 0) {
            if (sb.length() > 0) {
                sb.append(str2);
            }
            sb.append(shortCount(parseCount, "views"));
        }
        String relativeTime = relativeTime(video.published, j);
        if (!relativeTime.isEmpty()) {
            if (sb.length() > 0) {
                sb.append(str2);
            }
            sb.append(relativeTime);
        }
        VideoListProto.VideoWithContextRenderer navData = new VideoListProto.VideoWithContextRenderer().setVideoId(video.id).setTitle(browseRuns(video.title)).setByline(browseRuns(sb.toString())).setThumbnail(feedThumbnails(video)).setNavData(new VideoListProto.NavigationData().setNavProperties(new VideoListProto.NavigationData.NavData().setNavId(video.id)));
        if (z) {
            VideoListProto.VideoWithContextRenderer.ChannelAvatar.Avatar thumbnail = new VideoListProto.VideoWithContextRenderer.ChannelAvatar.Avatar().setThumbnail(browseThumbnails(avatarOrDefault(!video.channelAvatar.isEmpty() ? video.channelAvatar : str), 88, 88));
            if (!video.channelId.isEmpty()) {
                thumbnail.setNavigation(browseNavigation(video.channelId, null, "/channel/" + video.channelId));
            }
            navData.setAvatar(new VideoListProto.VideoWithContextRenderer.ChannelAvatar().addImage(thumbnail));
        }
        String lengthText = lengthText(video.duration);
        if (!lengthText.isEmpty()) {
            navData.setDuration(browseRuns(lengthText));
            navData.addOverlay(new VideoListProto.VideoWithContextRenderer.Overlays().addTime(new VideoListProto.VideoWithContextRenderer.Overlays.TimeStatus().addText(browseRuns(lengthText))));
        }
        if (z2 && AppVersion.current().atLeast(15, 33)) {
            navData.addRawField(26, new byte[]{8, 5});
        }
        if (video.id != null && !video.id.isEmpty()) {
            navData.addRawField(!AppVersion.current().hasModernLayoutFamily() ? REEL_STYLE_SHORTS_VIDEO : 11, videoMenu(video.id, video.title));
        }
        return navData;
    }

    private static VideoListProto.Thumbnails feedThumbnails(InnertubeEndpoint.Video video) {
        VideoListProto.Thumbnails thumbnails = new VideoListProto.Thumbnails();
        String trim = video.thumbnail != null ? video.thumbnail.trim() : "";
        if (!trim.isEmpty()) {
            thumbnails.addThumb(new VideoListProto.Thumbnails.Thumbnail().setUrl(trim).setWidth(1280).setHeight(720));
        }
        String maxresThumbnail = maxresThumbnail(video.id);
        if (!maxresThumbnail.equals(trim)) {
            thumbnails.addThumb(new VideoListProto.Thumbnails.Thumbnail().setUrl(maxresThumbnail).setWidth(1280).setHeight(720));
        }
        String hqThumbnail = hqThumbnail(video.id);
        if (!hqThumbnail.equals(trim) && !hqThumbnail.equals(maxresThumbnail)) {
            thumbnails.addThumb(new VideoListProto.Thumbnails.Thumbnail().setUrl(hqThumbnail).setWidth(480).setHeight(360));
        }
        return thumbnails;
    }

    private static VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData videoSections(List list, long j) {
        return videoSections(list, j, false, NO_AVATARS);
    }

    private static VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData videoSections(List list, long j, boolean z, Map map) {
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
        if (z) {
            Iterator it = list.iterator();
            while (it.hasNext()) {
                InnertubeEndpoint.Video video = (InnertubeEndpoint.Video) it.next();
                VideoListProto.ItemSectionRenderer itemSectionRenderer = new VideoListProto.ItemSectionRenderer();
                VideoListProto.ItemSectionRenderer.IcsContents icsContents = new VideoListProto.ItemSectionRenderer.IcsContents();
                icsContents.addFeedVideo(browseFeedVideo(video, (String) map.get(video.channelId), j));
                itemSectionRenderer.addIcsContent(icsContents);
                if (AppVersion.current().hasModernLayoutFamily()) {
                    ProtoWriter protoWriter = new ProtoWriter();
                    protoWriter.writeBool(1, false);
                    itemSectionRenderer.addRawField(CHIP_STYLE_HOME_FILTER, protoWriter.toByteArray());
                }
                tabContent.addSection(itemSectionRenderer);
            }
        } else {
            Iterator it2 = list.iterator();
            while (it2.hasNext()) {
                InnertubeEndpoint.Video video2 = (InnertubeEndpoint.Video) it2.next();
                VideoListProto.ItemSectionRenderer.IcsContents icsContents2 = new VideoListProto.ItemSectionRenderer.IcsContents();
                icsContents2.addVideo(browseVideo(video2, null, j));
                tabContent.addSection(new VideoListProto.ItemSectionRenderer().addIcsContent(icsContents2));
            }
        }
        return tabContent;
    }

    public static boolean shortsShelfEnabled() {
        Config peek = Config.peek();
        return AppVersion.current().atLeast(15, 33) && (peek == null || peek.getBool("shorts_shelf", true));
    }

    private static VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData withShortsShelf(VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData contentActualData, VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData contentActualData2) {
        byte[] shortsShelf;
        String str = (String) ACTIVE_CHIP.get();
        if (shortsShelfEnabled() && ((str == null || str.isEmpty()) && (shortsShelf = shortsShelf(ShortsFeed.shelf(Config.peek()))) != null)) {
            contentActualData.addSection(new VideoListProto.ItemSectionRenderer().addRawField(1, rawField(REEL_SHELF_RENDERER, shortsShelf)));
        }
        for (int i = 0; i < contentActualData2.getSectionCount(); i++) {
            contentActualData.addSection(contentActualData2.getSection(i));
        }
        return contentActualData;
    }

    private static void addPosts(VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData contentActualData) {
        List<ChannelEndpoint.Post> list = (List) HOME_POSTS.get();
        String str = (String) ACTIVE_CHIP.get();
        if (list == null) {
            return;
        }
        if (str == null || str.isEmpty()) {
            int i = 2;
            for (ChannelEndpoint.Post post : list) {
                if (i <= contentActualData.getSectionCount()) {
                    contentActualData.getSectionList().add(i, new VideoListProto.ItemSectionRenderer().addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addPost(communityPost(post))));
                    i += CHIP_STYLE_HOME_FILTER;
                } else {
                    return;
                }
            }
        }
    }

    private static byte[] shortsShelf(List list) {
        if (list.isEmpty()) {
            return null;
        }
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(1, reelText("Shorts"));
        for (int i = 0; i < list.size() && i < 10; i++) {
            protoWriter.writeBytes(3, reelItem((InnertubeEndpoint.Video) list.get(i)));
        }
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeInt32(1, ICON_SHORTS_RED);
        protoWriter.writeBytes(AUTOPLAY_SECONDS, protoWriter2.toByteArray());
        protoWriter.writeBytes(REEL_STYLE_SHORTS_VIDEO, reelText("beta"));
        protoWriter.writeBytes(7, reelCardSize(SHORTS_WIDTH_PORTRAIT, SHORTS_WIDTH_LANDSCAPE));
        return protoWriter.toByteArray();
    }

    private static byte[] reelItem(InnertubeEndpoint.Video video) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(2, reelText(video.title));
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(1, YoutubeiEndpoint.thumbnail(hqThumbnail(video.id), 480, 360));
        protoWriter.writeBytes(4, protoWriter2.toByteArray());
        long parseCount = parseCount(video.views);
        if (parseCount > 0) {
            protoWriter.writeBytes(3, reelText(shortCount(parseCount, "views")));
        }
        ProtoWriter protoWriter3 = new ProtoWriter();
        protoWriter3.writeString(1, video.id);
        protoWriter3.writeInt32(PIVOT_BAR_VERSION, 2);
        protoWriter3.writeString(PANEL_DRAGGABLE_FIELD, "reel:" + video.id);
        protoWriter.writeBytes(AUTOPLAY_SECONDS, rawField(139608561, protoWriter3.toByteArray()));
        protoWriter.writeBytes(REEL_STYLE_SHORTS_VIDEO, videoMenu(video.id, video.title));
        protoWriter.writeInt32(14, REEL_STYLE_SHORTS_VIDEO);
        return rawField(REEL_ITEM_RENDERER, protoWriter.toByteArray());
    }

    private static byte[] reelCardSize(float f, float f2) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeFixed32(1, Float.floatToIntBits(f));
        protoWriter.writeFixed32(2, Float.floatToIntBits(f2));
        protoWriter.writeFixed32(3, Float.floatToIntBits(SHORTS_ASPECT));
        return protoWriter.toByteArray();
    }

    private static byte[] finishBrowse(VideoListProto.Root root, VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer singleColumnBrowseResultsRenderer, VideoListProto.Root.HeaderRender headerRender) {
        root.addContents(new VideoListProto.Root.ResponseBody().addBrowseData(singleColumnBrowseResultsRenderer));
        if (headerRender != null) {
            root.addHeader(headerRender);
        }
        return root.toByteArray();
    }

    private static VideoListProto.Root.HeaderRender textHeader(String str) {
        return new VideoListProto.Root.HeaderRender().addContent(new VideoListProto.Root.HeaderRender.HeaderContent().addText(browseRuns(str)));
    }

    static byte[] home(int i, List list, List list2, long j, Map map) {
        return home(i, list, list2, j, map, null, null);
    }

    static byte[] home(int i, List list, List list2, long j, Map map, List list3) {
        return home(i, list, list2, j, map, list3, null);
    }

    private static VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData v11SubscriptionsContent(List list, long j) {
        List list2;
        if (list == null || list.isEmpty()) {
            list2 = new ArrayList();
        } else {
            list2 = list;
        }
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData videoSections = videoSections(list2, j);
        if (videoSections.getSectionCount() > 0) {
            String tr = tr("Videos only");
            videoSections.getSection(0).setHeader(new SortMenuProto(tr, new String[]{tr}, new ProtoMessage[]{browseNavigation("FEsubscriptions", null, null)}, 0).withoutIcon().header(tr));
        }
        return videoSections;
    }

    static byte[] home(int i, List list, List list2, long j, Map map, List list3, List list4) {
        return home(i, list, list2, j, map, list3, list4, null);
    }

    public static byte[] home(int i, List list, List list2, long j, Map map, List list3, List list4, String str) {
        boolean z = i >= 11;
        VideoListProto.Root browseRoot = browseRoot();
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer singleColumnBrowseResultsRenderer = new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer();
        if (i == 1) {
            VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
            List list5 = !list2.isEmpty() ? list2 : list;
            if (!list5.isEmpty()) {
                tabContent.addShelf(tvMixesShelf(list5));
            }
            if (!list.isEmpty()) {
                tabContent.addShelf(tvVideoShelf("Recommended", list, j));
            }
            singleColumnBrowseResultsRenderer.addTab(tab("FEwhat_to_watch", "Home", true, 0, tabContent));
            return finishBrowse(browseRoot, singleColumnBrowseResultsRenderer, null);
        }
        if (i >= PIVOT_BAR_VERSION) {
            boolean hasWideVideoCards = AppVersion.current().hasWideVideoCards();
            VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData withShortsShelf = withShortsShelf(videoSections(list.subList(0, Math.min(1, list.size())), j, hasWideVideoCards, map), videoSections(list.subList(Math.min(1, list.size()), list.size()), j, hasWideVideoCards, map));
            addPosts(withShortsShelf);
            VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs tab = tab("FEwhat_to_watch", "Home", true, 0, withShortsShelf);
            if (AppVersion.current().atLeast(15, 33)) {
                addChipRow(tab, homeChipCloud());
            }
            singleColumnBrowseResultsRenderer.addTab(tab);
            return finishBrowse(browseRoot, singleColumnBrowseResultsRenderer, null);
        }
        singleColumnBrowseResultsRenderer.addTab(tab("FEwhat_to_watch", "Home", str == null || !z, !z ? 0 : 65, videoSections(list, j)));
        if (!z) {
            singleColumnBrowseResultsRenderer.addTab(tab("FEmusic", "Music", false, 0, videoSections(list2, j)));
            return finishBrowse(browseRoot, singleColumnBrowseResultsRenderer, textHeader("What to watch"));
        }
        singleColumnBrowseResultsRenderer.addTab(tab("FEtrending", "Trending", "FEtrending".equals(str), ICON_TAB_TRENDING, videoSections(list2, j)));
        ChannelBarProto channelBarProto = null;
        if (list4 != null && !list4.isEmpty()) {
            ArrayList arrayList = new ArrayList();
            Iterator it = list4.iterator();
            while (it.hasNext()) {
                String[] strArr = (String[]) it.next();
                arrayList.add(new ChannelBarProto.Channel(strArr[0], strArr[1], avatarOrDefault(strArr[2])));
            }
            channelBarProto = new ChannelBarProto(arrayList).withTitles().withPinnedButton(tr("All"), ALL_CHANNELS);
        }
        singleColumnBrowseResultsRenderer.addTab(tab("FEsubscriptions", "Subscriptions", "FEsubscriptions".equals(str), ICON_V11_TAB_SUBSCRIPTIONS, v11SubscriptionsContent((list3 == null || list3.isEmpty()) ? list : list3, j), channelBarProto, null));
        singleColumnBrowseResultsRenderer.addTab(v11AccountTab("FEaccount".equals(str)));
        return finishBrowse(browseRoot, singleColumnBrowseResultsRenderer, textHeader("YouTube"));
    }

    static byte[] v11AccountHeader() {
        String accountName = YouTubeAuth.accountName();
        String storedEmail = YouTubeAuth.storedEmail();
        if (storedEmail.isEmpty()) {
            storedEmail = YouTubeAuth.accountEmail();
        }
        String accountPhoto = YouTubeAuth.accountPhoto();
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(1, YoutubeiEndpoint.formattedString(!accountName.isEmpty() ? accountName : storedEmail));
        if (!accountPhoto.isEmpty()) {
            ProtoWriter protoWriter2 = new ProtoWriter();
            protoWriter2.writeBytes(1, YoutubeiEndpoint.thumbnail(largeAvatar(accountPhoto), 240, 240));
            protoWriter.writeBytes(2, protoWriter2.toByteArray());
        }
        String ownChannel = YouTubeAuth.ownChannel();
        if (!ownChannel.isEmpty()) {
            try {
                ChannelEndpoint.ChannelInfo fetchChannelInfo = ChannelEndpoint.fetchChannelInfo(ownChannel, Config.peek());
                if (fetchChannelInfo != null && !fetchChannelInfo.banner.isEmpty()) {
                    ProtoWriter protoWriter3 = new ProtoWriter();
                    protoWriter3.writeBytes(1, YoutubeiEndpoint.thumbnail(fetchChannelInfo.banner, 1060, 175));
                    protoWriter.writeBytes(3, protoWriter3.toByteArray());
                }
            } catch (Exception e) {
                Log.w("YoutubeiResponses", "account banner: " + e);
            }
            protoWriter.writeBytes(5, browseNavigation(ownChannel, null, null).toByteArray());
        }
        ProtoWriter protoWriter4 = new ProtoWriter();
        protoWriter4.writeBytes(1, iconBytes(ICON_FAB_VIDEOCAM));
        protoWriter4.writeBytes(3, YoutubeiEndpoint.uploadFabEndpoint());
        protoWriter4.writeBytes(4, stringField(1, tr("Upload")));
        protoWriter.writeBytes(CHIP_STYLE_HOME_FILTER, rawField(HEADER_FAB_RENDERER, protoWriter4.toByteArray()));
        return YoutubeiEndpoint.bytesField(77195710, protoWriter.toByteArray());
    }

    private static VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs v11AccountTab(boolean z) {
        if (!YouTubeAuth.signedIn()) {
            VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
            VideoListProto.ItemSectionRenderer itemSectionRenderer = new VideoListProto.ItemSectionRenderer();
            itemSectionRenderer.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLinkEndpoint(tr("Sign in"), ICON_TAB_ACCOUNT, YoutubeiEndpoint.bytesField(49706687, new byte[0]))));
            tabContent.addSection(itemSectionRenderer);
            return tab("FEaccount", "Account", z, ICON_TAB_ACCOUNT, tabContent);
        }
        return attachParts(null, "FEaccount", "Account", z, ICON_TAB_ACCOUNT, v11AccountParts(false));
    }

    private static VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs attachParts(VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs tabs, String str, String str2, boolean z, int i, List list) {
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs tab = tab(str, str2, z, i, (VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData) list.get(0));
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData contentArray = tab.getTabRender(0).getContentsEntry(0).getContentArray(0);
        for (int i2 = 1; i2 < list.size(); i2++) {
            contentArray.addC((VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData) list.get(i2));
        }
        if ("FEaccount".equals(str)) {
            tab.getTabRender(0).addRawField(7, v11AccountHeader());
        }
        return tab;
    }

    private static VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData onePart(VideoListProto.ItemSectionRenderer itemSectionRenderer) {
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
        tabContent.addSection(itemSectionRenderer);
        return tabContent;
    }

    private static List v11AccountParts(boolean z) {
        ArrayList arrayList = new ArrayList();
        VideoListProto.ItemSectionRenderer itemSectionRenderer = new VideoListProto.ItemSectionRenderer();
        itemSectionRenderer.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLink(tr("History"), 2, "FEhistory")));
        itemSectionRenderer.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLink(tr("My videos"), 10, "FEmy_videos")));
        itemSectionRenderer.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLink(!isPolish() ? "Watch Later" : tr("Watch later"), 3, "VLWL")));
        arrayList.add(onePart(itemSectionRenderer));
        VideoListProto.ItemSectionRenderer itemSectionRenderer2 = new VideoListProto.ItemSectionRenderer();
        String tr = tr("A-Z");
        itemSectionRenderer2.setHeader(new SortMenuProto(tr, new String[]{tr}, new ProtoMessage[]{browseNavigation("FEaccount", null, null)}, 0).withoutIcon().header(tr("Library") + " (" + tr + ")"));
        itemSectionRenderer2.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLink(tr("Liked videos"), ICON_LIKES_PLAYLIST, "VLLL")));
        ArrayList<String[]> arrayList2 = new ArrayList();
        try {
            for (String[] strArr : (Iterable<String[]>) (Iterable) InnertubeEndpoint.accountPlaylists(Config.peek())) {
                if (!strArr[0].equals("WL") && !strArr[0].equals("LL")) {
                    arrayList2.add(strArr);
                }
            }
        } catch (Exception e) {
            Log.w("YoutubeiResponses", "account playlists: " + e);
        }
        Collections.sort(arrayList2, new TitleOrder());
        for (String[] strArr2 : arrayList2) {
            itemSectionRenderer2.addIcsContent(libraryRow(strArr2, strArr2[1], 0));
        }
        arrayList.add(onePart(itemSectionRenderer2));
        VideoListProto.ItemSectionRenderer itemSectionRenderer3 = new VideoListProto.ItemSectionRenderer();
        itemSectionRenderer3.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLinkEndpoint(tr("Get YouTube Red"), 117, YoutubeiEndpoint.urlEndpoint("https://www.youtube.com/red"))));
        arrayList.add(onePart(itemSectionRenderer3));
        if (z) {
            VideoListProto.ItemSectionRenderer itemSectionRenderer4 = new VideoListProto.ItemSectionRenderer();
            itemSectionRenderer4.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLinkEndpoint(tr("Switch account"), 182, YoutubeiEndpoint.bytesField(49706687, new byte[0]))));
            itemSectionRenderer4.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLinkEndpoint(tr("Sign out"), 381, YoutubeiEndpoint.bytesField(54240896, new byte[0]))));
            itemSectionRenderer4.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLinkEndpoint(tr("Settings"), 44, YoutubeiEndpoint.bytesField(50078082, new byte[0]))));
            arrayList.add(onePart(itemSectionRenderer4));
        }
        return arrayList;
    }

    private static VideoListProto.AccountTabLink browseLink(String str, int i, String str2) {
        VideoListProto.AccountTabLink addText = new VideoListProto.AccountTabLink().setIconData(new VideoListProto.AccountTabLink.Icon().setIconType(i)).addText(browseRuns(str));
        if (str2 != null) {
            addText.setNavigation(browseNavigation(str2, null, null));
        }
        return addText;
    }

    private static VideoListProto.AccountTabLink browseLinkEndpoint(String str, int i, byte[] bArr) {
        VideoListProto.AccountTabLink addText = new VideoListProto.AccountTabLink().setIconData(new VideoListProto.AccountTabLink.Icon().setIconType(i)).addText(browseRuns(str));
        if (bArr != null) {
            addText.setRawNavigation(bArr);
        }
        return addText;
    }

    private static byte[] linkPage(String str, String str2, List list) {
        return linkPage(str, str2, list, true);
    }

    private static byte[] linkPage(String str, String str2, List list, boolean z) {
        VideoListProto.ItemSectionRenderer itemSectionRenderer = new VideoListProto.ItemSectionRenderer();
        Iterator it = list.iterator();
        while (it.hasNext()) {
            itemSectionRenderer.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink((VideoListProto.AccountTabLink) it.next()));
        }
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
        tabContent.addSection(itemSectionRenderer);
        return finishBrowse(browseRoot(), new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer().addTab(tab(str, str2, true, 0, tabContent)), !z ? null : textHeader(str2));
    }

    private static byte[] coloredText(String str, int i) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeString(1, str);
        protoWriter.writeUInt32(AUTOPLAY_SECONDS, i);
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(1, protoWriter.toByteArray());
        return protoWriter2.toByteArray();
    }

    private static VideoListProto.AccountTabLink tintIcon(VideoListProto.AccountTabLink accountTabLink) {
        accountTabLink.setTintIcon(true);
        return accountTabLink;
    }

    private static VideoListProto.ItemSectionRenderer.IcsContents libraryRow(String[] strArr, String str, int i) {
        if (i == 0 && AppVersion.current().atLeast(PANEL_DRAGGABLE_FIELD, 0)) {
            ProtoWriter protoWriter = new ProtoWriter();
            protoWriter.writeBytes(72426385, rawField(1, browseThumbnails(!strArr[3].isEmpty() ? strArr[3] : DEFAULT_PLAYLIST_THUMB, 120, 90).toByteArray()));
            ProtoWriter protoWriter2 = new ProtoWriter();
            protoWriter2.writeMessage(1, browseRuns(str));
            protoWriter2.writeMessage(2, browseRuns(videoCount(strArr[2])));
            protoWriter2.writeBytes(3, protoWriter.toByteArray());
            protoWriter2.writeMessage(4, browseNavigation("VL" + strArr[0], null, null));
            return new VideoListProto.ItemSectionRenderer.IcsContents().setCompactList(protoWriter2.toByteArray());
        }
        VideoListProto.AccountTabLink navigation = new VideoListProto.AccountTabLink().addText(browseRuns(str)).setSubtitle(browseRuns(videoCount(strArr[2]))).setNavigation(browseNavigation("VL" + strArr[0], null, null));
        if (i != 0) {
            navigation.setIconData(new VideoListProto.AccountTabLink.Icon().setIconType(i));
            tintIcon(navigation);
        } else {
            navigation.setImage(browseThumbnails(!strArr[3].isEmpty() ? strArr[3] : DEFAULT_PLAYLIST_THUMB, 120, 90));
        }
        return new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(navigation);
    }

    static String videoCount(String str) {
        String replaceAll = str.replaceAll("[^0-9]", "");
        if (replaceAll.isEmpty() || replaceAll.equals("0")) {
            return !isPolish() ? "No videos" : "Brak filmów";
        }
        try {
            long parseLong = Long.parseLong(replaceAll);
            String format = String.format(Locale.US, "%,d", Long.valueOf(parseLong));
            if (!isPolish()) {
                return format + (parseLong != 1 ? " videos" : " video");
            }
            String replace = format.replace(',', ' ');
            if (parseLong == 1) {
                return "1 film";
            }
            long j = parseLong % 100;
            long j2 = parseLong % 10;
            return (j2 >= 2 && j2 <= 4 && (j < 12 || j > 14)) ? replace + " filmy" : replace + " filmów";
        } catch (NumberFormatException e) {
            return str;
        }
    }

    public static byte[] library(List list, List list2) {
        if (list.isEmpty()) {
            return library();
        }
        String[] strArr = null;
        String[] strArr2 = null;
        Iterator it = list.iterator();
        while (it.hasNext()) {
            String[] strArr3 = (String[]) it.next();
            if (strArr3[0].equals("WL")) {
                strArr = strArr3;
            } else if (strArr3[0].equals("LL")) {
                strArr2 = strArr3;
            }
        }
        VideoListProto.ItemSectionRenderer itemSectionRenderer = new VideoListProto.ItemSectionRenderer();
        itemSectionRenderer.setHeader(new SortMenuProto.TitleHeader(tr("Playlists")));
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(CREATE_PLAYLIST_ENDPOINT, new byte[0]);
        itemSectionRenderer.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(new VideoListProto.AccountTabLink().setImage(browseThumbnails(ADD_ICON_URL, 96, 96)).setRawTitle(coloredText(tr("New playlist"), -15303994)).setRawNavigation(protoWriter.toByteArray())));
        if (strArr != null) {
            itemSectionRenderer.addIcsContent(libraryRow(strArr, tr("Watch later"), 3));
        }
        if (strArr2 != null) {
            itemSectionRenderer.addIcsContent(libraryRow(strArr2, tr("Liked videos"), ICON_LIKES_PLAYLIST));
        }
        Iterator it2 = list.iterator();
        while (it2.hasNext()) {
            String[] strArr4 = (String[]) it2.next();
            if (strArr4 != strArr && strArr4 != strArr2) {
                itemSectionRenderer.addIcsContent(libraryRow(strArr4, strArr4[1], 0));
            }
        }
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
        tabContent.addSection(itemSectionRenderer);
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs tab = tab("FElibrary", tr("Library"), true, 0, !list2.isEmpty() ? recentShelf(list2, System.currentTimeMillis()) : tabContent);
        if (!list2.isEmpty()) {
            tab.getTabRender(0).getContentsEntry(0).getContentArray(0).addC(tabContent);
        }
        return finishBrowse(browseRoot(), new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer().addTab(tab), textHeader(tr("Library")));
    }

    public static final class TitleOrder implements Comparator<String[]> {
        private TitleOrder() {
        }

        @Override
        public int compare(String[] strArr, String[] strArr2) {
            return strArr[1].compareToIgnoreCase(strArr2[1]);
        }
    }

    static String unwatchedCount(String str) {
        String replaceAll = str.replaceAll("[^0-9]", "");
        try {
            long parseLong = !replaceAll.isEmpty() ? Long.parseLong(replaceAll) : 0L;
            String format = String.format(Locale.US, "%,d", Long.valueOf(parseLong));
            if (!isPolish()) {
                if (parseLong != 0) {
                    return format + (parseLong != 1 ? " unwatched videos" : " unwatched video");
                }
                return "No unwatched videos";
            }
            String replace = format.replace(',', ' ');
            if (parseLong == 0) {
                return "Brak nieobejrzanych filmów";
            }
            if (parseLong == 1) {
                return "1 nieobejrzany film";
            }
            long j = parseLong % 100;
            long j2 = parseLong % 10;
            return (j2 >= 2 && j2 <= 4 && (j < 12 || j > 14)) ? replace + " nieobejrzane filmy" : replace + " nieobejrzanych filmów";
        } catch (NumberFormatException e) {
            return "";
        }
    }

    private static VideoListProto.ItemSectionRenderer.IcsContents iconRow(String str, int i, VideoListProto.BrowseNavigation browseNavigation) {
        return iconRow(str, i, browseNavigation, null);
    }

    private static VideoListProto.ItemSectionRenderer.IcsContents iconRow(String str, int i, VideoListProto.BrowseNavigation browseNavigation, byte[] bArr) {
        VideoListProto.AccountTabLink addText = new VideoListProto.AccountTabLink().setIconData(new VideoListProto.AccountTabLink.Icon().setIconType(i)).addText(browseRuns(str));
        tintIcon(addText);
        if (browseNavigation != null) {
            addText.setNavigation(browseNavigation);
        } else if (bArr != null) {
            addText.setRawNavigation(bArr);
        }
        return new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(addText);
    }

    private static VideoListProto.ItemSectionRenderer.IcsContents pictureRow(String str, String str2, VideoListProto.BrowseNavigation browseNavigation, byte[] bArr) {
        VideoListProto.AccountTabLink addText = new VideoListProto.AccountTabLink().setImage(browseThumbnails("http://gdata.youtube.com/proxy/icon/" + str2, 96, 96)).addText(browseRuns(str));
        if (browseNavigation != null) {
            addText.setNavigation(browseNavigation);
        } else if (bArr != null) {
            addText.setRawNavigation(bArr);
        }
        return new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(addText);
    }

    private static VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData recentShelf(List list, long j) {
        VideoListProto.ShelfRenderer.Contents.ShelfContents shelfContents = new VideoListProto.ShelfRenderer.Contents.ShelfContents();
        int i = 0;
        boolean atLeast = AppVersion.current().atLeast(14, 38);
        Iterator it = list.iterator();
        while (it.hasNext()) {
            InnertubeEndpoint.Video video = (InnertubeEndpoint.Video) it.next();
            int i2 = i;
            i++;
            if (i2 >= 10) {
                break;
            }
            String hqThumbnail = hqThumbnail(video.id);
            if (atLeast) {
                VideoCardProto navigation = new VideoCardProto().setThumbnail(browseThumbnails(hqThumbnail, 640, 360)).setTitle(browseRuns(video.title)).setAuthor(browseRuns(video.channel)).setNavigation(new VideoListProto.NavigationData().setNavProperties(new VideoListProto.NavigationData.NavData().setNavId(video.id)));
                String lengthText = lengthText(video.duration);
                if (lengthText != null && !lengthText.isEmpty()) {
                    navigation.setDuration(browseRuns(lengthText));
                }
                shelfContents.addContent(new VideoListProto.ShelfRenderer.Contents.ShelfContents.ShelfContentsContents().addVideoCard(navigation));
            } else {
                VideoListProto.CompactVideoRenderer browseVideo = browseVideo(video, video.channelAvatar, j);
                if (video.percentWatched > 0) {
                    browseVideo.setThumblist(browseThumbnails(hqThumbnail, 640, 360));
                }
                shelfContents.addContent(new VideoListProto.ShelfRenderer.Contents.ShelfContents.ShelfContentsContents().addVideo(browseVideo));
            }
        }
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
        tabContent.addShelf(new VideoListProto.ShelfRenderer().setHeader(new VideoListProto.ShelfRenderer.ShelfHeader().addContent(new VideoListProto.ShelfRenderer.ShelfHeader.Contents().setShelfName(tr("Recent")))).setContent(new VideoListProto.ShelfRenderer.Contents().setHorizontalList(shelfContents)));
        return tabContent;
    }

    public static byte[] library(List list, List list2, String str, boolean z) {
        long currentTimeMillis = System.currentTimeMillis();
        String[] strArr = null;
        String[] strArr2 = null;
        ArrayList<String[]> arrayList = new ArrayList();
        Iterator it = list.iterator();
        while (it.hasNext()) {
            String[] strArr3 = (String[]) it.next();
            if (strArr3[0].equals("WL")) {
                strArr = strArr3;
            } else if (strArr3[0].equals("LL")) {
                strArr2 = strArr3;
            } else {
                arrayList.add(strArr3);
            }
        }
        if (z) {
            Collections.sort(arrayList, new TitleOrder());
        }
        ArrayList arrayList2 = new ArrayList();
        if (!list2.isEmpty()) {
            arrayList2.add(recentShelf(list2, currentTimeMillis));
        }
        VideoListProto.ItemSectionRenderer itemSectionRenderer = new VideoListProto.ItemSectionRenderer();
        itemSectionRenderer.addIcsContent(iconRow(tr("History"), 2, browseNavigation("FEhistory", null, null)));
        itemSectionRenderer.addIcsContent(iconRow(tr("My videos"), 658, browseNavigation("FEmy_videos", null, null)));
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeString(1, PURCHASES_URL);
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(URL_ENDPOINT, protoWriter.toByteArray());
        itemSectionRenderer.addIcsContent(iconRow(tr("Purchases"), 4, null, protoWriter2.toByteArray()));
        VideoListProto.AccountTabLink navigation = new VideoListProto.AccountTabLink().setIconData(new VideoListProto.AccountTabLink.Icon().setIconType(3)).addText(browseRuns(tr("Watch later"))).setNavigation(browseNavigation("VLWL", null, null));
        tintIcon(navigation);
        if (strArr != null) {
            String unwatchedCount = unwatchedCount(strArr[2]);
            if (!unwatchedCount.isEmpty()) {
                navigation.setSubtitle(browseRuns(unwatchedCount));
            }
        }
        itemSectionRenderer.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(navigation));
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
        tabContent.addSection(itemSectionRenderer);
        arrayList2.add(tabContent);
        VideoListProto.ItemSectionRenderer itemSectionRenderer2 = new VideoListProto.ItemSectionRenderer();
        itemSectionRenderer2.setHeader(new SortMenuProto.TitleHeader(tr("Available offline")));
        VideoListProto.AccountTabLink subtitle = new VideoListProto.AccountTabLink().setIconData(new VideoListProto.AccountTabLink.Icon().setIconType(147)).addText(browseRuns(tr("Downloads"))).setSubtitle(browseRuns("4 videos"));
        ProtoWriter protoWriter3 = new ProtoWriter();
        protoWriter3.writeBytes(AppVersion.current().major >= ICON_LIKES_PLAYLIST ? OFFLINE_ENDPOINT : DOWNLOADS_PAGE_ENDPOINT, new byte[0]);
        subtitle.setRawNavigation(protoWriter3.toByteArray());
        tintIcon(subtitle);
        itemSectionRenderer2.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(subtitle));
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent2 = tabContent();
        tabContent2.addSection(itemSectionRenderer2);
        arrayList2.add(tabContent2);
        VideoListProto.ItemSectionRenderer itemSectionRenderer3 = new VideoListProto.ItemSectionRenderer();
        String tr = tr("Recently added");
        String tr2 = tr("A-Z");
        itemSectionRenderer3.setHeader(new SortMenuProto(!z ? tr : tr2, new String[]{tr, tr2}, new ProtoMessage[]{browseNavigation("FElibrary", LIBRARY_SORT_ADDED, null), browseNavigation("FElibrary", LIBRARY_SORT_AZ, null)}, !z ? 0 : 1).withoutIcon().header(tr("Playlists")));
        ProtoWriter protoWriter4 = new ProtoWriter();
        protoWriter4.writeBytes(CREATE_PLAYLIST_ENDPOINT, new byte[0]);
        itemSectionRenderer3.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(new VideoListProto.AccountTabLink().setRawTitle(coloredText(tr("New playlist"), -15303994)).setImage(browseThumbnails(ADD_ICON_URL, 96, 96)).setRawNavigation(protoWriter4.toByteArray())));
        if (strArr2 != null) {
            itemSectionRenderer3.addIcsContent(libraryRow(strArr2, tr("Liked videos"), ICON_LIKES_PLAYLIST));
        }
        for (String[] strArr4 : arrayList) {
            itemSectionRenderer3.addIcsContent(libraryRow(strArr4, strArr4[1], 0));
        }
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent3 = tabContent();
        tabContent3.addSection(itemSectionRenderer3);
        arrayList2.add(tabContent3);
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs tab = tab("FElibrary", tr("Library"), true, 0, (VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData) arrayList2.get(0));
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData contentArray = tab.getTabRender(0).getContentsEntry(0).getContentArray(0);
        for (int i = 1; i < arrayList2.size(); i++) {
            contentArray.addC((VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData) arrayList2.get(i));
        }
        return finishBrowse(browseRoot(), new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer().addTab(tab), textHeader(tr("Library")));
    }

    private static VideoListProto.AccountTabLink popularLink() {
        return !AppVersion.current().hasExplore() ? browseLink("Popular on YouTube", ICON_TAB_TRENDING, "FEtrending") : browseLink("Explore", ICON_PIVOT_EXPLORE, "FEexplore");
    }

    static byte[] library() {
        ArrayList arrayList = new ArrayList();
        arrayList.add(popularLink());
        arrayList.add(browseLink("Music", ICON_MIX, "FEmusic"));
        return linkPage("FElibrary", "Library", arrayList);
    }

    public static byte[] explorePage(String str, List list, long j, Map map) {
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
        if ("list".equals(Config.peek().getString("explore_style", "tiles"))) {
            VideoListProto.ItemSectionRenderer itemSectionRenderer = new VideoListProto.ItemSectionRenderer();
            for (String[] strArr : EXPLORE_TILES) {
                itemSectionRenderer.addIcsContent(pictureRow(tr(strArr[0]), "explore_" + strArr[1] + ".png", browseNavigation("FEexplore", str + strArr[2], null), null));
            }
            tabContent.addSection(itemSectionRenderer);
        } else {
            RawFieldsMessage rawFieldsMessage = new RawFieldsMessage();
            for (String[] strArr2 : EXPLORE_TILES) {
                ProtoWriter protoWriter = new ProtoWriter();
                protoWriter.writeBytes(2, browseThumbnails("http://gdata.youtube.com/proxy/icon/exploretile_" + strArr2[1] + ".png", 480, 270).toByteArray());
                protoWriter.writeBytes(3, browseRuns("").toByteArray());
                protoWriter.writeBytes(AUTOPLAY_SECONDS, browseNavigation("FEexplore", str + strArr2[2], null).toByteArray());
                rawFieldsMessage.addBytes(1, rawField(GRID_VIDEO_RENDERER, protoWriter.toByteArray()));
            }
            tabContent.addShelf(new VideoListProto.ShelfRenderer().setContent(new VideoListProto.ShelfRenderer.Contents().setGrid(rawFieldsMessage)));
        }
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData videoSections = videoSections(list, j, true, map);
        if (videoSections.getSectionCount() > 0) {
            videoSections.getSection(0).setHeader(new SortMenuProto.TitleHeader(tr("Trending videos")));
        }
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs tab = tab("FEexplore", tr("Explore"), true, 0, tabContent);
        tab.getTabRender(0).getContentsEntry(0).getContentArray(0).addC(videoSections);
        return finishBrowse(browseRoot(), new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer().addTab(tab), null);
    }

    private static byte[] subscriptionsPromo() {
        return zeroStatePromo("Don't miss new videos", "Sign in to see updates from your favourite YouTube channels", "SIGN IN", "subscriptions_v2.png");
    }

    private static byte[] zeroStatePromo(String str, String str2, String str3, String str4) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeUInt32(1, -16359468);
        protoWriter.writeUInt32(2, -1);
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(ICON_MIX, rawField(118483990, protoWriter.toByteArray()));
        protoWriter2.writeBytes(5, formattedBytes(tr(str3)));
        protoWriter2.writeBytes(REEL_STYLE_SHORTS_VIDEO, rawField(49706687, new byte[0]));
        ProtoWriter protoWriter3 = new ProtoWriter();
        protoWriter3.writeBytes(1, formattedBytes(tr(str)));
        protoWriter3.writeBytes(2, formattedBytes(tr(str2)));
        protoWriter3.writeMessage(7, browseThumbnails("http://gdata.youtube.com/proxy/icon/" + str4, 200, 200));
        protoWriter3.writeBytes(AUTOPLAY_SECONDS, rawField(BUTTON_RENDERER, protoWriter2.toByteArray()));
        return protoWriter3.toByteArray();
    }

    public static byte[] libraryZeroState() {
        VideoListProto.ItemSectionRenderer addIcsContent = new VideoListProto.ItemSectionRenderer().addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().setBackgroundPromo(zeroStatePromo("Enjoy your favorite videos", "Sign in to access videos that you’ve liked or saved", "Sign in", "library_v2.png")));
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
        tabContent.addSection(addIcsContent);
        return finishBrowse(browseRoot(), new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer().addTab(tab("FElibrary", tr("Library"), true, 0, tabContent)), textHeader(tr("Library")));
    }

    public static byte[] subscriptions(boolean z) {
        if (!z && AppVersion.current().atLeast(PANEL_DRAGGABLE_FIELD, 0)) {
            VideoListProto.ItemSectionRenderer addIcsContent = new VideoListProto.ItemSectionRenderer().addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().setBackgroundPromo(subscriptionsPromo()));
            VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
            tabContent.addSection(addIcsContent);
            return finishBrowse(browseRoot(), new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer().addTab(tab("FEsubscriptions", tr("Subscriptions"), true, 0, tabContent)), textHeader(tr("Subscriptions")));
        }
        ArrayList arrayList = new ArrayList();
        arrayList.add(browseLink(tr(!z ? "Subscriptions need an account, which the proxy cannot sign in to" : "No subscription videos available."), ICON_PIVOT_SUBSCRIPTIONS, null));
        arrayList.add(popularLink());
        arrayList.add(browseLink("Music", ICON_MIX, "FEmusic"));
        return linkPage("FEsubscriptions", "Subscriptions", arrayList);
    }

    public static byte[] account() {
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs tab;
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
        List list = null;
        if (YouTubeAuth.signedIn() && AppVersion.current().major < PIVOT_BAR_VERSION) {
            list = v11AccountParts(true);
            tabContent = (VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData) list.get(0);
        } else if (YouTubeAuth.signedIn()) {
            VideoListProto.ItemSectionRenderer itemSectionRenderer = new VideoListProto.ItemSectionRenderer();
            itemSectionRenderer.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLink(tr("History"), 4, "FEhistory")));
            itemSectionRenderer.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLink(tr("My videos"), 34, "FEmy_videos")));
            itemSectionRenderer.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLink(tr("Notifications"), ICON_NOTIFICATIONS, "FEnotifications_inbox")));
            itemSectionRenderer.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLink(tr("Watch later"), 3, "VLWL")));
            tabContent.addSection(itemSectionRenderer);
            VideoListProto.ItemSectionRenderer itemSectionRenderer2 = new VideoListProto.ItemSectionRenderer();
            itemSectionRenderer2.setHeader(new SortMenuProto.TitleHeader(tr("Available offline")));
            itemSectionRenderer2.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLinkEndpoint(tr("Offline videos"), 147, YoutubeiEndpoint.bytesField(OFFLINE_ENDPOINT, new byte[0])).setSubtitle(browseRuns("0 " + tr("videos")))));
            tabContent.addSection(itemSectionRenderer2);
            VideoListProto.ItemSectionRenderer itemSectionRenderer3 = new VideoListProto.ItemSectionRenderer();
            itemSectionRenderer3.setHeader(new SortMenuProto.TitleHeader(tr("Playlists (A-Z)")));
            itemSectionRenderer3.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLink(tr("Liked videos"), ICON_LIKES_PLAYLIST, "VLLL")));
            tabContent.addSection(itemSectionRenderer3);
            VideoListProto.ItemSectionRenderer itemSectionRenderer4 = new VideoListProto.ItemSectionRenderer();
            itemSectionRenderer4.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLinkEndpoint(tr("Switch account"), 182, YoutubeiEndpoint.bytesField(49706687, new byte[0]))));
            itemSectionRenderer4.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLinkEndpoint(tr("Sign out"), 381, YoutubeiEndpoint.bytesField(54240896, new byte[0]))));
            itemSectionRenderer4.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLinkEndpoint(tr("Settings"), 44, YoutubeiEndpoint.bytesField(50078082, new byte[0]))));
            tabContent.addSection(itemSectionRenderer4);
        } else {
            VideoListProto.ItemSectionRenderer itemSectionRenderer5 = new VideoListProto.ItemSectionRenderer();
            itemSectionRenderer5.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLinkEndpoint(tr("Sign in"), ICON_TAB_ACCOUNT, YoutubeiEndpoint.bytesField(49706687, new byte[0]))));
            itemSectionRenderer5.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLink(tr("History"), 4, "FEhistory")));
            itemSectionRenderer5.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(popularLink()));
            itemSectionRenderer5.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLink("Music", ICON_MIX, "FEmusic")));
            itemSectionRenderer5.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAccountLink(browseLinkEndpoint(tr("Settings"), 44, YoutubeiEndpoint.bytesField(50078082, new byte[0]))));
            tabContent.addSection(itemSectionRenderer5);
        }
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer singleColumnBrowseResultsRenderer = new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer();
        if (list != null) {
            tab = attachParts(null, "FEaccount", tr("Account"), true, 0, list);
        } else {
            tab = tab("FEaccount", tr("Account"), true, 0, tabContent);
        }
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer addTab = singleColumnBrowseResultsRenderer.addTab(tab);
        VideoListProto.Root browseRoot = browseRoot();
        if (YouTubeAuth.signedIn() && list == null) {
            String accountName = YouTubeAuth.accountName();
            String storedEmail = YouTubeAuth.storedEmail();
            if (storedEmail.isEmpty()) {
                storedEmail = YouTubeAuth.accountEmail();
            }
            String accountPhoto = YouTubeAuth.accountPhoto();
            ProtoWriter protoWriter = new ProtoWriter();
            protoWriter.writeBytes(1, YoutubeiEndpoint.formattedString(!accountName.isEmpty() ? accountName : storedEmail));
            if (!accountPhoto.isEmpty()) {
                ProtoWriter protoWriter2 = new ProtoWriter();
                protoWriter2.writeBytes(1, YoutubeiEndpoint.thumbnail(largeAvatar(accountPhoto), 240, 240));
                protoWriter.writeBytes(2, protoWriter2.toByteArray());
            }
            if (!storedEmail.isEmpty()) {
                protoWriter.writeBytes(7, YoutubeiEndpoint.formattedString(storedEmail));
                protoWriter.writeBytes(REEL_STYLE_SHORTS_VIDEO, YoutubeiEndpoint.formattedString(storedEmail));
            }
            protoWriter.writeBytes(5, YoutubeiEndpoint.urlEndpoint("https://myaccount.google.com/"));
            protoWriter.writeBytes(CHIP_STYLE_HOME_FILTER, YoutubeiEndpoint.bytesField(49706687, new byte[0]));
            browseRoot.addHeader(new VideoListProto.Root.HeaderRender().setRawHeader(YoutubeiEndpoint.bytesField(77195710, protoWriter.toByteArray())));
        }
        return finishBrowse(browseRoot, addTab, null);
    }

    public static String notificationsLabel() {
        return !AppVersion.current().hasNewPivotIcons() ? "Activity" : "Notifications";
    }

    public static String notificationsPageTitle() {
        return notificationText("Notifications");
    }

    static byte[] notificationsSignedOut() {
        return notificationsSignedOut("FEnotifications_inbox", notificationsPageTitle());
    }

    public static byte[] notificationsSignedOut(String str, String str2) {
        ArrayList arrayList = new ArrayList();
        arrayList.add(browseLink("Sign in to see notifications", ICON_TAB_ACCOUNT, null));
        arrayList.add(popularLink());
        arrayList.add(browseLink("Music", ICON_MIX, "FEmusic"));
        return linkPage(str, str2, arrayList);
    }

    public static byte[] historyList(List list, long j, boolean z, Map map) {
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData videoSections;
        String tr = tr("History");
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeString(2, HISTORY_SEARCH_PARAMS);
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(48687709, protoWriter.toByteArray());
        tabContent.addSection(new VideoListProto.ItemSectionRenderer().setIcsContentFieldNumber(1).addIcsContent(iconRow(tr("Search watch history"), 60, null, protoWriter2.toByteArray())));
        if (list.isEmpty()) {
            ProtoWriter protoWriter3 = new ProtoWriter();
            protoWriter3.writeMessage(1, browseRuns(tr("This list has no videos.")));
            VideoListProto.ItemSectionRenderer.IcsContents icsContents = new VideoListProto.ItemSectionRenderer.IcsContents();
            icsContents.addMessage(protoWriter3.toByteArray());
            videoSections = tabContent();
            videoSections.addSection(new VideoListProto.ItemSectionRenderer().setIcsContentFieldNumber(1).addIcsContent(icsContents));
        } else {
            videoSections = videoSections(list, j, z, map);
        }
        return finishBrowse(browseRoot(), new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer().addTab(new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs().addTabRender(new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer().addContentsEntry(new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry().addContentArray(new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData().addC(tabContent).addC(videoSections))).setSelected(1).setTabIdentifier("FEhistory").setTabTitle(tr))), textHeader(tr));
    }

    public static byte[] videoList(String str, String str2, List list, long j) {
        return videoList(str, str2, list, j, false, NO_AVATARS);
    }

    public static byte[] videoList(String str, String str2, List list, long j, boolean z, Map map) {
        return videoList(str, str2, list, j, z, map, null);
    }

    static byte[] videoList(String str, String str2, List list, long j, boolean z, Map map, List list2) {
        return videoList(str, str2, list, j, z, map, list2, false);
    }

    public static byte[] videoList(String str, String str2, List list, long j, boolean z, Map map, List list2, boolean z2) {
        if (z2 && list2 != null && !list2.isEmpty()) {
            return videoListWithChannelShelf(str, str2, list, j, z, map, list2);
        }
        ChannelBarProto channelBarProto = null;
        ProtoMessage protoMessage = null;
        if (list2 != null && !list2.isEmpty()) {
            ArrayList arrayList = new ArrayList();
            boolean atLeast = AppVersion.current().atLeast(15, 33);
            Iterator it = list2.iterator();
            while (it.hasNext()) {
                String[] strArr = (String[]) it.next();
                String avatarOrDefault = avatarOrDefault(strArr[2]);
                if (atLeast) {
                    avatarOrDefault = ChannelAvatarEndpoint.proxyUrl(avatarOrDefault);
                }
                arrayList.add(new ChannelBarProto.Channel(strArr[0], strArr[1], avatarOrDefault));
            }
            ChannelBarProto channelBarProto2 = new ChannelBarProto(arrayList);
            channelBarProto = (!atLeast ? channelBarProto2.withTitles() : channelBarProto2.withLargerTitles()).withPinnedButton(tr("All"), ALL_CHANNELS);
            String tr = tr("Videos only");
            protoMessage = new SortMenuProto(tr, new String[]{tr}, new ProtoMessage[]{browseNavigation("FEsubscriptions", null, null)}, 0).withoutIcon().header(tr);
        }
        return videoList(str, str2, list, j, z, map, channelBarProto, protoMessage);
    }

    public static final class GridChannelCard extends ProtoMessage {
        ProtoMessage endpoint;
        ProtoMessage name;
        ProtoMessage picture;
        byte[] rawName;

        private GridChannelCard() {
        }

        @Override
        public void writeTo(ProtoWriter protoWriter) {
            if (this.picture != null) {
                protoWriter.writeMessage(2, this.picture);
            }
            if (this.endpoint != null) {
                protoWriter.writeMessage(YoutubeiResponses.CHIP_STYLE_HOME_FILTER, this.endpoint);
            }
            if (this.rawName == null) {
                if (this.name == null) {
                    return;
                }
                protoWriter.writeMessage(YoutubeiResponses.REEL_STYLE_SHORTS_VIDEO, this.name);
                return;
            }
            protoWriter.writeBytes(YoutubeiResponses.REEL_STYLE_SHORTS_VIDEO, this.rawName);
        }

        @Override
        public void mergeFrom(ProtoReader protoReader) throws IOException {
            throw new IOException("write only");
        }
    }

    public static final class GridChannels extends ProtoMessage {
        final List cards;

        private GridChannels() {
            this.cards = new ArrayList();
        }

        @Override
        public void writeTo(ProtoWriter protoWriter) {
            for (final GridChannelCard gridChannelCard : (Iterable<GridChannelCard>) (Iterable) this.cards) {
                protoWriter.writeMessage(1, new ProtoMessage() {
                    @Override
                    public void writeTo(ProtoWriter protoWriter2) {
                        protoWriter2.writeMessage(60373547, gridChannelCard);
                    }

                    @Override
                    public void mergeFrom(ProtoReader protoReader) throws IOException {
                        throw new IOException("write only");
                    }
                });
            }
        }

        @Override
        public void mergeFrom(ProtoReader protoReader) throws IOException {
            throw new IOException("write only");
        }
    }

    private static GridChannelCard gridChannel(String str, String str2, String str3, boolean z) {
        GridChannelCard gridChannelCard = new GridChannelCard();
        gridChannelCard.picture = browseThumbnails(str3, 176, 176);
        gridChannelCard.endpoint = !z ? browseNavigation(str, null, "/channel/" + str) : browseNavigation(str, null, null);
        if (z) {
            gridChannelCard.rawName = coloredText(str2, -15303994);
        } else {
            gridChannelCard.name = browseRuns(str2);
        }
        return gridChannelCard;
    }

    private static byte[] videoListWithChannelShelf(String str, String str2, List list, long j, boolean z, Map map, List list2) {
        GridChannels gridChannels = new GridChannels();
        Iterator it = list2.iterator();
        while (it.hasNext()) {
            String[] strArr = (String[]) it.next();
            gridChannels.cards.add(gridChannel(strArr[0], strArr[1], ChannelAvatarEndpoint.proxyUrl(avatarOrDefault(strArr[2])), false));
        }
        gridChannels.cards.add(gridChannel(ALL_CHANNELS, tr("ALL"), "http://gdata.youtube.com/proxy/icon/transparent.png", true));
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
        tabContent.addShelf(new VideoListProto.ShelfRenderer().setContent(new VideoListProto.ShelfRenderer.Contents().setGrid(gridChannels)));
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs tab = tab(str, str2, true, 0, videoSections(list, j, z, map));
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData contentArray = tab.getTabRender(0).getContentsEntry(0).getContentArray(0);
        String tr = tr("Videos only");
        if (contentArray.getCCount() > 0 && contentArray.getC(0).getSectionCount() > 0) {
            contentArray.getC(0).getSection(0).setHeader(new SortMenuProto(tr, new String[]{tr}, new ProtoMessage[]{browseNavigation("FEsubscriptions", null, null)}, 0).withoutIcon().header(tr));
        }
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData addC = new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData().addC(tabContent);
        for (int i = 0; i < contentArray.getCCount(); i++) {
            addC.addC(contentArray.getC(i));
        }
        tab.getTabRender(0);
        return finishBrowse(browseRoot(), new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer().addTab(new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs().addTabRender(new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer().addContentsEntry(new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry().addContentArray(addC)).setSelected(1).setTabIdentifier(str).setTabTitle(str2))), textHeader(str2));
    }

    public static byte[] categoryChipList(String str, String str2, List list, long j, Map map, String str3, String[] strArr, String str4) {
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs tab = tab(str, str2, true, 0, videoSections(list, j, true, map));
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(1, filterChip(tr("All"), str, "", str4.isEmpty()));
        for (String str5 : strArr) {
            protoWriter.writeBytes(1, filterChip(tr(str5), str, str3 + str5, str5.equals(str4)));
        }
        addChipRow(tab, protoWriter.toByteArray());
        return finishBrowse(browseRoot(), new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer().addTab(tab), textHeader(str2));
    }

    public static byte[] videoList(String str, String str2, List list, long j, boolean z, Map map, ChannelBarProto channelBarProto, ProtoMessage protoMessage) {
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs tab = tab(str, str2, true, 0, videoSections(list, j, z, map));
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData contentArray = tab.getTabRender(0).getContentsEntry(0).getContentArray(0);
        if (channelBarProto != null) {
            contentArray.setSubMenu(channelBarProto);
        }
        byte[] bArr = (byte[]) EXTRA_CHIP_ROW.get();
        if (bArr != null) {
            addChipRow(tab, bArr);
        }
        if (protoMessage != null && contentArray.getCCount() > 0 && contentArray.getC(0).getSectionCount() > 0) {
            contentArray.getC(0).getSection(0).setHeader(protoMessage);
        }
        return finishBrowse(browseRoot(), new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer().addTab(tab), textHeader(str2));
    }

    private static byte[] notificationMessageRenderer() {
        VideoListProto.TextRuns addRun = new VideoListProto.TextRuns().addRun(new VideoListProto.TextRuns.TextRun().setText(notificationText("Your notifications live here")).setBold(0));
        VideoListProto.TextRuns addRun2 = new VideoListProto.TextRuns().addRun(new VideoListProto.TextRuns.TextRun().setText(notificationText("Subscribe to your favorite channels to receive notifications about their latest videos.")).setBold(0));
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeMessage(1, addRun2);
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(101425885, protoWriter.toByteArray());
        ProtoWriter protoWriter3 = new ProtoWriter();
        protoWriter3.writeMessage(1, addRun);
        ProtoWriter protoWriter4 = new ProtoWriter();
        protoWriter4.writeMessage(1, browseThumbnails("http://gdata.youtube.com/proxy/icon/notifications_empty.png", 360, 1050));
        protoWriter4.writeInt32(2, 120);
        protoWriter4.writeInt32(3, 350);
        ProtoWriter protoWriter5 = new ProtoWriter();
        protoWriter5.writeBytes(123268268, protoWriter4.toByteArray());
        protoWriter3.writeBytes(7, protoWriter5.toByteArray());
        protoWriter3.writeBytes(CHIP_STYLE_HOME_FILTER, protoWriter2.toByteArray());
        return protoWriter3.toByteArray();
    }

    static byte[] notificationList(String str, String str2, List list) {
        return notificationList(str, str2, list, "");
    }

    public static byte[] notificationList(String str, String str2, List list, String str3) {
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
        VideoListProto.ItemSectionRenderer itemSectionRenderer = null;
        VideoListProto.ItemSectionRenderer itemSectionRenderer2 = null;
        Iterator it = list.iterator();
        while (it.hasNext()) {
            InnertubeEndpoint.Notification notification = (InnertubeEndpoint.Notification) it.next();
            boolean z = !notification.commentId.isEmpty() && notification.commentId.indexOf(46) < 0;
            if (z && itemSectionRenderer == null) {
                itemSectionRenderer = notificationItemSection();
                itemSectionRenderer.setHeader(new SortMenuProto.TitleHeader(notificationText("Latest comments")));
            }
            if (!z && itemSectionRenderer2 == null) {
                itemSectionRenderer2 = notificationItemSection();
                itemSectionRenderer2.setHeader(new SortMenuProto.TitleHeader(notificationText("More notifications")));
            }
            NotificationProto id = new NotificationProto().setMessage(browseRuns(notification.message)).setSentTime(browseRuns(notification.time)).setId(notification.id);
            if (!notification.avatar.isEmpty()) {
                id.setAvatar(browseThumbnails(notification.avatar, 88, 88));
            }
            String str4 = notification.thumbnail;
            if (str4.isEmpty() && !notification.videoId.isEmpty()) {
                str4 = hqThumbnail(notification.videoId);
            }
            if (!str4.isEmpty()) {
                id.setThumbnail(browseThumbnails(str4, 480, 270));
            }
            if (!notification.videoId.isEmpty()) {
                id.setNavigation(new VideoListProto.NavigationData().setNavProperties(new VideoListProto.NavigationData.NavData().setNavId(notification.videoId)));
            } else if (!notification.browseId.isEmpty()) {
                id.setNavigation(browseNavigation(notification.browseId, null, !notification.browseId.startsWith("UC") ? null : "/channel/" + notification.browseId));
            }
            (!z ? itemSectionRenderer2 : itemSectionRenderer).addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addNotification(id));
        }
        if (itemSectionRenderer != null) {
            tabContent.addSection(itemSectionRenderer);
        }
        if (itemSectionRenderer2 != null) {
            tabContent.addSection(itemSectionRenderer2);
        }
        if (list.isEmpty()) {
            VideoListProto.ItemSectionRenderer.IcsContents icsContents = new VideoListProto.ItemSectionRenderer.IcsContents();
            icsContents.addMessage(notificationMessageRenderer());
            tabContent.addSection(notificationItemSection().addIcsContent(icsContents));
        }
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs tab = tab(str, str2, true, 0, tabContent);
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData contentArray = tab.getTabRender(0).getContentsEntry(0).getContentArray(0);
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(1, filterChip(notificationText("All"), "FEnotifications_inbox", "", str3.isEmpty()));
        protoWriter.writeBytes(1, filterChip(notificationText("Comments"), "FEnotifications_comments", "", "comments".equals(str3)));
        protoWriter.writeBytes(1, filterChip(notificationText("Mentions"), "FEnotifications_mentions", "", "mentions".equals(str3)));
        contentArray.setSubMenu(new EncodedProtoMessage(rawField(FEED_FILTER_CHIP_BAR, protoWriter.toByteArray())));
        return finishBrowse(browseRoot(), new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer().addTab(tab), textHeader(str2));
    }

    private static VideoListProto.ItemSectionRenderer notificationItemSection() {
        return new VideoListProto.ItemSectionRenderer().setIcsContentFieldNumber(1);
    }

    static byte[] channel(ChannelEndpoint.ChannelInfo channelInfo, List list, List list2, long j, String str, List list3, int i, String str2, String str3) {
        return channel(channelInfo, list, list2, j, str, list3, i, str2, str3, -1, new ArrayList());
    }

    public static byte[] channel(ChannelEndpoint.ChannelInfo channelInfo, List list, List list2, long j, String str, List list3, int i, String str2, String str3, int i2, List list4) {
        String str4 = channelInfo.id;
        String str5 = !channelInfo.name.isEmpty() ? channelInfo.name : str4;
        VideoListProto.Root browseRoot = browseRoot();
        VideoListProto.SubscribeButtonData.SubContents identifier = new VideoListProto.SubscribeButtonData.SubContents().setChannelId(str4).setInt3(!AccountActions.isSubscribed(str4) ? 0 : 1).setInt4(1).setInt6(0).setInt8(0).addSubscribeButton(browseRunsBold("SUBSCRIBE")).addSubscribedLabel(browseRunsBold("SUBSCRIBED")).addSubscribeLabel(browseRunsBold("SUBSCRIBE")).addUnsubscribeLabel(browseRunsBold("UNSUBSCRIBE")).addAction(new VideoListProto.SubscribeButtonData.SubContents.SubAction().addSubscr1(new VideoListProto.SubscribeButtonData.SubContents.SubAction.Sub1().setId(str4).setParams("b"))).addAction(new VideoListProto.SubscribeButtonData.SubContents.SubAction().addSubscr2(new VideoListProto.SubscribeButtonData.SubContents.SubAction.Sub2().setId(str4).setParams("c"))).setIdentifier("c4-subscribe");
        VideoListProto.Root.HeaderRender.C4Header addSubscribeCount = new VideoListProto.Root.HeaderRender.C4Header().setChannelId(str4).setChannelName(str5).addSubscribeCount(browseRuns(channelStatsText(channelInfo)));
        if (AppVersion.current().hasModernLayoutFamily()) {
            addSubscribeCount.setRenderStyle(2);
        }
        boolean ownChannel = ownChannel(str4);
        if (!ownChannel && YouTubeAuth.signedIn() && YouTubeAuth.ownChannel().isEmpty()) {
            YouTubeAuth.saveOwnChannel(str4);
            ownChannel = true;
        }
        VideoListProto.Thumbnails browseThumbnails = browseThumbnails(largeAvatar(avatarOrDefault(channelInfo.avatar)), 240, 240);
        if (ownChannel && !AppVersion.current().hasModernLayoutFamily()) {
            ProtoWriter protoWriter = new ProtoWriter();
            protoWriter.writeMessage(1, browseThumbnails);
            ProtoWriter protoWriter2 = new ProtoWriter();
            protoWriter2.writeBytes(232603920, protoWriter.toByteArray());
            addSubscribeCount.addRawField(55, protoWriter2.toByteArray());
        } else {
            addSubscribeCount.addAvatars(browseThumbnails);
        }
        if (ownChannel && AppVersion.current().atLeast(15, 33) && !AppVersion.current().atLeast(ICON_LIKES_PLAYLIST, 1) && !createInClassicPivot(Config.peek())) {
            ProtoWriter protoWriter3 = new ProtoWriter();
            protoWriter3.writeBytes(2, creationSheetEndpoint());
            ProtoWriter protoWriter4 = new ProtoWriter();
            protoWriter4.writeBytes(63096351, protoWriter3.toByteArray());
            addSubscribeCount.addRawField(18, protoWriter4.toByteArray());
        }
        if (ownChannel) {
            if (i >= ICON_LIKES_PLAYLIST) {
                Config peek = Config.peek();
                int i3 = peek != null ? peek.getInt("style_finder_page", 0) : 0;
                if (i3 >= 1 && i3 <= 3) {
                    for (int i4 = (i3 - 1) * PANEL_DRAGGABLE_FIELD; i4 <= Math.min(38, (i3 * PANEL_DRAGGABLE_FIELD) - 1); i4++) {
                        addSubscribeCount.addButton(new HeaderButtonProto(browseRuns("STYLE " + i4), i4));
                    }
                } else {
                    int i5 = peek != null ? peek.getInt("own_button_style", 20) : 20;
                    addSubscribeCount.addButton(new HeaderButtonProto(browseRuns("EDIT CHANNEL"), i5, HeaderButtonProto.editChannelUrl(str4)));
                    addSubscribeCount.addButton(new HeaderButtonProto(browseRuns("MANAGE VIDEOS"), i5, HeaderButtonProto.manageVideosUrl(str4)));
                }
                addSubscribeCount.addButton(HeaderButtonProto.icon(44, CHANNEL_SETTINGS_BROWSE_ID, tr("Settings")));
            } else {
                addSubscribeCount.addRawField(21, channelHeaderButton("EDIT CHANNEL"));
                addSubscribeCount.addRawField(22, channelHeaderButton("MANAGE VIDEOS"));
                addSubscribeCount.addRawField(39, browseNavigation(CHANNEL_SETTINGS_BROWSE_ID, null, null).toByteArray());
            }
        } else {
            addSubscribeCount.addSubscribeButton(new VideoListProto.SubscribeButtonData().addContent(identifier));
        }
        if (!channelInfo.banner.isEmpty()) {
            addSubscribeCount.addMobileBanners(browseThumbnails(channelInfo.banner, 1060, 175));
        }
        VideoListProto.Root.HeaderRender addChannelHeader = new VideoListProto.Root.HeaderRender().addChannelHeader(addSubscribeCount);
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer singleColumnBrowseResultsRenderer = new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer();
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
        ArrayList arrayList = new ArrayList();
        if (channelInfo.spotlight != null) {
            VideoListProto.ItemSectionRenderer itemSectionRenderer = new VideoListProto.ItemSectionRenderer();
            VideoListProto.ItemSectionRenderer.IcsContents icsContents = new VideoListProto.ItemSectionRenderer.IcsContents();
            if (i >= PIVOT_BAR_VERSION) {
                icsContents.addFeedVideo(browseFeedVideo(channelInfo.spotlight, channelInfo.avatar, j));
            } else {
                icsContents.addVideo(browseVideo(channelInfo.spotlight, channelInfo.avatar, j));
            }
            itemSectionRenderer.addIcsContent(icsContents);
            VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent2 = tabContent();
            tabContent2.addSection(itemSectionRenderer);
            arrayList.add(tabContent2);
        }
        ArrayList<String[]> arrayList2 = new ArrayList();
        for (ChannelEndpoint.HomeShelf homeShelf : (Iterable<ChannelEndpoint.HomeShelf>) (Iterable) channelInfo.shelves) {
            VideoListProto.ShelfRenderer.Contents.ShelfContents shelfContents = new VideoListProto.ShelfRenderer.Contents.ShelfContents();
            for (int i6 = 0; i6 < homeShelf.videos.size() && i6 < PIVOT_BAR_VERSION; i6++) {
                shelfContents.addContent(new VideoListProto.ShelfRenderer.Contents.ShelfContents.ShelfContentsContents().addVideo(browseVideo((InnertubeEndpoint.Video) homeShelf.videos.get(i6), channelInfo.avatar, j)));
            }
            for (int i7 = 0; i7 < homeShelf.playlists.size() && i7 < PIVOT_BAR_VERSION; i7++) {
                ChannelEndpoint.PlaylistSummary playlistSummary = (ChannelEndpoint.PlaylistSummary) homeShelf.playlists.get(i7);
                shelfContents.addContent(new VideoListProto.ShelfRenderer.Contents.ShelfContents.ShelfContentsContents().addPlaylist(browsePlaylist(playlistSummary.id, playlistSummary.title, str5, str4, playlistSummary.count, playlistSummary.firstVideoId, playlistSummary.thumbnail)));
            }
            for (String[] strArr : (Iterable<String[]>) (Iterable) homeShelf.channels) {
                arrayList2.add(strArr);
                shelfContents.addContent(new VideoListProto.ShelfRenderer.Contents.ShelfContents.ShelfContentsContents().addChannel(browseChannel(strArr)));
            }
            VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent3 = tabContent();
            tabContent3.addShelf(new VideoListProto.ShelfRenderer().setHeader(new VideoListProto.ShelfRenderer.ShelfHeader().addContent(new VideoListProto.ShelfRenderer.ShelfHeader.Contents().setShelfName(homeShelf.title))).setContent(new VideoListProto.ShelfRenderer.Contents().setShelfContent(shelfContents)));
            arrayList.add(tabContent3);
        }
        if (!arrayList.isEmpty()) {
            tabContent = (VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData) arrayList.remove(0);
        } else if (!list.isEmpty()) {
            VideoListProto.ShelfRenderer.Contents.ShelfContents shelfContents2 = new VideoListProto.ShelfRenderer.Contents.ShelfContents();
            for (int i8 = 0; i8 < list.size() && i8 < 10; i8++) {
                shelfContents2.addContent(new VideoListProto.ShelfRenderer.Contents.ShelfContents.ShelfContentsContents().addVideo(browseVideo((InnertubeEndpoint.Video) list.get(i8), channelInfo.avatar, j)));
            }
            tabContent.addShelf(new VideoListProto.ShelfRenderer().setHeader(new VideoListProto.ShelfRenderer.ShelfHeader().addContent(new VideoListProto.ShelfRenderer.ShelfHeader.Contents().setShelfName("Latest uploads"))).setContent(new VideoListProto.ShelfRenderer.Contents().setShelfContent(shelfContents2)));
        }
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs tab = tab("Home", "Home", i2 < 0, 0, tabContent);
        Iterator it = arrayList.iterator();
        while (it.hasNext()) {
            tab.getTabRender(0).getContentsEntry(0).getContentArray(0).addC((VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData) it.next());
        }
        singleColumnBrowseResultsRenderer.addTab(tab);
        if (!list.isEmpty()) {
            VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs tab2 = tab("Videos", "Videos", i2 >= 0, 0, videoSection(list, channelInfo.avatar, j), str);
            tab2.getTabRender(0).getContentsEntry(0).getContentArray(0).getC(0).getSection(0).setHeader(sortMenu(str4, Math.max(0, i2)).header(tr("Uploads")));
            singleColumnBrowseResultsRenderer.addTab(tab2);
        }
        if (!list4.isEmpty()) {
            VideoListProto.ItemSectionRenderer itemSectionRenderer2 = new VideoListProto.ItemSectionRenderer();
            if ("list".equals(Config.peek().getString("channel_shorts_layout", "grid"))) {
                Iterator it2 = list4.iterator();
                while (it2.hasNext()) {
                    itemSectionRenderer2.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addVideo(browseVideo((InnertubeEndpoint.Video) it2.next(), channelInfo.avatar, j)));
                }
            } else {
                for (int i9 = 0; i9 < list4.size(); i9 += 3) {
                    ProtoWriter protoWriter5 = new ProtoWriter();
                    for (int i10 = i9; i10 < list4.size() && i10 < i9 + 3; i10++) {
                        protoWriter5.writeBytes(3, reelItem((InnertubeEndpoint.Video) list4.get(i10)));
                    }
                    protoWriter5.writeBytes(7, reelCardSize(SHORTS_GRID_PORTRAIT, SHORTS_GRID_LANDSCAPE));
                    itemSectionRenderer2.addRawField(1, rawField(REEL_SHELF_RENDERER, protoWriter5.toByteArray()));
                }
            }
            VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent4 = tabContent();
            tabContent4.addSection(itemSectionRenderer2);
            singleColumnBrowseResultsRenderer.addTab(tab("Shorts", "Shorts", false, 0, tabContent4));
        }
        if (i >= 11 && !list3.isEmpty()) {
            VideoListProto.ItemSectionRenderer itemSectionRenderer3 = new VideoListProto.ItemSectionRenderer();
            Iterator it3 = list3.iterator();
            while (it3.hasNext()) {
                itemSectionRenderer3.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addPost(communityPost((ChannelEndpoint.Post) it3.next())));
            }
            VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent5 = tabContent();
            tabContent5.addSection(itemSectionRenderer3);
            singleColumnBrowseResultsRenderer.addTab(tab("Community", "Community", false, 0, tabContent5, str2));
        }
        if (i >= 11 && (!channelInfo.description.isEmpty() || !channelInfo.views.isEmpty() || !channelInfo.links.isEmpty())) {
            VideoListProto.AboutRenderer addChannelDescription = new VideoListProto.AboutRenderer().addChannelDescription(linkedBrowseRuns(channelInfo.description));
            if (!channelInfo.country.isEmpty()) {
                addChannelDescription.addJoinDate(browseRuns(channelInfo.country));
            }
            if (!channelInfo.joined.isEmpty()) {
                addChannelDescription.setStatsLine(browseRuns(channelInfo.joined));
            }
            StringBuilder sb = new StringBuilder(channelInfo.views);
            for (String str6 : new String[]{channelInfo.subscribers, channelInfo.uploads}) {
                if (!str6.isEmpty()) {
                    if (sb.length() > 0) {
                        sb.append(" · ");
                    }
                    sb.append(str6);
                }
            }
            if (sb.length() > 0) {
                addChannelDescription.addTotalViews(browseRuns(sb.toString()));
            }
            for (String[] strArr2 : (Iterable<String[]>) (Iterable) channelInfo.links) {
                addChannelDescription.addSite(new VideoListProto.AboutRenderer.ExternalSite().addName(browseRuns(!strArr2[0].isEmpty() ? strArr2[0] + ": " + strArr2[1] : strArr2[1])).setEndpoint(new AndroidFullNextProto.NavigationData().setUrl(!strArr2[1].toLowerCase(Locale.US).startsWith("http") ? "https://" + strArr2[1] : strArr2[1])));
            }
            VideoListProto.ItemSectionRenderer itemSectionRenderer4 = new VideoListProto.ItemSectionRenderer();
            itemSectionRenderer4.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addAbout(addChannelDescription));
            VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent6 = tabContent();
            tabContent6.addSection(itemSectionRenderer4);
            singleColumnBrowseResultsRenderer.addTab(tab("About", tr("About"), false, 0, tabContent6));
        }
        if (!list2.isEmpty()) {
            VideoListProto.ItemSectionRenderer itemSectionRenderer5 = new VideoListProto.ItemSectionRenderer();
            Iterator it4 = list2.iterator();
            while (it4.hasNext()) {
                ChannelEndpoint.PlaylistSummary playlistSummary2 = (ChannelEndpoint.PlaylistSummary) it4.next();
                itemSectionRenderer5.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addPlaylist(browsePlaylist(playlistSummary2.id, playlistSummary2.title, str5, str4, playlistSummary2.count, playlistSummary2.firstVideoId, playlistSummary2.thumbnail)));
            }
            VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent7 = tabContent();
            tabContent7.addSection(itemSectionRenderer5);
            singleColumnBrowseResultsRenderer.addTab(tab("Playlists", "Playlists", false, 0, tabContent7, str3));
        }
        if (!arrayList2.isEmpty()) {
            VideoListProto.ItemSectionRenderer itemSectionRenderer6 = new VideoListProto.ItemSectionRenderer();
            HashSet hashSet = new HashSet();
            for (String[] strArr3 : arrayList2) {
                if (hashSet.add(strArr3[0])) {
                    itemSectionRenderer6.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addChannel(browseChannel(strArr3)));
                }
            }
            VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent8 = tabContent();
            tabContent8.addSection(itemSectionRenderer6);
            singleColumnBrowseResultsRenderer.addTab(tab("Channels", tr("Channels"), false, 0, tabContent8));
        }
        return finishBrowse(browseRoot, singleColumnBrowseResultsRenderer, addChannelHeader);
    }

    private static String channelStatsText(ChannelEndpoint.ChannelInfo channelInfo) {
        String subscriberText = subscriberText(channelInfo.subscribers);
        return (!AppVersion.current().hasModernLayoutFamily() || channelInfo.uploads == null || channelInfo.uploads.isEmpty()) ? subscriberText : subscriberText + " • " + channelInfo.uploads;
    }

    public static byte[] channelList(String str, String str2, List list) {
        VideoListProto.ItemSectionRenderer itemSectionRenderer = new VideoListProto.ItemSectionRenderer();
        Iterator it = list.iterator();
        while (it.hasNext()) {
            String[] strArr = (String[]) it.next();
            itemSectionRenderer.addIcsContent(new VideoListProto.ItemSectionRenderer.IcsContents().addChannel(browseChannel(new String[]{strArr[0], strArr[1], strArr[2], ""})));
        }
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
        tabContent.addSection(itemSectionRenderer);
        return finishBrowse(browseRoot(), new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer().addTab(tab(str, str2, true, 0, tabContent)), textHeader(str2));
    }

    private static VideoListProto.ChannelRenderer browseChannel(String[] strArr) {
        VideoListProto.ChannelRenderer navigation = new VideoListProto.ChannelRenderer().setId(strArr[0]).setName(browseRuns(strArr[1])).setName2(browseRuns(strArr[1])).setAvatar(browseThumbnails(avatarOrDefault(strArr[2]), 88, 88)).setAvatar2(browseThumbnails(avatarOrDefault(strArr[2]), 176, 176)).setNavigation(browseNavigation(strArr[0], null, "/channel/" + strArr[0]));
        String subscriberText = subscriberText(strArr[3]);
        if (!subscriberText.isEmpty()) {
            navigation.setSubCount(browseRuns(subscriberText));
        }
        return navigation;
    }

    private static VideoListProto.CommunityPostThreadRenderer communityPost(ChannelEndpoint.Post post) {
        VideoListProto.CommunityPostRenderer content = new VideoListProto.CommunityPostRenderer().setPostId(post.id).setAuthor(browseRuns(post.author)).setAuthorThumbnail(browseThumbnails(avatarOrDefault(post.avatar), 88, 88)).setContent(!post.runs.isEmpty() ? postRuns(post.runs) : browseRuns(post.text));
        if (!post.authorId.isEmpty()) {
            content.setAuthorEndpoint(browseNavigation(post.authorId, null, null));
        }
        content.setPublishedTime(browseRuns(post.published));
        content.addRawField(10, postActionButtons(post));
        content.addRawField(28, formattedBytes(!post.likes.isEmpty() ? post.likes : "0"));
        if (!post.id.isEmpty()) {
            content.addRawField(AUTOPLAY_SECONDS, postMenu(post));
        }
        if (!post.image.isEmpty()) {
            VideoListProto.CommunityPostRenderer.Attachment.Image picture = new VideoListProto.CommunityPostRenderer.Attachment.Image().setPicture(browseThumbnails(post.image, 480, 480));
            String str = !post.imageFull.isEmpty() ? post.imageFull : post.image;
            if (!post.imageFull.isEmpty() && !post.imageFull.equals(post.image)) {
                picture.getPicture().addThumb(new VideoListProto.Thumbnails.Thumbnail().setUrl(post.imageFull).setWidth(1440).setHeight(1440));
            }
            picture.setEndpoint(new AndroidFullNextProto.NavigationData().setUrl(str));
            content.setImageViewer(true);
            content.setBackstageAttachment(new VideoListProto.CommunityPostRenderer.Attachment().addBackstageImage(picture));
        }
        return new VideoListProto.CommunityPostThreadRenderer().setPost(new VideoListProto.CommunityPostThreadRenderer.PostWrapper().setPost(content));
    }

    private static byte[] postActionButtons(ChannelEndpoint.Post post) {
        boolean equals = "LIKE".equals(post.voteStatus);
        String str = !post.likes.isEmpty() ? post.likes : "0";
        return actionButtons(post.voteStatus, post.likeAction, post.unlikeAction, post.dislikeAction, post.undislikeAction, !equals ? bumpCount(str, 1) : str, !equals ? str : bumpCount(str, -1), post.comments, null);
    }

    private static byte[] actionButtons(String str, String str2, String str3, String str4, String str5, String str6, String str7, String str8, byte[] bArr) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(1, rawField(79971800, postToggle("LIKE".equals(str), ICON_LIKE, ICON_LIKE_SELECTED, str2, str6, str3, str7)));
        ProtoWriter protoWriter2 = new ProtoWriter();
        if (str8 != null && !str8.isEmpty()) {
            protoWriter2.writeBytes(5, formattedBytes(str8));
        }
        protoWriter2.writeBytes(AUTOPLAY_SECONDS, iconBytes(ICON_COMMENT));
        if (bArr != null) {
            protoWriter2.writeBytes(REEL_STYLE_SHORTS_VIDEO, bArr);
        }
        protoWriter.writeBytes(2, rawField(BUTTON_RENDERER, protoWriter2.toByteArray()));
        protoWriter.writeBytes(7, rawField(79971800, postToggle("DISLIKE".equals(str), ICON_DISLIKE, ICON_DISLIKE_SELECTED, str4, str7, str5, str7)));
        return rawField(66744747, protoWriter.toByteArray());
    }

    private static String bumpCount(String str, int i) {
        return str.matches("[0-9]{1,9}") ? Long.toString(Math.max(0L, Long.parseLong(str) + i)) : str;
    }

    private static byte[] postToggle(boolean z, int i, int i2, String str, String str2, String str3, String str4) {
        ProtoWriter protoWriter = new ProtoWriter();
        if (z) {
            protoWriter.writeBool(3, true);
        }
        protoWriter.writeBytes(5, iconBytes(i));
        if (str != null && !str.isEmpty()) {
            protoWriter.writeBytes(7, commentAction(str, str2));
        }
        protoWriter.writeBytes(AUTOPLAY_SECONDS, iconBytes(i2));
        if (str3 != null && !str3.isEmpty()) {
            protoWriter.writeBytes(10, commentAction(str3, str4));
        }
        return protoWriter.toByteArray();
    }

    private static byte[] commentAction(String str, String str2) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(1, formattedBytes(str2));
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeString(1, str);
        protoWriter2.writeBytes(2, rawField(119065485, protoWriter.toByteArray()));
        return rawField(PERFORM_COMMENT_ACTION, protoWriter2.toByteArray());
    }

    private static byte[] postMenu(ChannelEndpoint.Post post) {
        return shareMenu("https://www.youtube.com/post/" + post.id);
    }

    private static byte[] shareMenu(String str) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(1, formattedBytes(tr("Share")));
        protoWriter.writeBytes(2, iconBytes(ICON_SHARE));
        protoWriter.writeBytes(3, new AndroidFullNextProto.ButtonEndpoint().setShare(new AndroidFullNextProto.ButtonEndpoint.ShareIntent().setType("text/plain").setChooserTitle(tr("Share")).addExtras(new AndroidFullNextProto.ButtonEndpoint.ShareIntent.Extra().setKey("android.intent.extra.TEXT").setValue(str))).toByteArray());
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(1, rawField(66441108, protoWriter.toByteArray()));
        return rawField(66439850, protoWriter2.toByteArray());
    }

    private static byte[] videoMenu(String str, String str2) {
        ProtoWriter protoWriter = new ProtoWriter();
        if (YouTubeAuth.signedIn()) {
            ProtoWriter protoWriter2 = new ProtoWriter();
            protoWriter2.writeBytes(1, formattedBytes(tr("Save to playlist")));
            protoWriter2.writeBytes(2, iconBytes(46));
            protoWriter2.writeBytes(3, rawField(ADD_TO_PLAYLIST_ENDPOINT, stringField(1, str)));
            protoWriter.writeBytes(1, rawField(66441108, protoWriter2.toByteArray()));
        }
        ProtoWriter protoWriter3 = new ProtoWriter();
        protoWriter3.writeBytes(1, formattedBytes(tr("Share")));
        protoWriter3.writeBytes(2, iconBytes(ICON_SHARE));
        protoWriter3.writeBytes(3, shareEndpoint(str, str2).toByteArray());
        protoWriter.writeBytes(1, rawField(66441108, protoWriter3.toByteArray()));
        return rawField(66439850, protoWriter.toByteArray());
    }

    private static VideoListProto.TextRuns postRuns(List list) {
        VideoListProto.TextRuns textRuns = new VideoListProto.TextRuns();
        Iterator it = list.iterator();
        while (it.hasNext()) {
            String[] strArr = (String[]) it.next();
            VideoListProto.TextRuns.TextRun text = new VideoListProto.TextRuns.TextRun().setText(strArr[0]);
            if (strArr[1] != null) {
                text.setNavigation(new AndroidFullNextProto.NavigationData().setUrl(strArr[1]));
            }
            textRuns.addRun(text);
        }
        return textRuns;
    }

    private static byte[] rawField(int i, byte[] bArr) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(i, bArr);
        return protoWriter.toByteArray();
    }

    private static byte[] formattedBytes(String str) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeString(1, str);
        return rawField(1, protoWriter.toByteArray());
    }

    private static byte[] iconBytes(int i) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeInt32(1, i);
        return protoWriter.toByteArray();
    }

    static String subscriberText(String str) {
        return (str == null || str.trim().isEmpty()) ? "" : shortCount(parseCount(str), "subscribers");
    }

    private static void addPlaylistButtons(VideoListProto.Root.HeaderRender.VlHeader vlHeader, String str, PlaylistEndpoint.Playlist playlist) {
        if (!playlist.videos.isEmpty()) {
            ProtoWriter protoWriter = new ProtoWriter();
            protoWriter.writeString(1, ((InnertubeEndpoint.Video) playlist.videos.get(0)).id);
            protoWriter.writeString(2, str);
            ProtoWriter protoWriter2 = new ProtoWriter();
            protoWriter2.writeBytes(1, iconBytes(ICON_PLAY));
            protoWriter2.writeBytes(2, rawField(WATCH_ENDPOINT, protoWriter.toByteArray()));
            protoWriter2.writeBytes(4, stringField(1, tr("Play all")));
            vlHeader.addRawField(50, rawField(HEADER_FAB_RENDERER, protoWriter2.toByteArray()));
            vlHeader.addRawField(2, rawField(WATCH_ENDPOINT, protoWriter.toByteArray()));
        }
        if (YouTubeAuth.signedIn() && !str.equals("WL") && !str.equals("LL")) {
            ProtoWriter protoWriter3 = new ProtoWriter();
            protoWriter3.writeBytes(5, iconBytes(46));
            protoWriter3.writeBytes(7, playlistLike(str, 0));
            protoWriter3.writeBytes(AUTOPLAY_SECONDS, iconBytes(46));
            protoWriter3.writeBytes(10, playlistLike(str, 2));
            vlHeader.addRawField(45, rawField(79971800, protoWriter3.toByteArray()));
        }
    }

    private static byte[] playlistLike(String str, int i) {
        ProtoWriter protoWriter = new ProtoWriter();
        if (i != 0) {
            protoWriter.writeInt32(1, i);
        }
        protoWriter.writeBytes(2, stringField(2, str));
        return rawField(LIKE_ENDPOINT, protoWriter.toByteArray());
    }

    private static byte[] stringField(int i, String str) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeString(i, str);
        return protoWriter.toByteArray();
    }

    public static byte[] playlist(String str, PlaylistEndpoint.Playlist playlist) {
        VideoListProto.Root browseRoot = browseRoot();
        String str2 = Math.max(playlist.total, playlist.videos.size()) + " videos";
        VideoListProto.Root.HeaderRender.VlHeader addVideoCount = new VideoListProto.Root.HeaderRender.VlHeader().setId(str).addName(browseRuns(playlist.title)).addVideoCount(browseRuns(str2));
        if (!playlist.description.isEmpty()) {
            addVideoCount.addDescription(browseRuns(playlist.description));
        }
        addVideoCount.addOwner(browseAuthor(playlist.author, playlist.authorId)).addUnk11(new VideoListProto.Root.HeaderRender.VlHeader.Pb11().setInt1(1)).setPublic(1).addNavigationData(browseNavigation(str, null, null)).addInlineProperty(browseRuns(str2));
        addPlaylistButtons(addVideoCount, str, playlist);
        VideoListProto.Root.HeaderRender addPlaylistHeader = new VideoListProto.Root.HeaderRender().addPlaylistHeader(addVideoCount);
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
        tabContent.addPlaylist(playlistData(str, playlist.videos, 0));
        return finishBrowse(browseRoot, new VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer().addTab(tab("Playlist", playlist.title, true, 0, tabContent, !playlist.hasMore ? "" : "vtp1|pl|" + playlist.videos.size() + "|" + str)), addPlaylistHeader);
    }

    public static byte[] playlistContinuation(String str, PlaylistEndpoint.Playlist playlist, int i, int i2) {
        int min = Math.min(i, playlist.videos.size());
        int min2 = Math.min(min + i2, playlist.videos.size());
        ArrayList arrayList = new ArrayList(playlist.videos.subList(min, min2));
        VideoListProto.Root.ResponseBody.SingleColumnBrowseResultsRenderer.Tabs.TabRenderer.ContentEntry.ContentData.ContentActualData tabContent = tabContent();
        tabContent.addPlaylist(playlistData(str, arrayList, min));
        return new VideoListProto.Root().setContinuation(new VideoListProto.Root.ContinuationContents().addSectionListContinuation(sectionList(tabContent, !playlist.hasMore ? "" : "vtp1|pl|" + min2 + "|" + str))).toByteArray();
    }

    private static VideoListProto.PlaylistData playlistData(String str, List list, int i) {
        VideoListProto.PlaylistData id = new VideoListProto.PlaylistData().setId(str);
        for (int i2 = 0; i2 < list.size(); i2++) {
            InnertubeEndpoint.Video video = (InnertubeEndpoint.Video) list.get(i2);
            int i3 = i + i2;
            VideoListProto.PlaylistData.PlaylistVideo.Contents addEndpoint = new VideoListProto.PlaylistData.PlaylistVideo.Contents().setId(video.id).addTitle(browseRuns(video.title)).addIndex(browseRuns(Integer.toString(i3 + 1))).setThumbnail(browseThumbnails(hqThumbnail(video.id), 480, 360)).setOwner(browseAuthor(video.channel, video.channelId)).addLength(browseRuns(lengthText(video.duration))).addEndpoint(new VideoListProto.PlaylistData.PlaylistVideo.Contents.EndpointData().addContent(new VideoListProto.PlaylistData.PlaylistVideo.Contents.EndpointData.EndpointDataContents().setId(video.id).setPlaylistId(str).setIndex(i3)));
            addEndpoint.setRawMenu(videoMenu(video.id, video.title));
            id.addVideo(new VideoListProto.PlaylistData.PlaylistVideo().addContent(addEndpoint));
        }
        return id;
    }

    private static AndroidSearchProto.TextRuns searchRuns(String str) {
        return new AndroidSearchProto.TextRuns().addRun(new AndroidSearchProto.TextRuns.TextRun().setText(str));
    }

    private static AndroidSearchProto.Thumbnails searchThumbnails(String str, int i, int i2) {
        return new AndroidSearchProto.Thumbnails().addThumb(new AndroidSearchProto.Thumbnails.Thumbnail().setUrl(str).setWidth(i).setHeight(i2));
    }

    private static AndroidSearchProto.AuthorData searchAuthor(String str, String str2) {
        AndroidSearchProto.AuthorData.AuthorDataContent authorDisplayName = new AndroidSearchProto.AuthorData.AuthorDataContent().setAuthorDisplayName(str);
        if (str2 != null && !str2.isEmpty()) {
            authorDisplayName.setNavigation(new AndroidSearchProto.BrowseNavigation().addData(new AndroidSearchProto.BrowseNavigation.BrowseData().setBrowseId(str2).setCanonicalBaseUrl("/channel/" + str2)));
        }
        return new AndroidSearchProto.AuthorData().setAc(authorDisplayName);
    }

    static AndroidSearchProto.CompactVideoRenderer searchVideo(InnertubeEndpoint.Video video, long j) {
        long parseCount = parseCount(video.views);
        AndroidSearchProto.AuthorData searchAuthor = searchAuthor(video.channel, video.channelId);
        return new AndroidSearchProto.CompactVideoRenderer().setVideoId(video.id).setThumblist(searchThumbnails(hqThumbnail(video.id), 480, 360)).setTitleData(searchRuns(video.title)).setPublishedTimeText(searchRuns(relativeTime(video.published, j))).setViewCountText(searchRuns(fullCount(parseCount, "view", "views"))).setLengthText(searchRuns(lengthText(video.duration))).setShortViewCounts(searchRuns(shortCount(parseCount, "views"))).setShortAuthorData(searchAuthor).setLongAuthorData(searchAuthor).setNavData(new AndroidSearchProto.NavigationData().setNavProperties(new AndroidSearchProto.NavigationData.NavData().setNavId(video.id))).setAuthorAvatar(searchThumbnails(DEFAULT_AVATAR, 88, 88));
    }

    private static AndroidSearchProto.ChannelRenderer searchChannel(InnertubeEndpoint.SearchChannel searchChannel) {
        AndroidSearchProto.ChannelRenderer navigation = new AndroidSearchProto.ChannelRenderer().setId(searchChannel.id).setName(searchRuns(searchChannel.name)).setAvatar(searchThumbnails(avatarOrDefault(searchChannel.avatar), 88, 88)).setAvatar2(searchThumbnails(avatarOrDefault(searchChannel.avatar), 176, 176)).setNavigation(new AndroidSearchProto.BrowseNavigation().addData(new AndroidSearchProto.BrowseNavigation.BrowseData().setBrowseId(searchChannel.id).setCanonicalBaseUrl("/channel/" + searchChannel.id)));
        String subscriberText = subscriberText(searchChannel.subscribers);
        if (!subscriberText.isEmpty()) {
            navigation.setSubCount(searchRuns(subscriberText));
        }
        if (!searchChannel.handle.isEmpty()) {
            navigation.setHandle(searchRuns(searchChannel.handle));
        }
        return navigation;
    }

    private static VideoListProto.VideoWithContextRenderer widePlaylistCard(InnertubeEndpoint.SearchPlaylist searchPlaylist) {
        String hqThumbnail = hqThumbnail(searchPlaylist.firstVideoId);
        String str = searchPlaylist.author;
        if (!searchPlaylist.count.isEmpty()) {
            str = str + (!str.isEmpty() ? " · " : "") + searchPlaylist.count + " videos";
        }
        VideoListProto.VideoWithContextRenderer thumbnail = new VideoListProto.VideoWithContextRenderer().setTitle(browseRuns(searchPlaylist.title)).setByline(browseRuns(str)).setThumbnail(new VideoListProto.Thumbnails().addThumb(new VideoListProto.Thumbnails.Thumbnail().setUrl(hqThumbnail).setWidth(960).setHeight(540)));
        thumbnail.addRawField(7, browseNavigation("VL" + searchPlaylist.id, null, null).toByteArray());
        if (AppVersion.current().atLeast(15, 33)) {
            thumbnail.addRawField(26, new byte[]{8, 5});
        }
        return thumbnail;
    }

    private static String encode(String str) {
        try {
            return URLEncoder.encode(str, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static AndroidSearchProto.PlaylistRenderer searchPlaylist(InnertubeEndpoint.SearchPlaylist searchPlaylist) {
        String str;
        if (searchPlaylist.firstVideoId.isEmpty()) {
            str = searchPlaylist.thumbnail.isEmpty() ? DEFAULT_AVATAR : searchPlaylist.thumbnail;
        } else {
            str = hqThumbnail(searchPlaylist.firstVideoId);
        }
        String str2 = str;
        AndroidSearchProto.AuthorData searchAuthor = searchAuthor(searchPlaylist.author, searchPlaylist.authorId);
        AndroidSearchProto.PlaylistRenderer webUrl = new AndroidSearchProto.PlaylistRenderer().setId(searchPlaylist.id).setPlaylistName(searchRuns(searchPlaylist.title)).setThumbnail(searchThumbnails(str2, 480, 360)).setSeparatedThumbnail(searchThumbnails(str2, 480, 360)).setShortOwner(searchAuthor).setLongOwner(searchAuthor).setPlaylistBrowse(new AndroidSearchProto.BrowseNavigation().addData(new AndroidSearchProto.BrowseNavigation.BrowseData().setBrowseId("VL" + searchPlaylist.id))).setWebUrl("https://www.youtube.com/playlist?list=" + searchPlaylist.id);
        if (!searchPlaylist.count.isEmpty()) {
            String str3 = searchPlaylist.count + " videos";
            webUrl.setVideoCount(searchRuns(str3)).setVideoCount2(searchRuns(str3)).setBareVideoCount(searchRuns(searchPlaylist.count));
        }
        return webUrl;
    }

    private static AndroidSearchProto.Continuations searchContinuations(String str) {
        return new AndroidSearchProto.Continuations().addNext(new AndroidSearchProto.Continuations.NextContinuationData().setToken(str));
    }

    private static AndroidSearchProto.Root.Contents.SearchResults.SearchResultsContents.ItemSectionRender.ItemSectionRenderContents searchItem() {
        return new AndroidSearchProto.Root.Contents.SearchResults.SearchResultsContents.ItemSectionRender.ItemSectionRenderContents();
    }

    public static byte[] search(List list, List list2, List list3, long j, String str) {
        return new AndroidSearchProto.Root().addContent(new AndroidSearchProto.Root.Contents().addResultsContainer(searchResults(list, list2, list3, j, str))).toByteArray();
    }

    public static byte[] searchContinuation(List list, long j, String str) {
        return new AndroidSearchProto.Root().setContinuation(new AndroidSearchProto.Root.ContinuationContents().addSectionListContinuation(searchResults(list, new ArrayList(), new ArrayList(), j, str))).toByteArray();
    }

    private static AndroidSearchProto.Root.Contents.SearchResults searchResults(List list, List list2, List list3, long j, String str) {
        AndroidSearchProto.Root.Contents.SearchResults.SearchResultsContents.ItemSectionRender itemSectionRender = new AndroidSearchProto.Root.Contents.SearchResults.SearchResultsContents.ItemSectionRender();
        Iterator it = list2.iterator();
        while (it.hasNext()) {
            itemSectionRender.addContent(searchItem().addChannel(searchChannel((InnertubeEndpoint.SearchChannel) it.next())));
        }
        Iterator it2 = list3.iterator();
        while (it2.hasNext()) {
            InnertubeEndpoint.SearchPlaylist searchPlaylist = (InnertubeEndpoint.SearchPlaylist) it2.next();
            if (AppVersion.current().hasWideVideoCards()) {
                itemSectionRender.addContent(searchItem().addRaw(FEED_VIDEO_RENDERER, new EncodedProtoMessage(widePlaylistCard(searchPlaylist).toByteArray())));
            } else {
                itemSectionRender.addContent(searchItem().addPlaylist(searchPlaylist(searchPlaylist)));
            }
        }
        Iterator it3 = list.iterator();
        while (it3.hasNext()) {
            InnertubeEndpoint.Video video = (InnertubeEndpoint.Video) it3.next();
            if (AppVersion.current().hasWideVideoCards()) {
                itemSectionRender.addContent(searchItem().addRaw(FEED_VIDEO_RENDERER, new EncodedProtoMessage(wideCardBytes(video, false, j, true))));
            } else {
                itemSectionRender.addContent(searchItem().addVideo(searchVideo(video, j)));
            }
        }
        AndroidSearchProto.Root.Contents.SearchResults searchResults = new AndroidSearchProto.Root.Contents.SearchResults();
        byte[] bArr = (byte[]) SEARCH_CHIP_ROW.get();
        if (bArr != null) {
            searchResults.addContent(new AndroidSearchProto.Root.Contents.SearchResults.SearchResultsContents().setChipCloud(new EncodedProtoMessage(bArr)));
        }
        searchResults.addContent(new AndroidSearchProto.Root.Contents.SearchResults.SearchResultsContents().addSection(itemSectionRender));
        if (str != null && !str.isEmpty()) {
            searchResults.addContinuation(searchContinuations(str));
        }
        return searchResults;
    }

    private static List linkPieces(String str) {
        ArrayList arrayList = new ArrayList();
        if (str == null) {
            return arrayList;
        }
        Matcher matcher = LINK.matcher(str);
        int i = 0;
        while (matcher.find()) {
            String group = matcher.group();
            int length = group.length();
            while (length > 0 && ".,;:!?)]}'\"".indexOf(group.charAt(length - 1)) >= 0) {
                length--;
            }
            if (length != 0) {
                String substring = group.substring(0, length);
                int start = matcher.start();
                if (start > i) {
                    arrayList.add(new String[]{str.substring(i, start), null});
                }
                arrayList.add(new String[]{substring, !substring.toLowerCase(Locale.US).startsWith("http") ? "https://" + substring : substring});
                i = start + substring.length();
            }
        }
        if (i < str.length() || arrayList.isEmpty()) {
            arrayList.add(new String[]{str.substring(i), null});
        }
        return arrayList;
    }

    private static AndroidFullNextProto.TextRuns linkedRuns(String str, boolean z) {
        AndroidFullNextProto.TextRuns textRuns = new AndroidFullNextProto.TextRuns();
        for (String[] strArr : (Iterable<String[]>) (Iterable) linkPieces(str)) {
            AndroidFullNextProto.TextRuns.TextRun text = new AndroidFullNextProto.TextRuns.TextRun().setText(strArr[0]);
            if (strArr[1] != null) {
                text.setNavigation(new AndroidFullNextProto.NavigationData().setUrl(strArr[1]));
            }
            textRuns.addRun(text);
        }
        return textRuns;
    }

    private static AndroidFullNextProto.TextRuns linkedRuns(String str) {
        return linkedRuns(str, true);
    }

    private static AndroidFullNextProto.TextRuns.TextRun white(AndroidFullNextProto.TextRuns.TextRun textRun, boolean z) {
        return textRun;
    }

    private static AndroidFullNextProto.TextRuns sheetRuns(String str, String str2, boolean z) {
        int i;
        AndroidFullNextProto.TextRuns textRuns = new AndroidFullNextProto.TextRuns();
        for (String[] strArr : (Iterable<String[]>) (Iterable) linkPieces(str)) {
            if (strArr[1] != null) {
                textRuns.addRun(new AndroidFullNextProto.TextRuns.TextRun().setText(strArr[0]).setNavigation(new AndroidFullNextProto.NavigationData().setUrl(strArr[1])));
            } else {
                Matcher matcher = TIMESTAMP.matcher(strArr[0]);
                int i2 = 0;
                while (true) {
                    i = i2;
                    if (!matcher.find()) {
                        break;
                    }
                    if (matcher.start() > i) {
                        textRuns.addRun(white(new AndroidFullNextProto.TextRuns.TextRun().setText(strArr[0].substring(i, matcher.start())), z));
                    }
                    int parseInt = (matcher.group(1) != null ? Integer.parseInt(matcher.group(1)) * 3600 : 0) + (Integer.parseInt(matcher.group(2)) * 60) + Integer.parseInt(matcher.group(3));
                    ProtoWriter protoWriter = new ProtoWriter();
                    protoWriter.writeString(1, str2);
                    protoWriter.writeFixed32(7, Float.floatToIntBits(parseInt));
                    ProtoWriter protoWriter2 = new ProtoWriter();
                    protoWriter2.writeBytes(WATCH_ENDPOINT, protoWriter.toByteArray());
                    textRuns.addRun(new AndroidFullNextProto.TextRuns.TextRun().setText(matcher.group()).addRawField(5, protoWriter2.toByteArray()));
                    i2 = matcher.end();
                }
                if (i < strArr[0].length()) {
                    textRuns.addRun(white(new AndroidFullNextProto.TextRuns.TextRun().setText(strArr[0].substring(i)), z));
                }
            }
        }
        return textRuns;
    }

    private static VideoListProto.TextRuns linkedBrowseRuns(String str) {
        VideoListProto.TextRuns textRuns = new VideoListProto.TextRuns();
        for (String[] strArr : (Iterable<String[]>) (Iterable) linkPieces(str)) {
            VideoListProto.TextRuns.TextRun text = new VideoListProto.TextRuns.TextRun().setText(strArr[0]);
            if (strArr[1] != null) {
                text.setNavigation(new AndroidFullNextProto.NavigationData().setUrl(strArr[1]));
            }
            textRuns.addRun(text);
        }
        return textRuns;
    }

    private static AndroidFullNextProto.TextRuns nextRunsBold(String str) {
        return new AndroidFullNextProto.TextRuns().addRun(new AndroidFullNextProto.TextRuns.TextRun().setText(str).setBold(1));
    }

    private static AndroidFullNextProto.TextRuns nextRunsBoldRed(String str) {
        return new AndroidFullNextProto.TextRuns().addRun(new AndroidFullNextProto.TextRuns.TextRun().setText(str).setBold(1).setColor(-3407872));
    }

    private static boolean ownChannel(String str) {
        return YouTubeAuth.signedIn() && str != null && !str.isEmpty() && str.equals(YouTubeAuth.ownChannel());
    }

    private static AndroidFullNextProto.TextRuns nextRuns(String str) {
        return new AndroidFullNextProto.TextRuns().addRun(new AndroidFullNextProto.TextRuns.TextRun().setText(str));
    }

    private static AndroidFullNextProto.Thumbnails nextThumbnails(String str, int i, int i2) {
        return new AndroidFullNextProto.Thumbnails().addThumb(new AndroidFullNextProto.Thumbnails.Thumbnail().setUrl(str).setWidth(i).setHeight(i2));
    }

    private static AndroidFullNextProto.BrowseNavigation nextChannelNavigation(String str) {
        return new AndroidFullNextProto.BrowseNavigation().addData(new AndroidFullNextProto.BrowseNavigation.BrowseData().setBrowseId(str).setCanonicalBaseUrl("/channel/" + str));
    }

    static AndroidFullNextProto.CompactVideoRenderer nextVideo(InnertubeEndpoint.Video video, long j) {
        long parseCount = parseCount(video.views);
        AndroidFullNextProto.AuthorData.AuthorDataContent authorDisplayName = new AndroidFullNextProto.AuthorData.AuthorDataContent().setAuthorDisplayName(video.channel);
        if (!video.channelId.isEmpty()) {
            authorDisplayName.setNavigation(nextChannelNavigation(video.channelId));
        }
        AndroidFullNextProto.AuthorData ac = new AndroidFullNextProto.AuthorData().setAc(authorDisplayName);
        return new AndroidFullNextProto.CompactVideoRenderer().setVideoId(video.id).setThumblist(nextThumbnails(hqThumbnail(video.id), 480, 360)).setTitleData(nextRuns(video.title)).setPublishedTimeText(nextRuns(relativeTime(video.published, j))).setViewCountText(nextRuns(fullCount(parseCount, "view", "views"))).setLengthText(nextRuns(lengthText(video.duration))).setShortViewCounts(nextRuns(shortCount(parseCount, "views"))).setShortAuthorData(ac).setLongAuthorData(ac).setNavData(new AndroidFullNextProto.NavigationData().setNavProperties(new AndroidFullNextProto.NavigationData.NavData().setNavId(video.id))).setAuthorAvatar(nextThumbnails(avatarOrDefault(video.channelAvatar), 88, 88));
    }

    public static final class Queue {
        int index;
        int total;
        String playlistId = "";
        String title = "";
        String author = "";
        final List videos = new ArrayList();

        public int next() {
            if (this.index + 1 >= this.videos.size()) {
                return -1;
            }
            return this.index + 1;
        }
    }

    private static AndroidFullNextProto.WatchNavigation watchNavigation(String str, String str2, int i) {
        AndroidFullNextProto.WatchNavigation.WatchData videoId = new AndroidFullNextProto.WatchNavigation.WatchData().setVideoId(str);
        if (str2 != null && !str2.isEmpty()) {
            videoId.setPlaylistId(str2).setIndex(i);
        }
        return new AndroidFullNextProto.WatchNavigation().setWatchProperties(videoId);
    }

    private static AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.PlaylistPanel playlistPanel(Queue queue, long j) {
        AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.PlaylistPanel.PlaylistPanelRenderer totalVideos = new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.PlaylistPanel.PlaylistPanelRenderer().setTitle(queue.title).setTitleText(nextRuns(queue.title)).setPlaylistId(queue.playlistId).setCurrentIndex(queue.index).setTotalVideos(Math.max(queue.total, queue.videos.size()));
        int max = Math.max(queue.total, queue.videos.size());
        String str = max + (max != 1 ? " videos" : " video") + (!queue.author.isEmpty() ? " · " + queue.author : "");
        totalVideos.setShortByline(nextRuns(str)).setLongByline(nextRuns(str));
        for (int i = 0; i < queue.videos.size(); i++) {
            InnertubeEndpoint.Video video = (InnertubeEndpoint.Video) queue.videos.get(i);
            AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.PlaylistPanel.PlaylistPanelRenderer.Items.PlaylistPanelVideoRenderer navData = new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.PlaylistPanel.PlaylistPanelRenderer.Items.PlaylistPanelVideoRenderer().setVideoId(video.id).setTitle(nextRuns(video.title)).setThumbnail(nextThumbnails(hqThumbnail(video.id), 480, 360)).setByline(nextRuns(video.channel)).setLength(nextRuns(lengthText(video.duration))).setNavData(watchNavigation(video.id, queue.playlistId, i));
            if (i == queue.index) {
                navData.setSelected(1);
            }
            totalVideos.addItem(new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.PlaylistPanel.PlaylistPanelRenderer.Items().addVideo(navData));
        }
        return new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.PlaylistPanel().addPanel(totalVideos);
    }

    private static AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.Autoplay autoplaySet(String str) {
        AndroidFullNextProto.WatchNavigation watchNavigation = watchNavigation(str, "", 0);
        return autoplay(newSet().setAutoplayVideo(watchNavigation).setNextButtonVideo(watchNavigation).setAutonavVideo(autonav(watchNavigation)));
    }

    private static AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.Autoplay queueSet(Queue queue) {
        AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.Autoplay.AutoplayRenderer.AutoplaySet newSet = newSet();
        if (queue.next() >= 0) {
            AndroidFullNextProto.WatchNavigation watchNavigation = watchNavigation(((InnertubeEndpoint.Video) queue.videos.get(queue.next())).id, queue.playlistId, queue.next());
            newSet.setAutoplayVideo(watchNavigation).setNextButtonVideo(watchNavigation).setAutonavVideo(autonav(watchNavigation));
        }
        if (queue.index > 0) {
            newSet.setPreviousButtonVideo(watchNavigation(((InnertubeEndpoint.Video) queue.videos.get(queue.index - 1)).id, queue.playlistId, queue.index - 1));
        }
        return autoplay(newSet);
    }

    private static AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.Autoplay.AutoplayRenderer.AutoplaySet newSet() {
        return new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.Autoplay.AutoplayRenderer.AutoplaySet().setMode(1);
    }

    private static AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.Autoplay.AutoplayRenderer.AutoplaySet.Autonav autonav(AndroidFullNextProto.WatchNavigation watchNavigation) {
        return new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.Autoplay.AutoplayRenderer.AutoplaySet.Autonav().addVideo(new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.Autoplay.AutoplayRenderer.AutoplaySet.Autonav.AutonavVideo().setNavData(watchNavigation));
    }

    private static AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.Autoplay autoplay(AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.Autoplay.AutoplayRenderer.AutoplaySet autoplaySet) {
        return new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.Autoplay().addAutoplay(new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.Autoplay.AutoplayRenderer().addSet(autoplaySet).setCountDownSecs(AUTOPLAY_SECONDS));
    }

    private static AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer.Header commentsTitleHeader() {
        return new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer.Header().addSectionHeader(new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer.Header.ItemSectionHeaderRenderer().setTitle(nextRuns(tr("Comments"))));
    }

    private static AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer.Header commentsHeader(String str, boolean z) {
        return new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer.Header().setRaw(commentsHeaderRenderer(str, z));
    }

    private static byte[] commentSortMenu(String str, boolean z) {
        ProtoWriter protoWriter = new ProtoWriter();
        String[] strArr = {tr("Top comments"), tr("Newest first")};
        int i = 0;
        while (i < 2) {
            ProtoWriter protoWriter2 = new ProtoWriter();
            protoWriter2.writeString(1, YoutubeiEndpoint.commentsSortToken(str, i == 1));
            ProtoWriter protoWriter3 = new ProtoWriter();
            protoWriter3.writeString(1, strArr[i]);
            if ((i == 1) == z) {
                protoWriter3.writeBool(2, true);
            }
            protoWriter3.writeBytes(3, rawField(60487319, protoWriter2.toByteArray()));
            protoWriter.writeBytes(1, protoWriter3.toByteArray());
            i++;
        }
        protoWriter.writeString(2, tr("Sort by"));
        return protoWriter.toByteArray();
    }

    private static byte[] openMenu(byte[] bArr) {
        ProtoWriter protoWriter = new ProtoWriter();
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeString(1, tr("Comments"));
        protoWriter.writeBytes(1, protoWriter2.toByteArray());
        protoWriter.writeString(2, tr("Comments"));
        return protoWriter.toByteArray();
    }

    private static byte[] descriptionPanel(InnertubeEndpoint.Video video, String str, long j, long j2, boolean z) {
        String str2 = (j <= 0 ? "0" : shortNumber(j)) + " " + tr("Likes") + "   •   " + (j2 <= 0 ? "0 Views" : shortCount(j2, "views")) + (!str.isEmpty() ? "   •   " + str : "");
        AndroidFullNextProto.SlimVideoDescriptionRenderer slimVideoDescriptionRenderer = new AndroidFullNextProto.SlimVideoDescriptionRenderer();
        if (AppVersion.current().atLeast(ICON_LIKES_PLAYLIST, 19)) {
            AndroidFullNextProto.TextRuns columnHeader = columnHeader(video, str, j, j2, z);
            if (!video.description.isEmpty()) {
                columnHeader.addRun(new AndroidFullNextProto.TextRuns.TextRun().setText("\n"));
                Iterator it = sheetRuns(video.description, video.id, z).getRunList().iterator();
                while (it.hasNext()) {
                    columnHeader.addRun((AndroidFullNextProto.TextRuns.TextRun) it.next());
                }
            }
            slimVideoDescriptionRenderer.setDescription(columnHeader);
        } else {
            slimVideoDescriptionRenderer.setExpandedSubtitle(nextRunsBold(video.title + "\n\n" + str2));
            if (!video.description.isEmpty()) {
                slimVideoDescriptionRenderer.setDescription(linkedRuns(video.description, z));
            }
        }
        if (AppVersion.current().atLeast(ICON_LIKES_PLAYLIST, 19)) {
            return panel(DESCRIPTION_PANEL_ID, tr("Description"), "", null, sectionListOf(listEntry().addRaw(SLIM_VIDEO_METADATA_SECTION, new RawFieldsMessage().addMessage(1, rendererContainer(217570036, slimVideoDescriptionRenderer)).addString(2, video.id).addBool(AUTOPLAY_SECONDS, true).addBool(239610506, true))));
        }
        return panel(DESCRIPTION_PANEL_ID, tr("Description"), "", null, sectionListOf(listEntry().addItemSectionRender(nextSection().addContent(nextSectionContents().addRaw(217570036, slimVideoDescriptionRenderer)))));
    }

    private static AndroidFullNextProto.TextRuns columnHeader(InnertubeEndpoint.Video video, String str, long j, long j2, boolean z) {
        int parseInt;
        String str2 = str;
        String tr = tr("Date");
        String str3 = video.published != null ? video.published : "";
        if (str3.matches("\\d{4}-\\d{2}-\\d{2}.*") && (parseInt = Integer.parseInt(str3.substring(5, 7))) >= 1 && parseInt <= PIVOT_BAR_VERSION) {
            str2 = Integer.parseInt(str3.substring(AUTOPLAY_SECONDS, 10)) + " " + new DateFormatSymbols(Locale.US).getShortMonths()[parseInt - 1];
            tr = str3.substring(0, 4);
        }
        String[] strArr = new String[3];
        strArr[0] = j <= 0 ? "0" : shortNumber(j);
        strArr[1] = String.format(Locale.US, "%,d", Long.valueOf(Math.max(0L, j2)));
        strArr[2] = str2;
        String row = row(strArr);
        String row2 = row(tr("Likes"), tr("Views"), tr);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 37; i++) {
            sb.append((char) 9472);
        }
        return new AndroidFullNextProto.TextRuns().addRun(white(new AndroidFullNextProto.TextRuns.TextRun().setText(video.title + "\n\n").setBold(1), z)).addRun(white(new AndroidFullNextProto.TextRuns.TextRun().setText(row + "\n").setBold(1), z)).addRun(new AndroidFullNextProto.TextRuns.TextRun().setText(row2 + "\n").setColor(LABEL_GREY)).addRun(new AndroidFullNextProto.TextRuns.TextRun().setText(sb.toString()).setColor(1084926634));
    }

    private static String row(String... strArr) {
        StringBuilder sb = new StringBuilder();
        double d = 0.0d;
        int i = 0;
        while (i < strArr.length) {
            double max = Math.max(i != 0 ? 1.0d : 0.0d, (COLUMN_CENTRES[i] - (textWidth(strArr[i]) / 2.0d)) - d);
            int i2 = (int) max;
            int round = (int) Math.round((max - i2) / 0.44d);
            for (int i3 = 0; i3 < i2; i3++) {
                sb.append((char) 8199);
            }
            for (int i4 = 0; i4 < round; i4++) {
                sb.append((char) 160);
            }
            sb.append(strArr[i].replace(' ', (char) 160));
            d += i2 + (round * 0.44d) + textWidth(strArr[i]);
            i++;
        }
        return sb.toString();
    }

    private static double textWidth(String str) {
        double d = 0.0d;
        for (int i = 0; i < str.length(); i++) {
            int indexOf = WIDTH_CHARS.indexOf(str.charAt(i));
            d += indexOf < 0 ? !Character.isUpperCase(str.charAt(i)) ? 0.93d : 1.12d : WIDTHS[indexOf];
        }
        return d;
    }

    private static byte[] showPanel(String str, byte[] bArr) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeString(1, str);
        protoWriter.writeBytes(2, rawField(PANEL_UNION, bArr));
        return rawField(SHOW_ENGAGEMENT_PANEL, protoWriter.toByteArray());
    }

    private static byte[] panel(String str, String str2, String str3, byte[] bArr, byte[] bArr2) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(1, formattedBytes(str2));
        if (str3 != null && !str3.isEmpty()) {
            protoWriter.writeBytes(2, formattedBytes(str3));
        }
        if (bArr != null) {
            protoWriter.writeBytes(3, rawField(76818770, bArr));
        }
        if (!COMMENTS_PANEL_ID.equals(str) && AppVersion.current().major != ICON_LIKES_PLAYLIST) {
            ProtoWriter protoWriter2 = new ProtoWriter();
            protoWriter2.writeBytes(AUTOPLAY_SECONDS, iconBytes(ICON_CLOSE));
            protoWriter.writeBytes(CHIP_STYLE_HOME_FILTER, rawField(BUTTON_RENDERER, protoWriter2.toByteArray()));
        }
        ProtoWriter protoWriter3 = new ProtoWriter();
        protoWriter3.writeString(1, str);
        int i = PANEL_TITLE_HEADER;
        Config peek = Config.peek();
        if (peek != null) {
            try {
                i = Integer.parseInt(peek.getString(!COMMENTS_PANEL_ID.equals(str) ? "desc_header_type" : "comments_header_type", String.valueOf(PANEL_TITLE_HEADER)));
            } catch (NumberFormatException e) {
            }
        }
        protoWriter3.writeBytes(2, rawField(i, protoWriter.toByteArray()));
        protoWriter3.writeBytes(3, rawField(PANEL_SECTION_LIST, bArr2));
        if (AppVersion.current().major == ICON_LIKES_PLAYLIST) {
            protoWriter3.writeInt32(PANEL_DRAGGABLE_FIELD, 1);
        }
        return protoWriter3.toByteArray();
    }

    private static byte[] sectionListOf(AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents resultsContents) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(1, resultsContents.toByteArray());
        return protoWriter.toByteArray();
    }

    private static byte[] commentsPreviewSimpleboxPayload(String str, String str2, byte[] bArr) {
        return commentsPreviewSimpleboxPayload(str, str2, bArr, false);
    }

    private static byte[] commentsPreviewSimpleboxPayload(String str, String str2, byte[] bArr, boolean z) {
        return simpleboxRow(str, str2, z ? !smallAvatarWanted ? -1 : 2 : 3, null, bArr);
    }

    private static byte[] simpleboxRow(String str, String str2, int i, byte[] bArr, byte[] bArr2) {
        ProtoWriter protoWriter = new ProtoWriter();
        if (bArr != null) {
            protoWriter.writeBytes(1, bArr);
        }
        if (i >= 0) {
            protoWriter.writeInt32(PIVOT_BAR_VERSION, i);
        }
        int i2 = (i == 3 || i == 2) ? REPLY_ROW_AVATAR_PX : 48;
        protoWriter.writeBytes(3, browseThumbnails(avatarOrDefault(str), i2, i2).toByteArray());
        protoWriter.writeBytes(4, formattedBytes(str2));
        if (bArr2 != null) {
            protoWriter.writeBytes(5, bArr2);
        }
        return protoWriter.toByteArray();
    }

    private static byte[] simplebox(String str, String str2, String str3, byte[] bArr) {
        return rawField(93764576, simpleboxPayload(str, str2, str3, bArr));
    }

    private static byte[] replyBoxPayload(String str, String str2, String str3) {
        byte[] bArr = null;
        if (str3 != null && !str3.isEmpty()) {
            ProtoWriter protoWriter = new ProtoWriter();
            protoWriter.writeString(1, str3);
            ProtoWriter protoWriter2 = new ProtoWriter();
            protoWriter2.writeBytes(7, rawField(CREATE_COMMENT_REPLY_ENDPOINT, protoWriter.toByteArray()));
            bArr = rawField(BUTTON_RENDERER, protoWriter2.toByteArray());
        }
        return simpleboxRow(str, str2, 2, bArr, null);
    }

    private static byte[] simpleboxPayload(String str, String str2, String str3, byte[] bArr) {
        ProtoWriter protoWriter = new ProtoWriter();
        if (bArr == null && str3 != null && !str3.isEmpty()) {
            ProtoWriter protoWriter2 = new ProtoWriter();
            protoWriter2.writeString(1, str3);
            ProtoWriter protoWriter3 = new ProtoWriter();
            protoWriter3.writeBytes(7, rawField(CREATE_COMMENT_ENDPOINT, protoWriter2.toByteArray()));
            protoWriter.writeBytes(1, rawField(BUTTON_RENDERER, protoWriter3.toByteArray()));
        }
        protoWriter.writeBytes(3, browseThumbnails(avatarOrDefault(str), 48, 48).toByteArray());
        protoWriter.writeBytes(4, formattedBytes(str2));
        if (bArr != null) {
            protoWriter.writeBytes(5, bArr);
        }
        return protoWriter.toByteArray();
    }

    private static byte[] commentsHeaderRenderer(String str, boolean z) {
        boolean hasNativeDownload = AppVersion.current().hasNativeDownload();
        ProtoWriter protoWriter = new ProtoWriter();
        if (!hasNativeDownload) {
            protoWriter.writeBytes(1, formattedBytes(tr("Comments")));
            protoWriter.writeBytes(10, formattedBytes(tr("Comments")));
            String commentsCount = InnertubeEndpoint.commentsCount(str);
            if (!commentsCount.isEmpty()) {
                protoWriter.writeBytes(11, formattedBytes(commentsCount));
            }
        }
        if (YouTubeAuth.signedIn()) {
            String accountPhoto = YouTubeAuth.accountPhoto();
            if (hasNativeDownload) {
                protoWriter.writeBytes(2, simplebox(accountPhoto, tr("Add a public comment..."), InnertubeEndpoint.createCommentParams(str), null));
            } else {
                ProtoWriter protoWriter2 = new ProtoWriter();
                protoWriter2.writeBytes(3, browseThumbnails(avatarOrDefault(accountPhoto), 88, 88).toByteArray());
                protoWriter2.writeBytes(4, formattedBytes(tr("Add a public comment...")));
                protoWriter.writeBytes(2, rawField(93764576, protoWriter2.toByteArray()));
            }
        }
        if (!hasNativeDownload) {
            protoWriter.writeBytes(3, rawField(76818770, commentSortMenu(str, z)));
        }
        return rawField(105977417, protoWriter.toByteArray());
    }

    private static byte[] cosmeticCommentsChevronMenu() {
        ProtoWriter protoWriter = new ProtoWriter();
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeString(1, tr("Top comments"));
        protoWriter2.writeBool(2, true);
        protoWriter.writeBytes(1, protoWriter2.toByteArray());
        protoWriter.writeString(2, tr("Sort by"));
        if (chevronIcon > 0) {
            protoWriter.writeBytes(3, iconBytes(chevronIcon));
        }
        return protoWriter.toByteArray();
    }

    private static byte[] commentsPreviewHeaderRenderer(String str, boolean z, String str2, String str3, String str4, byte[] bArr) {
        return commentsPreviewHeaderRenderer(str, z, str2, str3, str4, bArr, false);
    }

    private static byte[] commentsPreviewHeaderRenderer(String str, boolean z, String str2, String str3, String str4, byte[] bArr, boolean z2) {
        ProtoWriter protoWriter = new ProtoWriter();
        byte[] formattedBytes = formattedBytes((!(z2 && smallAvatarWanted && AppVersion.current().major >= ICON_MIX) ? "" : "\u2003") + tr("Comments"));
        protoWriter.writeBytes(1, formattedBytes);
        protoWriter.writeBytes(10, formattedBytes);
        if (str2 != null && !str2.isEmpty()) {
            protoWriter.writeBytes(11, formattedBytes(str2));
        }
        protoWriter.writeBytes(2, rawField(93764576, commentsPreviewSimpleboxPayload(str3, str4, bArr, z2)));
        if ((!z2 || chevronWanted) && AppVersion.current().major < ICON_MIX) {
            protoWriter.writeBytes(3, rawField(76818770, cosmeticCommentsChevronMenu()));
        }
        return rawField(105977417, protoWriter.toByteArray());
    }

    private static AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents commentsEntryPoint(String str, List list, long j, String str2, Config config) {
        String accountPhoto;
        String tr;
        String commentsCount = InnertubeEndpoint.commentsCount(str);
        AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer nextSection = nextSection();
        AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer sectionHeader = nextSection().setSectionHeader(commentsHeader(str, false));
        Iterator it = list.iterator();
        while (it.hasNext()) {
            sectionHeader.addContent(nextSectionContents().addCommentThread(commentThread((InnertubeEndpoint.Comment) it.next(), j, str)));
        }
        if (str2 != null && !str2.isEmpty()) {
            sectionHeader.addCommentRequest(commentRequest(str2));
        }
        byte[] showPanel = showPanel(COMMENTS_PANEL_ID, panel(COMMENTS_PANEL_ID, tr("Comments"), commentsCount, commentSortMenu(str, false), sectionListOf(listEntry().addItemSectionRender(sectionHeader))));
        if (!list.isEmpty()) {
            InnertubeEndpoint.Comment comment = (InnertubeEndpoint.Comment) list.get(0);
            accountPhoto = comment.avatar;
            tr = commentPreview(comment.text);
        } else {
            accountPhoto = !YouTubeAuth.signedIn() ? "" : YouTubeAuth.accountPhoto();
            tr = tr("Add a comment...");
        }
        if (AppVersion.current().major == 15 && !AppVersion.current().atLeast(15, 33)) {
            accountPhoto = !YouTubeAuth.signedIn() ? "" : YouTubeAuth.accountPhoto();
            tr = tr("Add a comment...");
        }
        if (AppVersion.current().atLeast(15, 33)) {
            return listEntry().addRaw(SLIM_VIDEO_METADATA_SECTION, commentsContainer(str, commentsCount, accountPhoto, tr, showPanel));
        }
        int i = AppVersion.current().major;
        smallAvatarWanted = i < 15 || i > ICON_LIKES_PLAYLIST;
        chevronIcon = (i >= 15 && i <= ICON_MIX) ? 662 : 775;
        chevronWanted = true;
        nextSection.setSectionHeader(new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer.Header().setRaw(commentsPreviewHeaderRenderer(str, false, commentsCount, accountPhoto, tr, showPanel, true)));
        return listEntry().addItemSectionRender(nextSection);
    }

    private static int[] path(String str, String str2) {
        String[] split = (str + (!str2.isEmpty() ? "," + str2 : "")).split(",");
        int[] iArr = new int[split.length];
        for (int i = 0; i < split.length; i++) {
            iArr[i] = Integer.parseInt(split[i]);
        }
        return iArr;
    }

    private static byte[] replaceAt(byte[] bArr, int[] iArr, int i, byte[] bArr2) {
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        int[] iArr2 = {0};
        boolean z = false;
        while (iArr2[0] < bArr.length) {
            int i2 = iArr2[0];
            long varint = varint(bArr, iArr2);
            int i3 = (int) (varint >>> 3);
            int i4 = (int) (varint & 7);
            if (i4 == 2) {
                int varint2 = (int) varint(bArr, iArr2);
                byte[] copyOfRange = Arrays.copyOfRange(bArr, iArr2[0], iArr2[0] + varint2);
                iArr2[0] = iArr2[0] + varint2;
                if (!z && i3 == iArr[i]) {
                    copyOfRange = i != iArr.length - 1 ? replaceAt(copyOfRange, iArr, i + 1, bArr2) : bArr2;
                    z = i == iArr.length - 1;
                }
                putVarint(byteArrayOutputStream, varint);
                putVarint(byteArrayOutputStream, copyOfRange.length);
                byteArrayOutputStream.write(copyOfRange, 0, copyOfRange.length);
            } else {
                if (i4 != 0) {
                    iArr2[0] = iArr2[0] + (i4 != 5 ? AUTOPLAY_SECONDS : 4);
                } else {
                    varint(bArr, iArr2);
                }
                byteArrayOutputStream.write(bArr, i2, iArr2[0] - i2);
            }
        }
        return byteArrayOutputStream.toByteArray();
    }

    private static String commentPreview(String str) {
        String trim = str.replace('\n', ' ').trim();
        if (trim.codePointCount(0, trim.length()) <= 44) {
            return trim;
        }
        int offsetByCodePoints = trim.offsetByCodePoints(0, 43);
        int lastIndexOf = trim.lastIndexOf(32, offsetByCodePoints);
        if (lastIndexOf > 0 && trim.codePointCount(0, lastIndexOf) >= 22) {
            offsetByCodePoints = lastIndexOf;
        }
        return trim.substring(0, offsetByCodePoints).trim() + "…";
    }

    private static AndroidFullNextProto.ShelfRenderer.Contents relatedItems(List list, long j) {
        AndroidFullNextProto.ShelfRenderer.Contents.ShelfContents shelfContents = new AndroidFullNextProto.ShelfRenderer.Contents.ShelfContents();
        Iterator it = list.iterator();
        while (it.hasNext()) {
            shelfContents.addItem(new AndroidFullNextProto.ShelfRenderer.Contents.ShelfContents.Items().addRaw(FEED_VIDEO_RENDERER, new EncodedProtoMessage(wideCardBytes((InnertubeEndpoint.Video) it.next(), true, j, true))));
        }
        return new AndroidFullNextProto.ShelfRenderer.Contents().setShelfContent(shelfContents.setCollapsedItemCount(list.size()));
    }

    private static ProtoMessage relatedChipHeader(List list, String str) {
        ProtoWriter protoWriter = new ProtoWriter();
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBool(3, true);
        protoWriter.writeBytes(1, relatedChip(tr("All"), protoWriter2.toByteArray(), true));
        Iterator it = list.iterator();
        while (it.hasNext()) {
            String[] strArr = (String[]) it.next();
            if (!"All".equalsIgnoreCase(strArr[0]) && !tr("All").equalsIgnoreCase(strArr[0])) {
                ProtoWriter protoWriter3 = new ProtoWriter();
                protoWriter3.writeBytes(1, utf8("vtprc:" + strArr[1]));
                protoWriter.writeBytes(1, relatedChip(strArr[0], rawField(1, rawField(60487319, protoWriter3.toByteArray())), false));
            }
        }
        ProtoWriter protoWriter4 = new ProtoWriter();
        protoWriter4.writeBytes(1, utf8("vtprc:shorts:" + str));
        protoWriter.writeBytes(1, relatedChip(tr("Shorts"), rawField(1, rawField(60487319, protoWriter4.toByteArray())), false));
        protoWriter.writeBool(5, true);
        return new EncodedProtoMessage(rawField(188360221, rawField(1, rawField(90823135, protoWriter.toByteArray()))));
    }

    private static byte[] relatedChip(String str, byte[] bArr, boolean z) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeInt32(1, CHIP_STYLE_HOME_FILTER);
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(1, protoWriter.toByteArray());
        protoWriter2.writeBytes(2, formattedBytes(str));
        protoWriter2.writeBytes(3, rawField(189079648, bArr));
        protoWriter2.writeBool(4, z);
        return rawField(CHIP_CLOUD_CHIP, protoWriter2.toByteArray());
    }

    public static byte[] relatedChipContinuation(List list, long j) {
        return rawField(10, rawField(196516197, rawField(1, relatedItems(list, j).toByteArray())));
    }

    private static AndroidFullNextProto.ShelfRenderer relatedShelf(List list, long j) {
        AndroidFullNextProto.ShelfRenderer.Contents.ShelfContents shelfContents = new AndroidFullNextProto.ShelfRenderer.Contents.ShelfContents();
        boolean hasWideVideoCards = AppVersion.current().hasWideVideoCards();
        Iterator it = list.iterator();
        while (it.hasNext()) {
            InnertubeEndpoint.Video video = (InnertubeEndpoint.Video) it.next();
            AndroidFullNextProto.ShelfRenderer.Contents.ShelfContents.Items items = new AndroidFullNextProto.ShelfRenderer.Contents.ShelfContents.Items();
            if (hasWideVideoCards) {
                items.addRaw(FEED_VIDEO_RENDERER, new EncodedProtoMessage(wideCardBytes(video, true, j, true)));
            } else {
                items.addVideo(nextVideo(video, j));
            }
            shelfContents.addItem(items);
        }
        return new AndroidFullNextProto.ShelfRenderer().setTitle(nextRuns(tr("Up next"))).setContent(new AndroidFullNextProto.ShelfRenderer.Contents().setShelfContent(shelfContents.setCollapsedItemCount(list.size()))).setAutoplayToggle(new AndroidFullNextProto.ShelfRenderer.Toggle().addButton(new AndroidFullNextProto.ToggleButtonRenderer().setDefaultText(nextRuns(tr("Autoplay"))).setToggledText(nextRuns(tr("Autoplay")))));
    }

    static byte[] asset(String str) {
        return Assets.get(str);
    }

    public static boolean hasZeroState() {
        return AppVersion.current().atLeast(ICON_LIKES_PLAYLIST, 40) && asset("zero_state.bin").length > 0;
    }

    private static byte[] withTexts(byte[] bArr, int i, byte[][] bArr2) {
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        int[] iArr = {0};
        while (iArr[0] < bArr.length) {
            int i2 = iArr[0];
            long varint = varint(bArr, iArr);
            int i3 = (int) (varint >>> 3);
            int i4 = (int) (varint & 7);
            if (i4 == 2) {
                int varint2 = (int) varint(bArr, iArr);
                byte[] copyOfRange = Arrays.copyOfRange(bArr, iArr[0], iArr[0] + varint2);
                iArr[0] = iArr[0] + varint2;
                if (i < ZERO_STATE_TEXT.length && i3 == ZERO_STATE_TEXT[i]) {
                    copyOfRange = withTexts(copyOfRange, i + 1, bArr2);
                } else if (i == ZERO_STATE_TEXT.length && (i3 == 1 || i3 == 2)) {
                    copyOfRange = bArr2[i3 - 1];
                }
                putVarint(byteArrayOutputStream, varint);
                putVarint(byteArrayOutputStream, copyOfRange.length);
                byteArrayOutputStream.write(copyOfRange, 0, copyOfRange.length);
            } else {
                if (i4 != 0) {
                    iArr[0] = iArr[0] + (i4 != 5 ? AUTOPLAY_SECONDS : 4);
                } else {
                    varint(bArr, iArr);
                }
                byteArrayOutputStream.write(bArr, i2, iArr[0] - i2);
            }
        }
        return byteArrayOutputStream.toByteArray();
    }

    private static long varint(byte[] bArr, int[] iArr) {
        long j = 0;
        int i = 0;
        while (true) {
            int i2 = iArr[0];
            iArr[0] = i2 + 1;
            j |= (long) (bArr[i2] & Byte.MAX_VALUE) << i;
            if (bArr[i2] >= 0) {
                return j;
            }
            i += 7;
        }
    }

    private static void putVarint(ByteArrayOutputStream byteArrayOutputStream, long j) {
        while ((j & (-128)) != 0) {
            byteArrayOutputStream.write(((int) (j & 127)) | 128);
            j >>>= 7;
        }
        byteArrayOutputStream.write((int) j);
    }

    private static void addZeroState(AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer itemSectionRenderer) {
        addElement(itemSectionRenderer, asset("zero_state.bin"));
    }

    private static void addElement(AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer itemSectionRenderer, final byte[] bArr) {
        itemSectionRenderer.addContent(nextSectionContents().addRaw(153515154, new ProtoMessage() {
            @Override
            public void writeTo(ProtoWriter protoWriter) {
                protoWriter.writeRawBytes(bArr);
            }

            @Override
            public void mergeFrom(ProtoReader protoReader) throws IOException {
            }
        }));
    }

    private static byte[] withZeroStateTemplates(byte[] bArr) {
        return withTemplates(bArr, asset("zero_state_templates.bin"));
    }

    private static byte[] withTemplates(byte[] bArr, byte[] bArr2) {
        byte[] copyOf = Arrays.copyOf(bArr, bArr.length + bArr2.length);
        System.arraycopy(bArr2, 0, copyOf, bArr.length, bArr2.length);
        return copyOf;
    }

    public static byte[] commentsZeroState(boolean z, boolean z2, String str, boolean z3) {
        AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer nextSection = nextSection();
        if (z) {
            nextSection.setSectionHeader(commentsHeader(str, z3));
        }
        addZeroState(nextSection);
        AndroidFullNextProto.Root.ContinuationContents continuationContents = new AndroidFullNextProto.Root.ContinuationContents();
        if (z2 && !z) {
            continuationContents.addItemSectionContinuation(nextSection);
        } else {
            continuationContents.addSectionListContinuation(new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results().addContent(listEntry().addItemSectionRender(nextSection)));
        }
        return withZeroStateTemplates(new AndroidFullNextProto.Root().setContinuation(continuationContents).toByteArray());
    }

    public static byte[] next(InnertubeEndpoint.WatchPage watchPage, long j, int i, String str, String str2, List list, Queue queue, Config config) throws Exception {
        String str3;
        InnertubeEndpoint.Video video = watchPage.video;
        String str4 = video.channelId;
        long parseCount = parseCount(video.views);
        long parseCount2 = parseCount(video.likes);
        AndroidFullNextProto.VideoMetadataRenderer addPb13 = new AndroidFullNextProto.VideoMetadataRenderer().setTitle(nextRuns(video.title)).setViewCount(nextRuns(fullCount(parseCount, "view", "views"))).setDescription(linkedRuns(video.description)).setPublishDate(nextRuns(publishedOn(video.published, watchPage.dateText))).setVideoId(video.id).setShortViewCount(nextRuns(shortCount(parseCount, "views"))).setAllowRatings(1).setIsLimitedState(0).addPb13(new AndroidFullNextProto.VideoMetadataRenderer.PbVarious13().addPb(new AndroidFullNextProto.VideoMetadataRenderer.PbVarious13.PbVarious().setVideoId(nextRuns(video.id)).addCount1(new AndroidFullNextProto.SimpleText().setText(parseCount2 + " likes")).setInt2(2).setInt3((int) Math.min(parseCount2, 2147483647L)).setInt13(1).setInt23(0)));
        AndroidFullNextProto.AuthorRendererData.SubscribeButtonData.SubContents nextSubscribeButton = nextSubscribeButton(str4, watchPage.subscribers);
        AndroidFullNextProto.AuthorRendererData naviData = new AndroidFullNextProto.AuthorRendererData().setAvatars(nextThumbnails(avatarOrDefault(watchPage.ownerAvatar), 48, 48)).setName(nextRuns(video.channel)).setNaviData(nextChannelNavigation(str4));
        if (!ownChannel(str4)) {
            naviData.addSubscribeButton(new AndroidFullNextProto.AuthorRendererData.SubscribeButtonData().addContent(nextSubscribeButton));
        }
        String subscriberText = subscriberText(watchPage.subscribers);
        if (!subscriberText.isEmpty()) {
            naviData.setSubscribeCount(nextRuns(subscriberText));
        }
        AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results results = new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results();
        boolean z = AppVersion.current().hasModernLayoutFamily() || (config != null && config.getBool("new_layout", false));
        if (i >= PIVOT_BAR_VERSION) {
            AndroidFullNextProto.SlimVideoMetadataRenderer slimMetadata = slimMetadata(watchPage, nextSubscribeButton, j, i, z);
            if (z && AppVersion.current().hasSectionWatchMetadata()) {
                AndroidFullNextProto.SlimVideoActionBarRenderer slimVideoActionBarRenderer = new AndroidFullNextProto.SlimVideoActionBarRenderer();
                Iterator it = slimMetadata.getButtonsList().iterator();
                while (it.hasNext()) {
                    slimVideoActionBarRenderer.addButton((AndroidFullNextProto.SlimMetadataButton) it.next());
                }
                byte[] showPanel = showPanel(DESCRIPTION_PANEL_ID, descriptionPanel(video, publishedOn(video.published, watchPage.dateText), parseCount2, parseCount, config == null || config.getBool("white_description", true)));
                AndroidFullNextProto.SlimVideoInformationRenderer expandedSubtitle = new AndroidFullNextProto.SlimVideoInformationRenderer().setTitle(nextRuns(video.title)).setCollapsedSubtitle(slimMetadata.getCollapsedSubtitle()).setExpandedSubtitle(slimMetadata.getExpandedSubtitle());
                expandedSubtitle.addRawField(3, showPanel).addRawField(4, showPanel).addRawField(5, showPanel).addRawField(CHIP_STYLE_HOME_FILTER, showPanel).addRawField(7, showPanel).addRawField(AUTOPLAY_SECONDS, showPanel).addRawField(REEL_STYLE_SHORTS_VIDEO, showPanel).addRawField(10, showPanel);
                RawFieldsMessage addMessage = new RawFieldsMessage().addMessage(1, rendererContainer(218178449, expandedSubtitle)).addMessage(1, rendererContainer(217811633, slimVideoActionBarRenderer));
                if (slimMetadata.getOwner() != null && slimMetadata.getOwner().getOwnerCount() > 0) {
                    addMessage.addMessage(1, rendererContainer(119170535, slimMetadata.getOwner().getOwner(0)));
                }
                addMessage.addString(2, video.id).addBool(239610506, false);
                results.addContent(listEntry().addRaw(SLIM_VIDEO_METADATA_SECTION, addMessage));
            } else {
                results.addContent(listEntry().addItemSectionRender(nextSection().addContent(nextSectionContents().addSlimVideoMetadata(slimMetadata))));
            }
        } else {
            results.addContent(listEntry().addItemSectionRender(nextSection().addContent(nextSectionContents().addVideoMetadata(addPb13))));
            results.addContent(listEntry().addItemSectionRender(nextSection().addContent(nextSectionContents().addAuthorData(naviData))));
        }
        boolean z2 = i >= PIVOT_BAR_VERSION;
        AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents resultsContents = null;
        if (!list.isEmpty() || (str2 != null && !str2.isEmpty())) {
            if (AppVersion.current().hasWatchCommentsPreview() && z2) {
                resultsContents = commentsEntryPoint(video.id, list, j, str2, config);
            }
            AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer sectionHeader = nextSection().setSectionHeader(!z2 ? commentsTitleHeader() : commentsHeader(video.id, false));
            Iterator it2 = list.iterator();
            while (it2.hasNext()) {
                sectionHeader.addContent(nextSectionContents().addCommentThread(commentThread((InnertubeEndpoint.Comment) it2.next(), j, video.id)));
            }
            if (z2 && str2 != null && !str2.isEmpty()) {
                sectionHeader.addCommentRequest(commentRequest(str2));
            }
            if (resultsContents == null) {
                resultsContents = listEntry().addItemSectionRender(sectionHeader);
            }
        }
        if (resultsContents == null && z2 && !InnertubeEndpoint.commentsMessage(video.id).isEmpty()) {
            AndroidFullNextProto.TextRuns addRun = new AndroidFullNextProto.TextRuns().addRun(new AndroidFullNextProto.TextRuns.TextRun().setText(tr("Comments are disabled") + ". ").setBold(0).setColor(-1)).addRun(new AndroidFullNextProto.TextRuns.TextRun().setText(tr("Learn more")).setBold(0).setColor(-15303994).setNavigation(new AndroidFullNextProto.NavigationData().setUrl(InnertubeEndpoint.commentsOffUrl(video.id))));
            if (AppVersion.current().atLeast(ICON_LIKES_PLAYLIST, 19)) {
                resultsContents = listEntry().addRaw(SLIM_VIDEO_METADATA_SECTION, new RawFieldsMessage().addMessage(1, rendererContainer(217570036, new AndroidFullNextProto.SlimVideoDescriptionRenderer().setDescription(addRun))).addString(2, video.id).addBool(AUTOPLAY_SECONDS, true).addBool(239610506, true));
            } else {
                resultsContents = listEntry().addItemSectionRender(nextSection().setSectionHeader(new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer.Header().addSectionHeader(new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer.Header.ItemSectionHeaderRenderer().setTitle(addRun))));
            }
        }
        boolean z3 = resultsContents != null && z2 && AppVersion.current().hasWatchCommentsPreview() && hasElementCommentsBox() && !(list.isEmpty() && (str2 == null || str2.isEmpty()));
        boolean z4 = false;
        if (resultsContents == null && z2 && list.isEmpty() && hasZeroState() && InnertubeEndpoint.commentsMessage(video.id).isEmpty()) {
            AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer nextSection = nextSection();
            addZeroState(nextSection);
            resultsContents = listEntry().addItemSectionRender(nextSection);
            z4 = true;
        }
        boolean hasWatchCommentsPreview = AppVersion.current().hasWatchCommentsPreview();
        if (hasWatchCommentsPreview && resultsContents != null) {
            results.addContent(resultsContents);
            results.addContent(listEntry().addItemSectionRender(nextSection()));
        }
        if (i >= 11 && !AppVersion.current().hasModernLayoutFamily() && !watchPage.related.isEmpty()) {
            results.addContent(listEntry().addShelf(relatedShelf(watchPage.related, j)));
        } else if (AppVersion.current().atLeast(15, 33) && !watchPage.related.isEmpty()) {
            results.addContent(listEntry().addShelf(new AndroidFullNextProto.ShelfRenderer().setContent(relatedItems(watchPage.related, j)).setHeader(relatedChipHeader(InnertubeEndpoint.relatedChips(watchPage.video.id), watchPage.video.id))));
        } else if (!watchPage.related.isEmpty()) {
            results.addContent(listEntry().addItemSectionRender(relatedSection(watchPage.related, j)));
        }
        if (!hasWatchCommentsPreview && resultsContents != null) {
            results.addContent(listEntry().addItemSectionRender(nextSection()));
            results.addContent(resultsContents);
        }
        if (str2 == null || str2.isEmpty()) {
            str3 = str;
        } else {
            str3 = !z2 ? str2 : "";
        }
        String str5 = str3;
        if (str5 != null && !str5.isEmpty()) {
            results.addContinuation(nextContinuations(str5));
        }
        AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults addContent = new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults().addContent(new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents().addResult(results));
        if (queue != null && !queue.videos.isEmpty()) {
            addContent.setPlaylist(playlistPanel(queue, j));
        }
        if (queue != null) {
            addContent.setAutoplayNext(queueSet(queue));
        } else if (!watchPage.related.isEmpty()) {
            addContent.setAutoplayNext(autoplaySet(((InnertubeEndpoint.Video) watchPage.related.get(0)).id));
        }
        byte[] byteArray = new AndroidFullNextProto.Root().addContent(new AndroidFullNextProto.Root.Contents().addNextResults(addContent)).setNavigationEndpoint(new AndroidFullNextProto.NavigationData().setNavProperties(new AndroidFullNextProto.NavigationData.NavData().setNavId(video.id))).setPoverlays(new AndroidFullNextProto.Root.PlayerOverlays().setOverlay(playerOverlay(video, watchPage.related, upNext(queue, watchPage.related), j))).toByteArray();
        if (z3) {
            byteArray = withTemplates(byteArray, asset("comments_box_templates.bin"));
        }
        return !z4 ? byteArray : withZeroStateTemplates(byteArray);
    }

    private static AndroidFullNextProto.Root.PlayerOverlays.PlayerOverlaysRenderer playerOverlay(InnertubeEndpoint.Video video, List list, InnertubeEndpoint.Video video2, long j) {
        AndroidFullNextProto.OverlayVideoDetails title = new AndroidFullNextProto.OverlayVideoDetails().setTitle(nextRuns(video.title));
        if (!video.channel.isEmpty()) {
            title.setSubtitle(nextRuns(video.channel));
        }
        AndroidFullNextProto.Root.PlayerOverlays.PlayerOverlaysRenderer showButtons = new AndroidFullNextProto.Root.PlayerOverlays.PlayerOverlaysRenderer().setDetails(new AndroidFullNextProto.OverlayDetailsSlot().setDetails(title)).setShowButtons(true);
        if (video2 != null) {
            showButtons.setAutoplayCard(autoplayCard(video2));
        }
        AndroidFullNextProto.ButtonEndpoint shareEndpoint = shareEndpoint(video.id, video.title);
        showButtons.setShareButton(new AndroidFullNextProto.SlimMetadataButton.SlimMetadataButtonRenderer.ButtonContainer().setButton(new AndroidFullNextProto.ButtonRenderer().setText(nextRuns(tr("Share"))).setIcon(new AndroidFullNextProto.IconContainer().setIconType(ICON_SHARE)).setServiceEndpoint(shareEndpoint).setNavigationEndpoint(shareEndpoint)));
        if (list != null && !list.isEmpty()) {
            AndroidFullNextProto.EndScreen title2 = new AndroidFullNextProto.EndScreen().setTitle(nextRuns(tr("Up next")));
            for (int i = 0; i < list.size() && i < PIVOT_BAR_VERSION; i++) {
                InnertubeEndpoint.Video video3 = (InnertubeEndpoint.Video) list.get(i);
                title2.addResult(new AndroidFullNextProto.EndScreenItem().setVideo(new AndroidFullNextProto.EndScreenVideo().setVideoId(video3.id).setThumbnail(nextThumbnails(hqThumbnail(video3.id), 480, 360)).setTitle(nextRuns(video3.title)).setByline(nextRuns(video3.channel)).setLength(nextRuns(lengthText(video3.duration))).setViews(nextRuns(shortCount(parseCount(video3.views), "views"))).setLengthSeconds(InnertubeEndpoint.durationSecondsPublic(video3.duration)).setNavigation(new AndroidFullNextProto.NavigationData().setNavProperties(new AndroidFullNextProto.NavigationData.NavData().setNavId(video3.id)))));
            }
            showButtons.setEndScreen(new AndroidFullNextProto.EndScreenSlot().setEndScreen(title2));
        }
        return showButtons;
    }

    private static InnertubeEndpoint.Video upNext(Queue queue, List list) {
        if (queue == null) {
            if (list.isEmpty()) {
                return null;
            }
            return (InnertubeEndpoint.Video) list.get(0);
        }
        if (queue.next() < 0) {
            return null;
        }
        return (InnertubeEndpoint.Video) queue.videos.get(queue.next());
    }

    private static byte[] autoplayCard(InnertubeEndpoint.Video video) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(1, formattedBytes(tr("Up next")));
        protoWriter.writeBytes(2, formattedBytes(video.title));
        if (!video.channel.isEmpty()) {
            protoWriter.writeBytes(3, formattedBytes(video.channel));
        }
        protoWriter.writeMessage(7, nextThumbnails(hqThumbnail(video.id), 480, 360));
        protoWriter.writeUInt32(AUTOPLAY_SECONDS, AUTOPLAY_SECONDS);
        protoWriter.writeBytes(REEL_STYLE_SHORTS_VIDEO, cardButton("Cancel"));
        protoWriter.writeBytes(10, cardButton("Play now"));
        String lengthText = lengthText(video.duration);
        if (!lengthText.isEmpty()) {
            protoWriter.writeMessage(ICON_LIKES_PLAYLIST, new VideoListProto.VideoWithContextRenderer.Overlays().addTime(new VideoListProto.VideoWithContextRenderer.Overlays.TimeStatus().addText(browseRuns(lengthText))));
        }
        protoWriter.writeString(21, video.id);
        return rawField(92155347, protoWriter.toByteArray());
    }

    private static byte[] cardButton(String str) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(5, formattedBytes(tr(str)));
        return rawField(BUTTON_RENDERER, protoWriter.toByteArray());
    }

    private static AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents listEntry() {
        return new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents();
    }

    private static boolean hasElementCommentsBox() {
        return AppVersion.current().atLeast(15, 33) && asset("comments_box.bin").length > 0 && asset("comments_box_templates.bin").length > 0;
    }

    private static RawFieldsMessage commentsContainer(String str, String str2, String str3, String str4, byte[] bArr) {
        boolean hasElementCommentsBox = hasElementCommentsBox();
        AndroidFullNextProto.TextRuns addRun = new AndroidFullNextProto.TextRuns().addRun(new AndroidFullNextProto.TextRuns.TextRun().setText("\u200a" + tr("Comments")).setBold(0).setColor(-1));
        if (str2 != null && !str2.isEmpty()) {
            addRun.addRun(new AndroidFullNextProto.TextRuns.TextRun().setText("  " + str2).setBold(0).setColor(-9342607));
        }
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(1, nextThumbnails(avatarOrDefault(str3), 88, 88).toByteArray());
        protoWriter.writeBytes(2, new AndroidFullNextProto.TextRuns().addRun(new AndroidFullNextProto.TextRuns.TextRun().setText((str4 == null || str4.isEmpty()) ? " " : str4).setBold(0).setColor(-9342607)).toByteArray());
        if (bArr != null) {
            protoWriter.writeBytes(3, bArr);
        }
        VideoListProto.TextRuns addRun2 = new VideoListProto.TextRuns().addRun(new VideoListProto.TextRuns.TextRun().setText(" "));
        ProtoWriter protoWriter2 = new ProtoWriter();
        new HeaderButtonProto(addRun2, 0).writeTo(protoWriter2);
        protoWriter.writeBytes(CHIP_STYLE_HOME_FILTER, protoWriter2.toByteArray());
        if (!hasElementCommentsBox) {
            protoWriter.writeBytes(15, addRun.toByteArray());
        }
        protoWriter.writeInt32(19, 0);
        RawFieldsMessage rawFieldsMessage = new RawFieldsMessage();
        if (hasElementCommentsBox) {
            rawFieldsMessage.addMessage(1, rendererContainer(153515154, new EncodedProtoMessage(withTexts(asset("comments_box.bin"), 0, new byte[][]{utf8("\u2003" + tr("Comments")), utf8((str2 == null || str2.isEmpty()) ? "" : "\u2009\u2009" + str2)}))));
        }
        return rawFieldsMessage.addMessage(1, rendererContainer(119170535, new EncodedProtoMessage(protoWriter.toByteArray()))).addString(2, str).addBool(AUTOPLAY_SECONDS, true).addBool(239610506, true);
    }

    private static byte[] utf8(String str) {
        try {
            return str.getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static RawFieldsMessage rendererContainer(int i, ProtoMessage protoMessage) {
        return new RawFieldsMessage().addMessage(i, protoMessage);
    }

    private static AndroidFullNextProto.Continuations nextContinuations(String str) {
        return new AndroidFullNextProto.Continuations().addNext(new AndroidFullNextProto.Continuations.NextContinuationData().setToken(str));
    }

    private static AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer relatedSection(List list, long j) {
        AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer nextSection = nextSection();
        boolean hasWideVideoCards = AppVersion.current().hasWideVideoCards();
        Iterator it = list.iterator();
        while (it.hasNext()) {
            InnertubeEndpoint.Video video = (InnertubeEndpoint.Video) it.next();
            if (hasWideVideoCards) {
                nextSection.addContent(nextSectionContents().addRaw(FEED_VIDEO_RENDERER, new EncodedProtoMessage(wideCardBytes(video, true, j, true))));
            } else {
                nextSection.addContent(nextSectionContents().addNextVideo(nextVideo(video, j)));
            }
        }
        return nextSection;
    }

    private static AndroidFullNextProto.CommentThreadRenderer commentThread(InnertubeEndpoint.Comment comment, long j, String str) {
        return commentThread(comment, j, str, true);
    }

    private static AndroidFullNextProto.CommentThreadRenderer commentThread(InnertubeEndpoint.Comment comment, long j, String str, boolean z) {
        return commentThread(comment, j, str, z, 0);
    }

    private static AndroidFullNextProto.CommentThreadRenderer commentThread(InnertubeEndpoint.Comment comment, long j, String str, boolean z, int i) {
        AndroidFullNextProto.CommentThreadRenderer comment2 = new AndroidFullNextProto.CommentThreadRenderer().setComment(new AndroidFullNextProto.CommentThreadRenderer.CommentWrapper().setComment(commentRenderer(comment, j, !z ? "" : str, i, str)));
        long parseCount = parseCount(comment.replyCount);
        if (z && parseCount > 0) {
            ProtoWriter protoWriter = new ProtoWriter();
            protoWriter.writeBytes(5, formattedBytes(viewReplies(comment.replyCount, parseCount)));
            ProtoWriter protoWriter2 = new ProtoWriter();
            if (AppVersion.current().hasNativeDownload() && !comment.id.isEmpty()) {
                protoWriter.writeBytes(REEL_STYLE_SHORTS_VIDEO, repliesCommand(str, comment.id));
            }
            protoWriter2.writeBytes(AUTOPLAY_SECONDS, rawField(BUTTON_RENDERER, protoWriter.toByteArray()));
            comment2.setRawReplies(rawField(65060753, protoWriter2.toByteArray()));
        }
        return comment2;
    }

    private static byte[] repliesCommand(String str, String str2) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeString(1, YoutubeiEndpoint.repliesToken(str, str2));
        protoWriter.writeBytes(3, formattedBytes(tr("Replies")));
        return rawField(SHOW_COMMENT_REPLIES, protoWriter.toByteArray());
    }

    public static byte[] repliesPage(InnertubeEndpoint.Comment comment, List list, long j, String str, String str2) {
        AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer nextSection = nextSection();
        if (comment != null) {
            nextSection.addContent(nextSectionContents().addCommentThread(commentThread(comment, j, str, false, 1).setHideDivider(true)));
        }
        AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer nextSection2 = nextSection();
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(2, rawField(93764576, replyBoxPayload(YouTubeAuth.accountPhoto(), tr("Add a public reply..."), comment != null ? InnertubeEndpoint.createReplyParams(str, comment.id) : "")));
        nextSection2.setSectionHeader(new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer.Header().setRaw(rawField(105977417, protoWriter.toByteArray())));
        Iterator it = list.iterator();
        while (it.hasNext()) {
            nextSection2.addContent(nextSectionContents().addCommentThread(commentThread((InnertubeEndpoint.Comment) it.next(), j, str, false, 2)));
        }
        if (str2 != null && !str2.isEmpty()) {
            nextSection2.addCommentRequest(commentRequest(str2));
        } else if (list.isEmpty()) {
            nextSection2.addCommentRequest(commentRequest(YoutubeiEndpoint.emptyToken(str)));
        }
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(50195462, nextSection.toByteArray());
        ProtoWriter protoWriter3 = new ProtoWriter();
        protoWriter3.writeBytes(50195462, nextSection2.toByteArray());
        ProtoWriter protoWriter4 = new ProtoWriter();
        if (comment != null) {
            protoWriter4.writeBytes(1, protoWriter2.toByteArray());
        }
        protoWriter4.writeBytes(1, protoWriter3.toByteArray());
        ProtoWriter protoWriter5 = new ProtoWriter();
        protoWriter5.writeBytes(PANEL_SECTION_LIST, protoWriter4.toByteArray());
        ProtoWriter protoWriter6 = new ProtoWriter();
        protoWriter6.writeString(2, tr("Replies"));
        protoWriter6.writeInt32(3, 1);
        protoWriter6.writeBytes(4, protoWriter5.toByteArray());
        protoWriter6.writeString(11, "comment-replies");
        ProtoWriter protoWriter7 = new ProtoWriter();
        protoWriter7.writeBytes(58174010, protoWriter6.toByteArray());
        ProtoWriter protoWriter8 = new ProtoWriter();
        protoWriter8.writeBytes(1, protoWriter7.toByteArray());
        ProtoWriter protoWriter9 = new ProtoWriter();
        protoWriter9.writeBytes(58173949, protoWriter8.toByteArray());
        ProtoWriter protoWriter10 = new ProtoWriter();
        protoWriter10.writeRawBytes(browseRoot().toByteArray());
        protoWriter10.writeBytes(REEL_STYLE_SHORTS_VIDEO, protoWriter9.toByteArray());
        return protoWriter10.toByteArray();
    }

    public static byte[] repliesContinuation(List list, String str, String str2) {
        AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer nextSection = nextSection();
        Iterator it = list.iterator();
        while (it.hasNext()) {
            nextSection.addContent(nextSectionContents().addCommentThread(commentThread((InnertubeEndpoint.Comment) it.next(), System.currentTimeMillis(), str2, false, 2)));
        }
        if (str != null && !str.isEmpty()) {
            nextSection.addCommentRequest(commentRequest(str));
        }
        return new AndroidFullNextProto.Root().setContinuation(new AndroidFullNextProto.Root.ContinuationContents().addItemSectionContinuation(nextSection)).toByteArray();
    }

    public static final class EncodedProtoMessage extends ProtoMessage {
        private final byte[] encoded;

        EncodedProtoMessage(byte[] bArr) {
            this.encoded = bArr;
        }

        @Override
        public void writeTo(ProtoWriter protoWriter) {
            protoWriter.writeRawBytes(this.encoded);
        }

        @Override
        public void mergeFrom(ProtoReader protoReader) throws IOException {
            while (protoReader.hasMore()) {
                protoReader.skip(protoReader.readTag());
            }
        }
    }

    private static String viewReplies(String str, long j) {
        if (isPolish()) {
            if (AppVersion.current().atLeast(ICON_LIKES_PLAYLIST, 2)) {
                return (j != 1 ? str + " odpowiedzi" : "1 odpowiedź").toUpperCase(Locale.ROOT);
            }
            return j != 1 ? "Wyświetl " + str + " odpowiedzi" : "Wyświetl odpowiedź";
        }
        if (AppVersion.current().atLeast(ICON_LIKES_PLAYLIST, 2)) {
            return (j != 1 ? str + " replies" : "1 reply").toUpperCase(Locale.ROOT);
        }
        return j != 1 ? "View " + str + " replies" : "View reply";
    }

    private static byte[] commentImageAttachment(InnertubeEndpoint.Comment comment) {
        ProtoWriter protoWriter = new ProtoWriter();
        for (InnertubeEndpoint.CommentImageSource commentImageSource : (Iterable<InnertubeEndpoint.CommentImageSource>) (Iterable) comment.imageSources) {
            if (commentImageSource != null && commentImageSource.url != null && !commentImageSource.url.isEmpty()) {
                ProtoWriter protoWriter2 = new ProtoWriter();
                protoWriter2.writeString(1, commentImageSource.url);
                if (commentImageSource.width > 0) {
                    protoWriter2.writeInt32(2, commentImageSource.width);
                }
                if (commentImageSource.height > 0) {
                    protoWriter2.writeInt32(3, commentImageSource.height);
                }
                protoWriter.writeBytes(1, protoWriter2.toByteArray());
            }
        }
        ProtoWriter protoWriter3 = new ProtoWriter();
        protoWriter3.writeBytes(1, protoWriter.toByteArray());
        ProtoWriter protoWriter4 = new ProtoWriter();
        protoWriter4.writeBytes(120744665, protoWriter3.toByteArray());
        return protoWriter4.toByteArray();
    }

    private static AndroidFullNextProto.CommentRenderer commentRenderer(InnertubeEndpoint.Comment comment, long j, String str) {
        return commentRenderer(comment, j, str, 0);
    }

    private static AndroidFullNextProto.CommentRenderer commentRenderer(InnertubeEndpoint.Comment comment, long j, String str, int i) {
        return commentRenderer(comment, j, str, i, str);
    }

    private static AndroidFullNextProto.CommentRenderer commentRenderer(InnertubeEndpoint.Comment comment, long j, String str, int i, String str2) {
        String str3 = comment.text;
        if (!comment.renderMedia && !comment.imageFileName.isEmpty()) {
            str3 = !str3.isEmpty() ? str3 + "\n" + comment.imageFileName : comment.imageFileName;
        }
        AndroidFullNextProto.CommentRenderer authorThumbnail = new AndroidFullNextProto.CommentRenderer().setCommentId(comment.id).setAuthor(nextRuns(comment.author)).setContent(nextRuns(str3)).setAuthorThumbnail(nextThumbnails(avatarOrDefault(comment.avatar), 48, 48));
        if (comment.renderMedia && !comment.imageSources.isEmpty() && AppVersion.current().atLeast(15, 33)) {
            authorThumbnail.addRawField(REPLY_ROW_AVATAR_PX, commentImageAttachment(comment));
            authorThumbnail.addVarintField(54, 1);
        }
        if (!comment.authorId.isEmpty()) {
            authorThumbnail.setAuthorEndpoint(nextChannelNavigation(comment.authorId));
        }
        String relativeTime = relativeTime(comment.published, j);
        if (!relativeTime.isEmpty()) {
            authorThumbnail.setSecondary(nextRuns(relativeTime));
        }
        if (!comment.likeAction.isEmpty() && !comment.dislikeAction.isEmpty()) {
            boolean equals = "LIKE".equals(comment.voteStatus);
            String str4 = !comment.likeCount.isEmpty() ? comment.likeCount : "0";
            String bumpCount = !comment.likeCountLiked.isEmpty() ? comment.likeCountLiked : bumpCount(str4, 1);
            authorThumbnail.addRawField(10, actionButtons(comment.voteStatus, comment.likeAction, comment.unlikeAction, comment.dislikeAction, comment.undislikeAction, bumpCount, str4, comment.replyCount, (comment.id.isEmpty() || !AppVersion.current().hasNativeDownload() || str == null || str.isEmpty()) ? null : repliesCommand(str, comment.id)));
            authorThumbnail.addRawField(28, formattedBytes(!equals ? str4 : bumpCount));
        }
        if (i == 0 && !comment.id.isEmpty() && AppVersion.current().hasNativeDownload() && str != null && !str.isEmpty()) {
            authorThumbnail.addRawField(32, repliesCommand(str, comment.id));
        }
        if (i == 0 && AppVersion.current().atLeast(ICON_LIKES_PLAYLIST, 2)) {
            ProtoWriter protoWriter = new ProtoWriter();
            protoWriter.writeInt32(1, 5);
            authorThumbnail.addRawField(59, protoWriter.toByteArray());
        }
        if (i != 0 && AppVersion.current().hasNativeDownload()) {
            ProtoWriter protoWriter2 = new ProtoWriter();
            protoWriter2.writeInt32(1, 5);
            authorThumbnail.addRawField(59, protoWriter2.toByteArray());
            if (i == 2) {
                authorThumbnail.addVarintField(30, 2);
            }
            if (i == 1) {
                authorThumbnail.addVarintField(31, 2);
            }
        }
        if (!comment.id.isEmpty()) {
            authorThumbnail.addRawField(AUTOPLAY_SECONDS, commentMenu(comment, str2));
        }
        return authorThumbnail;
    }

    private static byte[] commentMenu(InnertubeEndpoint.Comment comment, String str) {
        ProtoWriter protoWriter = new ProtoWriter();
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(1, formattedBytes(tr("Share")));
        protoWriter2.writeBytes(2, iconBytes(ICON_SHARE));
        protoWriter2.writeBytes(3, new AndroidFullNextProto.ButtonEndpoint().setShare(new AndroidFullNextProto.ButtonEndpoint.ShareIntent().setType("text/plain").setChooserTitle(tr("Share")).addExtras(new AndroidFullNextProto.ButtonEndpoint.ShareIntent.Extra().setKey("android.intent.extra.TEXT").setValue(comment.text))).toByteArray());
        protoWriter.writeBytes(1, rawField(66441108, protoWriter2.toByteArray()));
        String deleteCommentAction = InnertubeEndpoint.deleteCommentAction(str, comment.id, comment.authorId);
        if (!deleteCommentAction.isEmpty()) {
            ProtoWriter protoWriter3 = new ProtoWriter();
            protoWriter3.writeBytes(1, formattedBytes(tr("Delete")));
            ProtoWriter protoWriter4 = new ProtoWriter();
            protoWriter4.writeString(1, deleteCommentAction);
            protoWriter3.writeBytes(3, rawField(PERFORM_COMMENT_ACTION, protoWriter4.toByteArray()));
            protoWriter.writeBytes(1, rawField(66441108, protoWriter3.toByteArray()));
        }
        return rawField(66439850, protoWriter.toByteArray());
    }

    public static byte[] commentsContinuation(List list, long j, String str, String str2) {
        AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer nextSection = nextSection();
        Iterator it = list.iterator();
        while (it.hasNext()) {
            nextSection.addContent(nextSectionContents().addCommentThread(commentThread((InnertubeEndpoint.Comment) it.next(), j, str2)));
        }
        AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results addContent = new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results().addContent(listEntry().addItemSectionRender(nextSection));
        if (str != null && !str.isEmpty()) {
            addContent.addContinuation(nextContinuations(str));
        }
        return new AndroidFullNextProto.Root().setContinuation(new AndroidFullNextProto.Root.ContinuationContents().addSectionListContinuation(addContent)).toByteArray();
    }

    public static byte[] commentsSection(List list, long j, String str, String str2, boolean z, String str3) {
        AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer nextSection = nextSection();
        if (str2 != null && !AppVersion.current().hasNativeDownload()) {
            nextSection.setSectionHeader(commentsHeader(str2, z));
        }
        Iterator it = list.iterator();
        while (it.hasNext()) {
            nextSection.addContent(nextSectionContents().addCommentThread(commentThread((InnertubeEndpoint.Comment) it.next(), j, str3)));
        }
        if (str != null && !str.isEmpty()) {
            nextSection.addCommentRequest(commentRequest(str));
        }
        return new AndroidFullNextProto.Root().setContinuation(new AndroidFullNextProto.Root.ContinuationContents().addItemSectionContinuation(nextSection)).toByteArray();
    }

    public static byte[] commentsPanelReload(List list, long j, String str, boolean z, String str2) {
        AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer sectionHeader = nextSection().setSectionHeader(commentsHeader(str2, z));
        Iterator it = list.iterator();
        while (it.hasNext()) {
            sectionHeader.addContent(nextSectionContents().addCommentThread(commentThread((InnertubeEndpoint.Comment) it.next(), j, str2)));
        }
        if (str != null && !str.isEmpty()) {
            sectionHeader.addCommentRequest(commentRequest(str));
        }
        return new AndroidFullNextProto.Root().setContinuation(new AndroidFullNextProto.Root.ContinuationContents().addSectionListContinuation(new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results().addContent(listEntry().addItemSectionRender(sectionHeader)))).toByteArray();
    }

    private static AndroidFullNextProto.NextRequest commentRequest(String str) {
        return new AndroidFullNextProto.NextRequest().addContinuation(new AndroidFullNextProto.NextRequest.ContinuationData().setToken(str));
    }

    public static byte[] relatedContinuation(List list, long j, String str) {
        AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results addContent = new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results().addContent(listEntry().addItemSectionRender(relatedSection(list, j)));
        if (str != null && !str.isEmpty()) {
            addContent.addContinuation(nextContinuations(str));
        }
        return new AndroidFullNextProto.Root().setContinuation(new AndroidFullNextProto.Root.ContinuationContents().addSectionListContinuation(addContent)).toByteArray();
    }

    private static AndroidFullNextProto.AuthorRendererData.SubscribeButtonData.SubContents nextSubscribeButton(String str, String str2) {
        return nextSubscribeButton(str, str2, false);
    }

    private static AndroidFullNextProto.AuthorRendererData.SubscribeButtonData.SubContents nextSubscribeButton(String str, String str2, boolean z) {
        boolean z2 = !z && AppVersion.current().hasNativeDownload();
        AndroidFullNextProto.AuthorRendererData.SubscribeButtonData.SubContents identifier = new AndroidFullNextProto.AuthorRendererData.SubscribeButtonData.SubContents().setChannelId(str).setInt3(!AccountActions.isSubscribed(str) ? 0 : 1).setInt4(1).setInt6(!AppVersion.current().hasNativeDownload() ? 0 : 1).setInt8(0).setSubscribeButton(!z2 ? nextRunsBold("SUBSCRIBE") : nextRunsBoldRed("SUBSCRIBE")).setSubscribedLabel(nextRunsBold("SUBSCRIBED")).setSubscribeLabel(!z2 ? nextRunsBold("SUBSCRIBE") : nextRunsBoldRed("SUBSCRIBE")).setUnsubscribeLabel(nextRunsBold("UNSUBSCRIBE")).addAction(new AndroidFullNextProto.AuthorRendererData.SubscribeButtonData.SubContents.SubAction().addSubscr1(new AndroidFullNextProto.AuthorRendererData.SubscribeButtonData.SubContents.SubAction.Sub1().setId(str).setParams("b"))).addAction(new AndroidFullNextProto.AuthorRendererData.SubscribeButtonData.SubContents.SubAction().addSubscr2(new AndroidFullNextProto.AuthorRendererData.SubscribeButtonData.SubContents.SubAction.Sub2().setId(str).setParams("c"))).setIdentifier("watch-subscribe");
        long parseCount = parseCount(str2);
        if (parseCount > 0) {
            identifier.setShortSubscriberCount(nextRuns(fullCount(parseCount, "subscriber", "subscribers")));
            identifier.setLongSubscriberCount(nextRuns(shortCount(parseCount, "subscribers")));
        }
        return identifier;
    }

    private static AndroidFullNextProto.ButtonEndpoint shareEndpoint(String str, String str2) {
        return new AndroidFullNextProto.ButtonEndpoint().setShare(new AndroidFullNextProto.ButtonEndpoint.ShareIntent().setType("text/plain").setChooserTitle(tr("Share")).addExtras(new AndroidFullNextProto.ButtonEndpoint.ShareIntent.Extra().setKey("android.intent.extra.TEXT").setValue("https://youtu.be/" + str)).addExtras(new AndroidFullNextProto.ButtonEndpoint.ShareIntent.Extra().setKey("android.intent.extra.SUBJECT").setValue(str2)));
    }

    private static byte[] channelHeaderButton(String str) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(10, formattedBytes(str));
        return rawField(BUTTON_RENDERER, protoWriter.toByteArray());
    }

    private static AndroidFullNextProto.SlimMetadataButton likeButton(String str, boolean z, long j, String str2, boolean z2) {
        long max = !z2 ? j : Math.max(0L, j - 1);
        return new AndroidFullNextProto.SlimMetadataButton().setToggleButton(new LikeProto.SlimToggleButton(str, z, new AndroidFullNextProto.ToggleButtonRenderer().setIsToggled(!z2 ? 0 : 1).setDefaultIcon(new AndroidFullNextProto.IconContainer().setIconType(!z ? ICON_DISLIKE : ICON_LIKE)).setToggledIcon(new AndroidFullNextProto.IconContainer().setIconType(!z ? ICON_DISLIKE_SELECTED : ICON_LIKE_SELECTED)).setDefaultText(nextRuns(max <= 0 ? str2 : shortNumber(max))).setToggledText(nextRuns(shortNumber(max + 1))).setDefaultServiceEndpoint(new LikeProto.Endpoint(!z ? 1 : 0, str)).setToggledServiceEndpoint(new LikeProto.Endpoint(2, str))));
    }

    private static AndroidFullNextProto.SlimMetadataButton downloadButton(InnertubeEndpoint.Video video) throws Exception {
        String linkFor = DownloadServer.linkFor(video.id, video.title);
        if (linkFor == null) {
            return null;
        }
        AndroidFullNextProto.SlimMetadataButton slimButton = slimButton(147, tr("Download"));
        for (Object button : slimButton.getButtonList()) {
            ((AndroidFullNextProto.SlimMetadataButton.SlimMetadataButtonRenderer) button).getButton().getButton()
                    .setNavigationEndpoint(new AndroidFullNextProto.ButtonEndpoint().setUrl(linkFor));
        }
        return slimButton;
    }

    private static AndroidFullNextProto.SlimMetadataButton slimButton(int i, String str) {
        return slimButton(i, str, null);
    }

    private static AndroidFullNextProto.SlimMetadataButton slimButton(int i, String str, AndroidFullNextProto.ButtonEndpoint buttonEndpoint) {
        AndroidFullNextProto.ButtonRenderer icon = new AndroidFullNextProto.ButtonRenderer().setText(nextRuns(str)).setIcon(new AndroidFullNextProto.IconContainer().setIconType(i));
        if (buttonEndpoint != null) {
            icon.setServiceEndpoint(buttonEndpoint).setNavigationEndpoint(buttonEndpoint);
        }
        return new AndroidFullNextProto.SlimMetadataButton().addButton(new AndroidFullNextProto.SlimMetadataButton.SlimMetadataButtonRenderer().setButton(new AndroidFullNextProto.SlimMetadataButton.SlimMetadataButtonRenderer.ButtonContainer().setButton(icon)));
    }

    private static AndroidFullNextProto.SlimVideoMetadataRenderer slimMetadata(InnertubeEndpoint.WatchPage watchPage, AndroidFullNextProto.AuthorRendererData.SubscribeButtonData.SubContents subContents, long j, int i, boolean z) throws Exception {
        AndroidFullNextProto.SlimMetadataButton downloadButton;
        InnertubeEndpoint.Video video = watchPage.video;
        long parseCount = parseCount(video.views);
        long parseCount2 = parseCount(video.likes);
        String relativeTime = relativeTime(video.published, j);
        if (relativeTime.isEmpty()) {
            relativeTime = watchPage.dateText;
        }
        String publishedOn = publishedOn(video.published, watchPage.dateText);
        if (publishedOn.startsWith("Published on ")) {
            publishedOn = publishedOn.substring("Published on ".length());
        }
        if (publishedOn.isEmpty()) {
            publishedOn = relativeTime;
        }
        String fullCount = fullCount(parseCount, "view", "views");
        if (!publishedOn.isEmpty()) {
            fullCount = fullCount + " · " + publishedOn;
        }
        String shortCount = shortCount(parseCount, "views");
        if (!relativeTime.isEmpty()) {
            shortCount = shortCount + " · " + relativeTime;
        }
        AndroidFullNextProto.SlimVideoMetadataRenderer videoId = new AndroidFullNextProto.SlimVideoMetadataRenderer().setTitle(nextRuns(video.title)).setCollapsedSubtitle(nextRuns(shortCount)).setExpandedSubtitle(nextRuns(fullCount)).setVideoId(video.id);
        if (!video.description.isEmpty()) {
            videoId.setDescription(linkedRuns(video.description));
        }
        long parseCount3 = parseCount(video.dislikes);
        videoId.addButtons(likeButton(video.id, true, parseCount2, tr("Like"), "LIKE".equals(watchPage.likeStatus)));
        videoId.addButtons(likeButton(video.id, false, parseCount3, tr("Dislike"), "DISLIKE".equals(watchPage.likeStatus)));
        videoId.addButtons(slimButton(ICON_SHARE, tr("Share"), shareEndpoint(video.id, video.title)));
        if (i >= 14 && (downloadButton = downloadButton(video)) != null) {
            videoId.addButtons(downloadButton);
        }
        videoId.addButtons(slimButton(470, tr("Save"), new AndroidFullNextProto.ButtonEndpoint().setAddToPlaylist(video.id)));
        AndroidFullNextProto.SlimOwner.SlimOwnerRenderer title = new AndroidFullNextProto.SlimOwner.SlimOwnerRenderer().setAvatar(nextThumbnails(avatarOrDefault(watchPage.ownerAvatar), 88, 88)).setTitle(nextRuns(video.channel));
        if (!video.channelId.isEmpty()) {
            title.setNavigation(nextChannelNavigation(video.channelId));
        }
        if (!ownChannel(video.channelId)) {
            title.setSubscribeButton(new AndroidFullNextProto.SlimOwner.SlimOwnerRenderer.SubscribeContainer().addButton(subContents));
        }
        String subscriberText = subscriberText(watchPage.subscribers);
        if (!subscriberText.isEmpty()) {
            title.setSubscribeCount(nextRuns(subscriberText));
        }
        videoId.setOwner(new AndroidFullNextProto.SlimOwner().addOwner(title));
        return videoId;
    }

    private static AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer nextSection() {
        return new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer();
    }

    private static AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer.ItemSectionRendererContents nextSectionContents() {
        return new AndroidFullNextProto.Root.Contents.SingleColumnWatchNextResults.SingleColumnWatchNextResultsContents.Results.ResultsContents.ItemSectionRenderer.ItemSectionRendererContents();
    }

    static final class PlayerInfo {
        int lengthSeconds;
        long viewCount;
        String videoId = "";
        String title = "";
        String channelId = "";
        String author = "";
        String description = "";
        String error = "";
        final List formats = new ArrayList();
        final List captions = new ArrayList();

        PlayerInfo() {
        }
    }

    static final class CaptionTrack {
        final String languageCode;
        final String name;
        final boolean translatable;
        final String url;
        final String vssId;

        CaptionTrack(String str, String str2, String str3, String str4, boolean z) {
            this.url = str;
            this.name = str2;
            this.languageCode = str3;
            this.vssId = str4;
            this.translatable = z;
        }
    }

    public static final class StreamFormat {
        boolean adaptive;
        int bitrate;
        long contentLength;
        final int height;
        int[] indexRange;
        int[] initRange;
        final int itag;
        final String label;
        final String mimeType;
        final String quality;
        final String url;
        final int width;

        StreamFormat(int i, String str, int i2, int i3, String str2, String str3, String str4) {
            this.itag = i;
            this.url = str;
            this.width = i2;
            this.height = i3;
            this.quality = str2;
            this.label = str3;
            this.mimeType = str4;
        }
    }

    static StreamFormat progressive360p(String str) {
        return new StreamFormat(18, str, 640, 360, "medium", "360p", "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"");
    }

    static StreamFormat audioOnly(String str) {
        return new StreamFormat(140, str, 0, 0, "tiny", "", "audio/mp4; codecs=\"mp4a.40.2\"");
    }

    static StreamFormat adaptiveAudio(int i, String str, String str2, int i2, long j, int[] iArr, int[] iArr2) {
        StreamFormat streamFormat = new StreamFormat(i != 139 ? 140 : 139, str, 0, 0, "tiny", "", !str2.isEmpty() ? str2 : "audio/mp4; codecs=\"mp4a.40.2\"");
        streamFormat.adaptive = true;
        streamFormat.bitrate = i2;
        streamFormat.contentLength = j;
        streamFormat.initRange = iArr;
        streamFormat.indexRange = iArr2;
        return streamFormat;
    }

    static StreamFormat muxed720p(String str) {
        return muxedQuality(720, str);
    }

    static StreamFormat muxedQuality(int i, String str) {
        int i2;
        String str2;
        if (i >= 1080) {
            i2 = 37;
            str2 = "hd1080";
        } else if (i >= 720) {
            i2 = 22;
            str2 = "hd720";
        } else if (i >= 480) {
            i2 = 59;
            str2 = "large";
        } else if (i >= 360) {
            i2 = 18;
            str2 = "medium";
        } else if (i >= 240) {
            i2 = 36;
            str2 = "small";
        } else {
            i2 = ICON_MIX;
            str2 = "tiny";
        }
        return new StreamFormat(i2, str, (i * ICON_LIKES_PLAYLIST) / REEL_STYLE_SHORTS_VIDEO, i, str2, i + "p", "video/mp4; codecs=\"avc1." + (i <= 720 ? "64001F" : "640028") + ", mp4a.40.2\"");
    }

    static byte[] player(PlayerInfo playerInfo) {
        AndroidPlayerProto.Root root = new AndroidPlayerProto.Root();
        AndroidPlayerProto.Root.PlayabilityStatus playabilityStatus = new AndroidPlayerProto.Root.PlayabilityStatus();
        if (playerInfo.error.isEmpty() && !playerInfo.formats.isEmpty()) {
            playabilityStatus.setStatus(0).setPlayableInEmbed(1).setContentParams("CAESAggB");
            if (AppVersion.current().hasNativeDownload()) {
                playabilityStatus.setOfflineability(new AndroidPlayerProto.Root.PlayabilityStatus.OfflineabilityRenderer().setButton(new AndroidPlayerProto.Root.PlayabilityStatus.OfflineabilityRenderer.ButtonRenderer().setText(new AndroidPlayerProto.TextRuns().addRun(new AndroidPlayerProto.TextRuns.TextRun().setText(tr("Download")))).setIcon(new AndroidPlayerProto.Root.PlayabilityStatus.OfflineabilityRenderer.ButtonRenderer.IconContainer().setIconType(147))));
            }
        } else {
            playabilityStatus.setStatus(2).setError(!playerInfo.error.isEmpty() ? playerInfo.error : "This video is not available on this device");
        }
        root.addPlayability(playabilityStatus);
        if (!playerInfo.formats.isEmpty()) {
            AndroidPlayerProto.Root.PlayerFormats expiresInSeconds = new AndroidPlayerProto.Root.PlayerFormats().setExpiresInSeconds(21540);
            for (StreamFormat streamFormat : (Iterable<StreamFormat>) (Iterable) playerInfo.formats) {
                AndroidPlayerProto.Root.PlayerFormats.Format sortKey = new AndroidPlayerProto.Root.PlayerFormats.Format().setFormatId(streamFormat.itag).setUrl(streamFormat.url).setMimeType(streamFormat.mimeType).setVideoWidth(streamFormat.width).setVideoHeight(streamFormat.height).setVideoQuality(streamFormat.quality).setQualityLabel(streamFormat.label).setSortKey(streamFormat.height);
                if (!streamFormat.adaptive) {
                    expiresInSeconds.addNondashFormat(sortKey);
                } else {
                    sortKey.setTotalBitrate(streamFormat.bitrate).setContentLength(streamFormat.contentLength);
                    if (streamFormat.initRange != null) {
                        sortKey.addInitRange(new AndroidPlayerProto.NumberRange().setStart(streamFormat.initRange[0]).setEnd(streamFormat.initRange[1]));
                    }
                    if (streamFormat.indexRange != null) {
                        sortKey.addIndexRange(new AndroidPlayerProto.NumberRange().setStart(streamFormat.indexRange[0]).setEnd(streamFormat.indexRange[1]));
                    }
                    expiresInSeconds.addDashFormat(sortKey);
                }
            }
            root.addFormats(expiresInSeconds);
        }
        if (!playerInfo.captions.isEmpty()) {
            AndroidPlayerProto.Root.CaptionTracks.Contents contents = new AndroidPlayerProto.Root.CaptionTracks.Contents();
            for (CaptionTrack captionTrack : (Iterable<CaptionTrack>) (Iterable) playerInfo.captions) {
                contents.addTrack(new AndroidPlayerProto.Root.CaptionTracks.Contents.CaptionTrack().setUrl(captionTrack.url).addName(new AndroidPlayerProto.TextRuns().addRun(new AndroidPlayerProto.TextRuns.TextRun().setText(captionTrack.name))).setVssId(captionTrack.vssId).setLanguageCode(captionTrack.languageCode).setIsTranslatable(!captionTrack.translatable ? 0 : 1));
            }
            AndroidPlayerProto.Root.CaptionTracks.Contents.AudioTracks audioTracks = new AndroidPlayerProto.Root.CaptionTracks.Contents.AudioTracks();
            for (int i = 0; i < playerInfo.captions.size(); i++) {
                audioTracks.addCaptionTrackIndices(i);
            }
            contents.addAudioTrack(audioTracks.setDefaultCaptionTrackIndex(0)).setDefaultAudioTrackIndex(0);
            root.addCaptions(new AndroidPlayerProto.Root.CaptionTracks().addContent(contents));
        }
        root.addVideoMetadata(new AndroidPlayerProto.Root.Metadata().setId(playerInfo.videoId).setTitle(playerInfo.title).setVideoLength(playerInfo.lengthSeconds).setChannelId(playerInfo.channelId).setDescription(playerInfo.description).setViewCount(Long.toString(playerInfo.viewCount)).setAuthorName(playerInfo.author).setIsOwnerViewing(0).setIsCrawlable(0).setAllowRatings(1).setIsPrivate(0).setIsUnpluggedCorpus(0).setIsLiveContent(0));
        root.setPbVarious69("CAA%3D");
        return root.toByteArray();
    }

    private static AndroidGuideProto.BrowseNavigation guideNavigation(String str) {
        return new AndroidGuideProto.BrowseNavigation().addData(new AndroidGuideProto.BrowseNavigation.BrowseData().setBrowseId(str));
    }

    private static AndroidGuideProto.TextRuns guideRuns(String str) {
        return new AndroidGuideProto.TextRuns().addRun(new AndroidGuideProto.TextRuns.TextRun().setText(str));
    }

    private static AndroidGuideProto.PivotBarItem shortsPivotItem() {
        String str = shortsVideoId;
        if (str.isEmpty()) {
            return pivotItem("FEshorts", "Shorts", shortsIcon());
        }
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeString(1, str);
        protoWriter.writeInt32(PIVOT_BAR_VERSION, 2);
        protoWriter.writeString(PANEL_DRAGGABLE_FIELD, "reel:" + str);
        AndroidGuideProto.PivotBarItem.PivotBarItemRenderer addIcon = new AndroidGuideProto.PivotBarItem.PivotBarItemRenderer().setPivotIdentifier("FEshorts").addIcon(new AndroidGuideProto.PivotBarItem.PivotBarItemRenderer.IconContainer().setIconType(shortsIcon()));
        addIcon.addTitle(guideRuns("Shorts"));
        addIcon.addRawField(2, rawField(139608561, protoWriter.toByteArray()));
        return new AndroidGuideProto.PivotBarItem().addItem(addIcon);
    }

    private static int shortsIcon() {
        return AppVersion.current().atLeast(ICON_LIKES_PLAYLIST, 1) ? !Modern.thinIcons(AppVersion.current(), Config.peek()) ? ICON_TAB_SHORTS : ICON_PIVOT_SHORTS : ICON_PIVOT_EXPLORE;
    }

    private static AndroidGuideProto.PivotBarItem pivotItem(String str, String str2, int i) {
        AndroidGuideProto.PivotBarItem.PivotBarItemRenderer addIcon = new AndroidGuideProto.PivotBarItem.PivotBarItemRenderer().setPivotIdentifier(str).addNavigation(guideNavigation(str)).addIcon(new AndroidGuideProto.PivotBarItem.PivotBarItemRenderer.IconContainer().setIconType(i));
        if (str2 != null) {
            if (str2.isEmpty()) {
                addIcon.addTitle(new AndroidGuideProto.TextRuns().addRun(new AndroidGuideProto.TextRuns.TextRun().setText("")));
            } else {
                addIcon.addTitle(guideRuns(str2));
            }
        }
        return new AndroidGuideProto.PivotBarItem().addItem(addIcon);
    }

    public static boolean hasCreationSheet() {
        return AppVersion.current().atLeast(15, 33);
    }

    private static byte[] message(int i, byte[] bArr) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(i, bArr);
        return protoWriter.toByteArray();
    }

    private static byte[] creationButton(String str, int i, int i2, byte[] bArr) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeInt32(1, i);
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeMessage(5, browseRuns(tr(str)));
        protoWriter2.writeBytes(AUTOPLAY_SECONDS, protoWriter.toByteArray());
        protoWriter2.writeBytes(REEL_STYLE_SHORTS_VIDEO, message(i2, bArr));
        return message(BUTTON_RENDERER, protoWriter2.toByteArray());
    }

    private static byte[] creationLink(String str, int i, String str2) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeString(1, str2);
        return creationButton(str, i, URL_ENDPOINT, protoWriter.toByteArray());
    }

    public static byte[] creationSheetEndpoint() {
        String ownChannel = YouTubeAuth.ownChannel();
        ProtoWriter protoWriter = new ProtoWriter();
        if (AppVersion.current().atLeast(ICON_LIKES_PLAYLIST, 1)) {
            protoWriter.writeBytes(1, creationButton("Create a Short", ICON_PIVOT_SHORTS, 307460408, new byte[0]));
            protoWriter.writeBytes(1, creationButton("Upload a video", 492, 63555155, new byte[0]));
            protoWriter.writeBytes(1, creationLink("Go live", 493, "https://www.youtube.com/live_dashboard"));
            protoWriter.writeMessage(2, browseRuns(tr("Create")));
            return message(144891985, message(1, message(144798207, protoWriter.toByteArray())));
        }
        protoWriter.writeBytes(1, creationButton("Video", 670, 98957793, new byte[0]));
        protoWriter.writeBytes(1, creationLink("Live", 102, "https://www.youtube.com/live_dashboard"));
        protoWriter.writeBytes(1, creationLink("Story", 715, "https://www.youtube.com/"));
        protoWriter.writeBytes(1, creationLink("Post", 174, !ownChannel.isEmpty() ? "https://www.youtube.com/channel/" + ownChannel + "/community" : "https://www.youtube.com/"));
        protoWriter.writeMessage(2, browseRuns(tr("Create")));
        return message(144891985, message(1, message(144798207, protoWriter.toByteArray())));
    }

    private static AndroidGuideProto.PivotBarItem createPivotItem(Config config) {
        String string = config != null ? config.getString("create_label", "none") : "none";
        String string2 = config != null ? config.getString("create_dest", "uploads_creation") : "uploads_creation";
        int i = ICON_PIVOT_ADD;
        if (config != null) {
            try {
                i = Integer.parseInt(config.getString("create_icon", "734"));
            } catch (NumberFormatException e) {
            }
        }
        String str = !"upload".equals(string2) ? "FEuploads" : "FEupload";
        String str2 = !"uploads_creation".equals(string2) ? str : "pivot-creation";
        boolean z = "upload".equals(string2) || "uploads_flag".equals(string2) || "uploads_creation".equals(string2);
        AndroidGuideProto.BrowseNavigation guideNavigation = guideNavigation(str);
        if (z) {
            guideNavigation.setUpload(true);
        }
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeString(1, tr("Create"));
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeString(1, tr("Create"));
        protoWriter2.writeBytes(2, protoWriter.toByteArray());
        ProtoWriter protoWriter3 = new ProtoWriter();
        protoWriter3.writeString(1, str2);
        if (hasCreationSheet()) {
            protoWriter3.writeBytes(3, creationSheetEndpoint());
        } else {
            protoWriter3.writeMessage(3, guideNavigation);
        }
        protoWriter3.writeBytes(4, protoWriter2.toByteArray());
        ProtoWriter protoWriter4 = new ProtoWriter();
        protoWriter4.writeInt32(1, i);
        protoWriter3.writeBytes(5, protoWriter4.toByteArray());
        protoWriter3.writeBytes(AUTOPLAY_SECONDS, protoWriter2.toByteArray());
        byte[] byteArray = protoWriter3.toByteArray();
        AndroidGuideProto.PivotBarItem.PivotBarItemRenderer addIcon = new AndroidGuideProto.PivotBarItem.PivotBarItemRenderer().setPivotIdentifier(str2).addIcon(new AndroidGuideProto.PivotBarItem.PivotBarItemRenderer.IconContainer().setIconType(i));
        if (hasCreationSheet()) {
            addIcon.addRawField(2, creationSheetEndpoint());
        } else {
            addIcon.addNavigation(guideNavigation);
        }
        addIcon.addRawField(4, protoWriter2.toByteArray());
        addIcon.addRawField(AUTOPLAY_SECONDS, protoWriter2.toByteArray());
        if ("none".equals(string)) {
            addIcon.addTitle(new AndroidGuideProto.TextRuns());
        } else if ("space".equals(string)) {
            addIcon.addTitle(guideRuns(" "));
        } else if ("create".equals(string)) {
            addIcon.addTitle(guideRuns(tr("Create")));
        } else {
            addIcon.addTitle(new AndroidGuideProto.TextRuns().addRun(new AndroidGuideProto.TextRuns.TextRun().setText("")));
        }
        AndroidGuideProto.PivotBarItem pivotBarItem = new AndroidGuideProto.PivotBarItem();
        pivotBarItem.addRawField(318370163, byteArray);
        pivotBarItem.addItem(addIcon);
        return pivotBarItem;
    }

    private static AndroidGuideProto.PivotBarItem pivotButton(int i) {
        return createPivotItem(null);
    }

    private static AndroidGuideProto.Root.Items.PivotBarRenderer classicPivotBar(Config config) {
        AndroidGuideProto.PivotBarItem pivotItem;
        boolean atLeast = AppVersion.current().atLeast(15, 33);
        AndroidGuideProto.Root.Items.PivotBarRenderer addItems = new AndroidGuideProto.Root.Items.PivotBarRenderer().addItems(pivotItem("FEwhat_to_watch", "Home", ICON_PIVOT_HOME));
        if (atLeast && Modern.shortsTab(config)) {
            pivotItem = shortsPivotItem();
        } else {
            pivotItem = pivotItem(!atLeast ? "FEtrending" : "FEexplore", !atLeast ? "Trending" : "Explore", !atLeast ? ICON_TAB_TRENDING : ICON_PIVOT_EXPLORE);
        }
        AndroidGuideProto.Root.Items.PivotBarRenderer addItems2 = addItems.addItems(pivotItem);
        if (createInClassicPivot(config)) {
            addItems2.addItems(createPivotItem(config));
        }
        return addItems2.addItems(pivotItem("FEsubscriptions", "Subscriptions", ICON_PIVOT_SUBSCRIPTIONS)).addItems(pivotItem("FElibrary", "Library", !atLeast ? 410 : ICON_PIVOT_LIBRARY_1533));
    }

    public static boolean createInClassicPivot(Config config) {
        return config != null && config.getBool("pivot_create", false) && AppVersion.current().atLeast(15, 33) && !AppVersion.current().atLeast(ICON_LIKES_PLAYLIST, 1) && YouTubeAuth.signedIn();
    }

    private static AndroidGuideProto.Root.Items.PivotBarRenderer pivotBar(Config config) {
        AndroidGuideProto.PivotBarItem pivotItem;
        if (AppVersion.current().hasClassicPivotBar()) {
            return classicPivotBar(config);
        }
        boolean hasExplore = AppVersion.current().hasExplore();
        boolean hasShortsPivot = AppVersion.current().hasShortsPivot();
        boolean hasAddPivot = AppVersion.current().hasAddPivot();
        if (!Modern.shortsTab(config)) {
            if (AppVersion.current().hasShortsPivot()) {
                hasShortsPivot = false;
                hasExplore = true;
            } else {
                hasShortsPivot = hasExplore;
                hasExplore = hasShortsPivot;
            }
        }
        boolean z = AppVersion.current().hasModernLayoutFamily() || (config != null && config.getBool("new_layout", false));
        boolean z2 = AppVersion.current().hasNewPivotIcons() || (AppVersion.current().atLeast(15, 33) && z);
        boolean z3 = config != null && config.getBool("header_create", false);
        AndroidGuideProto.Root.Items.PivotBarRenderer addItems = new AndroidGuideProto.Root.Items.PivotBarRenderer().addItems(pivotItem("FEwhat_to_watch", "Home", ICON_PIVOT_HOME));
        if (z && AppVersion.current().atLeast(15, 33)) {
            if (hasShortsPivot) {
                addItems.addItems(shortsPivotItem());
            } else if (hasExplore) {
                addItems.addItems(pivotItem("FEexplore", "Explore", ICON_PIVOT_EXPLORE));
            }
            if (!z3 && YouTubeAuth.signedIn()) {
                addItems.addItems(createPivotItem(config));
            }
            addItems.addItems(pivotItem("FEsubscriptions", "Subscriptions", ICON_PIVOT_SUBSCRIPTIONS));
            addItems.addItems(pivotItem("FElibrary", "Library", !z2 ? 410 : 410));
        } else if (hasShortsPivot) {
            addItems.addItems(shortsPivotItem());
            if (hasAddPivot && !z3) {
                if (YouTubeAuth.signedIn()) {
                    addItems.addItems(createPivotItem(config));
                }
            } else if (!hasAddPivot) {
                addItems.addItems(pivotItem("FEexplore", "Explore", ICON_PIVOT_EXPLORE));
            }
            addItems.addItems(pivotItem("FEsubscriptions", "Subscriptions", ICON_PIVOT_SUBSCRIPTIONS));
            addItems.addItems(pivotItem("FElibrary", "Library", !z2 ? 410 : 410));
        } else {
            if (hasExplore) {
                pivotItem = pivotItem("FEexplore", "Explore", ICON_PIVOT_EXPLORE);
            } else {
                pivotItem = pivotItem("FEtrending", "Trending", ICON_PIVOT_TRENDING);
            }
            addItems.addItems(pivotItem);
            addItems.addItems(pivotItem("FEsubscriptions", "Subscriptions", ICON_PIVOT_SUBSCRIPTIONS));
            addItems.addItems(pivotItem("FElibrary", "Library", !z2 ? 410 : 410));
        }
        return addItems;
    }

    public static byte[] guide(int i, Config config) {
        String[][] strArr;
        if (i == 1) {
            return TvResponses.guide();
        }
        AndroidGuideProto.Root root = new AndroidGuideProto.Root();
        if (i == 1) {
            AndroidGuideProto.Root.Items.GuideSectionRenderer guideSectionRenderer = new AndroidGuideProto.Root.Items.GuideSectionRenderer();
            guideSectionRenderer.addContent(guideEntry("Home", "FEwhat_to_watch", 5));
            guideSectionRenderer.addContent(guideEntry("Subscriptions", "FEsubscriptions", 0));
            guideSectionRenderer.addContent(new AndroidGuideProto.Root.Items.GuideSectionRenderer.Contents().addEntry(new AndroidGuideProto.GuideEntry().setTitle("Uploads").addNavigation(new AndroidGuideProto.BrowseNavigation().setUpload(true))));
            guideSectionRenderer.addContent(guideEntry("History", "FEhistory", 2));
            guideSectionRenderer.addContent(guideEntry("Watch Later", "VLWL", 3));
            guideSectionRenderer.addContent(guideEntry("Settings", "FEsettings", 0));
            root.addItem(new AndroidGuideProto.Root.Items().addGuideSection(guideSectionRenderer));
            AndroidGuideProto.Root.Items.GuideSectionRenderer header = new AndroidGuideProto.Root.Items.GuideSectionRenderer().setHeader("SUBSCRIPTIONS");
            header.addContent(guideEntry("Popular on YouTube", "FEtrending", 0));
            header.addContent(guideEntry("Music", "FEmusic", 0));
            root.addItem(new AndroidGuideProto.Root.Items().addGuideSection(header));
            return root.toByteArray();
        }
        root.addItem(new AndroidGuideProto.Root.Items().addGuideSection(new AndroidGuideProto.Root.Items.GuideSectionRenderer().addContent(new AndroidGuideProto.Root.Items.GuideSectionRenderer.Contents().addEntry(new AndroidGuideProto.GuideEntry().setTitle("What to Watch").addIcon(new AndroidGuideProto.GuideEntry.IconContainer().setIconType(5)).addNavigation(guideNavigation("FEwhat_to_watch"))))));
        AndroidGuideProto.Root.Items.GuideSectionRenderer header2 = new AndroidGuideProto.Root.Items.GuideSectionRenderer().setHeader("Best of YouTube");
        if (AppVersion.current().hasExplore()) {
            strArr = new String[][]{new String[]{"Explore", "FEexplore"}, new String[]{"Music", "FEmusic"}};
        } else {
            strArr = new String[][]{new String[]{"Popular on YouTube", "FEtrending"}, new String[]{"Music", "FEmusic"}};
        }
        for (String[] strArr4 : strArr) {
            header2.addContent(new AndroidGuideProto.Root.Items.GuideSectionRenderer.Contents().addEntry(new AndroidGuideProto.GuideEntry().setTitle(strArr4[0]).addNavigation(guideNavigation(strArr4[1]))));
        }
        root.addItem(new AndroidGuideProto.Root.Items().addGuideSection(header2));
        if (i >= PIVOT_BAR_VERSION) {
            root.addItem(new AndroidGuideProto.Root.Items().addPivotBar(pivotBar(config)));
        }
        return root.toByteArray();
    }

    private static AndroidGuideProto.Root.Items.GuideSectionRenderer.Contents guideEntry(String str, String str2, int i) {
        AndroidGuideProto.GuideEntry addNavigation = new AndroidGuideProto.GuideEntry().setTitle(str).addNavigation(guideNavigation(str2));
        if (i != 0) {
            addNavigation.addIcon(new AndroidGuideProto.GuideEntry.IconContainer().setIconType(i));
        }
        return new AndroidGuideProto.Root.Items.GuideSectionRenderer.Contents().addEntry(addNavigation);
    }

    public static byte[] resolveVideo(String str) {
        return new AndroidResolveProto.Root().addContent(new AndroidResolveProto.Root.Contents().addVideo(new AndroidResolveProto.VideoNavigation().setId(str))).toByteArray();
    }

    public static byte[] resolveBrowse(String str) {
        return new AndroidResolveProto.Root().addContent(new AndroidResolveProto.Root.Contents().addBrowse(new AndroidResolveProto.BrowseNavigation().setBrowseId(str))).toByteArray();
    }

    public static byte[] resolveSearch(String str) {
        return new AndroidResolveProto.Root().addContent(new AndroidResolveProto.Root.Contents().addSearch(new AndroidResolveProto.SearchNavigation().setQuery(str))).toByteArray();
    }
}
