package com.gameboost.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Insets;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.ViewOutlineProvider;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashMap;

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

    static final int TAB_HOME = 0, TAB_LOG = 1, TAB_NET = 2, TAB_SET = 3;

    private static final int[] TAB_ICON = {R.drawable.ic_tab_home, R.drawable.ic_tab_chart,
            R.drawable.ic_n_wifi, R.drawable.ic_tune};
    private static final String[] TAB_NAME = {"Beranda", "Catatan", "Jaringan", "Pengaturan"};
    private static final Class<?>[] TAB_CLS = {MainActivity.class, CatatanActivity.class,
            NetTestActivity.class, SettingsActivity.class};

    /** Bilah tab bawah. Isi dipasang di paling bawah halaman; jarak sistem diurus halamannya. */
    static View tabBar(final Activity a, final int sel) {
        LinearLayout bar = hbox(a);
        bar.setBackgroundColor(0xF2111114);
        bar.setPadding(dp(a, 6), dp(a, 6), dp(a, 6), dp(a, 6));
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            boolean on = i == sel;
            int col = on ? BLUE : 0x99FFFFFF;
            LinearLayout item = vbox(a);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setPadding(0, dp(a, 4), 0, dp(a, 2));
            ImageView ic = new ImageView(a);
            ic.setImageResource(TAB_ICON[i]);
            ic.setColorFilter(col);
            item.addView(ic, lp(dp(a, 24), dp(a, 24)));
            TextView t = tv(a, TAB_NAME[i], 10.5f, col, on);
            t.setSingleLine(true);
            item.addView(t, lpMargin(a, LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 2, 0));
            item.setOnClickListener(v -> goTab(a, idx));
            bar.addView(item, lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        LinearLayout wrap = vbox(a);
        View line = new View(a);
        line.setBackgroundColor(0x24FFFFFF);
        wrap.addView(line, lp(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(a, 0.5f))));
        wrap.addView(bar);
        return wrap;
    }

    /** Pindah tab: Beranda ada di dasar tumpukan, tab lain menggantikan halaman yang sedang tampil. */
    static void goTab(Activity a, int tab) {
        Class<?> cur = a.getClass();
        if (cur == TAB_CLS[tab]) return;
        Intent in = new Intent(a, TAB_CLS[tab]);
        if (tab == TAB_HOME) in.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        a.startActivity(in);
        if (cur != MainActivity.class) a.finish();
        a.overridePendingTransition(0, 0);
    }

    /** Halaman tab tidak butuh tombol kembali. */
    static void hideBack(LinearLayout header) {
        header.getChildAt(0).setVisibility(View.GONE);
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

    // ---------------------------------------------------------------- ikon game dan komponen bersama

    private static final HashMap<String, Drawable.ConstantState> ICONS = new HashMap<>();

    /** Logo aplikasi game yang terpasang; null bila tidak terpasang lagi. Panggil di thread utama. */
    static Drawable gameIcon(Context c, String pkg) {
        if (pkg == null || pkg.isEmpty()) return null;
        try {
            Drawable.ConstantState cs;
            synchronized (ICONS) {
                cs = ICONS.get(pkg);
            }
            if (cs != null) return cs.newDrawable(c.getResources()).mutate();
            Drawable d = c.getPackageManager().getApplicationIcon(pkg);
            cs = d.getConstantState();
            if (cs != null) {
                synchronized (ICONS) {
                    if (ICONS.size() > 60) ICONS.clear();
                    ICONS.put(pkg, cs);
                }
                return cs.newDrawable(c.getResources()).mutate();
            }
            return d;
        } catch (Throwable e) {
            return null;
        }
    }

    /** Ikon game: logo aplikasinya sendiri bila ada, kalau tidak, gambar stik game di kotak berwarna. */
    static View appIcon(Context c, String pkg, String label, float sizeDp, float radiusDp) {
        final int size = dp(c, sizeDp);
        final float rad = dp(c, radiusDp);
        Drawable d = gameIcon(c, pkg);
        View v;
        if (d != null) {
            ImageView iv = new ImageView(c);
            iv.setImageDrawable(d);
            iv.setScaleType(ImageView.ScaleType.FIT_XY);
            v = iv;
        } else {
            FrameLayout t = new FrameLayout(c);
            t.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, SessionLog.iconColors(label)));
            ImageView g = new ImageView(c);
            g.setImageResource(R.drawable.ic_gamepad);
            g.setColorFilter(WHITE);
            int gs = Math.round(size * 0.52f);
            t.addView(g, new FrameLayout.LayoutParams(gs, gs, Gravity.CENTER));
            v = t;
        }
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline o) {
                o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), rad);
            }
        });
        v.setClipToOutline(true);
        v.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return v;
    }

    /** Kotak kecil berwarna berisi ikon (di kartu angka). */
    static FrameLayout iconChip(Context c, int iconRes, int color) {
        FrameLayout f = new FrameLayout(c);
        f.setBackground(fill(c, (color & 0x00FFFFFF) | 0x26000000, 9));
        ImageView i = new ImageView(c);
        i.setImageResource(iconRes);
        i.setColorFilter(color);
        f.addView(i, new FrameLayout.LayoutParams(dp(c, 15), dp(c, 15), Gravity.CENTER));
        return f;
    }

    /** Kartu angka: ikon berwarna + label kecil, nilai besar dengan satuan, keterangan di bawah. */
    static LinearLayout statTile(Context c, String label, String value, String unit, int color, int iconRes,
                                 String sub) {
        LinearLayout t = card(c, 0, 20);
        t.setPadding(dp(c, 14), dp(c, 13), dp(c, 14), dp(c, 13));
        LinearLayout head = hbox(c);
        if (iconRes != 0) {
            head.addView(iconChip(c, iconRes, color), lp(dp(c, 26), dp(c, 26)));
        }
        TextView l = tv(c, label, 10.5f, MUTED, true);
        l.setLetterSpacing(0.07f);
        l.setSingleLine(true);
        l.setEllipsize(android.text.TextUtils.TruncateAt.END);
        l.setPadding(iconRes != 0 ? dp(c, 8) : 0, 0, 0, 0);
        head.addView(l, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        t.addView(head);
        LinearLayout vr = new LinearLayout(c);
        vr.setOrientation(LinearLayout.HORIZONTAL);
        TextView v = tv(c, value, 24, "—".equals(value) ? MUTED : WHITE, true);
        v.setSingleLine(true);
        v.setLetterSpacing(-0.02f);
        vr.addView(v);
        if (unit != null && !unit.isEmpty()) {
            TextView un = tv(c, unit, 12, MUTED, false);
            un.setPadding(dp(c, 4), 0, 0, 0);
            un.setSingleLine(true);
            vr.addView(un);
        }
        t.addView(vr, lpMargin(c, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 9, 0));
        TextView s = tv(c, sub == null ? "" : sub, 11, 0x73FFFFFF, false);
        s.setSingleLine(true);
        s.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.addView(s, lpMargin(c, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 2, 0));
        return t;
    }

    /** Tombol lebar: ikon dan tulisan sama-sama di tengah. */
    static LinearLayout actionButton(Context c, int iconRes, String text, int textColor, Drawable bg, float heightDp,
                                     float textSp) {
        LinearLayout b = new LinearLayout(c);
        b.setOrientation(LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER);
        b.setBackground(bg);
        b.setClickable(true);
        b.setMinimumHeight(dp(c, heightDp));
        ImageView i = new ImageView(c);
        i.setImageResource(iconRes);
        i.setColorFilter(textColor);
        b.addView(i, lp(dp(c, 20), dp(c, 20)));
        TextView t = tv(c, text, textSp, textColor, true);
        t.setPadding(dp(c, 9), 0, 0, 0);
        t.setTag("label");
        b.addView(t);
        return b;
    }

    /** Ganti tulisan tombol buatan actionButton(). */
    static void setButtonText(View b, String text) {
        View t = b.findViewWithTag("label");
        if (t instanceof TextView) ((TextView) t).setText(text);
    }

    /** Kapsul ber-gradasi untuk tombol utama. */
    static GradientDrawable primaryBg(Context c, float radiusDp) {
        return gradient(c, BLUE, PURPLE, radiusDp);
    }
}
