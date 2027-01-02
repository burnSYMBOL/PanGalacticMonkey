let s, view = { '#scripts': scripts, '#styles': styles }[location.hash] || main;
// The browser's menu opens this page with the way to its sync.
let made;
const link = /^#link-([\w-]{16,64})-(settings|passwords)$/.exec(location.hash);
if (link) {
  history.replaceState(null, '', location.pathname);
  view = link[2] === 'passwords' ? sharing : linked;
  made = Link.make(link[1]);
}
const $ = id => document.getElementById(id);
function say(t) { $('news').textContent = t; clearTimeout(say.t); say.t = setTimeout(() => $('news').textContent = '', 5000); }

const row = (name, note, value, act) => el('button', { className: 'row', onclick: () => Promise.resolve(act()).catch(e => say(e.message)) },
  el('span', {}, name, note ? el('small', { textContent: note }) : ''), el('b', { textContent: value || '' }));
const head = t => el('h2', { textContent: t });
const flip = (key, name, note) => row(name, note, s[key] ? 'ON' : 'OFF', () => chrome.storage.local.set({ [key]: !s[key] }).then(draw));

async function draw() {
  s = await settings();
  paint(s);
  const at = [...document.querySelectorAll('#rows button')].indexOf(document.activeElement), same = draw.last === view;
  $('rows').replaceChildren(...(await view()).flat());
  draw.last = view;
  const all = document.querySelectorAll('#rows button');
  (all[same && at >= 0 ? Math.min(at, all.length - 1) : 0])?.focus();
}
const to = v => () => { view = v; scrollTo(0, 0); return draw(); };

