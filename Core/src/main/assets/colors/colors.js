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
    } else if (root.getElementById) {
      addFilter(root);
      if (v.style.filter.indexOf(ID) < 0) v.style.setProperty('filter', 'url("#' + ID + '")', 'important');
    }
  }

  // Done in the moments the page has to spare, or a long page would make its video hitch.
  var todo = [], at = 0, waiting = false;
  function look(idle) {
    while (todo.length) {
      var all = todo[0];
      for (; at < all.length; at++) {
        if (at % 50 === 49 && idle.timeRemaining() < 2) {
          at++;
          check(all[at - 1]);
          return requestIdleCallback(look);
        }
        check(all[at]);
      }
      todo.shift();
      at = 0;
    }
    waiting = false;
  }

  function check(e) {
    if (e.localName === 'video') return fix(e);
    var inside = e.openOrClosedShadowRoot || e.shadowRoot;
    if (inside) todo.push(inside.querySelectorAll('*'));
  }

  ['loadeddata', 'playing', 'seeked', 'emptied'].forEach(function (name) {
    document.addEventListener(name, function (e) { if (e.target.localName === 'video') fix(e.target); }, true);
  });
  // Events from players inside a shadow tree never reach the document.
  setInterval(function () {
    if (document.hidden || waiting) return;
    waiting = true;
    todo = [document.querySelectorAll('*')];
    at = 0;
    requestIdleCallback(look);
  }, 2000);
})();
