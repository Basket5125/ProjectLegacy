/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import java.io.IOException;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.ple.sdk.KeyValueStore;
import net.ple.sdk.Settings;
import org.json.JSONArray;
import org.json.JSONObject;

public final class YouTubeAuth {
    static final String SESSION_SETTING = "youtube_session";
    private static final String STORE_CHANNEL = "auth_channel";
    private static final String STORE_DATASYNC = "auth_datasync";
    private static final String STORE_EMAIL = "auth_email";
    private static final String STORE_NAME = "auth_name";
    private static final String STORE_PHOTO = "auth_photo";
    private static final String STORE_SESSION_HASH = "auth_session_hash2";
    private static volatile boolean accountLoaded;
    private static volatile String phoneAccount;
    static final String[] COOKIES = {"SID", "HSID", "SSID", "APISID", "SAPISID", "__Secure-1PSID", "__Secure-3PSID", "__Secure-1PAPISID", "__Secure-3PAPISID", "SIDCC", "__Secure-1PSIDCC", "__Secure-3PSIDCC", "LOGIN_INFO"};
    private static volatile String cookieHeader = "";
    private static volatile String sapisid = "";
    private static volatile String sessionHash = "";
    private static volatile String datasyncId = "";
    private static volatile String accountEmail = "";
    private static volatile String ownChannel = "";
    private static volatile String accountPhoto = "";
    private static volatile String accountName = "";
    private static final ThreadLocal ANONYMOUS = new ThreadLocal();
    private static final ThreadLocal LOADING = new ThreadLocal();

    private YouTubeAuth() {
    }

    public static void setAnonymous(boolean z) {
        if (z) {
            ANONYMOUS.set(Boolean.TRUE);
        } else {
            ANONYMOUS.remove();
        }
    }

    public static synchronized void reload() {
        synchronized (YouTubeAuth.class) {
            Settings settings = Host.settings;
            String str = null;
            if (settings != null) {
                try {
                    str = settings.getString(SESSION_SETTING);
                } catch (RuntimeException e) {
                    str = null;
                }
            }
            String str2 = sessionHash;
            parse(str);
            if (!str2.equals(sessionHash)) {
                InnertubeEndpoint.forgetAccountLists();
                KeyValueStore keyValueStore = Host.storage;
                if (keyValueStore != null) {
                    keyValueStore.remove("hidden_notifications_list");
                    keyValueStore.remove("read_channel_dots_list");
                }
            }
        }
    }

    static boolean isAnonymousRequest() {
        return Boolean.TRUE.equals(ANONYMOUS.get());
    }

    private static void parse(String str) {
        LinkedHashMap linkedHashMap = new LinkedHashMap();
        if (str != null) {
            for (String str2 : str.split(";")) {
                int indexOf = str2.indexOf(61);
                if (indexOf > 0) {
                    String trim = str2.substring(0, indexOf).trim();
                    String trim2 = str2.substring(indexOf + 1).trim();
                    for (String str3 : COOKIES) {
                        if (str3.equals(trim)) {
                            linkedHashMap.put(trim, trim2);
                        }
                    }
                }
            }
        }
        String str4 = !linkedHashMap.containsKey("SAPISID") ? (String) linkedHashMap.get("__Secure-3PAPISID") : (String) linkedHashMap.get("SAPISID");
        if (str4 == null || str4.isEmpty() || !linkedHashMap.containsKey("SID")) {
            cookieHeader = "";
            sapisid = "";
            sessionHash = "";
            accountLoaded = true;
            accountName = "";
            accountPhoto = "";
            ownChannel = "";
            accountEmail = "";
            datasyncId = "";
            return;
        }
        if (!linkedHashMap.containsKey("SAPISID")) {
            linkedHashMap.put("SAPISID", str4);
        }
        if (!linkedHashMap.containsKey("__Secure-3PAPISID")) {
            linkedHashMap.put("__Secure-3PAPISID", str4);
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry entry : (Iterable<Map.Entry>) (Iterable) linkedHashMap.entrySet()) {
            if (sb.length() > 0) {
                sb.append("; ");
            }
            sb.append((String) entry.getKey()).append('=').append((String) entry.getValue());
        }
        cookieHeader = sb.toString();
        sapisid = str4;
        sessionHash = sha1(cookieHeader);
        loadCachedAccount();
    }

