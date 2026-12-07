package net.ple.manager;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import net.ple.engine.client.EngineClient;
import net.ple.engine.client.Model;

/**
 * Install from a {@code .ple} file (prompt §8, install summary): copies the file into the app cache (content:// URIs
 * are not readable by the engine process, and the copy must not change under us), asks the engine for a dry run and
 * walks the user through what they must know as a short wizard: what the tweak does, what it changes on the phone,
 * optional features (only if any), install. Technical details (ids, keys, issue codes) stay behind "Details".
 */
public final class InstallActivity extends BaseActivity {

    /** Same limit as the package format (spec §1.1: 64 MiB total). */
    private static final long MAX_BYTES = 64L * 1024 * 1024;
    private static final int AMBER = 0xFFB26A00;

    private File copy;
    private Model.InstallPreview preview;
    private int step;
    /** First all-traffic confirmation ticked (ADR-0016). */
    private boolean allTrafficUnderstood;
    private Button installButton;

    @Override
    protected int tab() {
        return 0;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle(R.string.install_title);
        load();
    }

    /** singleTask: opening another .ple while this screen exists delivers it here instead of a new instance. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        load();
    }

    private void load() {
        content.removeAllViews();
        content.addView(Ui.text(this, getString(R.string.install_reading)));
        final Uri uri = getIntent().getData();
        if (uri == null) {
            finish();
            return;
        }
        copy = new File(getCacheDir(), "incoming-" + System.currentTimeMillis() + ".ple");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String error = copy(uri, copy);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (error != null) {
                            content.removeAllViews();
                            content.addView(Ui.header(InstallActivity.this, getString(R.string.install_open_title)));
                            content.addView(Ui.text(InstallActivity.this, getString(R.string.install_open_text)));
                            content.addView(Ui.secondary(InstallActivity.this, getString(R.string.install_open_todo)));
                            details(getString(R.string.file_read_error, error));
                        } else {
                            reload();
                        }
                    }
                });
            }
        }, "ple-install-copy").start();
    }

    @Override
    protected void onDestroy() {
        if (copy != null && isFinishing()) {
            // The engine copies installed packages into its own storage; the cache copy is no longer needed.
            copy.delete();
        }
        super.onDestroy();
    }

    @Override
    protected void reload() {
        engine.inspectFile(copy.getAbsolutePath(), result(new Ok<Model.InstallPreview>() {
            @Override
            public void run(Model.InstallPreview p) {
                preview = p;
                step = 0;
                render();
            }
        }));
    }

    /** Wizard steps (string ids of their titles); the features step only when the tweak has optional features. */
    private List<Integer> steps() {
        List<Integer> s = new ArrayList<Integer>();
        s.add(R.string.install_step_what);
        s.add(R.string.install_step_changes);
        if (!preview.tweak.features.isEmpty()) {
            s.add(R.string.install_step_features);
        }
        s.add(R.string.install_step_install);
        return s;
    }

    private void render() {
        content.removeAllViews();
        if (content.getParent() instanceof ScrollView) {
            ((ScrollView) content.getParent()).scrollTo(0, 0);
        }
        Model.TweakInfo t = preview.tweak;
        if (t == null) {
            // The package could not be read at all: say so plainly, raw problems behind "Details".
            content.addView(Ui.header(this, getString(R.string.install_bad_title)));
            content.addView(Ui.text(this, getString(R.string.install_bad_text)));
            content.addView(Ui.secondary(this, getString(R.string.install_bad_todo)));
            details(join(preview.issues));
            return;
        }
        List<Integer> steps = steps();
        int name = steps.get(step);
        TextView progress = Ui.caption(this, getString(R.string.setup_step_of, step + 1, steps.size()));
        progress.setPadding(Ui.dp(this, 4), Ui.dp(this, 8), 0, 0);
        content.addView(progress);
        content.addView(Ui.header(this, getString(name)));
        if (name == R.string.install_step_what) {
            what(t);
        } else if (name == R.string.install_step_changes) {
            changes(t);
        } else if (name == R.string.install_step_features) {
            content.addView(Ui.text(this, getString(R.string.install_features_intro)));
            FeatureViews.add(this, content, t.features, null);
        } else {
            summary(t);
        }
        content.addView(navigation(steps));
    }

