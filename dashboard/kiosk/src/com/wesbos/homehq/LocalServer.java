package com.wesbos.homehq;

import android.content.Context;
import android.os.Environment;
import android.os.StatFs;
import android.util.Log;
import android.util.Xml;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.io.StringReader;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

/**
 * Embedded lightweight LAN HTTP server (port 8766) for Home HQ.
 * - Serves the Mobile Controller PWA at http://<frame-ip>:8766/
 * - Streams photo/video uploads directly to /sdcard/HomeHQ/media/
 * - Serves media with HTTP Range (206) support for smooth MP4 playback
 * - Syncs live dashboard state & remote commands with MainActivity's WebView
 */
public class LocalServer {
  private static final String TAG = "HomeHQ-LAN";
  public static final int PORT = 8766;
  public static final int HTTPS_PORT = 8443;
  private final FrameTls tls;
  private volatile ServerSocket secureSocket;
  private volatile boolean secureReady;

  public interface Listener {
    void onCommand(String type, String payloadJson);
  }

  private final Context ctx;
  private final Listener listener;
  private final ExecutorService pool = new java.util.concurrent.ThreadPoolExecutor(
      6, 6, 0L, java.util.concurrent.TimeUnit.MILLISECONDS,
      new java.util.concurrent.ArrayBlockingQueue<Runnable>(16));
  private final ExecutorService netPool = Executors.newFixedThreadPool(6);
  // Network leaves never submit work to the refresh pool that waits for them.
  private final ExecutorService fetchPool = Executors.newFixedThreadPool(6);
  // Optional prewarming stays bounded and never blocks live feed refreshes.
  private final ExecutorService thumbPool = new java.util.concurrent.ThreadPoolExecutor(
      1, 1, 0L, java.util.concurrent.TimeUnit.MILLISECONDS,
      new java.util.concurrent.ArrayBlockingQueue<Runnable>(8),
      new java.util.concurrent.ThreadPoolExecutor.DiscardOldestPolicy());
  private final Object lock = new Object();
  private final Object uploadLock = new Object();
  private static final class CacheEntry {
    final String json;
    final long at;
    volatile boolean refreshing;
    CacheEntry(String json, long at) { this.json = json; this.at = at; }
  }
  private final java.util.concurrent.ConcurrentHashMap<String, CacheEntry> apiCache = new java.util.concurrent.ConcurrentHashMap<>();
  private File rootDir;
  private File mediaDir;
  private File mediaJsonFile;
  private File stateJsonFile;
  private File feedCacheFile;
  private File thumbDir;
  private volatile long lastCacheSaveAt = 0;
  private ServerSocket serverSocket;
  private volatile boolean running;

  public LocalServer(Context ctx, Listener listener) {
    this.ctx = ctx.getApplicationContext();
    this.listener = listener;
    initDirs();
    tls = new FrameTls(this.ctx);
  }

  private void initDirs() {
    File ext = new File(Environment.getExternalStorageDirectory(), "HomeHQ");
    if ((ext.exists() || ext.mkdirs()) && ext.canWrite()) {
      rootDir = ext;
    } else {
      File appExt = ctx.getExternalFilesDir(null);
      rootDir = appExt != null ? new File(appExt, "HomeHQ") : new File(ctx.getFilesDir(), "HomeHQ");
      rootDir.mkdirs();
    }
    mediaDir = new File(rootDir, "media");
    mediaDir.mkdirs();
    mediaJsonFile = new File(rootDir, "media.json");
    stateJsonFile = new File(rootDir, "state.json");
    feedCacheFile = new File(ctx.getCacheDir(), "feed_cache.json");
    thumbDir = new File(ctx.getCacheDir(), "thumbs");
    thumbDir.mkdirs();
  }

  public File getMediaDir() { return mediaDir; }

  public void start() {
    if (running) return;
    running = true;
    Thread t = new Thread(() -> {
      try {
        serverSocket = new ServerSocket(PORT);
        Log.i(TAG, "LAN server listening on " + getLocalIp() + ":" + PORT + " (storage: " + rootDir + ")");
        loadFeedCache();
        netPool.submit(this::prewarmFeeds);
        while (running) {
          Socket s = serverSocket.accept();
          try { pool.submit(() -> handle(s)); }
          catch (java.util.concurrent.RejectedExecutionException busy) { s.close(); }
        }
      } catch (IOException e) {
        if (running) Log.e(TAG, "Server error", e);
      }
    }, "HomeHQ-LAN");
    t.setDaemon(true);
    t.start();
    Thread secure = new Thread(() -> {
      while (running) {
        try {
          String ip = getLocalIp();
          secureSocket = tls.forAddress(ip).getServerSocketFactory().createServerSocket(HTTPS_PORT);
          ((javax.net.ssl.SSLServerSocket) secureSocket).setEnabledProtocols(new String[] { "TLSv1.2" });
          secureSocket.setSoTimeout(15000);
          secureReady = true;
          Log.i(TAG, "Frame HTTPS listening on " + ip + ":" + HTTPS_PORT);
          while (running && ip.equals(getLocalIp()) && !tls.needsRefresh(ip)) {
            try {
              Socket client = secureSocket.accept();
              try { pool.submit(() -> handle(client)); }
              catch (java.util.concurrent.RejectedExecutionException busy) { client.close(); }
            } catch (java.net.SocketTimeoutException refresh) { }
          }
        } catch (Exception e) {
          if (running) Log.e(TAG, "HTTPS setup failed", e);
          try { Thread.sleep(5000); } catch (InterruptedException stopped) { return; }
        } finally {
          secureReady = false;
          try { if (secureSocket != null) secureSocket.close(); } catch (IOException ignored) { }
        }
      }
    }, "HomeHQ-HTTPS");
    secure.setDaemon(true); secure.start();
  }

