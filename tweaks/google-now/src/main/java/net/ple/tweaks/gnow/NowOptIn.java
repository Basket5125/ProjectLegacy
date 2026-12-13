package net.ple.tweaks.gnow;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.ple.sdk.KeyValueStore;
import net.ple.sdk.Logger;
import net.ple.sdk.RootAccess;
import net.ple.sdk.TweakContext;

/**
 * Optional root feature {@code now-opt-in} (manifest {@code features}).
 *
 * <p>The Google app decides whether an account may use Now in {@code NowOptInSettingsImpl.userCanRunNow}: besides the
 * server configuration (answered by this tweak), it asks Google Play services for the account's Location Reporting
 * state, and when reporting is not allowed and the account has not opted in yet, Now is refused ({@code 2}) and the
 * "Get Google Now" offer is never shown. Current Play services report Location Reporting (retired in 2024) as not
 * allowed for every account, and that check happens between two processes on the phone, so no network answer can
 * change it. The one way past it is the opt-in the app records after its own opt-in screens.
 *
 * <p>This feature records that opt-in. The app keeps it in {@code app_shared_prefs/StartupSettings.bin}, a protobuf
 * list of entries {@code {1: key, 4: int | 5: long | 6: string ...}}. For each account found there it adds
 * {@code opted_in_version_<account> = 1} (the app's {@code opt_in_page_version}) and marks
 * {@code user_can_run_the_google_<account>} as unknown ({@code 3}) so the next start fetches the configuration again.
 * The file is copied to the tweak's data directory, changed here, and written back with {@code cat >} (owner and mode
 * kept) while the app is stopped. Account names are never logged. Turning the feature off removes what it added.
 */
final class NowOptIn {

    static final String FEATURE = "now-opt-in";
    static final String PACKAGE = "com.google.android.googlequicksearchbox";
    static final String FILE = "/data/data/" + PACKAGE + "/app_shared_prefs/StartupSettings.bin";
    /** Storage key: the opted_in_version_ keys this tweak added, separated by newlines. */
    static final String MARKER = "now_opt_in_added";
    private static final String CAN_RUN = "user_can_run_the_google_";
    private static final String OPTED_IN = "opted_in_version_";
    private static final String ACCOUNT = "google_account";
    private static final int UNKNOWN = 3;
    private static final int OPT_IN_PAGE_VERSION = 1;
    private static final long TIMEOUT_MS = 30000;

    private NowOptIn() {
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
        KeyValueStore store = ctx.storage();
        if (enable && !enabled) {
            log.info("'" + FEATURE + "' is off (no root or turned off): Google Now stays locked unless the account"
                    + " opted in before");
            return;
        }
        if (!enable && store.get(MARKER) == null) return;
        RootAccess root = ctx.root(FEATURE);
        if (root == null) {
            log.warn("'" + FEATURE + "' needs root access, which was not granted");
            return;
        }
        File work = new File(ctx.dataDir(), "startup.bin");
        File edited = new File(ctx.dataDir(), "startup.new");
        try {
            RootAccess.Result r = root.run("cat " + FILE + " > " + work.getAbsolutePath() + " && chmod 666 "
                    + work.getAbsolutePath(), TIMEOUT_MS);
            if (r.exitCode != 0) {
                log.info("Google app settings not found (app never started?): " + r.stderr.trim());
                return;
            }
            byte[] original = read(work);
            byte[] changed = enable ? optIn(original, store) : optOut(original, store);
            if (changed == null) {
                log.info(enable ? "Google Now opt-in already recorded" : "nothing to undo for Google Now opt-in");
                if (!enable) store.remove(MARKER);
                return;
            }
            write(edited, changed);
            r = root.run("am force-stop " + PACKAGE + " && cat " + edited.getAbsolutePath() + " > " + FILE,
                    TIMEOUT_MS);
            if (r.exitCode != 0) {
                log.warn("writing the Google app settings failed (exit " + r.exitCode + ")");
                return;
            }
            if (!enable) store.remove(MARKER);
            log.info(enable ? "Google Now opt-in recorded; open the Google app to see the cards"
                    : "Google Now opt-in removed");
        } catch (IOException e) {
            log.warn("'" + FEATURE + "' " + (enable ? "apply" : "revert") + " failed", e);
        } finally {
            work.delete();
            edited.delete();
        }
    }

