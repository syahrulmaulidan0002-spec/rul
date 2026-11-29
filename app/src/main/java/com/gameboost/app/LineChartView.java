package com.gameboost.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Grafik garis halus untuk satu seri (ping, FPS, suhu, CPU): garis bergradasi dengan cahaya lembut,
 * area yang memudar ke bawah, garis bantu putus-putus. Tanpa titik-titik kecil; hanya satu penanda
 * berwarna (titik terakhir untuk grafik langsung, titik tertinggi untuk grafik hasil).
 * Nilai negatif = tidak ada data (dilewati).
 */
public class LineChartView extends View {

    private int[] v = new int[0];
    private int color = 0xFF64D2FF;
    private int stepS = 15;
    private String unit = "";
    private float scale = 1f;           // pembagi nilai tampilan (suhu disimpan x10)
    private boolean compact = false;
    private boolean pinMax = true;
    private boolean xSamples = false;   // sumbu mendatar = nomor sampel (bukan menit)
    private int markLast = -1;          // -1 = ikut mode (compact: ya), 0 = tidak, 1 = ya
    private float yMaxFixed = -1f;
    private float reveal = 1f;
    private float u;                    // px per dp
    private String emptyText = "Belum ada data";

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mark = new Paint(Paint.ANTI_ALIAS_FLAG);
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
        glow.setStyle(Paint.Style.STROKE);
        glow.setStrokeCap(Paint.Cap.ROUND);
        glow.setStrokeJoin(Paint.Join.ROUND);
        fill.setStyle(Paint.Style.FILL);
        grid.setStyle(Paint.Style.STROKE);
        grid.setStrokeCap(Paint.Cap.ROUND);
        mark.setStyle(Paint.Style.FILL);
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

    /** Sumbu mendatar berupa nomor sampel (untuk ping tes yang selangnya tidak tetap). */
    void setXSamples(boolean b) {
        xSamples = b;
        invalidate();
    }

    /** Penanda di titik terakhir (grafik langsung). */
    void setMarkLast(boolean m) {
        markLast = m ? 1 : 0;
        invalidate();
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
        anim.setDuration(750);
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
                : Math.round((compact ? 96 : 170) * u);
        setMeasuredDimension(MeasureSpec.getSize(w), hh);
    }

    private static float niceMax(float m) {
        if (m <= 0) return 10f;
        float[] steps = {10, 20, 30, 40, 50, 60, 80, 100, 120, 160, 200, 250, 300, 400, 500, 600, 800, 1000};
        for (float s : steps) if (m <= s) return s;
        return (float) (Math.ceil(m / 500f) * 500f);
    }

