package com.gameboost.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Catatan: riwayat bermain. Ringkasan lama bermain (7 atau 30 hari) dengan grafik batang, game yang
 * paling sering dimainkan, dan daftar sesi per hari. Ketuk sesi untuk membuka detailnya.
 */
public class CatatanActivity extends Activity {

    private static final int SHOW_FIRST = 8;
    private static final String[] DAY_SHORT = {"Min", "Sen", "Sel", "Rab", "Kam", "Jum", "Sab"};
    private static final int[] SHARE_COLORS = {Ui.BLUE, Ui.PURPLE, Ui.CYAN, 0x59FFFFFF};

    private LinearLayout col;
    private LinearLayout host;            // isi yang dibangun ulang
    private ImageViewHolder trash;
    private List<SessionLog.Entry> all = new ArrayList<>();
    private int days = 7;
    private boolean showAll = false;
    private boolean loaded = false;
    private boolean firstBuild = true;
    private long loadToken = 0;

    /** Pembungkus kecil agar tombol hapus bisa ditampilkan atau disembunyikan. */
    private static final class ImageViewHolder {
        FrameLayout view;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundResource(R.drawable.bg_app_aurora);
        col = Ui.vbox(this);
        root.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        Ui.applyInsets(this, root);

        trash = new ImageViewHolder();
        trash.view = Ui.circleButton(this, R.drawable.ic_trash, Ui.RED, 0);
        trash.view.setOnClickListener(v -> confirmDeleteAll());
        Motion.press(trash.view);
        trash.view.setVisibility(View.INVISIBLE);
        col.addView(Ui.header(this, "Catatan", "Riwayat setelah bermain", trash.view));

        ScrollView sv = new ScrollView(this);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalScrollBarEnabled(false);
        host = Ui.vbox(this);
        int side = Ui.dp(this, 16);
        host.setPadding(side, Ui.dp(this, 8), side, Ui.dp(this, 40));
        sv.addView(host, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(sv, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.pop_in, R.anim.pop_out);
    }

