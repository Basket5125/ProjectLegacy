package net.ple.tweaks.tlsfix;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.RootAccess;
import net.ple.sdk.TweakContext;
import net.ple.tweaks.zygote.SystemPart;

/**
 * Gives Android itself TLS 1.3 and today's root certificates (ADR-0022). How it works is in README.md.
 * Versions before 0.3.0 sent the connections of selected apps through PLE instead (ADR-0016).
 */
public final class TlsFixTweak extends AbstractTweak {
    private static final String FEATURE = "system-tls";
    private static final String CONFIG = "/system/etc/ple-tls.conf";
    private static final String LIBRARY = "/system/lib/libple_tls.so";
    private static final String HELP = "https://github.com/Basket5125/ple-official/blob/main/docs/tlsfix.md";
    /** PLE has TLS of its own. Google's services do too, and the accounts on the phone depend on them. */
    private static final String NEVER = "net.ple.manager\nsystem_server\nandroid\ncom.google.android.gms\n"
            + "com.google.android.gsf\ncom.google.android.gsf.login\ncom.android.vending\n";
    /** Turning on and off must not overlap. */
    private static final Object LOCK = new Object();

    private volatile boolean on;

    /** http://tls.ple.test tells a browser whether the phone is ready. */
    @Override
    public void onLoad(TweakContext ctx) throws Exception {
        super.onLoad(ctx);
        ctx.router().get("tls.ple.test", "/", new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                boolean runs = new File("/dev/.ple-zygote.tls").exists();
                return Response.bytes(200, "text/html; charset=utf-8", ("<!DOCTYPE html><meta name=viewport "
                        + "content='width=device-width'><title>TLS check</title><body style='font:18px sans-serif;margin:24px'>"
                        + (runs ? "Android uses TLS 1.3." : "Not yet: restart the phone once.")).getBytes("UTF-8"));
            }
        });
    }

    @Override
    public void onEnable() throws Exception {
        super.onEnable();
        final TweakContext ctx = context();
        final RootAccess root = ctx.root(FEATURE);
        if (root == null) {
            ctx.log().warn("the feature is off or there is no root: Android keeps its own TLS");
            return;
        }
        on = true;
        new Thread("ple-tlsfix") {
            @Override
            public void run() {
                synchronized (LOCK) {
                    if (on) {
                        try {
                            install(ctx, root);
                        } catch (Exception e) {
                            ctx.log().error("not installed: " + e.getMessage(), e);
                        }
                    }
                }
            }
        }.start();
    }

    private static Certificates certificates(TweakContext ctx, RootAccess root, SystemPart system) {
        return new Certificates(system, root, ctx.dataDir(), new File(Certificates.DIRECTORY));
    }

    private void install(TweakContext ctx, RootAccess root) throws Exception {
        final SystemPart system = new SystemPart(root, ctx.dataDir());
        int added = certificates(ctx, root, system).install(asset("cacerts"));
        ctx.log().info("root certificates: " + (added == 0 ? "up to date" : added + " added"));
        String abi = root.run("getprop ro.product.cpu.abi", 20000L).stdout.trim();
        abi = abi.startsWith("x86") ? "x86" : abi.startsWith("armeabi-v7") ? "armeabi-v7a" : abi;
        final byte[] library = SystemPart.bytes(asset(abi + "/libple_tls.so"));
        final String config = config(ctx.settings().getString("except"));
        boolean restart = system.install("tls", SystemPart.bytes(asset(abi + "/libP.so")),
                SystemPart.bytes(asset("ple-tls.jar")), "net.ple.tls.SelfTest", new SystemPart.Step() {
            @Override
            public void run() throws IOException {
                system.write(LIBRARY, library);
                system.write(CONFIG, config.getBytes("UTF-8"));
            }
        });
        ctx.log().info(restart ? "installed: restart the phone once" : "ready");
        if (restart) {
            ctx.notifyUser("TLS 1.3 is installed", "Restart the phone once. After that, apps connect with it directly.", HELP);
        }
    }

    static String config(String apps) {
        StringBuilder s = new StringBuilder(NEVER);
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
        final TweakContext ctx = context();
        RootAccess root = ctx == null ? null : ctx.root(FEATURE);
        if (root != null) {
            synchronized (LOCK) {
                try {
                    final SystemPart system = new SystemPart(root, ctx.dataDir());
                    system.remove("tls", new SystemPart.Step() {
                        @Override
                        public void run() throws IOException {
                            system.delete(CONFIG);
                            system.delete(LIBRARY);
                        }
                    });
                    certificates(ctx, root, system).remove();
                    ctx.log().info("the phone's own TLS and certificates are back");
                } catch (IOException e) {
                    ctx.log().error("not taken out: " + e.getMessage(), e);
                }
            }
        }
        super.onDisable();
    }

    private static InputStream asset(String name) throws IOException {
        java.net.URL url = TlsFixTweak.class.getClassLoader().getResource("assets/" + name);
        if (url == null) {
            throw new IOException("missing in the package: assets/" + name);
        }
        java.net.URLConnection c = url.openConnection();
        c.setUseCaches(false); // Or, after an update, Android gives the file of the version before.
        return c.getInputStream();
    }
}
