// Skips the paid parts of a YouTube video once. Whoever goes back into one gets to see it.
(function () {
  var id = '', parts = [], note = null;

  function current() {
    var m = /^\/(?:shorts|embed|live)\/([\w-]{11})/.exec(location.pathname);
    return m ? m[1] : location.pathname === '/watch' ? new URLSearchParams(location.search).get('v') || '' : '';
  }

  // Only the first four of the 64 signs of the video's fingerprint are sent, which many videos share.
  function ask(v) {
    crypto.subtle.digest('SHA-256', new TextEncoder().encode(v)).then(function (d) {
      var sum = new DataView(d).getUint16(0).toString(16).padStart(4, '0'); // Gecko forbids slice() here
      return fetch('https://sponsor.ajay.app/api/skipSegments/' + sum + '?categories=%5B%22sponsor%22%5D&actionTypes=%5B%22skip%22%5D',
        { credentials: 'omit', referrerPolicy: 'no-referrer' });
    }).then(function (r) { return r.ok ? r.json() : []; }).then(function (all) {
      var mine = all.filter(function (x) { return x.videoID === v; })[0];
      if (v === id && mine) parts = mine.segments.map(function (s) { return { from: s.segment[0], to: s.segment[1] }; });
    }).catch(function () {});
  }

  function tell() {
    if (note) note.remove();
    note = document.createElement('div');
    note.textContent = 'Skipped a sponsor. Rewind to see it.';
    note.style.cssText = 'position:fixed;z-index:2147483647;left:50%;bottom:14%;transform:translateX(-50%);padding:10px 18px;border-radius:99px;'
      + 'background:rgba(0,0,0,.8);color:#fff;font:600 16px sans-serif;pointer-events:none';
    (document.fullscreenElement || document.body).appendChild(note);
    setTimeout(function (n) { n.remove(); }, 4000, note);
  }

  document.addEventListener('timeupdate', function (e) {
    var v = current(), t = e.target.currentTime;
    if (v !== id) {
      id = v;
      parts = [];
      if (v) ask(v);
    }
    if (!parts.length || document.querySelector('.ad-showing')) return;
    parts.forEach(function (p) {
      if (p.done || t < p.from || t > p.to - 1) return;
      p.done = true;
      e.target.currentTime = Math.min(p.to, (e.target.duration || p.to) - 0.1);
      tell();
    });
  }, true);
})();
