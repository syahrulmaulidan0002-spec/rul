package com.gameboost.app;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Gambar riwayat satu sesi untuk disimpan ke Galeri. Dirakit dari View biasa (tanpa jendela),
 * diukur pada lebar 1080 px lalu digambar ke Bitmap. Tidak memuat nama akun atau data pribadi.
 */
final class SessionPoster {

    static final int WIDTH = 1080;

    private SessionPoster() {}

    // ---------------------------------------------------------------- gambar

    static Bitmap render(Context ctx, SessionLog.Entry e) {
        final float k = WIDTH / 390f;          // px per satuan desain (lebar desain 390)
        FrameLayout root = new FrameLayout(ctx);
        root.setBackground(new Aurora());

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(22 * k);
        col.setPadding(pad, pad, pad, Math.round(18 * k));
        root.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // judul: ikon + nama game + tanggal
        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(iconTile(ctx, e.pkg, e.label, k, 48, 12));
        LinearLayout names = new LinearLayout(ctx);
        names.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp.setMarginStart(Math.round(12 * k));
        names.setLayoutParams(nlp);
        TextView name = text(ctx, e.label.isEmpty() ? "Game" : e.label, k, 18, 0xFFFFFFFF, true);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        names.addView(name);
        names.addView(text(ctx, SessionLog.dateLong(e.id) + "  ·  " + SessionLog.clock(e.id) + " – "
                + SessionLog.clock(e.endMs()), k, 12, 0x8CFFFFFF, false));
        head.addView(names);
        col.addView(head);

        TextView cap = text(ctx, "LAMA BERMAIN", k, 11, 0x8CFFFFFF, false);
        cap.setLetterSpacing(0.1f);
        LinearLayout.LayoutParams clp = lp(k, 18);
        col.addView(cap, clp);
        col.addView(bigDuration(ctx, e.durMs, k));

        // grafik
        Series s = pickSeries(e);
        if (s != null) {
            LinearLayout box = new LinearLayout(ctx);
            box.setOrientation(LinearLayout.VERTICAL);
            int bp = Math.round(12 * k);
            box.setPadding(bp, bp, bp, bp);
            box.setBackground(round(0x0FFFFFFF, 0x1FFFFFFF, 20 * k, k));
            LinearLayout trow = new LinearLayout(ctx);
            trow.setOrientation(LinearLayout.HORIZONTAL);
            TextView t1 = text(ctx, s.title, k, 12, 0xFFFFFFFF, true);
            t1.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            trow.addView(t1);
            trow.addView(text(ctx, "rata-rata " + s.avgText, k, 12, 0x8CFFFFFF, false));
            box.addView(trow);
            LineChartView lc = new LineChartView(ctx);
            lc.setUnit(k);
            lc.setSeries(s.data, SessionLog.STEP_S, s.unit, s.divisor, s.color);
            box.addView(lc, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(150 * k)));
            col.addView(box, lp(k, 14));
        }

