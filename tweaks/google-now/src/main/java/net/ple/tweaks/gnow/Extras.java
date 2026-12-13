package net.ple.tweaks.gnow;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TimeZone;
import net.ple.sdk.KeyValueStore;
import net.ple.sdk.Logger;
import net.ple.sdk.Settings;
import net.ple.sdk.UpstreamClient;

/**
 * The other free cards: exchange rates (NBP), stock quotes and today's movers (Yahoo), football scores (local clubs
 * via {@link LocalTeams}, leagues from ESPN's public scoreboard) and photo spots near the phone (Wikipedia). Each returns ready Entry messages and caches its
 * source answers for a while; failures leave the card out.
 */
final class Extras {
    private static final long CACHE_MILLIS = 15 * 60 * 1000L;
    private static final int MAX_MATCHES = 3;
    private static final int MAX_PHOTOS = 8;
    private static final Map<String, Object[]> CACHE = new HashMap<String, Object[]>();

    private Extras() {
    }

    @SuppressWarnings("unchecked")
    private static List<Pb> cached(String key) {
        synchronized (CACHE) {
            Object[] e = CACHE.get(key);
            if (e != null && System.currentTimeMillis() - (Long) e[0] < CACHE_MILLIS) return (List<Pb>) e[1];
        }
        return null;
    }

    private static List<Pb> keep(String key, List<Pb> cards) {
        synchronized (CACHE) {
            if (CACHE.size() > 50) CACHE.clear();
            CACHE.put(key, new Object[] {System.currentTimeMillis(), cards});
        }
        return cards;
    }

    static String[] list(Settings s, String key, String fallback) {
        String v = s.isSet(key) ? s.getString(key) : fallback;
        if (v == null || v.trim().length() == 0) return new String[0];
        return v.trim().split("\\s*,\\s*");
    }

    /** Currencies shown at random when the "currencies" setting is empty. */
    static final String[] CURRENCY_POOL = {"EUR", "USD", "GBP", "CHF", "JPY", "CZK", "NOK", "SEK", "DKK", "HUF",
        "UAH", "CAD", "AUD", "CNY", "TRY", "RON", "ILS", "INR", "BRL", "MXN", "PLN"};
    private static final long TABLE_MILLIS = 60 * 60 * 1000L;
    private static final Random RANDOM = new Random();
    private static Map<String, Double> nbpTable;
    private static long nbpTime;

    /**
     * CurrencyExchangeEntry per currency, priced in the home currency ("home_currency", PLN by default). With no
     * list in "currencies", a different random pick from {@link #CURRENCY_POOL} on every refresh. Cross rates come
     * from NBP table A (mid rates in PLN), fetched once an hour.
     */
    static List<Pb> currencies(UpstreamClient up, Settings s, String lang, Logger log) {
        List<Pb> cards = new ArrayList<Pb>();
        Map<String, Double> mids;
        try {
            mids = nbp(up);
        } catch (Exception e) {
            log.warn("NBP rates failed: " + e.getClass().getSimpleName());
            return cards;
        }
        String home = s.isSet("home_currency") ? s.getString("home_currency") : "PLN";
        home = home == null ? "PLN" : home.trim().toUpperCase(Locale.US);
        if (!mids.containsKey(home)) {
            log.warn("home currency " + home + " is not in the NBP table; using PLN");
            home = "PLN";
        }
        List<String> codes = new ArrayList<String>();
        for (String c : list(s, "currencies", "")) codes.add(c.toUpperCase(Locale.US));
        if (codes.isEmpty()) {
            List<String> pool = new ArrayList<String>();
            for (String c : CURRENCY_POOL) {
                if (!c.equals(home) && mids.containsKey(c)) pool.add(c);
            }
            Collections.shuffle(pool, RANDOM);
            codes = pool.subList(0, Math.min(count(s, "currency_count", 2), pool.size()));
        }
        for (String code : codes) {
            Double mid = mids.get(code);
            if (mid == null || code.equals(home)) continue;
            double rate = mid / mids.get(home);
            // 100 JPY or 10 000 IDR reads better than 0.0389 or 0.000236.
            int amount = rate >= 0.1 ? 1 : rate >= 0.001 ? 100 : 10000;
            Pb entry = new Pb()
                    .string(1, ("pl".equals(lang) ? "Kurs " : "Exchange rate ") + code)
                    .fixed32(2, (float) (rate * amount))
                    .string(3, code)
                    .string(4, home)
                    .varint(5, amount);
            cards.add(new Pb().msg(21, entry));
        }
        return cards;
    }

