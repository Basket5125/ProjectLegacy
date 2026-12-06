package net.ple.tweaks.ytgdata;

import java.io.IOException;
import net.ple.sdk.Logger;
import net.ple.sdk.RootAccess;
import net.ple.sdk.TweakContext;

/**
 * Optional root feature {@code bypass-update-check} (manifest {@code features}, ADR-0015).
 *
 * <p>YouTube 4.4 and newer compare their version with minimums that Google Play services store on the phone
 * ({@code gservices.db}: {@code youtube:min_app_version}, {@code youtube:main:min_app_version}, …). Old versions then
 * show "A new version is available" and stop; no network answer can change that, because the app reads the values
 * locally. The feature writes Gservices <em>overrides</em> setting these keys to 0, through GSF's own
 * {@code GSERVICES_OVERRIDE} broadcast (accepted from root; the phone has no sqlite3). Disabling removes the
 * overrides again ({@code --esn}), which restores Google's values. Verified on a Galaxy S4 (4.4.2): YouTube 4.4.11
 * opens normally after a restart of the app.
 */
final class UpdateCheckBypass {

    static final String FEATURE = "bypass-update-check";

    private static final String ACTION = "com.google.gservices.intent.action.GSERVICES_OVERRIDE";
    /** Minimum and target versions for the phone app (target = 0 also silences the "update available" prompt). */
    static final String[] KEYS = {
        "youtube:min_app_version",
        "youtube:min_app_version_5_7",
        "youtube:main:min_app_version",
        "youtube:main:*:*:min_app_version",
        "youtube:target_app_version_5_7",
        "youtube:main:target_app_version",
        "youtube:main:*:*:target_app_version",
    };
    private static final long TIMEOUT_MS = 20000;

    private UpdateCheckBypass() {
    }

    /** {@code am broadcast} command setting every key to 0 (enable) or removing the override (disable). */
    static String command(boolean enable) {
        StringBuilder sb = new StringBuilder("am broadcast -a ").append(ACTION);
        for (String key : KEYS) {
            sb.append(enable ? " -e '" : " --esn '").append(key).append(enable ? "' 0" : "'");
        }
        return sb.toString();
    }

    static void apply(TweakContext ctx, boolean enable) {
        Logger log = ctx.log();
        boolean enabled;
        try {
            enabled = ctx.isFeatureEnabled(FEATURE);
        } catch (LinkageError e) {
            // Engine built before optional features existed (ADR-0015): the rest of the tweak still works.
            log.warn("this PLE version has no optional features; '" + FEATURE + "' is unavailable — update PLE");
            return;
        }
        if (!enabled) {
            if (enable) {
                log.info("'" + FEATURE + "' is off (no root or turned off): YouTube 4.4+ may show 'A new version is"
                        + " available'");
            }
            return;
        }
        RootAccess root = ctx.root(FEATURE);
        if (root == null) {
            log.warn("'" + FEATURE + "' is enabled but root access was not granted");
            return;
        }
        try {
            RootAccess.Result r = root.run(command(enable), TIMEOUT_MS);
            if (r.exitCode != 0) {
                log.warn("Gservices override " + (enable ? "set" : "removal") + " failed (exit " + r.exitCode + "): "
                        + r.stderr);
            } else {
                log.info(enable ? "Gservices overrides set: YouTube minimum version checks disabled (restart YouTube)"
                        : "Gservices overrides removed: Google's YouTube version checks restored");
            }
        } catch (IOException e) {
            log.warn("Gservices override " + (enable ? "set" : "removal") + " failed", e);
        }
    }
}
