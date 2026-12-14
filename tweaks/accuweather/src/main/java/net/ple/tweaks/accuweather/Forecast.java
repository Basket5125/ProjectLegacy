package net.ple.tweaks.accuweather;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Open-Meteo forecast mapped to the app's weather-data.asp answer, the AccuWeather "adc_database" XML that
 * WeatherFeedParser reads: units, local, currentconditions, forecast/day (daytime, nighttime) and
 * forecast/hourly/hour. Integer fields the parser reads with Integer.parseInt are always written as integers.
 */
final class Forecast {

    static final int DAYS = 15;
    static final int HOURS = 24;

    private Forecast() {
    }

    static String url(double lat, double lon, boolean metric) {
        String units = metric ? "" : "&temperature_unit=fahrenheit&wind_speed_unit=mph&precipitation_unit=inch";
        return "https://api.open-meteo.com/v1/forecast?latitude=" + fmt(lat, 4) + "&longitude=" + fmt(lon, 4)
                + "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,"
                + "cloud_cover,pressure_msl,wind_speed_10m,wind_direction_10m,wind_gusts_10m,dew_point_2m,visibility,"
                + "uv_index"
                + "&hourly=temperature_2m,apparent_temperature,relative_humidity_2m,dew_point_2m,"
                + "precipitation_probability,weather_code,wind_speed_10m,wind_direction_10m,wind_gusts_10m,rain,"
                + "snowfall,is_day"
                + "&daily=weather_code,temperature_2m_max,temperature_2m_min,apparent_temperature_max,"
                + "apparent_temperature_min,sunrise,sunset,uv_index_max,precipitation_probability_max,rain_sum,"
                + "snowfall_sum,wind_speed_10m_max,wind_gusts_10m_max,wind_direction_10m_dominant"
                + "&timezone=auto&forecast_days=" + DAYS + "&timeformat=unixtime" + units;
    }

    /** The adc_database document for {@code place} from an Open-Meteo forecast answer. */
    static String toXml(Place place, Map<?, ?> root, boolean metric, String language) {
        return toXml(place, root, metric, language, System.currentTimeMillis() / 1000);
    }

    /** As above, as of {@code now} (unix seconds). */
    static String toXml(Place place, Map<?, ?> root, boolean metric, String language, long now) {
        return toXml(place, root, metric, language, now, false);
    }

    /**
     * The same document with the tags Samsung's TouchWiz widget parser (ParserHandlerSingle) also needs:
     * {@code currentGmtOffset} and {@code obsDaylight} in {@code local}, and {@code planets/sun rise= set=}.
     */
    static String toSamsungXml(Place place, Map<?, ?> root, boolean metric, String language) {
        return toXml(place, root, metric, language, System.currentTimeMillis() / 1000, true);
    }

