package io.github.lettuceketchup.hdmihome;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvContract;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

// Home screen that is mostly not a screen: the first Home after a boot, and the first
// resume after the screen was off (standby), jump straight to the Jio box's HDMI input.
// Other Home presses show two tiles so Settings stays reachable. No images or resources.
public class HdmiHome extends Activity {
    // HDMI 1 port input of the Amlogic tvinput service (see changes.md)
    static final String INPUT = "com.droidlogic.tvinput/.services.Hdmi1InputService/HW5";

    boolean wasOff;
    final BroadcastReceiver off = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) { wasOff = true; }
    };

    void hdmi() {
        startActivity(new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(INPUT)));
    }

    int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + .5f); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int boot = Settings.Global.getInt(getContentResolver(), Settings.Global.BOOT_COUNT, 0);
        SharedPreferences p = getSharedPreferences("s", MODE_PRIVATE);
        if (p.getInt("boot", -1) != boot) {
            p.edit().putInt("boot", boot).apply();
            hdmi();
            finish();
            return;
        }
        registerReceiver(off, new IntentFilter(Intent.ACTION_SCREEN_OFF));

        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] {0xFF070B16, 0xFF16213E});
        FrameLayout root = new FrameLayout(this);
        root.setBackground(bg);

        LinearLayout when = new LinearLayout(this);
        when.setOrientation(LinearLayout.VERTICAL);
        TextClock time = new TextClock(this);
        time.setFormat12Hour("h:mm");
        time.setFormat24Hour("HH:mm");
        time.setTextSize(52);
        time.setTextColor(Color.WHITE);
        time.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        TextClock date = new TextClock(this);
        date.setFormat12Hour("EEEE, d MMMM");
        date.setFormat24Hour("EEEE, d MMMM");
        date.setTextSize(18);
        date.setTextColor(0xFF8A94AD);
        when.addView(time);
        when.addView(date);
        FrameLayout.LayoutParams wl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        wl.setMargins(dp(48), dp(32), 0, 0);
        root.addView(when, wl);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        View jio = tile(true, "Jio", "HDMI 1", 0xFF2563EB, dp(320), new View.OnClickListener() {
            public void onClick(View v) { hdmi(); }
        });
        View set = tile(false, "Settings", "", 0xFF475569, dp(200), new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
        });
        row.addView(jio);
        row.addView(set);
        root.addView(row, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        setContentView(root);
        jio.requestFocus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (wasOff) {
            wasOff = false;
            hdmi();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(off); } catch (RuntimeException e) { /* never registered (boot path) */ }
    }

    View tile(boolean tv, String title, String sub, final int accent, int w, View.OnClickListener ck) {
        final GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(22));
        d.setColor(0xFF1B2640);
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        t.setBackground(d);
        t.setClickable(true);
        t.setFocusable(true);
        t.setOnClickListener(ck);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, dp(200));
        lp.setMargins(dp(14), 0, dp(14), 0);
        t.setLayoutParams(lp);
        t.addView(new Icon(this, tv), new LinearLayout.LayoutParams(dp(64), dp(64)));
        TextView a = new TextView(this);
        a.setText(title);
        a.setTextSize(26);
        a.setTextColor(Color.WHITE);
        a.setGravity(Gravity.CENTER);
        a.setPadding(0, dp(10), 0, 0);
        t.addView(a);
        if (!sub.isEmpty()) {
            TextView s = new TextView(this);
            s.setText(sub);
            s.setTextSize(15);
            s.setTextColor(0xFFC3CCE0);
            s.setGravity(Gravity.CENTER);
            t.addView(s);
        }
        t.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean f) {
                d.setColor(f ? accent : 0xFF1B2640);
                float z = f ? 1.08f : 1f;
                v.animate().scaleX(z).scaleY(z).setDuration(120).start();
            }
        });
        return t;
    }

    // Two line icons drawn on a 48-unit grid: a TV with a play triangle, and a gear.
    static class Icon extends View {
        final boolean tv;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Icon(Context c, boolean tv) {
            super(c);
            this.tv = tv;
            p.setColor(Color.WHITE);
            p.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override
        protected void onDraw(Canvas c) {
            float s = getWidth() / 48f;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3 * s);
            if (tv) {
                c.drawRoundRect(new RectF(4 * s, 8 * s, 44 * s, 34 * s), 5 * s, 5 * s, p);
                c.drawLine(16 * s, 42 * s, 32 * s, 42 * s, p);
                Path t = new Path();
                t.moveTo(20 * s, 15 * s);
                t.lineTo(20 * s, 27 * s);
                t.lineTo(30 * s, 21 * s);
                t.close();
                p.setStyle(Paint.Style.FILL);
                c.drawPath(t, p);
            } else {
                c.drawCircle(24 * s, 24 * s, 11 * s, p);
                c.drawCircle(24 * s, 24 * s, 4 * s, p);
                p.setStrokeWidth(6 * s);
                for (int i = 0; i < 8; i++) {
                    c.save();
                    c.rotate(i * 45, 24 * s, 24 * s);
                    c.drawLine(24 * s, 5 * s, 24 * s, 9 * s, p);
                    c.restore();
                }
            }
        }
    }
}
