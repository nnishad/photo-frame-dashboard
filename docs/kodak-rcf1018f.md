# Kodak RCF-1018F

Tested on one unit from a Windows 11 PC. Result: Home HQ running locally with bundled dashboard, verified partition backups, vendor/updater bloatware disabled, and persistent authorized USB ADB.

## Tested firmware

| Field | Value |
| --- | --- |
| Model (`ro.product.model`) | `RCF-1018F` |
| Build display ID (`ro.build.display.id`) | `QY01V1.0.1` |
| Manufacturer / SoC | `rockchip` / Rockchip RK3126 (`rk312x`) |
| Android / ABI / RAM | 6.0.1 / `armeabi-v7a` / 1 GiB (`1021760 kB`) |
| Internal Storage | 32 GB eMMC (`/data` ~27.2G) |
| Fingerprint | `rockchip/rk312x/rk312x:6.0.1/MXC89K/user.zfc.20241130.092715:user/release-keys` |
| Display | 1280×800, density 160 |
| System WebView | `com.google.android.webview` `80.0.3987.132` |
| Root / SELinux | `/system/xbin/su` (`uid=0`), Permissive |
| Low-RAM filter XML | `/system/etc/lowmem_package_filter.xml` not present on this build |

Compared to the older `RCF-1018W` (`QY10V1.0.1`, 2017 build), this 2024 `QY01V1.0.1` build ships with Google WebView 80.0.3987.132 instead of Android WebView 44, and does not include `/system/etc/lowmem_package_filter.xml`.

## 1. Get ADB

1. In Kodak Settings, repeatedly tap the **MAC-address row** to open the Android launcher.
2. In Android **Settings → About tablet**, tap **Build number** seven times, then enable **USB debugging** in **Developer options**.
3. Before USB debugging is enabled, the frame enumerates over USB only as MTP (`VID_2207&PID_0001`). Once USB debugging is enabled, it switches to composite MTP + ADB (`VID_2207&PID_0011`).
4. On Kodak firmware, `com.android.systemui` may be disabled by default, preventing the RSA authorization dialog from appearing (`adb devices` stays `unauthorized`). Copy `kodak-recovery.apk` to the frame's `Download` folder (via MTP or microSD), install it with **ApkInstaller**, open **Kodak Recovery → Check root → Enable System UI**, and reconnect USB to approve the computer.

Verify:

```sh
adb shell getprop ro.product.model
adb shell getprop ro.build.fingerprint
adb shell su -c id
```

## 2. Partition layout and backup

From `/proc/cmdline`:

```text
mtdparts=rk29xxnand:0x00002000@0x00002000(uboot),0x00002000@0x00004000(misc),0x00008000@0x00006000(resource),0x00006000@0x0000E000(kernel),0x00006000@0x00014000(boot),0x00010000@0x0001A000(recovery),0x00020000@0x0002A000(backup),0x00040000@0x0004A000(cache),0x00008000@0x0008A000(metadata),0x00002000@0x00092000(kpanic),0x00200000@0x00094000(system),0x00020000@0x00294000(radical_update),-@0x002B4000(userdata)
```

`userdata` begins at sector `0x002B4000` (`2,834,432` sectors / `1,451,229,184` bytes).

Key partitions backed up from `/dev/block/mmcblk0p1`–`p7` via `dd` + `adb pull` with SHA-256 verification:

- `uboot.img` (`mmcblk0p1`, 4 MiB)
- `misc.img` (`mmcblk0p2`, 4 MiB)
- `resource.img` (`mmcblk0p3`, 16 MiB)
- `kernel.img` (`mmcblk0p4`, 12 MiB)
- `boot.img` (`mmcblk0p5`, 12 MiB)
- `recovery.img` (`mmcblk0p6`, 32 MiB)
- `backup.img` (`mmcblk0p7`, 64 MiB)

## 3. Kiosk installation and configuration

No `/system` files or flash partitions were modified. Home HQ was built on Windows with the Vite dashboard bundled (`KIOSK_SITE=...` serving `http://127.0.0.1:8765/`) and installed via ADB:

```sh
adb install -r dashboard/kiosk/build/homehq.apk
adb shell am start -n com.wesbos.homehq/.MainActivity --es url 'http://127.0.0.1:8765/' --ez menu_button true --ez home true
adb shell settings put secure enabled_accessibility_services com.wesbos.homehq/.NavigationService
adb shell settings put secure accessibility_enabled 1
```

## 4. Disabled vendor and optional packages

All packages were disabled non-destructively using `su -c 'pm disable <package>'` (original APKs and app data remain intact):

| Package | Purpose |
| --- | --- |
| `com.cloudhearing.digital.kodakframe.android` | Stock Kodak photo frame app |
| `com.adups.fota` | ADUPS background OTA updater |
| `android.rockchip.update.service` | Rockchip update service |
| `com.qg.licensecode` | License verification |
| `com.cghs.stresstest` | Factory stress test |
| `com.zediel.pcbtest` | Factory PCB test |
| `android.rk.RockVideoPlayer` | Stock video player |
| `jp.co.omronsoft.openwnn` | Unused Japanese IME |
| `com.android.dreams.phototable` | Photo table screensaver |
| `com.android.rk.mediafloat` | Floating media overlay |
| `com.android.phasebeam` | Live wallpaper |
| `com.android.noisefield` | Live wallpaper |
| `com.android.wallpaper.livepicker` | Live wallpaper picker |
| `com.android.wallpaper.holospiral` | Live wallpaper |

## 5. Reverting back to stock

Because no `/system` files or partitions were overwritten, all changes are **fully reversible** over ADB:

```sh
# 1. Re-enable all disabled stock/vendor packages
for pkg in \
  com.cloudhearing.digital.kodakframe.android \
  com.adups.fota \
  android.rockchip.update.service \
  com.qg.licensecode \
  com.cghs.stresstest \
  com.zediel.pcbtest \
  android.rk.RockVideoPlayer \
  jp.co.omronsoft.openwnn \
  com.android.dreams.phototable \
  com.android.rk.mediafloat \
  com.android.phasebeam \
  com.android.noisefield \
  com.android.wallpaper.livepicker \
  com.android.wallpaper.holospiral; do
  adb shell "su -c 'pm enable $pkg'"
done

# 2. Clear Home HQ accessibility service and Home alias, then uninstall
adb shell settings put secure enabled_accessibility_services null
adb shell settings put secure accessibility_enabled 0
adb shell am start -n com.wesbos.homehq/.MainActivity --ez home false
adb uninstall com.wesbos.homehq

# 3. (Optional) Disable System UI again if restoring exact stock lock-down
# adb shell "su -c 'pm disable com.android.systemui'"

# 4. Reboot into stock Kodak frame
adb reboot
```
