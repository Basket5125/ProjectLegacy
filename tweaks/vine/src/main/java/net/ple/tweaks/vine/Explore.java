package net.ple.tweaks.vine;

import java.util.List;
import org.json.JSONObject;

/** The page inside the Explore tab, which Vine's website used to serve, and the channels behind it. */
final class Explore {
    /** Vine's channels as {number, name, colour, diVine's category}. */
    static final String[][] CHANNELS = {
        {"1", "Comedy", "ff794d", "comedy"}, {"2", "Animals", "68bf60", "animals"}, {"3", "Art", "d54aa4", "art"},
        {"4", "Music & Dance", "9c5fd9", "music"}, {"5", "Dance", "5f6fd9", "dance"},
        {"6", "Sports", "51b0e5", "sports"}, {"7", "Family", "f7a63c", "family"}, {"8", "Food", "f2555c", "food"},
        {"9", "Nature", "3aa76d", "nature"}, {"10", "Places", "2f9fb5", "travel"},
        {"11", "Games", "6b6f7a", "gaming"}, {"12", "Style", "e0588f", "fashion"}, {"13", "Pets", "a3793f", "pets"},
        {"14", "Pranks", "d9534f", "pranks"}, {"15", "Animation", "4a90d9", "animation"}, {"16", "Cars", "4d5b66", "automotive"},
    };

    private Explore() {
    }

    static String category(String channel) {
        for (String[] c : CHANNELS) {
            if (c[0].equals(channel)) {
                return c[3];
            }
        }
        return null;
    }

    static String page(List<JSONObject> tags) {
        StringBuilder h = new StringBuilder("<!DOCTYPE html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" "
                + "content=\"width=device-width,initial-scale=1,user-scalable=no\"><title>Explore</title><style>"
                + "*{-webkit-tap-highlight-color:rgba(0,0,0,.15)}body{margin:0;padding:6px;background:#f2f2f2;"
                + "font-family:'Roboto Light',Roboto,sans-serif;font-size:16px}"
                + "a{display:block;float:left;box-sizing:border-box;-webkit-box-sizing:border-box;text-decoration:none;"
                + "color:#fff;border:3px solid #f2f2f2;padding:0 12px;overflow:hidden;white-space:nowrap}"
                + ".w{width:100%;height:76px;line-height:70px;font-size:21px}.h{width:50%;height:66px;line-height:60px}"
                + "h2{clear:both;margin:0;padding:16px 6px 6px;font-size:13px;color:#888;font-weight:normal;"
                + "text-transform:uppercase}.t{width:auto;height:42px;line-height:36px;background:#fff;color:#00a37a}"
                + "</style></head><body>");
        link(h, "w", "00bf8f", "vine://popular-now", "Popular now");
        link(h, "h", "00a37a", "vine://trending-people", "On the rise");
        link(h, "h", "2b8f78", "vine://timelines/ple/best?title=Most+loops", "Most loops");
        h.append("<h2>Channels</h2>");
        for (String[] c : CHANNELS) {
            link(h, "h", c[2], "vine://channels/" + c[0] + "?name=" + Divine.encode(c[1]) + "&navRGB=" + c[2]
                    + "&titleRGB=ffffff&showRecent=1", c[1]);
        }
        if (!tags.isEmpty()) {
            h.append("<h2>Tags</h2>");
            for (JSONObject t : tags) {
                String tag = t.optString("hashtag");
                if (tag.length() > 0) {
                    link(h, "t", null, "vine://tag/" + Divine.encode(tag), "#" + tag);
                }
            }
        }
        return h.append("</body></html>").toString();
    }

    private static void link(StringBuilder h, String kind, String colour, String to, String text) {
        h.append("<a class=\"").append(kind).append('"');
        if (colour != null) {
            h.append(" style=\"background:#").append(colour).append('"');
        }
        h.append(" href=\"").append(escape(to)).append("\">").append(escape(text)).append("</a>");
    }

    static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
