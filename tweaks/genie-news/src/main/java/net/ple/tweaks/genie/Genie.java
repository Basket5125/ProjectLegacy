package net.ple.tweaks.genie;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Genie request/response messages (schema from {@code GenieServiceMessageTypes}, field meaning from
 * {@code GenieProtoCodec}). Only the fields the app actually reads are produced.
 */
final class Genie {

    /** GENIE_ENTRY type of a news story ({@code GenieProtoCodec.parseGenieResponse}). */
    static final int ENTRY_NEWS = 15;
    /** GENIE_ENTRY type of a weather forecast. */
    static final int ENTRY_WEATHER = 16;

    private Genie() {
    }

    /** What the app asked for. */
    static final class Query {
        String hl;
        String country;
        boolean wantNews;
        boolean wantWeather;
        final List<String> topics = new ArrayList<String>();
        final List<String> customTopics = new ArrayList<String>();
        int perTopic = 10;
        Double lat;
        Double lon;
        String fakeLocation;
    }

    /** GENIE_REQUEST: 33 hl, 32 country, 6 CONFIG (bool per wanted entry type), 44 NEWS_CONFIG, 1 LOCATION, 43 WEATHER_CONFIG. */
    static Query parseRequest(byte[] payload) throws IOException {
        Proto.Message req = Proto.Message.parse(payload);
        Query q = new Query();
        q.hl = req.getString(33);
        q.country = req.getString(32);
        Proto.Message config = req.getMessage(6);
        boolean news = config != null && config.has(ENTRY_NEWS);
        boolean weather = config != null && config.has(ENTRY_WEATHER);
        // The app's default filter (types 14, 4, 8) asks for neither explicitly: answer both, it shows what it knows.
        q.wantNews = news || !weather;
        q.wantWeather = weather || !news;
        Proto.Message newsConfig = req.getMessage(44);
        if (newsConfig != null) {
            q.topics.addAll(newsConfig.getStrings(1));
            q.customTopics.addAll(newsConfig.getStrings(2));
            int n = (int) newsConfig.getLong(3, 10);
            q.perTopic = n > 0 && n <= 30 ? n : 10;
        }
        Proto.Message loc = req.getMessage(1);
        if (loc != null) {
            q.lat = loc.getDouble(1);
            q.lon = loc.getDouble(2);
        }
        Proto.Message weatherConfig = req.getMessage(43);
        if (weatherConfig != null) {
            q.fakeLocation = weatherConfig.getString(6);
        }
        return q;
    }

    /** One article (NEWS_STORY). */
    static final class Story {
        String topicId;
        String category;
        String title;
        String url;
        String guid;
        long timeMillis;
        String snippet;
        String thumbnailUrl;
        String source;
    }

    /** One weather condition (WEATHER_CONDITION). Temperatures in °C; -999 = unknown (the app's sentinel). */
    static final class Condition {
        long timeMillis;
        long endTimeMillis;
        String pointInTime;
        String description;
        String icon;
        int temp = -999;
        int high = -999;
        int low = -999;
        String windKph;
        String humidity;
        String sunrise;
        String sunset;
        int precipitationPercent = -1;
    }

    /** WEATHER_FORECAST: 1 city, 2 current, 3 daily, 4 hourly. */
    static final class Forecast {
        String city;
        Condition current;
        final List<Condition> daily = new ArrayList<Condition>();
        final List<Condition> hourly = new ArrayList<Condition>();
    }

    static byte[] encodeResponse(List<Story> stories, Forecast forecast) {
        Proto.Writer response = new Proto.Writer();
        for (Story s : stories) {
            Proto.Writer story = new Proto.Writer()
                    .string(1, s.title)
                    .string(2, s.url)
                    .string(4, s.guid)
                    .varint(6, s.timeMillis)
                    .string(7, s.topicId)
                    .string(8, s.category)
                    .string(9, s.snippet)
                    .string(10, s.thumbnailUrl)
                    .string(11, s.source);
            response.message(1, new Proto.Writer().varint(1, ENTRY_NEWS).message(15, story));
        }
        if (forecast != null && forecast.current != null) {
            Proto.Writer f = new Proto.Writer().string(1, forecast.city).message(2, condition(forecast.current));
            for (Condition c : forecast.daily) {
                f.message(3, condition(c));
            }
            for (Condition c : forecast.hourly) {
                f.message(4, condition(c));
            }
            response.message(1, new Proto.Writer().varint(1, ENTRY_WEATHER).message(16, f));
        }
        return response.toByteArray();
    }

    /** Icon URLs are mapped by the app to its own drawables: last path segment, {@code SIZE} replaced by xl/l/m/s. */
    static String iconUrl(String name) {
        return "http://www.google.com/m/gne/" + name + "_SIZE.png";
    }

    private static Proto.Writer condition(Condition c) {
        Proto.Writer w = new Proto.Writer().varint(1, c.timeMillis);
        // Field 14 is mandatory in practice: GenieProtoCodec.buildCondition calls getLong(14) unconditionally and the
        // NPE for a missing value is swallowed by the MASF thread, so neither success nor failure is reported
        // (weather never shown, "Searching…" dialog never closes). Verified on the device with the app's own dex.
        long end = c.endTimeMillis > c.timeMillis ? c.endTimeMillis : c.timeMillis + 3600L * 1000;
        w.varint(14, end);
        w.string(2, c.pointInTime).string(3, c.description);
        if (c.icon != null) {
            w.string(4, iconUrl(c.icon));
        }
        if (c.temp != -999) {
            w.varint(6, c.temp);
        }
        if (c.high != -999) {
            w.varint(7, c.high);
        }
        if (c.low != -999) {
            w.varint(8, c.low);
        }
        w.string(9, c.windKph).string(10, c.humidity).string(12, c.sunrise).string(13, c.sunset);
        if (c.precipitationPercent >= 0) {
            w.varint(15, c.precipitationPercent);
        }
        return w;
    }
}
