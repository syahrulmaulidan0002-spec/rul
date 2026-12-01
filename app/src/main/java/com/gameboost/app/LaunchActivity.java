package com.gameboost.app;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Space;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Animasi masuk game, gaya minimal iOS: ikon game di tengah, deretan aplikasi di HP yang dibekukan,
 * dan kartu langkah dengan hasil nyata. Setelah siap, ikon membesar jadi layar penuh lalu game terbuka.
 * Ketuk layar untuk mempercepat.
 */
public class LaunchActivity extends Activity {

    static final String EXTRA_PKG = "pkg";
    private static final long MIN_STEP_MS = 160;
    private static final long TIMEOUT_MS = 15000;
    private static final int GRAY = 0xFF8E8E93;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Map<String, Row> rows = new HashMap<>();
    private final List<View> tiles = new ArrayList<>();
    private volatile boolean fast = false;
    private boolean launched = false;
    private boolean freezeShown = false;
    private int planned = 0;
    private int doneCount = 0;
    private long ramBefore = 0;
    private String pkg;

    private FrameLayout root;
    private View glow;
    private View iconView;
    private TextView title, sub, caption, hint;
    private LinearLayout strip, card;
    private ValueAnimator glowAnim;

    /** Satu baris langkah di kartu. */
    private static final class Row {
        View spin, check;
        TextView label, detail;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        pkg = getIntent().getStringExtra(EXTRA_PKG);
        if (pkg == null) {
            finish();
            return;
        }
        String missing = PermHelper.missing(this);
        if (missing != null) {
            Toast.makeText(this, "Atur dulu: " + missing, Toast.LENGTH_LONG).show();
            startActivity(new Intent(this, SettingsActivity.class));
            finish();
            return;
        }
        if (GameService.running) {                       // sudah aktif: langsung buka game saja
            GameLauncher.launch(this, pkg);
            finish();
            return;
        }

        ramBefore = GameBooster.availMbNow(this);
        buildUi();
        playIntro();
        startWork();
        loadStrip();
        ui.postDelayed(new Runnable() {
            @Override public void run() { launchGame(); }
        }, TIMEOUT_MS);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        // Selama persiapan berjalan, tombol kembali diabaikan supaya proses tidak setengah jalan.
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        if (glowAnim != null) glowAnim.cancel();
        super.onDestroy();
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    private long d(long ms) {
        return Motion.enabled(this) ? ms : 0;
    }

