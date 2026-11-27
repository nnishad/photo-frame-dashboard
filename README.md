# Home HQ — Smart Photo Frame Dashboard & Native Kiosk

Turn an inexpensive Android photo frame into a high-end, ambient smart home intelligence dashboard. 

Featuring live weather, London transport status, real-time markets with interactive 1D–5Y charts, curated news feeds, an enterprise Guest Wi-Fi QR modal, an embedded LAN media server with a mobile companion PWA, and a hardware-accelerated **Facebook Fresco** photo engine engineered specifically for low-RAM (1GB) legacy Rockchip / Allwinner frames.

<p align="center">
  <img src="docs/images/screenshots/dashboard_tour.gif" alt="Home HQ Dashboard Tour" width="850">
</p>

---

## Visual Feature Tour

### 1. Home Intelligence Dashboard
The primary ambient display provides an at-a-glance overview of your day with zero-blink live updates.

<p align="center">
  <img src="docs/images/screenshots/01_home_dashboard.png" alt="Home Dashboard" width="850">
</p>

* **Real-time Clock & Calendar**: Big, clean typography formatted to your local timezone.
* **Ambient 7-Day Weather**: Current conditions, "feels like" temperature, wind speed, precipitation probability, and daily forecast bars powered by Open-Meteo.
* **Today's Intelligence**: Automated cycling of top stories from BBC World News, Hacker News, and GitHub Discovery with reading-pace adaptation.
* **London Transport Status**: Live status indicators for 8 major TfL lines (Central, DLR, Jubilee, Northern, Piccadilly, District, Elizabeth, Victoria).
* **Market Pulse**: Live financial ticker sparklines and percentage moves (S&P 500, NASDAQ, FTSE 100, Nvidia, Bitcoin, GBP/USD).
* **Ambient Photo Placard**: Tight 10px museum-framed photo tile displaying date and geolocation.

---

### 2. Full-Screen Markets Watchlist (1D – 5Y Interactive Charts)
A dedicated financial markets terminal optimized for the frame's 1280×800 display.

<p align="center">
  <img src="docs/images/screenshots/04_markets_watchlist.png" alt="Markets Watchlist" width="850">
</p>

* **16-Ticker Grid**: Tracks key global indices, tech equities, commodities, and crypto (configurable via Studio PWA).
* **Timeframe Filters**: Instantly switch between **1D**, **1W**, **YTD**, **1Y**, and **5Y** price history charts.
* **Category Filters**: Filter tickers by `All`, `Indices`, `Tech & AI`, `Crypto & FX`, and `Top Movers`.

---

### 3. Ambient Photos Gallery (Native Fresco Engine)
Full-screen photo experience powered by native Android Java & C++ bitmaps via Facebook Fresco.

<p align="center">
  <img src="docs/images/screenshots/05_photos_gallery.png" alt="Photos Gallery Diptych" width="850">
</p>

* **Hardware-Accelerated Decode**: Uses Facebook Fresco (`com.facebook.fresco:fresco:2.6.0`) with native memory pooling, preventing WebView memory bloat and out-of-memory crashes on 1GB RAM devices.
* **Smart Portrait Pairing**: Automatically detects vertical portrait photos and portrait videos, placing them side-by-side in balanced diptych or triptych arrangements.
* **Floating Ambient Weather Capsule**: Live clock and current temperature overlay in the top-right corner.
* **Museum Placards**: Displays capture date, EXIF location, and custom titles.

---

### 4. Enterprise Guest Wi-Fi QR Modal
Tap the **Wi-Fi icon** in the bottom-right footer to launch a dedicated connection popup.

<p align="center">
  <img src="docs/images/screenshots/wifi_modal_preview.gif" alt="Guest Wi-Fi Modal" width="850">
</p>

<p align="center">
  <img src="docs/images/screenshots/06_guest_wifi_modal.png" alt="Guest Wi-Fi QR Modal" width="850">
