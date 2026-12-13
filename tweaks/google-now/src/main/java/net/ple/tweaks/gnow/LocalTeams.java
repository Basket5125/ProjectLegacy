package net.ple.tweaks.gnow;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import net.ple.sdk.KeyValueStore;
import net.ple.sdk.Logger;
import net.ple.sdk.UpstreamClient;

/**
 * Football clubs of the place the phone is in, anywhere in the world: Wikidata lists the clubs whose stadium or
 * seat is within 15 km (the best known first), TheSportsDB (free key) gives each club's last result and next match.
 * Szczecin gives Pogoń, Warsaw Legia, Munich Bayern. Club lists are kept for a week per 0.1° square.
 */
final class LocalTeams {
    private static final String TSDB = "https://www.thesportsdb.com/api/v1/json/123/";
    private static final long CLUBS_TTL_MS = 7L * 24 * 3600 * 1000;
    private static final long TEAM_TTL_MS = 30L * 24 * 3600 * 1000;
    private static final long EVENTS_TTL_MS = 15 * 60 * 1000L;
    private static final int MAX_CLUBS = 2;
    private static final long LAST_WINDOW_S = 5L * 24 * 3600;
    private static final long NEXT_WINDOW_S = 10L * 24 * 3600;
    private static final Map<String, Object[]> EVENTS = new HashMap<String, Object[]>();

    private LocalTeams() {
    }

    /** SportScoreEntry messages: per local club its last result (if recent) and next match (if soon). */
    static List<Pb> matches(UpstreamClient up, KeyValueStore store, double[] p, String lang, Logger log) {
        List<Pb> out = new ArrayList<Pb>();
        long now = System.currentTimeMillis() / 1000L;
        for (String[] team : teams(up, store, p, log)) {
            try {
                Map<?, ?> last = event(up, "eventslast.php?id=" + team[0], "results");
                Map<?, ?> next = event(up, "eventsnext.php?id=" + team[0], "events");
                Pb a = last == null ? null : match(last, true, team, lang, now);
                Pb b = next == null ? null : match(next, false, team, lang, now);
                if (a != null) out.add(new Pb().msg(18, a));
                if (b != null) out.add(new Pb().msg(18, b));
            } catch (Exception e) {
                log.warn("matches of a local club failed: " + e.getClass().getSimpleName());
            }
        }
        return out;
    }

    /** {id, name, badge} of up to two local clubs known to TheSportsDB. */
    private static List<String[]> teams(UpstreamClient up, KeyValueStore store, double[] p, Logger log) {
        List<String[]> out = new ArrayList<String[]>();
        for (String name : clubs(up, store, p, log)) {
            String[] t = team(up, store, name, log);
            if (t != null) out.add(t);
            if (out.size() >= MAX_CLUBS) break;
        }
        return out;
    }

