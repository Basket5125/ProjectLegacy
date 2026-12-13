package net.ple.tweaks.gnow;

/** WMO weather codes (Open-Meteo) to a short description and Google's own weather icons (ssl.gstatic.com). */
final class Wmo {
    private static final String ICONS = "https://ssl.gstatic.com/onebox/weather/64/";

    private Wmo() {
    }

    static String icon(int code, boolean day) {
        String name;
        if (code == 0) name = "sunny"; // the 2013 set has no night icons
        else if (code == 1 || code == 2) name = "partly_cloudy";
        else if (code == 3) name = "cloudy";
        else if (code == 45 || code == 48) name = "fog";
        else if (code >= 51 && code <= 57) name = "rain_light";
        else if (code == 61 || code == 80) name = "rain_light";
        else if (code == 63 || code == 81) name = "rain";
        else if (code == 65 || code == 82) name = "rain_heavy";
        else if (code == 66 || code == 67) name = "sleet";
        else if (code == 71 || code == 85) name = "snow_light";
        else if (code == 73 || code == 75 || code == 77 || code == 86) name = "snow";
        else if (code >= 95) name = "thunderstorms";
        else name = "cloudy";
        return ICONS + name + ".png";
    }

    static String text(int code, String lang) {
        boolean pl = "pl".equals(lang);
        if (code == 0) return pl ? "Słonecznie" : "Clear";
        if (code == 1) return pl ? "Przeważnie słonecznie" : "Mostly sunny";
        if (code == 2) return pl ? "Częściowe zachmurzenie" : "Partly cloudy";
        if (code == 3) return pl ? "Pochmurno" : "Cloudy";
        if (code == 45 || code == 48) return pl ? "Mgła" : "Fog";
        if (code >= 51 && code <= 57) return pl ? "Mżawka" : "Drizzle";
        if (code == 61 || code == 80) return pl ? "Słabe opady deszczu" : "Light rain";
        if (code == 63 || code == 81) return pl ? "Deszcz" : "Rain";
        if (code == 65 || code == 82) return pl ? "Ulewa" : "Heavy rain";
        if (code == 66 || code == 67) return pl ? "Marznący deszcz" : "Freezing rain";
        if (code == 71 || code == 85) return pl ? "Słabe opady śniegu" : "Light snow";
        if (code == 73 || code == 75 || code == 86) return pl ? "Śnieg" : "Snow";
        if (code == 77) return pl ? "Ziarna śniegu" : "Snow grains";
        if (code >= 95) return pl ? "Burza" : "Thunderstorm";
        return pl ? "Pochmurno" : "Cloudy";
    }
}