    private void what(Model.TweakInfo t) {
        content.addView(Ui.title(this, t.name));
        content.addView(Ui.secondary(this, getString(R.string.install_version_by, t.version,
                t.author != null ? t.author : getString(R.string.install_unknown_author))));
        content.addView(Ui.text(this, t.description != null && t.description.length() > 0 ? t.description
                : getString(R.string.install_no_description)));
        content.addView(Ui.secondary(this, publisher(t)));
        content.addView(Ui.header(this, getString(R.string.install_works_with)));
        if (t.targets.isEmpty()) {
            content.addView(Ui.secondary(this, getString(R.string.install_no_targets)));
        }
        for (Model.Target target : t.targets) {
            content.addView(Ui.text(this, appLabel(target.packageName)));
            TextView state = Ui.secondary(this, getString(!target.installed ? R.string.install_target_missing
                    : target.versionMatches ? R.string.install_target_ok : R.string.install_target_version));
            if (!target.installed || !target.versionMatches) {
                state.setTextColor(AMBER);
            }
            content.addView(state);
        }
        details(t.id + "\n" + TweakDetailsActivity.signature(this, t));
    }

    private String publisher(Model.TweakInfo t) {
        if ("TRUSTED".equals(t.signature)) {
            return getString(R.string.install_pub_trusted, t.signatureLabel);
        }
        return getString("UNKNOWN_KEY".equals(t.signature) ? R.string.install_pub_unknown
                : R.string.install_pub_unsigned);
    }

    private String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    private void changes(Model.TweakInfo t) {
        if (t.allTraffic) {
            content.addView(Ui.warning(this, getString(R.string.all_traffic_warning)));
        } else if (t.intercepts.isEmpty()) {
            content.addView(Ui.text(this, getString(R.string.install_no_intercepts)));
        } else {
            content.addView(Ui.text(this, getString(R.string.install_intercepts_intro)));
            for (String host : t.intercepts) {
                content.addView(Ui.secondary(this, "•  " + host));
            }
        }
        if (t.remoteEndpoint != null) {
            content.addView(Ui.warning(this, getString(R.string.remote_warning, t.remoteEndpoint)));
        }
        content.addView(Ui.header(this, getString(R.string.install_needs)));
        if (preview.capabilities.isEmpty()) {
            content.addView(Ui.text(this, getString(R.string.install_needs_nothing)));
        }
        for (String line : preview.capabilities) {
            String[] parts = line.split(" ", 3);
            int textId = capabilityText(parts[0]);
            String what = textId != 0 ? getString(textId) : "•  " + Ui.capabilityName(this, parts[0]);
            if (what.endsWith(";")) {
                what = what.substring(0, what.length() - 1);
            }
            content.addView(Ui.text(this, what));
            String state = parts.length > 1 ? parts[1] : "";
            TextView note;
            if ("ACTIVE".equals(state) || "AVAILABLE".equals(state)) {
                note = Ui.secondary(this, getString(R.string.install_cap_ready));
                note.setTextColor(Ui.GREEN);
            } else if ("UNSUPPORTED".equals(state)) {
                note = Ui.secondary(this, getString(R.string.install_cap_impossible));
                note.setTextColor(Ui.RED);
            } else {
                note = Ui.secondary(this, getString(R.string.install_cap_setup));
            }
            note.setPadding(Ui.dp(this, 14), 0, 0, Ui.dp(this, 4));
            content.addView(note);
        }
        details(join(preview.capabilities));
    }

