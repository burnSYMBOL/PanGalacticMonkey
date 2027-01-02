// Puts each helper into pages only while its switch is on, so a helper that is off costs nothing.
importScripts('config.js', 'vault.js', 'scripts.js', 'styles.js', 'link.js');
const YOUTUBE = ['*://*.youtube.com/*', '*://*.youtube-nocookie.com/*', '*://*.youtubekids.com/*'];

let applying = Promise.resolve();
function apply() { return applying = applying.then(change).catch(e => console.error(e)); }

async function change() {
  const s = await chrome.storage.local.get(DEFAULTS), want = [];
  if (s.youtube) want.push({ id: 'youtube', js: ['youtube.js'], matches: YOUTUBE, allFrames: true, runAt: 'document_start', world: 'MAIN' });
  if (s.sponsors) want.push({ id: 'sponsors', js: ['sponsor.js'], matches: YOUTUBE, allFrames: true, runAt: 'document_start' });
  if (s.highlight) want.push({ id: 'highlight', js: ['highlight.js'], matches: ['<all_urls>'], allFrames: true, runAt: 'document_start' });
  if (s.frames) want.push({ id: 'frames', js: ['frames.js'], matches: ['<all_urls>'], allFrames: true, runAt: 'document_start', world: 'MAIN' });
  if (s.most) want.push({ id: 'visits', js: ['visits.js'], matches: ['http://*/*', 'https://*/*'], runAt: 'document_idle' });
  if (s.passwords) want.push({ id: 'fill', js: ['fill.js'], matches: ['https://*/*', 'http://localhost/*'], runAt: 'document_idle' });
  if (s.free.length) want.push({ id: 'free', js: ['free.js'], matches: s.free.flatMap(h => [`*://${h}/*`, `*://www.${h}/*`]), allFrames: true, runAt: 'document_start' });
  const have = await chrome.scripting.getRegisteredContentScripts();
  if (have.length) await chrome.scripting.unregisterContentScripts();
  if (want.length) await chrome.scripting.registerContentScripts(want);
}

chrome.runtime.onInstalled.addListener(apply);
chrome.runtime.onStartup.addListener(apply);
chrome.storage.onChanged.addListener((now, area) => {
  if (area === 'local' && ['youtube', 'sponsors', 'highlight', 'passwords', 'frames', 'most', 'free'].some(k => k in now)) apply();
  if (area === 'local' && now.most && !now.most.newValue) chrome.storage.local.remove('visits');
  if (area === 'local') scriptsChanged(now);
  if (area === 'local') Link.changed(now);
});

// ---- userscripts ----

Scripts.listen();
let writing = Promise.resolve();
const inTurn = f => writing = writing.then(f).catch(e => console.error(e));
function scriptsChanged(now) {
  for (const k in now) {
    if (k.startsWith(Scripts.KEY) || k.startsWith(Styles.KEY)) return inTurn(Scripts.apply);
    // A value that a script saved goes into its next start.
    if (k.startsWith(Scripts.VALUES)) inTurn(() => Scripts.again(k.slice(Scripts.VALUES.length)));
  }
}
chrome.runtime.onInstalled.addListener(() => inTurn(Scripts.apply));
chrome.runtime.onStartup.addListener(() => inTurn(Scripts.apply));

// A userscript or a style that is opened gets a page that says what it does and offers to install it.
// The filter keeps this asleep for every other page.
chrome.webNavigation.onBeforeNavigate.addListener(d => {
  if (!d.frameId && !chrome.extension.inIncognitoContext) chrome.tabs.update(d.tabId, { url: 'install.html?' + encodeURIComponent(d.url) });
}, { url: [{ pathSuffix: '.user.js', schemes: ['http', 'https'] }, { pathSuffix: '.user.css', schemes: ['http', 'https'] }] });

// ---- pages at startup ----

