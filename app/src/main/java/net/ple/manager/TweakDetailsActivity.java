package net.ple.manager;

import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.ple.engine.client.EngineClient;
import net.ple.engine.client.Model;

/** Tweak details (prompt §8.2): info, targets, capabilities, settings form from the manifest, live log, uninstall. */
public final class TweakDetailsActivity extends BaseActivity {

    static final String EXTRA_ID = "id";
    private static final int MAX_LOG_LINES = 100;

    /** Reads one form field; null means "leave unchanged". */
    private interface Field {
        String value();
    }

    private String id;
    private Model.TweakInfo tweak;
    private TextView log;
    private final List<String> logLines = new ArrayList<String>();
    private final Map<String, Field> fields = new LinkedHashMap<String, Field>();
    private final EngineClient.LogListener listener = new EngineClient.LogListener() {
        @Override
        public void onEntry(Model.LogEntry e) {
            if (id.equals(e.source)) {
                appendLog(e);
            }
        }
    };

    @Override
    protected int tab() {
        return 0;
    }

    @Override
    protected void onResume() {
        super.onResume();
        id = getIntent().getStringExtra(EXTRA_ID);
        reload();
        engine.subscribeLog(listener);
    }

    @Override
    protected void onPause() {
        engine.unsubscribeLog(listener);
        super.onPause();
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
        content.addView(Ui.header(this, t.name + "  " + t.version));
        content.addView(Ui.secondary(this, t.id + " · " + (t.author != null ? t.author : "?")));
        content.addView(Ui.row(this, Ui.stateChip(this, t.state)));
        if (t.error != null) {
            TextView err = Ui.secondary(this, t.error);
            err.setTextColor(Ui.RED);
            content.addView(err);
        }
        String max = t.maxSdk == Integer.MAX_VALUE ? getString(R.string.android_range_open) : String.valueOf(t.maxSdk);
        content.addView(Ui.text(this, getString(R.string.android_range, t.minSdk, max)));
        if (t.remoteEndpoint != null) {
            content.addView(Ui.warning(this, getString(R.string.remote_warning, t.remoteEndpoint)));
        }
        if (t.description != null && t.description.length() > 0) {
            content.addView(Ui.header(this, getString(R.string.section_description)));
            content.addView(Ui.text(this, t.description));
        }
        List<String> targets = new ArrayList<String>();
        for (Model.Target target : t.targets) {
            targets.add(target.packageName + ": " + (target.installed
                    ? getString(R.string.target_installed, target.installedVersionCode,
                            target.versionMatches ? "" : getString(R.string.target_version_mismatch))
                    : getString(R.string.target_missing)));
        }
        Ui.list(content, R.string.section_targets, targets);
        Ui.list(content, R.string.section_depends, t.depends);
        Ui.list(content, R.string.section_requires, t.requires);
        Ui.list(content, R.string.section_intercepts, t.intercepts);
        content.addView(Ui.header(this, getString(R.string.section_signature)));
        content.addView(Ui.text(this, signature(this, t)));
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

        final View settingsAnchor = Ui.header(this, getString(R.string.section_settings));
        content.addView(settingsAnchor);
        engine.getSettings(t.id, result(new Ok<List<Model.SettingValue>>() {
            @Override
            public void run(List<Model.SettingValue> settings) {
                showSettings(content.indexOfChild(settingsAnchor) + 1, settings);
            }
        }));

        content.addView(Ui.header(this, getString(R.string.section_log)));
        log = Ui.mono(this, "");
        content.addView(log);
        logLines.clear();
        engine.logHistory(t.id, MAX_LOG_LINES, result(new Ok<List<Model.LogEntry>>() {
            @Override
            public void run(List<Model.LogEntry> entries) {
                for (Model.LogEntry e : entries) {
                    appendLog(e);
                }
            }
        }));

        content.addView(Ui.header(this, getString(R.string.section_actions)));
        content.addView(Ui.destructive(Ui.button(this, R.string.uninstall, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                uninstall(t, new Runnable() {
                    @Override
                    public void run() {
                        finish();
                    }
                });
            }
        })));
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

    private void showSettings(int index, List<Model.SettingValue> settings) {
        fields.clear();
        if (settings.isEmpty()) {
            content.addView(Ui.text(this, getString(R.string.none)), index);
            return;
        }
        for (Model.SettingValue s : settings) {
            content.addView(Ui.text(this, s.label + (s.required ? " *" : "")), index++);
            if (s.description != null) {
                content.addView(Ui.text(this, s.description), index++);
            }
            View input = input(s);
            content.addView(input, index++);
        }
        content.addView(Ui.button(this, R.string.save, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                save();
            }
        }), index);
    }

    private View input(final Model.SettingValue s) {
        String current = s.value != null ? s.value : s.defaultValue;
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

    private void save() {
        Map<String, String> values = new HashMap<String, String>();
        for (Map.Entry<String, Field> e : fields.entrySet()) {
            String v = e.getValue().value();
            if (v != null) {
                values.put(e.getKey(), v);
            }
        }
        engine.setSettings(tweak.id, values, result(new Ok<String>() {
            @Override
            public void run(String m) {
                Ui.toast(TweakDetailsActivity.this, getString(R.string.settings_saved));
                reload();
            }
        }));
    }

    private void appendLog(Model.LogEntry e) {
        logLines.add(LogsActivity.format(e));
        while (logLines.size() > MAX_LOG_LINES) {
            logLines.remove(0);
        }
        StringBuilder sb = new StringBuilder();
        for (String l : logLines) {
            sb.append(l).append('\n');
        }
        if (log != null) {
            log.setText(sb);
        }
    }
}
