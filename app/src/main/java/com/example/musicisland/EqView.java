package com.example.musicisland;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** Equalizer kecil: 4 batang yang bergerak saat musik diputar. */
final class EqView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private ValueAnimator anim;
    private boolean running;
    private float phase;

    EqView(Context c, int color) {
        super(c);
        paint.setColor(color);
    }

    void setRunning(boolean r) {
        running = r;
        sync();
        invalidate();
    }

    private void sync() {
        if (running && isAttachedToWindow()) {
            if (anim == null) {
                anim = ValueAnimator.ofFloat(0f, (float) (2 * Math.PI));
                anim.setDuration(900);
                anim.setRepeatCount(ValueAnimator.INFINITE);
                anim.setInterpolator(new LinearInterpolator());
                anim.addUpdateListener(a -> {
                    phase = (Float) a.getAnimatedValue();
                    invalidate();
                });
            }
            if (!anim.isRunning()) anim.start();
        } else if (anim != null) {
            anim.cancel();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        sync();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (anim != null) anim.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int n = 4;
        float w = getWidth(), h = getHeight();
        float gap = w * 0.12f;
        float bw = (w - gap * (n - 1)) / n;
        for (int i = 0; i < n; i++) {
            float amp = running
                    ? 0.35f + 0.65f * (0.5f + 0.5f * (float) Math.sin(phase * (1 + (i % 3)) + i * 1.7f))
                    : 0.3f;
            float bh = h * amp;
            float left = i * (bw + gap);
            rect.set(left, h - bh, left + bw, h);
            canvas.drawRoundRect(rect, bw / 2f, bw / 2f, paint);
        }
    }
}
