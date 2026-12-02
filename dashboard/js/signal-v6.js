// SIGNAL v6 — Home Intelligence Dashboard (adapted for Home HQ + LAN Photo/Video Push)
(function () {
  'use strict';

  var item = function (t, d, s, m, u) { return { title: t, desc: d, source: s, meta: m || '', url: u || '' }; };
  var feedWrap = function (data, status) { return { status: status || 'demo', data: data, updated: new Date().toISOString() }; };

  var DEMO_FEEDS = {
    weather: feedWrap({
      temp: 8, feels: 5, code: 3, wind: 14,
      days: [
        { date: '2026-11-26', code: 3, high: 10, low: 5, rain: 60, sunset: '16:02' },
        { date: '2026-11-27', code: 61, high: 11, low: 6, rain: 75 },
        { date: '2026-11-28', code: 2, high: 9, low: 4, rain: 20 },
        { date: '2026-11-29', code: 80, high: 8, low: 3, rain: 70 },
        { date: '2026-11-30', code: 0, high: 7, low: 2, rain: 5 },
        { date: '2026-12-01', code: 3, high: 8, low: 4, rain: 25 },
        { date: '2026-12-02', code: 61, high: 10, low: 6, rain: 80 }
      ]
    }),
    transport: feedWrap([
      { name: 'Jubilee', id: 'jubilee', good: true, status: 'Good service' },
      { name: 'Elizabeth line', id: 'elizabeth', good: true, status: 'Good service' },
      { name: 'DLR', id: 'dlr', good: true, status: 'Good service' },
      { name: 'Central', id: 'central', good: true, status: 'Good service' },
      { name: 'District', id: 'district', good: true, status: 'Good service' },
      { name: 'Northern', id: 'northern', good: true, status: 'Good service' },
      { name: 'Victoria', id: 'victoria', good: true, status: 'Good service' },
      { name: 'Piccadilly', id: 'piccadilly', good: true, status: 'Good service' }
    ]),
    briefing: feedWrap({
      mode: 'Illustrative editorial examples',
      items: [
        item('The next wave of local-first software', 'Why engineers are revisiting simpler infrastructure, offline-first design and data ownership.', 'Example briefing'),
        item('Developers rethink AI evaluation', 'Practical reliability is becoming as important as model benchmark scores.', 'Example briefing'),
        item('New tools for independent developers', 'Discover useful projects from the open-source community.', 'Example briefing')
      ]
    }),
    repos: feedWrap([
      item('example / local-inference', 'A lightweight inference runtime.', 'GitHub', '★ 2,340'),
      item('example / agent-runtime', 'Tool calling and agent orchestration.', 'GitHub', '★ 1,820'),
      item('example / eval-harness', 'Reproducible model evaluations.', 'GitHub', '★ 780'),
      item('example / memory-store', 'Local semantic retrieval.', 'GitHub', '★ 410')
    ]),
    tech: feedWrap([
      item('How on-device AI is changing software design', 'Example technology story', 'Demo technology'),
      item('New approaches to efficient data centres', 'Example technology story', 'Demo technology'),
      item('Developers explore agent evaluation', 'Example technology story', 'Demo technology'),
      item('Open ecosystems and portable tools', 'Example technology story', 'Demo technology')
    ]),
    world: feedWrap([
      item('Global markets and economic policy', 'Example world story', 'Demo world'),
      item('Energy infrastructure and investment', 'Example world story', 'Demo world'),
      item('International science collaboration', 'Example world story', 'Demo world'),
      item('Cities invest in transport networks', 'Example world story', 'Demo world')
    ]),
    engineering: feedWrap([
      item('Why SQLite is enough for many production systems', 'Database design', 'Demo HN', '312 pts · 89 comments'),
      item('A practical guide to profiling inference', 'Performance engineering', 'Demo HN', '241 pts · 51 comments'),
      item('Building dependable distributed systems', 'System design', 'Demo HN', '178 pts · 42 comments'),
      item('What happens when a compiler optimises too much?', 'Compilers', 'Demo HN', '146 pts · 32 comments'),
      item('Designing software for the next ten years', 'Engineering', 'Demo HN', '117 pts · 26 comments'),
      item('The quiet return of local-first software', 'Architecture', 'Demo HN', '96 pts · 18 comments')
    ]),
    showhn: feedWrap([
      item('Show HN: A tiny self-hosted knowledge engine', '', 'Demo Show HN', '84 pts · 17 comments'),
      item('Show HN: Visualise your SQL queries', '', 'Demo Show HN', '62 pts · 12 comments'),
      item('Show HN: A minimal personal finance tracker', '', 'Demo Show HN', '49 pts · 9 comments')
    ]),
    uk: feedWrap([
      item('UK infrastructure and transport investment', '', 'Demo UK'),
      item('New research funding for British universities', '', 'Demo UK')
    ]),
    markets: feedWrap(
      ['^GSPC', '^IXIC', '^FTSE', 'NVDA', 'MSFT', 'GOOGL', 'AMD', 'BTC-USD', 'GBPUSD=X'].map(function (s, j) {
        return {
          symbol: s,
          price: [6000, 19000, 8500, 150, 410, 180, 160, 85000, 1.28][j],
          change: [.4, -.6, .2, 1.4, .7, -.1, 2.1, -.8, .2][j],
          currency: j === 2 ? 'GBP' : 'USD',
          points: [5, 6, 5, 8, 7, 9, 6, 10, 9, 11].map(function (n) { return j % 3 === 1 ? 14 - n : n; })
        };
      })
    )
  };

  var tabs = ['Home', 'Hacker News', 'News', 'Markets', 'Photos'];
  var idx = 0, paused = false, photoIndex = 0, autoNext = 1, rotationAt = Date.now();
  var briefingIndex = 0, briefingAt = Date.now();
  var photoElapsed = 0, lastPhotoTick = Date.now(), swipeStart = null, suppressClickUntil = 0;
  var connected = false, lastSync = 0, photoControlsAt = Date.now(), renderedHtml = null;
  var localPhotos = [];
  var mktFilter = 'all', mktRange = '5d';
  var marketsByRange = {};
  var config = {
    location: { name: 'Canary Wharf, London', lat: 51.505, lon: -0.0235, timezone: 'Europe/London' },
    theme: 'botanical',
    accent: '',
    rotation_seconds: 45, photo_seconds: 30, home_seconds: 120, photos_tab_seconds: 300,
    quiet_hours: { enabled: true, start: 23, end: 7 },
    pair_portraits: true, fav_only: false, photo_hud: 'auto',
    markets: '^GSPC,^IXIC,^FTSE,^DJI,NVDA,MSFT,GOOGL,AMD,AAPL,AMZN,META,TSLA,BTC-USD,ETH-USD,GBPUSD=X,GC=F'
  };
  var feeds = JSON.parse(JSON.stringify(DEMO_FEEDS));

  var content = document.getElementById('content');
  var nav = document.getElementById('tabs');

  function esc(v) {
    return String(v == null ? '' : v).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }
  function feed(k) { return feeds[k] || { status: 'loading' }; }
  function data(k) { return feed(k).data; }
  function list(k) { return data(k) || []; }
  function fmt(x, n) {
    return x == null || !isFinite(x) ? '—' : Number(x).toLocaleString('en-GB', {
      maximumFractionDigits: n == null ? 0 : n, minimumFractionDigits: n == null ? 0 : n
    });
  }
  function label(k) {
    var f = feed(k);
    if (f.status === 'demo') return 'DEMO';
    if (f.status === 'ok' && f.updated) {
      var min = Math.max(0, Math.floor((Date.now() - Date.parse(f.updated)) / 60000));
      return min < 1 ? 'JUST NOW' : min + 'M AGO';
    }
    return (f.status || 'loading').toUpperCase();
  }
  function status(k) {
    var f = feed(k);
    if (f.status === 'ok') return '';
    return '<span class="status ' + esc(f.status) + '">' + esc(label(k)) + '</span>';
  }
  function safe(u) { return /^https?:\/\//i.test(u || '') ? esc(u) : ''; }
  function link(x, t) { var u = safe(x.url); return u ? '<a href="' + u + '">' + esc(t) + '</a>' : esc(t); }
  function empty(k) { return '<div class="empty">' + (feed(k).status === 'loading' ? 'Collecting data…' : 'Source unavailable. Waiting for next refresh.') + '</div>'; }
  function panel(t, k, body, cl) { return '<section class="panel ' + (cl || '') + '"><div class="eyebrow">' + esc(t) + (k ? status(k) : '') + '</div>' + body + '</section>'; }
  function row(x, show) {
    return '<article class="rowitem"><h3>' + link(x, x.title) + '</h3>' +
      (show && x.desc ? '<p>' + esc(x.desc) + '</p>' : '') +
      '<div class="meta">' + esc([x.source, x.meta].filter(Boolean).join(' · ')) +
      (x.discussion ? ' · ' + link({ url: x.discussion }, 'Discussion') : '') + '</div></article>';
  }
  function rows(k, n, show, start) {
    var a = list(k).slice(start || 0, (start || 0) + n);
    return a.length ? a.map(function (x) { return row(x, show); }).join('') : empty(k);
  }
  function cols(a, b, equal) { return '<div class="columns ' + (equal ? 'equal' : '') + '"><div class="stack">' + a + '</div><div class="stack">' + b + '</div></div>'; }
  function weatherName(n) {
    return n === 0 ? 'Clear sky' : n <= 2 ? 'Partly cloudy' : n === 3 ? 'Overcast' : n <= 48 ? 'Fog' :
      n <= 57 ? 'Drizzle' : n <= 67 ? 'Rain' : n <= 77 ? 'Snow' : n <= 82 ? 'Showers' : n <= 86 ? 'Snow showers' : 'Thunderstorms';
  }
  function day(d) {
    try { return new Date(d + 'T12:00:00').toLocaleDateString('en-GB', { weekday: 'short' }); }
    catch (e) { return d; }
  }
  function wxIcon(n) {
    var cloud = '<path d="M9 24a5.5 5.5 0 0 1-.5-11 8 8 0 0 1 15-2A6.5 6.5 0 0 1 24 24Z" fill="#b7c9d1" stroke="#d7e2e7" stroke-width=".7"/>';
    var sun = '<g stroke="#e8c27f" stroke-width="1.8" stroke-linecap="round"><circle cx="16" cy="16" r="6" fill="#e8c27f"/><path d="M16 3v3m0 20v3M3 16h3m20 0h3M7 7l2 2m14 14 2 2M7 25l2-2M23 9l2-2"/></g>';
    var rain = '<path d="M10 26l-2 4m9-4-2 4m9-4-2 4" stroke="#91bfe8" stroke-width="2" stroke-linecap="round"/>';
    var snow = '<g fill="#dcecf5"><circle cx="10" cy="28" r="1.5"/><circle cx="17" cy="29" r="1.5"/><circle cx="24" cy="28" r="1.5"/></g>';
    var shape = n == null ? '<text x="16" y="22" text-anchor="middle" fill="#a1afa4" font-size="18">—</text>' :
      n === 0 ? sun : n <= 2 ? '<g transform="translate(-3 -4) scale(.8)">' + sun + '</g><g transform="translate(5 5) scale(.85)">' + cloud + '</g>' :
      n === 3 ? cloud : n <= 48 ? cloud + '<path d="M5 27h22M9 30h17" stroke="#a1afa4" stroke-width="1.5"/>' :
      n >= 95 ? cloud + '<path d="m17 22-5 7h5l-2 3 8-8h-6" fill="#e8c27f"/>' :
      (n >= 71 && n <= 77 || n >= 85) ? cloud + snow : cloud + rain;
    return '<svg class="wx-icon" viewBox="0 0 32 32" aria-label="' + esc(n == null ? 'Conditions unavailable' : weatherName(n)) + '" role="img">' + shape + '</svg>';
  }
  function weather() {
    var w = data('weather'), days = w ? (w.days || []).slice(0, 7) : [], d = days[0] || {}, forecast = '';
    for (var j = 0; j < 7; j++) {
      var x = days[j];
      forecast += '<div class="wx-day ' + (j === 0 ? 'today' : '') + '">' + (x
        ? '<small>' + esc(j === 0 ? 'Today' : day(x.date)) + '</small>' + wxIcon(x.code) + '<div class="wx-temps"><b>' + fmt(x.high) + '°</b> <span>' + fmt(x.low) + '°</span></div><div class="wx-rain">' + fmt(x.rain) + '% precip.</div>'
        : '<small>' + (j === 0 ? 'Today' : '—') + '</small>' + wxIcon(null) + '<div class="wx-temps">—</div><div class="wx-rain">Pending</div>') + '</div>';
    }
    return '<section class="panel weekly-weather"><div class="wx-clock"><div class="eyebrow">' + esc(config.location.name) + '</div><b id="clock">--:--</b><div id="date"></div></div>' +
      '<div class="wx-now"><div class="eyebrow">CURRENT WEATHER ' + status('weather') + '</div>' +
      (w ? '<div class="wx-current">' + wxIcon(w.code) + '<strong>' + fmt(w.temp) + '°C</strong></div><div class="wx-condition">' + esc(weatherName(w.code)) + ' · Feels ' + fmt(w.feels) + '°</div><div class="wx-sunset">Wind ' + fmt(w.wind) + ' km/h' + (d.sunset ? ' · Sunset ' + esc(d.sunset) : '') + '</div>'
        : '<div class="wx-current">' + wxIcon(null) + '<strong>—</strong></div><div class="wx-condition">Weather pending</div>') +
      '</div><div class="wx-week" aria-label="Seven-day forecast">' + forecast + '</div></section>';
  }

  var photoMeta = {}, photoSlides = [], probeTimer = null;
  function photoAr(m) {
    if (m.w && m.h) return m.w / m.h;
    var pm = photoMeta[m.filename];
    if (pm && pm.ar) return pm.ar;
    return m.o === 'p' ? 0.67 : 1.5;
  }
  function photoKind(m) {
    var ar = photoAr(m);
    if (ar >= 2.05) return 'pano';
    if (ar >= 1.45) return 'wide';
    if (ar >= 1.15) return 'classic';
    if (ar >= 0.85) return 'square';
    if (ar <= 0.68) return 'narrow';
    return 'portrait';
  }
  function dhashDist(a, b) {
    if (!a || !b || a.length !== b.length) return 64;
    var d = 0;
    for (var i = 0; i < a.length; i++) {
      var x = parseInt(a[i], 16) ^ parseInt(b[i], 16);
      while (x) { d += x & 1; x >>= 1; }
    }
    return d;
  }
  function colorScore(c1, c2) {
    if (!c1 || !c2 || c1.length < 7 || c2.length < 7) return 0;
    var dr = Math.abs(parseInt(c1.slice(1, 3), 16) - parseInt(c2.slice(1, 3), 16));
    var dg = Math.abs(parseInt(c1.slice(3, 5), 16) - parseInt(c2.slice(3, 5), 16));
    var db = Math.abs(parseInt(c1.slice(5, 7), 16) - parseInt(c2.slice(5, 7), 16));
    return Math.round((1 - (dr + dg + db) / 765) * 24);
  }
  function dateScore(d1, d2) {
    if (!d1 || !d2) return 0;
    var t1 = Date.parse(d1 + 'T12:00:00'), t2 = Date.parse(d2 + 'T12:00:00');
    if (isNaN(t1) || isNaN(t2)) return 0;
    var days = Math.abs(t1 - t2) / 86400000;
    return days < 1 ? 40 : days <= 3 ? 25 : days <= 14 ? 10 : 0;
  }
  function pairScore(a, b) {
    if (a.dhash && b.dhash && dhashDist(a.dhash, b.dhash) <= 5) return -999;
    var s = 0;
    if (a.place && b.place && a.place === b.place) s += 50;
    s += dateScore(a.date, b.date);
    s += colorScore(a.col, b.col);
    s += Math.max(0, 15 - Math.round(Math.abs(photoAr(a) - photoAr(b)) * 40));
    return s;
  }
  function buildPhotoSlides() {
    var pool = config.fav_only ? localPhotos.filter(function (m) { return m.fav; }) : localPhotos;
    if (!pool.length) pool = localPhotos;
    var n = pool.length, used = new Array(n), slides = [];
    var pairOn = config.pair_portraits !== false;
    for (var i = 0; i < n; i++) {
      if (used[i]) continue;
      used[i] = true;
      var m = pool[i], k = photoKind(m);
      if (m.type === 'video' || !pairOn || k === 'pano' || k === 'wide' || k === 'classic') {
        slides.push({ items: [m], layout: m.type === 'video' ? 'video' : k });
        continue;
      }
      var isP = (k === 'narrow' || k === 'portrait');
      var bestJ = -1, bestS = -1000, limit = Math.min(n, i + 80);
      for (var j = i + 1; j < limit; j++) {
        if (used[j] || pool[j].type === 'video') continue;
        var kj = photoKind(pool[j]);
        if (isP ? (kj !== 'narrow' && kj !== 'portrait') : (kj !== 'square')) continue;
        var sc = pairScore(m, pool[j]);
        if (sc > bestS) { bestS = sc; bestJ = j; }
      }
      if (k === 'narrow' && bestJ >= 0 && bestS >= 20 && photoKind(pool[bestJ]) === 'narrow') {
        var bestK = -1, bestKS = 19;
        for (var j2 = i + 1; j2 < limit; j2++) {
          if (used[j2] || pool[j2].type === 'video' || j2 === bestJ || photoKind(pool[j2]) !== 'narrow') continue;
          var sc2 = pairScore(m, pool[j2]);
          if (sc2 > bestKS) { bestKS = sc2; bestK = j2; }
        }
        if (bestK >= 0) {
          used[bestJ] = true; used[bestK] = true;
          slides.push({ items: [m, pool[bestJ], pool[bestK]], layout: 'triptych' });
          continue;
        }
      }
      if (bestJ >= 0 && bestS > -100) {
        used[bestJ] = true;
        slides.push({ items: [m, pool[bestJ]], layout: 'diptych' });
      } else {
        slides.push({ items: [m], layout: k });
      }
    }
    photoSlides = slides;
    if (photoIndex >= photoSlides.length) photoIndex = 0;
  }
  function probePhotoOrientations(arr) {
    arr.forEach(function (m) {
      if (m.type === 'video' || (m.w && m.h) || photoMeta.hasOwnProperty(m.filename)) return;
      var img = new Image();
      img.onload = function () {
        photoMeta[m.filename] = { w: img.naturalWidth, h: img.naturalHeight, ar: img.naturalWidth / (img.naturalHeight || 1) };
        clearTimeout(probeTimer);
        probeTimer = setTimeout(function () { buildPhotoSlides(); render(); }, 90);
      };
      img.src = 'http://127.0.0.1:8766/api/thumb?f=' + encodeURIComponent(m.filename) + '&w=500';
    });
  }
  function photoSlideObj() {
    if (photoSlides.length) return photoSlides[photoIndex % photoSlides.length];
    return localPhotos.length ? { items: [localPhotos[photoIndex % localPhotos.length]], layout: photoKind(localPhotos[photoIndex % localPhotos.length]) } : { items: [], layout: 'wide' };
  }
  function photoSlide() { return photoSlideObj().items; }
  function photoItem() {
    var s = photoSlide();
    return s.length ? s[0] : null;
  }
  var photoNavigationTimer = null;
  function advancePhoto(n) {
    var len = photoSlides.length || localPhotos.length;
    if (len) photoIndex = ((photoIndex + n) % len + len) % len;
    photoElapsed = 0; lastPhotoTick = Date.now();
    // Accumulate every gesture, but decode/render only the latest selection.
    // One replaceable timer: constant work per swipe and no queue of media loads.
    clearTimeout(photoNavigationTimer);
    photoNavigationTimer = setTimeout(function () {
      photoNavigationTimer = null;
      render();
    }, 60);
  }
  function slotCap(m) {
    var nd = niceDate(m.date), pl = m.place || '';
    if (!nd && !pl) return '';
    var ey = pl ? nd : 'MEMORY';
    var ti = pl || nd;
    return '<div class="slot-caption">' +
      (ey ? '<div class="eyebrow">' + esc(ey) + '</div>' : '') +
      (ti ? '<div class="caption-title">' + esc(ti) + '</div>' : '') +
      '</div>';
  }
  function mediaUrl(m, thumb) {
    if (thumb && m.type !== 'video') return 'http://127.0.0.1:8766/api/thumb?f=' + encodeURIComponent(m.filename) + '&w=500';
    return 'http://127.0.0.1:8766/media/' + encodeURIComponent(m.filename);
  }
  function picture(slideArg, thumb) {
    var so = slideArg && slideArg.items ? slideArg : (Array.isArray(slideArg) ? { items: slideArg, layout: slideArg.length === 3 ? 'triptych' : slideArg.length === 2 ? 'diptych' : 'wide' } : photoSlideObj());
    var list = so.items || [];
    if (!list.length) return '<div class="placeholder">Shared memories<small>Push photos or videos from Home HQ Remote</small></div>';
    var slotHtml = function (m) {
      var u = mediaUrl(m, thumb);
      var ar = photoAr(m);
      var fCls = 'photo-frame' + (ar > 0.82 ? ' photo-frame-w' : (list.length === 2 ? ' photo-frame-fill' : ''));
      var mediaEl = m.type === 'video'
        ? '<video class="photo-fg" src="' + esc(u) + '" autoplay muted loop playsinline></video>'
        : '<img class="photo-fg" alt="' + esc(m.place || 'Shared photo') + '" src="' + esc(u) + '">';
      return '<div class="photo-slot"><div class="' + fCls + '">' + mediaEl + slotCap(m) + '</div></div>';
    };
    var bgTag = function (m, cls) {
      if (!m || m.type === 'video') return '<div class="' + cls + ' photo-bg-video" aria-hidden="true"></div>';
      return '<img class="' + cls + '" alt="" aria-hidden="true" src="' + esc(mediaUrl(m, thumb)) + '">';
    };
    if (list.length === 3) {
      var bgItem = list.find(function (m) { return m.type !== 'video'; }) || list[1];
      return bgTag(bgItem, 'photo-bg') +
        '<div class="photo-triptych">' + list.map(slotHtml).join('') + '</div>';
    }
    if (list.length === 2) {
      return bgTag(list[0], 'photo-bg photo-bg-left') +
        bgTag(list[1], 'photo-bg photo-bg-right') +
        '<div class="photo-pair">' + slotHtml(list[0]) + slotHtml(list[1]) + '</div>';
    }
    var m = list[0];
    var url = mediaUrl(m, thumb);
    if (m.type === 'video') {
      // Native playback owns this slide. An HTML video underneath would start a second decoder.
      if (window.HomeHQPhotos && !thumb) return '<div class="photo-bg photo-bg-video" aria-hidden="true"></div>';
      return '<div class="photo-bg photo-bg-video" aria-hidden="true"></div>' +
        '<video class="photo-fg' + (photoAr(m) >= 1 ? ' photo-video-fill' : '') + '" src="' + esc(url) + '#t=0.1" autoplay muted loop playsinline preload="auto"></video>';
    }
    if (so.layout === 'wide') {
      return '<img class="photo-fg photo-wide-img" alt="' + esc(m.place || 'Shared photo') + '" src="' + esc(url) + '">';
    }
    var fgCls = so.layout === 'pano' ? 'photo-fg photo-pano-img' : (so.layout === 'classic' || so.layout === 'square') ? 'photo-fg photo-mat' : 'photo-fg';
    return '<img class="photo-bg" alt="" aria-hidden="true" src="' + esc(url) + '">' +
      '<img class="' + fgCls + '" alt="' + esc(m.place || 'Shared photo') + '" src="' + esc(url) + '">';
  }

  function mini(k, t, offset) {
    var x = list(k)[offset || 0] || list(k)[0];
    return '<div class="highlight"><div class="eyebrow">' + t + status(k) + '</div>' +
      (x ? '<h3>' + link(x, x.title) + '</h3><p>' + esc(x.meta || x.source) + '</p>' : '<p>' + esc(label(k)) + '</p>') + '</div>';
  }
  var names = {
    '^GSPC': 'S&P 500', '^IXIC': 'NASDAQ', '^FTSE': 'FTSE 100', '^DJI': 'Dow Jones',
    'BTC-USD': 'Bitcoin', 'ETH-USD': 'Ethereum', 'GBPUSD=X': 'GBP / USD', 'EURUSD=X': 'EUR / USD', 'GC=F': 'Gold',
    'NVDA': 'NVIDIA', 'MSFT': 'Microsoft', 'GOOGL': 'Alphabet', 'AMD': 'AMD',
    'AAPL': 'Apple', 'AMZN': 'Amazon', 'META': 'Meta', 'TSLA': 'Tesla'
  };
  function mktCat(sym) {
    if (!sym) return 'tech';
    if (sym.charAt(0) === '^') return 'indices';
    if (sym.indexOf('-USD') > 0 || sym.indexOf('=X') > 0 || sym.indexOf('=F') > 0) return 'crypto';
    return 'tech';
  }
  var sparkCache = {};
  function spark(x, useWeek) {
    var p = x.points || [];
    if (p.length < 2) return '';
    var chg = useWeek && x.change1w != null ? x.change1w : x.change;
    var key = (x.symbol || '') + '|' + (useWeek ? 1 : 0) + '|' + x.price + '|' + chg + '|' + p.length + '|' + p[0] + '|' + p[p.length - 1];
    if (sparkCache[key]) return sparkCache[key];
    var lo = Math.min.apply(null, p), hi = Math.max.apply(null, p), span = hi - lo || 1;
    var stroke = chg == null ? '#a1afa4' : chg >= 0 ? '#a9d4a8' : '#f2a19b';
    var pts = p.map(function (v, i) {
      return (i * 280 / (p.length - 1)).toFixed(1) + ',' + (30 - (v - lo) / span * 26).toFixed(1);
    });
    var d = 'M' + pts.join(' L');
    var area = d + ' L280,34 L0,34 Z';
    var baseY = (30 - (p[0] - lo) / span * 26).toFixed(1);
    var svg = '<svg viewBox="0 0 280 34" preserveAspectRatio="none">' +
      '<line x1="0" y1="' + baseY + '" x2="280" y2="' + baseY + '" stroke="rgba(255,255,255,.16)" stroke-width="1" stroke-dasharray="3 3"/>' +
      '<path d="' + area + '" fill="' + stroke + '" fill-opacity="0.12"/>' +
      '<path d="' + d + '" fill="none" stroke="' + stroke + '" stroke-width="2"/></svg>';
    sparkCache[key] = svg;
    return svg;
  }

  function briefingPair() {
    var b = data('briefing'), items = b && b.items || [];
    if (!items.length) return { lead: null, next: null, mode: '', total: 0, pos: 0 };
    var total = items.length;
    var i0 = briefingIndex % total;
    var i1 = (i0 + 1) % total;
    return { lead: items[i0], next: total > 1 ? items[i1] : null, mode: b.mode || '', total: total, pos: i0 + 1 };
  }
  function briefingReadMs() {
    var bp = briefingPair();
    if (!bp.lead) return 15000;
    var text = (bp.lead.title || '') + ' ' + (bp.lead.desc || '') + ' ' + (bp.next ? bp.next.title : '');
    var words = text.trim().split(/\s+/).filter(Boolean).length;
    return Math.min(28000, Math.max(12000, Math.round((words / 2.8) * 1000) + 4000));
  }
  function relAge(x) {
    if (x && x.ts) {
      var mins = Math.max(0, Math.floor((Date.now() - x.ts) / 60000));
      if (mins < 60) return mins + 'm ago';
      var hrs = Math.floor(mins / 60);
      if (hrs < 24) return hrs + 'h ago';
      return Math.floor(hrs / 24) + 'd ago';
    }
    return (x && x.meta) || '';
  }
  function briefingInnerHtml() {
    var bp = briefingPair();
    if (!bp.lead) return empty('briefing');
    var srcMeta = [bp.lead.cat || bp.lead.source, relAge(bp.lead)].filter(Boolean).join(' · ');
    return '<div class="hero"><h2>' + link(bp.lead, bp.lead.title) + '</h2><p>' + esc(bp.lead.desc) + '</p><div class="meta">' + esc(srcMeta) + '</div></div>' +
      (bp.next ? '<div class="home-brief-next"><div class="eyebrow">UP NEXT</div><h3>' + link(bp.next, bp.next.title) + '</h3><div class="meta">' + esc([bp.next.cat || bp.next.source, relAge(bp.next)].filter(Boolean).join(' · ')) + '</div></div>' : '');
  }
  function homeParts() {
    var ts = list('transport').slice(0, 8);
    var quotes = list('markets').filter(function (x) { return ['NVDA', '^GSPC', '^IXIC', '^FTSE', 'BTC-USD', 'GBPUSD=X'].indexOf(x.symbol) >= 0; });
    var homeSlide = photoSlideObj();
    if (homeSlide.items && homeSlide.items.some(function (m) { return m.type === 'video'; })) {
      for (var hs = 0; hs < photoSlides.length; hs++) {
        var cand = photoSlides[(photoIndex + hs) % photoSlides.length];
        if (cand && cand.items && cand.items.length && !cand.items.some(function (m) { return m.type === 'video'; })) {
          homeSlide = cand; break;
        }
      }
    }
    var curPhoto = homeSlide.items && homeSlide.items.length ? homeSlide.items[0] : photoItem();
    var isHomeMulti = homeSlide.items && homeSlide.items.length >= 2;
    var hpDate = curPhoto ? niceDate(curPhoto.date) : '';
    var hpPlace = curPhoto && curPhoto.place ? curPhoto.place : '';
    var hpEyebrow = hpPlace ? (hpDate || 'SHARED MEMORY') : (curPhoto && curPhoto.type === 'video' ? 'MOTION' : 'MEMORY');
    var hpTitle = hpPlace || hpDate || 'Tap to expand';
    return {
      wx: weather(),
      photoCls: 'home-photo' + (isHomeMulti ? ' home-photo-multi' : ''),
      photoHtml: picture(homeSlide, true) + (isHomeMulti ? '' : '<div class="photo-shade"><div class="eyebrow">' + esc(hpEyebrow) + '</div><div class="hp-title">' + esc(hpTitle) + '</div></div>'),
      transit: '<div class="eyebrow">LONDON TRANSPORT ' + status('transport') + '</div>' +
        (ts.length ? '<div class="transit-grid">' + ts.map(function (x) {
          var nm = (x.name || '').replace(' line', '');
          var hasR = !!(x.reason && !x.good);
          return '<div class="transit-row' + (hasR ? ' has-reason' : '') + '" data-tfl="' + esc(x.id || '') + '"><span><i class="tfl-dot ' + esc((x.id || x.name).toLowerCase().replace(/[^a-z]/g, '')) + '"></i>' + esc(nm) + '</span><span class="' + (x.good ? 'accent' : 'warn') + '">' + esc(x.status) + '</span></div>';
        }).join('') + '</div>' : empty('transport')),
      briefingEyebrow: (function () {
        var bp = briefingPair();
        var cnt = bp.total > 1 ? '<span class="status">' + bp.pos + ' / ' + bp.total + '</span>' : status('briefing');
        return 'TODAY’S INTELLIGENCE ' + cnt;
      })(),
      briefingBody: briefingInnerHtml(),
      radar: mini('engineering', 'HACKER NEWS', 0) + mini('repos', 'GITHUB DISCOVERY', 0) + mini('world', 'WORLD HEADLINE', 0),
      mkt: '<div class="eyebrow">MARKET PULSE ' + status('markets') + '</div><div class="market-mini">' +
        (quotes.length ? quotes.map(function (x) {
          return '<div><small>' + esc(names[x.symbol] || x.symbol) + '</small><b>' + fmt(x.price, x.symbol === 'GBPUSD=X' ? 4 : 2) + '</b><span class="' + (x.change == null ? 'muted' : x.change >= 0 ? 'accent' : 'bad') + '">' + (x.change == null ? '—' : (x.change >= 0 ? '+' : '') + fmt(x.change, 2) + '%') + '</span>' + spark(x, false) + '</div>';
        }).join('') : '<span class="muted">' + esc(label('markets')) + '</span>') + '</div>'
    };
  }
  function home() {
    var p = homeParts();
    return '<div id="home-wx-wrap">' + p.wx + '</div><div class="home-grid"><section class="home-left">' +
      '<div class="' + p.photoCls + '" id="open-photo" role="button" tabindex="0" aria-label="Open photo gallery">' + p.photoHtml + '</div>' +
      '<div class="panel transit-mini" id="home-transit">' + p.transit + '</div></section>' +
      '<section class="panel home-brief"><div class="eyebrow" id="home-brief-ey">' + p.briefingEyebrow + '</div>' +
      '<div id="briefing-body">' + p.briefingBody + '</div>' +
      '</section><section class="panel home-radar" id="home-radar">' + p.radar + '</section></div>' +
      '<div class="home-bottom"><section class="panel market-strip" id="home-mkt">' + p.mkt + '</section></div>';
  }
  function hn() {
    return cols(
      panel('Top stories', 'engineering', rows('engineering', 6, false), 'grow editorial-list hn-list'),
      panel('Show HN · new projects', 'showhn', rows('showhn', 3, false), 'grow editorial-list hn-list') +
      panel('GitHub · project discoveries', 'repos', rows('repos', 3, false), 'grow editorial-list hn-list'),
      true
    );
  }
  function news() {
    return cols(
      panel('Technology', 'tech', rows('tech', 3, true), 'grow news-grid editorial-list') + panel('UK headlines', 'uk', rows('uk', 2, false), 'compact'),
      panel('Global headlines', 'world', rows('world', 5, true), 'grow news-grid editorial-list'),
      true
    );
  }
  function market() {
    var a = list('markets');
    var noUnit = { '^GSPC': 1, '^IXIC': 1, '^FTSE': 1, '^DJI': 1, 'GBPUSD=X': 1, 'EURUSD=X': 1 };
    var useWeek = mktRange === '5d';
    var filters = [
      { id: 'all', label: 'All' },
      { id: 'indices', label: 'Indices' },
      { id: 'tech', label: 'Tech & AI' },
      { id: 'crypto', label: 'Crypto & FX' },
      { id: 'movers', label: 'Top Movers' }
    ];
    var items = a.slice();
    if (mktFilter === 'movers') {
      items.sort(function (u, v) {
        var cu = Math.abs((useWeek && u.change1w != null ? u.change1w : u.change) || 0);
        var cv = Math.abs((useWeek && v.change1w != null ? v.change1w : v.change) || 0);
        return cv - cu;
      });
    } else if (mktFilter !== 'all') {
      items = items.filter(function (x) { return mktCat(x.symbol) === mktFilter; });
    }
    var ranges = [
      { id: '1d', label: '1D' },
      { id: '5d', label: '1W' },
      { id: 'ytd', label: 'YTD' },
      { id: '1y', label: '1Y' },
      { id: '5y', label: '5Y' }
    ];
    var rngLabel = (ranges.filter(function (r) { return r.id === mktRange; })[0] || { label: '1W' }).label;
    var bar = '<div class="mkt-bar"><div class="mkt-filters">' +
      filters.map(function (f) {
        return '<button class="mkt-pill ' + (mktFilter === f.id ? 'on' : '') + '" data-mf="' + f.id + '">' + f.label + '</button>';
      }).join('') +
      '</div><div class="mkt-range">' +
      ranges.map(function (r) {
        return '<button class="mkt-pill ' + (mktRange === r.id ? 'on' : '') + '" data-mr="' + r.id + '">' + r.label + '</button>';
      }).join('') +
      '</div></div>';
    if (!items.length) return bar + panel('Watchlist', 'markets', empty('markets'), 'grow');
    return bar + '<div class="markets markets-12">' + items.slice(0, 12).map(function (x) {
      return '<section class="panel quote" data-sym="' + esc(x.symbol) + '">' + quoteInnerHtml(x, useWeek, rngLabel, noUnit) + '</section>';
    }).join('') + '</div>';
  }
  function quoteInnerHtml(x, useWeek, rngLabel, noUnit) {
    var primary = mktRange !== '1d' && x.change1w != null ? x.change1w : x.change;
    var secondary = mktRange !== '1d' ? x.change : x.change1w;
    var up = primary >= 0;
    var unit = noUnit[x.symbol] ? '' : (' <span class="meta">' + esc(x.currency || '') + '</span>');
    var secHtml = (mktRange !== '1d' && secondary != null) ? (' <span class="mkt-sub">1D ' + (secondary >= 0 ? '+' : '') + fmt(secondary, 2) + '%</span>') : '';
    return '<div class="label"><span>' + esc(names[x.symbol] || x.symbol) + '</span><span>' + esc(x.symbol) + '</span></div>' +
      '<div><b>' + fmt(x.price, (x.symbol === 'GBPUSD=X' || x.symbol === 'EURUSD=X') ? 4 : 2) + '</b>' + unit + '</div>' +
      '<div class="change ' + (primary == null ? 'muted' : up ? 'accent' : 'bad') + '">' +
      (x.error ? 'Quote unavailable' : primary == null ? '—' : (rngLabel + ' ' + (up ? '+' : '') + fmt(primary, 2) + '%' + secHtml)) +
      '</div>' + spark(x, mktRange !== '1d');
  }
  function patchMarketsInPlace(pane) {
    var grid = pane.querySelector('.markets-12');
    if (!grid) return false;
    var a = list('markets');
    var items = a.slice();
    if (mktFilter === 'movers') {
      var useWeek = mktRange === '5d';
      items.sort(function (u, v) {
        var cu = Math.abs((useWeek && u.change1w != null ? u.change1w : u.change) || 0);
        var cv = Math.abs((useWeek && v.change1w != null ? v.change1w : v.change) || 0);
        return cv - cu;
      });
    } else if (mktFilter !== 'all') {
      items = items.filter(function (x) { return mktCat(x.symbol) === mktFilter; });
    }
    items = items.slice(0, 12);
    var cards = grid.querySelectorAll('.quote[data-sym]');
    if (!items.length || cards.length !== items.length) return false;
    for (var i = 0; i < items.length; i++) {
      if (cards[i].getAttribute('data-sym') !== items[i].symbol) return false;
    }
    Array.prototype.forEach.call(pane.querySelectorAll('[data-mf]'), function (b) {
      b.classList.toggle('on', b.getAttribute('data-mf') === mktFilter);
    });
    Array.prototype.forEach.call(pane.querySelectorAll('[data-mr]'), function (b) {
      b.classList.toggle('on', b.getAttribute('data-mr') === mktRange);
    });
    var noUnit = { '^GSPC': 1, '^IXIC': 1, '^FTSE': 1, '^DJI': 1, 'GBPUSD=X': 1, 'EURUSD=X': 1 };
    var rngLabels = { '1d': '1D', '5d': '1W', 'ytd': 'YTD', '1y': '1Y', '5y': '5Y' };
    var rngLabel = rngLabels[mktRange] || '1W';
    for (var j = 0; j < items.length; j++) {
      cards[j].innerHTML = quoteInnerHtml(items[j], mktRange === '5d', rngLabel, noUnit);
    }
    return true;
  }
  function niceDate(s) {
    if (!s) return '';
    try {
      var d = new Date(s + 'T12:00:00');
      if (isNaN(d.getTime())) return s;
      return d.toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric' });
    } catch (e) { return s; }
  }
  function photo() {
    var so = photoSlideObj(), slide = so.items, total = photoSlides.length || localPhotos.length;
    var count = total ? ((photoIndex % total + 1) + ' / ' + total) : '0 / 0';
    var w = data('weather');
    var wxHtml = (w && w.temp != null) ? '<span class="photo-wx">' + wxIcon(w.code) + ' ' + fmt(w.temp) + '°C · ' + esc(weatherName(w.code)) + '</span>' : '';
    var dates = [], places = [], notes = [];
    slide.forEach(function (m) {
      var nd = niceDate(m.date);
      if (nd && dates.indexOf(nd) < 0) dates.push(nd);
      if (m.place && places.indexOf(m.place) < 0) places.push(m.place);
      if (m.caption && notes.indexOf(m.caption) < 0) notes.push(m.caption);
    });
    var isVid = slide[0] && slide[0].type === 'video';
    var eyebrow = places.length
      ? (dates.length ? dates.join('  ·  ') : (isVid ? 'MOTION' : 'SHARED GALLERY'))
      : (isVid ? 'MOTION' : 'MEMORY');
    var title = places.length
      ? places.join(' & ')
      : (dates.length ? dates[0] : (total ? (isVid ? 'Shared Video' : 'Shared Memory') : 'Push photos or videos from Home HQ Studio'));
    var sub = notes.length ? ('<div class="caption-sub">' + esc(notes.join(' · ')) + '</div>') : '';
    var cls = 'photo gallery-photo photo-enter photo-layout-' + so.layout + (slide.length >= 2 ? ' photo-diptych' : '');
    return '<div class="' + cls + '">' + picture(so) +
      '<div class="photo-vignette" aria-hidden="true"></div>' +
      '<div class="photo-top">' +
        '<div class="photo-ambient"><b id="clock">--:--</b>' + wxHtml + '</div>' +
        (total ? '<div class="photo-counter">' + esc(count) + '</div>' : '') +
      '</div>' +
      '<div class="caption"><div class="eyebrow">' + esc(eyebrow) + '</div><div class="caption-title">' + esc(title) + '</div>' + sub + '</div>' +
      '<div class="photo-controls"><button id="prev-photo" aria-label="Previous photo">‹</button><button id="next-photo" aria-label="Next photo">›</button><button id="photo-home">Return home</button></div></div>';
  }

  var renders = [home, hn, news, market, photo];
  function releaseVideos(root) {
    Array.prototype.forEach.call((root || content).querySelectorAll('video'), function (v) {
      try { v.pause(); v.removeAttribute('src'); v.load(); } catch (e) {}
    });
  }
  var panes = tabs.map(function () {
    var d = document.createElement('div');
    d.className = 'tab-pane';
    content.appendChild(d);
    return d;
  });
  var paneHtml = new Array(tabs.length);
  var lastRenderedIdx = -1, lastHomeParts = null;
  var nativePhotosVisible = false, lastPrefetchKey = '';

  function patchEl(id, html, prev) {
    if (html === prev) return prev;
    var el = document.getElementById(id);
    if (el) el.innerHTML = html;
    return html;
  }
  function showTflReason(lineId) {
    var line = list('transport').filter(function (x) { return x.id === lineId; })[0];
    if (!line || !line.reason) return;
    var old = document.getElementById('tfl-pop-bg');
    if (old) old.parentNode.removeChild(old);
    var bg = document.createElement('div');
    bg.id = 'tfl-pop-bg';
    bg.className = 'tfl-pop-bg';
    var dotCls = esc((line.id || line.name).toLowerCase().replace(/[^a-z]/g, ''));
    bg.innerHTML = '<div class="tfl-pop"><div class="tfl-pop-head"><div class="tfl-pop-title"><i class="tfl-dot ' + dotCls + '"></i>' + esc(line.name) + '</div><span class="warn">' + esc(line.status) + '</span></div>' +
      '<p class="tfl-pop-reason">' + esc(line.reason) + '</p>' +
      '<button class="tfl-pop-close" id="tfl-pop-close">Close</button></div>';
    bg.onclick = function (e) { if (e.target === bg || e.target.id === 'tfl-pop-close') bg.parentNode.removeChild(bg); };
    document.body.appendChild(bg);
  }
  function bindTflReasons() {
    var ht = document.getElementById('home-transit');
    if (!ht) return;
    Array.prototype.forEach.call(ht.querySelectorAll('.transit-row.has-reason'), function (el) {
      el.onclick = function () { showTflReason(this.getAttribute('data-tfl')); };
    });
  }
  function bindPaneEvents(tabIdx, pane) {
    if (tabIdx === 0) {
      var op = document.getElementById('open-photo');
      if (op) {
        op.onclick = function () { if (Date.now() >= suppressClickUntil) go(tabs.length - 1); };
        op.onkeydown = function (e) { if (e.key === 'Enter') go(tabs.length - 1); };
      }
      bindTflReasons();
    } else if (tabIdx === 3) {
      Array.prototype.forEach.call(pane.querySelectorAll('[data-mf]'), function (b) {
        b.onclick = function () { mktFilter = this.getAttribute('data-mf'); paneHtml[3] = null; render(); };
      });
      Array.prototype.forEach.call(pane.querySelectorAll('[data-mr]'), function (b) {
        b.onclick = function () {
          mktRange = this.getAttribute('data-mr');
          if (marketsByRange[mktRange]) {
            feeds.markets = feedWrap(marketsByRange[mktRange], 'ok');
          }
          paneHtml[3] = null;
          render();
          refreshMarketsRange(mktRange);
        };
      });
    } else if (tabIdx === tabs.length - 1) {
      var ph = document.getElementById('photo-home');
      if (ph) ph.onclick = function () { go(0); };
      var p = document.getElementById('prev-photo'), n = document.getElementById('next-photo');
      if (p) p.onclick = function () { advancePhoto(-1); };
      if (n) n.onclick = function () { advancePhoto(1); };
    }
  }
  function render() {
    if (photoNavigationTimer !== null) return;
    var pane = panes[idx];
    var tabChanged = lastRenderedIdx !== idx;
    if (tabChanged) {
      if (lastRenderedIdx >= 0) {
        releaseVideos(panes[lastRenderedIdx]);
        paneHtml[lastRenderedIdx] = null;
        if (lastRenderedIdx === 0) lastHomeParts = null;
      }
      panes.forEach(function (el, j) {
        el.classList.toggle('tab-active', j === idx);
        el.classList.remove('tab-enter');
      });
      lastRenderedIdx = idx;
    }

    if (idx === 0 && lastHomeParts && document.getElementById('open-photo')) {
      var p = homeParts();
      lastHomeParts.wx = patchEl('home-wx-wrap', p.wx, lastHomeParts.wx);
      if (p.photoHtml !== lastHomeParts.photoHtml || p.photoCls !== lastHomeParts.photoCls) {
        var op = document.getElementById('open-photo');
        if (op) { releaseVideos(op); op.className = p.photoCls; op.innerHTML = p.photoHtml; }
        lastHomeParts.photoHtml = p.photoHtml;
        lastHomeParts.photoCls = p.photoCls;
      }
      lastHomeParts.transit = patchEl('home-transit', p.transit, lastHomeParts.transit);
      bindTflReasons();
      lastHomeParts.briefingEyebrow = patchEl('home-brief-ey', p.briefingEyebrow, lastHomeParts.briefingEyebrow);
      lastHomeParts.briefingBody = patchEl('briefing-body', p.briefingBody, lastHomeParts.briefingBody);
      lastHomeParts.radar = patchEl('home-radar', p.radar, lastHomeParts.radar);
      lastHomeParts.mkt = patchEl('home-mkt', p.mkt, lastHomeParts.mkt);
      updateClock(true);
      updateFooter();
      syncNativePhotos();
      return;
    }

    if (idx === 3 && patchMarketsInPlace(pane)) {
      paneHtml[3] = renders[3]();
      updateClock(true);
      updateFooter();
      syncNativePhotos();
      return;
    }

    var newHtml = renders[idx]();
    if (paneHtml[idx] !== newHtml) {
      releaseVideos(pane);
      paneHtml[idx] = newHtml;
      if (idx === 0) lastHomeParts = homeParts();
      pane.innerHTML = newHtml;
      bindPaneEvents(idx, pane);
    }
    updateClock(true);
    updateFooter();
    syncNativePhotos();
  }

  var fmtTz = '', fmtTime = null, fmtDate = null, fmtHour = null;
  var lastClockText = '', lastDateText = '', lastWxText = '', lastDimOn = null;
  function ensureDateFormatters() {
    var tz = config.location.timezone || 'Europe/London';
    if (tz === fmtTz && fmtTime) return;
    fmtTz = tz;
    try {
      fmtTime = new Intl.DateTimeFormat('en-GB', { hour: '2-digit', minute: '2-digit', timeZone: tz });
      fmtDate = new Intl.DateTimeFormat('en-GB', { weekday: 'long', day: 'numeric', month: 'short', timeZone: tz });
      fmtHour = new Intl.DateTimeFormat('en-GB', { hour: '2-digit', hourCycle: 'h23', timeZone: tz });
    } catch (e) {
      fmtTime = null; fmtDate = null; fmtHour = null;
    }
  }
  function currentClockStr(d) {
    ensureDateFormatters();
    var dt = d || new Date();
    try { return fmtTime ? fmtTime.format(dt) : dt.toTimeString().slice(0, 5); }
    catch (e) { return dt.toTimeString().slice(0, 5); }
  }
  function currentWxStr() {
    var w = data('weather');
    return (w && w.temp != null) ? (fmt(w.temp) + '°C · ' + weatherName(w.code)) : '';
  }
  function buildPrefetchList() {
    var len = photoSlides.length || localPhotos.length;
    if (!len) return [];
    var indices = [photoIndex % len];
    for (var step = 1; step <= Math.min(6, len - 1); step++) indices.push((photoIndex + step) % len);
    for (var back = 1; back <= Math.min(2, len - 1); back++) indices.push((photoIndex - back + len) % len);
    var prefetch = [];
    indices.forEach(function (si) {
      var ns = photoSlides[si];
      if (!ns || !ns.items) return;
      var c = Math.min(3, ns.items.length);
      var pw = c === 3 ? 410 : c === 2 ? 623 : 1280;
      var ph = c >= 2 ? 780 : 800;
      ns.items.forEach(function (m) {
        if (m.type !== 'video') {
          prefetch.push({ url: 'http://127.0.0.1:8766/media/' + encodeURIComponent(m.filename), w: pw, h: ph });
        }
      });
    });
    return prefetch;
  }
  function syncNativePhotos() {
    if (!window.HomeHQPhotos) return;
    var onPhotos = idx === tabs.length - 1;
    var so = photoSlideObj();
    var slide = so.items || [];
    var hasMultiVideo = slide.length > 1 && slide.some(function (m) { return m.type === 'video'; });
    if (!onPhotos || !slide.length || hasMultiVideo) {
      if (nativePhotosVisible) {
        window.HomeHQPhotos.hide();
        nativePhotosVisible = false;
      }
      if (window.HomeHQPhotos.prefetch && localPhotos.length) {
        var pfList = buildPrefetchList();
        var pfKey = pfList.map(function (p) { return p.url + ':' + p.w; }).join('|');
        if (pfKey && pfKey !== lastPrefetchKey) {
          lastPrefetchKey = pfKey;
          window.HomeHQPhotos.prefetch(JSON.stringify(pfList));
        }
      }
      return;
    }
    var prefetch = buildPrefetchList();
    lastPrefetchKey = prefetch.map(function (p) { return p.url + ':' + p.w; }).join('|');
    var items = slide.map(function (m) {
      var nd = niceDate(m.date), pl = m.place || '';
      return {
        url: 'http://127.0.0.1:8766/media/' + encodeURIComponent(m.filename),
        type: m.type || 'image',
        eyebrow: pl ? (nd || 'SHARED GALLERY') : (m.type === 'video' ? 'MOTION' : 'MEMORY'),
        title: pl || nd || (m.type === 'video' ? 'Shared Video' : 'Shared Memory'),
        sub: m.caption || '',
        ar: photoAr(m)
      };
    });
    nativePhotosVisible = true;
    window.HomeHQPhotos.show(JSON.stringify({
      layout: so.layout,
      pure: config.photo_hud === 'hide',
      time: currentClockStr(),
      wx: currentWxStr(),
      items: items,
      prefetch: prefetch
    }));
  }
  window.homehqNavPhoto = function (d) { advancePhoto(d); };
  window.homehqGoHome = function () { go(0); };
  function updateClock(force) {
    ensureDateFormatters();
    var d = new Date();
    var tStr = currentClockStr(d);
    var dStr;
    try { dStr = fmtDate ? fmtDate.format(d) : d.toDateString(); }
    catch (e) { dStr = d.toDateString(); }
    var wxStr = currentWxStr();
    if (!force && tStr === lastClockText && dStr === lastDateText && wxStr === lastWxText) return;
    lastClockText = tStr; lastDateText = dStr; lastWxText = wxStr;
    var pane = panes[idx];
    var c = pane ? pane.querySelector('#clock') : document.getElementById('clock');
    var date = pane ? pane.querySelector('#date') : document.getElementById('date');
    if (c && c.textContent !== tStr) c.textContent = tStr;
    if (date && date.textContent !== dStr) date.textContent = dStr;
    if (window.HomeHQPhotos && idx === tabs.length - 1) {
      window.HomeHQPhotos.updateClock(tStr, wxStr);
    }
  }
  function updateFooter() {
    var el = document.getElementById('connection');
    el.textContent = connected ? 'CONNECTED' : 'LOCAL / DEMO';
    el.className = connected ? 'accent' : 'warn';
    var text = lastSync ? 'Sync ' + new Date(lastSync).toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit', timeZone: config.location.timezone || 'Europe/London' }) : 'Offline / demo feeds';
    if (tabs[idx] === 'Markets') text = 'Quotes may be delayed · ' + text;
    document.getElementById('last-sync').textContent = text;
  }
  function photoUI() {
    var onPhotos = idx === tabs.length - 1;
    var imm = onPhotos && (config.photo_hud === 'hide' || (config.photo_hud !== 'show' && Date.now() - photoControlsAt > 5000));
    var st = document.getElementById('stage');
    st.classList.toggle('immersive', imm);
    st.classList.toggle('pure-photo', onPhotos && config.photo_hud === 'hide');
  }
  function go(n) {
    clearTimeout(photoNavigationTimer);
    photoNavigationTimer = null;
    updatePhotoTime();
    idx = (n + tabs.length) % tabs.length;
    photoControlsAt = Date.now();
    photoUI();
    rotationAt = Date.now();
    lastPhotoTick = Date.now();
    Array.prototype.forEach.call(nav.children, function (b, j) {
      b.className = j === idx ? 'active' : '';
      b.setAttribute('aria-current', j === idx ? 'page' : 'false');
    });
    render();
  }

  tabs.forEach(function (t, j) {
    var b = document.createElement('button');
    b.textContent = t;
    b.onclick = function () { go(j); };
    nav.appendChild(b);
  });
  document.getElementById('pause').onclick = function () {
    paused = !paused;
    this.textContent = paused ? '▶' : 'Ⅱ';
    this.setAttribute('aria-label', paused ? 'Resume rotation' : 'Pause rotation');
    rotationAt = Date.now();
  };
  var wifiBtn = document.getElementById('wifi-btn');
  if (wifiBtn) {
    wifiBtn.onclick = function () {
      if (window.HomeHQPhotos && window.HomeHQPhotos.showWifiQr) {
        window.HomeHQPhotos.showWifiQr();
      }
    };
  }
  function fit() {
    var scale = Math.min(innerWidth / 1280, innerHeight / 800);
    document.getElementById('stage').style.transform = 'translate(-50%,-50%) scale(' + scale + ')';
  }
  window.addEventListener('resize', fit);
  fit();

  function updatePhotoTime() {
    var t = Date.now(), delta = Math.max(0, t - lastPhotoTick);
    lastPhotoTick = t;
    if (idx === 0 || idx === tabs.length - 1) {
      if (localPhotos.length) {
        photoElapsed += delta;
        var period = Math.max(3, Number(config.photo_seconds) || 30) * 1000;
        if (photoElapsed >= period) {
          var len = photoSlides.length || localPhotos.length;
          photoIndex = (photoIndex + Math.floor(photoElapsed / period)) % len;
          photoElapsed %= period;
          render();
        }
      }
    }
  }
  function duration() {
    return Math.max(10, Number(idx === 0 ? config.home_seconds : idx === tabs.length - 1 ? config.photos_tab_seconds : config.rotation_seconds) ||
      (idx === 0 ? 120 : idx === tabs.length - 1 ? 300 : 45)) * 1000;
  }
  function tick() {
    updatePhotoTime();
    updateClock(false);
    photoUI();
    ensureDateFormatters();
    try {
      var h = Number(fmtHour ? fmtHour.format(new Date()) : new Date().getHours()), q = config.quiet_hours;
      var dimOn = !!(q && q.enabled !== false && q.start !== q.end && (q.start > q.end ? (h >= q.start || h < q.end) : (h >= q.start && h < q.end)));
      if (dimOn !== lastDimOn) {
        lastDimOn = dimOn;
        document.getElementById('stage').classList.toggle('dim', dimOn);
        if (window.HomeHQPhotos && window.HomeHQPhotos.setNightDim) {
          window.HomeHQPhotos.setNightDim(dimOn);
        }
      }
    } catch (e) {}
    if (!paused && idx === 0) {
      var bp = briefingPair();
      if (bp.total > 1 && Date.now() - briefingAt >= briefingReadMs()) {
        briefingIndex = (briefingIndex + 1) % bp.total;
        briefingAt = Date.now();
        var bb = document.getElementById('briefing-body');
        var be = document.getElementById('home-brief-ey');
        if (be) {
          var cnt = bp.total > 1 ? '<span class="status">' + bp.pos + ' / ' + bp.total + '</span>' : '';
          be.innerHTML = 'TODAY’S INTELLIGENCE ' + cnt;
        }
        if (bb) {
          bb.classList.remove('brief-fade');
          bb.innerHTML = briefingInnerHtml();
          requestAnimationFrame(function () { bb.classList.add('brief-fade'); });
        }
      }
    }
    var ms = duration();
    if (!paused && Date.now() - rotationAt >= ms) {
      if (idx === 0) { go(autoNext); autoNext = autoNext % (tabs.length - 1) + 1; }
      else { go(0); }
    }
  }
  var progressEl = document.getElementById('progress'), lastProgressFrac = -1;
  function updateProgressBar() {
    if (!progressEl) return;
    if (paused && lastProgressFrac === 0) return;
    var frac = paused ? 0 : Math.min(1, Math.max(0, (Date.now() - rotationAt) / duration()));
    var rounded = Math.round(frac * 1000) / 1000;
    if (rounded !== lastProgressFrac) {
      lastProgressFrac = rounded;
      progressEl.style.transform = 'scaleX(' + rounded + ')';
    }
  }

  // Sync uploaded photos & videos from embedded LocalServer (port 8766)
  var mediaSyncInFlight = false, mediaSyncAgain = false, lastMediaJson = '';
  function syncMedia() {
    if (mediaSyncInFlight) { mediaSyncAgain = true; return; }
    mediaSyncInFlight = true;
    fetch('http://127.0.0.1:8766/api/media')
      .then(function (r) { return r.json(); })
      .then(function (arr) {
        if (!Array.isArray(arr)) return;
        var json = JSON.stringify(arr);
        if (json === lastMediaJson) return;
        lastMediaJson = json;
        localPhotos = arr;
        buildPhotoSlides();
        probePhotoOrientations(arr);
        render();
      })
      .catch(function () {})
      .then(function () {
        mediaSyncInFlight = false;
        if (mediaSyncAgain) { mediaSyncAgain = false; syncMedia(); }
      });
  }

  function updateBriefing() {
    var radarSeen = {};
    [list('engineering')[0], list('world')[0]].forEach(function (r) {
      if (r && r.title) radarSeen[r.title.trim().toLowerCase()] = 1;
    });
    var now = Date.now(), cutoff = now - 18 * 3600000;
    var prep = function (arr, cat) {
      return arr.map(function (it) { return Object.assign({ cat: cat }, it); })
        .sort(function (a, b) { return (b.ts || 0) - (a.ts || 0); });
    };
    var sources = [
      feed('world').status === 'ok' ? prep(list('world'), 'BBC World') : [],
      feed('tech').status === 'ok' ? prep(list('tech'), 'BBC Tech') : [],
      feed('uk').status === 'ok' ? prep(list('uk'), 'BBC UK') : [],
      feed('engineering').status === 'ok' ? prep(list('engineering'), 'Hacker News') : []
    ];
    var fresh = [], older = [], seen = {};
    for (var round = 0; round < 5; round++) {
      for (var s = 0; s < sources.length; s++) {
        var it = sources[s][round];
        if (!it || !it.title) continue;
        var norm = it.title.trim().toLowerCase();
        if (seen[norm] || radarSeen[norm]) continue;
        seen[norm] = 1;
        if (!it.ts || it.ts >= cutoff) fresh.push(it);
        else older.push(it);
      }
    }
    var items = (fresh.length >= 4 ? fresh : fresh.concat(older)).slice(0, 10);
    if (!items.length) return;
    if (briefingIndex >= items.length) briefingIndex = 0;
    feeds.briefing = feedWrap({
      mode: 'Live · BBC & Hacker News',
      items: items
    }, 'ok');
  }

  // Tier 1 (every 60s): Realtime Transport (TfL) + Markets (Yahoo Finance via LocalServer)
  function refreshRealtime() {
    if (!navigator.onLine) { connected = false; updateFooter(); return; }
    fetch('https://api.tfl.gov.uk/Line/jubilee,elizabeth,dlr,central,district,northern,victoria,piccadilly/Status')
      .then(function (r) { return r.json(); })
      .then(function (arr) {
        if (!Array.isArray(arr) || !arr.length) return;
        feeds.transport = feedWrap(arr.map(function (l) {
          var st = l.lineStatuses && l.lineStatuses[0];
          var sev = st ? st.statusSeverity : 10;
          return {
            id: l.id,
            name: l.name,
            good: sev === 10,
            status: (st && st.statusSeverityDescription) || 'Good Service',
            reason: (st && st.reason) || ''
          };
        }), 'ok');
        connected = true; lastSync = Date.now(); render();
      }).catch(function () {});

    refreshMarketsRange(mktRange);
  }
  function refreshMarketsRange(rng) {
    if (!navigator.onLine) return;
    var mktQuery = '?range=' + rng + (config.markets ? ('&symbols=' + encodeURIComponent(config.markets)) : '');
    fetch('http://127.0.0.1:8766/api/markets' + mktQuery)
      .then(function (r) { return r.json(); })
      .then(function (arr) {
        if (!Array.isArray(arr) || !arr.length) return;
        if (!arr.some(function (q) { return q.price != null; })) return;
        marketsByRange[rng] = arr;
        if (rng === mktRange) {
          feeds.markets = feedWrap(arr, 'ok');
          connected = true; lastSync = Date.now();
          if (idx === 0 || idx === 3) render();
        }
      }).catch(function () {});
  }
  function prewarmMarketsRanges() {
    ['1d', 'ytd', '1y', '5y'].forEach(function (rng, i) {
      setTimeout(function () { refreshMarketsRange(rng); }, 3500 + i * 900);
    });
  }

  // Tier 2 (every 3m): Live News (BBC RSS via LocalServer) + Hacker News
  function refreshNews() {
    if (!navigator.onLine) return;
    ['world', 'uk', 'tech'].forEach(function (k) {
      fetch('http://127.0.0.1:8766/api/rss?feed=' + k)
        .then(function (r) { return r.json(); })
        .then(function (arr) {
          if (!Array.isArray(arr) || !arr.length) return;
          feeds[k] = feedWrap(arr, 'ok');
          connected = true; lastSync = Date.now();
          updateBriefing();
          render();
        }).catch(function () {});
    });

    fetch('http://127.0.0.1:8766/api/hn')
      .then(function (r) { return r.json(); })
      .then(function (d) {
        if (!d) return;
        if (Array.isArray(d.top) && d.top.length) {
          feeds.engineering = feedWrap(d.top, 'ok');
          connected = true; lastSync = Date.now();
          updateBriefing();
        }
        if (Array.isArray(d.show) && d.show.length) {
          feeds.showhn = feedWrap(d.show, 'ok');
        }
        render();
      }).catch(function () {});
  }

  // Tier 3 (every 10m): Weather (Open-Meteo) + GitHub Discovery
  function refreshLiveFeeds() {
    if (!navigator.onLine) { connected = false; updateFooter(); return; }
    // 1. Open-Meteo (via LocalServer to avoid Android 6 WebView TLS issues)
    var lat = Number(config.location && config.location.lat) || 51.505;
    var lon = Number(config.location && config.location.lon) || -0.0235;
    var tz = encodeURIComponent((config.location && config.location.timezone) || 'Europe/London');
    fetch('http://127.0.0.1:8766/api/weather?lat=' + lat + '&lon=' + lon + '&tz=' + tz)
      .then(function (r) { return r.json(); })
      .then(function (w) {
        if (!w || !w.current) return;
        var days = (w.daily && w.daily.time || []).map(function (dt, i) {
          return {
            date: dt, code: w.daily.weather_code[i], high: Math.round(w.daily.temperature_2m_max[i]),
            low: Math.round(w.daily.temperature_2m_min[i]), rain: w.daily.precipitation_probability_max[i],
            sunset: w.daily.sunset && w.daily.sunset[i] ? w.daily.sunset[i].slice(11, 16) : ''
          };
        });
        feeds.weather = feedWrap({
          temp: Math.round(w.current.temperature_2m), feels: Math.round(w.current.apparent_temperature),
          code: w.current.weather_code, wind: Math.round(w.current.wind_speed_10m), days: days
        }, 'ok');
        connected = true; lastSync = Date.now(); render();
      }).catch(function () {});

    // 2. GitHub trending AI repos
    var monthAgo = new Date(Date.now() - 30 * 86400000).toISOString().slice(0, 10);
    fetch('https://api.github.com/search/repositories?q=topic:ai+created:>' + monthAgo + '&sort=stars&order=desc&per_page=4')
      .then(function (r) { return r.json(); })
      .then(function (res) {
        if (!res || !res.items || !res.items.length) return;
        feeds.repos = feedWrap(res.items.map(function (r) {
          return item(r.full_name, r.description || '', 'GitHub', '★ ' + Number(r.stargazers_count).toLocaleString('en-GB'), r.html_url);
        }), 'ok');
        render();
      }).catch(function () {});
  }

  function applyState(s) {
    if (!s || typeof s !== 'object') return;
    var locChanged = false, mktChanged = false;
    if (s.location && typeof s.location === 'object') {
      if (s.location.lat !== config.location.lat || s.location.lon !== config.location.lon || s.location.timezone !== config.location.timezone) locChanged = true;
      config.location = Object.assign({}, config.location, s.location);
    }
    if (s.theme && /^(botanical|slate|noir|linen)$/.test(s.theme)) {
      config.theme = s.theme;
      document.documentElement.className = s.theme === 'botanical' ? '' : ('theme-' + s.theme);
    }
    if (s.accent && /^#[0-9a-fA-F]{6}$/.test(s.accent)) {
      config.accent = s.accent;
      document.documentElement.style.setProperty('--accent', s.accent);
    } else if (s.theme) {
      config.accent = '';
      document.documentElement.style.removeProperty('--accent');
    }
    ['rotation_seconds', 'photo_seconds', 'home_seconds', 'photos_tab_seconds'].forEach(function (k) {
      if (s[k] != null && Number(s[k]) > 0) config[k] = Number(s[k]);
    });
    if (s.quiet_hours && typeof s.quiet_hours === 'object') config.quiet_hours = Object.assign({}, config.quiet_hours, s.quiet_hours);
    if (typeof s.pair_portraits === 'boolean') config.pair_portraits = s.pair_portraits;
    if (typeof s.fav_only === 'boolean') config.fav_only = s.fav_only;
    if (s.photo_hud) config.photo_hud = s.photo_hud;
    if (typeof s.paused === 'boolean') {
      paused = s.paused;
      var pb = document.getElementById('pause');
      if (pb) pb.textContent = paused ? '▶' : 'Ⅱ';
    }
    if (typeof s.markets === 'string' && s.markets.trim() && s.markets !== config.markets) {
      config.markets = s.markets.trim();
      marketsByRange = {};
      mktChanged = true;
    }
    buildPhotoSlides();
    photoUI();
    render();
    if (locChanged) refreshLiveFeeds();
    if (mktChanged) refreshRealtime();
  }

  function syncState() {
    fetch('http://127.0.0.1:8766/api/state')
      .then(function (r) { return r.json(); })
      .then(applyState)
      .catch(function () {});
  }

  // LAN remote control events from MainActivity
  window.addEventListener('homehq:lan', function (e) {
    var det = e.detail || {};
    if (det.type === 'media') {
      syncMedia();
    } else if (det.type === 'state' && det.payload) {
      applyState(det.payload);
    } else if (det.type === 'command' && det.payload) {
      var c = det.payload;
      if (c.cmd === 'reload') location.reload();
      else if (c.cmd === 'tab') {
        var map = { home: 0, hn: 1, news: 2, markets: 3, photos: 4 };
        if (map[c.value] != null) go(map[c.value]);
      } else if (c.cmd === 'mode') {
        if (c.value === 'ambient') go(4);
        else if (c.value === 'day') go(0);
      } else if (c.cmd === 'pause') {
        paused = c.value === 'toggle' ? !paused : !!c.value;
        document.getElementById('pause').textContent = paused ? '▶' : 'Ⅱ';
      } else if (c.cmd === 'show_photo') {
        for (var i = 0; i < photoSlides.length; i++) {
          if (photoSlides[i].items.some(function (m) { return m.id === c.value; })) { photoIndex = i; break; }
        }
        photoElapsed = 0; lastPhotoTick = Date.now();
        go(tabs.length - 1);
      }
    }
  });

  document.getElementById('stage').addEventListener('click', function () {
    if (idx === tabs.length - 1) { photoControlsAt = Date.now(); photoUI(); }
  });
  content.addEventListener('touchstart', function (e) {
    if (e.touches.length === 1 && e.target.closest('.home-photo,.gallery-photo') && !e.target.closest('button')) {
      swipeStart = { x: e.touches[0].clientX, y: e.touches[0].clientY };
    } else { swipeStart = null; }
  }, { passive: true });
  content.addEventListener('touchend', function (e) {
    if (!swipeStart) return;
    var dx = e.changedTouches[0].clientX - swipeStart.x, dy = e.changedTouches[0].clientY - swipeStart.y;
    swipeStart = null;
    if (Math.abs(dx) > 40 && Math.abs(dx) > Math.abs(dy) * 1.5) {
      suppressClickUntil = Date.now() + 500;
      advancePhoto(dx < 0 ? 1 : -1);
      if (e.cancelable) e.preventDefault();
    }
  }, { passive: false });
  content.addEventListener('touchcancel', function () { swipeStart = null; });
  document.addEventListener('keydown', function (e) {
    if (e.key === 'Escape' && idx === tabs.length - 1) { go(0); return; }
    if (e.key === 'ArrowRight') { if (idx === tabs.length - 1) advancePhoto(1); else go(idx + 1); }
    if (e.key === 'ArrowLeft') { if (idx === tabs.length - 1) advancePhoto(-1); else go(idx - 1); }
  });

  go(0);
  tick();
  updateProgressBar();
  syncState();
  syncMedia();
  refreshRealtime();
  refreshNews();
  refreshLiveFeeds();
  prewarmMarketsRanges();
  setInterval(tick, 1000);
  setInterval(updateProgressBar, 120);
  setInterval(refreshRealtime, 60 * 1000);
  setInterval(refreshNews, 3 * 60 * 1000);
  setInterval(refreshLiveFeeds, 10 * 60 * 1000);
})();
