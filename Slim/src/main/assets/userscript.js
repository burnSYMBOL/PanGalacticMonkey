// Wrapped around every userscript. __X__ marks are filled in by UserScripts.java.
// The bridge only answers calls that carry this app's secret, which web pages never see.
(function () {
  var bridge = window.__monkeyGM;
  if (!bridge) return;
  var secret = __SECRET__, id = __ID__, name = __NAME__;
  if (__NOFRAMES__ && window.top !== window) return;
  var here = location.href;
  function any(list) { return list.some(function (r) { return new RegExp(r, 'i').test(here); }); }
  var match = __MATCH__, exclude = __EXCLUDE__;
  if (match.length && !any(match) || any(exclude)) return;

  // Taken now, before the page can replace anything.
  var ask = bridge.value.bind(bridge), send = bridge.request.bind(bridge), tell = bridge.say.bind(bridge);
  var parse = JSON.parse, text = JSON.stringify;
  var waiting = window[__CALLBACK__];
  if (!waiting) {
    var calls = {};
    waiting = function (n, reply) { var f = calls[n]; delete calls[n]; if (f) f(reply); };
    waiting.add = function (f) { var n = 'r' + Math.random().toString(36).slice(2); calls[n] = f; return n; };
    Object.defineProperty(window, __CALLBACK__, { value: waiting });
  }

  function GM_getValue(k, d) {
    var v = ask(secret, id, 'get', k, null);
    if (v === null || v === undefined) {
      try { v = localStorage.getItem('__gm_' + k); } catch (e) { v = null; } // saved by version 1
    }
    try { return v === null ? d : parse(v); } catch (e) { return d; }
  }
  function GM_setValue(k, v) {
    var old = GM_getValue(k);
    ask(secret, id, 'set', k, text(v === undefined ? null : v));
    watchers.forEach(function (w) { if (w && w[0] === k) w[1](k, old, v, false); });
  }
  // Changes made on this page. Other tabs are not told.
  var watchers = [], resources = __RESOURCES__;
  function GM_addValueChangeListener(k, f) { return watchers.push([k, f]); }
  function GM_removeValueChangeListener(n) { delete watchers[n - 1]; }
  function GM_getResourceURL(n) { return resources[n]; }
  function GM_getResourceText(n) { return resources[n] && decodeURIComponent(escape(atob(resources[n].split(',')[1]))); }
  function GM_deleteValue(k) { ask(secret, id, 'delete', k, null); }
  function GM_listValues() { return parse(ask(secret, id, 'list', null, null)); }
  function GM_addElement(parent, tag, values) {
    if (typeof parent === 'string') return GM_addElement(document.head || document.documentElement, parent, tag);
    var e = document.createElement(tag);
    for (var k in values) k in e ? e[k] = values[k] : e.setAttribute(k, values[k]);
    return parent.appendChild(e);
  }
  function GM_addStyle(css) { return GM_addElement('style', { textContent: css }); }
  function GM_xmlhttpRequest(d) {
    var binary = d.responseType === 'arraybuffer' || d.responseType === 'blob';
    var n = waiting.add(function (r) {
      if (!r.ok) {
        var f = r.timeout && d.ontimeout || d.onerror;
        if (f) f({ error: r.error, status: 0 });
      } else {
        r.readyState = 4;
        r.response = r.responseText;
        if (binary) {
          var raw = atob(r.base64), bytes = new Uint8Array(raw.length);
          for (var i = 0; i < raw.length; i++) bytes[i] = raw.charCodeAt(i);
          r.response = d.responseType === 'blob' ? new Blob([bytes]) : bytes.buffer;
        } else if (d.responseType === 'json') {
          try { r.response = parse(r.responseText); } catch (e) { r.response = null; }
        }
        r.context = d.context;
        if (d.onreadystatechange) d.onreadystatechange(r);
        if (d.onload) d.onload(r);
      }
      if (d.onloadend) d.onloadend(r);
    });
    send(secret, n, text({ method: d.method || 'GET', url: new URL(d.url, here).href, headers: d.headers || {},
      data: d.data == null ? '' : String(d.data), timeout: d.timeout || 20000, binary: binary }));
    return { abort: function () { waiting(n, { ok: false, error: 'aborted' }); } };
  }
  function GM_openInTab(u) { return window.open(u, '_blank'); }
  function GM_setClipboard(t) { tell(secret, 'copy', String(t)); }
  function GM_notification(o) { tell(secret, 'toast', String(o && o.text || o)); }
  function GM_registerMenuCommand() { return 0; }
  function GM_unregisterMenuCommand() {}
  function GM_log() { console.log.apply(console, arguments); }
  var GM_info = { script: { name: name, version: __VERSION__ }, scriptHandler: 'PanGalactic Monkey', version: '2.0' };
  // The newer names: the same functions, answering later.
  var GM = { info: GM_info };
  [GM_getValue, GM_setValue, GM_deleteValue, GM_listValues, GM_addStyle, GM_addElement, GM_openInTab, GM_setClipboard,
    GM_notification, GM_registerMenuCommand, GM_getResourceText, GM_addValueChangeListener, GM_removeValueChangeListener].forEach(function (f) {
    GM[f.name.slice(3)] = function () { var a = arguments; return new Promise(function (ok) { ok(f.apply(null, a)); }); };
  });
  GM.getResourceUrl = function (n) { return Promise.resolve(resources[n]); };
  GM.xmlHttpRequest = GM_xmlhttpRequest;

  function run() {
    try {
      (function (unsafeWindow) {
__CODE__
      }).call(window, window);
    } catch (e) {
      console.error('Userscript ' + name + ':', e);
    }
  }
  if (__AT_START__) run();
  else if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', function () { setTimeout(run, 0); });
  else setTimeout(run, 0);
})();
