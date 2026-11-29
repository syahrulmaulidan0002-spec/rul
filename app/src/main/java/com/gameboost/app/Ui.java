package com.gameboost.app;

import android.app.Activity;
import android.content.Context;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Pembantu kecil untuk menyusun tampilan lewat kode (halaman Catatan dan Tes Jaringan). */
final class Ui {

    static final int BLUE = 0xFF0A84FF;
    static final int PURPLE = 0xFF5E5CE6;
    static final int GREEN = 0xFF30D158;
    static final int ORANGE = 0xFFFF9F0A;
    static final int RED = 0xFFFF453A;
    static final int CYAN = 0xFF64D2FF;
    static final int WHITE = 0xFFFFFFFF;
    static final int MUTED = 0x8CFFFFFF;

    private Ui() {}

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** Kartu kaca: gradasi putih tipis dan tepi tipis berkilau. */
    static GradientDrawable glass(Context c, float radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x1AFFFFFF, 0x0AFFFFFF});
        g.setCornerRadius(dp(c, radiusDp));
        g.setStroke(Math.max(1, dp(c, 0.5f)), 0x24FFFFFF);
        return g;
    }

    static GradientDrawable fill(Context c, int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    static GradientDrawable gradient(Context c, int c1, int c2, float radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{c1, c2});
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    static TextView tv(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }

    static LinearLayout vbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout hbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    static LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    static LinearLayout.LayoutParams lpMargin(Context c, int w, int h, float top, float start) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(w, h);
        l.topMargin = dp(c, top);
        l.setMarginStart(dp(c, start));
        return l;
    }

    /** Lebar 0 berbobot 1 dengan jarak di depan (baris kartu sama lebar). */
    static LinearLayout.LayoutParams lpMarginW(Context c, float startDp) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        l.setMarginStart(dp(c, startDp));
        return l;
    }

    /** Kartu kaca berisi kolom vertikal. */
    static LinearLayout card(Context c, float paddingDp, float radiusDp) {
        LinearLayout l = vbox(c);
        l.setBackground(glass(c, radiusDp));
        int p = dp(c, paddingDp);
        l.setPadding(p, p, p, p);
        return l;
    }

    /** Tombol bulat kaca (kembali, hapus, unduh) dengan ikon vektor. */
    static FrameLayout circleButton(Context c, int iconRes, int tint, int rotationDeg) {
        FrameLayout f = new FrameLayout(c);
        f.setBackground(glassCircle(c));
        f.setClickable(true);
        ImageView i = new ImageView(c);
        i.setImageResource(iconRes);
        i.setColorFilter(tint);
        i.setRotation(rotationDeg);
        i.setContentDescription(null);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(c, 22), dp(c, 22), Gravity.CENTER);
        f.addView(i, lp);
        return f;
    }

    static GradientDrawable glassCircle(Context c) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x1FFFFFFF, 0x0DFFFFFF});
        g.setShape(GradientDrawable.OVAL);
        g.setStroke(Math.max(1, dp(c, 0.5f)), 0x24FFFFFF);
        return g;
    }

    /** Padding aman untuk layar penuh (Android 15 ke atas menggambar di bawah bilah sistem). */
    static void applyInsets(Activity a, View root) {
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets i = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            });
        }
    }

    /** Baris judul halaman: tombol kembali, judul, subjudul, dan (opsional) tombol di kanan. */
    static LinearLayout header(Activity a, String title, String sub, View right) {
        Context c = a;
        LinearLayout h = hbox(c);
        h.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 6));
        FrameLayout back = circleButton(c, R.drawable.ic_chevron_right, 0xFF0A84FF, 180);
        back.setOnClickListener(v -> a.finish());
        Motion.press(back);
        h.addView(back, lp(dp(c, 40), dp(c, 40)));
        LinearLayout names = vbox(c);
        names.setPadding(dp(c, 12), 0, dp(c, 8), 0);
        TextView t = tv(c, title, 24, WHITE, true);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        names.addView(t);
        if (sub != null) {
            TextView s = tv(c, sub, 12, MUTED, false);
            s.setSingleLine(true);
            names.addView(s);
        }
        h.addView(names, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (right != null) h.addView(right, lp(dp(c, 40), dp(c, 40)));
        return h;
    }
}