    /** The file with the opt-in added, or null when every account already has it. */
    static byte[] optIn(byte[] file, KeyValueStore store) throws IOException {
        List<Entry> entries = parse(file);
        Set<String> accounts = new LinkedHashSet<String>();
        Set<String> optedIn = new LinkedHashSet<String>();
        for (Entry e : entries) {
            if (e.key.startsWith(CAN_RUN)) accounts.add(e.key.substring(CAN_RUN.length()));
            if (e.key.startsWith(OPTED_IN)) optedIn.add(e.key.substring(OPTED_IN.length()));
            if (e.key.equals(ACCOUNT) && e.stringValue() != null && e.stringValue().length() > 0) {
                accounts.add(e.stringValue());
            }
        }
        StringBuilder added = new StringBuilder(store.get(MARKER) == null ? "" : store.get(MARKER));
        boolean changed = false;
        for (String account : accounts) {
            if (optedIn.contains(account)) continue;
            entries.add(Entry.ofInt(OPTED_IN + account, OPT_IN_PAGE_VERSION));
            added.append(OPTED_IN).append(account).append('\n');
            changed = true;
            boolean found = false;
            for (int i = 0; i < entries.size(); i++) {
                if (entries.get(i).key.equals(CAN_RUN + account)) {
                    entries.set(i, Entry.ofInt(CAN_RUN + account, UNKNOWN));
                    found = true;
                }
            }
            if (!found) entries.add(Entry.ofInt(CAN_RUN + account, UNKNOWN));
        }
        if (!changed) return null;
        store.put(MARKER, added.toString());
        return serialize(entries);
    }

    /** The file without the opt-in keys this tweak added, or null when none are there. */
    static byte[] optOut(byte[] file, KeyValueStore store) throws IOException {
        Set<String> ours = new LinkedHashSet<String>();
        for (String k : store.get(MARKER).split("\n")) if (k.length() > 0) ours.add(k);
        List<Entry> entries = parse(file);
        List<Entry> kept = new ArrayList<Entry>();
        boolean changed = false;
        for (Entry e : entries) {
            if (ours.contains(e.key)) {
                changed = true;
            } else if (e.key.startsWith(CAN_RUN) && ours.contains(OPTED_IN + e.key.substring(CAN_RUN.length()))) {
                kept.add(Entry.ofInt(e.key, UNKNOWN));
            } else {
                kept.add(e);
            }
        }
        return changed ? serialize(kept) : null;
    }

    /** One settings entry: its key and the raw value fields that follow it. */
    static final class Entry {
        final String key;
        final byte[] value;

        Entry(String key, byte[] value) {
            this.key = key;
            this.value = value;
        }

        static Entry ofInt(String key, int v) {
            return new Entry(key, new Pb().varint(4, v).toByteArray());
        }

        String stringValue() throws IOException {
            Pb.Field f = Pb.first(Pb.parse(value), 6);
            return f == null || f.wireType != 2 ? null : f.string();
        }
    }

    static List<Entry> parse(byte[] file) throws IOException {
        List<Entry> out = new ArrayList<Entry>();
        for (Pb.Field top : Pb.parse(file)) {
            if (top.number != 1 || top.wireType != 2) throw new IOException("unexpected settings layout");
            List<Pb.Field> fields = Pb.parse(top.data);
            Pb.Field key = Pb.first(fields, 1);
            if (key == null || key.wireType != 2) throw new IOException("settings entry without a key");
            Pb rest = new Pb();
            for (Pb.Field f : fields) {
                if (f.number == 1) continue;
                rest.raw(f);
            }
            out.add(new Entry(key.string(), rest.toByteArray()));
        }
        return out;
    }

    static byte[] serialize(List<Entry> entries) {
        Pb file = new Pb();
        for (Entry e : entries) {
            byte[] key = utf8(e.key);
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            byte[] k = new Pb().bytes(1, key).toByteArray();
            body.write(k, 0, k.length);
            body.write(e.value, 0, e.value.length);
            file.bytes(1, body.toByteArray());
        }
        return file.toByteArray();
    }

    private static byte[] utf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] read(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static void write(File f, byte[] data) throws IOException {
        OutputStream out = new FileOutputStream(f);
        try {
            out.write(data);
        } finally {
            out.close();
        }
    }
}
