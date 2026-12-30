package com.carmode.pad;

import android.accessibilityservice.AccessibilityService;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Car Mode's watchman. It draws NOTHING over other apps.
 * Its only job: while a Shizuku-driven Car Mode split is on screen, if the
 * user presses Back/Home and lands on the normal Android launcher (or the BACK
 * key reaches us), it tells Shizuku to dismiss the split and bring Car Mode
 * back FULL SCREEN.
 */
public class CarAccessibilityService extends AccessibilityService {

    private static CarAccessibilityService instance;
    private static volatile boolean splitActive = false;
    private static volatile long launchingUntil = 0L;

    /** Called right before the Shizuku split script starts: ignore transient pane states. */
    public static void beginSplitLaunch() {
        launchingUntil = SystemClock.uptimeMillis() + 12000L;
    }
    private String lastPkg = "";

    /** Called after the Shizuku split script finished: arm the sticky-back watcher. */
    public static void notifySplitStarted() {
        launchingUntil = 0L;
        splitActive = true;
    }

    /** Called when Car Mode launcher itself is on screen again. */
    public static void notifyLauncherActive() {
        splitActive = false;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public void onInterrupt() { }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    private static long lastRestore = 0L;

    /** Called by Car Mode when it detects its window is a narrow split pane. */
    public static void notifyPaneDetected() {
        CarAccessibilityService s = instance;
        if (s == null) return;
        if (SystemClock.uptimeMillis() < launchingUntil) return;   // split is still being launched
        s.bringCarModeBack();
    }

    private void bringCarModeBack() {
        long now = System.currentTimeMillis();
        if (now - lastRestore < 1800L) return;
        lastRestore = now;
        splitActive = false;
        new Thread(new Runnable() {
            public void run() {
                try { ShizukuShell.exitToCarMode(); } catch (Throwable t) { /* ignore */ }
            }
        }).start();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        try {
            if (event == null || event.getPackageName() == null) return;
            lastPkg = event.getPackageName().toString();
            if (!splitActive) return;
            // STICKY: Back / Home from split can land on the normal launcher OR on
            // Car Mode squeezed inside a pane -> dismiss split and reopen full screen.
            if (lastPkg.contains("launcher") || lastPkg.equals(getPackageName())) {
                bringCarModeBack();
            }
        } catch (Throwable t) { /* ignore */ }
    }

    @Override
    public boolean onKeyEvent(KeyEvent event) {
        try {
            if (splitActive && event != null && event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                if (event.getAction() == KeyEvent.ACTION_UP) {
                    bringCarModeBack();
                }
                return true;   // consume both down and up
            }
        } catch (Throwable t) { /* ignore */ }
        return super.onKeyEvent(event);
    }
}
