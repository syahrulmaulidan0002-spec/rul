package com.gameboost.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * Detail satu sesi: lama bermain, grafik selama sesi (tab FPS / Ping / Suhu / CPU), ringkasan angka,
 * simpan ke Galeri, dan hapus. Dibuka dari halaman Catatan atau dari notifikasi "Sesi selesai".
 */
public class SessionDetailActivity extends Activity {

    static final String EXTRA_ID = "id";
    private static final int REQ_STORAGE = 77;

    private static final String[] NAMES = {"FPS", "Ping", "Suhu", "CPU"};
    private static final String[] UNITS = {"fps", "ms", "°C", "%"};
    private static final float[] DIV = {1f, 1f, 10f, 1f};
    private static final int[] COLORS = {Ui.GREEN, Ui.CYAN, Ui.ORANGE, Ui.BLUE};

    private SessionLog.Entry entry;
    private LinearLayout col;
    private FrameLayout rootFrame;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private LineChartView chart;
    private final TextView[] chips = new TextView[4];
    private int sel = -1;
    private TextView stAvg, stMin, stMax;
    private LinearLayout btnSave;
    private boolean saving = false;
    private LinearLayout savedToast;
    private Uri savedUri;

    private final Runnable hideToast = new Runnable() {
        @Override public void run() {
            if (savedToast != null) {
                savedToast.animate().alpha(0f).translationY(Ui.dp(SessionDetailActivity.this, 20)).setDuration(220)
                        .withEndAction(() -> savedToast.setVisibility(View.GONE)).start();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundResource(R.drawable.bg_app_aurora);
        col = Ui.vbox(this);
        rootFrame.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(rootFrame);
        Ui.applyInsets(this, rootFrame);

        col.addView(Ui.header(this, "Catatan", "Memuat…", null));

        final long id = getIntent().getLongExtra(EXTRA_ID, 0L);
        final android.content.Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                final SessionLog.Entry e = id > 0 ? SessionLog.load(app, id) : null;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        if (e == null) {
                            Toast.makeText(SessionDetailActivity.this, "Catatan tidak ditemukan", Toast.LENGTH_SHORT).show();
                            finish();
                            return;
                        }
                        entry = e;
                        build();
                    }
                });
            }
        }, "gb-load-session").start();
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.pop_in, R.anim.pop_out);
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    // ---------------------------------------------------------------- susunan halaman

    private void build() {
        final SessionLog.Entry e = entry;
        col.removeAllViews();

        FrameLayout dl = Ui.circleButton(this, R.drawable.ic_download, Ui.WHITE, 0);
        dl.setOnClickListener(v -> saveToGallery());
        Motion.press(dl);
        col.addView(Ui.header(this, e.label.isEmpty() ? "Game" : e.label, SessionLog.dateLong(e.id), dl));

        ScrollView sv = new ScrollView(this);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipToPadding(false);
        LinearLayout body = Ui.vbox(this);
        int side = Ui.dp(this, 20);
        body.setPadding(side, Ui.dp(this, 8), side, Ui.dp(this, 90));
        sv.addView(body, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(sv, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        body.addView(hero(e));
        body.addView(chartCard(e), Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12, 0));
        addStats(body, e);

        LinearLayout save = Ui.actionButton(this, R.drawable.ic_image, "Simpan ke Galeri", Ui.WHITE,
                Ui.primaryBg(this, 20), 54, 16);
        save.setOnClickListener(v -> saveToGallery());
        Motion.press(save);
        btnSave = save;
        body.addView(save, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 16, 0));

        LinearLayout del = Ui.actionButton(this, R.drawable.ic_trash, "Hapus catatan ini", Ui.RED,
                Ui.glass(this, 18), 48, 15);
        del.setOnClickListener(v -> confirmDelete());
        Motion.press(del);
        body.addView(del, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 10, 0));

        buildToast();
        Motion.stagger(body, 0);
    }

    private View hero(SessionLog.Entry e) {
        LinearLayout card = Ui.vbox(this);
        card.setPadding(Ui.dp(this, 18), Ui.dp(this, 18), Ui.dp(this, 18), Ui.dp(this, 16));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[]{0x4D0A84FF, 0x2E5E5CE6});
        bg.setCornerRadius(Ui.dp(this, 28));
        bg.setStroke(Math.max(1, Ui.dp(this, 0.5f)), 0x33FFFFFF);
        card.setBackground(bg);

        LinearLayout row = Ui.hbox(this);
        View icon = Ui.appIcon(this, e.pkg, e.label, 62, 19);
        row.addView(icon, Ui.lp(Ui.dp(this, 62), Ui.dp(this, 62)));
        LinearLayout texts = Ui.vbox(this);
        texts.setPadding(Ui.dp(this, 14), 0, 0, 0);
        TextView cap = Ui.tv(this, "LAMA BERMAIN", 11, 0x99FFFFFF, false);
        cap.setLetterSpacing(0.08f);
        texts.addView(cap);
        TextView big = Ui.tv(this, "", 40, Ui.WHITE, true);
        big.setText(SessionLog.bigDuration(e.durMs));
        big.setLetterSpacing(-0.03f);
        texts.addView(big);
        row.addView(texts, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(row);

        LinearLayout chipsRow = Ui.hbox(this);
        chipsRow.addView(pill("Mulai " + SessionLog.clock(e.id), 0x47000000, Ui.WHITE));
        chipsRow.addView(pill("Selesai " + SessionLog.clock(e.endMs()), 0x47000000, Ui.WHITE),
                Ui.lpMargin(this, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8));
        card.addView(chipsRow, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 14, 0));
        return card;
    }

    private TextView pill(String s, int bg, int fg) {
        TextView t = Ui.tv(this, s, 12, fg, false);
        t.setPadding(Ui.dp(this, 10), Ui.dp(this, 5), Ui.dp(this, 10), Ui.dp(this, 5));
        t.setBackground(Ui.fill(this, bg, 100));
        return t;
    }

    // ---------------------------------------------------------------- grafik

    private int[] dataOf(SessionLog.Entry e, int i) {
        switch (i) {
            case 0: return e.fps;
            case 1: return e.ping;
            case 2: return e.temp10;
            default: return e.cpu;
        }
    }

    /** Garis gelombang putus-putus sebagai pengganti grafik saat sesi terlalu singkat. */
    private static final class PlaceholderWave extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();

        PlaceholderWave(android.content.Context c) {
            super(c);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            p.setColor(0x29FFFFFF);
        }

        @Override protected void onDraw(android.graphics.Canvas c) {
            float u = getResources().getDisplayMetrics().density;
            float w = getWidth(), h = getHeight();
            float[] ys = {0.62f, 0.40f, 0.54f, 0.22f, 0.36f, 0.14f, 0.28f, 0.08f, 0.2f};
            path.reset();
            for (int i = 0; i < ys.length; i++) {
                float x = w * i / (ys.length - 1), y = h * (0.15f + ys[i] * 0.8f);
                if (i == 0) {
                    path.moveTo(x, y);
                } else {
                    float px = w * (i - 1) / (ys.length - 1), py = h * (0.15f + ys[i - 1] * 0.8f);
                    path.cubicTo((px + x) / 2f, py, (px + x) / 2f, y, x, y);
                }
            }
            p.setStrokeWidth(3f * u);
            p.setPathEffect(new android.graphics.DashPathEffect(new float[]{1f, 8f * u}, 0));
            c.drawPath(path, p);
        }
    }

    private View chartCard(final SessionLog.Entry e) {
        LinearLayout card = Ui.card(this, 16, 26);
        int first = -1;
        int[] order = e.durMs < 60000L ? new int[0] : new int[]{1, 0, 2, 3};                   // yang dipilih pertama: Ping, FPS, Suhu, CPU
        for (int i : order) {
            if (SessionLog.count(dataOf(e, i)) >= 2) {
                first = i;
                break;
            }
        }
        if (first < 0) {
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setPadding(Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 20));
            card.addView(new PlaceholderWave(this), Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 96)));
            TextView t = Ui.tv(this, "Sesi terlalu singkat untuk grafik", 15, Ui.WHITE, true);
            t.setGravity(Gravity.CENTER);
            card.addView(t, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 8, 0));
            TextView s = Ui.tv(this, "Grafik muncul untuk sesi di atas 1 menit.\nAngka ringkasan tetap tersimpan di bawah.",
                    12.5f, Ui.MUTED, false);
            s.setGravity(Gravity.CENTER);
            s.setLineSpacing(Ui.dp(this, 3), 1f);
            card.addView(s, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 6, 0));
            return card;
        }

        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        LinearLayout tabs = Ui.hbox(this);
        tabs.setBackground(Ui.fill(this, 0x0FFFFFFF, 100));
        int tp = Ui.dp(this, 4);
        tabs.setPadding(tp, tp, tp, tp);
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView t = Ui.tv(this, NAMES[i], 13, Ui.WHITE, true);
            t.setPadding(Ui.dp(this, 15), Ui.dp(this, 7), Ui.dp(this, 15), Ui.dp(this, 7));
            boolean has = SessionLog.count(dataOf(e, i)) >= 2;
            if (has) {
                t.setClickable(true);
                t.setOnClickListener(v -> select(idx));
                Motion.press(t);
            }
            chips[i] = t;
            tabs.addView(t, Ui.lpMargin(this, ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, i == 0 ? 0 : 2));
        }
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        card.addView(tabs, tlp);

        LinearLayout big = new LinearLayout(this);
        big.setOrientation(LinearLayout.HORIZONTAL);
        bigNum = Ui.tv(this, "—", 30, Ui.WHITE, true);
        bigNum.setLetterSpacing(-0.02f);
        big.addView(bigNum);
        bigUnit = Ui.tv(this, "", 13, Ui.MUTED, false);
        bigUnit.setPadding(Ui.dp(this, 6), 0, 0, Ui.dp(this, 5));
        bigUnit.setGravity(Gravity.BOTTOM);
        big.addView(bigUnit, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        card.addView(big, Ui.lpMargin(this, ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12, 0));

        chart = new LineChartView(this);
        card.addView(chart, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 178), 2, 0));

        View div = new View(this);
        div.setBackgroundColor(0x1AFFFFFF);
        card.addView(div, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                Math.max(1, Ui.dp(this, 0.5f)), 8, 0));
        LinearLayout stats = Ui.hbox(this);
        stMin = statCol(stats, "Terendah");
        stAvg = statCol(stats, "Rata-rata");
        stMax = statCol(stats, "Tertinggi");
        card.addView(stats, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, 0));

        TextView cap = Ui.tv(this, "Dicatat tiap " + SessionLog.STEP_S + " detik selama mode game. "
                + "Ping diukur ke server game bila terbaca, bila tidak ke server publik.", 11, 0x73FFFFFF, false);
        cap.setLineSpacing(Ui.dp(this, 2), 1f);
        card.addView(cap, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, 0));

        select(first);
        return card;
    }

    private TextView bigNum, bigUnit;

    private TextView statCol(LinearLayout parent, String label) {
        LinearLayout c = Ui.vbox(this);
        c.addView(Ui.tv(this, label, 11, Ui.MUTED, false));
        TextView v = Ui.tv(this, "—", 15, Ui.WHITE, true);
        v.setSingleLine(true);
        c.addView(v, Ui.lpMargin(this, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 2, 0));
        parent.addView(c, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return v;
    }

    private void select(int i) {
        if (entry == null || chart == null) return;
        if (SessionLog.count(dataOf(entry, i)) < 2) return;
        sel = i;
        for (int k = 0; k < 4; k++) {
            TextView t = chips[k];
            if (t == null) continue;
            boolean has = SessionLog.count(dataOf(entry, k)) >= 2;
            if (k == i) {
                t.setBackground(Ui.fill(this, Ui.BLUE, 100));
                t.setTextColor(Ui.WHITE);
                t.setAlpha(1f);
            } else {
                t.setBackground(null);
                t.setTextColor(0x8CFFFFFF);
                t.setAlpha(has ? 1f : 0.35f);
            }
        }
        int[] d = dataOf(entry, i);
        chart.setSeries(d, SessionLog.STEP_S, UNITS[i], DIV[i], COLORS[i]);
        chart.animateIn();
        int avg = SessionLog.avg(d), min = SessionLog.min(d), max = SessionLog.max(d);
        bigNum.setText(numOnly(i, avg));
        bigUnit.setText(UNITS[i] + " rata-rata");
        stAvg.setText(fmt(i, avg));
        stMin.setText(fmt(i, min));
        stMax.setText(fmt(i, max));
        boolean fps = i == 0;                          // untuk FPS makin tinggi makin baik
        stMin.setTextColor(fps ? Ui.ORANGE : Ui.GREEN);
        stMax.setTextColor(fps ? Ui.GREEN : Ui.ORANGE);
    }

    private static String numOnly(int series, int v) {
        if (v < 0) return "—";
        return series == 2 ? SessionLog.dec1(v / 10.0) : String.valueOf(v);
    }

    private static String fmt(int series, int v) {
        if (v < 0) return "—";
        switch (series) {
            case 0: return v + " fps";
            case 1: return v + " ms";
            case 2: return SessionLog.dec1(v / 10.0) + "°C";
            default: return v + "%";
        }
    }

    // ---------------------------------------------------------------- angka ringkas

    private void addStats(LinearLayout body, SessionLog.Entry e) {
        boolean hasBatt = e.battStart > 0 || e.battEnd > 0;
        int drop = e.battStart - e.battEnd;
        String batt = hasBatt ? (drop > 0 ? "−" + drop : String.valueOf(Math.abs(drop))) : "—";
        String battSub = hasBatt ? e.battStart + "% → " + e.battEnd + "%" : "";
        int tAvg = SessionLog.avg(e.temp10);
        String peak = e.peakTemp > 0f ? SessionLog.dec1(e.peakTemp) : "—";
        String peakSub = tAvg >= 0 ? "rata-rata " + SessionLog.dec1(tAvg / 10.0) + "°C" : "";
        boolean hasCpu = e.cpuAvg >= 0 || e.gpuAvg >= 0;
        String cpuGpu = hasCpu ? (e.cpuAvg >= 0 ? String.valueOf(e.cpuAvg) : "—") + " / "
                + (e.gpuAvg >= 0 ? String.valueOf(e.gpuAvg) : "—") : "—";
        String ram = e.ramMb > 0 ? "+" + e.ramMb : "—";
        int fz = e.frozen > 0 ? e.frozen : e.requested;
        String frozen = fz > 0 ? String.valueOf(fz) : "—";
        String frozenSub = e.frozen > 0 ? "dihentikan sementara" : (e.requested > 0 ? "dihentikan" : "");
        String missed = e.missed > 0 ? String.valueOf(e.missed) : "0";
        String missedSub = e.missed > 0 ? e.missedTop : "tidak ada";

        addTileRow(body, Ui.statTile(this, "BATERAI", batt, hasBatt ? "%" : "", Ui.GREEN, R.drawable.ic_batt, battSub),
                Ui.statTile(this, "SUHU TERTINGGI", peak, e.peakTemp > 0f ? "°C" : "", Ui.ORANGE, R.drawable.ic_temp, peakSub));
        addTileRow(body, Ui.statTile(this, "CPU / GPU", cpuGpu, hasCpu ? "%" : "", Ui.BLUE, R.drawable.ic_cpu, "rata-rata"),
                Ui.statTile(this, "RAM DIBEBASKAN", ram, e.ramMb > 0 ? "MB" : "", Ui.PURPLE, R.drawable.ic_ram, "saat mulai"));
        addTileRow(body, Ui.statTile(this, "DIBEKUKAN", frozen, fz > 0 ? "aplikasi" : "", Ui.CYAN, R.drawable.ic_snow, frozenSub),
                Ui.statTile(this, "NOTIFIKASI", missed, "terlewat", Ui.ORANGE, R.drawable.ic_n_bell, missedSub));
    }

    private void addTileRow(LinearLayout body, View a, View b) {
        LinearLayout r = Ui.hbox(this);
        r.setGravity(Gravity.TOP);
        r.addView(a, Ui.lp(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        r.addView(b, Ui.lpMarginW(this, 10));
        ((LinearLayout.LayoutParams) b.getLayoutParams()).height = ViewGroup.LayoutParams.MATCH_PARENT;
        body.addView(r, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, 0));
    }

    // ---------------------------------------------------------------- simpan ke Galeri

    private void buildToast() {
        savedToast = Ui.hbox(this);
        savedToast.setBackground(Ui.fill(this, 0xF22C2C32, 22));
        int p = Ui.dp(this, 14);
        savedToast.setPadding(p, Ui.dp(this, 12), p + Ui.dp(this, 2), Ui.dp(this, 12));
        TextView ok = Ui.tv(this, "", 12, Ui.WHITE, true);
        ok.setBackground(Ui.fill(this, Ui.GREEN, 100));
        ok.setGravity(Gravity.CENTER);
        Icons.start(ok, R.drawable.ic_check, 17, 0xFF000000);
        ok.setCompoundDrawablePadding(0);
        ok.setPadding(Ui.dp(this, 6), 0, 0, 0);
        savedToast.addView(ok, Ui.lp(Ui.dp(this, 30), Ui.dp(this, 30)));
        LinearLayout texts = Ui.vbox(this);
        texts.setPadding(Ui.dp(this, 12), 0, 0, 0);
        texts.addView(Ui.tv(this, "Tersimpan di Galeri", 14, Ui.WHITE, true));
        texts.addView(Ui.tv(this, "Album GameBoost", 12, Ui.MUTED, false));
        savedToast.addView(texts, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView see = Ui.tv(this, "Lihat", 14, Ui.BLUE, true);
        see.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), 0, Ui.dp(this, 6));
        see.setClickable(true);
        see.setOnClickListener(v -> openGallery());
        savedToast.addView(see);
        savedToast.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        int m = Ui.dp(this, 16);
        lp.setMargins(m, 0, m, m);
        rootFrame.addView(savedToast, lp);
    }

    private void saveToGallery() {
        if (entry == null || saving) return;
        if (Build.VERSION.SDK_INT < 29
                && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
            return;
        }
        saving = true;
        btnSave.setAlpha(0.5f);
        Ui.setButtonText(btnSave, "Menyimpan…");
        final Bitmap bmp;
        try {
            bmp = SessionPoster.render(this, entry);          // di thread utama: View tidak aman dibuat di thread lain
        } catch (Throwable t) {
            savedFailed("Gambar gagal dibuat");
            return;
        }
        final String name = SessionPoster.fileName(entry);
        final android.content.Context app = getApplicationContext();
        final Uri[] out = new Uri[1];
        final String[] err = new String[1];
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    out[0] = SessionPoster.saveToGallery(app, bmp, name);
                } catch (Throwable t) {
                    err[0] = t.getMessage() == null ? "Gagal menyimpan" : t.getMessage();
                } finally {
                    bmp.recycle();
                }
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        if (err[0] != null) savedFailed(err[0]);
                        else savedOk(out[0]);
                    }
                });
            }
        }, "gb-save-gallery").start();
    }

    private void restoreSaveButton() {
        saving = false;
        if (btnSave != null) {
            btnSave.setAlpha(1f);
            Ui.setButtonText(btnSave, "Simpan ke Galeri");
        }
    }

    private void savedFailed(String msg) {
        restoreSaveButton();
        Toast.makeText(this, "Gagal menyimpan: " + msg, Toast.LENGTH_LONG).show();
    }

    private void savedOk(Uri uri) {
        restoreSaveButton();
        savedUri = uri;
        if (savedToast == null) return;
        ui.removeCallbacks(hideToast);
        savedToast.animate().cancel();
        savedToast.setVisibility(View.VISIBLE);
        if (Motion.enabled(this)) {
            savedToast.setAlpha(0f);
            savedToast.setTranslationY(Ui.dp(this, 20));
            savedToast.animate().alpha(1f).translationY(0f).setDuration(320).setInterpolator(Motion.IOS).start();
        } else {
            savedToast.setAlpha(1f);
            savedToast.setTranslationY(0f);
        }
        ui.postDelayed(hideToast, 5000);
    }

    private void openGallery() {
        try {
            Intent i = savedUri != null
                    ? new Intent(Intent.ACTION_VIEW).setDataAndType(savedUri, "image/png")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    : new Intent(Intent.ACTION_VIEW, MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
            startActivity(i);
        } catch (Exception ex) {
            Toast.makeText(this, "Buka aplikasi Galeri untuk melihatnya", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_STORAGE) return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            saveToGallery();
        } else {
            Toast.makeText(this, "Izin penyimpanan dibutuhkan untuk menyimpan ke Galeri", Toast.LENGTH_LONG).show();
        }
    }

    // ---------------------------------------------------------------- hapus

    private void confirmDelete() {
        if (entry == null) return;
        new AlertDialog.Builder(this)
                .setTitle("Hapus catatan ini?")
                .setMessage("Catatan ini dihapus dari HP dan tidak bisa dikembalikan.")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Hapus", (d, w) -> {
                    final long id = entry.id;
                    final android.content.Context app = getApplicationContext();
                    new Thread(new Runnable() {
                        @Override public void run() {
                            SessionLog.delete(app, id);
                            runOnUiThread(new Runnable() {
                                @Override public void run() {
                                    if (!isFinishing() && !isDestroyed()) finish();
                                }
                            });
                        }
                    }, "gb-delete-session").start();
                })
                .show();
    }
}
