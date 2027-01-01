// Saved passwords: AES-GCM with a key made from the PIN. The key itself is only ever in memory, and gone when the browser closes.
const Vault = (() => {
  const ROUNDS = 400_000, IDLE_MS = 10 * 60_000;
  const b64 = b => btoa(Array.from(new Uint8Array(b), c => String.fromCharCode(c)).join(''));
  const raw = s => Uint8Array.from(atob(s), c => c.charCodeAt(0));
  const store = async () => (await chrome.storage.local.get('vault')).vault;

  async function fromPin(pin, salt) {
    const k = await crypto.subtle.importKey('raw', new TextEncoder().encode(pin), 'PBKDF2', false, ['deriveBits']);
    return new Uint8Array(await crypto.subtle.deriveBits({ name: 'PBKDF2', hash: 'SHA-256', salt, iterations: ROUNDS }, k, 256));
  }
  const aes = bits => crypto.subtle.importKey('raw', bits, 'AES-GCM', false, ['encrypt', 'decrypt']);

  async function write(bits, salt, logins) {
    const iv = crypto.getRandomValues(new Uint8Array(12));
    const data = await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, await aes(bits), new TextEncoder().encode(JSON.stringify(logins)));
    await chrome.storage.local.set({ vault: { salt: b64(salt), iv: b64(iv), data: b64(data) } });
  }
  async function read(bits) {
    const v = await store();
    return JSON.parse(new TextDecoder().decode(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: raw(v.iv) }, await aes(bits), raw(v.data))));
  }
  async function key() {
    const { key: k, used } = await chrome.storage.session.get(['key', 'used']);
    if (!k || Date.now() - used > IDLE_MS) {
      if (k) await chrome.storage.session.remove(['key', 'used']);
      return null;
    }
    await chrome.storage.session.set({ used: Date.now() });
    return raw(k);
  }
  const keep = bits => chrome.storage.session.set({ key: b64(bits), used: Date.now() });
  let queue = Promise.resolve();
  const oneByOne = f => queue = queue.catch(() => {}).then(f);

  return {
    exists: async () => !!await store(),
    async create(pin) {
      const salt = crypto.getRandomValues(new Uint8Array(16)), bits = await fromPin(pin, salt);
      await write(bits, salt, []);
      await keep(bits);
    },
    /** 0 when it opened, or the seconds to wait before the next try. -1 for a wrong PIN without a wait. */
    async unlock(pin) {
      const { wrong, until } = await chrome.storage.local.get({ wrong: 0, until: 0 });
      if (Date.now() < until) return Math.ceil((until - Date.now()) / 1000);
      const bits = await fromPin(pin, raw((await store()).salt));
      try {
        await read(bits);
      } catch (e) {
        const wait = wrong + 1 < 5 ? 0 : Math.min(3600, 30 * 2 ** Math.min(wrong - 4, 10));
        await chrome.storage.local.set({ wrong: wrong + 1, until: Date.now() + wait * 1000 });
        return wait || -1;
      }
      await chrome.storage.local.set({ wrong: 0, until: 0 });
      await keep(bits);
      return 0;
    },
    lock: () => chrome.storage.session.remove(['key', 'used']),
    /** Null while locked. */
    async list() {
      if (!await store()) return null;
      const k = await key();
      return k && (await read(k)).filter(l => l.site);
    },
    /** Addresses are kept with the passwords: { address: what it is called, parts: {...} }. Null while locked. */
    async addresses() {
      if (!await store()) return null;
      const k = await key();
      return k && (await read(k)).filter(l => l.address);
    },
    putAddress: (old, address, parts) => oneByOne(async () => {
      const k = await key();
      if (!k) throw new Error('locked');
      const all = (await read(k)).filter(l => !l.address || l.address !== old && l.address !== address);
      if (parts) all.push({ address, parts });
      await write(k, raw((await store()).salt), all);
      await chrome.storage.local.set({ addresses: all.filter(l => l.address).length });
    }),
    add: logins => oneByOne(async () => {
      const k = await key();
      if (!k) throw new Error('locked');
      const all = await read(k);
      let changed = 0;
      for (const { site, user, password } of logins) {
        const old = all.find(l => l.site === site && l.user === user);
        if (old && old.password === password) continue;
        changed++;
        if (old) old.password = password;
        else all.push({ site, user, password });
      }
      await write(k, raw((await store()).salt), all);
      return changed;
    }),
    remove: (site, user) => oneByOne(async () => {
      const k = await key();
      await write(k, raw((await store()).salt), (await read(k)).filter(l => l.site !== site || l.user !== user));
    }),
    forget: async () => {
      await chrome.storage.local.remove(['vault', 'wrong', 'until', 'addresses']);
      await chrome.storage.session.remove(['key', 'used']);
    },
    /** The same address, give or take "www.", and never one saved for https on a page without it. */
    fits(saved, page) {
      const host = o => new URL(o).host.replace(/^www\./, '');
      return saved === page || page.startsWith('https://') && host(saved) === host(page);
    },
    /** What other password apps and browsers export: a table with a heading, or Bitwarden's JSON. */
    parse(text) {
      text = text.replace(/^\uFEFF/, '');
      const out = [];
      const add = (address, user, password) => {
        try {
          const u = new URL(/:\/\//.test(address) ? address : 'https://' + address);
          if (password && /^https?:$/.test(u.protocol) && !out.some(l => l.site === u.origin && l.user === user)) out.push({ site: u.origin, user: user || '', password });
        } catch (e) { /* a login of a phone app has no web address */ }
      };
      if (text.trim()[0] === '{') {
        const o = JSON.parse(text);
        if (o.encrypted) throw new Error('This file is encrypted. Export it again without a password.');
        for (const i of o.items || []) for (const u of i.login?.uris || []) if (u.uri) add(u.uri, i.login.username, i.login.password);
        return out;
      }
      const first = text.split('\n', 1)[0], between = first.includes(',') ? ',' : first.includes(';') ? ';' : '\t', rows = [[]];
      let cell = '', quoted = false;
      for (let i = 0; i < text.length; i++) {
        const c = text[i];
        if (quoted) {
          if (c !== '"') cell += c;
          else if (text[i + 1] === '"') { cell += c; i++; }
          else quoted = false;
        } else if (c === '"' && !cell) quoted = true;
        else if (c === between || c === '\n') {
          rows.at(-1).push(cell);
          cell = '';
          if (c === '\n') rows.push([]);
        } else if (c !== '\r') cell += c;
      }
      rows.at(-1).push(cell);
      const column = names => rows[0].findIndex(h => new RegExp(`^(${names})$`, 'i').test(h.trim()));
      const url = column('url|login_uri|uri|web ?site|website address|login_url'), user = column('username|login_username|user ?name|login name|user|login'),
        mail = column('e-?mail'), pass = column('password|login_password');
      if (url < 0 || pass < 0) return out;
      for (const r of rows.slice(1)) for (const a of (r[url] || '').split(/,(?=[a-z]+:\/\/)/)) if (a.trim()) add(a.trim(), r[user] || r[mail], r[pass]);
      return out;
    },
  };
})();
