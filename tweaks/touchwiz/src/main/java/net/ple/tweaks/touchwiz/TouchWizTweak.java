package net.ple.tweaks.touchwiz;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.KeyValueStore;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.RootAccess;
import net.ple.sdk.TweakContext;
import net.ple.tweaks.zygote.SystemPart;

/**
 * Turns off what TouchWiz does not need. Everything changed is written down first (storage: {@code off} for apps,
 * {@code was.*} for settings) and put back in {@link #onDisable}. What the user changes meanwhile wins.
 */
public final class TouchWizTweak extends AbstractTweak {
    private static final String FEATURE = "touchwiz";
    private static final String HELP = "https://github.com/Basket5125/ple-official/blob/main/docs/touchwiz.md";
    private static final long TIMEOUT = 90000L;
    /** Values of PackageManager. */
    private static final int DEFAULT = 0;
    private static final int ON = 1;
    private static final int OFF = 2;
    /** As when the user turns an app off, so that Android's app list can turn it on. */
    private static final int OFF_BY_USER = 3;
    private static final String[] ANIMATIONS = {"window_animation_scale", "transition_animation_scale", "animator_duration_scale"};
    /** Turning on and off must not overlap. Equal interned strings are one object, also after an update of the tweak. */
    private static final Object LOCK = "net.ple.touchwiz".intern();

    private volatile boolean on;
    private TweakContext ctx;
    private RootAccess root;
    private File jar;

