package com.wesbos.homehq;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.net.http.SslError;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.SslErrorHandler;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Full-screen kiosk WebView for the Home HQ wall tablet.
 * - Immersive mode hides the status + navigation bars (true 1280x800).
 * - Controls: hold two fingers still on the screen for 1.5s for launcher/settings/Wi-Fi/reload.
 *   Optional single-tap Menu button: launch with --ez menu_button true (false removes it).
 * - Offline: a failed page load shows a native screen instead of WebView's error page (which
 *   prints the full URL, including any token in it). With no Wi-Fi it offers Wi-Fi settings.
 * - Remote debugging is OFF unless launched with the debug extra (every app on this device
 *   gets root, so the devtools socket should only exist while actively debugging):
 *     adb shell am start -n com.wesbos.homehq/.MainActivity --ez debug true
 * - Launch with a URL: adb shell am start -a android.intent.action.VIEW -d <url> -n com.wesbos.homehq/.MainActivity
 * - Set the saved URL, used on every later launch: adb shell am start -n com.wesbos.homehq/.MainActivity --es url <url>
 * - A site bundled at build time (KIOSK_SITE) is answered at http://127.0.0.1:8765/ from the
 *   APK's assets/site/, with no server; every other URL goes to the network as usual.
 * - Offer the kiosk as a Home app (--ez home false undoes it), then pick it:
 *     adb shell am start -n com.wesbos.homehq/.MainActivity --ez home true
 *     adb shell cmd package set-home-activity com.wesbos.homehq/.Home
 * - Or keep the vendor Home app and open the kiosk after boot (--ez boot false undoes it; Android 10+
 *   also needs: adb shell appops set com.wesbos.homehq SYSTEM_ALERT_WINDOW allow):
 *     adb shell am start -n com.wesbos.homehq/.MainActivity --ez boot true
 * - Wi-Fi with a sign-in page (captive portal): when the dashboard can't load on Wi-Fi, the kiosk
 *   checks for one and shows it, so the terms can be accepted; then it returns to the dashboard.
 */
public class MainActivity extends Activity {
  static final String TAG = "HomeHQ";
  static final String DEFAULT_URL = "https://home-dashboard.wesbos.workers.dev/";
  static final String PREFS = "kiosk";
  static final String PREF_URL = "url";
  static final String PREF_MENU_BUTTON = "menu_button";
  static final String PREF_BOOTANIM_EXIT = "bootanim_exit";
  static final long EXIT_HOLD_MS = 1500;
  static final int CANCEL_POINTER_IDS = 10; // touch ids 0-9
  static final long RETRY_MS = 5000;
  static final long STALL_MS = 15000;
  static final long NAV_CHECK_MS = 5000;
  static final long NAV_REBIND_MS = 1000;
  static final float EXIT_SLOP_PX = 60;
  static final String LOCAL_HOST = "127.0.0.1";
  static final int LOCAL_PORT = 8765;
  static final String LOCAL_ASSETS = "site";
  // Android's own captive portal check: 204 when online, anything else when a portal answers.
  // Plain HTTP so a portal can redirect it, and so it works before the clock is set.
  static final String PORTAL_PROBE = "http://connectivitycheck.gstatic.com/generate_204";
  static final int PROBE_TIMEOUT_MS = 10000;
  static final long PORTAL_CHECK_MS = 5000;
  static final long PORTAL_GIVE_UP_MS = 10 * 60 * 1000;
  static final int PROBE_ONLINE = 0, PROBE_PORTAL = 1, PROBE_FAILED = 2;
  static final long TIME_NUDGE_MS = 60 * 1000;

  private WebView web;
  private FrescoPhotoView frescoPhotoView;
  private Button menuButton;
  private LocalServer localServer;
  private Thread bootanimThread;
  private final Handler handler = new Handler(Looper.getMainLooper());
  // Not cleared in onDestroy, so a navigation rebind that has started always finishes.
  private final Handler rebindHandler = new Handler(Looper.getMainLooper());
  private final int[] exitIds = new int[2];
  private final float[] exitX = new float[2];
  private final float[] exitY = new float[2];
  private boolean exitArmed;
  private String retryUrl;
  private String mainUrl;
  private boolean pageFailed;
  // A retry is queued: keep the offline screen up until it runs, even if the failed load "finishes".
  private boolean retryPending;
  private boolean resumed;
  private LinearLayout offline;
  private TextView offlineTitle, offlineText;
  private Button signIn;
  // Captive portal: found by the last probe, on screen, closed by the owner, or its page failed.
  private boolean probing, portalFound, portalMode, portalDismissed, portalFailed;
  private long portalSince;
  private long lastTimeNudge = -TIME_NUDGE_MS;
  private LinearLayout portalBar;
  private TextView portalText;
  private LinearLayout navBar;
  private TextView navUrlText;

  private final Runnable retry = new Runnable() {
    @Override
    public void run() {
      if (!resumed) return;
      retryPending = false;
      if (retryUrl == null) return;
      load(retryUrl);
      // A retry started while Wi-Fi is joining can hang for about a minute with no error and no
      // finish, so no further retry is posted. Start a new one if it is still pending.
      handler.removeCallbacks(stall);
      handler.postDelayed(stall, STALL_MS);
    }
  };

  private final Runnable stall = new Runnable() {
    @Override
    public void run() {
      if (!resumed || retryUrl == null || offline.getVisibility() != View.VISIBLE) return;
      Log.w(TAG, "Retry still pending after " + STALL_MS + " ms, starting a new one");
      retry.run();
    }
  };

  // On frames that start Wi-Fi after boot, the error screen is up when Wi-Fi connects. Retry then,
  // and correct the "Connect to Wi-Fi?" text, instead of waiting for the next error.
  private final BroadcastReceiver networkChange = new BroadcastReceiver() {
    @Override
    public void onReceive(Context context, Intent intent) {
      if (!resumed || retryUrl == null || offline.getVisibility() != View.VISIBLE || !wifiConnected()) return;
      Log.i(TAG, "Wi-Fi connected or clock changed, retrying now");
      showOffline();
      handler.removeCallbacks(retry);
      handler.removeCallbacks(stall);
      retryPending = true;
      handler.post(retry);
    }
  };

  // While the sign-in page is up, check every few seconds whether the frame is online yet.
  private final Runnable portalCheck = this::checkPortal;

  private Bitmap buildQrBitmap(String text, int sizePx) {
    return buildQrBitmap(text, sizePx, 1);
  }

