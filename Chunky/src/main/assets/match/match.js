// Counts the frames a second of a full-screen video, so that the app can give the TV a refresh rate that fits.
// 24 frames a second don't divide evenly into 60, which looks choppy even when none are dropped.
(function () {
  'use strict';
  var WAIT = 4000, now = null, from = null, told = false;

  function fills(v) {
    var f = document.fullscreenElement, n = v;
    while (f && n && n !== f) n = n.parentNode || n.host;
    return !!f && !!n && v.clientWidth * 2 > innerWidth;
  }

  function tick(v) {
    if (told || v.paused || v.seeking || v.playbackRate !== 1 || !fills(v)) return void (from = null);
    var total = v.getVideoPlaybackQuality().totalVideoFrames, at = v.currentTime, t = performance.now();
    if (now !== v || !from || total < from.total) {
      now = v;
      from = { t: t, at: at, total: total };
      return;
    }
    if (t - from.t < WAIT) return;
    var seconds = at - from.at, fps = (total - from.total) / seconds;
    // A video that stopped to load, or was moved, is counted again.
    if (Math.abs(seconds * 1000 / (t - from.t) - 1) > 0.05) return void (from = null);
    told = true;
    tell(fps);
  }

  function tell(fps) { document.dispatchEvent(new CustomEvent('monkey-rate', { detail: fps })); }

  // The app itself goes back to the TV's normal rate at the end of full screen. The next time is counted afresh.
  document.addEventListener('fullscreenchange', function () {
    told = false;
    from = null;
  });

  // Players inside a shadow tree keep their events to themselves, so those are listened to where they are.
  var heard = new WeakSet();
  function listen(to) {
    if (heard.has(to)) return;
    heard.add(to);
    to.addEventListener('timeupdate', function (e) { if (e.target.localName === 'video') tick(e.target); }, true);
  }
  function also(owner, name, after) {
    owner[name] = new Proxy(owner[name], {
      apply: function (f, self, args) {
        var out = Reflect.apply(f, self, args);
        try { after(self, out); } catch (e) { }
        return out;
      }
    });
  }
  listen(document);
  also(Element.prototype, 'attachShadow', function (host, root) { listen(root); });
  also(HTMLMediaElement.prototype, 'play', function (video) { listen(video); });
})();
