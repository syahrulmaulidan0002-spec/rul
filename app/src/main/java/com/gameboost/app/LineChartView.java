package com.gameboost.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Grafik garis berisi area untuk satu seri (ping, FPS, suhu, CPU). Nilai negatif = tidak ada data
 * (dilewati). Mode "compact" tanpa sumbu dan label dipakai untuk grafik langsung di Tes Jaringan.
 */
public class LineChartView extends View {

    private int[] v = new int[0];
    private int color = 0xFF64D2FF;
    private int stepS = 15;
    private String unit = "";
    private float scale = 1f;           // pembagi nilai tampilan (suhu disimpan x10)
    private boolean compact = false;
    private boolean pinMax = true;
    private float yMaxFixed = -1f;
    private float reveal = 1f;
    private float u;                    // px per dp
    private String emptyText = "Belum ada data";

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path area = new Path();
    private final RectF rr = new RectF();
    private ValueAnimator anim;

    public LineChartView(Context c) {
        super(c);
        u = c.getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        fill.setStyle(Paint.Style.FILL);
        grid.setColor(0x14FFFFFF);
        dot.setStyle(Paint.Style.FILL);
    }

    void setUnit(float px) {
        u = px;
        invalidate();
    }

    void setCompact(boolean c) {
        compact = c;
        invalidate();
    }

    void setPinMax(boolean p) {
        pinMax = p;
    }

    /** yMax > 0 mengunci batas atas sumbu (dipakai agar grafik langsung tidak melompat-lompat). */
    void setYMax(float y) {
        yMaxFixed = y;
        invalidate();
    }

    void setEmptyText(String s) {
        emptyText = s;
    }

    /**
     * values: seri; stepSeconds: selang antar titik; unitText: "ms", "fps", "°C", "%";
     * divisor: pembagi nilai tampilan (10 untuk suhu); lineColor: warna garis.
     */
    void setSeries(int[] values, int stepSeconds, String unitText, float divisor, int lineColor) {
        v = values == null ? new int[0] : values;
        stepS = Math.max(1, stepSeconds);
        unit = unitText == null ? "" : unitText;
        scale = divisor <= 0 ? 1f : divisor;
        color = lineColor;
        invalidate();
    }

