// Dark pages where WebView can't do it by itself: before Android 10, and so on most older Fire TVs.
// Grew out of burnSYMBOL's userscript "Universal DarkReader Button", with the same dark grey, text and idea. This
// one looks at each element's own colors: light ones get dark and keep their tint, dark ones stay as they are.
(function () {
  if (window.__monkeyDark) return window.__monkeyDark(true);
  var root, sheet, known = {}, waiting = [], timer = 0, seen,
      // What to change, where to read it, and whether it is behind something.
      parts = {b: ['background-color', 'background-color', 1], l: ['border-color', 'border-bottom-color', 1], c: ['color', 'color'], f: ['fill', 'fill']};
  function start() {
    root = document.documentElement;
    if (sheet || !root) return;
    try { // Pages may forbid style tags, but not this.
      sheet = new CSSStyleSheet();
      document.adoptedStyleSheets = Array.from(document.adoptedStyleSheets).concat(sheet);
    } catch (e) {
      sheet = root.appendChild(document.createElement('style')).sheet;
    }
    sheet.insertRule('html{background:#161616!important;color:#e5e5e5;color-scheme:dark}');
    sheet.insertRule('[mk-now] *{transition:none!important}');
  }
  // The new color, or nothing when the old one can stay.
  function turn(color, back) {
    var c = color.match(/[\d.]+/g), a, l;
    if (!c || c[3] == 0 || !/^rgb/.test(color)) return;
    l = (Math.max(c[0], c[1], c[2]) + Math.min(c[0], c[1], c[2])) / 2;
    if (back ? l < 90 : l > 150) return;
    a = c.slice(0, 3).map(function (v) {
      return Math.round(back ? (v - l) * 0.6 + 22 + (255 - l) * 0.35 : (v - l) * 0.7 + 229 - l * 0.35);
    });
    return 'rgba(' + a + ',' + (c[3] || 1) + ')';
  }
  function work() {
    timer = 0;
    var all = new Set(), jobs = [];
    waiting.forEach(function (e) {
      all.add(e);
      e.querySelectorAll('*').forEach(all.add, all);
    });
    waiting = [];
    root.setAttribute('mk-now', '');
    all.forEach(function (e) {
      if (/^(img|video|canvas|iframe|script|style|source|br)$/i.test(e.tagName)) all.delete(e);
      else for (var p in parts) e.removeAttribute('mk-' + p);
    });
    all.forEach(function (e) {
      var s = getComputedStyle(e), svg = e.namespaceURI !== root.namespaceURI, image = s.backgroundImage;
      for (var p in parts) {
        if (svg ? p < 'c' || p > 'f' : p === 'f' || p === 'l' && s.borderBottomWidth === '0px') continue;
        var old = s.getPropertyValue(parts[p][1]), now = turn(old, parts[p][2]);
        // A light gradient would stay behind the text.
        if (p === 'b' && /^[^u]*gradient/.test(image) && turn(image.slice(image.indexOf('rgb')).split(')')[0], 1)) {
          now = '#222;background-image:none';
          old = '0';
        }
        if (now) jobs.push([e, 'mk-' + p, old.replace(/\D+/g, '-'), parts[p][0] + ':' + now.replace(/;|$/, '!important$&')]);
      }
    });
    jobs.forEach(function (j) {
      var rule = '[' + j[1] + '="' + j[2] + '"]{' + j[3] + '}';
      j[0].setAttribute(j[1], j[2]);
      if (!known[rule]) known[rule] = sheet.insertRule(rule, sheet.cssRules.length);
    });
    root.removeAttribute('mk-now');
  }
  function later(e) {
    waiting.push(e);
    if (!timer) timer = setTimeout(work, 60);
  }
  function begin() {
    var body = document.body, c;
    start();
    if (seen || !body) return;
    // A page that is dark already is left alone.
    sheet.disabled = true;
    c = [body, root].map(function (e) { return getComputedStyle(e).backgroundColor; }).filter(function (v) { return !/, 0\)/.test(v); })[0];
    if (c && !turn(c, 1)) return;
    sheet.disabled = false;
    seen = new MutationObserver(function (list) {
      list.forEach(function (m) {
        if (m.attributeName ? m.attributeName === 'class' || /color|background/.test(m.target.getAttribute('style')) : 0) later(m.target);
        m.addedNodes.forEach(function (n) { if (n.nodeType === 1) later(n); });
      });
    });
    seen.observe(body, {childList: true, subtree: true, attributes: true, attributeFilter: ['class', 'style']});
    later(body);
  }
  window.__monkeyDark = function (yes) {
    if (yes) begin();
    else {
      sheet.disabled = true;
      if (seen) seen = seen.disconnect();
    }
  };
  start();
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', begin);
  else begin();
  addEventListener('load', function () { if (seen) later(document.body); });
})();
