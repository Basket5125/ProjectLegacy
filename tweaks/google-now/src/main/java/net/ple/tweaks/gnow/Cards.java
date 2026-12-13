package net.ple.tweaks.gnow;

import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.ple.sdk.Logger;
import net.ple.sdk.Settings;
import net.ple.sdk.TweakContext;
import net.ple.sdk.UpstreamClient;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;

/**
 * Builds the Sidekick configuration and the cards. Field numbers are those of the app's
 * {@code com.google.geo.sidekick.Sidekick$*} protobuf-micro classes (see the README for the map).
 */
final class Cards {
    private static final long WEATHER_CACHE_MILLIS = 15 * 60 * 1000L;
    private static final long NEWS_CACHE_MILLIS = 20 * 60 * 1000L;
    private static final int NEWS_COUNT = 4;
    private static final int NEWS_MAX = 12;
    private static final String LAST_LOCATION = "last_location";
    static final String USER_AGENT = "PLE-GoogleNow/0.1 (legacy Android tweak)";

    private static final Object LOCK = new Object();
    private static String weatherKey;
    private static long weatherTime;
    private static Pb weatherCard;
    private static String newsKey;
    private static long newsTime;
    private static List<Pb> newsCards;
    private static String geocodedCity;
    private static double[] geocodedPoint;

    private Cards() {
    }

    static Pb sidekickConfiguration() {
        return new Pb()
                .varint(3, System.currentTimeMillis() / 1000L) // lastModifiedTimeSeconds
                .varint(5, 1); // units: metric
    }

    /** A Configuration that lets the account run Now: locale and domain allowed, opted in, metric units. */
    static Pb configuration() {
        return new Pb()
                .msg(1, sidekickConfiguration())
                .msg(4, new Pb().bool(1, true)) // DasherConfiguration.predictiveUiEnabled
                .msg(5, new Pb().bool(1, true)) // LocaleConfiguration.enabled
                .bool(7, true); // optInToSidekick
    }

    /**
     * EntryResponse: configuration plus one entry tree whose root holds one child node per card. The "More" button
     * asks again with Interest.constraintLevel 1 and appends the answer, so it gets only the next news stories.
     */
    static Pb entries(TweakContext ctx, List<Pb.Field> payload) {
        long now = System.currentTimeMillis();
        String lang = language(payload);
        boolean more = isMoreRequest(payload);
        List<Pb> cards = new ArrayList<Pb>();
        if (isRestricted(payload)) {
            // Notification and widget refreshes ask for a few entry types only (Interest.entryTypeRestrict); the
            // cards here are for the main stream, so these get an empty tree.
            return new Pb().msg(1, configuration()).msg(2, new Pb().msg(1, new Pb()).varint(2, now / 1000L + 30 * 60));
        }
        double[] point = more ? null : location(ctx, payload);
        if (point != null && Training.shown(ctx.storage(), Training.WEATHER)) {
            try {
                Pb w = weather(ctx.upstream(), point, lang);
                if (w != null) {
                    cards.add(new Pb().msg(11, w).msg(71, Training.questionNode(ctx.storage(), Training.WEATHER)));
                }
            } catch (Exception e) {
                ctx.log().warn("weather card failed: " + e.getClass().getSimpleName());
            }
        }
        if (!more) {
            Settings set = ctx.settings();
            Logger log = ctx.log();
            if (Training.shown(ctx.storage(), Training.SPORTS)) {
                add(cards, Extras.sports(ctx.upstream(), set, ctx.storage(), point, lang, log), ctx, Training.SPORTS);
            }
            if (Training.shown(ctx.storage(), Training.STOCKS)) add(cards, Extras.stocks(ctx.upstream(), set, log), ctx, Training.STOCKS);
            if (Training.shown(ctx.storage(), Training.CURRENCY)) {
                add(cards, Extras.currencies(ctx.upstream(), set, lang, log), ctx, Training.CURRENCY);
            }
        }
        boolean newsSetting = ctx.settings().getBoolean("news_enabled") || !ctx.settings().isSet("news_enabled");
        if (newsSetting && Training.shown(ctx.storage(), Training.NEWS)) {
            try {
                // NewsEntryAdapter insists on Entry.type 24 (a plain news story).
                List<Pb> stories = news(ctx.upstream(), lang);
                int from = more ? Math.min(NEWS_COUNT, stories.size()) : 0;
                int to = more ? stories.size() : Math.min(NEWS_COUNT, stories.size());
                for (Pb n : stories.subList(from, to)) {
                    cards.add(new Pb().varint(8, 24).msg(30, n)
                            .msg(71, Training.questionNode(ctx.storage(), Training.NEWS)));
                }
            } catch (Exception e) {
                ctx.log().warn("news cards failed: " + e.getClass().getSimpleName());
            }
        }
        if (!more && point != null && Training.shown(ctx.storage(), Training.PHOTOS)) {
            add(cards, Extras.photoSpots(ctx.upstream(), point, lang, ctx.log()), ctx, Training.PHOTOS);
        }
        Pb root = new Pb();
        for (Pb card : cards) root.msg(2, new Pb().msg(3, card));
        Pb tree = new Pb().msg(1, root).varint(2, now / 1000L + 30 * 60);
        ctx.log().info("now cards: " + cards.size() + (more ? " (more)" : point == null ? " (no location)" : ""));
        return new Pb().msg(1, configuration()).msg(2, tree);
    }