    static String toXml(Place place, Map<?, ?> root, boolean metric, String language, long now,
                        boolean samsung) {
        boolean pl = language != null && language.toLowerCase(Locale.US).startsWith("pl");
        long offset = (long) Json.num(root.get("utc_offset_seconds"), 0);
        if (place.timezone.length() == 0) {
            place.timezone = Json.str(root.get("timezone"));
        }
        Map<?, ?> cur = (Map<?, ?>) root.get("current");
        Map<?, ?> hourly = (Map<?, ?>) root.get("hourly");
        Map<?, ?> daily = (Map<?, ?>) root.get("daily");

        StringBuilder x = new StringBuilder(32 * 1024);
        x.append("<?xml version=\"1.0\" encoding=\"utf-8\"?><adc_database>");
        x.append("<units><temp>").append(metric ? "C" : "F").append("</temp><dist>").append(metric ? "KM" : "MI")
                .append("</dist><speed>").append(metric ? "KM/H" : "MPH").append("</speed><pres>")
                .append(metric ? "MB" : "IN").append("</pres><prec>").append(metric ? "MM" : "IN")
                .append("</prec></units>");

        double gmt = offset / 3600.0;
        x.append("<local>");
        el(x, "city", place.name);
        x.append("<adminarea code=\"").append(Json.xml(place.adminId)).append("\">").append(Json.xml(place.admin))
                .append("</adminarea>");
        x.append("<country code=\"").append(Json.xml(place.countryCode)).append("\">")
                .append(Json.xml(place.country)).append("</country>");
        el(x, "postalcode", place.postalCode);
        el(x, "primarypostalcode", place.postalCode);
        el(x, "locationkey", place.key);
        el(x, "lat", fmt(place.lat, 3));
        el(x, "lon", fmt(place.lon, 3));
        el(x, "time", clock24(now, offset));
        String offsetText = gmt == Math.rint(gmt) ? Long.toString((long) gmt) : fmt(gmt, 2);
        el(x, "timezone", offsetText);
        el(x, "currentgmtoffset", offsetText);
        el(x, "timezoneabbreviation", place.timezoneAbbreviation());
        if (samsung) {
            // Read as "GMT+H" or "GMT+H:MM" (the fraction times 60); the offset already holds any DST.
            el(x, "currentGmtOffset", offsetText);
            el(x, "obsDaylight", "0");
        }
        x.append("</local>");
        if (samsung) {
            long start = daily == null ? now : (long) Json.num(Json.at(daily, "time", 0), now);
            x.append("<planets><sun rise=\"")
                    .append(clock12((long) Json.num(daily == null ? null : Json.at(daily, "sunrise", 0),
                            start + 6 * 3600), offset, false))
                    .append("\" set=\"")
                    .append(clock12((long) Json.num(daily == null ? null : Json.at(daily, "sunset", 0),
                            start + 18 * 3600), offset, false))
                    .append("\"/></planets>");
        }

        if (cur != null) {
            int code = (int) Json.num(cur.get("weather_code"), 0);
            boolean day = Json.num(cur.get("is_day"), 1) != 0;
            x.append("<currentconditions daylight=\"").append(day ? "True" : "False").append("\">");
            el(x, "url", "https://open-meteo.com/");
            el(x, "mobilelink", "https://open-meteo.com/");
            el(x, "traditionallink", "https://open-meteo.com/");
            el(x, "observationtime", clock12((long) Json.num(cur.get("time"), now), offset, true));
            double pressure = Json.num(cur.get("pressure_msl"), 1013);
            x.append("<pressure state=\"Steady\">")
                    .append(metric ? Long.toString(Math.round(pressure)) : fmt(pressure * 0.02953, 2))
                    .append("</pressure>");
            el(x, "temperature", round(cur.get("temperature_2m")));
            el(x, "realfeel", round(cur.get("apparent_temperature")));
            el(x, "humidity", round(cur.get("relative_humidity_2m")) + "%");
            el(x, "weathertext", Codes.text(code, pl));
            el(x, "weathericon", Codes.icon(code, day));
            el(x, "windgusts", round(cur.get("wind_gusts_10m")));
            el(x, "windspeed", round(cur.get("wind_speed_10m")));
            el(x, "winddirection", Codes.compass(Json.num(cur.get("wind_direction_10m"), 0), pl));
            double visibility = Json.num(cur.get("visibility"), 10000) / 1000.0;
            el(x, "visibility", Long.toString(Math.round(metric ? visibility : visibility * 0.621371)));
            el(x, "precip", fmt(Json.num(cur.get("precipitation"), 0), metric ? 1 : 2));
            int uv = (int) Math.round(Json.num(cur.get("uv_index"), 0));
            x.append("<uvindex index=\"").append(uv).append("\">").append(Codes.uvText(uv, pl)).append("</uvindex>");
            el(x, "dewpoint", round(cur.get("dew_point_2m")));
            el(x, "cloudcover", round(cur.get("cloud_cover")) + "%");
            x.append("</currentconditions>");
        }

        if (daily != null) {
            int code = (int) Json.num(Json.at(daily, "weather_code", 0), 0);
            x.append("<headline><text>")
                    .append(Json.xml((pl ? "Dziś: " : "Today: ") + Codes.text(code, pl) + ", max "
                            + round(Json.at(daily, "temperature_2m_max", 0)) + "°"))
                    .append("</text></headline>");
        }
        x.append("<watchwarningadvisory numActive=\"0\"></watchwarningadvisory>");

        x.append("<forecast>");
        el(x, "url", "https://open-meteo.com/");
        if (daily != null) {
            List<?> times = (List<?>) daily.get("time");
            int days = times == null ? 0 : times.size();
            for (int i = 0; i < days; i++) {
                appendDay(x, daily, hourly, i, offset, metric, pl);
            }
        }
        x.append("<hourly>");
        if (hourly != null) {
            List<?> times = (List<?>) hourly.get("time");
            int first = 0;
            while (times != null && first < times.size() && Json.num(times.get(first), 0) + 3600 <= now) {
                first++;
            }
            for (int i = first; times != null && i < times.size() && i < first + HOURS; i++) {
                appendHour(x, hourly, i, offset, metric, pl);
            }
        }
        x.append("</hourly></forecast></adc_database>");
        return x.toString();
    }