  public void stop() {
    running = false;
    try { if (serverSocket != null) serverSocket.close(); } catch (IOException ignored) {}
    try { if (secureSocket != null) secureSocket.close(); } catch (IOException ignored) {}
    pool.shutdownNow();
    netPool.shutdownNow();
    fetchPool.shutdownNow();
    thumbPool.shutdownNow();
  }

  public static String getLocalIp() {
    try {
      Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
      while (ifaces.hasMoreElements()) {
        NetworkInterface ni = ifaces.nextElement();
        if (!ni.isUp() || ni.isLoopback()) continue;
        Enumeration<InetAddress> addrs = ni.getInetAddresses();
        while (addrs.hasMoreElements()) {
          InetAddress addr = addrs.nextElement();
          if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
            return addr.getHostAddress();
          }
        }
      }
    } catch (Exception ignored) {}
    return "127.0.0.1";
  }

  private void handle(Socket s) {
    try (Socket sock = s) {
      sock.setTcpNoDelay(true);
      sock.setReceiveBufferSize(131072);
      sock.setSoTimeout(15000);
      BufferedInputStream in = new BufferedInputStream(sock.getInputStream(), 65536);
      OutputStream out = sock.getOutputStream();

      for (int reqCount = 0; running && reqCount < 64; reqCount++) {
        sock.setSoTimeout(15000);
        String requestLine = readLine(in);
        if (requestLine == null || requestLine.isEmpty()) break;
        String[] parts = requestLine.split(" ");
        if (parts.length < 2) break;
        String method = parts[0].toUpperCase();
        String rawTarget = parts[1];

        Map<String, String> headers = new HashMap<>();
        String h;
        while ((h = readLine(in)) != null && !h.isEmpty()) {
          int idx = h.indexOf(':');
          if (idx > 0) headers.put(h.substring(0, idx).trim().toLowerCase(), h.substring(idx + 1).trim());
        }

        // Blocking workers must never wait on idle browser keep-alive sockets.
        boolean keepAlive = false;

        if ("OPTIONS".equals(method)) {
          sendHeaders(out, 204, "No Content", "text/plain", 0, null);
          out.flush();
          if (!keepAlive) break;
          continue;
        }

        int qIdx = rawTarget.indexOf('?');
        String path = qIdx >= 0 ? rawTarget.substring(0, qIdx) : rawTarget;
        Map<String, String> query = parseQuery(qIdx >= 0 ? rawTarget.substring(qIdx + 1) : "");
        long contentLength = 0;
        if (headers.containsKey("content-length")) {
          try { contentLength = Long.parseLong(headers.get("content-length")); } catch (NumberFormatException ignored) {}
        }

        if ("GET".equals(method) && ("/".equals(path) || "/remote".equals(path) || "/remote.html".equals(path))) {
          serveAsset(out, "site/remote.html", "text/html; charset=utf-8");
        } else if ("GET".equals(method) && "/compress-worker.js".equals(path)) {
          serveAsset(out, "site/compress-worker.js", "application/javascript; charset=utf-8");
        } else if ("GET".equals(method) && "/mp4-muxer.js".equals(path)) {
          serveAsset(out, "site/mp4-muxer.js", "application/javascript; charset=utf-8");
        } else if ("GET".equals(method) && "/sw.js".equals(path)) {
          serveAsset(out, "site/sw.js", "application/javascript; charset=utf-8");
        } else if ("GET".equals(method) && "/remote-manifest.json".equals(path)) {
          String manifest = "{\"name\":\"Home HQ Studio\",\"short_name\":\"Home HQ\",\"start_url\":\"/\",\"display\":\"standalone\",\"background_color\":\"#0c120f\",\"theme_color\":\"#0c120f\"}";
          sendBytes(out, 200, "application/manifest+json; charset=utf-8", manifest.getBytes(StandardCharsets.UTF_8));
        } else if ("GET".equals(method) && "/api/secure-setup".equals(path)) {
          JSONObject setup = new JSONObject();
          setup.put("available", secureReady);
          if (secureReady) {
            setup.put("httpsUrl", "https://" + getLocalIp() + ":" + HTTPS_PORT + "/remote.html");
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(tls.rootBytes());
            StringBuilder fingerprint = new StringBuilder();
            for (byte value : digest) { if (fingerprint.length() > 0) fingerprint.append(':'); fingerprint.append(String.format("%02X", value & 255)); }
            setup.put("sha256", fingerprint.toString()); setup.put("expires", tls.expires());
          }
          sendJson(out, 200, setup.toString());
        } else if ("GET".equals(method) && "/controller-ca.crt".equals(path)) {
          byte[] certificate = tls.rootBytes();
          if (certificate == null) sendJson(out, 503, "{}");
          else sendBytes(out, 200, "application/x-x509-ca-cert", certificate);
        } else if ("GET".equals(method) && "/api/status".equals(path)) {
          JSONObject st = new JSONObject();
          StatFs fs = new StatFs(rootDir.getAbsolutePath());
          st.put("ip", getLocalIp());
          st.put("port", PORT);
          st.put("freeMB", fs.getAvailableBytes() / (1024L * 1024L));
          st.put("totalMB", fs.getTotalBytes() / (1024L * 1024L));
          st.put("mediaCount", readMediaArray().length());
          st.put("storage", rootDir.getAbsolutePath());
          sendJson(out, 200, st.toString());
        } else if ("GET".equals(method) && "/api/media".equals(path)) {
          sendJson(out, 200, readMediaArray().toString());
        } else if ("GET".equals(method) && "/api/upload-status".equals(path)) {
          synchronized (uploadLock) {
            String session = opt(query, "session", "");
            if (!session.matches("[a-f0-9]{32}")) { sendJson(out, 400, "{}"); }
            else {
              String id = "u_" + session;
              JSONObject status = new JSONObject();
              status.put("offset", new File(mediaDir, id + ".part").length());
              JSONArray media = readMediaArray();
              for (int i = 0; i < media.length(); i++) {
                JSONObject item = media.getJSONObject(i);
                if (id.equals(item.optString("id"))) { status.put("item", item); break; }
              }
              sendJson(out, 200, status.toString());
            }
          }
        } else if ("POST".equals(method) && "/api/upload".equals(path)) {
          sock.setSoTimeout(120000);
          synchronized (uploadLock) { handleUpload(in, out, query, contentLength); }
        } else if ("POST".equals(method) && "/api/media/update".equals(path)) {
          JSONObject body = new JSONObject(readBodyString(in, contentLength));
          handleMediaUpdate(out, body);
        } else if ("GET".equals(method) && path.startsWith("/media/")) {
          String name = URLDecoder.decode(path.substring(7), "UTF-8").replaceAll("[^a-zA-Z0-9._-]", "");
          serveFile(out, new File(mediaDir, name), headers.get("range"));
        } else if ("GET".equals(method) && "/api/state".equals(path)) {
          sendJson(out, 200, readStateObject().toString());
        } else if ("POST".equals(method) && "/api/state".equals(path)) {
          JSONObject body = new JSONObject(readBodyString(in, contentLength));
          synchronized (lock) {
            JSONObject cur = readStateObject();
            JSONArray names = body.names();
            if (names != null) {
              for (int i = 0; i < names.length(); i++) {
                String k = names.getString(i);
                cur.put(k, body.get(k));
              }
            }
            writeString(stateJsonFile, cur.toString());
          }
          if (listener != null) listener.onCommand("state", body.toString());
          sendJson(out, 200, "{\"ok\":true}");
        } else if ("POST".equals(method) && "/api/command".equals(path)) {
          String bodyStr = readBodyString(in, contentLength);
          if (listener != null) listener.onCommand("command", bodyStr);
          sendJson(out, 200, "{\"ok\":true}");
        } else if ("GET".equals(method) && "/api/markets".equals(path)) {
          handleMarkets(out, opt(query, "symbols", ""), opt(query, "range", "5d"));
        } else if ("GET".equals(method) && "/api/weather".equals(path)) {
          handleWeather(out, opt(query, "lat", "51.505"), opt(query, "lon", "-0.0235"), opt(query, "tz", "Europe/London"));
        } else if ("GET".equals(method) && "/api/rss".equals(path)) {
          handleRss(out, opt(query, "feed", "world"));
        } else if ("GET".equals(method) && "/api/hn".equals(path)) {
          handleHn(out);
        } else if ("GET".equals(method) && "/api/thumb".equals(path)) {
          handleThumb(out, opt(query, "f", ""), opt(query, "w", "500"));
        } else {
          sendBytes(out, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
          break;
        }
        if (!keepAlive) break;
      }
    } catch (java.net.SocketTimeoutException ignored) {
    } catch (Throwable t) {
      Log.e(TAG, "Request error", t);
    }
  }

  private static String opt(Map<String, String> m, String k, String def) {
    String v = m.get(k);
    return (v != null && !v.isEmpty()) ? v : def;
  }

  private void handleUpload(InputStream in, OutputStream out, Map<String, String> q, long contentLength) throws Exception {
    if (contentLength <= 0) {
      sendJson(out, 400, "{\"error\":\"Empty body\"}");
      return;
    }
    String origName = opt(q, "name", "photo.jpg");
    String ext = "";
    int dot = origName.lastIndexOf('.');
    if (dot >= 0) ext = origName.substring(dot).toLowerCase().replaceAll("[^a-z0-9.]", "");
    if (ext.isEmpty()) ext = "video".equals(q.get("type")) ? ".mp4" : ".jpg";

    String session = opt(q, "session", "");
    if (!session.isEmpty() && !session.matches("[a-f0-9]{32}")) { sendJson(out, 400, "{}"); return; }
    long offset = Long.parseLong(opt(q, "offset", "0"));
    long total = Long.parseLong(opt(q, "total", String.valueOf(contentLength)));
    Log.i(TAG, "Upload receive session=" + session + " offset=" + offset + " chunkBytes=" + contentLength + " totalBytes=" + total);
    if (offset < 0 || total <= 0 || offset > total || contentLength > total - offset || (!session.isEmpty() && contentLength > 8L * 1024 * 1024)) {
      sendJson(out, 400, "{}"); return;
    }
    String id = "m_" + System.currentTimeMillis() + "_" + Math.round(Math.random() * 999);
    if (!session.isEmpty()) id = "u_" + session;
    String filename = id + ext;
    File dest = new File(mediaDir, filename);
    File partial = new File(mediaDir, session.isEmpty() ? filename + ".part" : id + ".part");
    if (!session.isEmpty()) {
      if (partial.length() != offset || dest.exists()) { sendJson(out, 409, "{}"); return; }
      File descriptor = new File(mediaDir, id + ".upload");
      String signature = total + ":" + filename;
      if (descriptor.exists() && !signature.equals(readString(descriptor))) { sendJson(out, 409, "{}"); return; }
      if (!descriptor.exists()) writeString(descriptor, signature);
    }
    if (total - offset > new StatFs(mediaDir.getAbsolutePath()).getAvailableBytes() - 16L * 1024 * 1024) {
      sendJson(out, 507, "{\"error\":\"Insufficient storage\"}");
      return;
    }

    byte[] buf = new byte[65536];
    long remaining = contentLength;
    try (OutputStream fos = new java.io.BufferedOutputStream(new FileOutputStream(partial, !session.isEmpty()), 65536)) {
      while (remaining > 0) {
        int r = in.read(buf, 0, (int) Math.min(buf.length, remaining));
        if (r < 0) throw new IOException("Incomplete upload");
        fos.write(buf, 0, r);
        remaining -= r;
      }
      fos.flush();
    } catch (Exception e) {
      Log.w(TAG, "Upload interrupted session=" + session + " offset=" + offset, e);
      if (session.isEmpty()) partial.delete();
      else { try (RandomAccessFile rollback = new RandomAccessFile(partial, "rw")) { rollback.setLength(offset); } }
      throw e;
    }
    if (!session.isEmpty() && partial.length() < total) {
      sendJson(out, 200, "{\"offset\":" + partial.length() + "}");
      return;
    }
    if (!partial.renameTo(dest)) {
      partial.delete();
      throw new IOException("Cannot commit upload");
    }

    String type = "video".equals(q.get("type")) || ext.equals(".mp4") || ext.equals(".webm") ? "video" : "image";
    JSONObject item = new JSONObject();
    item.put("id", id);
    item.put("filename", filename);
    item.put("type", type);
    item.put("o", opt(q, "o", "l"));
    item.put("place", opt(q, "place", ""));
    item.put("date", opt(q, "date", new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date())));
    item.put("caption", opt(q, "caption", ""));
    int mw = 0, mh = 0;
    try { mw = Integer.parseInt(opt(q, "w", "0")); } catch (Exception ignored) {}
    try { mh = Integer.parseInt(opt(q, "h", "0")); } catch (Exception ignored) {}
    if (mw > 0 && mh > 0) { item.put("w", mw); item.put("h", mh); }
    String col = opt(q, "col", "");
    if (!col.isEmpty()) item.put("col", col);
    String dhash = opt(q, "dhash", "");
    if (!dhash.isEmpty()) item.put("dhash", dhash);
    item.put("fav", false);
    item.put("sizeBytes", dest.length());

    synchronized (lock) {
      JSONArray arr = readMediaArray();
      JSONArray next = new JSONArray();
      next.put(item);
      for (int i = 0; i < arr.length(); i++) next.put(arr.get(i));
      writeString(mediaJsonFile, next.toString());
    }
    if ("image".equals(type)) {
      thumbPool.submit(() -> {
        ensureThumb(dest, 320);
        ensureThumb(dest, 500);
      });
    }
    Log.i(TAG, "Upload committed id=" + id + " bytes=" + dest.length());
    new File(mediaDir, id + ".upload").delete();
    if (listener != null) listener.onCommand("media", item.toString());
    sendJson(out, 200, item.toString());
  }

  private void handleMediaUpdate(OutputStream out, JSONObject body) throws Exception {
    String action = body.optString("action");
    String id = body.optString("id");
    JSONArray idsArr = body.optJSONArray("ids");
    java.util.HashSet<String> targetIds = new java.util.HashSet<>();
    if (id != null && !id.isEmpty()) targetIds.add(id);
    if (idsArr != null) {
      for (int i = 0; i < idsArr.length(); i++) targetIds.add(idsArr.optString(i));
    }
    java.util.HashSet<String> removedFiles = new java.util.HashSet<>();
    synchronized (lock) {
      JSONArray arr = readMediaArray();
      JSONArray next = new JSONArray();
      JSONObject pinned = null;
      for (int i = 0; i < arr.length(); i++) {
        JSONObject o = arr.getJSONObject(i);
        if (targetIds.contains(o.optString("id"))) {
          if ("delete".equals(action)) {
            File f = new File(mediaDir, o.optString("filename"));
            if (f.exists() && !f.delete()) { next.put(o); continue; }
            removedFiles.add(f.getName());
            continue;
          } else if ("fav".equals(action)) {
            o.put("fav", !o.optBoolean("fav", false));
          } else if ("fav_on".equals(action)) {
            o.put("fav", true);
          } else if ("edit".equals(action)) {
            if (body.has("place")) o.put("place", body.optString("place"));
            if (body.has("date")) o.put("date", body.optString("date"));
            if (body.has("caption")) o.put("caption", body.optString("caption"));
          } else if ("pin".equals(action)) {
            pinned = o;
            continue;
          }
        }
        next.put(o);
      }
      if (pinned != null) {
        JSONArray reordered = new JSONArray();
        reordered.put(pinned);
        for (int i = 0; i < next.length(); i++) reordered.put(next.get(i));
        next = reordered;
      }
      writeString(mediaJsonFile, next.toString());
    }
    removeCachedThumbnails(removedFiles);
    if (listener != null) listener.onCommand("media", "{}");
    sendJson(out, 200, "{\"ok\":true}");
  }

  private synchronized void removeCachedThumbnails(java.util.Set<String> removedFiles) {
    if (removedFiles.isEmpty()) return;
    File[] cached = thumbDir.listFiles();
    if (cached == null) return;
    for (File file : cached) {
      int separator = file.getName().lastIndexOf('_');
      if (separator > 0 && removedFiles.contains(file.getName().substring(0, separator))) file.delete();
    }
  }

  private JSONArray readMediaArray() {
    synchronized (lock) {
      try {
        if (!mediaJsonFile.exists()) return new JSONArray();
        return new JSONArray(readString(mediaJsonFile));
      } catch (Exception e) {
        return new JSONArray();
      }
    }
  }

  public JSONObject readStateObject() {
    synchronized (lock) {
      try {
        if (!stateJsonFile.exists()) return new JSONObject();
        return new JSONObject(readString(stateJsonFile));
      } catch (Exception e) {
        return new JSONObject();
      }
    }
  }

  private void serveAsset(OutputStream out, String assetPath, String mime) throws IOException {
    try (InputStream is = ctx.getAssets().open(assetPath)) {
      ByteArrayOutputStream bos = new ByteArrayOutputStream();
      byte[] buf = new byte[8192];
      int r;
      while ((r = is.read(buf)) >= 0) bos.write(buf, 0, r);
      byte[] data = bos.toByteArray();
      sendHeaders(out, 200, "OK", mime, data.length, "Cache-Control: no-store\r\n");
      out.write(data);
      out.flush();
    } catch (IOException e) {
      sendBytes(out, 404, "text/plain", "Asset not found".getBytes(StandardCharsets.UTF_8));
    }
  }

  private void serveFile(OutputStream out, File f, String rangeHeader) throws IOException {
    if (!f.exists() || !f.isFile()) {
      sendBytes(out, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
      return;
    }
    String mime = mimeFor(f.getName());
    long len = f.length();
    if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
      long start = 0, end = len - 1;
      try {
        String spec = rangeHeader.substring(6).trim();
        if (!spec.matches("[0-9]*-[0-9]*") || "-".equals(spec) || len == 0) throw new NumberFormatException();
        String[] bounds = spec.split("-", -1);
        if (bounds[0].isEmpty()) {
          long suffix = Long.parseLong(bounds[1]);
          if (suffix <= 0) throw new NumberFormatException();
          start = Math.max(0, len - suffix);
        } else {
          start = Long.parseLong(bounds[0]);
          if (!bounds[1].isEmpty()) end = Math.min(Long.parseLong(bounds[1]), len - 1);
        }
        if (start >= len || end < start) throw new NumberFormatException();
      } catch (NumberFormatException invalid) {
        sendHeaders(out, 416, "Range Not Satisfiable", mime, 0, "Content-Range: bytes */" + len + "\r\n");
        out.flush(); return;
      }
      long chunkLen = end - start + 1;
      String extra = "Content-Range: bytes " + start + "-" + end + "/" + len + "\r\nAccept-Ranges: bytes\r\n";
      sendHeaders(out, 206, "Partial Content", mime, chunkLen, extra);
      try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
        raf.seek(start);
        byte[] buf = new byte[16384];
        long left = chunkLen;
        while (left > 0) {
          int r = raf.read(buf, 0, (int) Math.min(buf.length, left));
          if (r < 0) break;
          out.write(buf, 0, r);
          left -= r;
        }
      }
      out.flush();
    } else {
      sendHeaders(out, 200, "OK", mime, len, "Accept-Ranges: bytes\r\nCache-Control: public, max-age=86400\r\n");
      try (FileInputStream fis = new FileInputStream(f)) {
        byte[] buf = new byte[16384];
        int r;
        while ((r = fis.read(buf)) >= 0) out.write(buf, 0, r);
      }
      out.flush();
    }
  }

  private static String mimeFor(String name) {
    String n = name.toLowerCase();
    if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
    if (n.endsWith(".png")) return "image/png";
    if (n.endsWith(".webp")) return "image/webp";
    if (n.endsWith(".gif")) return "image/gif";
    if (n.endsWith(".mp4") || n.endsWith(".m4v")) return "video/mp4";
    if (n.endsWith(".mov")) return "video/quicktime";
    if (n.endsWith(".webm")) return "video/webm";
    return "application/octet-stream";
  }

  private static void sendJson(OutputStream out, int code, String json) throws IOException {
    sendBytes(out, code, "application/json; charset=utf-8", json.getBytes(StandardCharsets.UTF_8));
  }

  private static void sendBytes(OutputStream out, int code, String mime, byte[] data) throws IOException {
    sendHeaders(out, code, code == 200 ? "OK" : "Error", mime, data.length, null);
    out.write(data);
    out.flush();
  }

  private static void sendHeaders(OutputStream out, int code, String msg, String mime, long len, String extra) throws IOException {
    StringBuilder sb = new StringBuilder();
    sb.append("HTTP/1.1 ").append(code).append(" ").append(msg).append("\r\n");
    sb.append("Content-Type: ").append(mime).append("\r\n");
    sb.append("Content-Length: ").append(len).append("\r\n");
    sb.append("Access-Control-Allow-Origin: *\r\n");
    sb.append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n");
    sb.append("Access-Control-Allow-Headers: Content-Type\r\n");
    sb.append("Connection: close\r\n");
    if (extra != null) sb.append(extra);
    sb.append("\r\n");
    out.write(sb.toString().getBytes(StandardCharsets.US_ASCII));
  }

  private static String readLine(InputStream in) throws IOException {
    ByteArrayOutputStream bos = new ByteArrayOutputStream();
    int b;
    while ((b = in.read()) != -1) {
      if (b == '\n') break;
      if (b != '\r') bos.write(b);
    }
    if (b == -1 && bos.size() == 0) return null;
    return bos.toString("UTF-8");
  }

  private static String readBodyString(InputStream in, long len) throws IOException {
    ByteArrayOutputStream bos = new ByteArrayOutputStream();
    byte[] buf = new byte[4096];
    long left = len;
    while (left > 0) {
      int r = in.read(buf, 0, (int) Math.min(buf.length, left));
      if (r < 0) break;
      bos.write(buf, 0, r);
      left -= r;
    }
    return bos.toString("UTF-8");
  }

  private static Map<String, String> parseQuery(String qs) throws IOException {
    Map<String, String> m = new HashMap<>();
    if (qs == null || qs.isEmpty()) return m;
    for (String pair : qs.split("&")) {
      int eq = pair.indexOf('=');
      if (eq > 0) {
        m.put(URLDecoder.decode(pair.substring(0, eq), "UTF-8"), URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
      }
    }
    return m;
  }

  private static String readString(File f) throws IOException {
    try (FileInputStream fis = new FileInputStream(f)) {
      ByteArrayOutputStream bos = new ByteArrayOutputStream();
      byte[] buf = new byte[4096];
      int r;
      while ((r = fis.read(buf)) >= 0) bos.write(buf, 0, r);
      return bos.toString("UTF-8");
    }
  }

  private static synchronized void writeString(File f, String s) throws IOException {
    File temporary = new File(f.getParentFile(), f.getName() + ".tmp");
    try {
      try (FileOutputStream fos = new FileOutputStream(temporary)) {
        fos.write(s.getBytes(StandardCharsets.UTF_8));
        fos.getFD().sync();
      }
      if (!temporary.renameTo(f)) throw new IOException("Cannot commit " + f.getName());
    } finally { temporary.delete(); }
  }

  private void loadFeedCache() {
    try {
      if (feedCacheFile == null || !feedCacheFile.exists()) return;
      JSONObject root = new JSONObject(readString(feedCacheFile));
      JSONArray names = root.names();
      if (names == null) return;
      long now = System.currentTimeMillis();
      for (int i = 0; i < names.length(); i++) {
        String k = names.getString(i);
        JSONObject entry = root.optJSONObject(k);
        if (entry == null) continue;
        String json = entry.optString("json", "");
        long at = entry.optLong("at", 0);
        if (!json.isEmpty() && now - at < 86_400_000L) {
          apiCache.put(k, new CacheEntry(json, at));
        }
      }
      Log.i(TAG, "Hydrated " + apiCache.size() + " cached feeds from disk");
    } catch (Throwable ignored) {}
  }

  private void saveFeedCacheAsync() {
    long now = System.currentTimeMillis();
    if (now - lastCacheSaveAt < 5000L) return;
    lastCacheSaveAt = now;
    netPool.submit(() -> {
      try {
        if (feedCacheFile == null) return;
        JSONObject root = new JSONObject();
        for (Map.Entry<String, CacheEntry> e : apiCache.entrySet()) {
          CacheEntry v = e.getValue();
          if (v != null && v.json != null && !v.json.isEmpty()) {
            JSONObject item = new JSONObject();
            item.put("json", v.json);
            item.put("at", v.at);
            root.put(e.getKey(), item);
          }
        }
        synchronized (lock) {
          writeString(feedCacheFile, root.toString());
        }
      } catch (Throwable ignored) {}
    });
  }

  private String staleWhileRevalidate(String key, long freshMs, long staleMs, java.util.concurrent.Callable<String> fetcher) throws Exception {
    long now = System.currentTimeMillis();
    CacheEntry cached = apiCache.get(key);
    if (cached != null && now - cached.at < staleMs) {
      if (now - cached.at >= freshMs && !cached.refreshing) {
        cached.refreshing = true;
        netPool.submit(() -> {
          try {
            String fresh = fetcher.call();
            apiCache.put(key, new CacheEntry(fresh, System.currentTimeMillis()));
            saveFeedCacheAsync();
          } catch (Exception ignored) {
          } finally {
            cached.refreshing = false;
          }
        });
      }
      return cached.json;
    }
    String json = fetcher.call();
    apiCache.put(key, new CacheEntry(json, System.currentTimeMillis()));
    saveFeedCacheAsync();
    return json;
  }

  private void prewarmFeeds() {
    try {
      JSONObject st = readStateObject();
      JSONObject loc = st.optJSONObject("location");
      String lat = loc != null ? String.valueOf(loc.optDouble("lat", 51.505)) : "51.505";
      String lon = loc != null ? String.valueOf(loc.optDouble("lon", -0.0235)) : "-0.0235";
      String tz = loc != null ? loc.optString("timezone", "Europe/London") : "Europe/London";
      String mkts = st.optString("markets", "");
      netPool.submit(() -> { try { fetchMarketsJson(mkts, "5d"); } catch (Exception ignored) {} });
      netPool.submit(() -> { try { fetchWeatherJson(lat, lon, tz); } catch (Exception ignored) {} });
      netPool.submit(() -> { try { fetchHnJson(); } catch (Exception ignored) {} });
      for (final String f : new String[] { "world", "uk", "tech" }) {
        netPool.submit(() -> { try { fetchRssJson(f); } catch (Exception ignored) {} });
      }
    } catch (Throwable ignored) {}
  }

  private String fetchMarketsJson(String customSymbols, String range) throws Exception {
    String[] symbols = {"^GSPC", "^IXIC", "^FTSE", "^DJI", "NVDA", "MSFT", "GOOGL", "AMD",
        "AAPL", "AMZN", "META", "TSLA", "BTC-USD", "ETH-USD", "GBPUSD=X", "GC=F"};
    if (customSymbols != null && !customSymbols.trim().isEmpty()) {
      String[] parsed = customSymbols.split(",");
      java.util.ArrayList<String> clean = new java.util.ArrayList<>();
      for (String p : parsed) {
        String s = p.trim().toUpperCase();
        if (!s.isEmpty() && clean.size() < 20) clean.add(s);
      }
      if (!clean.isEmpty()) symbols = clean.toArray(new String[0]);
    }
    final String[] finalSyms = symbols;
    final String rng = ("1d".equals(range) || "ytd".equals(range) || "1y".equals(range) || "5y".equals(range)) ? range : "5d";
    String key = "mkt|" + rng + "|" + String.join(",", finalSyms);
    long freshMs = ("ytd".equals(rng) || "1y".equals(rng) || "5y".equals(rng)) ? 300_000L : 45_000L;
    return staleWhileRevalidate(key, freshMs, 86_400_000L, () -> queryMarketsNetwork(finalSyms, rng));
  }

  private String queryMarketsNetwork(String[] symbols, String rng) throws Exception {
    java.util.List<java.util.concurrent.Future<JSONObject>> futs = new java.util.ArrayList<>();
    for (final String sym : symbols) {
      futs.add(fetchPool.submit(() -> fetchQuote(sym, rng)));
    }
    JSONArray arr = new JSONArray();
    for (java.util.concurrent.Future<JSONObject> f : futs) {
      arr.put(f.get());
    }
    return arr.toString();
  }

  private void handleMarkets(OutputStream out, String customSymbols, String range) throws Exception {
    sendJson(out, 200, fetchMarketsJson(customSymbols, range));
  }

  private String fetchWeatherJson(String lat, String lon, String tz) throws Exception {
    String key = "wx|" + lat + "|" + lon + "|" + tz;
    return staleWhileRevalidate(key, 300_000L, 86_400_000L, () -> queryWeatherNetwork(lat, lon, tz));
  }

  private String queryWeatherNetwork(String lat, String lon, String tz) throws Exception {
    String url = "http://api.open-meteo.com/v1/forecast?latitude=" + URLEncoder.encode(lat, "UTF-8")
        + "&longitude=" + URLEncoder.encode(lon, "UTF-8")
        + "&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m"
        + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunset"
        + "&timezone=" + URLEncoder.encode(tz, "UTF-8");
    return httpGet(url);
  }

  private void handleWeather(OutputStream out, String lat, String lon, String tz) throws Exception {
    try {
      sendJson(out, 200, fetchWeatherJson(lat, lon, tz));
    } catch (Exception e) {
      sendJson(out, 502, "{\"error\":\"" + e.getMessage() + "\"}");
    }
  }

  private String fetchRssJson(String feed) throws Exception {
    String key = "rss|" + feed;
    return staleWhileRevalidate(key, 180_000L, 86_400_000L, () -> queryRssNetwork(feed));
  }

  private String queryRssNetwork(String feed) throws Exception {
    String url;
    if ("uk".equals(feed)) url = "https://feeds.bbci.co.uk/news/uk/rss.xml";
    else if ("tech".equals(feed)) url = "https://feeds.bbci.co.uk/news/technology/rss.xml";
    else url = "https://feeds.bbci.co.uk/news/world/rss.xml";
    String xml = httpGet(url);
    return parseRss(xml, "BBC News", 8).toString();
  }

  private void handleRss(OutputStream out, String feed) throws Exception {
    try {
      sendJson(out, 200, fetchRssJson(feed));
    } catch (Exception e) {
      sendJson(out, 502, "{\"error\":\"" + e.getMessage() + "\"}");
    }
  }

  private String fetchHnJson() throws Exception {
    return staleWhileRevalidate("hn|all", 180_000L, 86_400_000L, this::queryHnNetwork);
  }

  private String queryHnNetwork() throws Exception {
    JSONObject res = new JSONObject();
    res.put("top", fetchHnList("topstories", 6, "Hacker News"));
    res.put("show", fetchHnList("showstories", 3, "Show HN"));
    return res.toString();
  }

  private JSONArray fetchHnList(String endpoint, int count, String sourceLabel) throws Exception {
    JSONArray ids = new JSONArray(httpGet("https://hacker-news.firebaseio.com/v0/" + endpoint + ".json"));
    int n = Math.min(count, ids.length());
    java.util.List<java.util.concurrent.Future<JSONObject>> futs = new java.util.ArrayList<>();
    for (int i = 0; i < n; i++) {
      final long id = ids.getLong(i);
      futs.add(fetchPool.submit(() -> {
        try {
          JSONObject s = new JSONObject(httpGet("https://hacker-news.firebaseio.com/v0/item/" + id + ".json"));
          String title = s.optString("title", "");
          if (title.isEmpty()) return null;
          JSONObject out = new JSONObject();
          out.put("title", title);
          out.put("desc", "");
          out.put("source", sourceLabel);
          out.put("meta", s.optInt("score", 0) + " pts · " + s.optInt("descendants", 0) + " comments");
          out.put("ts", s.optLong("time", 0) * 1000L);
          String u = s.optString("url", "");
          out.put("url", u.isEmpty() ? ("https://news.ycombinator.com/item?id=" + id) : u);
          return out;
        } catch (Exception e) {
          return null;
        }
      }));
    }
    JSONArray arr = new JSONArray();
    for (java.util.concurrent.Future<JSONObject> f : futs) {
      JSONObject item = f.get();
      if (item != null) arr.put(item);
    }
    return arr;
  }

  private void handleHn(OutputStream out) throws Exception {
    try {
      sendJson(out, 200, fetchHnJson());
    } catch (Exception e) {
      sendJson(out, 502, "{\"error\":\"" + e.getMessage() + "\"}");
    }
  }

  // Serialize decode work so upload prewarming and HTTP requests cannot decode/write the same thumbnail concurrently.
  private synchronized File ensureThumb(File src, int maxW) {
    if (!src.isFile()) return src;
    File thumb = new File(thumbDir, src.getName() + "_" + maxW + ".jpg");
    if (thumb.length() > 0 && thumb.lastModified() >= src.lastModified()) return thumb;
    File temporary = new File(thumbDir, thumb.getName() + ".part");
    android.graphics.Bitmap bitmap = null;
    try {
      String lowerName = src.getName().toLowerCase(java.util.Locale.US);
      boolean video = lowerName.endsWith(".mp4") || lowerName.endsWith(".mov") || lowerName.endsWith(".webm") || lowerName.endsWith(".m4v");
      int maxH = maxW * 2;
      if (video) {
        bitmap = android.media.ThumbnailUtils.createVideoThumbnail(src.getAbsolutePath(), android.provider.MediaStore.Video.Thumbnails.MINI_KIND);
      } else {
      android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
      opts.inJustDecodeBounds = true;
      android.graphics.BitmapFactory.decodeFile(src.getAbsolutePath(), opts);
      if (opts.outWidth <= 0 || opts.outHeight <= 0) return src;
      int sample = 1;
      while (opts.outWidth / (sample * 2) >= maxW || opts.outHeight / (sample * 2) >= maxH) sample *= 2;
      opts.inJustDecodeBounds = false;
      opts.inSampleSize = sample;
      bitmap = android.graphics.BitmapFactory.decodeFile(src.getAbsolutePath(), opts);
      }
      if (bitmap == null) return src;
      float scale = Math.min(1f, Math.min(maxW / (float) bitmap.getWidth(), maxH / (float) bitmap.getHeight()));
      if (scale < 1f) {
        android.graphics.Bitmap scaled = android.graphics.Bitmap.createScaledBitmap(bitmap,
            Math.max(1, Math.round(bitmap.getWidth() * scale)), Math.max(1, Math.round(bitmap.getHeight() * scale)), true);
        if (scaled != bitmap) bitmap.recycle();
        bitmap = scaled;
      }
      try (FileOutputStream fos = new FileOutputStream(temporary)) {
        if (!bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, fos)) throw new IOException("Thumbnail encoding failed");
      }
      if (!temporary.renameTo(thumb)) throw new IOException("Thumbnail commit failed");
      return thumb;
    } catch (Exception e) {
      Log.w(TAG, "Thumbnail generation failed", e);
      return src;
    } finally {
      if (bitmap != null) bitmap.recycle();
      temporary.delete();
    }
  }

  private void handleThumb(OutputStream out, String rawName, String rawW) throws IOException {
    String name = rawName.replaceAll("[^a-zA-Z0-9._-]", "");
    if (name.isEmpty()) {
      sendBytes(out, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
      return;
    }
    File src = new File(mediaDir, name);
    if (!src.exists() || !src.isFile()) {
      sendBytes(out, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
      return;
    }
    int maxW = 500;
    try { maxW = Math.max(120, Math.min(1280, Integer.parseInt(rawW))); } catch (Exception ignored) {}
    serveFile(out, ensureThumb(src, maxW), null);
  }

  private JSONObject fetchQuote(String sym, String range) {
    JSONObject q = new JSONObject();
    try {
      q.put("symbol", sym);
      String qParams = "1d".equals(range) ? "?range=1d&interval=15m"
          : "ytd".equals(range) ? "?range=ytd&interval=1d"
          : "1y".equals(range) ? "?range=1y&interval=1wk"
          : "5y".equals(range) ? "?range=5y&interval=1mo"
          : "?range=5d&interval=1h";
      String url = "https://query1.finance.yahoo.com/v8/finance/chart/" + URLEncoder.encode(sym, "UTF-8") + qParams;
      String body = httpGet(url);
      JSONObject root = new JSONObject(body);
      JSONArray results = root.getJSONObject("chart").getJSONArray("result");
      JSONObject res = results.getJSONObject(0);
      JSONObject meta = res.getJSONObject("meta");
      double price = meta.optDouble("regularMarketPrice", Double.NaN);
      double chartPrev = meta.optDouble("chartPreviousClose", meta.optDouble("previousClose", Double.NaN));
      double regPrev = meta.optDouble("regularMarketPreviousClose", meta.optDouble("previousClose", chartPrev));
      String currency = meta.optString("currency", "USD");
      JSONArray pts = new JSONArray();
      JSONArray indicators = res.getJSONObject("indicators").getJSONArray("quote");
      if (indicators.length() > 0) {
        JSONArray closes = indicators.getJSONObject(0).optJSONArray("close");
        if (closes != null) {
          for (int i = 0; i < closes.length(); i++) {
            if (!closes.isNull(i)) pts.put(closes.getDouble(i));
          }
        }
      }
      double base1w = (pts.length() > 0) ? pts.optDouble(0, chartPrev) : chartPrev;
      double chg1d = (!Double.isNaN(price) && !Double.isNaN(regPrev) && regPrev != 0) ? ((price - regPrev) / regPrev) * 100.0 : Double.NaN;
      double chg1w = (!Double.isNaN(price) && !Double.isNaN(base1w) && base1w != 0) ? ((price - base1w) / base1w) * 100.0 : chg1d;
      if (!Double.isNaN(price)) q.put("price", price);
      if (!Double.isNaN(chg1d)) q.put("change", chg1d);
      if (!Double.isNaN(chg1w)) q.put("change1w", chg1w);
      q.put("currency", currency);
      q.put("points", pts);
    } catch (Exception e) {
      try { q.put("error", true); } catch (Exception ignored) {}
    }
    return q;
  }

  private static String httpGet(String urlStr) throws Exception {
    HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
    conn.setConnectTimeout(8000);
    conn.setReadTimeout(8000);
    conn.setRequestProperty("User-Agent", "Mozilla/5.0 HomeHQ/1.0");
    conn.setRequestProperty("Accept", "application/json,application/xml,text/xml,*/*");
    int code = conn.getResponseCode();
    InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
    if (is == null) throw new IOException("HTTP " + code);
    try (BufferedInputStream bis = new BufferedInputStream(is)) {
      ByteArrayOutputStream bos = new ByteArrayOutputStream();
      byte[] buf = new byte[4096];
      int r;
      while ((r = bis.read(buf)) >= 0) bos.write(buf, 0, r);
      String text = bos.toString("UTF-8");
      if (code >= 400) throw new IOException("HTTP " + code);
      return text;
    } finally {
      conn.disconnect();
    }
  }

  private static JSONArray parseRss(String xml, String sourceName, int maxItems) throws Exception {
    JSONArray arr = new JSONArray();
    XmlPullParser p = Xml.newPullParser();
    p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
    p.setInput(new StringReader(xml));
    int event = p.getEventType();
    boolean inItem = false;
    String title = "", desc = "", link = "", pubDate = "";
    while (event != XmlPullParser.END_DOCUMENT && arr.length() < maxItems) {
      String tag = p.getName();
      if (event == XmlPullParser.START_TAG) {
        if ("item".equalsIgnoreCase(tag)) {
          inItem = true; title = ""; desc = ""; link = ""; pubDate = "";
        } else if (inItem) {
          if ("title".equalsIgnoreCase(tag)) title = safeNextText(p);
          else if ("description".equalsIgnoreCase(tag)) desc = safeNextText(p).replaceAll("<[^>]+>", "").trim();
          else if ("link".equalsIgnoreCase(tag)) link = safeNextText(p);
          else if ("pubDate".equalsIgnoreCase(tag)) pubDate = safeNextText(p);
        }
      } else if (event == XmlPullParser.END_TAG && "item".equalsIgnoreCase(tag) && inItem) {
        inItem = false;
        if (!title.isEmpty()) {
          JSONObject o = new JSONObject();
          o.put("title", title);
          o.put("desc", desc);
          o.put("source", sourceName);
          o.put("meta", pubDate.length() > 16 ? pubDate.substring(0, 16) : pubDate);
          long ts = 0;
          try {
            if (!pubDate.isEmpty()) {
              java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z", java.util.Locale.US);
              java.util.Date d = sdf.parse(pubDate);
              if (d != null) ts = d.getTime();
            }
          } catch (Exception ignored) {}
          o.put("ts", ts);
          o.put("url", link);
          arr.put(o);
        }
      }
      event = p.next();
    }
    return arr;
  }

  private static String safeNextText(XmlPullParser p) {
    try {
      String t = p.nextText();
      return t != null ? t.trim() : "";
    } catch (Exception e) {
      return "";
    }
  }
}
