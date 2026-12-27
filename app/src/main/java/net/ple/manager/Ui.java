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
 * Look and helpers of the framework-only UI (no AppCompat, API 9), classic Holo Light: flat list rows with 1px
 * dividers, small-caps section labels over a thin rule, 2dp corners at most, compact 16/14/12sp text, flat teal
 * primary buttons. Screens build views in code through these.
 */
final class Ui {

    static final int TEAL = 0xFF1E6E5A;
    static final int TEAL_DARK = 0xFF15513F;
    static final int TEAL_TINT = 0xFFDDEFE8;
    static final int TEAL_LIGHT = 0xFF2B8A71;
    static final int BG = 0xFFFAFAFA;
    static final int CARD = 0xFFFFFFFF;
    static final int BORDER = 0xFFDDDDDD;
    /** Holo-style section underline. */
    static final int RULE = 0xFF9CC7BA;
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

    /** App bar: flat teal with a 1px darker bottom edge. */
    static Drawable appBarBackground(Context c) {
        return new LayerDrawable(new Drawable[] {new ColorDrawable(TEAL), line(TEAL_DARK, Math.max(1, dp(c, 1)), false)});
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

    /** Flat list row: transparent, light grey when pressed, 1px divider at the bottom. */
    static Drawable rowBackground(Context c) {
        int px = Math.max(1, dp(c, 1));
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[] {android.R.attr.state_pressed},
                new LayerDrawable(new Drawable[] {new ColorDrawable(0xFFE4E4E4), line(BORDER, px, false)}));
        s.addState(new int[0], line(BORDER, px, false));
        return s;
    }

    /** One list row (was a floating card): flat, compact, divider below. */
    static LinearLayout cardContainer(Context c) {
        LinearLayout row = vertical(c);
        row.setBackgroundDrawable(rowBackground(c));
        row.setPadding(dp(c, 4), dp(c, 10), dp(c, 4), dp(c, 10));
        return row;
    }

