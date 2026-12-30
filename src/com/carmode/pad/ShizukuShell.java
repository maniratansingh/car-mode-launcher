package com.carmode.pad;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.ParcelFileDescriptor;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import moe.shizuku.server.IRemoteProcess;
import moe.shizuku.server.IShizukuService;
import rikka.shizuku.Shizuku;

/**
 * Shizuku-powered shell (uid 2000) for deterministic split-screen control:
 *   - start split:  am start --windowingMode 3 <app1>  then  am start --windowingMode 4 <Maps>
 *   - exit split :  am stack move-task <primary tasks> <secondary stack> false
 *                   (emptying the primary split stack dismisses split on Android 11)
 *                   then am start --windowingMode 1 -n com.carmode.pad/.MainActivity
 * Requires the Shizuku app (moe.shizuku.privileged.api) to be running and this
 * app to be granted Shizuku permission once.
 */
public final class ShizukuShell {

    public static final int REQ_PERMISSION = 9001;
    public static final String CAR_COMPONENT = "com.carmode.pad/com.carmode.pad.MainActivity";
    public static final String PKG_YT = "com.google.android.youtube";
    public static final String PKG_YTM = "com.google.android.apps.youtube.music";
    public static final String PKG_MAPS = "com.google.android.apps.maps";

    private ShizukuShell() { }

    public static boolean isRunning() {
        try { return Shizuku.pingBinder(); } catch (Throwable t) { return false; }
    }

    public static boolean hasPermission() {
        try { return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED; } catch (Throwable t) { return false; }
    }

    public static void requestPermission(Activity a) {
        try { Shizuku.requestPermission(REQ_PERMISSION); } catch (Throwable t) { /* ignore */ }
    }

    /** Run a shell script as uid 2000. Returns {exitCode, output}. */
    public static String[] sh(String script) {
        IRemoteProcess p = null;
        try {
            IShizukuService svc = IShizukuService.Stub.asInterface(Shizuku.getBinder());
            if (svc == null) return new String[]{"-1", "shizuku service unavailable"};
            p = svc.newProcess(new String[]{"/system/bin/sh", "-c", script}, null, null);
            if (p == null) return new String[]{"-1", "no process"};
            int code = p.waitFor();
            android.util.Log.d("CarModeSh", "exit=" + code);
            String out = "";
            try {
                ParcelFileDescriptor fd = p.getInputStream();
                if (fd != null) {
                    InputStream in = new FileInputStream(fd.getFileDescriptor());
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[2048];
                    int n;
                    while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                    out = bos.toString("UTF-8");
                }
            } catch (Throwable t) { /* ignore */ }
            android.util.Log.d("CarModeSh", "out=" + (out == null ? "" : out.replace("\n", " | ")));
            return new String[]{String.valueOf(code), out == null ? "" : out};
        } catch (Throwable t) {
            android.util.Log.d("CarModeSh", "err=" + t);
            return new String[]{"-1", String.valueOf(t)};
        } finally {
            if (p != null) { try { p.destroy(); } catch (Throwable t) { /* ignore */ } }
        }
    }

    /**
     * Deterministic split: force-stop both apps, launch app 1 in split primary,
     * wait for the split stack, then launch Maps in split secondary.
     * Returns {exitCode, output}; output's last line is "1" when split is active.
     */
    public static String[] startSplit(String firstPkg) {
        String script =
                "am force-stop " + firstPkg + "; " +
                "am force-stop " + PKG_MAPS + "; " +
                "A1=$(cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER " + firstPkg + " | tail -n 1); " +
                "A2=$(cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER " + PKG_MAPS + " | tail -n 1); " +
                "am start --windowingMode 3 -n \"$A1\" >/dev/null 2>&1; " +
                // wait until the split-primary stack really contains a visible task (app started)
                "i=0; while [ $i -lt 45 ]; do " +
                "am stack list 2>/dev/null | awk '/^Stack id=/{inp=0} /mWindowingMode=split-screen-primary/{inp=1} inp && /taskId=/ && /visible=true/{f=1} END{exit f?0:1}' && break; " +
                "sleep 0.2; i=$((i+1)); done; " +
                "sleep 0.9; " +
                "am start --windowingMode 4 -n \"$A2\" >/dev/null 2>&1; " +
                "sleep 1.6; " +
                "am stack list 2>/dev/null | awk '/^Stack id=/{inp=0} /mWindowingMode=split-screen-primary/{inp=1} inp && /taskId=/ && /visible=true/{f=1} END{print f?1:0}'";
        return sh(script);
    }

    /**
     * Dismiss the split (move tasks out of the split-primary stack into the
     * secondary stack) and bring Car Mode back FULL SCREEN.
     */
    public static String[] exitToCarMode() {
        String stacks = "";
        try {
            String[] res = sh("am stack list");
            if (res.length > 1 && res[1] != null) stacks = res[1];
        } catch (Throwable t) { /* ignore */ }
        List<Integer> primaryTasks = new ArrayList<>();
        int secStack = -1;
        int curStack = -1;
        String mode = "";
        for (String raw : stacks.split("\n")) {
            String line = raw.trim();
            if (line.startsWith("Stack id=")) {
                curStack = parseInt(line.substring("Stack id=".length()));
                mode = "";
            } else if (line.contains("mWindowingMode=split-screen-primary")) {
                mode = "P";
            } else if (line.contains("mWindowingMode=split-screen-secondary")) {
                mode = "S";
                if (secStack < 0) secStack = curStack;
            } else if (line.startsWith("taskId=") && "P".equals(mode)) {
                int id = parseInt(line.substring("taskId=".length()));
                if (id >= 0) primaryTasks.add(id);
            }
        }
        StringBuilder sb = new StringBuilder();
        if (secStack >= 0 && !primaryTasks.isEmpty()) {
            for (int t : primaryTasks) {
                sb.append("am stack move-task ").append(t).append(" ").append(secStack).append(" false; ");
            }
            sb.append("sleep 0.5; ");
        }
        sb.append("am start --windowingMode 1 -n ").append(CAR_COMPONENT).append(" >/dev/null 2>&1");
        return sh(sb.toString());
    }

    private static int parseInt(String s) {
        try {
            StringBuilder d = new StringBuilder();
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c >= '0' && c <= '9') d.append(c); else break;
            }
            return d.length() == 0 ? -1 : Integer.parseInt(d.toString());
        } catch (Throwable t) { return -1; }
    }
}
