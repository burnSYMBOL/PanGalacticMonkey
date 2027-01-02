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

  async function seal(bits, text) {
    const iv = crypto.getRandomValues(new Uint8Array(12)), data = await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, await aes(bits), typeof text === 'string' ? new TextEncoder().encode(text) : text);
    return b64([...iv, ...new Uint8Array(data)]);
  }
  /** Throws when the key is wrong or anything was changed. */
  async function unseal(bits, sealed) {
    const all = raw(sealed);
    return new Uint8Array(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: all.slice(0, 12) }, await aes(bits), all.slice(12)));
  }

  async function write(bits, salt, logins, tell = true) {
    const iv = crypto.getRandomValues(new Uint8Array(12));
    const data = await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, await aes(bits), new TextEncoder().encode(JSON.stringify(logins)));
    const now = { vault: { salt: b64(salt), iv: b64(iv), data: b64(data) } }, s = await share(), k = logins.find(l => l.shared);
    if (tell && s && k) now.share = await forShare(s, raw(k.shared), logins.filter(l => l.site));
    await chrome.storage.local.set(now);
  }
  async function decrypt(bits) {
    const v = await store();
    return JSON.parse(new TextDecoder().decode(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: raw(v.iv) }, await aes(bits), raw(v.data))));
  }
  /** With what other devices changed while this was locked. Only inside the lock. */
  async function read(bits) {
    const all = await decrypt(bits), s = await share(), k = all.find(l => l.shared);
    if (!s?.fresh || !k) return all;
    const out = all.filter(l => !l.site);
    for (const e of s.entries) {
      try {
        out.push({ site: e.site, user: e.user, password: new TextDecoder().decode(await unseal(raw(k.shared), e.password)) });
      } catch (x) {
        const mine = all.find(l => l.site === e.site && l.user === e.user);
        if (mine) out.push(mine);
      }
    }
    delete s.fresh;
    await write(bits, raw((await store()).salt), out, false);
    await chrome.storage.local.set({ share: s });
    return out;
  }

  // ---- the same passwords on all of a person's devices, sealed in the way Chunky does it ----

  const share = async () => (await chrome.storage.local.get('share')).share;
  const name = e => e.site + ' ' + e.user;
  async function shareKey(pin, salt) {
    const k = await crypto.subtle.importKey('raw', new TextEncoder().encode(pin), 'PBKDF2', false, ['deriveBits']);
    return new Uint8Array(await crypto.subtle.deriveBits({ name: 'PBKDF2', hash: 'SHA-1', salt, iterations: 120_000 }, k, 256));
  }
  /** Each password by itself under the key all devices have, with the time it last changed. */
  async function forShare(s, k, logins) {
    const entries = [], now = Date.now(), gone = { ...s.gone };
    for (const l of logins) {
      const old = s.entries.find(e => name(e) === name(l));
      const same = old && await unseal(k, old.password).then(p => new TextDecoder().decode(p) === l.password, () => false);
      entries.push(same ? old : { site: l.site, user: l.user, password: await seal(k, l.password), at: now });
      delete gone[name(l)];
    }
    for (const e of s.entries) if (!entries.some(n => name(n) === name(e))) gone[name(e)] = now;
    return { ...s, entries, gone };
  }
  /** The later change counts. Needs no key. */
  function merge(s, theirs) {
    let changed = false;
    for (const t of theirs.entries || []) {
      if (typeof t.site !== 'string' || typeof t.user !== 'string' || typeof t.password !== 'string' || !/^https?:\/\//.test(t.site) || !(t.at > 0)) continue;
      const old = s.entries.find(e => name(e) === name(t));
      if (old ? old.at >= t.at : (s.gone[name(t)] ?? -1) >= t.at) continue;
      if (old) s.entries.splice(s.entries.indexOf(old), 1);
      s.entries.push({ site: t.site, user: t.user, password: t.password, at: t.at });
      delete s.gone[name(t)];
      changed = true;
    }
    for (const [n, at] of Object.entries(theirs.gone || {})) {
      const old = s.entries.find(e => name(e) === n);
      if (old && at <= old.at || at <= (s.gone[n] ?? -1)) continue;
      if (old) s.entries.splice(s.entries.indexOf(old), 1);
      s.gone[n] = at;
      changed = true;
    }
    if (changed) s.fresh = true;
    return changed;
  }
  async function tries() {
    const { wrong, until } = await chrome.storage.local.get({ wrong: 0, until: 0 });
    return { wrong, left: Math.max(0, Math.ceil((until - Date.now()) / 1000)) };
  }
  async function missed(wrong) {
    const wait = wrong + 1 < 5 ? 0 : Math.min(3600, 30 * 2 ** Math.min(wrong - 4, 10));
    await chrome.storage.local.set({ wrong: wrong + 1, until: Date.now() + wait * 1000 });
    return wait || -1;
  }
  const hit = () => chrome.storage.local.set({ wrong: 0, until: 0 });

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
  /** Also between the pages and the background. */
  const oneByOne = f => navigator.locks.request('vault', f);

  return {
    exists: async () => !!await store(),
    async create(pin) {
      const salt = crypto.getRandomValues(new Uint8Array(16)), bits = await fromPin(pin, salt);
      await write(bits, salt, []);
      await keep(bits);
    },
    /** 0 when it opened, or the seconds to wait before the next try. -1 for a wrong PIN without a wait. */
    async unlock(pin) {
      const { wrong, left } = await tries();
      if (left) return left;
      const bits = await fromPin(pin, raw((await store()).salt));
      try {
        await decrypt(bits);
      } catch (e) {
        return missed(wrong);
      }
      await hit();
      await keep(bits);
      return 0;
    },
    lock: () => chrome.storage.session.remove(['key', 'used']),
    /** Null while locked. */
    async list() {
      if (!await store()) return null;
      const k = await key();
      return k && (await oneByOne(() => read(k))).filter(l => l.site);
    },
    /** Addresses are kept with the passwords: { address: what it is called, parts: {...} }. Null while locked. */
    async addresses() {
      if (!await store()) return null;
      const k = await key();
      return k && (await oneByOne(() => read(k))).filter(l => l.address);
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
      await chrome.storage.local.remove(['vault', 'wrong', 'until', 'addresses', 'share']);
      await chrome.storage.session.remove(['key', 'used']);
    },
    // ---- with other devices ----

    shared: async () => !!await share(),
    /** What another device sent, when its PIN is still needed before it can be used here. */
    async waiting() {
      const { waiting, share: s } = await chrome.storage.local.get(['waiting', 'share']);
      return waiting && waiting.id !== s?.id ? waiting : null;
    },
    async forOthers() {
      const s = await share();
      return s && { id: s.id, lock: s.lock, entries: s.entries, gone: s.gone };
    },
    fromOthers: theirs => oneByOne(async () => {
      const s = await share();
      if (typeof theirs?.id !== 'string' || !theirs.lock?.salt || !theirs.lock.key) return;
      if (theirs.id !== s?.id) return chrome.storage.local.set({ waiting: theirs });
      if (merge(s, theirs)) await chrome.storage.local.set({ share: s });
    }),
    /** The first device. Gives back what unlock() does. */
    async share(pin) {
      const wait = await this.unlock(pin);
      if (wait) return wait;
      await oneByOne(async () => {
        const bits = await key(), all = (await read(bits)).filter(l => !l.shared), k = crypto.getRandomValues(new Uint8Array(32)), salt = crypto.getRandomValues(new Uint8Array(16));
        await chrome.storage.local.set({ share: { id: b64(crypto.getRandomValues(new Uint8Array(12))), lock: { salt: b64(salt), key: await seal(await shareKey(pin, salt), k) }, entries: [], gone: {} } });
        await write(bits, raw((await store()).salt), [...all, { shared: b64(k) }]);
      });
      return 0;
    },
    /** Takes over the key and the PIN of the others. What is here stays, so it has to be unlocked. Gives back what unlock() does. */
    async join(pin) {
      const { wrong, left } = await tries(), theirs = await this.waiting();
      if (left) return left;
      let k;
      try {
        k = await unseal(await shareKey(pin, raw(theirs.lock.salt)), theirs.lock.key);
      } catch (e) {
        return missed(wrong);
      }
      await hit();
      await oneByOne(async () => {
        const own = await store() ? await key() : null;
        if (!own && await store()) throw new Error('Unlock your own passwords first');
        const mine = own ? (await read(own)).filter(l => !l.shared) : [], s = { id: theirs.id, lock: theirs.lock, entries: [], gone: {} };
        merge(s, theirs);
        // One that both have is taken from there. The others of this device count as new.
        const logins = mine.filter(l => l.site && !s.entries.some(e => name(e) === name(l)));
        const salt = crypto.getRandomValues(new Uint8Array(16)), bits = await fromPin(pin, salt), now = Date.now();
        for (const l of logins) {
          s.entries.push({ site: l.site, user: l.user, password: await seal(k, l.password), at: now });
          delete s.gone[name(l)];
        }
        s.fresh = true;
        // Both at once: closing the browser in between must not leave one without the other.
        const iv = crypto.getRandomValues(new Uint8Array(12)), all = [...mine.filter(l => !l.site || logins.includes(l)), { shared: b64(k) }];
        const data = await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, await aes(bits), new TextEncoder().encode(JSON.stringify(all)));
        await chrome.storage.local.set({ vault: { salt: b64(salt), iv: b64(iv), data: b64(data) }, share: s });
        await chrome.storage.local.remove('waiting');
        await keep(bits);
      });
      return 0;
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
