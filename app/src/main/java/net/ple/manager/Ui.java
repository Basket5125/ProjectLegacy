package net.ple.manager;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;

/**
 * Look and helpers of the framework-only UI (no AppCompat, API 9): one calm palette, white rounded cards on a light
 * grey background, sentence-case text, filled teal primary buttons. Screens build views in code through these.
 */
final class Ui {

    static final int TEAL = 0xFF1E6E5A;
    static final int TEAL_DARK = 0xFF15513F;
    static final int TEAL_TINT = 0xFFDDEFE8;
    static final int BG = 0xFFF2F4F3;
    static final int CARD = 0xFFFFFFFF;
    static final int BORDER = 0xFFE0E6E3;
    static final int TEXT = 0xFF1B2421;
    static final int TEXT2 = 0xFF5F6B66;
    static final int RED = 0xFFB3261E;
    static final int RED_TINT = 0xFFFCE8E6;
    static final int GREEN = 0xFF1C7A45;
    static final int GREEN_TINT = 0xFFE2F3E8;
    static final int GREY_TINT = 0xFFECEFEE;

    /** Tag: add this view to the content column as-is (not into a card). */
    static final Object FREE = new Object();
    /** Tag: this header starts a new card. */
    static final Object SECTION = new Object();

    private Ui() {
    }