    private static void appendDay(StringBuilder x, Map<?, ?> daily, Map<?, ?> hourly, int i, long offset,
                                  boolean metric, boolean pl) {
        long start = (long) Json.num(Json.at(daily, "time", i), 0);
        x.append("<day number=\"").append(i + 1).append("\">");
        el(x, "url", "https://open-meteo.com/");
        el(x, "mobilelink", "https://open-meteo.com/");
        el(x, "traditionallink", "https://open-meteo.com/");
        el(x, "obsdate", format("MM/dd/yyyy", start, offset, Locale.US));
        el(x, "daycode", format("EEEE", start, offset, Locale.US));
        el(x, "sunrise", clock12((long) Json.num(Json.at(daily, "sunrise", i), start + 6 * 3600), offset, false));
        el(x, "sunset", clock12((long) Json.num(Json.at(daily, "sunset", i), start + 18 * 3600), offset, false));

        int code = (int) Json.num(Json.at(daily, "weather_code", i), 0);
        int precip = (int) Math.round(Json.num(Json.at(daily, "precipitation_probability_max", i), 0));
        double rain = Json.num(Json.at(daily, "rain_sum", i), 0);
        double snow = Json.num(Json.at(daily, "snowfall_sum", i), 0);
        x.append("<daytime>");
        half(x, code, true, pl, r(Json.at(daily, "temperature_2m_max", i)),
                r(Json.at(daily, "temperature_2m_min", i)), r(Json.at(daily, "apparent_temperature_max", i)),
                r(Json.at(daily, "apparent_temperature_min", i)), r(Json.at(daily, "wind_speed_10m_max", i)),
                Codes.compass(Json.num(Json.at(daily, "wind_direction_10m_dominant", i), 0), pl),
                r(Json.at(daily, "wind_gusts_10m_max", i)), precip, rain, snow, metric);
        el(x, "maxuv", round(Json.at(daily, "uv_index_max", i)));
        x.append("</daytime>");

        // Night: 18:00 of this day to 06:00 of the next, from the hourly series (daily has no night values).
        int nightCode = -1;
        double lo = Double.NaN;
        double hi = Double.NaN;
        double feelLo = Double.NaN;
        double feelHi = Double.NaN;
        double wind = 0;
        double gust = 0;
        double dir = 0;
        int nightPrecip = 0;
        double nightRain = 0;
        double nightSnow = 0;
        List<?> htimes = hourly == null ? null : (List<?>) hourly.get("time");
        for (int h = 0; htimes != null && h < htimes.size(); h++) {
            double t = Json.num(htimes.get(h), 0);
            if (t < start + 18 * 3600 || t >= start + 30 * 3600) {
                continue;
            }
            nightCode = Math.max(nightCode, (int) Json.num(Json.at(hourly, "weather_code", h), 0));
            double temp = Json.num(Json.at(hourly, "temperature_2m", h), 0);
            double feel = Json.num(Json.at(hourly, "apparent_temperature", h), temp);
            lo = Double.isNaN(lo) ? temp : Math.min(lo, temp);
            hi = Double.isNaN(hi) ? temp : Math.max(hi, temp);
            feelLo = Double.isNaN(feelLo) ? feel : Math.min(feelLo, feel);
            feelHi = Double.isNaN(feelHi) ? feel : Math.max(feelHi, feel);
            double w = Json.num(Json.at(hourly, "wind_speed_10m", h), 0);
            if (w >= wind) {
                wind = w;
                dir = Json.num(Json.at(hourly, "wind_direction_10m", h), 0);
            }
            gust = Math.max(gust, Json.num(Json.at(hourly, "wind_gusts_10m", h), 0));
            nightPrecip = Math.max(nightPrecip, (int) Json.num(Json.at(hourly, "precipitation_probability", h), 0));
            nightRain += Json.num(Json.at(hourly, "rain", h), 0);
            nightSnow += Json.num(Json.at(hourly, "snowfall", h), 0);
        }
        x.append("<nighttime>");
        if (nightCode < 0) {
            // Past the hourly range: the day's values with a night icon.
            half(x, code, false, pl, r(Json.at(daily, "temperature_2m_min", i)),
                    r(Json.at(daily, "temperature_2m_min", i)), r(Json.at(daily, "apparent_temperature_min", i)),
                    r(Json.at(daily, "apparent_temperature_min", i)),
                    r(Json.at(daily, "wind_speed_10m_max", i)),
                    Codes.compass(Json.num(Json.at(daily, "wind_direction_10m_dominant", i), 0), pl),
                    r(Json.at(daily, "wind_gusts_10m_max", i)), precip, 0, 0, metric);
        } else {
            half(x, nightCode, false, pl, Math.round(hi), Math.round(lo), Math.round(feelHi), Math.round(feelLo),
                    Math.round(wind), Codes.compass(dir, pl), Math.round(gust), nightPrecip, nightRain, nightSnow,
                    metric);
        }
        x.append("</nighttime>");
        x.append("</day>");
    }

