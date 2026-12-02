// Photo slideshow used by the Photos view, ambient mode and the home tile.
(function () {
  'use strict';
  var D = window.DATA;

  function src(p, big) {
    if (p.localUrl) return p.localUrl;
    var w = p.o === 'p' ? 800 : 1600, h = p.o === 'p' ? 1200 : 1000;
    if (!big) { w = Math.round(w / 2); h = Math.round(h / 2); }
    return App.img(p.seed, w, h);
  }
  App.photoSrc = src;

  function parseDate(p) { var a = p.date.split('-'); return new Date(+a[0], +a[1] - 1, +a[2]); }
  App.photoMeta = function (p) {
    var d = parseDate(p), now = App.now();
    var years = now.getFullYear() - d.getFullYear();
    var onThisDay = d.getMonth() === now.getMonth() && d.getDate() === now.getDate();
    var kicker = onThisDay ? years + (years === 1 ? ' year' : ' years') + ' ago today' : (years > 0 ? years + (years === 1 ? ' year ago' : ' years ago') : 'This year');
    return {
      date: App.fmt.month(d) + ' ' + d.getDate() + ', ' + d.getFullYear(),
      monthYear: App.fmt.month(d) + ' ' + d.getFullYear(),
      kicker: kicker, onThisDay: onThisDay, place: p.place, from: App.person(p.from)
    };
  };

  function shuffle(a) {
    for (var i = a.length - 1; i > 0; i--) { var j = Math.floor(Math.random() * (i + 1)), t = a[i]; a[i] = a[j]; a[j] = t; }
    return a;
  }

  function caption(ps, size) {
    var m = App.photoMeta(ps[0]);
    return '<div class="cap cap--' + (size || 'l') + '">' +
      '<div class="cap-kicker">' + (m.onThisDay ? '<b>On this day</b> · ' : '') + m.kicker + (m.place ? ' · ' + App.esc(m.place) : '') + '</div>' +
      '<div class="cap-date serif">' + (ps.length > 1 ? m.monthYear : m.date) + '</div>' +
      '</div>';
  }
  function mediaTag(p, cls) {
    var s = src(p, true);
    if (p.type === 'video') {
      return '<video' + (cls ? ' class="' + cls + '"' : '') + ' src="' + s + '" autoplay muted loop playsinline style="width:100%;height:100%;object-fit:' + (p.o === 'p' ? 'contain' : 'cover') + ';display:block"></video>';
    }
    return '<img' + (cls ? ' class="' + cls + '"' : '') + ' src="' + s + '" alt="">';
  }
  function kb(p, still) {
    var dx = (Math.random() > 0.5 ? 1 : -1) * (1 + Math.random() * 2.5) + '%';
    var dy = (Math.random() > 0.5 ? 1 : -1) * (0.5 + Math.random() * 1.5) + '%';
    return '<div class="kb' + (still ? ' kb--still' : '') + '" style="--dx:' + dx + ';--dy:' + dy + '">' + mediaTag(p) + '</div>';
  }

  var BUILD = {
    cover: function (ps, o) {
      var p = ps[0];
      if (p.o === 'p') {
        return '<div class="slide slide--fit">' + (p.type === 'video' ? '' : '<img class="blurfill" src="' + src(p) + '" alt="">') + mediaTag(p, 'fitimg') + (o.captions ? caption(ps) : '') + '</div>';
      }
      return '<div class="slide slide--cover">' + kb(p) + (o.captions ? caption(ps) : '') + '</div>';
    },
    pair: function (ps, o) {
      return '<div class="slide slide--pair"><div class="pane">' + kb(ps[0], true) + '</div><div class="pane">' + kb(ps[1], true) + '</div>' + (o.captions ? caption(ps, 'm') : '') + '</div>';
    },
    collage: function (ps, o) {
      return '<div class="slide slide--collage"><div class="pane pane--a">' + kb(ps[0], true) + '</div><div class="pane pane--b">' + kb(ps[1], true) + '</div><div class="pane pane--c">' + kb(ps[2], true) + '</div>' + (o.captions ? caption(ps, 'm') : '') + '</div>';
    },
    polaroid: function (ps) {
      var p = ps[0], m = App.photoMeta(p), rot = (Math.random() * 5 - 2.5).toFixed(1);
      var cap = [App.esc(m.place), m.monthYear].filter(Boolean).join(', ');
      return '<div class="slide slide--polaroid">' + (p.type === 'video' ? '' : '<img class="blurfill" src="' + src(p) + '" alt="">') +
        '<figure class="polaroid polaroid--' + p.o + '" style="transform:translate(-50%,-52%) rotate(' + rot + 'deg)"><div class="polaroid-img">' + mediaTag(p) + '</div>' +
        '<figcaption class="serif"><i>' + cap + '</i></figcaption></figure></div>';
    }
  };

  App.Slideshow = function (el, opts) {
    this.el = el;
    this.o = Object.assign({ layout: 'auto', interval: 15000, captions: true }, opts || {});
    this.queue = [];
    this.history = [];
    this.count = 0;
    this.timer = null;
    this.current = null;
  };
  var S = App.Slideshow.prototype;

  S.refill = function () {
    var q = [];
    D.photos.forEach(function (p) { q.push(p); if (p.fav) q.push(p); });
    // On-this-day photos always come first in a fresh cycle
    shuffle(q).sort(function (a, b) { return (App.photoMeta(b).onThisDay ? 1 : 0) - (App.photoMeta(a).onThisDay ? 1 : 0); });
    this.queue = q;
  };
  S.take = function (pred) {
    if (!this.queue.length) this.refill();
    for (var i = 0; i < this.queue.length; i++) if (!pred || pred(this.queue[i])) return this.queue.splice(i, 1)[0];
    return null;
  };
  S.pick = function () {
    var layout = this.o.layout, n = this.count++;
    var first = this.take();
    if (!first) return null;
    var self = this;
    function sibling(pred) {
      return self.take(pred) || D.photos.filter(function (x) { return x !== first && pred(x); })[0];
    }
    var total = D.photos.length;
    if (layout === 'auto') {
      if (first.o === 'p') layout = total >= 2 && D.photos.some(function (x) { return x !== first && x.o === 'p'; }) ? 'pair' : 'cover';
      else if (total < 2) layout = 'cover';
      else if (total < 3) layout = n % 3 === 2 ? 'polaroid' : 'cover';
      else layout = n % 5 === 3 ? 'collage' : n % 5 === 4 ? 'polaroid' : 'cover';
    }
    if (layout === 'pair' && total < 2) layout = 'cover';
    if (layout === 'collage' && total < 3) layout = total >= 2 ? 'pair' : 'cover';
    var ps = [first];
    if (layout === 'pair') {
      if (first.o !== 'p') { var pp = sibling(function (x) { return x.o === 'p'; }); if (pp) { first = pp; ps = [first]; } }
      ps.push(sibling(function (x) { return x !== first; }) || first);
    }
    if (layout === 'collage') {
      ps.push(sibling(function (x) { return x !== first; }) || first);
      ps.push(sibling(function (x) { return ps.indexOf(x) < 0; }) || first);
    }
    return { layout: layout, photos: ps };
  };

  S.render = function (slide) {
    var self = this;
    this.current = slide;
    var wrap = document.createElement('div');
    wrap.innerHTML = BUILD[slide.layout](slide.photos, this.o);
    var node = wrap.firstChild;
    node.style.opacity = '0';
    // Fallback look if images can't load (offline)
    Array.prototype.forEach.call(node.querySelectorAll('img'), function (im) {
      im.addEventListener('error', function () {
        if (im.src.indexOf('data:image/') !== 0) im.classList.add('is-broken');
      });
    });
    var old = Array.prototype.slice.call(this.el.children);
    // Release any active hardware video decoder before mounting a new slide (RK3126 has 1 HW decoder)
    old.forEach(function (o) {
      Array.prototype.forEach.call(o.querySelectorAll('video'), function (v) {
        try { v.pause(); v.removeAttribute('src'); v.load(); } catch (e) {}
      });
    });
    this.el.appendChild(node);
    var first = node.querySelector('img:not(.blurfill)');
    var shown = false;
    function show() {
      if (shown) return; shown = true;
      node.classList.add('is-in');
      node.style.opacity = '';
      old.forEach(function (o) { o.remove(); });
    }
    if (first && !first.complete) { first.addEventListener('load', show); first.addEventListener('error', show); setTimeout(show, 2500); }
    else show();
    if (this.o.onChange) this.o.onChange(slide);
  };

  S.next = function () {
    var s = this.pick();
    if (!s) return;
    if (this.current) this.history.push(this.current);
    this.render(s);
    this.restart();
  };
  S.prev = function () {
    if (!this.history.length) return;
    this.render(this.history.pop());
    this.restart();
  };
  S.setLayout = function (l) { this.o.layout = l; this.next(); };
  S.restart = function () {
    var self = this;
    clearInterval(this.timer);
    this.timer = setInterval(function () { self.next(); }, this.o.interval);
  };
  S.start = function () {
    if (!D.photos.length) {
      this.current = null;
      this.el.innerHTML = '<div class="slide" style="display:flex;align-items:center;justify-content:center;color:rgba(255,255,255,.72);font-size:22px;text-align:center;padding:40px">' +
        'No photos yet — push photos or videos from Home HQ Remote on your phone</div>';
      return;
    }
    if (!this.current) this.next();
    else this.restart();
  };
  S.stop = function () {
    clearInterval(this.timer);
    this.timer = null;
    if (this.el) {
      Array.prototype.forEach.call(this.el.querySelectorAll('video'), function (v) {
        try { v.pause(); v.removeAttribute('src'); v.load(); } catch (e) {}
      });
    }
  };
  App.on('data', function () {
    // Reset queue when uploaded photos list changes
    App.$$('.ph-stage, .h-photo, .amb-stage').forEach(function () {});
  });
})();
