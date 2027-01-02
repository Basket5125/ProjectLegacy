package net.ple.tweaks.vine;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Vine knows posts and people by 63-bit numbers, diVine by 64 hex digits. The number of an old post is the one it had
 * on Vine: its short id ({@code vine.co/v/…}) is that number in base 49. Everything else gets the first 60 bits of its
 * diVine id, and the whole id is written down.
 */
final class Ids {
    private static final String ALPHABET = "BuzaW7ZmKAqbhMVei5J1nvr6gXHwdpDjITtFUPxQ20E9VY3Ll";
    private static final int KEEP = 4000;

    private final File file;
    private final Map<Long, String> known = new LinkedHashMap<Long, String>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, String> eldest) {
            return size() > KEEP;
        }
    };
    private int lines;

    Ids(File file) {
        this.file = file;
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(file), "US-ASCII"));
            try {
                for (String l = r.readLine(); l != null; l = r.readLine()) {
                    if (isHex(l)) {
                        known.put(number(l), l);
                        lines++;
                    }
                }
            } finally {
                r.close();
            }
        } catch (IOException e) {
            // Nothing written down yet.
        }
    }

    /** The number of a short id, or -1 if it is none of Vine's. */
    static long decode(String shortId) {
        long n = 0;
        for (int i = 0; i < shortId.length(); i++) {
            int digit = ALPHABET.indexOf(shortId.charAt(i));
            if (digit < 0 || n > (Long.MAX_VALUE - digit) / 49) {
                return -1;
            }
            n = n * 49 + digit;
        }
        return shortId.length() > 0 && encode(n).equals(shortId) ? n : -1;
    }

    static String encode(long n) {
        StringBuilder s = new StringBuilder();
        for (long left = n; left > 0; left /= 49) {
            s.append(ALPHABET.charAt((int) (left % 49)));
        }
        return s.reverse().toString();
    }

    private static long number(String hex) {
        return Long.parseLong(hex.substring(0, 15), 16);
    }

    static boolean isHex(String s) {
        if (s == null || s.length() != 64) {
            return false;
        }
        for (int i = 0; i < 64; i++) {
            if (Character.digit(s.charAt(i), 16) < 0) {
                return false;
            }
        }
        return true;
    }

    /** The number for a diVine id. */
    synchronized long of(String hex) {
        if (!isHex(hex)) {
            return 0;
        }
        long n = number(hex);
        if (known.put(n, hex) == null) {
            write(hex);
        }
        return n;
    }

    /** The diVine id of a number given out by {@link #of}, or null. */
    synchronized String hex(long number) {
        return known.get(number);
    }

    private void write(String hex) {
        try {
            boolean all = ++lines > 2 * KEEP;
            Writer w = new OutputStreamWriter(new FileOutputStream(file, !all), "US-ASCII");
            try {
                if (all) {
                    for (String h : known.values()) {
                        w.write(h + "\n");
                    }
                    lines = known.size();
                } else {
                    w.write(hex + "\n");
                }
            } finally {
                w.close();
            }
        } catch (IOException e) {
            // It is known until PLE stops.
        }
    }
}
