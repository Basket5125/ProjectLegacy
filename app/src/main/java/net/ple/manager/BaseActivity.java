package net.ple.manager;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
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
        screen.addView(appBar(), new LinearLayout.LayoutParams(LinearLayout.LayoutParams.FILL_PARENT, Ui.dp(this, 56)));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        content = new CardColumn(this);
        int p = Ui.dp(this, 12);
        content.setPadding(p, p, p, Ui.dp(this, 4));
        scroll.addView(content);
        // Holo-style drop shadow under the app bar, drawn over the top of the scrolling content.
        android.widget.FrameLayout body = new android.widget.FrameLayout(this);
        body.addView(scroll);
        View barShadow = new View(this);
        barShadow.setBackgroundDrawable(Ui.shadowDown(0x38));
        body.addView(barShadow, new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.FILL_PARENT, Ui.dp(this, 6)));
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
        nav.setBackgroundDrawable(Ui.pressable(this, 0x00000000, 0x33FFFFFF, 0, 24));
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
        navLp.leftMargin = Ui.dp(this, 4);
        bar.addView(nav, navLp);
        barTitle = new TextView(this);
        barTitle.setTextColor(0xFFFFFFFF);
        barTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        barTitle.setTypeface(Typeface.DEFAULT_BOLD);
        barTitle.setSingleLine(true);
        barTitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = Ui.dp(this, 12);
        bar.addView(barTitle, titleLp);
        return bar;
    }

    private View drawerPanel() {
        // Panel = white column + a soft shadow strip on its right edge (Holo-style depth over the scrim).
        LinearLayout frame = Ui.horizontal(this);
        frame.setClickable(true); // swallow touches so they never reach the screen below
        LinearLayout panel = Ui.vertical(this);
        panel.setBackgroundDrawable(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {Ui.CARD, 0xFFF6F8F7}));
        frame.addView(panel, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.FILL_PARENT, 1f));
        View edge = new View(this);
        edge.setBackgroundDrawable(Ui.shadowRight(0x40));
        frame.addView(edge, new LinearLayout.LayoutParams(Ui.dp(this, 6), LinearLayout.LayoutParams.FILL_PARENT));

        LinearLayout head = Ui.vertical(this);
        LayerDrawable headBg = new LayerDrawable(new Drawable[] {
            new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xFF2F9077, Ui.TEAL, 0xFF185C4A}),
            Ui.line(0x2EFFFFFF, Math.max(1, Ui.dp(this, 1)), true),
            Ui.line(0xFF0F3D30, Math.max(1, Ui.dp(this, 1)), false)});
        head.setBackgroundDrawable(headBg);
        int p = Ui.dp(this, 20);
        head.setPadding(p, Ui.dp(this, 28), p, Ui.dp(this, 18));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_launcher);
        head.addView(logo, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
        TextView name = new TextView(this);
        name.setText(R.string.drawer_title);
        name.setTextColor(0xFFFFFFFF);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        name.setShadowLayer(2f, 0f, 1f, 0x55000000);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setPadding(0, Ui.dp(this, 10), 0, 0);
        head.addView(name);
        drawerStatus = new TextView(this);
        drawerStatus.setTextColor(0xDDFFFFFF);
        drawerStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        drawerStatus.setText(R.string.drawer_status_loading);
        head.addView(drawerStatus);
        panel.addView(head);

        int[] labels = {R.string.nav_tweaks, R.string.nav_browse, R.string.nav_system, R.string.nav_logs,
            R.string.nav_settings};
        Icon.Kind[] icons = {Icon.Kind.TWEAKS, Icon.Kind.BROWSE, Icon.Kind.SYSTEM, Icon.Kind.LOGS, Icon.Kind.SETTINGS};
        final Class<?>[] targets = {MainActivity.class, BrowseActivity.class, SystemActivity.class, LogsActivity.class,
            SettingsActivity.class};
        LinearLayout items = Ui.vertical(this);
        items.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), 0);
        for (int i = 0; i < labels.length; i++) {
            final Class<?> target = targets[i];
            final boolean selected = labels[i] == tab();
            LinearLayout item = Ui.horizontal(this);
            item.setGravity(Gravity.CENTER_VERTICAL);
            if (selected) {
                // Holo-like selected state: soft teal gradient pill with a hairline border and inner top highlight.
                LayerDrawable sel = new LayerDrawable(new Drawable[] {
                    Ui.gradient(this, 0xFFE6F4EF, 0xFFD2EAE1, 0xFFB9D9CD, 24),
                    Ui.line(0x99FFFFFF, Math.max(1, Ui.dp(this, 1)), true)});
                sel.setLayerInset(1, Ui.dp(this, 14), Math.max(1, Ui.dp(this, 1)), Ui.dp(this, 14), 0);
                item.setBackgroundDrawable(sel);
            } else {
                item.setBackgroundDrawable(Ui.pressable(this, 0x00000000, Ui.GREY_TINT, 0, 24));
            }
            // After the background: setBackgroundDrawable() replaces the view's padding with the drawable's (the
            // selected pill has insets), which shifted the selected item's icon and label left.
            item.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
            ImageView icon = new ImageView(this);
            icon.setImageDrawable(new Icon(this, icons[i], selected ? Ui.TEAL : Ui.TEXT2, 24));
            item.addView(icon);
            TextView label = new TextView(this);
            label.setText(labels[i]);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            label.setTextColor(selected ? Ui.TEAL : Ui.TEXT);
            if (selected) {
                label.setTypeface(Typeface.DEFAULT_BOLD);
            }
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            labelLp.leftMargin = Ui.dp(this, 20);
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
            lp.bottomMargin = Ui.dp(this, 2);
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
    protected void setEnabled(final Model.TweakInfo t, boolean enable) {
        if (!enable) {
            engine.disable(t.id, false, cascadeOnDependents(new Runnable() {
                @Override
                public void run() {
                    engine.disable(t.id, true, done());
                }
            }));
            return;
        }
        Runnable doEnable = new Runnable() {
            @Override
            public void run() {
                engine.enable(t.id, done());
            }
        };
        if (t.requires.isEmpty()) {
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
        return result(new Ok<String>() {
            @Override
            public void run(String m) {
                Ui.toast(BaseActivity.this, m);
                reload();
            }
        });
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
                if (!destroyed) {
                    Ui.toast(BaseActivity.this, m);
                    after.run();
                }
            }

            @Override
            public void error(String message) {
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

    /** Plain-language description of a capability id (manifest {@code requires}), or 0 if unknown. */
    private static int capabilityText(String cap) {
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
        }
        return 0;
    }
}
