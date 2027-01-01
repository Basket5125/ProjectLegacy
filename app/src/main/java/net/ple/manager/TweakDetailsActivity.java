package net.ple.manager;

import android.content.Intent;
import android.graphics.Typeface;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.ple.engine.client.EngineClient;
import net.ple.engine.client.Model;

/** Tweak details (prompt §8.2): info, targets, capabilities, settings form from the manifest, link to the log screen, uninstall. */
public final class TweakDetailsActivity extends BaseActivity {

    static final String EXTRA_ID = "id";

    /** Reads one form field; null means "leave unchanged". */
    private interface Field {
        String value();
    }

    private String id;
    private Model.TweakInfo tweak;
    private final Map<String, Field> fields = new LinkedHashMap<String, Field>();

    @Override
    protected int tab() {
        return 0;
    }

    @Override
    protected void onResume() {
        super.onResume();
        id = getIntent().getStringExtra(EXTRA_ID);
        reload();
    }

    @Override
    protected void reload() {
        engine.listTweaks(result(new Ok<List<Model.TweakInfo>>() {
            @Override
            public void run(List<Model.TweakInfo> tweaks) {
                for (Model.TweakInfo t : tweaks) {
                    if (t.id.equals(id)) {
                        show(t);
                        return;
                    }
                }
                finish(); // uninstalled meanwhile
            }
        }));
    }