    private static void loadCachedAccount() {
        KeyValueStore keyValueStore = Host.storage;
        if (keyValueStore == null) {
            accountLoaded = false;
            return;
        }
        if (sessionHash.equals(nullToEmpty(keyValueStore.get(STORE_SESSION_HASH)))) {
            datasyncId = nullToEmpty(keyValueStore.get(STORE_DATASYNC));
            accountEmail = nullToEmpty(keyValueStore.get(STORE_EMAIL));
            ownChannel = nullToEmpty(keyValueStore.get(STORE_CHANNEL));
            accountPhoto = nullToEmpty(keyValueStore.get(STORE_PHOTO));
            accountName = nullToEmpty(keyValueStore.get(STORE_NAME));
            accountLoaded = true;
            return;
        }
        accountName = "";
        accountPhoto = "";
        ownChannel = "";
        accountEmail = "";
        datasyncId = "";
        accountLoaded = false;
    }

    public static boolean signedIn() {
        return (Boolean.TRUE.equals(ANONYMOUS.get()) || sapisid.isEmpty() || cookieHeader.isEmpty()) ? false : true;
    }

    static void ensureAccount(Config config) {
        if (accountLoaded || !signedIn() || Boolean.TRUE.equals(LOADING.get())) {
            return;
        }
        synchronized (YouTubeAuth.class) {
            if (accountLoaded) {
                return;
            }
            LOADING.set(Boolean.TRUE);
            try {
                loadAccount(config);
                LOADING.remove();
            } catch (Throwable th) {
                LOADING.remove();
                throw th;
            }
        }
    }

    private static void loadAccount(Config config) {
        String str = "";
        String str2 = "";
        String str3 = "";
        try {
            JSONObject request = InnertubeEndpoint.request("account/account_menu", InnertubeEndpoint.context(config), config);
            str = find(request, "datasyncId");
            str2 = find(request, "accountName");
            str3 = find(request, "email");
            if (str3.isEmpty()) {
                str3 = emailLike(request);
            }
            String thumbnail = thumbnail(request, "accountPhoto");
            if (!thumbnail.isEmpty()) {
                accountPhoto = thumbnail;
            }
            Matcher matcher = Pattern.compile("\"browseId\":\"(UC[A-Za-z0-9_-]{22})\"").matcher(request.toString());
            if (matcher.find()) {
                ownChannel = matcher.group(1);
            }
        } catch (Exception e) {
            Log.w("YouTubeAuth", "account menu failed: " + e);
        }
        if (str3.isEmpty()) {
            str3 = listAccountsEmail();
        }
        if (ownChannel.isEmpty()) {
            ownChannel = lookUpOwnChannel(config);
        }
        datasyncId = str;
        accountEmail = str3;
        accountName = !str2.contains("@") ? str2 : "";
        if (str2.contains("@") && accountEmail.isEmpty()) {
            accountEmail = str2;
        }
        accountLoaded = true;
        KeyValueStore keyValueStore = Host.storage;
        if (keyValueStore != null) {
            keyValueStore.put(STORE_SESSION_HASH, sessionHash);
            keyValueStore.put(STORE_DATASYNC, datasyncId);
            keyValueStore.put(STORE_EMAIL, accountEmail);
            keyValueStore.put(STORE_PHOTO, accountPhoto);
            keyValueStore.put(STORE_NAME, accountName);
            keyValueStore.put(STORE_CHANNEL, ownChannel);
        }
        Log.i("YouTubeAuth", "signed-in YouTube session ready" + (!accountEmail.isEmpty() ? " for an account" : ""));
    }

