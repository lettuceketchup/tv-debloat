package io.github.lettuceketchup.tvhome;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;

// With Google's launcher disabled, setupwraith's RecoveryActivity outranks every other home app
// (priority 1), so Home lands there first. Usually it closes at once and Android goes back to the last home app. If it
// stays, and when the TV starts, this opens our screen.
// It filters no keys, so held volume keeps working (see tvs/haier/changes.md, 2026-11-03).
public class HomeFix extends AccessibilityService {
    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        CharSequence c = e.getClassName();
        // Only the recovery screen: setupwraith's real setup screens must stay usable.
        if (c == null || !c.toString().endsWith(".RecoveryActivity")) return;
        open();
    }

    @Override protected void onServiceConnected() {
        if (SystemClock.elapsedRealtime() < 180000) open(); // the TV has just started
    }

    /** As a home app: Android returns to the last one of those when the recovery screen closes itself. */
    void open() {
        startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setClass(this, Home.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    @Override public void onInterrupt() { }
}
