# Research notes — Car Mode on Android 11 (unrooted)

These notes come from a dedicated research pass (AOSP 11 sources, Shizuku docs, community projects)
before the Split View feature was rebuilt. They explain *why* Car Mode is built the way it is.

Target device: **realme Pad RMP2103** (MediaTek MT8786 / Helio G80), Android 11, realme UI for Pad,
unrooted. Default launcher: `com.android.launcher3/com.android.searchlauncher.SearchLauncher`.

---

## 1. Shell commands that reliably control split-screen on Android 11

`WindowConfiguration` windowing modes: `1` fullscreen, `2` pinned, `3` split-screen primary (left/top),
`4` split-screen secondary (right/bottom), `5` freeform.

Resolve the real launcher component instead of hard-coding it:

```sh
cmd package resolve-activity --brief \
  -a android.intent.action.MAIN -c android.intent.category.LAUNCHER <pkg> | tail -n 1
```

Start a pair (verified on the realme Pad):

```sh
am start --windowingMode 3 -n <pkg1>/<launcherActivity1>     # primary half
# wait until the primary stack really has a visible task
am start --windowingMode 4 -n <pkg2>/<launcherActivity2>     # secondary half
```

Gotchas:

* Mode 4 only enters split when split-screen is **already** active; otherwise the system launches
  it fullscreen. Never use a blind fixed sleep — wait for a visible task in the split-primary
  stack (`am stack list`). YouTube Music cold-starts slower than YouTube and exposed exactly this.
* If the target app already has a task, launch-task reuse can ignore the requested windowing mode.
  `am force-stop <pkg>` before the launch makes the result deterministic.
* `FLAG_ACTIVITY_MULTIPLE_TASK` (`-f 0x08000000`) forces a new task for standard launchMode apps,
  but does **not** override `singleTask` / `singleInstance`.

Exit split and bring an app back fullscreen:

```sh
# Move every task of the split-primary stack into the secondary stack (toTop=false).
# Emptying a split stack makes Android 11 dismiss split and re-parent tasks to fullscreen stacks.
am stack move-task <primaryTaskId> <secondaryStackId> false
sleep 0.5
am start --windowingMode 1 -n com.carmode.pad/com.carmode.pad.MainActivity
```

* `am task focus <taskId>` does **not** leave split.
* `am start --windowingMode 1` alone is not enough for an already-running task; it keeps its pane.
* `am stack remove <stackId>` works but is destructive (kills tasks in that stack).
* Stacks are dynamic on Android 11 (ids 3/4 are reused). Parse `am stack list` instead of hard-coding:
  `Stack id=…`, `mWindowingMode=split-screen-primary|secondary`, `taskId=…: pkg/act … visible=true`.

Why a re-launch lands in the right pane: with split active, any new task launched with an
unspecified windowing mode resolves to `split-screen-secondary`
(`TaskDisplayArea.validateWindowingMode`). If the app already has a task in the secondary stack,
task reuse brings it back inside that pane — so the split must be **dismissed** first.
References: `ActivityStarter`, `TaskDisplayArea`, `ActivityStack` in AOSP 11.

## 2. Can a normal app do this without root?

Hidden APIs are not an option on Android 11: `ActivityOptions.setLaunchWindowingMode`,
`setLaunchTaskId`, `ActivityTaskManager.setTaskWindowingMode` etc. are on the `blacklist` /
`test-api` list (Android 11 non-SDK restrictions). Stack manipulation requires
`MANAGE_ACTIVITY_STACKS`, which only shell / system holds.

An interesting but **unsupported/unverified** shortcut exists: the server-side
`ActivityOptions(Bundle)` reads private raw keys such as `"android.activity.windowingMode"`.
Some community launchers use it, but it is not guaranteed and does not help with stack dismissal.

**Shizuku** is the reliable no-root bridge. The app talks to the Shizuku server (running as shell,
uid 2000) and runs commands with shell privileges. Car Mode uses:

```java
IShizukuService svc = IShizukuService.Stub.asInterface(Shizuku.getBinder());
IRemoteProcess p = svc.newProcess(new String[]{"/system/bin/sh", "-c", script}, null, null);
int code = p.waitFor();                       // then read p.getInputStream()
```

`Shizuku.newProcess` facade is being phased out; calling the AIDL method directly works with
Shizuku 13.6.0. The alternative is a Shizuku `UserService` or a hidden-API bypass, which are
heavier. Shizuku permission is requested once (`Shizuku.requestPermission`, result via
`OnRequestPermissionResultListener`) and persists; the Shizuku *service* must be restarted after
every reboot on unrooted devices.

Libraries (Maven): `dev.rikka.shizuku:api:13.1.5`, `:provider:13.1.5`, `:aidl:13.1.5`,
`:shared:13.1.5` + `androidx.annotation:annotation:1.3.0` (see `fetch-libs.sh`).
Manifest needs the `ShizukuProvider` (`<authorities>`, `INTERACT_ACROSS_USERS_FULL`),
`V3_SUPPORT` meta-data and `moe.shizuku.manager.permission.API_V23`.

Starting Shizuku 13.6.0 on Android 11 (the old `start.sh` no longer exists):

```sh
adb shell /data/app/~~<random>/moe.shizuku.privileged.api-<random>/lib/arm64/libshizuku.so
# or from the tablet: Shizuku app -> Start via Wireless debugging (pair once)
```

## 3. Back key / leaving split

* `AccessibilityService.canRequestFilterKeyEvents` + `onKeyEvent` can intercept `KEYCODE_BACK`
  (3-button, gesture and injected keys all pass the A11Y input filter on AOSP 11), but it is
  best-effort and OEM SystemUI may differ; return `true` for both DOWN and UP.
* More robust: watch `TYPE_WINDOW_STATE_CHANGED`. While a Car Mode split is active, if the
  foreground package becomes the launcher (or Car Mode itself inside a pane), run the shell
  "dismiss split + start Car Mode fullscreen" script.
* Never touch the foreground while the split is being launched (Car Mode can briefly resume in
  the secondary pane mid-launch and must not trigger the restore).

## 4. Existing projects referenced

* `paprikanotfound/split-screen-launcher` — accessibility state machine + raw ActivityOptions keys.
* `Dee-Hem/Split-Screen` (Splitz) — `GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN` + fixed sleeps (fragile).
* `Salat39/GSplit` — Shizuku `IShizukuService.newProcess` transport, freeform & hidden API.
* `farmerbb/Taskbar` — freeform windows with hidden-API bypass.
* `auto-mobile` windowing notes — documented API 30/31 `--windowingMode 3` then `4` sequence.
* Shizuku-API README & RikkaApps/Shizuku releases; Android 11 AOSP `ActivityManagerShellCommand`,
  `ActivityStarter`, `TaskDisplayArea`, `WindowConfiguration`.

## 5. Pitfalls

* Apps with `resizeableActivity="false"` (some games / banking / DRM apps) collapse split on
  Android 11. YouTube, YouTube Music and Google Maps all worked on the realme Pad.
* Shizuku does not survive reboot on unrooted Android 11.
* Fixed delays and Recents-UI clicking are fragile; `am stack list` verification is the way.
* The 3/4 stack model is Android 11-specific (12L/13 use WMShell split stages).
