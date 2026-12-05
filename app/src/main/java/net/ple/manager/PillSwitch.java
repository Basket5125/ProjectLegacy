package net.ple.manager;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.widget.CheckBox;

/** Pill-shaped on/off switch look for a plain CheckBox ({@code Switch} is API 14+). */
final class PillSwitch extends Drawable {

    private final boolean on;
    private final int w;
    private final int h;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private PillSwitch(Context c, boolean on) {
        this.on = on;
        this.w = Ui.dp(c, 48);
        this.h = Ui.dp(c, 30);
    }

    /** Turns a CheckBox into a pill switch (no text). */
    static CheckBox style(CheckBox box) {
        Context c = box.getContext();
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_checked}, new PillSwitch(c, true));
        states.addState(new int[0], new PillSwitch(c, false));
        box.setButtonDrawable(states);
        box.setText("");
        return box;
    }

    @Override
    public int getIntrinsicWidth() {
        return w;
    }

    @Override
    public int getIntrinsicHeight() {
        return h;
    }

    @Override
    public void draw(Canvas canvas) {
        float left = getBounds().left;
        float top = getBounds().top + (getBounds().height() - h) / 2f;
        float pad = h * 0.18f;
        rect.set(left + pad, top + pad, left + w - pad, top + h - pad);
        float r = rect.height() / 2f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(on ? Ui.TEAL : 0xFFC9D1CD);
        canvas.drawRoundRect(rect, r, r, paint);
        float knobR = r - h * 0.08f;
        float cx = on ? rect.right - r : rect.left + r;
        paint.setColor(0xFFFFFFFF);
        canvas.drawCircle(cx, rect.centerY(), knobR, paint);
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
}
