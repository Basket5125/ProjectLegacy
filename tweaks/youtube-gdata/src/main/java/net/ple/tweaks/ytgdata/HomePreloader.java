package net.ple.tweaks.ytgdata;

import java.util.Calendar;

/**
 * Rebuilds the cached YouTube home page once a day, at night, so the first time an app opens the next day the home
 * feed is already in the cache and the app shows it at once. It only rebuilds the variants an app on this phone has
 * actually asked for (see {@link YoutubeiEndpoint#recordHomeVariant}).
 *
 * <p>This is best-effort: the engine has no alarm, so the work is driven by a daemon thread that lives as long as the
 * engine process does. Android may stop the engine overnight; then the next app open builds the page the slow way
 * once, as before, and the preload warms it again from the following night. The day of the last run is kept in
 * storage so a restart within the same day does not rebuild everything again.
 */
final class HomePreloader {

    private static final String TAG = "HomePreloader";
    /** Wait after the engine starts before the first rebuild, so start-up is not slowed. */
    private static final long SETTLE_MS = 30L * 1000;
    private static final long DAY_MS = 24L * 60 * 60 * 1000;
    private static final String LAST_DAY_KEY = "home_preload_day";

    private static Thread thread;
    private static volatile boolean running;

    private HomePreloader() { }

    static synchronized void start() {
        if (running) return;
        running = true;
        thread = new Thread(new Runnable() {
            @Override
            public void run() {
                loop();
            }
        }, "youtubei-home-preload");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    static synchronized void stop() {
        running = false;
        if (thread != null) {
            thread.interrupt();
            thread = null;
        }
    }

    private static void loop() {
        try {
            Thread.sleep(SETTLE_MS);
        } catch (InterruptedException e) {
            return;
        }
        long lastRunDay = readLastRunDay();
        while (running) {
            Config config = Config.get();
            if (config.getBool("home_preload", true)) {
                long today = localDay(System.currentTimeMillis());
                if (today != lastRunDay) {
                    try {
                        int n = YoutubeiEndpoint.preloadHome(Ctx.INSTANCE, config);
                        if (n > 0) {
                            lastRunDay = today;
                            writeLastRunDay(today);
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "preload failed: " + t);
                    }
                }
            }
            long sleep = msUntilHour(config.getInt("home_preload_hour", 3));
            try {
                Thread.sleep(sleep);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /** Milliseconds from now until the next time the local clock reads {@code hour}:00. */
    private static long msUntilHour(int hour) {
        if (hour < 0 || hour > 23) hour = 3;
        long now = System.currentTimeMillis();
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, hour);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        long at = c.getTimeInMillis();
        if (at <= now) at += DAY_MS;
        return at - now;
    }

    /** A number that changes once per local day: year and day-of-year together. */
    private static long localDay(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return c.get(Calendar.YEAR) * 1000L + c.get(Calendar.DAY_OF_YEAR);
    }

    private static long readLastRunDay() {
        if (Host.storage == null) return -1;
        try {
            String v = Host.storage.get(LAST_DAY_KEY);
            return v == null || v.isEmpty() ? -1 : Long.parseLong(v.trim());
        } catch (Exception e) {
            return -1;
        }
    }

    private static void writeLastRunDay(long day) {
        if (Host.storage == null) return;
        try {
            Host.storage.put(LAST_DAY_KEY, Long.toString(day));
        } catch (Exception ignored) {
        }
    }
}
