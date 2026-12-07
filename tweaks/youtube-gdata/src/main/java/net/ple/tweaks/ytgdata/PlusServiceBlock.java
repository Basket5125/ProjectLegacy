package net.ple.tweaks.ytgdata;

import java.io.IOException;
import net.ple.sdk.KeyValueStore;
import net.ple.sdk.Logger;
import net.ple.sdk.RootAccess;
import net.ple.sdk.TweakContext;

/**
 * Optional root feature {@code disable-gms-plus} (manifest {@code features}, ADR-0015).
 *
 * <p>YouTube 4.x bundles a 2013 Google Play services client library. When a Google account is signed in, the watch
 * screen connects a Google+ "+1" client: it binds the implicit action {@code com.google.android.gms.plus.service.START},
 * Google Play services' {@code PlusService} answers the broker call with an error status and a {@code null}
 * resolution bundle (the Google+ API is gone), and the old library calls {@code bundle.getParcelable("pendingIntent")}
 * on it ({@code com.google.android.gms.common.a.g.a}): {@code NullPointerException} on the main thread, so every video
 * crashes the app. This happens on the phone, between two processes, so no network answer can avoid it.
 *
 * <p>The feature disables that single component with {@code pm disable}. The bind then resolves to nothing,
 * {@code bindService} returns {@code false} and the old client simply stays disconnected (no +1 button). Only callers of
 * the Google+ service are affected; the Google+ API has been shut down since 2019, so for them it failed anyway.
 * {@code pm disable} restarts Google Play services, so the current state is checked first and the command runs only
 * when needed. Disabling the feature or the tweak re-enables the component, but only if PLE disabled it.
 */
final class PlusServiceBlock {

    static final String FEATURE = "disable-gms-plus";
    static final String COMPONENT = "com.google.android.gms/com.google.android.gms.plus.service.PlusService";
    private static final String CLASS = "com.google.android.gms.plus.service.PlusService";
    /** Storage key: set while the component is disabled by this tweak (so revert never enables a foreign change). */
    static final String MARKER = "gms_plus_service_disabled_by_ple";
    /** Lists only the component-state headers and the PlusService line ({@code grep} exists on 4.4+). */
    static final String QUERY = "dumpsys package com.google.android.gms | grep -x -e ' *disabledComponents:'"
            + " -e ' *enabledComponents:' -e ' *" + CLASS.replace(".", "\\.") + "'";
    private static final long TIMEOUT_MS = 30000;

    enum State { DISABLED, ENABLED, UNKNOWN }

    private PlusServiceBlock() {
    }

    /** State of PlusService from {@link #QUERY} output: the list header above its first mention. */
    static State parse(String out) {
        if (out == null) {
            return State.UNKNOWN;
        }
        String section = null;
        for (String raw : out.split("\n")) {
            String line = raw.trim();
            if (line.equals("disabledComponents:") || line.equals("enabledComponents:")) {
                section = line;
            } else if (line.equals(CLASS)) {
                return "disabledComponents:".equals(section) ? State.DISABLED : State.ENABLED;
            }
        }
        // Not listed: default state (enabled in the manifest) as far as we can tell.
        return State.ENABLED;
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
                log.info("'" + FEATURE + "' is off (no root or turned off): YouTube 4.x may crash when opening a video"
                        + " while signed in");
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
            if (enable) {
                disable(root, store, log);
            } else if (store.get(MARKER) != null) {
                RootAccess.Result r = root.run("pm enable " + COMPONENT, TIMEOUT_MS);
                if (r.exitCode == 0 && r.stdout.contains("new state")) {
                    store.remove(MARKER);
                    log.info("Google Play services PlusService enabled again");
                } else {
                    log.warn("re-enabling PlusService failed (exit " + r.exitCode + "): " + r.stdout + " " + r.stderr);
                }
            }
        } catch (IOException e) {
            log.warn("'" + FEATURE + "' " + (enable ? "apply" : "revert") + " failed", e);
        }
    }

    private static void disable(RootAccess root, KeyValueStore store, Logger log) throws IOException {
        RootAccess.Result q = root.run(QUERY, TIMEOUT_MS);
        // grep exits 1 when nothing matched (default component states): still a valid answer. Other codes (no grep
        // before Android 4.4): state unknown, pm disable runs anyway.
        State state = q.exitCode <= 1 ? parse(q.stdout) : State.UNKNOWN;
        if (state == State.DISABLED) {
            log.info("Google Play services PlusService already disabled: YouTube 4.x videos open without crashing");
            return;
        }
        RootAccess.Result r = root.run("pm disable " + COMPONENT, TIMEOUT_MS);
        if (r.exitCode == 0 && r.stdout.contains("new state")) {
            store.put(MARKER, "1");
            log.info("Google Play services PlusService disabled: YouTube 4.x no longer crashes when opening a video");
        } else {
            log.warn("disabling PlusService failed (exit " + r.exitCode + "): " + r.stdout + " " + r.stderr);
        }
    }
}
