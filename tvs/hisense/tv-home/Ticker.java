package io.github.lettuceketchup.tvhome;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.text.Layout;
import android.text.SpannedString;
import android.text.StaticLayout;
import android.widget.TextClock;

// A clock or date whose changed characters roll up into the new ones, while the rest stay or slide into place.
class Ticker extends TextClock {
    private final Home home;
    private CharSequence last = "";
    private Layout from, to;
    private float t = 1;
    private ValueAnimator roll;

    Ticker(Home h) { super(h); home = h; }

    @Override protected void onTextChanged(CharSequence text, int start, int before, int after) {
        super.onTextChanged(text, start, before, after);
        if (home == null || text.toString().contentEquals(last)) return; // home: called from the superclass's constructor
        CharSequence old = last;
        last = new SpannedString(text);
        if (old.length() == 0 || !isShown()) return;
        from = lay(old);
        to = lay(last);
        if (roll != null) roll.cancel();
        roll = ValueAnimator.ofFloat(0, 1);
        roll.setInterpolator(Home.GLIDE);
        roll.setDuration(home.ms(600));
        roll.addUpdateListener(a -> { t = (float) a.getAnimatedValue(); invalidate(); });
        roll.start();
    }

    private Layout lay(CharSequence s) {
        return StaticLayout.Builder.obtain(s, 0, s.length(), getPaint(), 10000).setIncludePad(getIncludeFontPadding())
                .setLineSpacing(getLineSpacingExtra(), getLineSpacingMultiplier()).build();
    }

    @Override protected void onDraw(Canvas c) {
        if (t >= 1 || from == null) { super.onDraw(c); return; }
        getPaint().setColor(getCurrentTextColor());
        CharSequence a = from.getText(), b = to.getText();
        float shift = to.getLineWidth(0) - from.getLineWidth(0); // lined up at the right, where am/pm is
        for (int k = 1; k <= Math.max(a.length(), b.length()); k++) {
            int i = a.length() - k, j = b.length() - k;
            boolean stays = i >= 0 && j >= 0 && a.charAt(i) == b.charAt(j);
            float x0 = i < 0 ? 0 : from.getPrimaryHorizontal(i) + shift, x1 = j < 0 ? 0 : to.getPrimaryHorizontal(j);
            float x = Home.mix(x0, x1, t);
            if (stays) letter(c, to, j, x, 0, 1);
            else {
                if (i >= 0) letter(c, from, i, j < 0 ? x0 : x, -t, 1 - Math.min(1, t * 1.6f));
                if (j >= 0) letter(c, to, j, i < 0 ? x1 : x, 1 - t, Math.max(0, t * 1.6f - .6f));
            }
        }
    }

    /** Draws one character with its left edge at x, up or down by part of its height. */
    private void letter(Canvas c, Layout l, int i, float x, float up, float alpha) {
        if (l.getText().charAt(i) <= ' ' || alpha <= 0) return;
        int line = l.getLineForOffset(i), top = l.getLineTop(line), bottom = l.getLineBottom(line);
        float x0 = l.getPrimaryHorizontal(i);
        float x1 = i + 1 < l.getLineEnd(line) ? l.getPrimaryHorizontal(i + 1) : l.getLineRight(line);
        c.save();
        c.translate(getTotalPaddingLeft() + x - x0, getExtendedPaddingTop() + up * (bottom - top) * .45f);
        if (alpha < 1) c.saveLayerAlpha(x0, top, x1, bottom, (int) (255 * alpha));
        else c.clipRect(x0, top, x1, bottom);
        l.draw(c);
        c.restore();
        if (alpha < 1) c.restore();
    }
}
