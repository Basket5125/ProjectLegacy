package net.ple.tweaks.playmusic;

import java.io.UnsupportedEncodingException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pictures. The app's own TLS cannot load them from YouTube, so they get an address on a host this tweak answers for,
 * with the real one inside. The app puts the size it wants in front of the last part ("/w200-h200/") or "=…" at the end.
 */
final class Art {
    static final String PATH = "/music/ple-art/";
    private static final String ADDRESS = "http://android.clients.google.com" + PATH;
    static final String VIDEO = "video:";
    /** Left, top, right and bottom edge in 1/65536 of the picture. */
    private static final String[] QUARTERS = {"-fcrop64=1,000000007fff7fff", "-fcrop64=1,7fff0000ffff7fff",
        "-fcrop64=1,00007fff7fffffff", "-fcrop64=1,7fff7fffffffffff"};
    private static final String DIGITS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
    /** Nothing else is loaded for whoever asks. */
    private static final Pattern ALLOWED = Pattern.compile(
            "https://([a-z0-9-]+\\.)*(googleusercontent\\.com|ggpht\\.com|ytimg\\.com)/[^\\s]*");
    private static final Pattern SIZE = Pattern.compile("=(w\\d+-h\\d+|s\\d+)[^/]*$");
    private static final Pattern WANTED = Pattern.compile("w(\\d{1,4})-h\\d{1,4}");

    private Art() {
    }

    static String address(String url) {
        try {
            byte[] b = url.getBytes("UTF-8");
            StringBuilder s = new StringBuilder(ADDRESS);
            for (int i = 0; i < b.length; i += 3) {
                int left = b.length - i;
                int v = (b[i] & 0xff) << 16 | (left > 1 ? (b[i + 1] & 0xff) << 8 : 0) | (left > 2 ? b[i + 2] & 0xff : 0);
                for (int n = 0; n < Math.min(4, left + 1); n++) {
                    s.append(DIGITS.charAt(v >> 18 - 6 * n & 63));
                }
            }
            return s.toString();
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** What stands for the cover of a song: for a music video not its picture, but the name to look for a cover with. */
    static String of(Song s) {
        return s.video ? VIDEO + s.videoId : s.thumb;
    }

    /** The app makes a playlist's cover of four pictures: these are the quarters of one. */
    static String quarter(String url, int n) {
        return url + "#" + n;
    }

    /** What is inside an address of {@link #address}, or "". */
    static String inside(String id) {
        int end = id.indexOf('=');
        id = end < 0 ? id : id.substring(0, end);
        StringBuilder s = new StringBuilder();
        int v = 0;
        int bits = 0;
        for (int i = 0; i < id.length(); i++) {
            int d = DIGITS.indexOf(id.charAt(i));
            if (d < 0) {
                return "";
            }
            v = v << 6 | d;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                s.append((char) (v >> bits & 0xff)); // addresses are ASCII
            }
        }
        return s.toString();
    }

    /** The picture's real address in the wanted size ("w200-h200" or null), or "" for one that is not allowed. */
    static String sized(String url, String size) {
        int part = url.lastIndexOf('#');
        String cut = part < 0 ? "" : QUARTERS[url.charAt(url.length() - 1) & 3];
        url = part < 0 ? url : url.substring(0, part);
        if (!ALLOWED.matcher(url).matches()) {
            return "";
        }
        Matcher m = SIZE.matcher(url);
        if (!m.find()) {
            return url;
        }
        Matcher w = WANTED.matcher(size == null ? "" : size);
        int px = w.matches() ? Math.max(64, Math.min(1080, Integer.parseInt(w.group(1)))) : 544;
        return url.substring(0, m.start()) + "=w" + px + "-h" + px + "-l90-rj" + cut;
    }
}
