package net.ple.manager;

import android.annotation.TargetApi;
import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.security.KeyChain;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import net.ple.engine.client.EngineClient;

/**
 * User-side steps of the non-root mode that only an Activity can start (ADR-0014): the VPN consent dialog and the
 * KeyChain certificate installer. Shared by the setup wizard and the System screen.
 */
final class SetupActions {

    private SetupActions() {
    }

    /**
     * Shows Android's VPN consent dialog. Returns {@code false} when consent was already given (no dialog shown)
     * or the platform has no VpnService (API &lt; 14).
     */
    static boolean requestVpnConsent(Activity a, int requestCode) {
        if (Build.VERSION.SDK_INT < 14) {
            return false;
        }
        return VpnConsent.request(a, requestCode);
    }

    /**
     * Exports the device CA (public certificate only) and opens Android's certificate installer with it (API 14+).
     * {@code done} gets {@code ok} once the installer was started, {@code error} with a readable message otherwise.
     */
    static void installCertificate(final Activity a, EngineClient engine, final EngineClient.Result<Void> done) {
        engine.exportCaCertificate(new EngineClient.Result<String>() {
            @Override
            public void ok(String path) {
                try {
                    byte[] cert = readSmall(new File(path));
                    if (Build.VERSION.SDK_INT >= 14) {
                        KeyChainInstall.start(a, cert);
                    }
                    done.ok(null);
                } catch (IOException e) {
                    done.error(e.toString());
                }
            }

            @Override
            public void error(String message) {
                done.error(message);
            }
        });
    }

    private static byte[] readSmall(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[(int) Math.min(f.length(), 64 * 1024)];
            int n = 0;
            int r;
            while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) {
                n += r;
            }
            return buf;
        } finally {
            in.close();
        }
    }

    /** VpnService exists from API 14; isolated so older devices never load it. */
    @TargetApi(14)
    private static final class VpnConsent {
        static boolean request(Activity a, int requestCode) {
            try {
                Intent i = android.net.VpnService.prepare(a);
                if (i == null) {
                    return false;
                }
                a.startActivityForResult(i, requestCode);
            } catch (RuntimeException e) {
                // Some ROMs drop the system's VPN dialog (ActivityNotFoundException) or fail inside prepare (NPE).
                Ui.toast(a, a.getString(R.string.vpn_dialog_missing));
            }
            return true;
        }
    }

    /** KeyChain exists from API 14; isolated so older devices never load these references. */
    @TargetApi(14)
    private static final class KeyChainInstall {
        static void start(Activity a, byte[] cert) {
            Intent i = KeyChain.createInstallIntent();
            i.putExtra(KeyChain.EXTRA_CERTIFICATE, cert);
            i.putExtra(KeyChain.EXTRA_NAME, "PLE device CA");
            a.startActivity(i);
        }
    }
}
