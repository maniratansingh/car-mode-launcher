# Car Mode

A tiny, fast, full-screen **car launcher for Android 11 tablets** — built for a realme Pad
(RMP2103, unrooted) to feel like an Android-Auto-style dashboard. No AndroidX, no Compose, no
layout XMLs, no image assets — just ~66 KB of code drawing everything with the Android framework
and a small Metro-tile style kit.


> **Privacy note:** no screenshots are included in this repository — the launcher's split screen shows Google Maps, and a screenshot would reveal the owner's real location. The Car Mode app itself has **no INTERNET permission** and sends nothing anywhere.

## Features

- **Full-screen, custom UI** — system status/nav bars hidden; your own top bar with:
  - `CAR MODE`, small clock (lowest priority), `▶ <last app>` **recent chip** (one tap brings
    back the app that was last playing/used — e.g. YouTube still playing in the background)
  - **Wi-Fi signal quality** (`Wi-Fi 99`), **Bluetooth status** with the connected device name
    (`BT: <name>`, `BT: no device`, `BT off`)
  - **big battery icon + big %** with clean states: `FULL`, `CHARGING` (green + bolt), normal,
    amber/red icon at ≤15% / ≤8% and a `LOW BATTERY x% — CHARGE` pill
- **Home page 1** — three huge 2×2 tiles (**YouTube**, **YouTube Music**, **Maps**), two one-tap
  **split tiles** (`MAPS + YOUTUBE`, `MAPS + YT MUSIC`) and a **big Battery tile** (large icon +
  %, `BATTERY · FULL / CHARGING / LOW BATTERY — CHARGE NOW`). Chrome, Calculator, Calendar and
  Speed were deliberately removed to give the useful things the real estate.
- **Page 2** — Camera, Contacts, Files, Gallery, Jellyfin, JioHotstar, Play Store, Settings,
  Townsmen, VLC (all other apps stay on the normal tablet)
- **Split View (Shizuku)** — tap `MAPS + YOUTUBE` or `MAPS + YT MUSIC`: Car Mode drives Android's
  real split-screen deterministically via shell commands (no Recents-UI clicking, no fixed
  guesses). **Back from split always dismisses split and returns Car Mode full screen.**
  The `SPLIT` bar button opens an in-app panel with both combos plus `OPEN YOUTUBE ONLY` /
  `OPEN YOUTUBE MUSIC ONLY`.
- **Bluetooth panel** — full-screen, in-app: Bluetooth on/off, paired devices, remote-name-only
  nearby scan (anonymous MAC-only beacons filtered), tap to pair.
- **Wi-Fi** button opens the system internet panel; **all exit paths ask** `Exit Car Mode?
  STAY / EXIT` (Back, EXIT, NORMAL HOME).
- **Adaptive / reusable styles** — one style kit (`Ui.java`) paints every tile, pill and button;
  grid columns/rows/tile spans are computed from the window size.
- **Zero overlays** — the app draws nothing over other apps.

## Requirements

- Android 11 tablet (developed & verified on **realme Pad RMP2103**, realme UI for Pad).
  Unrooted.
