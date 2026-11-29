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
    private TextView btnSave;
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
        int side = Ui.dp(this, 16);
        body.setPadding(side, Ui.dp(this, 8), side, Ui.dp(this, 90));
        sv.addView(body, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(sv, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        body.addView(hero(e));
        body.addView(chartCard(e), Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12, 0));
        addStats(body, e);

        btnSave = Ui.tv(this, "Simpan ke Galeri", 16, Ui.WHITE, true);
        btnSave.setGravity(Gravity.CENTER);
        btnSave.setBackground(Ui.gradient(this, Ui.BLUE, Ui.PURPLE, 20));
        btnSave.setClickable(true);
        btnSave.setOnClickListener(v -> saveToGallery());
        Icons.start(btnSave, R.drawable.ic_image, 19, Ui.WHITE);
        Motion.press(btnSave);
        body.addView(btnSave, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 54), 16, 0));

        TextView del = Ui.tv(this, "Hapus catatan ini", 15, Ui.RED, true);
        del.setGravity(Gravity.CENTER);
        del.setBackground(Ui.glass(this, 18));
        del.setClickable(true);
        del.setOnClickListener(v -> confirmDelete());
        Icons.start(del, R.drawable.ic_trash, 16, Ui.RED);
        Motion.press(del);
        body.addView(del, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 48), 12, 0));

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
        TextView icon = Ui.tv(this, SessionLog.initial(e.label), 26, Ui.WHITE, true);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR, SessionLog.iconColors(e.label)));
        ((android.graphics.drawable.GradientDrawable) icon.getBackground()).setCornerRadius(Ui.dp(this, 15));
        row.addView(icon, Ui.lp(Ui.dp(this, 60), Ui.dp(this, 60)));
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

    private View chartCard(final SessionLog.Entry e) {
        LinearLayout card = Ui.card(this, 16, 24);
        int first = -1;
        int[] order = {1, 0, 2, 3};                   // yang dipilih pertama: Ping, FPS, Suhu, CPU
        for (int i : order) {
            if (SessionLog.count(dataOf(e, i)) >= 2) {
                first = i;
                break;
            }
        }
        if (first < 0) {
            TextView none = Ui.tv(this, "Sesi ini tidak punya data grafik. Grafik hanya ada untuk sesi yang "
                    + "dicatat setelah pembaruan ini.", 13, Ui.MUTED, false);
            none.setLineSpacing(Ui.dp(this, 3), 1f);
            card.addView(none);
            return card;
        }

        LinearLayout tabs = Ui.hbox(this);
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView t = Ui.tv(this, NAMES[i], 12.5f, Ui.WHITE, false);
            t.setPadding(Ui.dp(this, 13), Ui.dp(this, 6), Ui.dp(this, 13), Ui.dp(this, 6));
            boolean has = SessionLog.count(dataOf(e, i)) >= 2;
            if (has) {
                t.setClickable(true);
                t.setOnClickListener(v -> select(idx));
                Motion.press(t);
            }
            chips[i] = t;
            tabs.addView(t, Ui.lpMargin(this, ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, i == 0 ? 0 : 7));
        }
        card.addView(tabs);

        chart = new LineChartView(this);
        card.addView(chart, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 176), 12, 0));

        LinearLayout stats = Ui.hbox(this);
        stAvg = statCol(stats, "Rata-rata");
        stMin = statCol(stats, "Terendah");
        stMax = statCol(stats, "Tertinggi");
        LinearLayout.LayoutParams slp = Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, 0);
        card.addView(stats, slp);

        TextView cap = Ui.tv(this, "Dicatat tiap " + SessionLog.STEP_S + " detik selama mode game. "
                + "Ping diukur ke server game bila terbaca, bila tidak ke server publik.", 11, Ui.MUTED, false);
        cap.setLineSpacing(Ui.dp(this, 2), 1f);
        card.addView(cap, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, 0));

        select(first);
        return card;
    }

    private TextView statCol(LinearLayout parent, String label) {
        LinearLayout c = Ui.vbox(this);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.addView(Ui.tv(this, label, 11, Ui.MUTED, false));
        TextView v = Ui.tv(this, "—", 17, Ui.WHITE, true);
        c.addView(v);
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
                t.setTypeface(Typeface.DEFAULT_BOLD);
                t.setTextColor(Ui.WHITE);
                t.setAlpha(1f);
            } else {
                t.setBackground(Ui.fill(this, 0x1AFFFFFF, 100));
                t.setTypeface(Typeface.DEFAULT);
                t.setTextColor(Ui.MUTED);
                t.setAlpha(has ? 1f : 0.35f);
            }
        }
        int[] d = dataOf(entry, i);
        chart.setSeries(d, SessionLog.STEP_S, UNITS[i], DIV[i], COLORS[i]);
        chart.animateIn();
        int avg = SessionLog.avg(d), min = SessionLog.min(d), max = SessionLog.max(d);
        stAvg.setText(fmt(i, avg));
        stAvg.setTextColor(Ui.WHITE);
        stMin.setText(fmt(i, min));
        stMax.setText(fmt(i, max));
        boolean fps = i == 0;                          // untuk FPS makin tinggi makin baik
        stMin.setTextColor(fps ? Ui.RED : Ui.GREEN);
        stMax.setTextColor(fps ? Ui.GREEN : Ui.RED);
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
        int drop = e.battStart - e.battEnd;
        String batt = (e.battStart > 0 || e.battEnd > 0) ? (drop > 0 ? "−" + drop + "%" : "0%") : "—";
        String battSub = (e.battStart > 0 || e.battEnd > 0) ? e.battStart + "% → " + e.battEnd + "%" : "";
        int tAvg = SessionLog.avg(e.temp10);
        String peak = e.peakTemp > 0f ? SessionLog.dec1(e.peakTemp) + "°C" : "—";
        String peakSub = tAvg >= 0 ? "rata-rata " + SessionLog.dec1(tAvg / 10.0) + "°C" : "";
        String cpuGpu = (e.cpuAvg >= 0 || e.gpuAvg >= 0)
                ? (e.cpuAvg >= 0 ? e.cpuAvg + "%" : "—") + " / " + (e.gpuAvg >= 0 ? e.gpuAvg + "%" : "—") : "—";
        String ram = e.ramMb > 0 ? "+" + e.ramMb + " MB" : "—";
        String frozen = e.frozen > 0 ? e.frozen + " aplikasi" : (e.requested > 0 ? e.requested + " aplikasi" : "—");
        String frozenSub = e.frozen > 0 ? "dibekukan" : (e.requested > 0 ? "dihentikan" : "");
        String missed = e.missed > 0 ? e.missed + " terlewat" : "Tidak ada";

        addTileRow(body, tile("BATERAI", batt, Ui.GREEN, battSub), tile("SUHU TERTINGGI", peak, Ui.ORANGE, peakSub));
        addTileRow(body, tile("CPU / GPU", cpuGpu, Ui.BLUE, "rata-rata"), tile("RAM DIBEBASKAN", ram, Ui.PURPLE, "saat mulai"));
        addTileRow(body, tile("DIBEKUKAN", frozen, Ui.CYAN, frozenSub), tile("NOTIFIKASI", missed, Ui.ORANGE, e.missedTop));
    }

    private void addTileRow(LinearLayout body, View a, View b) {
        LinearLayout r = Ui.hbox(this);
        r.setGravity(Gravity.TOP);
        r.addView(a, Ui.lp(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        r.addView(b, Ui.lpMargin(this, 0, ViewGroup.LayoutParams.MATCH_PARENT, 0, 10));
        ((LinearLayout.LayoutParams) b.getLayoutParams()).weight = 1f;
        body.addView(r, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, 0));
    }

    private View tile(String label, String value, int color, String sub) {
        LinearLayout t = Ui.card(this, 12, 20);
        TextView l = Ui.tv(this, label, 10, Ui.MUTED, false);
        l.setLetterSpacing(0.06f);
        l.setSingleLine(true);
        t.addView(l);
        TextView v = Ui.tv(this, value, 19, "—".equals(value) ? Ui.MUTED : Ui.WHITE, true);
        v.setSingleLine(true);
        t.addView(v, Ui.lpMargin(this, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 4, 0));
        TextView s = Ui.tv(this, sub == null ? "" : sub, 11, Ui.MUTED, false);
        s.setSingleLine(true);
        s.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.addView(s);
        // titik warna kecil di label supaya tiap kartu punya aksen
        l.setTextColor((color & 0x00FFFFFF) | 0xCC000000);
        return t;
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
        btnSave.setText("Menyimpan…");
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
            btnSave.setText("Simpan ke Galeri");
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
