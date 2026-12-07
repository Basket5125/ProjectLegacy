package net.ple.tweaks.pinterest;

import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** v3 response envelopes ({@code status/code/message/data}) and the body rewrites applied to forwarded answers. */
final class ApiJson {
    private static final Pattern PINIMG_HTTPS = Pattern.compile("https:(\\\\?/\\\\?/)([a-z0-9-]+\\.pinimg\\.com)");

    private ApiJson() {
    }

    static String success(Object data) {
        JSONObject o = new JSONObject();
        try {
            o.put("status", "success");
            o.put("code", 0);
            o.put("message", "ok");
            o.put("data", data == null ? JSONObject.NULL : data);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return o.toString();
    }

    static JSONObject object(String key, String value) {
        JSONObject o = new JSONObject();
        try {
            o.put(key, value);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return o;
    }

    static String emptyList() {
        return success(new JSONArray());
    }

    static String failure(int code, String message, String detail) {
        JSONObject o = new JSONObject();
        try {
            o.put("status", "failure");
            o.put("code", code);
            o.put("message", message);
            o.put("message_detail", detail);
            o.put("data", JSONObject.NULL);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return o.toString();
    }

    /** https://x.pinimg.com links (plain or with escaped slashes) to http://, which old Android loads reliably. */
    static String imagesToHttp(String body) {
        return PINIMG_HTTPS.matcher(body).replaceAll("http:$1$2");
    }

    /** The envelope's {@code code}, or -1 when the body is not a v3 envelope. */
    static int code(String body) {
        try {
            return new JSONObject(body).optInt("code", -1);
        } catch (JSONException e) {
            return -1;
        }
    }

    /**
     * A failed sign-in answer with a hint appended to its message, so the toast/dialog the old app shows tells the
     * user about guest mode and the token setting. Non-envelope bodies are returned unchanged.
     */
    static String withLoginHint(String body) {
        try {
            JSONObject o = new JSONObject(body);
            String hint = "PLE: sign in as \"guest\" to browse without an account, or set an access token in the tweak settings.";
            String msg = o.optString("message", "");
            o.put("message", msg.length() == 0 ? hint : msg + " " + hint);
            String detail = o.optString("message_detail", "");
            o.put("message_detail", detail.length() == 0 ? hint : detail + " " + hint);
            return o.toString();
        } catch (JSONException e) {
            return body;
        }
    }
}
