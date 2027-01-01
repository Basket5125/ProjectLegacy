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
        boolean vpnMode = "vpn".equals(s.mode);
        if (vpnMode && Build.VERSION.SDK_INT >= 14 && (!"running".equals(s.vpnState) || !"user".equals(s.caInstalledIn))) {
            vpnSetup(s);
        }
        content.addView(Ui.text(this, getString(R.string.sys_android, s.sdkInt)));
        content.addView(Ui.text(this, getString(R.string.sys_mode, modeText(s))));
        content.addView(Ui.text(this, getString(R.string.sys_root, rootText(s))));
        if (vpnMode) {
            content.addView(Ui.text(this, getString(R.string.sys_vpn, vpnText(s))));
            if (s.vpnError != null) {
                content.addView(Ui.secondary(this, s.vpnError));
            }
        } else {
            content.addView(Ui.text(this, getString(R.string.sys_hosts,
                    s.hostsTarget != null ? s.hostsTarget : getString(R.string.sys_off))));
            content.addView(Ui.text(this, getString(R.string.sys_redirect, redirectText(s.redirectMode))));
        }
        content.addView(Ui.text(this, getString(R.string.sys_ca, caText(s.caInstalledIn))));
        content.addView(Ui.text(this, getString(R.string.sys_upstream, upstreamText(s.upstream))));
        if (s.caFingerprintSha256 != null) {
            content.addView(Ui.secondary(this, getString(R.string.sys_ca_fp_label)));
            content.addView(Ui.mono(this, fingerprintBlock(s.caFingerprintSha256)));
        }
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

    private static final int REQ_VPN = 41;

    /** Guided setup of the non-root mode (ADR-0014): allow the VPN, then install the certificate. */
    private void vpnSetup(Model.SystemInfo s) {
        content.addView(Ui.header(this, getString(R.string.vpn_setup_title)));
        content.addView(Ui.text(this, getString(R.string.vpn_setup_intro)));
        boolean consent = !"needs_consent".equals(s.vpnState);
        content.addView(Ui.text(this, getString(consent ? R.string.vpn_step1_done : R.string.vpn_step1)));
        if (!consent) {
            content.addView(Ui.button(this, R.string.btn_allow_vpn, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    VpnConsent.request(SystemActivity.this, REQ_VPN);
                }
            }));
        }
        boolean ca = "user".equals(s.caInstalledIn);
        content.addView(Ui.text(this, getString(ca ? R.string.vpn_step2_done : R.string.vpn_step2)));
        if (!ca) {
            content.addView(Ui.button(this, R.string.btn_keychain, confirmed(R.string.btn_keychain,
                    R.string.keychain_explain, new Runnable() {
                        @Override
                        public void run() {
                            installViaKeyChain();
                        }
                    })));
        }
        content.addView(Ui.secondary(this, getString(R.string.vpn_step3)));
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_VPN) {
            Ui.toast(this, getString(resultCode == RESULT_OK ? R.string.vpn_allowed : R.string.vpn_denied));
            if (resultCode == RESULT_OK) {
                VpnResumeActivity.apply(this); // Tweaks that are on have been waiting for this.
            }
            reload();
        }
    }

    private String modeText(Model.SystemInfo s) {
        if ("root".equals(s.mode)) {
            return getString(R.string.mode_root);
        }
        if ("vpn".equals(s.mode)) {
            return getString(R.string.mode_vpn);
        }
        return getString(R.string.mode_none);
    }

    private String vpnText(Model.SystemInfo s) {
        if ("running".equals(s.vpnState)) {
            return getString(R.string.vpn_running);
        }
        if ("needs_consent".equals(s.vpnState)) {
            return getString(R.string.vpn_needs_consent);
        }
        if ("unsupported".equals(s.vpnState)) {
            return getString(R.string.vpn_unsupported);
        }
        return getString(R.string.vpn_stopped);
    }

    /** VpnService exists from API 14; isolated so older devices never load it. */
    @android.annotation.TargetApi(14)
    private static final class VpnConsent {
        static void request(android.app.Activity a, int requestCode) {
            try {
                Intent i = android.net.VpnService.prepare(a);
                if (i == null) {
                    Ui.toast(a, a.getString(R.string.vpn_allowed));
                    return;
                }
                a.startActivityForResult(i, requestCode);
            } catch (RuntimeException e) {
                // Some ROMs drop the system's VPN dialog (ActivityNotFoundException) or fail inside prepare (NPE).
                Ui.toast(a, a.getString(R.string.vpn_dialog_missing));
            }
        }
    }

    /** "Available (SuperSU)", "Not set up yet (Magisk)", "Not found". */
    private String rootText(Model.SystemInfo s) {
        if (s.suType == null) {
            return getString(R.string.sys_root_none);
        }
        String flavor = suName(s.suType);
        return getString("available".equals(s.rootState) ? R.string.sys_root_available : R.string.sys_root_setup, flavor);
    }

    private static String suName(String type) {
        String t = type.toUpperCase(java.util.Locale.US);
        if (t.contains("SUPERSU")) {
            return "SuperSU";
        }
        if (t.contains("MAGISK")) {
            return "Magisk";
        }
        if (t.contains("TEST")) {
            return "test su";
        }
        return "su";
    }

    private String redirectText(String mode) {
        if ("iptables".equals(mode)) {
            return getString(R.string.sys_redirect_iptables);
        }
        if ("forwarder".equals(mode)) {
            return getString(R.string.sys_redirect_forwarder);
        }
        return mode == null || "none".equals(mode) ? getString(R.string.sys_off) : mode;
    }

    private String caText(String where) {
        if ("system-dir".equals(where)) {
            return getString(R.string.sys_ca_system_dir);
        }
        if ("system-bks".equals(where)) {
            return getString(R.string.sys_ca_system_bks);
        }
        if ("user".equals(where)) {
            return getString(R.string.sys_ca_user);
        }
        return where == null || "none".equals(where) ? getString(R.string.sys_ca_none) : where;
    }

    /** "conscrypt [TLSv1.2, TLSv1.3]" → "Modern TLS (Conscrypt: TLS 1.2, 1.3)"; platform; unavailable: reason. */
    private String upstreamText(String upstream) {
        if (upstream == null) {
            return getString(R.string.sys_upstream_unknown);
        }
        if (upstream.startsWith("conscrypt")) {
            java.util.List<String> versions = new java.util.ArrayList<String>();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("TLSv(1\\.[0-9])").matcher(upstream);
            while (m.find()) {
                if (!m.group(1).equals("1") && !m.group(1).equals("1.0") && !m.group(1).equals("1.1")) {
                    versions.add(versions.isEmpty() ? "TLS " + m.group(1) : m.group(1));
                }
            }
            String list = android.text.TextUtils.join(", ", versions);
            return getString(R.string.sys_upstream_conscrypt, list.length() > 0 ? list : "TLS");
        }
        if (upstream.startsWith("platform")) {
            return getString(R.string.sys_upstream_platform);
        }
        if (upstream.startsWith("unavailable")) {
            String reason = upstream.substring("unavailable".length()).replaceFirst("^[:\\s]+", "");
            int cut = reason.indexOf(" — ");
            if (cut > 0) {
                reason = reason.substring(0, cut);
            }
            return getString(R.string.sys_upstream_unavailable, reason);
        }
        return upstream;
    }

    /** SHA-256 fingerprint as four lines of 8 bytes, so it wraps cleanly on narrow screens. */
    static String fingerprintBlock(String fp) {
        String[] bytes = fp.replace(" ", "").split(":");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < bytes.length; i++) {
            if (i > 0) {
                sb.append(i % 8 == 0 ? "\n" : ":");
            }
            sb.append(bytes[i]);
        }
        return sb.toString();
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
            i.putExtra(KeyChain.EXTRA_NAME, "PLE device CA");
            a.startActivity(i);
        }
    }
}
