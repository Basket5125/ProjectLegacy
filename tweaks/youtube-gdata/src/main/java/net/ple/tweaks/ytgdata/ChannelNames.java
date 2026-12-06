package net.ple.tweaks.ytgdata;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Display name → channel id, remembered from the feeds the tweak writes. Old apps (e.g. YouTube 2.3.4) show the text
 * of {@code media:credit} as the uploader and build channel links from it ({@code /feeds/api/users/<text>/...}); the
 * proxy put the channel id there, which the apps then displayed under every title. The tweak writes the channel's
 * display name instead and resolves it back here when the app opens the channel.
 */
final class ChannelNames {

    private static final int MAX = 2000;

    private static final Map<String, String> IDS = new LinkedHashMap<String, String>(256, 0.75f, true) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > MAX;
        }
    };

    private ChannelNames() {
    }

    /** Text for {@code media:credit}: the display name when known (remembered for {@link #idFor}), else the id. */
    static String credit(String displayName, String channelId) {
        if (channelId == null || channelId.length() == 0) {
            return displayName == null ? "" : displayName;
        }
        if (displayName == null || displayName.trim().length() == 0) {
            return channelId;
        }
        String name = displayName.trim();
        synchronized (IDS) {
            IDS.put(name, channelId);
        }
        return name;
    }

    /** Channel id for a name written by {@link #credit}, or {@code null}. */
    static String idFor(String name) {
        if (name == null) {
            return null;
        }
        synchronized (IDS) {
            return IDS.get(name.trim());
        }
    }
}
