let s, view = main;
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
    flip('light', 'Light pages', 'For the start page and this one'),
    flip('highlight', 'Highlight color on websites', 'Draws what the remote is on in the color above'),
    flip('start', 'Start page with bookmark tiles', 'Takes the place of a new tab'),
    row('Search engine of the start page', '', Object.keys(ENGINES).find(k => ENGINES[k] === s.search) || new URL(s.search).hostname, to(engines)),
    head('Passwords'),
    row('Saved passwords\u2026', 'Encrypted on this device, behind your PIN', s.passwords ? 'ON' : 'OFF', to(passwords)),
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

async function passwords() {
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
        return draw();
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
    row('Import from another app\u2026', 'The file that Chrome, Firefox, Safari, Bitwarden, 1Password and others export', '', async () => {
      const n = await Vault.add(Vault.parse(await pick()));
      say(`${n} passwords added. Now delete the file: anyone can read it.`);
      return draw();
    }),
    ...all.sort((a, b) => a.site.localeCompare(b.site)).map(l => row(l.site.replace('https://', ''), l.user, '', to(() => one(l)))),
    row('Lock now', '', '', () => Vault.lock().then(to(main))), row('Back', '', '', to(main))];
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
