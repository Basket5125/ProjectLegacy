package net.ple.tweaks.ytgdata;

import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import net.ple.sdk.KeyValueStore;
import net.ple.sdk.Settings;

/**
 * A signed-in YouTube session, the way a browser holds one. YouTube 5.x cannot mint a sign-in token on this phone
 * (Google answers {@code GoogleAuthException} for its 2014 scopes), and signed out, YouTube's own servers refuse the
 * video streams for this IP ({@code LOGIN_REQUIRED} / HTTP 403). So the user signs in once in a WebView in the PLE
 * manager ({@code YouTubeLoginActivity}); it hands the youtube.com session cookies to this tweak as the
 * {@code youtube_session} secret setting. Requests made with the web clients are then signed like youtube.com signs
 * its own: the cookies, and an {@code Authorization: SAPISIDHASH} header computed from SAPISID, the time and the origin.
 *
 * <p>The session cookies are account credentials: they are a {@code secret} setting (masked by the engine in logs) and
 * are never written to the log here. The derived account info (datasync id, email, own channel) is cached in the
 * tweak's {@link KeyValueStore}; nothing of the account leaves the phone except to youtube.com's own endpoints.
 */
final class YouTubeAuth {

    /** The cookies a signed-in youtube.com request carries. */
    static final String[] COOKIES = {"SID", "HSID", "SSID", "APISID", "SAPISID",
            "__Secure-1PSID", "__Secure-3PSID", "__Secure-1PAPISID", "__Secure-3PAPISID",
            "SIDCC", "__Secure-1PSIDCC", "__Secure-3PSIDCC", "LOGIN_INFO"};

    /** The secret setting the WebView login writes the cookie string into ("a=b; c=d"). */
    static final String SESSION_SETTING = "youtube_session";
    private static final String STORE_DATASYNC = "auth_datasync";
    private static final String STORE_EMAIL = "auth_email";
    private static final String STORE_CHANNEL = "auth_channel";
    private static final String STORE_PHOTO = "auth_photo";
    private static final String STORE_NAME = "auth_name";
    /** Hash of the cookie string the cached account info was derived from, so a new session re-reads the account. */
    private static final String STORE_SESSION_HASH = "auth_session_hash2";

    private static volatile String cookieHeader = "";
    private static volatile String sapisid = "";
    private static volatile String sessionHash = "";
    private static volatile boolean accountLoaded;
    private static volatile String datasyncId = "";
    private static volatile String accountEmail = "";
    private static volatile String ownChannel = "";
    private static volatile String accountPhoto = "";
    private static volatile String accountName = "";

    private YouTubeAuth() {
    }

    /** Set for the current request when the app sent no token: nothing in that answer may come from the account. */
    private static final ThreadLocal<Boolean> ANONYMOUS = new ThreadLocal<Boolean>();

    static void setAnonymous(boolean anonymous) {
        if (anonymous) {
            ANONYMOUS.set(Boolean.TRUE);
        } else {
            ANONYMOUS.remove();
        }
    }

    /** Re-reads the session from the setting; called on load and after the setting changes (tweak reload). */
    static synchronized void reload() {
        Settings s = Host.settings;
        String raw = null;
        if (s != null) {
            try {
                raw = s.getString(SESSION_SETTING);
            } catch (RuntimeException notDeclared) {
                raw = null;
            }
        }
        String before = sessionHash;
        parse(raw);
        if (!before.equals(sessionHash)) forgetAccount();
    }

    private static void forgetAccount() {
        // The lists read with the old session (subscriptions, playlists, feeds) were its own, and so were the
        // comments, notifications and community posts remembered for it.
        InnertubeEndpoint.forgetAccountLists();
        CommentActions.clear();
        NotificationActions.clear();
        InnertubeEndpoint.clearCommentMemory();
        ChannelEndpoint.clearCommunity();
        KeyValueStore store = Host.storage;
        if (store != null) {
            store.remove("hidden_notifications_list");
            store.remove("read_channel_dots_list");
        }
    }

    /** Tells that there is no web session: the account is the one whose token the app sends ({@link PhoneAccount}). */
    static final String PHONE_ACCOUNT_SETTING = "phone_account";
    private static volatile String phoneToken = "";

