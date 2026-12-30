// Search field and a tile for each bookmark, folder by folder. Works without internet.
let s, path = [];

async function show() {
  const tree = await chrome.bookmarks.getTree(), tiles = [];
  // The outermost folders are the browser's own, so what is in them goes together.
  const at = path.at(-1), inside = at ? (await chrome.bookmarks.getSubTree(at.id))[0].children : tree[0].children.flatMap(f => f.children || []);
  document.getElementById('where').textContent = at ? at.title : 'Hefty';
  if (at) tiles.push(tile('\u2190', 'Back', 260, () => { path.pop(); show(); }));
  for (const b of inside) {
    if (b.children) tiles.push(tile('\u{1F4C1}', b.title || 'Folder', 260, () => { path.push(b); show(); }));
    else if (/^https?:/.test(b.url)) {
      const host = new URL(b.url).hostname.replace(/^www\./, '');
      tiles.push(tile(host[0].toUpperCase(), b.title || host, [...host].reduce((n, c) => (n * 31 + c.charCodeAt(0)) % 360, 7), b.url));
    }
  }
  if (!at) tiles.push(tile('\u2699', 'Hefty Monkey', 200, () => chrome.runtime.openOptionsPage()));
  document.getElementById('tiles').replaceChildren(...tiles);
  if (at) document.querySelector('.tile').focus();
}

function tile(sign, name, hue, to) {
  const icon = el('i', { textContent: sign }), t = el(typeof to === 'string' ? 'a' : 'button', { className: 'tile', title: name }, icon, el('span', { textContent: name }));
  icon.style.setProperty('--h', hue);
  if (typeof to === 'string') t.href = to;
  else t.onclick = to;
  return t;
}

document.querySelector('form').onsubmit = e => {
  e.preventDefault();
  const text = document.getElementById('find').value;
  if (text.trim()) location.href = go(text, s.search);
};
settings().then(x => { paint(s = x); show(); });
