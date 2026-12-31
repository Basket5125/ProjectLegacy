/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import net.ple.tweaks.ytmodern.ChannelEndpoint;
import net.ple.tweaks.ytmodern.InnertubeEndpoint;
import net.ple.tweaks.ytmodern.NanoHTTPD;
import net.ple.tweaks.ytmodern.PlaylistEndpoint;
import net.ple.tweaks.ytmodern.YoutubeiResponses;
import net.ple.tweaks.ytmodern.proto.AndroidNextRequestProto;
import net.ple.tweaks.ytmodern.proto.AndroidSearchRequestProto;
import net.ple.tweaks.ytmodern.proto.BareAndroidRequestProto;
import net.ple.tweaks.ytmodern.proto.ChannelBarProto;
import net.ple.tweaks.ytmodern.proto.ProtoMessage;
import net.ple.tweaks.ytmodern.proto.ProtoReader;
import net.ple.tweaks.ytmodern.proto.ProtoWriter;
import org.json.JSONArray;
import org.json.JSONObject;

public class YoutubeiEndpoint implements Endpoint {
    private static final int ACCOUNT_ITEM = 62381864;
    private static final int ACCOUNT_ITEM_RENDERER = 63434476;
    private static final int ACCOUNT_NAME_TOKEN = 77208462;
    private static final int ACCOUNT_SECTION_LIST_RENDERER = 77108254;
    private static final int ACCOUNT_STATE_TOKEN = 86274336;
    static final int ACTIVE_ACCOUNT_HEADER = 77195710;
    private static final String ANSWER_CACHE = "youtubei_v2";
    private static final long AVATAR_BUDGET_MS = 2500;
    static final int BROWSE_ENDPOINT = 48687626;
    private static final int CAMERA_ENDPOINT = 98957793;
    private static final String CATEGORY_PARAMS = "vtpcat:";
    private static final int CHANNELS_USED = 2;
    private static final int CHANNEL_SHORTS = 60;
    private static final int CHANNEL_UPLOADS = 30;
    private static final String COLD_HASH = "b25iYm1pbmRlY2hhbm5lbA==";
    private static final String COMMENTS_TOKEN = "c";
    private static final int COMMENT_PAGE = 20;
    private static final int COMMUNITY_POSTS = 10;
    private static final String COMMUNITY_TOKEN = "p";
    private static final int COMPACT_LINK = 79129962;
    private static final int DATASYNC_ID_TOKEN = 77196997;
    private static final int DATA_SYNC_ID_TOKEN = 153880528;
    private static final String DEFAULT_AVATAR = "https://yt3.ggpht.com/a/default-user=s88-c-k-c0x00ffffff-no-rj";
    private static final String EMPTY_TOKEN = "ce";
    private static final int FEED_SIZE = 30;
    private static final String FILLED_HASH = "filled-bar-icons-1";
    private static final String FILLED_ICONS = "0unK9gMD8CQA";
    private static final String HOT_HASH = "shorts-tap-pause-1";
    private static final int ICON15_OPEN_IN_NEW = 240;
    private static final int ICON15_PREMIUM = 595;
    private static final int ICON15_PREMIUM_FILLED = 117;
    private static final int ICON15_STUDIO = 34;
    private static final int ICON15_TIME_WATCHED = 149;
    private static final int ICON15_YOUR_DATA = 631;
    static final int ICON_ACCOUNT_BOX = 258;
    private static final int ICON_ACCOUNT_CIRCLE = 239;
    private static final int ICON_BAR_CHART = 728;
    static final int ICON_EXIT = 381;
    private static final int ICON_NOTIFICATIONS = 264;
    private static final int ICON_NOTIFICATIONS_OUTLINE_16 = 269;
    private static final int ICON_PIVOT_ADD = 734;
    private static final int ICON_SEARCH = 60;
    static final int ICON_SETTINGS = 44;
    static final int ICON_SWITCH_ACCOUNT = 182;
    private static final int ICON_VIDEO_CAMERA = 141;
    private static final int MAX_BODY = 2097152;
    private static final int MAX_OFFSET = 1000;
    private static final int MENU_FOOTER = 242554289;
    private static final int MENU_SECTION = 122175950;
    private static final int MENU_TITLE = 123890900;
    private static final int MOBILE_TOPBAR_RENDERER = 123267149;
    private static final int MULTI_PAGE_MENU = 120770929;
    private static final int MUX_MAX_SECONDS = 1320;
    private static final String NEWEST_COMMENTS_TOKEN = "cn";
    private static final String OLDEST_TOKEN = "uo";
    private static final int PAGE_SIZE = 20;
    private static final int PER_SEARCH = 5;
    private static final String PLAYLISTS_TOKEN = "l";
    private static final long POPULAR_MAX_AGE_MS = 3600000;
    private static final String POPULAR_TOKEN = "up";
    private static final long PROFILE_MAX_AGE_MS = 900000;
    private static final String PROTOBUF = "application/x-protobuf";
    private static final String PROXY_BASE = "http://gdata.youtube.com/proxy/";
    private static final int QUEUE_SIZE = 100;
    private static final String RELATED_TOKEN = "r";
    private static final String REPLIES_PAGE_TOKEN = "crp";
    private static final String REPLIES_TOKEN = "cr";
    private static final int SEARCHES_USED = 4;
    private static final int SEARCH_ENDPOINT = 48687709;
    private static final String SEARCH_TOKEN = "s";
    private static final String SECTION_COMMENTS_TOKEN = "ci";
    private static final int SELECT_ACTIVE_IDENTITY_ENDPOINT = 77196420;
    static final int SETTINGS_ENDPOINT = 50078082;
    static final int SIGN_IN_ENDPOINT = 49706687;
    static final int SIGN_IN_VERSION = 11;
    static final int SIGN_OUT_ENDPOINT = 54240896;
    private static final String TAG = "Youtubei";
    private static final String THIN_ICONS = "0unK9gMD8CQB";
    private static final String TOKEN_PREFIX = "vtp1|";
    private static final int TOPBAR_AVATAR = 120823052;
    private static final int TOPBAR_BUTTON = 65153809;
    private static final String TOP_COMMENTS_SORT_TOKEN = "cs";
    private static final String UPLOADS_TOKEN = "u";
    private static final int UPLOAD_ENDPOINT = 63555155;
    private static final int WATCHED_USED = 2;
    private final String mode;
    private static final Map NO_AVATARS = Collections.unmodifiableMap(new HashMap());
    private static final Map AVATARS = new LinkedHashMap(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry entry) {
            return size() > 32;
        }
    };
    private static final Map POPULAR = new HashMap();
    private static final ExecutorService LOADERS = MemoryBudget.pool("youtubei-loader", 6, 5, 32);
    private static final ExecutorService PREFETCHERS = MemoryBudget.prefetchPool("youtubei-ahead");
    private static final String[] TRENDING_CATEGORIES = {"Music", "Gaming", "News", "Movies"};
    private static final String[] EXPLORE_CATEGORIES = {"Trending", "Music", "Gaming", "News", "Movies", "Fashion & beauty", "Learning", "Live"};
    private static volatile String lastClientVersion = "";
    private static final int MEMORY_ENTRIES = MemoryBudget.entries(64);
    private static final Map MEMORY = new LinkedHashMap(32, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry entry) {
            return size() > YoutubeiEndpoint.MEMORY_ENTRIES;
        }
    };
    private static final Map COMMENTS_RELOAD_PENDING = new LinkedHashMap(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry entry) {
            return size() > YoutubeiEndpoint.QUEUE_SIZE;
        }
    };
    private static final ExecutorService WRITERS = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "youtubei-cache");
            thread.setDaemon(true);
            thread.setPriority(1);
            return thread;
        }
    });

    public YoutubeiEndpoint(String str) {
        this.mode = str;
    }

    @Override
    public NanoHTTPD.Response handle(NanoHTTPD.IHTTPSession iHTTPSession, String[] strArr, Config config, Context context) throws Exception {
        byte[] readBody = readBody(iHTTPSession);
        String str = (String) iHTTPSession.getHeaders().get("authorization");
        AppVersion appVersion = appVersion(readBody, iHTTPSession);
        AppVersion.set(appVersion);
        if (appVersion.atLeast(17, 40)) {
            Log.i(TAG, "App " + appVersion + " is newer than supported version 17.39; protobuf compatibility is unverified");
        }
        YouTubeAuth.setAnonymous(str == null && appVersion.major >= SIGN_IN_VERSION);
        try {
            NanoHTTPD.Response handle = handle(iHTTPSession, readBody, str, config, context);
            YouTubeAuth.setAnonymous(false);
            AppVersion.clear();
            return handle;
        } catch (Throwable th) {
            YouTubeAuth.setAnonymous(false);
            AppVersion.clear();
            throw th;
        }
    }

    private NanoHTTPD.Response handle(NanoHTTPD.IHTTPSession iHTTPSession, byte[] bArr, String str, Config config, Context context) throws Exception {
        String str2;
        YoutubeiResponses.setLanguage(InnertubeEndpoint.hl(config));
        StringBuilder append = new StringBuilder().append("req ").append(this.mode).append(" ").append(iHTTPSession.getUri());
        if (str != null) {
            str2 = !str.toLowerCase(Locale.US).startsWith("bearer") ? " (" + str.split(" ")[0] + ")" : " (Bearer len " + str.length() + ")";
        } else {
            str2 = " (no auth)";
        }
        Log.i(TAG, append.append(str2).toString());
        if ("config".equals(this.mode)) {
            return config(iHTTPSession);
        }
        if ("device_204".equals(this.mode)) {
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NO_CONTENT, "text/plain", "");
        }
        if ("deviceregistration".equals(this.mode)) {
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "application/json", new JSONObject().put("id", RegisterDeviceEndpoint.getPersistentDeviceId(context)).put("key", "AP+lc79/lqV58X9FLDdn7SiOzH8hDb1ItXMmm25Cb4YDLWZkI+gXBiwwOvcssAY").toString());
        }
        if ("c2dm".equals(this.mode)) {
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "text/plain", "id=" + randomId(40));
        }
        if ("accounts_list".equals(this.mode)) {
            return accountsList(iHTTPSession, bArr, config);
        }
        if ("guide".equals(this.mode)) {
            int guideVersion = guideVersion(bArr, iHTTPSession);
            if (AppVersion.current().atLeast(15, 33) && Modern.shortsTab(config)) {
                try {
                    String next = ShortsFeed.next(config);
                    if (next.length() > 0) {
                        YoutubeiResponses.shortsVideoId = next;
                    }
                } catch (Exception e) {
                    Log.i(TAG, "No Short for the Shorts tab: " + e);
                }
            }
            byte[] guide = YoutubeiResponses.guide(guideVersion, config);
            byte[] bArr2 = null;
            if (str != null && guideVersion >= 12 && YouTubeAuth.signedIn()) {
                bArr2 = topbar(config);
            } else if (AppVersion.current().hasGuestAvatar()) {
                bArr2 = guestTopbar(config);
            }
            if (bArr2 != null) {
                ProtoWriter protoWriter = new ProtoWriter();
                protoWriter.writeBytes(4, bytesField(MOBILE_TOPBAR_RENDERER, bArr2));
                byte[] byteArray = protoWriter.toByteArray();
                byte[] bArr3 = new byte[guide.length + byteArray.length];
                System.arraycopy(guide, 0, bArr3, 0, guide.length);
                System.arraycopy(byteArray, 0, bArr3, guide.length, byteArray.length);
                guide = bArr3;
            }
            return withTapToPause(protobuf(guide));
        }
        if ("unknown".equals(this.mode) && iHTTPSession.getUri().endsWith("/reel/reel_item_watch")) {
            return withTapToPause(reelItemWatch(bArr, iHTTPSession, config, context));
        }
        if ("unknown".equals(this.mode) && iHTTPSession.getUri().endsWith("/reel/reel_watch_sequence")) {
            return reelWatchSequence(bArr, config, context);
        }
        if ("unknown".equals(this.mode)) {
            String substring = iHTTPSession.getUri().substring(iHTTPSession.getUri().indexOf("/v1/") + 4);
            byte[] answer = AccountActions.answer(substring, bArr, config, context);
            if (answer != null) {
                return protobuf(answer);
            }
            if (substring.startsWith("upload/")) {
                StringBuilder sb = new StringBuilder();
                for (byte b : bArr) {
                    sb.append(String.format("%02x", Integer.valueOf(b & 255)));
                }
                for (int i = 0; i < sb.length(); i += 3000) {
                    Log.i("Upload", substring + " " + (i / 3000) + " " + sb.substring(i, Math.min(sb.length(), i + 3000)));
                }
            }
            if (substring.equals("upload/create")) {
                return protobuf(createDraftAnswer());
            }
            Log.i(TAG, "No answer for " + iHTTPSession.getUri() + " (" + bArr.length + " bytes)");
            return protobuf(new byte[0]);
        }
        if ("search".equals(this.mode)) {
            return search(bArr, config, context);
        }
        try {
            BareAndroidRequestProto.Root parseFrom = BareAndroidRequestProto.Root.parseFrom(bArr);
            if ("browse".equals(this.mode)) {
                return browse(parseFrom, iHTTPSession, config, context);
            }
            if ("next".equals(this.mode)) {
                return next(parseFrom, bArr, iHTTPSession, config, context);
            }
            if ("player".equals(this.mode)) {
                return protobuf(Modern.player(iHTTPSession, bArr));
            }
            if ("resolve_url".equals(this.mode)) {
                return resolveUrl(parseFrom.getBrowseId(), config);
            }
            Log.i(TAG, "No answer for " + iHTTPSession.getUri() + " (" + bArr.length + " bytes)");
            return protobuf(new byte[0]);
        } catch (IOException e2) {
            Log.w(TAG, "Unreadable " + this.mode + " request (" + bArr.length + " bytes): " + e2);
            return protobuf(new byte[0]);
        }
    }

    private static byte[] createDraftAnswer() {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeString(2, "proxy" + String.format(Locale.US, "%06d", Long.valueOf((System.currentTimeMillis() / 1000) % 1000000)));
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(65387055, new byte[0]);
        ProtoWriter protoWriter3 = new ProtoWriter();
        protoWriter3.writeInt32(1, 1);
        ProtoWriter protoWriter4 = new ProtoWriter();
        protoWriter4.writeBytes(78753760, protoWriter3.toByteArray());
        ProtoWriter protoWriter5 = new ProtoWriter();
        protoWriter5.writeBytes(1, protoWriter.toByteArray());
        protoWriter5.writeBytes(2, protoWriter2.toByteArray());
        protoWriter5.writeBytes(2, protoWriter4.toByteArray());
        ProtoWriter protoWriter6 = new ProtoWriter();
        protoWriter6.writeBytes(64128279, protoWriter5.toByteArray());
        ProtoWriter protoWriter7 = new ProtoWriter();
        protoWriter7.writeBytes(3, protoWriter6.toByteArray());
        return protoWriter7.toByteArray();
    }

    public static class ChannelAccount {
        String name = "";
        String photoUrl = "";
        String emailOrHandle = "";
        String datasyncId = "";
        String channelId = "";
        boolean isSelected = false;
        boolean hasChannel = true;
        boolean isDisabled = false;

        ChannelAccount() {
        }
    }

    private static void collectAccountItems(Object obj, List list) {
        if (obj instanceof JSONArray) {
            JSONArray jSONArray = (JSONArray) obj;
            for (int i = 0; i < jSONArray.length(); i++) {
                collectAccountItems(jSONArray.opt(i), list);
            }
            return;
        }
        if (obj instanceof JSONObject) {
            JSONObject jSONObject = (JSONObject) obj;
            JSONObject optJSONObject = jSONObject.optJSONObject("accountItemRenderer");
            if (optJSONObject != null) {
                list.add(optJSONObject);
                return;
            }
            Iterator<String> keys = jSONObject.keys();
            while (keys.hasNext()) {
                collectAccountItems(jSONObject.opt(keys.next()), list);
            }
        }
    }

    private static String findText(Object obj) {
        if (obj == null) {
            return "";
        }
        if (obj instanceof String) {
            return (String) obj;
        }
        if (obj instanceof JSONObject) {
            JSONObject jSONObject = (JSONObject) obj;
            if (jSONObject.has("simpleText")) {
                return jSONObject.optString("simpleText", "");
            }
            JSONArray optJSONArray = jSONObject.optJSONArray("runs");
            if (optJSONArray != null && optJSONArray.length() > 0) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < optJSONArray.length(); i++) {
                    JSONObject optJSONObject = optJSONArray.optJSONObject(i);
                    if (optJSONObject != null) {
                        sb.append(optJSONObject.optString("text", ""));
                    }
                }
                return sb.toString();
            }
            return "";
        }
        return "";
    }

    private static String findPhoto(Object obj) {
        JSONObject optJSONObject;
        if (obj == null) {
            return "";
        }
        if (obj instanceof String) {
            return (String) obj;
        }
        if (obj instanceof JSONObject) {
            JSONObject jSONObject = (JSONObject) obj;
            JSONArray optJSONArray = jSONObject.optJSONArray("thumbnails");
            return (optJSONArray == null || optJSONArray.length() <= 0 || (optJSONObject = optJSONArray.optJSONObject(optJSONArray.length() - 1)) == null) ? !jSONObject.has("url") ? "" : jSONObject.optString("url", "") : optJSONObject.optString("url", "");
        }
        return "";
    }

    private static List<ChannelAccount> fetchAccountChannels(Config config) {
        List<ChannelAccount> channels = new ArrayList<ChannelAccount>();
        if (!YouTubeAuth.signedIn()) return channels;
        String currentEmail = YouTubeAuth.storedEmail();
        try {
            JSONObject answer = InnertubeEndpoint.request("account/accounts_list",
                    InnertubeEndpoint.context(config), config);

            java.util.regex.Matcher emailMatcher = java.util.regex.Pattern
                    .compile("[\\w.+-]+@[\\w.-]+\\.[A-Za-z]{2,}").matcher(answer.toString());
            if (currentEmail.isEmpty() && emailMatcher.find()) {
                currentEmail = emailMatcher.group();
                YouTubeAuth.saveEmail(currentEmail);
            }

            List<JSONObject> items = new ArrayList<JSONObject>();
            collectAccountItems(answer, items);
            String currentDatasync = YouTubeAuth.datasyncId();
            boolean foundActive = false;

            for (JSONObject item : items) {
                ChannelAccount ch = new ChannelAccount();
                ch.name = findText(item.opt("accountName"));
                if (ch.name.isEmpty()) ch.name = findText(item.opt("title"));
                ch.photoUrl = findPhoto(item.opt("accountPhoto"));
                if (ch.photoUrl.isEmpty()) ch.photoUrl = findPhoto(item.opt("avatar"));
                ch.isSelected = item.optBoolean("isSelected", false);
                ch.hasChannel = item.optBoolean("hasChannel", true);
                ch.isDisabled = item.optBoolean("isDisabled", false);
                ch.emailOrHandle = findText(item.opt("channelHandle"));
                if (ch.emailOrHandle.isEmpty()) ch.emailOrHandle = findText(item.opt("email"));
                if (ch.emailOrHandle.isEmpty()) ch.emailOrHandle = findText(item.opt("byline"));

                JSONObject endpoint = item.optJSONObject("serviceEndpoint");
                if (endpoint == null) endpoint = item.optJSONObject("navigationEndpoint");
                JSONObject selectEndpoint = endpoint != null ? endpoint.optJSONObject("selectActiveIdentityEndpoint") : null;
                if (selectEndpoint != null) {
                    org.json.JSONArray tokens = selectEndpoint.optJSONArray("supportedTokens");
                    for (int k = 0; tokens != null && k < tokens.length(); k++) {
                        JSONObject tok = tokens.optJSONObject(k);
                        if (tok != null) {
                            JSONObject dsTok = tok.optJSONObject("dataSyncIdToken");
                            if (dsTok != null && !dsTok.optString("token", "").isEmpty()) {
                                ch.datasyncId = dsTok.optString("token", "");
                                break;
                            }
                            // The other spelling youtube.com uses for the same token.
                            JSONObject syncTok = tok.optJSONObject("datasyncIdToken");
                            if (syncTok != null && !syncTok.optString("datasyncIdToken", "").isEmpty()) {
                                ch.datasyncId = syncTok.optString("datasyncIdToken", "");
                                break;
                            }
                            JSONObject nameTok = tok.optJSONObject("accountNameToken");
                            if (nameTok != null && ch.datasyncId.isEmpty()) {
                                ch.datasyncId = nameTok.optString("token", "");
                            }
                        }
                    }
                    if (ch.datasyncId.isEmpty()) {
                        ch.datasyncId = selectEndpoint.optString("datasyncId",
                                selectEndpoint.optString("identityToken", ""));
                    }
                }
                if (ch.datasyncId.isEmpty()) ch.datasyncId = item.optString("datasyncId", "");

                if (!currentDatasync.isEmpty() && currentDatasync.equals(ch.datasyncId)) {
                    ch.isSelected = true;
                    foundActive = true;
                    YouTubeAuth.selectChannel(ch.datasyncId, ch.name, ch.photoUrl, currentEmail, ch.channelId);
                } else if (currentDatasync.isEmpty() && ch.isSelected) {
                    foundActive = true;
                    YouTubeAuth.selectChannel(ch.datasyncId, ch.name, ch.photoUrl, currentEmail, ch.channelId);
                } else if (!currentDatasync.isEmpty()) {
                    ch.isSelected = false;
                }

                if (!ch.name.isEmpty() || !ch.datasyncId.isEmpty()) {
                    channels.add(ch);
                }
            }

            if (!foundActive && !channels.isEmpty()) {
                ChannelAccount active = channels.get(0);
                active.isSelected = true;
                YouTubeAuth.selectChannel(active.datasyncId, active.name, active.photoUrl, currentEmail, active.channelId);
            }
        } catch (Exception e) {
            Log.w(TAG, "fetchAccountChannels failed: " + e);
        }

        if (channels.isEmpty()) {
            ChannelAccount fallback = new ChannelAccount();
            fallback.name = YouTubeAuth.accountName();
            fallback.photoUrl = YouTubeAuth.accountPhoto();
            fallback.emailOrHandle = currentEmail.isEmpty() ? YouTubeAuth.accountEmail() : currentEmail;
            fallback.datasyncId = YouTubeAuth.datasyncId();
            fallback.isSelected = true;
            channels.add(fallback);
        }
        return channels;
    }

    private NanoHTTPD.Response accountsList(NanoHTTPD.IHTTPSession iHTTPSession, byte[] bArr, Config config) {
        List<ChannelAccount> fetchAccountChannels = fetchAccountChannels(config);
        if (fetchAccountChannels.isEmpty()) {
            ChannelAccount channelAccount = new ChannelAccount();
            channelAccount.name = !YouTubeAuth.accountName().isEmpty() ? YouTubeAuth.accountName() : "YouTube User";
            channelAccount.photoUrl = !YouTubeAuth.accountPhoto().isEmpty() ? YouTubeAuth.accountPhoto() : DEFAULT_AVATAR;
            channelAccount.emailOrHandle = !YouTubeAuth.accountEmail().isEmpty() ? YouTubeAuth.accountEmail() : "user@gmail.com";
            channelAccount.datasyncId = "proxy";
            channelAccount.isSelected = true;
            channelAccount.hasChannel = true;
            fetchAccountChannels.add(channelAccount);
        }
        String signedInEmail = signedInEmail(config);
        if (signedInEmail.isEmpty()) {
            signedInEmail = "user@gmail.com";
        }
        ProtoWriter protoWriter = new ProtoWriter();
        for (ChannelAccount channelAccount2 : fetchAccountChannels) {
            String str = !channelAccount2.name.isEmpty() ? channelAccount2.name : signedInEmail;
            String str2 = !channelAccount2.emailOrHandle.isEmpty() ? channelAccount2.emailOrHandle : signedInEmail;
            String accountPhoto = !channelAccount2.photoUrl.isEmpty() ? channelAccount2.photoUrl : YouTubeAuth.accountPhoto();
            ProtoWriter protoWriter2 = new ProtoWriter();
            protoWriter2.writeBytes(1, thumbnail(!accountPhoto.isEmpty() ? YoutubeiResponses.largeAvatar(accountPhoto) : DEFAULT_AVATAR, ICON15_OPEN_IN_NEW, ICON15_OPEN_IN_NEW));
            String datasyncId = !channelAccount2.datasyncId.isEmpty() ? channelAccount2.datasyncId : YouTubeAuth.datasyncId();
            if (datasyncId.isEmpty()) {
                datasyncId = "proxy";
            }
            ProtoWriter protoWriter3 = new ProtoWriter();
            protoWriter3.writeBytes(1, bytesField(DATASYNC_ID_TOKEN, stringMessage(datasyncId)));
            protoWriter3.writeBytes(1, bytesField(ACCOUNT_NAME_TOKEN, stringMessage(str2)));
            protoWriter3.writeBytes(1, bytesField(DATA_SYNC_ID_TOKEN, stringMessage(datasyncId)));
            ProtoWriter protoWriter4 = new ProtoWriter();
            protoWriter4.writeBool(1, channelAccount2.hasChannel);
            protoWriter4.writeBool(2, false);
            protoWriter3.writeBytes(1, bytesField(ACCOUNT_STATE_TOKEN, protoWriter4.toByteArray()));
            byte[] bytesField = bytesField(SELECT_ACTIVE_IDENTITY_ENDPOINT, protoWriter3.toByteArray());
            ProtoWriter protoWriter5 = new ProtoWriter();
            protoWriter5.writeBytes(4, formattedString(str));
            protoWriter5.writeBytes(6, protoWriter2.toByteArray());
            protoWriter5.writeBool(7, channelAccount2.isSelected);
            if (AppVersion.current().major < 12) {
                protoWriter5.writeBool(8, channelAccount2.isDisabled);
                protoWriter5.writeBool(COMMUNITY_POSTS, channelAccount2.hasChannel);
            } else {
                protoWriter5.writeBool(8, channelAccount2.hasChannel);
                protoWriter5.writeBool(COMMUNITY_POSTS, channelAccount2.isDisabled);
            }
            protoWriter5.writeBytes(12, bytesField);
            byte[] bytesField2 = bytesField(ACCOUNT_ITEM, protoWriter5.toByteArray());
            ProtoWriter protoWriter6 = new ProtoWriter();
            protoWriter6.writeBytes(1, bytesField2);
            protoWriter6.writeBytes(5, formattedString(str));
            if (!str2.isEmpty()) {
                protoWriter6.writeBytes(6, formattedString(str2));
            }
            protoWriter.writeBytes(1, bytesField(ACCOUNT_ITEM_RENDERER, protoWriter6.toByteArray()));
        }
        return protobuf(bytesField(3, bytesField(ACCOUNT_SECTION_LIST_RENDERER, protoWriter.toByteArray())));
    }

    private static byte[] stringMessage(String str) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeString(1, str);
        return protoWriter.toByteArray();
    }

    private static String signedInEmail(Config config) {
        String storedEmail = YouTubeAuth.storedEmail();
        if (!storedEmail.isEmpty() && !YouTubeAuth.accountPhoto().isEmpty()) {
            return storedEmail;
        }
        try {
            JSONObject request = InnertubeEndpoint.request("account/accounts_list", InnertubeEndpoint.context(config), config);
            Matcher matcher = Pattern.compile("\"accountPhoto\":\\{\"thumbnails\":\\[\\{\"url\":\"([^\"]+)\"").matcher(request.toString());
            if (matcher.find()) {
                YouTubeAuth.savePhoto(matcher.group(1).replace("\\/", "/"));
            }
            if (!storedEmail.isEmpty()) {
                return storedEmail;
            }
            Matcher matcher2 = Pattern.compile("[\\w.+-]+@[\\w.-]+\\.[A-Za-z]{2,}").matcher(request.toString());
            if (matcher2.find()) {
                YouTubeAuth.saveEmail(matcher2.group());
                return matcher2.group();
            }
            Log.w(TAG, "accounts_list has no email");
        } catch (Exception e) {
            Log.w(TAG, "email lookup failed: " + e);
        }
        return YouTubeAuth.accountEmail();
    }

    public static byte[] formattedString(String str) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeString(1, str);
        return bytesField(1, protoWriter.toByteArray());
    }

    public static byte[] thumbnail(String str, int i, int i2) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeString(1, str);
        protoWriter.writeInt32(2, i);
        protoWriter.writeInt32(3, i2);
        return protoWriter.toByteArray();
    }

    public static byte[] bytesField(int i, byte[] bArr) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(i, bArr);
        return protoWriter.toByteArray();
    }

    private static ProtoWriter notificationsButton() {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(8, icon(AppVersion.current().major < 16 ? ICON_NOTIFICATIONS : ICON_NOTIFICATIONS_OUTLINE_16));
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeString(2, "FEnotifications_inbox");
        protoWriter.writeBytes(9, bytesField(BROWSE_ENDPOINT, protoWriter2.toByteArray()));
        protoWriter.writeBytes(COMMUNITY_POSTS, stringMessage(YoutubeiResponses.tr(YoutubeiResponses.notificationsLabel())));
        return protoWriter;
    }

    public static byte[] uploadFabEndpoint() {
        if (AppVersion.current().major < 12) {
            return bytesField(UPLOAD_ENDPOINT, new byte[0]);
        }
        if (YoutubeiResponses.hasCreationSheet()) {
            return YoutubeiResponses.creationSheetEndpoint();
        }
        return bytesField(!AppVersion.current().atLeast(14, 38) ? UPLOAD_ENDPOINT : CAMERA_ENDPOINT, new byte[0]);
    }

    private static byte[] topbar(Config config) {
        byte[] bytesField;
        boolean z = AppVersion.current().hasModernLayoutFamily() || (config != null && config.getBool("new_layout", false));
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(8, icon(ICON_VIDEO_CAMERA));
        if (YoutubeiResponses.hasCreationSheet()) {
            bytesField = YoutubeiResponses.creationSheetEndpoint();
        } else {
            bytesField = bytesField(!AppVersion.current().atLeast(14, 38) ? UPLOAD_ENDPOINT : CAMERA_ENDPOINT, new byte[0]);
        }
        protoWriter.writeBytes(9, bytesField);
        protoWriter.writeBytes(COMMUNITY_POSTS, stringMessage(YoutubeiResponses.tr("Create")));
        String signedInEmail = signedInEmail(config);
        String accountName = YouTubeAuth.accountName();
        if (accountName.isEmpty()) {
            accountName = signedInEmail;
        }
        String accountPhoto = YouTubeAuth.accountPhoto();
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(1, thumbnail(!accountPhoto.isEmpty() ? YoutubeiResponses.largeAvatar(accountPhoto) : DEFAULT_AVATAR, ICON15_OPEN_IN_NEW, ICON15_OPEN_IN_NEW));
        ProtoWriter protoWriter3 = new ProtoWriter();
        protoWriter3.writeBytes(1, formattedString(accountName));
        protoWriter3.writeBytes(2, protoWriter2.toByteArray());
        protoWriter3.writeBytes(7, formattedString(signedInEmail));
        ProtoWriter protoWriter4 = new ProtoWriter();
        String ownChannel = ownChannel(config);
        if (!ownChannel.isEmpty()) {
            ProtoWriter protoWriter5 = new ProtoWriter();
            protoWriter5.writeString(2, ownChannel);
            protoWriter4.writeBytes(1, bytesField(COMPACT_LINK, menuLink(ICON_ACCOUNT_BOX, YoutubeiResponses.tr("My channel"), bytesField(BROWSE_ENDPOINT, protoWriter5.toByteArray()))));
        }
        protoWriter4.writeBytes(1, bytesField(COMPACT_LINK, menuLink(ICON_SWITCH_ACCOUNT, YoutubeiResponses.tr("Switch account"), bytesField(SIGN_IN_ENDPOINT, new byte[0]))));
        protoWriter4.writeBytes(1, bytesField(COMPACT_LINK, menuLink(ICON_SETTINGS, YoutubeiResponses.tr("Settings"), bytesField(SETTINGS_ENDPOINT, new byte[0]))));
        protoWriter4.writeBytes(1, bytesField(COMPACT_LINK, menuLink(ICON_EXIT, YoutubeiResponses.tr("Sign out"), bytesField(SIGN_OUT_ENDPOINT, new byte[0]))));
        ProtoWriter protoWriter6 = new ProtoWriter();
        if (AppVersion.current().hasExplore()) {
            ProtoWriter protoWriter7 = new ProtoWriter();
            protoWriter7.writeBytes(1, formattedString(accountName));
            protoWriter7.writeBytes(2, protoWriter2.toByteArray());
            protoWriter7.writeBytes(5, urlEndpoint("https://myaccount.google.com/"));
            protoWriter7.writeBytes(9, formattedString(signedInEmail));
            protoWriter7.writeBytes(SIGN_IN_VERSION, formattedString(YoutubeiResponses.tr("Manage your Google Account")));
            protoWriter6.writeBytes(1, bytesField(ACTIVE_ACCOUNT_HEADER, protoWriter7.toByteArray()));
            List arrayList = new ArrayList();
            if (AppVersion.current().hasNewPivotIcons()) {
                ProtoWriter protoWriter8 = new ProtoWriter();
                if (!ownChannel.isEmpty()) {
                    ProtoWriter protoWriter9 = new ProtoWriter();
                    protoWriter9.writeString(2, ownChannel);
                    protoWriter8.writeBytes(1, bytesField(COMPACT_LINK, menuLink(ICON_ACCOUNT_BOX, YoutubeiResponses.tr("Your channel"), bytesField(BROWSE_ENDPOINT, protoWriter9.toByteArray()))));
                }
                protoWriter8.writeBytes(1, bytesField(COMPACT_LINK, menuLink(504, YoutubeiResponses.tr("Turn on Incognito"), urlEndpoint("https://www.youtube.com/"))));
                protoWriter8.writeBytes(1, bytesField(COMPACT_LINK, menuLink(428, YoutubeiResponses.tr("Add account"), bytesField(SIGN_IN_ENDPOINT, new byte[0]))));
                ProtoWriter protoWriter10 = new ProtoWriter();
                protoWriter10.writeBytes(1, bytesField(COMPACT_LINK, menuLink(ICON15_PREMIUM, YoutubeiResponses.tr("Get YouTube Premium"), urlEndpoint("https://www.youtube.com/premium"))));
                protoWriter10.writeBytes(1, bytesField(COMPACT_LINK, menuLink(4, YoutubeiResponses.tr("Purchases and memberships"), urlEndpoint("https://www.youtube.com/paid_memberships"))));
                ProtoWriter protoWriter11 = new ProtoWriter();
                protoWriter11.writeString(2, "FElibrary");
                protoWriter10.writeBytes(1, bytesField(COMPACT_LINK, menuLink(ICON15_TIME_WATCHED, YoutubeiResponses.tr("Time watched"), bytesField(BROWSE_ENDPOINT, protoWriter11.toByteArray()))));
                protoWriter10.writeBytes(1, bytesField(COMPACT_LINK, menuLink(ICON15_YOUR_DATA, YoutubeiResponses.tr("Your data in YouTube"), urlEndpoint("https://myaccount.google.com/yourdata/youtube"))));
                ProtoWriter protoWriter12 = new ProtoWriter();
                protoWriter12.writeBytes(1, bytesField(COMPACT_LINK, menuLink(ICON_SETTINGS, YoutubeiResponses.tr("Settings"), bytesField(SETTINGS_ENDPOINT, new byte[0]))));
                protoWriter12.writeBytes(1, bytesField(COMPACT_LINK, menuLink(513, YoutubeiResponses.tr("Help & feedback"), urlEndpoint("https://support.google.com/youtube"))));
                ProtoWriter protoWriter13 = new ProtoWriter();
                protoWriter13.writeBytes(1, bytesField(COMPACT_LINK, menuLink(879, YoutubeiResponses.tr("YouTube Music"), urlEndpoint("https://music.youtube.com/"))));
                protoWriter13.writeBytes(1, bytesField(COMPACT_LINK, menuLink(880, YoutubeiResponses.tr("YouTube Kids"), urlEndpoint("https://www.youtubekids.com/"))));
                arrayList.add(protoWriter8);
                arrayList.add(protoWriter10);
                arrayList.add(protoWriter12);
                arrayList.add(protoWriter13);
            } else {
                ProtoWriter protoWriter14 = new ProtoWriter();
                if (!ownChannel.isEmpty()) {
                    ProtoWriter protoWriter15 = new ProtoWriter();
                    protoWriter15.writeString(2, ownChannel);
                    protoWriter14.writeBytes(1, bytesField(COMPACT_LINK, menuLink(ICON_ACCOUNT_BOX, YoutubeiResponses.tr("Your channel"), bytesField(BROWSE_ENDPOINT, protoWriter15.toByteArray()))));
                }
                protoWriter14.writeBytes(1, bytesField(COMPACT_LINK, menuLinkSecondary(ICON15_STUDIO, YoutubeiResponses.tr("YouTube Studio"), urlEndpoint("https://studio.youtube.com/"), ICON15_OPEN_IN_NEW)));
                ProtoWriter protoWriter16 = new ProtoWriter();
                protoWriter16.writeString(2, "FElibrary");
                protoWriter14.writeBytes(1, bytesField(COMPACT_LINK, menuLink(ICON15_TIME_WATCHED, YoutubeiResponses.tr("Time watched"), bytesField(BROWSE_ENDPOINT, protoWriter16.toByteArray()))));
                protoWriter14.writeBytes(1, bytesField(COMPACT_LINK, menuLink(ICON15_PREMIUM_FILLED, YoutubeiResponses.tr("Get YouTube Premium"), urlEndpoint("https://www.youtube.com/premium"))));
                protoWriter14.writeBytes(1, bytesField(COMPACT_LINK, menuLink(321, YoutubeiResponses.tr("Paid memberships"), urlEndpoint("https://www.youtube.com/paid_memberships"))));
                protoWriter14.writeBytes(1, bytesField(COMPACT_LINK, menuLink(ICON_SWITCH_ACCOUNT, YoutubeiResponses.tr("Switch account"), bytesField(SIGN_IN_ENDPOINT, new byte[0]))));
                protoWriter14.writeBytes(1, bytesField(COMPACT_LINK, menuLink(504, YoutubeiResponses.tr("Turn on Incognito"), urlEndpoint("https://www.youtube.com/"))));
                protoWriter14.writeBytes(1, bytesField(COMPACT_LINK, menuLink(ICON15_YOUR_DATA, YoutubeiResponses.tr("Your data in YouTube"), urlEndpoint("https://myaccount.google.com/yourdata/youtube"))));
                ProtoWriter protoWriter17 = new ProtoWriter();
                protoWriter17.writeBytes(1, bytesField(COMPACT_LINK, menuLink(ICON_SETTINGS, YoutubeiResponses.tr("Settings"), bytesField(SETTINGS_ENDPOINT, new byte[0]))));
                protoWriter17.writeBytes(1, bytesField(COMPACT_LINK, menuLink(80, YoutubeiResponses.tr("Help and feedback"), urlEndpoint("https://support.google.com/youtube"))));
                arrayList.add(protoWriter14);
                arrayList.add(protoWriter17);
            }
            Iterator it = arrayList.iterator();
            while (it.hasNext()) {
                protoWriter6.writeBytes(2, bytesField(MENU_SECTION, ((ProtoWriter) it.next()).toByteArray()));
            }
            ProtoWriter protoWriter18 = new ProtoWriter();
            protoWriter18.writeBytes(2, formattedString(YoutubeiResponses.tr("Account")));
            protoWriter6.writeBytes(6, bytesField(MENU_TITLE, protoWriter18.toByteArray()));
            ProtoWriter protoWriter19 = new ProtoWriter();
            protoWriter19.writeBytes(1, formattedString(YoutubeiResponses.tr("Privacy Policy")));
            protoWriter19.writeBytes(2, formattedString(YoutubeiResponses.tr("Terms of Service")));
            protoWriter19.writeBytes(4, urlEndpoint("https://policies.google.com/privacy"));
            protoWriter19.writeBytes(5, urlEndpoint("https://www.youtube.com/t/terms"));
            protoWriter6.writeBytes(5, bytesField(MENU_FOOTER, protoWriter19.toByteArray()));
        } else {
            protoWriter6.writeBytes(1, bytesField(ACTIVE_ACCOUNT_HEADER, protoWriter3.toByteArray()));
            protoWriter6.writeBytes(2, bytesField(MENU_SECTION, protoWriter4.toByteArray()));
        }
        ProtoWriter protoWriter20 = new ProtoWriter();
        protoWriter20.writeBytes(2, protoWriter2.toByteArray());
        protoWriter20.writeBytes(3, bytesField(MULTI_PAGE_MENU, protoWriter6.toByteArray()));
        ProtoWriter protoWriter21 = new ProtoWriter();
        ProtoWriter protoWriter22 = new ProtoWriter();
        protoWriter22.writeBytes(8, icon(60));
        protoWriter22.writeBytes(9, bytesField(SEARCH_ENDPOINT, new byte[0]));
        protoWriter22.writeBytes(COMMUNITY_POSTS, stringMessage(YoutubeiResponses.tr("Search")));
        if (!(AppVersion.current().atLeast(16, 1) || YoutubeiResponses.createInClassicPivot(config)) || (AppVersion.current().atLeast(16, 1) && config != null && config.getBool("header_create", false))) {
            protoWriter21.writeBytes(4, bytesField(TOPBAR_BUTTON, protoWriter.toByteArray()));
            protoWriter21.writeBytes(4, bytesField(TOPBAR_BUTTON, notificationsButton().toByteArray()));
        } else {
            protoWriter21.writeBytes(4, bytesField(TOPBAR_BUTTON, notificationsButton().toByteArray()));
        }
        protoWriter21.writeBytes(4, bytesField(TOPBAR_BUTTON, protoWriter22.toByteArray()));
        protoWriter21.writeBytes(4, bytesField(TOPBAR_AVATAR, protoWriter20.toByteArray()));
        return protoWriter21.toByteArray();
    }

    private static byte[] guestTopbar(Config config) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(8, icon(ICON_ACCOUNT_CIRCLE));
        protoWriter.writeBytes(9, bytesField(SIGN_IN_ENDPOINT, new byte[0]));
        protoWriter.writeBytes(COMMUNITY_POSTS, stringMessage(YoutubeiResponses.tr("Sign in")));
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(8, icon(60));
        protoWriter2.writeBytes(9, bytesField(SEARCH_ENDPOINT, new byte[0]));
        protoWriter2.writeBytes(COMMUNITY_POSTS, stringMessage(YoutubeiResponses.tr("Search")));
        ProtoWriter protoWriter3 = new ProtoWriter();
        protoWriter3.writeBytes(4, bytesField(TOPBAR_BUTTON, protoWriter2.toByteArray()));
        protoWriter3.writeBytes(4, bytesField(TOPBAR_BUTTON, protoWriter.toByteArray()));
        return protoWriter3.toByteArray();
    }

    public static byte[] urlEndpoint(String str) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeString(1, str);
        return bytesField(49548181, protoWriter.toByteArray());
    }

    private static byte[] menuThumbnail(String str, int i, int i2) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(1, thumbnail(str, i, i2));
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(1, protoWriter.toByteArray());
        return protoWriter2.toByteArray();
    }

    private static byte[] menuThumbnailLink(String str, String str2, byte[] bArr) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(2, menuThumbnail(str, 96, 96));
        protoWriter.writeBytes(3, formattedString(str2));
        protoWriter.writeBytes(4, bArr);
        return protoWriter.toByteArray();
    }

    private static byte[] menuLink(int i, String str, byte[] bArr) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(1, icon(i));
        protoWriter.writeBytes(3, formattedString(str));
        protoWriter.writeBytes(4, bArr);
        return protoWriter.toByteArray();
    }

    private static byte[] menuLinkSecondary(int i, String str, byte[] bArr, int i2) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeBytes(1, icon(i));
        protoWriter.writeBytes(3, formattedString(str));
        protoWriter.writeBytes(4, bArr);
        protoWriter.writeBytes(7, icon(i2));
        return protoWriter.toByteArray();
    }

    private static byte[] icon(int i) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeInt32(1, i);
        protoWriter.writeInt32(2, 2);
        protoWriter.writeInt32(3, 2);
        return protoWriter.toByteArray();
    }

    private static String ownChannel(Config config) {
        String ownChannel = YouTubeAuth.ownChannel();
        if (!ownChannel.isEmpty()) {
            return ownChannel;
        }
        try {
            Matcher matcher = Pattern.compile("\"isSelected\":true.*?\"channelHandle\":\\{\"simpleText\":\"(@[^\"]+)\"").matcher(InnertubeEndpoint.request("account/accounts_list", InnertubeEndpoint.context(config), config).toString());
            if (!matcher.find()) {
                return "";
            }
            Matcher matcher2 = Pattern.compile("\"browseId\":\"(UC[A-Za-z0-9_-]{22})\"").matcher(InnertubeEndpoint.request("navigation/resolve_url", InnertubeEndpoint.context(config).put("url", "https://www.youtube.com/" + matcher.group(1)), config).toString());
            if (matcher2.find()) {
                YouTubeAuth.saveOwnChannel(matcher2.group(1));
                return matcher2.group(1);
            }
            return "";
        } catch (Exception e) {
            Log.w(TAG, "own channel lookup failed: " + e);
            return "";
        }
    }

    public static String repliesToken(String str, String str2) {
        return continuationToken(REPLIES_TOKEN, 0, str + "|" + str2);
    }

    private static String repliesPageToken(String str, String str2, String str3) {
        return continuationToken(REPLIES_PAGE_TOKEN, 0, str + "|" + str2 + "|" + Base64.encodeToString(str3.getBytes(Charset.forName("UTF-8")), SIGN_IN_VERSION));
    }

    public static String emptyToken(String str) {
        return continuationToken(EMPTY_TOKEN, 0, str);
    }

    public static String commentsSortToken(String str, boolean z) {
        return continuationToken(!z ? TOP_COMMENTS_SORT_TOKEN : NEWEST_COMMENTS_TOKEN, 0, str);
    }

    static String sortToken(int i, String str) {
        return continuationToken(i != 1 ? i != 2 ? UPLOADS_TOKEN : OLDEST_TOKEN : POPULAR_TOKEN, 0, str);
    }

    private static String continuationToken(String str, int i, String str2) {
        return TOKEN_PREFIX + str + "|" + i + "|" + str2;
    }

    private static String[] parseToken(String str) {
        if (str == null || !str.startsWith(TOKEN_PREFIX)) {
            return null;
        }
        String[] split = str.substring(TOKEN_PREFIX.length()).split("\\|", 3);
        if (split.length < 3 || split[0].isEmpty() || split[2].isEmpty()) {
            return null;
        }
        try {
            Integer.parseInt(split[1]);
            return split;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int tokenOffset(String[] strArr) {
        int parseInt = Integer.parseInt(strArr[1]);
        if (parseInt >= 0) {
            return Math.min(parseInt, MAX_OFFSET);
        }
        return 0;
    }

    private static String nextToken(String str, int i, int i2, boolean z, String str2) {
        return (z && i2 > 0 && i + i2 < MAX_OFFSET) ? continuationToken(str, i + i2, str2) : "";
    }

    private static List slice(List list, int i, int i2) {
        int min = Math.min(i, list.size());
        int min2 = Math.min(i2, list.size() - min);
        List arrayList = new ArrayList(min2);
        for (int i3 = min; i3 < min + min2; i3++) {
            arrayList.add((InnertubeEndpoint.Video) list.get(i3));
        }
        return arrayList;
    }

    private static void fillRelatedAvatars(List list, Config config) {
        String str;
        if (!AppVersion.current().hasWideVideoCards() || list == null || list.isEmpty()) {
            return;
        }
        Map feedAvatars = feedAvatars(list, config);
        Iterator it = list.iterator();
        while (it.hasNext()) {
            InnertubeEndpoint.Video video = (InnertubeEndpoint.Video) it.next();
            if (video.channelAvatar.isEmpty() && (str = (String) feedAvatars.get(video.channelId)) != null) {
                video.channelAvatar = str;
            }
        }
    }

    private static Map feedAvatars(List list, Config config) {
        HashMap hashMap = new HashMap();
        List arrayList = new ArrayList();
        synchronized (AVATARS) {
            Iterator it = list.iterator();
            while (it.hasNext()) {
                InnertubeEndpoint.Video video = (InnertubeEndpoint.Video) it.next();
                String str = video.channelId;
                if (video.channelAvatar.isEmpty() && str.matches("UC[A-Za-z0-9_-]{22}") && !hashMap.containsKey(str) && !arrayList.contains(str)) {
                    String str2 = (String) AVATARS.get(str);
                    if (str2 == null) {
                        arrayList.add(str);
                    } else {
                        hashMap.put(str, str2);
                    }
                }
            }
        }
        if (arrayList.isEmpty()) {
            return hashMap;
        }
        List arrayList2 = new ArrayList(arrayList.size());
        Iterator it2 = arrayList.iterator();
        while (it2.hasNext()) {
            arrayList2.add(LOADERS.submit(new ChannelInfoTask((String) it2.next(), config)));
        }
        long currentTimeMillis = System.currentTimeMillis() + AVATAR_BUDGET_MS;
        for (int i = 0; i < arrayList2.size(); i++) {
            try {
                ChannelEndpoint.ChannelInfo channelInfo = (ChannelEndpoint.ChannelInfo) ((Future) arrayList2.get(i)).get(Math.max(1L, currentTimeMillis - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
                if (channelInfo.avatar.isEmpty()) {
                    continue;
                } else {
                    hashMap.put((String) arrayList.get(i), channelInfo.avatar);
                    synchronized (AVATARS) {
                        AVATARS.put((String) arrayList.get(i), channelInfo.avatar);
                    }
                }
            } catch (Exception e) {
                Log.i(TAG, "No channel picture for " + ((String) arrayList.get(i)) + " yet");
            }
        }
        return hashMap;
    }

    private NanoHTTPD.Response browse(BareAndroidRequestProto.Root root, NanoHTTPD.IHTTPSession iHTTPSession, Config config, Context context) throws Exception {
        String tr;
        ChannelBarProto channelBarProto;
        String str;
        String str2;
        String str3;
        String str4;
        List chipFeed;
        String browseId = root.getBrowseId();
        int clientMajorVersion = clientMajorVersion(root, iHTTPSession);
        String popularRegion = InnertubeEndpoint.popularRegion(requestRegion(root), config);
        if (!root.getContinuation().isEmpty()) {
            return browseContinuation(root.getContinuation(), config, context);
        }
        if (browseId.startsWith("vtp1|cr|")) {
            return browseContinuation(browseId, config, context);
        }
        if (browseId.isEmpty()) {
            browseId = "FEwhat_to_watch";
        }
        long currentTimeMillis = System.currentTimeMillis();
        Log.i(TAG, "browse " + browseId + " (app " + clientMajorVersion + ", country " + popularRegion + ")");
        String str5 = null;
        if (clientMajorVersion >= SIGN_IN_VERSION && clientMajorVersion < 12 && root.getParams().isEmpty() && (browseId.equals("FEtrending") || browseId.equals("FEsubscriptions") || browseId.equals("FEaccount"))) {
            str5 = browseId;
            browseId = "FEwhat_to_watch";
            Log.i(TAG, "browse " + str5 + " -> tabbed home, tab selected");
        }
        boolean z2 = clientMajorVersion >= 12 && config.getBool("home_community_posts", true);
        String str6 = (str5 != null ? "_sel" + str5 : "") + (!YoutubeiResponses.shortsShelfEnabled() ? "" : "_shelf_byline") + (!z2 ? "" : "_posts") + (!Modern.shortsTab(config) ? "" : "_shortsbar");
        YoutubeiResponses.HOME_POSTS.remove();
        if ("FEchannel_settings".equals(browseId)) {
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.BAD_REQUEST, "text/plain", "400: channel settings are not implemented yet");
        }
        YoutubeiResponses.ACTIVE_CHIP.set("");
        String params = root.getParams();
        if (browseId.startsWith("FEwhat_to_watch") && params.startsWith("vtpchip:")) {
            String substring = params.substring("vtpchip:".length());
            if (substring.startsWith("cat:")) {
                chipFeed = popular(popularRegion, substring.substring("cat:".length()), 30, config);
            } else {
                chipFeed = InnertubeEndpoint.chipFeed(substring, 30, config, popularRegion);
            }
            List list = chipFeed;
            YoutubeiResponses.ACTIVE_CHIP.set(substring);
            return protobuf(YoutubeiResponses.home(clientMajorVersion, list, list, currentTimeMillis, feedAvatars(list, config), null, null, null));
        }
        if (browseId.startsWith("FEwhat_to_watch") && YouTubeAuth.signedIn()) {
            StringBuilder append = new StringBuilder().append("home_account_").append(popularRegion).append("_").append(Integer.toHexString(YouTubeAuth.accountName().hashCode())).append("_");
            if (clientMajorVersion == 1) {
                str4 = "tv1_shelves_v3_country";
            } else if (clientMajorVersion < 12) {
                str4 = clientMajorVersion < SIGN_IN_VERSION ? "v10_country" : "v11_country";
            } else {
                str4 = "v12_chiprow65_country";
            }
            String sb = append.append(str4).append(str6).toString();
            byte[] cached = cached(context, sb, POPULAR_MAX_AGE_MS);
            if (cached != null) {
                return protobuf(cached);
            }
            List accountFeed = InnertubeEndpoint.accountFeed("FEwhat_to_watch", 30, config, popularRegion);
            if (accountFeed.isEmpty()) {
                accountFeed = InnertubeEndpoint.homeRecommendations(30, config, popularRegion);
            }
            if (!accountFeed.isEmpty()) {
                boolean z3 = clientMajorVersion >= SIGN_IN_VERSION;
                List popular = !z3 ? popular(popularRegion, "Music", 20, config) : accountFeed;
                List accountFeed2 = (z3 && YouTubeAuth.signedIn()) ? InnertubeEndpoint.accountFeed("FEsubscriptions", 40, config) : null;
                List subscribedChannels = (z3 && YouTubeAuth.signedIn()) ? InnertubeEndpoint.subscribedChannels(config) : null;
                if (z2) {
                    YoutubeiResponses.HOME_POSTS.set(ChannelEndpoint.homePosts(accountFeed, config));
                }
                byte[] home = YoutubeiResponses.home(clientMajorVersion, accountFeed, popular, currentTimeMillis, (z3 && clientMajorVersion >= 12) ? feedAvatars(accountFeed, config) : NO_AVATARS, accountFeed2, subscribedChannels, str5);
                YoutubeiResponses.HOME_POSTS.remove();
                store(context, sb, home);
                return protobuf(home);
            }
        }
        if (browseId.startsWith("FEwhat_to_watch")) {
            boolean z4 = clientMajorVersion >= SIGN_IN_VERSION;
            StringBuilder append2 = new StringBuilder().append("home_").append(popularRegion).append("_");
            if (clientMajorVersion != 1) {
                str3 = clientMajorVersion < 12 ? !z4 ? "v10" : "v11" : "v12_chiprow65";
            } else {
                str3 = "tv1_shelves_v3";
            }
            String sb2 = append2.append(str3).append(str6).toString();
            TasteProfile tasteProfile = TasteProfile.get(context);
            boolean ready = tasteProfile.ready();
            if (ready) {
                sb2 = sb2 + "_" + tasteProfile.signature();
            }
            byte[] cached2 = cached(context, sb2, !ready ? POPULAR_MAX_AGE_MS : PROFILE_MAX_AGE_MS);
            if (cached2 != null) {
                return protobuf(cached2);
            }
            List homeRecommendations = InnertubeEndpoint.homeRecommendations(30, config, popularRegion);
            if (homeRecommendations.isEmpty() && ready) {
                homeRecommendations = profiledFeed(tasteProfile, popularRegion, config, context);
            }
            if (homeRecommendations.isEmpty()) {
                homeRecommendations = popular(popularRegion, "", 30, config);
            }
            List popular2 = !z4 ? popular(popularRegion, "Music", 20, config) : homeRecommendations;
            List accountFeed3 = (z4 && YouTubeAuth.signedIn()) ? InnertubeEndpoint.accountFeed("FEsubscriptions", 40, config) : null;
            List subscribedChannels2 = (z4 && YouTubeAuth.signedIn()) ? InnertubeEndpoint.subscribedChannels(config) : null;
            if (z2) {
                YoutubeiResponses.HOME_POSTS.set(ChannelEndpoint.homePosts(homeRecommendations, config));
            }
            byte[] home2 = YoutubeiResponses.home(clientMajorVersion, homeRecommendations, popular2, currentTimeMillis, (z4 && clientMajorVersion >= 12) ? feedAvatars(homeRecommendations, config) : NO_AVATARS, accountFeed3, subscribedChannels2, str5);
            YoutubeiResponses.HOME_POSTS.remove();
            if (!homeRecommendations.isEmpty()) {
                store(context, sb2, home2);
            }
            return protobuf(home2);
        }
        if (browseId.startsWith("FEtrending") || browseId.startsWith("FEexplore") || browseId.startsWith("FEmusic")) {
            boolean startsWith = browseId.startsWith("FEmusic");
            boolean startsWith2 = browseId.startsWith("FEexplore");
            String params2 = root.getParams();
            String str7 = !startsWith ? "" : "Music";
            boolean z5 = false;
            if (!startsWith && params2.startsWith(CATEGORY_PARAMS)) {
                String substring2 = params2.substring(CATEGORY_PARAMS.length());
                for (String str8 : EXPLORE_CATEGORIES) {
                    if (str8.equals(substring2)) {
                        z5 = true;
                        if (!"Trending".equals(substring2)) {
                            str7 = substring2;
                        }
                    }
                }
            }
            boolean hasWideVideoCards = AppVersion.current().hasWideVideoCards();
            String str9 = (!startsWith ? !startsWith2 ? "trending_" : "explore_" : "music_") + popularRegion + ((str7.isEmpty() || startsWith) ? "" : "_" + str7) + (!hasWideVideoCards ? "" : "_v12");
            boolean z6 = hasWideVideoCards && !startsWith && AppVersion.current().atLeast(15, 33);
            boolean z7 = startsWith2 && !z5 && AppVersion.current().atLeast(15, 33);
            if (z6) {
                str9 = str9 + "_chips65";
            }
            if (z7) {
                str9 = str9 + "_tiles_" + config.getString("explore_style", "tiles");
            }
            byte[] cached3 = cached(context, str9, POPULAR_MAX_AGE_MS);
            if (cached3 != null) {
                return protobuf(cached3);
            }
            List popular3 = popular(popularRegion, str7, 30, config);
            String str10 = !startsWith2 ? "Trending" : "Explore";
            if (startsWith) {
                tr = "Music";
            } else {
                tr = !str7.isEmpty() ? YoutubeiResponses.tr(str7) : YoutubeiResponses.tr(str10);
            }
            String str11 = tr;
            if (z7) {
                byte[] explorePage = YoutubeiResponses.explorePage(CATEGORY_PARAMS, popular3, currentTimeMillis, feedAvatars(popular3, config));
                if (!popular3.isEmpty()) {
                    store(context, str9, explorePage);
                }
                return protobuf(explorePage);
            }
            if (z6) {
                byte[] categoryChipList = YoutubeiResponses.categoryChipList(!startsWith2 ? "FEtrending" : "FEexplore", str11, popular3, currentTimeMillis, feedAvatars(popular3, config), CATEGORY_PARAMS, TRENDING_CATEGORIES, !startsWith ? str7 : "");
                if (!popular3.isEmpty()) {
                    store(context, str9, categoryChipList);
                }
                return protobuf(categoryChipList);
            }
            if (hasWideVideoCards && !startsWith) {
                channelBarProto = categoryBar(!startsWith2 ? "FEtrending" : "FEexplore");
            } else {
                channelBarProto = null;
            }
            byte[] videoList = YoutubeiResponses.videoList(!startsWith ? !startsWith2 ? "Trending" : "FEexplore" : "FEmusic", str11, popular3, currentTimeMillis, hasWideVideoCards, !hasWideVideoCards ? NO_AVATARS : feedAvatars(popular3, config), channelBarProto, (ProtoMessage) null);
            if (!popular3.isEmpty()) {
                store(context, str9, videoList);
            }
            return protobuf(videoList);
        }
        if (browseId.startsWith("FEshorts")) {
            List arrayList = new ArrayList(ShortsFeed.shelf(config));
            for (String str12 : new String[]{"#shorts", "shorts", "short video"}) {
                if (!arrayList.isEmpty()) {
                    break;
                }
                try {
                    for (InnertubeEndpoint.Video video : (Iterable<InnertubeEndpoint.Video>) (Iterable) InnertubeEndpoint.completeFeedVideos(InnertubeEndpoint.searchPage(str12, 1, 20, config, context).videos)) {
                        int durationSecondsPublic = !video.duration.isEmpty() ? InnertubeEndpoint.durationSecondsPublic(video.duration) : 0;
                        if (durationSecondsPublic > 0 && durationSecondsPublic <= 60) {
                            arrayList.add(video);
                        }
                    }
                } catch (Exception e) {
                    Log.i(TAG, "Shorts query " + str12 + " failed: " + e);
                }
                if (!arrayList.isEmpty()) {
                    break;
                }
            }
            return protobuf(YoutubeiResponses.videoList("FEshorts", "Shorts", arrayList, System.currentTimeMillis(), true, feedAvatars(arrayList, config)));
        }
        if (!YouTubeAuth.signedIn() && AppVersion.current().atLeast(13, 0)) {
            if (browseId.startsWith("FEsubscriptions")) {
                return protobuf(YoutubeiResponses.subscriptions(false));
            }
            if (browseId.startsWith("FElibrary")) {
                return protobuf(YoutubeiResponses.libraryZeroState());
            }
        }
        if (browseId.startsWith("FEsubscriptions")) {
            List list2 = null;
            if (YouTubeAuth.signedIn()) {
                list2 = InnertubeEndpoint.accountFeed("FEsubscriptions", 40, config);
            }
            if (list2 == null || list2.isEmpty()) {
                list2 = InnertubeEndpoint.homeRecommendations(40, config, popularRegion);
            }
            if (list2 == null || list2.isEmpty()) {
                list2 = popular(popularRegion, "", 40, config);
            }
            boolean hasWideVideoCards2 = AppVersion.current().hasWideVideoCards();
            boolean z8 = hasWideVideoCards2 && AppVersion.current().atLeast(15, 33);
            boolean z9 = z8 && "vtpshorts".equals(root.getParams());
            if (z9) {
                list2 = InnertubeEndpoint.onlyShorts(list2);
            }
            List subscribedChannels3 = !YouTubeAuth.signedIn() ? null : InnertubeEndpoint.subscribedChannels(config);
            try {
                if (z8) {
                    YoutubeiResponses.EXTRA_CHIP_ROW.set(YoutubeiResponses.subscriptionsChipRow(z9));
                }
                boolean shelf = AppVersion.current().atLeast(15, 33) && config != null
                        && config.getBool("subs_channel_shelf", false);
                return protobuf(YoutubeiResponses.videoList("FEsubscriptions", "Subscriptions", list2, currentTimeMillis,
                        hasWideVideoCards2, !hasWideVideoCards2 ? NO_AVATARS : feedAvatars(list2, config),
                        subscribedChannels3, shelf));
            } finally {
                YoutubeiResponses.EXTRA_CHIP_ROW.remove();
            }
        }
        if (browseId.equals("FEchannels") && YouTubeAuth.signedIn()) {
            return protobuf(YoutubeiResponses.channelList(browseId, YoutubeiResponses.tr("Subscriptions"), InnertubeEndpoint.subscribedChannels(config)));
        }
        if (isNotificationsId(browseId)) {
            boolean startsWith3 = browseId.toLowerCase(Locale.US).startsWith("feactivity");
            String lowerCase = browseId.toLowerCase(Locale.US);
            if (startsWith3) {
                str = "";
            } else if (lowerCase.contains("mentions")) {
                str = "mentions";
            } else {
                str = !lowerCase.contains("comments") ? "" : "comments";
            }
            String str13 = str;
            if (startsWith3) {
                str2 = browseId;
            } else {
                str2 = !str13.isEmpty() ? "FEnotifications_" + str13 : "FEnotifications_inbox";
            }
            String str14 = str2;
            String notificationsPageTitle = !startsWith3 ? YoutubeiResponses.notificationsPageTitle() : "Activity";
            if (!YouTubeAuth.signedIn()) {
                return protobuf(YoutubeiResponses.notificationsSignedOut(str14, notificationsPageTitle));
            }
            String str15 = "notifications_" + Integer.toHexString(YouTubeAuth.accountName().hashCode()) + "_" + str14 + "_" + Integer.toHexString(InnertubeEndpoint.hl(config).hashCode()) + "_v7";
            byte[] cached4 = cached(context, str15, 120000L);
            if (cached4 != null) {
                return protobuf(cached4);
            }
            List<InnertubeEndpoint.Notification> notificationInbox = InnertubeEndpoint.notificationInbox(40, config);
            InnertubeEndpoint.resetUnseenNotificationCount();
            List arrayList2 = new ArrayList();
            for (InnertubeEndpoint.Notification notification : notificationInbox) {
                boolean contains = notification.message.toLowerCase(Locale.US).contains("mention");
                if (str13.isEmpty() || (("comments".equals(str13) && !notification.commentId.isEmpty()) || ("mentions".equals(str13) && contains))) {
                    arrayList2.add(notification);
                }
            }
            byte[] notificationList = YoutubeiResponses.notificationList(str14, notificationsPageTitle, arrayList2, str13);
            if (!arrayList2.isEmpty()) {
                store(context, str15, notificationList);
            }
            return protobuf(notificationList);
        }
        if (browseId.startsWith("FEhistory")) {
            List watchHistory = InnertubeEndpoint.watchHistory(40, config);
            boolean hasWideVideoCards3 = AppVersion.current().hasWideVideoCards();
            return protobuf(YoutubeiResponses.historyList(watchHistory, currentTimeMillis, hasWideVideoCards3, !hasWideVideoCards3 ? NO_AVATARS : feedAvatars(watchHistory, config)));
        }
        if (browseId.startsWith("FEmy_videos")) {
            String ownChannel = ownChannel(config);
            List arrayList3 = new ArrayList();
            if (!ownChannel.isEmpty()) {
                try {
                    arrayList3 = ChannelEndpoint.loadUploads(ownChannel, 30, config).videos;
                } catch (Exception e2) {
                    Log.w(TAG, "FEmy_videos loadUploads failed: " + e2);
                }
            }
            return protobuf(YoutubeiResponses.videoList("FEmy_videos", YoutubeiResponses.tr("My videos"), arrayList3, currentTimeMillis));
        }
        if (browseId.startsWith("FElibrary")) {
            List accountPlaylists = InnertubeEndpoint.accountPlaylists(config);
            if (AppVersion.current().hasNativeLibrary() && YouTubeAuth.signedIn()) {
                return protobuf(YoutubeiResponses.library(accountPlaylists, InnertubeEndpoint.watchHistory(COMMUNITY_POSTS, config), ownChannel(config), "vtplib:az".equals(root.getParams())));
            }
            return protobuf(YoutubeiResponses.library(accountPlaylists, InnertubeEndpoint.watchHistory(COMMUNITY_POSTS, config)));
        }
        if (browseId.startsWith("FEaccount")) {
            return protobuf(YoutubeiResponses.account());
        }
        if (browseId.startsWith("VL")) {
            String substring3 = browseId.substring(2);
            if (!substring3.matches("[A-Za-z0-9_-]+")) {
                return protobuf(new byte[0]);
            }
            String str16 = "playlist_" + substring3 + (!YouTubeAuth.signedIn() ? "" : "_a");
            byte[] cached5 = cached(context, str16, PROFILE_MAX_AGE_MS);
            if (cached5 != null) {
                return protobuf(cached5);
            }
            byte[] playlist = YoutubeiResponses.playlist(substring3, PlaylistEndpoint.fetchPlaylist(substring3, QUEUE_SIZE, config));
            store(context, str16, playlist);
            return protobuf(playlist);
        }
        if (browseId.startsWith("UC") || browseId.startsWith("@")) {
            String resolveChannelId = ChannelEndpoint.resolveChannelId(browseId, config);
            if (!resolveChannelId.matches("UC[A-Za-z0-9_-]{22}")) {
                Log.i(TAG, "Unknown channel " + browseId);
                return protobuf(new byte[0]);
            }
            String params3 = root.getParams();
            int i = -1;
            if (params3.startsWith("vtpsort:")) {
                try {
                    i = Integer.parseInt(params3.substring("vtpsort:".length()));
                } catch (NumberFormatException e3) {
                    i = -1;
                }
            }
            return protobuf(channel(resolveChannelId, config, context, currentTimeMillis, clientMajorVersion, i));
        }
        Log.i(TAG, "No answer for browse id " + browseId);
        return protobuf(new byte[0]);
    }

    private NanoHTTPD.Response sortedUploadsPage(String str, String str2, int i, Config config, Context context) throws Exception {
        String str3;
        int i2 = !POPULAR_TOKEN.equals(str2) ? 2 : 1;
        String str4 = "uploads_" + str2 + "_" + str + "_" + i;
        byte[] cached = cached(context, str4, 1800000L);
        if (cached != null) {
            return protobuf(cached);
        }
        ChannelEndpoint.Uploads loadSortedUploads = ChannelEndpoint.loadSortedUploads(str, i2, i + 20, config);
        List slice = slice(loadSortedUploads.videos, i, 20);
        String nextToken = nextToken(str2, i, slice.size(), loadSortedUploads.hasMore || loadSortedUploads.videos.size() > i + slice.size(), str);
        synchronized (AVATARS) {
            str3 = (String) AVATARS.get(str);
        }
        byte[] browseVideosContinuation = YoutubeiResponses.browseVideosContinuation(slice, str3, System.currentTimeMillis(), nextToken, null);
        if (!slice.isEmpty()) {
            store(context, str4, browseVideosContinuation);
        }
        return protobuf(browseVideosContinuation);
    }

    private NanoHTTPD.Response browseContinuation(String str, Config config, Context context) throws Exception {
        String str2;
        String[] parseToken = parseToken(str);
        if (parseToken == null) {
            Log.i(TAG, "No answer for this continuation");
            return protobuf(new byte[0]);
        }
        if (REPLIES_TOKEN.equals(parseToken[0])) {
            String[] split = parseToken[2].split("\\|", 2);
            if (split.length != 2 || !InnertubeEndpoint.isValidVideoId(split[0])) {
                return protobuf(new byte[0]);
            }
            String str3 = split[0];
            String str4 = split[1];
            InnertubeEndpoint.ReplyPage firstRepliesPage = InnertubeEndpoint.firstRepliesPage(str3, str4, config);
            InnertubeEndpoint.Comment findComment = InnertubeEndpoint.findComment(str3, str4, config);
            if (findComment != null) {
                findComment.renderMedia = AppVersion.current().atLeast(15, 33);
            }
            return protobuf(YoutubeiResponses.repliesPage(findComment, firstRepliesPage.comments, System.currentTimeMillis(), str3, !firstRepliesPage.continuation.isEmpty() ? repliesPageToken(str3, str4, firstRepliesPage.continuation) : ""));
        }
        if (REPLIES_PAGE_TOKEN.equals(parseToken[0])) {
            String[] split2 = parseToken[2].split("\\|", 3);
            if (split2.length != 3 || !InnertubeEndpoint.isValidVideoId(split2[0])) {
                return protobuf(new byte[0]);
            }
            try {
                String str5 = new String(Base64.decode(split2[2], SIGN_IN_VERSION), Charset.forName("UTF-8"));
                if (str5.isEmpty()) {
                    return protobuf(new byte[0]);
                }
                InnertubeEndpoint.ReplyPage nextRepliesPage = InnertubeEndpoint.nextRepliesPage(split2[0], split2[1], str5, config);
                return protobuf(YoutubeiResponses.repliesContinuation(nextRepliesPage.comments, (nextRepliesPage.continuation.isEmpty() || nextRepliesPage.continuation.equals(str5)) ? "" : repliesPageToken(split2[0], split2[1], nextRepliesPage.continuation), split2[0]));
            } catch (IllegalArgumentException e) {
                return protobuf(new byte[0]);
            }
        }
        if ("pl".equals(parseToken[0])) {
            String str6 = parseToken[2];
            if (!str6.matches("[A-Za-z0-9_-]+")) {
                return protobuf(new byte[0]);
            }
            try {
                int max = Math.max(0, Math.min(Integer.parseInt(parseToken[1]), 5900));
                return protobuf(YoutubeiResponses.playlistContinuation(str6, PlaylistEndpoint.fetchPlaylist(str6, max + QUEUE_SIZE, config), max, QUEUE_SIZE));
            } catch (NumberFormatException e2) {
                return protobuf(new byte[0]);
            }
        }
        String str7 = parseToken[2];
        if (!str7.matches("UC[A-Za-z0-9_-]{22}")) {
            return protobuf(new byte[0]);
        }
        int i = tokenOffset(parseToken);
        if (COMMUNITY_TOKEN.equals(parseToken[0])) {
            return communityPage(str7, i, config, context);
        }
        if (PLAYLISTS_TOKEN.equals(parseToken[0])) {
            return playlistsPage(str7, i, config, context);
        }
        if (POPULAR_TOKEN.equals(parseToken[0]) || OLDEST_TOKEN.equals(parseToken[0])) {
            return sortedUploadsPage(str7, parseToken[0], i, config, context);
        }
        if (!UPLOADS_TOKEN.equals(parseToken[0])) {
            Log.i(TAG, "No answer for this continuation");
            return protobuf(new byte[0]);
        }
        String str8 = "uploads_" + str7 + "_" + i;
        byte[] cached = cached(context, str8, 1800000L);
        if (cached != null) {
            return protobuf(cached);
        }
        Log.i(TAG, "uploads of " + str7 + " from " + i);
        ChannelEndpoint.Uploads loadUploads = ChannelEndpoint.loadUploads(str7, i + 20, config);
        List<InnertubeEndpoint.Video> slice = slice(loadUploads.videos, i, 20);
        for (InnertubeEndpoint.Video video : slice) {
            if (video.channel.isEmpty()) {
                video.channel = loadUploads.channelName;
            }
            if (video.channelId.isEmpty()) {
                video.channelId = str7;
            }
        }
        String nextToken = nextToken(UPLOADS_TOKEN, i, slice.size(), loadUploads.hasMore || loadUploads.videos.size() > i + slice.size(), str7);
        synchronized (AVATARS) {
            str2 = (String) AVATARS.get(str7);
        }
        byte[] browseVideosContinuation = YoutubeiResponses.browseVideosContinuation(slice, str2, System.currentTimeMillis(), nextToken, null);
        if (!slice.isEmpty()) {
            store(context, str8, browseVideosContinuation);
        }
        if (!nextToken.isEmpty()) {
            PREFETCHERS.execute(new UploadsPrefetch(str7, i + 40, config));
        }
        return protobuf(browseVideosContinuation);
    }

    private static List popular(String str, String str2, int i, Config config) {
        String str3 = str + "|" + str2 + "|" + i;
        synchronized (POPULAR) {
            Object[] objArr = (Object[]) POPULAR.get(str3);
            if (objArr != null && System.currentTimeMillis() - ((Long) objArr[1]).longValue() < POPULAR_MAX_AGE_MS) {
                return (List) objArr[0];
            }
            try {
                List popularVideos = InnertubeEndpoint.popularVideos(str, str2, i, config);
                if (!popularVideos.isEmpty()) {
                    synchronized (POPULAR) {
                        POPULAR.put(str3, new Object[]{popularVideos, Long.valueOf(System.currentTimeMillis())});
                    }
                }
                return popularVideos;
            } catch (Exception e) {
                Log.w(TAG, "Popular videos unavailable (" + str + " " + str2 + "): " + e);
                return new ArrayList();
            }
        }
    }

    public static final class UploadsPrefetch implements Runnable {
        private final String channelId;
        private final Config config;
        private final int needed;

        UploadsPrefetch(String str, int i, Config config) {
            this.channelId = str;
            this.needed = i;
            this.config = config;
        }

        @Override
        public void run() {
            try {
                ChannelEndpoint.loadUploads(this.channelId, this.needed, this.config);
            } catch (Exception e) {
                Log.i(YoutubeiEndpoint.TAG, "Prefetch of uploads of " + this.channelId + " failed: " + e);
            }
        }
    }

    public static final class RelatedPrefetch implements Runnable {
        private final Config config;
        private final int offset;
        private final String videoId;

        RelatedPrefetch(String str, int i, Config config) {
            this.videoId = str;
            this.offset = i;
            this.config = config;
        }

        @Override
        public void run() {
            try {
                InnertubeEndpoint.relatedPage(this.videoId, this.offset, 20, this.config);
            } catch (Exception e) {
                Log.i(YoutubeiEndpoint.TAG, "Prefetch of related videos of " + this.videoId + " failed: " + e);
            }
        }
    }

    public static final class ChannelShortsTask implements Callable {
        private final String channelId;
        private final Config config;

        ChannelShortsTask(String str, Config config) {
            this.channelId = str;
            this.config = config;
        }

        @Override
        public List call() {
            return ChannelEndpoint.loadShorts(this.channelId, 60, this.config);
        }
    }

    public static final class CommunityTask implements Callable {
        private final String channelId;
        private final Config config;

        CommunityTask(String str, Config config) {
            this.channelId = str;
            this.config = config;
        }

        @Override
        public List call() throws Exception {
            return ChannelEndpoint.loadCommunity(this.channelId, YoutubeiEndpoint.COMMUNITY_POSTS, this.config);
        }
    }

    private static ChannelBarProto categoryBar(String str) {
        List arrayList = new ArrayList();
        for (String str2 : TRENDING_CATEGORIES) {
            arrayList.add(new ChannelBarProto.Channel(str, YoutubeiResponses.tr(str2), "http://gdata.youtube.com/proxy/icon/category_" + str2 + ".png", CATEGORY_PARAMS + str2));
        }
        return new ChannelBarProto(arrayList).withTitles();
    }

    public static final class ChannelInfoTask implements Callable {
        private final String channelId;
        private final Config config;

        ChannelInfoTask(String str, Config config) {
            this.channelId = str;
            this.config = config;
        }

        @Override
        public ChannelEndpoint.ChannelInfo call() throws Exception {
            return ChannelEndpoint.fetchChannelInfo(this.channelId, this.config);
        }
    }

    public static final class PlaylistsTask implements Callable {
        private final String channelId;
        private final Config config;

        PlaylistsTask(String str, Config config) {
            this.channelId = str;
            this.config = config;
        }

        @Override
        public ChannelEndpoint.ChannelPlaylists call() throws Exception {
            return ChannelEndpoint.loadPlaylists(this.channelId, 30, this.config);
        }
    }

    private static void preload(Context context, Config config, String str, InnertubeEndpoint.WatchPage watchPage, YoutubeiResponses.Queue queue) {
        if (config.getBool("preload", false)) {
            String str2 = "";
            if (queue != null && queue.next() >= 0) {
                str2 = ((InnertubeEndpoint.Video) queue.videos.get(queue.next())).id;
            } else if (!watchPage.related.isEmpty()) {
                str2 = ((InnertubeEndpoint.Video) watchPage.related.get(0)).id;
            }
            if (!str2.isEmpty()) {
                PREFETCHERS.execute(new WatchPrefetch(str2, config, context));
            }
            String str3 = watchPage.video.channelId;
            if (str3.startsWith("UC")) {
                PREFETCHERS.execute(new UploadsPrefetch(str3, 20, config));
            }
        }
    }

    public static final class WatchPrefetch implements Runnable {
        private static final long SETTLE_MS = 15000;
        private final Config config;
        private final Context context;
        private final String videoId;

        WatchPrefetch(String str, Config config, Context context) {
            this.videoId = str;
            this.config = config;
            this.context = context;
        }

        @Override
        public void run() {
            try {
                Thread.sleep(SETTLE_MS);
                InnertubeEndpoint.watchPage(this.videoId, 20, this.config, this.context);
            } catch (Exception e) {
                Log.i(YoutubeiEndpoint.TAG, "Reading " + this.videoId + " ahead failed: " + e);
            }
        }
    }

    private NanoHTTPD.Response communityPage(String str, int i, Config config, Context context) throws Exception {
        String str2 = "community_" + str + "_" + i;
        byte[] cached = cached(context, str2, 1800000L);
        if (cached != null) {
            return protobuf(cached);
        }
        ChannelEndpoint.Posts communityPage = ChannelEndpoint.communityPage(str, i + COMMUNITY_POSTS, config);
        List arrayList = new ArrayList();
        for (int i2 = i; i2 < communityPage.posts.size() && arrayList.size() < COMMUNITY_POSTS; i2++) {
            arrayList.add((ChannelEndpoint.Post) communityPage.posts.get(i2));
        }
        byte[] communityContinuation = YoutubeiResponses.communityContinuation(arrayList, nextToken(COMMUNITY_TOKEN, i, arrayList.size(), !communityPage.continuation.isEmpty() || communityPage.posts.size() > i + arrayList.size(), str));
        if (!arrayList.isEmpty()) {
            store(context, str2, communityContinuation);
        }
        return protobuf(communityContinuation);
    }

    private NanoHTTPD.Response playlistsPage(String str, int i, Config config, Context context) throws Exception {
        String str2 = "channelplaylists_" + str + "_" + i;
        byte[] cached = cached(context, str2, 1800000L);
        if (cached != null) {
            return protobuf(cached);
        }
        ChannelEndpoint.ChannelPlaylists loadPlaylists = ChannelEndpoint.loadPlaylists(str, i + 20, config);
        List arrayList = new ArrayList();
        for (int i2 = i; i2 < loadPlaylists.playlists.size() && arrayList.size() < 20; i2++) {
            arrayList.add((ChannelEndpoint.PlaylistSummary) loadPlaylists.playlists.get(i2));
        }
        byte[] playlistsContinuation = YoutubeiResponses.playlistsContinuation(arrayList, loadPlaylists.channelName, str, nextToken(PLAYLISTS_TOKEN, i, arrayList.size(), !loadPlaylists.continuation.isEmpty() || loadPlaylists.playlists.size() > i + arrayList.size(), str));
        if (!arrayList.isEmpty()) {
            store(context, str2, playlistsContinuation);
        }
        return protobuf(playlistsContinuation);
    }

    private static List profiledFeed(TasteProfile tasteProfile, String str, Config config, Context context) {
        InnertubeEndpoint.Video video;
        ArrayList<List> arrayList = new ArrayList();
        for (String str2 : tasteProfile.searches(4)) {
            try {
                arrayList.add(InnertubeEndpoint.completeFeedVideos(InnertubeEndpoint.searchPage(str2, 1, 5, config, context).videos));
            } catch (Exception e) {
                Log.i(TAG, "Nothing for " + str2 + " in the home feed: " + e);
            }
        }
        Iterator it = tasteProfile.lastVideos(2).iterator();
        while (it.hasNext()) {
            try {
                arrayList.add(InnertubeEndpoint.relatedPage((String) it.next(), 0, 5, config).videos);
            } catch (Exception e2) {
                Log.i(TAG, "No related videos for the home feed: " + e2);
            }
        }
        for (String str3 : tasteProfile.watchedChannels(2)) {
            try {
                ChannelEndpoint.Uploads loadUploads = ChannelEndpoint.loadUploads(str3, 5, config);
                List<InnertubeEndpoint.Video> slice = slice(loadUploads.videos, 0, 5);
                for (InnertubeEndpoint.Video video2 : slice) {
                    if (video2.channel.isEmpty()) {
                        video2.channel = loadUploads.channelName;
                    }
                    if (video2.channelId.isEmpty()) {
                        video2.channelId = str3;
                    }
                }
                arrayList.add(slice);
            } catch (Exception e3) {
                Log.i(TAG, "No uploads of " + str3 + " for the home feed: " + e3);
            }
        }
        List arrayList2 = new ArrayList();
        HashSet hashSet = new HashSet();
        int i = 0;
        while (arrayList2.size() < 30) {
            boolean z = false;
            for (List list : arrayList) {
                if (i < list.size() && arrayList2.size() < 30 && (video = (InnertubeEndpoint.Video) list.get(i)) != null && !video.id.isEmpty() && hashSet.add(video.id)) {
                    arrayList2.add(video);
                    z = true;
                }
            }
            if (!z) {
                break;
            }
            i++;
        }
        int size = arrayList2.size();
        if (size < 30) {
            try {
                for (InnertubeEndpoint.Video video3 : (Iterable<InnertubeEndpoint.Video>) (Iterable) popular(str, "", 30, config)) {
                    if (arrayList2.size() >= 30) {
                        break;
                    }
                    if (!video3.id.isEmpty() && hashSet.add(video3.id)) {
                        arrayList2.add(video3);
                    }
                }
            } catch (Exception e4) {
                Log.w(TAG, "No chart for the home feed: " + e4);
            }
        }
        Log.i(TAG, "home feed from " + tasteProfile.searchCount() + " searches: " + size + " videos out of " + arrayList.size() + " sources, " + (arrayList2.size() - size) + " from the chart");
        return arrayList2;
    }

    private static byte[] channel(String str, Config config, Context context, long j, int i) throws Exception {
        return channel(str, config, context, j, i, -1);
    }

    private static byte[] channel(String str, Config config, Context context, long j, int i, int i2) throws Exception {
        ChannelEndpoint.Uploads loadUploads;
        ChannelEndpoint.ChannelInfo channelInfo;
        String str2;
        boolean z = i >= SIGN_IN_VERSION;
        AccountActions.refreshSubscriptions(config);
        String str3 = "channel_" + str + (!z ? "" : "_c") + (!AppVersion.current().hasModernLayoutFamily() ? "" : "_v16m1") + (i2 < 0 ? "" : "_sort" + i2) + "_sh" + config.getString("channel_shorts_layout", "grid") + (!YouTubeAuth.signedIn() ? "" : "_s" + AccountActions.subscriptionsVersion());
        byte[] cached = cached(context, str3, 1800000L);
        if (cached != null) {
            return cached;
        }
        Future submit = LOADERS.submit(new ChannelInfoTask(str, config));
        Future submit2 = LOADERS.submit(new PlaylistsTask(str, config));
        Future submit3 = !z ? null : LOADERS.submit(new CommunityTask(str, config));
        Future submit4 = !AppVersion.current().atLeast(15, 33) ? null : LOADERS.submit(new ChannelShortsTask(str, config));
        if (i2 > 0) {
            loadUploads = ChannelEndpoint.loadSortedUploads(str, i2, 30, config);
        } else {
            loadUploads = ChannelEndpoint.loadUploads(str, 30, config);
        }
        ChannelEndpoint.Uploads uploads = loadUploads;
        try {
            channelInfo = (ChannelEndpoint.ChannelInfo) submit.get(15L, TimeUnit.SECONDS);
        } catch (Exception e) {
            Log.w(TAG, "Channel header unavailable for " + str + ": " + e);
            channelInfo = new ChannelEndpoint.ChannelInfo();
            channelInfo.id = str;
        }
        if (channelInfo.id.isEmpty()) {
            channelInfo.id = str;
        }
        if (channelInfo.name.isEmpty()) {
            channelInfo.name = uploads.channelName;
        }
        List arrayList = new ArrayList();
        try {
            arrayList = ((ChannelEndpoint.ChannelPlaylists) submit2.get(15L, TimeUnit.SECONDS)).playlists;
        } catch (Exception e2) {
            Log.w(TAG, "Channel playlists unavailable for " + str + ": " + e2);
        }
        for (InnertubeEndpoint.Video video : (Iterable<InnertubeEndpoint.Video>) (Iterable) uploads.videos) {
            if (video.channel.isEmpty()) {
                video.channel = channelInfo.name;
            }
            if (video.channelId.isEmpty()) {
                video.channelId = channelInfo.id;
            }
        }
        synchronized (AVATARS) {
            if (!channelInfo.avatar.isEmpty()) {
                AVATARS.put(str, channelInfo.avatar);
            }
        }
        boolean z2 = uploads.hasMore || uploads.videos.size() >= 30;
        if (i2 != 1) {
            str2 = i2 != 2 ? UPLOADS_TOKEN : OLDEST_TOKEN;
        } else {
            str2 = POPULAR_TOKEN;
        }
        String nextToken = nextToken(str2, 0, uploads.videos.size(), z2, str);
        List arrayList2 = new ArrayList();
        if (submit3 != null) {
            try {
                arrayList2 = (List) submit3.get(10L, TimeUnit.SECONDS);
            } catch (Exception e3) {
                Log.w(TAG, "Channel posts unavailable for " + str + ": " + e3);
            }
        }
        List arrayList3 = new ArrayList();
        boolean z3 = false;
        if (submit4 != null) {
            try {
                arrayList3 = (List) submit4.get(12L, TimeUnit.SECONDS);
            } catch (Exception e4) {
                Log.w(TAG, "Channel Shorts unavailable for " + str + ": " + e4);
                z3 = true;
            }
        }
        String nextToken2 = !arrayList2.isEmpty() ? nextToken(COMMUNITY_TOKEN, 0, arrayList2.size(), true, str) : "";
        String nextToken3 = !arrayList.isEmpty() ? nextToken(PLAYLISTS_TOKEN, 0, arrayList.size(), true, str) : "";
        if (YouTubeAuth.signedIn()) {
            ownChannel(config);
        }
        byte[] channel = YoutubeiResponses.channel(channelInfo, uploads.videos, arrayList, j, nextToken, arrayList2, i, nextToken2, nextToken3, i2, arrayList3);
        if (!uploads.videos.isEmpty() && !z3) {
            store(context, str3, channel);
        }
        return channel;
    }

    private NanoHTTPD.Response next(BareAndroidRequestProto.Root root, byte[] bArr, NanoHTTPD.IHTTPSession iHTTPSession, Config config, Context context) throws Exception {
        String str;
        String nextContinuation = !root.getNextContinuation().isEmpty() ? root.getNextContinuation() : root.getContinuation();
        if (nextContinuation.startsWith("vtprc:shorts:")) {
            String substring = nextContinuation.substring("vtprc:shorts:".length());
            List arrayList = new ArrayList();
            try {
                if (InnertubeEndpoint.isValidVideoId(substring)) {
                    arrayList = InnertubeEndpoint.onlyShorts(InnertubeEndpoint.watchPage(substring, 40, config, context).related);
                }
            } catch (Exception e) {
                Log.i(TAG, "Related Shorts unavailable: " + e);
            }
            if (arrayList.isEmpty()) {
                arrayList = InnertubeEndpoint.onlyShorts(InnertubeEndpoint.recentShorts(config));
            }
            fillRelatedAvatars(arrayList, config);
            return protobuf(YoutubeiResponses.relatedChipContinuation(arrayList, System.currentTimeMillis()));
        }
        if (nextContinuation.startsWith("vtprc:")) {
            List chipFeed = InnertubeEndpoint.chipFeed("next", nextContinuation.substring("vtprc:".length()), 20, config, null);
            fillRelatedAvatars(chipFeed, config);
            return protobuf(YoutubeiResponses.relatedChipContinuation(chipFeed, System.currentTimeMillis()));
        }
        if (!nextContinuation.isEmpty()) {
            String[] parseToken = parseToken(nextContinuation);
            if (parseToken != null && EMPTY_TOKEN.equals(parseToken[0])) {
                return protobuf(YoutubeiResponses.commentsSection(new ArrayList(), System.currentTimeMillis(), "", null, false, parseToken[2]));
            }
            if (parseToken != null && REPLIES_TOKEN.equals(parseToken[0])) {
                String[] split = parseToken[2].split("\\|", 2);
                if (split.length != 2 || !InnertubeEndpoint.isValidVideoId(split[0])) {
                    return protobuf(new byte[0]);
                }
                String str2 = split[0];
                String str3 = split[1];
                if (commentsReloadPending(str2) && YouTubeAuth.signedIn()) {
                    ownChannel(config);
                }
                InnertubeEndpoint.ReplyPage firstRepliesPage = InnertubeEndpoint.firstRepliesPage(str2, str3, config);
                InnertubeEndpoint.Comment findComment = InnertubeEndpoint.findComment(str2, str3, config);
                if (findComment != null) {
                    findComment.renderMedia = AppVersion.current().atLeast(15, 33);
                }
                return protobuf(YoutubeiResponses.repliesPage(findComment, firstRepliesPage.comments, System.currentTimeMillis(), str2, !firstRepliesPage.continuation.isEmpty() ? repliesPageToken(str2, str3, firstRepliesPage.continuation) : ""));
            }
            if (parseToken != null && REPLIES_PAGE_TOKEN.equals(parseToken[0])) {
                String[] split2 = parseToken[2].split("\\|", 3);
                if (split2.length != 3 || !InnertubeEndpoint.isValidVideoId(split2[0])) {
                    return protobuf(new byte[0]);
                }
                try {
                    String str4 = new String(Base64.decode(split2[2], SIGN_IN_VERSION), Charset.forName("UTF-8"));
                    if (str4.isEmpty()) {
                        return protobuf(new byte[0]);
                    }
                    InnertubeEndpoint.ReplyPage nextRepliesPage = InnertubeEndpoint.nextRepliesPage(split2[0], split2[1], str4, config);
                    return protobuf(YoutubeiResponses.repliesContinuation(nextRepliesPage.comments, (nextRepliesPage.continuation.isEmpty() || nextRepliesPage.continuation.equals(str4)) ? "" : repliesPageToken(split2[0], split2[1], nextRepliesPage.continuation), split2[0]));
                } catch (IllegalArgumentException e2) {
                    return protobuf(new byte[0]);
                }
            }
            if (parseToken != null && (COMMENTS_TOKEN.equals(parseToken[0]) || NEWEST_COMMENTS_TOKEN.equals(parseToken[0]) || TOP_COMMENTS_SORT_TOKEN.equals(parseToken[0]) || SECTION_COMMENTS_TOKEN.equals(parseToken[0]))) {
                return commentsContinuation(parseToken, config, context);
            }
            return relatedContinuation(nextContinuation, config, context);
        }
        String browseId = root.getBrowseId();
        if (!InnertubeEndpoint.isValidVideoId(browseId)) {
            Log.i(TAG, "next request without a video id");
            return protobuf(new byte[0]);
        }
        long commentsReloadEpoch = commentsReloadEpoch(browseId);
        int clientMajorVersion = clientMajorVersion(root, iHTTPSession);
        boolean z = clientMajorVersion >= 12;
        boolean z2 = z && config.getBool("show_comments", true);
        boolean z3 = z2 && AppVersion.current().atLeast(15, 33);
        String str5 = "";
        int i = 0;
        try {
            AndroidNextRequestProto.Root parseFrom = AndroidNextRequestProto.Root.parseFrom(bArr);
            str5 = parseFrom.getPlaylistId();
            i = parseFrom.getPlaylistIndex();
        } catch (IOException e3) {
            Log.i(TAG, "next request without playlist fields: " + e3);
        }
        String str6 = "next_" + browseId + "_rc66" + (!z ? "" : "_v12") + (!z2 ? "" : "_c3") + (clientMajorVersion < 14 ? "" : "_v14") + (!AppVersion.current().hasNewPivotIcons() ? !AppVersion.current().hasNativeDownload() ? "" : "_v15" : "_v16m3") + (clientMajorVersion < 17 ? "" : "_v17z2") + (!AppVersion.current().hasWideVideoCards() ? "" : "_w1") + ((config != null && config.getBool("new_layout", false)) ? "_nl" : "") + (!z3 ? "_ci0" : "_ci1") + (!str5.isEmpty() ? "_" + str5 + "_" + i : "");
        AccountActions.refreshSubscriptions(config);
        if (YouTubeAuth.signedIn()) {
            str6 = str6 + "_s" + AccountActions.subscriptionsVersion() + "_r" + AccountActions.ratingsVersion();
        }
        byte[] cached = cached(context, str6, 600000L);
        if (cached != null) {
            return protobuf(cached);
        }
        Future submit = !z2 ? null : LOADERS.submit(new CommentsTask(browseId, 20, config));
        InnertubeEndpoint.WatchPage watchPage = InnertubeEndpoint.watchPage(browseId, 20, config, context);
        TasteProfile.get(context).rememberWatch(browseId, watchPage.video.channelId);
        List arrayList2 = new ArrayList();
        if (submit != null) {
            try {
                arrayList2 = (List) submit.get(4L, TimeUnit.SECONDS);
            } catch (Exception e4) {
                Log.i(TAG, "Comments of " + browseId + " were not ready: " + e4);
            }
        }
        String nextToken = !z2 ? nextToken(RELATED_TOKEN, 0, watchPage.related.size(), true, browseId) : "";
        boolean z4 = clientMajorVersion >= 12;
        boolean z5 = z2 && arrayList2.isEmpty() && !InnertubeEndpoint.commentsMessage(browseId).isEmpty();
        if (z2 && !z5) {
            str = continuationToken(!z4 ? COMMENTS_TOKEN : SECTION_COMMENTS_TOKEN, arrayList2.size(), browseId);
        } else {
            str = "";
        }
        String str7 = str;
        YoutubeiResponses.Queue queue = queue(browseId, str5, i, config);
        if (YouTubeAuth.signedIn()) {
            ownChannel(config);
        }
        fillRelatedAvatars(watchPage.related, config);
        byte[] next = YoutubeiResponses.next(watchPage, System.currentTimeMillis(), clientMajorVersion, nextToken, str7, arrayList2, queue, config);
        preload(context, config, browseId, watchPage, queue);
        if (!watchPage.video.title.isEmpty()) {
            storeForVideo(context, str6, next, browseId, commentsReloadEpoch, false);
        }
        return protobuf(next);
    }

    private static YoutubeiResponses.Queue queue(String str, String str2, int i, Config config) {
        if (str2.isEmpty() || !str2.matches("[A-Za-z0-9_-]{2,60}") || str2.startsWith("RD")) {
            return null;
        }
        try {
            PlaylistEndpoint.Playlist fetchPlaylist = PlaylistEndpoint.fetchPlaylist(str2, QUEUE_SIZE, config);
            YoutubeiResponses.Queue queue = new YoutubeiResponses.Queue();
            queue.playlistId = str2;
            queue.title = fetchPlaylist.title;
            queue.author = fetchPlaylist.author;
            queue.total = Math.max(fetchPlaylist.total, fetchPlaylist.videos.size());
            queue.videos.addAll(fetchPlaylist.videos);
            queue.index = (i >= 0 && i < queue.videos.size() && str.equals(((InnertubeEndpoint.Video) queue.videos.get(i)).id)) ? i : -1;
            if (queue.index < 0) {
                int i2 = 0;
                while (true) {
                    if (i2 >= queue.videos.size()) {
                        break;
                    }
                    if (!str.equals(((InnertubeEndpoint.Video) queue.videos.get(i2)).id)) {
                        i2++;
                    } else {
                        queue.index = i2;
                        break;
                    }
                }
            }
            if (queue.index >= 0) {
                return queue;
            }
            return null;
        } catch (Exception e) {
            Log.w(TAG, "No queue for " + str2 + ": " + e);
            return null;
        }
    }

    private NanoHTTPD.Response commentsContinuation(String[] strArr, Config config, Context context) throws Exception {
        String str;
        byte[] commentsContinuation;
        String str2 = strArr[2];
        if (!InnertubeEndpoint.isValidVideoId(str2)) {
            return protobuf(new byte[0]);
        }
        long commentsReloadEpoch = commentsReloadEpoch(str2);
        boolean z = commentsReloadEpoch != 0;
        int i = !z ? tokenOffset(strArr) : 0;
        boolean equals = NEWEST_COMMENTS_TOKEN.equals(strArr[0]);
        String str3 = "comments_v2_" + str2 + "_" + i + "_" + strArr[0] + (!YouTubeAuth.signedIn() ? "" : "_a") + (!AppVersion.current().atLeast(15, 33) ? "_filenames" : "_images");
        byte[] cached = !z ? cached(context, str3, PROFILE_MAX_AGE_MS) : null;
        if (cached != null) {
            return protobuf(cached);
        }
        if (YouTubeAuth.signedIn()) {
            ownChannel(config);
        }
        Log.i(TAG, "comments of " + str2 + " from " + i + (!z ? "" : " (full reload after comment write)"));
        List comments = InnertubeEndpoint.comments(str2, i + 20, config, equals);
        List arrayList = new ArrayList();
        for (int i2 = i; i2 < comments.size() && arrayList.size() < 20; i2++) {
            arrayList.add((InnertubeEndpoint.Comment) comments.get(i2));
        }
        boolean hasMoreComments = InnertubeEndpoint.hasMoreComments(str2, i + arrayList.size(), equals);
        boolean z2 = !COMMENTS_TOKEN.equals(strArr[0]);
        if (equals) {
            str = NEWEST_COMMENTS_TOKEN;
        } else {
            str = !z2 ? COMMENTS_TOKEN : SECTION_COMMENTS_TOKEN;
        }
        String nextToken = nextToken(str, i, arrayList.size(), hasMoreComments, str2);
        boolean z3 = z || (i == 0 && (NEWEST_COMMENTS_TOKEN.equals(strArr[0]) || TOP_COMMENTS_SORT_TOKEN.equals(strArr[0])));
        if (z3 && AppVersion.current().major >= 15) {
            commentsContinuation = YoutubeiResponses.commentsPanelReload(arrayList, System.currentTimeMillis(), nextToken, equals, str2);
        } else if (z2) {
            commentsContinuation = YoutubeiResponses.commentsSection(arrayList, System.currentTimeMillis(), nextToken, !z3 ? null : str2, equals, str2);
        } else {
            commentsContinuation = YoutubeiResponses.commentsContinuation(arrayList, System.currentTimeMillis(), nextToken, str2);
        }
        byte[] bArr = commentsContinuation;
        if (arrayList.isEmpty() && i == 0 && nextToken.isEmpty() && YoutubeiResponses.hasZeroState() && InnertubeEndpoint.commentsMessage(str2).isEmpty()) {
            bArr = YoutubeiResponses.commentsZeroState(z3, z2, str2, equals);
        }
        if (!arrayList.isEmpty() || commentsReloadEpoch != 0) {
            storeForVideo(context, str3, bArr, str2, commentsReloadEpoch, true);
        }
        if (!nextToken.isEmpty()) {
            PREFETCHERS.execute(new CommentsPrefetch(str2, i + arrayList.size() + 20, equals, config));
        }
        return protobuf(bArr);
    }

    public static final class CommentsPrefetch implements Runnable {
        private final Config config;
        private final int limit;
        private final boolean newest;
        private final String videoId;

        CommentsPrefetch(String str, int i, boolean z, Config config) {
            this.videoId = str;
            this.limit = i;
            this.newest = z;
            this.config = config;
        }

        @Override
        public void run() {
            try {
                InnertubeEndpoint.comments(this.videoId, this.limit, this.config, this.newest);
            } catch (Exception e) {
                Log.i(YoutubeiEndpoint.TAG, "Prefetch of comments of " + this.videoId + " failed: " + e);
            }
        }
    }

    public static final class CommentsTask implements Callable {
        private final Config config;
        private final int limit;
        private final String videoId;

        CommentsTask(String str, int i, Config config) {
            this.videoId = str;
            this.limit = i;
            this.config = config;
        }

        @Override
        public List call() {
            List arrayList;
            try {
                arrayList = InnertubeEndpoint.comments(this.videoId, this.limit, this.config);
            } catch (Exception e) {
                arrayList = new ArrayList();
            }
            if (arrayList.isEmpty()) {
                InnertubeEndpoint.checkCommentsOff(this.videoId, this.config);
            }
            return arrayList;
        }
    }

    private NanoHTTPD.Response relatedContinuation(String str, Config config, Context context) throws Exception {
        String[] parseToken = parseToken(str);
        if (parseToken == null || !RELATED_TOKEN.equals(parseToken[0]) || !InnertubeEndpoint.isValidVideoId(parseToken[2])) {
            Log.i(TAG, "No answer for this next continuation");
            return protobuf(new byte[0]);
        }
        String str2 = parseToken[2];
        int i = tokenOffset(parseToken);
        String str3 = "related_" + str2 + "_" + i + (!AppVersion.current().hasWideVideoCards() ? "" : "_w1");
        byte[] cached = cached(context, str3, PROFILE_MAX_AGE_MS);
        if (cached != null) {
            return protobuf(cached);
        }
        Log.i(TAG, "related videos of " + str2 + " from " + i);
        InnertubeEndpoint.RelatedPage relatedPage = InnertubeEndpoint.relatedPage(str2, i, 20, config);
        String nextToken = nextToken(RELATED_TOKEN, i, relatedPage.videos.size(), relatedPage.hasMore, str2);
        fillRelatedAvatars(relatedPage.videos, config);
        byte[] relatedContinuation = YoutubeiResponses.relatedContinuation(relatedPage.videos, System.currentTimeMillis(), nextToken);
        if (!relatedPage.videos.isEmpty()) {
            store(context, str3, relatedContinuation);
        }
        if (!nextToken.isEmpty()) {
            PREFETCHERS.execute(new RelatedPrefetch(str2, i + relatedPage.videos.size(), config));
        }
        return protobuf(relatedContinuation);
    }

    private NanoHTTPD.Response reelItemWatch(byte[] bArr, NanoHTTPD.IHTTPSession iHTTPSession, Config config, Context context) throws Exception {
        int readTag;
        BareAndroidRequestProto.Root root = null;
        byte[] bArr2 = null;
        ProtoReader protoReader = new ProtoReader(bArr, 0, bArr.length);
        while (root == null && protoReader.hasMore() && (readTag = protoReader.readTag()) != 0) {
            if ((readTag & 7) == 2 && (readTag >>> 3) == 1) {
                bArr2 = protoReader.readBytes();
            } else if ((readTag & 7) != 2) {
                protoReader.skip(readTag);
            } else {
                try {
                    BareAndroidRequestProto.Root parseFrom = BareAndroidRequestProto.Root.parseFrom(protoReader.readBytes());
                    if (InnertubeEndpoint.isValidVideoId(parseFrom.getBrowseId())) {
                        root = parseFrom;
                    }
                } catch (IOException e) {
                }
            }
        }
        if (root == null) {
            Log.i(TAG, "reel_item_watch without a video id");
            return protobuf(new byte[0]);
        }
        ProtoWriter protoWriter = new ProtoWriter();
        if (bArr2 != null) {
            protoWriter.writeBytes(1, bArr2);
        }
        protoWriter.writeString(2, root.getBrowseId());
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        byteArrayOutputStream.write(Modern.player(iHTTPSession, protoWriter.toByteArray()));
        byteArrayOutputStream.write(WatchReporter.tracking(root.getBrowseId(), WatchReporter.wanted(config)));
        InnertubeEndpoint.WatchPage watchPage = new InnertubeEndpoint.WatchPage();
        try {
            watchPage = InnertubeEndpoint.watchPage(root.getBrowseId(), 20, config, context);
        } catch (Exception e2) {
            Log.i(TAG, "No Short details: " + e2);
        }
        List arrayList = new ArrayList();
        if (AppVersion.current().hasShortsPivot() || YoutubeiResponses.fullReelButtons()) {
            try {
                arrayList = InnertubeEndpoint.comments(root.getBrowseId(), 20, config);
            } catch (Exception e3) {
                Log.i(TAG, "No Short comments: " + e3);
            }
        }
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(3, bytesField(139970731, YoutubeiResponses.reelOverlay(watchPage, root.getBrowseId(), arrayList)));
        protoWriter2.writeBytes(4, byteArrayOutputStream.toByteArray());
        protoWriter2.writeInt32(7, 1);
        String[] around = ShortsFeed.around(root.getBrowseId(), config);
        if (around[1] != null) {
            protoWriter2.writeBytes(5, reelCommand(around[1]));
        }
        if (around[0] != null) {
            protoWriter2.writeBytes(6, reelCommand(around[0]));
        }
        ProtoWriter protoWriter3 = new ProtoWriter();
        protoWriter3.writeString(1, root.getBrowseId());
        protoWriter3.writeInt32(12, 2);
        protoWriter3.writeString(13, "reel:" + root.getBrowseId());
        protoWriter2.writeBytes(13, bytesField(139608561, protoWriter3.toByteArray()));
        return protobuf(protoWriter2.toByteArray());
    }

    private NanoHTTPD.Response reelWatchSequence(byte[] bArr, Config config, Context context) {
        Matcher matcher = Pattern.compile("reel:([A-Za-z0-9_-]{11})").matcher(new String(bArr, Charset.forName("ISO-8859-1")));
        ProtoWriter protoWriter = new ProtoWriter();
        if (!matcher.find()) {
            Log.i(TAG, "reel_watch_sequence without our params");
            return protobuf(new byte[0]);
        }
        Iterator it = ShortsFeed.after(matcher.group(1), config).iterator();
        while (it.hasNext()) {
            protoWriter.writeBytes(2, bytesField(1, reelCommand((String) it.next())));
        }
        return protobuf(protoWriter.toByteArray());
    }

    private static byte[] reelCommand(String str) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeString(1, str);
        return bytesField(139608561, protoWriter.toByteArray());
    }

    private static long numberOf(JSONObject jSONObject, String str, long j) {
        Object opt = jSONObject.opt(str);
        if (opt instanceof Number) {
            return ((Number) opt).longValue();
        }
        if (opt instanceof String) {
            try {
                return Long.parseLong(((String) opt).trim());
            } catch (NumberFormatException e) {
                return j;
            }
        }
        return j;
    }

    private static List historyMatches(String str, Config config) {
        List arrayList = new ArrayList();
        String[] split = str.toLowerCase(Locale.getDefault()).split("\\s+");
        for (InnertubeEndpoint.Video video : (Iterable<InnertubeEndpoint.Video>) (Iterable) InnertubeEndpoint.watchHistory(40, config)) {
            String lowerCase = video.title.toLowerCase(Locale.getDefault());
            boolean z = true;
            for (String str2 : split) {
                z &= lowerCase.contains(str2);
            }
            if (z) {
                arrayList.add(video);
            }
        }
        return arrayList;
    }

    private NanoHTTPD.Response search(byte[] bArr, Config config, Context context) throws Exception {
        String trim;
        int max;
        String nextToken;
        byte[] searchContinuation;
        try {
            AndroidSearchRequestProto.Root parseFrom = AndroidSearchRequestProto.Root.parseFrom(bArr);
            String[] parseToken = parseToken(parseFrom.getContinuation());
            boolean z = parseToken != null && SEARCH_TOKEN.equals(parseToken[0]);
            boolean z2 = false;
            if (z) {
                trim = parseToken[2];
                max = tokenOffset(parseToken);
                if (trim.startsWith("vtshorts:")) {
                    z2 = true;
                    trim = trim.substring("vtshorts:".length());
                }
            } else {
                if (!parseFrom.getContinuation().isEmpty()) {
                    Log.i(TAG, "No answer for this search continuation");
                    return protobuf(new byte[0]);
                }
                trim = parseFrom.getQuery().trim();
                if (trim.isEmpty()) {
                    Log.i(TAG, "search request without a query");
                    return protobuf(YoutubeiResponses.search(new ArrayList(), new ArrayList(), new ArrayList(), System.currentTimeMillis(), ""));
                }
                if (new String(bArr, "ISO-8859-1").contains("dnRoaXN0b3J5")) {
                    return protobuf(YoutubeiResponses.search(historyMatches(trim, config), new ArrayList(), new ArrayList(), System.currentTimeMillis(), ""));
                }
                z2 = new String(bArr, "ISO-8859-1").contains("dnRzaG9ydHM=");
                max = (parseFrom.hasParams() && !z2) ? Math.max(0, parseFrom.getParams().getIndex()) : 0;
                TasteProfile.get(context).rememberSearch(trim);
            }
            boolean z3 = !z && AppVersion.current().atLeast(15, 33) && AppVersion.current().hasWideVideoCards();
            String str = "search_" + trim + "_" + max + (!z ? "" : "_more") + (!AppVersion.current().hasWideVideoCards() ? "" : "_w3") + (!z2 ? "" : "_shorts") + (!z3 ? "" : "_chips");
            byte[] cached = cached(context, str, 1800000L);
            if (cached != null) {
                return protobuf(cached);
            }
            InnertubeEndpoint.SearchPage searchPage = InnertubeEndpoint.searchPage(!z2 ? trim : trim + " #shorts", max + 1, 20, config, context);
            List completeFeedVideos = InnertubeEndpoint.completeFeedVideos(searchPage.videos);
            if (z2) {
                completeFeedVideos = InnertubeEndpoint.onlyShorts(completeFeedVideos);
            }
            if (searchPage.videos.isEmpty()) {
                nextToken = "";
            } else {
                nextToken = nextToken(SEARCH_TOKEN, max, searchPage.videos.size(), searchPage.hasMore, !z2 ? trim : "vtshorts:" + trim);
            }
            String str2 = nextToken;
            long currentTimeMillis = System.currentTimeMillis();
            try {
                if (z3) {
                    YoutubeiResponses.SEARCH_CHIP_ROW.set(YoutubeiResponses.searchChipRow(trim, z2));
                }
                if (z) {
                    searchContinuation = YoutubeiResponses.searchContinuation(completeFeedVideos, currentTimeMillis, str2);
                } else {
                    searchContinuation = YoutubeiResponses.search(completeFeedVideos,
                            z2 ? new ArrayList() : searchPage.channels,
                            z2 ? new ArrayList() : searchPage.playlists, currentTimeMillis, str2);
                }
            } finally {
                YoutubeiResponses.SEARCH_CHIP_ROW.remove();
            }
            byte[] bArr2 = searchContinuation;
            if (!completeFeedVideos.isEmpty()) {
                store(context, str, bArr2);
            }
            return protobuf(bArr2);
        } catch (IOException e) {
            Log.w(TAG, "Unreadable search request (" + bArr.length + " bytes): " + e);
            return protobuf(new byte[0]);
        }
    }

    private NanoHTTPD.Response resolveUrl(String str, Config config) throws IOException {
        byte[] resolveSearch;
        if (str.isEmpty()) {
            Log.i(TAG, "resolve_url request without a URL");
            return protobuf(YoutubeiResponses.resolveBrowse("FEwhat_to_watch"));
        }
        String replaceFirst = str.replaceFirst("^[a-z]+://[^/]+", "");
        if (isNotificationsId(replaceFirst)) {
            return protobuf(YoutubeiResponses.resolveBrowse("FEnotifications_inbox"));
        }
        String queryParameter = queryParameter(replaceFirst, "v");
        if (queryParameter.isEmpty()) {
            Matcher matcher = Pattern.compile("(?:youtu\\.be/|/shorts/|/embed/|/v/)([A-Za-z0-9_-]{11})").matcher(str);
            if (matcher.find()) {
                queryParameter = matcher.group(1);
            }
        }
        if (InnertubeEndpoint.isValidVideoId(queryParameter)) {
            return protobuf(YoutubeiResponses.resolveVideo(queryParameter));
        }
        String queryParameter2 = queryParameter(replaceFirst, "list");
        if (!queryParameter2.isEmpty()) {
            return protobuf(YoutubeiResponses.resolveBrowse("VL" + queryParameter2));
        }
        String queryParameter3 = queryParameter(replaceFirst, "search_query");
        if (!queryParameter3.isEmpty()) {
            return protobuf(YoutubeiResponses.resolveSearch(queryParameter3));
        }
        Matcher matcher2 = Pattern.compile("^/(?:channel/(UC[A-Za-z0-9_-]{22})|(?:user|c)/([^/?#]+)|(@[^/?#]+))").matcher(replaceFirst);
        if (matcher2.find()) {
            if (matcher2.group(1) != null) {
                return protobuf(YoutubeiResponses.resolveBrowse(matcher2.group(1)));
            }
            String decode = URLDecoder.decode(matcher2.group(2) == null ? matcher2.group(3) : matcher2.group(2), "UTF-8");
            String resolveChannelId = ChannelEndpoint.resolveChannelId(decode, config);
            if (resolveChannelId.matches("UC[A-Za-z0-9_-]{22}")) {
                resolveSearch = YoutubeiResponses.resolveBrowse(resolveChannelId);
            } else {
                resolveSearch = YoutubeiResponses.resolveSearch(!decode.startsWith("@") ? decode : decode.substring(1));
            }
            return protobuf(resolveSearch);
        }
        return protobuf(YoutubeiResponses.resolveBrowse("FEwhat_to_watch"));
    }

    static boolean isNotificationsId(String str) {
        if (str == null) {
            return false;
        }
        String lowerCase = str.toLowerCase(Locale.US);
        return lowerCase.contains("notification") || lowerCase.equals("feactivity") || lowerCase.startsWith("feactivity");
    }

    private static String queryParameter(String str, String str2) {
        int indexOf = str.indexOf(63);
        if (indexOf < 0) {
            return "";
        }
        for (String str3 : str.substring(indexOf + 1).split("[&#]")) {
            int indexOf2 = str3.indexOf(61);
            if (indexOf2 > 0 && str2.equals(str3.substring(0, indexOf2))) {
                try {
                    return URLDecoder.decode(str3.substring(indexOf2 + 1), "UTF-8");
                } catch (Exception e) {
                    return "";
                }
            }
        }
        return "";
    }

    private static NanoHTTPD.Response config(NanoHTTPD.IHTTPSession iHTTPSession) throws Exception {
        String str = (String) iHTTPSession.getHeaders().get("x-goog-visitor-id");
        if (str == null || str.isEmpty()) {
            str = "127.0.0.1";
        }
        AppVersion current = AppVersion.current();
        if (current.major == 1) {
            return protobuf(new byte[0]);
        }
        boolean thinIcons = Modern.thinIcons(current, Config.peek());
        String str2 = current.hasNewPivotIcons() ? !thinIcons ? FILLED_ICONS : THIN_ICONS : "";
        String str3 = (current.hasNewPivotIcons() && !thinIcons) ? FILLED_HASH : COLD_HASH;
        boolean z = current.major >= 16;
        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "application/json", new JSONObject().put("responseContext", new JSONObject().put("globalConfigGroup", new JSONObject().put("coldConfigData", str2).put("hotConfigData", !z ? "" : tapToPauseHotConfig()).put("coldHashData", str3).put("hotHashData", !z ? str3 : HOT_HASH)).put("visitorData", str)).toString());
    }

    private static String tapToPauseHotConfig() {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeInt32(23, 1);
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(210561608, protoWriter.toByteArray());
        return Base64.encodeToString(protoWriter2.toByteArray(), SIGN_IN_VERSION);
    }

    private static NanoHTTPD.Response withTapToPause(NanoHTTPD.Response response) throws IOException {
        AppVersion current = AppVersion.current();
        if (current.major < 16) {
            return response;
        }
        ProtoWriter protoWriter = new ProtoWriter();
        if (current.hasNewPivotIcons()) {
            boolean thinIcons = Modern.thinIcons(current, Config.peek());
            protoWriter.writeString(1, !thinIcons ? FILLED_ICONS : THIN_ICONS);
            protoWriter.writeString(5, !thinIcons ? FILLED_HASH : COLD_HASH);
        }
        protoWriter.writeString(3, tapToPauseHotConfig());
        protoWriter.writeString(4, HOT_HASH);
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(16, protoWriter.toByteArray());
        ProtoWriter protoWriter3 = new ProtoWriter();
        protoWriter3.writeBytes(1, protoWriter2.toByteArray());
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        InputStream data = response.getData();
        byte[] bArr = new byte[8192];
        while (true) {
            int read = data.read(bArr);
            if (read <= 0) {
                byteArrayOutputStream.write(protoWriter3.toByteArray());
                return protobuf(byteArrayOutputStream.toByteArray());
            }
            byteArrayOutputStream.write(bArr, 0, read);
        }
    }

    private static int guideVersion(byte[] bArr, NanoHTTPD.IHTTPSession iHTTPSession) {
        return appVersion(bArr, iHTTPSession).major;
    }

    private static AppVersion appVersion(byte[] bArr, NanoHTTPD.IHTTPSession iHTTPSession) {
        BareAndroidRequestProto.Root root = new BareAndroidRequestProto.Root();
        try {
            root = BareAndroidRequestProto.Root.parseFrom(bArr);
        } catch (IOException e) {
            Log.i(TAG, "Request without a readable context: " + e);
        }
        return clientVersion(root, iHTTPSession);
    }

    private static int clientMajorVersion(BareAndroidRequestProto.Root root, NanoHTTPD.IHTTPSession iHTTPSession) {
        return clientVersion(root, iHTTPSession).major;
    }

    private static AppVersion clientVersion(BareAndroidRequestProto.Root root, NanoHTTPD.IHTTPSession iHTTPSession) {
        String str;
        String str2;
        String str3 = "";
        if (root.getContextCount() > 0 && root.getContext(0).getClientCount() > 0) {
            str3 = root.getContext(0).getClient(0).getClientVersion();
        }
        if (str3.isEmpty() && (str2 = (String) iHTTPSession.getHeaders().get("x-youtube-client-version")) != null) {
            str3 = str2;
        }
        if (str3.isEmpty() && (str = (String) iHTTPSession.getHeaders().get("user-agent")) != null) {
            Matcher matcher = Pattern.compile("youtube/(\\d+\\.\\d+(?:\\.\\d+)?)", 2).matcher(str);
            if (matcher.find()) {
                str3 = matcher.group(1);
            }
        }
        if (str3.isEmpty()) {
            str3 = !lastClientVersion.isEmpty() ? lastClientVersion : "17.03";
        } else {
            lastClientVersion = str3;
        }
        return AppVersion.parse(str3);
    }

    private static String requestRegion(BareAndroidRequestProto.Root root) {
        if (root.getContextCount() > 0 && root.getContext(0).getClientCount() > 0) {
            String gl = root.getContext(0).getClient(0).getGl();
            if (gl.matches("[A-Za-z]{2}")) {
                return gl.toUpperCase(Locale.US);
            }
            return null;
        }
        return null;
    }

    private static byte[] readBody(NanoHTTPD.IHTTPSession iHTTPSession) throws IOException {
        int i;
        String str = (String) iHTTPSession.getHeaders().get("content-length");
        if (str != null) {
            try {
                i = Integer.parseInt(str.trim());
            } catch (NumberFormatException e) {
                throw new IOException("Bad Content-Length: " + str);
            }
        } else {
            i = 0;
        }
        int i2 = i;
        if (i2 < 0 || i2 > MAX_BODY) {
            throw new IOException("Request body too large: " + i2);
        }
        byte[] bArr = new byte[i2];
        InputStream inputStream = iHTTPSession.getInputStream();
        int i3 = 0;
        while (true) {
            int i4 = i3;
            if (i4 < i2) {
                int read = inputStream.read(bArr, i4, i2 - i4);
                if (read < 0) {
                    throw new IOException("Request body ended after " + i4 + " of " + i2 + " bytes");
                }
                i3 = i4 + read;
            } else {
                if ("gzip".equalsIgnoreCase((String) iHTTPSession.getHeaders().get("content-encoding"))) {
                    GZIPInputStream gZIPInputStream = new GZIPInputStream(new ByteArrayInputStream(bArr));
                    ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
                    byte[] bArr2 = new byte[4096];
                    int read2;
                    while ((read2 = gZIPInputStream.read(bArr2)) > 0) {
                        byteArrayOutputStream.write(bArr2, 0, read2);
                        if (byteArrayOutputStream.size() > MAX_BODY) {
                            throw new IOException("Request body too large");
                        }
                    }
                    bArr = byteArrayOutputStream.toByteArray();
                }
                return bArr;
            }
        }
    }

    public static void invalidateCommentAnswers(final Context context, String str) {
        if (str != null && InnertubeEndpoint.isValidVideoId(str)) {
            InnertubeEndpoint.invalidateComments(str);
            final String str2 = "comments_v2_" + str + "_";
            final String str3 = "next_" + str + "_";
            synchronized (COMMENTS_RELOAD_PENDING) {
                long nanoTime = System.nanoTime();
                COMMENTS_RELOAD_PENDING.put(str, Long.valueOf(nanoTime != 0 ? nanoTime : 1L));
                synchronized (MEMORY) {
                    Iterator it = MEMORY.keySet().iterator();
                    while (it.hasNext()) {
                        String str4 = (String) it.next();
                        if (str4.startsWith(str2) || str4.startsWith(str3)) {
                            it.remove();
                        }
                    }
                }
            }
            if (context != null) {
                WRITERS.execute(new Runnable() {
                    @Override
                    public void run() {
                        File[] listFiles = new File(context.getCacheDir(), YoutubeiEndpoint.ANSWER_CACHE).listFiles();
                        if (listFiles != null) {
                            for (File file : listFiles) {
                                String name = file.getName();
                                if ((name.startsWith(str2) || name.startsWith(str3)) && !file.delete() && file.exists()) {
                                    Log.w(YoutubeiEndpoint.TAG, "Could not invalidate comment cache " + name);
                                }
                            }
                        }
                    }
                });
            }
        }
    }

    private static long commentsReloadEpoch(String str) {
        synchronized (COMMENTS_RELOAD_PENDING) {
            Long l = (Long) COMMENTS_RELOAD_PENDING.get(str);
            if (l == null) {
                return 0L;
            }
            if (System.nanoTime() - l.longValue() > 600000000000L) {
                COMMENTS_RELOAD_PENDING.remove(str);
                return 0L;
            }
            return l.longValue();
        }
    }

    private static boolean commentsReloadPending(String str) {
        return commentsReloadEpoch(str) != 0;
    }

    private static boolean cacheKeyHasPendingCommentWrite(String str) {
        synchronized (COMMENTS_RELOAD_PENDING) {
            long nanoTime = System.nanoTime();
            Iterator it = COMMENTS_RELOAD_PENDING.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry entry = (Map.Entry) it.next();
                if (nanoTime - ((Long) entry.getValue()).longValue() > 600000000000L) {
                    it.remove();
                } else {
                    String str2 = (String) entry.getKey();
                    if (str.startsWith("comments_v2_" + str2 + "_") || str.startsWith("next_" + str2 + "_")) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    private static byte[] cached(Context context, String str, long j) {
        synchronized (MEMORY) {
            Object[] objArr = (Object[]) MEMORY.get(str);
            if (objArr != null && System.currentTimeMillis() - ((Long) objArr[1]).longValue() < j) {
                return (byte[]) objArr[0];
            }
            if (cacheKeyHasPendingCommentWrite(str)) {
                return null;
            }
            File cacheFile = HttpClient.cacheFile(context.getCacheDir(), ANSWER_CACHE, str);
            if (!HttpClient.isFresh(cacheFile, j)) {
                return null;
            }
            try {
                byte[] readBytes = HttpClient.readBytes(cacheFile);
                synchronized (MEMORY) {
                    MEMORY.put(str, new Object[]{readBytes, Long.valueOf(cacheFile.lastModified())});
                }
                return readBytes;
            } catch (Exception e) {
                return null;
            }
        }
    }

    private static boolean storeForVideo(final Context context, final String str, final byte[] bArr, final String str2, final long j, final boolean z) {
        synchronized (COMMENTS_RELOAD_PENDING) {
            Long l = (Long) COMMENTS_RELOAD_PENDING.get(str2);
            if ((l != null ? l.longValue() : 0L) != j) {
                return false;
            }
            synchronized (MEMORY) {
                MEMORY.put(str, new Object[]{bArr, Long.valueOf(System.currentTimeMillis())});
            }
            WRITERS.execute(new Runnable() {
                @Override
                public void run() {
                    boolean z2 = false;
                    try {
                        HttpClient.writeBytes(HttpClient.cacheFile(context.getCacheDir(), YoutubeiEndpoint.ANSWER_CACHE, str), bArr);
                        z2 = true;
                    } catch (Exception e) {
                        Log.w(YoutubeiEndpoint.TAG, "Could not cache " + str + ": " + e);
                    }
                    if (z2 && z && j != 0) {
                        synchronized (YoutubeiEndpoint.COMMENTS_RELOAD_PENDING) {
                            Long l2 = (Long) YoutubeiEndpoint.COMMENTS_RELOAD_PENDING.get(str2);
                            if (l2 != null && l2.longValue() == j) {
                                YoutubeiEndpoint.COMMENTS_RELOAD_PENDING.remove(str2);
                            }
                        }
                    }
                }
            });
            return true;
        }
    }

    private static void store(final Context context, final String str, final byte[] bArr) {
        synchronized (MEMORY) {
            MEMORY.put(str, new Object[]{bArr, Long.valueOf(System.currentTimeMillis())});
        }
        WRITERS.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    HttpClient.writeBytes(HttpClient.cacheFile(context.getCacheDir(), YoutubeiEndpoint.ANSWER_CACHE, str), bArr);
                } catch (Exception e) {
                    Log.w(YoutubeiEndpoint.TAG, "Could not cache " + str + ": " + e);
                }
            }
        });
    }

    public static void clearMemory() {
        synchronized (MEMORY) {
            MEMORY.clear();
        }
        synchronized (AVATARS) {
            AVATARS.clear();
        }
        synchronized (POPULAR) {
            POPULAR.clear();
        }
        ShortsFeed.clear();
    }

    private static NanoHTTPD.Response protobuf(byte[] bArr) {
        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, PROTOBUF, new ByteArrayInputStream(bArr), bArr.length);
    }

    private static String host(NanoHTTPD.IHTTPSession iHTTPSession) {
        String str = (String) iHTTPSession.getHeaders().get("host");
        return (str == null || str.isEmpty()) ? "127.0.0.1" : str;
    }

    private static String randomId(int i) {
        Random random = new Random();
        StringBuilder sb = new StringBuilder(i);
        for (int i2 = 0; i2 < i; i2++) {
            sb.append("qwertyuiopasdfghjklzxcvbnm1234567890".charAt(random.nextInt("qwertyuiopasdfghjklzxcvbnm1234567890".length())));
        }
        return sb.toString();
    }
}
