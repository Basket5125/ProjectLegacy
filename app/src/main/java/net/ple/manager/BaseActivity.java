package net.ple.manager;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;
import java.util.Locale;
import net.ple.engine.client.EngineClient;
import net.ple.engine.client.Model;

/**
 * Common frame: own app bar (same look on 2.3 and 5.1, no ActionBar), a left navigation drawer for the main
 * screens (back arrow on sub-screens), a scrolling card column, the engine client, and the shared
 * enable/disable/uninstall flows.
 */
abstract class BaseActivity extends Activity {

    /** Callback body; delivered only while the activity is alive. */
    interface Ok<T> {
        void run(T value);
    }

    protected EngineClient engine;
    protected LinearLayout content;
    private boolean destroyed;
    private DrawerFrame drawer;
    private TextView barTitle;
    private TextView drawerStatus;

    /** Which drawer entry this screen is (its label string id), or 0 for sub-screens with a back arrow. */
    protected abstract int tab();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        engine = Clients.engine(this);
        if (Build.VERSION.SDK_INT >= 21) {
            Lollipop.statusBar(this, Ui.TEAL_DARK);
        }
        LinearLayout screen = Ui.vertical(this);
        screen.setBackgroundColor(Ui.BG);
        screen.addView(appBar(), new LinearLayout.LayoutParams(LinearLayout.LayoutParams.FILL_PARENT, Ui.dp(this, 48)));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        content = new CardColumn(this);
        int p = Ui.dp(this, 16);
        content.setPadding(p, Ui.dp(this, 4), p, Ui.dp(this, 12));
        scroll.addView(content);
        // Holo-style drop shadow under the app bar, drawn over the top of the scrolling content.
        android.widget.FrameLayout body = new android.widget.FrameLayout(this);
        body.addView(scroll);
        View barShadow = new View(this);
        barShadow.setBackgroundDrawable(Ui.shadowDown(0x22));
        body.addView(barShadow, new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.FILL_PARENT, Ui.dp(this, 3)));
        screen.addView(body, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.FILL_PARENT, 0, 1f));
        if (tab() == 0) {
            setContentView(screen);
        } else {
            drawer = new DrawerFrame(this);
            drawer.addView(screen);
            drawer.addView(drawerPanel());
            setContentView(drawer);
        }
        if (tab() != 0) {
            setTitle(tab()); // the manifest label is the app name; the bar shows the screen name
        }
        barTitle.setText(getTitle());
    }

    @Override
    protected void onTitleChanged(CharSequence title, int color) {
        super.onTitleChanged(title, color);
        if (barTitle != null) {
            barTitle.setText(title);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (drawer != null) {
            refreshDrawerStatus();
        }
    }

    @Override
    public void onBackPressed() {
        if (drawer != null && drawer.isOpen()) {
            drawer.close();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        engine.close();
        super.onDestroy();
    }

    protected <T> EngineClient.Result<T> result(final Ok<T> ok) {
        return new EngineClient.Result<T>() {
            @Override
            public void ok(T value) {
                if (!destroyed) {
                    ok.run(value);
                }
            }

            @Override
            public void error(String message) {
                if (!destroyed) {
                    Ui.error(BaseActivity.this, message);
                }
            }
        };
    }

    private View appBar() {
        LinearLayout bar = Ui.horizontal(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundDrawable(Ui.appBarBackground(this));
        ImageView nav = new ImageView(this);
        nav.setImageDrawable(new Icon(this, tab() != 0 ? Icon.Kind.MENU : Icon.Kind.BACK, 0xFFFFFFFF, 24));
        nav.setScaleType(ImageView.ScaleType.CENTER);
        nav.setBackgroundDrawable(Ui.pressable(this, 0x00000000, 0x33FFFFFF, 0, 2));
        nav.setContentDescription(getString(tab() != 0 ? R.string.cd_menu : R.string.cd_back));
        nav.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (drawer != null) {
                    drawer.open();
                } else {
                    finish();
                }
            }
        });
        int size = Ui.dp(this, 48);
        LinearLayout.LayoutParams navLp = new LinearLayout.LayoutParams(size, size);
        bar.addView(nav, navLp);
        barTitle = new TextView(this);
        barTitle.setTextColor(0xFFFFFFFF);
        barTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        barTitle.setSingleLine(true);
        barTitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = Ui.dp(this, 4);
        bar.addView(barTitle, titleLp);
        return bar;
    }

    private View drawerPanel() {
        // Panel = white column + a soft shadow strip on its right edge (Holo-style depth over the scrim).
        LinearLayout frame = Ui.horizontal(this);
        frame.setClickable(true); // swallow touches so they never reach the screen below
        LinearLayout panel = Ui.vertical(this);
        panel.setBackgroundColor(Ui.CARD);
        frame.addView(panel, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.FILL_PARENT, 1f));
        View edge = new View(this);
        edge.setBackgroundDrawable(Ui.shadowRight(0x30));
        frame.addView(edge, new LinearLayout.LayoutParams(Ui.dp(this, 3), LinearLayout.LayoutParams.FILL_PARENT));

        LinearLayout head = Ui.vertical(this);
        head.setBackgroundDrawable(Ui.appBarBackground(this));
        int p = Ui.dp(this, 16);
        head.setPadding(p, Ui.dp(this, 16), p, Ui.dp(this, 12));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_launcher);
        head.addView(logo, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
        TextView name = new TextView(this);
        name.setText(R.string.drawer_title);
        name.setTextColor(0xFFFFFFFF);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        name.setPadding(0, Ui.dp(this, 8), 0, 0);
        head.addView(name);
        drawerStatus = new TextView(this);
        drawerStatus.setTextColor(0xDDFFFFFF);
        drawerStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        drawerStatus.setText(R.string.drawer_status_loading);
        head.addView(drawerStatus);
        panel.addView(head);

        int[] labels = {R.string.nav_tweaks, R.string.nav_browse, R.string.nav_system, R.string.nav_logs,
            R.string.nav_settings};
        Icon.Kind[] icons = {Icon.Kind.TWEAKS, Icon.Kind.BROWSE, Icon.Kind.SYSTEM, Icon.Kind.LOGS, Icon.Kind.SETTINGS};
        final Class<?>[] targets = {MainActivity.class, BrowseActivity.class, SystemActivity.class, LogsActivity.class,
            SettingsActivity.class};
        LinearLayout items = Ui.vertical(this);
        items.setPadding(0, Ui.dp(this, 4), 0, 0);
        for (int i = 0; i < labels.length; i++) {
            final Class<?> target = targets[i];
            final boolean selected = labels[i] == tab();
            LinearLayout item = Ui.horizontal(this);
            item.setGravity(Gravity.CENTER_VERTICAL);
            if (selected) {
                // Holo-like selected state: flat light tint, no pill.
                item.setBackgroundColor(Ui.TEAL_TINT);
            } else {
                item.setBackgroundDrawable(Ui.pressable(this, 0x00000000, 0xFFE4E4E4, 0, 0));
            }
            // After the background: setBackgroundDrawable() replaces the view's padding with the drawable's.
            item.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
            ImageView icon = new ImageView(this);
            icon.setImageDrawable(new Icon(this, icons[i], selected ? Ui.TEAL : Ui.TEXT2, 24));
            item.addView(icon);
            TextView label = new TextView(this);
            label.setText(labels[i]);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            label.setTextColor(selected ? Ui.TEAL : Ui.TEXT);
            if (selected) {
                label.setTypeface(Typeface.DEFAULT_BOLD);
            }
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            labelLp.leftMargin = Ui.dp(this, 16);
            item.addView(label, labelLp);
            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    drawer.close();
                    if (!selected) {
                        startActivity(new Intent(BaseActivity.this, target)
                                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                        overridePendingTransition(0, 0);
                    }
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.FILL_PARENT,
                    Ui.dp(this, 48));
            items.addView(item, lp);
        }
        panel.addView(items);
        return frame;
    }

    /** "Root · iptables · 2 tweaks on" in the drawer header; failures just leave the placeholder. */
    private void refreshDrawerStatus() {
        engine.systemInfo(new EngineClient.Result<Model.SystemInfo>() {
            @Override
            public void ok(final Model.SystemInfo s) {
                engine.listTweaks(new EngineClient.Result<List<Model.TweakInfo>>() {
                    @Override
                    public void ok(List<Model.TweakInfo> tweaks) {
                        int on = 0;
                        for (Model.TweakInfo t : tweaks) {
                            if ("enabled".equals(t.state)) {
                                on++;
                            }
                        }
                        if (destroyed) {
                            return;
                        }
                        String root = getString(s.suType != null ? R.string.drawer_root : R.string.drawer_no_root);
                        String redirect = s.redirectMode != null && !"none".equals(s.redirectMode)
                                ? " · " + ("forwarder".equals(s.redirectMode) ? getString(R.string.drawer_forwarder)
                                        : s.redirectMode) : "";
                        drawerStatus.setText(root + redirect + " · "
                                + getResources().getQuantityString(R.plurals.drawer_tweaks_on, on, on));
                    }

                    @Override
                    public void error(String message) {
                        // Placeholder stays; screens report engine errors themselves.
                    }
                });
            }

            @Override
            public void error(String message) {
                // Placeholder stays; screens report engine errors themselves.
            }
        });
    }

    /** Called after any change; screens reload their data. */
    protected abstract void reload();

    /** Enable shows what will change in the system first (prompt §8); disable offers a cascade if refused. */
    /** Tweaks with an enable/disable under way: their rows show a spinner instead of the toggle. */
    protected final java.util.Set<String> busyTweaks = new java.util.HashSet<String>();

    protected void setEnabled(final Model.TweakInfo t, boolean enable) {
        if (!enable) {
            busyTweaks.add(t.id);
            engine.disable(t.id, false, cascadeOnDependents(new Runnable() {
                @Override
                public void run() {
                    busyTweaks.add(t.id);
                    reload();
                    engine.disable(t.id, true, done());
                }
            }));
            return;
        }
        Runnable doEnable = new Runnable() {
            @Override
            public void run() {
                busyTweaks.add(t.id);
                reload();
                engine.enable(t.id, t.allTraffic, done());
            }
        };
        if (t.allTraffic) {
            confirmAllTraffic(t.name, doEnable);
            reload();
        } else if (t.requires.isEmpty()) {
            doEnable.run();
        } else {
            Ui.confirm(this, getString(R.string.enable_explain_title), explainCapabilities(t.name, t.requires), doEnable);
            // Keep the toggle truthful if the user cancels.
            reload();
        }
    }

    protected void uninstall(final Model.TweakInfo t, final Runnable after) {
        Ui.confirm(this, getString(R.string.uninstall), getString(R.string.uninstall_confirm, t.name), new Runnable() {
            @Override
            public void run() {
                engine.uninstall(t.id, false, cascadeOnDependents(new Runnable() {
                    @Override
                    public void run() {
                        engine.uninstall(t.id, true, result(new Ok<String>() {
                            @Override
                            public void run(String m) {
                                Ui.toast(BaseActivity.this, m);
                                after.run();
                            }
                        }));
                    }
                }, after));
            }
        });
    }

    private EngineClient.Result<String> done() {
        return new EngineClient.Result<String>() {
            @Override
            public void ok(String m) {
                busyTweaks.clear();
                if (!destroyed) {
                    Ui.toast(BaseActivity.this, m);
                    reload();
                }
            }

            @Override
            public void error(String message) {
                busyTweaks.clear();
                if (!destroyed) {
                    Ui.error(BaseActivity.this, message);
                    reload();
                }
            }
        };
    }

    private EngineClient.Result<String> cascadeOnDependents(Runnable cascade) {
        return cascadeOnDependents(cascade, new Runnable() {
            @Override
            public void run() {
                reload();
            }
        });
    }

    /** If the engine refuses because other enabled tweaks depend on this one, offer to include them. */
    private EngineClient.Result<String> cascadeOnDependents(final Runnable cascade, final Runnable after) {
        return new EngineClient.Result<String>() {
            @Override
            public void ok(String m) {
                busyTweaks.clear();
                if (!destroyed) {
                    Ui.toast(BaseActivity.this, m);
                    after.run();
                }
            }

            @Override
            public void error(String message) {
                busyTweaks.clear();
                if (destroyed) {
                    return;
                }
                if (message != null && message.toLowerCase(Locale.US).contains("depend")) {
                    Ui.confirm(BaseActivity.this, getString(R.string.cascade_title),
                            getString(R.string.cascade_message, message), cascade);
                } else {
                    Ui.error(BaseActivity.this, message);
                }
                reload();
            }
        };
    }

    String explainCapabilities(String name, List<String> requires) {
        StringBuilder sb = new StringBuilder(getString(R.string.enable_explain_intro, name)).append("\n\n");
        for (String cap : requires) {
            int id = capabilityText(cap);
            sb.append(id != 0 ? getString(id) : "• " + cap).append('\n');
        }
        return sb.append('\n').append(getString(R.string.enable_explain_outro)).toString();
    }

    /** Capability that lets a tweak see all HTTPS traffic (ADR-0016). */
    static final String ALL_TRAFFIC_CAP = "intercept_all_tls";

    /**
     * Both all-traffic confirmations (ADR-0016) for flows without a wizard page: a dialog whose Continue stays
     * disabled until the checkbox is ticked, then {@link #confirmAllTrafficModal}. {@code onAllow} runs only after
     * both.
     */
    protected void confirmAllTraffic(final String name, final Runnable onAllow) {
        if (isFinishing()) {
            return;
        }
        LinearLayout box = Ui.vertical(this);
        box.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), 0);
        box.addView(Ui.warning(this, getString(R.string.all_traffic_warning)));
        final android.widget.CheckBox check = new android.widget.CheckBox(this);
        check.setText(R.string.all_traffic_checkbox);
        box.addView(check);
        final android.app.AlertDialog d = new android.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.all_traffic_modal_title, name)).setView(box)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.continue_, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface di, int which) {
                        if (check.isChecked()) {
                            confirmAllTrafficModal(name, onAllow);
                        }
                    }
                }).create();
        d.show();
        d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        check.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setEnabled(checked);
            }
        });
    }

    /** The second, modal all-traffic confirmation (ADR-0016); Cancel has the focus. */
    protected void confirmAllTrafficModal(String name, final Runnable onAllow) {
        if (isFinishing()) {
            return;
        }
        android.app.AlertDialog d = new android.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.all_traffic_modal_title, name))
                .setMessage(getString(R.string.all_traffic_modal_text, name))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.all_traffic_allow, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface di, int which) {
                        onAllow.run();
                    }
                }).create();
        d.show();
        d.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).requestFocus();
    }

    /** Plain-language description of a capability id (manifest {@code requires}), or 0 if unknown. */
    static int capabilityText(String cap) {
        if ("root".equals(cap)) {
            return R.string.cap_root;
        } else if ("hosts".equals(cap)) {
            return R.string.cap_hosts;
        } else if ("iptables_redirect".equals(cap)) {
            return R.string.cap_iptables_redirect;
        } else if ("ca_trust".equals(cap)) {
            return R.string.cap_ca_trust;
        } else if ("vpn".equals(cap)) {
            return R.string.cap_vpn;
        } else if ("xposed".equals(cap)) {
            return R.string.cap_xposed;
        } else if (ALL_TRAFFIC_CAP.equals(cap)) {
            return R.string.cap_intercept_all_tls;
        }
        return 0;
    }
}
