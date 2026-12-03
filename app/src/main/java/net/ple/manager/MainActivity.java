package net.ple.manager;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.util.TypedValue;
import android.view.View;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;
import net.ple.engine.client.Model;

/** Tweaks screen (prompt §8.1): installed tweaks with an enable toggle; tap opens details. Launcher activity. */
public final class MainActivity extends BaseActivity {

    private static final String TAG = "PLe";
    private static final int PICK_PLE = 1;

    @Override
    protected int tab() {
        return R.string.nav_tweaks;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Smoke tests (scripts/emu-smoke.sh) wait for this exact marker.
        Log.i(TAG, "PLE_SMOKE_OK sdk=" + Build.VERSION.SDK_INT);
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
        content.addView(Ui.button(this, R.string.install_from_file, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
                startActivityForResult(Intent.createChooser(pick, getString(R.string.install_from_file)), PICK_PLE);
            }
        }));
        if (tweaks.isEmpty()) {
            content.addView(Ui.text(this, getString(R.string.no_tweaks)));
            return;
        }
        for (final Model.TweakInfo t : tweaks) {
            LinearLayout row = Ui.horizontal(this);
            row.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
            CheckBox toggle = new CheckBox(this);
            toggle.setChecked("enabled".equals(t.state));
            toggle.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton b, boolean checked) {
                    setEnabled(t, checked);
                }
            });
            row.addView(toggle);
            LinearLayout labels = Ui.vertical(this);
            TextView name = Ui.text(this, t.name + "  " + t.version);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            labels.addView(name);
            String state = t.error != null ? t.state + ": " + t.error : t.state;
            labels.addView(Ui.text(this, getString(R.string.tweak_row_meta, state, t.author != null ? t.author : "?", t.requestCount)));
            labels.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(MainActivity.this, TweakDetailsActivity.class)
                            .putExtra(TweakDetailsActivity.EXTRA_ID, t.id));
                }
            });
            row.addView(labels, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            content.addView(row);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_PLE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            startActivity(new Intent(this, InstallActivity.class).setData(data.getData()));
        }
    }
}
