package net.ple.tweaks.instagram;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

/** Ordered url-encoded parameters, and the 2014 app's {@code signed_body=<hmac>.<json>} envelope. */
final class Form {
    final List<String[]> params = new ArrayList<String[]>();

    static Form parse(String s) {
        Form f = new Form();
        if (s == null || s.length() == 0) {
            return f;
        }
        for (String part : s.split("&")) {
            if (part.length() == 0) {
                continue;
            }
            int eq = part.indexOf('=');
            f.add(dec(eq < 0 ? part : part.substring(0, eq)), eq < 0 ? "" : dec(part.substring(eq + 1)));
        }
        return f;
    }

    Form add(String k, String v) {
        params.add(new String[] {k, v});
        return this;
    }

    String get(String k) {
        for (String[] p : params) {
            if (p[0].equals(k)) {
                return p[1];
            }
        }
        return null;
    }

    Form without(String k) {
        Form f = new Form();
        for (String[] p : params) {
            if (!p[0].equals(k)) {
                f.params.add(p);
            }
        }
        return f;
    }

    /** The JSON inside the app's {@code signed_body}, or null when the body is not signed. */
    JSONObject signedJson() {
        String sb = get("signed_body");
        if (sb == null) {
            return null;
        }
        int dot = sb.indexOf('.');
        try {
            return new JSONObject(sb.substring(dot + 1));
        } catch (Exception e) {
            return null;
        }
    }

    /** Today's servers take {@code signed_body=SIGNATURE.<json>} with no key version. */
    static Form signed(JSONObject json) {
        return new Form().add("signed_body", "SIGNATURE." + json.toString());
    }

    String encode() {
        StringBuilder b = new StringBuilder();
        for (String[] p : params) {
            if (b.length() > 0) {
                b.append('&');
            }
            b.append(enc(p[0])).append('=').append(enc(p[1]));
        }
        return b.toString();
    }

    static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    static String dec(String s) {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }
}
