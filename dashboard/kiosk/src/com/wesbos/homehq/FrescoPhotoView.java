package com.wesbos.homehq;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.PointF;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.text.TextUtils;
import android.util.TypedValue;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.facebook.cache.disk.DiskCacheConfig;
import com.facebook.common.internal.Supplier;
import com.facebook.drawee.backends.pipeline.Fresco;
import com.facebook.drawee.drawable.ScalingUtils;
import com.facebook.drawee.generic.GenericDraweeHierarchy;
import com.facebook.drawee.generic.GenericDraweeHierarchyBuilder;
import com.facebook.drawee.generic.RoundingParams;
import com.facebook.drawee.view.SimpleDraweeView;
import com.facebook.imagepipeline.cache.MemoryCacheParams;
import com.facebook.imagepipeline.common.ResizeOptions;
import com.facebook.imagepipeline.common.RotationOptions;
import com.facebook.imagepipeline.core.ImagePipelineConfig;
import com.facebook.imagepipeline.postprocessors.IterativeBoxBlurPostProcessor;
import com.facebook.imagepipeline.request.ImageRequest;
import com.facebook.imagepipeline.request.ImageRequestBuilder;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;

/**
 * Hardware-optimized native Fresco renderer for Photos tab (Single, Diptych, Triptych, Pano).
 * Reuses pre-allocated SimpleDraweeViews, downsamples to exact slot dimensions, blurs at 240x150,
 * and prefetches the upcoming slide into Fresco's bounded bitmap cache.
 */
public class FrescoPhotoView extends FrameLayout {

  public interface Callback {
    void onNavigate(int delta);
    void onReturnHome();
  }

  private static boolean initialized = false;

  public static void initFresco(Context ctx) {
    if (initialized) return;
    initialized = true;
    final int maxBytes = (int) Math.min(64 * 1024 * 1024, Runtime.getRuntime().maxMemory() / 3);
    Supplier<MemoryCacheParams> memSupplier = () -> new MemoryCacheParams(
        maxBytes,
        96,
        maxBytes / 2,
        48,
        8 * 1024 * 1024);
    DiskCacheConfig diskCfg = DiskCacheConfig.newBuilder(ctx)
        .setBaseDirectoryPath(new File(ctx.getCacheDir(), "fresco_disk"))
        .setBaseDirectoryName("img")
        .setMaxCacheSize(128L * 1024L * 1024L)
        .build();
    ImagePipelineConfig cfg = ImagePipelineConfig.newBuilder(ctx)
        .setDownsampleEnabled(true)
        .setBitmapMemoryCacheParamsSupplier(memSupplier)
        .setMainDiskCacheConfig(diskCfg)
        .setBitmapsConfig(Bitmap.Config.ARGB_8888)
        .build();
    Fresco.initialize(ctx, cfg);
  }

  private final Callback callback;
  private final SimpleDraweeView bgLeft;
  private final SimpleDraweeView bgRight;
  private final LinearLayout slotsRow;
  private final FrameLayout[] slotFrames = new FrameLayout[3];
  private final SimpleDraweeView[] fgViews = new SimpleDraweeView[3];
  private final TextView[] slotEyebrows = new TextView[3];
  private final TextView[] slotTitles = new TextView[3];
  private final LinearLayout[] slotCaptions = new LinearLayout[3];
  private final View[] slotScrims = new View[3];

  private final LinearLayout singleCaption;
  private final TextView singleEyebrow;
  private final TextView singleTitle;
  private final TextView singleSub;

  private final LinearLayout ambientPill;
  private final TextView ambientTime;
  private final TextView ambientWx;

  private final LinearLayout controlsBar;
  private final TextureView videoView;
  private MediaPlayer mediaPlayer;
  private boolean hostResumed = true, videoPrepared;
  private Surface videoSurface;
  private Uri pendingVideoUri;
  private final IterativeBoxBlurPostProcessor blurPostprocessor = new IterativeBoxBlurPostProcessor(2, 12);
  private File mediaDir;
  private ObjectAnimator panoAnim;
  private float touchDownX, touchDownY;
  private String lastRenderKey = "";

  private final Runnable hideControlsTask = () -> setControlsVisible(false);