    private void show(final Model.TweakInfo t) {
        tweak = t;
        setTitle(t.name);
        content.removeAllViews();
        content.addView(hero(t));
        content.addView(stats(t));
        content.addView(actions(t));
        if (t.error != null) {
            content.addView(Ui.warning(this, t.error));
        }
        if (t.remoteEndpoint != null) {
            content.addView(Ui.warning(this, getString(R.string.remote_warning, t.remoteEndpoint)));
        }
        if (t.description != null && t.description.length() > 0) {
            content.addView(Ui.header(this, getString(R.string.section_about)));
            content.addView(about(t.description));
        }
        if (!t.features.isEmpty()) {
            FeatureViews.add(this, content, t.features, new FeatureViews.Toggle() {
                @Override
                public void onToggle(Model.FeatureInfo f, boolean enabled) {
                    engine.setFeatureEnabled(id, f.id, enabled, result(new Ok<String>() {
                        @Override
                        public void run(String message) {
                            Ui.toast(TweakDetailsActivity.this, message);
                        }
                    }));
                }
            });
        }

        content.addView(Ui.header(this, getString(R.string.section_settings)));
        // Filled when the engine answers; a box of its own keeps the fields inside the settings section (the
        // content column groups views into sections, so an index in it does not point into a section).
        final LinearLayout settingsBox = Ui.vertical(this);
        content.addView(settingsBox);
        engine.getSettings(t.id, result(new Ok<List<Model.SettingValue>>() {
            @Override
            public void run(List<Model.SettingValue> settings) {
                showSettings(settingsBox, settings);
            }
        }));

        content.addView(Ui.header(this, getString(R.string.section_info)));
        String max = t.maxSdk == Integer.MAX_VALUE ? getString(R.string.android_range_open) : String.valueOf(t.maxSdk);
        infoRow(R.string.info_version, t.version);
        infoRow(R.string.info_author, t.author != null ? t.author : "?");
        infoRow(R.string.info_id, t.id);
        infoRow(R.string.info_android, getString(R.string.android_range, t.minSdk, max));
        infoRow(R.string.section_signature, signature(this, t));
        List<String> targets = new ArrayList<String>();
        for (Model.Target target : t.targets) {
            targets.add(target.packageName + ": " + (target.installed
                    ? getString(R.string.target_installed, target.installedVersionCode,
                            target.versionMatches ? "" : getString(R.string.target_version_mismatch))
                    : getString(R.string.target_missing)));
        }
        infoList(R.string.section_targets, targets);
        infoList(R.string.section_depends, t.depends);
        infoList(R.string.section_requires, t.requires);
        infoList(R.string.section_intercepts, t.intercepts);

        content.addView(Ui.header(this, getString(R.string.section_actions)));
        content.addView(Ui.secondaryButton(this, R.string.log_open, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(TweakDetailsActivity.this, LogActivity.class)
                        .putExtra(LogActivity.EXTRA_ID, t.id).putExtra(LogActivity.EXTRA_NAME, t.name));
            }
        }));
        content.addView(Ui.secondaryButton(this, R.string.clear_cache, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                engine.clearCache(t.id, result(new Ok<String>() {
                    @Override
                    public void run(String message) {
                        Ui.toast(TweakDetailsActivity.this, message);
                    }
                }));
            }
        }));
    }

    /** Play-store style top: big icon, name, author, id. */
    private View hero(Model.TweakInfo t) {
        LinearLayout row = Ui.horizontal(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 8));
        android.widget.ImageView icon = Ui.tweakIcon(this, t.iconPath, 72);
        row.addView(icon);
        LinearLayout text = Ui.vertical(this);
        text.setPadding(Ui.dp(this, 16), 0, 0, 0);
        TextView name = Ui.text(this, t.name);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        text.addView(name);
        TextView author = Ui.text(this, t.author != null ? t.author : t.id);
        author.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        author.setTextColor(Ui.TEAL);
        author.setTypeface(Typeface.DEFAULT_BOLD);
        text.addView(author);
        LinearLayout chips = Ui.horizontal(this);
        chips.setPadding(0, Ui.dp(this, 4), 0, 0);
        chips.addView(Ui.stateChip(this, t.state));
        text.addView(chips);
        row.addView(text, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.setTag(Ui.FREE);
        return row;
    }

    /** Row of three facts with thin dividers, like a store page's rating/size/age row. */
    private View stats(Model.TweakInfo t) {
        LinearLayout row = Ui.horizontal(this);
        row.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        String max = t.maxSdk == Integer.MAX_VALUE ? "+" : "–" + t.maxSdk;
        stat(row, t.version, getString(R.string.stat_version), false);
        stat(row, t.minSdk + max, getString(R.string.stat_android), true);
        stat(row, String.valueOf(t.requestCount), getString(R.string.stat_requests), true);
        row.setTag(Ui.FREE);
        return row;
    }

    private void stat(LinearLayout row, String value, String label, boolean divider) {
        if (divider) {
            View line = new View(this);
            line.setBackgroundColor(Ui.BORDER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.max(1, Ui.dp(this, 1)),
                    Ui.dp(this, 28));
            lp.gravity = Gravity.CENTER_VERTICAL;
            row.addView(line, lp);
        }
        LinearLayout cell = Ui.vertical(this);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView v = Ui.text(this, value);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setGravity(Gravity.CENTER_HORIZONTAL);
        v.setSingleLine(true);
        cell.addView(v);
        TextView l = Ui.caption(this, label);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.addView(l);
        row.addView(cell, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
    }

    /** Uninstall next to the main action: open the target app when one is installed, else the log. */
    private View actions(final Model.TweakInfo t) {
        Button uninstall = Ui.secondaryButton(this, R.string.uninstall, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                uninstall(t, new Runnable() {
                    @Override
                    public void run() {
                        finish();
                    }
                });
            }
        });
        uninstall.setTextColor(Ui.RED);
        Intent launch = null;
        for (Model.Target target : t.targets) {
            if (target.installed && launch == null) {
                launch = getPackageManager().getLaunchIntentForPackage(target.packageName);
            }
        }
        final Intent open = launch;
        Button primary = open != null
                ? Ui.button(this, R.string.open_app, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(open);
                    }
                })
                : Ui.button(this, R.string.log_open, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openLog(t);
                    }
                });
        LinearLayout row = Ui.buttonRow(this, uninstall, primary);
        row.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 8));
        row.setTag(Ui.FREE);
        return row;
    }

    private void openLog(Model.TweakInfo t) {
        startActivity(new Intent(this, LogActivity.class).putExtra(LogActivity.EXTRA_ID, t.id)
                .putExtra(LogActivity.EXTRA_NAME, t.name));
    }

    /** Description folded to four lines; a tap shows all of it. */
    private View about(String description) {
        final TextView d = Ui.text(this, description);
        d.setMaxLines(4);
        d.setEllipsize(android.text.TextUtils.TruncateAt.END);
        d.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.setMaxLines(Integer.MAX_VALUE);
                d.setEllipsize(null);
            }
        });
        return d;
    }

    private void infoRow(int label, String value) {
        LinearLayout row = Ui.vertical(this);
        row.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        row.addView(Ui.caption(this, getString(label)));
        row.addView(Ui.text(this, value));
        content.addView(row);
    }

    private void infoList(int label, List<String> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        StringBuilder b = new StringBuilder();
        for (String i : items) {
            b.append(b.length() == 0 ? "" : "\n").append("• ").append(i);
        }
        infoRow(label, b.toString());
    }

    static String signature(BaseActivity a, Model.TweakInfo t) {
        if ("TRUSTED".equals(t.signature)) {
            return a.getString(R.string.sig_trusted, t.signatureLabel, t.signatureKeyId);
        }
        if ("UNKNOWN_KEY".equals(t.signature)) {
            return a.getString(R.string.sig_unknown, t.signatureKeyId);
        }
        return a.getString(R.string.sig_unsigned);
    }

    private void showSettings(LinearLayout box, List<Model.SettingValue> settings) {
        fields.clear();
        if (settings.isEmpty()) {
            box.addView(Ui.text(this, getString(R.string.none)));
            return;
        }
        for (Model.SettingValue s : settings) {
            box.addView(Ui.text(this, s.label + (s.required ? " *" : "")));
            if (s.description != null) {
                box.addView(Ui.secondary(this, s.description));
            }
            View input = input(s);
            box.addView(input);
        }
        box.addView(Ui.button(this, R.string.save, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                save(Ui.busy(v));
            }
        }));
    }

    private View input(final Model.SettingValue s) {
        String current = s.value != null ? s.value : s.defaultValue;
        if ("secret".equals(s.type) && tweak != null && WebLoginActivity.handles(tweak.id, s.key)) {
            return webSession(s);
        }
        if ((s.key.equals("ple.scopeApps") || "includedApps".equals(s.key)) && tweak != null
                && (s.key.equals("ple.scopeApps") || tweak.requires.contains("intercept_all_tls"))) {
            return appList(s, current);
        }
        if ("bool".equals(s.type)) {
            final CheckBox box = Ui.toggle(this);
            box.setChecked("true".equals(current));
            fields.put(s.key, new Field() {
                @Override
                public String value() {
                    return box.isChecked() ? "true" : "false";
                }
            });
            return box;
        }
        if ("enum".equals(s.type)) {
            final Spinner spinner = new Spinner(this);
            ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, s.values);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spinner.setAdapter(adapter);
            int at = s.values.indexOf(current);
            if (at >= 0) {
                spinner.setSelection(at);
            }
            fields.put(s.key, new Field() {
                @Override
                public String value() {
                    Object v = spinner.getSelectedItem();
                    return v != null ? v.toString() : null;
                }
            });
            return spinner;
        }
        return typed(s, current);
    }

    private View typed(final Model.SettingValue s, String current) {
        final EditText edit = new EditText(this);
        final boolean secret = "secret".equals(s.type);
        if (secret) {
            edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            edit.setHint(s.secretSet ? R.string.secret_set : R.string.secret_not_set);
        } else if ("int".equals(s.type)) {
            edit.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
            edit.setText(current);
            if (s.min != null || s.max != null) {
                edit.setHint((s.min != null ? s.min : "") + "–" + (s.max != null ? s.max : ""));
            }
        } else {
            edit.setSingleLine(true);
            edit.setText(current);
        }
        if (s.maxLength != null) {
            edit.setFilters(new InputFilter[] {new InputFilter.LengthFilter(s.maxLength)});
        }
        fields.put(s.key, new Field() {
            @Override
            public String value() {
                String v = edit.getText().toString();
                // An empty secret field keeps the stored secret; secrets are never shown back.
                return secret && v.length() == 0 ? null : v;
            }
        });
        return edit;
    }

    /** A button opens the sign-in page, or clears the session. */
    private View webSession(final Model.SettingValue s) {
        final boolean instagram = WebLoginActivity.INSTAGRAM.equals(s.key);
        if (s.secretSet) {
            return Ui.secondaryButton(this, instagram ? R.string.instagram_sign_out : R.string.youtube_sign_out, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Map<String, String> values = new HashMap<String, String>();
                    values.put(s.key, "");
                    engine.setSettings(tweak.id, values, result(new Ok<String>() {
                        @Override
                        public void run(String m) {
                            Ui.toast(TweakDetailsActivity.this, getString(instagram
                                    ? R.string.instagram_signed_out : R.string.youtube_signed_out));
                            reload();
                        }
                    }));
                }
            });
        }
        View button = Ui.button(this, instagram ? R.string.instagram_sign_in : R.string.youtube_sign_in, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivityForResult(new Intent(TweakDetailsActivity.this, WebLoginActivity.class)
                        .putExtra(WebLoginActivity.EXTRA_SETTING, s.key)
                        .putExtra(WebLoginActivity.EXTRA_TWEAK, tweak.id), 1);
            }
        });
        if (!instagram) {
            return button;
        }
        // The page does not open in the WebView of Android 2 to 4; then the cookie of another browser helps.
        LinearLayout both = new LinearLayout(this);
        both.setOrientation(LinearLayout.VERTICAL);
        both.addView(button);
        View cookie = typed(s, null);
        ((EditText) cookie).setHint(R.string.instagram_cookie);
        both.addView(cookie);
        return both;
    }

    /** A package-list setting is edited in the app picker, which saves it itself. */
    private View appList(final Model.SettingValue s, final String current) {
        int count = 0;
        if (current != null) {
            for (String p : current.split("[,;\\s]+")) {
                if (p.length() > 0) {
                    count++;
                }
            }
        }
        Button b = Ui.button(this, R.string.pick_apps_open, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivityForResult(new Intent(TweakDetailsActivity.this, AppPickerActivity.class)
                        .putExtra(AppPickerActivity.EXTRA_TWEAK, tweak.id)
                        .putExtra(AppPickerActivity.EXTRA_KEY, s.key)
                        .putExtra(AppPickerActivity.EXTRA_VALUE, current), 2);
            }
        });
        b.setText(getString(R.string.pick_apps_open_count, count));
        return b;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if ((requestCode == 1 || requestCode == 2) && resultCode == RESULT_OK) {
            reload();
        }
    }

    private void save(final Runnable idle) {
        Map<String, String> values = new HashMap<String, String>();
        for (Map.Entry<String, Field> e : fields.entrySet()) {
            String v = e.getValue().value();
            if (v != null) {
                values.put(e.getKey(), v);
            }
        }
        engine.setSettings(tweak.id, values, new EngineClient.Result<String>() {
            @Override
            public void ok(String m) {
                idle.run();
                Ui.toast(TweakDetailsActivity.this, getString(R.string.settings_saved));
                reload();
            }

            @Override
            public void error(String message) {
                idle.run();
                Ui.error(TweakDetailsActivity.this, message);
            }
        });
    }
}
