// Finds the sign-in form of a page for the app's saved passwords. Runs apart from the page's own scripts,
// and only when saving passwords is turned on.
(function () {
  if (!window.__monkey || __monkey.login) return;

  // As if it had been typed. The prototype's own setter, because some sites replace the one on the element.
  function put(el, text) {
    var kind = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement : el.tagName === 'SELECT' ? HTMLSelectElement : HTMLInputElement;
    Object.getOwnPropertyDescriptor(kind.prototype, 'value').set.call(el, text);
    el.dispatchEvent(new InputEvent('input', { bubbles: true, composed: true, inputType: 'insertText', data: text }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
  }

  // The password boxes in sight, and the box for the name in front of them.
  function signIn() {
    var name = null, sure = null, pass = [];
    document.querySelectorAll('input').forEach(function (el) {
      var r = el.getBoundingClientRect();
      if (r.width < 2 || r.height < 2 || el.disabled || getComputedStyle(el).visibility === 'hidden') return;
      if (el.type === 'password') pass.push(el);
      else if (!pass.length && /^(text|email|tel)$/.test(el.type)) {
        name = el;
        if (el.type === 'email' || /user|e-?mail|login/i.test(el.autocomplete + ' ' + el.name + ' ' + el.id)) sure = el;
      }
    });
    return { name: sure || (pass.length ? name : null), pass: pass };
  }

  __monkey.login = function () {
    var s = signIn(), typed = s.pass.filter(function (el) { return el.value; });
    var a = addressForm();
    return JSON.stringify({ form: s.pass.length > 0, address: !!(a.street || a.zip) && Object.keys(a).length > 2, user: s.name ? s.name.value : '',
      password: typed.length ? typed[typed.length - 1].value : '' }); // a new password comes after the old one
  };

  // ---- addresses ----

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

  __monkey.address = function (origin, coded) {
    if (location.origin !== origin) return 'none';
    var a = JSON.parse(decodeURIComponent(coded)), form = addressForm(), any = false;
    var cut = (a.name || '').trim().lastIndexOf(' ');
    a.first = cut < 0 ? a.name : a.name.trim().slice(0, cut);
    a.last = cut < 0 ? '' : a.name.trim().slice(cut + 1);
    if (form.street && form.street.tagName === 'TEXTAREA' && !form.more && a.more) a.street += '\n' + a.more;
    Object.keys(form).forEach(function (k) {
      if (!a[k]) return;
      any = true;
      if (form[k].tagName === 'SELECT') choose(form[k], a[k], k === 'country');
      else put(form[k], a[k]);
    });
    return any ? 'ok' : 'none';
  };

  __monkey.fill = function (origin, user, password) {
    var s = signIn();
    if (location.origin !== origin || !s.pass.length) return 'none';
    if (s.name && user && !s.name.readOnly) put(s.name, decodeURIComponent(user));
    put(s.pass[0], decodeURIComponent(password));
    return 'ok';
  };
})();
