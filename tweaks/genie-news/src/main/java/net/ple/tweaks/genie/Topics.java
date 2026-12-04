package net.ple.tweaks.genie;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Classic Google News section ids (as the app stores them) mapped to today's Google News RSS sections and to
 * display names. Names are English and Polish; anything else falls back to English.
 */
final class Topics {

    /** id to {RSS section or null for top stories, English name, Polish name}. */
    static final Map<String, String[]> ALL = new LinkedHashMap<String, String[]>();

    static {
        ALL.put("h", new String[] {null, "Top Stories", "Najważniejsze"});
        ALL.put("w", new String[] {"WORLD", "World", "Świat"});
        ALL.put("n", new String[] {"NATION", "Nation", "Kraj"});
        ALL.put("b", new String[] {"BUSINESS", "Business", "Biznes"});
        ALL.put("tc", new String[] {"TECHNOLOGY", "Sci/Tech", "Technologia"});
        ALL.put("e", new String[] {"ENTERTAINMENT", "Entertainment", "Rozrywka"});
        ALL.put("s", new String[] {"SPORTS", "Sports", "Sport"});
        ALL.put("snc", new String[] {"SCIENCE", "Science", "Nauka"});
        ALL.put("m", new String[] {"HEALTH", "Health", "Zdrowie"});
    }

    private Topics() {
    }

    static String name(String id, String language) {
        String[] t = ALL.get(id);
        if (t == null) {
            return id;
        }
        return "pl".equals(language) ? t[2] : t[1];
    }

    /** RSS URL for a section id, or a search feed for unknown ids / custom topics. */
    static String feedUrl(String id, boolean custom, String language, String country) {
        String params = "hl=" + language + "-" + country + "&gl=" + country + "&ceid=" + country + ":" + language;
        String[] t = custom ? null : ALL.get(id);
        if (t == null) {
            return "https://news.google.com/rss/search?q=" + urlEncode(id) + "&" + params;
        }
        if (t[0] == null) {
            return "https://news.google.com/rss?" + params;
        }
        return "https://news.google.com/rss/headlines/section/topic/" + t[0] + "?" + params;
    }

    /** Body of {@code /m/gne/newsTopics?hl=}: one {@code id,Name} per line (DataService.requestTopicList). */
    static String topicList(String language) {
        StringBuilder sb = new StringBuilder();
        for (String id : ALL.keySet()) {
            sb.append(id).append(',').append(name(id, language).replace(',', ' ')).append('\n');
        }
        return sb.toString();
    }

    private static String urlEncode(String s) {
        try {
            return java.net.URLEncoder.encode(s, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e.toString());
        }
    }
}
