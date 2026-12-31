/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import net.ple.tweaks.ytmodern.proto.ProtoWriter;
import org.json.JSONArray;
import org.json.JSONObject;

public final class AccountActions {
    private static final long SUBSCRIPTIONS_TTL = 600000;
    private static final String TAG = "AccountActions";
    private static volatile int ratingsVersion;
    private static volatile long subscriptionsLoadedAt;
    private static volatile int subscriptionsVersion;
    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final Pattern CHANNEL_ID = Pattern.compile("UC[A-Za-z0-9_-]{22}");
    private static final Set SUBSCRIBED = Collections.synchronizedSet(new HashSet());
    static final byte[] DONE = {-64, 62, 0};
    private static final Pattern PLAYLIST_ID = Pattern.compile("WL|LL|(?:PL|FL|OL|RD|UU)[A-Za-z0-9_-]{10,}");

    private AccountActions() {
    }

    public static boolean isSubscribed(String str) {
        return str != null && SUBSCRIBED.contains(str);
    }

    public static int subscriptionsVersion() {
        return subscriptionsVersion;
    }

    public static int ratingsVersion() {
        return ratingsVersion;
    }

    public static void refreshSubscriptions(Config config) {
        if (!YouTubeAuth.signedIn() || System.currentTimeMillis() - subscriptionsLoadedAt < SUBSCRIPTIONS_TTL) {
            return;
        }
        InnertubeEndpoint.subscribedChannels(config);
    }

    public static void setSubscriptions(List list) {
        if (list.isEmpty()) {
            return;
        }
        HashSet hashSet = new HashSet();
        Iterator it = list.iterator();
        while (it.hasNext()) {
            hashSet.add(((String[]) it.next())[0]);
        }
        synchronized (SUBSCRIBED) {
            if (!hashSet.equals(SUBSCRIBED)) {
                SUBSCRIBED.clear();
                SUBSCRIBED.addAll(hashSet);
                subscriptionsVersion++;
            }
        }
        subscriptionsLoadedAt = System.currentTimeMillis();
    }

    public static byte[] answer(String str, byte[] bArr, Config config, Context context) {
        if (str.contains("select_active_identity") || str.contains("selectActiveIdentity")) {
            selectActiveIdentity(bArr, config);
            return DONE;
        }
        if (str.contains("notification/get_unseen_count")) {
            ProtoWriter protoWriter = new ProtoWriter();
            protoWriter.writeInt32(1, InnertubeEndpoint.unseenNotificationCount(config));
            return protoWriter.toByteArray();
        }
        if (str.contains("notification/get_notification_menu")) {
            return DONE;
        }
        if (str.equals("playlist/get_add_to_playlist")) {
            return addToPlaylist(bArr, config);
        }
        if (str.equals("playlist/create")) {
            return createPlaylist(bArr, config);
        }
        if (str.equals("comment/perform_comment_action")) {
            performCommentAction(bArr, config, context);
            return DONE;
        }
        if (str.equals("comment/create_comment")) {
            createComment(bArr, config, context);
            return DONE;
        }
        if (str.equals("comment/create_comment_reply")) {
            createReply(bArr, config, context);
            return DONE;
        }
        if (str.equals("browse/edit_playlist")) {
            editPlaylist(bArr, config);
            return DONE;
        }
        if (handle(str, bArr, config)) {
            return DONE;
        }
        return null;
    }

