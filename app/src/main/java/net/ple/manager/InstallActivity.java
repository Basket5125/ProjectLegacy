package net.ple.manager;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import net.ple.engine.client.Model;

/**
 * Install from a {@code .ple} file (prompt §8, install summary): copies the file into the app cache (content:// URIs
 * are not readable by the engine process, and the copy must not change under us), asks the engine for a dry run and
 * shows everything the user must know before installing.
 */
public final class InstallActivity extends BaseActivity {

    /** Same limit as the package format (spec §1.1: 64 MiB total). */
    private static final long MAX_BYTES = 64L * 1024 * 1024;

    private File copy;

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
                            content.addView(Ui.warning(InstallActivity.this, getString(R.string.file_read_error, error)));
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
                show(p);
            }
        }));
    }

    private void show(Model.InstallPreview p) {
        content.removeAllViews();
        final Model.TweakInfo t = p.tweak;
        if (t != null) {
            content.addView(Ui.header(this, t.name + "  " + t.version));
            content.addView(Ui.text(this, t.id + " · " + (t.author != null ? t.author : "?")));
            if (t.description != null) {
                content.addView(Ui.text(this, t.description));
            }
            content.addView(Ui.header(this, getString(R.string.section_signature)));
            content.addView(Ui.text(this, TweakDetailsActivity.signature(this, t)));
            if (t.remoteEndpoint != null) {
                content.addView(Ui.warning(this, getString(R.string.remote_warning, t.remoteEndpoint)));
            }
            Ui.list(content, R.string.section_intercepts, t.intercepts);
        }
        Ui.capabilities(content, R.string.section_requires, p.capabilities);
        if (p.tweak != null && !p.tweak.features.isEmpty()) {
            // Optional features never block installation; unavailable ones are explained (ADR-0015).
            FeatureViews.add(this, content, p.tweak.features, null);
        }
        if (!p.warnings.isEmpty()) {
            Ui.list(content, R.string.section_warnings, p.warnings);
        }
        if (!p.issues.isEmpty()) {
            Ui.list(content, R.string.section_issues, p.issues);
        }
        Ui.list(content, R.string.section_plan, p.plan);
        Button install = Ui.button(this, R.string.install_button, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.setEnabled(false);
                engine.installFile(copy.getAbsolutePath(), result(new Ok<String>() {
                    @Override
                    public void run(String m) {
                        Ui.toast(InstallActivity.this, getString(R.string.installed_ok) + ": " + m);
                        if (t != null) {
                            startActivity(new Intent(InstallActivity.this, TweakDetailsActivity.class)
                                    .putExtra(TweakDetailsActivity.EXTRA_ID, t.id));
                        }
                        finish();
                    }
                }));
            }
        });
        install.setEnabled(p.installable);
        content.addView(install);
        if (!p.installable) {
            content.addView(Ui.warning(this, getString(R.string.install_not_allowed)));
        }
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
