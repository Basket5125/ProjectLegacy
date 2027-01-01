package net.ple.tweaks.whatsapp;

import java.io.File;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import net.ple.sdk.AbstractTweak;
import net.ple.sdk.KeyValueStore;
import net.ple.sdk.RootAccess;
import net.ple.sdk.TweakContext;

/**
 * Entry point for the WhatsApp 2.11 revival tweak (net.ple.whatsapp), design in ADR-0018.
 *
 * <p>On enable: (1) root feature {@code clock-shift} moves only com.whatsapp's clock into its 2014 window;
 * (2) root feature {@code registration} seeds the old app's registered state with a password the tweak chose;
 * (3) WhatsappLegacy's {@code engine-armv7} runs as a linked device and, until linked, its pairing code is shown in
 * a notification; (4) {@link FunXmppServer} answers the old app on {@code e1..e16.whatsapp.net} and bridges text
 * both ways. Logs never contain message text, full numbers, keys or codes.
 */
public final class WhatsappTweak extends AbstractTweak implements EngineHelper.Listener, FunXmppServer.Backend {

    static final String FEATURE_CLOCK = "clock-shift";
    static final String FEATURE_REGISTRATION = "registration";
    static final String PAIR_HELP_URL = "https://faq.whatsapp.com/";
    /** PLE's local TLS/raw listener port (Engine.TLS_PORT). */
    static final int BRIDGE_PORT = 18443;
    private static final int MAX_QUEUED = 500;
    private static final long PAIR_REFRESH_MS = 10 * 60 * 1000L;
    private static final long WAKE_INTERVAL_MS = 30 * 1000L;
    /** A chat host the tweak already handles; its TLS side serves media to and from the old app. */
    static final String MEDIA_HOST = "e1.whatsapp.net";
    private static final long MAX_MEDIA_FILES = 300;
    /** WhatsApp 2.11's image folder: as root sees it, and as the app (external storage) does. */
    private static final String IMAGES = "/WhatsApp/Media/WhatsApp Images";

    /** {root shell path, path the app sees, "chown" if the files need media_rw as owner}; see {@link #storage}. */
    private volatile String[] storage;

    /**
     * Where WhatsApp keeps its media. Android 4.2+ with emulated storage: {@code /data/media/0} for root,
     * {@code /storage/emulated/0} for the app, owned by media_rw. Android 4.1 and older: the FAT card
     * ({@code $EXTERNAL_STORAGE}, /storage/sdcard0, /mnt/sdcard), the same path for both and no owners (issue #6).
     */
    private String[] storage(RootAccess root) throws IOException {
        String[] known = storage;
        if (known != null) {
            return known;
        }
        RootAccess.Result r = root.run("for d in /data/media/0 \"$EXTERNAL_STORAGE\" /storage/sdcard0 /mnt/sdcard /sdcard; "
                + "do [ -n \"$d\" ] && [ -d \"$d/WhatsApp\" ] && { echo \"$d\"; break; }; done", 20000L);
        String dir = r.stdout == null ? "" : r.stdout.trim();
        if (dir.isEmpty() || dir.indexOf('\'') >= 0 || dir.indexOf('\n') >= 0) {
            throw new IOException("no WhatsApp folder on the phone's storage");
        }
        known = "/data/media/0".equals(dir)
                ? new String[] {dir, "/storage/emulated/0", "chown"}
                : new String[] {dir, dir, ""};
        storage = known;
        return known;
    }
    /** Photos per history import that get a real image (newest first); older ones stay "[Photo]". */
    private static final int HISTORY_PHOTOS = 60;
    private static final long SYNC_CHECK_MS = 60 * 1000L;
    private static final long SYNC_MIN_INTERVAL_MS = 10 * 60 * 1000L;
    /**
     * A history import stops the old app, so it waits until the app has been in the background this long. The
     * camera and gallery the app opens for a photo are other apps on screen, and 2.11 reports "unavailable" while
     * they are; the grace keeps the import from closing WhatsApp under the user then.
     */
    private static final long IN_USE_GRACE_MS = 3 * 60 * 1000L;
    private static final String START_SERVICE =
            "am startservice -n " + OldAppSetup.PACKAGE + "/.messaging.MessageService";

