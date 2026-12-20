package com.example.musicisland;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** Indikator equalizer tiga batang yang bergerak saat lagu diputar. */
final class EqView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final ValueAnimator anim;
    private float phase = 0f;
    private boolean running = false;

    EqView(Context c) {
        super(c);
        p.setColor(0xFF4ADE80);
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(900);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(a -> {
            phase = (float) a.getAnimatedValue();
            invalidate();
        });
    }

    void start() {
        running = true;
        if (isAttachedToWindow() && !anim.isRunning()) anim.start();
        invalidate();
    }

    void stop() {
        running = false;
        anim.cancel();
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (running && !anim.isRunning()) anim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        anim.cancel();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        int bars = 3;
        float gap = w * 0.12f;
        float bw = (w - gap * (bars - 1)) / bars;
        for (int i = 0; i < bars; i++) {
            float amp = running
                    ? 0.35f + 0.65f * (0.5f + 0.5f * (float) Math.sin(2 * Math.PI * (phase + i * 0.33f)))
                    : 0.3f;
            float bh = h * amp;
            float left = i * (bw + gap);
            r.set(left, h - bh, left + bw, h);
            c.drawRoundRect(r, bw / 2f, bw / 2f, p);
        }
    }
}
