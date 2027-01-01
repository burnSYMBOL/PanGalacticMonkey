// Opens the passwords, then fills in or saves the one for the page that asked.
const q = new URLSearchParams(location.search), saving = q.has('save'), addressing = q.has('address'), tab = Number(q.get('save') || q.get('fill') || q.get('address'));
const $ = id => document.getElementById(id), say = t => $('news').textContent = t;

async function back() {
  await chrome.tabs.update(tab, { active: true }).catch(() => {});
  chrome.tabs.remove((await chrome.tabs.getCurrent()).id);
}

async function open() {
  const page = new URL((await chrome.tabs.get(tab)).url).origin;
  $('why').textContent = page.replace('https://', '');
  const all = await Vault.list();
  if (!all) return;
  document.querySelector('form').hidden = true;
  if (saving) {
    const key = 'typed' + tab, held = (await chrome.storage.session.get(key))[key];
    if (held && held.site === page) await Vault.add([held]);
    await chrome.storage.session.remove(key);
    return back();
  }
  if (addressing) {
    const mine = await Vault.addresses();
    const put = a => chrome.tabs.sendMessage(tab, { what: 'put', page, address: a.parts }, { frameId: 0 }).catch(() => {}).then(back);
    if (mine.length === 1) return put(mine[0]);
    $('title').textContent = mine.length ? 'Which address?' : 'No address saved';
    $('logins').replaceChildren(...mine.map(a => el('button', { className: 'row', onclick: () => put(a) }, el('span', { textContent: a.address }))));
    return (document.querySelector('#logins button') || $('cancel')).focus();
  }
  const fit = all.filter(l => Vault.fits(l.site, page));
  const fill = l => chrome.tabs.sendMessage(tab, { what: 'put', page, user: l.user, password: l.password }, { frameId: 0 }).catch(() => {}).then(back);
  if (fit.length === 1) return fill(fit[0]);
  $('title').textContent = fit.length ? 'Which one?' : 'No password saved for this site';
  $('logins').replaceChildren(...fit.map(l => el('button', { className: 'row', onclick: () => fill(l) }, el('span', { textContent: l.user || 'No name' }))));
  (document.querySelector('#logins button') || $('cancel')).focus();
}

document.querySelector('form').onsubmit = async e => {
  e.preventDefault();
  say('One moment\u2026');
  const wait = await Vault.unlock($('pin').value);
  $('pin').value = '';
  say(wait > 0 ? `Too many wrong PINs. Try again in ${wait} seconds.` : wait < 0 ? 'Wrong PIN' : '');
  if (!wait) open();
};
$('cancel').onclick = back;
settings().then(paint);
open();