    private static void selectActiveIdentity(byte[] bArr, Config config) {
        if (YouTubeAuth.signedIn()) {
            List strings = strings(bArr, Pattern.compile("UC[A-Za-z0-9_-]{22}"));
            if (strings.isEmpty()) {
                strings = topLevelStrings(bArr, 1);
            }
            String str = "";
            Iterator it = strings.iterator();
            while (true) {
                if (!it.hasNext()) {
                    break;
                }
                String str2 = (String) it.next();
                if (!str2.isEmpty()) {
                    str = str2;
                    break;
                }
            }
            if (str.isEmpty()) {
                List strings2 = strings(bArr, Pattern.compile("[A-Za-z0-9_|-]{10,80}"));
                if (!strings2.isEmpty()) {
                    str = (String) strings2.get(0);
                }
            }
            if (!str.isEmpty()) {
                Log.i(TAG, "select_active_identity: switching to " + str);
                YouTubeAuth.saveDatasyncId(str);
                try {
                    JSONObject context = InnertubeEndpoint.context(config);
                    context.put("supportedTokens", new JSONArray().put(new JSONObject().put("dataSyncIdToken", new JSONObject().put("token", str))));
                    InnertubeEndpoint.request("identity/select_active_identity", context, config);
                } catch (Exception e) {
                }
                InnertubeEndpoint.forgetAccountLists();
                YoutubeiEndpoint.clearMemory();
                InnertubeEndpoint.clearMemory();
            }
        }
    }

    static boolean handle(String str, byte[] bArr, Config config) {
        if (str.equals("like/like") || str.equals("like/dislike") || str.equals("like/removelike")) {
            List strings = strings(bArr, VIDEO_ID);
            if (strings.isEmpty()) {
                for (String str2 : (Iterable<String>) (Iterable) strings(bArr, PLAYLIST_ID)) {
                    if (str2.length() > 2) {
                        call(str, "playlist:" + str2, config);
                        return true;
                    }
                }
            }
            if (strings.isEmpty()) {
                Log.w(TAG, str + ": no video id in the request");
                return true;
            }
            call(str, (String) strings.get(0), config);
            return true;
        }
        if (str.equals("subscription/subscribe") || str.equals("subscription/unsubscribe")) {
            List strings2 = strings(bArr, CHANNEL_ID);
            if (strings2.isEmpty()) {
                Log.w(TAG, str + ": no channel id in the request");
                return true;
            }
            call(str, (String) strings2.get(0), config);
            return true;
        }
        return false;
    }

    private static void call(String path, String value, Config config) {
        if (!YouTubeAuth.signedIn()) {
            Log.w(TAG, path + ": not signed in, ignored");
            return;
        }
        try {
            JSONObject payload = InnertubeEndpoint.context(config);
            if (path.startsWith("like/") && value.startsWith("playlist:")) {
                payload.put("target", new JSONObject().put("playlistId", value.substring(9)));
                InnertubeEndpoint.forgetAccountLists();
            } else if (path.startsWith("like/")) {
                payload.put("target", new JSONObject().put("videoId", value));
            } else {
                payload.put("channelIds", new JSONArray().put(value));
            }
            InnertubeEndpoint.request(path, payload, config);
            Log.i(TAG, path + " " + value + ": done");
            if (path.startsWith("like/")) ratingsVersion++;
            if (path.startsWith("subscription/")) InnertubeEndpoint.forgetAccountLists();
            if (path.equals("subscription/subscribe") && SUBSCRIBED.add(value)) subscriptionsVersion++;
            if (path.equals("subscription/unsubscribe") && SUBSCRIBED.remove(value)) subscriptionsVersion++;
        } catch (Exception e) {
            Log.w(TAG, path + " " + value + " failed: " + e);
        }
    }

    private static byte[] addToPlaylist(byte[] bArr, Config config) {
        List strings = strings(bArr, VIDEO_ID);
        if (!YouTubeAuth.signedIn() || strings.isEmpty()) {
            return null;
        }
        ProtoWriter protoWriter = new ProtoWriter();
        try {
            JSONObject request = InnertubeEndpoint.request("playlist/get_add_to_playlist", InnertubeEndpoint.context(config).put("videoIds", new JSONArray().put(strings.get(0))).put("excludeWatchLater", false), config);
            ArrayList<JSONObject> arrayList = new ArrayList();
            collect(request, "playlistAddToOptionRenderer", arrayList);
            for (JSONObject jSONObject : arrayList) {
                String optString = jSONObject.optString("playlistId", "");
                if (!optString.isEmpty()) {
                    ProtoWriter protoWriter2 = new ProtoWriter();
                    protoWriter2.writeString(1, optString);
                    protoWriter2.writeBytes(2, formatted(text(jSONObject.opt("title"))));
                    ProtoWriter protoWriter3 = new ProtoWriter();
                    protoWriter3.writeBytes(74079946, protoWriter2.toByteArray());
                    protoWriter.writeBytes(1, protoWriter3.toByteArray());
                }
            }
            Log.i(TAG, "add to playlist: " + arrayList.size() + " playlists");
            ProtoWriter protoWriter4 = new ProtoWriter();
            protoWriter4.writeBytes(88978004, protoWriter.toByteArray());
            ProtoWriter protoWriter5 = new ProtoWriter();
            protoWriter5.writeBytes(2, protoWriter4.toByteArray());
            return protoWriter5.toByteArray();
        } catch (Exception e) {
            Log.w(TAG, "get_add_to_playlist failed: " + e);
            return null;
        }
    }

