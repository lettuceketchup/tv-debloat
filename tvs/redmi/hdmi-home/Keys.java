package io.github.lettuceketchup.hdmihome;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

// Catches the remote's PatchWall button before Xiaomi's firmware does and sends Home instead,
// which opens HdmiHome (our menu). The button is Linux KEY_WWW (150), which the remote's
// keylayout (/vendor/usr/keylayout/Vendor_2717_Product_32b9.kl) maps to Android BUTTON_5.
public class Keys extends AccessibilityService {
    static final int PATCHWALL = KeyEvent.KEYCODE_BUTTON_5;
    static final long VOLUME_WINDOW_MS = 5000;

    final Handler h = new Handler();
    final Runnable filterOn = new Runnable() {
        public void run() { setFilter(true); }
    };

    // While a service filters keys, Android makes no key repeats for volume, so a held volume
    // key steps once. After each volume change, drop the filter for a few seconds (same trick as
    // tv-quick-settings on the Haier).
    final BroadcastReceiver volume = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
            setFilter(false);
            h.removeCallbacks(filterOn);
            h.postDelayed(filterOn, VOLUME_WINDOW_MS);
        }
    };

    void setFilter(boolean on) {
        AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) return;
        int f = AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
        info.flags = on ? info.flags | f : info.flags & ~f;
        setServiceInfo(info);
    }

    @Override
    protected void onServiceConnected() {
        registerReceiver(volume, new IntentFilter("android.media.VOLUME_CHANGED_ACTION"));
    }

    @Override
    protected boolean onKeyEvent(KeyEvent e) {
        if (e.getKeyCode() != PATCHWALL) return false;
        if (e.getAction() == KeyEvent.ACTION_UP) performGlobalAction(GLOBAL_ACTION_HOME);
        return true; // swallow down and up so PatchWall never sees them
    }

    @Override
    public void onDestroy() {
        h.removeCallbacksAndMessages(null);
        try { unregisterReceiver(volume); } catch (RuntimeException ignored) { }
        super.onDestroy();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }
}
