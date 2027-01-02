// Only on sites someone chose: lets people select, hold and copy where the site forbids it. Runs before the site's own
// listeners, because it listens at the very top, and does nothing but keep the event from them.
(function () {
  if (window.monkeyFree) return;
  window.monkeyFree = true;
  ['contextmenu', 'selectstart', 'copy', 'cut', 'dragstart'].forEach(function (kind) {
    window.addEventListener(kind, function (e) { e.stopImmediatePropagation(); }, true);
  });
  var s = document.createElement('style');
  s.textContent = '*,*::before,*::after{user-select:text!important;-moz-user-select:text!important;-webkit-user-select:text!important;-webkit-touch-callout:default!important}';
  (document.head || document.documentElement).appendChild(s);
})();
