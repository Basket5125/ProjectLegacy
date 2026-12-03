package net.ple.tweaks.genie;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Tolerant parser for the Google News RSS feed (plain RSS 2.0: item/title/link/guid/pubDate/description/source).
 * Hand-written on purpose: it runs unchanged on Android 2.3+ and in JVM tests, and the feed is simple.
 */
final class Rss {

    private Rss() {
    }

    /** Fields of one {@code <item>}, entities decoded, HTML stripped from the description. */
    static final class Item {
        String title;
        String link;
        String guid;
        long timeMillis;
        String description;
        String source;
    }

    static List<Item> parse(String xml, int max) {
        List<Item> items = new ArrayList<Item>();
        int pos = 0;
        while (items.size() < max) {
            int start = xml.indexOf("<item>", pos);
            if (start < 0) {
                break;
            }
            int end = xml.indexOf("</item>", start);
            if (end < 0) {
                break;
            }
            String body = xml.substring(start + 6, end);
            pos = end + 7;
            Item it = new Item();
            it.title = text(body, "title");
            it.link = text(body, "link");
            it.guid = text(body, "guid");
            it.source = text(body, "source");
            it.description = stripHtml(text(body, "description"));
            it.timeMillis = parseDate(text(body, "pubDate"));
            if (it.title != null && it.link != null) {
                // Google News titles end with " - Source"; the app shows the source separately.
                if (it.source != null && it.title.endsWith(" - " + it.source)) {
                    it.title = it.title.substring(0, it.title.length() - it.source.length() - 3);
                }
                items.add(it);
            }
        }
        return items;
    }

    private static String text(String body, String tag) {
        int open = body.indexOf("<" + tag);
        if (open < 0) {
            return null;
        }
        int gt = body.indexOf('>', open);
        if (gt < 0) {
            return null;
        }
        if (body.charAt(gt - 1) == '/') {
            return null; // self-closing
        }
        int close = body.indexOf("</" + tag + ">", gt);
        if (close < 0) {
            return null;
        }
        String raw = body.substring(gt + 1, close).trim();
        if (raw.startsWith("<![CDATA[") && raw.endsWith("]]>")) {
            raw = raw.substring(9, raw.length() - 3);
        }
        return decodeEntities(raw).trim();
    }

    static String stripHtml(String html) {
        if (html == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder(html.length());
        boolean inTag = false;
        for (int i = 0; i < html.length(); i++) {
            char c = html.charAt(i);
            if (c == '<') {
                inTag = true;
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != ' ') {
                    sb.append(' ');
                }
            } else if (c == '>') {
                inTag = false;
            } else if (!inTag) {
                sb.append(c);
            }
        }
        return decodeEntities(sb.toString()).replaceAll("\\s+", " ").trim();
    }

    static String decodeEntities(String s) {
        if (s.indexOf('&') < 0) {
            return s;
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int semi = c == '&' ? s.indexOf(';', i) : -1;
            if (semi > i && semi - i <= 10) {
                String ent = s.substring(i + 1, semi);
                String rep = null;
                if (ent.equals("amp")) {
                    rep = "&";
                } else if (ent.equals("lt")) {
                    rep = "<";
                } else if (ent.equals("gt")) {
                    rep = ">";
                } else if (ent.equals("quot")) {
                    rep = "\"";
                } else if (ent.equals("apos")) {
                    rep = "'";
                } else if (ent.equals("nbsp")) {
                    rep = " ";
                } else if (ent.startsWith("#x") || ent.startsWith("#X")) {
                    rep = codePoint(ent.substring(2), 16);
                } else if (ent.startsWith("#")) {
                    rep = codePoint(ent.substring(1), 10);
                }
                if (rep != null) {
                    sb.append(rep);
                    i = semi;
                    continue;
                }
            }
            sb.append(c);
        }
        return sb.toString();
    }

    private static String codePoint(String digits, int radix) {
        try {
            int cp = Integer.parseInt(digits, radix);
            return cp > 0 && cp <= 0x10ffff ? new String(Character.toChars(cp)) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static long parseDate(String rfc822) {
        if (rfc822 == null) {
            return 0;
        }
        SimpleDateFormat f = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("GMT"));
        try {
            return f.parse(rfc822).getTime();
        } catch (ParseException e) {
            return 0;
        }
    }
}