</p>

* **Left Column (Instant Camera Join)**: High-resolution QR code generated with a 2-module ZXing quiet zone. Point any iPhone or Android camera to connect immediately without typing.
* **Right Column (Manual Credentials)**: Displays Network Name (SSID) and Password in bold monospace typography for guests who prefer typing.
* **Automatic Device Retrieval**: Reads the connected Wi-Fi SSID and password directly from `/data/misc/wifi/wpa_supplicant.conf` via the frame's `su` shell, requiring zero manual configuration out of the box.

---

### 5. News & Tech Feeds
Distraction-free reading tabs for top news and developer trends.

| Hacker News | World Headlines |
| :---: | :---: |
| <img src="docs/images/screenshots/02_hacker_news.png" alt="Hacker News" width="420"> | <img src="docs/images/screenshots/03_world_news.png" alt="World News" width="420"> |

---

### 6. Home HQ Studio (Mobile Remote Controller PWA)
Manage your frame from any phone or laptop on the local network (`http://<frame-ip>:8766`).

<p align="center">
  <img src="docs/images/screenshots/pwa_media.png" alt="Studio PWA Media Upload" width="360">&nbsp;&nbsp;&nbsp;&nbsp;
  <img src="docs/images/screenshots/pwa_customize.png" alt="Studio PWA Customize" width="360">
</p>

* **Media Uploader**: Batch upload photos and videos directly from your mobile camera roll over Wi-Fi.
* **In-Browser Video Compression**: Uses WebCodecs & `mp4-muxer` to automatically compress mobile `.mov` and `.mp4` videos to 1280×800 H.264 Baseline directly on your phone before uploading.
* **Frame Themes**: One-click switching between `Botanical`, `Slate`, `Noir`, and `Linen` color schemes.
* **Quiet Hours**: Auto-dimming overnight (e.g. 23:00 to 07:00) with reduced screen brightness.
* **Watchlist & Slideshow Settings**: Edit ticker symbols, change slide durations, and toggle favorite-only photos.

---

### 7. Kiosk Menu & Touch Navigation
Tap the small pull-handle `›` on the left edge of the screen (or hold two fingers for 1.5 seconds) to reveal system controls.

<p align="center">
  <img src="docs/images/screenshots/07_kiosk_menu.png" alt="Kiosk Menu" width="850">
</p>

* **Home HQ Studio QR**: Scan to open the remote management PWA on your phone.
* **Quick System Actions**: Reload Dashboard, native Wi-Fi settings, Android settings, and launcher switcher.

---

## Project Structure

```
photo-frame-dashboard/
├── dashboard/                     # Web Dashboard & Studio PWA
│   ├── index.html                 # Main dashboard shell & footer action controls
│   ├── css/signal-v6.css          # Core styles, design tokens & 4 architectural themes
│   ├── js/signal-v6.js            # Live feeds, ticker charts, photo scheduler & DOM patcher
│   ├── public/remote.html         # Home HQ Studio mobile controller PWA (port 8766)
│   ├── public/mp4-muxer.js        # Client-side video muxer for WebCodecs
│   └── vite.config.js             # Vite build configuration (target: WebView 80+)
│
├── dashboard/kiosk/               # Native Android Kiosk Application
│   ├── AndroidManifest.xml        # Kiosk configuration, boot receiver, hardware acceleration
│   ├── build.gradle               # Gradle build script (minSdk 23, targetSdk 28, Fresco, ZXing)
│   ├── build.ps1 / build.sh       # One-step APK build scripts with asset bundling
│   └── src/com/wesbos/homehq/
│       ├── MainActivity.java      # Fullscreen WebView, Fresco overlays, QR modal, native bridge
│       ├── FrescoPhotoView.java   # Hardware-accelerated native photo & diptych rendering engine
│       ├── LocalServer.java       # Embedded LAN HTTP server for Studio PWA & media sync (port 8766)
│       └── BootReceiver.java      # Auto-starts kiosk on device power-on
│
├── docs/                          # Hardware teardowns, rooting guides & device records
│   └── images/screenshots/        # Full visual feature tour & animated GIFs
```

