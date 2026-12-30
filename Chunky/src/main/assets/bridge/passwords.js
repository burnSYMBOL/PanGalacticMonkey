// Finds the sign-in form of a page for the app's saved passwords. Runs apart from the page's own scripts,
// and only when saving passwords is turned on.
(function () {
  if (!window.__monkey || __monkey.login) return;

  // As if it had been typed. The prototype's own setter, because some sites replace the one on the element.
  function put(el, text) {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(el, text);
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
    return JSON.stringify({ form: s.pass.length > 0, user: s.name ? s.name.value : '',
      password: typed.length ? typed[typed.length - 1].value : '' }); // a new password comes after the old one
  };

  __monkey.fill = function (origin, user, password) {
    var s = signIn();
    if (location.origin !== origin || !s.pass.length) return 'none';
    if (s.name && user && !s.name.readOnly) put(s.name, decodeURIComponent(user));
    put(s.pass[0], decodeURIComponent(password));
    return 'ok';
  };
})();