  private Bitmap buildQrBitmap(String text, int sizePx, int margin) {
    try {
      java.util.EnumMap<EncodeHintType, Object> hints = new java.util.EnumMap<>(EncodeHintType.class);
      hints.put(EncodeHintType.MARGIN, margin);
      BitMatrix m = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, sizePx, sizePx, hints);
      int w = m.getWidth(), h = m.getHeight();
      int[] px = new int[w * h];
      int fg = Color.rgb(18, 22, 20), bg = Color.rgb(248, 247, 243);
      for (int y = 0; y < h; y++) {
        for (int x = 0; x < w; x++) {
          px[y * w + x] = m.get(x, y) ? fg : bg;
        }
      }
      return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    } catch (Exception e) {
      return null;
    }
  }

  private int[] themeColors() {
    String t = "botanical";
    try {
      if (localServer != null) t = localServer.readStateObject().optString("theme", "botanical");
    } catch (Exception ignored) {}
    // [panel, surface2, border, ink, muted, accent, accentInk]
    if ("slate".equals(t)) {
      return new int[] { Color.rgb(18, 24, 34), Color.rgb(28, 38, 54), Color.rgb(46, 62, 84),
          Color.rgb(238, 243, 248), Color.rgb(140, 155, 176), Color.rgb(156, 196, 228), Color.rgb(10, 14, 20) };
    }
    if ("noir".equals(t)) {
      return new int[] { Color.rgb(17, 17, 17), Color.rgb(30, 30, 30), Color.rgb(52, 52, 52),
          Color.rgb(245, 245, 243), Color.rgb(148, 148, 144), Color.rgb(232, 194, 141), Color.rgb(7, 7, 7) };
    }
    if ("linen".equals(t)) {
      return new int[] { Color.rgb(247, 244, 236), Color.rgb(226, 220, 208), Color.rgb(205, 198, 184),
          Color.rgb(27, 26, 23), Color.rgb(109, 105, 95), Color.rgb(46, 107, 78), Color.rgb(247, 244, 236) };
    }
    return new int[] { Color.rgb(21, 30, 25), Color.rgb(27, 39, 32), Color.rgb(42, 60, 49),
        Color.rgb(243, 242, 233), Color.rgb(152, 168, 155), Color.rgb(178, 217, 184), Color.rgb(12, 20, 15) };
  }

  private Button makeDialogBtn(String label, boolean accent, int[] th, View.OnClickListener click) {
    Button b = new Button(this);
    b.setText(label);
    b.setAllCaps(false);
    b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
    b.setTextColor(accent ? th[6] : th[3]);
    b.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
    b.setPadding(dp(16), 0, dp(16), 0);
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(accent ? th[5] : th[1]);
    bg.setCornerRadius(dp(10));
    bg.setStroke(dp(1), accent ? th[5] : th[2]);
    b.setBackground(bg);
    b.setOnClickListener(click);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, dp(44));
    lp.bottomMargin = dp(8);
    b.setLayoutParams(lp);
    return b;
  }

  private final Runnable showControls = new Runnable() {
    @Override
    public void run() {
      exitArmed = false;
      handler.removeCallbacks(showControls);
      Log.i(TAG, "Opening kiosk controls");
      cancelPageTouches();
      int[] th = themeColors();
      String studioUrl = "http://" + LocalServer.getLocalIp() + ":" + LocalServer.PORT;
      Dialog dlg = new Dialog(MainActivity.this);
      dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
      dlg.setCanceledOnTouchOutside(true);

      LinearLayout card = new LinearLayout(MainActivity.this);
      card.setOrientation(LinearLayout.HORIZONTAL);
      card.setGravity(Gravity.CENTER_VERTICAL);
      card.setPadding(dp(22), dp(22), dp(22), dp(22));
      GradientDrawable cardBg = new GradientDrawable();
      cardBg.setColor(th[0]);
      cardBg.setCornerRadius(dp(16));
      cardBg.setStroke(dp(1), th[2]);
      card.setBackground(cardBg);

      // Left column: QR Code for Home HQ Studio
      LinearLayout left = new LinearLayout(MainActivity.this);
      left.setOrientation(LinearLayout.VERTICAL);
      left.setGravity(Gravity.CENTER_HORIZONTAL);
      left.setPadding(0, 0, dp(22), 0);

      TextView qrEyebrow = new TextView(MainActivity.this);
      qrEyebrow.setText("HOME HQ STUDIO");
      qrEyebrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
      qrEyebrow.setLetterSpacing(0.14f);
      qrEyebrow.setTextColor(th[5]);
      qrEyebrow.setPadding(0, 0, 0, dp(10));
      left.addView(qrEyebrow);

      FrameLayout qrWrap = new FrameLayout(MainActivity.this);
      qrWrap.setPadding(dp(10), dp(10), dp(10), dp(10));
      GradientDrawable qrWrapBg = new GradientDrawable();
      qrWrapBg.setColor(Color.rgb(245, 244, 238));
      qrWrapBg.setCornerRadius(dp(12));
      qrWrapBg.setStroke(dp(1), th[2]);
      qrWrap.setBackground(qrWrapBg);
      ImageView qrImg = new ImageView(MainActivity.this);
      Bitmap qrBmp = buildQrBitmap(studioUrl, dp(172));
      if (qrBmp != null) qrImg.setImageBitmap(qrBmp);
      qrWrap.addView(qrImg, new FrameLayout.LayoutParams(dp(172), dp(172)));
      left.addView(qrWrap);

      TextView qrUrl = new TextView(MainActivity.this);
      qrUrl.setText(studioUrl);
      qrUrl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
      qrUrl.setTextColor(th[3]);
      qrUrl.setPadding(0, dp(10), 0, dp(2));
      left.addView(qrUrl);

      TextView qrHint = new TextView(MainActivity.this);
      qrHint.setText("Scan to open remote & upload");
      qrHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
      qrHint.setTextColor(th[4]);
      left.addView(qrHint);
      card.addView(left, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

      // Right column: Quick Controls
      LinearLayout right = new LinearLayout(MainActivity.this);
      right.setOrientation(LinearLayout.VERTICAL);
      TextView ctrlEyebrow = new TextView(MainActivity.this);
      ctrlEyebrow.setText("FRAME CONTROLS");
      ctrlEyebrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
      ctrlEyebrow.setLetterSpacing(0.14f);
      ctrlEyebrow.setTextColor(th[5]);
      ctrlEyebrow.setPadding(0, 0, 0, dp(10));
      right.addView(ctrlEyebrow);

      right.addView(makeDialogBtn("Reload Dashboard", true, th, v -> { dlg.dismiss(); web.reload(); }));
      right.addView(makeDialogBtn("Wi-Fi Settings", false, th, v -> { dlg.dismiss(); openWifiSettings(); }));
      right.addView(makeDialogBtn("Android Settings", false, th, v -> { dlg.dismiss(); startActivity(new Intent(Settings.ACTION_SETTINGS)); }));
      right.addView(makeDialogBtn("Open Launcher", false, th, v -> { dlg.dismiss(); openLauncher(); }));
      Button closeBtn = makeDialogBtn("Close", false, th, v -> dlg.dismiss());
      ((LinearLayout.LayoutParams) closeBtn.getLayoutParams()).bottomMargin = 0;
      right.addView(closeBtn);

      card.addView(right, new LinearLayout.LayoutParams(dp(250), LinearLayout.LayoutParams.WRAP_CONTENT));

      dlg.setContentView(card);
      if (dlg.getWindow() != null) {
        dlg.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
      }
      dlg.show();
    }
  };

  private static String escapeWifiField(String s) {
    if (s == null) return "";
    StringBuilder sb = new StringBuilder(s.length());
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '\\' || c == ';' || c == ',' || c == '"' || c == ':') sb.append('\\');
      sb.append(c);
    }
    return sb.toString();
  }

  private String detectConnectedSsid() {
    try {
      WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
      if (wm != null) {
        WifiInfo info = wm.getConnectionInfo();
        if (info != null) {
          String ssid = info.getSSID();
          if (ssid != null) {
            if (ssid.startsWith("\"") && ssid.endsWith("\"") && ssid.length() >= 2) {
              ssid = ssid.substring(1, ssid.length() - 1);
            }
            if (!ssid.isEmpty() && !"<unknown ssid>".equalsIgnoreCase(ssid) && !"0x".equalsIgnoreCase(ssid)) {
              return ssid;
            }
          }
        }
      }
    } catch (Throwable ignored) {}
    return "";
  }

  private static String[] readSavedWifiCredentials(String targetSsid) {
    if (targetSsid == null || targetSsid.isEmpty()) return null;
    try {
      Process p = Runtime.getRuntime().exec(new String[] { "su", "-c", "cat /data/misc/wifi/wpa_supplicant.conf" });
      java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()));
      String line;
      String curSsid = null;
      String curPsk = null;
      String curKeyMgmt = "WPA-PSK";
      while ((line = reader.readLine()) != null) {
        line = line.trim();
        if (line.startsWith("network={")) {
          curSsid = null;
          curPsk = null;
          curKeyMgmt = "WPA-PSK";
        } else if (line.startsWith("ssid=\"")) {
          int end = line.lastIndexOf('"');
          if (end > 6) curSsid = line.substring(6, end);
        } else if (line.startsWith("psk=\"")) {
          int end = line.lastIndexOf('"');
          if (end > 5) curPsk = line.substring(5, end);
        } else if (line.startsWith("key_mgmt=")) {
          curKeyMgmt = line.substring(9).trim();
        } else if (line.equals("}")) {
          if (targetSsid.equals(curSsid)) {
            p.destroy();
            return new String[] { curPsk != null ? curPsk : "", curKeyMgmt };
          }
        }
      }
      p.waitFor();
    } catch (Throwable ignored) {}
    return null;
  }

  private volatile String cachedWifiSsid = "";
  private volatile String cachedWifiPass = "";
  private volatile String cachedWifiSec = "WPA";
  private volatile String cachedWifiPayload = "";
  private volatile Bitmap cachedWifiQrBmp = null;

  private void prewarmWifiQr() {
    new Thread(() -> {
      try {
        String ssid = "";
        String password = "";
        String security = "WPA";
        if (localServer != null) {
          org.json.JSONObject state = localServer.readStateObject();
          org.json.JSONObject gw = state.optJSONObject("guest_wifi");
          if (gw != null) {
            ssid = gw.optString("ssid", "").trim();
            password = gw.optString("password", "");
            security = gw.optString("security", "WPA").trim();
          }
        }
        if (ssid.isEmpty()) ssid = detectConnectedSsid();
        if (password.isEmpty() && !ssid.isEmpty()) {
          String[] saved = readSavedWifiCredentials(ssid);
          if (saved != null) {
            password = saved[0];
            if (saved.length > 1 && saved[1] != null && !saved[1].isEmpty()) {
              security = saved[1].contains("NONE") ? "nopass" : "WPA";
            }
          }
        }
        String sec = ("nopass".equalsIgnoreCase(security) || password.isEmpty())
            ? "nopass" : security.toUpperCase(java.util.Locale.US);
        String payload = ssid.isEmpty() ? "" : ("WIFI:T:" + sec + ";S:" + escapeWifiField(ssid)
            + ";P:" + ("nopass".equals(sec) ? "" : escapeWifiField(password)) + ";;");
        Bitmap bmp = (!payload.isEmpty() && payload.equals(cachedWifiPayload) && cachedWifiQrBmp != null)
            ? cachedWifiQrBmp
            : (!payload.isEmpty() ? buildQrBitmap(payload, dp(190), 2) : null);
        cachedWifiSsid = ssid;
        cachedWifiPass = password;
        cachedWifiSec = security;
        cachedWifiPayload = payload;
        cachedWifiQrBmp = bmp;
      } catch (Throwable ignored) {}
    }, "HomeHQ-WifiWarm").start();
  }

  private void showWifiQrDialog() {
    cancelPageTouches();
    int[] th = themeColors();
    String ssid = cachedWifiSsid;
    String password = cachedWifiPass;
    String security = cachedWifiSec;
    Bitmap prewarmedBmp = cachedWifiQrBmp;
    if (ssid.isEmpty()) {
      if (localServer != null) {
        org.json.JSONObject gw = localServer.readStateObject().optJSONObject("guest_wifi");
        if (gw != null) {
          ssid = gw.optString("ssid", "").trim();
          password = gw.optString("password", "");
          security = gw.optString("security", "WPA").trim();
        }
      }
      if (ssid.isEmpty()) ssid = detectConnectedSsid();
      if (password.isEmpty() && !ssid.isEmpty()) {
        String[] saved = readSavedWifiCredentials(ssid);
        if (saved != null) {
          password = saved[0];
          if (saved.length > 1 && saved[1] != null && !saved[1].isEmpty()) {
            security = saved[1].contains("NONE") ? "nopass" : "WPA";
          }
        }
      }
    }
    prewarmWifiQr();

    Dialog dlg = new Dialog(MainActivity.this);
    dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
    dlg.setCanceledOnTouchOutside(true);

    LinearLayout card = new LinearLayout(MainActivity.this);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setPadding(dp(28), dp(24), dp(28), dp(24));
    GradientDrawable cardBg = new GradientDrawable();
    cardBg.setColor(th[0]);
    cardBg.setCornerRadius(dp(18));
    cardBg.setStroke(dp(1), th[2]);
    card.setBackground(cardBg);

    // Header
    LinearLayout header = new LinearLayout(MainActivity.this);
    header.setOrientation(LinearLayout.VERTICAL);
    header.setPadding(0, 0, 0, dp(14));

    TextView eyebrow = new TextView(MainActivity.this);
    eyebrow.setText("GUEST WI-FI ACCESS");
    eyebrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
    eyebrow.setLetterSpacing(0.16f);
    eyebrow.setTypeface(null, android.graphics.Typeface.BOLD);
    eyebrow.setTextColor(th[5]);
    header.addView(eyebrow);

    TextView title = new TextView(MainActivity.this);
    title.setText("Connect to Network");
    title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
    title.setTypeface(null, android.graphics.Typeface.BOLD);
    title.setTextColor(th[3]);
    title.setPadding(0, dp(2), 0, dp(2));
    header.addView(title);

    TextView subtitle = new TextView(MainActivity.this);
    subtitle.setText("Scan the QR code with your phone camera, or enter credentials manually.");
    subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
    subtitle.setTextColor(th[4]);
    header.addView(subtitle);
    card.addView(header);

    // Horizontal Divider
    View divider = new View(MainActivity.this);
    divider.setBackgroundColor(th[2]);
    LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
    divLp.bottomMargin = dp(18);
    divider.setLayoutParams(divLp);
    card.addView(divider);

    // Two-Column Body
    LinearLayout body = new LinearLayout(MainActivity.this);
    body.setOrientation(LinearLayout.HORIZONTAL);
    body.setGravity(Gravity.CENTER_VERTICAL);

    if (!ssid.isEmpty()) {
      String sec = ("nopass".equalsIgnoreCase(security) || password.isEmpty())
          ? "nopass"
          : security.toUpperCase(java.util.Locale.US);
      String payload = "WIFI:T:" + sec + ";S:" + escapeWifiField(ssid)
          + ";P:" + ("nopass".equals(sec) ? "" : escapeWifiField(password)) + ";;";

      // Left Column: QR Code
      LinearLayout leftCol = new LinearLayout(MainActivity.this);
      leftCol.setOrientation(LinearLayout.VERTICAL);
      leftCol.setGravity(Gravity.CENTER_HORIZONTAL);

      FrameLayout qrWrap = new FrameLayout(MainActivity.this);
      qrWrap.setPadding(dp(14), dp(14), dp(14), dp(14));
      GradientDrawable qrWrapBg = new GradientDrawable();
      qrWrapBg.setColor(Color.rgb(248, 247, 243));
      qrWrapBg.setCornerRadius(dp(14));
      qrWrapBg.setStroke(dp(1), th[2]);
      qrWrap.setBackground(qrWrapBg);

      ImageView qrImg = new ImageView(MainActivity.this);
      Bitmap qrBmp = (prewarmedBmp != null && payload.equals(cachedWifiPayload))
          ? prewarmedBmp
          : buildQrBitmap(payload, dp(190), 2);
      if (qrBmp != null) qrImg.setImageBitmap(qrBmp);
      qrWrap.addView(qrImg, new FrameLayout.LayoutParams(dp(190), dp(190)));
      leftCol.addView(qrWrap);

      TextView scanHint = new TextView(MainActivity.this);
      scanHint.setText("POINT CAMERA TO JOIN");
      scanHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
      scanHint.setLetterSpacing(0.12f);
      scanHint.setTypeface(null, android.graphics.Typeface.BOLD);
      scanHint.setTextColor(th[5]);
      scanHint.setPadding(0, dp(10), 0, 0);
      leftCol.addView(scanHint);

      TextView scanSub = new TextView(MainActivity.this);
      scanSub.setText("iOS & Android compatible");
      scanSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
      scanSub.setTextColor(th[4]);
      scanSub.setPadding(0, dp(2), 0, 0);
      leftCol.addView(scanSub);

      body.addView(leftCol, new LinearLayout.LayoutParams(dp(220), LinearLayout.LayoutParams.WRAP_CONTENT));

      // Vertical Separator
      View vSep = new View(MainActivity.this);
      vSep.setBackgroundColor(th[2]);
      LinearLayout.LayoutParams vSepLp = new LinearLayout.LayoutParams(dp(1), dp(250));
      vSepLp.leftMargin = dp(24);
      vSepLp.rightMargin = dp(24);
      body.addView(vSep, vSepLp);

      // Right Column: Manual Connection Details
      LinearLayout rightCol = new LinearLayout(MainActivity.this);
      rightCol.setOrientation(LinearLayout.VERTICAL);

      TextView rightEyebrow = new TextView(MainActivity.this);
      rightEyebrow.setText("MANUAL DETAILS");
      rightEyebrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
      rightEyebrow.setLetterSpacing(0.14f);
      rightEyebrow.setTypeface(null, android.graphics.Typeface.BOLD);
      rightEyebrow.setTextColor(th[5]);
      rightEyebrow.setPadding(0, 0, 0, dp(8));
      rightCol.addView(rightEyebrow);

      // Network Name
      TextView ssidLabel = new TextView(MainActivity.this);
      ssidLabel.setText("NETWORK NAME (SSID)");
      ssidLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
      ssidLabel.setLetterSpacing(0.08f);
      ssidLabel.setTextColor(th[4]);
      rightCol.addView(ssidLabel);

      LinearLayout ssidBox = new LinearLayout(MainActivity.this);
      ssidBox.setPadding(dp(14), dp(10), dp(14), dp(10));
      GradientDrawable ssidBoxBg = new GradientDrawable();
      ssidBoxBg.setColor(th[1]);
      ssidBoxBg.setCornerRadius(dp(8));
      ssidBoxBg.setStroke(dp(1), th[2]);
      ssidBox.setBackground(ssidBoxBg);
      TextView ssidVal = new TextView(MainActivity.this);
      ssidVal.setText(ssid);
      ssidVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
      ssidVal.setTypeface(null, android.graphics.Typeface.BOLD);
      ssidVal.setTextColor(th[3]);
      ssidBox.addView(ssidVal);
      LinearLayout.LayoutParams ssidBoxLp = new LinearLayout.LayoutParams(
          LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
      ssidBoxLp.topMargin = dp(4);
      ssidBoxLp.bottomMargin = dp(10);
      rightCol.addView(ssidBox, ssidBoxLp);

      // Password
      TextView passLabel = new TextView(MainActivity.this);
      passLabel.setText("PASSWORD");
      passLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
      passLabel.setLetterSpacing(0.08f);
      passLabel.setTextColor(th[4]);
      rightCol.addView(passLabel);

      LinearLayout passBox = new LinearLayout(MainActivity.this);
      passBox.setPadding(dp(14), dp(10), dp(14), dp(10));
      GradientDrawable passBoxBg = new GradientDrawable();
      passBoxBg.setColor(th[1]);
      passBoxBg.setCornerRadius(dp(8));
      passBoxBg.setStroke(dp(1), th[2]);
      passBox.setBackground(passBoxBg);
      TextView passVal = new TextView(MainActivity.this);
      if ("nopass".equals(sec)) {
        passVal.setText("No password required (Open network)");
        passVal.setTextColor(th[4]);
        passVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
      } else if (password.isEmpty()) {
        passVal.setText("Not configured (Set in Home HQ Studio)");
        passVal.setTextColor(th[4]);
        passVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
      } else {
        passVal.setText(password);
        passVal.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
        passVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        passVal.setTextColor(th[3]);
      }
      passBox.addView(passVal);
      LinearLayout.LayoutParams passBoxLp = new LinearLayout.LayoutParams(
          LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
      passBoxLp.topMargin = dp(4);
      passBoxLp.bottomMargin = dp(10);
      rightCol.addView(passBox, passBoxLp);

      // Security Row
      TextView secInfo = new TextView(MainActivity.this);
      secInfo.setText("Security: " + ("nopass".equals(sec) ? "None (Open)" : security + " / WPA2 Personal"));
      secInfo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
      secInfo.setTextColor(th[4]);
      secInfo.setPadding(0, 0, 0, dp(12));
      rightCol.addView(secInfo);

      // Done Button
      Button closeBtn = makeDialogBtn("Done", true, th, v -> dlg.dismiss());
      closeBtn.setGravity(Gravity.CENTER);
      ((LinearLayout.LayoutParams) closeBtn.getLayoutParams()).bottomMargin = 0;
      rightCol.addView(closeBtn);

      body.addView(rightCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
    } else {
      // Empty state
      LinearLayout emptyCol = new LinearLayout(MainActivity.this);
      emptyCol.setOrientation(LinearLayout.VERTICAL);
      emptyCol.setGravity(Gravity.CENTER_HORIZONTAL);
      emptyCol.setPadding(0, dp(16), 0, dp(16));

      TextView emptyTitle = new TextView(MainActivity.this);
      emptyTitle.setText("Guest Wi-Fi not configured");
      emptyTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
      emptyTitle.setTypeface(null, android.graphics.Typeface.BOLD);
      emptyTitle.setTextColor(th[3]);
      emptyTitle.setPadding(0, 0, 0, dp(6));
      emptyCol.addView(emptyTitle);

      TextView emptyHint = new TextView(MainActivity.this);
      emptyHint.setText("Open Home HQ Studio \u2192 Customize on your phone or laptop to set up the network name and password.");
      emptyHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
      emptyHint.setTextColor(th[4]);
      emptyHint.setGravity(Gravity.CENTER);
      emptyHint.setPadding(0, 0, 0, dp(18));
      emptyCol.addView(emptyHint);

      Button closeBtn = makeDialogBtn("Close", true, th, v -> dlg.dismiss());
      closeBtn.setGravity(Gravity.CENTER);
      ((LinearLayout.LayoutParams) closeBtn.getLayoutParams()).bottomMargin = 0;
      LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(dp(220), LinearLayout.LayoutParams.WRAP_CONTENT);
      closeBtn.setLayoutParams(closeLp);
      emptyCol.addView(closeBtn);

      body.addView(emptyCol, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    card.addView(body);

    dlg.setContentView(card);
    if (dlg.getWindow() != null) {
      dlg.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
      dlg.getWindow().setLayout(dp(680), WindowManager.LayoutParams.WRAP_CONTENT);
      dlg.getWindow().setGravity(Gravity.CENTER);
    }
    dlg.show();
  }

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    applyDebugFlag(getIntent());
    applyHomeFlag(getIntent());
    applyBootanimFlag(getIntent());
    applyBootFlag(getIntent());
    keepNavigationEnabled();
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        | WindowManager.LayoutParams.FLAG_FULLSCREEN);

    web = new WebView(this);
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true);
    s.setDomStorageEnabled(true);
    s.setLoadsImagesAutomatically(true);
    s.setBlockNetworkImage(false);
    s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
    s.setUseWideViewPort(true);
    s.setLoadWithOverviewMode(true);
    s.setBuiltInZoomControls(true);
    s.setDisplayZoomControls(false);
    s.setMediaPlaybackRequiresUserGesture(false);
    // Keep navigation inside the kiosk. When the kiosk starts at boot before Wi-Fi is up, the
    // first load fails and would stay on the error page, so retry failed main-frame loads.
    // The offline screen covers WebView's error page until a load succeeds.
    web.setWebViewClient(new WebViewClient() {
      @Override
      @SuppressWarnings("deprecation")
      public boolean shouldOverrideUrlLoading(WebView view, String url) {
        if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
          updateNavBar(url);
          view.loadUrl(url);
          return true;
        }
        return false;
      }

      @Override
      public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
        return localAsset(req.getUrl());
      }

      @Override
      public void onPageStarted(WebView view, String url, Bitmap icon) {
        pageFailed = false;
        mainUrl = url;
        updateNavBar(url);
      }

      @Override
      public void onPageCommitVisible(WebView view, String url) {
        // The retry reached the server and is drawing; let a slow page finish.
        handler.removeCallbacks(stall);
      }

      @Override
      public void onPageFinished(WebView view, String url) {
        if (!pageFailed && !retryPending) {
          offline.setVisibility(View.GONE);
          handler.removeCallbacks(stall);
        }
        updateNavBar(url);
      }

      @Override
      @SuppressWarnings("deprecation")
      public void onReceivedError(WebView view, int code, String desc, String failingUrl) {
        if (portalMode) {
          // The sign-in page itself didn't load; the next portal check loads it again.
          Log.w(TAG, "Wi-Fi sign-in page failed (" + desc + ")");
          portalFailed = true;
          return;
        }
        String localPrefix = "http://" + LOCAL_HOST + ":" + LOCAL_PORT;
        if (failingUrl != null && !failingUrl.startsWith(localPrefix)) {
          Log.w(TAG, "External page failed (" + desc + "): " + failingUrl);
          updateNavBar(failingUrl);
          return;
        }
        Log.w(TAG, "Load failed (" + desc + "), retrying in " + RETRY_MS + " ms");
        pageFailed = true;
        showOffline();
        retryUrl = failingUrl;
        handler.removeCallbacks(retry);
        handler.removeCallbacks(stall);
        retryPending = true;
        if (resumed) handler.postDelayed(retry, RETRY_MS);
      }

      @Override
      public void onReceivedHttpError(WebView view, WebResourceRequest req, WebResourceResponse res) {
        // A hosting proxy answers with its own error page while the app restarts or deploys
        // ("upstream connect error ... 503"). That page has no reload code of its own, so the kiosk
        // would show it until someone reloads by hand. Treat a 5xx on the page itself as a failed load.
        if (!req.isForMainFrame() || res.getStatusCode() < 500 || res.getStatusCode() >= 600) return;
        Log.w(TAG, "Page answered HTTP " + res.getStatusCode() + ", retrying in " + RETRY_MS + " ms");
        pageFailed = true;
        showOffline();
        retryUrl = req.getUrl().toString();
        handler.removeCallbacks(retry);
        handler.removeCallbacks(stall);
        retryPending = true;
        if (resumed) handler.postDelayed(retry, RETRY_MS);
      }

      @Override
      public void onReceivedSslError(WebView view, SslErrorHandler h, SslError error) {
        // Never bypass a certificate error. Frames without a clock battery boot with an old date
        // after a power cut, so every certificate looks invalid until network time arrives. Treat
        // it as a failed load and retry the saved page until the clock is right.
        h.cancel();
        // Images and scripts report certificate errors here too. Android 6 doesn't trust every
        // CA, so one such image must not cover a working page; only the page itself counts.
        if (mainUrl != null && !mainUrl.equals(error.getUrl())) {
          Log.w(TAG, "Certificate error " + error.getPrimaryError() + " on a subresource; blocked");
          return;
        }
        if (portalMode) {
          Log.w(TAG, "Certificate error " + error.getPrimaryError() + " on the Wi-Fi sign-in page");
          portalFailed = true;
          portalText.setText("This Wi-Fi's sign-in page has a certificate problem. Trying again\u2026");
          return;
        }
        Log.w(TAG, "Certificate error " + error.getPrimaryError() + ", retrying in " + RETRY_MS + " ms");
        pageFailed = true;
        showOffline();
        if (error.hasError(SslError.SSL_NOTYETVALID) || error.hasError(SslError.SSL_EXPIRED)
            || error.hasError(SslError.SSL_DATE_INVALID)) {
          offlineTitle.setText("Setting the clock\u2026");
          offlineText.setText("The frame's date is wrong after a power cut. It reloads once the time is set.");
          if (resumed) nudgeNetworkTime();
        }
        retryUrl = error.getUrl() != null ? error.getUrl() : savedUrl();
        handler.removeCallbacks(retry);
        handler.removeCallbacks(stall);
        retryPending = true;
        if (resumed) handler.postDelayed(retry, RETRY_MS);
      }
    });
    LinearLayout column = new LinearLayout(this);
    column.setOrientation(LinearLayout.VERTICAL);
    column.addView(buildPortalBar());
    column.addView(buildNavBar());
    column.addView(web, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
    FrameLayout root = new FrameLayout(this);
    root.addView(column);
    root.addView(buildOffline());
    FrescoPhotoView.initFresco(getApplicationContext());
    frescoPhotoView = new FrescoPhotoView(this, new FrescoPhotoView.Callback() {
      @Override public void onNavigate(int delta) {
        handler.post(() -> { if (web != null) web.evaluateJavascript("window.homehqNavPhoto && window.homehqNavPhoto(" + delta + ")", null); });
      }
      @Override public void onReturnHome() {
        handler.post(() -> { if (web != null) web.evaluateJavascript("window.homehqGoHome && window.homehqGoHome()", null); });
      }
    });
    root.addView(frescoPhotoView, new FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    web.addJavascriptInterface(new Object() {
      @JavascriptInterface public void show(final String json) {
        handler.post(() -> { if (frescoPhotoView != null) frescoPhotoView.showSlide(json); });
      }
      @JavascriptInterface public void hide() {
        handler.post(() -> { if (frescoPhotoView != null) frescoPhotoView.hide(); });
      }
      @JavascriptInterface public void updateClock(final String time, final String wx) {
        handler.post(() -> { if (frescoPhotoView != null) frescoPhotoView.updateAmbient(time, wx); });
      }
      @JavascriptInterface public void prefetch(final String json) {
        handler.post(() -> { if (frescoPhotoView != null) frescoPhotoView.prefetchJson(json); });
      }
      @JavascriptInterface public void showWifiQr() {
        handler.post(() -> showWifiQrDialog());
      }
      @JavascriptInterface public void setNightDim(final boolean dim) {
        handler.post(() -> {
          WindowManager.LayoutParams lp = getWindow().getAttributes();
          lp.screenBrightness = dim ? 0.08f : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
          getWindow().setAttributes(lp);
        });
      }
    }, "HomeHQPhotos");
    menuButton = new Button(this);
    menuButton.setText("\u203A");
    menuButton.setAllCaps(false);
    menuButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
    menuButton.setTextColor(Color.argb(220, 255, 255, 255));
    menuButton.setContentDescription("Open kiosk controls");
    menuButton.setPadding(0, 0, dp(2), 0);
    GradientDrawable menuBackground = new GradientDrawable();
    menuBackground.setColor(Color.argb(135, 16, 20, 18));
    float r = dp(10);
    menuBackground.setCornerRadii(new float[] { 0, 0, r, r, r, r, 0, 0 });
    menuBackground.setStroke(dp(1), Color.argb(55, 255, 255, 255));
    menuButton.setBackground(menuBackground);
    Runnable fadeMenuHandle = () -> menuButton.animate().alpha(0.18f).setDuration(450).start();
    menuButton.setOnClickListener(v -> {
      menuButton.animate().cancel();
      menuButton.setAlpha(0.92f);
      menuButton.removeCallbacks(fadeMenuHandle);
      menuButton.postDelayed(fadeMenuHandle, 2500);
      showControls.run();
    });
    FrameLayout.LayoutParams menuPosition = new FrameLayout.LayoutParams(
        dp(34), dp(76), Gravity.LEFT | Gravity.CENTER_VERTICAL);
    menuPosition.setMargins(0, 0, 0, 0);
    root.addView(menuButton, menuPosition);
    menuButton.setAlpha(0.75f);
    menuButton.postDelayed(fadeMenuHandle, 2500);
    applyMenuButtonFlag(getIntent());
    setContentView(root);

    String url = urlFrom(getIntent());
    load(url != null ? url : savedUrl());
    localServer = new LocalServer(this, (type, payloadJson) -> handler.post(() -> {
      if ("state".equals(type)) prewarmWifiQr();
      if (web == null) return;
      String js = "window.dispatchEvent(new CustomEvent('homehq:lan',{detail:{type:"
          + org.json.JSONObject.quote(type) + ",payload:" + payloadJson + "}}));";
      web.evaluateJavascript(js, null);
    }));
    if (frescoPhotoView != null) frescoPhotoView.setMediaDir(localServer.getMediaDir());
    localServer.start();
    prewarmWifiQr();
    @SuppressWarnings("deprecation")
    IntentFilter connectivity = new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION);
    connectivity.addAction(Intent.ACTION_TIME_CHANGED); // network time arrived after a power cut
    registerReceiver(networkChange, connectivity);
  }

  @Override
  protected void onResume() {
    super.onResume();
    resumed = true;
    web.resumeTimers();
    web.onResume();
    NavigationService.setDashboardVisible(true);
    if (portalMode) {
      handler.removeCallbacks(portalCheck);
      handler.post(portalCheck);
    } else if (retryUrl != null && offline.getVisibility() == View.VISIBLE) {
      handler.removeCallbacks(retry);
      handler.removeCallbacks(stall);
      retryPending = true;
      handler.post(retry);
    }
  }

  @Override
  protected void onPause() {
    resumed = false;
    cancelExit();
    // pauseTimers affects every WebView in this app process. Native retries need pausing too.
    web.onPause();
    web.pauseTimers();
    handler.removeCallbacks(retry);
    handler.removeCallbacks(stall);
    handler.removeCallbacks(portalCheck);
    NavigationService.setDashboardVisible(false);
    super.onPause();
  }

  @Override
  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    setIntent(intent);
    applyDebugFlag(intent);
    applyHomeFlag(intent);
    applyBootFlag(intent);
    applyMenuButtonFlag(intent);
    applyBootanimFlag(intent);
    String url = urlFrom(intent);
    if (url != null) {
      closePortal();
      handler.removeCallbacks(retry);
      handler.removeCallbacks(stall);
      retryPending = false;
      retryUrl = url;
      load(url);
    }
  }

  /** A "url" extra is saved for later launches. A VIEW link from another app is shown, not saved. */
  private String urlFrom(Intent intent) {
    String saved = intent.getStringExtra(PREF_URL);
    if (saved == null) {
      String link = intent.getDataString();
      return link != null && isWebUrl(link) ? link : null;
    }
    if (!isWebUrl(saved)) return null;
    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(PREF_URL, saved).apply();
    Log.i(TAG, "Saved kiosk URL: " + forLog(saved));
    return saved;
  }

  /**
   * The activity is exported, and an explicit intent skips the manifest's http/https filter. So
   * check both URL inputs: never load or save file:, content: or javascript:.
   */
  private static boolean isWebUrl(String url) {
    String scheme = Uri.parse(url).getScheme();
    if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) return true;
    Log.w(TAG, "Ignoring non-web kiosk URL (scheme " + scheme + ")");
    return false;
  }

  /**
   * The URL without user info, query or fragment, for logcat. Those parts can carry API keys or
   * tokens, and any app with READ_LOGS (or anyone with ADB) can read the log.
   */
  static String forLog(String url) {
    Uri u = Uri.parse(url);
    String port = u.getPort() == -1 ? "" : ":" + u.getPort();
    String path = u.getEncodedPath() == null ? "" : u.getEncodedPath();
    boolean hidden = u.getEncodedUserInfo() != null || u.getEncodedQuery() != null
        || u.getEncodedFragment() != null;
    return u.getScheme() + "://" + u.getHost() + port + path + (hidden ? " (query, fragment or user info not logged)" : "");
  }

  // Some WebViews report the page's certificate error before onPageStarted, so remember the
  // page here too.
  private void load(String url) {
    mainUrl = url;
    web.loadUrl(url);
  }

  private String savedUrl() {
    return getSharedPreferences(PREFS, MODE_PRIVATE).getString(PREF_URL, DEFAULT_URL);
  }

  /**
   * Answers http://127.0.0.1:8765/<path> from assets/site/<path> (bundled by build.sh from
   * KIOSK_SITE). Any other URL returns null and goes to the network as usual. Nothing listens on
   * the port; only this WebView sees these responses. Paths ending in / get index.html.
   */
  private WebResourceResponse localAsset(Uri u) {
    if (u == null || !"http".equalsIgnoreCase(u.getScheme()) || !LOCAL_HOST.equals(u.getHost())
        || u.getPort() != LOCAL_PORT) return null;
    String path = u.getPath();
    if (path == null || path.isEmpty()) path = "/";
    if (path.endsWith("/")) path += "index.html";
    Map<String, String> headers = new HashMap<>();
    headers.put("Cache-Control", "no-cache");
    if (path.contains("..") || path.contains("//")) {
      return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", headers, null);
    }
    try {
      InputStream in = getAssets().open(LOCAL_ASSETS + path);
      return new WebResourceResponse(mimeFor(path), "utf-8", 200, "OK", headers, in);
    } catch (IOException e) {
      Log.w(TAG, "No bundled file for " + path);
      return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", headers, null);
    }
  }

  static String mimeFor(String path) {
    String p = path.toLowerCase(Locale.ROOT);
    if (p.endsWith(".html") || p.endsWith(".htm")) return "text/html";
    if (p.endsWith(".js") || p.endsWith(".mjs")) return "text/javascript";
    if (p.endsWith(".css")) return "text/css";
    if (p.endsWith(".json")) return "application/json";
    if (p.endsWith(".svg")) return "image/svg+xml";
    if (p.endsWith(".png")) return "image/png";
    if (p.endsWith(".jpg") || p.endsWith(".jpeg")) return "image/jpeg";
    if (p.endsWith(".webp")) return "image/webp";
    if (p.endsWith(".gif")) return "image/gif";
    if (p.endsWith(".woff2")) return "font/woff2";
    if (p.endsWith(".txt")) return "text/plain";
    return "application/octet-stream";
  }

  private int dp(float v) {
    return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
  }

  private View buildOffline() {
    offline = new LinearLayout(this);
    offline.setOrientation(LinearLayout.VERTICAL);
    offline.setGravity(Gravity.CENTER);
    offline.setBackgroundColor(Color.rgb(17, 17, 17));
    offline.setVisibility(View.GONE);
    offline.setClickable(true); // keep taps off the error page underneath

    offlineTitle = new TextView(this);
    offlineTitle.setTextColor(Color.WHITE);
    offlineTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 40);
    offlineTitle.setGravity(Gravity.CENTER);
    offline.addView(offlineTitle);

    offlineText = new TextView(this);
    offlineText.setTextColor(Color.rgb(170, 170, 170));
    offlineText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
    offlineText.setGravity(Gravity.CENTER);
    offlineText.setPadding(dp(24), dp(12), dp(24), dp(28));
    offline.addView(offlineText);

    Button wifi = new Button(this);
    wifi.setText("Open Wi-Fi settings");
    wifi.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
    wifi.setPadding(dp(32), dp(16), dp(32), dp(16));
    wifi.setOnClickListener(v -> openWifiSettings());
    offline.addView(wifi, new LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

    signIn = new Button(this);
    signIn.setText("Sign in to Wi-Fi");
    signIn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
    signIn.setPadding(dp(32), dp(16), dp(32), dp(16));
    signIn.setVisibility(View.GONE);
    signIn.setOnClickListener(v -> openPortal());
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    lp.topMargin = dp(16);
    offline.addView(signIn, lp);
    return offline;
  }

  /** The strip above the Wi-Fi sign-in page. */
  private View buildPortalBar() {
    portalBar = new LinearLayout(this);
    portalBar.setOrientation(LinearLayout.HORIZONTAL);
    portalBar.setGravity(Gravity.CENTER_VERTICAL);
    portalBar.setBackgroundColor(Color.rgb(17, 17, 17));
    portalBar.setPadding(dp(16), dp(8), dp(8), dp(8));
    portalBar.setVisibility(View.GONE);

    portalText = new TextView(this);
    portalText.setTextColor(Color.WHITE);
    portalText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
    portalBar.addView(portalText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

    Button cancel = new Button(this);
    cancel.setText("Cancel");
    cancel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
    cancel.setOnClickListener(v -> {
      portalDismissed = true;
      leavePortal();
    });
    portalBar.addView(cancel);
    return portalBar;
  }

  /** Navigation bar shown only when an external link is opened inside the kiosk WebView. */
  private View buildNavBar() {
    navBar = new LinearLayout(this);
    navBar.setOrientation(LinearLayout.HORIZONTAL);
    navBar.setGravity(Gravity.CENTER_VERTICAL);
    navBar.setBackgroundColor(Color.rgb(16, 23, 19));
    navBar.setPadding(dp(12), dp(8), dp(12), dp(8));
    navBar.setVisibility(View.GONE);

    Button back = new Button(this);
    back.setText("\u2190 Back");
    back.setAllCaps(false);
    back.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
    back.setTextColor(Color.rgb(243, 242, 233));
    GradientDrawable backBg = new GradientDrawable();
    backBg.setColor(Color.rgb(26, 36, 30));
    backBg.setStroke(dp(1), Color.rgb(52, 71, 59));
    backBg.setCornerRadius(dp(8));
    back.setBackground(backBg);
    back.setPadding(dp(14), dp(6), dp(14), dp(6));
    back.setOnClickListener(v -> {
      if (web.canGoBack()) web.goBack();
      else load(savedUrl());
    });
    navBar.addView(back);

    navUrlText = new TextView(this);
    navUrlText.setTextColor(Color.rgb(159, 174, 159));
    navUrlText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
    navUrlText.setSingleLine(true);
    navUrlText.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
    navUrlText.setPadding(dp(14), 0, dp(14), 0);
    navBar.addView(navUrlText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

    Button home = new Button(this);
    home.setText("Return to Dashboard");
    home.setAllCaps(false);
    home.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
    home.setTextColor(Color.rgb(178, 217, 184));
    GradientDrawable homeBg = new GradientDrawable();
    homeBg.setColor(Color.rgb(45, 65, 51));
    homeBg.setStroke(dp(1), Color.rgb(65, 91, 73));
    homeBg.setCornerRadius(dp(8));
    home.setBackground(homeBg);
    home.setPadding(dp(16), dp(6), dp(16), dp(6));
    home.setOnClickListener(v -> {
      web.stopLoading();
      web.clearHistory();
      load(savedUrl());
    });
    navBar.addView(home);
    return navBar;
  }

  private void updateNavBar(String url) {
    if (navBar == null) return;
    String localPrefix = "http://" + LOCAL_HOST + ":" + LOCAL_PORT;
    boolean external = url != null && !url.startsWith(localPrefix) && !url.startsWith("about:") && !portalMode;
    navBar.setVisibility(external ? View.VISIBLE : View.GONE);
    if (external && navUrlText != null) {
      try {
        Uri u = Uri.parse(url);
        String host = u.getHost();
        navUrlText.setText(host != null ? host + (u.getPath() != null ? u.getPath() : "") : url);
      } catch (Exception e) {
        navUrlText.setText(url);
      }
    }
  }

  /** Probes PORTAL_PROBE off the main thread; the result goes to onProbe. One probe at a time. */
  private void checkPortal() {
    if (!resumed || probing) return;
    probing = true;
    new Thread(() -> {
      int result = probePortal();
      handler.post(() -> {
        probing = false;
        if (!isDestroyed() && resumed) onProbe(result);
      });
    }, "portal-probe").start();
  }

  /** Runs on a background thread. Redirects are not followed, so a portal's redirect counts as a portal. */
  static int probePortal() {
    HttpURLConnection c = null;
    try {
      c = (HttpURLConnection) new URL(PORTAL_PROBE).openConnection();
      c.setInstanceFollowRedirects(false);
      c.setUseCaches(false);
      c.setConnectTimeout(PROBE_TIMEOUT_MS);
      c.setReadTimeout(PROBE_TIMEOUT_MS);
      int code = c.getResponseCode();
      // Like Android: an empty 200 (some proxies send it for 204) also means online.
      if (code == 204 || (code == 200 && c.getContentLength() == 0)) return PROBE_ONLINE;
      if (code >= 200 && code < 400) {
        Log.i(TAG, "Wi-Fi sign-in page found (probe answered " + code + ")");
        return PROBE_PORTAL;
      }
      return PROBE_FAILED;
    } catch (IOException e) {
      return PROBE_FAILED;
    } finally {
      if (c != null) c.disconnect();
    }
  }

  private void onProbe(int result) {
    if (!resumed) return;
    if (portalMode) {
      if (result == PROBE_ONLINE || !wifiConnected()) {
        Log.i(TAG, result == PROBE_ONLINE ? "Signed in to Wi-Fi, back to the dashboard" : "Wi-Fi dropped during sign-in");
        portalFound = false;
        leavePortal();
        return;
      }
      if (SystemClock.elapsedRealtime() - portalSince > PORTAL_GIVE_UP_MS) {
        Log.w(TAG, "Wi-Fi sign-in page still up after 10 min, retrying the dashboard");
        portalDismissed = true; // the offline screen offers "Sign in to Wi-Fi" instead
        leavePortal();
        return;
      }
      if (portalFailed && result == PROBE_PORTAL) {
        portalFailed = false;
        load(PORTAL_PROBE);
      }
      handler.postDelayed(portalCheck, PORTAL_CHECK_MS);
      return;
    }
    portalFound = result == PROBE_PORTAL;
    if (!portalFound || offline.getVisibility() != View.VISIBLE) return;
    if (portalDismissed) setOfflineText(); // offers the Sign in button instead
    else openPortal();
  }

  /**
   * Shows the network's sign-in page in place of the dashboard. Loading the probe URL lets the
   * portal redirect to its own page, as Android's sign-in app does.
   */
  private void openPortal() {
    portalMode = true;
    portalDismissed = false;
    portalFailed = false;
    portalSince = SystemClock.elapsedRealtime();
    handler.removeCallbacks(retry);
    handler.removeCallbacks(stall);
    handler.removeCallbacks(portalCheck);
    retryPending = false;
    if (retryUrl == null) retryUrl = savedUrl();
    portalText.setText("This Wi-Fi needs you to accept its terms. The dashboard comes back once the frame is online.");
    portalBar.setVisibility(View.VISIBLE);
    offline.setVisibility(View.GONE);
    load(PORTAL_PROBE);
    handler.postDelayed(portalCheck, PORTAL_CHECK_MS);
  }

  /** Closes the sign-in page and loads the dashboard again. */
  private void leavePortal() {
    closePortal();
    load(retryUrl != null ? retryUrl : savedUrl());
  }

  private void closePortal() {
    if (!portalMode) return;
    portalMode = false;
    handler.removeCallbacks(portalCheck);
    portalBar.setVisibility(View.GONE);
  }

  /**
   * Asks Android to fetch network time again, by turning automatic time off and on, at most once a
   * minute while the date is wrong and Wi-Fi is up. Android 6's time service gives up when its
   * boot-time attempts fail (Wi-Fi not ready yet, or a router that doesn't answer NTP) and waits
   * 24 h, leaving a frame with no clock battery in 1969. Seen on an RK3126 Frameo frame, where
   * `settings put global auto_time 0` then `1` set the time within seconds.
   * Needs the same optional grant as the navigation repair (WRITE_SECURE_SETTINGS); does nothing
   * if automatic time was turned off on purpose.
   */
  private void nudgeNetworkTime() {
    if (checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != PackageManager.PERMISSION_GRANTED) return;
    if (!wifiConnected()) return;
    long now = SystemClock.elapsedRealtime();
    if (now - lastTimeNudge < TIME_NUDGE_MS) return;
    ContentResolver cr = getContentResolver();
    if (Settings.Global.getInt(cr, Settings.Global.AUTO_TIME, 1) != 1) return;
    lastTimeNudge = now;
    try {
      Settings.Global.putInt(cr, Settings.Global.AUTO_TIME, 0);
      Settings.Global.putInt(cr, Settings.Global.AUTO_TIME, 1);
      Log.i(TAG, "Clock is wrong; asked Android for network time again");
    } catch (SecurityException e) {
      Log.w(TAG, "Could not re-request network time: " + e);
    }
  }

  private boolean wifiConnected() {
    ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
    @SuppressWarnings("deprecation")
    NetworkInfo n = cm != null ? cm.getNetworkInfo(ConnectivityManager.TYPE_WIFI) : null;
    return n != null && n.isConnected();
  }

  private void showOffline() {
    boolean wifi = setOfflineText();
    offline.setVisibility(View.VISIBLE);
    // On Wi-Fi, a sign-in page may be what's blocking the dashboard.
    if (wifi) checkPortal();
  }

  /** Fills in the offline screen for the current state; returns whether Wi-Fi is connected. */
  private boolean setOfflineText() {
    boolean wifi = wifiConnected();
    if (!wifi) {
      // A new network gets its sign-in page opened again, even if the last one was closed.
      portalFound = false;
      portalDismissed = false;
    }
    signIn.setVisibility(wifi && portalFound ? View.VISIBLE : View.GONE);
    if (wifi && portalFound) {
      offlineTitle.setText("Sign in to Wi-Fi");
      offlineText.setText("This Wi-Fi shows a page where you accept its terms before the frame can go online.");
    } else if (wifi) {
      offlineTitle.setText("Can't reach the dashboard");
      offlineText.setText("Wi-Fi is connected. Retrying every few seconds.");
    } else {
      offlineTitle.setText("Connect to Wi-Fi?");
      offlineText.setText("The frame isn't on Wi-Fi. The dashboard comes back by itself once it is.");
    }
    return wifi;
  }

  private void openWifiSettings() {
    try {
      startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
    } catch (Exception e) {
      Log.w(TAG, "No Wi-Fi settings screen, opening Settings", e);
      startActivity(new Intent(Settings.ACTION_SETTINGS));
    }
  }

  /**
   * Some frames (PF1007L) run a vendor BackgroundManagerService that drops the navigation service
   * after the kiosk is updated or force-stopped, leaving no way back from Settings. If the owner
   * opted in by granting WRITE_SECURE_SETTINGS, put the service back on the enabled list:
   *   adb shell pm grant com.wesbos.homehq android.permission.WRITE_SECURE_SETTINGS
   * Android 6 also leaves the service listed but unbound after the kiosk's process is killed (the
   * Denver PFF-1015's low-RAM mode kills it on every app switch), so rebind it if it isn't running.
   */
  private void keepNavigationEnabled() {
    if (checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != PackageManager.PERMISSION_GRANTED) return;
    String cur = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
    String others = withoutNavigation(cur);
    if (!isNavigationListed(cur)) {
      setNavigationServices(others.isEmpty() ? navigationService() : others + ":" + navigationService());
      Log.i(TAG, "Re-enabled navigation service");
      return;
    }
    // Some firmware keeps the selected service but resets only the master switch at boot. On a
    // PF1508 (Android 15) the switch alone doesn't bind the service, so still check it below.
    int enabled = Settings.Secure.getInt(getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 0);
    if (enabled != 1) setAccessibilityEnabled();
    handler.postDelayed(() -> {
      if (NavigationService.isConnected()) return;
      // Writing the same list doesn't notify Android, so take the service off and put it back.
      setNavigationServices(others);
      rebindHandler.postDelayed(() -> setNavigationServices(cur), NAV_REBIND_MS);
      Log.i(TAG, "Navigation service listed but not running, rebinding");
    }, NAV_CHECK_MS);
  }

  private String navigationService() {
    return getPackageName() + "/" + NavigationService.class.getName();
  }

  private boolean isNavigationEntry(String entry) {
    return new ComponentName(this, NavigationService.class).equals(ComponentName.unflattenFromString(entry));
  }

  private boolean isNavigationListed(String services) {
    if (services == null) return false;
    for (String entry : services.split(":")) {
      if (isNavigationEntry(entry)) return true;
    }
    return false;
  }

  /** The enabled services list without the navigation service. */
  private String withoutNavigation(String services) {
    if (services == null) return "";
    StringBuilder rest = new StringBuilder();
    for (String entry : services.split(":")) {
      if (entry.isEmpty() || isNavigationEntry(entry)) continue;
      if (rest.length() > 0) rest.append(':');
      rest.append(entry);
    }
    return rest.toString();
  }

  private void setNavigationServices(String services) {
    try {
      Settings.Secure.putString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, services);
      if (Settings.Secure.getInt(getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 1) {
        Settings.Secure.putString(getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, "1");
      }
    } catch (SecurityException e) {
      Log.w(TAG, "Could not update navigation service", e);
    }
  }

  /** Master switch only: a correct services list is left untouched. */
  private void setAccessibilityEnabled() {
    try {
      Settings.Secure.putString(getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, "1");
    } catch (SecurityException e) {
      Log.w(TAG, "Could not update accessibility master switch", e);
    }
  }

  private void openLauncher() {
    Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
    for (ResolveInfo info : getPackageManager().queryIntentActivities(home, 0)) {
      String pkg = info.activityInfo.packageName;
      if (pkg.equals(getPackageName()) || pkg.equals("com.android.settings")) continue;
      startActivity(new Intent(home).setComponent(new ComponentName(pkg, info.activityInfo.name)));
      return;
    }
    startActivity(new Intent(Settings.ACTION_SETTINGS));
  }

  @Override
  protected void onDestroy() {
    if (localServer != null) localServer.stop();
    unregisterReceiver(networkChange);
    handler.removeCallbacksAndMessages(null);
    if (web != null) web.destroy();
    super.onDestroy();
  }

  /** Remote debugging only when explicitly requested; any normal launch turns it back off. */
  private void applyDebugFlag(Intent intent) {
    boolean debug = intent != null && intent.getBooleanExtra("debug", false);
    WebView.setWebContentsDebuggingEnabled(debug);
    Log.i(TAG, "WebView remote debugging " + (debug ? "ON" : "off"));
  }

  /** A saved opt-in for panels where the two-finger gesture is unreliable. */
  private void applyMenuButtonFlag(Intent intent) {
    if (intent != null && intent.hasExtra(PREF_MENU_BUTTON)) {
      getSharedPreferences(PREFS, MODE_PRIVATE).edit()
          .putBoolean(PREF_MENU_BUTTON, intent.getBooleanExtra(PREF_MENU_BUTTON, false)).apply();
    }
    menuButton.setVisibility(getSharedPreferences(PREFS, MODE_PRIVATE)
        .getBoolean(PREF_MENU_BUTTON, false) ? View.VISIBLE : View.GONE);
  }

  /**
   * A saved opt-in for frames whose vendor boot animation keeps covering the kiosk after a power
   * cut. sys.bootanim.exit is a per-boot property, so it has to be set again on every start. It
   * works without root only where SELinux is permissive or the app runs as system; where it is
   * refused, setprop fails, the failure is logged and nothing else changes.
   */
  private void applyBootanimFlag(Intent intent) {
    if (intent != null && intent.hasExtra(PREF_BOOTANIM_EXIT)) {
      getSharedPreferences(PREFS, MODE_PRIVATE).edit()
          .putBoolean(PREF_BOOTANIM_EXIT, intent.getBooleanExtra(PREF_BOOTANIM_EXIT, false)).apply();
    }
    boolean enabled = getSharedPreferences(PREFS, MODE_PRIVATE)
        .getBoolean(PREF_BOOTANIM_EXIT, false);
    Log.i(TAG, "Boot animation exit " + (enabled ? "on" : "off"));
    if (bootanimThread != null) bootanimThread.interrupt();
    if (!enabled) return;
    bootanimThread = new Thread(new Runnable() {
      @Override
      public void run() {
        // The property service may not be ready at the first start after a power cut, so try
        // twice. Both attempts are cheap and setting it when the animation is already gone is
        // harmless.
        for (int attempt = 0; attempt < 2; attempt++) {
          if (Thread.currentThread().isInterrupted()
              || !getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(PREF_BOOTANIM_EXIT, false)) return;
          Process process = null;
          try {
            process = Runtime.getRuntime().exec(
                new String[] {"/system/bin/setprop", "sys.bootanim.exit", "1"});
            // Process.waitFor(timeout) requires API 26; bounded polling also works on API 23.
            long deadline = SystemClock.elapsedRealtime() + 2000;
            while (true) {
              try {
                int rc = process.exitValue();
                if (rc != 0) Log.w(TAG, "setprop sys.bootanim.exit exited " + rc);
                break;
              } catch (IllegalThreadStateException running) {
                if (SystemClock.elapsedRealtime() >= deadline) {
                  Log.w(TAG, "setprop sys.bootanim.exit timed out");
                  break;
                }
                Thread.sleep(50);
              }
            }
          } catch (IOException e) {
            Log.w(TAG, "Could not set sys.bootanim.exit");
            return;
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
          } finally {
            if (process != null) process.destroy();
          }
          if (attempt == 0) {
            try {
              Thread.sleep(RETRY_MS);
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
              return;
            }
          }
        }
      }
    }, "bootanim-exit");
    bootanimThread.start();
  }

  /** Turns the Home alias on or off. The shell can't enable a component of a release app. */
  private void applyHomeFlag(Intent intent) {
    if (intent == null || !intent.hasExtra("home")) return;
    boolean home = intent.getBooleanExtra("home", false);
    getPackageManager().setComponentEnabledSetting(new ComponentName(this, getPackageName() + ".Home"),
        home ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
        PackageManager.DONT_KILL_APP);
    Log.i(TAG, "Home alias " + (home ? "on" : "off"));
  }

  /** Turns BootReceiver on or off, for frames that keep their own Home app. Same reason as above. */
  private void applyBootFlag(Intent intent) {
    if (intent == null || !intent.hasExtra("boot")) return;
    boolean boot = intent.getBooleanExtra("boot", false);
    getPackageManager().setComponentEnabledSetting(new ComponentName(this, BootReceiver.class),
        boot ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
        PackageManager.DONT_KILL_APP);
    Log.i(TAG, "Start after boot " + (boot ? "on" : "off"));
  }

  /** Watches for the two-finger exit hold; all touches still go to the page (after a stale-touch reset). */
  @Override
  public boolean dispatchTouchEvent(MotionEvent e) {
    switch (e.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        // Android sends DOWN only when every earlier finger has lifted. If the page still holds a
        // touch from before (see cancelPageTouches), clear it first so this tap is not read as a
        // second finger. With no stale touch the cancel is a no-op.
        cancelPageTouches();
        break;
      case MotionEvent.ACTION_POINTER_DOWN:
        if (e.getPointerCount() == 2) {
          for (int i = 0; i < 2; i++) {
            exitIds[i] = e.getPointerId(i);
            exitX[i] = e.getX(i);
            exitY[i] = e.getY(i);
          }
          exitArmed = true;
          handler.removeCallbacks(showControls);
          handler.postDelayed(showControls, EXIT_HOLD_MS);
        } else {
          cancelExit(); // 3+ fingers
        }
        break;
      case MotionEvent.ACTION_MOVE:
        if (exitArmed) {
          for (int i = 0; i < 2; i++) {
            int idx = e.findPointerIndex(exitIds[i]);
            if (idx < 0 || Math.hypot(e.getX(idx) - exitX[i], e.getY(idx) - exitY[i]) > EXIT_SLOP_PX) {
              cancelExit();
              break;
            }
          }
        }
        break;
      case MotionEvent.ACTION_POINTER_UP:
      case MotionEvent.ACTION_UP:
      case MotionEvent.ACTION_CANCEL:
        cancelExit();
        break;
      default:
        break;
    }
    return super.dispatchTouchEvent(e);
  }

  private void cancelExit() {
    if (!exitArmed) return;
    exitArmed = false;
    handler.removeCallbacks(showControls);
  }

  /**
   * Ends any touch the page thinks is still down. On a PF1007L (2026-10-16) the WebView sometimes
   * kept one touch "down" for good after the two-finger controls opened (not every time), while
   * Android reported no touch at all. Every later tap then arrived as a second finger and the page
   * ignored it (no pointerdown). A cancel resets the page's touch state; with no touch active it
   * does nothing.
   */
  private void cancelPageTouches() {
    if (web == null) return;
    // The stuck touch was pointer id 1 (the second finger of the hold), so a single-pointer cancel
    // (id 0) left it in place. Name every id the panel can use; the page ignores ids it isn't holding.
    MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[CANCEL_POINTER_IDS];
    MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[CANCEL_POINTER_IDS];
    for (int i = 0; i < CANCEL_POINTER_IDS; i++) {
      props[i] = new MotionEvent.PointerProperties();
      props[i].id = i;
      props[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
      coords[i] = new MotionEvent.PointerCoords();
    }
    long now = SystemClock.uptimeMillis();
    MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, CANCEL_POINTER_IDS,
        props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
    web.dispatchTouchEvent(cancel);
    cancel.recycle();
  }

  @Override
  public void onWindowFocusChanged(boolean hasFocus) {
    super.onWindowFocusChanged(hasFocus);
    if (hasFocus) hideSystemUi();
    else cancelPageTouches(); // a dialog or another app took over mid-touch
  }

  private void hideSystemUi() {
    getWindow().getDecorView().setSystemUiVisibility(
        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
  }

  @Override
  public void onBackPressed() {
    if (web.canGoBack()) web.goBack();
  }
}