    public static String accountName() {
        return !accountName.isEmpty() ? accountName : accountEmail;
    }

    private static String thumbnail(Object obj, String str) {
        if (!(obj instanceof JSONObject)) {
            if (obj instanceof JSONArray) {
                JSONArray jSONArray = (JSONArray) obj;
                for (int i = 0; i < jSONArray.length(); i++) {
                    String thumbnail = thumbnail(jSONArray.opt(i), str);
                    if (!thumbnail.isEmpty()) {
                        return thumbnail;
                    }
                }
                return "";
            }
            return "";
        }
        JSONObject jSONObject = (JSONObject) obj;
        JSONObject optJSONObject = jSONObject.optJSONObject(str);
        JSONArray optJSONArray = optJSONObject != null ? optJSONObject.optJSONArray("thumbnails") : null;
        if (optJSONArray != null && optJSONArray.length() > 0) {
            String optString = optJSONArray.optJSONObject(optJSONArray.length() - 1).optString("url", "");
            if (!optString.isEmpty()) {
                return InnertubeEndpoint.absoluteUrl(optString);
            }
        }
        Iterator<String> keys = jSONObject.keys();
        while (keys.hasNext()) {
            String thumbnail2 = thumbnail(jSONObject.opt(keys.next()), str);
            if (!thumbnail2.isEmpty()) {
                return thumbnail2;
            }
        }
        return "";
    }

    private static String lookUpOwnChannel(Config config) {
        try {
            Matcher matcher = Pattern.compile("\"isSelected\":true.*?\"channelHandle\":\\{\"simpleText\":\"(@[^\"]+)\"").matcher(InnertubeEndpoint.request("account/accounts_list", InnertubeEndpoint.context(config), config).toString());
            if (!matcher.find()) {
                return "";
            }
            Matcher matcher2 = Pattern.compile("\"browseId\":\"(UC[A-Za-z0-9_-]{22})\"").matcher(InnertubeEndpoint.request("navigation/resolve_url", InnertubeEndpoint.context(config).put("url", "https://www.youtube.com/" + matcher.group(1)), config).toString());
            return !matcher2.find() ? "" : matcher2.group(1);
        } catch (Exception e) {
            Log.w("YouTubeAuth", "own channel lookup failed: " + e);
            return "";
        }
    }

    public static String datasyncId() {
        return datasyncId;
    }

    public static String accountPhoto() {
        return accountPhoto;
    }

    public static String storedEmail() {
        return accountEmail;
    }

    static String phoneAccount() {
        KeyValueStore keyValueStore = Host.storage;
        String str = keyValueStore != null ? keyValueStore.get("gms_account") : null;
        return str != null ? str : "";
    }

    static void notePhoneAccount(String str, boolean z) {
        KeyValueStore keyValueStore;
        if (str == null || str.indexOf(64) < 1 || str.equals(phoneAccount())) {
            return;
        }
        if ((!z && !phoneAccount().isEmpty()) || (keyValueStore = Host.storage) == null) {
            return;
        }
        keyValueStore.put("gms_account", str);
    }

    public static String accountEmail() {
        if (!accountEmail.isEmpty()) {
            return accountEmail;
        }
        return "me@youtube.local";
    }

    public static String ownChannel() {
        return ownChannel;
    }

    private static Set stringSet(String str) {
        HashSet hashSet = new HashSet();
        KeyValueStore keyValueStore = Host.storage;
        String str2 = keyValueStore != null ? keyValueStore.get(str) : null;
        if (str2 == null) {
            str2 = "";
        }
        for (String str3 : str2.split("\n")) {
            if (!str3.isEmpty()) {
                hashSet.add(str3);
            }
        }
        return hashSet;
    }