    void animateIn() {
        if (anim != null) anim.cancel();
        if (!Motion.enabled(getContext())) {
            reveal = 1f;
            invalidate();
            return;
        }
        reveal = 0f;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(650);
        anim.setInterpolator(Motion.IOS);
        anim.addUpdateListener(a -> {
            reveal = (float) a.getAnimatedValue();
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
        int hh = MeasureSpec.getMode(h) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(h)
                : Math.round((compact ? 86 : 170) * u);
        setMeasuredDimension(MeasureSpec.getSize(w), hh);
    }

    private static float niceMax(float m) {
        if (m <= 0) return 10f;
        float[] steps = {10, 20, 40, 50, 60, 80, 100, 120, 160, 200, 250, 300, 400, 500, 600, 800, 1000};
        for (float s : steps) if (m <= s) return s;
        return (float) (Math.ceil(m / 500f) * 500f);
    }

    @Override
    protected void onDraw(Canvas c) {
        float W = getWidth(), H = getHeight();
        ArrayList<float[]> pts = new ArrayList<>();      // {indeks, nilai}
        float maxV = 0;
        for (int i = 0; i < v.length; i++) {
            if (v[i] >= 0) {
                pts.add(new float[]{i, v[i] / scale});
                if (v[i] / scale > maxV) maxV = v[i] / scale;
            }
        }
        float axisW = compact ? 0 : 28 * u;
        float top = (compact ? 6 : 26) * u;
        float bottom = (compact ? 4 : 22) * u;
        float base = H - bottom;
        float left = 0, right = W - axisW;

        if (pts.size() < 2) {
            txt.setColor(0x80FFFFFF);
            txt.setTextSize(12 * u);
            txt.setTextAlign(Paint.Align.CENTER);
            c.drawText(emptyText, W / 2f, H / 2f, txt);
            return;
        }

        float yMax = yMaxFixed > 0 ? Math.max(yMaxFixed, maxV * 1.05f) : niceMax(maxV * 1.1f);
        int n = Math.max(2, v.length);
        float xStep = (right - left) / (n - 1);

        if (!compact) {
            grid.setStrokeWidth(Math.max(1f, u * 0.6f));
            txt.setTextSize(10 * u);
            txt.setColor(0x80FFFFFF);
            txt.setTextAlign(Paint.Align.RIGHT);
            for (int g = 1; g <= 4; g++) {
                float val = yMax * g / 4f;
                float y = base - (val / yMax) * (base - top);
                c.drawLine(left, y, right, y, grid);
                c.drawText(fmt(val), W, y + 3.5f * u, txt);
            }
        }

        float[] px = new float[pts.size()], py = new float[pts.size()];
        for (int i = 0; i < pts.size(); i++) {
            px[i] = left + pts.get(i)[0] * xStep;
            py[i] = base - (pts.get(i)[1] / yMax) * (base - top);
        }
        path.reset();
        path.moveTo(px[0], py[0]);
        for (int i = 0; i < px.length - 1; i++) {
            int i0 = Math.max(0, i - 1), i3 = Math.min(px.length - 1, i + 2);
            float c1x = px[i] + (px[i + 1] - px[i0]) / 6f, c1y = py[i] + (py[i + 1] - py[i0]) / 6f;
            float c2x = px[i + 1] - (px[i3] - px[i]) / 6f, c2y = py[i + 1] - (py[i3] - py[i]) / 6f;
            // jaga kurva tidak menembus bawah garis dasar
            c1y = Math.min(c1y, base);
            c2y = Math.min(c2y, base);
            path.cubicTo(c1x, c1y, c2x, c2y, px[i + 1], py[i + 1]);
        }
        area.reset();
        area.addPath(path);
        area.lineTo(px[px.length - 1], base);
        area.lineTo(px[0], base);
        area.close();

        int save = c.save();
        c.clipRect(0, 0, left + (right - left) * reveal + 2 * u, H);
        fill.setShader(new LinearGradient(0, top, 0, base, (color & 0x00FFFFFF) | 0x8C000000,
                color & 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawPath(area, fill);
        fill.setShader(null);
        line.setColor(color);
        line.setStrokeWidth((compact ? 2f : 2.2f) * u);
        c.drawPath(path, line);
        if (compact && px.length <= 40) {
            dot.setColor(0xD9FFFFFF);
            for (int i = 0; i < px.length; i++) c.drawCircle(px[i], py[i], 1.7f * u, dot);
        }
        c.restoreToCount(save);

        if (compact) return;

        // sumbu waktu (menit)
        float totalMin = (v.length - 1) * stepS / 60f;
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setTextSize(10.5f * u);
        txt.setColor(0x8CFFFFFF);
        int labels = 5;
        for (int k = 0; k <= labels; k++) {
            float x = left + (right - left) * k / labels;
            float tm = totalMin * k / labels;
            String s = k == labels ? Math.round(tm) + " mnt" : String.valueOf(Math.round(tm));
            float tx = Math.min(Math.max(x, 14 * u), right + 6 * u);
            c.drawText(s, tx, H - 4 * u, txt);
        }

        // penanda titik tertinggi
        if (pinMax && reveal > 0.95f) {
            int best = 0;
            for (int i = 1; i < pts.size(); i++) if (pts.get(i)[1] > pts.get(best)[1]) best = i;
            float bx = px[best], by = py[best];
            dot.setColor(0xFFFF453A);
            c.drawCircle(bx, by, 5 * u, dot);
            dot.setColor(0xFF000000);
            dot.setStyle(Paint.Style.STROKE);
            dot.setStrokeWidth(2 * u);
            c.drawCircle(bx, by, 5 * u, dot);
            dot.setStyle(Paint.Style.FILL);
            float minute = pts.get(best)[0] * stepS / 60f;
            String s = fmt(pts.get(best)[1]) + " " + unit + " · menit " + Math.round(minute);
            txt.setTextSize(10.5f * u);
            txt.setFakeBoldText(true);
            float tw = txt.measureText(s) + 16 * u;
            float cx = Math.min(Math.max(bx, tw / 2f), right + axisW - tw / 2f);
            float ty = Math.max(by - 12 * u, 22 * u);
            rr.set(cx - tw / 2f, ty - 18 * u, cx + tw / 2f, ty + 2 * u);
            dot.setColor(0xFFFFFFFF);
            c.drawRoundRect(rr, 10 * u, 10 * u, dot);
            txt.setColor(0xFF000000);
            txt.setTextAlign(Paint.Align.CENTER);
            c.drawText(s, cx, ty - 4 * u, txt);
            txt.setFakeBoldText(false);
        }
    }

    private String fmt(float val) {
        if (scale > 1f) return String.format(Locale.US, "%.1f", val);
        return String.valueOf(Math.round(val));
    }
}
