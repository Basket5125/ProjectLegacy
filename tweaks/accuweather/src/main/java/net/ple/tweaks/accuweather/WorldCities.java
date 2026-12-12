package net.ple.tweaks.accuweather;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The Samsung widget's own world city list (assets/worldcity.db in its installed APK): the old AccuWeather city keys
 * its map asks briefing_weather.asp about, with name, state and country but no coordinates. Read from the APK on the
 * phone (APKs are world-readable, no root), never shipped with the tweak.
 */
final class WorldCities {

    static final String[] PACKAGES = {
        "com.sec.android.widgetapp.ap.hero.accuweather",
        "com.sec.android.widgetapp.ap.hero.accuweather.widget",
    };

    /** City key ("224032") to {city, state, country}; empty when no widget APK carries the list. */
    private static Map<String, String[]> cities;

    private WorldCities() {
    }

    static synchronized Map<String, String[]> load(String[] apkPaths) {
        if (cities != null) {
            return cities;
        }
        Map<String, String[]> out = new HashMap<String, String[]>();
        for (String apk : apkPaths) {
            if (apk == null || !out.isEmpty()) {
                continue;
            }
            try {
                File db = extract(apk);
                if (db != null) {
                    read(db, out);
                    db.delete();
                }
            } catch (Exception e) {
                out.clear();
            }
        }
        cities = out;
        return out;
    }

    private static File extract(String apk) throws Exception {
        ZipFile zip = new ZipFile(apk);
        try {
            ZipEntry entry = zip.getEntry("assets/worldcity.db");
            if (entry == null) {
                return null;
            }
            File file = File.createTempFile("worldcity", ".db");
            InputStream in = zip.getInputStream(entry);
            OutputStream o = new FileOutputStream(file);
            try {
                byte[] buf = new byte[16 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    o.write(buf, 0, n);
                }
            } finally {
                o.close();
                in.close();
            }
            return file;
        } finally {
            zip.close();
        }
    }

    private static void read(File file, Map<String, String[]> out) {
        SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getPath(), null,
                SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS);
        try {
            Cursor c = db.rawQuery("SELECT LOCCODE, CITYNAME, STATE, COUNTRYNAME FROM INFOALARM_WEATHER_CITY", null);
            try {
                while (c.moveToNext()) {
                    String code = c.getString(0);
                    if (code == null || !code.startsWith("cityId:")) {
                        continue;
                    }
                    out.put(code.substring(7).trim(), new String[] {clean(c.getString(1)), clean(c.getString(2)),
                        clean(c.getString(3))});
                }
            } finally {
                c.close();
            }
        } finally {
            db.close();
        }
    }

    /** Some names carry a stray backtick such as "`Adan". */
    static String clean(String s) {
        return s == null ? "" : s.replace("`", "").trim();
    }
}