    private static byte[] createPlaylist(byte[] bArr, Config config) {
        if (!YouTubeAuth.signedIn()) {
            return DONE;
        }
        String str = "";
        long j = 0;
        ArrayList arrayList = new ArrayList();
        int i = 0;
        while (i < bArr.length) {
            try {
                long[] varint = varint(bArr, i);
                int i2 = (int) varint[1];
                int i3 = (int) (varint[0] >>> 3);
                int i4 = (int) (varint[0] & 7);
                if (i4 == 0) {
                    long[] varint2 = varint(bArr, i2);
                    i = (int) varint2[1];
                    if (i3 == 4) {
                        j = varint2[0];
                    }
                } else if (i4 == 2) {
                    long[] varint3 = varint(bArr, i2);
                    int i5 = (int) varint3[1];
                    int i6 = i5 + ((int) varint3[0]);
                    String str2 = new String(bArr, i5, i6 - i5, "UTF-8");
                    if (i3 == 2) {
                        str = str2;
                    }
                    if (i3 == 3) {
                        arrayList.add(str2);
                    }
                    i = i6;
                } else if (i4 == 1) {
                    i = i2 + 8;
                } else {
                    if (i4 != 5) {
                        break;
                    }
                    i = i2 + 4;
                }
            } catch (Exception e) {
                Log.w(TAG, "playlist/create: unreadable request: " + e);
            }
        }
        if (str.isEmpty()) {
            return DONE;
        }
        try {
            JSONArray jSONArray = new JSONArray();
            Iterator it = arrayList.iterator();
            while (it.hasNext()) {
                jSONArray.put((String) it.next());
            }
            JSONObject request = InnertubeEndpoint.request("playlist/create", InnertubeEndpoint.context(config).put("title", str).put("privacyStatus", j != 1 ? "PRIVATE" : "PUBLIC").put("videoIds", jSONArray), config);
            InnertubeEndpoint.forgetAccountLists();
            String optString = request.optString("playlistId", "");
            Log.i(TAG, "playlist/create \"" + str + "\": " + optString);
            ProtoWriter protoWriter = new ProtoWriter();
            if (!optString.isEmpty()) {
                protoWriter.writeString(2, optString);
            }
            byte[] byteArray = protoWriter.toByteArray();
            return byteArray.length != 0 ? byteArray : DONE;
        } catch (Exception e2) {
            Log.w(TAG, "playlist/create failed: " + e2);
            return DONE;
        }
    }

    private static void performCommentAction(byte[] bArr, Config config, Context context) {
        if (YouTubeAuth.signedIn()) {
            List<String> list = topLevelStrings(bArr, 2);
            if (list.isEmpty()) {
                Log.w(TAG, "perform_comment_action: no action in the request");
                return;
            }
            try {
                JSONArray jSONArray = new JSONArray();
                int i = 0;
                for (String str : list) {
                    if (!InnertubeEndpoint.isDeleteCommentAction(str)) {
                        jSONArray.put(str);
                    } else {
                        String deleteVideoForAction = InnertubeEndpoint.deleteVideoForAction(str);
                        if (deleteVideoForAction != null && !deleteVideoForAction.isEmpty()) {
                            InnertubeEndpoint.request("comment/perform_comment_action", InnertubeEndpoint.context(config).put("actions", new JSONArray().put(str)), config);
                            String completeDeleteAction = InnertubeEndpoint.completeDeleteAction(str);
                            if (!completeDeleteAction.isEmpty()) {
                                YoutubeiEndpoint.invalidateCommentAnswers(context, completeDeleteAction);
                                i++;
                            }
                        } else {
                            Log.w(TAG, "perform_comment_action: refused delete (not the active account's comment)");
                        }
                    }
                }
                if (jSONArray.length() > 0) {
                    InnertubeEndpoint.request("comment/perform_comment_action", InnertubeEndpoint.context(config).put("actions", jSONArray), config);
                }
                Log.i(TAG, "perform_comment_action: done (" + jSONArray.length() + " ordinary, " + i + " deleted)");
            } catch (Exception e) {
                Log.w(TAG, "perform_comment_action failed: " + e);
            }
        }
    }