    private void reload() {
        final long token = ++loadToken;
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                final List<SessionLog.Entry> list = new ArrayList<>(SessionLog.loadAll(app));
                Collections.sort(list, new Comparator<SessionLog.Entry>() {
                    @Override public int compare(SessionLog.Entry a, SessionLog.Entry b) {
                        return Long.compare(b.id, a.id);      // terbaru di atas
                    }
                });
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (isFinishing() || isDestroyed() || token != loadToken) return;
                        all = list;
                        loaded = true;
                        build();
                    }
                });
            }
        }, "gb-load-catatan").start();
    }

    // ---------------------------------------------------------------- susunan

    private void build() {
        host.removeAllViews();
        trash.view.setVisibility(all.isEmpty() ? View.INVISIBLE : View.VISIBLE);
        if (!loaded) return;
        if (all.isEmpty()) {
            host.addView(emptyState());
            return;
        }

        host.addView(segmented());

        long today = SessionLog.dayIndex(System.currentTimeMillis());
        long from = today - days + 1;
        long prevFrom = from - days;

        float[] perDay = new float[days];
        long totalMs = 0, prevMs = 0;
        Map<String, Long> byGame = new LinkedHashMap<>();
        List<SessionLog.Entry> inRange = new ArrayList<>();
        for (SessionLog.Entry e : all) {
            long d = SessionLog.dayIndex(e.id);
            if (d >= from && d <= today) {
                perDay[(int) (d - from)] += e.durMs / 60000f;
                totalMs += e.durMs;
                inRange.add(e);
                String key = e.label.isEmpty() ? "Game" : e.label;
                Long old = byGame.get(key);
                byGame.put(key, (old == null ? 0L : old) + e.durMs);
            } else if (d >= prevFrom && d < from) {
                prevMs += e.durMs;
            }
        }

        host.addView(summaryCard(perDay, totalMs, prevMs, today), Ui.lpMargin(this,
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 12, 0));
        if (totalMs > 0) {
            host.addView(shareCard(byGame, totalMs), Ui.lpMargin(this,
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 12, 0));
        }
        host.addView(sessionsBlock(inRange), Ui.lpMargin(this,
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 16, 0));

        if (firstBuild) {
            firstBuild = false;
            Motion.stagger(host, 0);
        }
    }

    private View emptyState() {
        LinearLayout c = Ui.card(this, 22, 24);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView t = Ui.tv(this, "Belum ada catatan", 17, Ui.WHITE, true);
        t.setGravity(Gravity.CENTER);
        c.addView(t);
        TextView s = Ui.tv(this, "Mainkan game dengan Mode Game aktif. Begitu kamu keluar dari game, "
                + "catatan lama bermain, ping, suhu, dan baterai muncul di sini.", 13, Ui.MUTED, false);
        s.setGravity(Gravity.CENTER);
        s.setLineSpacing(Ui.dp(this, 3), 1f);
        c.addView(s, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8, 0));
        return c;
    }

    private View segmented() {
        LinearLayout seg = Ui.hbox(this);
        seg.setBackground(Ui.fill(this, 0x1AFFFFFF, 12));
        int p = Ui.dp(this, 3);
        seg.setPadding(p, p, p, p);
        int[] opts = {7, 30};
        for (int i = 0; i < opts.length; i++) {
            final int n = opts[i];
            TextView t = Ui.tv(this, n + " hari", 14, n == days ? Ui.WHITE : Ui.MUTED, n == days);
            t.setGravity(Gravity.CENTER);
            t.setClickable(true);
            if (n == days) t.setBackground(Ui.fill(this, 0x40FFFFFF, 10));
            t.setOnClickListener(v -> {
                if (days == n) return;
                days = n;
                showAll = false;
                build();
            });
            seg.addView(t, Ui.lp(0, Ui.dp(this, 34), 1f));
        }
        return seg;
    }

    private View summaryCard(float[] perDay, long totalMs, long prevMs, long today) {
        LinearLayout card = Ui.card(this, 16, 24);
        TextView cap = Ui.tv(this, days == 7 ? "LAMA BERMAIN MINGGU INI" : "LAMA BERMAIN 30 HARI", 11,
                Ui.MUTED, false);
        cap.setLetterSpacing(0.08f);
        card.addView(cap);

        LinearLayout row = Ui.hbox(this);
        TextView big = Ui.tv(this, "", 34, Ui.WHITE, true);
        big.setText(SessionLog.bigDuration(totalMs));
        row.addView(big);
        if (prevMs > 0) {
            int pct = Math.round((totalMs - prevMs) * 100f / prevMs);
            boolean up = pct >= 0;
            TextView chip = Ui.tv(this, (up ? "↑ " : "↓ ") + Math.abs(pct) + "%", 12, up ? Ui.GREEN : Ui.ORANGE, true);
            chip.setPadding(Ui.dp(this, 9), Ui.dp(this, 4), Ui.dp(this, 9), Ui.dp(this, 4));
            chip.setBackground(Ui.fill(this, up ? 0x2930D158 : 0x29FF9F0A, 100));
            row.addView(chip, Ui.lpMargin(this, ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10));
        }
        card.addView(row);
        TextView sub = Ui.tv(this, prevMs > 0 ? "dibanding " + days + " hari sebelumnya" : "dalam " + days + " hari terakhir",
                12, Ui.MUTED, false);
        card.addView(sub);

        String[] labels = new String[days];
        Calendar c = Calendar.getInstance();
        for (int i = 0; i < days; i++) {
            c.setTimeInMillis(System.currentTimeMillis());
            c.add(Calendar.DAY_OF_MONTH, -(days - 1 - i));
            labels[i] = days == 7 ? DAY_SHORT[c.get(Calendar.DAY_OF_WEEK) - 1]
                    : String.valueOf(c.get(Calendar.DAY_OF_MONTH));
        }
        BarChartView bars = new BarChartView(this);
        bars.setData(perDay, labels, days - 1, days == 7 ? 1 : 5);
        card.addView(bars, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 170), 12, 0));
        bars.animateIn();
        return card;
    }

    private View shareCard(Map<String, Long> byGame, long totalMs) {
        LinearLayout card = Ui.card(this, 16, 24);
        card.addView(Ui.tv(this, "Paling sering dimainkan", 15, Ui.WHITE, true));

        List<Map.Entry<String, Long>> list = new ArrayList<>(byGame.entrySet());
        Collections.sort(list, new Comparator<Map.Entry<String, Long>>() {
            @Override public int compare(Map.Entry<String, Long> a, Map.Entry<String, Long> b) {
                return Long.compare(b.getValue(), a.getValue());
            }
        });
        String[] names = new String[4];
        long[] vals = new long[4];
        int n = 0;
        for (int i = 0; i < list.size(); i++) {
            if (i < 3) {
                names[n] = list.get(i).getKey();
                vals[n] = list.get(i).getValue();
                n++;
            } else {
                if (n == 3) {
                    names[3] = "Lainnya";
                    n = 4;
                }
                vals[3] += list.get(i).getValue();
            }
        }

        LinearLayout bar = Ui.hbox(this);
        bar.setBackground(Ui.fill(this, 0x14FFFFFF, 6));
        for (int i = 0; i < n; i++) {
            View seg = new View(this);
            seg.setBackground(Ui.fill(this, SHARE_COLORS[i], 6));
            float w = Math.max(0.01f, vals[i] / (float) totalMs);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, w);
            if (i > 0) lp.setMarginStart(Ui.dp(this, 2));
            bar.addView(seg, lp);
        }
        card.addView(bar, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 12), 12, 0));

        for (int i = 0; i < n; i++) {
            LinearLayout r = Ui.hbox(this);
            View dot = new View(this);
            dot.setBackground(Ui.fill(this, SHARE_COLORS[i], 100));
            r.addView(dot, Ui.lp(Ui.dp(this, 9), Ui.dp(this, 9)));
            TextView nm = Ui.tv(this, names[i], 14, Ui.WHITE, false);
            nm.setSingleLine(true);
            nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
            nm.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 8), 0);
            r.addView(nm, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            int pct = Math.round(vals[i] * 100f / totalMs);
            r.addView(Ui.tv(this, SessionLog.dur(vals[i]) + " · " + pct + "%", 13, Ui.MUTED, false));
            card.addView(r, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 10, 0));
        }
        return card;
    }

    private View sessionsBlock(List<SessionLog.Entry> list) {
        LinearLayout block = Ui.vbox(this);
        TextView h = Ui.tv(this, "Sesi", 20, Ui.WHITE, true);
        block.addView(h);
        if (list.isEmpty()) {
            TextView t = Ui.tv(this, "Tidak ada sesi dalam " + days + " hari terakhir.", 13, Ui.MUTED, false);
            block.addView(t, Ui.lpMargin(this, ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 6, 0));
            return block;
        }
        long today = SessionLog.dayIndex(System.currentTimeMillis());
        int limit = showAll ? list.size() : Math.min(SHOW_FIRST, list.size());
        long lastDay = Long.MIN_VALUE;
        LinearLayout group = null;
        for (int i = 0; i < limit; i++) {
            SessionLog.Entry e = list.get(i);
            long d = SessionLog.dayIndex(e.id);
            if (d != lastDay) {
                lastDay = d;
                TextView dh = Ui.tv(this, dayName(d, today, e.id), 12, Ui.MUTED, false);
                dh.setLetterSpacing(0.06f);
                block.addView(dh, Ui.lpMargin(this, ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 14, 4));
                group = Ui.vbox(this);
                group.setBackground(Ui.glass(this, 20));
                block.addView(group, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 6, 0));
            } else if (group != null) {
                View line = new View(this);
                line.setBackgroundColor(0x1AFFFFFF);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        Math.max(1, Ui.dp(this, 0.5f)));
                lp.setMarginStart(Ui.dp(this, 66));
                group.addView(line, lp);
            }
            group.addView(sessionRow(e));
        }
        if (!showAll && list.size() > limit) {
            TextView more = Ui.tv(this, "Lihat semua (" + list.size() + ")", 15, Ui.BLUE, true);
            more.setGravity(Gravity.CENTER);
            more.setClickable(true);
            more.setOnClickListener(v -> {
                showAll = true;
                build();
            });
            Motion.press(more);
            block.addView(more, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 48), 8, 0));
        }
        return block;
    }

    private static String dayName(long d, long today, long ms) {
        if (d == today) return "HARI INI";
        if (d == today - 1) return "KEMARIN";
        String s = SessionLog.dateLong(ms);          // "Minggu, 29 Nov 2026"
        int comma = s.indexOf(',');
        String day = comma > 0 ? s.substring(0, comma) : s;
        if (d > today - 7) return day.toUpperCase(java.util.Locale.ROOT);
        return s.toUpperCase(java.util.Locale.ROOT);
    }

    private View sessionRow(final SessionLog.Entry e) {
        LinearLayout row = Ui.hbox(this);
        row.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        row.setClickable(true);
        row.setOnClickListener(v -> {
            Intent i = new Intent(this, SessionDetailActivity.class);
            i.putExtra(SessionDetailActivity.EXTRA_ID, e.id);
            startActivity(i);
            overridePendingTransition(R.anim.push_in, R.anim.push_back);
        });
        row.setOnLongClickListener(v -> {
            confirmDeleteOne(e);
            return true;
        });
        Motion.press(row);

        TextView icon = Ui.tv(this, SessionLog.initial(e.label), 18, Ui.WHITE, true);
        icon.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable ib = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR, SessionLog.iconColors(e.label));
        ib.setCornerRadius(Ui.dp(this, 11));
        icon.setBackground(ib);
        row.addView(icon, Ui.lp(Ui.dp(this, 40), Ui.dp(this, 40)));

        LinearLayout mid = Ui.vbox(this);
        mid.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 8), 0);
        TextView nm = Ui.tv(this, e.label.isEmpty() ? "Game" : e.label, 15, Ui.WHITE, true);
        nm.setSingleLine(true);
        nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
        mid.addView(nm);
        TextView tm = Ui.tv(this, SessionLog.clock(e.id) + " – " + SessionLog.clock(e.endMs()), 12, Ui.MUTED, false);
        tm.setSingleLine(true);
        mid.addView(tm);
        row.addView(mid, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout right = Ui.vbox(this);
        right.setGravity(Gravity.END);
        TextView du = Ui.tv(this, SessionLog.dur(e.durMs), 14, Ui.WHITE, true);
        du.setSingleLine(true);
        right.addView(du);
        int ping = SessionLog.avg(e.ping);
        if (ping >= 0) {
            int color = ping <= 70 ? Ui.GREEN : (ping <= 130 ? Ui.ORANGE : Ui.RED);
            TextView pb = Ui.tv(this, ping + " ms", 11, color, true);
            pb.setPadding(Ui.dp(this, 7), Ui.dp(this, 2), Ui.dp(this, 7), Ui.dp(this, 2));
            pb.setBackground(Ui.fill(this, (color & 0x00FFFFFF) | 0x29000000, 100));
            right.addView(pb, Ui.lpMargin(this, ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 4, 0));
        }
        row.addView(right);
        return row;
    }

    // ---------------------------------------------------------------- hapus

    private void confirmDeleteOne(final SessionLog.Entry e) {
        new AlertDialog.Builder(this)
                .setTitle("Hapus catatan ini?")
                .setMessage((e.label.isEmpty() ? "Game" : e.label) + ", " + SessionLog.dateLong(e.id)
                        + " pukul " + SessionLog.clock(e.id) + ". Tidak bisa dikembalikan.")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Hapus", (d, w) -> runDelete(e.id, false))
                .show();
    }

    private void confirmDeleteAll() {
        new AlertDialog.Builder(this)
                .setTitle("Hapus semua catatan?")
                .setMessage("Semua riwayat bermain (" + all.size() + " sesi) dihapus dari HP dan tidak bisa "
                        + "dikembalikan. Gambar yang sudah disimpan ke Galeri tidak ikut terhapus.")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Hapus semua", (d, w) -> runDelete(0L, true))
                .show();
    }

    private void runDelete(final long id, final boolean everything) {
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                if (everything) SessionLog.deleteAll(app);
                else SessionLog.delete(app, id);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (!isFinishing() && !isDestroyed()) reload();
                    }
                });
            }
        }, "gb-delete-catatan").start();
    }
}
