// The browser's own sync, which also reaches Chunky, listens on this device while it is turned on. This hands it what the
// extension keeps, and takes what came from the other devices. Without a link, which the browser's menu makes, nothing here runs.
const Link = (() => {
  const AT = 'http://127.0.0.1:8767/', REST_MS = 60_000, MOST_CODE = 100_000;
  const MORE = { accent: '#6FCF87', light: false, startup: [], search: 'https://www.google.com/search?q=%s' };
  const web = u => typeof u === 'string' && /^https?:\/\//.test(u) && URL.canParse(u);
  /** The names that Slim and Chunky give them, then where they are kept here and what may be in them. */
  const PLAIN = {
    light: ['light', v => typeof v === 'boolean'], accent: ['accent', v => /^#[0-9a-f]{6}$/i.test(v)], skip_sponsors: ['sponsors', v => typeof v === 'boolean'],
    search: ['search', v => /^https?:\/\/.*%s/.test(v)], 'x:most_visited': ['most', v => typeof v === 'boolean'], 'h:youtube': ['youtube', v => typeof v === 'boolean'],
    'h:highlight': ['highlight', v => typeof v === 'boolean'], 'h:start': ['start', v => typeof v === 'boolean'], 'h:startup': ['startup', v => Array.isArray(v) && v.every(web)],
  };
  const LISTS = { 'h:scripts': Scripts, 'h:styles': Styles };
  const WATCHED = ['free', 'share', ...Object.values(PLAIN).map(p => p[0])];

  /** What has an address is fetched from there again by the others, so only the rest has to go over. */
  async function list(kind) {
    let room = MOST_CODE;
    return (await kind.all()).flatMap(x => {
      if (web(x.url)) return [{ name: x.name, on: !!x.on, url: x.url }];
      if (x.code.length > room) return [];
      room -= x.code.length;
      return [{ name: x.name, on: !!x.on, code: x.code }];
    });
  }
  async function values() {
    const s = await chrome.storage.local.get({ ...DEFAULTS, ...MORE }), out = { 'x:free_sites': s.free.join(' ') };
    for (const k in PLAIN) out[k] = s[PLAIN[k][0]];
    for (const k in LISTS) out[k] = await list(LISTS[k]);
    return out;
  }

  /** Puts a list into place. What is only here goes too, if it was in the list before. */
  async function setList(kind, want, before) {
    const names = new Set(want.map(x => x.name));
    for (const x of want) {
      const old = (await kind.all()).find(o => o.name === x.name);
      if (old) {
        if (!!old.on !== !!x.on) await kind.setOn(old, !!x.on);
        continue;
      }
      try {
        const s = kind.parse(web(x.url) ? await Scripts.text(x.url) : String(x.code), x.url || '');
        if (s) await kind.install({ ...s, on: !!x.on });
      } catch (e) { console.warn('sync', x.name, e.message); }
    }
    for (const o of await kind.all()) if (!names.has(o.name) && before.some(b => b.name === o.name)) await kind.remove(o);
  }
  async function put(k, v, before) {
    if (k in LISTS) return Array.isArray(v) && setList(LISTS[k], v.filter(x => x && typeof x.name === 'string'), before);
    if (k === 'x:free_sites') return typeof v === 'string' && chrome.storage.local.set({ free: v.split(' ').filter(h => /^[a-z0-9.-]+$/i.test(h)) });
    const [name, fits] = PLAIN[k];
    if (fits(v)) await chrome.storage.local.set({ [name]: k === 'accent' ? v.toUpperCase() : v });
  }

  async function post(link, said) {
    const r = await fetch(AT + link.secret, { method: 'POST', body: JSON.stringify(said), signal: AbortSignal.timeout(8000) });
    if (!r.ok) throw new Error('The browser answered ' + r.status);
    return r.json();
  }

  /** Android writes a slash in another way, and compares the text. */
  const wrap = v => `{"v":${v}}`.replace(/\//g, '\\/');

  async function exchange(link) {
    const { linkState: state = {} } = await chrome.storage.local.get('linkState'), said = {}, now = await values();
    if (link.first !== undefined) {
      for (const k in now) {
        const have = JSON.stringify(now[k]), o = state[k];
        if (!o) state[k] = { v: have, at: link.first, have, isNew: true };
        else if (o.have !== have) Object.assign(o, { v: have, at: Date.now(), have });
      }
      await chrome.storage.local.set({ linkState: state });
      said.values = Object.fromEntries(Object.entries(state).map(([k, o]) => [k, { v: wrap(o.v), at: o.at }]));
      said.passwords = await Vault.forOthers();
    }
    const got = await post(link, said);
    if (got.first !== link.first) { // linked just now, or someone chose anew whose settings count
      link.first = got.first;
      await chrome.storage.local.set({ link, linkState: {} });
      return exchange(link);
    }
    if (got.theirs) await Vault.fromOthers(got.theirs);
    if (!got.settings) return;
    const { linkTried } = await chrome.storage.session.get('linkTried'), news = [];
    for (const k in now) {
      const t = got.values?.[k], o = state[k];
      if (t?.at > o.at) Object.assign(o, { v: JSON.stringify(JSON.parse(t.v).v), at: t.at });
      // A script that couldn't be fetched is tried once more when the browser starts again.
      else if (!(k in LISTS) || o.v === o.have || linkTried) continue;
      if (o.v !== o.have) await put(k, JSON.parse(o.v), o.isNew ? [] : JSON.parse(o.have));
      news.push(k);
    }
    await chrome.storage.session.set({ linkTried: true });
    const after = await values();
    for (const k in state) {
      if (news.includes(k)) state[k].have = JSON.stringify(after[k]);
      // At the first time, scripts of both sides are kept, and the others get those of this one.
      if (state[k].isNew && k in LISTS && news.includes(k)) {
        const theirs = JSON.parse(state[k].v), names = new Set(theirs.map(x => x.name)), mine = after[k].filter(x => !names.has(x.name));
        if (mine.length) Object.assign(state[k], { v: JSON.stringify([...theirs, ...mine]), at: Date.now() });
      }
      delete state[k].isNew;
    }
    await chrome.storage.local.set({ linkState: state });
  }

  let last = 0, timer;
  /** True if the browser answered. */
  const sync = () => navigator.locks.request('link', async () => {
    const { link } = await chrome.storage.local.get('link');
    if (!link || chrome.extension.inIncognitoContext) return false;
    last = Date.now();
    try {
      await exchange(link);
      return true;
    } catch (e) {
      return false; // turned off, or the browser is only starting
    }
  });
  return {
    sync,
    async make(secret) {
      const { link } = await chrome.storage.local.get('link');
      if (link?.secret !== secret) await chrome.storage.local.set({ link: { secret } });
    },
    /** After a change here. */
    changed(now) {
      if (!Object.keys(now).some(k => WATCHED.includes(k) || k.startsWith(Scripts.KEY) || k.startsWith(Styles.KEY))) return;
      clearTimeout(timer);
      timer = setTimeout(sync, 2000);
    },
    /** Now and then while the browser is used. */
    soon: () => { if (Date.now() - last > REST_MS) sync(); },
  };
})();
