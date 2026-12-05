package net.ple.manager;

import android.content.Context;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;

/**
 * Minimal navigation drawer for API 9+ (the support DrawerLayout is not allowed here): child 0 is the screen,
 * child 1 the panel that slides in from the left over a fading scrim. Opens by tapping the menu icon or dragging
 * from the left edge; closes by tapping the scrim, dragging back or Back. Animation runs on posted frames.
 */
final class DrawerFrame extends ViewGroup {

    private static final long ANIM_MS = 220;

    private final int edge;
    private final int touchSlop;
    private float offset; // 0 closed .. 1 open
    private float animFrom;
    private float animTo;
    private long animStart = -1;
    private boolean dragging;
    private boolean edgeTouch;
    private float downX;
    private float downOffset;

    DrawerFrame(Context c) {
        super(c);
        edge = Ui.dp(c, 20);
        touchSlop = ViewConfiguration.get(c).getScaledTouchSlop();
        setWillNotDraw(false);
    }

    boolean isOpen() {
        return offset > 0f;
    }

    void open() {
        animateTo(1f);
    }

    void close() {
        animateTo(0f);
    }

    private View panel() {
        return getChildAt(1);
    }

    private int panelWidth() {
        int w = getWidth() > 0 ? getWidth() : getResources().getDisplayMetrics().widthPixels;
        return Math.min(Ui.dp(getContext(), 300), w - Ui.dp(getContext(), 56));
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        int h = MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(w, h);
        getChildAt(0).measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        int pw = Math.min(Ui.dp(getContext(), 300), w - Ui.dp(getContext(), 56));
        panel().measure(MeasureSpec.makeMeasureSpec(pw, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        getChildAt(0).layout(0, 0, r - l, b - t);
        int pw = panel().getMeasuredWidth();
        int left = Math.round(-pw + offset * pw);
        panel().layout(left, 0, left + pw, b - t);
        panel().setVisibility(offset > 0f ? VISIBLE : INVISIBLE);
    }

    @Override
    protected void dispatchDraw(android.graphics.Canvas canvas) {
        drawChild(canvas, getChildAt(0), getDrawingTime());
        if (offset > 0f) {
            int alpha = Math.round(0x80 * offset);
            canvas.drawColor(alpha << 24);
        }
        drawChild(canvas, panel(), getDrawingTime());
    }

    private void setOffset(float value) {
        offset = Math.max(0f, Math.min(1f, value));
        requestLayout();
        invalidate();
    }

    private void animateTo(float target) {
        animFrom = offset;
        animTo = target;
        animStart = SystemClock.uptimeMillis();
        post(frame);
    }

    private final Runnable frame = new Runnable() {
        @Override
        public void run() {
            if (animStart < 0) {
                return;
            }
            float t = Math.min(1f, (SystemClock.uptimeMillis() - animStart) / (float) ANIM_MS);
            float eased = 1f - (1f - t) * (1f - t) * (1f - t); // ease-out cubic
            setOffset(animFrom + (animTo - animFrom) * eased);
            if (t < 1f) {
                postDelayed(this, 16);
            } else {
                animStart = -1;
            }
        }
    };

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downOffset = offset;
                dragging = false;
                edgeTouch = offset == 0f && downX < edge;
                // Tapping the scrim when open is ours.
                return offset > 0f && downX > panelWidth() * offset;
            case MotionEvent.ACTION_MOVE:
                float dx = e.getX() - downX;
                if ((edgeTouch && dx > touchSlop) || (offset > 0f && dx < -touchSlop)) {
                    dragging = true;
                    animStart = -1;
                    return true;
                }
                return false;
            default:
                return false;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downOffset = offset;
                return offset > 0f || e.getX() < edge;
            case MotionEvent.ACTION_MOVE:
                float dx = e.getX() - downX;
                if (!dragging && Math.abs(dx) > touchSlop) {
                    dragging = true;
                    animStart = -1;
                }
                if (dragging) {
                    setOffset(downOffset + dx / panelWidth());
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    animateTo(offset > 0.5f ? 1f : 0f);
                } else if (offset > 0f && e.getX() > panelWidth() * offset) {
                    close();
                }
                dragging = false;
                return true;
            default:
                return true;
        }
    }
}
