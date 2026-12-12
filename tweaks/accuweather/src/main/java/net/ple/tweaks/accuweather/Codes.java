package net.ple.tweaks.accuweather;

/** WMO weather codes (Open-Meteo) to AccuWeather icon numbers (the app's icon_01..icon_44) and short texts. */
final class Codes {

    private Codes() {
    }

    /** Two digits, as the app's drawables are named (icon_07). */
    static String icon(int wmo, boolean day) {
        int n;
        if (wmo == 0) {
            n = day ? 1 : 33;
        } else if (wmo == 1) {
            n = day ? 2 : 34;
        } else if (wmo == 2) {
            n = day ? 3 : 35;
        } else if (wmo == 3) {
            n = 7;
        } else if (wmo == 45 || wmo == 48) {
            n = 11;
        } else if (wmo >= 51 && wmo <= 55) {
            n = 12;
        } else if (wmo == 56 || wmo == 57 || wmo == 66 || wmo == 67) {
            n = 26;
        } else if (wmo >= 61 && wmo <= 65) {
            n = 18;
        } else if (wmo == 71 || wmo == 73 || wmo == 75) {
            n = 22;
        } else if (wmo == 77) {
            n = 19;
        } else if (wmo == 80 || wmo == 81) {
            n = day ? 14 : 39;
        } else if (wmo == 82) {
            n = day ? 13 : 40;
        } else if (wmo == 85 || wmo == 86) {
            n = day ? 21 : 43;
        } else if (wmo >= 95) {
            n = day ? 15 : 42;
        } else {
            n = day ? 6 : 38;
        }
        return n < 10 ? "0" + n : Integer.toString(n);
    }

    static String text(int wmo, boolean pl) {
        String[][] table = {
            {"0", "Sunny", "Słonecznie"},
            {"1", "Mostly sunny", "Przeważnie słonecznie"},
            {"2", "Partly sunny", "Częściowe zachmurzenie"},
            {"3", "Cloudy", "Pochmurno"},
            {"48", "Fog", "Mgła"},
            {"55", "Drizzle", "Mżawka"},
            {"57", "Freezing drizzle", "Marznąca mżawka"},
            {"61", "Light rain", "Słaby deszcz"},
            {"63", "Rain", "Deszcz"},
            {"65", "Heavy rain", "Ulewa"},
            {"67", "Freezing rain", "Marznący deszcz"},
            {"71", "Light snow", "Słaby śnieg"},
            {"75", "Snow", "Śnieg"},
            {"77", "Flurries", "Krupa śnieżna"},
            {"81", "Showers", "Przelotne opady"},
            {"82", "Heavy showers", "Silne przelotne opady"},
            {"86", "Snow showers", "Przelotny śnieg"},
            {"99", "Thunderstorms", "Burze"}};
        for (String[] row : table) {
            if (wmo <= Integer.parseInt(row[0])) {
                return pl ? row[2] : row[1];
            }
        }
        return pl ? "Brak danych" : "Unknown";
    }

    /** 16-point compass ("WSW"); the app shows these abbreviations as they are. */
    static String compass(double degrees, boolean pl) {
        String[] names = {"N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW",
            "NW", "NNW"};
        return names[(int) Math.round(((degrees % 360) + 360) % 360 / 22.5) % 16];
    }

    static String uvText(int uv, boolean pl) {
        if (uv <= 2) {
            return pl ? "Niski" : "Low";
        }
        if (uv <= 5) {
            return pl ? "Umiarkowany" : "Moderate";
        }
        if (uv <= 7) {
            return pl ? "Wysoki" : "High";
        }
        if (uv <= 10) {
            return pl ? "Bardzo wysoki" : "Very High";
        }
        return pl ? "Ekstremalny" : "Extreme";
    }
}
