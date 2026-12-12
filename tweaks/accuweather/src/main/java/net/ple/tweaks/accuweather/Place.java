package net.ple.tweaks.accuweather;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * A location as the app knows it: an AccuWeather "location key" plus name and position.
 *
 * <p>Keys are numeric, like AccuWeather's. A place found by name keeps its GeoNames id (Open-Meteo geocoding's
 * {@code id}), so it can be looked up again. A place found from the phone's position encodes the position itself:
 * "9" + (lat + 90) * 1000 + (lon + 180) * 1000, six digits each (13 digits; GeoNames ids have at most 9).
 */
final class Place {

    String key = "";
    String name = "";
    String admin = "";
    String adminId = "";
    String country = "";
    String countryCode = "";
    String postalCode = "";
    String timezone = "";
    double lat;
    double lon;

    static boolean isPositionKey(String key) {
        return key != null && key.length() == 13 && key.charAt(0) == '9' && digits(key);
    }

    static boolean digits(String s) {
        if (s == null || s.length() == 0) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }

    static String positionKey(double lat, double lon) {
        long la = Math.round((clamp(lat, -90, 90) + 90) * 1000);
        long lo = Math.round((clamp(lon, -180, 180) + 180) * 1000);
        return String.format(Locale.US, "9%06d%06d", Long.valueOf(la), Long.valueOf(lo));
    }

    /** {lat, lon} of a position key. */
    static double[] decodePositionKey(String key) {
        double lat = Long.parseLong(key.substring(1, 7)) / 1000.0 - 90;
        double lon = Long.parseLong(key.substring(7, 13)) / 1000.0 - 180;
        return new double[] {lat, lon};
    }

    private static double clamp(double v, double min, double max) {
        return v < min ? min : v > max ? max : v;
    }

    /** One result of Open-Meteo geocoding ({id, name, latitude, longitude, admin1, country, ...}). */
    static Place fromGeocoding(Map<?, ?> r) {
        Place p = new Place();
        p.key = Long.toString((long) Json.num(r.get("id"), 0));
        p.name = Json.str(r.get("name"));
        p.admin = Json.str(r.get("admin1"));
        p.adminId = r.get("admin1_id") instanceof Double ? Long.toString((long) Json.num(r.get("admin1_id"), 0)) : "";
        p.country = Json.str(r.get("country"));
        p.countryCode = Json.str(r.get("country_code")).toUpperCase(Locale.US);
        p.timezone = Json.str(r.get("timezone"));
        p.lat = Json.num(r.get("latitude"), 0);
        p.lon = Json.num(r.get("longitude"), 0);
        Object postcodes = r.get("postcodes");
        if (postcodes instanceof List && !((List<?>) postcodes).isEmpty()) {
            p.postalCode = Json.str(((List<?>) postcodes).get(0));
        }
        return p;
    }

    /** Hours east of UTC now, e.g. 1.0 for Europe/Warsaw in winter. */
    double gmtOffsetHours() {
        TimeZone tz = timezone.length() > 0 ? TimeZone.getTimeZone(timezone) : TimeZone.getTimeZone("UTC");
        return tz.getOffset(System.currentTimeMillis()) / 3600000.0;
    }

    String timezoneAbbreviation() {
        TimeZone tz = timezone.length() > 0 ? TimeZone.getTimeZone(timezone) : TimeZone.getTimeZone("UTC");
        return tz.getDisplayName(tz.inDaylightTime(new java.util.Date()), TimeZone.SHORT, Locale.US);
    }

    /** The place as an AccuWeather Locations API v1 result (the fields the app's Gson model reads). */
    String toLocationJson() {
        String offset = String.format(Locale.US, "%.1f", Double.valueOf(gmtOffsetHours()));
        String latS = String.format(Locale.US, "%.3f", Double.valueOf(lat));
        String lonS = String.format(Locale.US, "%.3f", Double.valueOf(lon));
        String region = region(countryCode);
        return "{\"Version\":1,\"Key\":" + Json.quote(key) + ",\"Type\":\"City\",\"Rank\":30"
                + ",\"LocalizedName\":" + Json.quote(name) + ",\"EnglishName\":" + Json.quote(name)
                + ",\"PrimaryPostalCode\":" + Json.quote(postalCode)
                + ",\"Region\":{\"ID\":" + Json.quote(region) + ",\"LocalizedName\":" + Json.quote(region)
                + ",\"EnglishName\":" + Json.quote(region) + "}"
                + ",\"Country\":{\"ID\":" + Json.quote(countryCode) + ",\"LocalizedName\":" + Json.quote(country)
                + ",\"EnglishName\":" + Json.quote(country) + "}"
                + ",\"AdministrativeArea\":{\"ID\":" + Json.quote(adminId.length() > 0 ? adminId : admin)
                + ",\"LocalizedName\":" + Json.quote(admin) + ",\"EnglishName\":" + Json.quote(admin)
                + ",\"Level\":1,\"LocalizedType\":\"\",\"EnglishType\":\"\",\"CountryID\":"
                + Json.quote(countryCode) + "}"
                + ",\"TimeZone\":{\"Code\":" + Json.quote(timezoneAbbreviation()) + ",\"Name\":"
                + Json.quote(timezone) + ",\"GmtOffset\":" + offset + ",\"IsDaylightSaving\":false}"
                + ",\"GeoPosition\":{\"Latitude\":" + latS + ",\"Longitude\":" + lonS + "}"
                // The app's Gson model names this field geoPosition (no @SerializedName).
                + ",\"geoPosition\":{\"latitude\":" + Json.quote(latS) + ",\"longitude\":" + Json.quote(lonS) + "}"
                + ",\"IsAlias\":false,\"SupplementalAdminAreas\":[],\"DataSets\":[]"
                + ",\"Details\":{\"Key\":" + Json.quote(key) + ",\"StationCode\":\"\",\"StationGmtOffset\":"
                + offset + ",\"BandMap\":\"\",\"Climo\":\"\",\"LocalRadar\":\"\",\"MediaRegion\":\"\""
                + ",\"Metar\":\"\",\"NXMetro\":\"\",\"NXState\":\"\",\"Population\":0"
                + ",\"PrimaryWarningCountyCode\":\"\",\"PrimaryWarningZoneCode\":\"\",\"Satellite\":\"\""
                + ",\"Synoptic\":\"\",\"MarineStation\":\"\",\"MarineStationGMTOffset\":\"\""
                + ",\"VideoCode\":\"\",\"DMA\":null,\"PartnerID\":null,\"Sources\":[]}}";
    }

    private static String region(String countryCode) {
        String eu = ",AD,AL,AT,BA,BE,BG,BY,CH,CY,CZ,DE,DK,EE,ES,FI,FR,GB,GR,HR,HU,IE,IS,IT,LI,LT,LU,LV,MC,MD,ME,MK,"
                + "MT,NL,NO,PL,PT,RO,RS,RU,SE,SI,SK,SM,UA,VA,XK,";
        if (eu.contains("," + countryCode + ",")) {
            return "EUR";
        }
        if ("US".equals(countryCode) || "CA".equals(countryCode) || "MX".equals(countryCode)) {
            return "NAM";
        }
        return "WORLD";
    }
}