    private static void half(StringBuilder x, int code, boolean day, boolean pl, long high, long low, long feelHigh,
                             long feelLow, long wind, String direction, long gust, int precip, double rain,
                             double snow, boolean metric) {
        el(x, "txtshort", Codes.text(code, pl));
        el(x, "weathericon", Codes.icon(code, day));
        el(x, "hightemperature", Long.toString(high));
        el(x, "lowtemperature", Long.toString(low));
        el(x, "realfeelhigh", Long.toString(feelHigh));
        el(x, "realfeellow", Long.toString(feelLow));
        el(x, "windspeed", Long.toString(wind));
        el(x, "winddirection", direction);
        el(x, "windgust", Long.toString(gust));
        boolean storm = code >= 95;
        boolean snowy = snow > 0 || (code >= 71 && code <= 77) || code == 85 || code == 86;
        boolean icy = code == 56 || code == 57 || code == 66 || code == 67;
        int rainProb = snowy && !icy && rain == 0 ? 0 : precip;
        int snowProb = snowy ? precip : 0;
        int iceProb = icy ? precip : 0;
        el(x, "precipitationprobability", Integer.toString(precip));
        el(x, "rainprobability", Integer.toString(rainProb));
        el(x, "snowprobability", Integer.toString(snowProb));
        el(x, "iceprobability", Integer.toString(iceProb));
        el(x, "tstormprob", Integer.toString(storm ? precip : 0));
        // The TouchWiz widget's add-city parser (ParserHandlerSingle) reads camelCase probability tags and
        // parseInt()s them; without these the buffers stay empty and the add fails with NumberFormatException.
        // The standalone app's parser reads the lowercase names above, so emit both.
        el(x, "precipitationProbability", Integer.toString(precip));
        el(x, "rainProbability", Integer.toString(rainProb));
        el(x, "snowProbability", Integer.toString(snowProb));
        el(x, "iceProbability", Integer.toString(iceProb));
        // Open-Meteo snowfall is in cm (or inches with precipitation_unit=inch): mm for the app in metric.
        double snowMm = metric ? snow * 10 : snow;
        el(x, "rainamount", fmt(rain, metric ? 1 : 2));
        el(x, "snowamount", fmt(snowMm, metric ? 1 : 2));
        el(x, "iceamount", fmt(0, metric ? 1 : 2));
        // The TouchWiz widget's add-city parser (ParserHandlerSingle) does Float.parseFloat on precipamount; without
        // this element its buffer stays empty and the add fails with NumberFormatException, so always emit it.
        el(x, "precipamount", fmt(rain + snowMm, metric ? 1 : 2));
    }

