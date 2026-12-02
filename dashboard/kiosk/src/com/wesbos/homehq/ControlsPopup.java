package com.wesbos.homehq;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Environment;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.google.zxing.*;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.io.*;
import org.json.JSONObject;

/** Shared controls card for activity and accessibility overlay windows. */
final class ControlsPopup {
  static Dialog show(Context ctx, boolean overlay, int[] th, Runnable reload, Runnable wifi, Runnable settings, Runnable launcher) {
    String studioUrl = "http://" + LocalServer.getLocalIp() + ":" + LocalServer.PORT;
      Dialog dlg = new Dialog(ctx);
      dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
      dlg.setCanceledOnTouchOutside(true);

      LinearLayout card = new LinearLayout(ctx);
      card.setOrientation(LinearLayout.HORIZONTAL);
      card.setGravity(Gravity.CENTER_VERTICAL);
      card.setPadding(dp(ctx, 22), dp(ctx, 22), dp(ctx, 22), dp(ctx, 22));
      GradientDrawable cardBg = new GradientDrawable();
      cardBg.setColor(th[0]);
      cardBg.setCornerRadius(dp(ctx, 16));
      cardBg.setStroke(dp(ctx, 1), th[2]);
      card.setBackground(cardBg);

      // Left column: QR Code for Home HQ Studio
      LinearLayout left = new LinearLayout(ctx);
      left.setOrientation(LinearLayout.VERTICAL);
      left.setGravity(Gravity.CENTER_HORIZONTAL);
      left.setPadding(0, 0, dp(ctx, 22), 0);

      TextView qrEyebrow = new TextView(ctx);
      qrEyebrow.setText("HOME HQ STUDIO");
      qrEyebrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
      qrEyebrow.setLetterSpacing(0.14f);
      qrEyebrow.setTextColor(th[5]);
      qrEyebrow.setPadding(0, 0, 0, dp(ctx, 10));
      left.addView(qrEyebrow);

      FrameLayout qrWrap = new FrameLayout(ctx);
      qrWrap.setPadding(dp(ctx, 10), dp(ctx, 10), dp(ctx, 10), dp(ctx, 10));
      GradientDrawable qrWrapBg = new GradientDrawable();
      qrWrapBg.setColor(Color.rgb(245, 244, 238));
      qrWrapBg.setCornerRadius(dp(ctx, 12));
      qrWrapBg.setStroke(dp(ctx, 1), th[2]);
      qrWrap.setBackground(qrWrapBg);
      ImageView qrImg = new ImageView(ctx);
      Bitmap qrBmp = buildQrBitmap(studioUrl, dp(ctx, 172), 1);
      if (qrBmp != null) qrImg.setImageBitmap(qrBmp);
      qrWrap.addView(qrImg, new FrameLayout.LayoutParams(dp(ctx, 172), dp(ctx, 172)));
      left.addView(qrWrap);

      TextView qrUrl = new TextView(ctx);
      qrUrl.setText(studioUrl);
      qrUrl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
      qrUrl.setTextColor(th[3]);
      qrUrl.setPadding(0, dp(ctx, 10), 0, dp(ctx, 2));
      left.addView(qrUrl);

      TextView qrHint = new TextView(ctx);
      qrHint.setText("Scan to set up direct uploads");
      qrHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
      qrHint.setTextColor(th[4]);
      left.addView(qrHint);
      card.addView(left, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

      // Right column: Quick Controls
      LinearLayout right = new LinearLayout(ctx);
      right.setOrientation(LinearLayout.VERTICAL);
      TextView ctrlEyebrow = new TextView(ctx);
      ctrlEyebrow.setText("FRAME CONTROLS");
      ctrlEyebrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
      ctrlEyebrow.setLetterSpacing(0.14f);
      ctrlEyebrow.setTextColor(th[5]);
      ctrlEyebrow.setPadding(0, 0, 0, dp(ctx, 10));
      right.addView(ctrlEyebrow);

      right.addView(button(ctx,"Reload Dashboard", true, th, v -> { dlg.dismiss(); reload.run(); }));
      right.addView(button(ctx,"Wi-Fi Settings", false, th, v -> { dlg.dismiss(); wifi.run(); }));
      right.addView(button(ctx,"Android Settings", false, th, v -> { dlg.dismiss(); settings.run(); }));
      right.addView(button(ctx,"Open Launcher", false, th, v -> { dlg.dismiss(); launcher.run(); }));
      Button closeBtn = button(ctx,"Close", false, th, v -> dlg.dismiss());
      ((LinearLayout.LayoutParams) closeBtn.getLayoutParams()).bottomMargin = 0;
      right.addView(closeBtn);

      card.addView(right, new LinearLayout.LayoutParams(dp(ctx, 250), LinearLayout.LayoutParams.WRAP_CONTENT));

      dlg.setContentView(card);
      if (dlg.getWindow() != null) {
        dlg.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
      }
      if (overlay) dlg.getWindow().setType(android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY);
      dlg.show();
      return dlg;
  }
  private static Button button(Context ctx, String label, boolean accent, int[] th, View.OnClickListener click) {
    Button b = new Button(ctx);
    b.setText(label);
    b.setAllCaps(false);
    b.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL));
    b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
    b.setTextColor(accent ? th[6] : th[3]);
    b.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
    b.setPadding(dp(ctx, 16), 0, dp(ctx, 16), 0);
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(accent ? th[5] : th[1]);
    bg.setCornerRadius(dp(ctx, 10));
    bg.setStroke(dp(ctx, 1), accent ? th[5] : th[2]);
    b.setBackground(bg);
    b.setOnClickListener(click);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 44));
    lp.bottomMargin = dp(ctx, 8);
    b.setLayoutParams(lp);
    return b;
  }

  private static Bitmap buildQrBitmap(String text, int sizePx, int margin) {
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

  static int[] colors(String t) {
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


  static int[] colors(Context ctx) {
    File root = new File(Environment.getExternalStorageDirectory(), "HomeHQ");
    File state = new File(root, "state.json");
    if (!state.canRead()) {
      File external = ctx.getExternalFilesDir(null);
      state = new File(external != null ? new File(external, "HomeHQ") : new File(ctx.getFilesDir(), "HomeHQ"), "state.json");
    }
    try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(state), "UTF-8"))) {
      StringBuilder json = new StringBuilder(); String line;
      while ((line = reader.readLine()) != null) json.append(line);
      return colors(new JSONObject(json.toString()).optString("theme", "botanical"));
    } catch (Exception unavailable) { return colors("botanical"); }
  }
  private static int dp(Context ctx, int value) { return Math.round(value * ctx.getResources().getDisplayMetrics().density); }
}
