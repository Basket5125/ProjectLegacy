package net.ple.tweaks.ytgdata;

import java.io.UnsupportedEncodingException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Display name → channel id, remembered from the feeds the tweak writes. Old apps (e.g. YouTube 2.3.4) show the text
 * of {@code media:credit} as the uploader and build channel links from it ({@code /feeds/api/users/<text>/...}); the
 * proxy put the channel id there, which the apps then displayed under every title. The tweak writes the channel's
 * display name instead and resolves it back here when the app opens the channel.
 *
 * <p>The mapping is also kept on disk (when the tweak has a cache directory), so a channel link in a feed the app
 * cached still opens after the engine process restarted. Names come back the way the app put them into the path:
 * percent-decoded by the engine, possibly with {@code +} for spaces (URLEncoder) or as raw UTF-8 bytes read as
 * Latin-1 (an app that did not encode the path at all); all of those are tried.
 */
final class ChannelNames {

    private static final int MAX = 2000;
    private static final String AREA = "channel_names_v1";

    private static final Map<String, String> IDS = new LinkedHashMap<String, String>(256, 0.75f, true) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > MAX;
        }
    };

    private ChannelNames() {
    }

    /**
     * Text for {@code media:credit}: the display name when known (remembered for {@link #idFor}), else the id. A name
     * that cannot travel as one path segment ({@code /}, {@code ?}, {@code #}, {@code %}, control characters) is not
     * used: the app would build a link the router cannot match, so the id is written as the proxy did.
     */
    static String credit(String displayName, String channelId) {
        if (channelId == null || channelId.length() == 0) {
            return displayName == null ? "" : displayName;
        }
        if (displayName == null || displayName.trim().length() == 0 || !pathSafe(displayName.trim())) {
            return channelId;
        }
        String name = displayName.trim();
        remember(name, channelId);
        return name;
    }

    /** Remembers {@code name → channelId} (memory, and disk when available). */
    static void remember(String name, String channelId) {
        String previous;
        synchronized (IDS) {
            previous = IDS.put(name, channelId);
        }
        if (!channelId.equals(previous)) {
            try {
                DiskCache.put(AREA, key(name), channelId.getBytes("UTF-8"), 64);
            } catch (UnsupportedEncodingException ignored) {
                // UTF-8 is always there
            }
        }
    }

    /** Channel id for a name written by {@link #credit}, or {@code null}. */
    static String idFor(String name) {
        if (name == null || name.trim().length() == 0) {
            return null;
        }
        for (String candidate : candidates(name.trim())) {
            String id = lookup(candidate);
            if (id != null) {
                return id;
            }
        }
        return null;
    }

    private static String lookup(String name) {
        synchronized (IDS) {
            String id = IDS.get(name);
            if (id != null) {
                return id;
            }
            // GData user names were case-insensitive; some apps lower-case what they send back.
            for (Map.Entry<String, String> e : IDS.entrySet()) {
                if (e.getKey().equalsIgnoreCase(name)) {
                    return e.getValue();
                }
            }
        }
        byte[] stored = DiskCache.get(AREA, key(name));
        if (stored == null) {
            return null;
        }
        try {
            String id = new String(stored, "UTF-8");
            if (!id.matches("UC[A-Za-z0-9_-]{22}")) {
                return null;
            }
            synchronized (IDS) {
                IDS.put(name, id);
            }
            return id;
        } catch (UnsupportedEncodingException e) {
            return null;
        }
    }

    /** The name as received, with {@code +} as space, and repaired from UTF-8-read-as-Latin-1. */
    static String[] candidates(String name) {
        String plus = name.indexOf('+') >= 0 ? name.replace('+', ' ') : null;
        String repaired = latin1AsUtf8(name);
        String repairedPlus = repaired != null && repaired.indexOf('+') >= 0 ? repaired.replace('+', ' ') : null;
        java.util.List<String> out = new java.util.ArrayList<String>(4);
        for (String s : new String[] {name, plus, repaired, repairedPlus}) {
            if (s != null && !out.contains(s)) {
                out.add(s);
            }
        }
        return out.toArray(new String[0]);
    }

    /** {@code s} decoded again as UTF-8 when all its chars are bytes and that decodes cleanly; else {@code null}. */
    static String latin1AsUtf8(String s) {
        boolean high = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c > 0xFF) {
                return null;
            }
            if (c >= 0x80) {
                high = true;
            }
        }
        if (!high) {
            return null;
        }
        try {
            byte[] bytes = s.getBytes("ISO-8859-1");
            java.nio.charset.CharsetDecoder decoder = java.nio.charset.Charset.forName("UTF-8").newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT);
            return decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        } catch (Exception e) {
            return null;
        }
    }

    static boolean pathSafe(String name) {
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '/' || c == '?' || c == '#' || c == '%' || c == '\\' || c < 0x20 || c == 0x7F) {
                return false;
            }
        }
        return true;
    }

    /** Disk key: names are not file-name safe (and differ only in letters DiskCache would flatten), so hashed. */
    private static String key(String name) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-1");
            byte[] d = md.digest(name.toLowerCase(Locale.ROOT).getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(name.hashCode());
        }
    }

    /** Test hook: forgets the in-memory names (the disk copy stays). */
    static void clearMemory() {
        synchronized (IDS) {
            IDS.clear();
        }
    }
}