        // angka ringkas
        List<String[]> tiles = new ArrayList<>();
        int drop = e.battStart - e.battEnd;
        if (e.battStart > 0 || e.battEnd > 0) tiles.add(new String[]{"BATERAI", drop > 0 ? "−" + drop + "%" : "0%", "g"});
        if (e.peakTemp > 0f) tiles.add(new String[]{"SUHU TERTINGGI", SessionLog.dec1(e.peakTemp) + "°C", "o"});
        if (e.cpuAvg >= 0 || e.gpuAvg >= 0) {
            tiles.add(new String[]{"CPU / GPU", (e.cpuAvg >= 0 ? e.cpuAvg + "%" : "—") + " / "
                    + (e.gpuAvg >= 0 ? e.gpuAvg + "%" : "—"), "w"});
        }
        if (e.ramMb > 0) tiles.add(new String[]{"RAM DIBEBASKAN", "+" + e.ramMb + " MB", "p"});
        if (e.frozen > 0) tiles.add(new String[]{"DIBEKUKAN", e.frozen + " aplikasi", "c"});
        else if (e.requested > 0) tiles.add(new String[]{"DIHENTIKAN", e.requested + " aplikasi", "c"});
        int ping = SessionLog.avg(e.ping);
        if (ping >= 0 && s != null && !"Ping".equals(s.name)) tiles.add(new String[]{"PING RATA-RATA", ping + " ms", "g"});
        for (int i = 0; i < tiles.size(); i += 3) {
            LinearLayout r = new LinearLayout(ctx);
            r.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = i; j < Math.min(tiles.size(), i + 3); j++) {
                String[] t = tiles.get(j);
                LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (j > i) tl.setMarginStart(Math.round(8 * k));
                r.addView(miniTile(ctx, t[0], t[1], tone(t[2]), k), tl);
            }
            // sel kosong agar lebar tiap kartu tetap sama pada baris yang tidak penuh
            for (int j = Math.min(tiles.size(), i + 3); j < i + 3; j++) {
                LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, 1, 1f);
                tl.setMarginStart(Math.round(8 * k));
                r.addView(new View(ctx), tl);
            }
            col.addView(r, lp(k, i == 0 ? 12 : 8));
        }

        // kaki
        LinearLayout foot = new LinearLayout(ctx);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(ctx);
        dot.setBackground(round(0xFF0A84FF, 0, 5 * k, k));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Math.round(16 * k), Math.round(16 * k));
        dlp.setMarginEnd(Math.round(7 * k));
        foot.addView(dot, dlp);
        TextView f1 = text(ctx, "GameBoost", k, 11, 0x8CFFFFFF, false);
        f1.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        foot.addView(f1);
        foot.addView(text(ctx, "Tanpa data pribadi", k, 11, 0x8CFFFFFF, false));
        col.addView(foot, lp(k, 16));

        root.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int h = root.getMeasuredHeight();
        root.layout(0, 0, WIDTH, h);
        Bitmap b = Bitmap.createBitmap(WIDTH, h, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(b));
        return b;
    }

    // ---------------------------------------------------------------- bagian gambar

    private static final class Series {
        String name, title, unit, avgText;
        int[] data;
        float divisor = 1f;
        int color;
    }

    /** Seri untuk grafik di gambar: ping, lalu FPS, suhu, CPU (yang pertama punya data cukup). */
    private static Series pickSeries(SessionLog.Entry e) {
        Series s = new Series();
        if (SessionLog.count(e.ping) >= 2) {
            s.name = "Ping";
            s.title = "Ping selama bermain";
            s.unit = "ms";
            s.data = e.ping;
            s.color = 0xFF64D2FF;
            s.avgText = SessionLog.avg(e.ping) + " ms";
        } else if (SessionLog.count(e.fps) >= 2) {
            s.name = "FPS";
            s.title = "FPS selama bermain";
            s.unit = "fps";
            s.data = e.fps;
            s.color = 0xFF30D158;
            s.avgText = SessionLog.avg(e.fps) + " fps";
        } else if (SessionLog.count(e.temp10) >= 2) {
            s.name = "Suhu";
            s.title = "Suhu selama bermain";
            s.unit = "°C";
            s.data = e.temp10;
            s.divisor = 10f;
            s.color = 0xFFFF9F0A;
            s.avgText = SessionLog.dec1(SessionLog.avg(e.temp10) / 10.0) + "°C";
        } else if (SessionLog.count(e.cpu) >= 2) {
            s.name = "CPU";
            s.title = "CPU selama bermain";
            s.unit = "%";
            s.data = e.cpu;
            s.color = 0xFF0A84FF;
            s.avgText = SessionLog.avg(e.cpu) + "%";
        } else {
            return null;
        }
        return s;
    }

    private static int tone(String t) {
        switch (t) {
            case "g": return 0xFF30D158;
            case "o": return 0xFFFF9F0A;
            case "p": return 0xFF5E5CE6;
            case "c": return 0xFF64D2FF;
            default: return 0xFFFFFFFF;
        }
    }

    private static LinearLayout.LayoutParams lp(float k, int topMargin) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = Math.round(topMargin * k);
        return l;
    }

    private static TextView text(Context c, String s, float k, float size, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * k);
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }

    private static GradientDrawable round(int fill, int stroke, float radiusPx, float k) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radiusPx);
        if (stroke != 0) g.setStroke(Math.max(1, Math.round(0.5f * k)), stroke);
        return g;
    }

    private static View iconTile(Context c, String pkg, String label, float k, int sizeDp, int radiusDp) {
        int px = Math.round(sizeDp * k);
        final float rad = radiusDp * k;
        android.graphics.drawable.Drawable d = Ui.gameIcon(c, pkg);
        View v;
        if (d != null) {
            // bulatkan sudutnya lewat bitmap: pemotongan lewat outline tidak berlaku di kanvas perangkat lunak
            android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv = new android.graphics.Canvas(bm);
            d.setBounds(0, 0, px, px);
            d.draw(cv);
            android.graphics.Paint mask = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            mask.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN));
            android.graphics.Bitmap m = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888);
            new android.graphics.Canvas(m).drawRoundRect(new android.graphics.RectF(0, 0, px, px), rad, rad,
                    new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG));
            cv.drawBitmap(m, 0, 0, mask);
            m.recycle();
            android.widget.ImageView iv = new android.widget.ImageView(c);
            iv.setImageBitmap(bm);
            iv.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
            iv.setLayoutParams(new LinearLayout.LayoutParams(px, px));
            return iv;
        } else {
            android.widget.FrameLayout t = new android.widget.FrameLayout(c);
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, SessionLog.iconColors(label));
            g.setCornerRadius(rad);
            t.setBackground(g);
            android.widget.ImageView gi = new android.widget.ImageView(c);
            gi.setImageResource(R.drawable.ic_gamepad);
            gi.setColorFilter(0xFFFFFFFF);
            int gs = Math.round(px * 0.52f);
            t.addView(gi, new android.widget.FrameLayout.LayoutParams(gs, gs, Gravity.CENTER));
            v = t;
        }
        v.setLayoutParams(new LinearLayout.LayoutParams(px, px));
        return v;
    }

    private static View miniTile(Context c, String label, String value, int color, float k) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        int px = Math.round(12 * k), py = Math.round(11 * k);
        l.setPadding(px, py, px, py);
        l.setBackground(round(0x12FFFFFF, 0x1FFFFFFF, 16 * k, k));
        TextView a = text(c, label, k, 9.5f, 0x8CFFFFFF, false);
        a.setLetterSpacing(0.06f);
        a.setSingleLine(true);
        l.addView(a);
        TextView b = text(c, value, k, 17, color, true);
        b.setSingleLine(true);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = Math.round(4 * k);
        l.addView(b, bl);
        return l;
    }

    /** "51 menit" atau "1 j 16 mnt": angka besar, satuan kecil. */
    private static TextView bigDuration(Context c, long ms, float k) {
        TextView t = text(c, "", k, 56, 0xFFFFFFFF, true);
        t.setText(SessionLog.bigDuration(ms));
        t.setLetterSpacing(-0.03f);
        return t;
    }

    /** Latar hitam dengan cahaya biru dan ungu di atas, seperti Beranda. */
    private static final class Aurora extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        @Override public void draw(Canvas c) {
            int w = getBounds().width();
            int h = getBounds().height();
            c.drawColor(0xFF000000);
            float glow = Math.min(h, w * 0.9f);
            p.setShader(new RadialGradient(w * 0.1f, 0, glow, 0x6B0A84FF, 0x000A84FF, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, glow, p);
            p.setShader(new RadialGradient(w, h * 0.02f, glow * 0.9f, 0x5C5E5CE6, 0x005E5CE6, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, glow, p);
            p.setShader(null);
        }

        @Override public void setAlpha(int a) {}

        @Override public void setColorFilter(ColorFilter cf) {}

        @Override public int getOpacity() {
            return PixelFormat.OPAQUE;
        }
    }

    // ---------------------------------------------------------------- simpan ke Galeri

    /** Nama berkas aman: GameBoost_NamaGame_20261129_2140.png */
    static String fileName(SessionLog.Entry e) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(e.id);
        String g = e.label.replaceAll("[^A-Za-z0-9]+", "");
        if (g.isEmpty()) g = "Game";
        return String.format(Locale.US, "GameBoost_%s_%04d%02d%02d_%02d%02d", g, c.get(Calendar.YEAR),
                c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.HOUR_OF_DAY),
                c.get(Calendar.MINUTE));
    }

    /**
     * Simpan Bitmap ke album "GameBoost" di Galeri. Android 10 ke atas lewat MediaStore (tanpa izin);
     * di bawahnya ke folder Pictures/GameBoost (butuh izin penyimpanan). Mengembalikan Uri
     * (null di Android 9 ke bawah, tempat Uri tidak tersedia). Melempar Exception bila gagal.
     */
    static Uri saveToGallery(Context ctx, Bitmap b, String name) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentResolver cr = ctx.getContentResolver();
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Images.Media.DISPLAY_NAME, name + ".png");
            cv.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
            cv.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/GameBoost");
            cv.put(MediaStore.Images.Media.IS_PENDING, 1);
            Uri uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) throw new Exception("Galeri tidak bisa dibuka");
            try {
                OutputStream os = cr.openOutputStream(uri);
                if (os == null) throw new Exception("Berkas tidak bisa dibuat");
                try {
                    if (!b.compress(Bitmap.CompressFormat.PNG, 100, os)) throw new Exception("Gambar gagal ditulis");
                } finally {
                    os.close();
                }
            } catch (Exception ex) {
                cr.delete(uri, null, null);
                throw ex;
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.Images.Media.IS_PENDING, 0);
            cr.update(uri, done, null, null);
            return uri;
        }
        @SuppressWarnings("deprecation")
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "GameBoost");
        if (!dir.exists() && !dir.mkdirs()) throw new Exception("Folder Galeri tidak bisa dibuat");
        File f = new File(dir, name + ".png");
        OutputStream os = new FileOutputStream(f);
        try {
            if (!b.compress(Bitmap.CompressFormat.PNG, 100, os)) throw new Exception("Gambar gagal ditulis");
        } finally {
            os.close();
        }
        MediaScannerConnection.scanFile(ctx, new String[]{f.getAbsolutePath()}, new String[]{"image/png"}, null);
        return null;
    }
}
