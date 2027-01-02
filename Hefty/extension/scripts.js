// Userscripts: reading, installing and running them. The browser's own userScripts runs them; gm.js around each gives it the
// GM functions. Values are put into the wrapper, because scripts expect them at once, and it is made anew when they change.
const Scripts = (() => {
  const KEY = 'us:', VALUES = 'uv:';
  const all = async () => Object.values(await chrome.storage.local.get((await chrome.storage.local.getKeys()).filter(k => k.startsWith(KEY)))).sort((a, b) => a.name.localeCompare(b.name));

  const escape = s => s.replace(/[\\^$.|?+()[\]{}/]/g, '\\$&').replace(/\*/g, '.*');
  const glob = p => p.length > 2 && p[0] === '/' && p.endsWith('/') ? p.slice(1, -1) : `^${escape(p)}$`;
  function pattern(p) {
    if (p === '<all_urls>' || p === '*') return '^https?://';
    const m = /^(\*|https?|file):\/\/([^/]*)(\/.*)?$/.exec(p);
    if (!m) return glob(p);
    const host = m[2] === '*' ? '[^/]*' : m[2].startsWith('*.') ? '([^/]*\\.)?' + escape(m[2].slice(2)) : escape(m[2]);
    return `^${m[1] === '*' ? 'https?' : m[1]}://${host}${m[2].includes(':') ? '' : '(:\\d+)?'}${escape(m[3] || '/')}$`;
  }

  function parse(code, url = '') {
    const s = { name: decodeURIComponent(url.split(/[?#]/)[0].split('/').pop() || 'Userscript'), version: '', about: '', by: '', url, code, on: true, plain: [], match: [], exclude: [], require: [],
      resource: {}, grant: [], at: 'document_idle', frames: true };
    const head = /\/\/\s*==UserScript==([\s\S]*?)\/\/\s*==\/UserScript==/.exec(code);
    if (!head) return null;
    for (const [, k, v] of head[1].matchAll(/^\s*\/\/\s*@([\w:-]+)[ \t]*(.*?)\s*$/gm)) {
      if (k === 'noframes') s.frames = false;
      if (!v) continue;
      if (k === 'name') s.name = v;
      else if (k === 'version') s.version = v;
      else if (k === 'description') s.about = v;
      else if (k === 'author') s.by = v;
      else if (k === 'match') { s.match.push(pattern(v)); s.plain.push(v); }
      else if (k === 'include') { s.match.push(glob(v)); s.plain.push(v); }
      else if (k === 'exclude') s.exclude.push(glob(v));
      else if (k === 'exclude-match') s.exclude.push(pattern(v));
      else if (k === 'require') s.require.push(v);
      else if (k === 'grant') s.grant.push(v);
      else if (k === 'run-at') s.at = v === 'document-start' || v === 'document-body' ? 'document_start' : v === 'document-end' ? 'document_end' : 'document_idle';
      else if (k === 'resource') { const [n, from] = v.split(/\s+/); if (from) s.resource[n] = from; }
    }
    return s;
  }

  const text = async u => {
    const r = await fetch(u);
    if (!r.ok) throw new Error(`${new URL(u).hostname} answered ${r.status}`);
    return r.text();
  };
  const base64 = b => { let s = ''; for (let i = 0; i < b.length; i += 32768) s += String.fromCharCode(...b.subarray(i, i + 32768)); return btoa(s); };

  /** Fetches what it needs, then saves it. One with the same name is replaced and keeps its values. Gives back what is missing. */
  async function install(s) {
    const missing = [], got = {};
    const libraries = await Promise.all(s.require.map(u => text(new URL(u, s.url || undefined)).catch(() => (missing.push(u), ''))));
    await Promise.all(Object.entries(s.resource).map(async ([n, u]) => {
      try {
        const r = await fetch(new URL(u, s.url || undefined));
        if (!r.ok) throw 0;
        got[n] = `data:${r.headers.get('content-type') || 'text/plain'};base64,` + base64(new Uint8Array(await r.arrayBuffer()));
      } catch (e) { missing.push(u); }
    }));
    const old = (await all()).find(o => o.name === s.name), id = old ? old.id : crypto.randomUUID();
    await chrome.storage.local.set({ [KEY + id]: { ...s, id, libraries: libraries.join('\n;\n'), resource: got, on: old ? old.on : s.on } });
    return missing;
  }

  // ---- running ----

  const GOOD = /^(\*|https?):\/\/(\*|(\*\.)?[^/*:\s]+)(:\d+)?\/\S*$/;
  let wrapper, bridge;
  const can = () => { try { chrome.userScripts.getScripts(); return true; } catch (e) { return false; } };

  /** Scripts that want the page's own variables run among the page's scripts, with a helper beside them that may ask the browser. */
  async function entries(s) {
    wrapper ??= await (await fetch('gm.js')).text();
    const inside = !s.grant.filter(g => g !== 'none').length || s.grant.includes('unsafeWindow') || /\bunsafeWindow\b/.test(s.code);
    const values = (await chrome.storage.local.get(VALUES + s.id))[VALUES + s.id] || {}, channel = 'm' + crypto.randomUUID(), asks = inside && s.grant.some(g => g !== 'none');
    const data = JSON.stringify({ id: s.id, name: s.name, version: s.version, about: s.about, match: s.match, exclude: s.exclude, values, resources: s.resource, at: s.at, channel: asks ? channel : null, menu: asks || !inside });
    const matches = s.plain.length && s.plain.every(p => GOOD.test(p)) ? s.plain : ['http://*/*', 'https://*/*'];
    const common = { matches, allFrames: s.frames };
    // A function around the script, so that "return" works in it and what it declares stays inside.
    const code = `(${wrapper})(${data}, function (GM, GM_info, unsafeWindow, gm) { with (gm) { (function () {\n${s.libraries || ''}\n${s.code}\n}).call(window); } });`;
    const out = [{ ...common, id: s.id, js: [{ code }], runAt: asks ? 'document_start' : s.at, world: inside ? 'MAIN' : 'USER_SCRIPT' }];
    if (asks) {
      bridge ??= await (await fetch('gm-bridge.js')).text();
      out.unshift({ ...common, id: 'b' + s.id, js: [{ code: `(${bridge})(${JSON.stringify({ id: s.id, channel })});` }], runAt: 'document_start', world: 'USER_SCRIPT' });
    }
    return out;
  }

  async function apply() {
    if (!can()) return;
    await chrome.userScripts.unregister();
    await Styles.apply();
    const on = (await all()).filter(s => s.on);
    if (!on.length) return;
    await chrome.userScripts.configureWorld({ messaging: true, csp: "script-src 'self' 'unsafe-inline' 'unsafe-eval' https: blob: data:; object-src 'none'" });
    // One after the other, so a mistake in one doesn't stop the rest.
    for (const s of on) await entries(s).then(e => chrome.userScripts.register(e)).catch(e => console.error(s.name, e));
  }
  async function again(id) {
    const s = (await chrome.storage.local.get(KEY + id))[KEY + id];
    if (s?.on && can()) await chrome.userScripts.update(await entries(s)).catch(e => console.error(s.name, e));
  }

  // ---- what running scripts ask for ----

  let queue = Promise.resolve();
  const MENU = 'menu';
  const menus = async tab => (await chrome.storage.session.get(MENU + tab))[MENU + tab] || [];
  const asks = {
    value: m => queue = queue.catch(() => {}).then(async () => {
      const k = VALUES + m.id, v = (await chrome.storage.local.get(k))[k] || {};
      if (m.value === undefined) delete v[m.key]; else v[m.key] = m.value;
      await chrome.storage.local.set({ [k]: v });
    }),
    /** A command of its own for the menu, or no longer one. Each knows the page it came from, so it ends with it. */
    command: (m, from) => queue = queue.catch(() => {}).then(async () => {
      if (!from.tab || !from.documentId) return;
      const k = MENU + from.tab.id, l = (await menus(from.tab.id)).filter(c => c.page !== from.documentId || c.id !== m.id || c.key !== m.key);
      if (m.name) l.push({ id: m.id, key: m.key, name: m.name.slice(0, 100), event: m.event, page: from.documentId });
      await chrome.storage.session.set({ [k]: l.slice(-60) });
    }),
    async tab(m, from) {
      if (/^https?:/.test(m.url)) await chrome.tabs.create({ url: m.url, active: !m.behind, openerTabId: from.tab?.id });
    },
    async request(m) {
      const d = m.details;
      if (!/^https?:/.test(d.url)) return { error: 'Only web addresses' };
      const stop = new AbortController(), t = setTimeout(() => stop.abort(), Math.min(d.timeout || 30_000, 120_000));
      try {
        const r = await fetch(d.url, { method: d.method || 'GET', headers: d.headers, body: d.data ?? undefined, credentials: d.anonymous ? 'omit' : 'include', signal: stop.signal });
        const bytes = new Uint8Array(await r.arrayBuffer());
        return { status: r.status, statusText: r.statusText, finalUrl: r.url, responseHeaders: [...r.headers].map(h => h.join(': ')).join('\r\n'), type: r.headers.get('content-type') || '', base64: base64(bytes) };
      } catch (e) {
        return { error: String(e.message || e), timeout: stop.signal.aborted };
      } finally { clearTimeout(t); }
    },
  };

  return {
    all, parse, text, install, can, apply, again, VALUES, KEY,
    setOn: async (s, on) => chrome.storage.local.set({ [KEY + s.id]: { ...s, on } }),
    /** The commands of the page that is open now, and what happens when one is pressed. */
    async commands(tab) {
      const live = new Set((await chrome.webNavigation.getAllFrames({ tabId: tab }) || []).map(f => f.documentId));
      return (await menus(tab)).filter(c => live.has(c.page));
    },
    press: (tab, c) => chrome.scripting.executeScript({ target: { tabId: tab, documentIds: [c.page] }, args: [c.event, c.key], func: (event, key) => { document.dispatchEvent(new CustomEvent(event, { detail: key })); } }),
    left: tab => chrome.storage.session.remove(MENU + tab),
    remove: s => chrome.storage.local.remove([KEY + s.id, VALUES + s.id]),
    listen() {
      chrome.runtime.onUserScriptMessage?.addListener((m, from, reply) => {
        if (!Object.hasOwn(asks, m?.what) || typeof m.id !== 'string') return;
        asks[m.what](m, from).then(r => reply(r || {}), e => reply({ error: String(e) }));
        return true;
      });
    },
  };
})();
