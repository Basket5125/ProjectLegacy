package net.ple.manager;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import net.ple.engine.client.Model;

/**
 * Optional tweak features (ADR-0015) on the install and details screens: root features first under their own
 * header so the user sees what the tweak may run as root, then other optional features. Unavailable features show
 * a highlighted plain-language note ("Without root: ...").
 */
final class FeatureViews {

    /** Called when the user flips a feature switch (details screen only). */
    interface Toggle {
        void onToggle(Model.FeatureInfo feature, boolean enabled);
    }

    private FeatureViews() {
    }

    /** @param toggle {@code null} on the install screen (read-only) */
    static void add(Context c, ViewGroup content, List<Model.FeatureInfo> features, Toggle toggle) {
        List<Model.FeatureInfo> root = new ArrayList<Model.FeatureInfo>();
        List<Model.FeatureInfo> other = new ArrayList<Model.FeatureInfo>();
        for (Model.FeatureInfo f : features) {
            (f.requires.contains("root") ? root : other).add(f);
        }
        section(c, content, R.string.section_root_features, root, toggle);
        section(c, content, R.string.section_optional_features, other, toggle);
    }

    private static void section(Context c, ViewGroup content, int title, List<Model.FeatureInfo> list,
            Toggle toggle) {
        if (list.isEmpty()) {
            return;
        }
        content.addView(Ui.header(c, c.getString(title)));
        for (Model.FeatureInfo f : list) {
            content.addView(row(c, f, toggle));
            if (f.description != null && f.description.length() > 0) {
                content.addView(Ui.secondary(c, f.description));
            }
            if (!f.available) {
                String note = f.withoutNote != null && f.withoutNote.length() > 0 ? f.withoutNote
                        : (f.reason != null ? f.reason : "");
                int fmt = f.requires.contains("root") ? R.string.feature_without_root : R.string.feature_unavailable;
                content.addView(Ui.warning(c, c.getString(fmt, note)));
            }
        }
    }

    private static LinearLayout row(Context c, final Model.FeatureInfo f, final Toggle toggle) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = Ui.text(c, f.label);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (toggle != null) {
            CheckBox box = Ui.toggle(c);
            box.setChecked(f.enabled);
            box.setEnabled(f.available);
            box.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton b, boolean checked) {
                    toggle.onToggle(f, checked);
                }
            });
            row.addView(box);
        } else {
            row.addView(Ui.secondary(c, c.getString(f.available ? R.string.feature_will_be_on
                    : R.string.feature_will_be_off)));
        }
        return row;
    }
}
