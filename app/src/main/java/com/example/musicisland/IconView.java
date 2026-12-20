package com.example.musicisland;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Ikon kontrol yang digambar manual: prev / play / pause / next / suka / acak. */
final class IconView extends View {
    static final int PREV = 0, PLAY = 1, PAUSE = 2, NEXT = 3, HEART = 4, SHUFFLE = 5;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private int type;
    private int color, activeColor;
    private boolean active;
    private float scale = 1f;

    IconView(Context c, int type, int color, int activeColor) {
        super(c);
        this.type = type;
        this.color = color;
        this.activeColor = activeColor;
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    void setScale(float s) {
        scale = s;
        invalidate();
    }

    void setType(int t) {
        if (type != t) {
            type = t;
            invalidate();
        }
    }

    void setActive(boolean a) {
        if (active != a) {
            active = a;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float s = Math.min(getWidth(), getHeight()) * 0.5f * scale;
        paint.setColor(active ? activeColor : color);
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeWidth(0);
        path.reset();
        switch (type) {
            case PLAY:
                path.moveTo(cx - s * 0.5f, cy - s * 0.7f);
                path.lineTo(cx - s * 0.5f, cy + s * 0.7f);
                path.lineTo(cx + s * 0.7f, cy);
                path.close();
                canvas.drawPath(path, paint);
                break;
            case PAUSE:
                canvas.drawRect(cx - s * 0.55f, cy - s * 0.6f, cx - s * 0.15f, cy + s * 0.6f, paint);
                canvas.drawRect(cx + s * 0.15f, cy - s * 0.6f, cx + s * 0.55f, cy + s * 0.6f, paint);
                break;
            case NEXT:
                path.moveTo(cx - s * 0.6f, cy - s * 0.6f);
                path.lineTo(cx + s * 0.3f, cy);
                path.lineTo(cx - s * 0.6f, cy + s * 0.6f);
                path.close();
                canvas.drawPath(path, paint);
                canvas.drawRect(cx + s * 0.4f, cy - s * 0.6f, cx + s * 0.65f, cy + s * 0.6f, paint);
                break;
            case HEART: {
                float r = s;
                path.moveTo(cx, cy + r * 0.75f);
                path.cubicTo(cx - r * 1.3f, cy - r * 0.05f, cx - r * 0.7f, cy - r * 1.0f, cx, cy - r * 0.35f);
                path.cubicTo(cx + r * 0.7f, cy - r * 1.0f, cx + r * 1.3f, cy - r * 0.05f, cx, cy + r * 0.75f);
                path.close();
                if (!active) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(Math.max(2f, s * 0.16f));
                }
                canvas.drawPath(path, paint);
                break;
            }
            case SHUFFLE: {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(2f, s * 0.2f));
                path.moveTo(cx - s * 0.85f, cy - s * 0.5f);
                path.lineTo(cx - s * 0.3f, cy - s * 0.5f);
                path.lineTo(cx + s * 0.3f, cy + s * 0.5f);
                path.lineTo(cx + s * 0.45f, cy + s * 0.5f);
                canvas.drawPath(path, paint);
                path.reset();
                path.moveTo(cx - s * 0.85f, cy + s * 0.5f);
                path.lineTo(cx - s * 0.3f, cy + s * 0.5f);
                path.lineTo(cx + s * 0.3f, cy - s * 0.5f);
                path.lineTo(cx + s * 0.45f, cy - s * 0.5f);
                canvas.drawPath(path, paint);
                paint.setStyle(Paint.Style.FILL);
                path.reset();
                path.moveTo(cx + s * 0.45f, cy + s * 0.2f);
                path.lineTo(cx + s * 0.95f, cy + s * 0.5f);
                path.lineTo(cx + s * 0.45f, cy + s * 0.8f);
                path.close();
                canvas.drawPath(path, paint);
                path.reset();
                path.moveTo(cx + s * 0.45f, cy - s * 0.8f);
                path.lineTo(cx + s * 0.95f, cy - s * 0.5f);
                path.lineTo(cx + s * 0.45f, cy - s * 0.2f);
                path.close();
                canvas.drawPath(path, paint);
                break;
            }
            case PREV:
            default:
                path.moveTo(cx + s * 0.6f, cy - s * 0.6f);
                path.lineTo(cx - s * 0.3f, cy);
                path.lineTo(cx + s * 0.6f, cy + s * 0.6f);
                path.close();
                canvas.drawPath(path, paint);
                canvas.drawRect(cx - s * 0.65f, cy - s * 0.6f, cx - s * 0.4f, cy + s * 0.6f, paint);
                break;
        }
    }
}
