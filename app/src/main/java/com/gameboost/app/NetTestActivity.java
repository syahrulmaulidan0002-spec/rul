package com.gameboost.app;

import android.app.Activity;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Tes Jaringan: ping 30 sampel (jitter, paket hilang), lalu unduh dan unggah ke server uji Cloudflare.
 * Tampilan: cincin pengukur + tiga langkah + grafik langsung, lalu kartu hasil yang naik satu per satu.
 * Semua pengukuran di thread sendiri; tampilan hanya diubah lewat ui().
 */
public class NetTestActivity extends Activity {

    private static final String DOWN_URL = "https://speed.cloudflare.com/__down?bytes=25000000";
    private static final String UP_URL = "https://speed.cloudflare.com/__up";
    private static final String UA = "Mozilla/5.0 (Linux; Android) GameBoost";
    private static final int PING_SAMPLES = 30;
    private static final int PING_GAP_MS = 150;
    private static final long DOWN_MS = 8000, DOWN_SKIP_MS = 2000;
    private static final long UP_MS = 6000, UP_SKIP_MS = 1500;
    private static final int UP_BODY = 4 * 1024 * 1024;

    private static final int[] PH_A = {Ui.GREEN, Ui.ORANGE, Ui.PURPLE};
    private static final int[] PH_B = {Ui.CYAN, 0xFFFFD60A, 0xFFBF5AF2};
    private static final String[] PH_NAME = {"Ping", "Unduh", "Unggah"};
    private static final String[] PH_UNIT = {"ms", "Mbps", "Mbps"};
    private static final String[] PH_LABEL = {"Mengukur ping", "Mengukur unduh", "Mengukur unggah"};

    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile boolean cancel = false;
    private volatile boolean destroyed = false;

    // tampilan
    private LinearLayout headerBox;
    private TextView headerSub;
    private LinearLayout body;
    private LinearLayout stage;
    private LinearLayout result;
    private GaugeView gauge;
    private LinearLayout center;
    private TextView tvVal, tvUnit, tvLabel;
    private final FrameLayout[] stepCircle = new FrameLayout[3];
    private final TextView[] stepNum = new TextView[3];
    private final ImageView[] stepChk = new ImageView[3];
    private final TextView[] stepName = new TextView[3];
    private final View[] connFill = new View[2];
    private LineChartView liveGraph;
    private TextView btn;

    // keadaan tes (hanya diakses di thread utama)
    private int phase = -1;
    private final ArrayList<Integer> live = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundResource(R.drawable.bg_app_aurora);
        LinearLayout col = Ui.vbox(this);
        root.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        Ui.applyInsets(this, root);

        headerBox = Ui.header(this, "Tes Jaringan", "Membaca jaringan…", null);
        headerSub = (TextView) ((LinearLayout) headerBox.getChildAt(1)).getChildAt(1);
        col.addView(headerBox);

        ScrollView sv = new ScrollView(this);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalScrollBarEnabled(false);
        body = Ui.vbox(this);
        int side = Ui.dp(this, 16);
        body.setPadding(side, Ui.dp(this, 8), side, Ui.dp(this, 32));
        sv.addView(body, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(sv, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        buildStage();
        body.addView(stage);
        result = Ui.vbox(this);
        result.setVisibility(View.GONE);
        body.addView(result);

        btn = Ui.tv(this, "Mulai Tes", 16, Ui.WHITE, true);
        btn.setGravity(Gravity.CENTER);
        btn.setClickable(true);
        btn.setOnClickListener(v -> onButton());
        Motion.press(btn);
        body.addView(btn, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 54), 18, 0));
        styleButton(0);

