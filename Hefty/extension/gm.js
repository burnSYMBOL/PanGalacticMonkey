function (script, run) {
  // Around every userscript. What it needs is taken now, before the page can replace anything.
  var here = location.href, any = function (l) { return l.some(function (r) { return new RegExp(r, 'i').test(here); }); };
  if (script.match.length && !any(script.match) || any(script.exclude)) return;
  var parse = JSON.parse, text = JSON.stringify, doc = document, Event_ = CustomEvent;
  var hear = doc.addEventListener.bind(doc), tell = doc.dispatchEvent.bind(doc), detail = Function.prototype.call.bind(Object.getOwnPropertyDescriptor(Event_.prototype, 'detail').get), waiting = {}, count = 0, early = [];
  var send = script.channel ? function (m, then) {
    var n = ++count;
    if (then) waiting[n] = then;
    var all = text({ n: n, m: m });
    // The helper beside this one may start a little later.
    if (early) early.push(all); else tell(new Event_(script.channel + 'a', { detail: all }));
  } : function (m, then) { m.id = script.id; chrome.runtime.sendMessage(m).then(then || function () {}, function (e) { if (then) then({ error: String(e) }); }); };
  if (script.channel) {
    hear(script.channel + 'b', function (e) {
      var d = parse(detail(e)), f = waiting[d.n], held = early;
      if (d.ready && held) {
        early = null;
        held.forEach(function (x) { tell(new Event_(script.channel + 'a', { detail: x })); });
      }
      delete waiting[d.n];
      if (f) f(d.r);
    });
    tell(new Event_(script.channel + 'a', { detail: '{"hello":1}' }));
  }

  var values = script.values, watchers = [], gm = {};
  function has(k) { return Object.prototype.hasOwnProperty.call(values, k); }
  gm.GM_getValue = function (k, d) { try { return has(k) ? parse(values[k]) : d; } catch (e) { return d; } };
  gm.GM_setValue = function (k, v) {
    var old = gm.GM_getValue(k);
    v = v === undefined ? null : v;
    values[k] = text(v);
    send({ what: 'value', key: k, value: values[k] });
    watchers.forEach(function (w) { if (w && w[0] === k) w[1](k, old, v, false); });
  };
  gm.GM_deleteValue = function (k) { delete values[k]; send({ what: 'value', key: k }); };
  gm.GM_listValues = function () { return Object.keys(values); };
  gm.GM_addValueChangeListener = function (k, f) { return watchers.push([k, f]); };
  gm.GM_removeValueChangeListener = function (n) { delete watchers[n - 1]; };
  gm.GM_getResourceURL = function (n) { return script.resources[n]; };
  gm.GM_getResourceText = function (n) { return script.resources[n] && decodeURIComponent(escape(atob(script.resources[n].split(',')[1]))); };
  gm.GM_addElement = function (parent, tag, more) {
    if (typeof parent === 'string') return gm.GM_addElement(doc.head || doc.documentElement, parent, tag);
    var e = doc.createElement(tag);
    for (var k in more) k in e ? e[k] = more[k] : e.setAttribute(k, more[k]);
    return parent.appendChild(e);
  };
  gm.GM_addStyle = function (css) { return gm.GM_addElement('style', { textContent: css }); };
  gm.GM_openInTab = function (u, o) { send({ what: 'tab', url: new URL(u, here).href, behind: o === true || !!o && o.active === false }); return { closed: false, close: function () {} }; };
  gm.GM_setClipboard = function (t) { navigator.clipboard.writeText(String(t)).catch(function () {}); };
  gm.GM_log = console.log.bind(console);
  // Its commands stand in the menu of this extension. A press there comes back as an event whose name only this script knows.
  var commands = {}, last = 0, pressed = '';
  gm.GM_registerMenuCommand = function (name, f, o) {
    if (!script.menu) return 0;
    if (!pressed) hear(pressed = 'm' + Math.random() + Math.random(), function (e) { var c = commands[detail(e)]; if (c) c(new MouseEvent('click')); });
    var id = o && typeof o === 'object' && o.id != null ? o.id : ++last;
    commands[id] = f;
    send({ what: 'command', key: String(id), name: String(name), event: pressed });
    return id;
  };
  gm.GM_unregisterMenuCommand = function (id) { if (commands[id]) { delete commands[id]; send({ what: 'command', key: String(id) }); } };
  gm.GM_notification = function (o) {
    var b = doc.createElement('div');
    b.style.cssText = 'all:initial;position:fixed;z-index:2147483647;left:50%;bottom:32px;transform:translateX(-50%);max-width:80vw;padding:12px 20px;border-radius:14px;background:#1f1147;color:#fff;font:500 18px system-ui';
    b.textContent = o && o.text || o;
    doc.documentElement.appendChild(b);
    setTimeout(function () { b.remove(); }, 4000);
  };
  gm.GM_xmlhttpRequest = function (d) {
    var over = false;
    function done(r) {
      if (over) return;
      over = true;
      if (r.error) {
        var f = r.timeout && d.ontimeout || d.onerror;
        if (f) f({ error: r.error, status: 0, readyState: 4 });
      } else {
        var raw = atob(r.base64), bytes = new Uint8Array(raw.length);
        for (var i = 0; i < raw.length; i++) bytes[i] = raw.charCodeAt(i);
        delete r.base64;
        r.readyState = 4;
        r.context = d.context;
        if (d.responseType === 'arraybuffer') r.response = bytes.buffer;
        else if (d.responseType === 'blob') r.response = new Blob([bytes], { type: r.type });
        else {
          var set = /charset=["']?([\w-]+)/i.exec(d.overrideMimeType || r.type);
          try { r.responseText = new TextDecoder(set ? set[1] : 'utf-8').decode(bytes); } catch (e) { r.responseText = new TextDecoder().decode(bytes); }
          r.response = r.responseText;
          if (d.responseType === 'json') try { r.response = parse(r.responseText); } catch (e) { r.response = null; }
          if (d.responseType === 'document') r.response = new DOMParser().parseFromString(r.responseText, 'text/html');
        }
        if (d.onreadystatechange) d.onreadystatechange(r);
        if (d.onload) d.onload(r);
      }
      if (d.onloadend) d.onloadend(r);
    }
    var data = d.data;
    if (data instanceof URLSearchParams) data = String(data);
    if (data instanceof FormData) data = String(new URLSearchParams(data));
    send({ what: 'request', details: { url: new URL(d.url, here).href, method: d.method, headers: Object.assign({}, d.headers), timeout: d.timeout, anonymous: d.anonymous,
      data: data == null ? undefined : String(data) } }, done);
    return { abort: function () { if (!over) { over = true; if (d.onabort) d.onabort({ status: 0 }); } } };
  };

  var info = { script: { name: script.name, version: script.version, description: script.about }, scriptHandler: 'Hefty Monkey', version: '3.6' };
  var GM = { info: info };
  Object.keys(gm).forEach(function (k) {
    GM[k.slice(3)] = function () { var a = arguments; return new Promise(function (ok) { ok(gm[k].apply(null, a)); }); };
  });
  GM.getResourceUrl = GM.getResourceURL;
  GM.xmlHttpRequest = function (d) {
    return new Promise(function (ok, no) {
      var loaded = d.onload, failed = d.onerror;
      gm.GM_xmlhttpRequest(Object.assign({}, d, { onload: function (r) { if (loaded) loaded(r); ok(r); }, onerror: function (r) { if (failed) failed(r); no(r); } }));
    });
  };
  function start() { try { run(GM, info, window, gm); } catch (e) { console.error('Userscript ' + script.name + ':', e); } }
  // One that is among the page's own scripts is here before them, and waits for its time.
  if (!script.channel || script.at === 'document_start' || doc.readyState === 'complete') start();
  else if (script.at === 'document_end' && doc.readyState === 'interactive') start();
  else if (script.at === 'document_end') hear('DOMContentLoaded', start);
  else addEventListener('load', function () { setTimeout(start, 0); });
}