    /** English names of the best known men's clubs near {@code p}, cached in the tweak storage. */
    static List<String> clubs(UpstreamClient up, KeyValueStore store, double[] p, Logger log) {
        String key = String.format(Locale.US, "clubs:%.1f,%.1f", p[0], p[1]);
        List<String> names = new ArrayList<String>();
        String cached = store.get(key);
        if (cached != null) {
            String[] parts = cached.split("\t");
            try {
                if (System.currentTimeMillis() - Long.parseLong(parts[0]) < CLUBS_TTL_MS) {
                    for (int i = 1; i < parts.length; i++) names.add(parts[i]);
                    return names;
                }
            } catch (NumberFormatException ignored) {
                // look up again
            }
        }
        String point = String.format(Locale.US, "Point(%.3f %.3f)", p[1], p[0]);
        String query = "SELECT DISTINCT ?club ?clubLabel ?links WHERE { SERVICE wikibase:around { ?place wdt:P625 ?loc ."
                + " bd:serviceParam wikibase:center \"" + point + "\"^^geo:wktLiteral . bd:serviceParam wikibase:radius"
                + " \"15\" . } { ?club wdt:P115 ?place } UNION { ?club wdt:P159 ?place }"
                + " VALUES ?cls { wd:Q476028 wd:Q103229495 wd:Q847017 } ?club wdt:P31 ?cls ."
                + " FILTER EXISTS { { ?club wdt:P641 wd:Q2736 } UNION { ?club wdt:P31 wd:Q476028 } UNION"
                + " { ?club wdt:P31 wd:Q103229495 } } FILTER NOT EXISTS { ?club wdt:P576 ?end }"
                + " ?club wikibase:sitelinks ?links . SERVICE wikibase:label { bd:serviceParam wikibase:language \"en\" . } }"
                + " ORDER BY DESC(?links) LIMIT 6";
        try {
            Map<?, ?> r = (Map<?, ?>) Json.parse(Cards.get(up,
                    "https://query.wikidata.org/sparql?format=json&query=" + Cards.enc(query)));
            List<?> rows = (List<?>) ((Map<?, ?>) r.get("results")).get("bindings");
            double top = -1;
            for (Object o : rows) {
                Map<?, ?> row = (Map<?, ?>) o;
                String name = Json.str(((Map<?, ?>) row.get("clubLabel")).get("value"));
                double links = Double.parseDouble(Json.str(((Map<?, ?>) row.get("links")).get("value")));
                if (top < 0) top = links;
                String lower = name.toLowerCase(Locale.US);
                // Women's and reserve sides, unnamed items (Q123) and small clubs next to a big one are left out.
                if (lower.contains("women") || lower.contains("ladies") || lower.contains("femen")
                        || name.matches("Q\\d+") || links < 10 || links < top * 0.4 || names.contains(name)) {
                    continue;
                }
                names.add(name);
            }
        } catch (Exception e) {
            log.warn("local club lookup failed: " + e.getClass().getSimpleName());
            return names;
        }
        StringBuilder sb = new StringBuilder(String.valueOf(System.currentTimeMillis()));
        for (String n : names) sb.append('\t').append(n);
        store.put(key, sb.toString());
        return names;
    }

    /** {id, name, badge} from TheSportsDB for a Wikidata club name, cached; null if it has no such team. */
    private static String[] team(UpstreamClient up, KeyValueStore store, String name, Logger log) {
        String key = "tsdb:" + name;
        String cached = store.get(key);
        if (cached != null) {
            String[] parts = cached.split("\t", -1);
            try {
                if (parts.length == 4 && System.currentTimeMillis() - Long.parseLong(parts[0]) < TEAM_TTL_MS) {
                    return parts[1].length() == 0 ? null : new String[] {parts[1], parts[2], parts[3]};
                }
            } catch (NumberFormatException ignored) {
                // look up again
            }
        }
        String[] found = null;
        for (String q : new String[] {name, simplify(name)}) {
            if (found != null || q.length() == 0) break;
            try {
                Map<?, ?> r = (Map<?, ?>) Json.parse(Cards.get(up, TSDB + "searchteams.php?t=" + Cards.enc(q)));
                List<?> teams = (List<?>) r.get("teams");
                if (teams == null) continue;
                for (Object o : teams) {
                    Map<?, ?> t = (Map<?, ?>) o;
                    String gender = Json.str(t.get("strGender"));
                    if (!"Soccer".equals(Json.str(t.get("strSport")))
                            || gender != null && gender.length() > 0 && !"Male".equals(gender)) {
                        continue;
                    }
                    String badge = Json.str(t.get("strBadge"));
                    found = new String[] {Json.str(t.get("idTeam")), Json.str(t.get("strTeam")),
                            badge == null ? "" : badge};
                    break;
                }
            } catch (Exception e) {
                log.warn("team lookup failed: " + e.getClass().getSimpleName());
                return null; // not cached: try again next time
            }
        }
        store.put(key, System.currentTimeMillis() + "\t" + (found == null ? "\t\t"
                : found[0] + "\t" + found[1] + "\t" + found[2]));
        return found;
    }

