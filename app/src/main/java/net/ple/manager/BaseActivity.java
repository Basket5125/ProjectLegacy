package net.ple.manager;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import java.util.List;
import java.util.Locale;
import net.ple.engine.client.EngineClient;
import net.ple.engine.client.Model;

/**
 * Common frame: a tab bar of buttons (TabActivity/ActionBar avoided — simplest thing that works on 2.3 and 5.1),
 * a scrolling content column, the engine client, and the shared enable/disable/uninstall flows.
 */
abstract class BaseActivity extends Activity {

    /** Callback body; delivered only while the activity is alive. */
    interface Ok<T> {
        void run(T value);
    }

    protected EngineClient engine;
    protected LinearLayout content;
    private boolean destroyed;

    /** Which tab this screen is, or 0 for screens without the tab bar. */
    protected abstract int tab();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        engine = Clients.engine(this);
        LinearLayout root = Ui.vertical(this);
        if (tab() != 0) {
            root.addView(tabBar());
        }
        ScrollView scroll = new ScrollView(this);
        content = Ui.vertical(this);
        int p = Ui.dp(this, 10);
        content.setPadding(p, p, p, p);
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.FILL_PARENT, 0, 1f));
        setContentView(root);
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

    private View tabBar() {
        LinearLayout bar = Ui.horizontal(this);
        int[] labels = {R.string.nav_tweaks, R.string.nav_browse, R.string.nav_system, R.string.nav_logs,
            R.string.nav_settings};
        final Class<?>[] targets = {MainActivity.class, BrowseActivity.class, SystemActivity.class, LogsActivity.class,
            SettingsActivity.class};
        for (int i = 0; i < labels.length; i++) {
            final Class<?> target = targets[i];
            Button b = Ui.button(this, labels[i], new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(BaseActivity.this, target).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                }
            });
            // Five tabs must fit 320 px wide screens (ldpi/mdpi 2.3 phones).
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            b.setEnabled(labels[i] != tab());
            bar.addView(b, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        return bar;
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
            // Keep the checkbox truthful if the user cancels.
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
