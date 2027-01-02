// The same file that Slim and Chunky save and open.
const Backup = (() => {
  const KIND = 'PanGalacticMonkey backup';
  /** What only the others use is kept, so a backup made here still brings it back there. */
  const FOREIGN = ['adblock', 'extensions'];

  return {
    async save() {
      const s = await settings(), { carried, theirs } = await chrome.storage.local.get({ carried: {}, theirs: {} });
      const bookmarks = [], folders = [];
      const walk = (n, folder) => {
        for (const b of n.children || []) {
          if (b.children) {
            const name = b.title || 'Folder';
            if (!folders.includes(name)) folders.push(name);
            walk(b, name);
          } else if (/^https?:/.test(b.url)) bookmarks.push({ title: b.title, url: b.url, ...(folder && { folder }) });
        }
      };
      for (const top of (await chrome.bookmarks.getTree())[0].children) walk(top, null);
      const pictures = {}, mine = await Pictures.of(bookmarks.map(b => b.url));
      for (const b of bookmarks) {
        if (!mine[b.url]) continue;
        b.image = `tile-${Object.keys(pictures).length + 1}.jpg`;
        pictures[b.image] = mine[b.url].split(',')[1];
      }
      const userscripts = (await Scripts.all()).map(s => ({ url: s.url, code: s.code, enabled: s.on }));
      const styles = (await Styles.all()).map(s => ({ url: s.url, code: s.code, enabled: s.on }));
      const o = { kind: KIND, format: 1, settings: { ...theirs, ...s.free.length && { free_sites: s.free.join(' ') }, light: s.light, accent: s.accent, search: s.search, skip_sponsors: s.sponsors }, folders, bookmarks, pictures, userscripts, ...styles.length && { styles }, ...carried };
      const link = el('a', { href: URL.createObjectURL(new Blob([JSON.stringify(o, null, 1)], { type: 'application/json' })),
        download: `backup-${new Date().toLocaleDateString('sv')}.json` });
      link.click();
      return bookmarks.length;
    },
    async restore(text) {
      let o;
      try { o = JSON.parse(text); } catch (e) { /* said below */ }
      if (o?.kind !== KIND) throw new Error('That is not a backup from Slim, Chunky or Hefty');
      const top = (await chrome.bookmarks.getTree())[0].children[0].id, places = {};
      const mine = (await chrome.bookmarks.search({})).filter(b => !b.url);
      let added = 0;
      for (const b of o.bookmarks || []) {
        if (!/^https?:\/\//.test(b.url) || (await chrome.bookmarks.search({ url: b.url }).catch(() => [])).length) continue;
        if (b.folder && !places[b.folder]) places[b.folder] = (mine.find(f => f.title === b.folder) || await chrome.bookmarks.create({ parentId: top, title: b.folder })).id;
        await chrome.bookmarks.create({ parentId: b.folder ? places[b.folder] : top, title: String(b.title || b.url), url: b.url });
        const picture = b.image && o.pictures?.[b.image];
        if (typeof picture === 'string' && /^[\w+/=\s]+$/.test(picture)) await Pictures.keep(b.url, 'data:image/jpeg;base64,' + picture.replace(/\s/g, ''));
        added++;
      }
      const t = o.settings || {}, now = { theirs: t, carried: Object.fromEntries(FOREIGN.filter(k => k in o).map(k => [k, o[k]])) };
      if (/^#[0-9a-f]{6}$/i.test(t.accent)) now.accent = t.accent.toUpperCase();
      if (typeof t.light === 'boolean') now.light = t.light;
      if (typeof t.skip_sponsors === 'boolean') now.sponsors = t.skip_sponsors;
      if (/^https?:\/\/.*%s/.test(t.search)) now.search = t.search;
      if (typeof t.free_sites === 'string') now.free = t.free_sites.split(' ').filter(h => /^[a-z0-9.-]+$/i.test(h));
      await chrome.storage.local.set(now);
      for (const u of o.userscripts || []) {
        const s = typeof u.code === 'string' && Scripts.parse(u.code, String(u.url || ''));
        if (s) await Scripts.install({ ...s, on: u.enabled !== false });
      }
      for (const u of o.styles || []) {
        let s = null;
        try { s = typeof u.code === 'string' && Styles.parse(u.code, String(u.url || '')); } catch (e) { /* one this version can't read */ }
        if (s) await Styles.install({ ...s, on: u.enabled !== false });
      }
      return added;
    },
  };
})();
