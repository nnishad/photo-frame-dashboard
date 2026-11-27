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
   adb shell am start -n com.wesbos.homehq/.MainActivity
   ```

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
