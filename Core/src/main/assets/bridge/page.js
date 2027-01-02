// The small helper that runs inside pages. Both editions use this same file.
// Every function returns a string. Positions are fractions of the visible page (0 to 1).
(function () {
  if (window.__monkey) return;
  var LINKS = 'a[href],button,input:not([type=hidden]),textarea,select,summary,video,audio[controls],' +
    '[role=button],[role=link],[role=tab],[role=menuitem],[role=option],[role=checkbox],[role=switch],' +
    '[onclick],[tabindex]:not([tabindex="-1"]),[contenteditable=""],[contenteditable=true]';
  var sheet, filled, held, current = null, oldOutline = '', oldOffset = '', lastMove = 0, accent = '#6FCF87';

  function view() {
    var v = window.visualViewport;
    return v ? { x: v.offsetLeft, y: v.offsetTop, w: v.width, h: v.height }
             : { x: 0, y: 0, w: innerWidth, h: innerHeight };
  }

  // Engines before CSS zoom was standardised report unzoomed rectangles.
  function zoomFix() {
    var root = document.documentElement;
    if ('currentCSSZoom' in root) return 1;
    return parseFloat(root.style.zoom) || 1;
  }

  function rect(el, z) {
    var r = el.getBoundingClientRect();
    return z === 1 ? r : { left: r.left * z, top: r.top * z, right: r.right * z, bottom: r.bottom * z,
                           width: r.width * z, height: r.height * z };
  }

  function mark(el) {
    if (current === el) return;
    if (current) {
      current.style.outline = oldOutline;
      current.style.outlineOffset = oldOffset;
    }
    current = el;
    if (!el) return;
    oldOutline = el.style.outline;
    oldOffset = el.style.outlineOffset;
    el.style.setProperty('outline', '3px solid ' + accent, 'important');
    el.style.setProperty('outline-offset', '2px', 'important');
    if (!isEditable(el)) try { el.focus({ preventScroll: true }); } catch (e) {}
  }

  function isEditable(el) {
    return el.isContentEditable || el.tagName === 'TEXTAREA' ||
      (el.tagName === 'INPUT' && !/^(button|submit|reset|checkbox|radio|file|image|range|color)$/i.test(el.type));
  }

  // True when the middle of the element is really what the user would hit.
  function reachable(el, r, v) {
    var x = Math.min(Math.max((r.left + r.right) / 2, 1), v.w - 1);
    var y = Math.min(Math.max((r.top + r.bottom) / 2, 1), v.h - 1);
    var hit = document.elementFromPoint(x, y);
    return !hit || hit === el || el.contains(hit) || hit.contains(el) || (hit.shadowRoot && hit.contains(el));
  }

  // The element that would scroll in this direction, starting from el.
  function scroller(el, down) {
    for (; el && el !== document.body && el !== document.documentElement; el = el.parentElement) {
      if (el.scrollHeight > el.clientHeight + 1) {
        var room = down ? el.scrollTop + el.clientHeight < el.scrollHeight - 1 : el.scrollTop > 0;
        if (room && /(auto|scroll|overlay)/.test(getComputedStyle(el).overflowY)) return el;
      }
    }
    var root = document.scrollingElement || document.documentElement;
    var free = down ? root.scrollTop + innerHeight < root.scrollHeight - 1 : root.scrollTop > 0;
    return free ? root : null;
  }

  function move(dir, color) {
    if (color) accent = color;
    // While a key is held, gliding would never catch up with the highlight.
    var now = Date.now(), glide = now - lastMove < 250 ? 'instant' : 'smooth';
    lastMove = now;
    var v = view(), z = zoomFix(), vertical = dir === 'up' || dir === 'down', forward = dir === 'down' || dir === 'right';
    var from = null;
    if (current && current.isConnected) {
      from = rect(current, z);
      // A little outside is normal while a smooth scroll is still bringing it into view.
      if (from.bottom < -v.h / 2 || from.top > v.h * 1.5 || (!from.width && !from.height)) from = null;
    }
    // Nothing selected yet: start in the corner where reading starts.
    if (!from) from = dir === 'up' ? { left: 0, right: 0, top: v.h, bottom: v.h }
                                   : { left: 0, right: 0, top: 0, bottom: 0 };
    var reach = vertical ? v.h * 0.5 : 0, found = [];
    var all = document.querySelectorAll(LINKS);
    for (var i = 0; i < all.length; i++) {
      var el = all[i];
      if (el === current) continue;
      var r = rect(el, z);
      if (r.width < 2 || r.height < 2 || r.bottom <= -reach || r.top >= v.h + reach || r.right <= 0 || r.left >= v.w) continue;
      var gap, side;
      if (vertical) {
        gap = forward ? r.top - from.bottom : from.top - r.bottom;
        side = Math.max(0, r.left - from.right, from.left - r.right);
        if (gap < -Math.min(r.height, from.bottom - from.top) / 2) continue;
        if (forward ? r.bottom <= from.bottom : r.top >= from.top) continue;
      } else {
        gap = forward ? r.left - from.right : from.left - r.right;
        side = Math.max(0, r.top - from.bottom, from.top - r.bottom);
        if (gap < -Math.min(r.width, from.right - from.left) / 2 || side > Math.max(24, (from.bottom - from.top) / 2)) continue;
        if (forward ? r.right <= from.right : r.left >= from.left) continue;
      }
      var off = vertical ? Math.abs((r.left + r.right) - (from.left + from.right)) / 2
                         : Math.abs((r.top + r.bottom) - (from.top + from.bottom)) / 2;
      found.push({ el: el, r: r, score: Math.max(0, gap) + side * 3 + off * 0.15 });
    }
    found.sort(function (a, b) { return a.score - b.score; });
    for (var n = 0; n < found.length && n < 8; n++) {
      var c = found[n];
      if (current && (c.el.contains(current) || current.contains(c.el))) continue;
      var visible = c.r.top >= 0 && c.r.bottom <= v.h;
      if (visible && !reachable(c.el, c.r, v)) continue;
      if (getComputedStyle(c.el).visibility === 'hidden') continue;
      mark(c.el);
      if (c.r.top < 70 || c.r.bottom > v.h - 60) c.el.scrollIntoView({ block: 'center', behavior: glide });
      return 'ok';
    }
    if (!vertical) return 'edge';
    var s = scroller(current && current.isConnected ? current : document.elementFromPoint(v.w / 2, v.h / 2), forward);
    if (!s) return forward ? 'bottom' : 'top';
    s.scrollBy({ top: (forward ? 1 : -1) * v.h * 0.5, behavior: glide });
    return 'scroll';
  }

  // YouTube's phone site only shows its buttons when a mouse moves, and a remote is no mouse.
  if (location.hostname === 'm.youtube.com') addEventListener('click', function (e) {
    if (e.isTrusted) setTimeout(function () {
      e.target.dispatchEvent(new PointerEvent('pointermove', { bubbles: true, composed: true, pointerType: 'mouse', clientX: e.clientX, clientY: e.clientY }));
    }, 400);
  }, true);

  window.__monkey = {
    move: move,
    start: function (color) {
      if (!current || !current.isConnected) move('down', color);
      return 'ok';
    },
    clear: function () { mark(null); return 'ok'; },
    // Where to press for the highlighted element, or 'done' if it had to be clicked from here.
    point: function () {
      if (!current || !current.isConnected) return '';
      var v = view(), r = rect(current, zoomFix());
      var x = (Math.max(r.left, 0) + Math.min(r.right, v.w)) / 2, y = (Math.max(r.top, 0) + Math.min(r.bottom, v.h)) / 2;
      var hit = x > 0 && y > 0 && x < v.w && y < v.h ? document.elementFromPoint(x, y) : null;
      if (hit && (hit === current || current.contains(hit))) return (x - v.x) / v.w + ',' + (y - v.y) / v.h;
      current.focus(); current.click();
      return 'done';
    },
    canUp: function (fx, fy, finger) {
      var v = view(), el = document.elementFromPoint(v.x + fx * v.w, v.y + fy * v.h);
      // Maps, games and sites with their own answer to a finger that pulls down.
      for (var n = finger && el; n; n = n.parentElement) {
        var s = getComputedStyle(n);
        if (n.tagName === 'CANVAS' || /none|pan-x/.test(s.touchAction) || s.overscrollBehaviorY !== 'auto') return 'yes';
      }
      if (scroller(el, false)) return 'yes';
      return el && el.tagName === 'IFRAME' ? 'frame' : 'no';
    },
    zoom: function (f) {
      document.documentElement.style.zoom = f === 1 ? '' : f;
      return 'ok';
    },
    // Text that was typed on a phone. It comes percent-encoded, and replaces what is in the box.
    type: function (encoded) {
      var text = decodeURIComponent(encoded), doc = document, el = doc.activeElement;
      while (el && (el.shadowRoot || el.tagName === 'IFRAME')) {
        var inner = el.shadowRoot;
        if (!inner) {
          try { inner = el.contentDocument; } catch (e) {}
          if (!inner) return 'frame';
          doc = inner;
        }
        if (!inner.activeElement) break;
        el = inner.activeElement;
      }
      if (!el || !isEditable(el)) el = current && current.isConnected && isEditable(current) ? current : null;
      if (!el || el.readOnly || el.disabled) return 'none';
      el.focus({ preventScroll: true });
      if (el.isContentEditable) {
        doc.getSelection().selectAllChildren(el);
        doc.execCommand(text ? 'insertText' : 'delete', false, text);
        return 'ok';
      }
      // The prototype's own setter, because some sites replace the one on the element.
      var kind = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement : HTMLInputElement;
      Object.getOwnPropertyDescriptor(kind.prototype, 'value').set.call(el, text);
      el.dispatchEvent(new InputEvent('input', { bubbles: true, composed: true, inputType: 'insertText', data: text }));
      el.dispatchEvent(new Event('change', { bubbles: true }));
      return 'ok';
    },
    // What is under a point: background pictures, lazy images and videos that the engine misses.
    at: function (fx, fy) {
      var v = view(), out = {}, el = document.elementFromPoint(v.x + fx * v.w, v.y + fy * v.h);
      for (var i = 0; el && i < 6; i++, el = el.parentElement) {
        if (!out.media) {
          var src = '';
          if (el.tagName === 'IMG') src = el.currentSrc || el.src || el.getAttribute('data-src');
          else if (el.tagName === 'VIDEO' || el.tagName === 'AUDIO') {
            src = el.currentSrc || el.src;
            if (el.tagName === 'VIDEO') {
              out.video = 1;
              held = el;
            }
          }
          else {
            var bg = /url\(["']?(http.*?)["']?\)/.exec(getComputedStyle(el).backgroundImage);
            if (bg) src = bg[1];
          }
          if (src && /^http/.test(src)) out.media = src;
        }
        if (!out.link && el.tagName === 'A' && /^http/.test(el.href)) {
          out.link = el.href;
          out.text = (el.innerText || '').trim().slice(0, 120);
        }
      }
      return JSON.stringify(out);
    },
    // Makes a video as large as the window without the engine's own full screen: the one under a
    // point, the one a menu was opened for, or the one that is full screen now. The next call undoes it. Videos that can be
    // saved keep their menu, and links keep theirs. A press counts when it is on the engine's own
    // full-screen button, the second from the right: on some TVs what that does is black.
    fill: function (fx, fy, press) {
      var v = view(), all = fy ? document.elementsFromPoint(fx * v.w, fy * v.h) : [fx ? held : document.fullscreenElement], el = filled;
      if (el && fx) return 'no'; // OK let go just as the video became large
      if (el) filled = 0;
      else {
        el = all.find(function (e) { return e && e.tagName === 'VIDEO' && !(fy && (/^http/.test(e.currentSrc) || all[0].closest('a'))); });
        if (press) {
          el = all[0];
          var r = el && el.controls && el.tagName === 'VIDEO' ? el.getBoundingClientRect() : 0, x = r.right - fx * v.w, y = r.bottom - fy * v.h;
          if (!(x > 48 && x < 98 && y > 28 && y < 72)) el = 0;
        }
        if (!el) return 'no';
        filled = el;
      }
      if (!sheet) {
        document.adoptedStyleSheets = document.adoptedStyleSheets.concat(sheet = new CSSStyleSheet());
        sheet.replaceSync('[monkey]{transform:none!important;filter:none!important;contain:none!important;will-change:auto!important;z-index:2147483647!important}' +
          'video[monkey]{all:initial!important;position:fixed!important;inset:0!important;width:100%!important;height:100%!important;object-fit:contain!important;background:#000!important;z-index:2147483647!important}');
      }
      for (v = el; v; v = v.parentElement) v.toggleAttribute('monkey', !!filled);
      return 'on';
    },
    // Remote media keys while a video is full screen.
    media: function (cmd) {
      var all = Array.prototype.slice.call(document.querySelectorAll('video'));
      var full = filled || document.fullscreenElement;
      var el = all.filter(function (m) { return full && (full === m || full.contains(m)); })[0] ||
               all.filter(function (m) { return !m.paused; })[0] || all[0];
      if (!el) return 'none';
      if (cmd === 'toggle') { if (el.paused) el.play(); else el.pause(); }
      else el.currentTime = Math.max(0, el.currentTime + cmd);
      return 'ok';
    }
  };
})();
