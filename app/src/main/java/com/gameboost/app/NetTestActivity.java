package com.gameboost.app;

import android.app.Activity;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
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
 * Tes Jaringan: info Wi-Fi (2.4 / 5 GHz, sinyal), ping 30 sampel, jitter, paket hilang,
 * lalu kecepatan unduh dan unggah dari server uji Cloudflare.
 * Semua pengukuran di thread sendiri; tampilan hanya diperbarui lewat runOnUiThread.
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

    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile boolean cancel = false;

    private TextView sumTitle, sumSub, progress;
    private Button btnStart;
    private TextView vNet, vSignal, vLink, vPing, vRange, vJitter, vLoss, vDown, vUp;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_nettest);

        if (Build.VERSION.SDK_INT >= 35) {
            findViewById(R.id.rootNet).setOnApplyWindowInsetsListener((v, insets) -> {
                Insets i = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            });
        }

        sumTitle = findViewById(R.id.nSumTitle);
        sumSub = findViewById(R.id.nSumSub);
        progress = findViewById(R.id.nProgress);
        btnStart = findViewById(R.id.nStart);

        LinearLayout box = findViewById(R.id.nRows);
        vNet = addRow(box, "Jaringan");
        vSignal = addRow(box, "Sinyal Wi-Fi");
        vLink = addRow(box, "Kecepatan link");
        vPing = addRow(box, "Ping rata-rata");
        vRange = addRow(box, "Terendah / tertinggi");
        vJitter = addRow(box, "Jitter");
        vLoss = addRow(box, "Paket hilang");
        vDown = addRow(box, "Unduh");
        vUp = addRow(box, "Unggah");

        findViewById(R.id.nBack).setOnClickListener(v -> finish());
        btnStart.setOnClickListener(v -> startTest());
        Motion.pressAll(findViewById(R.id.nBack));
        Motion.pressAll(btnStart);
        showLinkNow();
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
        super.onDestroy();
    }

    // ---------------------------------------------------------------- tampilan

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private TextView addRow(LinearLayout parent, String label) {
        if (parent.getChildCount() > 0) {
            View div = new View(this);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2));
            dlp.setMarginStart(dp(16));
            div.setLayoutParams(dlp);
            div.setBackgroundColor(SysInfo.color(this, R.color.stroke));
            parent.addView(div);
        }
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(dp(16), dp(13), dp(16), dp(13));

        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(SysInfo.color(this, R.color.text));
        l.setTextSize(15f);
        l.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        line.addView(l);

        TextView v = new TextView(this);
        v.setText("—");
        v.setTextColor(SysInfo.color(this, R.color.muted));
        v.setTextSize(15f);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setGravity(Gravity.END);
        v.setSingleLine(true);
        line.addView(v);

        parent.addView(line);
        return v;
    }

    private void ui(Runnable r) {
        if (isFinishing() || isDestroyed()) return;
        runOnUiThread(r);
    }

    private void setVal(TextView t, String text, int colorRes) {
        t.setText(text);
        t.setTextColor(SysInfo.color(this, colorRes));
    }

    private void setProgress(final String s) {
        ui(() -> progress.setText(s));
    }

    private static int colorOf(int q) {
        switch (q) {
            case NetProbe.Q_GOOD: return R.color.ok;
            case NetProbe.Q_FAIR: return R.color.warn;
            case NetProbe.Q_BAD: return R.color.danger;
            default: return R.color.muted;
        }
    }

    /** Info Wi-Fi saat halaman dibuka (cepat, di thread utama). */
    private void showLinkNow() {
        try {
            showLink(NetProbe.link(this));
        } catch (Throwable ignored) {
        }
    }

    private void showLink(NetProbe.Link l) {
        if (!l.online) {
            setVal(vNet, "Offline", R.color.danger);
            return;
        }
        if (l.wifi) {
            setVal(vNet, l.band.isEmpty() ? "Wi-Fi" : "Wi-Fi " + l.band, R.color.text);
            setVal(vSignal, NetProbe.signalText(l.rssi),
                    l.rssi == NetProbe.NO_RSSI ? R.color.muted : (NetProbe.weak(l.rssi) ? R.color.warn : R.color.ok));
            setVal(vLink, l.linkMbps > 0 ? l.linkMbps + " Mbps" : "—", R.color.text);
        } else {
            setVal(vNet, l.cellular ? "Seluler" : "Online", R.color.text);
            setVal(vSignal, "—", R.color.muted);
            setVal(vLink, "—", R.color.muted);
        }
    }

    // ---------------------------------------------------------------- jalannya tes

    private void startTest() {
        if (!running.compareAndSet(false, true)) return;
        cancel = false;
        for (TextView t : new TextView[]{vPing, vRange, vJitter, vLoss, vDown, vUp}) {
            setVal(t, "—", R.color.muted);
        }
        sumTitle.setText("Sedang mengukur…");
        sumSub.setText("Jangan tutup halaman ini.");
        btnStart.setEnabled(false);
        btnStart.setAlpha(0.5f);
        btnStart.setText("Mengukur…");
        new Thread(this::runTest, "gb-nettest").start();
    }

    private void endTest() {
        running.set(false);
        ui(() -> {
            btnStart.setEnabled(true);
            btnStart.setAlpha(1f);
            btnStart.setText("Ulangi Tes");
            progress.setText("");
        });
    }

    private void runTest() {
        try {
            setProgress("Membaca jaringan…");
            final NetProbe.Link link = NetProbe.link(this);
            ui(() -> showLink(link));
            if (!link.online) {
                ui(() -> {
                    sumTitle.setText("Tidak ada internet");
                    sumSub.setText("Sambungkan Wi-Fi atau data seluler, lalu ulangi tes.");
                });
                return;
            }

            // Ping + jitter + paket hilang
            String host = "1.1.1.1";
            if (NetProbe.tcpOnce(host, 443, 2000) < 0 && NetProbe.tcpOnce("8.8.8.8", 443, 2000) >= 0) {
                host = "8.8.8.8";
            }
            NetProbe.Window w = new NetProbe.Window(PING_SAMPLES);
            for (int i = 0; i < PING_SAMPLES; i++) {
                if (cancel) return;
                w.add(NetProbe.tcpOnce(host, 443, 2000));
                setProgress("Ping " + (i + 1) + "/" + PING_SAMPLES);
                SystemClock.sleep(PING_GAP_MS);
            }
            final NetProbe.Stats ps = w.stats();
            final int q = NetProbe.quality(ps);
            ui(() -> {
                int c = colorOf(q);
                if (ps.ok > 0) {
                    setVal(vPing, fmt(ps.avg) + " ms", c);
                    setVal(vRange, fmt(ps.min) + " / " + fmt(ps.max) + " ms", R.color.text);
                    setVal(vJitter, fmt(ps.jitter) + " ms", ps.jitter <= 20 ? R.color.ok
                            : (ps.jitter <= 40 ? R.color.warn : R.color.danger));
                } else {
                    setVal(vPing, "Tak terjangkau", R.color.danger);
                }
                double loss = ps.lossPct();
                setVal(vLoss, String.format(Locale.US, "%.0f%%", loss), loss <= 1 ? R.color.ok
                        : (loss <= 4 ? R.color.warn : R.color.danger));
            });

            // Unduh
            if (cancel) return;
            setProgress("Mengukur kecepatan unduh…");
            final double down = measureDown();
            ui(() -> showSpeed(vDown, down));

            // Unggah
            if (cancel) return;
            setProgress("Mengukur kecepatan unggah…");
            final double up = measureUp();
            ui(() -> showSpeed(vUp, up));

            final String[] verdict = verdict(link, ps, q, down);
            ui(() -> {
                sumTitle.setText(verdict[0]);
                sumSub.setText(verdict[1]);
            });
        } catch (Throwable t) {
            android.util.Log.w("GameBoost", "tes jaringan gagal", t);
            ui(() -> {
                sumTitle.setText("Tes gagal");
                sumSub.setText("Terjadi kesalahan saat mengukur. Coba ulangi.");
            });
        } finally {
            endTest();
        }
    }

    private static String fmt(double ms) {
        return ms >= 100 ? String.format(Locale.US, "%.0f", ms) : String.format(Locale.US, "%.1f", ms);
    }

    private void showSpeed(TextView v, double mbps) {
        if (mbps < 0) setVal(v, "Tak terjangkau", R.color.muted);
        else setVal(v, String.format(Locale.US, mbps >= 100 ? "%.0f Mbps" : "%.1f Mbps", mbps), R.color.text);
    }

    private String[] verdict(NetProbe.Link l, NetProbe.Stats ps, int q, double down) {
        String title;
        switch (q) {
            case NetProbe.Q_GOOD: title = "Bagus untuk game online"; break;
            case NetProbe.Q_FAIR: title = "Cukup untuk game online"; break;
            case NetProbe.Q_BAD: title = "Kurang bagus untuk game online"; break;
            default: title = "Server uji tidak terjangkau"; break;
        }
        List<String> why = new ArrayList<>();
        if (ps.ok == 0) {
            why.add("Tidak ada balasan dari server uji. Cek koneksi atau coba lagi.");
        } else {
            if (l.wifi && NetProbe.weak(l.rssi)) why.add("Sinyal Wi-Fi lemah. Dekatkan HP ke router.");
            if (l.wifi && "2.4 GHz".equals(l.band)) {
                why.add("Pita 2.4 GHz lebih padat dan mudah terganggu. Pakai 5 GHz bila router mendukung.");
            }
            if (ps.jitter > 20) why.add("Ping naik-turun (jitter tinggi), game bisa terasa patah-patah.");
            if (ps.lossPct() > 1) why.add("Ada paket hilang, koneksi putus-putus.");
            if (ps.avg > 70) why.add("Ping ke server uji cukup tinggi.");
            if (down >= 0 && down < 5) why.add("Unduhan lambat (di bawah 5 Mbps).");
            if (why.isEmpty()) why.add("Ping rendah dan stabil saat diuji.");
        }
        StringBuilder sb = new StringBuilder();
        for (String s : why) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(s);
        }
        return new String[]{title, sb.toString()};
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
        double r = windowSpeed(bytes, start, DOWN_SKIP_MS, end, vDown);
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
        double r = windowSpeed(bytes, start, UP_SKIP_MS, end, vUp);
        joinAll(ts);
        return r;
    }

    /** Menunggu sampai akhir, mengukur byte setelah masa pemanasan, sambil menampilkan angka berjalan. */
    private double windowSpeed(AtomicLong bytes, long start, long skipMs, long end, final TextView live) {
        long t0 = -1, b0 = 0;
        double last = -1;
        while (!cancel) {
            long now = SystemClock.elapsedRealtime();
            if (now >= end) break;
            if (t0 < 0 && now >= start + skipMs) {
                t0 = now;
                b0 = bytes.get();
            }
            if (t0 >= 0 && now - t0 >= 500) {
                final double mbps = (bytes.get() - b0) * 8.0 / ((now - t0) / 1000.0) / 1e6;
                last = mbps;
                ui(() -> setVal(live, String.format(Locale.US, "%.1f Mbps", mbps), R.color.muted));
            }
            SystemClock.sleep(200);
        }
        if (cancel || t0 < 0) return -1;
        long t1 = SystemClock.elapsedRealtime();
        long db = bytes.get() - b0;
        if (db <= 0 || t1 <= t0) return -1;
        double r = db * 8.0 / ((t1 - t0) / 1000.0) / 1e6;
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
