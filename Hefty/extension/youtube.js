// Keeps adverts out of YouTube. Runs in the page itself, before any of YouTube's own code.
//
// YouTube sends its adverts from the same servers as its videos, so blocking addresses can't stop
// them. Instead the lists of adverts are taken out of the data before the player reads them.
// The places to look are the ones that uBlock Origin's filters (GPL-3.0) cover:
// https://github.com/uBlockOrigin/uAssets/blob/master/filters/quick-fixes.txt
(function () {
  'use strict';
  if (!/(^|\.)(youtube|youtubekids|youtube-nocookie)\.com$/.test(location.hostname)) return;

  var LISTS = ['adPlacements', 'adSlots', 'playerAds', 'adBreakHeartbeatParams'];
  var MARKS = /"(?:adPlacements|adSlots|playerAds|adSlotRenderer|promotedVideoRenderer|adClientParams)"/;
  // The answers that can carry adverts: a video, the page around it, lists of videos and Shorts.
  var ANSWERS = /\/youtubei\/v1\/(?:player|get_watch|next|browse|search|reel|navigation)|\/(?:watch|playlist)\?|\/get_video_info/;

  var isArray = Array.isArray;
  var parse = JSON.parse;
  var has = Function.prototype.call.bind(Object.prototype.hasOwnProperty);

  /** True for an entry of a list of videos that is an advert. */
  function isAdvert(e) {
    if (!e || typeof e !== 'object') return false;
    if (e.adSlotRenderer || e.promotedVideoRenderer || e.promotedSparklesWebRenderer) return true;
    var inner = e.richItemRenderer && e.richItemRenderer.content;
    if (inner && inner.adSlotRenderer) return true;
    var reel = e.command && e.command.reelWatchEndpoint;
    return !!(reel && reel.adClientParams && reel.adClientParams.isAd);
  }

  /** Takes the adverts out of an answer, however deep they are. */
  function clean(data) {
    if (!data || typeof data !== 'object') return data;
    var todo = [data];
    while (todo.length) {
      var o = todo.pop(), i, v;
      if (isArray(o)) {
        for (i = o.length - 1; i >= 0; i--) {
          v = o[i];
          if (isAdvert(v)) o.splice(i, 1);
          else if (v && typeof v === 'object') todo.push(v);
        }
      } else {
        for (i = 0; i < LISTS.length; i++) if (has(o, LISTS[i])) delete o[LISTS[i]];
        for (var k in o) {
          v = o[k];
          if (v && typeof v === 'object') todo.push(v);
        }
      }
    }
    return data;
  }

  function cleanText(text) {
    if (typeof text !== 'string' || !MARKS.test(text)) return text;
    try {
      return JSON.stringify(clean(parse(text)));
    } catch (e) { // not plain JSON: the player ignores lists whose name it doesn't know
      return text.replace(/"(?:adPlacements|adSlots|playerAds)"/g, '"no_ads"');
    }
  }

  // ---- data written into the page ----

  ['ytInitialPlayerResponse', 'ytInitialData', 'playerResponse'].forEach(function (name) {
    var value = clean(window[name]);
    try {
      Object.defineProperty(window, name, {
        configurable: true,
        get: function () { return value; },
        set: function (v) {
          if (startsWithAdvert(v)) askAgain();
          value = clean(v);
        }
      });
    } catch (e) { }
  });

  // ---- asking for videos without adverts ----

  // Taking the adverts out is not enough: YouTube's servers then hold the video back for as long as the
  // advert would have lasted. A request marked like this is answered without adverts and without the wait.
  var WITHOUT = '\x78\x01\x60\x01';

  /** The mark is two more fields at the end of a Protocol Buffers message, which may be there already. */
  function marked(params) {
    var old = params ? atob(decodeURIComponent(params).replace(/-/g, '+').replace(/_/g, '/')) : '';
    if (old.slice(-WITHOUT.length) === WITHOUT) return params;
    return btoa(old + WITHOUT).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  }

  JSON.stringify = new Proxy(JSON.stringify, {
    apply: function (f, self, args) {
      try {
        var o = args[0], client = o && o.context && o.context.client;
        if (client && /^(?:WEB|MWEB|WEB_EMBEDDED_PLAYER)$/.test(client.clientName)) {
          var video = o.playerRequest || (o.playbackContext && o);
          if (video && video.videoId) video.params = marked(video.params);
        }
      } catch (e) { }
      return Reflect.apply(f, self, args);
    }
  });

  function startsWithAdvert(answer) {
    return !!answer && (!!(answer.adSlots && answer.adSlots.length)
        || (answer.adPlacements || []).some(function (p) {
          var c = p && p.adPlacementRenderer && p.adPlacementRenderer.config;
          return !!c && !!c.adPlacementConfig && c.adPlacementConfig.kind === 'AD_PLACEMENT_KIND_START';
        }));
  }

  /** The first video of a page comes with the page, so it was not asked for by a marked request. */
  function askAgain() {
    var tries = 0, timer = setInterval(function () {
      var id = new URLSearchParams(location.search).get('v') || (/^\/embed\/([\w-]{11})/.exec(location.pathname) || [])[1];
      var p = document.getElementById('movie_player');
      if (++tries > 400 || !id) return clearInterval(timer);
      if (!p || !p.loadVideoById || !p.getPlayerState || !p.getVideoData) return;
      var shown = p.getVideoData();
      if (!shown || shown.video_id !== id) return;
      clearInterval(timer);
      var state = p.getPlayerState(), from = p.getCurrentTime() || 0;
      if (state === 1 && from > 0) return; // it plays already
      if (state === 1 || state === 3) p.loadVideoById(id, from);
      else p.cueVideoById(id, from);
    }, 50);
  }

  // ---- data fetched later ----

  // A Proxy still looks like the browser's own function to the page.
  JSON.parse = new Proxy(parse, {
    apply: function (f, self, args) {
      var out = Reflect.apply(f, self, args);
      return typeof args[0] === 'string' && MARKS.test(args[0]) ? clean(out) : out;
    }
  });

  window.fetch = new Proxy(window.fetch, {
    apply: function (f, self, args) {
      var answer = Reflect.apply(f, self === undefined || self === null ? window : self, args);
      var address = '';
      try { address = String(args[0] && args[0].url || args[0]); } catch (e) { }
      if (!ANSWERS.test(address)) return answer;
      return answer.then(function (r) {
        if (!r.ok || r.bodyUsed) return r;
        return r.clone().text().then(function (text) {
          var now = cleanText(text);
          if (now === text) return r;
          var copy = new Response(now, { status: r.status, statusText: r.statusText, headers: r.headers });
          Object.defineProperties(copy, {
            url: { value: r.url }, type: { value: r.type }, redirected: { value: r.redirected }
          });
          return copy;
        }, function () { return r; });
      });
    }
  });

  var X = XMLHttpRequest.prototype, address = new WeakMap(), cleaned = new WeakMap();
  X.open = new Proxy(X.open, {
    apply: function (f, self, args) {
      address.set(self, String(args[1]));
      cleaned.delete(self);
      return Reflect.apply(f, self, args);
    }
  });
  ['response', 'responseText'].forEach(function (name) {
    var own = Object.getOwnPropertyDescriptor(X, name);
    Object.defineProperty(X, name, {
      configurable: true, enumerable: true,
      get: function () {
        var out = own.get.call(this);
        if (this.readyState !== 4 || !ANSWERS.test(address.get(this) || '')) return out;
        if (typeof out !== 'string') return this.responseType === 'json' ? clean(out) : out;
        var known = cleaned.get(this);
        if (known === undefined) cleaned.set(this, known = cleanText(out));
        return known;
      }
    });
  });

  // ---- ways around the above ----

  /** An empty frame has its own untouched copies of the functions replaced here. */
  function share(frame) {
    try {
      var w = frame.contentWindow;
      if (!w || w.location.href !== 'about:blank') return;
      w.fetch = window.fetch;
      w.Request = window.Request;
      w.Response = window.Response;
      w.XMLHttpRequest = window.XMLHttpRequest;
      w.JSON.parse = JSON.parse;
    } catch (e) { }
  }
  ['appendChild', 'insertBefore'].forEach(function (name) {
    Node.prototype[name] = new Proxy(Node.prototype[name], {
      apply: function (f, self, args) {
        var out = Reflect.apply(f, self, args), n = args[0];
        if (n instanceof HTMLIFrameElement) share(n);
        else if (n && n.firstElementChild && self.isConnected && n.querySelectorAll) {
          n.querySelectorAll('iframe').forEach(share);
        }
        return out;
      }
    });
  });

  // This script in the page fetches the video's data with adverts, out of reach of the above.
  var scripts = new MutationObserver(function (changes) {
    changes.forEach(function (c) {
      c.addedNodes.forEach(function (n) {
        if (n.nodeName === 'SCRIPT' && !n.src && n.textContent.indexOf('window,"fetch"') >= 0) n.textContent = '';
      });
    });
  });
  scripts.observe(document, { childList: true, subtree: true });
  addEventListener('load', function () { scripts.disconnect(); });

  // ---- what is left ----

  var style = document.createElement('style');
  style.textContent = 'ytd-ad-slot-renderer,ytd-in-feed-ad-layout-renderer,ytd-promoted-sparkles-web-renderer,'
      + 'ytd-promoted-video-renderer,ytd-companion-slot-renderer,ytd-banner-promo-renderer,ytd-statement-banner-renderer,'
      + 'ytd-player-legacy-desktop-watch-ads-renderer,#masthead-ad,#player-ads,ad-slot-renderer,ytm-companion-slot,'
      + 'ytm-companion-ad-renderer,ytm-promoted-sparkles-web-renderer,ytm-promoted-video-renderer,'
      + 'ytm-promoted-sparkles-text-search-renderer,ytlr-ad-slot-renderer'
      + '{display:none!important}';
  // Kept apart, because an old engine that doesn't know :has() drops the whole rule.
  var tiles = document.createElement('style');
  tiles.textContent = 'ytd-rich-item-renderer:has(ytd-ad-slot-renderer),ytm-rich-item-renderer:has(ad-slot-renderer)'
      + '{display:none!important}';
  (function add() {
    var root = document.head || document.documentElement;
    if (!root) return void setTimeout(add, 0);
    root.appendChild(style);
    root.appendChild(tiles);
  })();

  // If YouTube finds a new way to send an advert, it is silenced and jumps to its end.
  var silenced = null;
  function watch(e) {
    var v = e.target;
    if (!v || v.nodeName !== 'VIDEO') return;
    var player = v.closest('.html5-video-player');
    if (player && /\bad-(?:showing|interrupting)\b/.test(player.className)) {
      if (!v.muted) {
        v.muted = true;
        silenced = v;
      }
      var skip = player.querySelector('.ytp-ad-skip-button-modern,.ytp-skip-ad-button,.ytp-ad-skip-button');
      if (skip) skip.click();
      if (isFinite(v.duration) && v.duration > 0 && v.currentTime < v.duration - 0.2) v.currentTime = v.duration - 0.1;
    } else if (silenced === v) {
      silenced = null;
      v.muted = false;
    }
  }
  ['loadedmetadata', 'playing', 'timeupdate'].forEach(function (name) { document.addEventListener(name, watch, true); });

  // ---- videos inside other sites ----

  // YouTube's servers sometimes give a player in another site only the first minute, and then nothing but a
  // black picture. Its own page plays on, so this offers to go there, at the same second.
  if (/^\/embed\//.test(location.pathname)) {
    var reached = 0, check = 0, offer = null;
    var stuck = function (since) {
      var p = document.getElementById('movie_player'), state = p && p.getPlayerState ? p.getPlayerState() : 0;
      if (offer || !reached || !(state === -1 || state === 3)) return;
      if (Date.now() - since < (state === 3 ? 15000 : 1500)) return void (check = setTimeout(stuck, 500, since));
      var id = p.getVideoData && p.getVideoData().video_id;
      if (!id) return;
      offer = document.createElement('a');
      offer.href = 'https://www.youtube.com/watch?v=' + id + '&t=' + Math.floor(reached) + 's#go';
      offer.target = '_blank';
      offer.textContent = '\u25B6 Keep watching on YouTube';
      offer.style.cssText = 'position:fixed;z-index:2147483647;left:50%;top:50%;transform:translate(-50%,-50%);padding:14px 22px;'
          + 'border:60px solid transparent;border-radius:99px;background:#fff padding-box;color:#000;font:600 18px sans-serif;text-decoration:none;white-space:nowrap';
      document.body.appendChild(offer);
    };
    document.addEventListener('timeupdate', function (e) {
      if (!(e.target.currentTime > 0)) return;
      reached = e.target.currentTime;
      if (offer) offer = offer.remove();
    }, true);
    ['waiting', 'emptied', 'error'].forEach(function (name) {
      document.addEventListener(name, function () {
        clearTimeout(check);
        check = setTimeout(stuck, 500, Date.now());
      }, true);
    });
  }

  // The page that button opens, so that one press is enough.
  if (location.hash === '#go') {
    var tries = 0, go = setInterval(function () {
      var p = document.getElementById('movie_player'), v = document.querySelector('video');
      if (++tries > 60 || v && v.currentTime > 0 && !v.paused) clearInterval(go);
      else if (p && p.playVideo) p.playVideo();
    }, 500);
  }
})();