    /** Campur warna dengan putih (0..1) agar ujung gradasi lebih terang. */
    private static int lighten(int c, float t) {
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        r += (int) ((255 - r) * t);
        g += (int) ((255 - g) * t);
        b += (int) ((255 - b) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static int alpha(int c, int a) {
        return (c & 0x00FFFFFF) | (a << 24);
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
        float axisW = compact ? 0 : 34 * u;
        float top = (compact ? 10 : 30) * u;
        float bottom = (compact ? 8 : 24) * u;
        float base = H - bottom;
        float left = 0, right = W - axisW - (compact ? 12 * u : 8 * u);

        if (pts.size() < 2) {
            txt.setColor(0x80FFFFFF);
            txt.setTextSize(12 * u);
            txt.setTextAlign(Paint.Align.CENTER);
            c.drawText(emptyText, W / 2f, H / 2f, txt);
            return;
        }

        float yMax = yMaxFixed > 0 ? Math.max(yMaxFixed, maxV * 1.05f) : niceMax(maxV * 1.12f);
        int n = Math.max(2, v.length);
        float xStep = (right - left) / (n - 1);

        // garis bantu putus-putus + label sumbu tegak
        grid.setColor(0x14FFFFFF);
        grid.setStrokeWidth(Math.max(1f, u * 0.9f));
        grid.setPathEffect(new DashPathEffect(new float[]{2 * u, 6 * u}, 0));
        txt.setTextSize(10.5f * u);
        txt.setColor(0x66FFFFFF);
        txt.setTextAlign(Paint.Align.RIGHT);
        for (int g = 1; g <= 3; g++) {
            float val = yMax * g / 3f;
            float y = base - (val / yMax) * (base - top);
            c.drawLine(left, y, compact ? W : right + 4 * u, y, grid);
            if (!compact) c.drawText(fmt(val), W, y + 3.5f * u, txt);
        }
        grid.setPathEffect(null);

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
            // jaga kurva tidak keluar dari bidang grafik
            c1y = Math.max(top, Math.min(c1y, base));
            c2y = Math.max(top, Math.min(c2y, base));
            path.cubicTo(c1x, c1y, c2x, c2y, px[i + 1], py[i + 1]);
        }
        area.reset();
        area.addPath(path);
        area.lineTo(px[px.length - 1], base);
        area.lineTo(px[0], base);
        area.close();

        int c2 = lighten(color, 0.4f);
        int save = c.save();
        c.clipRect(0, 0, left + (right - left) * reveal + 14 * u, H);

        fill.setShader(new LinearGradient(0, top, 0, base,
                new int[]{alpha(c2, 0x60), alpha(color, 0x10), alpha(color, 0x00)},
                new float[]{0f, 0.72f, 1f}, Shader.TileMode.CLAMP));
        c.drawPath(area, fill);
        fill.setShader(null);

        // garis: memudar masuk dari kiri, gradasi warna ke kanan
        Shader sh = new LinearGradient(left, 0, right, 0,
                new int[]{alpha(color, 0x00), color, c2}, new float[]{0f, 0.08f, 1f}, Shader.TileMode.CLAMP);
        float w = (compact ? 2.6f : 3f) * u;
        glow.setShader(sh);
        glow.setStrokeWidth(w * 3.4f);
        glow.setAlpha(26);
        c.drawPath(path, glow);
        glow.setStrokeWidth(w * 2.2f);
        glow.setAlpha(46);
        c.drawPath(path, glow);
        line.setShader(sh);
        line.setStrokeWidth(w);
        c.drawPath(path, line);
        c.restoreToCount(save);

        boolean showLast = markLast == 1 || (markLast == -1 && compact);
        if (showLast && reveal > 0.95f) drawMarker(c, px[px.length - 1], py[px.length - 1], top, base, c2, true);

        if (compact) return;

        // sumbu waktu (menit)
        float totalMin = (v.length - 1) * stepS / 60f;
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setTextSize(10.5f * u);
        txt.setColor(0x66FFFFFF);
        int labels = 4;
        for (int k = 0; k <= labels; k++) {
            float x = left + (right - left) * k / labels;
            float tm = totalMin * k / labels;
            String s = xSamples ? String.valueOf(1 + Math.round((v.length - 1) * (float) k / labels))
                    : (k == labels ? Math.round(tm) + " mnt" : String.valueOf(Math.round(tm)));
            txt.setTextAlign(k == 0 ? Paint.Align.LEFT : (k == labels ? Paint.Align.RIGHT : Paint.Align.CENTER));
            c.drawText(s, x, H - 4 * u, txt);
        }

        // penanda titik tertinggi
        if (pinMax && reveal > 0.95f) {
            int best = 0;
            for (int i = 1; i < pts.size(); i++) if (pts.get(i)[1] > pts.get(best)[1]) best = i;
            float bx = px[best], by = py[best];
            drawMarker(c, bx, by, top, base, c2, false);
            float minute = pts.get(best)[0] * stepS / 60f;
            String s = fmt(pts.get(best)[1]) + " " + unit + (xSamples ? " · sampel " + (1 + Math.round(pts.get(best)[0]))
                    : " · menit " + Math.round(minute));
            txt.setTextSize(10.5f * u);
            txt.setFakeBoldText(true);
            float tw = txt.measureText(s) + 20 * u;
            float cx = Math.min(Math.max(bx, tw / 2f), right + axisW - tw / 2f);
            float ty = Math.max(by - 18 * u, 24 * u);
            rr.set(cx - tw / 2f, ty - 20 * u, cx + tw / 2f, ty + 2 * u);
            mark.setColor(0xE62C2C32);
            c.drawRoundRect(rr, 11 * u, 11 * u, mark);
            txt.setColor(0xFFFFFFFF);
            txt.setTextAlign(Paint.Align.CENTER);
            c.drawText(s, cx, ty - 5 * u, txt);
            txt.setFakeBoldText(false);
        }
    }

    /** Penanda berwarna: cahaya lembut, cincin berwarna berisi gelap. Garis tegak putus-putus ke dasar. */
    private void drawMarker(Canvas c, float x, float y, float top, float base, int col, boolean cursor) {
        if (cursor) {
            mark.setShader(new LinearGradient(0, top, 0, base,
                    new int[]{alpha(col, 0), alpha(col, 0x80), alpha(col, 0)}, new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP));
            c.drawRect(x - 0.8f * u, top, x + 0.8f * u, base, mark);
            mark.setShader(null);
        } else {
            grid.setColor(alpha(col, 0x80));
            grid.setStrokeWidth(1.5f * u);
            grid.setPathEffect(new DashPathEffect(new float[]{2 * u, 4 * u}, 0));
            c.drawLine(x, y + 8 * u, x, base, grid);
            grid.setPathEffect(null);
        }
        mark.setColor(alpha(col, 0x38));
        c.drawCircle(x, y, 13 * u, mark);
        mark.setColor(0xFF0B1020);
        c.drawCircle(x, y, 5.5f * u, mark);
        grid.setColor(col);
        grid.setStrokeWidth(2.5f * u);
        c.drawCircle(x, y, 5.5f * u, grid);
    }

    private String fmt(float val) {
        if (scale > 1f) return String.format(Locale.US, "%.1f", val).replace('.', ',');
        return String.valueOf(Math.round(val));
    }
}
