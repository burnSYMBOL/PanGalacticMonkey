// What can be done with the page in front.
const $ = id => document.getElementById(id);
function say(t) { $('news').textContent = t; }
const row = (name, note, value, act) => el('button', { className: 'row', onclick: () => Promise.resolve(act()).catch(e => say(e.message)) },
  el('span', {}, name, note ? el('small', { textContent: note }) : ''), el('b', { textContent: value || '' }));

async function draw() {
  const s = await settings(), [tab] = await chrome.tabs.query({ active: true, lastFocusedWindow: true }), rows = [];
  paint(s);
  const web = tab && /^https?:/.test(tab.url || '');
  if (web && !(await chrome.bookmarks.search({ url: tab.url })).length) {
    rows.push(row('Add to the start page', 'As a tile, and to your bookmarks', '', async () => {
      await chrome.bookmarks.create({ title: tab.title, url: tab.url });
      say('It is on your start page now');
      return draw();
    }));
  }
  if (web) {
    const host = new URL(tab.url).hostname.replace(/^www\./, ''), free = s.free.includes(host);
    const copying = row('Allow copying on this site', 'For sites that stop you from selecting or holding. The page loads again', free ? 'ON' : 'OFF', async () => {
      await chrome.storage.local.set({ free: free ? s.free.filter(h => h !== host) : [...s.free, host] });
      // The background needs a moment to put it in place.
      setTimeout(() => chrome.tabs.reload(tab.id).then(close), 400);
    });
    const mine = (await Scripts.all()).filter(x => x.match.some(r => new RegExp(r, 'i').test(tab.url)) && !x.exclude.some(r => new RegExp(r, 'i').test(tab.url)));
    // What the scripts of this page offer comes first: that is what someone opens this for.
    const names = Object.fromEntries(mine.map(x => [x.id, x.name]));
    for (const c of await Scripts.commands(tab.id)) rows.push(row(c.name, names[c.id] || 'Userscript', '', () => Scripts.press(tab.id, c).then(close)));
    for (const x of mine) rows.push(row(x.name, 'Userscript. Load the page again after changing it', x.on ? 'ON' : 'OFF', () => Scripts.setOn(x, !x.on).then(draw)));
    rows.push(copying);
    for (const x of await Styles.all()) if (Styles.on(x, tab.url)) rows.push(row(x.name, 'Style. Load the page again after changing it', x.on ? 'ON' : 'OFF', () => Styles.setOn(x, !x.on).then(draw)));
  }
  rows.push(row('All settings\u2026', '', '', () => { chrome.runtime.openOptionsPage(); close(); }));
  $('rows').replaceChildren(...rows);
  rows[0].focus();
}
draw();
