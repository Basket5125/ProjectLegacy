package net.ple.manager;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.ple.engine.client.EngineClient;

/**
 * Picks apps for a package-list setting (TLSFix's {@code includedApps}, ADR-0016): every installed app with a
 * checkbox, a filter field and Save. The selection is saved to the tweak right away as a comma-separated list.
 * The pseudo entry {@link #MEDIA_SERVER} stands for Android's media server, which opens streamed video and audio.
 */
public class AppPickerActivity extends Activity {

    static final String EXTRA_TWEAK = "tweak";
    static final String EXTRA_KEY = "key";
    static final String EXTRA_VALUE = "value";
    /** Same string as the engine's TlsFixCapability.MEDIA_SERVER. */
    static final String MEDIA_SERVER = "@mediaserver";

    private static final class App {
        final String pkg;
        final String label;
        final ApplicationInfo info;

        App(String pkg, String label, ApplicationInfo info) {
            this.pkg = pkg;
            this.label = label;
            this.info = info;
        }
    }

    private final List<App> all = new ArrayList<App>();
    private final List<App> shown = new ArrayList<App>();
    private final Set<String> selected = new LinkedHashSet<String>();
    private final Map<String, Drawable> icons = new HashMap<String, Drawable>();
    private Adapter adapter;
    private TextView status;
    private String tweakId;
    private String key;
    private String filter = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        tweakId = getIntent().getStringExtra(EXTRA_TWEAK);
        key = getIntent().getStringExtra(EXTRA_KEY);
        if (tweakId == null || key == null) {
            finish();
            return;
        }
        String value = getIntent().getStringExtra(EXTRA_VALUE);
        if (value != null) {
            for (String p : value.split("[,;\\s]+")) {
                if (p.length() > 0) {
                    selected.add(p);
                }
            }
        }
        setTitle(R.string.pick_apps_title);

        LinearLayout root = Ui.vertical(this);
        root.setBackgroundColor(Ui.BG);
        int p = Ui.dp(this, 12);
        root.setPadding(p, p, p, p);
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setHint(R.string.pick_apps_filter);
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                filter = s.toString().trim().toLowerCase(java.util.Locale.getDefault());
                refilter();
            }
        });
        root.addView(search);
        status = Ui.secondary(this, getString(R.string.pick_apps_loading));
        root.addView(status);
        ListView list = new ListView(this);
        adapter = new Adapter();
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.FILL_PARENT, 0, 1f));
        root.addView(Ui.button(this, R.string.save, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                save(Ui.busy(v));
            }
        }));
        setContentView(root);
        load();
    }

    /** Reads the installed apps off the main thread (labels are slow on old phones). */
    private void load() {
        final PackageManager pm = getPackageManager();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<App> apps = new ArrayList<App>();
                for (ApplicationInfo info : pm.getInstalledApplications(0)) {
                    if (info.packageName.equals(getPackageName())) {
                        continue; // PLE never goes through TLSFix
                    }
                    CharSequence label = info.loadLabel(pm);
                    apps.add(new App(info.packageName, label != null ? label.toString() : info.packageName, info));
                }
                final Collator collator = Collator.getInstance();
                Collections.sort(apps, new Comparator<App>() {
                    @Override
                    public int compare(App a, App b) {
                        boolean sa = (a.info.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                        boolean sb = (b.info.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                        if (sa != sb) {
                            return sa ? 1 : -1; // the user's own apps first
                        }
                        return collator.compare(a.label, b.label);
                    }
                });
                apps.add(0, new App(MEDIA_SERVER, getString(R.string.pick_apps_media_server), null));
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        all.clear();
                        all.addAll(apps);
                        refilter();
                    }
                });
            }
        }, "app-picker").start();
    }

    private void refilter() {
        shown.clear();
        for (App a : all) {
            if (filter.length() == 0 || a.label.toLowerCase(java.util.Locale.getDefault()).contains(filter)
                    || a.pkg.contains(filter)) {
                shown.add(a);
            }
        }
        // Checked apps first, so the current selection is visible without scrolling.
        List<App> checked = new ArrayList<App>();
        List<App> rest = new ArrayList<App>();
        for (App a : shown) {
            (selected.contains(a.pkg) ? checked : rest).add(a);
        }
        shown.clear();
        shown.addAll(checked);
        shown.addAll(rest);
        status.setText(getString(R.string.pick_apps_count, selected.size()));
        adapter.notifyDataSetChanged();
    }

    private void save(final Runnable idle) {
        StringBuilder value = new StringBuilder();
        for (String pkg : selected) {
            if (value.length() > 0) {
                value.append(',');
            }
            value.append(pkg);
        }
        Map<String, String> values = new HashMap<String, String>();
        values.put(key, value.toString());
        Clients.engine(this).setSettings(tweakId, values, new EngineClient.Result<String>() {
            @Override
            public void ok(String m) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        Ui.toast(AppPickerActivity.this, getString(R.string.settings_saved));
                        setResult(RESULT_OK);
                        finish();
                    }
                });
            }

            @Override
            public void error(final String message) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        idle.run();
                        Ui.toast(AppPickerActivity.this, message);
                    }
                });
            }
        });
    }

    private final class Adapter extends BaseAdapter {
        @Override
        public int getCount() {
            return shown.size();
        }

        @Override
        public Object getItem(int position) {
            return shown.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Row row = convertView instanceof Row ? (Row) convertView : new Row();
            row.bind(shown.get(position));
            return row;
        }
    }

    /** One app: icon, label and package, checkbox; a tap anywhere toggles it. */
    private final class Row extends LinearLayout {
        private final ImageView icon;
        private final TextView label;
        private final TextView pkg;
        private final CheckBox box;
        private App app;

        Row() {
            super(AppPickerActivity.this);
            setOrientation(HORIZONTAL);
            setGravity(android.view.Gravity.CENTER_VERTICAL);
            int p = Ui.dp(getContext(), 6);
            setPadding(p, p, p, p);
            icon = new ImageView(getContext());
            int size = Ui.dp(getContext(), 36);
            addView(icon, new LayoutParams(size, size));
            LinearLayout texts = Ui.vertical(getContext());
            texts.setPadding(Ui.dp(getContext(), 10), 0, 0, 0);
            label = Ui.text(getContext(), "");
            pkg = Ui.caption(getContext(), "");
            texts.addView(label);
            texts.addView(pkg);
            addView(texts, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            box = new CheckBox(getContext());
            box.setClickable(false);
            box.setFocusable(false);
            addView(box);
            setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (app == null) {
                        return;
                    }
                    if (!selected.remove(app.pkg)) {
                        selected.add(app.pkg);
                    }
                    box.setChecked(selected.contains(app.pkg));
                    status.setText(getString(R.string.pick_apps_count, selected.size()));
                }
            });
        }

        void bind(App a) {
            app = a;
            label.setText(a.label);
            pkg.setText(MEDIA_SERVER.equals(a.pkg) ? getString(R.string.pick_apps_media_server_note) : a.pkg);
            box.setChecked(selected.contains(a.pkg));
            Drawable d = icons.get(a.pkg);
            if (d == null && a.info != null) {
                d = a.info.loadIcon(getPackageManager());
                icons.put(a.pkg, d);
            }
            if (d != null) {
                icon.setImageDrawable(d);
            } else {
                icon.setImageResource(android.R.drawable.ic_media_play);
            }
        }
    }
}
