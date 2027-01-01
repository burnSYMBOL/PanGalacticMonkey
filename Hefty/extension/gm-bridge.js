function (to) {
  function ready() { document.dispatchEvent(new CustomEvent(to.channel + 'b', { detail: '{"ready":1}' })); }
  // Passes on what a script among the page's own asks for. Only that script knows the channel's name.
  document.addEventListener(to.channel + 'a', function (e) {
    var d = JSON.parse(e.detail);
    if (d.hello) return ready();
    d.m.id = to.id;
    var answer = function (r) { document.dispatchEvent(new CustomEvent(to.channel + 'b', { detail: JSON.stringify({ n: d.n, r: r }) })); };
    chrome.runtime.sendMessage(d.m).then(answer, function (x) { answer({ error: String(x) }); });
  });
  ready();
}
