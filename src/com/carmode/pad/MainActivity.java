package com.carmode.pad;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import rikka.shizuku.Shizuku;

/**
 * Car Mode — a big-tile, high-contrast app picker for in-car / one-handed use.
 * It is a normal app (NOT a HOME launcher): Realme's launcher stays the default.
 * Every exit path asks for confirmation first.
 *
 * Visual language borrowed from the user's Metro Tiles launcher
 * (gamaxy phone/custom/metrotiles): Windows 8 Start palette, glossy gradient
 * tiles, 2x2 clock tile, press-scale animation, snapping pages, dark gradient.
 */
public class MainActivity extends Activity {

    public static final String ACTION_EXIT = "com.carmode.pad.ACTION_EXIT";

    // Windows 8 "Start" palette (same as Metro Tiles)
    private static final int[] PALETTE = {
        0xFF00ABA9, 0xFF2D89EF, 0xFF2B5797, 0xFFE3A21A, 0xFFDA532C,
        0xFFEE1111, 0xFFB91D47, 0xFF7E3878, 0xFF603CBA, 0xFF00A300,
        0xFF1E7145, 0xFF9F00A7, 0xFFFF0097, 0xFF99B433, 0xFF006AC1,
        0xFF5A5A5A
    };

    // First-page wide 2x1 tiles, in this order
    private static final String[] QUICK = {
        "com.google.android.youtube",
        "com.google.android.apps.youtube.music",
        "com.google.android.apps.maps"
    };

    // Everything else that is useful in the car (the rest is left out of Car Mode)
    private static final String[] ALLOWED = {
        "com.mediatek.camera",
        "com.android.contacts",
        "com.google.android.contacts",
        "com.google.android.apps.nbu.files",
        "com.google.android.apps.photosgo",
        "org.jellyfin.mobile",
        "in.startv.hotstar",
        "com.android.vending",
        "com.android.settings",
        "com.hg.townsmen7",
        "org.videolan.vlc"
    };

    private SnappingScrollView hsv;
    private LinearLayout pagesBox;
    private int pageW, pageH, pad, gap, cell, cols, rows, barH, topBarH, padX, padY, builtH;
    private View[] dots;
    private TextView prevArrow, nextArrow, topStatus, topTime, lowWarn, topWordmark, recentChip;
    private String recentPkg, recentLabel;
    private SharedPreferences prefs;
    private String pendingSplitPkg;
    private final Shizuku.OnRequestPermissionResultListener shizukuPermListener =
            new Shizuku.OnRequestPermissionResultListener() {
                public void onRequestPermissionResult(int requestCode, int grantResult) {
                    if (requestCode == ShizukuShell.REQ_PERMISSION
                            && grantResult == PackageManager.PERMISSION_GRANTED
                            && pendingSplitPkg != null) {
                        String p = pendingSplitPkg;
                        pendingSplitPkg = null;
                        launchSplit(p);
                    }
                }
            };
    private int currentPage = 0, pageCount = 1;
    private BroadcastReceiver exitReceiver, battRx;
    private FrameLayout splitPanel;
    private final Handler statusHandler = new Handler(Looper.getMainLooper());
    private final Handler timeHandler = new Handler(Looper.getMainLooper());
    private BluetoothAdapter mainBt;
    private BluetoothA2dp mainA2dp;
    private BluetoothHeadset mainHset;
    private WifiManager wifiMgr;
    private BatteryIconView battIcon;
    private TextView battPct;
    private BatteryTile batteryTile;
    private BatteryIconView bigBattIcon;
    private TextView bigBattPct, bigBattState;
    private int battLevelV = 100;
    private boolean battChargingV = false;
    private boolean battFullV = false;
    private float d;

    // Bluetooth panel
    private ScrollView btScroll;
    private FrameLayout btPanel;
    private LinearLayout btListBox;
    private TextView btStatus, btToggle;
    private BluetoothAdapter btAdapter;
    private final List<BluetoothDevice> btDiscovered = new ArrayList<>();
    private static final int REQ_LOC = 77;
    private boolean btAutoScanDone = false;

    static class AppEntry {
        String pkg, label;
        Intent launch;
        Bitmap icon;
        int color;
    }

    static class TileSpec {
        int x, y, w, h;
        int kind;       // 0 = app, 3 = split shortcut, 4 = battery tile
        AppEntry app;
        AppEntry app2;  // split shortcut: the media app (icon + name)
        String label;   // split shortcut text
        String firstPkg;// split shortcut: app launched first (Maps always second)
        int color;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        d = getResources().getDisplayMetrics().density;
        prefs = getSharedPreferences("carmode", MODE_PRIVATE);
        recentPkg = prefs.getString("recent_pkg", null);
        recentLabel = prefs.getString("recent_label", null);
        barH = dp(74);
        topBarH = dp(54);

        // use the CURRENT window size (works full screen and if the window is ever in a split pane)
        int wPx, hPx;
        try {
            android.graphics.Rect wb = getWindowManager().getCurrentWindowMetrics().getBounds();
            wPx = wb.width();
            hPx = wb.height();
        } catch (Throwable t) {
            DisplayMetrics dm = new DisplayMetrics();
            getWindowManager().getDefaultDisplay().getRealMetrics(dm);
            wPx = dm.widthPixels;
            hPx = dm.heightPixels;
        }
        // width from the activity's own window configuration (correct both full screen and in a split pane)
        int cfgW = Math.round(getResources().getConfiguration().screenWidthDp * d);
        if (cfgW > 0) wPx = cfgW;
        pageW = wPx;
        builtH = hPx;
        pageH = hPx - barH - topBarH;

        pad = dp(14);
        gap = dp(9);
        cols = Math.max(2, Math.min(6, Math.round((pageW / d) / 215f)));
        int cellW = (pageW - 2 * pad - (cols - 1) * gap) / cols;
        int rowsGuess = Math.max(2, Math.round((pageH - 2 * pad + gap) / (float) (cellW + gap)));
        cell = Math.min(cellW, (pageH - 2 * pad - (rowsGuess - 1) * gap) / rowsGuess);
        rows = Math.max(2, (pageH - 2 * pad + gap) / (cell + gap));
        padX = (pageW - (cols * cell + (cols - 1) * gap)) / 2;
        padY = (pageH - (rows * cell + (rows - 1) * gap)) / 2;

        getWindow().setStatusBarColor(0xFF0B0D10);
        getWindow().setNavigationBarColor(0xFF0B0D10);
        goImmersive();

