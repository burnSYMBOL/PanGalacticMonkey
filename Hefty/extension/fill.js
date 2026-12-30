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
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(e, text);
    e.dispatchEvent(new InputEvent('input', { bubbles: true, composed: true, inputType: 'insertText', data: text }));
    e.dispatchEvent(new Event('change', { bubbles: true }));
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
      b.style.cssText = 'all:initial;font:600 18px system-ui;padding:8px 16px;border:0;border-radius:10px;background:#3dff71;color:#000;cursor:pointer';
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
    const f = form();
    if (!f.pass.length) return;
    if (f.name && m.user && !f.name.readOnly) put(f.name, m.user);
    put(f.pass[0], m.password);
    last = m.password;
  });

  look();
  let soon = 0;
  addEventListener('focusin', e => { if (e.target.type === 'password') { clearTimeout(soon); soon = setTimeout(look, 200); } });
  setTimeout(look, 2500); // forms that come later
})();