    // ---------------------------------------------------------------- tampilan

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        root.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { fast = true; }
        });

        int tint = 0xFF2F7CF6;
        Drawable icon = Ui.gameIcon(this, pkg);
        if (icon != null) tint = dominant(icon);

        // cahaya lembut dari warna ikon game itu sendiri (satu warna)
        glow = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        g.setGradientRadius(dp(255));
        g.setGradientCenter(0.5f, 0.5f);
        g.setColors(new int[]{(tint & 0x00FFFFFF) | 0x4D000000, (tint & 0x00FFFFFF)});
        glow.setBackground(g);
        FrameLayout.LayoutParams gl = new FrameLayout.LayoutParams(dp(510), dp(510));
        gl.leftMargin = dp(-60);
        gl.topMargin = dp(-40);
        root.addView(glow, gl);

        LinearLayout content = Ui.vbox(this);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(0, dp(150), 0, 0);
        root.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // ikon game
        iconView = Ui.appIcon(this, pkg, "", 104, 24);
        content.addView(iconView);

        String name;
        try {
            name = String.valueOf(getPackageManager().getApplicationLabel(
                    getPackageManager().getApplicationInfo(pkg, 0)));
        } catch (Exception e) {
            name = pkg;
        }
        title = Ui.tv(this, name, 25, 0xFFFFFFFF, true);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setGravity(Gravity.CENTER);
        content.addView(title, Ui.lpMargin(this, ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 20, 0));
        title.setPadding(dp(32), 0, dp(32), 0);

        sub = Ui.tv(this, "Menyiapkan game", 14, GRAY, false);
        content.addView(sub, Ui.lpMargin(this, ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 6, 0));

        // deretan aplikasi di HP
        LinearLayout stripBox = Ui.vbox(this);
        stripBox.setPadding(dp(24), 0, dp(24), 0);
        caption = Ui.tv(this, "Aplikasi di HP", 12, GRAY, false);
        caption.setVisibility(View.INVISIBLE);
        stripBox.addView(caption);
        strip = Ui.hbox(this);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        stripBox.addView(strip, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 10, 0));
        content.addView(stripBox, Ui.lpMargin(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 38, 0));

        // kartu langkah
        card = Ui.vbox(this);
        card.setBackground(Ui.glass(this, 22));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.topMargin = dp(26);
        cl.leftMargin = dp(16);
        cl.rightMargin = dp(16);
        content.addView(card, cl);
        buildRows();

        hint = Ui.tv(this, "Ketuk untuk lewati", 12, 0xFF48484A, false);
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hl.bottomMargin = dp(46);
        root.addView(hint, hl);

        setContentView(root);
        Ui.applyInsets(this, root);
    }

    private void buildRows() {
        List<String> keys = new ArrayList<>();
        boolean shz = ShizukuHelper.ready();
        if (Prefs.flag(this, "kill")) keys.add("kill");
        if (Prefs.flag(this, "perf") && shz) keys.add("perf");
        if (Prefs.flag(this, "netfocus") && shz) keys.add("net");
        if (Prefs.flag(this, "dnd") || Prefs.flag(this, "notif")) keys.add("quiet");
        planned = keys.size();
        if (planned == 0) {
            card.setVisibility(View.GONE);
            return;
        }
        for (int i = 0; i < keys.size(); i++) {
            String key = keys.get(i);
            if (i > 0) {
                View line = new View(this);
                line.setBackgroundColor(0x14FFFFFF);
                card.addView(line, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.5f))));
            }
            LinearLayout r = Ui.hbox(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(dp(16), 0, dp(16), 0);

            FrameLayout slot = new FrameLayout(this);
            View ring = new View(this);
            GradientDrawable rg = new GradientDrawable();
            rg.setShape(GradientDrawable.OVAL);
            rg.setColor(0x00000000);
            rg.setStroke(Math.max(1, dp(1.5f)), 0x38FFFFFF);
            ring.setBackground(rg);
            slot.addView(ring, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
            ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
            pb.setIndeterminate(true);
            pb.setIndeterminateTintList(ColorStateList.valueOf(0xFFFFFFFF));
            pb.setVisibility(View.INVISIBLE);
            slot.addView(pb, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
            ImageView ck = new ImageView(this);
            ck.setBackground(Ui.fill(this, 0xFF30D158, 12));
            ck.setImageResource(R.drawable.ic_check);
            ck.setColorFilter(0xFF04210D);
            ck.setPadding(dp(5), dp(5), dp(5), dp(5));
            ck.setVisibility(View.INVISIBLE);
            slot.addView(ck, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
            r.addView(slot, Ui.lp(dp(24), dp(24)));

            TextView label = Ui.tv(this, labelFor(key), 15, GRAY, false);
            label.setSingleLine(true);
            r.addView(label, Ui.lpMargin(this, 0, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12));
            ((LinearLayout.LayoutParams) label.getLayoutParams()).weight = 1f;

            TextView detail = Ui.tv(this, "", 14, 0xFFFFFFFF, true);
            detail.setSingleLine(true);
            detail.setAlpha(0f);
            r.addView(detail);

            card.addView(r, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

            Row row = new Row();
            row.spin = pb;
            row.check = ck;
            row.label = label;
            row.detail = detail;
            rows.put(key, row);
        }
    }

    private String labelFor(String key) {
        switch (key) {
            case "kill":
                return freezing() ? "Membekukan aplikasi" : "Menutup aplikasi";
            case "perf": return "Mode performa";
            case "net": return "Memfokuskan jaringan";
            default: return "Membisukan notifikasi";
        }
    }

    private boolean freezing() {
        return Prefs.flag(this, "freeze") && ShizukuHelper.ready();
    }

    /** Warna dominan ikon (rata-rata piksel berwarna cerah), untuk cahaya latar. */
    private static int dominant(Drawable d) {
        try {
            Bitmap bm = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bm);
            d.setBounds(0, 0, 16, 16);
            d.draw(c);
            float r = 0, g = 0, b = 0, w = 0;
            float[] hsv = new float[3];
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    int p = bm.getPixel(x, y);
                    if (Color.alpha(p) < 200) continue;
                    Color.colorToHSV(p, hsv);
                    float wt = hsv[1] * hsv[2] + 0.02f;
                    r += Color.red(p) * wt;
                    g += Color.green(p) * wt;
                    b += Color.blue(p) * wt;
                    w += wt;
                }
            }
            bm.recycle();
            if (w <= 0f) return 0xFF2F7CF6;
            return Color.rgb(Math.round(r / w), Math.round(g / w), Math.round(b / w));
        } catch (Throwable t) {
            return 0xFF2F7CF6;
        }
    }

    // ---------------------------------------------------------------- masuk

    private void playIntro() {
        float k = getResources().getDisplayMetrics().density;
        iconView.setAlpha(0f);
        iconView.setScaleX(0.9f);
        iconView.setScaleY(0.9f);
        iconView.setTranslationY(14 * k);
        iconView.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(d(500))
                .setInterpolator(Motion.IOS).start();
        View[] later = {title, sub};
        long delay = 120;
        for (View v : later) {
            v.setAlpha(0f);
            v.animate().alpha(1f).setStartDelay(d(delay)).setDuration(d(350)).start();
            delay += 90;
        }
        View strip0 = (View) strip.getParent();
        strip0.setAlpha(0f);
        strip0.setTranslationY(10 * k);
        strip0.animate().alpha(1f).translationY(0f).setStartDelay(d(260)).setDuration(d(420))
                .setInterpolator(Motion.IOS).start();
        card.setAlpha(0f);
        card.setTranslationY(14 * k);
        card.animate().alpha(1f).translationY(0f).setStartDelay(d(330)).setDuration(d(450))
                .setInterpolator(Motion.IOS).start();
        hint.setAlpha(0f);
        hint.animate().alpha(1f).setStartDelay(d(700)).setDuration(d(400)).start();

        if (Motion.enabled(this)) {
            glowAnim = ValueAnimator.ofFloat(0.75f, 1f);
            glowAnim.setDuration(3500);
            glowAnim.setRepeatCount(ValueAnimator.INFINITE);
            glowAnim.setRepeatMode(ValueAnimator.REVERSE);
            glowAnim.setInterpolator(new AccelerateDecelerateInterpolator());
            glowAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    float f = (Float) a.getAnimatedValue();
                    glow.setAlpha(f);
                    glow.setScaleX(0.94f + 0.06f * f);
                    glow.setScaleY(0.94f + 0.06f * f);
                }
            });
            glowAnim.start();
        }
    }

    // ---------------------------------------------------------------- pekerjaan nyata

    private void startWork() {
        final android.content.Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    SessionRunner.run(app, pkg, new SessionRunner.Listener() {
                        private long beganAt = 0;

                        @Override public void begin(final String key) {
                            beganAt = SessionRunner.now();
                            ui.post(new Runnable() {
                                @Override public void run() { beginRow(key); }
                            });
                        }

                        @Override public void done(final String key, final String detail) {
                            if (!fast) {
                                SessionRunner.sleepQuiet(MIN_STEP_MS - (SessionRunner.now() - beganAt));
                            }
                            ui.post(new Runnable() {
                                @Override public void run() {
                                    finishRow(key, detail);
                                    if ("kill".equals(key)) onKillDone();
                                }
                            });
                        }
                    }, true);
                } catch (Throwable ignored) {
                    // Jika persiapan gagal, game tetap dibuka.
                }
                ui.post(new Runnable() {
                    @Override public void run() { finishUp(); }
                });
            }
        }).start();
    }

    private void beginRow(String key) {
        Row r = rows.get(key);
        if (r == null) return;
        r.spin.setVisibility(View.VISIBLE);
        r.label.setTextColor(0xFFFFFFFF);
    }

    private void finishRow(String key, String detail) {
        Row r = rows.get(key);
        if (r == null) return;
        r.spin.setVisibility(View.INVISIBLE);
        r.label.setTextColor(0xFFFFFFFF);
        r.check.setVisibility(View.VISIBLE);
        r.check.setScaleX(0.3f);
        r.check.setScaleY(0.3f);
        r.check.animate().scaleX(1f).scaleY(1f).setDuration(d(280))
                .setInterpolator(new OvershootInterpolator(2f)).start();
        r.detail.setText(detail);
        r.detail.setTranslationX(dp(8));
        r.detail.animate().alpha(1f).translationX(0f).setDuration(d(300)).setInterpolator(Motion.IOS).start();
        doneCount++;
        root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }

    /** Aplikasi latar selesai ditangani: ikonnya membeku satu per satu, RAM yang bebas ditulis di bawah nama. */
    private void onKillDone() {
        if (!freezeShown) {
            freezeShown = true;
            boolean frozen = freezing();
            for (int i = 0; i < tiles.size(); i++) {
                View t = tiles.get(i);
                long delay = d(i * 90L);
                if (frozen && t instanceof FrameLayout && ((FrameLayout) t).getChildCount() >= 3) {
                    FrameLayout f = (FrameLayout) t;
                    f.getChildAt(1).animate().alpha(1f).setStartDelay(delay).setDuration(d(260)).start();
                    f.getChildAt(2).animate().alpha(1f).setStartDelay(delay).setDuration(d(260)).start();
                    t.animate().alpha(0.45f).setStartDelay(delay).setDuration(d(300)).start();
                } else {
                    t.animate().alpha(0.3f).scaleX(0.9f).scaleY(0.9f).setStartDelay(delay)
                            .setDuration(d(300)).start();
                }
            }
        }
        long gained = GameBooster.lastAfterMb - ramBefore;
        if (gained > 0) {
            sub.setText("RAM bebas +" + (gained >= 1000
                    ? String.format(java.util.Locale.US, "%.1f GB", gained / 1024f) : gained + " MB"));
            sub.setTextColor(0xFFFFFFFF);
        }
    }

    private void finishUp() {
        if (launched) return;
        sub.setText("Siap main");
        sub.setTextColor(0xFFFFFFFF);
        sub.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        Icons.start(sub, R.drawable.ic_check, 15, 0xFF30D158);
        sub.setCompoundDrawablePadding(dp(6));
        iconView.animate().scaleX(1.05f).scaleY(1.05f).setDuration(d(160)).withEndAction(new Runnable() {
            @Override public void run() {
                if (iconView != null) iconView.animate().scaleX(1f).scaleY(1f).setDuration(d(240))
                        .setInterpolator(new OvershootInterpolator(2f)).start();
            }
        }).start();
        root.performHapticFeedback(Build.VERSION.SDK_INT >= 30
                ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.LONG_PRESS);
        ui.postDelayed(new Runnable() {
            @Override public void run() { launchGame(); }
        }, fast ? 80 : 520);
    }

    /** Ikon game melebar memenuhi layar seperti membuka aplikasi di iPhone, lalu game terbuka. */
    private void launchGame() {
        if (launched) return;
        launched = true;
        if (glowAnim != null) glowAnim.cancel();
        if (root != null) {
            float screen = Math.max(getResources().getDisplayMetrics().widthPixels,
                    getResources().getDisplayMetrics().heightPixels);
            float k = screen / dp(104) * 1.25f;
            View[] others = {title, sub, (View) strip.getParent(), card, hint, glow};
            for (View v : others) v.animate().alpha(0f).setStartDelay(0).setDuration(d(170)).start();
            iconView.animate().scaleX(k).scaleY(k).alpha(0f).setStartDelay(0).setDuration(d(430))
                    .setInterpolator(new AccelerateDecelerateInterpolator()).start();
        }
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                if (!GameLauncher.launch(LaunchActivity.this, pkg)) {
                    Toast.makeText(LaunchActivity.this, "Game tidak bisa dibuka", Toast.LENGTH_LONG).show();
                }
            }
        }, 150);
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                finish();
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
            }
        }, 450);
    }

    // ---------------------------------------------------------------- deretan aplikasi di HP

    /** Ambil ikon aplikasi yang akan dihentikan, lalu tampilkan di deretan. */
    private void loadStrip() {
        if (!Prefs.flag(this, "kill")) return;
        final android.content.Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                final List<Drawable> icons = new ArrayList<>();
                try {
                    PackageManager pm = app.getPackageManager();
                    Set<String> targets = GameBooster.targets(app, pkg);
                    for (String p : targets) {
                        if (icons.size() >= 7) break;
                        if (pm.getLaunchIntentForPackage(p) == null) continue;   // hanya yang punya ikon
                        try {
                            icons.add(pm.getApplicationIcon(p));
                        } catch (Exception ignored) {
                        }
                    }
                } catch (Throwable ignored) {
                }
                ui.post(new Runnable() {
                    @Override public void run() { showStrip(icons); }
                });
            }
        }).start();
    }

    private void showStrip(List<Drawable> icons) {
        if (launched || icons.isEmpty() || strip == null) return;
        caption.setVisibility(View.VISIBLE);
        for (int i = 0; i < icons.size(); i++) {
            if (i > 0) strip.addView(new Space(this), Ui.lp(0, 1, 1f));
            FrameLayout tile = new FrameLayout(this);
            tile.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View v, Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(12));
                }
            });
            tile.setClipToOutline(true);

            ImageView iv = new ImageView(this);
            iv.setImageDrawable(icons.get(i));
            iv.setScaleType(ImageView.ScaleType.FIT_XY);
            tile.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));

            View ice = new View(this);
            ice.setBackgroundColor(0x6196C8F0);
            ice.setAlpha(0f);
            tile.addView(ice, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));

            ImageView snow = new ImageView(this);
            snow.setImageResource(R.drawable.ic_snow);
            snow.setColorFilter(0xFFE8F4FF);
            snow.setAlpha(0f);
            tile.addView(snow, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));

            tile.setAlpha(0f);
            tile.setScaleX(0.6f);
            tile.setScaleY(0.6f);
            tile.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(d(i * 50L)).setDuration(d(320))
                    .setInterpolator(new OvershootInterpolator(1.3f)).start();
            strip.addView(tile, Ui.lp(dp(44), dp(44)));
            tiles.add(tile);
        }
        // Bila langkah "kill" sudah selesai sebelum ikon siap, langsung tampilkan hasilnya.
        Row k = rows.get("kill");
        if (k != null && k.check.getVisibility() == View.VISIBLE) {
            freezeShown = false;
            onKillDone();
        }
    }
}
