package io.github.lettuceketchup.tvhome;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.TransitionDrawable;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

// Wallpapers on the TV: settings on the left, pictures on the right. OK shows or hides a picture and holding OK
// puts it on screen. Reorder turns the pictures into things to pick up, move with the arrows and drop.
// Every change is saved at once. Adding and removing files is done on the PC page (manage.py).
public class Manager extends Activity {
    static final int COLUMNS = 3, CELL = 204; // dp
    static final int INK = 0xFF111827, PANEL = 0xFF1B2640, BLUE = 0xFF4C9BFF, AMBER = 0xFFFFC247;
    final ExecutorService io = Executors.newSingleThreadExecutor();
    final List<JSONObject> pics = new ArrayList<>();
    final List<Cell> cells = new ArrayList<>();
    final Map<String, Bitmap> thumbs = new HashMap<>(); // ponytail: keeps every thumbnail (0.25 MB each), recycle cells if someone has hundreds
    final List<Runnable> refresh = new ArrayList<>(); // brings each settings line up to date
    JSONObject config, wall, saver;
    long read;         // the file's time when we last read or wrote it
    String current;    // the picture on the home screen
    boolean reorder, choose;
    int carry = -1, carriedFrom, last; // the picture being moved and its old place; the cell that last had the cursor
    LinearLayout settings, grid, hints;
    ImageView backdrop;
    View scrim;
    TextView title, count;

    static class Cell {
        FrameLayout box, card;
        ImageView img, mark, now, film;
        TextView name, number;
    }

