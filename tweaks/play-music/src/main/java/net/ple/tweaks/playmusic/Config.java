package net.ple.tweaks.playmusic;

import net.ple.sdk.Settings;

/**
 * The proxy's settings object, backed by the tweak's manifest settings. Keys the manifest does not declare return
 * the default the proxy code passes.
 */
final class Config {

    private final Settings settings;

    Config(Settings settings) {
        this.settings = settings;
    }

    String getString(String key, String def) {
        if (settings == null) {
            return def;
        }
        try {
            String v = settings.getString(key);
            return v == null || v.length() == 0 ? def : v;
        } catch (IllegalArgumentException undeclared) {
            return def;
        }
    }

    boolean getBool(String key, boolean def) {
        if (settings == null) {
            return def;
        }
        try {
            return settings.isSet(key) ? settings.getBoolean(key) : def;
        } catch (IllegalArgumentException undeclared) {
            return def;
        }
    }

    int getInt(String key, int def) {
        if (settings == null) {
            return def;
        }
        try {
            return settings.isSet(key) ? (int) settings.getLong(key) : def;
        } catch (IllegalArgumentException undeclared) {
            return def;
        }
    }
}
