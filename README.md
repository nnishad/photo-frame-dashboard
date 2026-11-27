# Home HQ — Smart Photo Frame Dashboard & Native Kiosk

Turn an inexpensive Android photo frame into a high-end, ambient smart home intelligence dashboard. 

Featuring live weather, London transport status, real-time markets with interactive 1D–5Y charts, curated news feeds, an enterprise Guest Wi-Fi QR modal, an embedded LAN media server with a mobile companion PWA, and a hardware-accelerated **Facebook Fresco** photo engine engineered specifically for low-RAM (1GB) legacy Rockchip / Allwinner frames.

[![Home HQ Dashboard running on Android Photo Frame](docs/images/dashboard-on-frame.jpg)](https://github.com/nnishad/photo-frame-dashboard)

---

## Highlights

* **Ambient Home Intelligence Dashboard**: Minimalist typography, zero-blink surgical DOM updates, and 4 refined architectural themes: **Botanical** (default), **Slate**, **Noir**, and **Linen**.
* **Fresco Native Photo Engine**: Offloads image decoding from the WebView process into native C++/Java memory pools using Facebook Fresco (`com.facebook.fresco:fresco:2.6.0`). Eliminates WebView memory spikes, cache leaks, and out-of-memory crashes on budget RK3126 / RK3128 devices.
* **Smart Portrait Photo & Video Pairing**: Automatically pairs vertical portrait photos and portrait videos side-by-side in balanced diptych and triptych museum layouts with 10px gallery mats and floating weather capsules.
* **Embedded LAN Server & Studio PWA (Port 8766)**: Built-in local HTTP server running on the frame. Open `http://<frame-ip>:8766` on any phone or laptop to upload photos, stream videos, configure themes, set quiet hours, and edit watchlists.
* **Client-Side H.264 Video Compression**: The Mobile Studio PWA automatically transcodes mobile `.mov` and `.mp4` videos directly in-browser using WebCodecs & `mp4-muxer` to 1280×800 Baseline H.264 for smooth hardware decoding.
* **Enterprise Guest Wi-Fi QR Modal**: One-tap footer Wi-Fi button opens a centered, high-contrast QR code modal. Automatically retrieves the connected Wi-Fi SSID and password directly from the frame's `/data/misc/wifi/wpa_supplicant.conf` via `su` so guests can join in seconds.
* **Full Offline Operation (Port 8765)**: The entire dashboard is bundled inside the APK assets and served via an internal loopback server at `http://127.0.0.1:8765/`. No external web server required.
* **Kiosk Controls & Touch Gestures**: Pull-out menu handle on the left edge or hold two fingers for 1.5 seconds to access system settings, launcher, Wi-Fi configuration, and dashboard reload.

---

## Dashboard Architecture

```
photo-frame-dashboard/
├── dashboard/                     # Web Dashboard & Studio PWA
│   ├── index.html                 # Main kiosk dashboard shell
│   ├── css/signal-v6.css          # Core dashboard layout, tokens & 4 themes
│   ├── js/signal-v6.js            # Live feeds, ticker charts, photo scheduler & DOM patcher
│   ├── public/remote.html         # Home HQ Studio mobile controller PWA (port 8766)
│   ├── public/mp4-muxer.js        # Client-side video muxer for WebCodecs
│   └── vite.config.js             # Vite build configuration (WebView 80+ target)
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
└── docs/                          # Hardware teardowns, rooting guides & device records
```

---

## Features & Pages

### 1. Home Dashboard
* **Real-time Clock & Calendar**: Automatically formatted to your configured timezone.
* **Ambient 7-Day Weather**: Current temperature, "feels like", wind speed, precipitation probability, and daily forecast bars powered by Open-Meteo.
* **Today's Intelligence**: Automated cycling of top curated stories from BBC News, Hacker News, and GitHub Discovery with reading-pace adaptation.
* **London Transport**: Real-time status indicators for 8 major lines (Central, DLR, Jubilee, Northern, Piccadilly, District, Elizabeth, Victoria).
* **Market Pulse**: Real-time indices and asset tracking with animated SVG sparklines (S&P 500, NASDAQ, FTSE 100, Nvidia, Bitcoin, GBP/USD).
* **Ambient Photo Frame**: Clean museum placard displaying the latest photo, date, and geolocation.

### 2. Hacker News & World News
* Dedicated tabs providing distraction-free reading of top Hacker News stories (scores, comments, author) and international news headlines.

### 3. Markets Watchlist (Interactive 1D–5Y Charts)
* Full-screen 16-ticker financial market dashboard.
* Dynamic timeframe selection: **1D**, **1W**, **YTD**, **1Y**, and **5Y** price movement charts with high/low bounds, net change, and percentage movement.
* Tickers can be fully customized from the Studio PWA.

### 4. Ambient Photos Gallery
* Fullscreen photo experience with optional diptych/triptych multi-photo arrangements.
* Museum placard displaying capture date, GPS place name, and a floating ambient weather/clock pill.
* Automatically pauses rotation when interacting with tabs or when paused from the footer.

### 5. Enterprise Guest Wi-Fi Modal
* Click the **Wi-Fi** icon in the bottom-right footer to launch the popup.
* **Left Column**: High-resolution, unclipped QR code with a 2-module ZXing quiet zone. Point any iOS or Android camera to connect instantly without typing.
* **Right Column**: Clear network details showing Network Name (SSID) and Password in bold monospace font for manual entry, plus security standard (WPA/WPA2).
* **Zero Configuration**: Automatically extracts the Wi-Fi credentials of the network the frame is already connected to via root (`su`), or accepts a custom guest network configured via the Studio PWA.

---

## Home HQ Studio (Mobile Remote PWA)

Access the management interface from any phone or computer on the same Wi-Fi network:

```
http://<frame-ip>:8766
```

*(You can also scan the "Home HQ Studio" QR code by clicking the left-edge menu handle on the frame).*

* **Media Library**: Upload photos and videos directly from your mobile camera roll.
* **In-Browser Video Transcoder**: Videos are automatically transcoded to 1280×800 H.264 Baseline directly on your phone using WebCodecs before uploading, ensuring smooth playback without taxing the frame's hardware.
* **Theme Selector**: Instantly switch between `Botanical`, `Slate`, `Noir`, and `Linen` themes.
* **Quiet Hours**: Define night hours (e.g., 23:00 to 07:00) where the dashboard automatically dims to 38% opacity and reduces screen brightness.
* **Slideshow Timers**: Configure rotation intervals for the Home screen, tabs, and photo slides.
* **Guest Wi-Fi Setup**: Override the guest Wi-Fi SSID, password, and security type.

---

## Getting Started

### Prerequisites

* **Node.js** (v18 or higher)
* **Java Development Kit** (JDK 17 or 21)
* **Android SDK** (Platforms 28 and 35, Build Tools 34.0.0+)
* **ADB** installed and accessible in your system `PATH`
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

The build script automatically bundles the compiled `dashboard/dist/` site into the APK's assets so the frame can run offline.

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
2. Confirm ADB connectivity:
   ```bash
   adb devices
   ```
3. Install the APK and launch it:
   ```bash
   adb install -r dashboard/kiosk/build/homehq.apk
   adb shell am start -n com.wesbos.homehq/.MainActivity
   ```

---

## Kiosk Navigation & Shortcuts

* **Open Kiosk Menu**: Tap the semi-transparent tab `›` on the middle of the left edge of the screen, or hold two fingers 1.5 seconds anywhere on the screen.
  * **Home HQ Studio QR**: Scan to open the remote PWA on your phone.
  * **Reload Dashboard**: Refreshes the web view.
  * **Wi-Fi Settings**: Opens Android's native Wi-Fi settings to connect to a new network.
  * **Android Settings**: Opens the system settings app.
  * **Open Launcher**: Switches to an alternate launcher if installed.
* **Pause Slideshow**: Tap the `Ⅱ` button at the bottom right of the footer to freeze auto-rotation; tap `▶` to resume.
* **Guest Wi-Fi QR**: Tap the `📶` button at the bottom right of the footer to display the guest connection modal.

---

## Supported Frames & Hardware Unlocking

This project was built and battle-tested on the **Kodak RCF-1018F** (10.1" 1280×800 IPS, Rockchip RK3128, Android 6.0.1) and is compatible with dozens of budget digital photo frames.

To unlock, root, and configure your specific frame model, refer to the extensive hardware documentation in `docs/`:

* **[Device Index](docs/devices.md)**: Hardware database across Allwinner A33, Allwinner A133, and Rockchip RK3126/RK3128/RK3326/RK3566 frames.
* **[BIUFRAME Setup Guide](docs/biuframe-setup-guide.md)**: Step-by-step setup for Rockchip RK3126 frames.
* **[PF1007L / Allwinner A33 Guide](docs/pf1007l-start-here.md)**: Bootloader and network ADB instructions for A33 frames.
* **[Frame Security](SECURITY.md)**: Containment, vendor update isolation, and safe operation notes.

---

## License

MIT License. See [LICENSE](LICENSE) for details.
