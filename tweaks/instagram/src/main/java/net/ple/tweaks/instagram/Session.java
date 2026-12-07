package net.ple.tweaks.instagram;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Today's API authenticates with {@code Authorization: Bearer IGT:2:<base64 of {"ds_user_id","sessionid"}>}; the
 * 2014 app keeps its session in cookies. The tweak hands the app {@code sessionid}/{@code ds_user_id} cookies and
 * rebuilds the bearer from them on every call, so the session lives where the app already keeps it.
 */
final class Session {
    final String userId;
    final String sessionId;

    Session(String userId, String sessionId) {
        this.userId = userId;
        this.sessionId = sessionId;
    }

    String bearer() {
        JSONObject o = new JSONObject();
        try {
            o.put("ds_user_id", userId);
            o.put("sessionid", sessionId);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return "Bearer IGT:2:" + B64.encode(PasswordCrypto.utf8(o.toString()));
    }

    /** From an {@code ig-set-authorization} header value; null when absent or unreadable. */
    static Session fromBearer(String header) {
        if (header == null) {
            return null;
        }
        int at = header.indexOf("IGT:2:");
        if (at < 0) {
            return null;
        }
        try {
            JSONObject o = new JSONObject(new String(B64.decode(header.substring(at + 6).trim()), "UTF-8"));
            return of(o.optString("ds_user_id", null), o.optString("sessionid", null));
        } catch (Exception e) {
            return null;
        }
    }

    /** From the app's {@code Cookie} header. */
    static Session fromCookies(String cookieHeader) {
        if (cookieHeader == null) {
            return null;
        }
        String sid = null;
        String uid = null;
        for (String part : cookieHeader.split(";")) {
            int eq = part.indexOf('=');
            if (eq < 0) {
                continue;
            }
            String k = part.substring(0, eq).trim();
            String v = part.substring(eq + 1).trim();
            if (k.equals("sessionid")) {
                sid = v;
            } else if (k.equals("ds_user_id")) {
                uid = v;
            }
        }
        return of(uid, sid);
    }

    /**
     * From what a user pasted as the {@code session_cookie} setting: the bare value, {@code sessionid=...}, or a
     * whole cookie line. The user id is the part of the session id before the first {@code :} ({@code %3A}).
     */
    static Session fromPasted(String pasted) {
        if (pasted == null) {
            return null;
        }
        String v = pasted.trim();
        int at = v.indexOf("sessionid=");
        if (at >= 0) {
            v = v.substring(at + "sessionid=".length());
        }
        int semi = v.indexOf(';');
        if (semi >= 0) {
            v = v.substring(0, semi);
        }
        v = v.trim().replace("\"", "").replace(":", "%3A");
        return of(null, v);
    }

    private static Session of(String uid, String sid) {
        if (sid == null || sid.length() < 8) {
            return null;
        }
        if (uid == null || uid.length() == 0) {
            int cut = sid.indexOf("%3A");
            uid = cut > 0 ? sid.substring(0, cut) : null;
        }
        if (uid == null || !uid.matches("[0-9]+")) {
            return null;
        }
        return new Session(uid, sid);
    }

    /** Set-Cookie values that put this session into the app's cookie store (no Secure flag: some calls are http). */
    String[] cookies() {
        String tail = "; Path=/; Max-Age=31536000; Expires=Thu, 01-Jan-2037 00:00:00 GMT";
        return new String[] {"sessionid=" + sessionId + tail, "ds_user_id=" + userId + tail,
                "csrftoken=missing" + tail};
    }
}
