package net.ple.tweaks.playmusic;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.ple.sdk.RootAccess;

/**
 * Turns the subscription on in the installed app, which otherwise learns of it with its next sync, hours later. An app
 * without an account is left alone: choosing one in its setup screen asks this tweak and turns the sync on as well.
 */
final class Subscription {
    static final String PACKAGE = "com.google.android.music";
    private static final String DATA = "/data/data/" + PACKAGE;
    private static final String CONFIG = DATA + "/databases/config.db";
    private static final String PREFS = DATA + "/shared_prefs/MusicPreferences.xml";
    private static final long TIMEOUT = 30000L;
    private static final long DAY = 24 * 3600 * 1000L;
    /** When the app last heard of the subscription; it stops believing in it after 30 days. */
    private static final Pattern HEARD = Pattern.compile("(name=\"NautilusTimestampMillisec\" value=\")(\\d+)\"");

    private Subscription() {
    }

    /** What was done, for the log. */
    static String turnOn(RootAccess root, File work) throws IOException {
        File db = new File(work, "config.db");
        File prefs = new File(work, "prefs.xml");
        try {
            if (!copy(root, db, prefs)) {
                return "the app was not set up yet: open it and choose an account";
            }
            if (isOn(db) && renewed(read(prefs)) == null) {
                return "the subscription is active";
            }
            run(root, "am force-stop " + PACKAGE);
            copy(root, db, prefs); // what the app saved last
            write(db);
            String text = renewed(read(prefs));
            if (text != null) {
                FileOutputStream out = new FileOutputStream(prefs);
                try {
                    out.write(text.getBytes("UTF-8"));
                } finally {
                    out.close();
                }
            }
            // Written into the same files, so owner, mode and SELinux label stay.
            run(root, "am force-stop " + PACKAGE + "; cat '" + db.getPath() + "' > " + CONFIG + " && rm -f " + CONFIG
                    + "-journal " + CONFIG + "-wal " + CONFIG + "-shm"
                    + (text == null ? "" : " && cat '" + prefs.getPath() + "' > " + PREFS));
            return "turned the subscription on";
        } finally {
            db.delete();
            new File(db.getPath() + "-journal").delete();
            prefs.delete();
        }
    }

    private static boolean copy(RootAccess root, File db, File prefs) throws IOException {
        RootAccess.Result r = run(root, "if [ -s " + CONFIG + " ] && [ -s " + PREFS + " ]; then cat " + CONFIG + " > '"
                + db.getPath() + "' && cat " + PREFS + " > '" + prefs.getPath() + "' && chmod 666 '" + db.getPath()
                + "' '" + prefs.getPath() + "' && echo found; fi");
        return r.stdout != null && r.stdout.contains("found");
    }

    private static RootAccess.Result run(RootAccess root, String command) throws IOException {
        RootAccess.Result r = root.run("(" + command + ")", TIMEOUT);
        if (r.exitCode != 0) {
            throw new IOException("exit " + r.exitCode + " " + r.stderr);
        }
        return r;
    }

    private static boolean isOn(File db) {
        SQLiteDatabase d = SQLiteDatabase.openDatabase(db.getPath(), null, SQLiteDatabase.OPEN_READWRITE);
        try {
            Cursor c = d.rawQuery("SELECT Value FROM CONFIG WHERE Type=1 AND Name='isNautilusUser'", null);
            try {
                return c.moveToFirst() && "true".equals(c.getString(0));
            } finally {
                c.close();
            }
        } finally {
            d.close();
        }
    }

    private static void write(File db) {
        SQLiteDatabase d = SQLiteDatabase.openDatabase(db.getPath(), null, SQLiteDatabase.OPEN_READWRITE);
        try {
            String[][] all = {{"isNautilusUser", "true"}, {"isNautilusAvailable", "true"},
                {"nautilusExpirationTimeMs", String.valueOf(System.currentTimeMillis() + 365 * DAY)}};
            for (String[] e : all) {
                ContentValues v = new ContentValues();
                v.put("Name", e[0]);
                v.put("Value", e[1]);
                v.put("Type", 1);
                d.insertWithOnConflict("CONFIG", null, v, SQLiteDatabase.CONFLICT_REPLACE);
            }
        } finally {
            d.close();
        }
    }

    private static String read(File f) throws IOException {
        return Library.text(new FileInputStream(f));
    }

    /** The app's preferences with a new date in them, or null when the date there is recent. */
    static String renewed(String prefs) {
        Matcher m = HEARD.matcher(prefs);
        if (!m.find() || Math.abs(System.currentTimeMillis() - Long.parseLong(m.group(2))) < 7 * DAY) {
            return null;
        }
        return prefs.substring(0, m.start(2)) + System.currentTimeMillis() + prefs.substring(m.end(2));
    }
}