    private void summary(Model.TweakInfo t) {
        content.addView(Ui.text(this, getString(preview.installable ? R.string.install_ready
                : R.string.install_blocked, t.name, t.version)));
        List<String> also = new ArrayList<String>();
        for (String line : preview.plan) {
            String[] parts = line.split(" ");
            if (parts.length >= 2 && !t.id.equals(parts[1])) {
                also.add("•  " + parts[1] + (parts.length > 2 ? " " + parts[2] : ""));
            }
        }
        if (!also.isEmpty()) {
            content.addView(Ui.secondary(this, getString(R.string.install_also)));
            for (String a : also) {
                content.addView(Ui.secondary(this, a));
            }
        }
        for (String w : preview.warnings) {
            content.addView(Ui.warning(this, w));
        }
        for (String issue : preview.issues) {
            // "SEVERITY code message": the message is plain language, the code goes behind Details.
            String[] parts = issue.split(" ", 3);
            content.addView(Ui.warning(this, parts.length == 3 ? parts[2] : issue));
        }
        if (t.allTraffic && preview.installable) {
            // ADR-0016, first confirmation: Install stays disabled until this is ticked.
            content.addView(Ui.warning(this, getString(R.string.all_traffic_warning)));
            android.widget.CheckBox check = new android.widget.CheckBox(this);
            check.setText(R.string.all_traffic_checkbox);
            check.setChecked(allTrafficUnderstood);
            check.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                    allTrafficUnderstood = checked;
                    if (installButton != null) {
                        installButton.setEnabled(checked);
                    }
                }
            });
            content.addView(check);
        }
        if (!preview.installable) {
            content.addView(Ui.text(this, getString("TRUSTED".equals(t.signature) ? R.string.install_todo_generic
                    : R.string.install_todo_signature)));
        }
        details(join(preview.issues) + join(preview.plan));
    }

    private View navigation(List<Integer> steps) {
        Button back = Ui.secondaryButton(this, step == 0 ? R.string.cancel : R.string.setup_back,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (step == 0) {
                            finish();
                        } else {
                            step--;
                            render();
                        }
                    }
                });
        final boolean last = step == steps.size() - 1;
        Button next = Ui.button(this, last ? R.string.install_button : R.string.setup_next,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (last) {
                            install(v);
                        } else {
                            step++;
                            render();
                        }
                    }
                });
        if (last) {
            next.setEnabled(preview.installable && (!preview.tweak.allTraffic || allTrafficUnderstood));
            installButton = next;
        } else {
            installButton = null;
        }
        LinearLayout row = Ui.buttonRow(this, back, next);
        row.setPadding(0, Ui.dp(this, 16), 0, 0);
        row.setTag(Ui.FREE);
        return row;
    }

    private void install(final View button) {
        final Model.TweakInfo t = preview.tweak;
        if (t.allTraffic) {
            if (!allTrafficUnderstood) {
                return;
            }
            // ADR-0016, second confirmation.
            confirmAllTrafficModal(t.name, new Runnable() {
                @Override
                public void run() {
                    doInstall(button, true);
                }
            });
        } else {
            doInstall(button, false);
        }
    }

    private void doInstall(final View button, boolean allowAllTraffic) {
        button.setEnabled(false);
        final Model.TweakInfo t = preview.tweak;
        engine.installFile(copy.getAbsolutePath(), allowAllTraffic, new EngineClient.Result<String>() {
            @Override
            public void ok(String m) {
                if (isFinishing()) {
                    return;
                }
                Ui.toast(InstallActivity.this, getString(R.string.installed_ok) + ": " + t.name);
                startActivity(new Intent(InstallActivity.this, TweakDetailsActivity.class)
                        .putExtra(TweakDetailsActivity.EXTRA_ID, t.id));
                finish();
            }

            @Override
            public void error(String message) {
                if (isFinishing()) {
                    return;
                }
                button.setEnabled(true);
                new AlertDialog.Builder(InstallActivity.this).setTitle(R.string.install_failed_title)
                        .setMessage(getString(R.string.install_failed_text, message))
                        .setPositiveButton(R.string.ok, null).show();
            }
        });
    }

    /** Small "Details" link that reveals technical text (ids, keys, codes) only on request. */
    private void details(final String technical) {
        if (technical == null || technical.trim().length() == 0) {
            return;
        }
        final Button link = Ui.link(this, R.string.install_details, null);
        link.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                LinearLayout parent = (LinearLayout) link.getParent();
                int at = parent.indexOfChild(link);
                parent.removeView(link);
                parent.addView(Ui.mono(InstallActivity.this, technical.trim()), at);
            }
        });
        content.addView(link);
    }

    private static String join(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (String l : lines) {
            sb.append(l).append('\n');
        }
        return sb.toString();
    }

    /** @return null on success, otherwise a readable error */
    private String copy(Uri uri, File target) {
        InputStream in = null;
        OutputStream out = null;
        try {
            in = getContentResolver().openInputStream(uri);
            if (in == null) {
                return "no data";
            }
            out = new FileOutputStream(target);
            byte[] buf = new byte[16 * 1024];
            long total = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_BYTES) {
                    return "file larger than " + (MAX_BYTES / (1024 * 1024)) + " MiB";
                }
                out.write(buf, 0, n);
            }
            return null;
        } catch (IOException | SecurityException e) {
            return e.getMessage() != null ? e.getMessage() : e.toString();
        } finally {
            closeQuietly(in);
            closeQuietly(out);
        }
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (IOException ignored) {
                // nothing useful to do
            }
        }
    }
}
