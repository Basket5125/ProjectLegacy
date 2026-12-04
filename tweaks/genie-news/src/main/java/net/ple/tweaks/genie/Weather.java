package net.ple.tweaks.genie;

import java.io.IOException;
import java.io.StringReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import net.ple.sdk.json.JsonReader;
import net.ple.sdk.json.JsonToken;

/** Open-Meteo (no API key) forecast and geocoding mapped to the Genie weather model. */
final class Weather {

    private Weather() {
    }

    static String forecastUrl(double lat, double lon) {
        return "https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon
                + "&current=temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m,is_day"
                + "&hourly=temperature_2m,precipitation_probability,weather_code"
                + "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,precipitation_probability_max"
                + "&timezone=auto&forecast_days=4&forecast_hours=24&timeformat=unixtime&wind_speed_unit=kmh";
    }

    static String geocodeUrl(String name, String language) {
        try {
            return "https://geocoding-api.open-meteo.com/v1/search?count=1&language=" + language + "&name="
                    + java.net.URLEncoder.encode(name, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e.toString());
        }
    }

    /** @return {lat, lon, name} or null */
    static Object[] parseGeocode(String json) throws IOException {
        Map<?, ?> root = (Map<?, ?>) parse(json);
        Object results = root.get("results");
        if (!(results instanceof List) || ((List<?>) results).isEmpty()) {
            return null;
        }
        Map<?, ?> first = (Map<?, ?>) ((List<?>) results).get(0);
        return new Object[] {num(first.get("latitude")), num(first.get("longitude")), first.get("name")};
    }

    static Genie.Forecast parseForecast(String json, String city, String language) throws IOException {
        Map<?, ?> root = (Map<?, ?>) parse(json);
        long offset = (long) num(root.get("utc_offset_seconds"));
        boolean pl = "pl".equals(language);
        Genie.Forecast f = new Genie.Forecast();
        f.city = city;
        Map<?, ?> daily = (Map<?, ?>) root.get("daily");
        Map<?, ?> cur = (Map<?, ?>) root.get("current");
        Genie.Condition now = new Genie.Condition();
        now.timeMillis = (long) num(cur.get("time")) * 1000;
        // The app calls getLong(14) on every condition without has(): a missing end time is an NPE that kills the
        // whole response (see Genie.condition). Current conditions are treated as valid for one hour.
        now.endTimeMillis = now.timeMillis + 3600L * 1000;
        int code = (int) num(cur.get("weather_code"));
        boolean day = num(cur.get("is_day")) != 0;
        now.icon = icon(code, day);
        now.description = describe(code, pl);
        now.pointInTime = pl ? "Teraz" : "Now";
        now.temp = (int) Math.round(num(cur.get("temperature_2m")));
        now.windKph = Long.toString(Math.round(num(cur.get("wind_speed_10m"))));
        now.humidity = Math.round(num(cur.get("relative_humidity_2m"))) + "%";
        // The app parses sunrise/sunset as "H:MM" without a null check (CurveView): always set them.
        now.sunrise = "6:00";
        now.sunset = "18:00";
        if (daily != null) {
            List<?> times = (List<?>) daily.get("time");
            for (int i = 0; i < times.size(); i++) {
                Genie.Condition d = new Genie.Condition();
                d.timeMillis = (long) num(times.get(i)) * 1000;
                d.endTimeMillis = d.timeMillis + 24L * 3600 * 1000;
                int dc = (int) num(at(daily, "weather_code", i));
                d.icon = icon(dc, true);
                d.description = describe(dc, pl);
                d.pointInTime = dayName(d.timeMillis, offset, language);
                d.high = (int) Math.round(num(at(daily, "temperature_2m_max", i)));
                d.low = (int) Math.round(num(at(daily, "temperature_2m_min", i)));
                Object p = at(daily, "precipitation_probability_max", i);
                if (p != null) {
                    d.precipitationPercent = (int) num(p);
                }
                f.daily.add(d);
                if (i == 0) {
                    now.high = d.high;
                    now.low = d.low;
                    Object rise = at(daily, "sunrise", i);
                    Object set = at(daily, "sunset", i);
                    if (rise != null && set != null) {
                        now.sunrise = clock((long) num(rise), offset);
                        now.sunset = clock((long) num(set), offset);
                    }
                }
            }
        }
        Map<?, ?> hourly = (Map<?, ?>) root.get("hourly");
        if (hourly != null) {
            List<?> times = (List<?>) hourly.get("time");
            for (int i = 0; i < times.size(); i++) {
                Genie.Condition h = new Genie.Condition();
                h.timeMillis = (long) num(times.get(i)) * 1000;
                h.endTimeMillis = h.timeMillis + 3600L * 1000;
                int hc = (int) num(at(hourly, "weather_code", i));
                h.icon = icon(hc, true);
                h.description = describe(hc, pl);
                h.temp = (int) Math.round(num(at(hourly, "temperature_2m", i)));
                Object p = at(hourly, "precipitation_probability", i);
                h.precipitationPercent = p == null ? 0 : (int) num(p);
                f.hourly.add(h);
            }
        }
        f.current = now;
        return f;
    }

