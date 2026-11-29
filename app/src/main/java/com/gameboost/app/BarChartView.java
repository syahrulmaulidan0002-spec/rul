package com.gameboost.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Grafik batang lama bermain per hari (menit). Batang hari ini (yang disorot) berwarna biru-ungu,
 * yang lain putih transparan. Sumbu kiri tidak ada; angka jam ada di kanan. Batang tumbuh dari bawah.
 */
public class BarChartView extends View {

    private float[] mins = new float[0];
    private String[] labels = new String[0];
    private int hi = -1;
    private int labelEvery = 1;
    private float grow = 1f;
    private float unit;                 // px per dp (bisa diubah untuk gambar ekspor)

    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private ValueAnimator anim;

    public BarChartView(Context c) {
        super(c);
        unit = c.getResources().getDisplayMetrics().density;
        grid.setColor(0x1AFFFFFF);
        grid.setStrokeWidth(Math.max(1f, unit * 0.6f));
    }

    void setUnit(float u) {
        unit = u;
        grid.setStrokeWidth(Math.max(1f, unit * 0.6f));
        invalidate();
    }

    /** minutes: lama bermain per hari; labels: teks sumbu bawah; highlight: indeks hari ini. */
    void setData(float[] minutes, String[] lbls, int highlight, int showLabelEvery) {
        mins = minutes == null ? new float[0] : minutes;
        labels = lbls == null ? new String[0] : lbls;
        hi = highlight;
        labelEvery = Math.max(1, showLabelEvery);
        invalidate();
    }

    void animateIn() {
        if (anim != null) anim.cancel();
        if (!Motion.enabled(getContext())) {
            grow = 1f;
            invalidate();
            return;
        }
        grow = 0f;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(520);
        anim.setInterpolator(Motion.IOS);
        anim.addUpdateListener(a -> {
            grow = (float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (anim != null) anim.cancel();
        super.onDetachedFromWindow();
    }

    /** Batas atas sumbu: kelipatan 60 menit, minimal 1 jam. */
    private float axisMax() {
        float m = 0;
        for (float v : mins) if (v > m) m = v;
        float hours = (float) Math.ceil(Math.max(60f, m) / 60f);
        return Math.max(1f, hours) * 60f;
    }

    @Override
    protected void onMeasure(int w, int h) {
        int hh = MeasureSpec.getMode(h) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(h) : Math.round(170 * unit);
        setMeasuredDimension(MeasureSpec.getSize(w), hh);
    }

    @Override
    protected void onDraw(Canvas c) {
        float W = getWidth(), H = getHeight();
        float top = 22 * unit, base = H - 22 * unit, axisW = 30 * unit;
        float max = axisMax();
        int n = mins.length;
        if (n == 0) return;

        txt.setTextSize(10 * unit);
        txt.setColor(0x80FFFFFF);
        txt.setTextAlign(Paint.Align.RIGHT);
        int ticks = (int) (max / 60f);
        int step = ticks > 4 ? (int) Math.ceil(ticks / 3.0) : 1;
        for (int t = 0; t <= ticks; t += step) {
            float y = base - (t * 60f / max) * (base - top);
            c.drawLine(0, y, W - axisW, y, grid);
            c.drawText(t == 0 ? "0" : t + " j", W, y + 3.5f * unit, txt);
        }

        float usable = W - axisW;
        float gap = n > 10 ? 2.5f * unit : 8f * unit;
        float bw = (usable - gap * (n - 1)) / n;
        bar.setStyle(Paint.Style.FILL);
        for (int i = 0; i < n; i++) {
            float x = i * (bw + gap);
            float h = (mins[i] / max) * (base - top) * grow;
            boolean today = i == hi;
            if (mins[i] > 0) {
                r.set(x, base - Math.max(h, 2 * unit), x + bw, base);
                if (today) {
                    bar.setShader(new LinearGradient(0, r.top, 0, base, 0xFF0A84FF, 0xFF5E5CE6, Shader.TileMode.CLAMP));
                } else {
                    bar.setShader(new LinearGradient(0, r.top, 0, base, 0x57FFFFFF, 0x1AFFFFFF, Shader.TileMode.CLAMP));
                }
                float rad = Math.min(bw / 2f, 7 * unit);
                c.drawRoundRect(r, rad, rad, bar);
                bar.setShader(null);
            } else {
                bar.setColor(0x24FFFFFF);
                r.set(x, base - 3 * unit, x + bw, base);
                c.drawRoundRect(r, 1.5f * unit, 1.5f * unit, bar);
            }
            if (i < labels.length && (i % labelEvery == 0 || i == hi)) {
                txt.setTextAlign(Paint.Align.CENTER);
                txt.setTextSize(11 * unit);
                txt.setColor(today ? 0xFFFFFFFF : 0x8CFFFFFF);
                txt.setFakeBoldText(today);
                c.drawText(labels[i], x + bw / 2f, H - 5 * unit, txt);
                txt.setFakeBoldText(false);
            }
            if (today && mins[i] > 0 && grow > 0.9f) {
                String s = SessionLog.durMin(Math.round(mins[i]));
                txt.setTextSize(10.5f * unit);
                txt.setFakeBoldText(true);
                float tw = txt.measureText(s) + 14 * unit;
                float cx = Math.min(Math.max(x + bw / 2f, tw / 2f), usable - tw / 2f + axisW * 0.5f);
                float y = r.top - 6 * unit;
                pill.setColor(0xFFFFFFFF);
                RectF pr = new RectF(cx - tw / 2f, y - 19 * unit, cx + tw / 2f, y);
                c.drawRoundRect(pr, 9.5f * unit, 9.5f * unit, pill);
                txt.setColor(0xFF000000);
                txt.setTextAlign(Paint.Align.CENTER);
                c.drawText(s, cx, y - 6 * unit, txt);
                txt.setFakeBoldText(false);
            }
        }
    }
}