    private static void createComment(byte[] bArr, Config config, Context context) {
        if (YouTubeAuth.signedIn()) {
            List list = topLevelStrings(bArr, 2);
            List list2 = topLevelStrings(bArr, 3);
            if (list.isEmpty() || list2.isEmpty()) {
                Log.w(TAG, "create_comment: params or text missing");
                return;
            }
            try {
                InnertubeEndpoint.createComment((String) list.get(0), (String) list2.get(0), config, context);
                Log.i(TAG, "create_comment: posted");
            } catch (Exception e) {
                Log.w(TAG, "create_comment failed: " + e);
            }
        }
    }

    private static void createReply(byte[] bArr, Config config, Context context) {
        if (YouTubeAuth.signedIn()) {
            List list = topLevelStrings(bArr, 2);
            List list2 = topLevelStrings(bArr, 3);
            if (list.isEmpty()) {
                list = topLevelStrings(bArr, 1);
            }
            if (list.isEmpty() || list2.isEmpty()) {
                Log.w(TAG, "create_comment_reply: params or text missing (params f1=" + topLevelStrings(bArr, 1) + " f2=" + topLevelStrings(bArr, 2) + " f3=" + topLevelStrings(bArr, 3) + " f4=" + topLevelStrings(bArr, 4) + ")");
                return;
            }
            try {
                InnertubeEndpoint.createReply((String) list.get(0), (String) list2.get(0), config, context);
                Log.i(TAG, "create_comment_reply: posted");
            } catch (Exception e) {
                Log.w(TAG, "create_comment_reply failed: " + e);
            }
        }
    }

    private static List topLevelStrings(byte[] bArr, int i) {
        ArrayList arrayList = new ArrayList();
        int i2 = 0;
        while (i2 < bArr.length) {
            try {
                long[] varint = varint(bArr, i2);
                int i3 = (int) varint[1];
                int i4 = (int) (varint[0] >>> 3);
                int i5 = (int) (varint[0] & 7);
                if (i5 == 0) {
                    i2 = (int) varint(bArr, i3)[1];
                } else if (i5 == 2) {
                    long[] varint2 = varint(bArr, i3);
                    int i6 = (int) varint2[1];
                    int i7 = i6 + ((int) varint2[0]);
                    if (i4 == i) {
                        arrayList.add(new String(bArr, i6, i7 - i6, "UTF-8"));
                    }
                    i2 = i7;
                } else if (i5 == 1) {
                    i2 = i3 + 8;
                } else {
                    if (i5 != 5) {
                        break;
                    }
                    i2 = i3 + 4;
                }
            } catch (Exception e) {
            }
        }
        return arrayList;
    }

    private static void editPlaylist(byte[] bArr, Config config) {
        List strings = strings(bArr, PLAYLIST_ID);
        List strings2 = strings(bArr, VIDEO_ID);
        if (!YouTubeAuth.signedIn() || strings.isEmpty() || strings2.isEmpty()) {
            Log.w(TAG, "edit_playlist: no playlist or video in the request");
            return;
        }
        try {
            InnertubeEndpoint.request("browse/edit_playlist", InnertubeEndpoint.context(config).put("playlistId", strings.get(0)).put("actions", new JSONArray().put(new JSONObject().put("action", "ACTION_ADD_VIDEO").put("addedVideoId", strings2.get(0)))), config);
            InnertubeEndpoint.forgetAccountLists();
            Log.i(TAG, "edit_playlist " + ((String) strings.get(0)) + " +" + ((String) strings2.get(0)) + ": done");
        } catch (Exception e) {
            Log.w(TAG, "edit_playlist failed: " + e);
        }
    }

