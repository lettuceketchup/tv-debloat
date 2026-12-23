package io.github.lettuceketchup.tvhome;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.net.ConnectivityManager;
import android.net.Network;
import android.media.tv.TvContract;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.style.RelativeSizeSpan;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Supplier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// Home screen, modelled on the user's Projectivy setup: clear wallpaper on top with a status pill,
// and in the lower part the inputs, then one row of apps where the cursor starts, with the next row peeking in
// below it. The last row is one-click settings.
// Everything the user can change is in config.json (Store.java); see README.md.
public class Home extends Activity {
    static final String HDMI = "com.hisense.tv.hitvinput/.hdmi.HdmiTvInputService/HW";
    static final String SETTINGS_PKG = "com.android.tv.settings";
    static final int MARGIN = 48, GAP = 8, ROW_W = 864 + GAP; // dp, on a 960 dp wide screen

    final ExecutorService io = Executors.newSingleThreadExecutor();
    String shown;     // what the current screen was built from
    int generation;   // drops images that finish loading after a rebuild
    View first;
    final List<View> rows = new ArrayList<>(); // the inputs and each row of apps, for fading
    static float animScale = 1;
    float faded, near; // how visible other rows are, and the rest of the row with the cursor
    View lit;                     // the row with the cursor
    static String wanted;         // the picture to show next, picked in the manager
    boolean moving;
    static final int ICON = 40, LABEL = 26, PEEK = 22; // dp: the name under the row with the cursor, and what shows of the row below
    final Handler ui = new Handler(Looper.getMainLooper());
    FrameLayout walls, filmBox;
    final List<String> pictures = new ArrayList<>();
    final Map<String, String> videos = new HashMap<>(); // picture -> the video that plays once it's in place
    Film film;
    boolean resumed;
    static String wallNow; // the picture showing
    String wallAnimation;
    boolean shuffle;
    int wallMs;
    long wallEvery, wallAt;
    int dim;
    final Runnable wallTimer = new Runnable() { public void run() { nextWallpaper(); } };
    FrameLayout stage;       // everything but the wallpaper
    View saver;              // the screensaver's background
    View saverRule;          // a thin line in some clock styles
    LinearLayout saverBlock; // its clock and date, which fly in from the status pill's
    final TextClock[] small = new TextClock[3], big = new TextClock[3], twin = new TextClock[3]; // time, weekday, date
    float flown;             // 0 = in the corner, 1 = in its screensaver place
    ValueAnimator flight;
    boolean asleep, swallow, saverBlack;
    boolean opened, pausedAsleep, homeKey; // for the Home button: we opened something, was asleep, it was pressed
    long pausedAt;
    long saverAfter; // 0 = off
    final Runnable sleepTimer = new Runnable() { public void run() { sleep(); } };
    static final Interpolator GLIDE = new PathInterpolator(.45f, 0, .15f, 1); // soft at both ends
    static final Interpolator EASE = new PathInterpolator(.2f, 0, 0, 1); // quick start, soft landing
    static final int MOVE = 150; // ms from one tile to the next
    ScrollView page;
    ObjectAnimator slide;
    int tileW, tileH, pitch; // px
    TextView caption, heading; // the name under the row with the cursor, and what the row is, above it
    ImageView wifi;
    boolean online;
    final ConnectivityManager.NetworkCallback net = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network n) { set(true); }
        @Override public void onLost(Network n) { set(false); }
        void set(final boolean on) {
            runOnUiThread(new Runnable() { public void run() { online = on; showOnline(); } });
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(net);
    }

    int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + .5f); }

    File dir() { return Store.dir(this); }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        Map<String, ResolveInfo> apps = installed();
        String now = fingerprint(apps);
        if (!now.equals(shown)) {
            shown = now;
            build(apps);
        } else if (wanted != null) nextWallpaper();
        else continueWallpaper();
        wake();
        // On this TV the Home button only flashes Google's recovery screen past, which pauses and resumes us at once
        boolean front = !opened && pausedAt > 0 && SystemClock.elapsedRealtime() - pausedAt < 1500;
        if (homeKey || front) home(front, pausedAsleep);
        opened = homeKey = false;
    }

    void continueWallpaper() {
        ui.removeCallbacks(wallTimer);
        long left = wallEvery - (SystemClock.elapsedRealtime() - wallAt);
        startFilm();
        ui.postDelayed(wallTimer, Math.max(0, left));
    }

    @Override
    protected void onPause() { // no picture changes behind an app
        super.onPause();
        resumed = false;
        pausedAsleep = asleep;
        pausedAt = SystemClock.elapsedRealtime();
        wake();
        ui.removeCallbacks(sleepTimer);
        ui.removeCallbacks(wallTimer);
        stopFilm(); // the app that opens may need the video decoder
    }

    @Override
    protected void onNewIntent(Intent i) { // Home pressed
        super.onNewIntent(i);
        if (resumed) home(true, asleep);
        else homeKey = true; // onResume follows
    }

    /** The Home button: back to the first app, or the screensaver if already there. */
    void home(boolean front, boolean slept) {
        wake();
        if (first == null || (front && slept)) return; // that press only ended the screensaver
        if (!front || !first.isFocused()) first.requestFocus();
        else sleep();
    }

    @Override public void onBackPressed() { sleep(); } // nothing is behind the home screen

    /** The press that ends the screensaver does nothing else. Volume keys leave it on. */
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_MUTE)
            return super.dispatchKeyEvent(e);
        if (asleep) swallow = true;
        wake();
        if (!swallow) return super.dispatchKeyEvent(e);
        if (e.getAction() == KeyEvent.ACTION_UP) swallow = false;
        return true;
    }

    /** Fades everything out while the status pill's clock and date fly to their screensaver place. */
    void sleep() {
        if (!resumed || asleep) return;
        asleep = true;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); // or the TV's 10-minute screen timeout ends it
        stage.animate().alpha(0).setInterpolator(EASE).setDuration(ms(900)).withLayer().start(); // drawn once, then only blended
        saver.animate().alpha(1).setInterpolator(EASE).setDuration(ms(1800)).withEndAction(new Runnable() {
            public void run() {
                if (!asleep || !saverBlack) return;
                ui.removeCallbacks(wallTimer); // nothing to see behind the black
                stopFilm();
            }
        }).start();
        fly(1, 1700, GLIDE);
    }

    /** From wherever they are now, so a press halfway simply turns them around. */
    void fly(float to, int ms, Interpolator how) {
        if (flight != null) flight.cancel();
        flight = ValueAnimator.ofFloat(flown, to);
        flight.setInterpolator(how);
        flight.setDuration(ms(ms));
        flight.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator a) { place((float) a.getAnimatedValue()); }
        });
        flight.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) { layers(View.LAYER_TYPE_NONE); }
        });
        layers(View.LAYER_TYPE_HARDWARE); // redrawing text and shadows at a new size each frame was too slow for the TV
        flight.start();
    }

    void layers(int type) {
        for (int i = 0; i < 3; i++) {
            big[i].setLayerType(type, null);
            twin[i].setLayerType(type, null);
        }
    }

    /**
     * Time, weekday and date each travel on their own. A twin of the corner's text flies along with the
     * screensaver's, which fades in over it, so a new weight, colour or font grows in instead of jumping.
     */
    void place(float p) {
        flown = p;
        float[] x0 = new float[3], y0 = new float[3], x1 = new float[3], y1 = new float[3], xs = new float[3], ys = new float[3];
        for (int i = 0; i < 3; i++) {
            x0[i] = left(small[i]);
            y0[i] = top(small[i]) + small[i].getBaseline();
            x1[i] = left(big[i]);
            y1[i] = top(big[i]) + big[i].getBaseline();
        }
        // Every text heads straight for its place, never back. The date drops below the time before their paths
        // meet, and the weekday only comes down into the date's line once the date has made room.
        xs[0] = mix(x0[0], x1[0], p);
        ys[0] = mix(y0[0], y1[0], p);
        xs[2] = mix(x0[2], x1[2], soft(p, 0, .8f));
        ys[2] = ys[0] + mix(y0[2] - y0[0], y1[2] - y1[0], soft(p, 0, .7f));
        xs[1] = mix(x0[1], x1[1], p);
        ys[1] = ys[2] + mix(y0[1] - y0[2], y1[1] - y1[2], soft(p, .35f, 1));
        for (int i = 0; i < 3; i++) {
            TextClock a = small[i], b = big[i], t = twin[i];
            float k = b.getTextSize() / a.getTextSize();
            // same words: stretch to equal width, so the letters of both weights stay on top of each other
            float kx = a.getFormat12Hour().toString().contentEquals(b.getFormat12Hour()) ? b.getWidth() / (float) a.getWidth() : k;
            float x = xs[i], base = ys[i];
            t.setScaleX(mix(1, kx, p));
            t.setScaleY(mix(1, k, p));
            t.setTranslationX(x);
            t.setTranslationY(base - a.getBaseline() * t.getScaleY());
            b.setScaleX(mix(1 / kx, 1, p));
            b.setScaleY(mix(1 / k, 1, p));
            b.setTranslationX(x - x1[i]);
            b.setTranslationY(base - b.getBaseline() * b.getScaleY() - top(b));
            a.setAlpha(p == 0 ? 1 : 0);
            t.setAlpha(p == 0 ? 0 : part(p, .95f, .55f));
            b.setAlpha(part(p, .1f, .75f));
        }
        saverRule.setAlpha(part(p, .8f, 1));
        saverRule.setTranslationX(xs[0] - x1[0]); // rides along with the time
        saverRule.setTranslationY(ys[0] - y1[0]);
    }

    static float mix(float a, float b, float p) { return a + (b - a) * p; }

    /** How far p has come from one value to another, 0 to 1. */
    static float part(float p, float from, float to) { return Math.max(0, Math.min(1, (p - from) / (to - from))); }

    static float soft(float p, float from, float to) { p = part(p, from, to); return p * p * (3 - 2 * p); }

    /** Place on screen, without the view's own animation. */
    static float left(View v) {
        float x = v.getLeft();
        while (v.getParent() instanceof View) { v = (View) v.getParent(); x += v.getLeft() + v.getTranslationX(); }
        return x;
    }

    static float top(View v) {
        float y = v.getTop();
        while (v.getParent() instanceof View) { v = (View) v.getParent(); y += v.getTop() + v.getTranslationY(); }
        return y;
    }

    /** Ends the screensaver if it's on, and starts the wait for the next one. */
    void wake() {
        ui.removeCallbacks(sleepTimer);
        if (saverAfter > 0) ui.postDelayed(sleepTimer, saverAfter);
        if (!asleep) return;
        asleep = false;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        stage.animate().alpha(1).setInterpolator(EASE).setDuration(ms(300)).withLayer().start();
        saver.animate().alpha(0).setInterpolator(EASE).setDuration(ms(300)).withEndAction(null).start();
        fly(0, 650, EASE);
        if (resumed && saverBlack) continueWallpaper();
    }

    @Override
    protected void onDestroy() {
        getSystemService(ConnectivityManager.class).unregisterNetworkCallback(net);
        io.shutdownNow();
        super.onDestroy();
    }

    /** TV apps by package, sorted by name. */
    Map<String, ResolveInfo> installed() {
        PackageManager pm = getPackageManager();
        List<ResolveInfo> l = pm.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER), 0);
        Collections.sort(l, new ResolveInfo.DisplayNameComparator(pm));
        Map<String, ResolveInfo> m = new LinkedHashMap<>();
        for (ResolveInfo r : l) {
            ResolveInfo had = m.get(r.activityInfo.packageName);
            // several entries in one app: keep the one Android ranks as the default
            if (had == null || (r.isDefault && !had.isDefault)) m.put(r.activityInfo.packageName, r);
        }
        return m;
    }

    String fingerprint(Map<String, ResolveInfo> apps) {
        StringBuilder s = new StringBuilder("v");
        for (ResolveInfo r : apps.values())
            s.append(r.activityInfo.name).append(r.activityInfo.applicationInfo.sourceDir); // path changes on update
        File dir = dir();
        File[] fs = dir == null ? null : dir.listFiles();
        if (fs != null) for (File f : fs) if (!f.getName().startsWith("sent.")) s.append(f.getName()).append(f.lastModified()).append(f.length());
        return s.toString();
    }

    void build(Map<String, ResolveInfo> apps) {
        stopFilm();
        asleep = false;
        if (flight != null) flight.cancel();
        flown = 0;
        generation++;
        animScale = Settings.Global.getFloat(getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        first = null;
        caption = heading = null; // the old screen's
        rows.clear();
        JSONObject cfg = Store.read(this);
        if (cfg == null) cfg = new JSONObject(); // a missing or broken config still gives a working home screen
        faded = percent(cfg, "otherRowsOpacity", 45) / 100f;
        near = percent(cfg, "sameRowOpacity", 80) / 100f;
        lit = null;
        int columns = Math.max(4, Math.min(9, cfg.optInt("columns", 7)));
        tileW = dp(ROW_W) / columns - 2 * dp(GAP / 2f);
        tileH = tileW * 9 / 16;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0D1424);
        root.setClipChildren(false);
        film = null;
        filmBox = new FrameLayout(this);
        root.addView(filmBox, new FrameLayout.LayoutParams(-1, -1));
        walls = new FrameLayout(this);
        root.addView(walls, new FrameLayout.LayoutParams(-1, -1));
        dim = Color.argb(percent(cfg, "dim", 0) * 255 / 100, 0, 0, 0);
        JSONObject w = cfg.optJSONObject("wallpaper");
        if (w == null) w = new JSONObject();
        pictures.clear();
        videos.clear();
        JSONArray wa = w.optJSONArray("pictures");
        for (int i = 0; wa != null && i < wa.length(); i++) {
            JSONObject o = wa.optJSONObject(i);
            if (o == null || o.optBoolean("hidden")) continue;
            pictures.add(o.optString("file"));
            if (!o.optString("video").isEmpty() && !o.optBoolean("still")) videos.put(o.optString("file"), o.optString("video"));
        }
        moving = w.optBoolean("moving", true);
        shuffle = !w.optString("order").equals("list");
        wallAnimation = w.optString("animation", "fade");
        wallMs = (int) (1000 * Math.max(.1, Math.min(5, w.optDouble("seconds", .9))));
        wallEvery = (long) (60000 * Math.max(.1, w.optDouble("minutes", 10)));
        if (wanted == null) wanted = wallNow; // a change elsewhere keeps the picture
        nextWallpaper();

        final FrameLayout screen = root;
        stage = root = new FrameLayout(this);
        stage.setClipChildren(false);
        screen.addView(stage, new FrameLayout.LayoutParams(-1, -1));
        JSONObject sv = cfg.optJSONObject("screensaver");
        if (sv == null) sv = new JSONObject();
        saverAfter = (long) (60000 * Math.max(0, sv.optDouble("minutes", 5)));
        saverBlack = !sv.optString("background").equals("wallpaper");
        saver = new View(this);
        saver.setAlpha(0);
        saver.setBackgroundColor(saverBlack ? Color.BLACK : 0x40000000);
        screen.addView(saver, new FrameLayout.LayoutParams(-1, -1));

        View shade = new View(this); // keeps text readable at the bottom; the top half stays clear
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[] {0xB3000000, 0}));
        root.addView(shade, new FrameLayout.LayoutParams(-1, dp(230), Gravity.BOTTOM));

        View gear = status(root, cfg.optString("status", "side"));
        saverBlock(screen, sv.optString("clock"), sv.optString("position"));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setClipChildren(false);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        root.addView(bottom, bl);

        // Inputs
        LinearLayout row = newRow();
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(-2, -2);
        il.setMargins(dp(MARGIN - GAP / 2f), 0, 0, dp(8));
        bottom.addView(row, il);
        JSONArray in = cfg.optJSONArray("inputs");
        if (in == null) {
            for (int n = 1; n <= 3; n++) input(row, HDMI + (n + 3), "HDMI " + n, "", "");
        } else for (int i = 0; i < in.length(); i++) {
            JSONObject o = in.optJSONObject(i);
            if (o != null) input(row, o.optString("id"), o.optString("name", "Input"), o.optString("icon"), o.optString("background"));
        }
        View input1 = row.getChildAt(0);
        for (int i = 0; i < row.getChildCount(); i++) row.getChildAt(i).setNextFocusUpId(gear.getId());

        // Apps
        Map<String, JSONObject> conf = new LinkedHashMap<>();
        JSONArray ca = cfg.optJSONArray("apps");
        for (int i = 0; ca != null && i < ca.length(); i++) {
            JSONObject o = ca.optJSONObject(i);
            if (o != null) conf.put(o.optString("id"), o);
        }
        Set<String> hide = new HashSet<>();
        hide.add(SETTINGS_PKG); // the gear opens it
        JSONArray ha = cfg.optJSONArray("hide");
        for (int i = 0; ha != null && i < ha.length(); i++) hide.add(ha.optString(i));

        final int pad = dp(GAP / 2f), one = tileH + 2 * pad;
        pitch = one + dp(LABEL);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setClipChildren(false);
        int n = 0;
        for (String pkg : Order.apply(conf.keySet(), apps.keySet(), hide)) {
            ActivityInfo a = apps.get(pkg).activityInfo;
            JSONObject o = conf.containsKey(pkg) ? conf.get(pkg) : new JSONObject();
            if (n % columns == 0) grid.addView(row = newRow(), new LinearLayout.LayoutParams(-2, pitch));
            View t = app(row, o.optString("name", a.loadLabel(getPackageManager()).toString()), o.optString("icon"), a);
            if (n++ < columns && input1 != null) t.setNextFocusUpId(input1.getId()); // inputs are one Up away
            if (first == null) first = t;
        }
        if (first == null) first = gear; // no apps to show

        grid.addView(row = newRow());
        quick(row);
        row.measure(0, 0);

        // The row with the cursor slides into place; of the next one only the top shows, so it's clear there is more.
        heading = text(13);
        heading.setText("Apps");
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-2, -2);
        hl.leftMargin = dp(MARGIN);
        bottom.addView(heading, hl);

        page = new ScrollView(this) {
            @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) { return 0; } // slideTo does it
        };
        page.setVerticalScrollBarEnabled(false);
        page.setFocusable(false);
        page.setClipToPadding(false);
        page.setClipChildren(false);
        int high = pad + pitch + dp(PEEK);
        page.setPadding(dp(MARGIN) - pad, pad, 0, high - pad - row.getMeasuredHeight()); // lets the last row slide up too
        page.addView(grid);
        FrameLayout window = new FrameLayout(this); // clips the other rows, but not the ring at the left edge
        window.addView(page);
        bottom.addView(window, new LinearLayout.LayoutParams(-1, high));

        caption = text(15);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-2, dp(LABEL), Gravity.BOTTOM);
        cl.bottomMargin = dp(PEEK);
        caption.setGravity(Gravity.CENTER_VERTICAL);
        caption.setPadding(0, dp(3), 0, 0);
        root.addView(caption, cl);

        for (View v : rows) { // the cursor stops at the ends instead of jumping to the status pill
            ViewGroup g = (ViewGroup) v;
            if (g.getChildCount() > 0) ends(g.getChildAt(0), g.getChildAt(g.getChildCount() - 1));
        }
        ends(wifi, gear);
        setContentView(screen);
        first.requestFocus();
    }

    void nextWallpaper() {
        ui.removeCallbacks(wallTimer);
        if (pictures.isEmpty()) return;
        wallAt = SystemClock.elapsedRealtime();
        if (pictures.size() > 1) ui.postDelayed(wallTimer, wallEvery);
        else if (walls.getChildCount() > 0) return; // the only one is already showing
        wallNow = pictures.contains(wanted) ? wanted : Order.next(pictures, wallNow, shuffle, new Random());
        wanted = null;
        final int gen = generation;
        final File f = new File(new File(dir(), "wallpapers"), wallNow);
        io.execute(new Runnable() {
            public void run() {
                Bitmap b = null;
                try {
                    b = decode(f.getPath(), getResources().getDisplayMetrics().widthPixels, true);
                } catch (RuntimeException | OutOfMemoryError e) {
                    Log.e("TvHome", "wallpaper " + f, e);
                }
                final Bitmap done = b;
                if (done != null) runOnUiThread(new Runnable() {
                    public void run() { if (gen == generation) showWallpaper(done); }
                });
            }
        });
    }

    /** Brings the new picture in over the old one, then drops the old one. */
    void showWallpaper(Bitmap b) {
        final ImageView v = new ImageView(this);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        v.setColorFilter(dim);
        v.setImageBitmap(b);
        final FrameLayout in = walls;
        View old = in.getChildAt(in.getChildCount() - 1);
        in.addView(v, new FrameLayout.LayoutParams(-1, -1));
        if (wallAnimation.equals("none")) {
            in.removeViews(0, in.indexOfChild(v));
            stopFilm();
            startFilm();
            return;
        }
        if (wallAnimation.equals("slide") && old != null) {
            v.setTranslationX(in.getWidth());
            old.animate().translationX(-in.getWidth() / 4f).setInterpolator(EASE).setDuration(ms(wallMs)).start();
        } else {
            v.setAlpha(0f);
            if (wallAnimation.equals("zoom")) { v.setScaleX(1.12f); v.setScaleY(1.12f); }
        }
        v.animate().alpha(1).translationX(0).scaleX(1).scaleY(1).setInterpolator(EASE).setDuration(ms(wallMs)).withEndAction(new Runnable() {
            public void run() {
                in.removeViews(0, Math.max(0, in.indexOfChild(v)));
                if (in != walls || v != in.getChildAt(in.getChildCount() - 1)) return; // already replaced
                stopFilm(); // the old picture's, now covered
                startFilm();
            }
        }).start();
    }

    /** Plays the current picture's video, if it has one, under the picture, which then fades away. */
    void startFilm() {
        String v = videos.get(wallNow);
        if (film != null || v == null || !moving || !resumed || (asleep && saverBlack)) return;
        film = new Film(new File(new File(dir(), "wallpapers"), v));
        filmBox.addView(film, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
    }

    void stopFilm() {
        if (film == null) return;
        View still = walls.getChildAt(walls.getChildCount() - 1);
        if (still != null) { still.animate().cancel(); still.setAlpha(1); }
        film.end();
        filmBox.removeView(film);
        film = null;
    }

    /**
     * A silent looping video that fills the screen. On any error the still picture just stays.
     * A TextureView, not a SurfaceView: that one uses the TV's own video path, which blanks the screen for a moment
     * and then changes the colours (picture mode, sharpness), so the video looked nothing like its still.
     */
    class Film extends TextureView implements TextureView.SurfaceTextureListener {
        final File file;
        MediaPlayer player;

        Film(File f) {
            super(Home.this);
            file = f;
            setSurfaceTextureListener(this);
        }

        public void onSurfaceTextureAvailable(SurfaceTexture t, int w, int h) {
            player = new MediaPlayer();
            try {
                player.setDataSource(file.getPath());
                Surface to = new Surface(t);
                player.setSurface(to);
                to.release(); // the player keeps its own hold on it
                player.setVolume(0, 0);
                player.setLooping(true);
                player.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                    public void onPrepared(MediaPlayer p) {
                        float k = Math.max(filmBox.getWidth() / (float) p.getVideoWidth(), filmBox.getHeight() / (float) p.getVideoHeight());
                        setLayoutParams(new FrameLayout.LayoutParams(Math.round(p.getVideoWidth() * k), Math.round(p.getVideoHeight() * k), Gravity.CENTER));
                        p.start();
                    }
                });
                player.setOnInfoListener(new MediaPlayer.OnInfoListener() {
                    public boolean onInfo(MediaPlayer p, int what, int extra) {
                        View still = walls.getChildAt(walls.getChildCount() - 1);
                        if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START && film == Film.this && still != null)
                            still.animate().alpha(0).setInterpolator(EASE).setDuration(ms(900)).start();
                        return false;
                    }
                });
                player.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                    public boolean onError(MediaPlayer p, int what, int extra) {
                        Log.e("TvHome", "video " + file + " " + what + " " + extra);
                        if (film == Film.this) ui.post(new Runnable() { public void run() { if (film == Film.this) stopFilm(); } });
                        return true;
                    }
                });
                player.prepareAsync();
            } catch (IOException | RuntimeException e) {
                Log.e("TvHome", "video " + file, e);
                end();
            }
        }

        public void onSurfaceTextureSizeChanged(SurfaceTexture t, int w, int h) { }
        public void onSurfaceTextureUpdated(SurfaceTexture t) { }
        public boolean onSurfaceTextureDestroyed(SurfaceTexture t) { end(); return true; }

        void end() {
            if (player != null) player.release();
            player = null;
        }
    }

    /** Real milliseconds: undoes the system animation scale (0.5 on the TV), unless animations are off. */
    static long ms(int t) { return animScale > 0 ? (long) (t / animScale) : t; }

    static int percent(JSONObject c, String key, int def) { return Math.max(0, Math.min(100, c.optInt(key, def))); }

    TextView text(float sp) {
        TextView t = new TextView(this);
        style(t, sp);
        return t;
    }

    void style(TextView t, float sp) {
        t.setTextSize(sp);
        t.setTextColor(Color.WHITE);
        t.setSingleLine();
        t.setShadowLayer(dp(3), 0, dp(1), 0xCC000000);
    }

    /** A row whose fading needs no off-screen layer (those held the Haier to 30 fps). */
    LinearLayout newRow() {
        LinearLayout r = new LinearLayout(this) {
            @Override public boolean hasOverlappingRendering() { return false; }
        };
        r.setClipChildren(false);
        rows.add(r);
        r.setAlpha(faded);
        return r;
    }

    /** Top right: Wi-Fi, Settings, clock and date on a dark pill, so they stay readable on any wallpaper. */
    void saverBlock(FrameLayout screen, String look, String position) {
        boolean stacked = look.equals("stacked"), bold = look.equals("bold"), serif = look.equals("serif");
        boolean side = look.equals("side"), split = look.equals("split"), under = look.equals("under");
        boolean across = side || split; // the date to the left of the time, like the top-right corner
        int color = saverBlack ? 0xFFD3D9E2 : Color.WHITE;
        big[0] = clock(stacked ? 60 : 52, stacked ? "hh\nmm" : "h:mm", stacked ? .3f : .45f);
        if (stacked) big[0].setSingleLine(false);
        big[0].setTypeface(Typeface.create(serif ? "serif" : bold ? "sans-serif-black" : stacked || split ? "sans-serif-medium" : "sans-serif-light", Typeface.NORMAL));
        big[0].setTextColor(color);
        big[0].setIncludeFontPadding(false);
        big[0].setLineSpacing(0, .88f);
        Typeface face = Typeface.create(serif ? "serif" : bold ? "sans-serif-medium" : split ? "sans-serif-light" : "sans-serif", serif ? Typeface.ITALIC : Typeface.NORMAL);
        LinearLayout date = date(big, 17, across ? "EEEE" : under ? "EEEE," : "EEE,", across || under ? "d MMMM" : "d MMM", across, face, color);
        if (side) big[1].setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); // the weekday stands out a little
        if (across) big[2].setTextColor(color & 0xFFFFFF | 0xB3000000);
        saverBlock = new LinearLayout(this);
        saverBlock.setOrientation(across ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        saverBlock.setClipChildren(false);
        boolean center = position.equals("center"), right = position.equals("right");
        saverBlock.setGravity(center ? Gravity.CENTER_HORIZONTAL : right ? Gravity.END : Gravity.START);
        if (across) saverBlock.setGravity(Gravity.CENTER_VERTICAL);
        saverRule = new View(this);
        saverRule.setAlpha(0);
        saverRule.setBackgroundColor(0x80FFFFFF);
        saverBlock.addView(across ? date : big[0], new LinearLayout.LayoutParams(-2, -2));
        saverBlock.addView(across ? big[0] : date, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams dl = (LinearLayout.LayoutParams) date.getLayoutParams();
        if (split) dl.rightMargin = dp(18);
        else if (!side) dl.topMargin = dp(under ? 0 : 6);
        if (side || under) {
            LinearLayout.LayoutParams rl = side ? new LinearLayout.LayoutParams(dp(1), dp(46)) : new LinearLayout.LayoutParams(dp(150), dp(1));
            rl.setMargins(side ? dp(20) : 0, side ? 0 : dp(9), side ? dp(20) : 0, side ? 0 : dp(9));
            saverBlock.addView(saverRule, 1, rl);
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2,
                center ? Gravity.CENTER : Gravity.BOTTOM | (right ? Gravity.END : Gravity.START));
        if (!center) lp.setMargins(dp(MARGIN + 16), 0, dp(MARGIN + 16), dp(48));
        screen.setClipChildren(false);
        screen.addView(saverBlock, lp);
        for (int i = 0; i < 3; i++) {
            TextClock t = twin[i] = new Ticker(this), of = small[i];
            style(t, 1);
            t.setTextSize(TypedValue.COMPLEX_UNIT_PX, of.getTextSize());
            t.setTypeface(of.getTypeface());
            t.setTextColor(of.getTextColors());
            t.setIncludeFontPadding(of.getIncludeFontPadding());
            t.setFormat12Hour(of.getFormat12Hour());
            t.setFormat24Hour(of.getFormat24Hour());
            screen.addView(t, new FrameLayout.LayoutParams(-2, -2));
            for (View v : new View[] {t, big[i]}) {
                v.setAlpha(0);
                v.setPivotX(0);
                v.setPivotY(0);
            }
        }
    }

    /** Weekday and date as two texts, in one line or two, so they can move apart. Fills [1] and [2]. */
    LinearLayout date(TextClock[] into, float sp, String weekday, String day, boolean twoLines, Typeface face, int color) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(twoLines ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.END);
        l.setClipChildren(false);
        for (int i = 1; i < 3; i++) {
            TextClock t = into[i] = new Ticker(this);
            style(t, sp);
            t.setTypeface(face);
            t.setTextColor(color);
            t.setIncludeFontPadding(false);
            t.setFormat12Hour(i == 1 ? weekday : day);
            t.setFormat24Hour(i == 1 ? weekday : day);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            if (i == 2) lp.setMargins(twoLines ? 0 : dp(sp * .26f), twoLines ? dp(sp * .18f) : 0, 0, 0);
            l.addView(t, lp);
        }
        return l;
    }

    /** A clock with a small am/pm after it. */
    TextClock clock(float sp, String format, float ampm) {
        TextClock t = new Ticker(this);
        style(t, sp);
        SpannableString f = new SpannableString(format + " a");
        f.setSpan(new RelativeSizeSpan(ampm), format.length(), f.length(), 0);
        t.setFormat12Hour(f);
        t.setFormat24Hour(f);
        return t;
    }

    /** The top-right corner. look: side, below, line, bare (no box) or inline. */
    View status(FrameLayout root, String look) {
        boolean below = look.equals("below"), line = look.equals("line"), side = look.equals("side"), bare = look.equals("bare");
        LinearLayout bar = new LinearLayout(this), icons = bar;
        bar.setGravity(Gravity.CENTER_VERTICAL);
        if (bare) bar.addView(icons = new LinearLayout(this));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(40));
        bg.setColor(0x73000000);
        icons.setBackground(bg);
        icons.setPadding(dp(bare ? 4 : 10), dp(4), dp(bare ? 4 : below ? 24 : 20), dp(4));
        wifi = statusIcon(icons, R.drawable.ic_wifi, "Wi-Fi", new Intent(Settings.ACTION_WIFI_SETTINGS));
        View gear = statusIcon(icons, R.drawable.ic_gear, "Settings", new Intent(Settings.ACTION_SETTINGS));
        showOnline();

        TextClock clock = small[0] = clock(below ? 27 : line ? 19 : side ? 32 : bare ? 38 : 30, "h:mm", line ? 1 : below ? .55f : .45f);
        LinearLayout date = date(small, below ? 13 : line ? 19 : side ? 13 : bare ? 15 : 14, side ? "EEEE" : "EEE,", side ? "d MMMM" : "d MMM", side,
                Typeface.create("sans-serif", Typeface.NORMAL), below || line || side ? 0xCCFFFFFF : Color.WHITE);
        if (side || bare) clock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        if (line) clock.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));

        LinearLayout text = new LinearLayout(this);
        boolean two = below || bare;
        text.setOrientation(two ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        if (!two) text.setGravity(Gravity.CENTER_VERTICAL);
        text.setPadding(dp(bare ? 16 : 10), 0, 0, 0);
        clock.setIncludeFontPadding(!two);
        boolean dateFirst = line || side;
        text.addView(dateFirst ? date : clock);
        if (side) {
            View rule = new View(this);
            rule.setBackgroundColor(0x66FFFFFF);
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(dp(1), dp(28));
            rl.setMargins(dp(14), 0, dp(14), 0);
            text.addView(rule, rl);
        }
        text.addView(dateFirst ? clock : date);
        LinearLayout.LayoutParams second = (LinearLayout.LayoutParams) (line ? clock : date).getLayoutParams();
        if (two) second.topMargin = dp(bare ? 4 : 2);
        else if (!side) second.leftMargin = dp(line ? 14 : 12);
        bar.addView(text);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        lp.setMargins(0, dp(24), dp(MARGIN), 0);
        root.addView(bar, lp);
        return gear;
    }

    ImageView statusIcon(LinearLayout pill, int icon, String name, Intent go) {
        final ImageView v = new ImageView(this);
        v.setImageResource(icon);
        v.setPadding(dp(8), dp(8), dp(8), dp(8));
        v.setId(View.generateViewId());
        final GradientDrawable on = new GradientDrawable();
        on.setShape(GradientDrawable.OVAL);
        clickable(v, name, opens(v, name, go));
        v.setNextFocusDownId(R.id.input1);
        v.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View x, boolean f) {
                on.setColor(f ? Color.WHITE : 0);
                v.setBackground(on);
                v.setColorFilter(f ? 0xFF111827 : Color.WHITE);
                if (f) focusRow(null, null, "", 0);
            }
        });
        pill.addView(v, new LinearLayout.LayoutParams(dp(40), dp(40)));
        return v;
    }

    void showOnline() { if (wifi != null) fade(wifi, () -> wifi.setImageResource(online ? R.drawable.ic_wifi : R.drawable.ic_wifi_off)); }

    /** Changes what v shows while it's faded out. */
    void fade(View v, Runnable change) {
        v.animate().alpha(0).setDuration(ms(90)).withEndAction(() -> {
            change.run();
            v.animate().alpha(1).setDuration(ms(160)).start();
        }).start();
    }

    /** How visible row i is with the cursor in row at (-1: the status pill). Rows that slid away above, and the inputs, are gone. */
    float level(int i, int at) {
        if (i == at) return 1;
        if (at > 1 && i < at) return 0;
        return i == 0 ? (near + faded) / 2 : faded; // the inputs' small text has to stay readable
    }

    /** Lights up the row with the cursor, and v most of all; shows its name under it. */
    void focusRow(ViewGroup row, View v, final String name, final int x) {
        final int at = rows.indexOf(row);
        for (int i = 0; i < rows.size(); i++) rows.get(i).animate().alpha(level(i, at)).setInterpolator(EASE).setDuration(ms(MOVE)).start();
        if (lit != row) tiles((ViewGroup) lit, null, 1);
        tiles(row, v, near);
        lit = row;
        final String what = at == rows.size() - 1 ? "Wallpaper settings" : "Apps";
        if (heading != null && at > 0 && !what.contentEquals(heading.getText())) fade(heading, () -> heading.setText(what));
        if (at > 0) slideTo((at - 1) * pitch); // row 0 is the inputs
        if (caption == null) return;
        caption.animate().alpha(0).setDuration(ms(40)).withEndAction(new Runnable() {
            public void run() {
                caption.setText(name);
                caption.setTranslationY(at == rows.size() - 1 ? dp(ICON) - tileH : 0); // the icons are lower than the apps
                caption.setTranslationX(x - dp(6));
                caption.animate().alpha(1).translationX(x).setInterpolator(EASE).setDuration(ms(110)).start();
            }
        }).start();
    }

    void tiles(ViewGroup row, View but, float alpha) {
        for (int i = 0; row != null && i < row.getChildCount(); i++) {
            View t = row.getChildAt(i);
            t.animate().alpha(t == but ? 1 : alpha).setInterpolator(EASE).setDuration(ms(MOVE)).start();
        }
    }

    void slideTo(int y) {
        if (slide != null) slide.cancel();
        slide = ObjectAnimator.ofInt(page, "scrollY", y);
        slide.setInterpolator(EASE);
        slide.setDuration(ms(MOVE)).start();
    }

    /** Fills its parent without ever making it bigger. */
    static class Fill extends ImageView {
        Fill(Context c) { super(c); }
        @Override protected void onMeasure(int w, int h) {
            if (MeasureSpec.getMode(w) == MeasureSpec.EXACTLY) super.onMeasure(w, h); else setMeasuredDimension(0, 0);
        }
    }

    void input(LinearLayout row, String id, String name, String icon, String background) {
        FrameLayout box = new FrameLayout(this);
        box.setMinimumWidth(dp(96));
        if (!background.isEmpty()) {
            ImageView bg = new Fill(this); // whatever width the name needs, cropped from the centre
            bg.setScaleType(ImageView.ScaleType.CENTER_CROP);
            box.addView(bg, new FrameLayout.LayoutParams(-1, -1));
            load(bg, background, null, dp(200));
            View shade = new Fill(this); // keeps the name readable on any picture
            shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[] {0x99000000, 0x4D000000}));
            box.addView(shade, new FrameLayout.LayoutParams(-1, -1));
        }
        LinearLayout p = new LinearLayout(this);
        p.setGravity(Gravity.CENTER_VERTICAL);
        p.setPadding(dp(12), 0, dp(14), 0);
        ImageView i = new ImageView(this);
        i.setImageResource(R.drawable.ic_hdmi);
        if (!icon.isEmpty()) load(i, icon, null, dp(40));
        p.addView(i, new LinearLayout.LayoutParams(dp(20), dp(20)));
        TextView t = text(14);
        t.setText(name);
        t.setPadding(dp(8), 0, 0, 0);
        p.addView(t);
        box.addView(p, new FrameLayout.LayoutParams(-2, -1));
        View v = tile(row, box, -2, dp(34), name, false,
                opens(box, name, new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(id))));
        v.setId(row.getChildCount() == 1 ? R.id.input1 : View.generateViewId());
    }

    View app(LinearLayout row, String name, String icon, ActivityInfo a) {
        FrameLayout box = new FrameLayout(this);
        TextView big = text(15); // shows until there's an image, or when there is none
        big.setText(name);
        big.setGravity(Gravity.CENTER);
        box.addView(big, new FrameLayout.LayoutParams(-1, -1));
        ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        img.setTag(big);
        box.addView(img, new FrameLayout.LayoutParams(-1, -1));
        load(img, icon, a, tileW);
        return tile(row, box, tileW, tileH, name, true, opens(box, name, new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER).setClassName(a.packageName, a.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)));
    }

    /** Wraps content in a rounded card inside a slightly larger frame; the frame draws the ring when focused. */
    View tile(final LinearLayout row, View content, int w, int h, final String name, final boolean showName, Runnable go) {
        GradientDrawable card = new GradientDrawable();
        card.setCornerRadius(dp(8));
        card.setColor(0xD91B2640);
        content.setBackground(card);
        content.setClipToOutline(true);
        FrameLayout frame = new FrameLayout(this) {
            @Override public boolean hasOverlappingRendering() { return false; } // as in newRow()
        };
        int pad = dp(GAP / 2f);
        frame.setPadding(pad, pad, pad, pad);
        final GradientDrawable ring = new GradientDrawable();
        ring.setCornerRadius(dp(8) + pad);
        ring.setStroke(dp(2), Color.WHITE);
        ring.setAlpha(0);
        frame.setBackground(ring);
        frame.addView(content, new FrameLayout.LayoutParams(w, h));
        clickable(frame, name, go);
        frame.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean f) {
                ObjectAnimator a = ObjectAnimator.ofInt(ring, "alpha", f ? 255 : 0);
                a.setAutoCancel(true);
                a.setDuration(ms(f ? 110 : 90)).start();
                v.setTranslationZ(f ? 2 : 0); // drawn over its neighbours
                float z = f ? 1.1f : 1f;
                v.animate().scaleX(z).scaleY(z).setInterpolator(EASE).setDuration(ms(MOVE)).start();
                if (f) focusRow(row, v, showName ? v.getContentDescription().toString() : "", dp(MARGIN) + v.getLeft());
            }
        });
        row.addView(frame);
        return frame;
    }

    void clickable(View v, String name, final Runnable go) {
        v.setFocusable(true);
        v.setContentDescription(name);
        v.setOnClickListener(x -> go.run());
    }

    Runnable opens(final View from, final String name, final Intent go) {
        return () -> {
            opened = true;
            try {
                startActivity(go, ActivityOptions.makeScaleUpAnimation(from, 0, 0, from.getWidth(), from.getHeight()).toBundle());
            } catch (RuntimeException e) { // removed app, or an input id that doesn't exist
                Log.e("TvHome", "open " + name, e);
                opened = false;
                toast("Can't open " + name);
            }
        };
    }

    static void ends(View first, View last) {
        for (View v : new View[] {first, last}) if (v.getId() == View.NO_ID) v.setId(View.generateViewId());
        first.setNextFocusLeftId(first.getId());
        last.setNextFocusRightId(last.getId());
    }

    /** The row below the apps: things that take one press. */
    void quick(LinearLayout row) {
        quick(row, () -> "Next wallpaper", () -> R.drawable.ic_next, this::nextWallpaper);
        quick(row, () -> "Moving wallpapers: " + (moving ? "on" : "off"), () -> moving ? R.drawable.ic_moving : R.drawable.ic_still, () -> {
            if (!save("moving", !moving)) return;
            moving = !moving;
            if (moving) { startFilm(); return; }
            View still = walls.getChildAt(walls.getChildCount() - 1);
            if (film != null && still != null) still.animate().alpha(1).setDuration(ms(400)).withEndAction(() -> { if (!moving) stopFilm(); }).start();
        });
        quick(row, () -> "Shuffle: " + (shuffle ? "on" : "off"), () -> shuffle ? R.drawable.ic_shuffle : R.drawable.ic_inorder,
                () -> { if (save("order", shuffle ? "list" : "shuffle")) shuffle = !shuffle; });
        quick(row, () -> "Start the screensaver", () -> R.drawable.ic_moon, this::sleep);
        quick(row, () -> "Manage wallpapers", () -> R.drawable.ic_manage, () -> { opened = true; startActivity(new Intent(this, Manager.class)); });
    }

    /** An icon that shows its state; the name under the row spells it out. */
    void quick(LinearLayout row, final Supplier<String> name, final Supplier<Integer> icon, final Runnable go) {
        final FrameLayout box = new FrameLayout(this);
        final ImageView i = new ImageView(this);
        i.setImageResource(icon.get());
        box.addView(i, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        tile(row, box, dp(56), dp(ICON), name.get(), true, () -> {
            String was = name.get();
            go.run();
            if (name.get().equals(was)) return;
            fade(i, () -> i.setImageResource(icon.get()));
            fade(caption, () -> caption.setText(name.get()));
            ((View) box.getParent()).setContentDescription(name.get());
        });
    }

    /** One wallpaper setting, without rebuilding the screen for it. */
    boolean save(String key, Object value) {
        JSONObject c = Store.read(this);
        if (c == null) return false;
        Store.put(Store.part(c, "wallpaper"), key, value);
        Store.write(this, c);
        shown = fingerprint(installed());
        return true;
    }

    /** Puts a file from our folder, or else the app's banner or icon, into v. Decodes off the UI thread. */
    void load(final ImageView v, final String file, final ActivityInfo app, final int width) {
        final int gen = generation;
        final File dir = dir();
        io.execute(new Runnable() {
            public void run() {
                Bitmap b = null;
                try {
                    if (!file.isEmpty()) b = decode(new File(dir, file).getPath(), width, false);
                    if (b == null && app != null) b = banner(app);
                } catch (RuntimeException | OutOfMemoryError e) {
                    Log.e("TvHome", "image " + file, e);
                }
                final Bitmap done = b;
                if (done != null) runOnUiThread(new Runnable() {
                    public void run() {
                        if (gen != generation) return;
                        v.setImageDrawable(new BitmapDrawable(getResources(), done));
                        v.setAlpha(0f);
                        v.animate().alpha(1).setDuration(ms(200)).start();
                        if (v.getTag() != null) ((View) v.getTag()).setVisibility(View.GONE);
                    }
                });
            }
        });
    }

    static Bitmap decode(String path, int width, boolean gpuOnly) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, o);
        if (o.outWidth <= 0) return null;
        o.inSampleSize = 1;
        while (o.outWidth / (o.inSampleSize * 2) >= width) o.inSampleSize *= 2;
        o.inJustDecodeBounds = false;
        if (gpuOnly) o.inPreferredConfig = Bitmap.Config.HARDWARE; // one copy of a big picture instead of two
        return BitmapFactory.decodeFile(path, o);
    }

    Bitmap banner(ActivityInfo a) {
        PackageManager pm = getPackageManager();
        Drawable d = a.loadBanner(pm);
        int w = tileW, h = tileH;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Rect r = new Rect(0, 0, w, h);
        if (d == null) { // no TV banner: centre the square icon
            d = a.loadIcon(pm);
            int s = h * 2 / 3;
            r.set((w - s) / 2, (h - s) / 2, (w + s) / 2, (h + s) / 2);
        }
        d.setBounds(r);
        d.draw(new Canvas(b));
        return b;
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
