/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import net.ple.tweaks.ytmodern.InnertubeEndpoint;
import org.json.JSONArray;
import org.json.JSONObject;

public final class ShortsFeed {
    private static final int AHEAD_IN_SEQUENCE = 30;
    private static final int AHEAD_ON_SCREEN = 2;
    private static final int KEEP = 400;
    private static final String SEEDED_PARAMS = "CAUwAg%3D%3D";
    private static final String SEEDLESS = "REEL_WATCH_INPUT_TYPE_SEEDLESS";
    private static final String SEEDLESS_PARAMS = "CA8%3D";
    private static final String TAG = "ShortsFeed";
    private static long shelfAt;
    private final List order = new ArrayList();
    private String token = "";
    private static final ShortsFeed ACCOUNT = new ShortsFeed();
    private static final ShortsFeed GUEST = new ShortsFeed();
    private static final Set opened = new HashSet();
    private static final Set played = new HashSet();
    private static List shelf = new ArrayList();

    private ShortsFeed() {
    }

    private static ShortsFeed current() {
        return !YouTubeAuth.signedIn() ? GUEST : ACCOUNT;
    }

    public static synchronized void clear() {
        synchronized (ShortsFeed.class) {
            shelf = new ArrayList();
            ACCOUNT.order.clear();
            ACCOUNT.token = "";
            GUEST.order.clear();
            GUEST.token = "";
            opened.clear();
            played.clear();
        }
    }

    public static synchronized void markPlayed(String str) {
        synchronized (ShortsFeed.class) {
            if (played.size() > KEEP) {
                played.clear();
            }
            played.add(str);
        }
    }

    public static synchronized String[] around(String str, Config config) {
        String[] strArr;
        synchronized (ShortsFeed.class) {
            ShortsFeed current = current();
            int enter = current.enter(str, config);
            if (opened.size() > KEEP) {
                opened.clear();
            }
            opened.add(str);
            current.fill(enter, 2, 1, config);
            strArr = new String[2];
            strArr[0] = enter <= 0 ? null : (String) current.order.get(enter - 1);
            strArr[1] = enter + 1 >= current.order.size() ? null : (String) current.order.get(enter + 1);
        }
        return strArr;
    }

    public static synchronized List after(String str, Config config) {
        ArrayList arrayList;
        synchronized (ShortsFeed.class) {
            ShortsFeed current = current();
            int enter = current.enter(str, config);
            current.fill(enter, AHEAD_IN_SEQUENCE, 4, config);
            arrayList = new ArrayList();
            for (int i = enter + 1; i < current.order.size(); i++) {
                if (!played.contains(current.order.get(i))) {
                    arrayList.add((String) current.order.get(i));
                }
            }
        }
        return arrayList;
    }

    public static synchronized String next(Config config) {
        synchronized (ShortsFeed.class) {
            ShortsFeed current = current();
            for (int i = 0; i < 3; i++) {
                for (String str : (Iterable<String>) (Iterable) current.order) {
                    if (!opened.contains(str) && !played.contains(str)) {
                        return str;
                    }
                }
                if (current.addPage(config) == 0) {
                    break;
                }
            }
            return !current.order.isEmpty() ? (String) current.order.get(current.order.size() - 1) : "";
        }
    }

    private int enter(String str, Config config) {
        while (this.order.size() > KEEP) {
            this.order.remove(0);
        }
        int indexOf = this.order.indexOf(str);
        if (indexOf >= 0) {
            return indexOf;
        }
        this.order.clear();
        this.order.add(str);
        String seed = seed(str, config);
        if (seed.length() > 0) {
            this.token = seed;
        }
        return this.order.size() - 1;
    }

    private void fill(int i, int i2, int i3, Config config) {
        for (int i4 = 0; i4 < i3 && (this.order.size() - 1) - i < i2 && addPage(config) != 0; i4++) {
        }
    }

    private int addPage(Config config) {
        int i = 0;
        if (this.token.length() > 0) {
            i = add(sequence(this.token, config), "the Shorts feed");
        }
        if (i == 0) {
            i = add(seedless(config), "a fresh Shorts feed");
        }
        if (i == 0 && YouTubeAuth.signedIn()) {
            i = add(homeShorts(config), "the account's home page");
        }
        if (i == 0) {
            i = add(searched(config), "a search (not personal)");
        }
        return i;
    }

