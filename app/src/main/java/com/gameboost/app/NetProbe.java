package com.gameboost.app;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pengukur jaringan: info Wi-Fi (2.4 / 5 / 6 GHz, sinyal), ping, jitter, dan paket hilang.
 *
 * Cara ukur ping:
 *  - ke server game: program "ping" bawaan sistem (ICMP). Alamat server dicari lewat Shizuku
 *    dari daftar koneksi milik game. Bila server tidak membalas, pindah ke server publik.
 *  - ke server publik: waktu jabat tangan TCP (SYN → SYN-ACK) ke 1.1.1.1 / 8.8.8.8 port 443.
 * Semua pemanggilan memblokir: jalankan di thread latar, bukan thread utama.
 */
final class NetProbe {

    private NetProbe() {}

    static final int Q_NONE = 0;      // belum cukup data
    static final int Q_GOOD = 1;
    static final int Q_FAIR = 2;
    static final int Q_BAD = 3;
    static final int Q_OFFLINE = 4;

    static final int NO_RSSI = Integer.MIN_VALUE;

    private static final String TAG = "GameBoost";
    private static final String[] PUBLIC_HOSTS = {"1.1.1.1", "8.8.8.8"};
    private static final int PUBLIC_PORT = 443;
    private static final Pattern TIME = Pattern.compile("time[=<]\\s*([0-9]+(?:\\.[0-9]+)?)\\s*ms");

    private static volatile boolean pingUnsupported = false;

    // ---------------------------------------------------------------- info Wi-Fi

    static final class Link {
        boolean online, wifi, cellular;
        int rssi = NO_RSSI;        // dBm, NO_RSSI bila tidak terbaca
        int freqMhz;
        int linkMbps;              // kecepatan link, -1 bila tidak terbaca
        String band = "";          // "2.4 GHz", "5 GHz", "6 GHz"
    }