    /** "FC Bayern Munich" to "Bayern Munich", "Chelsea F.C." to "Chelsea". */
    static String simplify(String name) {
        String s = name.replaceAll("(?i)\\b(F\\.?C\\.?|A\\.?F\\.?C\\.?|C\\.?F\\.?|S\\.?C\\.?|Club de F[uú]tbol|"
                + "K\\.?S\\.?|S\\.?A\\.?|Football Club)\\b", " ");
        return s.replaceAll("[.\\s]+$", "").replaceAll("\\s+", " ").trim();
    }

    private static Map<?, ?> event(UpstreamClient up, String path, String field) throws Exception {
        synchronized (EVENTS) {
            Object[] e = EVENTS.get(path);
            if (e != null && System.currentTimeMillis() - (Long) e[0] < EVENTS_TTL_MS) return (Map<?, ?>) e[1];
        }
        Map<?, ?> r = (Map<?, ?>) Json.parse(Cards.get(up, TSDB + path));
        List<?> list = (List<?>) r.get(field);
        Map<?, ?> first = list == null || list.isEmpty() ? null : (Map<?, ?>) list.get(0);
        synchronized (EVENTS) {
            if (EVENTS.size() > 40) EVENTS.clear();
            EVENTS.put(path, new Object[] {System.currentTimeMillis(), first});
        }
        return first;
    }

    private static Pb match(Map<?, ?> e, boolean finished, String[] team, String lang, long now) {
        if (!"Soccer".equals(Json.str(e.get("strSport")))) return null;
        long start = start(e);
        if (start <= 0) return null;
        if (finished ? start < now - LAST_WINDOW_S : start > now + NEXT_WINDOW_S) return null;
        String home = Json.str(e.get("strHomeTeam"));
        String away = Json.str(e.get("strAwayTeam"));
        if (home == null || away == null) return null;
        String hs = Json.str(e.get("intHomeScore"));
        String as = Json.str(e.get("intAwayScore"));
        if (finished && (hs == null || as == null)) return null;
        boolean pl = "pl".equals(lang);
        String status;
        if (finished) {
            status = pl ? "Koniec" : "FT";
        } else {
            SimpleDateFormat f = new SimpleDateFormat(pl ? "EEE d.MM HH:mm" : "EEE d MMM HH:mm", new Locale(lang));
            status = f.format(new Date(start * 1000L));
        }
        String league = Json.str(e.get("strLeague"));
        Pb m = new Pb()
                .varint(1, 4)
                .varint(2, finished ? 0 : 2)
                .string(3, league != null && league.length() > 0 ? status + " · " + league : status)
                .varint(4, start);
        String[] names = {home, away};
        String[] scores = {hs, as};
        String[] badges = {Json.str(e.get("strHomeTeamBadge")), Json.str(e.get("strAwayTeamBadge"))};
        for (int i = 0; i < 2; i++) {
            String badge = badges[i];
            if ((badge == null || badge.length() == 0) && names[i].equals(team[1])) badge = team[2];
            Pb entity = new Pb().string(1, names[i]);
            if (badge != null && badge.length() > 0) entity.string(8, GoogleNowTweak.imageUrl(badge + "/small"));
            if (finished) {
                entity.string(5, scores[i]);
                try {
                    int mine = Integer.parseInt(scores[i]);
                    int theirs = Integer.parseInt(scores[1 - i]);
                    if (mine > theirs) entity.bool(2, true);
                } catch (NumberFormatException ignored) {
                    // no winner flag
                }
            }
            m.msg(9, entity);
        }
        return m.string(19, home + " " + away);
    }

    /** Kick-off in seconds: strTimestamp (UTC), else dateEvent + strTime. */
    private static long start(Map<?, ?> e) {
        String ts = Json.str(e.get("strTimestamp"));
        if (ts == null || ts.length() < 16) {
            String d = Json.str(e.get("dateEvent"));
            String t = Json.str(e.get("strTime"));
            if (d == null) return 0;
            ts = d + "T" + (t == null || t.length() < 5 ? "12:00:00" : t);
        }
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        try {
            return iso.parse(ts.substring(0, 16)).getTime() / 1000L;
        } catch (Exception ex) {
            return 0;
        }
    }
}
