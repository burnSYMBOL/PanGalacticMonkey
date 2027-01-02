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
    const mine = (await Scripts.all()).filter(x => x.match.some(r => new RegExp(r, 'i').test(tab.url)) && !x.exclude.some(r => new RegExp(r, 'i').test(tab.url)));
    // What the scripts of this page offer comes first: that is what someone opens this for.
    const names = Object.fromEntries(mine.map(x => [x.id, x.name]));
    for (const c of await Scripts.commands(tab.id)) rows.push(row(c.name, names[c.id] || 'Userscript', '', () => Scripts.press(tab.id, c).then(close)));
    for (const x of mine) rows.push(row(x.name, 'Userscript. Load the page again after changing it', x.on ? 'ON' : 'OFF', () => Scripts.setOn(x, !x.on).then(draw)));
    for (const x of await Styles.all()) if (Styles.on(x, tab.url)) rows.push(row(x.name, 'Style. Load the page again after changing it', x.on ? 'ON' : 'OFF', () => Styles.setOn(x, !x.on).then(draw)));
  }
  rows.push(row('All settings\u2026', '', '', () => { chrome.runtime.openOptionsPage(); close(); }));
  $('rows').replaceChildren(...rows);
  rows[0].focus();
}
draw();