    static boolean usesPhoneAccount() {
        try {
            return Host.settings != null && "true".equals(Host.settings.getString(PHONE_ACCOUNT_SETTING));
        } catch (RuntimeException notDeclared) {
            return false;
        }
    }

    /** The Authorization header of the app's newest signed-in request. Never logged or stored. */
    static String phoneToken() {
        return phoneToken;
    }

    static void notePhoneToken(String authorization) {
        if (authorization == null || authorization.equals(phoneToken) || !authorization.startsWith("Bearer ")
                || !usesPhoneAccount()) return;
        phoneToken = authorization;
        accountLoaded = false; // Maybe another account's: what belongs to the old one goes when its id differs.
    }

    static boolean isAnonymousRequest() {
        return Boolean.TRUE.equals(ANONYMOUS.get());
    }

    private static void parse(String cookies) {
        Map<String, String> found = new LinkedHashMap<String, String>();
        if (cookies != null) {
            for (String part : cookies.split(";")) {
                int eq = part.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String name = part.substring(0, eq).trim();
                String value = part.substring(eq + 1).trim();
                for (String wanted : COOKIES) {
                    if (wanted.equals(name)) {
                        found.put(name, value);
                    }
                }
            }
        }
        String apisid = found.containsKey("SAPISID") ? found.get("SAPISID") : found.get("__Secure-3PAPISID");
        if (apisid == null || apisid.isEmpty() || !found.containsKey("SID")) {
            cookieHeader = "";
            sapisid = "";
            sessionHash = "";
            accountLoaded = true;
            datasyncId = accountEmail = ownChannel = accountPhoto = accountName = "";
            return;
        }
        if (!found.containsKey("SAPISID")) {
            found.put("SAPISID", apisid);
        }
        if (!found.containsKey("__Secure-3PAPISID")) {
            found.put("__Secure-3PAPISID", apisid);
        }
        StringBuilder header = new StringBuilder();
        for (Map.Entry<String, String> entry : found.entrySet()) {
            if (header.length() > 0) {
                header.append("; ");
            }
            header.append(entry.getKey()).append('=').append(entry.getValue());
        }
        cookieHeader = header.toString();
        sapisid = apisid;
        sessionHash = sha1(cookieHeader);
        loadCachedAccount();
    }

    /** Reads the cached account info if it belongs to the current session; otherwise it is fetched lazily. */
    private static void loadCachedAccount() {
        KeyValueStore store = Host.storage;
        if (store == null) {
            accountLoaded = false;
            return;
        }
        if (sessionHash.equals(nullToEmpty(store.get(STORE_SESSION_HASH)))) {
            datasyncId = nullToEmpty(store.get(STORE_DATASYNC));
            accountEmail = nullToEmpty(store.get(STORE_EMAIL));
            ownChannel = nullToEmpty(store.get(STORE_CHANNEL));
            accountPhoto = nullToEmpty(store.get(STORE_PHOTO));
            accountName = nullToEmpty(store.get(STORE_NAME));
            accountLoaded = true;
        } else {
            datasyncId = accountEmail = ownChannel = accountPhoto = accountName = "";
            accountLoaded = false;
        }
    }

    static boolean signedIn() {
        if (Boolean.TRUE.equals(ANONYMOUS.get())) {
            return false;
        }
        return usesPhoneAccount() ? !phoneToken.isEmpty() : !sapisid.isEmpty() && !cookieHeader.isEmpty();
    }