    private static void collect(Object obj, String str, List list) {
        if (obj instanceof JSONArray) {
            JSONArray jSONArray = (JSONArray) obj;
            for (int i = 0; i < jSONArray.length(); i++) {
                collect(jSONArray.opt(i), str, list);
            }
            return;
        }
        if (obj instanceof JSONObject) {
            JSONObject jSONObject = (JSONObject) obj;
            JSONObject optJSONObject = jSONObject.optJSONObject(str);
            if (optJSONObject != null) {
                list.add(optJSONObject);
            }
            Iterator<String> keys = jSONObject.keys();
            while (keys.hasNext()) {
                String next = keys.next();
                if (!next.equals(str)) {
                    collect(jSONObject.opt(next), str, list);
                }
            }
        }
    }

    private static String text(Object obj) {
        if (!(obj instanceof JSONObject)) {
            return obj != null ? String.valueOf(obj) : "";
        }
        JSONObject jSONObject = (JSONObject) obj;
        if (jSONObject.has("simpleText")) {
            return jSONObject.optString("simpleText", "");
        }
        JSONArray optJSONArray = jSONObject.optJSONArray("runs");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; optJSONArray != null && i < optJSONArray.length(); i++) {
            sb.append(optJSONArray.optJSONObject(i).optString("text", ""));
        }
        return sb.toString();
    }

    private static byte[] formatted(String str) {
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeString(1, str);
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeBytes(1, protoWriter.toByteArray());
        return protoWriter2.toByteArray();
    }

    static List strings(byte[] bArr, Pattern pattern) {
        ArrayList arrayList = new ArrayList();
        collect(bArr, 0, bArr.length, pattern, arrayList, 0);
        return arrayList;
    }

    private static void collect(byte[] bArr, int i, int i2, Pattern pattern, List list, int i3) {
        if (i3 <= 12) {
            int i4 = i;
            while (i4 < i2) {
                try {
                    long[] varint = varint(bArr, i4);
                    int i5 = (int) varint[1];
                    int i6 = (int) (varint[0] & 7);
                    if (i6 == 0) {
                        i4 = (int) varint(bArr, i5)[1];
                    } else if (i6 == 1) {
                        i4 = i5 + 8;
                    } else if (i6 == 5) {
                        i4 = i5 + 4;
                    } else if (i6 == 2) {
                        long[] varint2 = varint(bArr, i5);
                        int i7 = (int) varint2[1];
                        int i8 = i7 + ((int) varint2[0]);
                        if (varint2[0] < 0 || i8 > i2) {
                            return;
                        }
                        String printable = printable(bArr, i7, i8);
                        if (printable != null) {
                            if (pattern.matcher(printable).matches()) {
                                list.add(printable);
                            }
                        } else {
                            collect(bArr, i7, i8, pattern, list, i3 + 1);
                        }
                        i4 = i8;
                    } else {
                        return;
                    }
                } catch (RuntimeException e) {
                    return;
                }
            }
        }
    }

    private static String printable(byte[] bArr, int i, int i2) {
        if (i2 <= i) {
            return null;
        }
        for (int i3 = i; i3 < i2; i3++) {
            if (bArr[i3] < 32 || bArr[i3] > 126) {
                return null;
            }
        }
        return new String(bArr, i, i2 - i);
    }

    private static long[] varint(byte[] bArr, int i) {
        long j = 0;
        int i2 = 0;
        do {
            int i3 = i;
            i++;
            j |= (long) (bArr[i3] & 127) << i2;
            if ((bArr[i3] & 255 & 128) != 0) {
                i2 += 7;
            } else {
                return new long[]{j, i};
            }
        } while (i2 <= 63);
        throw new IllegalArgumentException("varint");
    }
}
