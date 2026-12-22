package net.ple.manager;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.io.InputStream;
import net.ple.engine.client.Model;
import net.ple.engine.crash.ErrorReports;

/** Settings (prompt §8.6): developer mode (with a risk warning) and trusted package-signing keys. */
public final class SettingsActivity extends BaseActivity {

    private static final int PICK_KEY = 1;
    private static final int MAX_KEY_FILE = 4096;

    @Override
    protected int tab() {
        return R.string.nav_settings;
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    @Override
    protected void reload() {
        engine.getPrefs(result(new Ok<Model.Prefs>() {
            @Override
            public void run(Model.Prefs p) {
                show(p);
            }
        }));
    }

    private void show(Model.Prefs p) {
        content.removeAllViews();
        CheckBox dev = Ui.toggle(this);
        dev.setChecked(p.developerMode);
        dev.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean checked) {
                if (!checked) {
                    engine.setDeveloperMode(false, reloading());
                    return;
                }
                reload(); // stays off unless confirmed
                Ui.confirm(SettingsActivity.this, getString(R.string.settings_dev_mode),
                        getString(R.string.dev_mode_warning), new Runnable() {
                            @Override
                            public void run() {
                                engine.setDeveloperMode(true, reloading());
                            }
                        });
            }
        });
        TextView devLabel = Ui.text(this, getString(R.string.settings_dev_mode));
        LinearLayout devRow = Ui.horizontal(this);
        devRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        devRow.addView(devLabel, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        devRow.addView(dev);
        content.addView(devRow);

        if (android.os.Build.VERSION.SDK_INT >= 14) {
            CheckBox vpn = Ui.toggle(this);
            vpn.setChecked(p.preferVpn);
            vpn.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton b, boolean checked) {
                    switchMode(checked);
                }
            });
            LinearLayout vpnText = Ui.vertical(this);
            vpnText.addView(Ui.text(this, getString(R.string.settings_prefer_vpn)));
            vpnText.addView(Ui.secondary(this, getString(R.string.settings_prefer_vpn_hint)));
            LinearLayout vpnRow = Ui.horizontal(this);
            vpnRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
            vpnRow.addView(vpnText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            vpnRow.addView(vpn);
            content.addView(vpnRow);
        }

        CheckBox hide = Ui.toggle(this);
        hide.setChecked(p.hideNotification);
        hide.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean checked) {
                engine.setHideNotification(checked, reloading());
            }
        });
        LinearLayout hideText = Ui.vertical(this);
        hideText.addView(Ui.text(this, getString(R.string.settings_hide_notification)));
        hideText.addView(Ui.secondary(this, getString(android.os.Build.VERSION.SDK_INT >= 18
                ? R.string.settings_hide_notification_hint : R.string.settings_hide_notification_hint_old)));
        LinearLayout hideRow = Ui.horizontal(this);
        hideRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        hideRow.addView(hideText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        hideRow.addView(hide);
        content.addView(hideRow);

        content.addView(reportsRow(this));
        content.addView(Ui.secondaryButton(this, R.string.settings_reports_preview, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                TextView text = Ui.secondary(SettingsActivity.this, ErrorReports.preview(SettingsActivity.this));
                text.setTypeface(android.graphics.Typeface.MONOSPACE);
                android.widget.ScrollView scroll = new android.widget.ScrollView(SettingsActivity.this);
                scroll.addView(text);
                new AlertDialog.Builder(SettingsActivity.this).setTitle(R.string.settings_reports_preview)
                        .setView(scroll).setPositiveButton(R.string.ok, null).show();
            }
        }));

        content.addView(Ui.secondaryButton(this, R.string.settings_run_setup, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(SettingsActivity.this, SetupActivity.class));
            }
        }));

        content.addView(Ui.header(this, getString(R.string.settings_keys)));
        for (final Model.TrustedKey k : p.trustedKeys) {
            LinearLayout row = Ui.horizontal(this);
            row.addView(Ui.text(this, k.label + "\n" + k.keyId + (k.builtIn ? " · " + getString(R.string.key_builtin) : "")),
                    new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            if (!k.builtIn) {
                Button remove = Ui.button(this, R.string.key_remove, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Ui.confirm(SettingsActivity.this, getString(R.string.key_remove),
                                getString(R.string.key_remove_confirm, k.keyId), new Runnable() {
                                    @Override
                                    public void run() {
                                        engine.removeTrustedKey(k.keyId, reloading());
                                    }
                                });
                    }
                });
                row.addView(remove);
            }
            content.addView(row);
        }
        content.addView(Ui.button(this, R.string.key_add, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
                startActivityForResult(Intent.createChooser(pick, getString(R.string.key_add)), PICK_KEY);
            }
        }));
    }

    /**
     * The engine refuses to change the interception mode while tweaks are on (their hosts, redirect and certificate
     * belong to the current mode). Say so, list them, and offer to turn them off first instead of failing silently.
     */
    /** "Share anonymous error reports" with its hint; also used by the setup wizard. */
    static View reportsRow(final android.content.Context c) {
        CheckBox box = Ui.toggle(c);
        box.setChecked(ErrorReports.enabled(c));
        box.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean checked) {
                ErrorReports.setEnabled(c, checked);
            }
        });
        LinearLayout text = Ui.vertical(c);
        text.addView(Ui.text(c, c.getString(R.string.settings_reports)));
        text.addView(Ui.secondary(c, c.getString(R.string.settings_reports_hint)));
        LinearLayout row = Ui.horizontal(c);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.addView(text, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(box);
        return row;
    }

    private void switchMode(final boolean preferVpn) {
        engine.listTweaks(result(new Ok<java.util.List<Model.TweakInfo>>() {
            @Override
            public void run(java.util.List<Model.TweakInfo> tweaks) {
                final java.util.List<Model.TweakInfo> on = new java.util.ArrayList<Model.TweakInfo>();
                StringBuilder names = new StringBuilder();
                for (Model.TweakInfo t : tweaks) {
                    if ("enabled".equals(t.state)) {
                        on.add(t);
                        names.append("\n• ").append(t.name != null ? t.name : t.id);
                    }
                }
                if (on.isEmpty()) {
                    engine.setPreferVpn(preferVpn, modeResult());
                    return;
                }
                reload(); // put the switch back until the user decides
                new AlertDialog.Builder(SettingsActivity.this)
                        .setTitle(R.string.mode_switch_title)
                        .setMessage(getString(R.string.mode_switch_blocked, names.toString()))
                        .setPositiveButton(R.string.mode_switch_disable_and_switch, new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int which) {
                                disableThenSwitch(on, 0, preferVpn);
                            }
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            }
        }));
    }

    private void disableThenSwitch(final java.util.List<Model.TweakInfo> on, final int i, final boolean preferVpn) {
        if (i >= on.size()) {
            engine.setPreferVpn(preferVpn, modeResult());
            return;
        }
        engine.disable(on.get(i).id, true, result(new Ok<String>() {
            @Override
            public void run(String m) {
                disableThenSwitch(on, i + 1, preferVpn);
            }
        }));
    }

    /** Like {@link #reloading()}, but also resets the switch when the engine refuses. */
    private net.ple.engine.client.EngineClient.Result<String> modeResult() {
        return new net.ple.engine.client.EngineClient.Result<String>() {
            @Override
            public void ok(String m) {
                if (!isFinishing()) {
                    Ui.toast(SettingsActivity.this, m);
                    reload();
                }
            }

            @Override
            public void error(String message) {
                if (!isFinishing()) {
                    reload();
                    Ui.error(SettingsActivity.this, message);
                }
            }
        };
    }

    private net.ple.engine.client.EngineClient.Result<String> reloading() {
        return result(new Ok<String>() {
            @Override
            public void run(String m) {
                Ui.toast(SettingsActivity.this, m);
                reload();
            }
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_KEY || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        final String keyFile;
        try {
            keyFile = readSmallText(data.getData());
        } catch (IOException e) {
            Ui.error(this, getString(R.string.file_read_error, e.getMessage()));
            return;
        }
        final EditText label = new EditText(this);
        label.setSingleLine(true);
        new AlertDialog.Builder(this).setTitle(R.string.key_label_prompt).setView(label)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        engine.addTrustedKey(keyFile, label.getText().toString().trim(), reloading());
                    }
                }).show();
    }

    private String readSmallText(Uri uri) throws IOException {
        InputStream in = getContentResolver().openInputStream(uri);
        if (in == null) {
            throw new IOException("no data");
        }
        try {
            byte[] buf = new byte[MAX_KEY_FILE];
            int n = 0;
            int r;
            while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) {
                n += r;
            }
            return new String(buf, 0, n, "UTF-8");
        } finally {
            in.close();
        }
    }
}