    @SuppressWarnings("deprecation")
    static Link link(Context c) {
        Link l = new Link();
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm != null ? cm.getActiveNetwork() : null;
            NetworkCapabilities nc = n != null ? cm.getNetworkCapabilities(n) : null;
            if (nc == null) return l;
            l.online = nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
            l.wifi = nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
            l.cellular = nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);
        } catch (Exception e) {
            return l;
        }
        // Dengan VPN aktif, jenis jaringan bisa tidak terbaca di atas: tetap coba baca info Wi-Fi.
        if (l.wifi || !l.cellular) {
            try {
                WifiManager w = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                WifiInfo i = w != null ? w.getConnectionInfo() : null;
                if (i != null) {
                    int r = i.getRssi();
                    int f = i.getFrequency();
                    boolean valid = r > -127 && r < 0 && f > 0;
                    if (valid) {
                        l.rssi = r;
                        l.freqMhz = f;
                        l.linkMbps = i.getLinkSpeed();
                        l.band = band(f);
                        l.wifi = true;
                    }
                }
            } catch (Exception ignored) {
                // tanpa izin atau tanpa Wi-Fi: biarkan kosong
            }
        }
        return l;
    }

    static String band(int mhz) {
        if (mhz >= 2400 && mhz <= 2500) return "2.4 GHz";
        if (mhz >= 4900 && mhz < 5925) return "5 GHz";
        if (mhz >= 5925 && mhz <= 7125) return "6 GHz";
        return "";
    }

    /** Sinyal Wi-Fi lemah: -75 dBm atau lebih rendah. */
    static boolean weak(int rssi) {
        return rssi != NO_RSSI && rssi <= -75;
    }

    /** Penilaian sinyal untuk ditampilkan: sangat bagus ... sangat lemah. */
    static String signalText(int rssi) {
        if (rssi == NO_RSSI) return "Tidak terbaca";
        String q;
        if (rssi >= -55) q = "Sangat bagus";
        else if (rssi >= -67) q = "Bagus";
        else if (rssi >= -75) q = "Cukup";
        else if (rssi >= -85) q = "Lemah";
        else q = "Sangat lemah";
        return q + " (" + rssi + " dBm)";
    }

    // ---------------------------------------------------------------- sampel ping

    static final class Stats {
        int sent, ok, lost;
        double avg = -1, min = -1, max = -1, jitter = 0;

        double lossPct() {
            return sent == 0 ? 0 : 100.0 * lost / sent;
        }
    }

    /** Jendela sampel terakhir. Nilai negatif = paket hilang. */
    static final class Window {
        private final int cap;
        private final ArrayList<Double> v = new ArrayList<>();

        Window(int cap) {
            this.cap = cap;
        }

        synchronized void add(double ms) {
            v.add(ms);
            while (v.size() > cap) v.remove(0);
        }

        synchronized void clear() {
            v.clear();
        }

        synchronized Stats stats() {
            Stats s = new Stats();
            s.sent = v.size();
            double sum = 0, min = Double.MAX_VALUE, max = 0, jit = 0, prev = -1;
            int jn = 0;
            for (int i = 0; i < v.size(); i++) {
                double x = v.get(i);
                if (x < 0) {
                    s.lost++;
                    continue;
                }
                s.ok++;
                sum += x;
                if (x < min) min = x;
                if (x > max) max = x;
                if (prev >= 0) {
                    jit += Math.abs(x - prev);
                    jn++;
                }
                prev = x;
            }
            if (s.ok > 0) {
                s.avg = sum / s.ok;
                s.min = min;
                s.max = max;
            }
            if (jn > 0) s.jitter = jit / jn;
            return s;
        }
    }

    /** Penilaian untuk game online dari ping rata-rata, jitter (ms), dan paket hilang (%). */
    static int quality(Stats s) {
        if (s.ok < 3) return s.lost >= 3 ? Q_BAD : Q_NONE;
        double loss = s.lossPct();
        if (s.avg <= 70 && s.jitter <= 20 && loss <= 1) return Q_GOOD;
        if (s.avg <= 130 && s.jitter <= 40 && loss <= 4) return Q_FAIR;
        return Q_BAD;
    }

    /** Satu kali ping ICMP lewat program bawaan sistem. ms, -1 = tidak ada balasan, -2 = tidak bisa dipakai. */
    static double pingOnce(String host) {
        if (pingUnsupported) return -2;
        if (!new File("/system/bin/ping").canExecute()) {
            pingUnsupported = true;
            return -2;
        }
        Process p = null;
        try {
            try {
                p = new ProcessBuilder("/system/bin/ping", "-c", "1", "-W", "2", "-w", "3", host)
                        .redirectErrorStream(true).start();
            } catch (Exception e) {
                pingUnsupported = true;
                return -2;
            }
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            double ms = -1;
            boolean usage = false;
            while ((line = r.readLine()) != null) {
                Matcher m = TIME.matcher(line);
                if (m.find()) {
                    try {
                        ms = Double.parseDouble(m.group(1));
                    } catch (NumberFormatException ignored) {
                    }
                }
                String lo = line.toLowerCase(Locale.US);
                if (lo.contains("usage") || lo.contains("invalid option") || lo.contains("unknown option")) usage = true;
            }
            if (ms < 0 && usage) {
                pingUnsupported = true;
                return -2;
            }
            return ms;
        } catch (Exception e) {
            return -1;
        } finally {
            if (p != null) p.destroy();
        }
    }

    /** Waktu jabat tangan TCP ke alamat IP (bukan nama), dalam ms. -1 bila gagal. */
    static double tcpOnce(String ip, int port, int timeoutMs) {
        Socket s = new Socket();
        try {
            InetAddress a = InetAddress.getByName(ip);   // alamat angka: tidak ada DNS
            long t0 = System.nanoTime();
            s.connect(new InetSocketAddress(a, port), timeoutMs);
            return (System.nanoTime() - t0) / 1e6;
        } catch (Exception e) {
            return -1;
        } finally {
            try {
                s.close();
            } catch (Exception ignored) {
            }
        }
    }

    // ---------------------------------------------------------------- target ukur

    static final class Target {
        final String host;
        final int port;
        final boolean game;

        Target(String host, int port, boolean game) {
            this.host = host;
            this.port = port;
            this.game = game;
        }

        String key() {
            return host + ":" + port;
        }

        /** ms, atau -1 bila tidak ada balasan. */
        double measure() {
            if (game) {
                // Ke server game hanya ICMP, supaya tidak membuka sambungan ke server game.
                double r = pingOnce(host);
                return r >= 0 ? r : -1;
            }
            double r = tcpOnce(host, port, 2000);
            if (r >= 0) return r;
            r = pingOnce(host);
            return r >= 0 ? r : -1;
        }
    }

    static Target publicTarget(int idx) {
        return new Target(PUBLIC_HOSTS[Math.abs(idx) % PUBLIC_HOSTS.length], PUBLIC_PORT, false);
    }

    /**
     * Cari server game dari daftar koneksi milik game (butuh Shizuku). Hanya IPv4 publik.
     * Mengutamakan koneksi UDP (umumnya lalu lintas pertandingan), lalu TCP. Null bila tidak ketemu.
     * Ini perkiraan: game bisa juga terhubung ke server iklan atau lobi.
     */
    static Target gameServer(Context c, String pkg, Set<String> skipHosts) {
        if (pkg == null || pkg.isEmpty() || !ShizukuHelper.ready()) return null;
        int uid;
        try {
            uid = c.getPackageManager().getApplicationInfo(pkg, 0).uid;
        } catch (Exception e) {
            return null;
        }
        String cmd = "for f in tcp tcp6 udp udp6; do echo \"#$f\"; grep \" " + uid
                + " \" /proc/net/$f; done 2>/dev/null";
        String out = ShizukuHelper.exec(cmd);
        if (out == null) return null;

        Map<String, Integer> udp = new HashMap<>();
        Map<String, Integer> tcp = new HashMap<>();
        String proto = "";
        String uidText = String.valueOf(uid);
        for (String raw : out.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.charAt(0) == '#') {
                proto = line.substring(1);
                continue;
            }
            String[] t = line.split("\\s+");
            if (t.length < 8 || !uidText.equals(t[7])) continue;
            boolean isTcp = proto.startsWith("tcp");
            if (isTcp && !"01".equals(t[3])) continue;           // TCP: hanya yang tersambung
            String rem = t[2];
            int colon = rem.indexOf(':');
            if (colon <= 0) continue;
            int port;
            try {
                port = Integer.parseInt(rem.substring(colon + 1), 16);
            } catch (NumberFormatException e) {
                continue;
            }
            if (port <= 0) continue;
            String ip = publicV4(rem.substring(0, colon));
            if (ip == null) continue;
            if (skipHosts != null && skipHosts.contains(ip)) continue;
            String key = ip + ":" + port;
            Map<String, Integer> m = isTcp ? tcp : udp;
            Integer n = m.get(key);
            m.put(key, n == null ? 1 : n + 1);
        }
        String best = mostCommon(udp);
        if (best == null) best = mostCommon(tcp);
        if (best == null) return null;
        int i = best.lastIndexOf(':');
        try {
            return new Target(best.substring(0, i), Integer.parseInt(best.substring(i + 1)), true);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String mostCommon(Map<String, Integer> m) {
        String best = null;
        int bn = 0;
        for (Map.Entry<String, Integer> e : m.entrySet()) {
            if (e.getValue() > bn) {
                bn = e.getValue();
                best = e.getKey();
            }
        }
        return best;
    }

    /** Alamat dari /proc/net (hex, urutan byte mesin) menjadi IPv4 publik, atau null bila bukan. */
    static String publicV4(String hex) {
        try {
            byte[] b;
            if (hex.length() == 8) {
                b = word(Long.parseLong(hex, 16));
            } else if (hex.length() == 32) {
                b = new byte[16];
                for (int w = 0; w < 4; w++) {
                    System.arraycopy(word(Long.parseLong(hex.substring(w * 8, w * 8 + 8), 16)), 0, b, w * 4, 4);
                }
            } else {
                return null;
            }
            InetAddress a = InetAddress.getByAddress(b);      // ::ffff:a.b.c.d menjadi IPv4
            byte[] r = a.getAddress();
            if (r.length != 4) return null;                    // IPv6 murni: tidak bisa di-ping
            if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress()
                    || a.isSiteLocalAddress() || a.isMulticastAddress()) return null;
            int b0 = r[0] & 0xFF, b1 = r[1] & 0xFF;
            if (b0 == 100 && (b1 & 0xC0) == 64) return null;   // 100.64.0.0/10 (CGNAT)
            if (b0 >= 240) return null;
            return a.getHostAddress();
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] word(long v) {
        return new byte[]{(byte) (v & 0xFF), (byte) ((v >> 8) & 0xFF), (byte) ((v >> 16) & 0xFF),
                (byte) ((v >> 24) & 0xFF)};
    }

    // ---------------------------------------------------------------- pemantau langsung

    static final class Snapshot {
        boolean online, wifi, cellular;
        String band = "";
        int rssi = NO_RSSI;
        int linkMbps = -1;
        double avg = -1, jitter = 0, loss = 0;
        int ok = 0;
        int quality = Q_NONE;
        boolean gameServer;
    }

    /** Mengukur terus-menerus di thread sendiri selama mode game. Hasil dibaca lewat snapshot(). */
    static final class Monitor {
        private static final int INTERVAL_MS = 2000;
        private static final long REDETECT_MS = 20000;
        private static final int WINDOW = 20;
        private static final int MAX_FAILS = 5;

        private final Context app;
        private final String pkg;
        private final Window win = new Window(WINDOW);
        private final Set<String> skip = new HashSet<>();
        private volatile Snapshot snap = new Snapshot();
        private volatile Handler h;
        private HandlerThread th;
        private volatile boolean on;

        private Target target;
        private long lastDetect = -REDETECT_MS;
        private int fails;
        private int pubIdx;
        private int linkKey = -1;

        Monitor(Context c, String pkg) {
            this.app = c.getApplicationContext();
            this.pkg = pkg == null ? "" : pkg;
        }

        Snapshot snapshot() {
            return snap;
        }

        synchronized void start() {
            if (on) return;
            on = true;
            th = new HandlerThread("gb-net");
            th.start();
            h = new Handler(th.getLooper());
            h.post(loop);
        }

        synchronized void stop() {
            on = false;
            Handler hh = h;
            if (hh != null) hh.removeCallbacks(loop);
            if (th != null) th.quitSafely();
            th = null;
            h = null;
        }

        private final Runnable loop = new Runnable() {
            @Override public void run() {
                if (!on) return;
                try {
                    cycle();
                } catch (Throwable t) {
                    Log.w(TAG, "ukur jaringan gagal", t);
                }
                Handler hh = h;
                if (on && hh != null) hh.postDelayed(this, INTERVAL_MS);
            }
        };

        private void cycle() {
            Link l = link(app);
            Snapshot s = new Snapshot();
            s.online = l.online;
            s.wifi = l.wifi;
            s.cellular = l.cellular;
            s.band = l.band;
            s.rssi = l.rssi;
            s.linkMbps = l.linkMbps;
            if (!l.online) {
                win.clear();
                target = null;
                fails = 0;
                s.quality = Q_OFFLINE;
                snap = s;
                return;
            }

            // Pindah Wi-Fi/seluler atau 2.4 ke 5 GHz: ukuran lama tidak berlaku lagi.
            int key = (l.wifi ? 1 : 0) + (l.cellular ? 2 : 0) + (l.band.isEmpty() ? 0 : l.band.charAt(0) * 4);
            if (key != linkKey) {
                if (linkKey != -1) win.clear();
                linkKey = key;
            }

            long now = SystemClock.elapsedRealtime();
            if (target == null || now - lastDetect >= REDETECT_MS) {
                lastDetect = now;
                Target g = gameServer(app, pkg, skip);
                if (g != null && (target == null || !target.game || !g.key().equals(target.key()))) {
                    target = g;
                    win.clear();
                    fails = 0;
                } else if (target == null) {
                    target = publicTarget(pubIdx);
                    win.clear();
                    fails = 0;
                }
            }
            if (!on) return;

            Target t = target;
            double ms = t.measure();
            win.add(ms);
            fails = ms < 0 ? fails + 1 : 0;
            if (fails >= MAX_FAILS) {
                if (t.game) {
                    skip.add(t.host);                 // server ini tidak membalas ping: jangan dipilih lagi
                    target = publicTarget(pubIdx);
                    win.clear();
                } else {
                    pubIdx++;                          // server publik tidak terjangkau: coba yang lain
                    target = publicTarget(pubIdx);
                }
                fails = 0;
            }

            Stats st = win.stats();
            s.avg = st.avg;
            s.jitter = st.jitter;
            s.loss = st.lossPct();
            s.ok = st.ok;
            s.quality = quality(st);
            s.gameServer = t.game;
            snap = s;
        }
    }
}
