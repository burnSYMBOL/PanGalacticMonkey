// Counts visits to websites for "Most visited" on the start page. Only in pages while that switch is on, never in
// private tabs, and the counts stay in this browser. Going from page to page inside one website is one visit.
(async () => {
  const from = document.referrer && new URL(document.referrer).host;
  if (chrome.extension.inIncognitoContext || from === location.host) return;
  const { visits = {} } = await chrome.storage.local.get('visits'), mine = visits[location.origin] || { n: 0 };
  mine.n++;
  mine.at = Date.now();
  if (location.pathname === '/' && document.title) mine.title = document.title.slice(0, 60);
  visits[location.origin] = mine;
  const all = Object.entries(visits);
  // The one that was seen longest ago makes room.
  if (all.length > 150) delete visits[all.sort((a, b) => a[1].at - b[1].at)[0][0]];
  await chrome.storage.local.set({ visits });
})();