    int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + .5f); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout screen = new FrameLayout(this);
        screen.setBackgroundColor(0xFF0D1424);
        backdrop = new ImageView(this); // the current picture, tiny and stretched, so it looks blurred for free
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        backdrop.setColorFilter(0xD90D1424);
        screen.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        title = text(26, Color.WHITE);
        title.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        title.setPadding(dp(12), 0, 0, 0);
        left.addView(title);
        count = text(13, 0xB3FFFFFF);
        count.setPadding(dp(12), dp(2), 0, dp(14));
        left.addView(count);
        settings = new LinearLayout(this);
        settings.setOrientation(LinearLayout.VERTICAL);
        left.addView(settings);
        left.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        hints = new LinearLayout(this);
        hints.setOrientation(LinearLayout.VERTICAL);
        hints.setPadding(dp(12), 0, 0, dp(24));
        left.addView(hints);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFocusable(false);
        scroll.setClipToPadding(false);
        scroll.setPadding(dp(20), dp(24), dp(32), dp(24));
        grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setClipChildren(false);
        scroll.addView(grid);
        scroll.setClipChildren(false); // room for the frame of the outer pictures
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(-1, -1);
        sl.leftMargin = dp(284);
        screen.addView(scroll, sl);
        scrim = new View(this); // dims the pictures; fading the whole grid itself would be slow on the TV
        scrim.setBackgroundColor(0xFF0D1424);
        scrim.setAlpha(0);
        screen.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(dp(248), -1);
        ll.setMargins(dp(36), dp(24), 0, 0);
        screen.addView(left, ll);
        setContentView(screen);
        fillSettings();
    }

    @Override protected void onResume() {
        super.onResume();
        if (config == null || Store.file(this).lastModified() != read) load();
    }

    @Override protected void onPause() {
        super.onPause();
        if (carry >= 0) drop(); // Home was pressed with a picture in hand
        if (choose) chosen();
    }

    @Override protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    void load() {
        config = Store.read(this);
        if (config == null) { finish(); return; }
        read = Store.file(this).lastModified();
        wall = Store.part(config, "wallpaper");
        saver = Store.part(config, "screensaver");
        carry = -1;
        choose = false;
        mode(false);
        pics.clear();
        JSONArray a = wall.optJSONArray("pictures");
        for (int i = 0; a != null && i < a.length(); i++) if (a.optJSONObject(i) != null) pics.add(a.optJSONObject(i));
        grid.removeAllViews();
        cells.clear();
        LinearLayout row = null;
        for (int i = 0; i < pics.size(); i++) {
            if (i % COLUMNS == 0) {
                grid.addView(row = new LinearLayout(this), new LinearLayout.LayoutParams(-1, -2));
                row.setClipChildren(false);
            }
            Cell c = cell(i);
            cells.add(c);
            row.addView(c.box, new LinearLayout.LayoutParams(dp(CELL), dp(CELL * 9 / 16f)));
        }
        current = Home.wanted != null ? Home.wanted : Home.wallNow;
        last = 0;
        for (int i = 0; i < pics.size(); i++) {
            if (pics.get(i).optString("file").equals(current)) last = i;
            bind(i);
        }
        update();
        if (cells.isEmpty()) settings.getChildAt(0).requestFocus();
        else cells.get(last).box.post(() -> cells.get(last).box.requestFocus()); // once laid out, so it scrolls there
    }

    /** Makes a change and saves it, unless the PC sent new settings meanwhile: then those are shown first. */
    boolean change(Runnable edit) {
        if (Store.file(this).lastModified() != read) {
            Toast.makeText(this, "Settings just arrived from the PC. Please try that again.", Toast.LENGTH_LONG).show();
            load();
            return false;
        }
        edit.run();
        Store.put(wall, "pictures", new JSONArray(pics));
        Store.write(this, config);
        read = Store.file(this).lastModified();
        update();
        return true;
    }

    // ---- Settings

    void fillSettings() {
        Object[] every = {1, 2, 5, 10, 15, 30, 60, 120}, after = {0, 1, 2, 5, 10, 15, 30}, length = {.3, .6, .9, 1.5, 2.5};
        String[] styles = {"fade", "slide", "zoom", "none"}, styleNames = {"Fade", "Slide", "Zoom", "None"};
        Supplier<Object> minutes = () -> wall.opt("minutes") == null ? 10 : wall.opt("minutes");
        Supplier<Object> wait = () -> saver.opt("minutes") == null ? 5 : saver.opt("minutes");
        Supplier<Object> seconds = () -> wall.opt("seconds") == null ? .9 : wall.opt("seconds");
        Supplier<String> style = () -> wall.optString("animation", "fade");

        line(settings, () -> R.drawable.ic_timer, "Change every", () -> number(minutes.get()) + " min", null, v -> {
            LinearLayout p = panel();
            PopupWindow w = popup(v, p);
            for (Object o : with(every, minutes.get())) tick(p, number(o) + " min", same(o, minutes.get()), () -> {
                change(() -> Store.put(wall, "minutes", o));
                w.dismiss();
            });
            open(w, v, p);
        });
        line(settings, () -> shuffled() ? R.drawable.ic_shuffle : R.drawable.ic_inorder, "Shuffle", null, this::shuffled,
                v -> { change(() -> Store.put(wall, "order", shuffled() ? "list" : "shuffle")); rebind(); });
        line(settings, () -> R.drawable.ic_eye, "Choose", null, null, v -> { if (pics.size() > 1) { choose = true; mode(false); } });
        line(settings, () -> R.drawable.ic_reorder, "Reorder", null, null, v -> { if (pics.size() > 1) mode(true); });
        line(settings, () -> R.drawable.ic_animation, "Animation", () -> styleNames[Math.max(0, java.util.Arrays.asList(styles).indexOf(style.get()))], null, v -> {
            LinearLayout p = panel();
            Preview show = new Preview(this);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, dp(112));
            sl.bottomMargin = dp(8);
            p.addView(show, sl);
            PopupWindow w = popup(v, p);
            List<View> lines = new ArrayList<>();
            for (int i = 0; i < styles.length; i++) {
                final String s = styles[i];
                View l = tick(p, styleNames[i], s.equals(style.get()), () -> {
                    change(() -> Store.put(wall, "animation", s));
                    for (View x : lines) mark(x, x.getTag().equals(s));
                });
                l.setTag(s);
                lines.add(l);
                watch(l, () -> show.play(s, ((Number) seconds.get()).floatValue()));
            }
            stepper(p, "Length", with(length, seconds.get()), seconds, o -> number(o) + " s", o -> {
                change(() -> Store.put(wall, "seconds", o));
                show.play(style.get(), ((Number) o).floatValue());
            });
            w.setOnDismissListener(() -> { show.stop(); lift(false); });
            open(w, v, p);
        });
        line(settings, () -> moving() ? R.drawable.ic_moving : R.drawable.ic_still, "Moving", () -> moving() ? "On" : "Off", null, v -> {
            LinearLayout p = panel();
            PopupWindow w = popup(v, p);
            line(p, () -> moving() ? R.drawable.ic_moving : R.drawable.ic_still, "Play all", null, this::moving,
                    x -> { change(() -> Store.put(wall, "moving", !moving())); rebind(); renew(p); });
            for (int i = 0; i < pics.size(); i++) {
                final int at = i;
                final JSONObject o = pics.get(i);
                if (o.optString("video").isEmpty()) continue;
                line(p, null, name(o), null, () -> moving() && !o.optBoolean("still"), x -> {
                    if (!moving()) return; // the switch above is off
                    flip(o, "still", !o.optBoolean("still"));
                    bind(at);
                    renew(p);
                });
            }
            open(w, v, p);
        });
        line(settings, () -> R.drawable.ic_moon, "Screensaver", () -> same(wait.get(), 0) ? "Off" : number(wait.get()) + " min", null, v -> {
            LinearLayout p = panel();
            PopupWindow w = popup(v, p);
            stepper(p, "After", with(after, wait.get()), wait, o -> same(o, 0) ? "Off" : number(o) + " min", o -> change(() -> Store.put(saver, "minutes", o)));
            stepper(p, "Behind the clock", new Object[] {"wallpaper", "black"}, () -> saver.optString("background", "black"),
                    o -> o.equals("black") ? "Black" : "Wallpaper", o -> change(() -> Store.put(saver, "background", o)));
            open(w, v, p);
        });
    }

    boolean shuffled() { return !wall.optString("order").equals("list"); }
    boolean moving() { return wall.optBoolean("moving", true); }

    /** The values, plus the one in use if the PC page set something else. */
    static Object[] with(Object[] values, Object now) {
        for (Object o : values) if (same(o, now)) return values;
        List<Object> l = new ArrayList<>(java.util.Arrays.asList(values));
        l.add(now);
        l.sort((a, b) -> Double.compare(((Number) a).doubleValue(), ((Number) b).doubleValue()));
        return l.toArray();
    }

    static boolean same(Object a, Object b) {
        return a instanceof Number && b instanceof Number ? ((Number) a).doubleValue() == ((Number) b).doubleValue() : a.equals(b);
    }

    static String number(Object o) { // 10.0 as 10
        return o instanceof Number && ((Number) o).doubleValue() % 1 == 0 ? "" + ((Number) o).longValue() : "" + o;
    }

    /** Brings the settings and the count up to date. */
    void update() {
        for (Runnable r : refresh) r.run();
        int on = 0;
        for (JSONObject p : pics) if (!p.optBoolean("hidden")) on++;
        swap(count, on == pics.size() ? on + " pictures" : on + " of " + pics.size() + " showing");
    }

    void renew(LinearLayout panel) { for (int i = 0; i < panel.getChildCount(); i++) if (panel.getChildAt(i).getTag() instanceof Runnable) ((Runnable) panel.getChildAt(i).getTag()).run(); }

    /** An icon, a name and a value or a switch. White with dark ink while it has the cursor. */
    LinearLayout line(LinearLayout in, Supplier<Integer> icon, String name, Supplier<String> value, Supplier<Boolean> on, View.OnClickListener go) {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(dp(12), 0, dp(12), 0);
        ImageView i = new ImageView(this);
        if (icon != null) {
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(20), dp(20));
            il.rightMargin = dp(12);
            l.addView(i, il);
        }
        TextView n = text(14, 0xE6FFFFFF), v = text(14, 0xB3FFFFFF);
        n.setText(name);
        n.setEllipsize(android.text.TextUtils.TruncateAt.END);
        l.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
        Toggle t = on == null ? null : new Toggle(this);
        if (t != null) l.addView(t, new LinearLayout.LayoutParams(dp(28), dp(16)));
        else l.addView(v);
        l.setFocusable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(8));
        l.setBackground(bg);
        l.setOnFocusChangeListener((x, f) -> {
            bg.setColor(f ? Color.WHITE : 0);
            n.setTextColor(f ? INK : 0xE6FFFFFF);
            v.setTextColor(f ? INK : 0xB3FFFFFF);
            i.setColorFilter(f ? INK : Color.WHITE);
            if (t != null) t.ink(f);
            if (f && in == settings) hint("OK", on != null ? "Switch" : "Open");
        });
        l.setOnClickListener(go);
        int[] shown = {0};
        Runnable r = () -> {
            if (wall == null) return;
            if (icon != null && shown[0] != icon.get()) {
                boolean first = shown[0] == 0;
                shown[0] = icon.get();
                if (first) i.setImageResource(shown[0]); else fade(i, () -> i.setImageResource(shown[0]));
            }
            if (value != null) swap(v, value.get());
            if (t != null) t.set(on.get());
            l.setContentDescription(name + (value != null ? ": " + value.get() : on != null ? on.get() ? ": on" : ": off" : ""));
        };
        l.setTag(r);
        if (in == settings) refresh.add(r);
        r.run();
        in.addView(l, new LinearLayout.LayoutParams(-1, dp(in == settings ? 38 : 34)));
        return l;
    }

    /** A line in a small menu with a tick on the one in use. */
    View tick(LinearLayout in, String name, boolean chosen, Runnable pick) {
        LinearLayout l = line(in, null, name, () -> "", null, v -> pick.run());
        l.setTag(null);
        mark(l, chosen);
        return l;
    }

    void mark(View line, boolean chosen) {
        ((TextView) ((LinearLayout) line).getChildAt(1)).setText(chosen ? "\u2713" : "");
        line.setSelected(chosen);
    }

    /** A line whose value the left and right keys change. */
    void stepper(LinearLayout in, String name, Object[] values, Supplier<Object> now, java.util.function.Function<Object, String> say, java.util.function.Consumer<Object> set) {
        Supplier<Integer> at = () -> { for (int i = 0; i < values.length; i++) if (same(values[i], now.get())) return i; return 0; };
        Supplier<String> shown = () -> (at.get() > 0 ? "\u2039  " : "    ") + say.apply(now.get()) + (at.get() < values.length - 1 ? "  \u203a" : "    ");
        LinearLayout l = line(in, null, name, shown, null, null);
        l.setOnKeyListener((v, k, e) -> {
            boolean ok = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER;
            if (k != KeyEvent.KEYCODE_DPAD_LEFT && k != KeyEvent.KEYCODE_DPAD_RIGHT && !ok) return false;
            if (e.getAction() != KeyEvent.ACTION_DOWN || (ok && e.getRepeatCount() > 0)) return true;
            int to = ok ? (at.get() + 1) % values.length : at.get() + (k == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1); // OK goes round
            if (to < 0 || to >= values.length) return true;
            set.accept(values[to]);
            ((Runnable) l.getTag()).run();
            return true;
        });
    }

    void watch(View v, Runnable onFocus) {
        View.OnFocusChangeListener was = v.getOnFocusChangeListener();
        v.setOnFocusChangeListener((x, f) -> { was.onFocusChange(x, f); if (f) onFocus.run(); });
    }

    LinearLayout panel() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(dp(8), dp(8), dp(8), dp(8));
        return p;
    }

    /** A small menu that opens beside the line it belongs to. */
    PopupWindow popup(View from, LinearLayout panel) {
        GradientDrawable back = new GradientDrawable();
        back.setCornerRadius(dp(14));
        back.setColor(PANEL);
        back.setStroke(dp(1), 0x33FFFFFF);
        ScrollView s = new ScrollView(this);
        s.setVerticalScrollBarEnabled(false);
        s.setFocusable(false);
        s.setBackground(back);
        s.addView(panel);
        PopupWindow w = new PopupWindow(s, dp(228), -2, true);
        w.setBackgroundDrawable(new ColorDrawable(0)); // lets Back close it
        w.setAnimationStyle(0);
        w.setOnDismissListener(() -> lift(false));
        return w;
    }

    void open(PopupWindow w, View from, LinearLayout panel) {
        lift(true);
        View s = w.getContentView();
        s.measure(View.MeasureSpec.makeMeasureSpec(dp(228), View.MeasureSpec.EXACTLY), 0);
        int high = Math.min(s.getMeasuredHeight(), dp(480));
        w.setHeight(high);
        int[] at = new int[2];
        from.getLocationInWindow(at);
        int y = Math.max(dp(24), Math.min(at[1] - dp(8), getWindow().getDecorView().getHeight() - high - dp(24)));
        w.showAtLocation(settings, Gravity.TOP | Gravity.START, at[0] + from.getWidth() + dp(10), y);
        s.setPivotX(0);
        s.setPivotY(at[1] + from.getHeight() / 2f - y); // grows out of its line
        s.setAlpha(0);
        s.setScaleX(.9f);
        s.setScaleY(.9f);
        s.animate().alpha(1).scaleX(1).scaleY(1).setInterpolator(Home.EASE).setDuration(Home.ms(160)).withLayer().start();
        View start = null;
        for (int i = 0; i < panel.getChildCount(); i++) {
            View c = panel.getChildAt(i);
            if (c.isFocusable() && (start == null || c.isSelected())) start = c;
            if (c.isFocusable() && c instanceof LinearLayout && c.hasOnClickListeners()) c.setOnKeyListener((v, k, e) -> { // Left goes back too
                if (k != KeyEvent.KEYCODE_DPAD_LEFT) return false;
                if (e.getAction() == KeyEvent.ACTION_DOWN) w.dismiss();
                return true;
            });
        }
        if (start != null) start.requestFocus();
    }

    /** Dims the pictures while a small menu is open. At once: the TV can't animate two windows smoothly. */
    void lift(boolean menu) { scrim.setAlpha(menu ? .65f : 0); }

    /** The keys that work right now: key, what it does, key, ... */
    void hint(String... pairs) {
        String all = String.join("|", pairs);
        if (all.equals(hints.getTag())) return;
        hints.setTag(all);
        hints.removeAllViews();
        for (int i = 0; i < pairs.length; i += 2) {
            LinearLayout l = new LinearLayout(this);
            l.setGravity(Gravity.CENTER_VERTICAL);
            TextView key = text(11, Color.WHITE), does = text(13, 0xCCFFFFFF);
            GradientDrawable cap = new GradientDrawable();
            cap.setCornerRadius(dp(5));
            cap.setStroke(dp(1), 0x80FFFFFF);
            key.setBackground(cap);
            key.setPadding(dp(7), dp(2), dp(7), dp(3));
            key.setMinWidth(dp(58));
            key.setGravity(Gravity.CENTER);
            key.setText(pairs[i]);
            key.setVisibility(pairs[i].isEmpty() ? View.GONE : View.VISIBLE);
            does.setText(pairs[i + 1]);
            does.setPadding(pairs[i].isEmpty() ? 0 : dp(10), 0, 0, 0);
            l.addView(key);
            l.addView(does);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.topMargin = dp(7);
            hints.addView(l, lp);
        }
    }

    static void fade(View v, Runnable change) {
        v.animate().alpha(0).setDuration(Home.ms(80)).withEndAction(() -> {
            change.run();
            v.animate().alpha(1).setDuration(Home.ms(140)).start();
        }).start();
    }

    static void swap(TextView v, String s) {
        if (s.contentEquals(v.getText())) return;
        if (v.length() == 0) v.setText(s); else fade(v, () -> v.setText(s));
    }

    /** A small on/off switch. */
    static class Toggle extends View {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Boolean on;
        float at;
        boolean ink;
        Toggle(Context c) { super(c); }
        void ink(boolean dark) { ink = dark; invalidate(); }
        void set(boolean to) {
            if (on != null && on == to) return;
            boolean first = on == null;
            on = to;
            if (first) { at = to ? 1 : 0; invalidate(); return; }
            android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(at, to ? 1 : 0);
            a.setDuration(Home.ms(180));
            a.addUpdateListener(x -> { at = (float) x.getAnimatedValue(); invalidate(); });
            a.start();
        }
        @Override protected void onDraw(Canvas c) {
            float h = getHeight(), r = h / 2;
            paint.setColor(ink ? 0x40111827 : 0x40FFFFFF);
            c.drawRoundRect(0, 0, getWidth(), h, r, r, paint);
            paint.setColor(0xFF2F7FE6);
            paint.setAlpha((int) (255 * at));
            c.drawRoundRect(0, 0, getWidth(), h, r, r, paint);
            paint.setColor(Color.WHITE);
            c.drawCircle(r + at * (getWidth() - h), r, r * .72f, paint);
        }
    }

    /** Plays a change animation over and over on two of the pictures. */
    class Preview extends FrameLayout {
        final ImageView under, over;
        int turn;
        final Runnable again = this::go;
        String style;
        float seconds;
        Preview(Context c) {
            super(c);
            GradientDrawable round = new GradientDrawable();
            round.setCornerRadius(dp(8));
            round.setColor(0xFF0D1424);
            setBackground(round);
            setClipToOutline(true);
            under = new ImageView(c);
            over = new ImageView(c);
            for (ImageView v : new ImageView[] {under, over}) {
                v.setScaleType(ImageView.ScaleType.CENTER_CROP);
                addView(v, new LayoutParams(-1, -1));
            }
        }
        Bitmap picture(int i) {
            List<Bitmap> l = new ArrayList<>(thumbs.values());
            l.removeIf(b -> b == null);
            return l.isEmpty() ? null : l.get(i % l.size());
        }
        void play(String s, float secs) { style = s; seconds = secs; stop(); go(); }
        void stop() { removeCallbacks(again); over.animate().cancel(); under.animate().cancel(); }
        void go() {
            under.setImageBitmap(picture(turn));
            over.setImageBitmap(picture(++turn));
            under.setTranslationX(0);
            over.setTranslationX(0);
            over.setScaleX(1);
            over.setScaleY(1);
            over.setAlpha(1f);
            long t = Home.ms((int) (seconds * 1000));
            if (style.equals("slide")) {
                over.setTranslationX(dp(212));
                under.animate().translationX(-dp(53)).setInterpolator(Home.EASE).setDuration(t).start();
            } else if (!style.equals("none")) {
                over.setAlpha(0f);
                if (style.equals("zoom")) { over.setScaleX(1.12f); over.setScaleY(1.12f); }
            }
            over.animate().alpha(1).translationX(0).scaleX(1).scaleY(1).setInterpolator(Home.EASE).setDuration(t).start();
            postDelayed(again, (long) (seconds * 1000) + 900);
        }
    }

    // ---- Pictures

    Cell cell(final int i) {
        Cell c = new Cell();
        c.box = new FrameLayout(this);
        int p = dp(5);
        c.box.setPadding(p, p, p, p);
        c.card = new FrameLayout(this);
        GradientDrawable round = new GradientDrawable();
        round.setCornerRadius(dp(8));
        round.setColor(PANEL);
        c.card.setBackground(round);
        c.card.setClipToOutline(true);
        c.img = new ImageView(this);
        c.img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        c.card.addView(c.img, new FrameLayout.LayoutParams(-1, -1));
        c.name = text(12, Color.WHITE); // only for the one with the cursor
        c.name.setPadding(dp(8), dp(14), dp(30), dp(6));
        c.name.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[] {0xCC000000, 0}));
        c.name.setAlpha(0);
        c.card.addView(c.name, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        c.number = text(11, Color.WHITE);
        c.number.setBackground(pill(0xB3000000));
        c.number.setPadding(dp(7), dp(1), dp(7), dp(2));
        corner(c.card, c.number, -2, Gravity.TOP | Gravity.START);
        c.now = badge(R.drawable.ic_current, 0xFF2F7FE6);
        corner(c.card, c.now, dp(24), Gravity.TOP | Gravity.END);
        c.film = badge(R.drawable.ic_moving, 0x99000000);
        corner(c.card, c.film, dp(22), Gravity.BOTTOM | Gravity.END);
        c.mark = badge(R.drawable.ic_eye_off, 0x99000000);
        c.mark.setPadding(dp(9), dp(9), dp(9), dp(9));
        c.mark.setAlpha(0f);
        c.card.addView(c.mark, new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER));
        c.box.addView(c.card, new FrameLayout.LayoutParams(-1, -1));
        c.box.setFocusable(true);
        c.box.setId(View.generateViewId());
        if (i % COLUMNS == COLUMNS - 1 || i == pics.size() - 1) c.box.setNextFocusRightId(c.box.getId());
        c.box.setOnFocusChangeListener((v, f) -> focus(i, f));
        c.box.setOnClickListener(v -> toggle(i));
        c.box.setOnLongClickListener(v -> { if (!choose) use(i); return true; });
        return c;
    }

    GradientDrawable pill(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(30));
        g.setColor(color);
        return g;
    }

    ImageView badge(int icon, int color) {
        ImageView v = new ImageView(this);
        v.setImageResource(icon);
        v.setBackground(pill(color));
        v.setPadding(dp(4), dp(4), dp(4), dp(4));
        return v;
    }

    void corner(FrameLayout card, View v, int size, int where) {
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(size, size, where);
        l.setMargins(dp(6), dp(6), dp(6), dp(6));
        card.addView(v, l);
    }

    void focus(int i, boolean on) {
        Cell c = cells.get(i);
        boolean held = carry == i;
        GradientDrawable r = new GradientDrawable();
        r.setCornerRadius(dp(12));
        r.setStroke(dp(held ? 3 : 2), !on ? 0 : held || reorder || choose ? AMBER : Color.WHITE);
        c.box.setBackground(r);
        c.box.setForeground(on && held ? new Arrows(i % COLUMNS > 0 && i > 0, i >= COLUMNS, i % COLUMNS < COLUMNS - 1 && i < pics.size() - 1, i + COLUMNS < pics.size()) : null);
        c.box.setTranslationZ(on ? 2 : 0);
        float z = held ? 1.08f : on ? 1.04f : 1;
        c.box.animate().scaleX(z).scaleY(z).setInterpolator(Home.EASE).setDuration(Home.ms(150)).start();
        c.name.animate().alpha(on && !held ? 1 : 0).setDuration(Home.ms(120)).start();
        if (!on) return;
        last = i;
        for (int k = 0; k < settings.getChildCount(); k++) settings.getChildAt(k).setNextFocusRightId(c.box.getId());
        hints();
    }

    void hints() {
        if (choose) hint("OK", pics.get(last).optBoolean("hidden") ? "Show" : "Hide", "Back", "Done", "", "Hidden ones go to the bottom");
        else if (!reorder) hint("OK", pics.get(last).optBoolean("hidden") ? "Show" : "Hide", "Hold OK", "Put on screen");
        else if (carry >= 0) hint("Arrows", "Move", "OK", "Drop", "Back", "Undo");
        else if (shuffled()) hint("OK", "Pick up", "Back", "Done", "", "Used when Shuffle is off");
        else hint("OK", "Pick up", "Back", "Done");
    }

    static String name(JSONObject p) {
        String t = p.optString("title");
        if (!t.isEmpty()) return t;
        t = p.optString("file").replaceAll("\\.\\w+$", "").replace('-', ' ').trim();
        return t.isEmpty() ? t : t.substring(0, 1).toUpperCase() + t.substring(1);
    }

    void rebind() { for (int i = 0; i < pics.size(); i++) bind(i); }

    /** Puts picture i and its marks into cell i. */
    void bind(int i) {
        JSONObject p = pics.get(i);
        Cell c = cells.get(i);
        final String file = p.optString("file");
        boolean hidden = p.optBoolean("hidden"), film = !p.optString("video").isEmpty(), plays = moving() && !p.optBoolean("still");
        boolean now = file.equals(current) && !hidden, same = file.equals(c.img.getTag());
        c.name.setText(name(p));
        c.number.setText("" + (i + 1));
        show(c.number, reorder || !shuffled(), same); // under shuffle the order says nothing
        c.film.setVisibility(film ? View.VISIBLE : View.GONE);
        c.film.setImageResource(plays ? R.drawable.ic_moving : R.drawable.ic_still);
        show(c.now, now, same);
        c.mark.setImageResource(R.drawable.ic_eye_off);
        show(c.mark, hidden, same);
        ColorMatrix grey = new ColorMatrix();
        grey.setSaturation(0);
        c.img.setColorFilter(hidden ? new ColorMatrixColorFilter(grey) : null);
        if (same) c.img.animate().alpha(hidden ? .3f : 1).setDuration(Home.ms(200)).start();
        else { c.img.animate().cancel(); c.img.setAlpha(hidden ? .3f : 1); }
        c.box.setContentDescription(name(p) + (film ? plays ? ", moving" : ", still" : "") + (hidden ? ", hidden" : "") + (now ? ", on screen" : ""));
        c.img.setTag(file);
        c.img.setImageBitmap(thumbs.get(file));
        if (now) backdrop(thumbs.get(file));
        if (thumbs.containsKey(file)) return;
        final File f = new File(new File(Store.dir(this), "wallpapers"), file);
        io.execute(() -> {
            Bitmap b = null;
            try {
                b = Home.decode(f.getPath(), dp(194), false);
            } catch (RuntimeException | OutOfMemoryError e) {
                Log.e("TvHome", "thumbnail " + f, e);
            }
            final Bitmap done = b;
            runOnUiThread(() -> {
                thumbs.put(file, done);
                if (file.equals(current)) backdrop(done);
                for (Cell x : cells) if (file.equals(x.img.getTag())) x.img.setImageBitmap(done); // it may have been moved meanwhile
            });
        });
    }

    /** Fades and pops a mark in or out. */
    void show(View v, boolean on, boolean slowly) {
        if (!slowly) { // set at once: dozens of animations while the screen opens made it stutter
            v.animate().cancel();
            v.setAlpha(on ? 1 : 0);
            v.setScaleX(on ? 1 : .6f);
            v.setScaleY(on ? 1 : .6f);
            return;
        }
        v.animate().alpha(on ? 1 : 0).scaleX(on ? 1 : .6f).scaleY(on ? 1 : .6f).setInterpolator(Home.EASE).setDuration(Home.ms(180)).start();
    }

    void backdrop(Bitmap b) {
        if (b == null || b == backdrop.getTag()) return;
        backdrop.setTag(b);
        Drawable was = backdrop.getDrawable(), next = new BitmapDrawable(getResources(), b);
        if (was == null) { backdrop.setImageDrawable(next); return; }
        if (was instanceof TransitionDrawable) was = ((TransitionDrawable) was).getDrawable(1);
        TransitionDrawable t = new TransitionDrawable(new Drawable[] {was, next});
        backdrop.setImageDrawable(t);
        t.startTransition((int) Home.ms(500));
    }

    boolean flip(JSONObject p, String key, boolean on) {
        return change(() -> { if (on) Store.put(p, key, true); else p.remove(key); });
    }

    void toggle(int i) {
        JSONObject p = pics.get(i);
        boolean hide = !p.optBoolean("hidden");
        int on = 0;
        for (JSONObject o : pics) if (!o.optBoolean("hidden")) on++;
        if (hide && on == 1) { // the home screen would be empty
            android.animation.ObjectAnimator.ofFloat(cells.get(i).box, "translationX", 0, dp(7), -dp(7), dp(4), -dp(4), 0).setDuration(Home.ms(320)).start();
            hint("", "One has to stay");
            return;
        }
        if (!flip(p, "hidden", hide)) return;
        bind(i);
        if (!hide) { // the open eye flashes up
            ImageView m = cells.get(i).mark;
            m.setImageResource(R.drawable.ic_eye);
            m.setAlpha(1f);
            m.setScaleX(1);
            m.setScaleY(1);
            m.animate().alpha(0).setStartDelay(Home.ms(250)).setDuration(Home.ms(250)).withEndAction(() -> m.animate().setStartDelay(0)).start();
        }
        hints();
    }

    /** Puts a picture on the home screen; the rotation goes on from there. */
    void use(int i) {
        JSONObject p = pics.get(i);
        if (p.optBoolean("hidden") && !flip(p, "hidden", false)) return;
        String was = current;
        Home.wanted = current = p.optString("file");
        for (int k = 0; k < pics.size(); k++) if (k == i || pics.get(k).optString("file").equals(was)) bind(k);
        View b = cells.get(i).box;
        b.animate().scaleX(1.1f).scaleY(1.1f).setDuration(Home.ms(110)).withEndAction(() -> b.animate().scaleX(1.04f).scaleY(1.04f).setDuration(Home.ms(180)).start()).start();
        hints();
    }

    // ---- Reorder

    /** Turns reordering on or off. Choosing is the same kind of mode: only the pictures take the cursor. */
    void mode(boolean ordering) {
        reorder = ordering;
        boolean on = reorder || choose;
        swap(title, reorder ? "Reorder" : choose ? "Choose" : "Wallpapers");
        title.setTextColor(on ? AMBER : Color.WHITE);
        settings.animate().alpha(on ? .25f : 1).setDuration(Home.ms(180)).start();
        if (on) cells.get(last).box.requestFocus(); // before the lines stop taking the cursor
        for (int i = 0; i < settings.getChildCount(); i++) settings.getChildAt(i).setFocusable(!on);
        if (cells.size() == pics.size()) rebind();
        if (cells.isEmpty()) return;
        focus(last, cells.get(last).box.isFocused());
    }

    /** Ends choosing: the shown pictures go to the top and the hidden ones to the bottom, each in the order they had. */
    void chosen() {
        String at = pics.get(last).optString("file");
        List<JSONObject> sorted = new ArrayList<>();
        for (JSONObject p : pics) if (!p.optBoolean("hidden")) sorted.add(p);
        for (JSONObject p : pics) if (p.optBoolean("hidden")) sorted.add(p);
        choose = false;
        if (!change(() -> { pics.clear(); pics.addAll(sorted); })) return; // the PC's settings were loaded instead
        if (pics.get(last).optString("file").equals(at)) { mode(false); return; }
        last = 0; // the pictures moved, so back to the top
        cells.get(0).box.requestFocus();
        mode(false);
    }

    void drop() {
        int at = carry;
        carry = -1;
        if (at != carriedFrom && !change(() -> { })) return; // the list is already in its new order
        focus(at, true);
    }

    /** Moves the picture in hand to another place; the others slide over. */
    void move(int to) {
        int from = carry;
        pics.add(to, pics.remove(from));
        carry = to;
        for (int i = Math.min(from, to); i <= Math.max(from, to); i++) {
            bind(i);
            View c = cells.get(i).box;
            int was = i == to ? from : from < to ? i + 1 : i - 1;
            c.setTranslationX((was % COLUMNS - i % COLUMNS) * c.getWidth());
            c.setTranslationY((was / COLUMNS - i / COLUMNS) * c.getHeight());
            c.animate().translationX(0).translationY(0).setInterpolator(Home.EASE).setDuration(Home.ms(200)).start();
        }
        cells.get(to).box.requestFocus();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean ok = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER, up = e.getAction() == KeyEvent.ACTION_UP;
        if (choose && k == KeyEvent.KEYCODE_BACK) {
            if (up) chosen();
            return true;
        }
        if (!reorder) return super.dispatchKeyEvent(e);
        if (k == KeyEvent.KEYCODE_BACK) {
            if (!up) return true;
            if (carry < 0) { mode(false); return true; }
            if (carry != carriedFrom) move(carriedFrom);
            drop();
            return true;
        }
        if (ok) {
            if (!up) return true;
            if (carry >= 0) drop();
            else { carry = carriedFrom = last; focus(last, true); }
            return true;
        }
        if (carry < 0) return super.dispatchKeyEvent(e);
        int to = carry;
        if (k == KeyEvent.KEYCODE_DPAD_LEFT) to--;
        else if (k == KeyEvent.KEYCODE_DPAD_RIGHT) to++;
        else if (k == KeyEvent.KEYCODE_DPAD_UP) to -= COLUMNS;
        else if (k == KeyEvent.KEYCODE_DPAD_DOWN) to += COLUMNS;
        else return super.dispatchKeyEvent(e);
        if (!up && to >= 0 && to < pics.size()) move(to);
        return true;
    }

    /** Arrow heads on the sides a picture can move to. */
    class Arrows extends Drawable {
        final boolean[] on;
        final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG), head = new Paint(Paint.ANTI_ALIAS_FLAG);
        Arrows(boolean... leftUpRightDown) { on = leftUpRightDown; dot.setColor(AMBER); head.setColor(INK); }
        @Override public void draw(Canvas c) {
            float w = getBounds().width(), h = getBounds().height(), r = dp(9), in = dp(9);
            float[] x = {in, w / 2, w - in, w / 2}, y = {h / 2, in, h / 2, h - in};
            Path p = new Path();
            p.moveTo(-r * .5f, 0);
            p.lineTo(r * .3f, -r * .5f);
            p.lineTo(r * .3f, r * .5f);
            p.close();
            for (int i = 0; i < 4; i++) {
                if (!on[i]) continue;
                c.save();
                c.translate(x[i], y[i]);
                c.drawCircle(0, 0, r, dot);
                c.rotate(90 * i);
                c.drawPath(p, head);
                c.restore();
            }
        }
        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(android.graphics.ColorFilter f) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    TextView text(float sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setSingleLine();
        return t;
    }
}