---

## Getting Started

### Prerequisites

* **Node.js** (v18 or higher)
* **Java Development Kit** (JDK 17 or 21)
* **Android SDK** (API 28 & 35, Build Tools 34.0.0+)
* **ADB** installed and added to your system `PATH`
* An Android photo frame connected via USB with **USB Debugging (ADB)** enabled.

---

### Step 1: Build the Web Dashboard

```bash
cd dashboard
npm install
npm run build
```

This compiles the dashboard into `dashboard/dist/`.

---

### Step 2: Build the Kiosk APK

The build script automatically bundles the compiled `dashboard/dist/` site into the APK's assets so the frame runs fully offline.

#### On Windows (PowerShell):
```powershell
cd dashboard/kiosk
$env:KIOSK_SITE = "..\dist"
.\build.ps1
```

#### On macOS / Linux:
```bash
cd dashboard/kiosk
export KIOSK_SITE="../dist"
./build.sh
```

The compiled APK will be generated at `dashboard/kiosk/build/homehq.apk`.

---

### Step 3: Install onto the Frame

1. Connect your frame to your computer via USB.
2. Verify ADB connectivity:
   ```bash
   adb devices
   ```
3. Install the APK and launch it:
   ```bash
   adb install -r dashboard/kiosk/build/homehq.apk
   adb shell am start -n com.wesbos.homehq/.MainActivity --es url 'http://127.0.0.1:8765/' --ez menu_button true --ez home true
   ```

---

## Complete Frame Makeover (Root, Debloat & Lock In via ADB)

Want to turn a stock, bloatware-ridden digital photo frame into a clean, fast Home HQ appliance? Follow these steps over USB ADB (tested on Rockchip RK3126/RK3128 and Allwinner A33 frames).

### 1. Enable ADB & Identify the Hardware
* **Enable Developer Options**: On Kodak frames, tap the **MAC-address row** in Kodak Settings to open the Android launcher, then **Settings → About tablet → tap Build number 7 times → Developer options → USB debugging**.
* **If the RSA "Allow USB debugging?" prompt never appears** (`adb devices` shows `unauthorized`): Many vendor builds disable `com.android.systemui`. Install [`scripts/kodak-recovery/`](scripts/kodak-recovery/README.md) (`kodak-recovery.apk`) via MTP/microSD, open **Kodak Recovery → Check root → Enable System UI**, and reconnect USB.
* **Inspect the board & root status**:
  ```bash
  adb devices -l
  adb shell getprop ro.product.model
  adb shell getprop ro.board.platform
  adb shell getprop ro.build.fingerprint
  adb shell cat /proc/meminfo | head -n 3
  adb shell dumpsys package com.google.android.webview | grep versionName
  adb shell su -c id
  ```

### 2. Rooting & Backing Up Firmware
* **Check existing root**: Many Rockchip frames (Kodak RCF-1018F, BIUFRAME) ship `/system/xbin/su` (`uid=0(root)`) out of the box.
* **Locked / unrooted frames**: Check the [Device Index](docs/devices.md) for your SoC:
  * **Allwinner A33 (`PF1007L` / AiMOR)**: See [pf1007l-start-here.md](docs/pf1007l-start-here.md) for SD-card ADB & boot-patch rooting.
  * **Allwinner A133 (`LOOFII C-3`)**: See [allwinner-a133-loofii-c3.md](docs/allwinner-a133-loofii-c3.md).
  * **Rockchip RK3126 (`BIUFRAME` / `10X1`)**: Run `scripts/biuframe-setup.sh check` and `scripts/biuframe-setup.sh backup`.
