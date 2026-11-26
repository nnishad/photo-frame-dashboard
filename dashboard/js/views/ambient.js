// Ambient (idle photo frame) and Night (dim red clock) overlays.
(function () {
  'use strict';
  var D = window.DATA, $ = App.$;
  var amb = { show: null }, shiftTimer = null;

  function ambientTop() {
    var cl = D.climate, m = D.media;
    var slide = amb.show && amb.show.current && amb.show.current.photos && amb.show.current.photos[0];
    var place = slide ? (slide.place + ' · ' + slide.date.slice(0, 4)) : '';
    var locksOpen = D.devices.filter(function (d) { return (d.kind === 'lock' || d.kind === 'garage') && d.on; }).length;
    var lockText = locksOpen ? (locksOpen + ' unlocked') : 'All locked';
    return '<div class="amb-top-left">' +
      '<span class="amb-pill">' + App.icon('therm', 16) + ' ' + cl.current + '° inside · ' + cl.humidity + '%</span>' +
      '<span class="amb-pill">' + App.icon('lock', 16) + ' ' + lockText + '</span>' +
      (m && m.playing ? '<span class="amb-pill">' + App.icon('music', 16) + ' ' + App.esc(m.title) + ' — ' + App.esc(m.artist) + '</span>' : '') +
      '</div>' +
      (place ? '<div class="amb-place">' + App.esc(place) + '</div>' : '');
  }

  function ambientInfo() {
    var n = App.now(), w = App.weatherNow(), next = App.nextEvent();
    var mins = next ? Math.max(0, Math.round((next.start - n) / 60000)) : 0;
    var whoList = D.people.map(function (p) {
      var st = p.eta ? ('ETA ' + p.eta + 'm') : (p.home ? 'Home' : (p.status || 'Away'));
      return '<div class="amb-person">' + App.avatar(p, 30, p.home ? '' : 'avatar--away') +
        '<div class="amb-person-txt"><b>' + App.esc(p.name) + '</b><small>' + App.esc(st) + '</small></div></div>';
    }).join('');
    var condText = w.label || (w.cond ? w.cond.charAt(0).toUpperCase() + w.cond.slice(1) : 'Clear');
    return '<div class="amb-clock">' +
      '<div class="amb-time-row"><span class="amb-time num">' + App.fmt.time(n, false) + '</span><span class="amb-ampm">' + (n.getHours() >= 12 ? 'PM' : 'AM') + '</span></div>' +
      '<div class="amb-date">' + App.fmt.day(n) + ', ' + App.fmt.month(n) + ' ' + n.getDate() + '</div>' +
      '</div>' +
      '<div class="amb-right">' +
      '<div class="amb-wx">' + App.icon(w.cond, 46) + '<span class="num">' + w.temp + '°</span>' +
      '<div class="amb-wx-meta"><b>' + App.esc(condText) + ' · H ' + D.weather.hi + '° L ' + D.weather.lo + '°</b><small>' + App.esc(w.summary) + '</small></div></div>' +
      (next ? '<div class="amb-next" style="' + App.pstyle(App.evColor(next)) + '"><i></i><b>' + App.esc(next.title) + '</b><span>' + App.fmt.time(next.start) + ' · in ' + mins + 'm</span></div>' : '') +
      '<div class="amb-who">' + whoList + '</div>' +
      '</div>';
  }
  function nightInfo() {
    var n = App.now(), tomorrow = App.addDays(n, n.getHours() < 6 ? 0 : 1);
    var first = App.timedOn(tomorrow)[0], w = App.weatherNow();
    return '<div class="nt-time num">' + App.fmt.time(n, false) + '</div>' +
      '<div class="nt-line">' + App.icon(w.cond, 26) + ' ' + w.temp + '° · ' + (first ? 'First up ' + App.fmt.rel(first.start).toLowerCase() + ': <b>' + App.esc(first.title) + '</b> ' + App.fmt.time(first.start) + ' · ' + App.person(first.people[0]).name : 'Nothing early tomorrow') + '</div>' +
      '<div class="nt-lock">' + App.icon('lock', 20) + ' House locked · alarm armed</div>';
  }

  function paint() {
    if (App.mode === 'ambient') {
      $('#ambient .amb-top').innerHTML = ambientTop();
      $('#ambient .amb-info').innerHTML = ambientInfo();
    }
    if (App.mode === 'night') $('#night .nt-inner').innerHTML = nightInfo();
  }

  // Nudge static content a few px every minute so nothing sits still for hours (image retention)
  function pixelShift() {
    var x = Math.round(Math.random() * 8 - 4), y = Math.round(Math.random() * 8 - 4);
    App.$$('.amb-top, .amb-info, .nt-inner').forEach(function (el) { el.style.transform = 'translate(' + x + 'px,' + y + 'px)'; });
  }

  App.on('ready', function () {
    $('#ambient').innerHTML = '<div class="amb-stage"></div><div class="amb-scrim"></div><div class="amb-top"></div><div class="amb-info"></div>';
    $('#night').innerHTML = '<div class="nt-inner"></div>';
    amb.show = new App.Slideshow($('#ambient .amb-stage'), {
      layout: 'cover', captions: false, interval: 14000,
      onChange: function () { if (App.mode === 'ambient') $('#ambient .amb-top').innerHTML = ambientTop(); }
    });
    $('#ambient').addEventListener('click', function () { App.setMode('day'); App.go('home'); });
    $('#night').addEventListener('click', function () { App.setMode('nightdash'); });
  });

  App.on('mode', function (m) {
    clearInterval(shiftTimer);
    if (m === 'ambient') { amb.show.start(); paint(); shiftTimer = setInterval(pixelShift, 60000); }
    else amb.show.stop();
    if (m === 'night') { paint(); shiftTimer = setInterval(pixelShift, 60000); }
    App.resetIdle();
  });
  App.on('minute', paint);
})();
