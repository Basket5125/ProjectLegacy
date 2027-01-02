package net.ple.tweaks.spotify;

import java.io.File;
import java.io.IOException;
import java.net.URLEncoder;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The user's own Spotify account. They allow it on spotify.com/pair with a code, so the password is never typed into
 * the old app or PLE; what Spotify gives in return is kept in a file only PLE can read.
 */
final class Account {
    /** Spotify's desktop player, as in librespot. */
    private static final String CLIENT = "65b708073fc0480ea92a077233ca87bd";
    private static final String ACCOUNTS = "https://accounts.spotify.com/";
    private static final String SCOPES = "streaming,user-read-private,playlist-read,playlist-read-private,"
            + "playlist-read-collaborative,playlist-modify,playlist-modify-private,playlist-modify-public,"
            + "user-library-read,user-library-modify,user-follow-read,user-follow-modify,user-top-read,"
            + "user-read-recently-played";
    private static final String AGENT = "Spotify/124200290 Linux/0 (librespot)";
    private final Web web;
    private final Lines file;
    private String refresh = "";
    private String device = "";
    private String user = "";
    private String access = "";
    private long accessEnds;
    private String client = "";
    private long clientEnds;

    Account(Web web, File file) {
        this.web = web;
        this.file = new Lines(file);
        for (String l : this.file.read()) {
            try {
                JSONObject o = new JSONObject(l);
                refresh = o.optString("refresh");
                device = o.optString("device");
                user = o.optString("user");
            } catch (JSONException e) {
                refresh = "";
            }
        }
        if (device.length() == 0) {
            device = UUID.randomUUID().toString();
        }
    }

    synchronized boolean signedIn() {
        return refresh.length() > 0;
    }

    String device() {
        return device;
    }

    synchronized void signOut() {
        refresh = "";
        access = "";
        accessEnds = 0;
        user = "";
        save();
    }

    /** The name of the account, known once it was connected. */
    synchronized String user() {
        return user;
    }

    synchronized void user(String name) {
        if (!name.equals(user)) {
            user = name;
            save();
        }
    }

    private void save() {
        try {
            file.write(new JSONObject().put("refresh", refresh).put("device", device).put("user", user)
                    + "\n");
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A code to type on spotify.com/pair. */
    static final class Code {
        final String code;
        final String address;
        private final String secret;
        private final long ends;
        private final long every;

        Code(JSONObject o) throws JSONException {
            code = o.getString("user_code");
            address = o.optString("verification_uri", "https://spotify.com/pair");
            secret = o.getString("device_code");
            ends = System.currentTimeMillis() + o.optInt("expires_in", 3600) * 1000L;
            every = Math.max(5, o.optInt("interval", 5)) * 1000L;
        }
    }

    Code askForCode() throws IOException {
        try {
            return new Code(form("oauth2/device/authorize", "client_id", CLIENT, "scope", SCOPES));
        } catch (JSONException e) {
            throw new IOException("no code from Spotify");
        }
    }

    /** Waits until the user typed the code. False when it ran out or they said no. */
    boolean await(Code c) throws IOException, InterruptedException {
        long pause = c.every;
        while (System.currentTimeMillis() < c.ends) {
            Thread.sleep(pause);
            try {
                take(form("api/token", "client_id", CLIENT, "grant_type",
                        "urn:ietf:params:oauth:grant-type:device_code", "device_code", c.secret));
                return true;
            } catch (Denied e) {
                if ("slow_down".equals(e.why)) {
                    pause += 5000;
                } else if (!"authorization_pending".equals(e.why)) {
                    return false;
                }
            }
        }
        return false;
    }

    private synchronized void take(JSONObject o) throws IOException {
        access = o.optString("access_token");
        if (access.length() == 0) {
            throw new IOException("no token from Spotify");
        }
        accessEnds = System.currentTimeMillis() + (o.optInt("expires_in", 3600) - 60) * 1000L;
        if (o.optString("refresh_token").length() > 0) {
            refresh = o.optString("refresh_token");
        }
        save();
    }

    private static final class Denied extends IOException {
        private static final long serialVersionUID = 1L;
        final String why;

        Denied(String why) {
            super("Spotify: " + why);
            this.why = why;
        }
    }

    private JSONObject form(String path, String... pairs) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < pairs.length; i += 2) {
            b.append(i > 0 ? "&" : "").append(pairs[i]).append('=').append(URLEncoder.encode(pairs[i + 1], "UTF-8"));
        }
        Map<String, String> h = new HashMap<String, String>();
        h.put("Content-Type", "application/x-www-form-urlencoded");
        h.put("User-Agent", AGENT);
        Web.Answer a = web.send("POST", ACCOUNTS + path, h, Bytes.utf8(b.toString()));
        try {
            JSONObject o = new JSONObject(Bytes.utf8(a.body));
            if (a.status != 200) {
                throw new Denied(o.optString("error", "HTTP " + a.status));
            }
            return o;
        } catch (JSONException e) {
            throw new IOException("HTTP " + a.status + " from accounts.spotify.com");
        }
    }

    /** The token for everything else; lives for an hour. */
    synchronized String access() throws IOException {
        if (System.currentTimeMillis() >= accessEnds) {
            if (refresh.length() == 0) {
                throw new IOException("not signed in to Spotify");
            }
            try {
                take(form("api/token", "client_id", CLIENT, "grant_type", "refresh_token", "refresh_token", refresh));
            } catch (Denied e) {
                if ("invalid_grant".equals(e.why)) {
                    signOut(); // taken back on the account's page
                }
                throw e;
            }
        }
        return access;
    }

    private synchronized String client() throws IOException {
        if (System.currentTimeMillis() >= clientEnds) {
            Map<String, String> h = new HashMap<String, String>();
            h.put("Accept", "application/x-protobuf");
            h.put("Content-Type", "application/x-protobuf");
            h.put("User-Agent", AGENT);
            Proto linux = new Proto().str(1, "Linux").str(2, "0").str(3, "0").str(4, "arm");
            Web.Answer a = web.send("POST", "https://clienttoken.spotify.com/v1/clienttoken", h, new Proto().num(1, 1)
                    .msg(2, new Proto().str(1, "1.2.52.442").str(2, CLIENT)
                            .msg(3, new Proto().msg(1, new Proto().msg(5, linux)).str(2, device))).build());
            Proto.Msg granted = Proto.parse(a.body).msg(2);
            if (a.status != 200 || granted.str(1).length() == 0) {
                throw new IOException("no client token, HTTP " + a.status);
            }
            client = granted.str(1);
            clientEnds = System.currentTimeMillis() + Math.max(600, granted.num(3, 7200)) * 1000L;
        }
        return client;
    }

    /** A request to Spotify's servers in the name of the account; {@code path} starts with a slash. */
    Web.Answer call(String method, String path, String accept, String type, byte[] body) throws IOException {
        Map<String, String> h = new HashMap<String, String>();
        h.put("Authorization", "Bearer " + access());
        h.put("client-token", client());
        h.put("User-Agent", AGENT);
        if (accept != null) {
            h.put("Accept", accept);
        }
        if (type != null) {
            h.put("Content-Type", type);
        }
        return web.send(method, path.startsWith("https:") ? path : "https://spclient.wg.spotify.com" + path, h, body);
    }
}