* **Always back up partitions before modifying `/system`**:
  ```bash
  # Example (with root): pull boot, recovery, uboot, kernel, resource to backups/
  mkdir -p backups
  adb shell "su -c 'dd if=/dev/block/mmcblk0p5 of=/data/local/tmp/boot.img'"
  adb pull /data/local/tmp/boot.img backups/boot.img
  ```

### 3. Remove / Disable Vendor Bloatware
Use non-destructive `pm disable` (via root) rather than deleting APKs from `/system` so you can always revert to stock with `pm enable`:

```bash
# Disable stock photo frame app, Chinese OTA updaters (ADUPS), and factory test bloat
for pkg in \
  com.cloudhearing.digital.kodakframe.android \
  com.adups.fota \
  android.rockchip.update.service \
  com.qg.licensecode \
  com.cghs.stresstest \
  com.zediel.pcbtest \
  android.rk.RockVideoPlayer \
  com.android.dreams.phototable \
  com.android.rk.mediafloat \
  com.android.phasebeam \
  com.android.noisefield \
  com.android.wallpaper.livepicker \
  com.android.wallpaper.holospiral
do
  adb shell "su -c 'pm disable $pkg'"
done
```
*(Check installed packages on your specific frame with `adb shell pm list packages -3` and `adb shell pm list packages -s` before disabling.)*

### 4. Performance & Memory Tuning (1 GB RAM Frames)
* **Upgrade WebView (Android 6.x frames stuck on WebView 44)**: If `dumpsys package com.google.android.webview` reports version 44, use [`scripts/biuframe-setup.sh`](scripts/biuframe-setup.sh) (`step_webview`) to upgrade to **WebView 106**. *(Frames like Kodak RCF-1018F ship with WebView 80+, which works out of the box.)*
* **Expand ZRAM Swap (128 MB → 512 MB)**: Use [`scripts/biuframe-su.d-50zram`](scripts/biuframe-su.d-50zram) to prevent OOM kills under memory pressure.
* **Set Home HQ as Default Launcher & Enable Accessibility Navigation**:
  ```bash
  adb shell am start -n com.wesbos.homehq/.MainActivity --es url 'http://127.0.0.1:8765/' --ez menu_button true --ez home true
  adb shell settings put secure enabled_accessibility_services com.wesbos.homehq/.NavigationService
  adb shell settings put secure accessibility_enabled 1
  ```

---

## 🤖 For AI Agents: Automated ADB Frame Makeover Playbook

Any AI coding agent (Antigravity, Claude Code, Cursor, Codex, etc.) can perform a complete end-to-end makeover on a newly connected photo frame. Point your agent at this repository with:

> *"I've connected an Android photo frame over USB ADB. Follow the AI Agent Playbook in `README.md` to inspect the hardware, take a full verified backup, log every change with a revert script, safely disable vendor bloatware, build and install Home HQ, and verify everything with a screenshot."*

### Mandatory Backup, Logging & Rollback Rule

**Every change made by an AI agent MUST be fully backed up, logged, and reversible back to the exact factory/default state:**
* **Full Pre-Change Snapshot**: Before touching any setting or package, save partition images (`backups/<serial>/`) and snapshot the stock package list (`pm list packages -f`), enabled accessibility services (`settings get secure enabled_accessibility_services`), and default launcher into `frames/<serial>/stock-state.txt`.
* **Per-Step Change Log**: Record every ADB command, modified setting, disabled package, and installed APK in `frames/<serial>/changelog.md` with timestamps and before/after values.
* **Generated Revert Script (`frames/<serial>/revert.sh`)**: Maintain an executable undo script alongside the log so the frame can be restored to its exact stock state in one step:
  ```bash
  # Example revert.sh generated by the agent
  adb shell "su -c 'pm enable com.cloudhearing.digital.kodakframe.android'" # re-enable all disabled pkgs
  adb shell settings put secure enabled_accessibility_services "<original-value>"
  adb uninstall com.wesbos.homehq
  adb reboot
  ```
