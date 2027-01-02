// Says what a userscript or a style is and where it works, before anything is installed.
const $ = id => document.getElementById(id), url = decodeURIComponent(location.search.slice(1));
const row = (name, note, act) => el('button', { className: 'row', onclick: () => Promise.resolve(act()).catch(e => $('news').textContent = e.message) }, el('span', {}, name, note ? el('small', { textContent: note }) : ''));
const back = async () => history.length > 1 ? history.back() : chrome.tabs.remove((await chrome.tabs.getCurrent()).id);

(async () => {
  paint(await settings());
  const style = /\.user\.css$/i.test(url.split(/[?#]/)[0]), Kind = style ? Styles : Scripts;
  let s = null;
  try { s = Kind.parse(await Scripts.text(url), url); } catch (e) { $('about').textContent = e.message; }
  if (!s) {
    $('about').textContent ||= style ? 'This is not a style for websites.' : 'This is not a userscript.';
    return $('rows').append(row('Back', '', back));
  }
  const old = (await Kind.all()).find(o => o.name === s.name);
  $('name').textContent = s.name;
  $('about').textContent = [s.version && 'Version ' + s.version, s.by && 'by ' + s.by].filter(Boolean).join(' ');
  const where = style ? s.parts.every(p => p.on.length) ? [...new Set(s.parts.flatMap(p => p.on.map(o => o[1])))] : [] : s.plain;
  const rows = [el('p', { textContent: s.about }), el('p', { textContent: 'Works on: ' + (where.slice(0, 8).join(', ') || 'every website') + (where.length > 8 ? ` and ${where.length - 8} more` : '') }),
    el('p', { textContent: (style ? 'A style changes how these pages look.' : 'A userscript can read and change these pages, so only install ones you trust.') + ` It comes from ${new URL(url).hostname}.` })];
  if (!Scripts.can()) rows.push(el('p', { textContent: 'These are not allowed yet: open chrome://extensions, choose Hefty Monkey and turn on "Allow user scripts".' }));
  const go = row(old ? 'Update' : 'Install', old ? `You have version ${old.version || '?'}. Its settings stay` : '', async () => {
    $('news').textContent = 'One moment\u2026';
    const missing = await Kind.install(s);
    $('news').textContent = '';
    $('rows').replaceChildren(el('p', { textContent: missing.length ? `Installed, but a part could not be loaded: ${missing.join(', ')}` : 'Installed. It works on pages you open from now on.' }),
      row('Back', '', back), row(style ? 'All styles' : 'All userscripts', '', () => location.href = 'settings.html#' + (style ? 'styles' : 'scripts')));
    document.querySelector('.row').focus();
  });
  $('rows').append(...rows, go, row('Cancel', '', back));
  go.focus();
})();
