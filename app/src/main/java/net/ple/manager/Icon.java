package net.ple.manager;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * Simple line icons drawn with Canvas on a 24-unit grid, so they are crisp at every density and need no image
 * assets (no third-party icon licences). Works on API 9.
 */
final class Icon extends Drawable {

    enum Kind { MENU, BACK, TWEAKS, BROWSE, SYSTEM, LOGS, SETTINGS, CHEVRON, CHECK }

    private final Kind kind;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int size;
    private final Path path = new Path();
    private final RectF rect = new RectF();

    Icon(Context c, Kind kind, int color, int sizeDp) {
        this.kind = kind;
        this.size = Ui.dp(c, sizeDp);
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override
    public int getIntrinsicWidth() {
        return size;
    }

    @Override
    public int getIntrinsicHeight() {
        return size;
    }

    @Override
    public void draw(Canvas canvas) {
        float s = Math.min(getBounds().width(), getBounds().height()) / 24f;
        canvas.save();
        canvas.translate(getBounds().left, getBounds().top);
        canvas.scale(s, s);
        paint.setStrokeWidth(2f);
        switch (kind) {
            case MENU:
                line(canvas, 4, 7, 20, 7);
                line(canvas, 4, 12, 20, 12);
                line(canvas, 4, 17, 20, 17);
                break;
            case BACK:
                line(canvas, 19, 12, 5, 12);
                poly(canvas, 11, 6, 5, 12, 11, 18);
                break;
            case TWEAKS:
                rounded(canvas, 4, 4, 10.5f, 10.5f);
                rounded(canvas, 13.5f, 4, 20, 10.5f);
                rounded(canvas, 4, 13.5f, 10.5f, 20);
                rounded(canvas, 13.5f, 13.5f, 20, 20);
                break;
            case BROWSE:
                canvas.drawCircle(10.5f, 10.5f, 6f, paint);
                line(canvas, 15.2f, 15.2f, 20, 20);
                break;
            case SYSTEM:
                path.reset();
                path.moveTo(12, 3);
                path.lineTo(19, 6);
                path.lineTo(19, 11);
                path.cubicTo(19, 15.5f, 16, 19, 12, 21);
                path.cubicTo(8, 19, 5, 15.5f, 5, 11);
                path.lineTo(5, 6);
                path.close();
                canvas.drawPath(path, paint);
                poly(canvas, 9, 12, 11.3f, 14.3f, 15.2f, 10);
                break;
            case LOGS:
                line(canvas, 9, 7, 20, 7);
                line(canvas, 9, 12, 20, 12);
                line(canvas, 9, 17, 16, 17);
                paint.setStrokeWidth(2.8f);
                line(canvas, 4.5f, 7, 4.6f, 7);
                line(canvas, 4.5f, 12, 4.6f, 12);
                line(canvas, 4.5f, 17, 4.6f, 17);
                break;
            case SETTINGS:
                canvas.drawCircle(12, 12, 3f, paint);
                canvas.drawCircle(12, 12, 6.5f, paint);
                paint.setStrokeWidth(2.6f);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI / 4 * i;
                    float cx = (float) Math.cos(a);
                    float cy = (float) Math.sin(a);
                    line(canvas, 12 + 7.6f * cx, 12 + 7.6f * cy, 12 + 9.4f * cx, 12 + 9.4f * cy);
                }
                break;
            case CHEVRON:
                poly(canvas, 9, 6, 15, 12, 9, 18);
                break;
            case CHECK:
                poly(canvas, 5, 12.5f, 10, 17.5f, 19, 7);
                break;
            default:
                break;
        }
        canvas.restore();
    }

    private void line(Canvas c, float x1, float y1, float x2, float y2) {
        c.drawLine(x1, y1, x2, y2, paint);
    }

    private void poly(Canvas c, float... xy) {
        path.reset();
        path.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) {
            path.lineTo(xy[i], xy[i + 1]);
        }
        c.drawPath(path, paint);
    }

    private void rounded(Canvas c, float l, float t, float r, float b) {
        rect.set(l, t, r, b);
        c.drawRoundRect(rect, 2, 2, paint);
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
