// For devices that can't keep up with a site's best video. Runs in the page itself, before the site's own code.
// Players ask what the browser can play before they choose a video. Here the answer is no to more than 30 frames a
// second, which Gecko drops nearly all of when it falls behind, and to AV1, which many sticks decode without a chip.
(function () {
  'use strict';
  function heavy(type) {
    if (/\bav01\b/i.test(type)) return true;
    var rate = /framerate="?([\d.]+)/i.exec(type);
    return !!rate && tooFast(+rate[1]);
  }
  function tooFast(rate) { return rate > 31; }

  function wrap(owner, name, answer) {
    if (!owner || typeof owner[name] !== 'function') return;
    owner[name] = new Proxy(owner[name], {
      apply: function (f, self, args) {
        var no = answer(args[0]);
        return no === undefined ? Reflect.apply(f, self, args) : no;
      }
    });
  }

  ['MediaSource', 'ManagedMediaSource'].forEach(function (name) {
    wrap(window[name], 'isTypeSupported', function (type) { return heavy(String(type)) ? false : undefined; });
  });
  wrap(HTMLMediaElement.prototype, 'canPlayType', function (type) { return heavy(String(type)) ? '' : undefined; });
  wrap(window.MediaCapabilities && MediaCapabilities.prototype, 'decodingInfo', function (asked) {
    var v = asked && asked.video;
    if (!v || !(heavy(String(v.contentType)) || tooFast(+v.framerate))) return undefined;
    return Promise.resolve({ supported: false, smooth: false, powerEfficient: false, keySystemAccess: null, configuration: asked });
  });
})();
