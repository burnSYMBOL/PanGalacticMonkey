// Carries colors.js's question to the app, and the answer back. colors.js runs in the page, which can't reach the app.
document.addEventListener('monkey-recolor', function (e) {
  var answer = function (on) { document.dispatchEvent(new CustomEvent('monkey-recolored', { detail: on })); };
  browser.runtime.sendNativeMessage('browser', e.detail === true ? 'on' : 'off').then(function (r) {
    answer(r === 'on');
  }, function () { answer(false); });
});
