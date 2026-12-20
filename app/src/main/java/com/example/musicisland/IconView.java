package com.example.musicisland;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Ikon sederhana (prev, next, play, pause) digambar lewat Canvas, tanpa resource. */
final class IconView extends View {
    static final int PREV = 0, NEXT = 1, PLAY = 2, PAUSE = 3;

    private int type;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    IconView(Context c, int type) {
        super(c);
        this.type = type;
        p.setColor(Color.WHITE);
        p.setStyle(Paint.Style.FILL);
    }

    void setType(int t) {
        if (t != type) {
            type = t;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float s = Math.min(w, h) * 0.30f;
        float cx = w / 2f, cy = h / 2f;
        path.reset();
        switch (type) {
            case PLAY:
                path.moveTo(cx - s * 0.6f, cy - s);
                path.lineTo(cx + s * 0.9f, cy);
                path.lineTo(cx - s * 0.6f, cy + s);
                path.close();
                c.drawPath(path, p);
                break;
            case PAUSE: {
                float bw = s * 0.55f;
                c.drawRect(cx - s * 0.8f, cy - s, cx - s * 0.8f + bw, cy + s, p);
                c.drawRect(cx + s * 0.8f - bw, cy - s, cx + s * 0.8f, cy + s, p);
                break;
            }
            case NEXT:
                path.moveTo(cx - s, cy - s);
                path.lineTo(cx + s * 0.5f, cy);
                path.lineTo(cx - s, cy + s);
                path.close();
                c.drawPath(path, p);
                c.drawRect(cx + s * 0.65f, cy - s, cx + s * 0.95f, cy + s, p);
                break;
            case PREV:
                path.moveTo(cx + s, cy - s);
                path.lineTo(cx - s * 0.5f, cy);
                path.lineTo(cx + s, cy + s);
                path.close();
                c.drawPath(path, p);
                c.drawRect(cx - s * 0.95f, cy - s, cx - s * 0.65f, cy + s, p);
                break;
        }
    }
}
