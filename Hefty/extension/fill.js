// Finds a page's sign-in form. Offers to fill it in, and to save what was typed. Knows no passwords itself.
(() => {
  let shown = null, last = null, dismissed = false;
  const tell = m => chrome.runtime.sendMessage(m).catch(() => ({}));

  function form() {
    let name = null, sure = null;
    const pass = [];
    for (const e of document.querySelectorAll('input')) {
      const r = e.getBoundingClientRect();
      if (r.width < 2 || r.height < 2 || e.disabled || getComputedStyle(e).visibility === 'hidden') continue;
      if (e.type === 'password') pass.push(e);
      else if (!pass.length && /^(text|email|tel)$/.test(e.type)) {
        name = e;
        if (e.type === 'email' || /user|e-?mail|login/i.test(e.autocomplete + ' ' + e.name + ' ' + e.id)) sure = e;
      }
    }
    return { name: sure || (pass.length ? name : null), pass };
  }

  function put(e, text) {
    const kind = e.tagName === 'TEXTAREA' ? HTMLTextAreaElement : e.tagName === 'SELECT' ? HTMLSelectElement : HTMLInputElement;
    Object.getOwnPropertyDescriptor(kind.prototype, 'value').set.call(e, text);
    e.dispatchEvent(new InputEvent('input', { bubbles: true, composed: true, inputType: 'insertText', data: text }));
    e.dispatchEvent(new Event('change', { bubbles: true }));
  }

  // ---- addresses, the way Chunky does it ----

  // For each part: what sites that follow the standard call it, and what the others tend to.
  var PARTS = [
    ['email', /^email$/, /e-?mail/i],
    ['first', /^given-name$/, /first.?name|given.?name|vorname|pr[e\u00E9]nom/i],
    ['last', /^family-name$/, /last.?name|surname|family.?name|nachname/i],
    ['more', /^address-line2$/, /address.?(line)?.?2|apartment|apt|suite|floor/i],
    ['zip', /^postal-code$/, /zip|post.?(al)?.?code|plz/i],
    ['country', /^country(-name)?$/, /country|^land$/i],
    ['state', /^address-level1$/, /state|province|region|county/i],
    ['city', /^address-level2$/, /city|town|locality|suburb/i],
    ['street', /^(address-line1|street-address)$/, /address.?(line)?.?1|street|^address$|stra(ss|\u00DF)e/i],
    ['phone', /^tel(-national)?$/, /phone|mobile|^tel$/i],
    ['name', /^name$/, /full.?name|your.?name|recipient|^name$/i]
  ];

  function addressForm() {
    var found = {};
    document.querySelectorAll('input,textarea,select').forEach(function (el) {
      if (el.disabled || el.readOnly || !/^(text|email|tel|number|textarea|select-one)$/.test(el.type)) return;
      var r = el.getBoundingClientRect();
      if (r.width < 2 || r.height < 2 || getComputedStyle(el).visibility === 'hidden') return;
      var standard = (el.getAttribute('autocomplete') || '').trim().toLowerCase().split(/\s+/).pop();
      if (/^(cc-|one-time|username|new-|current-)/.test(standard)) return;
      var known = PARTS.filter(function (p) { return p[1].test(standard); })[0];
      if (!known) {
        var words = [el.name, el.id, el.placeholder, el.getAttribute('aria-label'), el.labels && el.labels[0] ? el.labels[0].textContent.trim() : ''];
        if (/card|cvc|cvv|search|coupon|promo/i.test(words.join(' '))) return;
        known = PARTS.filter(function (p) { return words.some(function (w) { return w && p[2].test(w); }); })[0];
      }
      if (known && !found[known[0]]) found[known[0]] = el;
    });
    return found;
  }

  function same(a, b) { return a.trim().toLowerCase() === b.trim().toLowerCase(); }

  function choose(el, text, country) {
    var names = null;
    try { names = country && new Intl.DisplayNames(['en'], { type: 'region' }); } catch (e) {}
    var hit = Array.prototype.filter.call(el.options, function (o) {
      if (same(o.text, text) || same(o.value, text)) return true;
      try { return names && /^[A-Z]{2}$/.test(o.value) && same(names.of(o.value), text); } catch (e) { return false; }
    })[0];
    if (hit) put(el, hit.value);
  }

  function fillAddress(parts) {
    var a = Object.assign({}, parts), form = addressForm();
    var cut = (a.name || '').trim().lastIndexOf(' ');
    a.first = cut < 0 ? a.name : a.name.trim().slice(0, cut);
    a.last = cut < 0 ? '' : a.name.trim().slice(cut + 1);
    if (form.street && form.street.tagName === 'TEXTAREA' && !form.more && a.more) a.street += '\n' + a.more;
    Object.keys(form).forEach(function (k) {
      if (!a[k]) return;
      if (form[k].tagName === 'SELECT') choose(form[k], a[k], k === 'country');
      else put(form[k], a[k]);
    });
  }

  /** A line at the bottom of the page. Only real presses count, not ones a page makes up. */
  function offer(text, buttons) {
    hide();
    shown = document.createElement('div');
    shown.style.cssText = 'all:initial;position:fixed;z-index:2147483647;left:0;right:0;bottom:24px;display:flex;justify-content:center;pointer-events:none';
    const box = document.createElement('div');
    box.style.cssText = 'all:initial;pointer-events:auto;display:flex;flex-wrap:wrap;gap:10px;align-items:center;margin:0 16px;padding:12px 16px;border-radius:14px;background:#1f1147;color:#fff;font:500 18px system-ui;box-shadow:0 4px 24px #0009';
    box.append(text);
    for (const [label, act] of buttons) {
      const b = document.createElement('button');
      b.textContent = label;
      b.type = 'button';
      b.style.cssText = 'all:initial;font:600 18px system-ui;padding:8px 16px;border:0;border-radius:10px;background:#6fcf87;color:#000;cursor:pointer';
      b.addEventListener('click', e => { if (e.isTrusted) { hide(); act(); } });
      b.addEventListener('focus', () => b.style.outline = '3px solid #fff');
      b.addEventListener('blur', () => b.style.outline = '');
      box.append(b);
    }
    shown.append(box); // not in a shadow root: a remote's arrow keys don't find their way into one
    document.documentElement.append(shown);
  }
  function hide() { shown?.remove(); shown = null; }

  async function look() {
    if (dismissed || shown) return;
    const f = form(), r = await tell({ what: 'form' });
    if (r.save) {
      offer(`Save the password of ${r.save} for ${location.hostname}?`, [['Save', () => tell({ what: 'save' })],
        ['Not now', () => tell({ what: 'skip' })], ['Never here', () => tell({ what: 'skip', never: true })]]);
    } else if (f.pass.length && r.on && (r.locked || r.count)) {
      offer('Hefty Monkey', [[r.locked ? 'Unlock and fill in' : 'Fill in', () => tell({ what: 'fill' })], ['Not now', () => dismissed = true]]);
    } else if (r.on && r.addresses) {
      const a = addressForm();
      if ((a.street || a.zip) && Object.keys(a).length > 2) offer('Hefty Monkey', [['Fill in your address', () => tell({ what: 'address' })], ['Not now', () => dismissed = true]]);
    }
  }

  function typed() {
    const f = form(), p = f.pass.filter(e => e.value).pop(); // a new password comes after the old one
    if (p && p.value !== last) tell({ what: 'typed', user: f.name ? f.name.value : '', password: p.value });
    if (p) last = p.value;
  }
  addEventListener('submit', typed, true);
  addEventListener('keydown', e => { if (e.key === 'Enter' && e.target.type === 'password') typed(); }, true);
  addEventListener('click', e => { if (e.target.closest?.('button,[type=submit],[role=button]')) typed(); }, true);

  // Answered only by this extension's PIN page, with the address the login belongs to.
  chrome.runtime.onMessage.addListener((m, from) => {
    if (from.id !== chrome.runtime.id || m.what !== 'put' || m.page !== location.origin) return;
    if (m.address) return fillAddress(m.address);
    const f = form();
    if (!f.pass.length) return;
    if (f.name && m.user && !f.name.readOnly) put(f.name, m.user);
    put(f.pass[0], m.password);
    last = m.password;
  });

  look();
  let soon = 0;
  addEventListener('focusin', e => { if (e.target.type === 'password' || /address|street|postal|zip/i.test(e.target.autocomplete + ' ' + e.target.name + ' ' + e.target.id)) { clearTimeout(soon); soon = setTimeout(look, 200); } });
  setTimeout(look, 2500); // forms that come later
})();
