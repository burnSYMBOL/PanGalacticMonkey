// Pictures of tiles and the one behind the start page: made small once, then kept on this device.
const Pictures = (() => {
  const BACK = 'background', key = url => 'pic:' + url;

  /** Fills the size, cutting off what sticks out. */
  async function shrink(blob, width, height) {
    let b;
    try { b = await createImageBitmap(blob); } catch (e) { throw new Error('That isn\u2019t a picture that can be used'); }
    const by = Math.max(width / b.width, height / b.height), c = el('canvas', { width, height }), x = c.getContext('2d');
    x.fillStyle = '#fff';
    x.fillRect(0, 0, width, height);
    x.imageSmoothingQuality = 'high';
    x.drawImage(b, (width - b.width * by) / 2, (height - b.height * by) / 2, b.width * by, b.height * by);
    b.close();
    return c.toDataURL('image/jpeg', .86);
  }
  async function get(address) {
    const r = await fetch(/^https?:\/\//i.test(address) ? address : 'https://' + address);
    if (!r.ok) throw new Error('The site answered ' + r.status);
    return r.blob();
  }
  const pick = () => new Promise((ok, no) => {
    const f = el('input', { type: 'file', accept: 'image/*', hidden: true });
    f.onchange = () => { f.remove(); f.files[0] ? ok(f.files[0]) : no(new Error('No picture chosen')); };
    f.oncancel = () => f.remove();
    document.body.append(f);
    f.click();
  });

  return {
    get, pick,
    of: async urls => {
      const all = await chrome.storage.local.get(urls.map(key));
      return Object.fromEntries(urls.filter(u => all[key(u)]).map(u => [u, all[key(u)]]));
    },
    set: async (url, blob) => chrome.storage.local.set({ [key(url)]: await shrink(blob, 320, 180) }),
    keep: (url, data) => chrome.storage.local.set({ [key(url)]: data }),
    move: async (from, to) => {
      const old = (await chrome.storage.local.get(key(from)))[key(from)];
      if (!old || from === to) return;
      await chrome.storage.local.set({ [key(to)]: old });
      await chrome.storage.local.remove(key(from));
    },
    remove: url => chrome.storage.local.remove(key(url)),
    background: async () => (await chrome.storage.local.get(BACK))[BACK],
    setBackground: async blob => chrome.storage.local.set({ [BACK]: await shrink(blob, 1920, 1080) }),
    removeBackground: () => chrome.storage.local.remove(BACK),
  };
})();
