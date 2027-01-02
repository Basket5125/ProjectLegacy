package net.ple.tweaks.ytfix;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import net.ple.sdk.AbstractTweak;
import net.ple.sdk.RootAccess;
import net.ple.sdk.TweakContext;

/**
 * Gives the YouTube app a new backend that runs inside the app, so it talks to today's servers itself and nothing goes
 * through PLE. This class only puts the code there; what it does is in {@code app/} and in YouTube (GData) Revival.
 */
public final class YouTubeFixTweak extends AbstractTweak {
    private static final String FEATURE = "app";
    private static final String DIR = "/data/local/ple";
    private static final String JAR = DIR + "/youtube-fix.jar";
    /** The switches, for the code inside the app. */
    private static final String CONF = DIR + "/youtube-fix.conf";
    /** Where the app keeps the compiled copy of the jar. */
    private static final String COMPILED = "/data/data/" + AppCode.PACKAGE + "/youtube-fix.dex";

    @Override
    public void onEnable() {
        Thread t = new Thread("youtube-fix") {
            @Override
            public void run() {
                change(true);
            }
        };
        t.setDaemon(true);
        t.start();
    }

    @Override
    public void onDisable() throws Exception {
        change(false);
        super.onDisable();
    }

    private synchronized void change(boolean on) {
        TweakContext ctx = context();
        RootAccess root = ctx.root(FEATURE);
        String apk = ctx.installedPackagePath(AppCode.PACKAGE);
        if (root == null) {
            ctx.log().warn("this tweak needs root");
            return;
        }
        try {
            if (apk == null) {
                ctx.log().info("the YouTube app is not installed");
            } else {
                File code = new File("/data/dalvik-cache/" + apk.substring(1).replace('/', '@') + "@classes.dex");
                boolean jar = on && put(ctx, root, JAR, jar());
                boolean conf = on && put(ctx, root, CONF,
                        ("ryd_enabled=" + ctx.settings().getBoolean("ryd_enabled") + "\n").getBytes("UTF-8"));
                if (AppCode.set(root, ctx.dataDir(), code, on) || jar || conf) {
                    ctx.log().info(on ? "the app has the new backend" : "the app is as it was");
                }
            }
            if (!on) {
                run(root, "rm -f " + JAR + " " + CONF + " " + COMPILED + "; rmdir " + DIR + " 2>/dev/null; true");
            }
        } catch (IOException e) {
            ctx.log().error(e.getMessage(), e);
            if (on) {
                ctx.notifyUser("YouTubeFix", "Not done: " + e.getMessage(),
                        "https://github.com/Basket5125/ple-official/blob/main/docs/youtube-fix.md");
            }
        }
    }

    private static byte[] jar() throws IOException {
        java.net.URL url = YouTubeFixTweak.class.getClassLoader().getResource("assets/youtube-fix.jar");
        if (url == null) {
            throw new IOException("the package is not complete");
        }
        java.net.URLConnection c = url.openConnection();
        c.setUseCaches(false); // Or, after an update, Android gives the file of the version before.
        return all(c.getInputStream());
    }

    /** Stops the app when the file was not there like this, so that it starts with the new one. */
    private static boolean put(TweakContext ctx, RootAccess root, String path, byte[] bytes) throws IOException {
        File there = new File(path);
        if (there.length() == bytes.length && Arrays.equals(all(new FileInputStream(there)), bytes)) {
            return false;
        }
        File mine = new File(ctx.dataDir(), there.getName());
        FileOutputStream out = new FileOutputStream(mine);
        try {
            out.write(bytes);
        } finally {
            out.close();
        }
        try {
            run(root, "mkdir -p " + DIR + " && chmod 755 " + DIR + " && am force-stop " + AppCode.PACKAGE + "; cat '"
                    + mine.getPath() + "' > " + path + " && chmod 644 " + path);
        } finally {
            mine.delete();
        }
        return true;
    }

    private static void run(RootAccess root, String command) throws IOException {
        RootAccess.Result r = root.run("(" + command + ")", 60000L);
        if (r.exitCode != 0) {
            throw new IOException("exit " + r.exitCode + " " + r.stderr);
        }
    }

    private static byte[] all(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[65536];
            for (int n = in.read(b); n >= 0; n = in.read(b)) {
                out.write(b, 0, n);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }
}