        resetStage("Siap mengukur");
        showLinkNow();
        Motion.stagger(stage, 0);
    }

    @Override
    public void finish() {
        cancel = true;
        super.finish();
        overridePendingTransition(R.anim.pop_in, R.anim.pop_out);
    }

    @Override
    protected void onDestroy() {
        cancel = true;
        destroyed = true;
        super.onDestroy();
    }

    private void ui(Runnable r) {
        if (destroyed || isFinishing() || isDestroyed()) return;
        runOnUiThread(r);
    }

    // ---------------------------------------------------------------- tombol

    /** mode 0 = Mulai Tes, 1 = Hentikan tes, 2 = Ulangi Tes. */
    private void styleButton(int mode) {
        if (mode == 1) {
            btn.setText("Hentikan tes");
            btn.setTextColor(Ui.RED);
            btn.setBackground(Ui.glass(this, 20));
        } else {
            btn.setText(mode == 2 ? "Ulangi Tes" : "Mulai Tes");
            btn.setTextColor(Ui.WHITE);
            btn.setBackground(Ui.gradient(this, Ui.BLUE, Ui.PURPLE, 20));
        }
    }

    private void onButton() {
        if (running.get()) {
            cancel = true;                       // tes berhenti, tampilan kembali ke awal lewat endTest()
            return;
        }
        startTest();
    }

    // ---------------------------------------------------------------- panggung pengukuran

    private void buildStage() {
        stage = Ui.card(this, 18, 28);
        stage.setGravity(Gravity.CENTER_HORIZONTAL);

        FrameLayout gf = new FrameLayout(this);
        gauge = new GaugeView(this);
        gf.addView(gauge, new FrameLayout.LayoutParams(Ui.dp(this, 216), Ui.dp(this, 216), Gravity.CENTER));
        center = Ui.vbox(this);
        center.setGravity(Gravity.CENTER_HORIZONTAL);
        tvVal = Ui.tv(this, "—", 54, Ui.WHITE, true);
        tvVal.setSingleLine(true);
        tvVal.setLetterSpacing(-0.03f);
        center.addView(tvVal);
        tvUnit = Ui.tv(this, "", 15, Ui.MUTED, true);
        center.addView(tvUnit);
        tvLabel = Ui.tv(this, "", 13, Ui.MUTED, false);
        tvLabel.setGravity(Gravity.CENTER);
        tvLabel.setSingleLine(true);
        center.addView(tvLabel, Ui.lpMargin(this, ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 4, 0));
        gf.addView(center, new FrameLayout.LayoutParams(Ui.dp(this, 160), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        stage.addView(gf, Ui.lp(Ui.dp(this, 216), Ui.dp(this, 216)));

        // tiga langkah dengan garis penghubung
        LinearLayout steps = Ui.hbox(this);
        for (int i = 0; i < 3; i++) {
            LinearLayout one = Ui.vbox(this);
            one.setGravity(Gravity.CENTER_HORIZONTAL);
            FrameLayout circle = new FrameLayout(this);
            TextView num = Ui.tv(this, String.valueOf(i + 1), 13, Ui.MUTED, true);
            num.setGravity(Gravity.CENTER);
            circle.addView(num, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            ImageView chk = new ImageView(this);
            chk.setImageResource(R.drawable.ic_check);
            chk.setColorFilter(0xFF000000);
            chk.setAlpha(0f);
            circle.addView(chk, new FrameLayout.LayoutParams(Ui.dp(this, 16), Ui.dp(this, 16), Gravity.CENTER));
            one.addView(circle, Ui.lp(Ui.dp(this, 28), Ui.dp(this, 28)));
            TextView nm = Ui.tv(this, PH_NAME[i], 12, Ui.MUTED, false);
            one.addView(nm, Ui.lpMargin(this, ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 4, 0));
            stepCircle[i] = circle;
            stepNum[i] = num;
            stepChk[i] = chk;
            stepName[i] = nm;
            steps.addView(one, Ui.lp(Ui.dp(this, 64), ViewGroup.LayoutParams.WRAP_CONTENT));
            if (i < 2) {
                FrameLayout track = new FrameLayout(this);
                track.setBackground(Ui.fill(this, 0x1AFFFFFF, 2));
                View fill = new View(this);
                fill.setBackground(Ui.fill(this, Ui.GREEN, 2));
                track.addView(fill, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
                fill.setPivotX(0f);
                fill.setScaleX(0f);
                connFill[i] = fill;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 3), 1f);
                lp.bottomMargin = Ui.dp(this, 18);          // sejajar dengan lingkaran, bukan dengan nama
                steps.addView(track, lp);
            }
        }
        steps.setGravity(Gravity.TOP);
        stage.addView(steps, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 14, 0));

        liveGraph = new LineChartView(this);
        liveGraph.setCompact(true);
        liveGraph.setEmptyText("Grafik muncul saat mengukur");
        stage.addView(liveGraph, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 86), 14, 0));
    }

    /** Kembalikan panggung ke keadaan awal (belum mengukur). */
    private void resetStage(String label) {
        phase = -1;
        live.clear();
        gauge.setColors(PH_A[0], PH_B[0]);
        gauge.setProgress(0f);
        tvVal.setText("—");
        tvUnit.setText("");
        tvLabel.setText(label);
        center.setAlpha(1f);
        center.setTranslationY(0f);
        for (int i = 0; i < 3; i++) paintStep(i, -1, false);
        for (int i = 0; i < 2; i++) {
            connFill[i].animate().cancel();
            connFill[i].setScaleX(0f);
        }
        liveGraph.setSeries(new int[0], 1, "", 1f, PH_A[0]);
        stage.setAlpha(1f);
        stage.setTranslationY(0f);
        stage.setScaleX(1f);
        stage.setScaleY(1f);
        stage.setVisibility(View.VISIBLE);
    }

    /** Warna lingkaran langkah i untuk fase saat ini: selesai (centang), aktif, atau menunggu. */
    private void paintStep(int i, int cur, boolean animate) {
        FrameLayout c = stepCircle[i];
        boolean done = i < cur;
        boolean active = i == cur;
        if (done) {
            c.setBackground(Ui.fill(this, Ui.GREEN, 100));
            stepNum[i].setAlpha(0f);
            stepName[i].setTextColor(Ui.WHITE);
            ImageView chk = stepChk[i];
            chk.animate().cancel();
            if (animate && Motion.enabled(this)) {
                chk.setAlpha(1f);
                chk.setScaleX(0f);
                chk.setScaleY(0f);
                chk.animate().scaleX(1f).scaleY(1f).setDuration(420).setInterpolator(Motion.SPRING).start();
            } else {
                chk.setAlpha(1f);
                chk.setScaleX(1f);
                chk.setScaleY(1f);
            }
        } else {
            stepChk[i].animate().cancel();
            stepChk[i].setAlpha(0f);
            stepNum[i].setAlpha(1f);
            if (active) {
                c.setBackground(Ui.fill(this, PH_A[i], 100));
                stepNum[i].setTextColor(0xFF000000);
                stepName[i].setTextColor(Ui.WHITE);
            } else {
                c.setBackground(Ui.fill(this, 0x1AFFFFFF, 100));
                stepNum[i].setTextColor(Ui.MUTED);
                stepName[i].setTextColor(Ui.MUTED);
            }
        }
    }

    /** Pindah ke fase p (0 ping, 1 unduh, 2 unggah) dengan transisi label/angka dan centang langkah. */
    private void enterPhase(final int p) {
        final int prev = phase;
        phase = p;
        live.clear();
        liveGraph.setSeries(new int[0], 1, "", 1f, PH_A[p]);
        gauge.setColors(PH_A[p], PH_B[p]);
        gauge.setProgress(0f);
        for (int i = 0; i < 3; i++) paintStep(i, p, i == p - 1);
        if (p > 0) {
            View f = connFill[p - 1];
            f.animate().cancel();
            if (Motion.enabled(this)) f.animate().scaleX(1f).setDuration(420).setInterpolator(Motion.IOS).start();
            else f.setScaleX(1f);
        }
        final Runnable swap = new Runnable() {
            @Override public void run() {
                tvVal.setText("—");
                tvUnit.setText(PH_UNIT[p]);
                tvLabel.setText(PH_LABEL[p]);
                tvVal.setTextColor(Ui.WHITE);
            }
        };
        if (prev < 0 || !Motion.enabled(this)) {
            swap.run();
            center.setAlpha(1f);
            center.setTranslationY(0f);
            return;
        }
        final float rise = Ui.dp(this, 10);
        center.animate().cancel();
        center.animate().alpha(0f).translationY(-rise).setDuration(160).setInterpolator(Motion.IOS)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        swap.run();
                        center.setTranslationY(rise);
                        center.animate().alpha(1f).translationY(0f).setDuration(300).setInterpolator(Motion.IOS).start();
                    }
                }).start();
    }

    private void pushLive(int v, float progress) {
        if (phase < 0) return;
        live.add(v);
        liveGraph.setSeries(SessionLog.copy(live), 1, "", 1f, PH_A[phase]);
        gauge.setProgress(progress);
    }

    // ---------------------------------------------------------------- info jaringan

    private void showLinkNow() {
        try {
            showLink(NetProbe.link(this));
        } catch (Throwable ignored) {
            headerSub.setText("Ukur ping, unduh, dan unggah");
        }
    }

    private void showLink(NetProbe.Link l) {
        if (!l.online) {
            headerSub.setText("Offline");
            headerSub.setTextColor(Ui.RED);
            return;
        }
        headerSub.setTextColor(Ui.MUTED);
        if (l.wifi) {
            String s = l.band.isEmpty() ? "Wi-Fi" : "Wi-Fi " + l.band;
            if (l.rssi != NetProbe.NO_RSSI) s += " · " + l.rssi + " dBm";
            headerSub.setText(s);
        } else {
            headerSub.setText(l.cellular ? "Data seluler" : "Online");
        }
    }

    // ---------------------------------------------------------------- jalannya tes

    private void startTest() {
        if (!running.compareAndSet(false, true)) return;
        cancel = false;
        result.removeAllViews();
        result.setVisibility(View.GONE);
        resetStage("Memulai…");
        styleButton(1);
        new Thread(this::runTest, "gb-nettest").start();
    }

    private void endTest(final boolean completed, final String message) {
        running.set(false);
        ui(() -> {
            if (completed) {
                styleButton(2);
            } else {
                styleButton(0);
                resetStage(message == null ? "Tes dihentikan" : message);
            }
        });
    }

    /** Hasil lengkap satu tes, dikirim ke tampilan setelah selesai. */
    private static final class Outcome {
        NetProbe.Link link;
        NetProbe.Stats ps;
        int q;
        double down = -1, up = -1;
        List<Double> samples = new ArrayList<>();
    }

    private void runTest() {
        boolean completed = false;
        String message = null;
        try {
            final NetProbe.Link link = NetProbe.link(this);
            ui(() -> showLink(link));
            if (!link.online) {
                message = "Tidak ada internet";
                return;
            }
            final Outcome o = new Outcome();
            o.link = link;

            // 1. Ping + jitter + paket hilang
            ui(() -> enterPhase(0));
            String host = "1.1.1.1";
            if (NetProbe.tcpOnce(host, 443, 2000) < 0 && NetProbe.tcpOnce("8.8.8.8", 443, 2000) >= 0) {
                host = "8.8.8.8";
            }
            NetProbe.Window w = new NetProbe.Window(PING_SAMPLES);
            for (int i = 0; i < PING_SAMPLES; i++) {
                if (cancel) return;
                final double ms = NetProbe.tcpOnce(host, 443, 2000);
                w.add(ms);
                o.samples.add(ms);
                final int idx = i + 1;
                ui(() -> {
                    if (phase != 0) return;
                    if (ms >= 0) {
                        tvVal.setText(String.valueOf(Math.round(ms)));
                    }
                    pushLive(ms >= 0 ? (int) Math.round(ms) : -1, idx / (float) PING_SAMPLES);
                });
                SystemClock.sleep(PING_GAP_MS);
            }
            o.ps = w.stats();
            o.q = NetProbe.quality(o.ps);
            final NetProbe.Stats ps0 = o.ps;
            ui(() -> {
                if (phase == 0 && ps0.ok > 0) tvVal.setText(String.valueOf(Math.round(ps0.avg)));
                gauge.setProgress(1f);
            });
            SystemClock.sleep(350);

            // 2. Unduh
            if (cancel) return;
            ui(() -> enterPhase(1));
            o.down = measureDown();

            // 3. Unggah
            if (cancel) return;
            ui(() -> enterPhase(2));
            o.up = measureUp();
            if (cancel) return;

            completed = true;
            ui(() -> showResult(o));
        } catch (Throwable t) {
            android.util.Log.w("GameBoost", "tes jaringan gagal", t);
            message = "Tes gagal, coba lagi";
        } finally {
            endTest(completed, message);
        }
    }

    // ---------------------------------------------------------------- hasil

    private static int colorOfQ(int q) {
        switch (q) {
            case NetProbe.Q_GOOD: return Ui.GREEN;
            case NetProbe.Q_FAIR: return Ui.ORANGE;
            case NetProbe.Q_BAD: return Ui.RED;
            default: return Ui.MUTED;
        }
    }

    private static String fmt(double ms) {
        return ms >= 100 ? String.format(Locale.US, "%.0f", ms) : String.format(Locale.US, "%.1f", ms);
    }

    private static String speedText(double mbps) {
        if (mbps < 0) return "—";
        return String.format(Locale.US, mbps >= 100 ? "%.0f" : "%.1f", mbps);
    }

    private void showResult(Outcome o) {
        // tahap akhir: pengukur, langkah, dan grafik naik sambil mengecil dan memudar
        phase = 3;
        for (int i = 0; i < 3; i++) paintStep(i, 3, i == 2);
        connFill[1].animate().scaleX(1f).setDuration(300).start();
        gauge.setProgress(1f);

        buildResult(o);
        headerSub.setText("Selesai");
        headerSub.setTextColor(Ui.GREEN);

        final Runnable reveal = new Runnable() {
            @Override public void run() {
                stage.setVisibility(View.GONE);
                result.setVisibility(View.VISIBLE);
                for (int i = 0; i < result.getChildCount(); i++) {
                    Motion.rise(result.getChildAt(i), i * 150L);
                }
                View chk = result.findViewWithTag("verdictCheck");
                if (chk != null && Motion.enabled(NetTestActivity.this)) {
                    chk.setScaleX(0f);
                    chk.setScaleY(0f);
                    chk.animate().scaleX(1f).scaleY(1f).setStartDelay(250).setDuration(480)
                            .setInterpolator(Motion.SPRING).start();
                }
            }
        };
        if (!Motion.enabled(this)) {
            reveal.run();
            return;
        }
        stage.animate().cancel();
        stage.animate().translationY(-Ui.dp(this, 70)).scaleX(0.92f).scaleY(0.92f).alpha(0f)
                .setStartDelay(450).setDuration(480).setInterpolator(Motion.IOS)
                .withEndAction(reveal).start();
    }

    private void buildResult(Outcome o) {
        result.removeAllViews();
        NetProbe.Stats ps = o.ps;
        int qc = colorOfQ(o.q);
        List<String> why = reasons(o);

        // kartu vonis
        LinearLayout v = Ui.hbox(this);
        v.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16));
        android.graphics.drawable.GradientDrawable vb = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[]{(qc & 0x00FFFFFF) | 0x4D000000, (qc & 0x00FFFFFF) | 0x1A000000});
        vb.setCornerRadius(Ui.dp(this, 26));
        vb.setStroke(Math.max(1, Ui.dp(this, 0.5f)), (qc & 0x00FFFFFF) | 0x55000000);
        v.setBackground(vb);
        FrameLayout badge = new FrameLayout(this);
        badge.setBackground(Ui.fill(this, qc, 100));
        ImageView ck = new ImageView(this);
        ck.setImageResource(R.drawable.ic_check);
        ck.setColorFilter(0xFF000000);
        ck.setTag("verdictCheck");
        badge.addView(ck, new FrameLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24), Gravity.CENTER));
        v.addView(badge, Ui.lp(Ui.dp(this, 46), Ui.dp(this, 46)));
        LinearLayout vt = Ui.vbox(this);
        vt.setPadding(Ui.dp(this, 14), 0, 0, 0);
        vt.addView(Ui.tv(this, title(o.q), 17, Ui.WHITE, true));
        TextView vs = Ui.tv(this, ps.ok > 0 ? "Ping rata-rata " + fmt(ps.avg) + " ms, paket hilang "
                + String.format(Locale.US, "%.0f%%", ps.lossPct()) : "Tidak ada balasan dari server uji",
                13, Ui.MUTED, false);
        vt.addView(vs);
        v.addView(vt, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        result.addView(v, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ping, jitter, hilang
        LinearLayout row = Ui.hbox(this);
        row.setGravity(Gravity.TOP);
        double loss = ps.lossPct();
        row.addView(tile("PING", ps.ok > 0 ? fmt(ps.avg) : "—", "ms", qc), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(tile("JITTER", ps.ok > 0 ? fmt(ps.jitter) : "—", "ms",
                ps.jitter <= 20 ? Ui.GREEN : (ps.jitter <= 40 ? Ui.ORANGE : Ui.RED)),
                Ui.lpMarginW(this, 8));
        row.addView(tile("HILANG", String.format(Locale.US, "%.0f", loss), "%",
                loss <= 1 ? Ui.GREEN : (loss <= 4 ? Ui.ORANGE : Ui.RED)), Ui.lpMarginW(this, 8));
        result.addView(row, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, 0));

        // grafik ping
        LinearLayout gc = Ui.card(this, 14, 22);
        gc.addView(Ui.tv(this, "Ping selama tes", 14, Ui.WHITE, true));
        int[] pv = new int[o.samples.size()];
        for (int i = 0; i < pv.length; i++) {
            double s = o.samples.get(i);
            pv[i] = s < 0 ? -1 : (int) Math.round(s);
        }
        LineChartView g = new LineChartView(this);
        g.setCompact(true);
        g.setSeries(pv, 1, "ms", 1f, qc == Ui.MUTED ? Ui.CYAN : qc);
        gc.addView(g, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 86), 8, 0));
        LinearLayout mm = Ui.hbox(this);
        mm.addView(miniStat("Terendah", ps.ok > 0 ? fmt(ps.min) + " ms" : "—"), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mm.addView(miniStat("Rata-rata", ps.ok > 0 ? fmt(ps.avg) + " ms" : "—"), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mm.addView(miniStat("Tertinggi", ps.ok > 0 ? fmt(ps.max) + " ms" : "—"), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        gc.addView(mm, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8, 0));
        result.addView(gc, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, 0));

        // unduh dan unggah
        LinearLayout sp = Ui.hbox(this);
        sp.setGravity(Gravity.TOP);
        sp.addView(tile("UNDUH", speedText(o.down), o.down < 0 ? "" : "Mbps", Ui.ORANGE), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sp.addView(tile("UNGGAH", speedText(o.up), o.up < 0 ? "" : "Mbps", Ui.PURPLE), Ui.lpMarginW(this, 8));
        result.addView(sp, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, 0));

        // kartu Wi-Fi atau seluler
        result.addView(linkCard(o.link), Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, 0));

        // penilaian
        LinearLayout pc = Ui.card(this, 16, 22);
        boolean good = o.q == NetProbe.Q_GOOD;
        pc.addView(Ui.tv(this, good ? "Penilaian" : "Yang perlu diperbaiki", 14, Ui.WHITE, true));
        for (String s : why) {
            LinearLayout r = Ui.hbox(this);
            r.setGravity(Gravity.TOP);
            View dot = new View(this);
            dot.setBackground(Ui.fill(this, good ? Ui.GREEN : Ui.ORANGE, 100));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dp(this, 7), Ui.dp(this, 7));
            dlp.topMargin = Ui.dp(this, 7);
            r.addView(dot, dlp);
            TextView t = Ui.tv(this, s, 13.5f, 0xE6FFFFFF, false);
            t.setLineSpacing(Ui.dp(this, 2), 1f);
            t.setPadding(Ui.dp(this, 10), 0, 0, 0);
            r.addView(t, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            pc.addView(r, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 8, 0));
        }
        result.addView(pc, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, 0));

        TextView note = Ui.tv(this, "Ping diukur lewat sambungan TCP ke server uji publik, jadi bisa sedikit berbeda "
                + "dari ping di dalam game. Hasil juga bergantung pada kondisi jaringan saat itu.", 11.5f, Ui.MUTED, false);
        note.setLineSpacing(Ui.dp(this, 2), 1f);
        result.addView(note, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, 4));
    }

    private View tile(String label, String value, String unit, int color) {
        LinearLayout t = Ui.card(this, 12, 20);
        TextView l = Ui.tv(this, label, 10, Ui.MUTED, false);
        l.setLetterSpacing(0.08f);
        t.addView(l);
        LinearLayout vr = Ui.hbox(this);
        vr.setGravity(Gravity.BOTTOM);
        TextView v = Ui.tv(this, value, 24, "—".equals(value) ? Ui.MUTED : color, true);
        v.setSingleLine(true);
        vr.addView(v);
        if (!unit.isEmpty()) {
            TextView u = Ui.tv(this, unit, 12, Ui.MUTED, false);
            u.setPadding(Ui.dp(this, 3), 0, 0, Ui.dp(this, 4));
            vr.addView(u);
        }
        t.addView(vr, Ui.lpMargin(this, ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 4, 0));
        return t;
    }

    private View miniStat(String label, String value) {
        LinearLayout c = Ui.vbox(this);
        c.addView(Ui.tv(this, label, 11, Ui.MUTED, false));
        TextView v = Ui.tv(this, value, 14, Ui.WHITE, true);
        v.setSingleLine(true);
        c.addView(v);
        return c;
    }

    private View linkCard(NetProbe.Link l) {
        LinearLayout c = Ui.card(this, 16, 22);
        LinearLayout top = Ui.hbox(this);
        TextView name = Ui.tv(this, l.wifi ? "Wi-Fi" : (l.cellular ? "Data seluler" : "Jaringan"), 14, Ui.WHITE, true);
        top.addView(name);
        if (l.wifi && !l.band.isEmpty()) {
            boolean slow = "2.4 GHz".equals(l.band);
            TextView b = Ui.tv(this, l.band, 11.5f, slow ? Ui.ORANGE : Ui.GREEN, true);
            b.setPadding(Ui.dp(this, 9), Ui.dp(this, 3), Ui.dp(this, 9), Ui.dp(this, 3));
            b.setBackground(Ui.fill(this, slow ? 0x29FF9F0A : 0x2930D158, 100));
            top.addView(b, Ui.lpMargin(this, ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10));
        }
        c.addView(top);
        if (!l.wifi) {
            TextView s = Ui.tv(this, l.cellular ? "Sinyal dan kecepatan link hanya tersedia untuk Wi-Fi."
                    : "Informasi Wi-Fi tidak tersedia.", 13, Ui.MUTED, false);
            c.addView(s, Ui.lpMargin(this, ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 6, 0));
            return c;
        }
        LinearLayout r = Ui.hbox(this);
        r.addView(signalBars(l.rssi));
        TextView sig = Ui.tv(this, NetProbe.signalText(l.rssi), 13, Ui.WHITE, false);
        sig.setPadding(Ui.dp(this, 10), 0, 0, 0);
        r.addView(sig, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView link = Ui.tv(this, l.linkMbps > 0 ? "Link " + l.linkMbps + " Mbps" : "Link —", 13, Ui.MUTED, false);
        r.addView(link);
        c.addView(r, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, 0));
        return c;
    }

    private View signalBars(int rssi) {
        int level = rssi == NetProbe.NO_RSSI ? 0 : (rssi >= -55 ? 4 : (rssi >= -65 ? 3 : (rssi >= -75 ? 2 : 1)));
        int on = level >= 3 ? Ui.GREEN : (level == 2 ? Ui.ORANGE : Ui.RED);
        LinearLayout bars = Ui.hbox(this);
        bars.setGravity(Gravity.BOTTOM);
        for (int i = 0; i < 4; i++) {
            View b = new View(this);
            b.setBackground(Ui.fill(this, i < level ? on : 0x26FFFFFF, 2));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 5), Ui.dp(this, 6 + i * 4));
            if (i > 0) lp.setMarginStart(Ui.dp(this, 3));
            bars.addView(b, lp);
        }
        return bars;
    }

    private static String title(int q) {
        switch (q) {
            case NetProbe.Q_GOOD: return "Bagus untuk game online";
            case NetProbe.Q_FAIR: return "Cukup untuk game online";
            case NetProbe.Q_BAD: return "Kurang bagus untuk game online";
            default: return "Server uji tidak terjangkau";
        }
    }

    private static List<String> reasons(Outcome o) {
        NetProbe.Link l = o.link;
        NetProbe.Stats ps = o.ps;
        List<String> why = new ArrayList<>();
        if (ps.ok == 0) {
            why.add("Tidak ada balasan dari server uji. Cek koneksi atau coba lagi.");
            return why;
        }
        if (l.wifi && NetProbe.weak(l.rssi)) why.add("Sinyal Wi-Fi lemah. Dekatkan HP ke router.");
        if (l.wifi && "2.4 GHz".equals(l.band)) {
            why.add("Pita 2.4 GHz lebih padat dan mudah terganggu. Pakai 5 GHz bila router mendukung.");
        }
        if (ps.jitter > 20) why.add("Ping naik-turun (jitter tinggi), game bisa terasa patah-patah.");
        if (ps.lossPct() > 1) why.add("Ada paket hilang, koneksi putus-putus.");
        if (ps.avg > 70) why.add("Ping ke server uji cukup tinggi.");
        if (o.down >= 0 && o.down < 5) why.add("Unduhan lambat (di bawah 5 Mbps).");
        if (why.isEmpty()) why.add("Ping rendah dan stabil saat diuji.");
        return why;
    }

    // ---------------------------------------------------------------- kecepatan

    /**
     * Unduh dari server uji lewat 4 sambungan sekaligus. Byte dihitung hanya setelah masa
     * pemanasan (supaya kecepatan awal yang lambat tidak menurunkan hasil). Mbps, atau -1 bila gagal.
     */
    private double measureDown() {
        final AtomicLong bytes = new AtomicLong();
        final long start = SystemClock.elapsedRealtime();
        final long end = start + DOWN_MS;
        Thread[] ts = new Thread[4];
        for (int i = 0; i < ts.length; i++) {
            ts[i] = new Thread(() -> {
                byte[] buf = new byte[64 * 1024];
                while (!cancel && SystemClock.elapsedRealtime() < end) {
                    HttpURLConnection c = null;
                    try {
                        c = (HttpURLConnection) new URL(DOWN_URL).openConnection();
                        c.setConnectTimeout(4000);
                        c.setReadTimeout(4000);
                        c.setUseCaches(false);
                        c.setRequestProperty("User-Agent", UA);
                        c.setRequestProperty("Accept-Encoding", "identity");
                        InputStream in = c.getInputStream();
                        int n;
                        while (!cancel && SystemClock.elapsedRealtime() < end && (n = in.read(buf)) > 0) {
                            bytes.addAndGet(n);
                        }
                    } catch (Exception e) {
                        SystemClock.sleep(300);
                    } finally {
                        if (c != null) c.disconnect();
                    }
                }
            }, "gb-down");
            ts[i].start();
        }
        double r = windowSpeed(bytes, start, DOWN_SKIP_MS, end);
        joinAll(ts);
        return r;
    }

    private double measureUp() {
        final AtomicLong bytes = new AtomicLong();
        final long start = SystemClock.elapsedRealtime();
        final long end = start + UP_MS;
        Thread[] ts = new Thread[3];
        for (int i = 0; i < ts.length; i++) {
            ts[i] = new Thread(() -> {
                byte[] chunk = new byte[64 * 1024];
                while (!cancel && SystemClock.elapsedRealtime() < end) {
                    HttpURLConnection c = null;
                    try {
                        c = (HttpURLConnection) new URL(UP_URL).openConnection();
                        c.setConnectTimeout(4000);
                        c.setReadTimeout(4000);
                        c.setUseCaches(false);
                        c.setDoOutput(true);
                        c.setRequestMethod("POST");
                        c.setRequestProperty("User-Agent", UA);
                        c.setRequestProperty("Content-Type", "application/octet-stream");
                        c.setFixedLengthStreamingMode(UP_BODY);
                        OutputStream out = c.getOutputStream();
                        int sent = 0;
                        while (!cancel && sent < UP_BODY && SystemClock.elapsedRealtime() < end) {
                            int n = Math.min(chunk.length, UP_BODY - sent);
                            out.write(chunk, 0, n);
                            sent += n;
                            bytes.addAndGet(n);
                        }
                        if (sent == UP_BODY) {
                            c.getResponseCode();
                        }
                    } catch (Exception e) {
                        SystemClock.sleep(300);
                    } finally {
                        if (c != null) c.disconnect();
                    }
                }
            }, "gb-up");
            ts[i].start();
        }
        double r = windowSpeed(bytes, start, UP_SKIP_MS, end);
        joinAll(ts);
        return r;
    }

    /** Menunggu sampai akhir, mengukur byte setelah masa pemanasan, sambil menampilkan angka berjalan. */
    private double windowSpeed(AtomicLong bytes, long start, long skipMs, long end) {
        long t0 = -1, b0 = 0, lastShown = 0;
        double last = -1;
        while (!cancel) {
            long now = SystemClock.elapsedRealtime();
            if (now >= end) break;
            if (t0 < 0 && now >= start + skipMs) {
                t0 = now;
                b0 = bytes.get();
                lastShown = now;
            }
            if (t0 >= 0 && now - lastShown >= 500 && now - t0 >= 500) {
                lastShown = now;
                final double mbps = (bytes.get() - b0) * 8.0 / ((now - t0) / 1000.0) / 1e6;
                final float frac = Math.min(1f, (now - start) / (float) (end - start));
                last = mbps;
                ui(() -> {
                    if (phase != 1 && phase != 2) return;
                    tvVal.setText(speedText(mbps));
                    pushLive((int) Math.round(mbps), frac);
                });
            }
            SystemClock.sleep(100);
        }
        if (cancel || t0 < 0) return -1;
        long t1 = SystemClock.elapsedRealtime();
        long db = bytes.get() - b0;
        if (db <= 0 || t1 <= t0) return -1;
        double r = db * 8.0 / ((t1 - t0) / 1000.0) / 1e6;
        final float full = 1f;
        ui(() -> gauge.setProgress(full));
        return last < 0 ? -1 : r;
    }

    private static void joinAll(Thread[] ts) {
        for (Thread t : ts) {
            try {
                t.join(3000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }
}
