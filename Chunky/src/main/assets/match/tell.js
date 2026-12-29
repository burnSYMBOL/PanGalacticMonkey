// Carries match.js's number to the app. match.js runs in the page, which can't reach the app.
document.addEventListener('monkey-rate', function (e) {
  if (typeof e.detail === 'number') browser.runtime.sendNativeMessage('browser', String(e.detail)).catch(function () { });
});
