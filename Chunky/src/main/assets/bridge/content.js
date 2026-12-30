// Carries calls between the app and page.js. Idle until the app asks for something.
(function () {
  function connect() {
    var port = browser.runtime.connectNative('browser');
    port.onMessage.addListener(function (m) {
      var out = null;
      try { out = window.__monkey[m.fn].apply(null, JSON.parse(m.args)); } catch (e) {}
      port.postMessage({ id: m.id, out: out });
    });
  }
  // Parts that only some people turn on, such as passwords.js. The app sends them when a page needs them.
  window.__monkey.add = function (code) {
    new Function(decodeURIComponent(code))();
    return 'ok';
  };
  connect();
  // The connection is cut when a page is kept for Back, so it is made again on return.
  addEventListener('pageshow', function (e) { if (e.persisted) connect(); });
})();
