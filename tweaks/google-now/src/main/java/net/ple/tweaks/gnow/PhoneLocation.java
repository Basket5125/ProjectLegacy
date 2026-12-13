package net.ple.tweaks.gnow;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.ple.sdk.RootAccess;
import net.ple.sdk.TweakContext;

/**
 * The "phone-location" feature: the phone's last known position (GPS first, then the network provider) read with
 * root from {@code dumpsys location}, for when the Google app sends none. Android only has one if location is on in
 * the system settings and some app asked for it recently. Coordinates are never logged.
 */
final class PhoneLocation {
    static final String FEATURE = "phone-location";
    private static final long MAX_AGE_MS = 5 * 60 * 1000L;
    private static final long TIMEOUT_MS = 15000;

    /** 4.x: "gps: Location[gps 53.428543,14.552812 acc=..." */
    private static final Pattern MODERN = Pattern.compile("Location\\[(\\w+) (-?\\d+\\.\\d+),(-?\\d+\\.\\d+)");
    /** 2.3: "Location[mProvider=gps,mTime=...,mLatitude=53.42,mLongitude=14.55,..." */
    private static final Pattern OLD = Pattern.compile(
            "mProvider=(\\w+)[^\\]]*?mLatitude=(-?\\d+\\.\\d+),\\s*mLongitude=(-?\\d+\\.\\d+)");

    private static final Object LOCK = new Object();
    private static double[] cached;
    private static long cachedAt;
    private static boolean warned;

    private PhoneLocation() {
    }

    /** The position, or null if the feature is off, root is missing or Android knows none. */
    static double[] read(TweakContext ctx) {
        boolean on;
        try {
            on = ctx.isFeatureEnabled(FEATURE);
        } catch (LinkageError e) {
            return null; // PLE without optional features
        }
        if (!on) return null;
        synchronized (LOCK) {
            if (System.currentTimeMillis() - cachedAt < MAX_AGE_MS) return cached;
        }
        double[] p = null;
        RootAccess root = ctx.root(FEATURE);
        if (root != null) {
            try {
                RootAccess.Result r = root.run("dumpsys location", TIMEOUT_MS);
                p = parse(r.stdout);
            } catch (Exception e) {
                ctx.log().warn("reading the phone's location failed: " + e.getClass().getSimpleName());
            }
        }
        synchronized (LOCK) {
            if (p == null && !warned) {
                ctx.log().info("the phone knows no location: turn on location (GPS or network) in the system"
                        + " settings");
                warned = true;
            }
            if (p != null) warned = false;
            cached = p;
            cachedAt = System.currentTimeMillis();
        }
        return p;
    }

    /** Best provider in a dumpsys dump: gps, then network, then any other (fused, passive). */
    static double[] parse(String dump) {
        if (dump == null) return null;
        double[] best = null;
        int bestRank = Integer.MAX_VALUE;
        for (Pattern pattern : new Pattern[] {MODERN, OLD}) {
            Matcher m = pattern.matcher(dump);
            while (m.find()) {
                String provider = m.group(1).toLowerCase(Locale.US);
                int rank = "gps".equals(provider) ? 0 : "network".equals(provider) ? 1 : 2;
                double lat;
                double lng;
                try {
                    lat = Double.parseDouble(m.group(2));
                    lng = Double.parseDouble(m.group(3));
                } catch (NumberFormatException e) {
                    continue;
                }
                if (Math.abs(lat) > 90 || Math.abs(lng) > 180 || lat == 0 && lng == 0) continue;
                if (rank < bestRank) {
                    best = new double[] {lat, lng};
                    bestRank = rank;
                }
            }
        }
        return best;
    }
}
