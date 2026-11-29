package com.gameboost.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.view.View;

/** Cincin pengukur untuk Tes Jaringan: lintasan redup dan busur berwarna yang menyapu dari atas. */
public class GaugeView extends View {

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private int c1 = 0xFF30D158, c2 = 0xFF64D2FF;
    private float progress = 0f;
    private float shown = 0f;
    private ValueAnimator anim;
    private SweepGradient shader;
    private int shaderW = -1;

    public GaugeView(Context c) {
        super(c);
        track.setStyle(Paint.Style.STROKE);
        track.setColor(0x1AFFFFFF);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
    }

    void setColors(int a, int b) {
        c1 = a;
        c2 = b;
        shader = null;
        invalidate();
    }

    /** Menuju nilai 0..1 dengan gerak halus (langsung bila animasi sistem dimatikan). */
    void setProgress(float p) {
        progress = Math.max(0f, Math.min(1f, p));
        if (anim != null) anim.cancel();
        if (!Motion.enabled(getContext())) {
            shown = progress;
            invalidate();
            return;
        }
        final float from = shown;
        anim = ValueAnimator.ofFloat(from, progress);
        anim.setDuration(240);
        anim.setInterpolator(Motion.IOS);
        anim.addUpdateListener(a -> {
            shown = (float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (anim != null) anim.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int w, int h) {
        int size = MeasureSpec.getSize(w);
        setMeasuredDimension(size, size);
    }

    @Override
    protected void onDraw(Canvas c) {
        float u = getResources().getDisplayMetrics().density;
        float stroke = 12 * u;
        float pad = stroke / 2f + 2 * u;
        box.set(pad, pad, getWidth() - pad, getHeight() - pad);
        track.setStrokeWidth(stroke);
        c.drawOval(box, track);
        if (shown <= 0.002f) return;
        arc.setStrokeWidth(stroke);
        if (shader == null || shaderW != getWidth()) {
            shader = new SweepGradient(getWidth() / 2f, getHeight() / 2f, new int[]{c1, c2}, new float[]{0f, 1f});
            shaderW = getWidth();
        }
        arc.setShader(shader);
        int save = c.save();
        c.rotate(-90f, getWidth() / 2f, getHeight() / 2f);
        c.drawArc(box, 0f, 360f * shown, false, arc);
        c.restoreToCount(save);
    }
}