- **[Shizuku](https://shizuku.rikka.app/)** 13.6.0 (installed separately) for the split-screen
  feature. Single-app tiles work without Shizuku.
- The bundled Accessibility service (**Car Mode — Back watcher**) enabled — it is only a
  foreground watcher used for the "Back → Car Mode full screen" behaviour; it draws nothing.
- `ACCESS_FINE_LOCATION` (for Bluetooth device discovery), `BLUETOOTH` / `BLUETOOTH_ADMIN`,
  `ACCESS_WIFI_STATE` — all normal/one-time grants.

## Setup

1. Install `CarMode.apk`.
2. Install Shizuku and start it:
   - **From a computer:** open Shizuku → *Start by connecting to a computer → View command*, run
     the shown command, e.g.
     `adb shell /data/app/~~…/moe.shizuku.privileged.api-…/lib/arm64/libshizuku.so`
   - **On the tablet:** Shizuku → *Start via Wireless debugging* (pair once).
3. Open **Car Mode** → tap a split tile → allow Car Mode in the Shizuku dialog (once).
4. Enable **Car Mode — Back watcher** in Settings → Accessibility (needed only for the sticky
   Back-from-split behaviour).
5. Optional: grant Location to Car Mode if you want Bluetooth discovery to list nearby devices.

> Shizuku does not survive a reboot on unrooted Android 11 (its service must be started again;
> permissions persist). Opening the app and tapping Start in Shizuku is enough.

## How it works

- `MainActivity` – everything in-app: top bar, adaptive 2-page tile grid, pages, split panel,
  Bluetooth panel, battery/Live status views. UI is drawn in code; `Ui.java` is the reusable style
  kit (glossy tile painter, pill, press/haptic feedback, button factory).
- `ShizukuShell` – runs shell scripts as uid 2000 through Shizuku's `IShizukuService.newProcess`:
  - start split: resolve launcher components → `am start --windowingMode 3` → wait for a visible
    task in the `split-screen-primary` stack via `am stack list` → `am start --windowingMode 4`
    (Maps) → verify via `am stack list`.
  - exit split: parse `am stack list`, move all split-primary tasks into the secondary stack
    (`am stack move-task … false` → Android 11 dismisses split and re-parents tasks fullscreen),
    then `am start --windowingMode 1 -n com.carmode.pad/.MainActivity`.
- `CarAccessibilityService` – a tiny watcher (no overlays): while a Car Mode split is active, if
  the foreground becomes the launcher or Car Mode squeezed in a pane, it runs the exit script.
  It also consumes `KEYCODE_BACK` while split is active (best-effort) and ignores transient pane
  states while a split is still launching.

Research notes that back this design (AOSP 11 windowing modes, why relaunch lands in a pane,
Shizuku API details, pitfalls, prior art) are in **[docs/RESEARCH.md](docs/RESEARCH.md)**.

## Build

Prerequisites: JDK 17+, Android SDK with `build-tools/35.0.0` and `platforms/android-35`
(macOS/Linux; plain `javac` + `d8` — no Gradle needed).

```sh
./fetch-libs.sh     # downloads Shizuku API 13.1.5 + androidx.annotation into ./libs
./build.sh          # -> CarMode.apk (signed with ./debug.keystore, created on first build)
adb install -r CarMode.apk
```

## Why this exists (honest note)

This is a personal hobby project, not a product. It was built for **one tablet**: a realme Pad
RMP2103 (3 GB / 32 GB, Android 11, unrooted) that its owner wanted to mount in a car and use as a
Google Maps + YouTube / YouTube Music dashboard — Android Auto style.

Android Auto itself does not run as a launcher on an Android tablet, the tablet's built-in
multi-window lives behind this launcher, and no available app offered all of the following in one
lightweight place without root:

- full-screen, large-tile, car-friendly home screen with only the useful apps,
- one-tap **Maps + YouTube** and **Maps + YouTube Music** split screen,
- a reliable **Back → Car Mode full screen**,
- no data loss, no root, Google services (Play Store, YouTube, GMS) untouched.

It was built, tested and verified on that one device. If it is useful to you too — great; the
research notes and build scripts are here so you can take it further. If not, no offence taken.

## Who is this for?

**Probably useful if:** you have an Android 11 tablet (tested on realme Pad RMP2103) you want to
use in a car, you are fine installing Shizuku (it needs a restart after every reboot), and you want
a clean big-button launcher with Google Maps + YouTube / YouTube Music side by side.

**Probably not for you if:** your tablet is Android 12+ (not tested; split-screen mechanics
changed in 12L/13), you don't want to touch ADB / Shizuku / accessibility settings, or you expect
Play-Store-grade polish and support. It is a single-device personal project.

## How to launch and use it

1. Install `CarMode.apk` (from the Releases page). It is a normal app — **it does not replace your
   default launcher**. Tap its icon when you get in the car; press EXIT/Back (confirm) to go back
   to the normal tablet.
2. Install **Shizuku** and start it once (from a PC: the command shown in Shizuku → *Start by
   connecting to a computer*; or on-device via *Start via Wireless debugging*). Shizuku must be
   restarted after each tablet reboot; Car Mode's permission persists.
3. Enable **Car Mode — Back watcher** in Settings → Accessibility (needed only for the
   "Back from split returns to Car Mode" behaviour; it draws nothing over other apps).
4. Grant **Location** to Car Mode if you want the Bluetooth panel to find nearby devices (Android
   11 requirement for Bluetooth discovery).
5. Open **Car Mode**:
   - **Top bar** — `CAR MODE`, small clock, `▶ <last app>` chip (one tap brings back the app that
     was last playing, e.g. YouTube in the background), Wi-Fi signal quality, Bluetooth status
     (`BT: <connected device>` / `BT: no device` / `BT off`), big battery icon + %.
   - **Page 1** — huge 2×2 **YouTube**, **YouTube Music**, **Maps** tiles; `MAPS + YOUTUBE` and
     `MAPS + YT MUSIC` split tiles; a big **Battery** tile (`BATTERY · FULL / CHARGING`; turns
     amber/red with `LOW BATTERY x% — CHARGE` at ≤15% / ≤8%).
   - **Page 2** — swipe or use the edge arrows: Camera, Contacts, Files, Gallery, Jellyfin,
     JioHotstar, Play Store, Settings, Townsmen, VLC.
   - **Bottom bar** — `BACK`, `GRID` (first page), `SPLIT` (in-app panel with Maps + YouTube,
     Maps + YouTube Music, YouTube only, YouTube Music only), `WI-FI` (system internet panel),
     `BT` (full-screen Bluetooth panel: on/off, paired devices, named nearby devices, tap to
     pair), `NORMAL HOME`, `EXIT`. Every exit path asks `Exit Car Mode? STAY / EXIT`.
6. **Split View:** tap a split tile (or pick from the SPLIT panel). The first time, Shizuku asks
   *“Allow Car Mode to access Shizuku?”* — tap **Allow all the time**. The chosen app and Maps
   open side by side (takes a few seconds: the two apps are force-stopped and cold-started for
   reliability). **Press Back → the split is dismissed and Car Mode comes back full screen.**
7. If Shizuku is not running, split tiles show a clear toast instead of failing silently.
   Single-app tiles work without Shizuku.

**Drive safely:** you are responsible for how you mount and use the tablet in a car. Do not
interact with it while driving.

## Honest limitations

- **Tested on exactly one device:** realme Pad RMP2103 (RMP2103_11_A.18, Android 11, realme UI for
  Pad, 2000×1200 landscape). Other devices / Android versions are untested.
- **Android 12+ is not supported** — Android 11's `--windowingMode 3 / 4` split stacks were
  replaced by 12L/13 split stages.
- **Shizuku is mandatory for Split View** and on unrooted Android 11 it **does not survive a
  reboot**; you must start it again (adb command or Wireless debugging). This is the biggest
  real-world annoyance.
- **Split tiles force-stop both apps before launching** them in split (`am force-stop`), then
  cold-start them. That makes the windowing mode deterministic (otherwise task reuse can ignore
  it) but it takes a few seconds and discards any unsaved state in those apps.
- **Back watcher needs the accessibility service** to be enabled. Without it, split still opens,
  but pressing Back from split lands on the system launcher / a pane instead of returning to
  full-screen Car Mode. (On Android 11 key events are not reliably interceptable, so the app
  watches the foreground and runs `am stack move-task …; am start --windowingMode 1 …`.)
- **System split-screen limitations still apply:** 50/50 horizontal split, apps with
  `resizeableActivity="false"` collapse split, some heavy/DRM apps may misbehave in split
  (YouTube, YouTube Music and Google Maps were verified working on this tablet).
- **Bluetooth:** pairing UI for PIN/passcode is Android's own dialog; Car Mode's panel only
  lists named devices (anonymous MAC-only beacons are hidden) and Bluetooth must already be on
  or switched on from the panel. Bluetooth discovery needs Location permission on Android 11.
- **Recent chip** is just one saved package/label (SharedPreferences), not real media metadata —
  it does not know whether YouTube is actually still playing.
- **No tests, no CI, debug-signed** (`debug.keystore` generated on first build). Not Play Store
  ready. Debug signature means Android warns about unknown sources.
- **Actually verified:** home page/adaptivity logic, big battery tile & states, top-bar status,
  recent chip, split launch for both combos, Back → full-screen Car Mode, BT panel (scan/pair),
  exit confirmation. **Not exhaustively verified:** every Bluetooth device type, every page-2 app,
  rotations, long-running sessions, other tablets.
- The UI is English-only and tuned for a ~10.4″ landscape tablet.
- **Why not root?** Rooting this tablet requires unlocking the bootloader, which factory-resets it
  and breaks Play Integrity for good; the owner wanted to keep all personal data and Google
  services working. That is why this uses Shizuku instead of root or a custom ROM.
- **No overlays:** an earlier version had a floating navigation pill over other apps; it was
  removed because Android's own navigation bar already does that job.

## Branches / contributing

- **`main`** — stable code only. Every commit here is expected to build and work on the test tablet (realme Pad RMP2103, Android 11).
- **`testing`** — experiments, untested features, in-progress UI changes. Push your work here, build it (`./fetch-libs.sh && ./build.sh`), test on the tablet, then open a PR / merge to `main` once verified.
- Releases are tagged from `main` (`v1.2` = current) with `CarMode.apk` attached.

```sh
git checkout testing
# ... make changes, ./build.sh, adb install -r CarMode.apk, test ...
git commit -am "what you tried and what happened"
git push origin testing
# once verified: merge testing -> main and tag a new release
```

## License

MIT — see [LICENSE](LICENSE). Shizuku API libraries are downloaded from their Maven coordinates
and are licensed by their authors (RikkaApps).
