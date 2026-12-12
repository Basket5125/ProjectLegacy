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

    private final SecureRandom random = new SecureRandom();
    private final LinkedList<String> pending = new LinkedList<String>();
    private volatile EngineHelper engine;
    private volatile FunXmppServer.Session session;
    private volatile long offset;
    private volatile boolean enabled;
    private Thread pairing;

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
        if (engine.legacyApk() == null) {
            ctx.log().warn("whatsapp: install the WhatsappLegacy app first; PLE runs its engine.");
        }
        engine.start();
        startPairingWatch(cc + number);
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
                String bridge = java.net.InetAddress.getByName("e1.whatsapp.net").getHostAddress();
                OldAppSetup.installChatRedirect(ctx.root(FEATURE_REGISTRATION), bridge, BRIDGE_PORT);
            } catch (IOException e) {
                ctx.log().warn("whatsapp: chat redirect failed: " + e.getMessage());
            }
        } else {
            ctx.log().warn("whatsapp: feature '" + FEATURE_REGISTRATION + "' is off; the old app stays unregistered.");
        }
        if (ctx.isFeatureEnabled(FEATURE_CLOCK)) {
            try {
                long nowSec = System.currentTimeMillis() / 1000;
                long chosen = OldAppSetup.withZoneCorrection(nowSec,
                        OldAppSetup.chooseOffset(nowSec, OldAppSetup.wholeWeeks(offset)));
                OldAppSetup.installClockShift(ctx.root(FEATURE_CLOCK), ctx.dataDir(), chosen);
                offset = chosen;
                store.put("clockOffset", Long.toString(chosen));
                ctx.log().info("whatsapp: clock shift active (" + chosen / OldAppSetup.DAY + " days)");
            } catch (IOException e) {
                ctx.log().warn("whatsapp: clock shift failed: " + e.getMessage());
            }
        } else {
            ctx.log().warn("whatsapp: feature '" + FEATURE_CLOCK + "' is off; WhatsApp 2.11 will report it expired.");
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
                        importHistory(e);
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
                            announced = context().notifyUser("WhatsApp 2.11: link code " + code,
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

    // ---- EngineHelper.Listener ------------------------------------------------------------------------------

    @Override
    public void onReady() {
        flushPending();
    }

    @Override
    public void onNewMessage(String json) {
        synchronized (pending) {
            pending.add(json);
            while (pending.size() > MAX_QUEUED) {
                pending.removeFirst();
            }
        }
        flushPending();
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
                return; // Session gone; keep the message for the next one.
            }
            synchronized (pending) {
                pending.remove(json);
            }
        }
    }

    private void deliver(FunXmppServer.Session s, String json) throws IOException {
        Object m = Json.parse(json);
        String chat = Json.string(m, "chat");
        String sender = Json.string(m, "sender");
        String jid = chat != null ? chat : sender;
        String id = Json.string(m, "id");
        if (jid == null || id == null || !jid.endsWith(FunXmppServer.USER_SUFFIX)) {
            return; // Groups, status broadcasts and LID-only chats are phase 2.
        }
        long ts = Json.number(m, "ts");
        long seconds = ts > 100000000000L ? ts / 1000 : ts > 0 ? ts : System.currentTimeMillis() / 1000;
        if (Json.bool(m, "mine")) {
            return; // Sent from the main phone; the old app has no way to show it as its own yet.
        }
        String text = Json.string(m, "text");
        if (text == null || text.length() == 0) {
            text = "[media: open WhatsApp on your main phone]";
        }
        s.deliverText(id, jid, Json.string(m, "pushName"), text, seconds);
    }

    // ---- FunXmppServer.Backend ------------------------------------------------------------------------------

    @Override
    public byte[] password(String user) {
        KeyValueStore store = context().storage();
        String pw = store.get("password");
        return pw != null && user.equals(store.get("seededJid")) ? B64.decode(pw) : null;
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
    public void storeResumeNonce(byte[] nonce) {
        context().storage().put("resumeNonce", B64.encode(nonce));
    }

    @Override
    public void sessionStarted(FunXmppServer.Session s) {
        session = s;
        activity(true);
        flushPending();
    }

    @Override
    public void sessionEnded(FunXmppServer.Session s) {
        if (session == s) {
            session = null;
            activity(false);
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
    public void sendText(String jid, String text) throws IOException {
        EngineHelper e = engine;
        if (e == null) {
            throw new IOException("engine helper not running");
        }
        e.call("/send", "{\"chat\":" + Json.quote(jid) + ",\"text\":" + Json.quote(text) + "}");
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
                byte[] full = e.callBytes("/avatar?jid=" + java.net.URLEncoder.encode(user + FunXmppServer.USER_SUFFIX,
                        "UTF-8"));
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

    /** Copies recent one-to-one history from the linked device into the old app's database (once). */
    private void importHistory(EngineHelper e) {
        TweakContext ctx = context();
        if (!ctx.isFeatureEnabled(FEATURE_REGISTRATION)) {
            return;
        }
        try {
            Object chats = Json.parse(e.call("/chats", null));
            java.util.Map<String, List<HistoryImport.Msg>> all =
                    new java.util.LinkedHashMap<String, List<HistoryImport.Msg>>();
            int total = 0;
            if (chats instanceof List) {
                for (Object c : (List<?>) chats) {
                    String jid = Json.string(c, "jid");
                    if (jid == null || !jid.endsWith(FunXmppServer.USER_SUFFIX)) {
                        continue;
                    }
                    Object msgs = Json.parse(e.call("/messages?chat=" + java.net.URLEncoder.encode(jid, "UTF-8"), null));
                    List<HistoryImport.Msg> list = new ArrayList<HistoryImport.Msg>();
                    if (msgs instanceof List) {
                        for (Object m : (List<?>) msgs) {
                            String text = m instanceof java.util.Map ? HistoryImport.textOf((java.util.Map<?, ?>) m) : null;
                            String id = Json.string(m, "id");
                            long ts = Json.number(m, "ts");
                            if (text != null && id != null && ts > 0) {
                                list.add(new HistoryImport.Msg(id, Json.bool(m, "mine"), text, ts));
                            }
                        }
                    }
                    java.util.Collections.sort(list, new java.util.Comparator<HistoryImport.Msg>() {
                        @Override
                        public int compare(HistoryImport.Msg a, HistoryImport.Msg b) {
                            return a.realSeconds < b.realSeconds ? -1 : a.realSeconds == b.realSeconds ? 0 : 1;
                        }
                    });
                    if (!list.isEmpty()) {
                        all.put(jid, list);
                        total += list.size();
                    }
                }
            }
            int n = HistoryImport.run(ctx.root(FEATURE_REGISTRATION), ctx.dataDir(), all, offset);
            ctx.log().info("whatsapp: history imported (" + n + " of " + total + " messages in " + all.size()
                    + " chats); reopen WhatsApp");
            ctx.notifyUser("WhatsApp 2.11: chat history ready",
                    "Recent chats were copied into WhatsApp 2.11. Open it again to see them.", PAIR_HELP_URL);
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
