// Website styles (.user.css): reading, saving and running them. The browser's own userScripts puts one into the pages it is for, so
// other pages never pay for it and the background stays asleep.
const Styles = (() => {
  const KEY = 'st:', ID = 'st-';
  const all = async () => Object.values(await chrome.storage.local.get((await chrome.storage.local.getKeys()).filter(k => k.startsWith(KEY)))).sort((a, b) => a.name.localeCompare(b.name));

  /** Where the comment or the quoted text that starts at i ends, or i when neither does. */
  function past(t, i) {
    if (t[i] === '/' && t[i + 1] === '*') { const e = t.indexOf('*/', i + 2); return e < 0 ? t.length : e + 2; }
    if (t[i] !== '"' && t[i] !== "'") return i;
    let e = i + 1;
    while (e < t.length && t[e] !== t[i] && t[e] !== '\n') e += t[e] === '\\' ? 2 : 1;
    return Math.min(e + 1, t.length);
  }
  const plain = t => { let o = ''; for (let i = 0; i < t.length;) { const e = past(t, i); if (e > i) { if (t[i] !== '/') o += t.slice(i, e); i = e; } else o += t[i++]; } return o; };

  /** Splits it into parts that each belong to some addresses. What stands outside of any is for every page. */
  function sections(css) {
    const out = [];
    let free = '', i = 0;
    while (i < css.length) {
      const e = past(css, i);
      if (e > i) { free += css.slice(i, e); i = e; continue; }
      if (css[i] !== '@' || !/^@-moz-document\s/i.test(css.slice(i, i + 15))) { free += css[i++]; continue; }
      let at = i + 14, open = -1;
      for (let depth = 0; at < css.length; at++) {
        const n = past(css, at);
        if (n > at) { at = n - 1; continue; }
        if (css[at] === '(') {
          // An address may stand here without quotes, and hold "//" or "/*".
          const c = /^\(\s*["']/.test(css.slice(at, at + 20)) ? -1 : css.indexOf(')', at);
          if (c > 0) at = c; else depth++;
        } else if (css[at] === ')') depth--;
        else if (css[at] === '{' && depth <= 0) { open = at; break; }
      }
      if (open < 0) break;
      let close = open + 1;
      for (let depth = 1; close < css.length; close++) {
        const n = past(css, close);
        if (n > close) { close = n - 1; continue; }
        if (css[close] === '{') depth++;
        else if (css[close] === '}' && !--depth) break;
      }
      const on = [...css.slice(i + 14, open).matchAll(/(url|url-prefix|domain|regexp)\(\s*(?:"((?:[^"\\]|\\.)*)"|'((?:[^'\\]|\\.)*)'|([^)]*?))\s*\)/gi)]
        .map(m => [m[1].toLowerCase(), (m[2] ?? m[3] ?? m[4]).replace(/\\(.)/g, '$1')]);
      if (on.length) out.push({ on, css: css.slice(open + 1, close).trim() });
      i = close + 1;
    }
    if (plain(free).replace(/@(namespace|charset)[^;]*;/gi, '').trim()) out.unshift({ on: [], css: free.trim() });
    return out;
  }

  /** The value a setting starts with. The choices of a list come as {"name": "value"} or ["a", "b*"], where * marks the first one. */
  function first(kind, rest) {
    if (kind === 'select') {
      try {
        const o = JSON.parse(rest), names = Array.isArray(o) ? o : Object.keys(o), n = names.find(x => x.endsWith('*')) ?? names[0];
        return String(Array.isArray(o) ? n.replace(/\*$/, '').split(':')[0] : o[n]);
      } catch (e) { return null; }
    }
    if (kind === 'range' || kind === 'number') {
      try {
        const o = JSON.parse(rest);
        return Array.isArray(o) ? o[0] + (o.find(x => typeof x === 'string') || '') : String(o);
      } catch (e) { return null; }
    }
    return rest.replace(/^(["'])(.*)\1$/, '$2');
  }

  function parse(code, url = '') {
    const head = /\/\*\s*==UserStyle==([\s\S]*?)==\/UserStyle==\s*\*\//i.exec(code);
    if (!head) return null;
    const s = { name: decodeURIComponent(url.split(/[?#]/)[0].split('/').pop() || 'Style'), version: '', about: '', by: '', url, code, on: true }, values = {};
    let kind = 'default';
    for (const [, k, v] of head[1].matchAll(/^\s*\*?\s*@([\w:-]+)[ \t]+(.*?)\s*$/gm)) {
      if (k === 'name') s.name = v;
      else if (k === 'version') s.version = v;
      else if (k === 'description') s.about = v;
      else if (k === 'author') s.by = v;
      else if (k === 'preprocessor') kind = v.toLowerCase();
      else if (k === 'var' || k === 'advanced') {
        const m = /^(\w+)\s+([\w-]+)\s+(?:"(?:[^"\\]|\\.)*"|'(?:[^'\\]|\\.)*'|\S+)\s*(.*)$/.exec(v), x = m && first(m[1], m[3]);
        if (x != null) values[m[2]] = x;
      }
    }
    if (kind !== 'default' && kind !== 'uso') throw new Error(`This style is written in ${kind}, which has to be turned into CSS first. Hefty can't do that.`);
    let css = code.replace(head[0], '');
    if (kind === 'uso') css = css.replace(/\/\*\[\[([\w-]+)\]\]\*\//g, (all, n) => values[n] ?? '');
    s.parts = sections(css);
    const vars = Object.entries(values).map(([n, v]) => `--${n}:${v.replace(/[;{}]/g, '')};`).join('');
    if (kind === 'default' && vars) for (const p of s.parts) p.css = `:root{${vars}}\n` + p.css;
    return s.parts.length ? s : null;
  }

  const host = h => /^[a-z0-9.-]+$/i.test(h);
  /** The pages it is put into, as narrow as they can be said. */
  function pages(s) {
    const out = new Set();
    for (const p of s.parts) {
      for (const [k, v] of p.on.length ? p.on : [['all']]) {
        const u = k === 'domain' && host(v) ? `*://*.${v}/*` : /^url/.test(k) && /^(https?:\/\/[a-z0-9.-]+)(:\d+)?\//i.exec(v);
        if (!u) return ['http://*/*', 'https://*/*'];
        out.add(typeof u === 'string' ? u : u[1] + '/*');
      }
    }
    return [...out];
  }
  /** Whether a part is for this page. */
  function fits(on, here) {
    const u = new URL(here), bare = here.split('#')[0];
    return !on.length || on.some(([k, v]) => k === 'url' ? bare === v || here === v : k === 'url-prefix' ? here.startsWith(v)
      : k === 'domain' ? u.hostname === v || u.hostname.endsWith('.' + v) : (() => { try { return new RegExp(`^(?:${v})$`).test(bare); } catch (e) { return false; } })());
  }

  /** Runs in the page, beside its own scripts. Sites that change their address without loading are looked at again. */
  function inPage(parts, fits) {
    const made = parts.map(() => null);
    const look = () => parts.forEach((p, i) => {
      const on = fits(p.on, location.href);
      if (on && !made[i]) { made[i] = document.createElement('style'); made[i].textContent = p.css; }
      if (on && !made[i].isConnected) document.documentElement.append(made[i]);
      if (!on && made[i]) made[i].remove();
    });
    look();
    // After the page's own styles, so that it wins where both say something.
    addEventListener('DOMContentLoaded', () => made.forEach(m => { if (m?.isConnected) document.documentElement.append(m); }));
    window.navigation?.addEventListener('navigatesuccess', look);
  }

  const entry = s => ({ id: ID + s.id, matches: pages(s), js: [{ code: `(${inPage})(${JSON.stringify(s.parts)}, ${fits});` }], runAt: 'document_start', allFrames: true, world: 'USER_SCRIPT' });
  async function apply() {
    for (const s of await all()) if (s.on) await chrome.userScripts.register([entry(s)]).catch(e => console.error(s.name, e));
  }
  async function install(s) {
    const old = (await all()).find(o => o.name === s.name), id = old ? old.id : crypto.randomUUID();
    await chrome.storage.local.set({ [KEY + id]: { ...s, id, on: old ? old.on : s.on } });
    return [];
  }
  return { KEY, all, parse, install, apply, fits, pages, on: (s, url) => s.parts.some(p => fits(p.on, url)),
    setOn: (s, on) => chrome.storage.local.set({ [KEY + s.id]: { ...s, on } }), remove: s => chrome.storage.local.remove(KEY + s.id) };
})();