    private static boolean isRestricted(List<Pb.Field> payload) {
        Pb.Field query = Pb.first(payload, GoogleNowTweak.Q_ENTRY);
        if (query == null) return false;
        try {
            for (Pb.Field interest : Pb.parse(query.data)) {
                if (interest.number == 2 && Pb.first(Pb.parse(interest.data), 6) != null) return true;
            }
        } catch (IOException ignored) {
            // treat as a normal request
        }
        return false;
    }

    private static boolean isMoreRequest(List<Pb.Field> payload) {
        Pb.Field query = Pb.first(payload, GoogleNowTweak.Q_ENTRY);
        if (query == null) return false;
        try {
            for (Pb.Field interest : Pb.parse(query.data)) {
                if (interest.number != 2) continue;
                Pb.Field level = Pb.first(Pb.parse(interest.data), 7);
                if (level != null && level.value >= 1) return true;
            }
        } catch (IOException ignored) {
            // treat as a normal request
        }
        return false;
    }

    private static double[] lastLocation(TweakContext ctx) {
        String v = ctx.storage().get(LAST_LOCATION);
        if (v == null) return null;
        String[] p = v.split(",");
        try {
            return new double[] {Double.parseDouble(p[0]), Double.parseDouble(p[1])};
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Adds Entry messages, each with the menu question of its kind (the dots). */
    private static void add(List<Pb> cards, List<Pb> entries, TweakContext ctx, long question) {
        for (Pb e : entries) {
            Pb withMenu = new Pb();
            byte[] b = e.toByteArray();
            withMenu.bytesRaw(b);
            cards.add(withMenu.msg(71, Training.questionNode(ctx.storage(), question)));
        }
    }

    /** "pl" from SensorSignals.locale ("pl_PL"), else the phone's default. */
    static String language(List<Pb.Field> payload) {
        Pb.Field signals = Pb.first(payload, GoogleNowTweak.Q_SENSOR_SIGNALS);
        if (signals != null) {
            try {
                Pb.Field locale = Pb.first(Pb.parse(signals.data), 2);
                if (locale != null) {
                    String l = locale.string();
                    int cut = l.indexOf('_');
                    return (cut > 0 ? l.substring(0, cut) : l).toLowerCase(Locale.US);
                }
            } catch (IOException ignored) {
                // fall through
            }
        }
        return Locale.getDefault().getLanguage();
    }

    /**
     * The newest location in SensorSignals, else the phone's last known location (feature "phone-location"), else
     * the city from the settings, else the last one seen. Never logged.
     */
    private static double[] location(TweakContext ctx, List<Pb.Field> payload) {
        Pb.Field signals = Pb.first(payload, GoogleNowTweak.Q_SENSOR_SIGNALS);
        if (signals != null) {
            try {
                double[] best = null;
                long bestTime = -1;
                for (Pb.Field f : Pb.parse(signals.data)) {
                    if (f.number != 1) continue;
                    List<Pb.Field> tl = Pb.parse(f.data);
                    Pb.Field loc = Pb.first(tl, 1);
                    Pb.Field ts = Pb.first(tl, 2);
                    if (loc == null) continue;
                    List<Pb.Field> l = Pb.parse(loc.data);
                    Pb.Field lat = Pb.first(l, 1);
                    Pb.Field lng = Pb.first(l, 2);
                    long t = ts == null ? 0 : ts.value;
                    if (lat != null && lng != null && t >= bestTime) {
                        best = new double[] {lat.fixed64(), lng.fixed64()};
                        bestTime = t;
                    }
                }
                if (best != null) {
                    // Kept (to about 1 km) for the requests that come without a position; never logged.
                    ctx.storage().put(LAST_LOCATION,
                            String.format(Locale.US, "%.2f,%.2f", best[0], best[1]));
                    return best;
                }
            } catch (IOException ignored) {
                // fall through to the setting
            }
        }
        // "Use the phone's location" (root): the last GPS or network fix Android has, before the typed city.
        double[] phone = PhoneLocation.read(ctx);
        if (phone != null) {
            ctx.storage().put(LAST_LOCATION, String.format(Locale.US, "%.2f,%.2f", phone[0], phone[1]));
            return phone;
        }
        String city = ctx.settings().getString("city");
        if (city == null || city.trim().length() == 0) return lastLocation(ctx);
        city = city.trim();
        synchronized (LOCK) {
            if (city.equals(geocodedCity)) return geocodedPoint;
        }
        try {
            Map<?, ?> r = (Map<?, ?>) Json.parse(get(ctx.upstream(),
                    "https://geocoding-api.open-meteo.com/v1/search?count=1&name=" + enc(city)));
            List<?> results = (List<?>) r.get("results");
            if (results == null || results.isEmpty()) return null;
            Map<?, ?> first = (Map<?, ?>) results.get(0);
            double[] p = {Json.num(first.get("latitude"), 0), Json.num(first.get("longitude"), 0)};
            synchronized (LOCK) {
                geocodedCity = city;
                geocodedPoint = p;
            }
            return p;
        } catch (Exception e) {
            ctx.log().warn("city lookup failed: " + e.getClass().getSimpleName());
            return null;
        }
    }

    /** WeatherEntry from Open-Meteo: current conditions and four days. */
    static Pb weather(UpstreamClient up, double[] p, String lang) throws IOException {
        String key = Math.round(p[0] * 50) + "," + Math.round(p[1] * 50) + "," + lang;
        synchronized (LOCK) {
            if (key.equals(weatherKey) && System.currentTimeMillis() - weatherTime < WEATHER_CACHE_MILLIS) {
                return weatherCard;
            }
        }
        String lat = String.format(Locale.US, "%.3f", p[0]);
        String lng = String.format(Locale.US, "%.3f", p[1]);
        Map<?, ?> f = (Map<?, ?>) Json.parse(get(up, "https://api.open-meteo.com/v1/forecast?latitude=" + lat
                + "&longitude=" + lng + "&current=temperature_2m,weather_code,wind_speed_10m,is_day"
                + "&hourly=precipitation_probability&forecast_hours=1"
                + "&daily=weather_code,temperature_2m_max,temperature_2m_min&forecast_days=5&timezone=auto"));
        Map<?, ?> cur = (Map<?, ?>) f.get("current");
        Map<?, ?> daily = (Map<?, ?>) f.get("daily");
        Map<?, ?> hourly = (Map<?, ?>) f.get("hourly");
        if (cur == null || daily == null) return null;
        String name = placeName(up, p, lang);

        int code = (int) Json.num(cur.get("weather_code"), 0);
        boolean day = Json.num(cur.get("is_day"), 1) != 0;
        Pb current = new Pb()
                .string(2, Wmo.text(code, lang))
                .string(3, Wmo.icon(code, day))
                .varint(4, Math.round(Json.num(cur.get("temperature_2m"), 0)))
                .varint(8, 2) // wind unit: km/h
                .varint(10, Math.round(Json.num(cur.get("wind_speed_10m"), 0)));
        Object precip = hourly == null ? null : Json.at(hourly, "precipitation_probability", 0);
        if (precip != null) current.varint(7, Math.round(Json.num(precip, 0)));

        Pb w = new Pb()
                .msg(1, new Pb().fixed64(1, p[0]).fixed64(2, p[1]).string(3, name))
                .string(4, name)
                .msg(7, current);
        List<?> days = (List<?>) daily.get("time");
        SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        SimpleDateFormat out = new SimpleDateFormat("EEE", new Locale(lang));
        for (int i = 1; days != null && i < days.size() && i <= 4; i++) {
            int dc = (int) Json.num(Json.at(daily, "weather_code", i), 0);
            String label;
            try {
                label = out.format(in.parse(String.valueOf(days.get(i))));
            } catch (java.text.ParseException e) {
                label = String.valueOf(days.get(i));
            }
            w.msg(2, new Pb()
                    .string(1, label)
                    .string(2, Wmo.text(dc, lang))
                    .string(3, Wmo.icon(dc, true))
                    .varint(4, Math.round(Json.num(Json.at(daily, "temperature_2m_max", i), 0)))
                    .varint(5, Math.round(Json.num(Json.at(daily, "temperature_2m_min", i), 0))));
        }
        synchronized (LOCK) {
            weatherKey = key;
            weatherTime = System.currentTimeMillis();
            weatherCard = w;
        }
        return w;
    }

    /** The town for a point, from BigDataCloud's free client-side reverse geocoding. */
    private static String placeName(UpstreamClient up, double[] p, String lang) {
        try {
            Map<?, ?> r = (Map<?, ?>) Json.parse(get(up,
                    "https://api.bigdatacloud.net/data/reverse-geocode-client?latitude="
                            + String.format(Locale.US, "%.3f", p[0]) + "&longitude="
                            + String.format(Locale.US, "%.3f", p[1]) + "&localityLanguage=" + enc(lang)));
            String city = Json.str(r.get("city"));
            if (city == null || city.length() == 0) city = Json.str(r.get("locality"));
            return city == null ? "" : city;
        } catch (Exception e) {
            return "";
        }
    }

    private static final Pattern ITEM = Pattern.compile("<item>(.*?)</item>", Pattern.DOTALL);

    /** Top stories from the Google News RSS feed for the phone's language. */
    static List<Pb> news(UpstreamClient up, String lang) throws IOException {
        synchronized (LOCK) {
            if (lang.equals(newsKey) && System.currentTimeMillis() - newsTime < NEWS_CACHE_MILLIS) {
                return newsCards;
            }
        }
        String gl = "pl".equals(lang) ? "PL" : "US";
        String rss = get(up, "https://news.google.com/rss?hl=" + enc(lang) + "&gl=" + gl + "&ceid=" + gl + ":"
                + enc(lang));
        List<Pb> cards = new ArrayList<Pb>();
        SimpleDateFormat rfc = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US);
        Matcher m = ITEM.matcher(rss);
        while (m.find() && cards.size() < NEWS_MAX) {
            String item = m.group(1);
            String title = tag(item, "title");
            String link = tag(item, "link");
            String source = tag(item, "source");
            if (title == null || link == null) continue;
            if (source != null && title.endsWith(" - " + source)) {
                title = title.substring(0, title.length() - source.length() - 3);
            }
            Pb n = new Pb().string(1, title).string(7, link);
            if (source != null) n.string(4, source);
            String date = tag(item, "pubDate");
            if (date != null) {
                try {
                    Date d = rfc.parse(date);
                    n.varint(3, d.getTime() / 1000L);
                } catch (java.text.ParseException ignored) {
                    // no timestamp
                }
            }
            cards.add(n);
        }
        synchronized (LOCK) {
            newsKey = lang;
            newsTime = System.currentTimeMillis();
            newsCards = cards;
        }
        return cards;
    }

    private static String tag(String xml, String name) {
        Matcher m = Pattern.compile("<" + name + "(?:\\s[^>]*)?>(.*?)</" + name + ">", Pattern.DOTALL).matcher(xml);
        if (!m.find()) return null;
        String s = m.group(1).trim();
        if (s.startsWith("<![CDATA[") && s.endsWith("]]>")) s = s.substring(9, s.length() - 3);
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&apos;", "'").replace("&amp;", "&");
    }

    static String get(UpstreamClient up, String url) throws IOException {
        // Wikimedia refuses requests without a descriptive User-Agent; a generic one names only the tweak.
        UpstreamResponse r = up.execute(UpstreamRequest.get(url).header("User-Agent", USER_AGENT));
        try {
            if (r.statusCode() != 200) throw new IOException("HTTP " + r.statusCode());
            InputStream in = r.body();
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return new String(out.toByteArray(), "UTF-8");
        } finally {
            r.close();
        }
    }

    static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
