// Shows only the article of a page, in large type. Sent to a page when someone asks for it, never before.
(function () {
  if (!window.__monkey || __monkey.reader) return;
  var SKIP = /^(SCRIPT|STYLE|NOSCRIPT|TEMPLATE|NAV|ASIDE|FORM|BUTTON|INPUT|SELECT|TEXTAREA|FOOTER|IFRAME|OBJECT|EMBED|svg|SVG|CANVAS|DIALOG|VIDEO|AUDIO|LINK|META)$/;
  var KEEP = /^(H[1-6]|P|UL|OL|LI|DL|DT|DD|BLOCKQUOTE|PRE|CODE|A|IMG|FIGURE|FIGCAPTION|TABLE|THEAD|TBODY|TR|TD|TH|EM|STRONG|B|I|BR|HR|SUP|SUB)$/;
  var EXTRA = /(^|[-_ ])(comments?|sidebar|related|recommend\w*|promo\w*|share|sharing|social|newsletter|subscribe|breadcrumbs?|advert\w*|ads?|cookie\w*|toolbar|navbox|mw-editsection|reflist|references)([-_ ]|$)/i;
  var shown = null, hidden = [], place = 0, before = '';

  function extra(el) { return EXTRA.test(el.id + ' ' + (el.getAttribute('class') || '')) || el.getAttribute('aria-hidden') === 'true'; }

  // The smallest part of the page that has most of its sentences in it, links not counted.
  function article() {
    var sum = new Map(), all = 0;
    document.querySelectorAll('p,pre,blockquote').forEach(function (p) {
      var length = p.textContent.trim().length, up;
      if (length < 40 || !p.getClientRects().length) return;
      for (up = p; up && up !== document.body; up = up.parentElement) if (SKIP.test(up.tagName) || extra(up)) return;
      p.querySelectorAll('a').forEach(function (a) { length -= a.textContent.length / 2; });
      all += length;
      for (up = p.parentElement; up; up = up.parentElement) sum.set(up, (sum.get(up) || 0) + length);
    });
    if (all < 200) return null;
    var best = document.body;
    sum.forEach(function (n, el) {
      if (n >= all * 0.6 && (best.contains(el) && el !== best)) best = el;
    });
    return best;
  }

  function style(el, css) { el.style.cssText = css; return el; }

  function copy(from, to, c) {
    from.childNodes.forEach(function (n) {
      if (n.nodeType === 3) {
        if (n.data.trim() || to.lastChild) to.appendChild(document.createTextNode(n.data));
        return;
      }
      if (n.nodeType !== 1 || SKIP.test(n.tagName) || extra(n) || getComputedStyle(n).display === 'none') return;
      if (!KEEP.test(n.tagName)) {
        var block = getComputedStyle(n).display !== 'inline';
        return copy(n, block ? to.appendChild(document.createElement('div')) : to, c);
      }
      var tag = n.tagName, el = document.createElement(tag);
      if (tag === 'IMG') {
        var src = n.currentSrc || n.src || n.getAttribute('data-src');
        if (!src || n.getBoundingClientRect().width < 80) return;
        el.src = src;
        el.alt = n.alt;
        style(el, 'display:block;max-width:100%;height:auto;margin:1em auto;border-radius:6px');
      } else if (tag === 'A') {
        el.href = n.href;
        style(el, 'color:' + c.link + '!important;text-decoration:underline');
      } else if (/^H/.test(tag) && tag !== 'HR') style(el, 'font-size:1.25em;line-height:1.3;margin:1.4em 0 .5em;font-weight:700');
      else if (tag === 'BLOCKQUOTE') style(el, 'margin:1em 0;padding-left:1em;border-left:4px solid ' + c.link);
      else if (tag === 'PRE') style(el, 'white-space:pre-wrap;overflow-wrap:anywhere;font-size:.85em');
      else if (tag === 'FIGURE') style(el, 'margin:1em 0');
      else if (tag === 'FIGCAPTION') style(el, 'font-size:.8em;opacity:.75;text-align:center');
      else if (tag === 'TD' || tag === 'TH') style(el, 'padding:.3em .6em;border:1px solid ' + c.line + ';vertical-align:top');
      copy(n, el, c);
      if (el.textContent.trim() || el.querySelector('img') || /^(IMG|BR|HR)$/.test(tag)) to.appendChild(el);
    });
  }

  function close() {
    shown.remove();
    shown = null;
    hidden.forEach(function (h) { h[0].style.setProperty('display', h[1], h[2]); });
    hidden = [];
    document.body.style.cssText = before;
    scrollTo(0, place);
    return 'off';
  }

  __monkey.reader = function (light, link, touch) {
    if (shown) return close();
    var from = article();
    if (!from) return 'none';
    var c = { link: link, line: light ? '#bbb' : '#555' }, host = document.createElement('div'), root = host.attachShadow({ mode: 'closed' });
    var page = style(document.createElement('div'), 'max-width:38em;margin:0 auto;padding:1.5em 1em 40vh;overflow-wrap:break-word');
    var title = style(document.createElement('h1'), 'font-size:1.6em;line-height:1.25;margin:.4em 0 .8em');
    var head = from.querySelector('h1') || document.querySelector('h1');
    if (!head) head = Array.prototype.filter.call(from.querySelectorAll('h2'), function (h) { return h.textContent.trim() && document.title.indexOf(h.textContent.trim()) === 0; })[0];
    title.textContent = (head && head.textContent.trim()) || document.title;
    var hint = style(document.createElement('div'), 'font-size:.7em;opacity:.7');
    hint.textContent = location.hostname.replace(/^www\./, '') + ' \u00B7 Press Back for the whole page';
    page.append(hint, title);
    copy(from, page, c);
    // The title is there already.
    page.querySelectorAll('h1,h2').forEach(function (h) { if (h !== title && h.textContent.trim() === title.textContent) h.remove(); });
    root.appendChild(page);
    style(host, 'all:initial;display:block;min-height:100vh;font:' + (touch ? 19 : 24) + 'px/1.6 Georgia,serif;'
      // !important, or Dark Reader changes one of the two and nobody can read it.
      + (light ? 'background:#fbfaf5!important;color:#222!important' : 'background:#16171a!important;color:#ddd!important'));
    place = scrollY;
    before = document.body.style.cssText;
    Array.prototype.forEach.call(document.body.children, function (el) {
      hidden.push([el, el.style.getPropertyValue('display'), el.style.getPropertyPriority('display')]);
      el.style.setProperty('display', 'none', 'important');
    });
    ['margin:0', 'padding:0', 'max-width:none', 'width:auto', 'height:auto', 'overflow:visible', 'position:static', 'display:block'].forEach(function (s) {
      s = s.split(':');
      document.body.style.setProperty(s[0], s[1], 'important');
    });
    document.body.appendChild(shown = host);
    scrollTo(0, 0);
    return 'on';
  };
})();