    /** Layout params of a top-level block in the content column (8dp gap). */
    static LinearLayout.LayoutParams blockParams(Context c) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.FILL_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 4);
        return lp;
    }

    static TextView text(Context c, CharSequence s) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTextColor(TEXT);
        t.setLineSpacing(0, 1.05f);
        t.setPadding(0, dp(c, 2), 0, dp(c, 2));
        return t;
    }

    static TextView secondary(Context c, CharSequence s) {
        TextView t = text(c, s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setTextColor(TEXT2);
        return t;
    }

    static TextView title(Context c, CharSequence s) {
        TextView t = text(c, s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        return t;
    }

    /** Section header, Holo style: small bold caps label in teal over a thin rule; starts a new section. */
    /** {@code text} followed by a small white-on-teal "OFFICIAL" badge (the PLE Official repository). */
    static CharSequence withOfficialBadge(CharSequence text) {
        String badge = "\u00A0OFFICIAL\u00A0";
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder(text).append("  ");
        int start = b.length();
        b.append(badge);
        int end = b.length();
        b.setSpan(new android.text.style.BackgroundColorSpan(TEAL), start, end, 0);
        b.setSpan(new android.text.style.ForegroundColorSpan(0xFFFFFFFF), start, end, 0);
        b.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), start, end, 0);
        b.setSpan(new android.text.style.RelativeSizeSpan(0.8f), start, end, 0);
        return b;
    }

    static TextView header(Context c, CharSequence s) {
        TextView t = new TextView(c);
        t.setText(s.toString().toUpperCase(java.util.Locale.getDefault()));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(TEAL);
        t.setBackgroundDrawable(line(RULE, Math.max(1, dp(c, 1)), false));
        t.setPadding(dp(c, 4), dp(c, 14), dp(c, 4), dp(c, 4));
        t.setTag(SECTION);
        return t;
    }

    /** Small grey caption (12sp). */
    static TextView caption(Context c, CharSequence s) {
        TextView t = secondary(c, s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        return t;
    }

    /** Soft red banner for errors and important notices. */
    static TextView warning(Context c, CharSequence s) {
        TextView t = text(c, s);
        t.setTextColor(RED);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setBackgroundDrawable(rounded(c, RED_TINT, 0xFFF4C7C3, 2));
        int p = dp(c, 12);
        t.setPadding(p, dp(c, 8), p, dp(c, 8));
        t.setTag(FREE);
        return t;
    }

    static TextView mono(Context c, CharSequence s) {
        TextView t = text(c, s);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setTextColor(TEXT2);
        return t;
    }

    /** Flat teal primary button, 2dp corners, never all-caps. */
    static Button button(Context c, int label, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(label);
        b.setOnClickListener(l);
        b.setTransformationMethod(null);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTextColor(0xFFFFFFFF);
        b.setBackgroundDrawable(flat(c, TEAL, TEAL_DARK, 0));
        pad(b);
        return b;
    }

    private static void pad(Button b) {
        Context c = b.getContext();
        // setBackgroundDrawable() replaces the padding with the drawable's; always set it after the background.
        b.setPadding(dp(c, 12), dp(c, 8), dp(c, 12), dp(c, 8));
        b.setMinHeight(dp(c, 40));
        b.setMinimumHeight(dp(c, 40));
    }

    /** Outlined secondary button. */
    static Button secondaryButton(Context c, int label, View.OnClickListener l) {
        Button b = button(c, label, l);
        b.setTextColor(TEAL);
        b.setBackgroundDrawable(flat(c, CARD, 0xFFE4E4E4, 0xFFC8C8C8));
        pad(b);
        return b;
    }

    /** Flat button body: fill, pressed fill, optional 1px border, focused = teal border, disabled = grey. */
    static StateListDrawable flat(Context c, int fill, int pressed, int stroke) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[] {android.R.attr.state_pressed}, rounded(c, pressed, stroke, 2));
        s.addState(new int[] {-android.R.attr.state_enabled}, rounded(c, 0xFFD8D8D8, 0, 2));
        s.addState(new int[] {android.R.attr.state_focused}, rounded(c, pressed, TEAL, 2));
        s.addState(new int[0], rounded(c, fill, stroke, 2));
        return s;
    }

    /** Restyles a button for destructive actions (red text on a light outline). */
    static Button destructive(Button b) {
        Context c = b.getContext();
        b.setTextColor(RED);
        b.setBackgroundDrawable(flat(c, CARD, RED_TINT, 0xFFE0B4B0));
        pad(b);
        return b;
    }

    /** Borderless text button (Holo "link"), e.g. "Details". */
    static Button link(Context c, int label, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(label);
        b.setOnClickListener(l);
        b.setTransformationMethod(null);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTextColor(TEAL);
        b.setBackgroundDrawable(pressable(c, 0x00000000, 0xFFE4E4E4, 0, 2));
        b.setPadding(dp(c, 4), dp(c, 6), dp(c, 4), dp(c, 6));
        b.setMinHeight(dp(c, 36));
        b.setMinimumHeight(dp(c, 36));
        b.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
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
        t.setTextColor(fg);
        t.setBackgroundDrawable(rounded(c, bg, 0, 2));
        t.setPadding(dp(c, 6), dp(c, 1), dp(c, 6), dp(c, 1));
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

    /** Small decoded icons by path (+ modification time); a handful of 96px PNGs, so no eviction is needed. */
    private static final java.util.Map<String, android.graphics.Bitmap> ICONS =
            new java.util.HashMap<String, android.graphics.Bitmap>();

    /**
     * Tweak icon view, {@code sizeDp} square: the PNG at {@code path} if it decodes, else a neutral generic tweak
     * glyph on a grey rounded square.
     */
    static android.widget.ImageView tweakIcon(Context c, String path, int sizeDp) {
        android.widget.ImageView v = new android.widget.ImageView(c);
        android.graphics.Bitmap b = path != null ? loadIcon(path) : null;
        if (b != null) {
            v.setImageBitmap(b);
            v.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        } else {
            v.setImageDrawable(new Icon(c, Icon.Kind.TWEAKS, 0xFF8A9590, sizeDp / 2));
            v.setScaleType(android.widget.ImageView.ScaleType.CENTER);
            v.setBackgroundDrawable(rounded(c, GREY_TINT, 0, Math.max(2, sizeDp / 5)));
        }
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return v;
    }

    private static android.graphics.Bitmap loadIcon(String path) {
        java.io.File f = new java.io.File(path);
        if (!f.isFile() || f.length() > 64 * 1024) {
            return null;
        }
        String key = path + "@" + f.lastModified();
        synchronized (ICONS) {
            if (ICONS.containsKey(key)) {
                return ICONS.get(key);
            }
        }
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeFile(path, o);
        android.graphics.Bitmap b = null;
        if (o.outWidth > 0 && o.outHeight > 0 && o.outWidth <= 512 && o.outHeight <= 512) {
            b = android.graphics.BitmapFactory.decodeFile(path);
        }
        synchronized (ICONS) {
            ICONS.put(key, b);
        }
        return b;
    }

    /**
     * List row: icon on the left, a 16sp title and one grey 13sp line, an optional view on the right (chevron,
     * status or switch), thin divider below; pressable when {@code onClick} is set.
     */
    static LinearLayout listRow(Context c, String iconPath, CharSequence title, CharSequence line, int lineColor,
            View right, View.OnClickListener onClick) {
        LinearLayout row = horizontal(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundDrawable(rowBackground(c));
        row.setPadding(dp(c, 4), dp(c, 8), dp(c, 4), dp(c, 8));
        row.setMinimumHeight(dp(c, 60));
        android.widget.ImageView icon = tweakIcon(c, iconPath, 44);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(c, 44), dp(c, 44));
        ilp.rightMargin = dp(c, 12);
        row.addView(icon, ilp);
        LinearLayout labels = vertical(c);
        TextView t = new TextView(c);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTextColor(TEXT);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(t);
        if (line != null && line.length() > 0) {
            TextView l = new TextView(c);
            l.setText(line);
            l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            l.setTextColor(lineColor != 0 ? lineColor : TEXT2);
            l.setSingleLine(true);
            l.setEllipsize(android.text.TextUtils.TruncateAt.END);
            l.setPadding(0, dp(c, 2), 0, 0);
            labels.addView(l);
        }
        row.addView(labels, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (right != null) {
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.leftMargin = dp(c, 8);
            row.addView(right, rlp);
        }
        if (onClick != null) {
            row.setClickable(true);
            row.setOnClickListener(onClick);
        }
        return row;
    }

    /** Right-side chevron for list rows that open something. */
    static android.widget.ImageView chevron(Context c) {
        android.widget.ImageView v = new android.widget.ImageView(c);
        v.setImageDrawable(new Icon(c, Icon.Kind.CHEVRON, 0xFFA0A8A4, 18));
        return v;
    }

    /** Small indeterminate spinner, for a control whose action is under way. */
    static android.widget.ProgressBar spinner(Context c) {
        android.widget.ProgressBar p = new android.widget.ProgressBar(c, null, android.R.attr.progressBarStyleSmall);
        p.setIndeterminate(true);
        return p;
    }

    /**
     * Puts a spinner where {@code v} is (same place and size) until the returned Runnable puts {@code v} back, so a
     * slow engine call does not look like a frozen screen. Does nothing visible if {@code v} is not laid out.
     */
    static Runnable busy(final View v) {
        final android.view.ViewParent parent = v.getParent();
        if (!(parent instanceof android.view.ViewGroup)) {
            return new Runnable() {
                @Override
                public void run() { }
            };
        }
        final android.view.ViewGroup group = (android.view.ViewGroup) parent;
        final android.view.ViewGroup.LayoutParams lp = v.getLayoutParams();
        final android.widget.FrameLayout slot = new android.widget.FrameLayout(v.getContext());
        slot.setMinimumWidth(v.getWidth());
        slot.setMinimumHeight(v.getHeight());
        slot.addView(spinner(v.getContext()), new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        final int index = group.indexOfChild(v);
        group.removeViewAt(index);
        group.addView(slot, index, lp);
        return new Runnable() {
            @Override
            public void run() {
                int at = group.indexOfChild(slot);
                if (at >= 0) {
                    group.removeViewAt(at);
                    group.addView(v, at, lp);
                }
            }
        };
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
        if (BaseActivity.ALL_TRAFFIC_CAP.equals(id)) {
            return c.getString(R.string.capname_intercept_all_tls);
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
            try {
                new AlertDialog.Builder(a).setMessage(a.getString(R.string.error_prefix, message))
                        .setPositiveButton(R.string.ok, null).show();
            } catch (RuntimeException e) {
                // "Adding window failed" / BadTokenException: the window went away between the check and the show.
                toast(a, a.getString(R.string.error_prefix, message));
            }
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
