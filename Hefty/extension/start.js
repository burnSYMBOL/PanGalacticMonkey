// The start page of Slim and Chunky, for Hefty: a search field and a tile for each bookmark, folder by folder. Works without internet.
const COLOURS = ['#7B3FE4', '#0077C2', '#00897B', '#D84315', '#C2185B', '#5D6D00', '#455A9C'], $ = id => document.getElementById(id);
let s, path = [], roots = [];

async function show(focus) {
  roots = (await chrome.bookmarks.getTree())[0].children;
  const tiles = [], at = path.at(-1), marks = {};
  // The outermost folders are the browser's own, so what is in them goes together.
  let inside;
  try { inside = at ? (await chrome.bookmarks.getSubTree(at.id))[0].children : roots.flatMap(f => f.children || []); }
  catch { path.pop(); return show(); } // the folder was removed elsewhere
  $('where').textContent = at ? at.title : 'PanGalactic Monkey';
  if (at) tiles.push(tile('\u2190', 'Back', '', () => { path.pop(); show(true); }));
  for (const b of inside.filter(b => b.children)) tiles.push(tile('\u{1F4C1}', b.title || 'Folder', '', () => { path.push(b); show(true); }, b));
  for (const b of inside) {
    if (!/^https?:/.test(b.url)) continue;
    const host = new URL(b.url).hostname.replace(/^www\./, ''), name = b.title.trim() || host;
    tiles.push(marks[b.url] = site(name, host, b.url, b));
  }
  tiles.push(tile('+', 'Add a tile', '', () => edit()));
  if (!at) tiles.push(tile('\u2699', 'Hefty Monkey', '', () => chrome.runtime.openOptionsPage()));
  // Before they are shown, so nothing flickers.
  const pictures = await Pictures.of(Object.keys(marks));
  for (const u in pictures) { marks[u].style.backgroundImage = `url(${pictures[u]})`; marks[u].classList.add('pictured'); }
  $('tiles').replaceChildren(...tiles);
  const most = at || !s.most ? [] : await visited(marks);
  $('mostname').hidden = !most.length;
  $('most').replaceChildren(...most.map(m => { const host = new URL(m.url).hostname.replace(/^www\./, ''); return site(m.title || host, host, m.url); }));
  if (focus) tiles[0].focus();
}

async function visited(marks) {
  const { visits = {} } = await chrome.storage.local.get('visits'), known = new Set(Object.keys(marks).map(u => new URL(u).origin));
  return Object.entries(visits).filter(([u]) => !known.has(u)).sort((a, b) => b[1].n - a[1].n || b[1].at - a[1].at).slice(0, 10).map(([url, v]) => ({ url, title: v.title }));
}

const site = (name, host, url, mark) => tile([...name][0].toUpperCase(), name, COLOURS[[...host].reduce((n, c) => (n * 31 + c.charCodeAt(0)) >>> 0, 0) % COLOURS.length], url, mark);

function tile(sign, name, colour, to, mark) {
  const link = typeof to === 'string', t = el(link ? 'a' : 'button', { className: colour ? 'tile' : 'tile plain', title: name }, el('i', { textContent: sign }), el('span', { textContent: name }));
  if (colour) t.style.setProperty('--c', colour);
  if (link) t.href = to; else t.onclick = to;
  // Holding a finger, the mouse's right button and a remote's menu button all arrive here.
  if (mark) t.oncontextmenu = e => { e.preventDefault(); menu(mark); };
  return t;
}

function ask(title, ...inside) {
  $('ask').replaceChildren(el('h2', { textContent: title }), ...inside);
  if (!$('ask').open) $('ask').showModal();
}
const choice = (text, run) => el('button', { type: 'button', className: 'row', onclick: async () => { $('ask').close(); await run(); } }, el('span', { textContent: text }));

/** Moves by one tile of the same kind, as folders are always shown first. */
async function move(b, by) {
  const all = (await chrome.bookmarks.getChildren(b.parentId)), same = all.filter(x => !x.url === !b.url), to = same[same.findIndex(x => x.id === b.id) + by];
  // The place is counted before the tile leaves its old one.
  if (to) await chrome.bookmarks.move(b.id, { parentId: b.parentId, index: all.findIndex(x => x.id === to.id) + (by > 0 ? 1 : 0) });
  show();
}

