package com.wesbos.homehq;

import android.accessibilityservice.AccessibilityService;
import android.app.Dialog;
import android.content.ComponentName;
import android.content.pm.ResolveInfo;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.ViewConfiguration;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Optional navigation for frames whose firmware omits the Android navigation bar. */
public class NavigationService extends AccessibilityService {
  private static NavigationService instance;
  private WindowManager windows;
  private LinearLayout bar;
  private WindowManager.LayoutParams position;
  private boolean attached;
  private TextView handle;
  private Dialog controls;
  private final Runnable fadeHandle = () -> { if (bar != null) bar.animate().alpha(0.18f).setDuration(450).start(); };

  static boolean isConnected() {
    return instance != null;
  }

  static void setDashboardVisible(boolean visible) {
    if (instance != null) instance.updateVisibility();
  }

  @Override
  protected void onServiceConnected() {
    instance = this;
    windows = (WindowManager) getSystemService(WINDOW_SERVICE);
    bar = new LinearLayout(this);
    bar.setGravity(Gravity.CENTER_VERTICAL);
    bar.setPadding(0, 0, 0, 0);
    GradientDrawable background = new GradientDrawable();
    background.setColor(Color.argb(135, 16, 20, 18));
    float radius = dp(10);
    background.setCornerRadii(new float[] {0, 0, radius, radius, radius, radius, 0, 0});
    background.setStroke(dp(1), Color.argb(55, 255, 255, 255));
    bar.setBackground(background);
    position = new WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT);
    position.gravity = Gravity.TOP | Gravity.LEFT;
    position.x = getSharedPreferences("kiosk", 0).getInt("floating_x", 0);
    position.y = getSharedPreferences("kiosk", 0).getInt("floating_y",
        Math.max(0, getResources().getDisplayMetrics().heightPixels / 2 - dp(38)));
    position.setTitle("Home HQ navigation");

    handle = new TextView(this);
    handle.setText("\u203A");
    handle.setTextColor(Color.argb(220, 255, 255, 255));
    handle.setTextSize(16);
    handle.setPadding(0, 0, dp(2), 0);
    handle.setGravity(Gravity.CENTER);
    handle.setContentDescription("Open kiosk controls. Drag to reposition.");
    bar.addView(handle, new LinearLayout.LayoutParams(dp(34), dp(76)));
    handle.setOnTouchListener(new View.OnTouchListener() {
      float startX, startY;
      int oldX, oldY;
      boolean dragging;
      final int slop = ViewConfiguration.get(NavigationService.this).getScaledTouchSlop();
      @Override public boolean onTouch(View view, MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
          bar.removeCallbacks(fadeHandle); bar.animate().cancel(); bar.setAlpha(0.92f);
          startX = event.getRawX(); startY = event.getRawY();
          oldX = position.x; oldY = position.y; dragging = false;
        } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
          int maxX = Math.max(0, getResources().getDisplayMetrics().widthPixels - bar.getWidth());
          int maxY = Math.max(0, getResources().getDisplayMetrics().heightPixels - bar.getHeight());
          float dx = event.getRawX() - startX, dy = event.getRawY() - startY;
          if (Math.abs(dx) > slop || Math.abs(dy) > slop) dragging = true;
          if (!dragging) return true;
          position.x = Math.max(0, Math.min(maxX, oldX + (int) dx));
          position.y = Math.max(0, Math.min(maxY, oldY + (int) dy));
          windows.updateViewLayout(bar, position);
        } else if (event.getActionMasked() == MotionEvent.ACTION_UP) {
          getSharedPreferences("kiosk", 0).edit()
              .putInt("floating_x", position.x).putInt("floating_y", position.y).apply();
          if (!dragging) view.performClick();
          else scheduleFade();
        } else if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
          scheduleFade();
        }
        return true;
      }
    });
    handle.setOnClickListener(view -> showControls());
    updateVisibility();
    bar.setAlpha(0.75f);
    scheduleFade();
  }

  private void scheduleFade() {
    bar.removeCallbacks(fadeHandle);
    bar.postDelayed(fadeHandle, 2500);
  }

  private void showControls() {
    if (controls != null && controls.isShowing()) return;
    controls = ControlsPopup.show(this, true, ControlsPopup.colors(this),
        () -> startActivity(new Intent(this, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("reload_dashboard", true)),
        () -> openSettings(Settings.ACTION_WIFI_SETTINGS),
        () -> openSettings(Settings.ACTION_SETTINGS), () -> openLauncher());
    controls.setOnDismissListener(dialog -> { controls = null; scheduleFade(); });
  }

  private void openSettings(String action) {
    try { startActivity(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
    catch (android.content.ActivityNotFoundException unavailable) {
      startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
  }

  private void openLauncher() {
    Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
    for (ResolveInfo info : getPackageManager().queryIntentActivities(home, 0)) {
      String pkg = info.activityInfo.packageName;
      if (pkg.equals(getPackageName()) || pkg.equals("com.android.settings")) continue;
      startActivity(new Intent(home).setComponent(new ComponentName(pkg, info.activityInfo.name))
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      return;
    }
    openSettings(Settings.ACTION_SETTINGS);
  }

  private void clampPosition() {
    int width = getResources().getDisplayMetrics().widthPixels;
    int height = getResources().getDisplayMetrics().heightPixels;
    bar.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.AT_MOST),
        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST));
    position.x = Math.max(0, Math.min(position.x, width - bar.getMeasuredWidth()));
    position.y = Math.max(0, Math.min(position.y, height - bar.getMeasuredHeight()));
  }

  private void updateVisibility() {
    if (bar == null) return;
    if (!attached) {
      clampPosition();
      windows.addView(bar, position);
      attached = true;
    }
  }

  private int dp(int value) {
    return Math.round(value * getResources().getDisplayMetrics().density);
  }

  // This service performs navigation actions; it does not inspect other apps' content.
  @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
  @Override public void onInterrupt() { }
  @Override public void onDestroy() {
    if (bar != null) { bar.removeCallbacks(fadeHandle); bar.animate().cancel(); }
    if (controls != null) { controls.setOnDismissListener(null); controls.dismiss(); controls = null; }
    if (attached) {
      try { windows.removeView(bar); } catch (IllegalArgumentException alreadyRemoved) { }
    }
    attached = false;
    if (instance == this) instance = null;
    super.onDestroy();
  }
}