    /** WMO weather code to the app's drawable base name ({@code ic_weather_*}). */
    static String icon(int code, boolean day) {
        if (code == 0) {
            return day ? "ic_weather_sunny" : "ic_weather_clear_night";
        }
        if (code <= 2) {
            return "ic_weather_partly_cloudy";
        }
        if (code == 3) {
            return "ic_weather_cloudy";
        }
        if (code == 45 || code == 48) {
            return "ic_weather_fog";
        }
        if (code >= 51 && code <= 57) {
            return "ic_weather_chance_of_rain";
        }
        if (code == 61 || code == 63 || code == 80 || code == 81) {
            return "ic_weather_rain";
        }
        if (code == 65 || code == 82) {
            return "ic_weather_heavy_rain";
        }
        if (code == 66 || code == 67) {
            return "ic_weather_icy_sleet";
        }
        if (code == 77) {
            return "ic_weather_flurries";
        }
        if (code >= 71 && code <= 86) {
            return "ic_weather_snow";
        }
        if (code >= 95) {
            return "ic_weather_thunderstorm";
        }
        return "ic_weather_unknown";
    }

    static String describe(int code, boolean pl) {
        String[][] table = {
            {"0", "Clear", "Bezchmurnie"}, {"2", "Partly cloudy", "Częściowe zachmurzenie"},
            {"3", "Cloudy", "Pochmurno"}, {"48", "Fog", "Mgła"}, {"57", "Drizzle", "Mżawka"},
            {"63", "Rain", "Deszcz"}, {"67", "Freezing rain", "Marznący deszcz"}, {"77", "Snow", "Śnieg"},
            {"82", "Showers", "Przelotne opady"}, {"86", "Snow showers", "Przelotny śnieg"},
            {"99", "Thunderstorm", "Burza"}};
        for (String[] row : table) {
            if (code <= Integer.parseInt(row[0])) {
                return pl ? row[2] : row[1];
            }
        }
        return pl ? "Brak danych" : "Unknown";
    }

    private static String dayName(long millis, long offsetSeconds, String language) {
        SimpleDateFormat f = new SimpleDateFormat("EEE", new Locale(language));
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(millis + offsetSeconds * 1000));
    }

    private static String clock(long unixSeconds, long offsetSeconds) {
        long local = ((unixSeconds + offsetSeconds) % 86400 + 86400) % 86400;
        long minutes = local / 60;
        return (minutes / 60) + ":" + (minutes % 60 < 10 ? "0" : "") + (minutes % 60);
    }

    private static Object at(Map<?, ?> series, String key, int i) {
        Object list = series.get(key);
        if (!(list instanceof List) || i >= ((List<?>) list).size()) {
            return null;
        }
        return ((List<?>) list).get(i);
    }

    private static double num(Object o) {
        return o instanceof Double ? ((Double) o).doubleValue() : 0;
    }

    /** Small JSON-to-Map/List/Double/String/Boolean converter on the SDK's streaming reader. */
    static Object parse(String json) throws IOException {
        JsonReader r = new JsonReader(new StringReader(json));
        try {
            return value(r);
        } finally {
            r.close();
        }
    }

    private static Object value(JsonReader r) throws IOException {
        JsonToken t = r.peek();
        switch (t) {
            case BEGIN_OBJECT:
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                r.beginObject();
                while (r.hasNext()) {
                    m.put(r.nextName(), value(r));
                }
                r.endObject();
                return m;
            case BEGIN_ARRAY:
                List<Object> l = new ArrayList<Object>();
                r.beginArray();
                while (r.hasNext()) {
                    l.add(value(r));
                }
                r.endArray();
                return l;
            case NUMBER:
                return Double.valueOf(r.nextDouble());
            case STRING:
                return r.nextString();
            case BOOLEAN:
                return Boolean.valueOf(r.nextBoolean());
            case NULL:
                r.nextNull();
                return null;
            default:
                throw new IOException("unexpected JSON token " + t);
        }
    }
}