    private static boolean putStringSet(String str, Set set) {
        StringBuilder sb = new StringBuilder();
        Iterator it = set.iterator();
        while (it.hasNext()) {
            sb.append((String) it.next()).append('\n');
        }
        KeyValueStore keyValueStore = Host.storage;
        if (keyValueStore == null) {
            return false;
        }
        keyValueStore.put(str, sb.toString());
        return true;
    }

    static synchronized boolean notificationHidden(String str) {
        boolean z;
        synchronized (YouTubeAuth.class) {
            z = Host.storage != null && stringSet("hidden_notifications_list").contains(str);
        }
        return z;
    }

    static synchronized void hideNotification(String str) throws IOException {
        synchronized (YouTubeAuth.class) {
            if (signedIn() && Host.storage != null) {
                HashSet hashSet = new HashSet(stringSet("hidden_notifications_list"));
                hashSet.add(str);
                if (!putStringSet("hidden_notifications_list", hashSet)) {
                    throw new IOException("Could not save hidden notification");
                }
                return;
            }
            throw new IOException("Notification session unavailable");
        }
    }

    static synchronized boolean channelDotRead(String str) {
        boolean z;
        synchronized (YouTubeAuth.class) {
            z = Host.storage != null && stringSet("read_channel_dots_list").contains(str);
        }
        return z;
    }

    static synchronized void markChannelDotRead(String str) throws IOException {
        synchronized (YouTubeAuth.class) {
            if (signedIn() && Host.storage != null) {
                HashSet hashSet = new HashSet(stringSet("read_channel_dots_list"));
                if (hashSet.add(str) && !putStringSet("read_channel_dots_list", hashSet)) {
                    throw new IOException("Could not save channel dot state");
                }
                return;
            }
            throw new IOException("Channel session unavailable");
        }
    }

    public static synchronized void savePhoto(String str) {
        synchronized (YouTubeAuth.class) {
            accountPhoto = str != null ? str : "";
            put(STORE_PHOTO, accountPhoto);
        }
    }

    public static synchronized void saveEmail(String str) {
        synchronized (YouTubeAuth.class) {
            accountEmail = str != null ? str : "";
            put(STORE_EMAIL, accountEmail);
        }
    }

    public static synchronized void saveDatasyncId(String str) {
        synchronized (YouTubeAuth.class) {
            datasyncId = str != null ? str : "";
            ownChannel = "";
            put(STORE_DATASYNC, datasyncId);
            put(STORE_CHANNEL, "");
        }
    }

    public static synchronized void selectChannel(String str, String str2, String str3, String str4, String str5) {
        synchronized (YouTubeAuth.class) {
            if (str != null) {
                if (!str.isEmpty()) {
                    datasyncId = str;
                    put(STORE_DATASYNC, datasyncId);
                }
            }
            if (str2 != null && !str2.isEmpty()) {
                accountName = str2;
                put(STORE_NAME, accountName);
            }
            if (str3 != null && !str3.isEmpty()) {
                savePhoto(str3);
            }
            if (str4 != null && !str4.isEmpty()) {
                saveEmail(str4);
            }
            saveOwnChannel(str5);
        }
    }

    private static void put(String str, String str2) {
        KeyValueStore keyValueStore = Host.storage;
        if (keyValueStore != null && !sessionHash.isEmpty()) {
            keyValueStore.put(str, str2);
        }
    }

    public static synchronized void saveOwnChannel(String str) {
        synchronized (YouTubeAuth.class) {
            ownChannel = str != null ? str : "";
            KeyValueStore keyValueStore = Host.storage;
            if (keyValueStore != null && !sessionHash.isEmpty()) {
                keyValueStore.put(STORE_CHANNEL, ownChannel);
            }
        }
    }

    public static String cookieHeader() {
        return cookieHeader;
    }