* *(Both `backups/` and `frames/` are git-ignored so serials, dumps, and private state are never committed.)*

### Agent Execution Checklist

1. **Inspect & Match Hardware (Read-Only)**:
   * Run `adb devices -l`, `adb shell getprop`, `adb shell cat /proc/meminfo`, `adb shell df -h`, and `adb shell pm list packages`.
   * Check root availability (`adb shell su -c id`) and WebView version (`dumpsys package com.google.android.webview | grep versionName`).
   * Match the board/firmware against [`docs/devices.md`](docs/devices.md) and [`docs/kodak-rcf1018f.md`](docs/kodak-rcf1018f.md). **Stop and ask the user** if the hardware does not match a known profile before writing to flash.
2. **Full Backup & Baseline Log (Before Any Write)**:
   * Pull partition backups (`boot`, `recovery`, `uboot`, `resource`, `kernel`) into `backups/<serial>/` and verify sizes and SHA-256 hashes.
   * Save the stock package states, `settings` values, and `/system` file `.bak` copies (if any `/system` edits are made) into `frames/<serial>/`.
3. **Verify Escape Hatch**:
   * Before disabling the vendor launcher/app, verify that `am start -a android.settings.SETTINGS` works and Android **Settings → Apps** is reachable so the frame can never be locked out.
4. **Debloat Safely & Log Every Package**:
   * Disable vendor frame apps, FOTA updaters (`com.adups.fota`, `android.rockchip.update.service`), and factory test apps using `su -c 'pm disable <pkg>'` (never `rm` `/system` APKs without a verified backup).
   * Log every disabled package in `frames/<serial>/changelog.md` and append its `pm enable <pkg>` command to `frames/<serial>/revert.sh`.
   * Confirm the vendor processes are no longer running (`adb shell ps`).
5. **Build & Deploy Home HQ**:
   * Build the Vite dashboard (`cd dashboard && npm install && npm run build`).
   * Build the Android APK with the bundled offline site (`KIOSK_SITE` pointing to `dashboard/dist`, using `build.ps1` on Windows or `build.sh` on macOS/Linux).
   * Install via `adb install -r dashboard/kiosk/build/homehq.apk`, launch with `--es url 'http://127.0.0.1:8765/' --ez menu_button true --ez home true`, enable `NavigationService`, and log these changes + undo commands.
6. **Verify Live on Device**:
   * Capture a screenshot (`adb shell screencap -p /sdcard/verify.png && adb pull /sdcard/verify.png`) and inspect it visually to confirm Home, Markets, Photos (Fresco), and the Guest Wi-Fi QR modal render cleanly.
   * Test LAN connectivity to Home HQ Studio (`http://<frame-ip>:8766/api/status`).
   * Present the final summary along with the exact path to `frames/<serial>/changelog.md` and `frames/<serial>/revert.sh`.

---

## Hardware Compatibility & Rooting Guides

This project was built and tested on the **Kodak RCF-1018F** (10.1" 1280×800 IPS, Rockchip RK3128, Android 6.0.1) and is compatible with dozens of budget digital photo frames.

To unlock, root, and configure your specific frame model, check the documentation in `docs/`:

* **[Device Index](docs/devices.md)**: Hardware database across Allwinner A33, Allwinner A133, and Rockchip RK3126/RK3128/RK3326/RK3566 frames.
* **[BIUFRAME Setup Guide](docs/biuframe-setup-guide.md)**: Step-by-step setup for Rockchip RK3126 frames.
* **[PF1007L / Allwinner A33 Guide](docs/pf1007l-start-here.md)**: Bootloader and network ADB instructions for A33 frames.
* **[Frame Security](SECURITY.md)**: Containment, vendor update isolation, and safe operation notes.

---

## License

MIT License. See [LICENSE](LICENSE) for details.