  public FrescoPhotoView(Context ctx, Callback cb) {
    super(ctx);
    this.callback = cb;
    setBackgroundColor(Color.rgb(8, 12, 9));
    setVisibility(GONE);

    bgLeft = new SimpleDraweeView(ctx);
    bgRight = new SimpleDraweeView(ctx);
    setupBgDrawee(bgLeft);
    setupBgDrawee(bgRight);
    addView(bgLeft, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    addView(bgRight, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

    slotsRow = new LinearLayout(ctx);
    slotsRow.setOrientation(LinearLayout.HORIZONTAL);
    slotsRow.setGravity(Gravity.CENTER);
    addView(slotsRow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

    videoView = new TextureView(ctx);
    videoView.setVisibility(GONE);
    videoView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
      @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
        videoSurface = new Surface(st);
        if (pendingVideoUri != null) {
          Uri u = pendingVideoUri;
          pendingVideoUri = null;
          startVideoInternal(u);
        }
      }
      @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {
        if (mediaPlayer != null) updateVideoTransform(mediaPlayer.getVideoWidth(), mediaPlayer.getVideoHeight());
      }
      @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
        releaseVideoPlayer();
        if (videoSurface != null) { videoSurface.release(); videoSurface = null; }
        return true;
      }
      @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {}
    });
    addView(videoView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

    for (int i = 0; i < 3; i++) {
      FrameLayout frame = new FrameLayout(ctx);
      frame.setClipChildren(true);

      SimpleDraweeView fg = new SimpleDraweeView(ctx);
      GenericDraweeHierarchy h = new GenericDraweeHierarchyBuilder(ctx.getResources())
          .setActualImageScaleType(ScalingUtils.ScaleType.FIT_CENTER)
          .setFadeDuration(160)
          .build();
      fg.setHierarchy(h);
      frame.addView(fg, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

      View scrim = new View(ctx);
      GradientDrawable sg = new GradientDrawable(
          GradientDrawable.Orientation.TOP_BOTTOM,
          new int[] { Color.TRANSPARENT, Color.argb(205, 8, 12, 10) });
      scrim.setBackground(sg);
      LayoutParams slp = new LayoutParams(LayoutParams.MATCH_PARENT, dp(96), Gravity.BOTTOM);
      frame.addView(scrim, slp);

      LinearLayout cap = new LinearLayout(ctx);
      cap.setOrientation(LinearLayout.VERTICAL);
      View rule = new View(ctx);
      rule.setBackgroundColor(Color.rgb(178, 217, 184));
      LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(dp(22), dp(2));
      rlp.bottomMargin = dp(5);
      cap.addView(rule, rlp);

      TextView ey = makeLabel(ctx, 10, Color.rgb(178, 217, 184), true);
      TextView ti = makeLabel(ctx, 18, Color.rgb(243, 242, 233), false);
      ti.setMaxLines(1);
      ti.setEllipsize(TextUtils.TruncateAt.END);
      cap.addView(ey);
      cap.addView(ti);
      LayoutParams clp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
      clp.setMargins(dp(18), 0, dp(18), dp(14));
      frame.addView(cap, clp);

      slotFrames[i] = frame;
      fgViews[i] = fg;
      slotScrims[i] = scrim;
      slotCaptions[i] = cap;
      slotEyebrows[i] = ey;
      slotTitles[i] = ti;
      slotsRow.addView(frame);
    }

    // Single-photo immersive caption (bottom-left)
    singleCaption = new LinearLayout(ctx);
    singleCaption.setOrientation(LinearLayout.VERTICAL);
    View sRule = new View(ctx);
    sRule.setBackgroundColor(Color.rgb(178, 217, 184));
    LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(dp(28), dp(2));
    srlp.bottomMargin = dp(8);
    singleCaption.addView(sRule, srlp);
    singleEyebrow = makeLabel(ctx, 12, Color.rgb(178, 217, 184), true);
    singleTitle = makeLabel(ctx, 26, Color.rgb(243, 242, 233), false);
    singleTitle.setMaxLines(1);
    singleTitle.setEllipsize(TextUtils.TruncateAt.END);
    singleSub = makeLabel(ctx, 15, Color.argb(210, 243, 242, 233), false);
    singleSub.setMaxLines(1);
    singleSub.setEllipsize(TextUtils.TruncateAt.END);
    singleCaption.addView(singleEyebrow);
    singleCaption.addView(singleTitle);
    singleCaption.addView(singleSub);
    LayoutParams sclp = new LayoutParams(dp(740), LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.LEFT);
    sclp.setMargins(dp(32), 0, 0, dp(26));
    addView(singleCaption, sclp);

    // Floating Time & Weather capsule (top-right)
    ambientPill = new LinearLayout(ctx);
    ambientPill.setOrientation(LinearLayout.HORIZONTAL);
    ambientPill.setGravity(Gravity.CENTER_VERTICAL);
    ambientPill.setPadding(dp(13), dp(5), dp(13), dp(5));
    GradientDrawable pillBg = new GradientDrawable();
    pillBg.setColor(Color.argb(165, 10, 15, 12));
    pillBg.setCornerRadius(dp(999));
    pillBg.setStroke(dp(1), Color.argb(48, 178, 217, 184));
    ambientPill.setBackground(pillBg);
    ambientTime = makeLabel(ctx, 17, Color.rgb(243, 242, 233), false);
    ambientTime.setTypeface(Typeface.DEFAULT_BOLD);
    ambientWx = makeLabel(ctx, 13, Color.rgb(178, 217, 184), false);
    ambientWx.setPadding(dp(10), 0, 0, 0);
    ambientPill.addView(ambientTime);
    ambientPill.addView(ambientWx);
    LayoutParams aplp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.RIGHT);
    aplp.setMargins(0, dp(18), dp(20), 0);
    addView(ambientPill, aplp);

    // Tap controls bar (bottom-left, auto-hides after 5s)
    controlsBar = new LinearLayout(ctx);
    controlsBar.setOrientation(LinearLayout.HORIZONTAL);
    controlsBar.setGravity(Gravity.CENTER_VERTICAL);
    controlsBar.setPadding(dp(4), dp(4), dp(4), dp(4));
    GradientDrawable cBg = new GradientDrawable();
    cBg.setColor(Color.argb(195, 16, 23, 19));
    cBg.setCornerRadius(dp(10));
    cBg.setStroke(dp(1), Color.argb(55, 178, 217, 184));
    controlsBar.setBackground(cBg);
    controlsBar.setVisibility(GONE);

    controlsBar.addView(makeCtrlBtn(ctx, "\u2039", false, v -> { wakeControls(); callback.onNavigate(-1); }));
    controlsBar.addView(makeCtrlBtn(ctx, "\u203A", false, v -> { wakeControls(); callback.onNavigate(1); }));
    controlsBar.addView(makeCtrlBtn(ctx, "Return home", true, v -> callback.onReturnHome()));

    LayoutParams cblp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.LEFT);
    cblp.setMargins(dp(16), 0, 0, dp(14));
    addView(controlsBar, cblp);
  }

  private void setupBgDrawee(SimpleDraweeView v) {
    GenericDraweeHierarchy h = new GenericDraweeHierarchyBuilder(getResources())
        .setActualImageScaleType(ScalingUtils.ScaleType.CENTER_CROP)
        .setFadeDuration(0)
        .build();
    v.setHierarchy(h);
    v.setAlpha(0.36f);
  }

  private TextView makeLabel(Context ctx, int sp, int color, boolean caps) {
    TextView tv = new TextView(ctx);
    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
    tv.setTextColor(color);
    tv.setShadowLayer(8f, 0f, 2f, Color.argb(210, 0, 0, 0));
    if (caps) {
      tv.setAllCaps(true);
      tv.setLetterSpacing(0.12f);
      tv.setTypeface(Typeface.DEFAULT_BOLD);
    }
    return tv;
  }

  private Button makeCtrlBtn(Context ctx, String text, boolean accent, OnClickListener click) {
    Button b = new Button(ctx);
    b.setText(text);
    b.setAllCaps(false);
    b.setTextSize(TypedValue.COMPLEX_UNIT_SP, accent ? 14 : 18);
    b.setTextColor(accent ? Color.rgb(178, 217, 184) : Color.rgb(243, 242, 233));
    b.setPadding(dp(14), 0, dp(14), 0);
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(accent ? Color.argb(38, 178, 217, 184) : Color.TRANSPARENT);
    bg.setCornerRadius(dp(7));
    b.setBackground(bg);
    b.setOnClickListener(click);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
        LayoutParams.WRAP_CONTENT, dp(38));
    lp.setMargins(dp(2), 0, dp(2), 0);
    b.setLayoutParams(lp);
    return b;
  }

  public void setMediaDir(File dir) {
    this.mediaDir = dir;
  }

  private Uri resolveUri(String url) {
    if (url != null && mediaDir != null) {
      int idx = url.indexOf("/media/");
      if (idx >= 0) {
        try {
          String name = java.net.URLDecoder.decode(url.substring(idx + 7), "UTF-8").replaceAll("[^a-zA-Z0-9._-]", "");
          File f = new File(mediaDir, name);
          if (f.exists()) return Uri.fromFile(f);
        } catch (Exception ignored) {}
      }
    }
    return Uri.parse(url);
  }

  public void prefetchJson(String jsonStr) {
    try {
      JSONArray arr = new JSONArray(jsonStr);
      for (int i = 0; i < arr.length(); i++) {
        JSONObject pf = arr.optJSONObject(i);
        if (pf == null) continue;
        String nu = pf.optString("url", "");
        if (nu.isEmpty()) continue;
        ImageRequest nReq = ImageRequestBuilder.newBuilderWithSource(resolveUri(nu))
            .setRotationOptions(RotationOptions.autoRotate())
            .setResizeOptions(new ResizeOptions(dp(pf.optInt("w", 1280)), dp(pf.optInt("h", 800))))
            .build();
        Fresco.getImagePipeline().prefetchToBitmapCache(nReq, getContext());
      }
    } catch (Exception ignored) {}
  }

  public void updateAmbient(String time, String wx) {
    ambientTime.setText(time != null ? time : "");
    if (wx != null && !wx.isEmpty()) {
      ambientWx.setText("  |  " + wx);
      ambientWx.setVisibility(VISIBLE);
    } else {
      ambientWx.setVisibility(GONE);
    }
  }

  private void clearPhotoControllers() {
    if (panoAnim != null) { panoAnim.cancel(); panoAnim = null; }
    bgLeft.setController(null);
    bgRight.setController(null);
    for (SimpleDraweeView view : fgViews) {
      view.setLayerType(LAYER_TYPE_NONE, null);
      view.setController(null);
      view.setTranslationX(0f);
    }
  }

  public void hide() {
    clearPhotoControllers();
    lastRenderKey = "";
    releaseVideoPlayer();
    videoView.setVisibility(GONE);
    setVisibility(GONE);
  }

  public void onHostPause() {
    hostResumed = false;
    if (panoAnim != null) panoAnim.pause();
    if (mediaPlayer != null && videoPrepared) {
      try { mediaPlayer.pause(); } catch (IllegalStateException e) {
        Log.w("HomeHQ-Photos", "Cannot pause failed player", e);
        releaseVideoPlayer(); lastRenderKey = "";
      }
    }
  }

  public void onHostResume() {
    hostResumed = true;
    if (panoAnim != null) panoAnim.resume();
    if (mediaPlayer != null && videoPrepared) {
      try { mediaPlayer.start(); } catch (IllegalStateException e) {
        Log.w("HomeHQ-Photos", "Cannot resume failed player", e);
        releaseVideoPlayer(); lastRenderKey = "";
      }
    }
  }

  private void releaseVideoPlayer() {
    pendingVideoUri = null;
    videoPrepared = false;
    MediaPlayer previous = mediaPlayer;
    mediaPlayer = null;
    if (previous != null) {
      previous.setOnPreparedListener(null);
      previous.setOnVideoSizeChangedListener(null);
      previous.setOnErrorListener(null);
      try { previous.release(); } catch (Exception e) { Log.w("HomeHQ-Photos", "Player release failed", e); }
    }
  }

  private void startVideoInternal(Uri uri) {
    releaseVideoPlayer();
    if (videoSurface == null) {
      pendingVideoUri = uri;
      return;
    }
    try {
      MediaPlayer mp = new MediaPlayer();
      mediaPlayer = mp;
      mp.setDataSource(getContext(), uri);
      mp.setSurface(videoSurface);
      mp.setLooping(true);
      mp.setVolume(0f, 0f);
      mp.setOnVideoSizeChangedListener((p, vw, vh) -> { if (p == mediaPlayer) updateVideoTransform(vw, vh); });
      mp.setOnPreparedListener(p -> {
        if (p != mediaPlayer) return;
        videoPrepared = true;
        updateVideoTransform(p.getVideoWidth(), p.getVideoHeight());
        if (hostResumed) {
          try { p.start(); } catch (IllegalStateException e) {
            Log.w("HomeHQ-Photos", "Cannot start failed player", e);
            releaseVideoPlayer(); lastRenderKey = "";
          }
        }
      });
      mp.setOnErrorListener((p, what, extra) -> {
        if (p != mediaPlayer) return true;
        Log.w("HomeHQ-Photos", "Video playback failed: " + what + "/" + extra);
        lastRenderKey = "";
        releaseVideoPlayer();
        return true;
      });
      mp.prepareAsync();
    } catch (Exception e) {
      releaseVideoPlayer();
    }
  }

  private void updateVideoTransform(int vw, int vh) {
    int viewW = videoView.getWidth();
    int viewH = videoView.getHeight();
    if (vw <= 0 || vh <= 0 || viewW <= 0 || viewH <= 0) return;
    float viewAr = viewW / (float) viewH;
    float vidAr = vw / (float) vh;
    float sx = 1f, sy = 1f;
    if (vw >= vh) {
      // Fill the display without stretching. Wide video crops equally at its side edges.
      if (vidAr > viewAr) sx = vidAr / viewAr;
      else sy = viewAr / vidAr;
    } else if (vidAr > viewAr) {
      sy = viewAr / vidAr;
    } else {
      sx = vidAr / viewAr;
    }
    Matrix m = new Matrix();
    m.setScale(sx, sy, viewW / 2f, viewH / 2f);
    videoView.setTransform(m);
  }

  public void showSlide(String jsonStr) {
    try {
      JSONObject o = new JSONObject(jsonStr);
      String layout = o.optString("layout", "wide");
      boolean pure = o.optBoolean("pure", false);
      updateAmbient(o.optString("time", ""), o.optString("wx", ""));

      JSONArray items = o.optJSONArray("items");
      if (items == null || items.length() == 0) {
        hide();
        return;
      }

      int count = Math.min(3, items.length());
      StringBuilder keyB = new StringBuilder(layout).append('|').append(pure);
      for (int i = 0; i < count; i++) {
        keyB.append('|').append(items.getJSONObject(i).optString("url"));
      }
      String key = keyB.toString();
      if (key.equals(lastRenderKey) && getVisibility() == VISIBLE) {
        return;
      }
      lastRenderKey = key;

      if (panoAnim != null) {
        panoAnim.cancel();
        panoAnim = null;
      }

      boolean singleVideo = (count == 1 && "video".equals(items.getJSONObject(0).optString("type", "image")));
      if (singleVideo) {
        clearPhotoControllers();
        bgLeft.setVisibility(GONE);
        bgRight.setVisibility(GONE);
        slotsRow.setVisibility(GONE);
        videoView.setVisibility(VISIBLE);
        ambientPill.setVisibility(pure ? GONE : VISIBLE);
        singleCaption.setVisibility(!pure ? VISIBLE : GONE);
        JSONObject it0 = items.getJSONObject(0);
        if (!pure) {
          singleEyebrow.setText(it0.optString("eyebrow", "MOTION"));
          singleTitle.setText(it0.optString("title", "Shared Video"));
          String sub = it0.optString("sub", "");
          singleSub.setText(sub);
          singleSub.setVisibility(sub.isEmpty() ? GONE : VISIBLE);
        }
        startVideoInternal(resolveUri(it0.optString("url", "")));
        JSONArray prefetch = o.optJSONArray("prefetch");
        if (prefetch != null) prefetchJson(prefetch.toString());
        setVisibility(VISIBLE);
        return;
      }

      releaseVideoPlayer();
      videoView.setVisibility(GONE);
      slotsRow.setVisibility(VISIBLE);

      boolean multi = count >= 2;
      int padH = multi ? dp(12) : 0;
      int padV = multi ? dp(10) : 0;
      slotsRow.setPadding(padH, padV, padH, padV);

      // Background setup: skip blur decode entirely when photos fill ~98-100% of screen (wide/classic/pano/3:4-fill/triptych)
      boolean fullBleedSingle = (count == 1 && ("wide".equals(layout) || "classic".equals(layout) || "pano".equals(layout)));
      boolean fill2All = (count == 2
          && items.getJSONObject(0).optDouble("ar", 1.5) > 0.65
          && items.getJSONObject(1).optDouble("ar", 1.5) > 0.65);
      if (fullBleedSingle || fill2All || count == 3) {
        bgLeft.setVisibility(GONE);
        bgRight.setVisibility(GONE);
      } else if (count == 2) {
        bgLeft.setLayoutParams(new LayoutParams(dp(640), LayoutParams.MATCH_PARENT, Gravity.LEFT));
        bgRight.setLayoutParams(new LayoutParams(dp(640), LayoutParams.MATCH_PARENT, Gravity.RIGHT));
        bgLeft.setVisibility(VISIBLE);
        bgRight.setVisibility(VISIBLE);
        loadBlur(bgLeft, items.getJSONObject(0).optString("url"));
        loadBlur(bgRight, items.getJSONObject(1).optString("url"));
      } else {
        bgLeft.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        bgLeft.setVisibility(VISIBLE);
        bgRight.setVisibility(GONE);
        loadBlur(bgLeft, items.getJSONObject(0).optString("url"));
      }

      ambientPill.setVisibility(pure ? GONE : VISIBLE);
      singleCaption.setVisibility(!multi && !pure ? VISIBLE : GONE);

      for (int i = 0; i < 3; i++) {
        if (i >= count) {
          slotFrames[i].setVisibility(GONE);
          fgViews[i].setLayerType(LAYER_TYPE_NONE, null);
          fgViews[i].setController(null);
          continue;
        }
        JSONObject it = items.getJSONObject(i);
        String url = it.optString("url", "");
        double ar = it.optDouble("ar", 1.5);
        slotFrames[i].setVisibility(VISIBLE);

        int slotW = count == 3 ? dp(410) : count == 2 ? dp(623) : dp(1280);
        int slotH = multi ? dp(780) : dp(800);
        boolean fill2 = (count == 2 && ar > 0.65 && ar <= 0.85);
        boolean focusFill = fullBleedSingle || fill2 || count == 3;

        LinearLayout.LayoutParams flp;
        if (count == 1) {
          flp = new LinearLayout.LayoutParams(
              "pano".equals(layout) ? dp(1480) : LayoutParams.MATCH_PARENT,
              LayoutParams.MATCH_PARENT);
        } else if (fill2 || count == 3) {
          flp = new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
          if (i > 0) flp.leftMargin = dp(10);
        } else {
          int w = Math.min(slotW, (int) Math.round(slotH * ar));
          flp = new LinearLayout.LayoutParams(w, LayoutParams.MATCH_PARENT);
          if (i > 0) flp.leftMargin = dp(10);
        }
        slotFrames[i].setLayoutParams(flp);

        GenericDraweeHierarchy h = fgViews[i].getHierarchy();
        if (focusFill) {
          h.setActualImageScaleType(ScalingUtils.ScaleType.FOCUS_CROP);
          h.setActualImageFocusPoint(new PointF(0.5f, 0.40f));
        } else {
          h.setActualImageScaleType(ScalingUtils.ScaleType.FIT_CENTER);
        }
        h.setRoundingParams(multi ? RoundingParams.fromCornersRadius(dp(6))
            : (!fullBleedSingle ? RoundingParams.fromCornersRadius(dp(8)) : null));

        fgViews[i].setTranslationX(0f);
        fgViews[i].setScaleX(1f);
        fgViews[i].setScaleY(1f);
        fgViews[i].setLayerType("pano".equals(layout) ? LAYER_TYPE_HARDWARE : LAYER_TYPE_NONE, null);
        ImageRequest req = ImageRequestBuilder.newBuilderWithSource(resolveUri(url))
            .setRotationOptions(RotationOptions.autoRotate())
            .setResizeOptions(new ResizeOptions(slotW, slotH))
            .build();
        h.setFadeDuration(Fresco.getImagePipeline().isInBitmapMemoryCache(req) ? 0 : 220);
        fgViews[i].setController(Fresco.newDraweeControllerBuilder()
            .setImageRequest(req)
            .setOldController(fgViews[i].getController())
            .build());

        if (count == 1 && "pano".equals(layout)) {
          panoAnim = ObjectAnimator.ofFloat(fgViews[i], "translationX", -dp(80), dp(80));
          panoAnim.setDuration(22000);
          panoAnim.setRepeatCount(ValueAnimator.INFINITE);
          panoAnim.setRepeatMode(ValueAnimator.REVERSE);
          panoAnim.setInterpolator(new AccelerateDecelerateInterpolator());
          panoAnim.start();
        }

        if (multi && !pure) {
          String ey = it.optString("eyebrow", "");
          String ti = it.optString("title", "");
          boolean hasCap = !ey.isEmpty() || !ti.isEmpty();
          slotCaptions[i].setVisibility(hasCap ? VISIBLE : GONE);
          slotScrims[i].setVisibility(hasCap ? VISIBLE : GONE);
          slotEyebrows[i].setText(ey);
          slotEyebrows[i].setVisibility(ey.isEmpty() ? GONE : VISIBLE);
          slotTitles[i].setText(ti);
          slotTitles[i].setVisibility(ti.isEmpty() ? GONE : VISIBLE);
        } else {
          slotCaptions[i].setVisibility(GONE);
          slotScrims[i].setVisibility(count == 1 && !pure ? VISIBLE : GONE);
        }
      }

      if (!multi && !pure) {
        JSONObject it0 = items.getJSONObject(0);
        singleEyebrow.setText(it0.optString("eyebrow", "MEMORY"));
        singleTitle.setText(it0.optString("title", ""));
        String sub = it0.optString("sub", "");
        singleSub.setText(sub);
        singleSub.setVisibility(sub.isEmpty() ? GONE : VISIBLE);
      }

      JSONArray prefetch = o.optJSONArray("prefetch");
      if (prefetch != null) prefetchJson(prefetch.toString());

      setVisibility(VISIBLE);
      slotsRow.animate().cancel();
      slotsRow.setLayerType(LAYER_TYPE_HARDWARE, null);
      slotsRow.setAlpha(0.35f);
      slotsRow.setScaleX(1f);
      slotsRow.setScaleY(1f);
      slotsRow.animate()
          .alpha(1f)
          .setDuration(280)
          .setInterpolator(new AccelerateDecelerateInterpolator())
          .withEndAction(() -> slotsRow.setLayerType(LAYER_TYPE_NONE, null))
          .start();
    } catch (Exception ignored) {}
  }

  private void loadBlur(SimpleDraweeView target, String url) {
    if (url == null || url.isEmpty()) return;
    ImageRequest req = ImageRequestBuilder.newBuilderWithSource(resolveUri(url))
        .setRotationOptions(RotationOptions.autoRotate())
        .setResizeOptions(new ResizeOptions(192, 120))
        .setPostprocessor(blurPostprocessor)
        .build();
    target.setController(Fresco.newDraweeControllerBuilder()
        .setImageRequest(req)
        .setOldController(target.getController())
        .build());
  }

  private void setControlsVisible(boolean show) {
    controlsBar.setVisibility(show ? VISIBLE : GONE);
  }

  private void wakeControls() {
    removeCallbacks(hideControlsTask);
    setControlsVisible(true);
    postDelayed(hideControlsTask, 5000);
  }

  @Override
  public boolean onTouchEvent(MotionEvent ev) {
    if (getVisibility() != VISIBLE) return false;
    switch (ev.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        touchDownX = ev.getX();
        touchDownY = ev.getY();
        return true;
      case MotionEvent.ACTION_UP:
        float dx = ev.getX() - touchDownX;
        float dy = ev.getY() - touchDownY;
        if (Math.abs(dx) > dp(40) && Math.abs(dx) > Math.abs(dy) * 1.4f) {
          callback.onNavigate(dx < 0 ? 1 : -1);
        } else {
          wakeControls();
        }
        return true;
    }
    return super.onTouchEvent(ev);
  }

  private int dp(int v) {
    return (int) TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
  }
}
