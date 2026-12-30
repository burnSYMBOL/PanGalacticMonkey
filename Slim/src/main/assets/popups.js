// Hides cookie pop-ups. AdBlocker.java fills in what the filter list says: for all sites, and for single ones.
if (window.top === window) (function (all, sites) {
  var host = '.' + location.hostname, here = '', again = '', seen = {};
  // Looks for the site's name instead of reading ten thousand lines.
  for (var name = location.hostname; name.indexOf('.') > 0; name = name.slice(name.indexOf('.') + 1)) {
    for (var i = sites.indexOf(name); i >= 0; i = sites.indexOf(name, i + 1)) {
      var from = sites.lastIndexOf('\n', i) + 1;
      if (!seen[from]) use(sites.slice(from, sites.indexOf('\n', i)));
      seen[from] = 1;
    }
  }
  function use(line) {
    var at = line.indexOf('#'), end = line.indexOf('#', at + 1), yes = 0;
    line.slice(0, at).split(',').forEach(function (d) {
      var not = d[0] === '~';
      if (not) d = d.slice(1);
      if (d && host.slice(-d.length - 1) === '.' + d) yes = not ? -9 : yes + 1;
    });
    if (yes < 1) return;
    if (line[at + 1] === '@') again += line.slice(end + 1) + '{display:revert!important}';
    else here += line.slice(end + 1) + '{display:none!important}';
  }
  var css = all.replace(/\n/g, '{display:none!important}\n') + here + again;
  function add() {
    // Pages may forbid style tags, but not this.
    if (document.adoptedStyleSheets && window.CSSStyleSheet && CSSStyleSheet.prototype.replaceSync) {
      var s = new CSSStyleSheet();
      s.replaceSync(css);
      document.adoptedStyleSheets = Array.prototype.concat.call([], Array.from(document.adoptedStyleSheets), s);
    } else {
      var e = document.createElement('style');
      e.textContent = css;
      document.documentElement.appendChild(e);
    }
  }
  if (document.documentElement) add();
  else document.addEventListener('DOMContentLoaded', add);
})(__ALL__, __SITES__);