        FrameLayout root = new FrameLayout(this);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF191D24, 0xFF0B0D10}));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);

        // ---- custom top bar: time (low priority) + status + BIG battery (high priority) ----
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(22), 0, dp(22), 0);

        topWordmark = new TextView(this);
        topWordmark.setText("CAR MODE");
        topWordmark.setTextColor(0x99FFFFFF);
        topWordmark.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        topWordmark.setLetterSpacing(0.25f);
        topWordmark.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        topBar.addView(topWordmark, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        topTime = new TextView(this);
        topTime.setTextColor(0xB3FFFFFF);
        topTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        topTime.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams ttmlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ttmlp.leftMargin = dp(14);
        topBar.addView(topTime, ttmlp);

        // "recent / now playing" chip: one tap brings back the last app (e.g. YouTube still playing)
        recentChip = new TextView(this);
        recentChip.setTextColor(0xFFFFFFFF);
        recentChip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        recentChip.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        recentChip.setSingleLine(true);
        recentChip.setEllipsize(TextUtils.TruncateAt.END);
        recentChip.setPadding(dp(12), dp(6), dp(12), dp(6));
        recentChip.setBackground(Ui.pill(0xFF2B5797, dp(15), 0x44FFFFFF));
        LinearLayout.LayoutParams rclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rclp.leftMargin = dp(14);
        topBar.addView(recentChip, rclp);
        recentChip.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { resumeRecent(); }
        });
        updateRecentChip();

        // low-battery alert (only visible when battery is low and not charging)
        lowWarn = new TextView(this);
        lowWarn.setTextColor(0xFFFFFFFF);
        lowWarn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        lowWarn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        lowWarn.setLetterSpacing(0.05f);
        lowWarn.setPadding(dp(12), dp(6), dp(12), dp(6));
        LinearLayout.LayoutParams lwlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lwlp.leftMargin = dp(14);
        topBar.addView(lowWarn, lwlp);
        lowWarn.setVisibility(View.GONE);

        View topSpacer = new View(this);
        topBar.addView(topSpacer, new LinearLayout.LayoutParams(0, 1, 1f));

        topStatus = new TextView(this);
        topStatus.setTextColor(0xCCFFFFFF);
        topStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        topStatus.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        topStatus.setSingleLine(true);
        topStatus.setEllipsize(TextUtils.TruncateAt.END);
        topStatus.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        topStatus.setText("Wi-Fi \u2014   \u00B7   BT off");
        LinearLayout.LayoutParams tslp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tslp.leftMargin = dp(14);
        tslp.rightMargin = dp(12);
        topBar.addView(topStatus, tslp);

        battIcon = new BatteryIconView(this);
        topBar.addView(battIcon, new LinearLayout.LayoutParams(dp(60), dp(31)));

        battPct = new TextView(this);
        battPct.setTextColor(0xFFFFFFFF);
        battPct.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        battPct.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        battPct.setText("--%");
        LinearLayout.LayoutParams bplp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bplp.leftMargin = dp(8);
        topBar.addView(battPct, bplp);

        content.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, topBarH));

        pagesBox = new LinearLayout(this);
        pagesBox.setOrientation(LinearLayout.HORIZONTAL);

        hsv = new SnappingScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hsv.setFillViewport(true);
        hsv.addView(pagesBox, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        content.addView(hsv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        buildPages();

        // ---- bottom control bar (same buttons & look as the floating Car Bar) ----
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), 0, dp(16), dp(8));

        LinearLayout dotsBox = new LinearLayout(this);
        dotsBox.setOrientation(LinearLayout.HORIZONTAL);
        dotsBox.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        pageCount = pagesBox.getChildCount();
        if (pageCount > 1) {
            dots = new View[pageCount];
            for (int i = 0; i < pageCount; i++) {
                View dot = new View(this);
                GradientDrawable g = new GradientDrawable();
                g.setShape(GradientDrawable.OVAL);
                g.setColor(0xFFFFFFFF);
                dot.setBackground(g);
                dot.setAlpha(i == 0 ? 1f : 0.3f);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(10), dp(10));
                dlp.leftMargin = dp(6);
                dlp.rightMargin = dp(6);
                dotsBox.addView(dot, dlp);
                dots[i] = dot;
            }
        }
        bar.addView(dotsBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        bar.addView(barButton("BACK", 0xFF5A5A5A, 88, new View.OnClickListener() {
            public void onClick(View v) { doBack(); }
        }));
        bar.addView(barButton("GRID", 0xFF2D89EF, 88, new View.OnClickListener() {
            public void onClick(View v) { hsv.snapToPage(0, true); }
        }));
        bar.addView(barButton("SPLIT", 0xFFE3A21A, 96, new View.OnClickListener() {
            public void onClick(View v) { showSplitPanel(); }
        }));
        bar.addView(barButton("WI-FI", 0xFF00A300, 92, new View.OnClickListener() {
            public void onClick(View v) { openWifiPanel(); }
        }));
        bar.addView(barButton("BT", 0xFF00ABA9, 68, new View.OnClickListener() {
            public void onClick(View v) { openBtPanel(); }
        }));
        bar.addView(barButton("NORMAL HOME", 0xFF2B5797, 124, new View.OnClickListener() {
            public void onClick(View v) { askNormalHome(); }
        }));
        bar.addView(barButton("EXIT", 0xFFB91D47, 88, new View.OnClickListener() {
            public void onClick(View v) { askExit(); }
        }));

        content.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, barH));
        root.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- page arrows (previous / next page) ----
        prevArrow = navArrow("\u2039", Gravity.START);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(64), dp(64),
                Gravity.START | Gravity.CENTER_VERTICAL);
        plp.leftMargin = dp(4);
        plp.bottomMargin = barH;
        root.addView(prevArrow, plp);
        prevArrow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (currentPage > 0) hsv.snapToPage(currentPage - 1, true);
            }
        });

        nextArrow = navArrow("\u203A", Gravity.END);
        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(dp(64), dp(64),
                Gravity.END | Gravity.CENTER_VERTICAL);
        nlp.rightMargin = dp(4);
        nlp.bottomMargin = barH;
        root.addView(nextArrow, nlp);
        nextArrow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (currentPage < pageCount - 1) hsv.snapToPage(currentPage + 1, true);
            }
        });

        hsv.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            public void onScrollChange(View v, int sx, int sy, int osx, int osy) {
                updatePageUi(sx);
            }
        });

        buildBtPanel(root);
        buildSplitPanel(root);
        setContentView(root);
        updatePageUi(0);

        // true width detection: whenever the view is laid out narrower than the real display
        // (i.e. squeezed into a split pane), ask the watcher to restore full screen
        final View layRoot = root;
        root.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int orr, int ob) {
                int w = r - l;
                if (w <= 0) return;
                int full;
                try {
                    DisplayMetrics rdm = new DisplayMetrics();
                    getWindowManager().getDefaultDisplay().getRealMetrics(rdm);
                    full = rdm.widthPixels;
                } catch (Throwable t2) {
                    full = getResources().getDisplayMetrics().widthPixels;
                }
                if (w < full - 40) {
                    CarAccessibilityService.notifyPaneDetected();
                } else {
                    CarAccessibilityService.notifyLauncherActive();
                }
            }
        });

        btAdapter = BluetoothAdapter.getDefaultAdapter();
        IntentFilter bf = new IntentFilter();
        bf.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        bf.addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED);
        bf.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        bf.addAction(BluetoothDevice.ACTION_FOUND);
        bf.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        registerReceiver(btRx, bf);

        if (getIntent() != null && "bt".equals(getIntent().getStringExtra("open_panel"))) {
            openBtPanel();
        }

        exitReceiver = new BroadcastReceiver() {
            public void onReceive(Context c, Intent i) {
                if (ACTION_EXIT.equals(i.getAction())) {
                    finish();
                }
            }
        };
        registerReceiver(exitReceiver, new IntentFilter(ACTION_EXIT));
        try { Shizuku.addRequestPermissionResultListener(shizukuPermListener); } catch (Throwable t) { /* ignore */ }

        initTopStatus();

        hsv.post(new Runnable() {
            public void run() { hsv.snapToPage(0, false); }
        });
    }

    private void updatePageUi(int scrollX) {
        int p = 0;
        if (pageCount > 1) {
            p = Math.max(0, Math.min(pageCount - 1, Math.round(scrollX / (float) pageW)));
        }
        currentPage = p;
        if (dots != null) {
            for (int i = 0; i < dots.length; i++) dots[i].setAlpha(i == p ? 1f : 0.3f);
        }
        if (prevArrow != null) {
            boolean on = p > 0;
            prevArrow.setAlpha(on ? 1f : 0.22f);
            prevArrow.setClickable(on);
        }
        if (nextArrow != null) {
            boolean on = p < pageCount - 1;
            nextArrow.setAlpha(on ? 1f : 0.22f);
            nextArrow.setClickable(on);
        }
    }

    // ------------------------------------------------------------------ sizes

    private int dp(int v) { return Math.round(v * d); }

    private int getStatusBarHeight() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : dp(24);
    }

    private int getNavBarHeight() {
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : dp(48);
    }

    // ------------------------------------------------------------------ apps

    private List<AppEntry> loadApps() {
        Set<String> allowed = new HashSet<>();
        Collections.addAll(allowed, QUICK);
        Collections.addAll(allowed, ALLOWED);

        List<AppEntry> list = new ArrayList<>();
        Intent main = new Intent(Intent.ACTION_MAIN, null);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> ris = getPackageManager().queryIntentActivities(main, 0);
        int iconPx = Math.max(dp(48), Math.round(cell * 0.42f));
        for (ResolveInfo ri : ris) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (!allowed.contains(pkg)) continue;
            AppEntry e = new AppEntry();
            e.pkg = pkg;
            e.label = ri.loadLabel(getPackageManager()).toString().trim();
            if (TextUtils.isEmpty(e.label)) e.label = e.pkg;
            e.launch = new Intent(Intent.ACTION_MAIN);
            e.launch.addCategory(Intent.CATEGORY_LAUNCHER);
            e.launch.setClassName(pkg, ri.activityInfo.name);
            e.color = PALETTE[Math.abs(e.pkg.hashCode()) % PALETTE.length];
            try {
                Drawable dr = ri.loadIcon(getPackageManager());
                e.icon = toBitmap(dr, iconPx);
            } catch (Throwable t) { e.icon = null; }
            list.add(e);
        }
        Collections.sort(list, new Comparator<AppEntry>() {
            public int compare(AppEntry a, AppEntry b) {
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        return list;
    }

    private static Bitmap toBitmap(Drawable dr, int size) {
        if (dr == null) return null;
        try {
            Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            dr.setBounds(0, 0, size, size);
            dr.draw(c);
            return b;
        } catch (Throwable t) { return null; }
    }

    // ----------------------------------------------------------------- pages

    private void buildPages() {
        List<AppEntry> apps = loadApps();
        Map<String, AppEntry> byPkg = new HashMap<>();
        for (AppEntry e : apps) byPkg.put(e.pkg, e);

        AppEntry mapsE = byPkg.get("com.google.android.apps.maps");
        AppEntry ytE = byPkg.get("com.google.android.youtube");
        AppEntry ytmE = byPkg.get("com.google.android.apps.youtube.music");

        List<AppEntry> quick = new ArrayList<>();
        for (String q : QUICK) {
            AppEntry e = byPkg.remove(q);
            if (e != null) quick.add(e);
        }
        List<AppEntry> rest = new ArrayList<>(byPkg.values());
        Collections.sort(rest, new Comparator<AppEntry>() {
            public int compare(AppEntry a, AppEntry b) {
                return a.label.compareToIgnoreCase(b.label);
            }
        });

        List<List<TileSpec>> pages = new ArrayList<>();
        boolean[][] occ = new boolean[rows][cols];
        List<TileSpec> cur = new ArrayList<>();

        // big 2x2 tiles for the three most useful apps (YouTube, YouTube Music, Maps)
        for (AppEntry e : quick) {
            int[] pos = findFree(occ, 2, 2);
            int tw = 2, th = 2;
            if (pos == null) {
                pos = findFree(occ, 2, 1);
                th = 1;
            }
            if (pos == null) {
                pages.add(cur);
                cur = new ArrayList<>();
                occ = new boolean[rows][cols];
                tw = Math.min(2, cols);
                th = rows >= 2 ? 2 : 1;
                pos = findFree(occ, tw, th);
            }
            if (pos == null) continue;
            TileSpec t = new TileSpec();
            t.x = pos[0]; t.y = pos[1]; t.w = tw; t.h = th; t.app = e;
            cur.add(t);
            mark(occ, t);
        }

        // one-tap Split View shortcuts fill the rest of the first page
        placeSplitTile(occ, cur, mapsE, ytE, "MAPS + YOUTUBE",
                "com.google.android.youtube", 0xFF2D89EF);
        placeSplitTile(occ, cur, mapsE, ytmE, "MAPS + YT MUSIC",
                "com.google.android.apps.youtube.music", 0xFFDA532C);

        // big battery tile fills the remaining 2x1 slot on the first page
        int[] bpos = findFree(occ, 2, 1);
        if (bpos != null) {
            TileSpec bt = new TileSpec();
            bt.x = bpos[0]; bt.y = bpos[1]; bt.w = 2; bt.h = 1; bt.kind = 4;
            cur.add(bt);
            mark(occ, bt);
        }

        // every other page holds only the remaining (less-used) apps
        if (!quick.isEmpty() && !rest.isEmpty()) {
            pages.add(cur);
            cur = new ArrayList<>();
            occ = new boolean[rows][cols];
        }

        // everything else as 1x1 tiles
        for (AppEntry e : rest) {
            int[] pos = findFree(occ, 1, 1);
            if (pos == null) {
                pages.add(cur);
                cur = new ArrayList<>();
                occ = new boolean[rows][cols];
                pos = findFree(occ, 1, 1);
            }
            TileSpec t = new TileSpec();
            t.x = pos[0]; t.y = pos[1]; t.w = 1; t.h = 1; t.app = e;
            cur.add(t);
            mark(occ, t);
        }
        if (!cur.isEmpty()) pages.add(cur);

        for (List<TileSpec> pg : pages) {
            PageView pv = new PageView(this, pg);
            pagesBox.addView(pv, new LinearLayout.LayoutParams(pageW, pageH));
        }
    }

    private void placeSplitTile(boolean[][] occ, List<TileSpec> cur, AppEntry appA, AppEntry appB,
                                String label, String firstPkg, int color) {
        if (appA == null || appB == null) return;
        int tw = Math.min(2, cols);
        int[] pos = findFree(occ, tw, 1);
        if (pos == null) return;
        TileSpec t = new TileSpec();
        t.x = pos[0]; t.y = pos[1]; t.w = tw; t.h = 1; t.kind = 3;
        t.app = appA; t.app2 = appB; t.label = label; t.firstPkg = firstPkg; t.color = color;
        cur.add(t);
        mark(occ, t);
    }

    private static void mark(boolean[][] occ, TileSpec t) {
        for (int yy = t.y; yy < t.y + t.h; yy++)
            for (int xx = t.x; xx < t.x + t.w; xx++) occ[yy][xx] = true;
    }

    private int[] findFree(boolean[][] occ, int w, int h) {
        for (int y = 0; y + h <= rows; y++) {
            for (int x = 0; x + w <= cols; x++) {
                boolean ok = true;
                for (int yy = y; yy < y + h && ok; yy++)
                    for (int xx = x; xx < x + w; xx++)
                        if (occ[yy][xx]) { ok = false; break; }
                if (ok) return new int[]{x, y};
            }
        }
        return null;
    }

    // --------------------------------------------------------------- lifecycle

    @Override
    protected void onResume() {
        super.onResume();
        goImmersive();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) goImmersive();
    }

    private void goImmersive() {
        try {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        } catch (Throwable t) { /* ignore */ }
    }

    @Override
    protected void onDestroy() {
        try { unregisterReceiver(btRx); } catch (Throwable t) { /* ignore */ }
        if (exitReceiver != null) {
            try { unregisterReceiver(exitReceiver); } catch (Throwable t) { /* ignore */ }
            exitReceiver = null;
        }
        if (battRx != null) {
            try { unregisterReceiver(battRx); } catch (Throwable t) { /* ignore */ }
            battRx = null;
        }
        statusHandler.removeCallbacksAndMessages(null);
        timeHandler.removeCallbacksAndMessages(null);
        try { Shizuku.removeRequestPermissionResultListener(shizukuPermListener); } catch (Throwable t) { /* ignore */ }
        try {
            if (mainBt != null) {
                if (mainA2dp != null) mainBt.closeProfileProxy(BluetoothProfile.A2DP, mainA2dp);
                if (mainHset != null) mainBt.closeProfileProxy(BluetoothProfile.HEADSET, mainHset);
            }
        } catch (Throwable t) { /* ignore */ }
        mainA2dp = null;
        mainHset = null;
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && "bt".equals(intent.getStringExtra("open_panel"))) {
            openBtPanel();
        } else {
            hideSplitPanel();
            hideBtPanel();
            if (hsv != null) hsv.snapToPage(0, true);
        }
    }

    // --------------------------------------------------------------- actions

    @Override
    public void onBackPressed() {
        if (splitPanelVisible()) {
            hideSplitPanel();
            return;
        }
        if (btPanelVisible()) {
            hideBtPanel();
            return;
        }
        askExit();
    }

    private void askExit() {
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Exit Car Mode?")
                .setMessage("Return to the normal tablet?")
                .setPositiveButton("EXIT", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { finish(); }
                })
                .setNegativeButton("STAY", null)
                .show();
    }

    private void askNormalHome() {
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Exit Car Mode?")
                .setMessage("Go to the normal tablet home screen?")
                .setPositiveButton("EXIT", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { goHome(); }
                })
                .setNegativeButton("STAY", null)
                .show();
    }

    private void doBack() {
        onBackPressed();
    }

    private void openWifiPanel() {
        try {
            startActivity(new Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY));
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
            } catch (Throwable t2) { /* ignore */ }
        }
    }

    private void toggleBluetooth() {
        try {
            BluetoothAdapter ba = BluetoothAdapter.getDefaultAdapter();
            if (ba == null) { openBluetoothSettings(); return; }
            boolean wasOn = ba.isEnabled();
            boolean ok = wasOn ? ba.disable() : ba.enable();
            Toast.makeText(this, ok ? (wasOn ? "Bluetooth off" : "Bluetooth on")
                    : "Open Bluetooth settings", Toast.LENGTH_SHORT).show();
            if (!ok) openBluetoothSettings();
        } catch (Throwable t) {
            openBluetoothSettings();
        }
    }

    private void openBluetoothSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
        } catch (Throwable t) { /* ignore */ }
    }

    private void goHome() {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(home);
        } catch (Throwable t) { /* ignore */ }
        finish();
    }

    private View barButton(String text, int color, int widthDp, View.OnClickListener click) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextColor(0xFFFFFFFF);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setLetterSpacing(0.08f);
        b.setGravity(Gravity.CENTER);
        b.setBackground(tileBackground(color, dp(3)));
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnClickListener(click);
        b.setOnTouchListener(pressAnim());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(widthDp), dp(52));
        lp.leftMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    private TextView navArrow(String glyph, int gravity) {
        TextView t = new TextView(this);
        t.setText(glyph);
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 46);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.setPadding(0, 0, 0, dp(5));
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xCC0B0D10);
        bg.setStroke(dp(1), 0x44FFFFFF);
        t.setBackground(bg);
        t.setClickable(true);
        t.setFocusable(true);
        t.setOnTouchListener(pressAnim());
        return t;
    }

    private View.OnTouchListener pressAnim() {
        return new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent ev) {
                if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                    v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(70).start();
                } else if (ev.getAction() == MotionEvent.ACTION_UP
                        || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(110).start();
                }
                return false;
            }
        };
    }

    // ----------------------------------------------------------- split (Shizuku)

    private void startSplitFlow(String pkg) {
        if (pkg == null) return;
        android.util.Log.d("CarMode", "startSplitFlow " + pkg + " running=" + ShizukuShell.isRunning() + " perm=" + ShizukuShell.hasPermission());
        if (!ShizukuShell.isRunning()) {
            Toast.makeText(this, "Shizuku is not running \u2014 open the Shizuku app and tap Start",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (!ShizukuShell.hasPermission()) {
            pendingSplitPkg = pkg;
            try { ShizukuShell.requestPermission(this); } catch (Throwable t) { /* ignore */ }
            return;
        }
        launchSplit(pkg);
    }

    private void launchSplit(final String pkg) {
        CarAccessibilityService.beginSplitLaunch();
        Toast.makeText(this, "Starting split view\u2026", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            public void run() {
                final String[] r = ShizukuShell.startSplit(pkg);
                runOnUiThread(new Runnable() {
                    public void run() {
                        String out = r.length > 1 && r[1] != null ? r[1].trim() : "";
                        android.util.Log.d("CarMode", "split result code=" + r[0] + " out=[" + out + "]");
                        boolean split = out.endsWith("1");
                        if ("0".equals(r[0]) && split) {
                            CarAccessibilityService.notifySplitStarted();
                        } else {
                            Toast.makeText(MainActivity.this,
                                    "Split failed: " + (out.length() > 80 ? out.substring(out.length() - 80) : out),
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        }).start();
    }

    // ------------------------------------------------------------ recent app

    private void recordRecent(String pkg, String label) {
        if (pkg == null || pkg.equals(getPackageName())) return;
        recentPkg = pkg;
        recentLabel = (label == null || label.trim().isEmpty()) ? pkg : label.trim();
        try {
            if (prefs != null) {
                prefs.edit().putString("recent_pkg", recentPkg)
                        .putString("recent_label", recentLabel).apply();
            }
        } catch (Throwable t) { /* ignore */ }
        updateRecentChip();
    }

    private void updateRecentChip() {
        if (recentChip == null) return;
        if (recentPkg == null || recentPkg.trim().isEmpty()) {
            recentChip.setVisibility(View.GONE);
            return;
        }
        String lbl = recentLabel == null ? recentPkg : recentLabel;
        if (lbl.length() > 12) lbl = lbl.substring(0, 11) + "\u2026";
        recentChip.setText("\u25B6 " + lbl);
        recentChip.setVisibility(View.VISIBLE);
    }

    private void resumeRecent() {
        if (recentPkg == null) return;
        try {
            Intent li = getPackageManager().getLaunchIntentForPackage(recentPkg);
            if (li != null) {
                li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                startActivity(li);
            }
        } catch (Throwable t) { /* ignore */ }
    }

    // ----------------------------------------------------------- top status

    private final Runnable statusTick = new Runnable() {
        public void run() {
            updateTopStatus();
            statusHandler.postDelayed(this, 3000);
        }
    };

    private final BluetoothProfile.ServiceListener mainBtListener = new BluetoothProfile.ServiceListener() {
        public void onServiceConnected(int profile, BluetoothProfile proxy) {
            if (profile == BluetoothProfile.A2DP) mainA2dp = (BluetoothA2dp) proxy;
            else if (profile == BluetoothProfile.HEADSET) mainHset = (BluetoothHeadset) proxy;
            updateTopStatus();
        }
        public void onServiceDisconnected(int profile) {
            if (profile == BluetoothProfile.A2DP) mainA2dp = null;
            else if (profile == BluetoothProfile.HEADSET) mainHset = null;
        }
    };

    private void initTopStatus() {
        battRx = new BroadcastReceiver() {
            public void onReceive(Context c, Intent i) {
                updateBattText(i);
                updateTopStatus();
            }
        };
        registerReceiver(battRx, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        try {
            mainBt = BluetoothAdapter.getDefaultAdapter();
            if (mainBt != null) {
                mainBt.getProfileProxy(this, mainBtListener, BluetoothProfile.A2DP);
                mainBt.getProfileProxy(this, mainBtListener, BluetoothProfile.HEADSET);
            }
        } catch (Throwable t) { /* ignore */ }
        try {
            wifiMgr = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        } catch (Throwable t) { /* ignore */ }
        updateTopStatus();
        statusHandler.postDelayed(statusTick, 3000);
        updateTopTime();
        timeHandler.postDelayed(timeTick, 1000);
    }

    private final Runnable timeTick = new Runnable() {
        public void run() {
            updateTopTime();
            timeHandler.postDelayed(this, 1000);
        }
    };

    private void updateTopTime() {
        if (topTime == null) return;
        String t = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
        if (!TextUtils.equals(t, topTime.getText())) topTime.setText(t);
    }

    private void updateBattText(Intent i) {
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        int plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        if (level < 0 || scale <= 0) return;
        int pct = Math.round(level * 100f / scale);
        boolean full = status == BatteryManager.BATTERY_STATUS_FULL || pct >= 100;
        battFullV = full;
        battChargingV = !full && (status == BatteryManager.BATTERY_STATUS_CHARGING || plugged != 0);
        battLevelV = pct;
        if (battPct != null) battPct.setText(pct + "%");
        if (battIcon != null) battIcon.invalidate();
        if (lowWarn != null) {
            if (!battChargingV && pct <= 15) {
                lowWarn.setText("LOW BATTERY " + pct + "% \u2014 CHARGE");
                GradientDrawable g = new GradientDrawable();
                g.setColor(pct <= 8 ? 0xFFB91D47 : 0xFFE3A21A);
                g.setCornerRadius(dp(14));
                lowWarn.setBackground(g);
                if (lowWarn.getVisibility() != View.VISIBLE) lowWarn.setVisibility(View.VISIBLE);
                if (topWordmark != null) topWordmark.setVisibility(View.GONE);
            } else {
                if (lowWarn.getVisibility() != View.GONE) lowWarn.setVisibility(View.GONE);
                if (topWordmark != null) topWordmark.setVisibility(View.VISIBLE);
            }
        }
        if (batteryTile != null) batteryTile.refresh();
    }

    private void updateTopStatus() {
        if (topStatus == null) return;
        String wifi = "Wi-Fi \u2014";
        try {
            if (wifiMgr != null) {
                if (!wifiMgr.isWifiEnabled()) {
                    wifi = "Wi-Fi off";
                } else {
                    WifiInfo wi = wifiMgr.getConnectionInfo();
                    int rssi = wi != null ? wi.getRssi() : Integer.MIN_VALUE;
                    if (wi != null && wi.getNetworkId() != -1 && rssi < 0 && rssi > -127) {
                        wifi = "Wi-Fi " + WifiManager.calculateSignalLevel(rssi, 100);
                    } else {
                        wifi = "Wi-Fi not connected";
                    }
                }
            }
        } catch (Throwable t) { /* ignore */ }
        String bt = "BT off";
        try {
            if (mainBt != null && mainBt.isEnabled()) {
                bt = "BT: no device";
                String nm = null;
                if (mainA2dp != null) {
                    for (BluetoothDevice dev : mainA2dp.getConnectedDevices()) {
                        if (mainA2dp.getConnectionState(dev) == BluetoothProfile.STATE_CONNECTED) {
                            nm = btName(dev);
                            break;
                        }
                    }
                }
                if (nm == null && mainHset != null) {
                    for (BluetoothDevice dev : mainHset.getConnectedDevices()) {
                        if (mainHset.getConnectionState(dev) == BluetoothProfile.STATE_CONNECTED) {
                            nm = btName(dev);
                            break;
                        }
                    }
                }
                if (nm != null) bt = "BT: " + nm;
            }
        } catch (Throwable t) { /* ignore */ }
        String line = wifi + "   \u00B7   " + bt;
        if (!TextUtils.equals(line, topStatus.getText())) topStatus.setText(line);
    }

    private String btName(BluetoothDevice dev) {
        String nm = null;
        try { nm = dev.getName(); } catch (Throwable t) { /* ignore */ }
        if (TextUtils.isEmpty(nm)) nm = "device";
        if (nm.length() > 16) nm = nm.substring(0, 15) + "\u2026";
        return nm;
    }

    // ------------------------------------------------------------ split panel

    private void buildSplitPanel(FrameLayout root) {
        splitPanel = new FrameLayout(this);
        splitPanel.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF191D24, 0xFF0B0D10}));
        splitPanel.setClickable(true);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setPadding(dp(32), dp(24), dp(32), dp(24));

        TextView title = new TextView(this);
        title.setText("SPLIT VIEW");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 34);
        title.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        title.setLetterSpacing(0.22f);
        title.setGravity(Gravity.CENTER);
        col.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Two apps side by side \u2014 pick a combination");
        sub.setTextColor(0xFF8FA3BA);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(4);
        slp.bottomMargin = dp(26);
        col.addView(sub, slp);

        col.addView(splitChoice("GOOGLE MAPS  +  YOUTUBE", 0xFF2D89EF, ShizukuShell.PKG_YT));
        col.addView(splitChoice("GOOGLE MAPS  +  YOUTUBE MUSIC", 0xFFDA532C, ShizukuShell.PKG_YTM));
        col.addView(singleChoice("OPEN YOUTUBE ONLY", 0xFF603CBA, ShizukuShell.PKG_YT));
        col.addView(singleChoice("OPEN YOUTUBE MUSIC ONLY", 0xFFB91D47, ShizukuShell.PKG_YTM));
        col.addView(splitChoice("CANCEL", 0xFF5A5A5A, null));

        splitPanel.addView(col, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        lp.bottomMargin = barH;
        root.addView(splitPanel, lp);
        splitPanel.setVisibility(View.GONE);
    }

    private TextView splitChoice(String text, int color, final String firstPkg) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextColor(0xFFFFFFFF);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setLetterSpacing(0.08f);
        b.setGravity(Gravity.CENTER);
        b.setBackground(tileBackground(color, dp(4)));
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnTouchListener(pressAnim());
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (firstPkg == null) {
                    hideSplitPanel();
                    return;
                }
                hideSplitPanel();
                startSplitFlow(firstPkg);
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(520), dp(68));
        lp.leftMargin = dp(0);
        lp.topMargin = dp(9);
        lp.bottomMargin = dp(9);
        b.setLayoutParams(lp);
        return b;
    }

    private TextView singleChoice(String text, int color, final String pkg) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextColor(0xFFFFFFFF);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setLetterSpacing(0.08f);
        b.setGravity(Gravity.CENTER);
        b.setBackground(tileBackground(color, dp(4)));
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnTouchListener(pressAnim());
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                hideSplitPanel();
                recordRecent(pkg, ShizukuShell.PKG_YTM.equals(pkg) ? "YouTube Music" : "YouTube");
                try {
                    Intent li = getPackageManager().getLaunchIntentForPackage(pkg);
                    if (li != null) startActivity(li);   // same task: Back returns to Car Mode
                } catch (Throwable t) { /* ignore */ }
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(520), dp(68));
        lp.topMargin = dp(9);
        lp.bottomMargin = dp(9);
        b.setLayoutParams(lp);
        return b;
    }

    private boolean splitPanelVisible() {
        return splitPanel != null && splitPanel.getVisibility() == View.VISIBLE;
    }

    private void showSplitPanel() {
        if (splitPanel == null) return;
        hideBtPanel();
        splitPanel.setVisibility(View.VISIBLE);
    }

    private void hideSplitPanel() {
        if (splitPanel != null && splitPanel.getVisibility() == View.VISIBLE) {
            splitPanel.setVisibility(View.GONE);
        }
    }

    // ---------------------------------------------------------- bluetooth panel

    private void buildBtPanel(FrameLayout root) {
        btPanel = new FrameLayout(this);
        btPanel.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF191D24, 0xFF0B0D10}));
        btPanel.setClickable(true);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(28), dp(18), dp(28), dp(10));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText("BLUETOOTH");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        title.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        title.setLetterSpacing(0.06f);
        titles.addView(title);
        btStatus = new TextView(this);
        btStatus.setTextColor(0xFF8FA3BA);
        btStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        titles.addView(btStatus);
        head.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        btToggle = new TextView(this);
        btToggle.setTextColor(0xFFFFFFFF);
        btToggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        btToggle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        btToggle.setLetterSpacing(0.06f);
        btToggle.setGravity(Gravity.CENTER);
        btToggle.setClickable(true);
        btToggle.setFocusable(true);
        btToggle.setOnTouchListener(pressAnim());
        btToggle.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { toggleBtPower(); }
        });
        head.addView(btToggle, new LinearLayout.LayoutParams(dp(230), dp(58)));
        col.addView(head);

        ScrollView sv = new ScrollView(this);
        btScroll = sv;
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        btListBox = new LinearLayout(this);
        btListBox.setOrientation(LinearLayout.VERTICAL);
        btListBox.setPadding(0, dp(10), 0, dp(10));
        sv.addView(btListBox, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(sv);

        btPanel.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        lp.bottomMargin = barH;
        root.addView(btPanel, lp);
        btPanel.setVisibility(View.GONE);
    }

    private boolean btPanelVisible() {
        return btPanel != null && btPanel.getVisibility() == View.VISIBLE;
    }

    private void openBtPanel() {
        if (btPanel == null) return;
        btPanel.setVisibility(View.VISIBLE);
        refreshBt();
        if (btScroll != null) btScroll.post(new Runnable() {
            public void run() { btScroll.scrollTo(0, 0); }
        });
    }

    private void hideBtPanel() {
        if (btPanel == null) return;
        if (btPanel.getVisibility() == View.VISIBLE) {
            btPanel.setVisibility(View.GONE);
            stopBtScan();
            btAutoScanDone = false;
        }
    }

    private void toggleBtPower() {
        if (btAdapter == null) return;
        try {
            if (btAdapter.isEnabled()) {
                try { if (btAdapter.isDiscovering()) btAdapter.cancelDiscovery(); } catch (Throwable t) { /* ignore */ }
                btAdapter.disable();
            } else {
                btAdapter.enable();
            }
        } catch (Throwable t) {
            openBluetoothSettings();
        }
    }

    private void ensureLocationThenScan() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, REQ_LOC);
            return;
        }
        startBtScan();
    }

    private void startBtScan() {
        if (btAdapter == null) return;
        try {
            if (!btAdapter.isEnabled()) return;
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, REQ_LOC);
                return;
            }
            if (btAdapter.isDiscovering()) btAdapter.cancelDiscovery();
            btDiscovered.clear();
            btAdapter.startDiscovery();
        } catch (Throwable t) { /* ignore */ }
        if (btPanel != null) btPanel.postDelayed(new Runnable() {
            public void run() { refreshBt(); }
        }, 300);
    }

    private void stopBtScan() {
        if (btAdapter == null) return;
        try { if (btAdapter.isDiscovering()) btAdapter.cancelDiscovery(); } catch (Throwable t) { /* ignore */ }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_LOC) {
            if (grantResults != null && grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startBtScan();
            } else {
                Toast.makeText(this, "Allow Location to let Car Mode find Bluetooth devices",
                        Toast.LENGTH_LONG).show();
            }
            refreshBt();
        }
    }

    private void refreshBt() {
        if (btListBox == null || btAdapter == null) return;
        btListBox.removeAllViews();
        boolean on = false, scanning = false;
        try {
            on = btAdapter.isEnabled();
            scanning = on && btAdapter.isDiscovering();
        } catch (Throwable t) { /* ignore */ }

        btToggle.setText(on ? "BLUETOOTH ON" : "BLUETOOTH OFF");
        btToggle.setBackground(tileBackground(on ? 0xFF2D89EF : 0xFF5A5A5A, dp(3)));
        btStatus.setText(on ? (scanning ? "On  ·  scanning for devices…" : "On  ·  tap a device to pair")
                : "Off  ·  tap to turn on");

        // panel opened while Bluetooth was off: switch it on automatically
        if (btPanelVisible() && !on && !btAutoScanDone) toggleBtPower();

        btListBox.addView(sectionLabel("PAIRED DEVICES", 0xFFE3A21A));
        Set<BluetoothDevice> bonded = null;
        if (on) {
            try { bonded = btAdapter.getBondedDevices(); } catch (Throwable t) { /* ignore */ }
        }
        if (bonded == null || bonded.isEmpty()) {
            btListBox.addView(hintLabel("No paired devices yet."));
        } else {
            for (BluetoothDevice dev : bonded) btListBox.addView(btRow(dev, true));
        }

        btListBox.addView(sectionLabel("NEARBY DEVICES", 0xFF00ABA9));

        final boolean wasScanning = scanning;
        TextView scanBtn = bigTile(scanning ? "STOP SCAN" : "SCAN FOR DEVICES",
                scanning ? 0xFF5A5A5A : 0xFF00A300, 58, 15);
        scanBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (wasScanning) stopBtScan(); else ensureLocationThenScan();
                if (btPanel != null) btPanel.postDelayed(new Runnable() {
                    public void run() { refreshBt(); }
                }, 300);
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(58));
        slp.topMargin = dp(4);
        slp.bottomMargin = dp(10);
        btListBox.addView(scanBtn, slp);

        boolean any = false;
        if (on) {
            for (BluetoothDevice dev : btDiscovered) {
                int bond = BluetoothDevice.BOND_NONE;
                try { bond = dev.getBondState(); } catch (Throwable t) { /* ignore */ }
                if (bond == BluetoothDevice.BOND_BONDED) continue;
                btListBox.addView(btRow(dev, false));
                any = true;
            }
        }
        if (!any) {
            btListBox.addView(hintLabel(!on ? "Turn Bluetooth on to scan."
                    : (scanning ? "Scanning… nearby devices appear here."
                    : "Tap SCAN to find your car audio, headset or phone.")));
        }

        // first time the panel is shown with Bluetooth on: scan automatically
        if (btPanelVisible() && on && !btAutoScanDone) {
            btAutoScanDone = true;
            if (!scanning) {
                if (btPanel != null) btPanel.postDelayed(new Runnable() {
                    public void run() { if (btPanelVisible()) ensureLocationThenScan(); }
                }, 800);
            }
        }
        if (btScroll != null) btScroll.post(new Runnable() {
            public void run() { btScroll.scrollTo(0, 0); }
        });
    }

    private View btRow(final BluetoothDevice dev, final boolean paired) {
        String name = null;
        try { name = dev.getName(); } catch (Throwable t) { /* ignore */ }
        if (TextUtils.isEmpty(name)) name = dev.getAddress();
        final String label = name;

        int bond = BluetoothDevice.BOND_NONE;
        try { bond = dev.getBondState(); } catch (Throwable t) { /* ignore */ }

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(tileBackground(paired ? 0xFF232C3A : 0xFF2B5797, dp(4)));
        row.setPadding(dp(20), dp(14), dp(20), dp(14));
        row.setMinimumHeight(dp(66));
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnTouchListener(pressAnim());

        TextView n = new TextView(this);
        n.setText(label);
        n.setTextColor(0xFFFFFFFF);
        n.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        n.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(n, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView st = new TextView(this);
        String stateText;
        int stateColor;
        if (bond == BluetoothDevice.BOND_BONDING) { stateText = "Pairing…"; stateColor = 0xFFE3A21A; }
        else if (bond == BluetoothDevice.BOND_BONDED) { stateText = "Paired"; stateColor = 0xFF9AD0A0; }
        else { stateText = "Tap to pair"; stateColor = 0xCCFFFFFF; }
        st.setText(stateText);
        st.setTextColor(stateColor);
        st.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        st.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        row.addView(st);

        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (paired) {
                    Toast.makeText(MainActivity.this, label + " is already paired — it connects automatically",
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                try {
                    if (dev.getBondState() == BluetoothDevice.BOND_BONDED) { refreshBt(); return; }
                    boolean ok = dev.createBond();
                    Toast.makeText(MainActivity.this,
                            ok ? "Pairing " + label + "… (confirm on the device if asked)" : "Could not start pairing",
                            Toast.LENGTH_SHORT).show();
                } catch (Throwable t) {
                    Toast.makeText(MainActivity.this, "Could not start pairing", Toast.LENGTH_SHORT).show();
                }
                if (btPanel != null) btPanel.postDelayed(new Runnable() {
                    public void run() { refreshBt(); }
                }, 600);
            }
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        row.setLayoutParams(lp);
        return row;
    }

    private TextView sectionLabel(String text, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setLetterSpacing(0.14f);
        t.setPadding(dp(4), dp(14), 0, dp(8));
        return t;
    }

    private TextView hintLabel(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(0xFF8FA3BA);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setPadding(dp(4), dp(4), 0, dp(8));
        return t;
    }

    private TextView bigTile(String text, int color, int heightDp, float sp) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextColor(0xFFFFFFFF);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setLetterSpacing(0.08f);
        b.setGravity(Gravity.CENTER);
        b.setBackground(tileBackground(color, dp(3)));
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnTouchListener(pressAnim());
        b.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)));
        return b;
    }

    private final BroadcastReceiver btRx = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
            if (i == null || i.getAction() == null) return;
            String a = i.getAction();
            if (BluetoothDevice.ACTION_FOUND.equals(a)) {
                BluetoothDevice dev = null;
                try { dev = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE); } catch (Throwable t) { /* ignore */ }
                if (dev != null) {
                    String nm = null;
                    try { nm = dev.getName(); } catch (Throwable t) { /* ignore */ }
                    if (nm == null || nm.trim().isEmpty()) return;   // skip anonymous BLE beacons
                    String addr = dev.getAddress();
                    boolean seen = false;
                    for (BluetoothDevice d : btDiscovered) {
                        if (addr != null && addr.equals(d.getAddress())) { seen = true; break; }
                    }
                    if (!seen) btDiscovered.add(dev);
                }
            } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(a)) {
                BluetoothDevice dev = null;
                try { dev = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE); } catch (Throwable t) { /* ignore */ }
                int st = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1);
                if (dev != null && st == BluetoothDevice.BOND_BONDED) {
                    String nm = null;
                    try { nm = dev.getName(); } catch (Throwable t) { /* ignore */ }
                    if (TextUtils.isEmpty(nm)) nm = dev.getAddress();
                    Toast.makeText(MainActivity.this, nm + " paired", Toast.LENGTH_SHORT).show();
                }
            }
            if (btPanelVisible()) refreshBt();
        }
    };

    // ------------------------------------------------------------- page view

    class PageView extends ViewGroup {
        private final List<TileSpec> tiles;

        PageView(Activity ctx, List<TileSpec> tiles) {
            super(ctx);
            this.tiles = tiles;
            setClipChildren(false);
            for (TileSpec t : tiles) {
                View v;
                if (t.kind == 3) v = new SplitTile(ctx, t);
                else if (t.kind == 4) v = new BatteryTile(ctx);
                else v = new TileView(ctx, t.app, t.w);
                addView(v);
            }
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            setMeasuredDimension(pageW, pageH);
            for (int i = 0; i < getChildCount(); i++) {
                TileSpec t = tiles.get(i);
                int w = t.w * cell + (t.w - 1) * gap;
                int h = t.h * cell + (t.h - 1) * gap;
                getChildAt(i).measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
            }
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            for (int i = 0; i < getChildCount(); i++) {
                TileSpec s = tiles.get(i);
                int x = padX + s.x * (cell + gap);
                int y = padY + s.y * (cell + gap);
                int w = s.w * cell + (s.w - 1) * gap;
                int h = s.h * cell + (s.h - 1) * gap;
                getChildAt(i).layout(x, y, x + w, y + h);
            }
        }
    }

    // ------------------------------------------------- gloss (Metro Tiles)

    static Drawable tileBackground(int base, float cornerPx) {
        return Ui.tile(base, cornerPx);
    }

    static int lighten(int c, float f) { return Ui.lighten(c, f); }

    static int darken(int c, float f) { return Ui.darken(c, f); }

    // -------------------------------------------------------------- app tile

    class TileView extends FrameLayout {
        TileView(Activity ctx, final AppEntry e, int span) {
            super(ctx);
            setBackground(tileBackground(e.color, dp(3)));
            setClickable(true);
            setFocusable(true);

            if (e.icon != null) {
                ImageView iv = new ImageView(ctx);
                iv.setImageBitmap(e.icon);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                int isz = Math.round(cell * (span >= 2 ? 0.55f : 0.42f));
                addView(iv, new LayoutParams(isz, isz, Gravity.CENTER));
            }

            TextView tv = new TextView(ctx);
            tv.setText(e.label);
            tv.setTextColor(0xFFFFFFFF);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, span >= 2 ? 17 : 14);
            tv.setMaxLines(2);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setShadowLayer(2f, 0f, 1f, 0x66000000);
            int lp = dp(9);
            LayoutParams tlp = new LayoutParams(LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
            tlp.setMargins(lp, 0, lp, lp);
            addView(tv, tlp);

            setOnClickListener(new OnClickListener() {
                public void onClick(View v) {
                    recordRecent(e.pkg, e.label);
                    try {
                        v.getContext().startActivity(e.launch);
                    } catch (Throwable t) { /* ignore */ }
                }
            });
            setOnTouchListener(pressAnim());
        }
    }

    // ------------------------------------------------------------ split tile

    class SplitTile extends FrameLayout {
        SplitTile(Activity ctx, final TileSpec t) {
            super(ctx);
            setBackground(tileBackground(t.color, dp(3)));
            setClickable(true);
            setFocusable(true);

            int isz = Math.round(cell * 0.34f);
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER);

            ImageView a = new ImageView(ctx);
            if (t.app.icon != null) a.setImageBitmap(t.app.icon);
            a.setScaleType(ImageView.ScaleType.FIT_CENTER);
            row.addView(a, new LinearLayout.LayoutParams(isz, isz));

            TextView plus = new TextView(ctx);
            plus.setText("+");
            plus.setTextColor(0xE6FFFFFF);
            plus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
            plus.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            plp.leftMargin = dp(10);
            plp.rightMargin = dp(10);
            row.addView(plus, plp);

            ImageView b = new ImageView(ctx);
            if (t.app2.icon != null) b.setImageBitmap(t.app2.icon);
            b.setScaleType(ImageView.ScaleType.FIT_CENTER);
            row.addView(b, new LinearLayout.LayoutParams(isz, isz));

            addView(row, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));

            TextView tag = new TextView(ctx);
            tag.setText("SPLIT");
            tag.setTextColor(0xCCFFFFFF);
            tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tag.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            tag.setLetterSpacing(0.12f);
            LayoutParams tglp = new LayoutParams(LayoutParams.WRAP_CONTENT,
                    LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
            tglp.setMargins(0, dp(12), dp(14), 0);
            addView(tag, tglp);

            TextView label = new TextView(ctx);
            label.setText(t.label);
            label.setTextColor(0xFFFFFFFF);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            label.setLetterSpacing(0.04f);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setShadowLayer(2f, 0f, 1f, 0x66000000);
            int lp = dp(9);
            LayoutParams tlp = new LayoutParams(LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
            tlp.setMargins(lp, 0, lp, lp);
            addView(label, tlp);

            setOnClickListener(new OnClickListener() {
                public void onClick(View v) {
                    recordRecent(t.firstPkg, t.app2 != null ? t.app2.label : t.firstPkg);
                    startSplitFlow(t.firstPkg);
                }
            });
            setOnTouchListener(pressAnim());
        }
    }

    // ---------------------------------------------------------- battery tile

    class BatteryTile extends FrameLayout {
        BatteryTile(Activity ctx) {
            super(ctx);
            batteryTile = this;
            setBackground(tileBackground(0xFF1E7145, dp(3)));

            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER);

            bigBattIcon = new BatteryIconView(ctx);
            row.addView(bigBattIcon, new LinearLayout.LayoutParams(dp(124), dp(64)));

            bigBattPct = new TextView(ctx);
            bigBattPct.setTextColor(0xFFFFFFFF);
            bigBattPct.setTextSize(TypedValue.COMPLEX_UNIT_SP, 44);
            bigBattPct.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            bigBattPct.setShadowLayer(2f, 0f, 1f, 0x55000000);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            plp.leftMargin = dp(16);
            row.addView(bigBattPct, plp);

            addView(row, new LayoutParams(LayoutParams.WRAP_CONTENT,
                    LayoutParams.WRAP_CONTENT, Gravity.CENTER));

            bigBattState = new TextView(ctx);
            bigBattState.setTextColor(0xFFFFFFFF);
            bigBattState.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            bigBattState.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            bigBattState.setLetterSpacing(0.06f);
            bigBattState.setShadowLayer(2f, 0f, 1f, 0x66000000);
            int lp = dp(9);
            LayoutParams tlp = new LayoutParams(LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
            tlp.setMargins(lp, 0, lp, lp);
            addView(bigBattState, tlp);

            refresh();
        }

        void refresh() {
            if (bigBattPct != null) bigBattPct.setText(battLevelV + "%");
            if (battFullV) {
                if (bigBattState != null) bigBattState.setText("BATTERY  \u00B7  FULL");
                setBackground(tileBackground(0xFF1E7145, dp(3)));
            } else if (battChargingV) {
                if (bigBattState != null) bigBattState.setText("BATTERY  \u00B7  CHARGING");
                setBackground(tileBackground(0xFF1E7145, dp(3)));
            } else if (battLevelV <= 15) {
                if (bigBattState != null) bigBattState.setText("LOW BATTERY  \u2014  CHARGE NOW");
                setBackground(tileBackground(battLevelV <= 8 ? 0xFFB91D47 : 0xFFE3A21A, dp(3)));
            } else {
                if (bigBattState != null) bigBattState.setText("BATTERY");
                setBackground(tileBackground(0xFF1E7145, dp(3)));
            }
            if (bigBattIcon != null) bigBattIcon.invalidate();
        }
    }

    // ---------------------------------------------------------- battery icon

    class BatteryIconView extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        BatteryIconView(Activity ctx) { super(ctx); }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float bodyW = w - h * 0.24f;
            float top = h * 0.14f, bottom = h * 0.86f;
            float r = h * 0.22f;
            float l = h * 0.05f;
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(2f, h * 0.10f));
            p.setColor(0xE6FFFFFF);
            c.drawRoundRect(l, top, bodyW, bottom, r, r, p);

            // nub
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setColor(0xE6FFFFFF);
            c.drawRoundRect(bodyW - h * 0.01f, h * 0.36f, bodyW + h * 0.14f, h * 0.64f,
                    h * 0.06f, h * 0.06f, p);

            // charge fill
            int col = battChargingV ? 0xFF6FE08A
                    : (battFullV ? 0xFFA8E6B0
                    : (battLevelV <= 8 ? 0xFFE5484D : (battLevelV <= 15 ? 0xFFE3A21A : 0xFFFFFFFF)));
            p.setColor(col);
            float inset = h * 0.15f;
            float x0 = l + inset, x1 = bodyW - inset;
            float fullW = Math.max(0f, x1 - x0);
            float fw = fullW * Math.max(0, Math.min(100, battLevelV)) / 100f;
            if (fw > 1.5f) {
                c.drawRoundRect(x0, top + inset, x0 + fw, bottom - inset,
                        r * 0.45f, r * 0.45f, p);
            }

            // charging bolt
            if (battChargingV) {
                p.setColor(0xFF0B0D10);
                android.graphics.Path b = new android.graphics.Path();
                float cx = (x0 + x1) / 2f, cy = h / 2f;
                b.moveTo(cx + h * 0.05f, cy - h * 0.27f);
                b.lineTo(cx - h * 0.13f, cy + h * 0.04f);
                b.lineTo(cx - h * 0.01f, cy + h * 0.04f);
                b.lineTo(cx - h * 0.06f, cy + h * 0.27f);
                b.lineTo(cx + h * 0.13f, cy - h * 0.05f);
                b.lineTo(cx + h * 0.01f, cy - h * 0.05f);
                b.close();
                c.drawPath(b, p);
            }
        }
    }

    // ------------------------------------------------------ snapping pages

    class SnappingScrollView extends HorizontalScrollView {
        SnappingScrollView(Activity ctx) { super(ctx); }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            boolean r = super.onTouchEvent(ev);
            if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                postDelayed(new Runnable() {
                    public void run() {
                        int page = Math.round(getScrollX() / (float) pageW);
                        snapToPage(page, true);
                    }
                }, 180);
            }
            return r;
        }

        void snapToPage(int page, boolean smooth) {
            int x = page * pageW;
            if (smooth) smoothScrollTo(x, 0); else scrollTo(x, 0);
        }
    }
}