    /** NBP table A: currency to mid rate in PLN, plus PLN itself. */
    private static Map<String, Double> nbp(UpstreamClient up) throws Exception {
        synchronized (CACHE) {
            if (nbpTable != null && System.currentTimeMillis() - nbpTime < TABLE_MILLIS) return nbpTable;
        }
        List<?> tables = (List<?>) Json.parse(Cards.get(up, "https://api.nbp.pl/api/exchangerates/tables/A/?format=json"));
        Map<String, Double> mids = new HashMap<String, Double>();
        mids.put("PLN", 1.0);
        for (Object o : (List<?>) ((Map<?, ?>) tables.get(0)).get("rates")) {
            Map<?, ?> r = (Map<?, ?>) o;
            double mid = Json.num(r.get("mid"), 0);
            if (mid > 0) mids.put(Json.str(r.get("code")), mid);
        }
        synchronized (CACHE) {
            nbpTable = mids;
            nbpTime = System.currentTimeMillis();
        }
        return mids;
    }

    /** A small count setting ("2"), clamped to 0..8. */
    static int count(Settings s, String key, int fallback) {
        try {
            return s.isSet(key) ? Math.max(0, Math.min(8, Integer.parseInt(s.getString(key).trim()))) : fallback;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /**
     * One StockQuoteListEntry: the symbols from "stocks" (Yahoo symbols: CDR.WA, ^GSPC), then "stock_movers"
     * random picks among today's biggest movers on Yahoo's US screeners (day gainers and losers).
     */
    static List<Pb> stocks(UpstreamClient up, Settings s, Logger log) {
        List<Pb> cards = new ArrayList<Pb>();
        Pb list = new Pb();
        int n = 0;
        for (String symbol : list(s, "stocks", "")) {
            Pb q = chartQuote(up, symbol, log);
            if (q != null) {
                list.msg(1, q);
                n++;
            }
        }
        int movers = count(s, "stock_movers", 4);
        if (movers > 0) {
            List<Pb> picks = new ArrayList<Pb>(movers(up, log));
            Collections.shuffle(picks, RANDOM);
            for (Pb q : picks.subList(0, Math.min(movers, picks.size()))) {
                list.msg(1, q);
                n++;
            }
        }
        if (n > 0) cards.add(new Pb().msg(27, list));
        return cards;
    }

    private static Pb chartQuote(UpstreamClient up, String symbol, Logger log) {
        String key = "q:" + symbol;
        List<Pb> hit = cached(key);
        if (hit != null) return hit.isEmpty() ? null : hit.get(0);
        List<Pb> one = new ArrayList<Pb>();
        try {
            Map<?, ?> r = (Map<?, ?>) Json.parse(Cards.get(up, "https://query1.finance.yahoo.com/v8/finance/chart/"
                    + Cards.enc(symbol) + "?range=1d&interval=1d"));
            List<?> result = (List<?>) ((Map<?, ?>) r.get("chart")).get("result");
            Map<?, ?> m = (Map<?, ?>) ((Map<?, ?>) result.get(0)).get("meta");
            double price = Json.num(m.get("regularMarketPrice"), Double.NaN);
            double prev = Json.num(m.get("chartPreviousClose"), Double.NaN);
            if (!Double.isNaN(price)) {
                String shown = symbol.endsWith(".WA") ? symbol.substring(0, symbol.length() - 3) : symbol;
                String name = Json.str(m.get("shortName"));
                Pb q = new Pb()
                        .string(1, Json.str(m.get("exchangeName")))
                        .string(2, shown)
                        .varint(3, (long) Json.num(m.get("regularMarketTime"), 0))
                        .fixed32(4, (float) price)
                        .string(8, "https://finance.yahoo.com/quote/" + Cards.enc(symbol))
                        // Yahoo's Warsaw names are codes ("WIG20 D.WIND PLN"): the symbol alone reads better.
                        .string(13, name == null || symbol.endsWith(".WA") ? shown : name);
                if (!Double.isNaN(prev) && prev != 0) {
                    q.fixed32(5, (float) (price - prev)).fixed32(6, (float) ((price - prev) / prev * 100));
                }
                one.add(q);
            }
        } catch (Exception e) {
            log.warn("quote failed: " + e.getClass().getSimpleName());
            return null;
        }
        keep(key, one);
        return one.isEmpty() ? null : one.get(0);
    }

    /** The 16 biggest movers (by |change %|) of Yahoo's day gainers and day losers, cached 15 minutes. */
    private static List<Pb> movers(UpstreamClient up, Logger log) {
        List<Pb> hit = cached("movers");
        if (hit != null) return hit;
        List<Map<?, ?>> all = new ArrayList<Map<?, ?>>();
        for (String screen : new String[] {"day_gainers", "day_losers"}) {
            try {
                Map<?, ?> r = (Map<?, ?>) Json.parse(Cards.get(up,
                        "https://query1.finance.yahoo.com/v1/finance/screener/predefined/saved?count=25&scrIds="
                                + screen));
                List<?> result = (List<?>) ((Map<?, ?>) r.get("finance")).get("result");
                for (Object o : (List<?>) ((Map<?, ?>) result.get(0)).get("quotes")) all.add((Map<?, ?>) o);
            } catch (Exception e) {
                log.warn("stock movers failed: " + e.getClass().getSimpleName());
            }
        }
        Collections.sort(all, new java.util.Comparator<Map<?, ?>>() {
            @Override
            public int compare(Map<?, ?> a, Map<?, ?> b) {
                return Double.compare(Math.abs(Json.num(b.get("regularMarketChangePercent"), 0)),
                        Math.abs(Json.num(a.get("regularMarketChangePercent"), 0)));
            }
        });
        List<Pb> out = new ArrayList<Pb>();
        for (Map<?, ?> m : all) {
            if (out.size() >= 16) break;
            double price = Json.num(m.get("regularMarketPrice"), Double.NaN);
            String symbol = Json.str(m.get("symbol"));
            if (Double.isNaN(price) || symbol == null) continue;
            String name = Json.str(m.get("shortName"));
            out.add(new Pb()
                    .string(1, Json.str(m.get("fullExchangeName")))
                    .string(2, symbol)
                    .varint(3, (long) Json.num(m.get("regularMarketTime"), 0))
                    .fixed32(4, (float) price)
                    .fixed32(5, (float) Json.num(m.get("regularMarketChange"), 0))
                    .fixed32(6, (float) Json.num(m.get("regularMarketChangePercent"), 0))
                    .string(8, "https://finance.yahoo.com/quote/" + Cards.enc(symbol))
                    .string(13, name == null ? symbol : name));
        }
        return out.isEmpty() ? out : keep("movers", out);
    }

    /**
     * SportScoreEntry messages: the local clubs' last and next matches ("sports_local", on by default, needs a
     * location), then recent and coming matches of the leagues (and teams, if set) from the settings.
     */
    static List<Pb> sports(UpstreamClient up, Settings s, KeyValueStore store, double[] point, String lang,
            Logger log) {
        List<Pb> local = new ArrayList<Pb>();
        boolean wantLocal = !s.isSet("sports_local") || s.getBoolean("sports_local");
        if (wantLocal && point != null) local = LocalTeams.matches(up, store, point, lang, log);
        List<Pb> all = new ArrayList<Pb>(local);
        for (Pb p : leagues(up, s, log)) {
            if (all.size() >= local.size() + MAX_MATCHES) break;
            all.add(p);
        }
        return all;
    }

    private static List<Pb> leagues(UpstreamClient up, Settings s, Logger log) {
        String[] leagues = list(s, "sports_leagues", "eng.1,uefa.champions");
        String[] teams = list(s, "sports_teams", "");
        String key = "spt:" + join(leagues) + "|" + join(teams);
        List<Pb> cards = cached(key);
        if (cards != null) return cards;
        cards = new ArrayList<Pb>();
        long now = System.currentTimeMillis() / 1000L;
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        for (String league : leagues) {
            try {
                Map<?, ?> r = (Map<?, ?>) Json.parse(Cards.get(up,
                        "https://site.api.espn.com/apis/site/v2/sports/soccer/" + Cards.enc(league) + "/scoreboard"));
                List<?> events = (List<?>) r.get("events");
                if (events == null) continue;
                for (Object o : events) {
                    if (cards.size() >= MAX_MATCHES) break;
                    Pb match = match((Map<?, ?>) o, iso, now, teams);
                    if (match != null) cards.add(new Pb().msg(18, match));
                }
            } catch (Exception e) {
                log.warn("scores for " + league + " failed: " + e.getClass().getSimpleName());
            }
        }
        return keep(key, cards);
    }

    private static Pb match(Map<?, ?> event, SimpleDateFormat iso, long now, String[] teams) {
        Map<?, ?> comp = (Map<?, ?>) ((List<?>) event.get("competitions")).get(0);
        List<?> competitors = (List<?>) comp.get("competitors");
        if (competitors == null || competitors.size() != 2) return null;
        long start;
        try {
            Date d = iso.parse(Json.str(event.get("date")));
            start = d.getTime() / 1000L;
        } catch (ParseException e) {
            return null;
        }
        // Yesterday's results through tomorrow's fixtures.
        if (start < now - 36 * 3600 || start > now + 36 * 3600) return null;
        Map<?, ?> type = (Map<?, ?>) ((Map<?, ?>) comp.get("status")).get("type");
        String state = Json.str(type.get("state"));
        if (teams.length > 0) {
            boolean wanted = false;
            for (Object c : competitors) {
                String name = Json.str(((Map<?, ?>) ((Map<?, ?>) c).get("team")).get("displayName"));
                for (String t : teams) {
                    if (name != null && name.toLowerCase(Locale.US).contains(t.toLowerCase(Locale.US))) wanted = true;
                }
            }
            if (!wanted) return null;
        }
        // Status codes of the card: 0 final, 1 in progress, 2 scheduled. Sport 4: football (halves, minutes).
        int status = "post".equals(state) ? 0 : "in".equals(state) ? 1 : 2;
        Pb m = new Pb()
                .varint(1, 4)
                .varint(2, status)
                .string(3, Json.str(type.get("shortDetail")))
                .varint(4, start);
        if (status == 1) {
            Map<?, ?> st = (Map<?, ?>) comp.get("status");
            int period = (int) Json.num(st.get("period"), 1);
            for (int i = 1; i <= Math.max(1, period); i++) {
                Pb pe = new Pb().varint(4, i);
                if (i == period) pe.varint(2, (long) Json.num(st.get("clock"), 0));
                m.msg(7, pe);
            }
        }
        // Home team first, as the card shows them left to right.
        Map<?, ?> home = (Map<?, ?>) competitors.get(0);
        Map<?, ?> away = (Map<?, ?>) competitors.get(1);
        if ("away".equals(Json.str(home.get("homeAway")))) {
            Map<?, ?> t = home;
            home = away;
            away = t;
        }
        String query = "";
        for (Map<?, ?> c : new Map<?, ?>[] {home, away}) {
            Map<?, ?> team = (Map<?, ?>) c.get("team");
            String name = Json.str(team.get("shortDisplayName"));
            Pb entity = new Pb().string(1, name).string(8, logo(Json.str(team.get("logo"))));
            if (status != 2) entity.string(5, Json.str(c.get("score")));
            if (Boolean.TRUE.equals(c.get("winner"))) entity.bool(2, true);
            m.msg(9, entity);
            query += (query.length() > 0 ? " " : "") + name;
        }
        return m.string(19, query);
    }

    /** ESPN's 500 px logo, shrunk by its image combiner and served through PLE (see GoogleNowTweak#IMAGE_PATH). */
    private static String logo(String url) {
        if (url == null) return null;
        String prefix = "https://a.espncdn.com";
        if (url.startsWith(prefix)) {
            url = prefix + "/combiner/i?img=" + Cards.enc(url.substring(prefix.length())) + "&w=96&h=96";
        }
        return GoogleNowTweak.imageUrl(url);
    }

    /**
     * One PhotoSpotEntry: places within 1.5 km that have a Wikipedia article with a photo (in the phone's language,
     * English otherwise), each with its photo and position.
     */
    static List<Pb> photoSpots(UpstreamClient up, double[] p, String lang, Logger log) {
        String coord = String.format(Locale.US, "%.3f|%.3f", p[0], p[1]);
        String wiki = "pl".equals(lang) ? "pl" : "en";
        String key = "pho:" + wiki + coord;
        List<Pb> cards = cached(key);
        if (cards != null) return cards;
        cards = new ArrayList<Pb>();
        try {
            Map<?, ?> r = (Map<?, ?>) Json.parse(Cards.get(up, "https://" + wiki + ".wikipedia.org/w/api.php"
                    + "?action=query&generator=geosearch&ggsradius=1500&ggslimit=15&ggscoord=" + Cards.enc(coord)
                    + "&prop=pageimages%7Ccoordinates&piprop=thumbnail&pithumbsize=400&format=json"));
            Map<?, ?> query = (Map<?, ?>) r.get("query");
            Map<?, ?> pages = query == null ? null : (Map<?, ?>) query.get("pages");
            if (pages == null) return keep(key, cards);
            Pb spot = new Pb().msg(1, new Pb().fixed64(1, p[0]).fixed64(2, p[1]));
            int n = 0;
            for (Object o : pages.values()) {
                if (n >= MAX_PHOTOS) break;
                Map<?, ?> page = (Map<?, ?>) o;
                Map<?, ?> thumb = (Map<?, ?>) page.get("thumbnail");
                List<?> coords = (List<?>) page.get("coordinates");
                if (thumb == null || coords == null || coords.isEmpty()) continue;
                Map<?, ?> c = (Map<?, ?>) coords.get(0);
                String title = Json.str(page.get("title"));
                Pb photo = new Pb().string(1, GoogleNowTweak.imageUrl(Json.str(thumb.get("source"))))
                        .varint(2, (long) Json.num(thumb.get("width"), 400))
                        .varint(3, (long) Json.num(thumb.get("height"), 300))
                        .string(7, "https://" + wiki + ".m.wikipedia.org/wiki/" + Cards.enc(title.replace(' ', '_')));
                spot.msg(3, new Pb()
                        .string(1, title)
                        .msg(2, new Pb().fixed64(1, Json.num(c.get("lat"), 0)).fixed64(2, Json.num(c.get("lon"), 0)))
                        .msg(3, photo)
                        .msg(4, photo));
                n++;
            }
            if (n > 0) cards.add(new Pb().msg(32, spot));
        } catch (Exception e) {
            log.warn("photo spots failed: " + e.getClass().getSimpleName());
        }
        return keep(key, cards);
    }

    private static String join(String[] parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) b.append(p).append(',');
        return b.toString();
    }
}
