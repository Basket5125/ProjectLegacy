package net.ple.manager;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import net.ple.engine.client.EngineClient;
import net.ple.engine.client.Model;

/**
 * First-run wizard: explains PLE, lets the engine detect root vs no root, then walks the user through exactly the
 * steps their mode needs (grant root, or allow the VPN and install the certificate) until PLE is fully working.
 * Steps that are already satisfied show a check mark and are skipped. Completion is remembered in the UI process;
 * Settings → "Run setup again" reopens it.
 */
public final class SetupActivity extends BaseActivity {

    private static final String PREFS = "setup";
    private static final String KEY_DONE = "done";
    private static final int REQ_VPN = 51;

    private enum Step { WELCOME, DETECT, ROOT, VPN, CERTIFICATE, DONE }

    private Model.SystemInfo info;
    private int index;
    /** Set once requestRoot succeeded in this session (the engine marks root active only with a tweak on). */
    private boolean rootGranted;
    private String rootError;
    private boolean busy;
    private Step shown;

    static boolean isDone(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_DONE, false);
    }

    private void markDone() {
        SharedPreferences.Editor e = getSharedPreferences(PREFS, MODE_PRIVATE).edit();
        e.putBoolean(KEY_DONE, true);
        e.commit();
    }

    @Override
    protected int tab() {
        return 0;
    }

    @Override
    protected void onCreate(android.os.Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle(R.string.setup_title);
        if (savedInstanceState != null) {
            index = savedInstanceState.getInt("index", 0);
            rootGranted = savedInstanceState.getBoolean("root", false);
        }
    }

    @Override
    protected void onSaveInstanceState(android.os.Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("index", index);
        out.putBoolean("root", rootGranted);
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload(); // the VPN dialog and the certificate installer return here: re-check what is done
    }

    @Override
    protected void reload() {
        engine.systemInfo(new EngineClient.Result<Model.SystemInfo>() {
            @Override
            public void ok(Model.SystemInfo value) {
                if (!isFinishing()) {
                    info = value;
                    render();
                }
            }

            @Override
            public void error(String message) {
                if (!isFinishing()) {
                    info = null;
                    render();
                    content.addView(Ui.warning(SetupActivity.this, getString(R.string.setup_engine_error, message)));
                }
            }
        });
    }

    /** Steps for the mode the engine chose; WELCOME and DETECT always, DONE last. */
    private List<Step> plan() {
        List<Step> steps = new ArrayList<Step>();
        steps.add(Step.WELCOME);
        steps.add(Step.DETECT);
        if (info != null && "root".equals(info.mode)) {
            steps.add(Step.ROOT);
        } else if (info != null && "vpn".equals(info.mode)) {
            steps.add(Step.VPN);
            steps.add(Step.CERTIFICATE);
        }
        steps.add(Step.DONE);
        return steps;
    }

    private boolean satisfied(Step s) {
        if (info == null) {
            return false;
        }
        switch (s) {
            case ROOT:
                return rootGranted || "available".equals(info.rootState);
            case VPN:
                return info.vpnState != null && !"needs_consent".equals(info.vpnState)
                        && !"unsupported".equals(info.vpnState);
            case CERTIFICATE:
                return info.caInstalledIn != null && !"none".equals(info.caInstalledIn);
            default:
                return false;
        }
    }

    private void render() {
        List<Step> steps = plan();
        if (index >= steps.size()) {
            index = steps.size() - 1;
        }
        Step step = steps.get(index);
        if (step != shown && content.getParent() instanceof android.widget.ScrollView) {
            // A new step starts at the top; re-renders of the same step keep the scroll position.
            ((android.widget.ScrollView) content.getParent()).scrollTo(0, 0);
        }
        shown = step;
        content.removeAllViews();
        content.addView(progress(steps));
        switch (step) {
            case WELCOME:
                welcome();
                break;
            case DETECT:
                detect();
                break;
            case ROOT:
                root();
                break;
            case VPN:
                vpn();
                break;
            case CERTIFICATE:
                certificate();
                break;
            default:
                done(steps);
                break;
        }
        if (step != Step.DONE) {
            content.addView(navigation(steps, step));
        }
    }

    /** "Step 2 of 5" plus the step names with check marks. */
    private View progress(List<Step> steps) {
        LinearLayout box = Ui.vertical(this);
        box.addView(Ui.header(this, getString(R.string.setup_step_of, index + 1, steps.size())));
        for (int i = 0; i < steps.size(); i++) {
            Step s = steps.get(i);
            boolean ok = i < index || satisfied(s);
            String mark = ok ? "✓  " : (i == index ? "▸  " : "•  ");
            TextView t = Ui.secondary(this, mark + getString(stepName(s)));
            if (i == index) {
                t.setTextColor(Ui.TEAL);
            }
            box.addView(t);
        }
        return box;
    }

    private static int stepName(Step s) {
        switch (s) {
            case WELCOME:
                return R.string.setup_name_welcome;
            case DETECT:
                return R.string.setup_name_detect;
            case ROOT:
                return R.string.setup_name_root;
            case VPN:
                return R.string.setup_name_vpn;
            case CERTIFICATE:
                return R.string.setup_name_certificate;
            default:
                return R.string.setup_name_done;
        }
    }

    private void welcome() {
        content.addView(Ui.header(this, getString(R.string.setup_welcome_title)));
        content.addView(Ui.text(this, getString(R.string.setup_welcome_text)));
        content.addView(Ui.secondary(this, getString(R.string.setup_welcome_hint)));
        content.addView(SettingsActivity.reportsRow(this));
    }

    private void detect() {
        content.addView(Ui.header(this, getString(R.string.setup_detect_title)));
        if (info == null) {
            content.addView(Ui.text(this, getString(R.string.setup_detecting)));
            return;
        }
        content.addView(Ui.text(this, getString(R.string.setup_detect_android, Build.VERSION.RELEASE, info.sdkInt)));
        content.addView(Ui.text(this, info.suType != null
                ? getString(R.string.setup_detect_root_yes, info.suType)
                : getString(R.string.setup_detect_root_no)));
        int mode = "root".equals(info.mode) ? R.string.setup_mode_root
                : "vpn".equals(info.mode) ? R.string.setup_mode_vpn : R.string.setup_mode_none;
        content.addView(Ui.text(this, getString(mode)));
        if ("none".equals(info.mode)) {
            content.addView(Ui.warning(this, getString(R.string.setup_mode_none_reason)));
        }
    }

    private void root() {
        content.addView(Ui.header(this, getString(R.string.setup_root_title)));
        content.addView(Ui.text(this, getString(R.string.setup_root_text)));
        content.addView(Ui.secondary(this, getString(R.string.setup_root_changes)));
        if (info != null && info.sdkInt < 14) {
            content.addView(Ui.secondary(this, getString(R.string.setup_root_restart_note)));
        }
        if (satisfied(Step.ROOT)) {
            content.addView(doneChip(R.string.setup_root_granted));
            return;
        }
        if (rootError != null) {
            content.addView(Ui.warning(this, getString(R.string.setup_root_denied, rootError)));
        }
        Button grant = Ui.button(this, busy ? R.string.setup_root_waiting : R.string.setup_root_grant,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        requestRoot();
                    }
                });
        grant.setEnabled(!busy);
        content.addView(grant);
        if (rootError != null && info != null && info.sdkInt >= 14) {
            content.addView(Ui.secondaryButton(this, R.string.setup_use_vpn_instead, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    switchToVpn();
                }
            }));
        }
    }

    private void requestRoot() {
        busy = true;
        rootError = null;
        render();
        Ui.toast(this, getString(R.string.setup_root_tap_grant));
        engine.requestRoot(new EngineClient.Result<String>() {
            @Override
            public void ok(String value) {
                if (!isFinishing()) {
                    busy = false;
                    rootGranted = true;
                    reload();
                }
            }

            @Override
            public void error(String message) {
                if (!isFinishing()) {
                    busy = false;
                    rootError = shortReason(message);
                    render();
                }
            }
        });
    }

    /**
     * Engine errors can carry a whole exec() dump (command, environment). Keep the human part: drop the exception
     * class prefix and everything from " Command:" on, and cap the length.
     */
    static String shortReason(String message) {
        if (message == null) {
            return "unknown error";
        }
        String m = message;
        int cut = m.indexOf(" Command:");
        if (cut > 0) {
            m = m.substring(0, cut);
        }
        int colon = m.indexOf("Exception: ");
        if (colon >= 0) {
            m = m.substring(colon + "Exception: ".length());
        }
        m = m.trim();
        if (m.endsWith(".")) {
            m = m.substring(0, m.length() - 1);
        }
        return m.length() > 140 ? m.substring(0, 140) + "…" : m;
    }

    private void switchToVpn() {
        engine.setPreferVpn(true, new EngineClient.Result<String>() {
            @Override
            public void ok(String value) {
                if (!isFinishing()) {
                    rootError = null;
                    index = 2; // first step of the VPN plan
                    reload();
                }
            }

            @Override
            public void error(String message) {
                if (!isFinishing()) {
                    Ui.error(SetupActivity.this, message);
                }
            }
        });
    }

    private void vpn() {
        content.addView(Ui.header(this, getString(R.string.setup_vpn_title)));
        content.addView(Ui.text(this, getString(R.string.setup_vpn_text)));
        if (satisfied(Step.VPN)) {
            content.addView(doneChip(R.string.setup_vpn_done));
            return;
        }
        content.addView(Ui.button(this, R.string.btn_allow_vpn, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!SetupActions.requestVpnConsent(SetupActivity.this, REQ_VPN)) {
                    reload(); // already allowed: just re-check
                }
            }
        }));
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_VPN) {
            if (resultCode != RESULT_OK) {
                Ui.toast(this, getString(R.string.vpn_denied));
            }
            reload();
        }
    }

    private void certificate() {
        content.addView(Ui.header(this, getString(R.string.setup_cert_title)));
        content.addView(Ui.text(this, getString(R.string.setup_cert_text)));
        content.addView(Ui.secondary(this, getString(R.string.setup_cert_lock)));
        if (satisfied(Step.CERTIFICATE)) {
            content.addView(doneChip(R.string.setup_cert_done));
            return;
        }
        content.addView(Ui.button(this, R.string.setup_cert_install, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                SetupActions.installCertificate(SetupActivity.this, engine, new EngineClient.Result<Void>() {
                    @Override
                    public void ok(Void value) {
                        // The installer is another app; onResume re-checks the store when the user comes back.
                    }

                    @Override
                    public void error(String message) {
                        if (!isFinishing()) {
                            Ui.error(SetupActivity.this, message);
                        }
                    }
                });
            }
        }));
    }

    private void done(List<Step> steps) {
        markDone();
        content.addView(Ui.header(this, getString(R.string.setup_done_title)));
        boolean ready = info != null && !"none".equals(info.mode);
        for (Step s : steps) {
            if (s == Step.ROOT || s == Step.VPN || s == Step.CERTIFICATE) {
                ready &= satisfied(s);
            }
        }
        content.addView(Ui.text(this, getString(ready ? R.string.setup_done_ready : R.string.setup_done_partial)));
        content.addView(Ui.button(this, R.string.setup_install_file, go(MainActivity.class, true)));
        content.addView(Ui.secondaryButton(this, R.string.setup_browse, go(BrowseActivity.class, false)));
        content.addView(Ui.secondaryButton(this, R.string.setup_go_tweaks, go(MainActivity.class, false)));
    }

    private View.OnClickListener go(final Class<?> target, final boolean pickFile) {
        return new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(SetupActivity.this, target);
                if (pickFile) {
                    i.putExtra(MainActivity.EXTRA_PICK_FILE, true);
                }
                startActivity(i);
                finish();
            }
        };
    }

    private TextView doneChip(int text) {
        TextView chip = Ui.chip(this, "✓  " + getString(text), Ui.GREEN, Ui.GREEN_TINT);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        return chip;
    }

    /** Back / Next row; Next reads "Skip for now" while the current step is not done. */
    private View navigation(final List<Step> steps, Step step) {
        boolean needsAction = (step == Step.ROOT || step == Step.VPN || step == Step.CERTIFICATE) && !satisfied(step);
        Button next = Ui.button(this, needsAction ? R.string.setup_skip : R.string.setup_next,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        index = Math.min(index + 1, steps.size() - 1);
                        // Steps that are already done (e.g. VPN allowed earlier) are skipped automatically.
                        while (index < steps.size() - 1 && satisfied(steps.get(index))) {
                            index++;
                        }
                        render();
                    }
                });
        next.setEnabled(info != null || step == Step.WELCOME);
        if (index == 0) {
            return next;
        }
        Button back = Ui.secondaryButton(this, R.string.setup_back, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                index = Math.max(index - 1, 0);
                render();
            }
        });
        return Ui.buttonRow(this, back, next);
    }
}