function menu(b) {
  ask(b.title || b.url, choice(b.url ? 'Edit' : 'Rename', () => edit(b)), choice('Move left', () => move(b, -1)), choice('Move right', () => move(b, 1)), ...b.url ? [choice('Picture\u2026', () => picture(b))] : [],
    choice('Remove\u2026', () => ask(b.url ? 'Remove this bookmark?' : 'Remove this folder and everything in it?', choice('Remove', async () => {
      await (b.url ? chrome.bookmarks.remove(b.id) : chrome.bookmarks.removeTree(b.id));
      show();
    }), choice('Cancel', () => {}))), choice('Cancel', () => {}));
}

async function picture(b) {
  const field = el('input', { type: 'text', placeholder: 'Address of a picture', autocomplete: 'off', inputMode: 'url' });
  const use = async get => {
    try { await Pictures.set(b.url, await get()); } catch (e) { return ask(e.message, choice('OK', () => picture(b))); }
    show();
  };
  const form = el('form', {}, field, el('button', { className: 'row' }, el('span', { textContent: 'Get it from this address' })));
  form.onsubmit = e => { e.preventDefault(); if (field.value.trim()) { $('ask').close(); use(() => Pictures.get(field.value.trim())); } };
  ask('Picture of the tile', choice('Choose a picture\u2026', () => use(Pictures.pick)), form,
    ...(await Pictures.of([b.url]))[b.url] ? [choice('Remove the picture', () => Pictures.remove(b.url).then(() => show()))] : [], choice('Cancel', () => {}));
}

function edit(b) {
  const name = el('input', { type: 'text', placeholder: 'Name', value: b ? b.title : '', autocomplete: 'off' });
  const address = el('input', { type: 'text', placeholder: 'Address, such as example.com', value: b && b.url || '', autocomplete: 'off', inputMode: 'url' });
  const folder = b && !b.url, form = el('form', { method: 'dialog' }, ...folder ? [name] : [address, name], el('button', { className: 'row' }, el('span', { textContent: 'Save' })), choice('Cancel', () => {}));
  form.onsubmit = async e => {
    e.preventDefault();
    const url = folder ? '' : address.value.trim().replace(/^(?!https?:\/\/)/i, 'https://');
    if (!folder && (!URL.canParse(url) || !address.value.trim())) return address.focus();
    const title = name.value.trim() || (folder ? b.title : new URL(url).hostname.replace(/^www\./, ''));
    if (b && !folder) await Pictures.move(b.url, new URL(url).href);
    if (b) await chrome.bookmarks.update(b.id, folder ? { title } : { title, url });
    // Without a folder, Chromium puts a new bookmark into its "other" one.
    else await chrome.bookmarks.create({ title, url, ...path.length ? { parentId: path.at(-1).id } : {} });
    $('ask').close();
    show();
  };
  ask(!b ? 'Add a tile' : folder ? 'Rename the folder' : 'Edit the tile', form);
}

function engine() {
  const name = Object.keys(ENGINES).find(k => ENGINES[k] === s.search) || new URL(s.search).hostname;
  $('engine').textContent = name + ' \u25BE';
  $('find').placeholder = `Search with ${name} or enter an address`;
}
$('engine').onclick = () => ask('Search with', ...Object.keys(ENGINES).map(k => choice(k, async () => {
  await chrome.storage.local.set({ search: s.search = ENGINES[k] });
  engine();
})));
$('search').onsubmit = e => {
  e.preventDefault();
  const text = $('find').value;
  if (text.trim()) location.href = go(text, s.search);
};
settings().then(async x => {
  paint(s = x);
  engine();
  const back = await Pictures.background();
  if (back) { document.body.style.backgroundImage = `linear-gradient(#0006, #0006), url(${back})`; document.body.classList.add('pictured'); }
  show();
});
