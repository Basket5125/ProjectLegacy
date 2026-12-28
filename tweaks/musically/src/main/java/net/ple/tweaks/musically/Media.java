package net.ple.tweaks.musically;

import java.io.UnsupportedEncodingException;
import java.util.Locale;

/**
 * Links the old app can open. TikTok's media hosts need TLS that Android 4.x lacks, so pictures and videos go
 * through {@code http://www.musical.ly/ple/}. A picture link carries its target; only TikTok and iTunes media hosts are
 * accepted, so the route cannot be used to fetch anything else.
 */
final class Media {
    static final String BASE = "http://www.musical.ly/ple/";
    private static final String DIGITS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

    private Media() {
    }

    static String video(String id) {
        return BASE + "v/" + id + ".mp4";
    }

    static String file(String url, String extension) {
        return url == null || url.length() == 0 || !allowed(url) ? "" : BASE + "f/" + encode(url) + "." + extension;
    }

    /** The target of a {@link #file} name, or null when it is damaged or not allowed. */
    static String target(String name) {
        int dot = name.lastIndexOf('.');
        String url = decode(dot < 0 ? name : name.substring(0, dot));
        return url != null && allowed(url) ? url : null;
    }

    static boolean allowed(String url) {
        String h = host(url);
        return h.endsWith(".tiktokcdn.com") || h.endsWith(".tiktokcdn-eu.com") || h.endsWith(".tiktokcdn-us.com")
                || h.endsWith(".tiktok.com") || h.endsWith(".mzstatic.com") || h.endsWith(".itunes.apple.com");
    }

    /** The host of a plain https URL in lower case, else "". User info and ports are refused. */
    static String host(String url) {
        if (!url.startsWith("https://")) {
            return "";
        }
        int end = 8;
        while (end < url.length() && "/?#".indexOf(url.charAt(end)) < 0) {
            end++;
        }
        String h = url.substring(8, end);
        return h.indexOf('@') >= 0 || h.indexOf(':') >= 0 || h.indexOf('\\') >= 0 ? "" : h.toLowerCase(Locale.US);
    }

    private static String encode(String s) {
        byte[] b;
        try {
            b = s.getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
        StringBuilder out = new StringBuilder(b.length * 4 / 3 + 3);
        for (int i = 0; i < b.length; i += 3) {
            int left = b.length - i;
            int v = (b[i] & 255) << 16 | (left > 1 ? (b[i + 1] & 255) << 8 : 0) | (left > 2 ? b[i + 2] & 255 : 0);
            out.append(DIGITS.charAt(v >> 18)).append(DIGITS.charAt(v >> 12 & 63));
            if (left > 1) {
                out.append(DIGITS.charAt(v >> 6 & 63));
            }
            if (left > 2) {
                out.append(DIGITS.charAt(v & 63));
            }
        }
        return out.toString();
    }

    private static String decode(String s) {
        byte[] out = new byte[s.length() * 3 / 4];
        int bits = 0;
        int have = 0;
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            int d = DIGITS.indexOf(s.charAt(i));
            if (d < 0) {
                return null;
            }
            bits = bits << 6 | d;
            have += 6;
            if (have >= 8) {
                have -= 8;
                out[n++] = (byte) (bits >> have);
            }
        }
        try {
            return new String(out, 0, n, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