    @Override
    public void onLoad(TweakContext context) throws Exception {
        super.onLoad(context);
        // A tweak has to have a host. It also tells which apps are off.
        final KeyValueStore storage = context.storage();
        context.router().get("touchwiz.ple.test", "/", new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                String off = storage.get("off");
                return Response.bytes(200, "text/plain; charset=utf-8", ("Turned off by TouchWiz Debloat:\n"
                        + (off == null ? "" : off.replace(' ', '\n')) + "\n").getBytes("UTF-8"));
            }
        });
    }

    @Override
    public void onEnable() throws Exception {
        super.onEnable();
        if (!prepare()) {
            ctx.log().warn("the feature is off or there is no root: TouchWiz stays as it is");
            return;
        }
        on = true;
        new Thread("ple-touchwiz") {
            @Override
            public void run() {
                synchronized (LOCK) {
                    try {
                        if (on) {
                            apply();
                        }
                    } catch (Exception e) {
                        ctx.log().error("not finished: " + e.getMessage(), e);
                    }
                }
            }
        }.start();
    }

    private boolean prepare() {
        ctx = context();
        root = ctx == null ? null : ctx.root(FEATURE);
        return root != null;
    }

    private String run(String command) throws IOException {
        RootAccess.Result r = root.run(command, TIMEOUT);
        return r.stdout == null ? "" : r.stdout;
    }

    private String phone(String arguments) throws IOException {
        if (jar == null) {
            File f = new File(ctx.dataDir(), "phone.jar");
            FileOutputStream out = new FileOutputStream(f);
            try {
                out.write(SystemPart.bytes(asset("ple-touchwiz.jar")));
            } finally {
                out.close();
            }
            jar = f;
        }
        RootAccess.Result r = root.run("CLASSPATH='" + jar + "' app_process /system/bin net.ple.hook.touchwiz.Phone "
                + arguments, TIMEOUT);
        if (r.stderr != null && r.stderr.trim().length() > 0) {
            ctx.log().warn(r.stderr.trim());
        }
        return r.stdout == null ? "" : r.stdout;
    }

    private void apply() throws IOException {
        if (run("getprop ro.product.manufacturer").trim().toLowerCase(java.util.Locale.ROOT).indexOf("samsung") < 0
                || !run("ls /system/framework").matches("(?s).*\\b(touchwiz|twframework|sec_feature)\\.jar\\b.*")) {
            ctx.log().warn("this phone does not run TouchWiz, so there is nothing to do");
            return;
        }
        apps();
        quickHome(ctx.settings().getBoolean("home"));
        animations(ctx.settings().getString("animations"));
        alarms(ctx.settings().getBoolean("alarms"));
    }

    private void apps() throws IOException {
        KeyValueStore storage = ctx.storage();
        Set<String> mine = Apps.words(storage.get("off"));
        Set<String> turnedOnByUser = Apps.words(storage.get("user"));
        Set<String> wanted = new LinkedHashSet<String>();
        for (Map.Entry<String, String[]> g : Apps.GROUPS.entrySet()) {
            if (ctx.settings().getBoolean(g.getKey())) {
                wanted.addAll(java.util.Arrays.asList(g.getValue()));
            }
        }
        Set<String> keep = Apps.words(ctx.settings().getString("keep"));
        keep.addAll(Apps.widgets(run("dumpsys appwidget")));
        // What is off already cannot have been opened since.
        Set<String> opened = Apps.opened(run("dumpsys usagestats"));

        Set<String> all = new LinkedHashSet<String>(wanted);
        all.addAll(mine);
        Map<String, Integer> states = Apps.states(phone("state " + Apps.join(all)));
        Set<String> off = new LinkedHashSet<String>();
        Set<String> parts = new LinkedHashSet<String>();
        Set<String> left = new LinkedHashSet<String>();
        for (String name : wanted) {
            Integer state = states.get(name);
            if (state == null || state != DEFAULT && state != ON) {
                continue; // Not on this phone, or off already.
            }
            String pkg = Apps.packageOf(name);
            boolean part = !pkg.equals(name);
            if (mine.contains(name)) {
                turnedOnByUser.add(name);
                mine.remove(name);
            }
            if (turnedOnByUser.contains(name) || keep.contains(pkg) || !part && opened.contains(pkg)) {
                left.add(name);
            } else {
                (part ? parts : off).add(name);
            }
        }
        Set<String> back = new LinkedHashSet<String>(mine);
        back.removeAll(wanted);
        for (String name : mine) {
            if (keep.contains(Apps.packageOf(name))) {
                back.add(name);
            }
        }
        storage.put("user", Apps.join(turnedOnByUser));
        // Written down before it happens, so that nothing stays off unnoticed when the phone goes down in between.
        mine.addAll(off);
        mine.addAll(parts);
        storage.put("off", Apps.join(mine));
        if (!off.isEmpty()) {
            phone("set " + OFF_BY_USER + " " + Apps.join(off));
        }
        if (!parts.isEmpty()) {
            phone("set " + OFF + " " + Apps.join(parts));
        }
        turnOn(back, states);
        mine.removeAll(back);
        storage.put("off", Apps.join(mine));
        ctx.log().info("turned off now: " + (off.size() + parts.size()) + ", in all: " + mine.size()
                + (left.isEmpty() ? "" : "; left alone because you use them: " + Apps.join(left)));
    }

    /** Only what is still off: an app that the user turned on has its own state. */
    private void turnOn(Set<String> names, Map<String, Integer> states) throws IOException {
        Set<String> on = new LinkedHashSet<String>();
        for (String name : names) {
            Integer state = states.get(name);
            if (state != null && (state == OFF || state == OFF_BY_USER)) {
                on.add(name);
            }
        }
        if (!on.isEmpty()) {
            phone("set " + DEFAULT + " " + Apps.join(on));
        }
    }

    private void quickHome(boolean quick) throws IOException {
        if (quick) {
            change("system", "double_tab_launch", "0", "1");
        } else {
            restore("system", "double_tab_launch");
        }
    }

    private void animations(String choice) throws IOException {
        for (String key : ANIMATIONS) {
            restore("global", key);
            if ("None".equals(choice)) {
                change("global", key, "0.0", "1.0");
            } else if ("Twice as fast".equals(choice)) {
                change("global", key, "0.5", "1.0");
            }
        }
    }

    /** {@code usual} is what Android takes when the setting was never made. */
    private void change(String table, String key, String value, String usual) throws IOException {
        KeyValueStore storage = ctx.storage();
        if (storage.get("was." + key) != null) {
            return; // Done before. If it is different now, the user wanted so.
        }
        RootAccess.Result r = root.run("settings get " + table + " " + key, TIMEOUT);
        if (r.exitCode != 0 || r.stdout == null || r.stdout.trim().length() == 0) {
            ctx.log().info(key + " cannot be changed on this Android version"); // No "settings" on 4.1.
            return;
        }
        String was = r.stdout.trim().equals("null") ? usual : r.stdout.trim();
        try {
            if (Float.parseFloat(was) <= Float.parseFloat(value)) {
                return;
            }
        } catch (NumberFormatException e) {
            return;
        }
        storage.put("was." + key, was);
        storage.put("is." + key, value);
        run("settings put " + table + " " + key + " " + value);
    }

    private void restore(String table, String key) throws IOException {
        KeyValueStore storage = ctx.storage();
        String was = storage.get("was." + key);
        if (was == null) {
            return;
        }
        if (run("settings get " + table + " " + key).trim().equals(storage.get("is." + key)) && was.matches("[0-9.]+")) {
            run("settings put " + table + " " + key + " " + was);
        }
        storage.remove("was." + key);
        storage.remove("is." + key);
    }

    private void alarms(boolean group) throws IOException {
        SystemPart system = new SystemPart(root, ctx.dataDir());
        if (!group) {
            takeOut(system);
            return;
        }
        String abi = run("getprop ro.product.cpu.abi").trim().startsWith("x86") ? "x86" : "armeabi-v7a";
        boolean restart = system.install("touchwiz", SystemPart.bytes(asset(abi + "/libP.so")),
                SystemPart.bytes(asset("ple-touchwiz.jar")), null, new SystemPart.Step() {
            @Override
            public void run() {
            }
        });
        if (restart) {
            ctx.log().info("restart the phone once, so that apps share their wake-ups");
            ctx.notifyUser("TouchWiz Debloat is on", "Restart the phone once, so that apps also wake it less often.", HELP);
        }
    }

    private static void takeOut(SystemPart system) throws IOException {
        if (system.exists("/system/framework/ple-touchwiz.jar")) {
            system.remove("touchwiz", new SystemPart.Step() {
                @Override
                public void run() {
                }
            });
        }
    }

    @Override
    public void onDisable() throws Exception {
        on = false;
        if (prepare()) {
            synchronized (LOCK) {
                try {
                    Set<String> mine = Apps.words(ctx.storage().get("off"));
                    if (!mine.isEmpty()) {
                        turnOn(mine, Apps.states(phone("state " + Apps.join(mine))));
                        ctx.storage().remove("off");
                    }
                    quickHome(false);
                    animations(null);
                    takeOut(new SystemPart(root, ctx.dataDir()));
                    ctx.log().info("TouchWiz is as it was");
                } catch (IOException e) {
                    ctx.log().error("not everything was put back: " + e.getMessage(), e);
                }
            }
        }
        super.onDisable();
    }

    private static InputStream asset(String name) throws IOException {
        java.net.URL url = TouchWizTweak.class.getClassLoader().getResource("assets/" + name);
        if (url == null) {
            throw new IOException("missing in the package: assets/" + name);
        }
        java.net.URLConnection c = url.openConnection();
        c.setUseCaches(false); // Or, after an update, Android gives the file of the version before.
        return c.getInputStream();
    }
}