    private int add(List list, String str) {
        int i = 0;
        Iterator it = list.iterator();
        while (it.hasNext()) {
            String str2 = (String) it.next();
            if (InnertubeEndpoint.isValidVideoId(str2) && !this.order.contains(str2)) {
                this.order.add(str2);
                i++;
            }
        }
        if (i > 0) {
            Log.i(TAG, i + " Shorts from " + str + (!YouTubeAuth.signedIn() ? " (signed out)" : " (signed in)"));
        }
        return i;
    }

    private static String seed(String str, Config config) {
        try {
            return InnertubeEndpoint.request("reel/reel_item_watch", InnertubeEndpoint.context(config).put("playerRequest", new JSONObject().put("videoId", str)).put("params", SEEDED_PARAMS), config).optString("sequenceContinuation", "");
        } catch (Exception e) {
            Log.w(TAG, "reel_item_watch for a Short failed: " + e);
            return "";
        }
    }

    private List seedless(Config config) {
        ArrayList arrayList = new ArrayList();
        try {
            JSONObject request = InnertubeEndpoint.request("reel/reel_item_watch", InnertubeEndpoint.context(config).put("inputType", SEEDLESS).put("params", SEEDLESS_PARAMS), config);
            String reelId = reelId(request.optJSONObject("replacementEndpoint"));
            if (reelId.length() > 0) {
                arrayList.add(reelId);
            }
            String optString = request.optString("sequenceContinuation", "");
            if (optString.length() > 0) {
                arrayList.addAll(sequence(optString, config));
            } else {
                Log.w(TAG, "The Shorts feed answer has no sequence");
            }
        } catch (Exception e) {
            Log.w(TAG, "Shorts feed failed: " + e);
        }
        return arrayList;
    }

    private List sequence(String str, Config config) {
        ArrayList arrayList = new ArrayList();
        this.token = "";
        try {
            JSONObject request = InnertubeEndpoint.request("reel/reel_watch_sequence", InnertubeEndpoint.context(config).put("sequenceParams", str), config);
            JSONArray optJSONArray = request.optJSONArray("entries");
            for (int i = 0; optJSONArray != null && i < optJSONArray.length(); i++) {
                JSONObject optJSONObject = optJSONArray.optJSONObject(i);
                String reelId = reelId(optJSONObject != null ? optJSONObject.optJSONObject("command") : null);
                if (reelId.length() > 0) {
                    arrayList.add(reelId);
                }
            }
            JSONObject optJSONObject2 = request.optJSONObject("continuationEndpoint");
            JSONObject optJSONObject3 = optJSONObject2 != null ? optJSONObject2.optJSONObject("continuationCommand") : null;
            this.token = optJSONObject3 != null ? optJSONObject3.optString("token", "") : "";
        } catch (Exception e) {
            Log.w(TAG, "Shorts feed page failed: " + e);
        }
        return arrayList;
    }

    private static String reelId(JSONObject jSONObject) {
        JSONObject optJSONObject = jSONObject != null ? jSONObject.optJSONObject("reelWatchEndpoint") : null;
        if (optJSONObject == null) {
            return "";
        }
        JSONObject optJSONObject2 = optJSONObject.optJSONObject("adClientParams");
        if ((optJSONObject2 != null && optJSONObject2.optBoolean("isAd", false)) || "REEL_VIDEO_TYPE_AD".equals(optJSONObject.optString("videoType", ""))) {
            return "";
        }
        return optJSONObject.optString("videoId", "");
    }

    private static List homeShorts(Config config) {
        ArrayList arrayList = new ArrayList();
        try {
            collect(InnertubeEndpoint.request("browse", InnertubeEndpoint.context(config).put("browseId", "FEwhat_to_watch"), config), arrayList);
        } catch (Exception e) {
            Log.w(TAG, "Home Shorts failed: " + e);
        }
        return arrayList;
    }

