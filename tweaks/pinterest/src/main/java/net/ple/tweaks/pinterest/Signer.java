package net.ple.tweaks.pinterest;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * The v3 API request signature. Pinterest's Android client id 1431602 is the same in the 2014 app and today's app,
 * and so is the scheme: {@code client_id} and {@code timestamp} query parameters plus an {@code oauth_signature}
 * that is HMAC-SHA256 (hex) over {@code METHOD&enc(url without query)&k=enc(v)&...} with every query and form
 * parameter sorted by name. The 2014 app signed only its sign-in calls; today's server wants every call without an
 * access token signed, so the tweak (re)signs every request it forwards.
 */
final class Signer {
    static final String CLIENT_ID = "1431602";
    /** Shipped in both apps (the old one hides it in a drawable); not a user secret. */
    private static final String CLIENT_SECRET = "492124fd20e80e0f678f7a03344875f9b6234e2b";

    private Signer() {
    }

    /** True for the parameters the signer owns; they are dropped from the app's query before re-signing. */
    static boolean isSignatureParam(String name) {
        return "client_id".equals(name) || "timestamp".equals(name) || "oauth_signature".equals(name);
    }

    /**
     * @param baseUrl absolute URL without the query
     * @param query the app's query parameters without the signature parameters
     * @param form form-encoded body parameters (empty for other bodies)
     * @return {@code baseUrl?query&client_id=..&timestamp=..&oauth_signature=..}
     */
    static String signedUrl(String method, String baseUrl, List<String[]> query, List<String[]> form, long epochSeconds) {
        String ts = Long.toString(epochSeconds);
        List<String[]> all = new ArrayList<String[]>(query);
        all.addAll(form);
        all.add(new String[] {"client_id", CLIENT_ID});
        all.add(new String[] {"timestamp", ts});
        StringBuilder url = new StringBuilder(baseUrl).append('?');
        for (String[] p : query) {
            url.append(enc(p[0])).append('=').append(enc(p[1])).append('&');
        }
        url.append("client_id=").append(CLIENT_ID).append("&timestamp=").append(ts);
        url.append("&oauth_signature=").append(signature(method, baseUrl, all));
        return url.toString();
    }

    static String signature(String method, String baseUrl, List<String[]> params) {
        List<String[]> sorted = new ArrayList<String[]>(params);
        Collections.sort(sorted, new Comparator<String[]>() { // stable: equal names keep their order
            @Override
            public int compare(String[] a, String[] b) {
                return a[0].compareTo(b[0]);
            }
        });
        StringBuilder sb = new StringBuilder(method).append('&').append(urlEncode(baseUrl));
        for (String[] p : sorted) {
            sb.append('&').append(p[0]).append('=').append(enc(p[1]));
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(CLIENT_SECRET.getBytes("UTF-8"), "HmacSHA256"));
            byte[] h = mac.doFinal(sb.toString().getBytes("UTF-8"));
            StringBuilder hex = new StringBuilder(h.length * 2);
            for (byte b : h) {
                hex.append(Character.forDigit((b >> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }

    /** The apps' encoder: URLEncoder with %20 for space, %2A for '*', and '~' unescaped. */
    static String enc(String s) {
        return urlEncode(s).replace("+", "%20").replace("*", "%2A").replace("%7E", "~");
    }

    private static String urlEncode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Parses {@code a=1&b=2} (query string or form body); {@code null}/empty gives an empty list. */
    static List<String[]> parseForm(String s) {
        List<String[]> out = new ArrayList<String[]>();
        if (s == null || s.length() == 0) {
            return out;
        }
        for (String part : s.split("&")) {
            if (part.length() == 0) {
                continue;
            }
            int eq = part.indexOf('=');
            String k = eq < 0 ? part : part.substring(0, eq);
            String v = eq < 0 ? "" : part.substring(eq + 1);
            out.add(new String[] {decode(k), decode(v)});
        }
        return out;
    }

    private static String decode(String s) {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    /** Value of the first parameter called {@code name}, or null. */
    static String param(List<String[]> params, String name) {
        for (String[] p : params) {
            if (p[0].equals(name)) {
                return p[1];
            }
        }
        return null;
    }
}
