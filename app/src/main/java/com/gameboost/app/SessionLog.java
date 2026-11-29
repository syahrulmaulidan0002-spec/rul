package com.gameboost.app;

import android.content.Context;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Riwayat sesi bermain, disimpan di HP saja: satu berkas JSON per sesi di folder "sessions"
 * (jadi satu berkas rusak tidak merusak yang lain). Paling banyak {@link #MAX_SESSIONS} sesi;
 * yang paling lama dihapus otomatis. Semua fungsi membaca/menulis berkas: jangan di thread utama
 * bila datanya banyak.
 */
final class SessionLog {

    /** Selang antar titik grafik (detik). */
    static final int STEP_S = 15;
    static final int MAX_SESSIONS = 200;
    /** Titik grafik paling banyak per seri (960 x 15 dtk = 4 jam). */
    static final int MAX_POINTS = 960;

    private static final String DIR = "sessions";
    static final String[] DAY_SHORT = {"Min", "Sen", "Sel", "Rab", "Kam", "Jum", "Sab"};
    static final String[] DAY_LONG = {"Minggu", "Senin", "Selasa", "Rabu", "Kamis", "Jumat", "Sabtu"};
    static final String[] MONTH = {"Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des"};

    private SessionLog() {}

    /** Satu sesi. Seri grafik: nilai tiap STEP_S detik, -1 = tidak ada data. */
    static final class Entry {
        long id;                 // waktu mulai (ms sejak 1970), unik per sesi
        String pkg = "";
        String label = "";
        long durMs;
        int battStart, battEnd;
        float peakTemp;
        int cpuAvg = -1, gpuAvg = -1;
        long ramMb;
        int frozen, requested;
        int missed;
        String missedTop = "";
        int[] ping = new int[0];   // ms
        int[] fps = new int[0];
        int[] temp10 = new int[0]; // suhu x 10 (derajat C)
        int[] cpu = new int[0];    // persen

        long endMs() {
            return id + durMs;
        }

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("pkg", pkg);
            o.put("label", label);
            o.put("dur", durMs);
            o.put("b0", battStart);
            o.put("b1", battEnd);
            o.put("peak", (double) peakTemp);
            o.put("cpu", cpuAvg);
            o.put("gpu", gpuAvg);
            o.put("ram", ramMb);
            o.put("frz", frozen);
            o.put("req", requested);
            o.put("miss", missed);
            o.put("missTop", missedTop);
            o.put("sPing", arr(ping));
            o.put("sFps", arr(fps));
            o.put("sTemp", arr(temp10));
            o.put("sCpu", arr(cpu));
            return o;
        }

        static Entry fromJson(JSONObject o) {
            Entry e = new Entry();
            e.id = o.optLong("id", 0);
            e.pkg = o.optString("pkg", "");
            e.label = o.optString("label", "");
            e.durMs = o.optLong("dur", 0);
            e.battStart = o.optInt("b0", 0);
            e.battEnd = o.optInt("b1", 0);
            e.peakTemp = (float) o.optDouble("peak", 0);
            e.cpuAvg = o.optInt("cpu", -1);
            e.gpuAvg = o.optInt("gpu", -1);
            e.ramMb = o.optLong("ram", 0);
            e.frozen = o.optInt("frz", 0);
            e.requested = o.optInt("req", 0);
            e.missed = o.optInt("miss", 0);
            e.missedTop = o.optString("missTop", "");
            e.ping = ints(o.optJSONArray("sPing"));
            e.fps = ints(o.optJSONArray("sFps"));
            e.temp10 = ints(o.optJSONArray("sTemp"));
            e.cpu = ints(o.optJSONArray("sCpu"));
            return e;
        }
    }

    private static JSONArray arr(int[] v) {
        JSONArray a = new JSONArray();
        for (int x : v) a.put(x);
        return a;
    }

    private static int[] ints(JSONArray a) {
        if (a == null) return new int[0];
        int n = Math.min(a.length(), MAX_POINTS);
        int[] v = new int[n];
        for (int i = 0; i < n; i++) v[i] = a.optInt(i, -1);
        return v;
    }

    // ---------------------------------------------------------------- statistik seri

    /** Jumlah titik yang punya data (nilai >= 0). */
    static int count(int[] v) {
        int n = 0;
        for (int x : v) if (x >= 0) n++;
        return n;
    }

    static int avg(int[] v) {
        long s = 0;
        int n = 0;
        for (int x : v) {
            if (x >= 0) {
                s += x;
                n++;
            }
        }
        return n == 0 ? -1 : (int) Math.round((double) s / n);
    }

    static int min(int[] v) {
        int m = Integer.MAX_VALUE;
        for (int x : v) if (x >= 0 && x < m) m = x;
        return m == Integer.MAX_VALUE ? -1 : m;
    }

    static int max(int[] v) {
        int m = -1;
        for (int x : v) if (x > m) m = x;
        return m;
    }

    /** Indeks titik tertinggi (-1 bila tidak ada data). */
    static int argMax(int[] v) {
        int m = -1, at = -1;
        for (int i = 0; i < v.length; i++) {
            if (v[i] > m) {
                m = v[i];
                at = i;
            }
        }
        return at;
    }

    // ---------------------------------------------------------------- penyimpanan

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), DIR);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static File fileOf(Context c, long id) {
        return new File(dir(c), id + ".json");
    }

    static synchronized boolean save(Context c, Entry e) {
        try {
            File f = fileOf(c, e.id);
            File tmp = new File(f.getParentFile(), e.id + ".tmp");
            Writer w = new OutputStreamWriter(new FileOutputStream(tmp), "UTF-8");
            try {
                w.write(e.toJson().toString());
            } finally {
                w.close();
            }
            if (f.exists() && !f.delete()) return false;
            if (!tmp.renameTo(f)) return false;
            trim(c);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    private static void trim(Context c) {
        File[] fs = dir(c).listFiles();
        if (fs == null) return;
        List<File> list = new ArrayList<>();
        for (File f : fs) if (f.getName().endsWith(".json")) list.add(f);
        if (list.size() <= MAX_SESSIONS) return;
        Collections.sort(list, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                return idOf(a) < idOf(b) ? -1 : (idOf(a) > idOf(b) ? 1 : 0);
            }
        });
        for (int i = 0; i < list.size() - MAX_SESSIONS; i++) list.get(i).delete();
    }

    private static long idOf(File f) {
        try {
            String n = f.getName();
            return Long.parseLong(n.substring(0, n.length() - 5));
        } catch (Exception e) {
            return 0;
        }
    }

    private static Entry read(File f) {
        try {
            StringBuilder sb = new StringBuilder();
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            try {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            } finally {
                r.close();
            }
            Entry e = Entry.fromJson(new JSONObject(sb.toString()));
            return e.id > 0 ? e : null;
        } catch (Exception ex) {
            return null;
        }
    }

    /** Semua sesi, yang terbaru di depan. Berkas rusak dilewati. */
    static synchronized List<Entry> loadAll(Context c) {
        List<Entry> out = new ArrayList<>();
        File[] fs = dir(c).listFiles();
        if (fs == null) return out;
        for (File f : fs) {
            if (!f.getName().endsWith(".json")) continue;
            Entry e = read(f);
            if (e != null) out.add(e);
        }
        Collections.sort(out, new Comparator<Entry>() {
            @Override public int compare(Entry a, Entry b) {
                return a.id < b.id ? 1 : (a.id > b.id ? -1 : 0);
            }
        });
        return out;
    }

    static synchronized Entry load(Context c, long id) {
        File f = fileOf(c, id);
        return f.exists() ? read(f) : null;
    }

    static synchronized void delete(Context c, long id) {
        fileOf(c, id).delete();
    }

    static synchronized void deleteAll(Context c) {
        File[] fs = dir(c).listFiles();
        if (fs == null) return;
        for (File f : fs) f.delete();
    }

    // ---------------------------------------------------------------- format teks

    /** "51 mnt", "1 j 16 mnt". */
    static String dur(long ms) {
        long min = Math.max(0, Math.round(ms / 60000.0));
        if (min < 1) return Math.max(1, ms / 1000L) + " dtk";
        if (min < 60) return min + " mnt";
        return (min / 60) + " j " + String.format(Locale.US, "%02d", min % 60) + " mnt";
    }

    /** "9 j 13 mnt" dari menit. */
    static String durMin(long min) {
        if (min < 60) return min + " mnt";
        return (min / 60) + " j " + (min % 60) + " mnt";
    }

    /** Jam "21.40". */
    static String clock(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return String.format(Locale.US, "%02d.%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }

    /** "Minggu, 29 Nov 2026". */
    static String dateLong(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return DAY_LONG[c.get(Calendar.DAY_OF_WEEK) - 1] + ", " + c.get(Calendar.DAY_OF_MONTH) + " "
                + MONTH[c.get(Calendar.MONTH)] + " " + c.get(Calendar.YEAR);
    }

    /** Nomor hari sejak 1970 menurut zona waktu HP (untuk mengelompokkan per hari). */
    static long dayIndex(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        long local = ms + c.get(Calendar.ZONE_OFFSET) + c.get(Calendar.DST_OFFSET);
        return Math.floorDiv(local, 86400000L);
    }

    /** Huruf pertama nama game untuk ikon. */
    static String initial(String label) {
        if (label == null || label.trim().isEmpty()) return "G";
        return label.trim().substring(0, 1).toUpperCase(Locale.getDefault());
    }

    /** Warna ikon game (stabil per nama): pasangan gradasi dari palet. */
    static int[] iconColors(String label) {
        int[][] pal = {
                {0xFF0A84FF, 0xFF5E5CE6}, {0xFFFF9F0A, 0xFFFF453A}, {0xFF30D158, 0xFF0A84FF},
                {0xFFBF5AF2, 0xFF5E5CE6}, {0xFF64D2FF, 0xFF0A84FF}, {0xFFFF375F, 0xFFFF9F0A}};
        int h = label == null ? 0 : (label.hashCode() & 0x7fffffff);
        return pal[h % pal.length];
    }

    /** Dipakai oleh pengujian cepat: salinan aman dari larik. */
    static int[] copy(List<Integer> l) {
        int[] v = new int[l.size()];
        for (int i = 0; i < v.length; i++) v[i] = l.get(i);
        return v;
    }

    /** Angka desimal satu digit dengan koma: 41,2. */
    static String dec1(double v) {
        return String.format(Locale.US, "%.1f", v).replace('.', ',');
    }

    /** "51 menit" atau "1 j 16 mnt": angka besar, satuan (huruf) dikecilkan. */
    static CharSequence bigDuration(long ms) {
        long min = Math.max(0, Math.round(ms / 60000.0));
        String s = min < 1 ? Math.max(1, ms / 1000L) + " detik"
                : (min < 60 ? min + " menit" : (min / 60) + " j " + (min % 60) + " mnt");
        SpannableString sp = new SpannableString(s);
        int i = 0;
        while (i < s.length()) {
            char ch = s.charAt(i);
            if (Character.isDigit(ch) || ch == ' ') {
                i++;
                continue;
            }
            int j = i;
            while (j < s.length() && !Character.isDigit(s.charAt(j)) && s.charAt(j) != ' ') j++;
            sp.setSpan(new RelativeSizeSpan(0.42f), i, j, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            i = j;
        }
        return sp;
    }
}
