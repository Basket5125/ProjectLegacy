package net.ple.manager;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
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
    static final int TEAL_LIGHT = 0xFF2B8A71;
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
        LinearLayout l = new Spaced(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout horizontal(Context c) {
        LinearLayout l = new Spaced(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    /**
     * LinearLayout that keeps buttons apart: a button that is not the first child gets an 8dp gap before it (left in a
     * row, top in a column). Every container made by {@link #vertical}/{@link #horizontal} uses it, so no screen can
     * end up with buttons glued together.
     */
    static final class Spaced extends LinearLayout {
        Spaced(Context c) {
            super(c);
        }

        @Override
        public void addView(View child, int index, android.view.ViewGroup.LayoutParams params) {
            if (child instanceof Button && getChildCount() > 0) {
                LinearLayout.LayoutParams lp = params instanceof LinearLayout.LayoutParams
                        ? (LinearLayout.LayoutParams) params : generateDefaultLayoutParams();
                if (getOrientation() == HORIZONTAL) {
                    lp.leftMargin = Math.max(lp.leftMargin, dp(getContext(), 8));
                } else {
                    lp.topMargin = Math.max(lp.topMargin, dp(getContext(), 8));
                }
                params = lp;
            }
            super.addView(child, index, params);
        }
    }

    /** Equal-width row of buttons with 8dp gaps. */
    static LinearLayout buttonRow(Context c, Button... buttons) {
        LinearLayout r = horizontal(c);
        for (Button b : buttons) {
            r.addView(b, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        return r;
    }

    static GradientDrawable gradient(Context c, int top, int bottom, int strokeColor, int radiusDp) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {top, bottom});
        d.setCornerRadius(dp(c, radiusDp));
        if (strokeColor != 0) {
            d.setStroke(Math.max(1, dp(c, 1)), strokeColor);
        }
        return d;
    }

    /** Vertical fade from {@code alpha} black to transparent: drop shadow under bars (Holo style, no elevation). */
    static GradientDrawable shadowDown(int alpha) {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {alpha << 24, 0});
    }

    /** Horizontal fade from {@code alpha} black to transparent: shadow on the right edge of the drawer. */
    static GradientDrawable shadowRight(int alpha) {
        return new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[] {alpha << 24, 0});
    }

    /** App bar: teal top-to-bottom gradient with a 1px light highlight at the top and a 1px dark bottom edge. */
    static Drawable appBarBackground(Context c) {
        int px = Math.max(1, dp(c, 1));
        LayerDrawable l = new LayerDrawable(new Drawable[] {
            new ColorDrawable(0xFF0F3D30), gradient(c, TEAL_LIGHT, TEAL, 0, 0), line(0x2EFFFFFF, px, true)});
        l.setLayerInset(1, 0, 0, 0, px);
        return l;
    }

    /** Paints a {@code px}-high line at the top (or bottom) of its bounds and nothing else. */
    static Drawable line(int color, int px, boolean top) {
        return new LineDrawable(color, px, top);
    }

    /**
     * 1px highlight/edge line. Has a {@link Drawable.ConstantState}: on Android 5.x a StateListDrawable mutates its
     * LayerDrawable children, which clones every layer through its constant state (null there = NPE at startup).
     */
    static final class LineDrawable extends Drawable {
        private final int color;
        private final int px;
        private final boolean top;
        private final Paint paint = new Paint();

        LineDrawable(int color, int px, boolean top) {
            this.color = color;
            this.px = px;
            this.top = top;
            paint.setColor(color);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            int y = top ? b.top : b.bottom - px;
            canvas.drawRect(b.left, y, b.right, y + px, paint);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
            paint.setColorFilter(cf);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        @Override
        public ConstantState getConstantState() {
            return new ConstantState() {
                @Override
                public Drawable newDrawable() {
                    return new LineDrawable(color, px, top);
                }

                @Override
                public int getChangingConfigurations() {
                    return 0;
                }
            };
        }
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

    /**
     * White card with Holo-style depth: three stacked translucent layers form a soft drop shadow that is stronger at
     * the bottom; the card has a barely visible top-to-bottom gradient and a hairline border.
     */
    static Drawable cardBackground(Context c) {
        int s1 = Math.max(1, dp(c, 1));
        int s3 = dp(c, 3);
        LayerDrawable layers = new LayerDrawable(new Drawable[] {
            rounded(c, 0x0A000000, 0, 15), rounded(c, 0x10000000, 0, 14), rounded(c, 0x18000000, 0, 14),
            gradient(c, CARD, 0xFFF7F9F8, BORDER, 14)});
        layers.setLayerInset(0, 0, s1, 0, 0);
        layers.setLayerInset(1, 0, s1, 0, s1);
        layers.setLayerInset(2, s1, s1, s1, s1 + s1);
        layers.setLayerInset(3, 0, 0, 0, s3);
        return layers;
    }

    static LinearLayout cardContainer(Context c) {
        LinearLayout card = vertical(c);
        card.setBackgroundDrawable(cardBackground(c));
        int p = dp(c, 16);
        card.setPadding(p, dp(c, 12), p, dp(c, 17)); // +3dp for the shadow under the card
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
        b.setBackgroundDrawable(raised(c, TEAL_LIGHT, TEAL, TEAL_DARK, 0xFF0F3D30, 0x40FFFFFF, 0));
        int p = dp(c, 16);
        b.setPadding(p, dp(c, 11), p, dp(c, 11));
        b.setMinHeight(dp(c, 44));
        return b;
    }

    /** Outlined secondary button. */
    static Button secondaryButton(Context c, int label, View.OnClickListener l) {
        Button b = button(c, label, l);
        b.setTextColor(TEAL);
        b.setBackgroundDrawable(raised(c, CARD, 0xFFEFF4F2, TEAL_TINT, 0xFFB9D6CC, 0xFFFFFFFF, 0xFFC9DFD7));
        // setBackgroundDrawable() replaced the padding set in button(); restore it.
        int p = dp(c, 16);
        b.setPadding(p, dp(c, 11), p, dp(c, 11));
        return b;
    }

    /**
     * Holo-like raised button: gradient body with a light 1px top highlight on a darker 2dp bottom edge; pressed =
     * flat darker body pushed down onto the edge; focused = teal outline; disabled = flat grey.
     */
    static StateListDrawable raised(Context c, int top, int bottom, int pressed, int edge, int highlight, int stroke) {
        int r = 12;
        int e = Math.max(2, dp(c, 2));
        int px = Math.max(1, dp(c, 1));
        LayerDrawable normal = new LayerDrawable(new Drawable[] {
            rounded(c, edge, 0, r), gradient(c, top, bottom, stroke, r), line(highlight, px, true)});
        normal.setLayerInset(1, 0, 0, 0, e);
        normal.setLayerInset(2, dp(c, 8), px, dp(c, 8), 0);
        LayerDrawable down = new LayerDrawable(new Drawable[] {gradient(c, pressed, pressed, stroke, r)});
        down.setLayerInset(0, 0, e, 0, 0);
        LayerDrawable focused = new LayerDrawable(new Drawable[] {
            rounded(c, edge, 0, r), gradient(c, top, bottom, TEAL, r)});
        focused.setLayerInset(1, 0, 0, 0, e);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[] {android.R.attr.state_pressed}, down);
        s.addState(new int[] {-android.R.attr.state_enabled}, rounded(c, 0xFFD5DBD8, 0, r));
        s.addState(new int[] {android.R.attr.state_focused}, focused);
        s.addState(new int[0], normal);
        return s;
    }

    /** Restyles a button for destructive actions (red text on a light outline). */
    static Button destructive(Button b) {
        Context c = b.getContext();
        b.setTextColor(RED);
        b.setBackgroundDrawable(raised(c, CARD, 0xFFFFF5F4, RED_TINT, 0xFFE7B5B0, 0xFFFFFFFF, 0xFFF0C4C0));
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
            labels.addView(text(c, capabilityName(c, parts[0])));
            if (parts.length > 2) {
                labels.addView(secondary(c, parts[2]));
            }
            row.addView(labels, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(chip);
            row.setPadding(0, dp(c, 2), 0, dp(c, 2));
            parent.addView(row);
        }
    }

    /** Human name of a capability id from the engine. */
    static String capabilityName(Context c, String id) {
        if ("root".equals(id)) {
            return c.getString(R.string.capname_root);
        }
        if ("ca_trust".equals(id)) {
            return c.getString(R.string.capname_ca_trust);
        }
        if ("iptables_redirect".equals(id)) {
            return c.getString(R.string.capname_redirect);
        }
        if ("hosts".equals(id)) {
            return c.getString(R.string.capname_hosts);
        }
        if ("vpn".equals(id)) {
            return c.getString(R.string.capname_vpn);
        }
        return id.replace('_', ' ');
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
