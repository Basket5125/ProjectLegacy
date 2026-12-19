package net.ple.tweaks.ytgdata;

import java.util.HashMap;
import java.util.Map;
import net.ple.sdk.Settings;

/**
 * The proxy's config.json, backed by the tweak's settings (manifest {@code settings}) with the proxy's defaults for
 * everything the manager does not expose.
 */
final class Config {

    private static final Config INSTANCE = new Config();

    private final Map<String, String> defaults = new HashMap<String, String>();

    private Config() {
        defaults.put("client_version", "2.20230206.06.00");
        defaults.put("user_agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:102.0) Gecko/20100101 Firefox/102.0");
        defaults.put("hl", "en");
        defaults.put("gl", "PL");
        defaults.put("visitor_data", "CgtaUVZYcmNmQXlIUSjtuZ-fBg%3D%3D");
        defaults.put("preferred_itag", "18");
        defaults.put("playback_mode", "360p");
        defaults.put("invidious_instance", "");
        defaults.put("invidious_list_url", "http://144.31.189.129/notPipe.json");
        defaults.put("audio_quality", "high");
        defaults.put("ryd_enabled", "true");
        defaults.put("show_captions", "true");
        defaults.put("home_cache_hours", "24");
        defaults.put("home_preload", "true");
        defaults.put("home_preload_hour", "3");
    }

    static Config get(Object ignored) {
        return INSTANCE;
    }

    static Config get() {
        return INSTANCE;
    }

    private static String setting(String key) {
        Settings s = Host.settings;
        if (s == null) {
            return null;
        }
        try {
            String v = s.getString(key);
            return v == null || v.length() == 0 ? null : v;
        } catch (RuntimeException notDeclared) {
            return null; // not exposed in the manifest (or not a string): proxy default applies
        }
    }

    synchronized String getString(String key, String def) {
        String v = setting(key);
        if (v != null) {
            return v;
        }
        String d = defaults.get(key);
        return d != null ? d : def;
    }

    synchronized int getInt(String key, int def) {
        try {
            return Integer.parseInt(getString(key, Integer.toString(def)).trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    synchronized boolean getBool(String key, boolean def) {
        Settings s = Host.settings;
        if (s != null) {
            try {
                return s.getBoolean(key);
            } catch (RuntimeException notDeclared) {
                // fall through to the proxy default
            }
        }
        String d = defaults.get(key);
        return d != null ? Boolean.parseBoolean(d) : def;
    }

    synchronized String getYouTubeApiKey() {
        return getString("youtube_api_key", "").trim();
    }

    synchronized String getInnertubeApiKey() {
        return getString("innertube_api_key", "").trim();
    }
}