    static int dp(Context c, int value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, c.getResources().getDisplayMetrics());
    }

    static LinearLayout vertical(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout horizontal(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    static GradientDrawable rounded(Context c, int fill, int strokeColor, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(c, radiusDp));
        if (strokeColor != 0) {
            d.setStroke(Math.max(1, dp(c, 1)), strokeColor);
        }
        return d;
    }

    /** White card with a hairline border and a soft 1dp "shadow" layer below it. */
    static Drawable cardBackground(Context c) {
        LayerDrawable layers = new LayerDrawable(new Drawable[] {
            rounded(c, 0x14000000, 0, 14), rounded(c, CARD, BORDER, 14)});
        layers.setLayerInset(0, 0, dp(c, 1), 0, 0);
        layers.setLayerInset(1, 0, 0, 0, dp(c, 1));
        return layers;
    }

    static LinearLayout cardContainer(Context c) {
        LinearLayout card = vertical(c);
        card.setBackgroundDrawable(cardBackground(c));
        int p = dp(c, 16);
        card.setPadding(p, dp(c, 12), p, dp(c, 14));
        return card;
    }

    /** Layout params of a top-level block in the content column (8dp gap). */
    static LinearLayout.LayoutParams blockParams(Context c) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.FILL_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 10);
        return lp;
    }

    static TextView text(Context c, CharSequence s) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        t.setTextColor(TEXT);
        t.setLineSpacing(0, 1.1f);
        t.setPadding(0, dp(c, 3), 0, dp(c, 3));
        return t;
    }

    static TextView secondary(Context c, CharSequence s) {
        TextView t = text(c, s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTextColor(TEXT2);
        return t;
    }

    static TextView title(Context c, CharSequence s) {
        TextView t = text(c, s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** Section header: starts a new card in the content column. */
    static TextView header(Context c, CharSequence s) {
        TextView t = text(c, s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(TEAL);
        t.setPadding(0, dp(c, 2), 0, dp(c, 6));
        t.setTag(SECTION);
        return t;
    }

    /** Soft red banner for errors and important notices. */
    static TextView warning(Context c, CharSequence s) {
        TextView t = text(c, s);
        t.setTextColor(RED);
        t.setBackgroundDrawable(rounded(c, RED_TINT, 0xFFF4C7C3, 12));
        int p = dp(c, 14);
        t.setPadding(p, dp(c, 12), p, dp(c, 12));
        t.setTag(FREE);
        return t;
    }

    static TextView mono(Context c, CharSequence s) {
        TextView t = text(c, s);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        t.setTextColor(TEXT2);
        return t;
    }

    /** Filled teal primary button with rounded corners; never all-caps. */
    static Button button(Context c, int label, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(label);
        b.setOnClickListener(l);
        b.setTransformationMethod(null);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTextColor(0xFFFFFFFF);
        b.setBackgroundDrawable(pressable(c, TEAL, TEAL_DARK, 0, 12));
        int p = dp(c, 16);
        b.setPadding(p, dp(c, 11), p, dp(c, 11));
        b.setMinHeight(dp(c, 44));
        return b;
    }

    /** Outlined secondary button. */
    static Button secondaryButton(Context c, int label, View.OnClickListener l) {
        Button b = button(c, label, l);
        b.setTextColor(TEAL);
        b.setBackgroundDrawable(pressable(c, CARD, TEAL_TINT, 0xFFB9D6CC, 12));
        return b;
    }

    /** Restyles a button for destructive actions (red text on a light outline). */
    static Button destructive(Button b) {
        Context c = b.getContext();
        b.setTextColor(RED);
        b.setBackgroundDrawable(pressable(c, CARD, RED_TINT, 0xFFF0C4C0, 12));
        return b;
    }

    static StateListDrawable pressable(Context c, int normal, int pressed, int stroke, int radiusDp) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[] {android.R.attr.state_pressed}, rounded(c, pressed, stroke, radiusDp));
        s.addState(new int[] {-android.R.attr.state_enabled}, rounded(c, 0xFFD5DBD8, 0, radiusDp));
        s.addState(new int[0], rounded(c, normal, stroke, radiusDp));
        return s;
    }

    /** Small rounded status label. */
    static TextView chip(Context c, CharSequence s, int fg, int bg) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(fg);
        t.setBackgroundDrawable(rounded(c, bg, 0, 10));
        t.setPadding(dp(c, 9), dp(c, 2), dp(c, 9), dp(c, 3));
        return t;
    }

    /** Chip for a tweak state: enabled / disabled / error. */
    static TextView stateChip(Context c, String state) {
        if ("enabled".equals(state)) {
            return chip(c, c.getString(R.string.state_enabled), GREEN, GREEN_TINT);
        }
        if ("error".equals(state)) {
            return chip(c, c.getString(R.string.state_error), RED, RED_TINT);
        }
        return chip(c, c.getString(R.string.state_disabled), TEXT2, GREY_TINT);
    }

    static CheckBox toggle(Context c) {
        return PillSwitch.style(new CheckBox(c));
    }

    /** Row of views with a small gap, vertically centered. */
    static LinearLayout row(Context c, View... views) {
        LinearLayout r = horizontal(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        for (View v : views) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(c, 6);
            r.addView(v, lp);
        }
        return r;
    }

    /**
     * Capability lines from the engine ({@code "id STATE [reason]"}) as rows: name, optional reason, state chip.
     */
    static void capabilities(LinearLayout parent, int header, List<String> items) {
        Context c = parent.getContext();
        parent.addView(header(c, c.getString(header)));
        if (items == null || items.isEmpty()) {
            parent.addView(secondary(c, c.getString(R.string.none)));
            return;
        }
        for (String line : items) {
            String[] parts = line.split(" ", 3);
            String state = parts.length > 1 ? parts[1] : "";
            TextView chip;
            if ("ACTIVE".equals(state) || "AVAILABLE".equals(state)) {
                chip = chip(c, c.getString(R.string.cap_state_active), GREEN, GREEN_TINT);
            } else if ("UNSUPPORTED".equals(state)) {
                chip = chip(c, c.getString(R.string.cap_state_unsupported), RED, RED_TINT);
            } else {
                chip = chip(c, c.getString(R.string.cap_state_setup), TEXT2, GREY_TINT);
            }
            LinearLayout row = horizontal(c);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout labels = vertical(c);
            labels.addView(text(c, parts[0].replace('_', ' ')));
            if (parts.length > 2) {
                labels.addView(secondary(c, parts[2]));
            }
            row.addView(labels, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(chip);
            row.setPadding(0, dp(c, 2), 0, dp(c, 2));
            parent.addView(row);
        }
    }

    /** Adds a header followed by one line per item, or "none". */
    static void list(LinearLayout parent, int header, List<String> items) {
        Context c = parent.getContext();
        parent.addView(header(c, c.getString(header)));
        if (items == null || items.isEmpty()) {
            parent.addView(secondary(c, c.getString(R.string.none)));
            return;
        }
        for (String s : items) {
            parent.addView(text(c, "•  " + s));
        }
    }

    static void toast(Context c, CharSequence s) {
        Toast.makeText(c, s, Toast.LENGTH_LONG).show();
    }

    static void error(Activity a, String message) {
        if (!a.isFinishing()) {
            new AlertDialog.Builder(a).setMessage(a.getString(R.string.error_prefix, message))
                    .setPositiveButton(R.string.ok, null).show();
        }
    }

    /** Plain-language confirmation before any action that changes the system (prompt §8). */
    static void confirm(Activity a, CharSequence title, CharSequence message, final Runnable onOk) {
        if (a.isFinishing()) {
            return;
        }
        new AlertDialog.Builder(a).setTitle(title).setMessage(message)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.continue_, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        onOk.run();
                    }
                }).show();
    }
}
