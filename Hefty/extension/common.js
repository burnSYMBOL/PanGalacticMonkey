// Settings that the pages and the background share. Whatever costs memory or speed is off at first; the start page isn't one of those.
const DEFAULTS = { youtube: true, sponsors: false, highlight: false, start: true, passwords: false, frames: false, accent: '#6FCF87',
  light: false, most: false, startup: [], free: [], search: 'https://www.google.com/search?q=%s' };
const COLORS = { 'Monkey green': '#6FCF87', 'Bright green': '#3DFF71', Blue: '#4C8DFF', Sky: '#5AC8FA', Teal: '#2DD4BF', Purple: '#B07CFF', Pink: '#FF6FB5',
  Red: '#FF5C5C', Orange: '#FF9F2E', Yellow: '#FFD83D', White: '#FFFFFF' };
const ENGINES = { Google: 'https://www.google.com/search?q=%s', DuckDuckGo: 'https://duckduckgo.com/?q=%s', Bing: 'https://www.bing.com/search?q=%s',
  Brave: 'https://search.brave.com/search?q=%s', Startpage: 'https://www.startpage.com/sp/search?query=%s', Ecosia: 'https://www.ecosia.org/search?q=%s' };

const settings = () => chrome.storage.local.get(DEFAULTS);

function light(hex) {
  const p = [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16) / 255).map(v => v <= .03928 ? v / 12.92 : ((v + .055) / 1.055) ** 2.4);
  return .2126 * p[0] + .7152 * p[1] + .0722 * p[2];
}

/** The page's colors, in every page of this extension. Text on the highlight is black or white, whichever is easier to read. */
function paint(s) {
  const root = document.documentElement, l = light(s.accent);
  root.dataset.light = s.light;
  root.style.setProperty('--accent', s.accent);
  root.style.setProperty('--on', (l + .05) / .05 >= 1.05 / (l + .05) ? '#000' : '#fff');
}

function el(tag, more, ...inside) {
  const e = Object.assign(document.createElement(tag), more);
  e.append(...inside);
  return e;
}

/** An address stays one, other words are searched for. */
function go(text, search) {
  text = text.trim();
  if (/^https?:\/\//i.test(text)) return text;
  if (!/\s/.test(text) && /^([a-z0-9-]+\.)+[a-z]{2,}(:\d+)?([/?#].*)?$/i.test(text)) return 'https://' + text;
  return search.replace('%s', encodeURIComponent(text));
}

// The arrow keys of a remote move between the things that can be pressed.
document.addEventListener?.('keydown', e => {
  const way = { ArrowUp: [0, -1], ArrowDown: [0, 1], ArrowLeft: [-1, 0], ArrowRight: [1, 0] }[e.key], from = document.activeElement;
  if (!way || from.tagName === 'TEXTAREA' || /^(text|password|search|range)$/.test(from.type) && way[0]) return;
  const a = from === document.body ? { left: 0, right: 0, top: 0, bottom: 0 } : from.getBoundingClientRect();
  let best = null, least = Infinity;
  for (const x of document.querySelectorAll('button,input,a[href],select,textarea')) {
    const b = x.getBoundingClientRect();
    if (x === from || !b.width || x.disabled) continue;
    const dx = (b.left + b.right - a.left - a.right) / 2, dy = (b.top + b.bottom - a.top - a.bottom) / 2;
    const along = dx * way[0] + dy * way[1], aside = Math.abs(dx * way[1]) + Math.abs(dy * way[0]);
    if (along > 4 && along + aside * 2 < least) { least = along + aside * 2; best = x; }
  }
  if (!best) return;
  e.preventDefault();
  best.focus();
  best.scrollIntoView({ block: 'nearest' });
});