    /**
     * Reads the account behind the session once (datasync id, email, own channel, photo) with an InnerTube
     * {@code account/account_menu} call, and caches it. Safe to call on any request; it runs at most once per session.
     */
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
                if (usesPhoneAccount()) loadPhoneAccount(config);
                else loadAccount(config);
            } finally {
                LOADING.remove();
            }
        }
    }

    private static void loadPhoneAccount(Config config) {
        try {
            org.json.JSONObject accounts = InnertubeEndpoint.request("account/accounts_list",
                    InnertubeEndpoint.context(config), config);
            String id = find(accounts, "datasyncIdToken");
            if (!id.equals(datasyncId)) {
                forgetAccount();
                ownChannel = "";
            }
            datasyncId = id;
            accountName = find(accounts, "accountName");
            accountEmail = find(accounts, "accountByline");
            accountPhoto = thumbnail(accounts, "accountPhoto");
            if (ownChannel.isEmpty()) ownChannel = lookUpOwnChannel(config);
            accountLoaded = true;
        } catch (Exception e) {
            Log.w("YouTubeAuth", "phone account failed: " + e);
        }
    }

    /** The reentry guard: the account_menu request below runs on this thread and must not re-enter. */
    private static final ThreadLocal<Boolean> LOADING = new ThreadLocal<Boolean>();

    private static void loadAccount(Config config) {
            String datasync = "";
            String name = "";
            String email = "";
            try {
                org.json.JSONObject menu = InnertubeEndpoint.request("account/account_menu",
                        InnertubeEndpoint.context(config), config);
                datasync = find(menu, "datasyncId");
                name = find(menu, "accountName");
                email = find(menu, "email");
                if (email.isEmpty()) {
                    email = emailLike(menu);
                }
                String photo = thumbnail(menu, "accountPhoto");
                if (!photo.isEmpty()) {
                    accountPhoto = photo;
                }
                // The menu's "Your channel" item links to the account's own channel.
                java.util.regex.Matcher channel = java.util.regex.Pattern
                        .compile("\"browseId\":\"(UC[A-Za-z0-9_-]{22})\"").matcher(menu.toString());
                if (channel.find()) {
                    ownChannel = channel.group(1);
                }
            } catch (Exception e) {
                Log.w("YouTubeAuth", "account menu failed: " + e);
            }
            if (email.isEmpty()) {
                email = listAccountsEmail();
            }
            if (ownChannel.isEmpty()) {
                ownChannel = lookUpOwnChannel(config);
            }
            datasyncId = datasync;
            accountEmail = email;
            accountName = name.contains("@") ? "" : name;
            if (name.contains("@") && accountEmail.isEmpty()) {
                accountEmail = name;
            }
            accountLoaded = true;
            KeyValueStore store = Host.storage;
            if (store != null) {
                store.put(STORE_SESSION_HASH, sessionHash);
                store.put(STORE_DATASYNC, datasyncId);
                store.put(STORE_EMAIL, accountEmail);
                store.put(STORE_PHOTO, accountPhoto);
                store.put(STORE_NAME, accountName);
                store.put(STORE_CHANNEL, ownChannel);
            }
            Log.i("YouTubeAuth", "signed-in YouTube session ready" + (accountEmail.isEmpty() ? "" : " for an account"));
    }

    /** The account's display name; its email when the name is not known. */
    static String accountName() {
        return accountName.isEmpty() ? accountEmail : accountName;
    }

    /** The last (largest) thumbnail url of the first {key: {thumbnails: [...]}} in the tree, "" when none. */
    private static String thumbnail(Object node, String key) {
        if (node instanceof org.json.JSONObject) {
            org.json.JSONObject object = (org.json.JSONObject) node;
            org.json.JSONObject value = object.optJSONObject(key);
            org.json.JSONArray thumbs = value == null ? null : value.optJSONArray("thumbnails");
            if (thumbs != null && thumbs.length() > 0) {
                String url = thumbs.optJSONObject(thumbs.length() - 1).optString("url", "");
                if (!url.isEmpty()) {
                    return InnertubeEndpoint.absoluteUrl(url);
                }
            }
            java.util.Iterator<String> names = object.keys();
            while (names.hasNext()) {
                String found = thumbnail(object.opt(names.next()), key);
                if (!found.isEmpty()) {
                    return found;
                }
            }
        } else if (node instanceof org.json.JSONArray) {
            org.json.JSONArray array = (org.json.JSONArray) node;
            for (int i = 0; i < array.length(); i++) {
                String found = thumbnail(array.opt(i), key);
                if (!found.isEmpty()) {
                    return found;
                }
            }
        }
        return "";
    }

    /** The account's own channel id from its handle (accounts_list, then resolve_url); "" when it has none. */
    private static String lookUpOwnChannel(Config config) {
        try {
            org.json.JSONObject accounts = InnertubeEndpoint.request("account/accounts_list",
                    InnertubeEndpoint.context(config), config);
            java.util.regex.Matcher handle = java.util.regex.Pattern
                    .compile("\"isSelected\":true.*?\"channelHandle\":\\{\"simpleText\":\"(@[^\"]+)\"")
                    .matcher(accounts.toString());
            if (!handle.find()) {
                return "";
            }
            org.json.JSONObject resolved = InnertubeEndpoint.request("navigation/resolve_url",
                    InnertubeEndpoint.context(config).put("url", "https://www.youtube.com/" + handle.group(1)),
                    config);
            java.util.regex.Matcher id = java.util.regex.Pattern
                    .compile("\"browseId\":\"(UC[A-Za-z0-9_-]{22})\"").matcher(resolved.toString());
            return id.find() ? id.group(1) : "";
        } catch (Exception e) {
            Log.w("YouTubeAuth", "own channel lookup failed: " + e);
            return "";
        }
    }

    static String datasyncId() {
        return datasyncId;
    }

    static String accountPhoto() {
        return accountPhoto;
    }

    static String storedEmail() {
        return accountEmail;
    }

    /** The Google account on this phone that YouTube asked Play services a token for, or "" when not seen yet. */
    private static volatile String phoneAccount;

    static String phoneAccount() {
        String known = phoneAccount;
        if (known == null) {
            KeyValueStore store = Host.storage;
            String stored = store == null ? null : store.get("gms_account");
            known = stored == null ? "" : stored;
            phoneAccount = known;
        }
        return known;
    }

    /**
     * Kept from the app's token request (GmsAuthHandler): the newer apps look the account up on the
     * phone by the email this tweak lists, and Play services refuses tokens for an account the phone
     * does not have ("Long live credential not available"), so the list has to name this one.
     */
    static void notePhoneAccount(String email, boolean fromYouTube) {
        if (email == null || email.indexOf('@') < 1 || email.equals(phoneAccount())) return;
        // Another app's request only names the account until YouTube's own does.
        if (!fromYouTube && !phoneAccount().isEmpty()) return;
        phoneAccount = email;
        KeyValueStore store = Host.storage;
        if (store != null) store.put("gms_account", email);
    }

    /** The account's email, for the synthetic account the apps list; a fallback when unknown. */
    static String accountEmail() {
        if (!accountEmail.isEmpty()) {
            return accountEmail;
        }
        return "me@youtube.local";
    }

    static String ownChannel() {
        return ownChannel;
    }

    /**
     * A set of strings kept in the preferences as one line, one entry per line: the preferences'
     * own string sets only exist from Android 3.0, and this app runs on 2.3.
     */
    private static java.util.Set<String> stringSet(String key) {
        java.util.Set<String> set = new java.util.HashSet<String>();
        KeyValueStore store = Host.storage;
        String value = store == null ? null : store.get(key);
        if (value == null) value = "";
        for (String part : value.split("\n")) if (!part.isEmpty()) set.add(part);
        return set;
    }

    private static boolean putStringSet(String key, java.util.Set<String> set) {
        StringBuilder value = new StringBuilder();
        for (String part : set) value.append(part).append('\n');
        KeyValueStore store = Host.storage;
        if (store == null) return false;
        store.put(key, value.toString());
        return true;
    }

    static synchronized boolean notificationHidden(String key) {
        return Host.storage != null && stringSet("hidden_notifications_list").contains(key);
    }

    static synchronized void hideNotification(String key) throws java.io.IOException {
        if (!signedIn() || Host.storage == null) throw new java.io.IOException("Notification session unavailable");
        java.util.Set<String> hidden = new java.util.HashSet<String>(
                stringSet("hidden_notifications_list"));
        hidden.add(key);
        if (!putStringSet("hidden_notifications_list", hidden))
            throw new java.io.IOException("Could not save hidden notification");
    }

    static synchronized boolean channelDotRead(String channelId) {
        return Host.storage != null && stringSet("read_channel_dots_list").contains(channelId);
    }

    static synchronized void markChannelDotRead(String channelId) throws java.io.IOException {
        if (!signedIn() || Host.storage == null) throw new java.io.IOException("Channel session unavailable");
        java.util.Set<String> read = new java.util.HashSet<String>(
                stringSet("read_channel_dots_list"));
        if (read.add(channelId) && !putStringSet("read_channel_dots_list", read))
            throw new java.io.IOException("Could not save channel dot state");
    }

    static synchronized void saveOwnChannel(String channelId) {
        ownChannel = channelId == null ? "" : channelId;
        KeyValueStore store = Host.storage;
        if (store != null && !sessionHash.isEmpty()) {
            store.put(STORE_CHANNEL, ownChannel);
        }
    }

    static String cookieHeader() {
        return cookieHeader;
    }

    /**
     * Adds the session to a request for {@code origin} ("https://www.youtube.com"): the cookies,
     * SAPISIDHASH over "[datasync ]time SAPISID origin", the origin and the account index.
     */
    static void sign(Map<String, String> headers, String origin) {
        if (!signedIn()) {
            return;
        }
        long now = System.currentTimeMillis() / 1000;
        String user = lastPart(datasyncId);
        String input = (user.isEmpty() ? "" : user + " ") + now + " " + sapisid + " " + origin;
        headers.put("Cookie", cookieHeader);
        headers.put("Authorization", "SAPISIDHASH " + now + "_" + sha1(input) + (user.isEmpty() ? "" : "_u"));
        headers.put("Origin", origin);
        headers.put("X-Origin", origin);
        headers.put("X-Goog-AuthUser", "0");
    }

    /** The signed-in email from Google's ListAccounts, which the session cookies alone unlock. */
    private static String listAccountsEmail() {
        if (cookieHeader.isEmpty()) {
            return "";
        }
        try {
            String body = HttpClient.getUrl("https://accounts.google.com/ListAccounts?listPages=0&json=standard",
                    "Mozilla/5.0", cookieHeader);
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("[\\w.+-]+@[\\w.-]+\\.[A-Za-z]{2,}").matcher(body);
            if (m.find()) {
                return m.group();
            }
        } catch (Exception e) {
            // Only a fallback for the account label; the session works without it.
            Log.i("YouTubeAuth", "no email from ListAccounts");
        }
        return "";
    }

    /** DATASYNC_ID is "channel||user" or "user||"; the hash takes its last non-empty part. */
    private static String lastPart(String datasync) {
        String result = "";
        for (String part : datasync.split("\\|\\|")) {
            if (!part.isEmpty()) {
                result = part;
            }
        }
        return result;
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    /** First string value anywhere that looks like an email ("x@y.z", no spaces). */
    private static String emailLike(Object node) {
        if (node instanceof String) {
            String s = (String) node;
            int at = s.indexOf('@');
            if (at > 0 && s.indexOf(' ') < 0 && s.indexOf('.', at) > at) {
                return s;
            }
            return "";
        }
        if (node instanceof org.json.JSONObject) {
            org.json.JSONObject object = (org.json.JSONObject) node;
            java.util.Iterator<String> names = object.keys();
            if (names != null) {
                while (names.hasNext()) {
                    String found = emailLike(object.opt(names.next()));
                    if (!found.isEmpty()) {
                        return found;
                    }
                }
            }
        } else if (node instanceof org.json.JSONArray) {
            org.json.JSONArray array = (org.json.JSONArray) node;
            for (int i = 0; i < array.length(); i++) {
                String found = emailLike(array.opt(i));
                if (!found.isEmpty()) {
                    return found;
                }
            }
        }
        return "";
    }

    /** The first value of a key anywhere in the answer, as text (simpleText for a text object). */
    private static String find(Object node, String key) {
        if (node instanceof org.json.JSONObject) {
            org.json.JSONObject object = (org.json.JSONObject) node;
            Object value = object.opt(key);
            if (value instanceof String && !((String) value).isEmpty()) {
                return (String) value;
            }
            if (value instanceof org.json.JSONObject) {
                org.json.JSONObject text = (org.json.JSONObject) value;
                String simple = text.optString("simpleText", "");
                if (simple.isEmpty() && text.optJSONArray("runs") != null) {
                    simple = text.optJSONArray("runs").optJSONObject(0).optString("text", "");
                }
                if (!simple.isEmpty()) {
                    return simple;
                }
            }
            java.util.Iterator<String> names = object.keys();
            if (names != null) {
                while (names.hasNext()) {
                    String found = find(object.opt(names.next()), key);
                    if (!found.isEmpty()) {
                        return found;
                    }
                }
            }
        } else if (node instanceof org.json.JSONArray) {
            org.json.JSONArray array = (org.json.JSONArray) node;
            for (int i = 0; i < array.length(); i++) {
                String found = find(array.opt(i), key);
                if (!found.isEmpty()) {
                    return found;
                }
            }
        }
        return "";
    }

    private static String sha1(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1").digest(text.getBytes("UTF-8"));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format(Locale.US, "%02x", b & 0xff));
            }
            return hex.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
