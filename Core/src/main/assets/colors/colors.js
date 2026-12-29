// Puts right the colors of videos on Fire TVs that show them blue. Both editions use this same file.
// A Fire TV update of December 2026 makes the graphics chip swap a video's two color channels (Cb and Cr).
// Swapping them again is a plain sum on red, green and blue, which the graphics chip does as an SVG filter.
(function () {
  if (window.__monkeyColors) return;
  window.__monkeyColors = true;
  var ID = 'monkey-video-colors', SVG = 'http://www.w3.org/2000/svg';

  function matrix() {
    var kr = 0.2126, kb = 0.0722, kg = 1 - kr - kb, y = [kr, kg, kb]; // BT.709
    var cb = [-kr, -kg, 1 - kb].map(function (n) { return n / (2 - 2 * kb); });
    var cr = [1 - kr, -kg, -kb].map(function (n) { return n / (2 - 2 * kr); });
    var row = function (a, b) { return y.map(function (n, i) { return (n + a * cb[i] + b * cr[i]).toFixed(5); }).join(' ') + ' 0 0 '; };
    // The usual sums, with cb where cr belongs and the other way round.
    return row(2 - 2 * kr, 0) + row(-2 * kr * (1 - kr) / kg, -2 * kb * (1 - kb) / kg) + row(0, 2 - 2 * kb) + '0 0 0 1 0';
  }

  // The filter has to be in the same document or shadow tree as its video.
  function addFilter(root) {
    if (root.getElementById(ID)) return;
    var svg = document.createElementNS(SVG, 'svg'), filter = document.createElementNS(SVG, 'filter');
    var sum = document.createElementNS(SVG, 'feColorMatrix');
    svg.setAttribute('width', 0);
    svg.setAttribute('height', 0);
    svg.setAttribute('aria-hidden', 'true');
    svg.style.setProperty('position', 'absolute', 'important');
    filter.id = ID;
    filter.setAttribute('x', '0%');
    filter.setAttribute('y', '0%');
    filter.setAttribute('width', '100%');
    filter.setAttribute('height', '100%');
    filter.setAttribute('color-interpolation-filters', 'sRGB');
    sum.setAttribute('type', 'matrix');
    sum.setAttribute('values', matrix());
    filter.appendChild(sum);
    svg.appendChild(filter);
    (root.documentElement || root).appendChild(svg);
  }

  function fix(v) {
    // A poster is a normal picture, and right as it is.
    var frame = v.readyState > 1 && (!v.poster || !v.paused || v.currentTime > 0), root = v.getRootNode();
    if (!frame) {
      if (v.style.filter.indexOf(ID) >= 0) v.style.removeProperty('filter');
    } else if (recolored(v)) {
      v.style.removeProperty('filter');
    } else if (root.getElementById) {
      addFilter(root);
      if (v.style.filter.indexOf(ID) < 0) v.style.setProperty('filter', 'url("#' + ID + '")', 'important');
    }
  }

  // In full screen Android can recolor the whole picture, which leaves the video its speed. The app is asked for that
  // (by ask.js, in Chunky only), and until it says yes the filter stays.
  var full = null, done = false;

  function fills(v) {
    var f = document.fullscreenElement, n = v;
    while (f && n && n !== f) n = n.parentNode || n.host;
    return !!f && !!n && v.clientWidth * 2 > innerWidth;
  }

  function ask(on) { document.dispatchEvent(new CustomEvent('monkey-recolor', { detail: on })); }

  function recolored(v) {
    if (fills(v)) {
      if (!full) {
        full = v;
        ask(true);
      }
    } else if (full === v) giveUp();
    return done && fills(v);
  }

  function giveUp() {
    full = null;
    done = false;
    ask(false);
  }

  document.addEventListener('monkey-recolored', function (e) {
    done = !!full && e.detail === true;
    if (done) fix(full);
  });
  document.addEventListener('fullscreenchange', function () {
    if (!full) return;
    var v = full;
    if (!fills(v)) giveUp();
    fix(v);
  });

  // Only a video's own events lead here. The page is never searched, so this costs nothing while a video plays.
  // timeupdate comes a few times a second from a playing video, and catches one that began before this script.
  var EVENTS = ['loadeddata', 'playing', 'seeked', 'emptied', 'timeupdate'], heard = new WeakSet();
  function onEvent(e) { if (e.target.localName === 'video') fix(e.target); }
  function listen(to) {
    if (heard.has(to)) return;
    heard.add(to);
    EVENTS.forEach(function (name) { to.addEventListener(name, onEvent, true); });
  }
  listen(document);

  // Events from players inside a shadow tree never reach the document, so those are listened to where they are.
  // This needs the page's own functions: the script has to run in the page's world.
  function also(owner, name, after) {
    if (!owner || typeof owner[name] !== 'function') return;
    owner[name] = new Proxy(owner[name], {
      apply: function (f, self, args) {
        var out = Reflect.apply(f, self, args);
        try { after(self, out); } catch (e) { }
        return out;
      }
    });
  }
  also(Element.prototype, 'attachShadow', function (host, root) { listen(root); });
  also(HTMLMediaElement.prototype, 'play', function (video) { listen(video); });
})();