    private static void collect(Object obj, List list) {
        if (!(obj instanceof JSONObject)) {
            if (obj instanceof JSONArray) {
                JSONArray jSONArray = (JSONArray) obj;
                for (int i = 0; i < jSONArray.length(); i++) {
                    collect(jSONArray.opt(i), list);
                }
                return;
            }
            return;
        }
        JSONObject jSONObject = (JSONObject) obj;
        String reelId = reelId(jSONObject);
        JSONObject optJSONObject = jSONObject.optJSONObject("reelItemRenderer");
        if (optJSONObject != null) {
            reelId = optJSONObject.optString("videoId", "");
        }
        if (reelId.length() > 0 && !list.contains(reelId)) {
            list.add(reelId);
        }
        Iterator<String> keys = jSONObject.keys();
        while (keys.hasNext()) {
            collect(jSONObject.opt(keys.next()), list);
        }
    }

    public static synchronized List shelf(Config config) {
        synchronized (ShortsFeed.class) {
            if (!YouTubeAuth.signedIn()) {
                return InnertubeEndpoint.recentShorts(config);
            }
            if (!shelf.isEmpty() && System.currentTimeMillis() - shelfAt < 600000) {
                return shelf;
            }
            ArrayList arrayList = new ArrayList();
            try {
                collectCards(InnertubeEndpoint.request("browse", InnertubeEndpoint.context(config).put("browseId", "FEwhat_to_watch"), config), arrayList, new HashSet());
            } catch (Exception e) {
                Log.w(TAG, "Home Shorts failed: " + e);
            }
            if (arrayList.isEmpty()) {
                return InnertubeEndpoint.recentShorts(config);
            }
            shelf = arrayList;
            shelfAt = System.currentTimeMillis();
            return shelf;
        }
    }

    public static void collectCards(Object obj, List list, Set set) {
        if (!(obj instanceof JSONObject)) {
            if (obj instanceof JSONArray) {
                JSONArray jSONArray = (JSONArray) obj;
                for (int i = 0; i < jSONArray.length(); i++) {
                    collectCards(jSONArray.opt(i), list, set);
                }
                return;
            }
            return;
        }
        JSONObject jSONObject = (JSONObject) obj;
        JSONObject optJSONObject = jSONObject.optJSONObject("reelItemRenderer");
        if (optJSONObject != null) {
            card(optJSONObject.optString("videoId", ""), simple(optJSONObject.optJSONObject("headline")), simple(optJSONObject.optJSONObject("viewCountText")), list, set);
        }
        JSONObject optJSONObject2 = jSONObject.optJSONObject("shortsLockupViewModel");
        if (optJSONObject2 != null) {
            JSONObject optJSONObject3 = optJSONObject2.optJSONObject("onTap");
            JSONObject optJSONObject4 = optJSONObject2.optJSONObject("overlayMetadata");
            card(reelId(optJSONObject3 != null ? optJSONObject3.optJSONObject("innertubeCommand") : null), content(optJSONObject4, "primaryText"), content(optJSONObject4, "secondaryText"), list, set);
        }
        Iterator<String> keys = jSONObject.keys();
        while (keys.hasNext()) {
            collectCards(jSONObject.opt(keys.next()), list, set);
        }
    }

    private static void card(String str, String str2, String str3, List list, Set set) {
        if (InnertubeEndpoint.isValidVideoId(str) && str2.length() != 0 && set.add(str)) {
            InnertubeEndpoint.Video video = new InnertubeEndpoint.Video();
            video.id = str;
            video.title = str2;
            video.views = InnertubeEndpoint.numericCount(str3);
            video.thumbnail = "https://i.ytimg.com/vi/" + str + "/hqdefault.jpg";
            list.add(video);
        }
    }

    private static String simple(JSONObject jSONObject) {
        if (jSONObject == null) {
            return "";
        }
        String optString = jSONObject.optString("simpleText", "");
        JSONArray optJSONArray = jSONObject.optJSONArray("runs");
        JSONObject optJSONObject = optJSONArray != null ? optJSONArray.optJSONObject(0) : null;
        return (optString.length() <= 0 && optJSONObject != null) ? optJSONObject.optString("text", "") : optString;
    }

    private static String content(JSONObject jSONObject, String str) {
        JSONObject optJSONObject = jSONObject != null ? jSONObject.optJSONObject(str) : null;
        return optJSONObject != null ? optJSONObject.optString("content", "") : "";
    }

    private static List searched(Config config) {
        ArrayList arrayList = new ArrayList();
        Iterator it = InnertubeEndpoint.recentShorts(config).iterator();
        while (it.hasNext()) {
            arrayList.add(((InnertubeEndpoint.Video) it.next()).id);
        }
        return arrayList;
    }
}
