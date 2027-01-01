// Shows how many frames of a playing video reach the screen each second, and how many the browser had to drop.
// Works from the video's own events, and only while the switch in the menu is on.
(function () {
  'use strict';
  var box = null, now = null, from = null;

  function tick(v) {
    if (v.paused || v.clientWidth * 3 < innerWidth) return;
    var q = v.getVideoPlaybackQuality(), t = performance.now();
    if (now !== v || q.totalVideoFrames < from.total || t - from.t > 5000) {
      now = v;
      from = { t: t, total: q.totalVideoFrames, lost: q.droppedVideoFrames };
      return;
    }
    if (t - from.t < 1000) return;
    var total = q.totalVideoFrames - from.total, lost = q.droppedVideoFrames - from.lost;
    show(((total - lost) * 1000 / (t - from.t)).toFixed(1) + ' fps  |  ' + lost + ' of ' + total + ' dropped  |  '
        + q.droppedVideoFrames + ' dropped in all  |  ' + v.videoWidth + 'x' + v.videoHeight);
    from = { t: t, total: q.totalVideoFrames, lost: q.droppedVideoFrames };
  }

  // A popover is drawn above everything, even a video that is itself full screen.
  function show(text) {
    if (!box || !box.isConnected) {
      box = document.createElement('div');
      box.popover = 'manual';
      box.style.cssText = 'all:initial;position:fixed;inset:16px auto auto 16px;padding:6px 10px;border:0;margin:0;'
          + 'background:#000;color:#6FCF87;font:16px monospace;pointer-events:none';
      (document.body || document.documentElement).appendChild(box);
      box.showPopover();
    }
    box.textContent = text;
  }

  document.addEventListener('fullscreenchange', function () {
    if (!box || !box.isConnected) return;
    box.hidePopover(); // shown again, it goes on top of what is now full screen
    box.showPopover();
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
