package net.ple.tweaks.ytgdata;

import java.io.IOException;
import net.ple.sdk.KeyValueStore;
import net.ple.sdk.Logger;
import net.ple.sdk.RootAccess;
import net.ple.sdk.TweakContext;

/**
 * Optional root feature {@code keep-signed-out} (manifest {@code features}, ADR-0015).
 *
 * <p>YouTube 5.x signs itself in to the phone's Google account on start (pref {@code user_account} in
 * {@code shared_prefs/youtube.xml}). Google Play services no longer issues OAuth tokens for its 2014 scopes
 * ({@code GoogleAuthException}), so a signed-in YouTube 5.x never asks for its home feed and shows "An error
 * occurred". Removing the account alone does not help: the app adds it again on the next start, unless the pref
 * {@code user_signed_out} says the user signed out. The feature writes exactly that state, as if the user had
 * signed out in the app: YouTube is stopped, {@code user_account}/{@code user_identity} are dropped and
 * {@code user_signed_out=true} is added. It runs only while YouTube is signed in, so a later manual sign-in is
 * left alone until the next start of the tweak. Turning the feature off removes the flag again, if PLE set it.
 *
 * <p>Once the user has signed in to YouTube in PLE, the app's sign-in is answered by {@link GmsAuthHandler}, so the
 * feature does the opposite: it removes its flag and lets the app sign in to the phone's account.
 */
final class SignOutKeeper {

    static final String FEATURE = "keep-signed-out";
    static final String PACKAGE = "com.google.android.youtube";
    static final String PREFS = "/data/data/" + PACKAGE + "/shared_prefs/youtube.xml";
    /** Storage key: set while the sign-out flag was written by this tweak (revert never touches a user's own). */
    static final String MARKER = "youtube_signed_out_by_ple";
    private static final String FLAG = "<boolean name=\"user_signed_out\" value=\"true\" />";
    private static final long TIMEOUT_MS = 30000;

    private SignOutKeeper() {
    }

    /** Subshell script, so {@code exit} does not end the shared root shell (toolbox grep, Android 4.4+; no sed on stock builds) that rewrites the prefs file signed out. */
    static String signOutScript() {
        String tmp = PREFS + ".ple";
        return "(F=" + PREFS + "; grep -q 'name=\"user_account\"' $F || exit 3; "
                + "am force-stop " + PACKAGE + "; "
                + "grep -v -e 'name=\"user_account\"' -e 'name=\"user_identity\"' -e 'name=\"user_signed_out\"'"
                + " -e '</map>' $F > " + tmp + " && echo '    " + FLAG + "' >> " + tmp
                + " && echo '</map>' >> " + tmp + " && cat " + tmp + " > $F; R=$?; rm -f " + tmp + "; exit $R)";
    }

    /** Shell script that drops the sign-out flag again. */
    static String revertScript() {
        String tmp = PREFS + ".ple";
        return "(F=" + PREFS + "; grep -q 'name=\"user_signed_out\"' $F || exit 0; "
                + "am force-stop " + PACKAGE + "; "
                + "grep -v -e 'name=\"user_signed_out\"' $F > " + tmp + " && cat " + tmp + " > $F; R=$?; rm -f "
                + tmp + "; exit $R)";
    }

    static void apply(TweakContext ctx, boolean enable) {
        Logger log = ctx.log();
        boolean enabled;
        try {
            enabled = ctx.isFeatureEnabled(FEATURE);
        } catch (LinkageError e) {
            log.warn("this PLE version has no optional features; '" + FEATURE + "' is unavailable — update PLE");
            return;
        }
        if (!enabled) {
            if (enable) {
                log.info("'" + FEATURE + "' is off: sign out in YouTube 5.x by hand, or its home feed fails");
            }
            return;
        }
        RootAccess root = ctx.root(FEATURE);
        if (root == null) {
            log.warn("'" + FEATURE + "' is enabled but root access was not granted");
            return;
        }
        KeyValueStore store = ctx.storage();
        try {
            if (enable && YouTubeAuth.signedIn()) {
                // Signed in to YouTube in PLE: the app's own sign-in works (GmsAuthHandler), so it may sign in.
                if (store.get(MARKER) != null) {
                    RootAccess.Result r = root.run(revertScript(), TIMEOUT_MS);
                    if (r.exitCode == 0) {
                        store.remove(MARKER);
                        log.info("PLE holds a YouTube session: YouTube may sign in to the phone's account again");
                    }
                }
                return;
            }
            if (enable) {
                RootAccess.Result r = root.run(signOutScript(), TIMEOUT_MS);
                if (r.exitCode == 0) {
                    store.put(MARKER, "1");
                    log.info("YouTube signed out of the Google account: its home feed loads again");
                } else if (r.exitCode == 3 || r.exitCode == 1 && r.stderr.contains("No such file")) {
                    log.info("YouTube is not signed in; nothing to do");
                } else {
                    log.warn("signing YouTube out failed (exit " + r.exitCode + "): " + r.stderr);
                }
            } else if (store.get(MARKER) != null) {
                RootAccess.Result r = root.run(revertScript(), TIMEOUT_MS);
                if (r.exitCode == 0) {
                    store.remove(MARKER);
                    log.info("YouTube sign-out flag removed");
                } else {
                    log.warn("removing the YouTube sign-out flag failed (exit " + r.exitCode + "): " + r.stderr);
                }
            }
        } catch (IOException e) {
            log.warn("'" + FEATURE + "' " + (enable ? "apply" : "revert") + " failed", e);
        }
    }
}