chrome.runtime.onStartup.addListener(async () => {
  const { startup = [] } = await chrome.storage.local.get('startup');
  const open = new Set((await chrome.tabs.query({})).map(t => t.pendingUrl || t.url));
  const missing = startup.filter(u => !open.has(u) && !open.has(u + '/'));
  for (const [i, url] of missing.entries()) await chrome.tabs.create({ url, active: i === 0 });
});

// The start page takes the place of a new tab, if someone wants that. As a tab of its own: sending the new tab there
// leaves the address bar focused, with the keyboard over half the screen.
async function start(t) {
  if (t.incognito || !/^(chrome|chrome-native):\/\/(newtab|new-tab-page)/.test(t.pendingUrl || t.url || '')) return;
  if (!(await chrome.storage.local.get(DEFAULTS)).start) return;
  await chrome.tabs.create({ url: chrome.runtime.getURL('start.html'), index: t.index });
  chrome.tabs.remove(t.id);
}
chrome.tabs.onCreated.addListener(start);
chrome.tabs.onCreated.addListener(Link.soon);
chrome.runtime.onStartup.addListener(() => setTimeout(async () => await Link.sync() || setTimeout(Link.sync, 10_000), 5000));
chrome.runtime.onStartup.addListener(async () => (await chrome.tabs.query({ active: true })).forEach(start));

// ---- passwords ----

const answers = {
  /** A sign-in form came into view. Whether there is a login for it is only known while unlocked. */
  async form(m, page) {
    const held = await pending(page);
    if (held) return { save: held.user || 'no name', isNew: true };
    const all = await Vault.list();
    return { locked: !all, count: all ? all.filter(l => Vault.fits(l.site, page.origin)).length : 0, on: await Vault.exists(), addresses: (await chrome.storage.local.get('addresses')).addresses || 0 };
  },
  /** Kept in memory, not on the disk, until the person answers whether to save it. */
  async typed(m, page) {
    if ((await never()).includes(page.origin) || typeof m.password !== 'string' || !m.password || m.password.length > 500) return;
    const all = await Vault.list();
    if (all && all.some(l => l.site === page.origin && l.user === m.user && l.password === m.password)) return;
    await chrome.storage.session.set({ ['typed' + page.tab]: { site: page.origin, user: String(m.user).slice(0, 200), password: m.password, at: Date.now() } });
  },
  async save(m, page) {
    const held = await pending(page);
    if (!held) return;
    if (await Vault.list()) {
      await Vault.add([held]);
      await chrome.storage.session.remove('typed' + page.tab);
      return { done: true };
    }
    ask(page, 'save');
  },
  async skip(m, page) {
    if (m.never) await chrome.storage.local.set({ never: [...await never(), page.origin] });
    await chrome.storage.session.remove('typed' + page.tab);
  },
  async fill(m, page) { ask(page, 'fill'); },
  async address(m, page) { ask(page, 'address'); },
};

const never = async () => (await chrome.storage.local.get({ never: [] })).never;

async function pending(page) {
  const key = 'typed' + page.tab, held = (await chrome.storage.session.get(key))[key];
  return held && held.site === page.origin && Date.now() - held.at < 300_000 ? held : null;
}

/** The PIN is asked for on a page of this extension, never inside a website, where the website could read it. */
function ask(page, what) {
  chrome.tabs.create({ url: chrome.runtime.getURL(`pin.html?${what}=${page.tab}`), openerTabId: page.tab });
}

chrome.runtime.onMessage.addListener((m, from, reply) => {
  // Only the top page of a tab, and its address comes from the browser, not from the message.
  if (from.id !== chrome.runtime.id || !from.tab || from.frameId !== 0 || !Object.hasOwn(answers, m.what)) return;
  answers[m.what](m, { tab: from.tab.id, origin: new URL(from.url).origin }).then(r => reply(r || {}), e => { console.error(e); reply({}); });
  return true;
});
chrome.tabs.onRemoved.addListener(id => { chrome.storage.session.remove('typed' + id); Scripts.left(id); });