    public static void sign(Map map, String str) {
        if (!signedIn()) {
            return;
        }
        long currentTimeMillis = System.currentTimeMillis() / 1000;
        String lastPart = lastPart(datasyncId);
        String str2 = (!lastPart.isEmpty() ? lastPart + " " : "") + currentTimeMillis + " " + sapisid + " " + str;
        map.put("Cookie", cookieHeader);
        map.put("Authorization", "SAPISIDHASH " + currentTimeMillis + "_" + sha1(str2) + (!lastPart.isEmpty() ? "_u" : ""));
        map.put("Origin", str);
        map.put("X-Origin", str);
        map.put("X-Goog-AuthUser", "0");
    }

    private static String listAccountsEmail() {
        if (cookieHeader.isEmpty()) {
            return "";
        }
        try {
            Matcher matcher = Pattern.compile("[\\w.+-]+@[\\w.-]+\\.[A-Za-z]{2,}").matcher(HttpClient.getUrl("https://accounts.google.com/ListAccounts?listPages=0&json=standard", "Mozilla/5.0", cookieHeader));
            if (matcher.find()) {
                return matcher.group();
            }
            return "";
        } catch (Exception e) {
            Log.i("YouTubeAuth", "no email from ListAccounts");
            return "";
        }
    }

    private static String lastPart(String str) {
        String str2 = "";
        for (String str3 : str.split("\\|\\|")) {
            if (!str3.isEmpty()) {
                str2 = str3;
            }
        }
        return str2;
    }

    private static String nullToEmpty(String str) {
        return str != null ? str : "";
    }

    private static String emailLike(Object obj) {
        if (obj instanceof String) {
            String str = (String) obj;
            int indexOf = str.indexOf(64);
            if (indexOf > 0 && str.indexOf(32) < 0 && str.indexOf(46, indexOf) > indexOf) {
                return str;
            }
            return "";
        }
        if (obj instanceof JSONObject) {
            JSONObject jSONObject = (JSONObject) obj;
            Iterator<String> keys = jSONObject.keys();
            if (keys == null) {
                return "";
            }
            while (keys.hasNext()) {
                String emailLike = emailLike(jSONObject.opt(keys.next()));
                if (!emailLike.isEmpty()) {
                    return emailLike;
                }
            }
            return "";
        }
        if (obj instanceof JSONArray) {
            JSONArray jSONArray = (JSONArray) obj;
            for (int i = 0; i < jSONArray.length(); i++) {
                String emailLike2 = emailLike(jSONArray.opt(i));
                if (!emailLike2.isEmpty()) {
                    return emailLike2;
                }
            }
            return "";
        }
        return "";
    }

    private static String find(Object obj, String str) {
        if (!(obj instanceof JSONObject)) {
            if (obj instanceof JSONArray) {
                JSONArray jSONArray = (JSONArray) obj;
                for (int i = 0; i < jSONArray.length(); i++) {
                    String find = find(jSONArray.opt(i), str);
                    if (!find.isEmpty()) {
                        return find;
                    }
                }
                return "";
            }
            return "";
        }
        JSONObject jSONObject = (JSONObject) obj;
        Object opt = jSONObject.opt(str);
        if ((opt instanceof String) && !((String) opt).isEmpty()) {
            return (String) opt;
        }
        if (opt instanceof JSONObject) {
            JSONObject jSONObject2 = (JSONObject) opt;
            String optString = jSONObject2.optString("simpleText", "");
            if (optString.isEmpty() && jSONObject2.optJSONArray("runs") != null) {
                optString = jSONObject2.optJSONArray("runs").optJSONObject(0).optString("text", "");
            }
            if (!optString.isEmpty()) {
                return optString;
            }
        }
        Iterator<String> keys = jSONObject.keys();
        if (keys == null) {
            return "";
        }
        while (keys.hasNext()) {
            String find2 = find(jSONObject.opt(keys.next()), str);
            if (!find2.isEmpty()) {
                return find2;
            }
        }
        return "";
    }

    private static String sha1(String str) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1").digest(str.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format(Locale.US, "%02x", Integer.valueOf(b & 255)));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
