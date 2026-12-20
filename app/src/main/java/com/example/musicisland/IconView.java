package com.example.musicisland;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Ikon kontrol (prev / play / pause / next) yang digambar manual. */
final class IconView extends View {
    static final int PREV = 0, PLAY = 1, PAUSE = 2, NEXT = 3;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private int type;

    IconView(Context c, int type, int color) {
        super(c);
        this.type = type;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
    }

    void setType(int t) {
        if (type != t) {
            type = t;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float s = Math.min(getWidth(), getHeight()) * 0.5f;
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
