package net.ple.tweaks.geckowebview;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.RootAccess;
import net.ple.sdk.TweakContext;
import net.ple.tweaks.zygote.SystemPart;

/** Puts GeckoView in the place of Android's WebView. How it works is in README.md. */
public final class GeckoWebViewTweak extends AbstractTweak {
    private static final String FEATURE = "system-webview";
    private static final String CONFIG = "/system/etc/ple-webview.conf";
    private static final String GPU = "/system/etc/ple-webview.gpu";
    private static final String HELP = "https://github.com/Basket5125/ple-official/blob/main/docs/gecko-webview.md";
    /**
     * Apps with pages that a tweak of PLE makes for the old WebView. The engine is an app of its own, and PLE answers
     * only the tweak's app, so Gecko would open the real site in their place.
     */
    private static final String[] PAGES_FROM_PLE = {"co.vine.android", "com.accuweather.android",
        "com.sec.android.widgetapp.ap.hero.accuweather", "com.roblox.client"};
    /** Turning on and off must not overlap. */
    private static final Object LOCK = new Object();

    /** http://webview.ple.test, opened in any app, tells which engine that app has. */
    private static final String CHECK_PAGE = "<!DOCTYPE html><meta charset=utf-8><meta name=viewport content='width=device-width'>"
            + "<title>WebView check</title><body style='font:18px sans-serif;margin:24px'><h2 id=e></h2><p id=u></p><script>"
            + "var u=navigator.userAgent;document.getElementById('e').textContent=/Gecko\\/\\d/.test(u)?"
            + "'This app uses Gecko':'This app uses the old WebView';document.getElementById('u').textContent=u</script>";

    private volatile boolean on;

    @Override
    public void onLoad(TweakContext ctx) throws Exception {
        super.onLoad(ctx);
        ctx.router().get("webview.ple.test", "/", new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                return Response.bytes(200, "text/html; charset=utf-8", CHECK_PAGE.getBytes("UTF-8"));
            }
        });
    }

    @Override
    public void onEnable() throws Exception {
        super.onEnable();
        final TweakContext ctx = context();
        final RootAccess root = ctx.root(FEATURE);
        if (root == null) {
            ctx.log().warn("the feature is off or there is no root: apps keep the phone's WebView");
            return;
        }
        on = true;
        new Thread("ple-gecko-webview") {
            @Override
            public void run() {
                synchronized (LOCK) {
                    if (on) {
                        try {
                            install(ctx, root);
                        } catch (Exception e) {
                            if (!on) {
                                return;
                            }
                            ctx.log().error("not installed: " + e.getMessage(), e);
                        }
                    }
                }
            }
        }.start();
    }

    private void install(TweakContext ctx, RootAccess root) throws Exception {
        String abi = root.run("getprop ro.product.cpu.abi", 20000L).stdout.trim();
        abi = abi.startsWith("x86") ? "x86" : abi.startsWith("armeabi-v7") ? "armeabi-v7a" : abi;
        Properties p = new Properties();
        InputStream in = asset("engine.properties");
        try {
            p.load(in);
        } finally {
            in.close();
        }
        new EngineApp(ctx, root, p, abi, new EngineApp.Stop() {
            @Override
            public boolean stopped() {
                return !on;
            }
        }).ensure();
        if (!on) {
            return;
        }
        final SystemPart system = new SystemPart(root, ctx.dataDir());
        final String config = config(ctx.settings().getString("mode"), ctx.settings().getString("apps"));
        final boolean gpu = ctx.settings().getBoolean("gpu");
        boolean restart = system.install("webview", SystemPart.bytes(asset(abi + "/libP.so")),
                SystemPart.bytes(asset("ple-webview.jar")), null, new SystemPart.Step() {
            @Override
            public void run() throws IOException {
                system.write(CONFIG, config.getBytes("UTF-8"));
                if (gpu) {
                    system.write(GPU, new byte[] {'1', '\n'});
                } else {
                    system.delete(GPU);
                }
            }
        });
        ctx.log().info(restart ? "installed: restart the phone once" : "ready");
        if (restart) {
            ctx.notifyUser("Gecko WebView is installed", "Restart the phone once. After that, apps show web pages with Gecko.", HELP);
        }
    }

    static String config(String mode, String apps) {
        boolean listed = "Only the listed apps".equals(mode);
        StringBuilder s = new StringBuilder(listed ? "listed\n" : "all\n");
        for (String a : listed ? new String[0] : PAGES_FROM_PLE) {
            s.append(a).append('\n');
        }
        for (String a : (apps == null ? "" : apps).split("[,;\\s]+")) {
            if (a.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")) {
                s.append(a).append('\n');
            }
        }
        return s.toString();
    }

    @Override
    public void onDisable() throws Exception {
        on = false;
        TweakContext ctx = context();
        RootAccess root = ctx == null ? null : ctx.root(FEATURE);
        if (root != null) {
            synchronized (LOCK) {
                try {
                    final SystemPart system = new SystemPart(root, ctx.dataDir());
                    system.remove("webview", new SystemPart.Step() {
                        @Override
                        public void run() throws IOException {
                            system.delete(CONFIG);
                            system.delete(GPU);
                        }
                    });
                    ctx.log().info("the phone's own WebView is back");
                } catch (IOException e) {
                    ctx.log().error("not taken out: " + e.getMessage(), e);
                }
            }
        }
        super.onDisable();
    }

    private static InputStream asset(String name) throws IOException {
        java.net.URL url = GeckoWebViewTweak.class.getClassLoader().getResource("assets/" + name);
        if (url == null) {
            throw new IOException("missing in the package: assets/" + name);
        }
        java.net.URLConnection c = url.openConnection();
        c.setUseCaches(false); // Or, after an update, Android gives the file of the version before.
        return c.getInputStream();
    }
}
