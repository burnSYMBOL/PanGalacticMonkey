// The same file that Slim and Chunky save and open.
const Backup = (() => {
  const KIND = 'PanGalacticMonkey backup';
  /** What only the others use is kept, so a backup made here still brings it back there. */
  const FOREIGN = ['adblock', 'userscripts', 'extensions', 'pictures'];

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
      const o = { kind: KIND, format: 1, settings: { ...theirs, light: s.light, accent: s.accent, search: s.search, skip_sponsors: s.sponsors }, folders, bookmarks, pictures: {}, ...carried };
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
        added++;
      }
      const t = o.settings || {}, now = { theirs: t, carried: Object.fromEntries(FOREIGN.filter(k => k in o).map(k => [k, o[k]])) };
      if (/^#[0-9a-f]{6}$/i.test(t.accent)) now.accent = t.accent.toUpperCase();
      if (typeof t.light === 'boolean') now.light = t.light;
      if (typeof t.skip_sponsors === 'boolean') now.sponsors = t.skip_sponsors;
      if (/^https?:\/\/.*%s/.test(t.search)) now.search = t.search;
      await chrome.storage.local.set(now);
      return added;
    },
  };
})();