    private final SecureRandom random = new SecureRandom();
    private final LinkedList<String> pending = new LinkedList<String>();
    /** Messages written to the old app recently: {time ms, json}. Re-sent if the stream dies right after. */
    private final LinkedList<Object[]> justDelivered = new LinkedList<Object[]>();
    private static final long REDELIVER_WINDOW_MS = 10000L;
    private volatile EngineHelper engine;
    private volatile FunXmppServer.Session session;
    private volatile long offset;
    /** {@code versionCode} of the installed WhatsApp, 0 until known. */
    private volatile int version;
    private volatile boolean enabled;
    private Thread pairing;
    /** LID numbers seen in groups; the old app knows them as "number@s.whatsapp.net". */
    private final java.util.Set<String> lids = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());
    /** LID old-style jid to the name the group shows for that person. */
    private final java.util.Map<String, String> lidNames =
            java.util.Collections.synchronizedMap(new java.util.HashMap<String, String>());
    private final java.util.Map<String, List<String>> members = new java.util.HashMap<String, List<String>>();
    /** Stickers that could not be fetched since the tweak started. */
    private final java.util.Set<String> lostStickers =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());
    /** Group (new-style jid) to its members as the engine names them, for mentions; and when that was read. */
    private final java.util.Map<String, List<Mentions.Person>> people = new java.util.HashMap<String, List<Mentions.Person>>();
    private final java.util.Map<String, Long> peopleRead = new java.util.HashMap<String, Long>();
    /** Group (new-style jid) to its owner's old-style jid; 2.11 needs an owner on every group. */
    private final java.util.Map<String, String> owners =
            java.util.Collections.synchronizedMap(new java.util.HashMap<String, String>());
    private volatile long lastWake;
    /** Something the old app cannot receive live (sent from the main phone) is waiting for a history import. */
    private volatile boolean historyDirty;
    /** The setting that works as a button, and the note that it was done. */
    private static final String SETTING_SYNC = "sync_now";
    private static final String KEY_SYNCED = "syncNowDone";
    /** Messages per chat of a usual import, and of the one after "Synchronize now". */
    private static final int IMPORT_LIMIT = 60;
    private static final int SYNC_NOW_LIMIT = 200;
    private volatile int importLimit = IMPORT_LIMIT;
    private volatile long lastImport;
    /** The old app said it is in the foreground ("available") and has not said otherwise since. */
    private volatile boolean appActive;
    /** When the old app last left the foreground (ms), or 0. */
    private volatile long appLeftAt;
    private Thread syncer;
    /** Passes ticks and who is online on to the old app while it is connected; guarded by this. */
    private Thread updates;
    /** How many of the last receipts to repeat: the old app may have missed them. */
    private final java.util.concurrent.atomic.AtomicInteger replay = new java.util.concurrent.atomic.AtomicInteger();
    /** Media the old app is about to send: token to {hash (base64 SHA-256), type, size}. */
    private final java.util.Map<String, String[]> uploads =
            java.util.Collections.synchronizedMap(new java.util.HashMap<String, String[]>());

    /** Where the call code inside WhatsApp 2.12 connects; null for older versions. */
    private volatile CallBridge calls;
    /** An incoming call the old app has not been told about yet: {engine id, old-style JID, time in s}. */
    private volatile String[] ringing;

    @Override
    public void onEnable() throws Exception {
        final TweakContext ctx = context();
        enabled = true;
        String cc = digits(ctx.settings().getString("cc"));
        String phone = digits(ctx.settings().getString("phone"));
        offset = parseLong(ctx.storage().get("clockOffset"));
        FunXmppServer server = new FunXmppServer(this);
        for (int i = 1; i <= 16; i++) {
            ctx.handleRawStream("e" + i + ".whatsapp.net", server);
        }
        ctx.router().get(MEDIA_HOST, "/ple/m/{name}", new net.ple.sdk.Handler() {
            @Override
            public net.ple.sdk.Response handle(net.ple.sdk.Request r) throws Exception {
                return serveMedia(r.pathParam("name"));
            }
        });
        if (cc.length() == 0 || phone.length() < 4) {
            ctx.log().warn("whatsapp: set the country code and phone number in the tweak settings, then re-enable.");
            return;
        }
        String number = phone.startsWith("0") ? phone.substring(1) : phone; // drop a national trunk 0
        ctx.log().info("whatsapp: account " + mask(cc + number));
        prepareOldApp(ctx, cc, number);
        File home = ctx.dataDir();
        String token = ctx.storage().get("engineToken");
        if (token == null) {
            token = EngineHelper.newToken();
            ctx.storage().put("engineToken", token);
        }
        engine = new EngineHelper(new EngineHelper.PathLookup() {
            @Override
            public String installedPackagePath(String packageName) {
                return ctx.installedPackagePath(packageName);
            }
        }, home, token, ctx.log(), this);
        if (engine.engineSource() == null) {
            ctx.log().warn("whatsapp: this build has no engine packed in and WhatsappLegacy is not installed.");
        }
        engine.start();
        startPairingWatch(cc + number);
        if (!ctx.settings().getBoolean(SETTING_SYNC)) {
            ctx.storage().remove(KEY_SYNCED);
        } else if (ctx.storage().get(KEY_SYNCED) == null) {
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    synchronizeNow();
                }
            }, "ple-whatsapp-sync-now");
            t.setDaemon(true);
            t.start();
        }
    }

    /**
     * The switch "Synchronize now": asks the main phone for the last messages of the newest chats, then has them
     * imported. Turning the switch on saves the settings, which starts the tweak again; that is when this runs. It
     * runs once per switch: {@link #KEY_SYNCED} remembers it until the switch is off.
     */
    private void synchronizeNow() {
        TweakContext ctx = context();
        boolean asked = false;
        try {
            while (enabled) {
                Thread.sleep(3000);
                EngineHelper e = engine;
                if (e == null || !e.isReady()) {
                    continue;
                }
                if (!asked) {
                    if (!Json.bool(Json.parse(e.call("/status", null)), "connected")) {
                        continue;
                    }
                    e.call("/sync", "{}");
                    asked = true;
                    ctx.log().info("whatsapp: synchronizing; keep the main phone online");
                    continue;
                }
                Object state = Json.parse(e.call("/sync", null));
                if (Json.bool(state, "running")) {
                    continue;
                }
                ctx.storage().put(KEY_SYNCED, "1");
                String problem = Json.string(state, "problem");
                ctx.log().info("whatsapp: synchronized " + Json.number(state, "done") + " of "
                        + Json.number(state, "chats") + " chats, " + Json.number(state, "added") + " new messages"
                        + (problem == null || problem.length() == 0 ? "" : "; stopped: " + problem));
                importLimit = SYNC_NOW_LIMIT;
                lastImport = 0;
                markHistoryDirty();
                return;
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (Exception ex) {
            ctx.log().warn("whatsapp: synchronizing failed: " + ex.getMessage());
        }
    }

    @Override
    public void onDisable() throws Exception {
        enabled = false;
        TweakContext ctx = context();
        if (pairing != null) {
            pairing.interrupt();
            pairing = null;
        }
        if (engine != null) {
            engine.stop();
            engine = null;
        }
        if (calls != null) {
            calls.close();
            calls = null;
        }
        ringing = null;
        if (ctx.isFeatureEnabled(FEATURE_REGISTRATION)) {
            try {
                OldAppSetup.removeChatRedirect(ctx.root(FEATURE_REGISTRATION));
            } catch (IOException e) {
                ctx.log().warn("whatsapp: could not remove the chat redirect: " + e.getMessage());
            }
        }
        if (ctx.isFeatureEnabled(FEATURE_CLOCK)) {
            try {
                OldAppSetup.removeClockShift(ctx.root(FEATURE_CLOCK));
            } catch (IOException e) {
                ctx.log().warn("whatsapp: could not clear " + OldAppSetup.WRAP_PROPERTY + ": " + e.getMessage());
            }
        }
        ctx.log().info("whatsapp: disabled.");
    }

    /**
     * PLE's local address for the chat host. Right after the tweak is turned on the hosts file may not be written
     * yet, and the system then answers WhatsApp's real address (issue #6), so it is asked again for a few seconds
     * (Android keeps a DNS answer for 2 s only).
     */
    private static String bridgeAddress() throws IOException {
        String last = "";
        for (int attempt = 0; attempt < 10; attempt++) {
            last = java.net.InetAddress.getByName("e1.whatsapp.net").getHostAddress();
            if (last.startsWith("127.80.")) {
                return last;
            }
            try {
                Thread.sleep(1500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return last;
    }

    private void prepareOldApp(TweakContext ctx, String cc, String number) {
        KeyValueStore store = ctx.storage();
        if (ctx.isFeatureEnabled(FEATURE_REGISTRATION)) {
            try {
                RootAccess root = ctx.root(FEATURE_REGISTRATION);
                String jid = cc + number;
                if (!jid.equals(store.get("seededJid")) || !OldAppSetup.isRegistered(root)) {
                    byte[] pw = new byte[20];
                    byte[] salt = new byte[4];
                    byte[] iv = new byte[16];
                    random.nextBytes(pw);
                    random.nextBytes(salt);
                    random.nextBytes(iv);
                    OldAppSetup.seedRegistration(root, ctx.dataDir(), cc, number, pw, salt, iv);
                    store.put("password", B64.encode(pw));
                    store.put("seededJid", jid);
                    store.remove("resumeNonce");
                    ctx.log().info("whatsapp: old app registration seeded");
                } else {
                    OldAppSetup.dropDnsCache(root);
                }
            } catch (IOException e) {
                ctx.log().warn("whatsapp: registration seed failed: " + e.getMessage());
            }
            try {
                OldAppSetup.installChatRedirect(ctx.root(FEATURE_REGISTRATION), bridgeAddress(), BRIDGE_PORT);
            } catch (IOException e) {
                ctx.log().warn("whatsapp: chat redirect failed: " + e.getMessage());
            }
        } else {
            ctx.log().warn("whatsapp: feature '" + FEATURE_REGISTRATION + "' is off; the old app stays unregistered.");
        }
        if (ctx.isFeatureEnabled(FEATURE_CLOCK)) {
            try {
                RootAccess root = ctx.root(FEATURE_CLOCK);
                version = OldAppSetup.installedVersion(root);
                long nowSec = System.currentTimeMillis() / 1000;
                long chosen = OldAppSetup.withZoneCorrection(nowSec, OldAppSetup.chooseOffset(nowSec,
                        OldAppSetup.wholeWeeks(offset), OldAppSetup.expiry(version)));
                if (offset - chosen > OldAppSetup.DAY) {
                    // The app was updated to one that lives later: stored messages follow, before it runs again.
                    boolean moved = HistoryImport.moveTimes(root, ctx.dataDir(), (offset - chosen) * 1000L);
                    ctx.log().info("whatsapp: " + (moved ? "stored messages moved " : "no messages to move ")
                            + (offset - chosen) / OldAppSetup.DAY + " days forward");
                }
                // Remembered before the app can start on the new clock, so the move above is never done twice.
                offset = chosen;
                store.put("clockOffset", Long.toString(chosen));
                OldAppSetup.installClockShift(root, ctx.dataDir(), chosen, openCallBridge(ctx));
                ctx.log().info("whatsapp: clock shift active (" + chosen / OldAppSetup.DAY + " days)");
            } catch (IOException e) {
                ctx.log().warn("whatsapp: clock shift failed: " + e.getMessage());
            }
        } else {
            ctx.log().warn("whatsapp: feature '" + FEATURE_CLOCK + "' is off; WhatsApp will report it expired.");
        }
    }

    // ---- pairing -------------------------------------------------------------------------------------------

    private void startPairingWatch(final String phone) {
        pairing = new Thread(new Runnable() {
            @Override
            public void run() {
                pairingLoop(phone);
            }
        }, "ple-whatsapp-pairing");
        pairing.setDaemon(true);
        pairing.start();
    }

    private void pairingLoop(String phone) {
        long lastCode = 0;
        String code = null;
        boolean announced = false;
        boolean linked = false;
        while (enabled && !Thread.currentThread().isInterrupted()) {
            EngineHelper e = engine;
            try {
                if (e != null && e.isReady()) {
                    Object status = Json.parse(e.call("/status", null));
                    boolean paired = Json.bool(status, "paired");
                    if (paired && !linked) {
                        context().log().info("whatsapp: linked to the main phone");
                        linked = true;
                        // Once per enable: refreshes the old app's history (idempotent, see HistoryImport).
                        // Later, by the sync thread, if WhatsApp 2.11 is in use right now.
                        if (oldAppInUse()) {
                            markHistoryDirty();
                        } else {
                            importHistory(e, true);
                        }
                    } else if (!paired) {
                        linked = false;
                        long now = System.currentTimeMillis();
                        if (code == null || now - lastCode > PAIR_REFRESH_MS) {
                            Object r = Json.parse(e.call("/pair", "{\"phone\":" + Json.quote(phone) + "}"));
                            code = Json.string(r, "code");
                            lastCode = now;
                            announced = false;
                            context().log().info("whatsapp: pairing code issued (shown in the notification)");
                        }
                        if (code != null && !announced) {
                            announced = context().notifyUser(code + " is your verification code for WhatsApp",
                                    "On your main phone: WhatsApp > Settings > Linked devices > Link a device > "
                                            + "Link with phone number instead, then enter " + code + ".",
                                    PAIR_HELP_URL);
                        }
                    }
                }
            } catch (IOException ex) {
                context().log().warn("whatsapp: pairing check: " + ex.getMessage());
            }
            try {
                Thread.sleep(linked ? 60000L : 15000L);
            } catch (InterruptedException ex) {
                return;
            }
        }
    }

    // ---- mentions ---------------------------------------------------------------------------------------------

    private Mentions.Person person(String engineJid, String name, String oldStyleJid) {
        int at = engineJid.indexOf('@');
        int device = engineJid.indexOf(':');
        String jid = engineJid.substring(0, device > 0 && device < at ? device : at) + engineJid.substring(at);
        String user = oldStyleJid.substring(0, oldStyleJid.indexOf('@'));
        String known = contactName(jid.substring(0, jid.indexOf('@')));
        return new Mentions.Person(jid, known != null ? known : name, lids.contains(user) ? null : user);
    }

    private String contactName(String user) {
        phoneOfLid(user); // Reads the names too when they are old.
        synchronized (lidPhones) {
            return contactNames.get(user);
        }
    }

    /** Every name the linked device knows, by number. */
    private java.util.Map<String, String> allNames() {
        phoneOfLid("");
        synchronized (lidPhones) {
            return new java.util.HashMap<String, String>(contactNames);
        }
    }

    private List<Mentions.Person> people(String groupJid) {
        participants(GroupIds.toOld(groupJid));
        synchronized (members) {
            List<Mentions.Person> known = people.get(groupJid);
            return known == null ? new ArrayList<Mentions.Person>() : known;
        }
    }

    /** A text with names in place of the numbers it mentions. */
    private String withNames(String chat, String text) {
        if (text == null || text.indexOf('@') < 0) {
            return text;
        }
        if (!group(chat)) { // A forwarded message may still mention somebody.
            return Mentions.show(text, allNames());
        }
        java.util.Map<String, String> names = names(people(chat));
        if (Mentions.unknown(text, names)) {
            synchronized (members) { // Somebody may have joined since the members were read.
                Long read = peopleRead.get(chat);
                if (read != null && System.currentTimeMillis() - read > 10 * 60000L) {
                    members.remove(chat);
                }
            }
            names = names(people(chat));
        }
        return Mentions.show(text, names);
    }

    private java.util.Map<String, String> names(List<Mentions.Person> people) {
        java.util.Map<String, String> names = allNames();
        for (Mentions.Person p : people) {
            String shown = p.name != null ? p.name : p.phone != null ? "+" + p.phone : null;
            if (shown != null) {
                names.put(p.user(), shown);
                if (p.phone != null) {
                    names.put(p.phone, shown);
                }
            }
        }
        return names;
    }

    // ---- voice calls ----------------------------------------------------------------------------------------

    /** Opens the bridge for the app version that has calls; returns its address, or null. */
    private String openCallBridge(TweakContext ctx) throws IOException {
        if (version != OldAppSetup.VERSION_2015) {
            return null;
        }
        if (calls != null) {
            calls.close();
        }
        calls = new CallBridge(new CallBridge.Engine() {
            @Override
            public String call(String path, String json, int timeoutMs) throws IOException {
                return running().call(path, json, timeoutMs);
            }

            @Override
            public java.net.Socket media(String callId) throws IOException {
                return running().openCallMedia(callId);
            }

            @Override
            public String engineJid(String oldJid) {
                return toEngineJid(oldJid);
            }

            private EngineHelper running() throws IOException {
                EngineHelper e = engine;
                if (e == null) {
                    throw new IOException("the linked device is not running");
                }
                return e;
            }
        }, EngineHelper.newToken(), ctx.log());
        return calls.address();
    }

    @Override
    public void onCall(String json) {
        try {
            Object c = Json.parse(json);
            String id = Json.string(c, "id");
            String jid = oldJid(Json.string(c, "chat"));
            boolean answerable = Json.bool(c, "answerable");
            boolean video = Json.bool(c, "video");
            context().log().info("whatsapp: incoming call" + (video ? " (video)" : "") + (answerable ? "" : ", over"));
            if (calls == null || !answerable) {
                markHistoryDirty(); // The old app never rings for it: the import adds it to the call log.
            }
            if (calls == null || id == null || jid == null || !answerable) {
                return; // What is over was answered or missed on the main phone.
            }
            long ts = Json.number(c, "ts");
            ringing = new String[] {id, jid, Long.toString(ts > 0 ? ts : System.currentTimeMillis() / 1000)};
            announceCall();
            if (ringing != null) {
                wakeOldApp(true);
            }
        } catch (IOException e) {
            context().log().warn("whatsapp: unreadable call event");
        }
    }

    @Override
    public void onCallUpdate(String json) {
        try {
            Object c = Json.parse(json);
            String state = Json.string(c, "state");
            context().log().debug("whatsapp: call is " + state);
            String[] r = ringing;
            if (r != null && r[0].equals(Json.string(c, "id")) && (Json.number(c, "ended") > 0
                    || !("ringing".equals(state) || "connecting".equals(state)))) {
                ringing = null; // Over before the old app could connect: nothing to ring for.
                markHistoryDirty();
            } else if ("answered_elsewhere".equals(state)) {
                markHistoryDirty(); // The old app rang and logged a missed call.
            }
        } catch (IOException e) {
            context().log().debug("whatsapp: unreadable call update");
        }
    }

    /** Lets the old app ring, once per call, if it is connected. */
    private synchronized void announceCall() {
        String[] r = ringing;
        FunXmppServer.Session s = session;
        if (r == null || s == null) {
            return;
        }
        try {
            s.deliverCall(r[0], r[1], Long.parseLong(r[2]), 0);
            ringing = null;
            context().log().info("whatsapp: call announced to the old app");
        } catch (IOException e) {
            context().log().warn("whatsapp: call not announced: " + e.getMessage());
        }
    }

    // ---- EngineHelper.Listener ------------------------------------------------------------------------------

    @Override
    public void onReady() {
        flushPending();
    }

    @Override
    public void onNewMessage(final String json) {
        context().log().info("whatsapp: new message event (" + describe(json) + ", session "
                + (session != null ? "open" : "closed") + ")");
        if (mediaLabel(json)) {
            // "[Photo] ..." arrives before the engine has stored the media: give it a moment, so the old app gets
            // the picture rather than the label.
            Thread later = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Thread.sleep(MEDIA_SETTLE_MS);
                    } catch (InterruptedException ex) {
                        return;
                    }
                    enqueue(json);
                }
            }, "ple-whatsapp-media");
            later.setDaemon(true);
            later.start();
            return;
        }
        enqueue(json);
    }

    private static final long MEDIA_SETTLE_MS = 3000L;

    /** An id-less event whose text is the engine's media label, such as "[Foto] caption". */
    private static boolean mediaLabel(String json) {
        try {
            Object m = Json.parse(json);
            String text = Json.string(m, "text");
            return Json.string(m, "id") == null && text != null && text.matches("(?s)^\\[[^\\]]{1,20}\\].*");
        } catch (IOException ex) {
            return false;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private void enqueue(String json) {
        synchronized (pending) {
            pending.add(json);
            while (pending.size() > MAX_QUEUED) {
                pending.removeFirst();
            }
        }
        flushPending();
        if (session == null) {
            wakeOldApp();
        }
    }

    /** Starts the old app's messaging service so it connects and picks up queued messages (at most every 30 s). */
    private void wakeOldApp() {
        wakeOldApp(false);
    }

    private void wakeOldApp(boolean atOnce) {
        long now = System.currentTimeMillis();
        TweakContext ctx = context();
        if ((!atOnce && now - lastWake < WAKE_INTERVAL_MS) || !enabled || !ctx.isFeatureEnabled(FEATURE_REGISTRATION)) {
            return;
        }
        lastWake = now;
        try {
            ctx.root(FEATURE_REGISTRATION).run(START_SERVICE, 15000L);
        } catch (IOException ex) {
            ctx.log().debug("whatsapp: wake: " + ex.getMessage());
        }
    }

    /**
     * Marks history as stale and starts the sync thread if it is not running. The thread only lives while
     * there is something to sync, wakes once a minute, and imports at most every 10 minutes while WhatsApp
     * 2.11 is not on screen, so an idle phone does no work.
     */
    private synchronized void markHistoryDirty() {
        historyDirty = true;
        if (syncer != null && syncer.isAlive()) {
            return;
        }
        syncer = new Thread(new Runnable() {
            @Override
            public void run() {
                syncLoop();
            }
        }, "ple-whatsapp-sync");
        syncer.setDaemon(true);
        syncer.start();
    }

    private void syncLoop() {
        while (enabled && historyDirty) {
            try {
                Thread.sleep(SYNC_CHECK_MS);
            } catch (InterruptedException ex) {
                return;
            }
            EngineHelper e = engine;
            if (!enabled || e == null || !e.isReady()
                    || System.currentTimeMillis() - lastImport < SYNC_MIN_INTERVAL_MS || oldAppInUse()) {
                continue;
            }
            historyDirty = false;
            importHistory(e, false);
        }
    }

    /** True while WhatsApp 2.11 is on screen or left it less than {@link #IN_USE_GRACE_MS} ago. */
    private boolean oldAppInUse() {
        if (appActive || System.currentTimeMillis() - appLeftAt < IN_USE_GRACE_MS) {
            return true;
        }
        return oldAppInForeground();
    }

    private boolean oldAppInForeground() {
        try {
            RootAccess.Result r = context().root(FEATURE_REGISTRATION).run("dumpsys activity activities", 15000L);
            String out = r.stdout == null ? "" : r.stdout;
            for (String line : out.split("\n")) {
                if (line.contains("mResumedActivity") || line.contains("mFocusedActivity")) {
                    if (line.contains(OldAppSetup.PACKAGE + "/")) {
                        return true;
                    }
                }
            }
            return false;
        } catch (IOException ex) {
            return true; // Unknown: do not risk closing the app under the user.
        }
    }

    private void flushPending() {
        FunXmppServer.Session s = session;
        if (s == null) {
            return;
        }
        while (true) {
            String json;
            synchronized (pending) {
                json = pending.peekFirst();
            }
            if (json == null) {
                return;
            }
            try {
                deliver(s, json);
            } catch (IOException e) {
                context().log().info("whatsapp: delivery failed, kept for the next session: " + e.getMessage());
                return; // Session gone; keep the message for the next one.
            } catch (RuntimeException e) {
                context().log().warn("whatsapp: message dropped: " + e);
            }
            synchronized (pending) {
                pending.remove(json);
                long now = System.currentTimeMillis();
                justDelivered.addLast(new Object[] {now, json});
                while (!justDelivered.isEmpty() && now - (Long) justDelivered.getFirst()[0] > REDELIVER_WINDOW_MS) {
                    justDelivered.removeFirst();
                }
            }
        }
    }

    /** The newest stored message of {@code chat} matching an announced event (same time, else same text). */
    private Object storedCopy(String chat, long ts, String text) throws IOException {
        EngineHelper e = engine;
        if (e == null) {
            return null;
        }
        Object list = Json.parse(e.call("/messages?chat=" + java.net.URLEncoder.encode(chat, "UTF-8") + "&limit=10",
                null));
        Object best = null;
        if (list instanceof List) {
            long want = ts > 100000000000L ? ts / 1000 : ts;
            for (Object x : (List<?>) list) {
                if (Json.bool(x, "mine")) {
                    continue;
                }
                long t = Json.number(x, "ts");
                t = t > 100000000000L ? t / 1000 : t;
                String xt = Json.string(x, "text");
                if (Math.abs(t - want) <= 2 || text != null && text.length() > 0 && text.equals(xt)) {
                    best = x; // Oldest first: the last match is the newest.
                }
            }
        }
        return best;
    }

    /** Shape of an engine event for the log: chat kind and flags, never numbers or text. */
    private static String describe(String json) {
        try {
            Object m = Json.parse(json);
            String chat = Json.string(m, "chat");
            String sender = Json.string(m, "sender");
            String jid = chat != null && chat.length() > 0 ? chat : sender;
            String kind = jid == null ? "none" : jid.substring(jid.indexOf('@') + 1);
            String keys = m instanceof java.util.Map ? new java.util.TreeSet<Object>(((java.util.Map<?, ?>) m).keySet())
                    .toString() : "?";
            return kind + (Json.bool(m, "mine") ? " mine" : "") + " " + keys;
        } catch (IOException ex) {
            return "unparsable";
        } catch (RuntimeException ex) {
            return "unparsable";
        }
    }

    private void deliver(FunXmppServer.Session s, String json) throws IOException {
        Object m = Json.parse(json);
        String chat = Json.string(m, "chat");
        String sender = Json.string(m, "sender");
        String jid = chat != null && chat.length() > 0 ? chat : sender;
        String id = Json.string(m, "id");
        if (jid != null && id == null) {
            // Newer engines announce only {chat, name, text, ts}: the stored copy has the id and the rest.
            m = storedCopy(jid, Json.number(m, "ts"), Json.string(m, "text"));
            if (m == null) {
                context().log().info("whatsapp: new message not found in the engine's store");
                return;
            }
            id = Json.string(m, "id");
            sender = Json.string(m, "sender");
        }
        if (jid == null || id == null) {
            return;
        }
        boolean group = jid.endsWith(FunXmppServer.GROUP_SUFFIX);
        if (!group && !jid.endsWith(FunXmppServer.USER_SUFFIX)) {
            return; // Status broadcasts, newsletters and LID-only one-to-one chats.
        }
        long ts = Json.number(m, "ts");
        long seconds = ts > 100000000000L ? ts / 1000 : ts > 0 ? ts : System.currentTimeMillis() / 1000;
        if (Json.bool(m, "mine")) {
            markHistoryDirty(); // Sent from the main phone: the old app only gets it through a history import.
            return;
        }
        String text = Json.string(m, "text");
        String participant = group ? oldJid(sender) : null;
        if (group && participant == null) {
            return;
        }
        if (Json.bool(m, "video")) {
            if (text != null) {
                text = text.replaceFirst("^\\[[^\\]]{1,20}\\]\\s*", "").trim(); // The engine's "[Video] " label.
            }
            if (deliverVideo(s, m, jid, id, participant, seconds)) {
                if (text == null || text.length() == 0) {
                    return;
                }
                id = id + FunXmppServer.CAPTION;
            } else if (text == null || text.length() == 0) {
                text = "[video: open WhatsApp on your main phone]";
            }
        } else if (Stickers.isLabel(text)) {
            if (deliverPhoto(s, m, jid, id, participant, seconds)) {
                markHistoryDirty();
                return;
            }
        } else if (Json.bool(m, "photo") && text != null) {
            text = text.replaceFirst("^\\[[^\\]]{1,20}\\]\\s*", "").trim(); // The engine's "[Photo] " label.
        }
        if (Json.bool(m, "photo") || text == null || text.length() == 0) {
            if (deliverPhoto(s, m, jid, id, participant, seconds)) {
                markHistoryDirty(); // The import stores the picture itself, so the old app shows it.
                if (text == null || text.length() == 0) {
                    return;
                }
                id = id + FunXmppServer.CAPTION; // The caption follows as its own text: 2.11 has no captions.
            } else if (text == null || text.length() == 0) {
                text = "[media: open WhatsApp on your main phone]";
            }
        }
        if (group) {
            s.deliverGroupText(id, GroupIds.toOld(jid), participant, Json.string(m, "pushName"), withNames(jid, text),
                    seconds);
        } else {
            s.deliverText(id, jid, Json.string(m, "pushName"), withNames(jid, text), seconds);
        }
    }

    private static final long MAX_VIDEO_BYTES = 16L * 1024 * 1024;

    /** Sends a video message the old app downloads from this tweak; false if the video cannot be had. */
    private boolean deliverVideo(FunXmppServer.Session s, Object m, String chat, String id, String participant,
            long seconds) throws IOException {
        EngineHelper e = engine;
        if (e == null) {
            return false;
        }
        String q = "?chat=" + java.net.URLEncoder.encode(chat, "UTF-8") + "&id=" + java.net.URLEncoder.encode(id, "UTF-8");
        String name = sha256Hex(net.ple.tweaks.whatsapp.funxmpp.FunXmppWriter.utf8(chat + "|" + id)).substring(0, 32)
                + ".mp4";
        File f = new File(mediaDir(), name);
        byte[] mp4;
        if (f.isFile() && f.length() > 0) {
            mp4 = readFile(f);
        } else {
            mp4 = e.callBytes("/video" + q);
            if (mp4 == null || mp4.length == 0 || mp4.length > MAX_VIDEO_BYTES) {
                return false;
            }
            java.io.FileOutputStream out = new java.io.FileOutputStream(f);
            try {
                out.write(mp4);
            } finally {
                out.close();
            }
            trimMedia(mediaDir());
        }
        byte[] thumb = null;
        try {
            byte[] t = e.callBytes("/thumb" + q);
            if (t != null && t.length > 0) {
                thumb = Avatars.thumbnail(t, 100);
            }
        } catch (IOException ex) {
            // Not every video has a stored preview; a frame of the file is used instead.
        }
        long length = 0;
        if (android.os.Build.VERSION.SDK_INT >= 10) {
            long[] len = new long[1];
            byte[] frame = VideoFrames.firstFrame(f, len);
            length = len[0];
            if (thumb == null && frame != null) {
                thumb = frame;
            }
        }
        s.deliverMedia("video", id, group(chat) ? GroupIds.toOld(chat) : chat, participant,
                Json.string(m, "pushName"), "http://" + MEDIA_HOST + "/ple/m/" + name, mp4.length,
                B64.encode(sha256(mp4)), thumb, Math.max(length, 1), seconds);
        return true;
    }

    /** Sends a photo message as an image the old app downloads from this tweak; false if it is not a photo. */
    private boolean deliverPhoto(FunXmppServer.Session s, Object m, String chat, String id, String participant,
            long seconds) throws IOException {
        EngineHelper e = engine;
        if (e == null) {
            return false;
        }
        boolean photo = Json.bool(m, "photo") || Stickers.isLabel(Json.string(m, "text"));
        if (!photo) {
            // Live events may not say what the media is; the stored copy does.
            Object list = Json.parse(e.call("/messages" + "?chat=" + java.net.URLEncoder.encode(chat, "UTF-8"), null));
            if (list instanceof List) {
                for (Object x : (List<?>) list) {
                    if (id.equals(Json.string(x, "id"))) {
                        photo = Json.bool(x, "photo");
                    }
                }
            }
            if (!photo) {
                return false;
            }
        }
        boolean sticker = Stickers.isLabel(Json.string(m, "text"));
        HistoryImport.Media media = cachePhoto(e, chat, id, sticker);
        if (media == null) {
            try {
                lostStickers.clear();
                Thread.sleep(MEDIA_SETTLE_MS); // The linked device may still be fetching it.
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            media = cachePhoto(e, chat, id, sticker);
        }
        if (media == null) {
            return false;
        }
        s.deliverImage(id, group(chat) ? GroupIds.toOld(chat) : chat, participant, Json.string(m, "pushName"),
                media.url, media.size, media.hash, media.thumb, seconds);
        return true;
    }

    /**
     * The photo of message {@code id} in {@code chat}, kept in the media cache (fetched from the linked device
     * once), or null when it cannot be had. Files are named after the message, so a cached one costs no traffic.
     */
    private HistoryImport.Media cachePhoto(EngineHelper e, String chat, String id, boolean sticker) throws IOException {
        String name = sha256Hex(net.ple.tweaks.whatsapp.funxmpp.FunXmppWriter.utf8(chat + "|" + id)).substring(0, 32) + ".jpg";
        File f = new File(mediaDir(), name);
        byte[] jpeg;
        if (f.isFile() && f.length() > 0) {
            jpeg = readFile(f);
            f.setLastModified(System.currentTimeMillis());
        } else {
            if (sticker && lostStickers.contains(name)) {
                return null;
            } else if (sticker) {
                lostStickers.add(name); // Until it is here; the servers forget old ones, and asking again does not help.
                jpeg = Stickers.jpeg(new File(context().dataDir(), "engine/messages.db"), chat, id, context().upstream());
            } else {
                jpeg = e.callBytes("/photo?chat=" + java.net.URLEncoder.encode(chat, "UTF-8") + "&id="
                        + java.net.URLEncoder.encode(id, "UTF-8"));
            }
            if (jpeg == null || jpeg.length == 0) {
                return null;
            }
            lostStickers.remove(name);
            java.io.FileOutputStream out = new java.io.FileOutputStream(f);
            try {
                out.write(jpeg);
            } finally {
                out.close();
            }
            trimMedia(mediaDir());
        }
        return new HistoryImport.Media("http://" + MEDIA_HOST + "/ple/m/" + name, name, jpeg.length,
                B64.encode(sha256(jpeg)), Avatars.thumbnail(jpeg, 100));
    }

    /** Gives the newest history photos and stickers their image (cached ones cost nothing). */
    private void attachPhotos(EngineHelper e, List<Object[]> photos) {
        java.util.Collections.sort(photos, new java.util.Comparator<Object[]>() {
            @Override
            public int compare(Object[] a, Object[] b) {
                long x = ((HistoryImport.Msg) a[1]).realSeconds;
                long y = ((HistoryImport.Msg) b[1]).realSeconds;
                return x > y ? -1 : x == y ? 0 : 1;
            }
        });
        int done = 0;
        String[] where;
        try {
            where = storage(context().root(FEATURE_REGISTRATION));
        } catch (IOException ex) {
            context().log().warn("whatsapp: cannot place history photos: " + ex.getMessage());
            return;
        }
        final String imagesRoot = where[0] + IMAGES;
        final String imagesApp = where[1] + IMAGES;
        StringBuilder copy = new StringBuilder("[ -d '" + imagesRoot + "/Sent' ] || mkdir -p '" + imagesRoot
                + "/Sent' || exit 3\n");
        for (Object[] p : photos) {
            if (done >= HISTORY_PHOTOS || !enabled) {
                break;
            }
            HistoryImport.Msg msg = (HistoryImport.Msg) p[1];
            try {
                HistoryImport.Media media = cachePhoto(e, (String) p[0], msg.id, Stickers.isLabel(msg.text));
                if (media != null) {
                    // Placed where 2.11 keeps images, so it shows them as downloaded (no tap, no traffic).
                    String rel = (msg.mine ? "Sent/" : "") + "IMG-PLE-" + media.name;
                    copy.append("[ -f '").append(imagesRoot).append('/').append(rel).append("' ] || cat '")
                            .append(new File(mediaDir(), media.name).getAbsolutePath()).append("' > '")
                            .append(imagesRoot).append('/').append(rel).append("' || exit 6\n");
                    media.localPath = imagesApp + "/" + rel;
                    msg.media = media;
                    done++;
                }
            } catch (IOException ex) {
                context().log().debug("whatsapp: history photo: " + ex.getMessage());
            }
        }
        if (done == 0) {
            return;
        }
        // Old toolbox chown has no -R: fix the owner of each placed file (and the Sent folder) one by one.
        // A FAT card has no owners; emulated storage wants media_rw.
        if (!where[2].isEmpty()) {
            copy.append("chown 1023:1023 '").append(imagesRoot).append("/Sent' '").append(imagesRoot)
                    .append("'/IMG-PLE-* '").append(imagesRoot).append("'/Sent/IMG-PLE-*\n");
        }
        copy.append("true\n");
        try {
            RootAccess.Result r = context().root(FEATURE_REGISTRATION).run(OldAppSetup.subshell(copy.toString()), 60000L);
            if (r.exitCode != 0) {
                throw new IOException("exit " + r.exitCode);
            }
        } catch (IOException ex) {
            context().log().warn("whatsapp: cannot place history photos: " + ex.getMessage());
            for (Object[] p : photos) {
                HistoryImport.Media m = ((HistoryImport.Msg) p[1]).media;
                if (m != null) {
                    m.localPath = null; // The old app downloads them from the tweak instead.
                }
            }
        }
    }

    private static byte[] readFile(File f) throws IOException {
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        try {
            byte[] data = new byte[(int) f.length()];
            int off = 0;
            while (off < data.length) {
                int r = in.read(data, off, data.length - off);
                if (r < 0) {
                    break;
                }
                off += r;
            }
            return data;
        } finally {
            in.close();
        }
    }

    private static boolean group(String jid) {
        return jid.endsWith(FunXmppServer.GROUP_SUFFIX);
    }

    private File mediaDir() {
        File dir = new File(context().dataDir(), "media");
        dir.mkdirs();
        return dir;
    }

    /** Keeps the newest files only, so the media cache stays small. */
    private static void trimMedia(File dir) {
        File[] files = dir.listFiles();
        if (files == null || files.length <= MAX_MEDIA_FILES) {
            return;
        }
        java.util.Arrays.sort(files, new java.util.Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.lastModified() < b.lastModified() ? -1 : a.lastModified() == b.lastModified() ? 0 : 1;
            }
        });
        for (int i = 0; i < files.length - MAX_MEDIA_FILES; i++) {
            files[i].delete();
        }
    }

    private net.ple.sdk.Response serveMedia(String name) throws IOException {
        if (name == null || !name.matches("[0-9a-f]{32}\\.(jpg|mp4)")) {
            return net.ple.sdk.Response.status(404);
        }
        File f = new File(mediaDir(), name);
        if (!f.isFile()) {
            return net.ple.sdk.Response.status(404);
        }
        boolean video = name.endsWith(".mp4");
        byte[] jpeg = readFile(f);
        // 2.11 checks the download against the hash in X-WA-Metadata ("key=value;" pairs), as the 2014 media
        // servers sent it; without it every download fails with "hash mismatch". "filetype" becomes the saved
        // file's extension, so it is "jpg", not a MIME type.
        return net.ple.sdk.Response.bytes(200, video ? "video/mp4" : "image/jpeg", jpeg).header("X-WA-Metadata",
                "filehash=" + B64.encode(sha256(jpeg)) + ";filetype=" + (video ? "mp4" : "jpg") + ";");
    }


    @Override
    public String uploadUrl(String hash, String type, long size) {
        byte[] t = new byte[12];
        random.nextBytes(t);
        StringBuilder token = new StringBuilder();
        for (byte b : t) {
            token.append(Integer.toHexString((b & 0xff) | 0x100).substring(1));
        }
        uploads.put(token.toString() + "-" + size, new String[] {hash, type, Long.toString(size)});
        // Type and size travel in the name too, so a send retried after a restart can still be matched.
        return "http://" + MEDIA_HOST + "/ple/s/" + token + "-" + size
                + ("audio".equals(type) ? ".aac" : "video".equals(type) ? ".mp4" : ".jpg");
    }

    /**
     * The old app's media upload is pinned to WhatsApp's 2014 certificate, so the tweak answers "duplicate" and
     * the app sends the message without uploading. The file itself is on the SD card (2.11 keeps a copy of all it
     * sends): found by size and SHA-256, then sent through the linked device.
     */
    @Override
    public void sendMedia(String id, String jid, String type, String url, String caption) throws IOException {
        EngineHelper e = engine;
        String name = url == null ? "" : url.substring(url.lastIndexOf('/') + 1);
        String token = name.indexOf('.') > 0 ? name.substring(0, name.indexOf('.')) : name;
        String[] up = uploads.get(token);
        if (up == null && token.indexOf('-') > 0) {
            up = new String[] {null, name.endsWith(".aac") ? "audio" : name.endsWith(".mp4") ? "video" : "image",
                token.substring(token.indexOf('-') + 1)};
        }
        if (up == null) {
            // From a version that kept no type/size in the URL: it can never be matched, and while unacknowledged
            // it blocks the old app's send queue. Acknowledge and drop it.
            context().log().info("whatsapp: dropped a stale media send");
            return;
        }
        if (e == null) {
            throw new IOException("linked device not running");
        }
        boolean audio = "audio".equals(up[1]);
        long started = System.currentTimeMillis();
        byte[] data = findSentFile("/WhatsApp/Media/" + (audio ? "WhatsApp Voice Notes" : "video".equals(up[1])
                ? "WhatsApp Video" : "WhatsApp Images"), audio, parseLong(up[2]), up[0]);
        if (data == null && !audio) {
            data = findSentFile("", false, parseLong(up[2]), up[0]); // Shared by another app: sent from its folder.
        }
        if (data == null) {
            throw new IOException("sent file not found on the SD card");
        }
        long found = System.currentTimeMillis();
        String chat = java.net.URLEncoder.encode(toEngineJid(jid), "UTF-8") + "&local="
                + java.net.URLEncoder.encode(id, "UTF-8");
        if (audio) {
            AdtsToM4a.Result m4a = AdtsToM4a.convert(data);
            e.postBytes("/send-media?chat=" + chat + "&kind=audio&seconds=" + m4a.seconds, m4a.m4a);
        } else if ("image".equals(up[1]) || "video".equals(up[1])) {
            e.postBytes("/send-media?chat=" + chat + "&kind=" + ("image".equals(up[1]) ? "photo" : "video")
                    + (caption == null || caption.length() == 0 ? ""
                    : "&caption=" + java.net.URLEncoder.encode(caption, "UTF-8")), data);
        } else {
            throw new IOException("unsupported media type " + up[1]);
        }
        uploads.remove(token);
        context().log().info("whatsapp: sent " + up[1] + " (" + data.length + " bytes, found in "
                + (found - started) + " ms, sent in " + (System.currentTimeMillis() - found) + " ms)");
    }


    /** The file 2.11 just sent, below {@code folder} of the storage: newest first among files of {@code size} bytes whose SHA-256 is {@code hash}. */
    private byte[] findSentFile(String folder, boolean audio, long size, String hash) throws IOException {
        RootAccess root = context().root(FEATURE_REGISTRATION);
        RootAccess.Result ls = root.run("ls -lR '" + storage(root)[0] + folder + "' 2>/dev/null",
                30000L);
        List<String> candidates = new ArrayList<String>();
        String newest = null;
        String dir = null;
        for (String line : ls.stdout.split("\n")) {
            line = line.trim();
            if (line.endsWith(":") && line.startsWith("/")) {
                dir = line.substring(0, line.length() - 1);
                while (dir.endsWith("/")) {
                    dir = dir.substring(0, dir.length() - 1);
                }
                continue;
            }
            if (dir == null || !line.startsWith("-")) {
                continue;
            }
            // "-rw-rw-r-- media_rw media_rw 29892 2026-12-12 12:10 IMG-20140503-WA0004.jpg"
            String[] f = line.split("\\s+", 7);
            if (f.length != 7 || f[6].indexOf('\'') >= 0) {
                continue;
            }
            if (audio) {
                // 2.11 announces a voice note before recording ends (its size is a buffer size): take the newest.
                String when = f[4] + " " + f[5];
                if (newest == null || when.compareTo(newest) > 0) {
                    newest = when;
                    candidates.clear();
                    candidates.add(dir + "/" + f[6]);
                }
            } else if (f[3].equals(Long.toString(size))) {
                candidates.add(0, dir + "/" + f[6]);
            }
        }
        File tmp = new File(mediaDir(), "sent.tmp");
        try {
            for (String path : candidates) {
                tmp.delete();
                RootAccess.Result r = root.run("cat '" + path + "' > '" + tmp.getAbsolutePath() + "' && chmod 666 '"
                        + tmp.getAbsolutePath() + "'", 20000L);
                if (r.exitCode != 0 || !tmp.isFile()) {
                    continue;
                }
                byte[] data = readFile(tmp);
                // A voice note's announced hash does not always match the stored file; a single file of exactly
                // the announced size is taken as it.
                if (hash == null || hash.equals(B64.encode(sha256(data)))
                        || candidates.size() == 1 && folder.length() > 0) {
                    return data;
                }
            }
        } finally {
            tmp.delete();
        }
        return null;
    }

    /** Old-style jid as the linked device knows it: groups back to their real id, LIDs back to "@lid". */
    private String toEngineJid(String jid) {
        jid = GroupIds.toNew(jid);
        if (jid.endsWith(FunXmppServer.USER_SUFFIX) && lids.contains(jid.substring(0, jid.indexOf('@')))) {
            jid = jid.substring(0, jid.indexOf('@')) + "@lid";
        }
        return jid;
    }

    @Override
    public void presence(boolean available) {
        context().log().info("whatsapp: old app " + (available ? "in the foreground (online)" : "in the background"));
        if (appActive && !available) {
            appLeftAt = System.currentTimeMillis();
        }
        appActive = available;
        activity(available);
    }

    @Override
    public void watch(String jid) {
        post("/watch", "{\"jid\":" + Json.quote(toEngineJid(jid)) + "}");
    }

    @Override
    public void typing(String jid, boolean active, boolean audio) {
        post("/typing", "{\"jid\":" + Json.quote(toEngineJid(jid)) + ",\"active\":" + active + ",\"audio\":" + audio + "}");
    }

    @Override
    public void read(String jid, List<String> ids, boolean played) {
        StringBuilder list = new StringBuilder();
        for (String id : ids) {
            list.append(list.length() > 0 ? "," : "").append(Json.quote(id));
        }
        context().log().info("whatsapp: " + ids.size() + (played ? " played" : " read"));
        post("/read", "{\"chat\":" + Json.quote(toEngineJid(jid)) + ",\"ids\":[" + list + "],\"played\":" + played + "}");
    }

    private void post(String path, String json) {
        EngineHelper e = engine;
        if (e != null && e.isReady()) {
            try {
                e.call(path, json);
            } catch (IOException ex) {
                context().log().info("whatsapp: " + path + ": " + ex.getMessage());
            }
        }
    }

    private static final String RECEIPTS_SEEN = "receiptsSeen";
    private static final int UPDATES_WAIT_S = 50;
    /** The old app must get the acknowledgement of a message before its first receipt. */
    private static final long ACK_FIRST_MS = 300L;

    /** The old app connected: repeat the last {@code receipts} and go on with new ones. */
    private synchronized void kickUpdates(int receipts) {
        if (replay.get() < receipts) {
            replay.set(receipts);
        }
        if (updates != null) {
            return;
        }
        updates = new Thread(new Runnable() {
            @Override
            public void run() {
                updatesLoop();
            }
        }, "ple-whatsapp-updates");
        updates.setDaemon(true);
        updates.start();
    }

    private void updatesLoop() {
        long after = parseLong(context().storage().get(RECEIPTS_SEEN));
        long presence = 0;
        while (true) {
            synchronized (this) {
                if (!enabled || session == null) {
                    updates = null; // Started again by the next session.
                    return;
                }
            }
            int again = replay.getAndSet(0);
            boolean ok = false;
            try {
                EngineHelper e = engine;
                if (e != null && e.isReady()) {
                    Object news = Json.parse(e.call("/updates?after=" + Math.max(0, after - again) + "&presence="
                            + presence + "&wait=" + UPDATES_WAIT_S, null, (UPDATES_WAIT_S + 15) * 1000));
                    forward(session, news);
                    presence = Json.number(news, "presence");
                    long next = Json.number(news, "after");
                    if (next != after) {
                        after = next;
                        context().storage().put(RECEIPTS_SEEN, Long.toString(after));
                    }
                    ok = true;
                }
            } catch (IOException ex) {
                context().log().debug("whatsapp: updates: " + ex.getMessage());
            } catch (RuntimeException ex) {
                context().log().warn("whatsapp: updates: " + ex);
            }
            if (!ok) {
                kickReplay(again);
                try {
                    Thread.sleep(3000L);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    synchronized (this) {
                        updates = null;
                    }
                    return;
                }
            }
        }
    }

    private synchronized void kickReplay(int receipts) {
        if (replay.get() < receipts) {
            replay.set(receipts);
        }
    }

    private void forward(FunXmppServer.Session s, Object news) throws IOException {
        Object people = news instanceof java.util.Map ? ((java.util.Map<?, ?>) news).get("people") : null;
        Object receipts = news instanceof java.util.Map ? ((java.util.Map<?, ?>) news).get("receipts") : null;
        if (!(people instanceof List) || !(receipts instanceof List)) {
            throw new IOException("unexpected answer");
        }
        if (s == null) {
            throw new IOException("the old app is not connected");
        }
        for (Object p : (List<?>) people) {
            String jid = oldJid(Json.string(p, "jid"));
            if (jid != null) {
                s.deliverPresence(jid, Json.bool(p, "online"), Json.number(p, "last"));
            }
        }
        Object typing = ((java.util.Map<?, ?>) news).get("typing");
        for (Object t : typing instanceof List ? (List<?>) typing : new ArrayList<Object>()) {
            String chat = Json.string(t, "chat");
            boolean group = chat != null && group(chat);
            String jid = group ? GroupIds.toOld(chat) : oldJid(chat);
            String who = group ? oldJid(Json.string(t, "who")) : null;
            if (jid != null && (!group || who != null)) {
                s.deliverTyping(jid, who, Json.bool(t, "active"), Json.bool(t, "audio"));
            }
        }
        if (((List<?>) receipts).isEmpty()) {
            return;
        }
        try {
            Thread.sleep(ACK_FIRST_MS);
        } catch (InterruptedException ex) {
            throw new java.io.InterruptedIOException("interrupted");
        }
        int[] count = new int[5];
        for (Object r : (List<?>) receipts) {
            String chat = Json.string(r, "chat");
            boolean group = chat != null && group(chat);
            String jid = group ? GroupIds.toOld(chat) : oldJid(chat);
            String who = group ? oldJid(Json.string(r, "who")) : null;
            String id = Json.string(r, "local"); // Else sent from another device; the old app has it from the import.
            id = id == null || id.length() == 0 ? Json.string(r, "id") : id;
            int state = (int) Json.number(r, "state");
            if (jid == null || id == null || group && who == null || state < 2 || state > 4) {
                continue;
            }
            count[state]++;
            s.deliverReceipt(id, jid, who, state == 2 ? null : state == 3 ? "read" : "played", Json.number(r, "ts"));
        }
        context().log().info("whatsapp: receipts: " + count[2] + " delivered, " + count[3] + " read, " + count[4]
                + " played");
    }

    private static byte[] sha256(byte[] data) {
        try {
            return java.security.MessageDigest.getInstance("SHA-256").digest(data);
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static String sha256Hex(byte[] data) {
        StringBuilder sb = new StringBuilder();
        for (byte b : sha256(data)) {
            sb.append(Integer.toHexString((b & 0xff) | 0x100).substring(1));
        }
        return sb.toString();
    }

    /** "n@lid" becomes "n@s.whatsapp.net" (remembered for the way back); phone jids pass through. */
    private final java.util.Map<String, String> lidPhones = new java.util.HashMap<String, String>();
    /** User part of a jid (LID or number) to the name in the address book, or the person's own; under lidPhones. */
    private final java.util.Map<String, String> contactNames = new java.util.HashMap<String, String>();
    private long lidPhonesRead;
    private static final long LID_MAP_REFRESH_MS = 60000L;

    /** The phone number behind a LID, from the linked device's own session store; null if unknown. */
    private String phoneOfLid(String lid) {
        synchronized (lidPhones) {
            long now = System.currentTimeMillis();
            if (now - lidPhonesRead > LID_MAP_REFRESH_MS) {
                lidPhonesRead = now;
                readLidMap();
            }
            return lidPhones.get(lid);
        }
    }

    /** Old-style jids: "lid@s.whatsapp.net" (as earlier versions stored LIDs) to the number's jid. */
    private java.util.Map<String, String> lidJidsToPhones() {
        phoneOfLid("");
        java.util.Map<String, String> out = new java.util.HashMap<String, String>();
        synchronized (lidPhones) {
            for (java.util.Map.Entry<String, String> e : lidPhones.entrySet()) {
                out.put(e.getKey() + FunXmppServer.USER_SUFFIX, e.getValue() + FunXmppServer.USER_SUFFIX);
            }
        }
        return out;
    }

    private void readLidMap() {
        File f = new File(new File(context().dataDir(), "engine"), "session.db");
        if (!f.isFile()) {
            return;
        }
        android.database.sqlite.SQLiteDatabase db = null;
        try {
            db = android.database.sqlite.SQLiteDatabase.openDatabase(f.getPath(), null,
                    android.database.sqlite.SQLiteDatabase.OPEN_READONLY
                            | android.database.sqlite.SQLiteDatabase.NO_LOCALIZED_COLLATORS);
            android.database.Cursor c = db.rawQuery("SELECT lid, pn FROM whatsmeow_lid_map", null);
            try {
                while (c.moveToNext()) {
                    String lid = c.getString(0);
                    String pn = c.getString(1);
                    if (lid != null && pn != null && pn.matches("[0-9]{6,20}")) {
                        lidPhones.put(lid, pn);
                    }
                }
            } finally {
                c.close();
            }
            context().log().info("whatsapp: LID map: " + lidPhones.size() + " numbers");
            c = db.rawQuery("SELECT their_jid, full_name, first_name, push_name FROM whatsmeow_contacts", null);
            try {
                while (c.moveToNext()) {
                    String jid = c.getString(0);
                    for (int i = 1; i <= 3 && jid != null && jid.indexOf('@') > 0; i++) {
                        String name = c.getString(i);
                        if (name != null && name.trim().length() > 0) {
                            contactNames.put(jid.substring(0, jid.indexOf('@')), name.trim());
                            break;
                        }
                    }
                }
            } finally {
                c.close();
            }
            for (java.util.Map.Entry<String, String> l : lidPhones.entrySet()) {
                String name = contactNames.get(l.getValue()); // The address book goes by phone number.
                if (name != null) {
                    contactNames.put(l.getKey(), name);
                }
            }
        } catch (RuntimeException ex) {
            context().log().warn("whatsapp: LID map unreadable: " + ex);
        } finally {
            if (db != null) {
                db.close();
            }
        }
    }

    private String oldJid(String jid) {
        if (jid == null || jid.length() == 0) {
            return null;
        }
        int at = jid.indexOf('@');
        if (jid.endsWith("@lid")) {
            String user = jid.substring(0, at);
            int colon = user.indexOf(':');
            user = colon > 0 ? user.substring(0, colon) : user;
            String phone = phoneOfLid(user);
            if (phone != null) {
                return phone + FunXmppServer.USER_SUFFIX; // The person's real number, so it matches contacts.
            }
            lids.add(user);
            return user + FunXmppServer.USER_SUFFIX;
        }
        if (jid.endsWith(FunXmppServer.USER_SUFFIX)) {
            String user = jid.substring(0, at);
            int colon = user.indexOf(':');
            return colon > 0 ? user.substring(0, colon) + FunXmppServer.USER_SUFFIX : jid;
        }
        return null;
    }

    // ---- FunXmppServer.Backend ------------------------------------------------------------------------------

    @Override
    public byte[] password(String user) {
        KeyValueStore store = context().storage();
        String pw = store.get("password");
        if (pw == null) {
            context().log().info("whatsapp: no registration was written for the old app (see 'registration seed')");
            return null;
        }
        if (!user.equals(store.get("seededJid"))) {
            context().log().info("whatsapp: the old app logs in with another number than the one set in the tweak");
            return null;
        }
        return B64.decode(pw);
    }

    @Override
    public long clockOffset() {
        return offset;
    }

    @Override
    public byte[] resumeNonce() {
        String n = context().storage().get("resumeNonce");
        return n == null ? null : B64.decode(n);
    }

    @Override
    public String sentIds() {
        return context().storage().get("sentIds");
    }

    @Override
    public void storeSentIds(String ids) {
        context().storage().put("sentIds", ids);
    }

    @Override
    public boolean wasSent(String id, String jid) throws IOException {
        EngineHelper e = engine;
        if (e == null) {
            throw new IOException("engine helper not running");
        }
        Object list = Json.parse(e.call("/messages?chat=" + java.net.URLEncoder.encode(toEngineJid(jid), "UTF-8")
                + "&limit=30", null));
        if (list instanceof List) {
            for (Object m : (List<?>) list) {
                if (id.equals(Json.string(m, "local"))) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public void storeResumeNonce(byte[] nonce) {
        context().storage().put("resumeNonce", B64.encode(nonce));
    }

    @Override
    public void sessionStarted(FunXmppServer.Session s) {
        session = s;
        announceCall();
        flushPending();
        kickUpdates(20);
    }

    @Override
    public void sessionEnded(FunXmppServer.Session s) {
        if (session == s) {
            session = null;
            activity(false);
            if (appActive) {
                // A dead stream says nothing more about the screen; the grace still covers a quick reconnect.
                appActive = false;
                appLeftAt = System.currentTimeMillis();
            }
            // The app may have dropped the stream before storing what was just written (no notification, and
            // the message only shows up at the next history import). The old app ignores a repeated message id.
            boolean requeued = false;
            synchronized (pending) {
                long now = System.currentTimeMillis();
                while (!justDelivered.isEmpty()) {
                    Object[] d = justDelivered.removeLast();
                    if (now - (Long) d[0] <= REDELIVER_WINDOW_MS && !pending.contains(d[1])) {
                        pending.addFirst((String) d[1]);
                        requeued = true;
                    }
                }
            }
            if (requeued) {
                wakeOldApp();
            }
        }
    }

    private void activity(boolean active) {
        EngineHelper e = engine;
        if (e != null && e.isReady()) {
            try {
                e.call("/activity", "{\"active\":" + active + "}");
            } catch (IOException ex) {
                context().log().debug("whatsapp: /activity: " + ex.getMessage());
            }
        }
    }

    @Override
    public void sendText(String id, String jid, String text) throws IOException {
        EngineHelper e = engine;
        if (e == null) {
            throw new IOException("engine helper not running");
        }
        jid = toEngineJid(jid);
        if (group(jid) && text.indexOf('@') >= 0) {
            byte[] message = Mentions.message(text, people(jid));
            if (message != null) {
                e.postBytes("/send-media?chat=" + java.net.URLEncoder.encode(jid, "UTF-8") + "&kind=mention-proto&local="
                        + java.net.URLEncoder.encode(id, "UTF-8"), message);
                context().log().info("whatsapp: sent a text with a mention");
                return;
            }
        }
        e.call("/send", "{\"chat\":" + Json.quote(jid) + ",\"text\":" + Json.quote(text) + ",\"local\":"
                + Json.quote(id) + "}");
    }

    @Override
    public List<String> registered(List<String> numbers) {
        List<String> known = new ArrayList<String>();
        EngineHelper e = engine;
        if (e != null && e.isReady()) {
            for (String path : new String[] {"/contacts", "/chats"}) {
                try {
                    Json.stringsEndingWith(Json.parse(e.call(path, null)), FunXmppServer.USER_SUFFIX, known);
                } catch (IOException ex) {
                    context().log().debug("whatsapp: " + path + ": " + ex.getMessage());
                }
            }
        }
        List<String> on = new ArrayList<String>();
        for (String jid : known) {
            String user = jid.substring(0, jid.indexOf('@'));
            if (numbers.contains(user)) {
                on.add(user);
            }
        }
        return on;
    }

    @Override
    public List<String[]> groups() {
        List<String[]> out = new ArrayList<String[]>();
        EngineHelper e = engine;
        if (e == null || !e.isReady()) {
            return out;
        }
        try {
            Object list = Json.parse(e.call("/groups", null));
            if (list instanceof List) {
                String now = Long.toString(System.currentTimeMillis() / 1000);
                for (Object g : (List<?>) list) {
                    String jid = Json.string(g, "jid");
                    if (jid == null || !jid.endsWith(FunXmppServer.GROUP_SUFFIX)) {
                        continue;
                    }
                    String name = Json.string(g, "name");
                    String old = GroupIds.toOld(jid);
                    // Members are fetched lazily (2.11 asks per group); a slow reply here trips its ping timeout.
                    String owner = owners.get(jid);
                    if (owner == null) {
                        owner = context().storage().get("seededJid") + FunXmppServer.USER_SUFFIX;
                    }
                    // The linked device does not report when a group was made; its oldest known message is the
                    // closest date we have.
                    String first = context().storage().get("groupSince." + jid);
                    out.add(new String[] {old.substring(0, old.indexOf('@')), name == null ? "" : name, owner,
                        first != null ? first : now});
                }
            }
        } catch (IOException ex) {
            context().log().debug("whatsapp: /groups: " + ex.getMessage());
        }
        return out;
    }

    @Override
    public List<String> participants(String oldGroupJid) {
        String groupJid = GroupIds.toNew(oldGroupJid);
        synchronized (members) {
            List<String> known = members.get(groupJid);
            if (known != null) {
                return known;
            }
        }
        List<Mentions.Person> named = new ArrayList<Mentions.Person>();
        List<String> out = new ArrayList<String>();
        EngineHelper e = engine;
        if (e == null || !e.isReady()) {
            return out;
        }
        try {
            Object info = Json.parse(e.call("/groups?chat=" + java.net.URLEncoder.encode(groupJid, "UTF-8"), null));
            Object parts = info instanceof java.util.Map ? ((java.util.Map<?, ?>) info).get("participants") : null;
            String self = context().storage().get("seededJid");
            if (parts instanceof List) {
                for (Object p : (List<?>) parts) {
                    String jid = Json.bool(p, "self") && self != null ? self + FunXmppServer.USER_SUFFIX
                            : oldJid(Json.string(p, "jid"));
                    if (jid == null) {
                        continue;
                    }
                    out.add(jid);
                    named.add(person(Json.string(p, "jid"), Json.string(p, "name"), jid));
                    if (Json.bool(p, "owner")) {
                        owners.put(groupJid, jid);
                    }
                    String name = Json.string(p, "name");
                    if (name != null && name.length() > 0 && !Json.bool(p, "self")) {
                        lidNames.put(jid, name);
                    }
                }
            }
        } catch (IOException ex) {
            context().log().debug("whatsapp: group members: " + ex.getMessage());
            return out;
        }
        int unresolved = 0;
        for (String p : out) {
            if (lids.contains(p.substring(0, p.indexOf('@')))) {
                unresolved++;
            }
        }
        context().log().info("whatsapp: group members: " + out.size() + " (" + unresolved + " without a known number)");
        synchronized (members) {
            members.put(groupJid, out);
            people.put(groupJid, named);
            peopleRead.put(groupJid, System.currentTimeMillis());
        }
        return out;
    }

    private final java.util.Map<String, byte[]> avatars = new java.util.HashMap<String, byte[]>();

    @Override
    public byte[] avatar(String user, boolean preview) {
        String key = user + (preview ? "/p" : "/i");
        synchronized (avatars) {
            if (avatars.containsKey(key)) {
                return avatars.get(key);
            }
        }
        byte[] out = null;
        EngineHelper e = engine;
        if (e != null && e.isReady()) {
            try {
                String jid = user.indexOf('@') >= 0 ? GroupIds.toNew(user) : toEngineJid(user + FunXmppServer.USER_SUFFIX);
                byte[] full = e.callBytes("/avatar?jid=" + java.net.URLEncoder.encode(jid, "UTF-8"));
                out = full == null || full.length == 0 ? null : preview ? Avatars.preview(full) : full;
            } catch (IOException ex) {
                context().log().debug("whatsapp: avatar: " + ex.getMessage());
            }
        }
        synchronized (avatars) {
            avatars.put(key, out);
        }
        return out;
    }

    /** Start (seconds) of the newest call already synced: older ones are not added again after the user clears them. */
    private static final String CALLS_SYNCED = "callsSynced";

    /** Finished one-to-one calls the linked device saw since the last sync; none if it cannot say. */
    private List<HistoryImport.Call> newCalls(EngineHelper e) {
        List<HistoryImport.Call> out = new ArrayList<HistoryImport.Call>();
        try {
            long since = parseLong(context().storage().get(CALLS_SYNCED));
            Object list = Json.parse(e.call("/calls", null));
            if (list instanceof List) {
                for (Object c : (List<?>) list) {
                    HistoryImport.Call call = HistoryImport.Call.from(c, oldJid(Json.string(c, "jid")));
                    if (call != null && call.realSeconds > since) {
                        out.add(call);
                    }
                }
            }
        } catch (IOException ex) {
            context().log().warn("whatsapp: call log not read: " + ex.getMessage());
        }
        return out;
    }

    /**
     * Copies recent history (one-to-one and groups) from the linked device into the old app's database. The
     * import is idempotent; it stops the old app, so the messaging service is started again afterwards.
     */
    private synchronized void importHistory(EngineHelper e, boolean announce) {
        TweakContext ctx = context();
        if (!ctx.isFeatureEnabled(FEATURE_REGISTRATION)) {
            return;
        }
        lastImport = System.currentTimeMillis();
        int limit = importLimit;
        importLimit = IMPORT_LIMIT;
        try {
            Object chats = Json.parse(e.call("/chats", null));
            java.util.Map<String, List<HistoryImport.Msg>> all =
                    new java.util.LinkedHashMap<String, List<HistoryImport.Msg>>();
            java.util.Map<String, String> subjects = new java.util.HashMap<String, String>();
            java.util.Map<String, String[]> groupInfo = new java.util.HashMap<String, String[]>();
            List<Object[]> photos = new ArrayList<Object[]>();
            List<Object[]> stickers = new ArrayList<Object[]>();
            int total = 0;
            if (chats instanceof List) {
                for (Object c : (List<?>) chats) {
                    String jid = Json.string(c, "jid");
                    boolean group = jid != null && jid.endsWith(FunXmppServer.GROUP_SUFFIX);
                    if (jid == null || !group && !jid.endsWith(FunXmppServer.USER_SUFFIX)) {
                        continue;
                    }
                    if (group) {
                        String name = Json.string(c, "name");
                        if (name != null && name.length() > 0) {
                            subjects.put(GroupIds.toOld(jid), name);
                        }
                        participants(jid); // Learns LIDs and the names the group shows.
                    }
                    Object msgs = Json.parse(e.call("/messages?limit=" + limit + "&chat="
                            + java.net.URLEncoder.encode(jid, "UTF-8"), null));
                    List<HistoryImport.Msg> list = new ArrayList<HistoryImport.Msg>();
                    if (msgs instanceof List) {
                        for (Object m : (List<?>) msgs) {
                            String text = m instanceof java.util.Map ? HistoryImport.textOf((java.util.Map<?, ?>) m) : null;
                            String id = Json.string(m, "id");
                            long ts = Json.number(m, "ts");
                            boolean mine = Json.bool(m, "mine");
                            String participant = group && !mine ? oldJid(Json.string(m, "sender")) : null;
                            if (text != null && id != null && ts > 0 && (!group || mine || participant != null)) {
                                HistoryImport.Msg msg = new HistoryImport.Msg(id, mine,
                                        withNames(jid, text), ts, participant);
                                String local = Json.string(m, "local");
                                if (mine && local != null && local.length() > 0) {
                                    msg.rowId = local;
                                }
                                // A group's ticks need everyone's receipts; the old app counts those itself.
                                msg.read = mine && !group && version >= OldAppSetup.VERSION_2015
                                        && Json.number(m, "delivery") >= 3;
                                list.add(msg);
                                if (Json.bool(m, "photo")) {
                                    photos.add(new Object[] {jid, msg});
                                } else if (Stickers.isLabel(text)) {
                                    stickers.add(new Object[] {jid, msg});
                                }
                            }
                        }
                    }
                    java.util.Collections.sort(list, new java.util.Comparator<HistoryImport.Msg>() {
                        @Override
                        public int compare(HistoryImport.Msg a, HistoryImport.Msg b) {
                            return a.realSeconds < b.realSeconds ? -1 : a.realSeconds == b.realSeconds ? 0 : 1;
                        }
                    });
                    if (group && !list.isEmpty()) {
                        String key = "groupSince." + jid;
                        long oldest = list.get(0).realSeconds;
                        String known = ctx.storage().get(key);
                        if (known == null || parseLong(known) > oldest) {
                            ctx.storage().put(key, Long.toString(oldest));
                        }
                    }
                    if (group) {
                        String since = ctx.storage().get("groupSince." + jid);
                        if (since != null) {
                            String owner = owners.get(jid);
                            if (owner == null) {
                                owner = ctx.storage().get("seededJid") + FunXmppServer.USER_SUFFIX;
                            }
                            long created = Math.max(parseLong(since) - offset, 1L) * 1000L;
                            groupInfo.put(GroupIds.toOld(jid), new String[] {owner, Long.toString(created)});
                        }
                    }
                    if (!list.isEmpty()) {
                        all.put(group ? GroupIds.toOld(jid) : jid, list);
                        total += list.size();
                    }
                }
            }
            List<HistoryImport.Call> log = version >= OldAppSetup.VERSION_2015 ? newCalls(e)
                    : new ArrayList<HistoryImport.Call>(); // 2.11 has no calls.
            attachPhotos(e, photos);
            attachPhotos(e, stickers); // Counted on their own, so that they do not push photos out.
            java.util.Map<String, String> names;
            synchronized (lidNames) {
                names = new java.util.HashMap<String, String>(lidNames);
            }
            if (oldAppInUse()) {
                // The user opened WhatsApp 2.11 while the history was being fetched: do not close it now.
                ctx.log().info("whatsapp: history import postponed, WhatsApp is in use");
                lastImport = 0;
                markHistoryDirty();
                return;
            }
            RootAccess root = ctx.root(FEATURE_REGISTRATION);
            int n = HistoryImport.run(root, ctx.dataDir(), all, subjects, groupInfo, names, lidJidsToPhones(), allNames(),
                    log, ctx.storage().get("seededJid") + FunXmppServer.USER_SUFFIX, offset);
            ctx.log().info("whatsapp: history imported (" + n + " of " + total + " messages in " + all.size()
                    + " chats)");
            kickReplay(200); // For messages that were not in the old app when their receipts came.
            root.run(START_SERVICE, 15000L);
            KeyValueStore store = ctx.storage();
            if (!log.isEmpty()) {
                long newest = parseLong(store.get(CALLS_SYNCED));
                for (HistoryImport.Call call : log) {
                    newest = Math.max(newest, call.realSeconds);
                }
                store.put(CALLS_SYNCED, Long.toString(newest));
                ctx.log().info("whatsapp: call log synced (" + log.size() + " calls checked)");
            }
            if (announce && store.get("historyAnnounced") == null) {
                store.put("historyAnnounced", "1");
                ctx.notifyUser("WhatsApp: chat history ready",
                        "Recent chats were copied into WhatsApp. Open it again to see them.", PAIR_HELP_URL);
            }
        } catch (IOException ex) {
            ctx.log().warn("whatsapp: history import failed: " + ex.getMessage());
        } catch (RuntimeException ex) {
            ctx.log().warn("whatsapp: history import failed: " + ex);
        }
    }

    @Override
    public String countryCode() {
        return digits(context().settings().getString("cc"));
    }

    @Override
    public void log(String message) {
        context().log().info(message);
    }

    // ---- helpers --------------------------------------------------------------------------------------------

    static String digits(String s) {
        StringBuilder sb = new StringBuilder();
        if (s != null) {
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c >= '0' && c <= '9') {
                    sb.append(c);
                }
            }
        }
        return sb.toString();
    }

    private static long parseLong(String s) {
        try {
            return s == null ? 0 : Long.parseLong(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Keeps only the last 4 digits. */
    static String mask(String phone) {
        int keep = Math.min(4, phone.length());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < phone.length() - keep; i++) {
            sb.append('*');
        }
        return sb.append(phone.substring(phone.length() - keep)).toString();
    }
}
