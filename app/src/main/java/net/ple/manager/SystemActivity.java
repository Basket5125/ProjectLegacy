package net.ple.manager;

import android.annotation.TargetApi;
import android.content.Intent;
import android.os.Build;
import android.security.KeyChain;
import android.view.View;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import net.ple.engine.client.Model;

/**
 * System screen (prompt §8.4): root, hosts, redirect, CA and upstream state; repair, clean up, regenerate CA,
 * export the public CA certificate and — on Android 4.0+ — install it as a user CA without root.
 */
public final class SystemActivity extends BaseActivity {

    @Override
    protected int tab() {
        return R.string.nav_system;
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    @Override
    protected void reload() {
        engine.systemInfo(result(new Ok<Model.SystemInfo>() {
            @Override
            public void run(Model.SystemInfo info) {
                show(info);
            }
        }));
    }

    private void show(Model.SystemInfo s) {
        content.removeAllViews();
        if (s.restartRequired) {
            content.addView(Ui.warning(this, getString(R.string.restart_banner)));
        }
        content.addView(Ui.text(this, getString(R.string.sys_android, s.sdkInt)));
        content.addView(Ui.text(this, getString(R.string.sys_root, s.rootState, s.suType != null ? s.suType : "")));
        content.addView(Ui.text(this, getString(R.string.sys_hosts, orNone(s.hostsTarget))));
        content.addView(Ui.text(this, getString(R.string.sys_redirect, orNone(s.redirectMode))));
        content.addView(Ui.text(this, getString(R.string.sys_ca, orNone(s.caInstalledIn))));
        if (s.caFingerprintSha256 != null) {
            content.addView(Ui.mono(this, getString(R.string.sys_ca_fp, s.caFingerprintSha256)));
        }
        content.addView(Ui.text(this, getString(R.string.sys_upstream, orNone(s.upstream))));
        Ui.capabilities(content, R.string.section_capabilities, s.capabilities);

        content.addView(Ui.header(this, getString(R.string.section_actions)));
        content.addView(Ui.button(this, R.string.btn_repair, confirmed(R.string.btn_repair, R.string.repair_explain,
                new Runnable() {
                    @Override
                    public void run() {
                        engine.repair(reloading());
                    }
                })));
        content.addView(Ui.destructive(Ui.button(this, R.string.btn_cleanup, confirmed(R.string.btn_cleanup,
                R.string.cleanup_explain, new Runnable() {
                    @Override
                    public void run() {
                        engine.cleanupSystem(reloading());
                    }
                }))));
        content.addView(Ui.destructive(Ui.button(this, R.string.btn_regen_ca, confirmed(R.string.btn_regen_ca,
                R.string.regen_explain, new Runnable() {
                    @Override
                    public void run() {
                        engine.regenerateCa(reloading());
                    }
                }))));
        content.addView(Ui.secondaryButton(this, R.string.btn_export_ca, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                engine.exportCaCertificate(result(new Ok<String>() {
                    @Override
                    public void run(String path) {
                        Ui.toast(SystemActivity.this, getString(R.string.exported_to, path));
                    }
                }));
            }
        }));
        if (Build.VERSION.SDK_INT >= 14) {
            content.addView(Ui.button(this, R.string.btn_keychain, confirmed(R.string.btn_keychain,
                    R.string.keychain_explain, new Runnable() {
                        @Override
                        public void run() {
                            installViaKeyChain();
                        }
                    })));
        }
    }

    private String orNone(String s) {
        return s != null ? s : getString(R.string.none);
    }

    private View.OnClickListener confirmed(final int title, final int explanation, final Runnable action) {
        return new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.confirm(SystemActivity.this, getString(title), getString(explanation), action);
            }
        };
    }

    private net.ple.engine.client.EngineClient.Result<String> reloading() {
        return result(new Ok<String>() {
            @Override
            public void run(String m) {
                Ui.toast(SystemActivity.this, m);
                reload();
            }
        });
    }

    private void installViaKeyChain() {
        engine.exportCaCertificate(result(new Ok<String>() {
            @Override
            public void run(String path) {
                try {
                    byte[] cert = readSmall(new File(path));
                    if (Build.VERSION.SDK_INT >= 14) {
                        KeyChainInstall.start(SystemActivity.this, cert);
                    }
                } catch (IOException e) {
                    Ui.error(SystemActivity.this, e.toString());
                }
            }
        }));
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

    /** KeyChain exists from API 14; isolated so older devices never load these references. */
    @TargetApi(14)
    private static final class KeyChainInstall {
        static void start(SystemActivity a, byte[] cert) {
            Intent i = KeyChain.createInstallIntent();
            i.putExtra(KeyChain.EXTRA_CERTIFICATE, cert);
            i.putExtra(KeyChain.EXTRA_NAME, "P:Le device CA");
            a.startActivity(i);
        }
    }
}
