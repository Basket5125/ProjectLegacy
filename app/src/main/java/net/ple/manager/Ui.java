package net.ple.manager;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;

/** Small helpers for building the framework-only UI in code (no AppCompat, works on API 9). */
final class Ui {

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

    static TextView text(Context c, CharSequence s) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setPadding(0, dp(c, 2), 0, dp(c, 2));
        return t;
    }

    static TextView header(Context c, CharSequence s) {
        TextView t = text(c, s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(c, 12), 0, dp(c, 4));
        return t;
    }

    static TextView warning(Context c, CharSequence s) {
        TextView t = text(c, s);
        t.setTextColor(Color.WHITE);
        t.setBackgroundColor(0xFFB3261E);
        int p = dp(c, 8);
        t.setPadding(p, p, p, p);
        return t;
    }

    static TextView mono(Context c, CharSequence s) {
        TextView t = text(c, s);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        return t;
    }

    static Button button(Context c, int label, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(label);
        b.setOnClickListener(l);
        return b;
    }

    /** Adds a header followed by one line per item, or "none". */
    static void list(LinearLayout parent, int header, List<String> items) {
        Context c = parent.getContext();
        parent.addView(header(c, c.getString(header)));
        if (items == null || items.isEmpty()) {
            parent.addView(text(c, c.getString(R.string.none)));
            return;
        }
        for (String s : items) {
            parent.addView(text(c, "• " + s));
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
