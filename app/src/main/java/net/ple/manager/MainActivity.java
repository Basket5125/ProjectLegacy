package net.ple.manager;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;
import net.ple.engine.client.Model;

/** Tweaks screen (prompt §8.1): installed tweaks with an enable toggle; tap opens details. Launcher activity. */
public final class MainActivity extends BaseActivity {

    private static final String TAG = "PLe";
    private static final int PICK_PLE = 1;
    /** Set by the setup wizard's "Install a tweak from file": open the file picker right away. */
    static final String EXTRA_PICK_FILE = "net.ple.manager.PICK_FILE";

    @Override
    protected int tab() {
        return R.string.nav_tweaks;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final android.content.Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                // Java crashes of the UI and crashes the engine has not reported yet.
                net.ple.engine.crash.CrashReports.scanAndNotify(app);
                // New PLE and tweak versions: checked now if the last check is over an hour old.
                net.ple.engine.UpdateCheckReceiver.soon(app);
            }
        }, "ple-crash-scan").start();
        // Smoke tests (scripts/emu-smoke.sh) wait for this exact marker.
        Log.i(TAG, "PLE_SMOKE_OK sdk=" + Build.VERSION.SDK_INT);
        if (!SetupActivity.isDone(this)) {
            // First launch: the wizard guides the user until PLE works, then comes back here.
            startActivity(new Intent(this, SetupActivity.class));
            finish();
            return;
        }
        if (savedInstanceState == null && getIntent().getBooleanExtra(EXTRA_PICK_FILE, false)) {
            pickFile().onClick(null);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    @Override
    protected void reload() {
        engine.listTweaks(result(new Ok<List<Model.TweakInfo>>() {
            @Override
            public void run(List<Model.TweakInfo> tweaks) {
                show(tweaks);
            }
        }));
    }

    private void show(List<Model.TweakInfo> tweaks) {
        content.removeAllViews();
        if (tweaks.isEmpty()) {
            content.addView(emptyState());
            return;
        }
        // Grouped like a package list: problems first, then what is on, then what is off.
        String[] states = {"error", "enabled", "disabled"};
        int[] headers = {R.string.main_section_errors, R.string.main_section_enabled, R.string.main_section_disabled};
        for (int i = 0; i < states.length; i++) {
            boolean first = true;
            for (final Model.TweakInfo t : tweaks) {
                boolean match = states[i].equals(t.state) || (i == 2 && !"error".equals(t.state)
                        && !"enabled".equals(t.state));
                if (!match) {
                    continue;
                }
                if (first) {
                    content.addView(Ui.header(this, getString(headers[i])));
                    first = false;
                }
                content.addView(tweakRow(t));
            }
        }
        Button install = Ui.secondaryButton(this, R.string.install_from_file, pickFile());
        install.setTag(Ui.FREE);
        content.addView(install);
    }

    /** One row per tweak: icon, name, "version · author · requests" (or the error), pill toggle on the right. */
    private View tweakRow(final Model.TweakInfo t) {
        final CheckBox toggle = Ui.toggle(this);
        toggle.setChecked("enabled".equals(t.state));
        toggle.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, final boolean checked) {
                // Swapped after the click is handled: a spinner until the list is rebuilt.
                toggle.post(new Runnable() {
                    @Override
                    public void run() {
                        Ui.busy(toggle);
                        setEnabled(t, checked);
                    }
                });
            }
        });
        View right = busyTweaks.contains(t.id) ? Ui.spinner(this) : toggle;
        String line = t.error != null ? t.error
                : getString(R.string.tweak_card_meta, t.version, t.author != null ? t.author : "?")
                        + (t.requestCount > 0 ? " · " + getString(R.string.requests_count, t.requestCount) : "");
        return Ui.listRow(this, t.iconPath, t.name, line, t.error != null ? Ui.RED : 0, right,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(MainActivity.this, TweakDetailsActivity.class)
                                .putExtra(TweakDetailsActivity.EXTRA_ID, t.id));
                    }
                });
    }

    private View emptyState() {
        LinearLayout box = Ui.vertical(this);
        box.setTag(Ui.FREE);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(Ui.dp(this, 24), Ui.dp(this, 40), Ui.dp(this, 24), Ui.dp(this, 24));
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(new Icon(this, Icon.Kind.TWEAKS, Ui.TEAL, 64));
        icon.setBackgroundDrawable(Ui.rounded(this, Ui.TEAL_TINT, 0, 48));
        int pad = Ui.dp(this, 16);
        icon.setPadding(pad, pad, pad, pad);
        box.addView(icon, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        TextView title = Ui.title(this, getString(R.string.empty_title));
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        title.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 4));
        box.addView(title);
        TextView text = Ui.secondary(this, getString(R.string.empty_text));
        text.setGravity(Gravity.CENTER_HORIZONTAL);
        box.addView(text);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.FILL_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 20);
        box.addView(Ui.button(this, R.string.install_from_file, pickFile()), lp);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.FILL_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp2.topMargin = Ui.dp(this, 8);
        box.addView(Ui.secondaryButton(this, R.string.nav_browse, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, BrowseActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            }
        }), lp2);
        return box;
    }

    private View.OnClickListener pickFile() {
        return new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
                startActivityForResult(Intent.createChooser(pick, getString(R.string.install_from_file)), PICK_PLE);
            }
        };
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_PLE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            startActivity(new Intent(this, InstallActivity.class).setData(data.getData()));
        }
    }
}