/** A color mixed with three sliders, or typed as a code. */
function color() {
  const code = el('input', { type: 'text', value: s.accent, maxLength: 7, autocomplete: 'off', ariaLabel: 'Color code' }), box = el('div', { className: 'swatch' });
  let [h, sat, l] = toHsl(s.accent);
  const show = c => { box.style.background = c; paint({ ...s, accent: c }); };
  const slider = (name, max, value, set) => {
    const i = el('input', { type: 'range', min: 0, max, value, step: max === 360 ? 5 : 2, ariaLabel: name });
    i.oninput = () => { set(Number(i.value)); code.value = toHex(h, sat, l); show(code.value); };
    return el('label', { className: 'slide' }, name, i);
  };
  show(s.accent);
  code.oninput = () => { if (/^#[0-9a-f]{6}$/i.test(code.value)) show(code.value); };
  return [head('Your own color'), box, slider('Color', 360, h, v => h = v), slider('Strength', 100, sat, v => sat = v), slider('Brightness', 100, l, v => l = v), code,
    row('Save', '', '', () => {
      const c = code.value.trim().replace(/^#?/, '#').toUpperCase();
      if (!/^#[0-9A-F]{6}$/.test(c)) throw new Error('A code has 6 letters or numbers, such as #40C0FF');
      return chrome.storage.local.set({ accent: c }).then(to(main));
    }), row('Cancel', '', '', to(main))];
}
function toHsl(hex) {
  const [r, g, b] = [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16) / 255), most = Math.max(r, g, b), least = Math.min(r, g, b), d = most - least, l = (most + least) / 2;
  const h = !d ? 0 : most === r ? (g - b) / d + (g < b ? 6 : 0) : most === g ? (b - r) / d + 2 : (r - g) / d + 4;
  return [h * 60, d ? d / (1 - Math.abs(2 * l - 1)) * 100 : 0, l * 100].map(Math.round);
}
function toHex(h, sat, l) {
  const a = sat / 100 * Math.min(l, 100 - l) / 100, f = n => { const k = (n + h / 30) % 12; return Math.round(255 * (l / 100 - a * Math.max(-1, Math.min(k - 3, 9 - k, 1)))).toString(16).padStart(2, '0'); };
  return ('#' + f(0) + f(8) + f(4)).toUpperCase();
}

async function background() {
  const field = el('input', { type: 'text', placeholder: 'https://example.com/picture.jpg', autocomplete: 'off' });
  const use = b => Pictures.setBackground(b).then(() => { say('It is behind your start page now'); return to(main)(); });
  return [head('Picture behind the start page'), row('Choose a picture\u2026', 'From this device. Many TVs have no file app: use an address there', '', () => Pictures.pick().then(use)),
    field, row('Get it from this address', '', '', () => Pictures.get(field.value.trim()).then(use)),
    ...await Pictures.background() ? [row('Remove the picture', '', '', () => Pictures.removeBackground().then(to(main)))] : [], row('Back', '', '', to(main))];
}

function startup() {
  const field = el('input', { type: 'text', placeholder: 'example.com', autocomplete: 'off' }), set = l => chrome.storage.local.set({ startup: l }).then(draw);
  return [head('Open at startup'), el('p', { textContent: 'These open when the browser starts, beside the tabs you had. The first one is shown. Choose one to remove it.' }),
    ...s.startup.map(u => row(u.replace(/^https?:\/\//, ''), '', 'Remove', () => set(s.startup.filter(x => x !== u)))),
    field, row('Add this address', '', '', () => {
      const u = field.value.trim().replace(/^(?!https?:\/\/)/i, 'https://');
      if (!field.value.trim() || !URL.canParse(u)) throw new Error('Type an address first');
      return set([...new Set([...s.startup, new URL(u).href])]);
    }), row('Add the open pages', '', '', async () => set([...new Set([...s.startup, ...(await chrome.tabs.query({})).map(t => t.url).filter(u => /^https?:/.test(u))])])), row('Back', '', '', to(main))];
}

async function scripts() {
  const field = el('input', { type: 'text', placeholder: 'https://example.com/name.user.js', autocomplete: 'off' });
  return [head('Userscripts'), ...Scripts.can() ? [] : [el('p', { textContent: 'Not allowed yet: open chrome://extensions, choose Hefty Monkey and turn on "Allow user scripts".' })],
    row('Find userscripts\u2026', 'Opens Greasy Fork. Choose Install there and Hefty asks first', '', () => location.href = 'https://greasyfork.org/en/scripts?sort=total_installs'),
    ...(await Scripts.all()).map(x => row(x.name, x.version ? 'Version ' + x.version : '', x.on ? 'ON' : 'OFF', to(() => script(x)))),
    field, row('Install from this address', '', '', () => {
      const u = field.value.trim();
      if (!/^https?:\/\//i.test(u) || !URL.canParse(u)) throw new Error('Type the whole address, with https://');
      location.href = 'install.html?' + encodeURIComponent(u);
    }), row('Back', '', '', to(main))];
}
async function styles() {
  const field = el('input', { type: 'text', placeholder: 'https://example.com/name.user.css', autocomplete: 'off' });
  return [head('Website styles'), ...Scripts.can() ? [] : [el('p', { textContent: 'Not allowed yet: open chrome://extensions, choose Hefty Monkey and turn on "Allow user scripts".' })],
    row('Find styles\u2026', 'Opens UserStyles.world. Choose Install there and Hefty asks first', '', () => location.href = 'https://userstyles.world/explore'),
    ...(await Styles.all()).map(x => row(x.name, x.version ? 'Version ' + x.version : '', x.on ? 'ON' : 'OFF', to(() => style(x)))),
    field, row('Install from this address', '', '', () => {
      const u = field.value.trim();
      if (!/^https?:\/\/[^?#]+\.user\.css([?#]|$)/i.test(u) || !URL.canParse(u)) throw new Error('Type the whole address. It ends with .user.css');
      location.href = 'install.html?' + encodeURIComponent(u);
    }), row('Back', '', '', to(main))];
}
const style = x => [head(x.name), el('p', { textContent: x.about }), row('Use it', 'On pages you open from now on', x.on ? 'ON' : 'OFF', () => Styles.setOn(x, !x.on).then(() => { x.on = !x.on; return draw(); })),
  ...x.url ? [row('Look for a newer version', '', '', () => location.href = 'install.html?' + encodeURIComponent(x.url))] : [], row('Remove', '', '', () => Styles.remove(x).then(to(styles))), row('Back', '', '', to(styles))];
const script = x => [head(x.name), el('p', { textContent: x.about }), row('Run it', 'On pages you open from now on', x.on ? 'ON' : 'OFF', () => Scripts.setOn(x, !x.on).then(() => { x.on = !x.on; return draw(); })),
  ...x.url ? [row('Look for a newer version', '', '', () => location.href = 'install.html?' + encodeURIComponent(x.url))] : [], row('Remove', 'With what it saved', '', () => Scripts.remove(x).then(to(scripts))), row('Back', '', '', to(scripts))];

const ADDONS = [['Dark Reader', 'Dark pages that keep their pictures', 'eimadpbcbfnmbkopoojfekhnkhdbieeh'], ['I still don\u2019t care about cookies', 'Answers cookie notices for you', 'edibdbjcniadpccecjdfdjjppcpchdlm'],
  ['Privacy Badger', 'Learns which companies follow you, and stops them', 'pkehgijcmpdhfbdbbnkijodmdjhbjlgp'], ['SponsorBlock', 'More choices for skipping parts of YouTube videos', 'mnjggcdmjocbbbhaepdhchncahnbgone'],
  ['Tampermonkey', 'For userscripts that need more than Hefty gives them', 'dhdgffkkebhmkfjojejmpbldmpobfkfo']];
const addons = () => [head('Suggested add-ons'), el('p', { textContent: 'Each opens in the Chrome Web Store. Add-ons need memory, so few are better on a stick.' }),
  ...ADDONS.map(([name, note, id]) => row(name, note, '', () => location.href = 'https://chromewebstore.google.com/detail/' + id)), row('Back', '', '', to(main))];

async function main() {
  return [
    head('YouTube'),
    flip('youtube', 'Block YouTube ads', 'Works next to uBlock Origin, in case that misses some. Also adds a "Keep watching" button when a video on another site stops'),
    flip('sponsors', 'Skip sponsors on YouTube', 'Asks SponsorBlock (sponsor.ajay.app) where they are'),
    head('Look'),
    el('div', { className: 'dots' }, ...Object.entries(COLORS).map(([name, c]) => {
      const b = el('button', { title: name, ariaLabel: name, ariaPressed: String(c === s.accent), onclick: () => chrome.storage.local.set({ accent: c }).then(draw) });
      b.style.setProperty('--c', c);
      return b;
    })),
    row('Your own color\u2026', '', Object.values(COLORS).includes(s.accent) ? '' : s.accent, to(color)),
    flip('light', 'Light pages', 'For the start page and this one'),
    flip('highlight', 'Highlight color on websites', 'Draws what the remote is on in the color above'),
    flip('frames', 'Count frames', 'Shows on a video how many pictures a second really arrive'),
    head('Start page'),
    flip('start', 'Start page with bookmark tiles', 'Takes the place of a new tab'),
    flip('most', 'Most visited websites', 'Below your tiles. Counted in this browser from now on; turning it off forgets them'),
    row('Picture behind the start page\u2026', '', await Pictures.background() ? 'ON' : 'OFF', to(background)),
    row('Open at startup\u2026', 'Several pages at once', s.startup.length ? String(s.startup.length) : '', to(startup)),
    row('Search engine of the start page', '', Object.keys(ENGINES).find(k => ENGINES[k] === s.search) || new URL(s.search).hostname, to(engines)),
    head('Websites'),
    row('Userscripts\u2026', 'Small programs that change websites', String((await Scripts.all()).length || ''), to(scripts)),
    row('Website styles\u2026', 'Another look for websites', String((await Styles.all()).length || ''), to(styles)),
    row('Suggested add-ons\u2026', 'Dark pages, cookie notices and more', '', to(addons)),
    head('Passwords and addresses'),
    row('Saved passwords and addresses\u2026', 'Encrypted on this device, behind your PIN', s.passwords ? 'ON' : 'OFF', to(passwords)),
    head('Moving between Slim, Chunky and Hefty'),
    row('Save a backup', 'Bookmarks, folders and settings. Slim and Chunky open the same file', '', () => Backup.save().then(n => say(`${n} bookmarks saved in Downloads`))),
    row('Restore a backup\u2026', 'From Slim, Chunky or Hefty', '', to(restore)),
  ];
}

function engines() {
  return [head('Search engine'), ...Object.entries(ENGINES).map(([name, u]) => row(name, '', u === s.search ? '\u25CF' : '', () => chrome.storage.local.set({ search: u }).then(to(main)))), row('Back', '', '', to(main))];
}

function restore() {
  const field = el('input', { type: 'text', placeholder: 'https://example.com/backup.json' });
  const read = async text => {
    const n = await Backup.restore(text);
    say(`${n} bookmarks added`);
    return to(main)();
  };
  return [head('Restore a backup'), el('p', { textContent: 'Your settings are replaced. Bookmarks are added to the ones you have. Only use backups you made yourself.' }),
    row('Choose a file\u2026', 'Needs a file app. Many TVs have none: there, use Bookmarks \u2192 Import in Hefty\u2019s own menu, which finds the file in Downloads', '', () => pick().then(read)),
    field, row('Get it from this address', '', '', async () => {
      const r = await fetch(go(field.value, s.search));
      if (!r.ok) throw new Error('The site answered ' + r.status);
      return read(await r.text());
    }), row('Back', '', '', to(main))];
}

function pick() {
  return new Promise(ok => {
    const f = $('file');
    f.value = '';
    f.onchange = () => f.files[0].text().then(ok);
    f.click();
  });
}

// ---- the same on other devices ----

async function linked() {
  await made;
  const ok = await Link.sync();
  return [head(ok ? 'Settings are synced' : 'That didn\u2019t work'), el('p', { textContent: ok ? 'Colors, the start page, YouTube, userscripts, styles and the sites where copying is allowed now follow your other devices, and theirs follow this one. It happens while both are open on the same Wi-Fi.'
    : 'The browser\u2019s sync didn\u2019t answer. Turn it on again in Hefty\u2019s menu.' }), row(ok ? 'Done' : 'Try again', '', '', ok ? to(main) : draw)];
}

const wrongPin = wait => { if (wait) throw new Error(wait > 0 ? `Too many wrong PINs. Try again in ${wait} seconds.` : 'Wrong PIN'); };
async function sharing() {
  await made;
  await Link.sync();
  const exists = await Vault.exists(), theirs = await Vault.waiting(), shared = await Vault.shared(), back = row('Not now', '', '', to(main));
  const pin = el('input', { type: 'password', inputMode: 'numeric', placeholder: 'PIN', autocomplete: 'off' });
  const press = (name, f) => row(name, '', '', async () => {
    say('One moment\u2026');
    wrongPin(await f());
    await chrome.storage.local.set({ passwords: true });
    say('');
    await Link.sync();
    return to(sharing)();
  });
  if (!exists && !theirs) return [head('Sync passwords'), el('p', { textContent: 'Nothing came from your other devices. If one has passwords already, turn on \u201cSync passwords\u201d there first, then look again. Or start here with a PIN.' }),
    row('Look again', '', '', draw), row('Choose a PIN here\u2026', '', '', to(() => passwords(sharing))), back];
  if (theirs) {
    // Its own are sealed again with the other key, so they have to be open.
    if (exists && !await Vault.list()) return [head('The PIN of this device'), el('p', { textContent: 'The next question is for the PIN of your other device.' }), pin, press('Unlock', () => Vault.unlock(pin.value)), back];
    return [head('The PIN of your other device'), el('p', { textContent: 'It opens the passwords here too from now on, in place of a PIN this device had.' }), pin, press('Sync', () => Vault.join(pin.value)), back];
  }
  if (!shared) return [head('The PIN of this device'), el('p', { textContent: 'Your other devices will ask for it once. Passwords go over encrypted, and only this PIN opens them.' }), pin, press('Sync', () => Vault.share(pin.value)), back];
  return [head('Passwords are synced'), el('p', { textContent: 'With your other devices on the same Wi-Fi, while both are open. Addresses stay on each device.' }), row('Done', '', '', to(passwords))];
}

async function passwords(then) {
  const after = () => typeof then === 'function' ? to(then)() : draw();
  const all = await Vault.list(), exists = await Vault.exists(), pin = el('input', { type: 'password', inputMode: 'numeric', placeholder: 'PIN', autocomplete: 'off' });
  if (!exists) {
    const twice = el('input', { type: 'password', inputMode: 'numeric', placeholder: 'The same PIN again', autocomplete: 'off' });
    return [head('Choose a PIN'), el('p', { textContent: 'At least 4 digits; longer is safer. Nobody can recover a forgotten PIN, and passwords are not part of backups.' }), pin, twice,
      row('Turn on', '', '', async () => {
        if (pin.value.length < 4) throw new Error('Use at least 4 digits');
        if (pin.value !== twice.value) throw new Error('The two are not the same');
        say('One moment\u2026');
        await Vault.create(pin.value);
        await chrome.storage.local.set({ passwords: true });
        say('');
        return after();
      }), row('Back', '', '', to(main))];
  }
  if (!all) {
    return [head('Saved passwords'), pin, row('Unlock', '', '', async () => {
      say('One moment\u2026');
      const wait = await Vault.unlock(pin.value);
      if (wait) throw new Error(wait > 0 ? `Too many wrong PINs. Try again in ${wait} seconds.` : 'Wrong PIN');
      say('');
      return draw();
    }), row('Forgot the PIN\u2026', 'Deletes the saved passwords, so you can start again', '', to(forget)), row('Back', '', '', to(main))];
  }
  return [head('Saved passwords'), flip('passwords', 'Offer to fill in and save'),
    ...await Vault.waiting() && (await chrome.storage.local.get('link')).link ? [row('Sync with your other device\u2026', 'Its passwords are waiting for its PIN', '', to(sharing))] : [],
    row('Import from another app\u2026', 'The file that Chrome, Firefox, Safari, Bitwarden, 1Password and others export', '', async () => {
      const n = await Vault.add(Vault.parse(await pick()));
      say(`${n} passwords added. Now delete the file: anyone can read it.`);
      return draw();
    }),
    row('Addresses\u2026', 'For checkouts. Opened only by your PIN', String((await Vault.addresses()).length || ''), to(addresses)),
    ...all.sort((a, b) => a.site.localeCompare(b.site)).map(l => row(l.site.replace('https://', ''), l.user, '', to(() => one(l)))),
    row('Lock now', '', '', () => Vault.lock().then(to(main))), row('Back', '', '', to(main))];
}

const PARTS = { name: 'Full name', street: 'Street and number', more: 'Apartment or floor', city: 'City', state: 'State or region', zip: 'ZIP or postal code', country: 'Country', phone: 'Phone', email: 'E-mail' };
async function addresses() {
  const mine = await Vault.addresses();
  if (!mine) return passwords();
  return [head('Addresses'), ...mine.map(a => row(a.address, [a.parts.street, a.parts.city].filter(Boolean).join(', '), '', to(() => address(a)))), row('+ Add an address\u2026', '', '', to(() => address(null))), row('Back', '', '', to(passwords))];
}
function address(a) {
  const field = (name, value) => el('input', { type: 'text', placeholder: name, ariaLabel: name, value: value || '', autocomplete: 'off' });
  const called = field('What you call it, such as Home', a?.address), parts = Object.entries(PARTS).map(([k, name]) => [k, field(name, a?.parts[k])]);
  return [head(a ? a.address : 'Add an address'), called, ...parts.map(p => p[1]), row('Save', '', '', async () => {
    await Vault.putAddress(a?.address, called.value.trim() || 'Home', Object.fromEntries(parts.map(([k, f]) => [k, f.value.trim()])));
    return to(addresses)();
  }), ...a ? [row('Remove', '', '', () => Vault.putAddress(a.address).then(to(addresses)))] : [], row('Cancel', '', '', to(addresses))];
}

function one(l) {
  let hidden = true;
  const shown = row('Password', '', '\u2022\u2022\u2022\u2022\u2022\u2022', () => { hidden = !hidden; shown.lastChild.textContent = hidden ? '\u2022\u2022\u2022\u2022\u2022\u2022' : l.password; });
  return [head(l.site), el('p', { textContent: l.user }), shown, row('Delete', '', '', () => Vault.remove(l.site, l.user).then(to(passwords))), row('Back', '', '', to(passwords))];
}

function forget() {
  return [head('Delete all saved passwords?'), el('p', { textContent: 'This can\u2019t be undone.' }), row('Cancel', '', '', to(passwords)),
    row('Delete them', '', '', () => Vault.forget().then(() => chrome.storage.local.set({ passwords: false })).then(to(main)))];
}
draw();
