// YouTube's page ends full screen by itself when the window gets as small as Android's small window for videos.
// In a window that low, this has a page stay in full screen. Android ends it, not the page.
(function () {
  var page = window.wrappedJSObject, p = page.Document.prototype;
  if (window.__monkey.small) return;
  window.__monkey.small = true;
  ['exitFullscreen', 'mozCancelFullScreen'].forEach(function (name) {
    var leave = p[name];
    if (leave) p[name] = exportFunction(function () {
      return innerHeight < 260 ? page.Promise.resolve() : leave.call(page.document);
    }, page);
  });
})();
