package com.example.musicisland;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/** Bilah progres dengan knob; bisa digeser untuk seek. */
final class ProgressView extends View {
    interface OnSeek {
        void onSeek(float fraction);
    }

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float fraction;
    private boolean dragging;
    private OnSeek listener;

    ProgressView(Context c, int color) {
        super(c);
        fill.setColor(color);
        track.setColor((color & 0x00FFFFFF) | 0x4D000000);
    }

    void setOnSeek(OnSeek l) {
        listener = l;
    }

    boolean isDragging() {
        return dragging;
    }

    void setFraction(float f) {
        if (dragging) return;
        fraction = Math.max(0f, Math.min(1f, f));
        invalidate();
    }

    private float fractionAt(float x) {
        float pad = knobR();
        float w = getWidth() - 2 * pad;
        if (w <= 0) return 0f;
        return Math.max(0f, Math.min(1f, (x - pad) / w));
    }

    private float knobR() {
        return Math.max(5f, getHeight() * 0.28f);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float h = getHeight(), w = getWidth();
        float th = Math.max(3f, h * 0.2f);
        float r = knobR();
        float cy = h / 2f;
        float left = r, right = w - r;
        canvas.drawRoundRect(left, cy - th / 2, right, cy + th / 2, th / 2, th / 2, track);
        float x = left + (right - left) * fraction;
        canvas.drawRoundRect(left, cy - th / 2, x, cy + th / 2, th / 2, th / 2, fill);
        canvas.drawCircle(x, cy, r, fill);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                fraction = fractionAt(e.getX());
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                fraction = fractionAt(e.getX());
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                fraction = fractionAt(e.getX());
                dragging = false;
                invalidate();
                if (listener != null) listener.onSeek(fraction);
                return true;
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                invalidate();
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }
}
