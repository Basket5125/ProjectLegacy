/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import java.util.HashMap;
import java.util.Map;
import net.ple.sdk.Settings;

public final class Config {
    private static final Config INSTANCE = new Config();
    private final Map defaults = new HashMap();

    private Config() {
        this.defaults.put("client_version", "2.20230206.06.00");
        this.defaults.put("user_agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:102.0) Gecko/20100101 Firefox/102.0");
        this.defaults.put("hl", "en");
        this.defaults.put("gl", "PL");
        this.defaults.put("visitor_data", "CgtaUVZYcmNmQXlIUSjtuZ-fBg%3D%3D");
        this.defaults.put("preferred_itag", "18");
        this.defaults.put("playback_mode", "360p");
        this.defaults.put("invidious_instance", "");
        this.defaults.put("invidious_list_url", "http://144.31.189.129/notPipe.json");
        this.defaults.put("audio_quality", "high");
        this.defaults.put("ryd_enabled", "true");
        this.defaults.put("show_captions", "true");
        this.defaults.put("home_cache_hours", "24");
        this.defaults.put("home_preload", "true");
        this.defaults.put("home_preload_hour", "3");
    }

    static Config get(Object obj) {
        return INSTANCE;
    }

    public static Config peek() {
        return INSTANCE;
    }

    public static Config get() {
        return INSTANCE;
    }

    private static String setting(String str) {
        Settings settings = Host.settings;
        if (settings == null) {
            return null;
        }
        try {
            String string = settings.getString(str);
            if (string != null) {
                if (string.length() != 0) {
                    return string;
                }
            }
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    public synchronized String getString(String str, String str2) {
        String str3 = setting(str);
        if (str3 != null) {
            return str3;
        }
        String str4 = (String) this.defaults.get(str);
        return str4 == null ? str2 : str4;
    }

    public synchronized int getInt(String str, int i) {
        try {
        } catch (NumberFormatException e) {
            return i;
        }
        return Integer.parseInt(getString(str, Integer.toString(i)).trim());
    }

    public synchronized boolean getBool(String str, boolean z) {
        Settings settings = Host.settings;
        if (settings != null) {
            try {
                return settings.getBoolean(str);
            } catch (RuntimeException e) {
            }
        }
        String str2 = (String) this.defaults.get(str);
        return str2 == null ? z : Boolean.parseBoolean(str2);
    }

    public synchronized String getYouTubeApiKey() {
        return getString("youtube_api_key", "").trim();
    }

    public synchronized String getInnertubeApiKey() {
        return getString("innertube_api_key", "").trim();
    }
}
