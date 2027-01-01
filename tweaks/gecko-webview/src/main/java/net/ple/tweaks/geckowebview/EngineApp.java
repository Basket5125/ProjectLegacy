package net.ple.tweaks.geckowebview;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Properties;
import net.ple.sdk.RootAccess;
import net.ple.sdk.TweakContext;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;

/**
 * The app with the engine. It is too big for a tweak package, so it is taken from the phone's Download folder or from
 * the address in engine.properties, and used only when its SHA-256 is the one named there.
 */
final class EngineApp {
    static final String PACKAGE = "net.ple.webview";
    private static final String READY = "/data/local/tmp/ple-webview-engine.apk";
    private static final String RESULT = "/data/local/tmp/ple-webview-engine.txt";

    private static final String[] PLACES = {"/sdcard/Download/", "/storage/sdcard0/Download/",
        "/storage/emulated/legacy/Download/", "/data/local/tmp/"};

    /** Tells that the user has turned the tweak off while it was still installing. */
    interface Stop {
        boolean stopped();
    }

    private final Stop stop;
    private final TweakContext ctx;
    private final RootAccess root;
    private final String name;
    private final String url;
    private final String sum;
    private final String version;

    EngineApp(TweakContext ctx, RootAccess root, Properties p, String abi, Stop stop) throws IOException {
        this.ctx = ctx;
        this.stop = stop;
        this.root = root;
        version = p.getProperty("version");
        name = p.getProperty(abi + ".name");
        url = p.getProperty(abi + ".url");
        sum = p.getProperty(abi + ".sha256");
        if (name == null || sum == null) {
            throw new IOException("there is no engine for this phone's processor (" + abi + ")");
        }
    }

    private boolean installed() throws IOException {
        RootAccess.Result r = root.run("dumpsys package " + PACKAGE, 30000L);
        return r.stdout != null && (r.stdout.replaceAll("\\s+", " ") + " ").contains("versionCode=" + version + " ");
    }

    /** Installs the engine when it is not there. Takes minutes. */
    void ensure() throws IOException, InterruptedException {
        if (installed()) {
            return;
        }
        File apk = new File(ctx.dataDir(), name);
        try {
            if (!sum.equals(sum(apk)) && !fromDownloads(apk)) {
                download(apk);
            }
            ctx.log().info("installing the engine, this takes a minute or two");
            check(root.run("cat '" + apk + "' > " + READY + " && chmod 644 " + READY, 120000L));
            // In the background, so that PLE's other root commands do not have to wait.
            check(root.run("rm " + RESULT + " 2>/dev/null; (pm install -r " + READY + " > " + RESULT + " 2>&1; echo finished >> "
                    + RESULT + ") > /dev/null 2>&1 &", 20000L));
            String result = "";
            for (int i = 0; i < 200 && !result.contains("finished"); i++) {
                goOn();
                Thread.sleep(3000);
                result = String.valueOf(root.run("cat " + RESULT, 20000L).stdout);
            }
            root.run("rm " + READY + " " + RESULT, 20000L);
            if (!result.contains("Success")) {
                throw new IOException("Android did not install the engine: " + result.trim());
            }
        } finally {
            apk.delete();
        }
    }

    private void goOn() throws IOException {
        if (stop.stopped()) {
            throw new IOException("turned off");
        }
    }

    private static void check(RootAccess.Result r) throws IOException {
        if (r.exitCode != 0) {
            throw new IOException("no space for the engine? " + r.stderr);
        }
    }

    private boolean fromDownloads(File apk) throws IOException {
        for (String dir : PLACES) {
            RootAccess.Result r = root.run("ls " + dir + name + " > /dev/null 2>&1 && cat " + dir + name + " > '" + apk
                    + "' && chmod 666 '" + apk + "'", 120000L);
            if (r.exitCode == 0) {
                if (sum.equals(sum(apk))) {
                    return true;
                }
                ctx.log().warn(dir + name + " is another version or damaged");
            }
        }
        return false;
    }

    private void download(File apk) throws IOException {
        ctx.log().info("downloading the engine (" + name + ")");
        UpstreamResponse r = ctx.upstream().execute(UpstreamRequest.get(url));
        try {
            if (r.statusCode() != 200) {
                throw new IOException("the engine is not at " + url + " (answer " + r.statusCode() + "). You can also put "
                        + name + " into the phone's Download folder and turn the tweak on again");
            }
            InputStream in = r.body();
            FileOutputStream out = new FileOutputStream(apk);
            try {
                byte[] buffer = new byte[32768];
                long all = 0;
                long told = 0;
                for (int n; (n = in.read(buffer)) > 0;) {
                    goOn();
                    out.write(buffer, 0, n);
                    all += n;
                    if (all - told > 10L << 20) {
                        told = all;
                        ctx.log().info("downloaded " + (all >> 20) + " MB");
                    }
                }
            } finally {
                out.close();
            }
        } finally {
            r.close();
        }
        if (!sum.equals(sum(apk))) {
            throw new IOException("the downloaded engine is damaged");
        }
    }

    static String sum(File f) throws IOException {
        if (!f.exists()) {
            return "";
        }
        try {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            InputStream in = new FileInputStream(f);
            try {
                byte[] buffer = new byte[65536];
                for (int n; (n = in.read(buffer)) > 0;) {
                    d.update(buffer, 0, n);
                }
            } finally {
                in.close();
            }
            StringBuilder s = new StringBuilder();
            for (byte b : d.digest()) {
                s.append(Character.forDigit(b >> 4 & 15, 16)).append(Character.forDigit(b & 15, 16));
            }
            return s.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("no SHA-256");
        }
    }
}