    private static void appendHour(StringBuilder x, Map<?, ?> hourly, int i, long offset, boolean metric,
                                   boolean pl) {
        long t = (long) Json.num(Json.at(hourly, "time", i), 0);
        int code = (int) Json.num(Json.at(hourly, "weather_code", i), 0);
        boolean day = Json.num(Json.at(hourly, "is_day", i), 1) != 0;
        x.append("<hour time=\"").append(hourLabel(t, offset)).append("\">");
        el(x, "url", "https://open-meteo.com/");
        el(x, "txtshort", Codes.text(code, pl));
        el(x, "weathericon", Codes.icon(code, day));
        el(x, "temperature", round(Json.at(hourly, "temperature_2m", i)));
        el(x, "realfeel", round(Json.at(hourly, "apparent_temperature", i)));
        el(x, "dewpoint", round(Json.at(hourly, "dew_point_2m", i)));
        el(x, "humidity", round(Json.at(hourly, "relative_humidity_2m", i)));
        el(x, "precipitationprobability", round(Json.at(hourly, "precipitation_probability", i)));
        el(x, "windspeed", round(Json.at(hourly, "wind_speed_10m", i)));
        el(x, "winddirection", Codes.compass(Json.num(Json.at(hourly, "wind_direction_10m", i), 0), pl));
        el(x, "windgust", round(Json.at(hourly, "wind_gusts_10m", i)));
        double snow = Json.num(Json.at(hourly, "snowfall", i), 0);
        el(x, "rain", fmt(Json.num(Json.at(hourly, "rain", i), 0), metric ? 1 : 2));
        el(x, "snow", fmt(metric ? snow * 10 : snow, metric ? 1 : 2));
        el(x, "ice", fmt(0, metric ? 1 : 2));
        x.append("</hour>");
    }

    /** The parser's "failure" element: the app shows its own error. */
    static String failure(String message) {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?><adc_database><failure>" + Json.xml(message)
                + "</failure></adc_database>";
    }

    private static void el(StringBuilder x, String name, String value) {
        x.append('<').append(name).append('>').append(Json.xml(value == null ? "" : value)).append("</")
                .append(name).append('>');
    }

    static long r(Object value) {
        return Math.round(Json.num(value, 0));
    }

    static String round(Object value) {
        return Long.toString(Math.round(Json.num(value, 0)));
    }

    static String fmt(double v, int decimals) {
        return String.format(Locale.US, "%." + decimals + "f", Double.valueOf(v));
    }

    private static String format(String pattern, long unixSeconds, long offsetSeconds, Locale locale) {
        SimpleDateFormat f = new SimpleDateFormat(pattern, locale);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date((unixSeconds + offsetSeconds) * 1000));
    }

    /** "15:20" local. */
    static String clock24(long unixSeconds, long offsetSeconds) {
        return format("HH:mm", unixSeconds, offsetSeconds, Locale.US);
    }

    /** "3:20 PM" local; whole hour ("3:00 PM") for an observation. */
    static String clock12(long unixSeconds, long offsetSeconds, boolean wholeHour) {
        long t = wholeHour ? unixSeconds - ((unixSeconds + offsetSeconds) % 3600 + 3600) % 3600 : unixSeconds;
        return format("h:mm a", t, offsetSeconds, Locale.US);
    }

    /** "3 PM": the parser splits on the space and reads the hour with Integer.parseInt. */
    static String hourLabel(long unixSeconds, long offsetSeconds) {
        return format("h a", unixSeconds, offsetSeconds, Locale.US);
    }
}
