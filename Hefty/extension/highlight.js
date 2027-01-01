// Draws what the remote is on in the chosen color.
(() => {
  const sheet = new CSSStyleSheet();
  const paint = c => { if (/^#[0-9a-f]{6}$/i.test(c)) sheet.replaceSync(`:focus-visible{outline:3px solid ${c}!important;outline-offset:2px!important;box-shadow:0 0 0 5px #0008!important}`); };
  chrome.storage.local.get({ accent: '#6FCF87' }).then(s => paint(s.accent));
  chrome.storage.onChanged.addListener((now, area) => { if (area === 'local' && now.accent) paint(now.accent.newValue); });
  document.adoptedStyleSheets = [...document.adoptedStyleSheets, sheet];
})();
