"""Draws the product slides in docs/art: python3 docs/art/src/slides.py  (needs Google Chrome and Pillow, on a Mac)."""
import os, re, shutil, subprocess, tempfile
from concurrent.futures import ThreadPoolExecutor
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.dirname(HERE)
CHROME = '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome'
HEFTY = '../../../Hefty/assets/overlay/chrome/android/java/res/drawable-nodpi/bare_welcome_logo.png'
HEFTY_STATE = ''  # Change when there is an app to install.

product = open(os.path.join(HERE, 'product.html')).read()
DEFS = re.search(r'<svg width=0.*?</defs></svg>', product, re.S).group(0)
CSS = '''*{box-sizing:border-box;margin:0}html,body{width:1600px;height:900px;overflow:hidden}
body{background:#fff;font-family:-apple-system,"SF Pro Display","Helvetica Neue",sans-serif;color:#1d1d1f;-webkit-font-smoothing:antialiased}
.g{display:grid;width:1600px;height:900px;padding:18px;gap:14px;grid-template-columns:repeat(24,minmax(0,1fr));grid-template-rows:repeat(12,minmax(0,1fr))}
.t{border-radius:28px;background:#ececee;position:relative;overflow:hidden;display:flex;flex-direction:column;align-items:center;justify-content:center;text-align:center;font-weight:600;font-size:20px;line-height:1.15;letter-spacing:-.3px;padding:8px}
.cap{margin-top:12px}.sub{font-size:15px;font-weight:500;color:#6e6e73;margin-top:6px;letter-spacing:-.1px;line-height:1.25}
.dark{background:#17171a;color:#fff}.dark .sub{color:#a1a1a6}.pill{font-size:15px;font-weight:600;padding:7px 15px;border-radius:99px;background:#ffffff24;color:#fff;margin-top:14px}
.h{font-weight:700;letter-spacing:-2px;line-height:1}.in{position:relative}'''

P = {  # Line icons, 24 x 24
 'tabs': '<rect x="3" y="7" width="14" height="13" rx="3"/><path d="M8 4h10a3 3 0 0 1 3 3v9"/>',
 'star': '<path d="M12 3l2.700 5.700 6.300.8-4.600 4.300 1.200 6.200L12 17l-5.600 3 1.200-6.200L3 9.500l6.300-.8z"/>',
 'clock': '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3.500 2"/>',
 'down': '<path d="M12 4v11M7.500 11l4.500 4.500 4.500-4.500M4 20h16"/>',
 'hold': '<rect x="3" y="4" width="18" height="16" rx="3"/><path d="M4 17l5-5 4 4 2-2 5 4"/><circle cx="16" cy="9" r="1.500"/>',
 'search': '<circle cx="10.500" cy="10.500" r="6.500"/><path d="M15.500 15.500L21 21"/>',
 'mask': '<path d="M2 11q10-4 20 0M6 9l1.500-5q4.500 1.500 9 0L18 9"/><circle cx="7" cy="16" r="3.300"/><circle cx="17" cy="16" r="3.300"/><path d="M10.300 15.500q1.700-1 3.400 0"/>',
 'brush': '<path d="M14 4l6 6M12 6l6 6-8 8H5l-1-1v-5z"/>',
 'bell': '<path d="M6 16V11a6 6 0 0 1 12 0v5l1.500 2h-15zM10 21h4"/>',
 'chip': '<rect x="6" y="6" width="12" height="12" rx="2"/><path d="M9 2v4M15 2v4M9 18v4M15 18v4M2 9h4M2 15h4M18 9h4M18 15h4"/>',
 'id': '<path d="M4 6q8 3 16 0v6q0 7-8 9-8-2-8-9z"/><path d="M8 12h2.500M13.500 12H16M9 16q3 1.500 6 0"/>',
 'save': '<path d="M12 15V4M8 8l4-4 4 4M4 14v4a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-4"/>',
 'zoom': '<circle cx="10.500" cy="10.500" r="6.500"/><path d="M15.500 15.500L21 21M7.500 10.500h6M10.500 7.500v6"/>',
 'js': '<path d="M8 5L2.500 12 8 19M16 5l5.500 7L16 19M13.500 4l-3 16"/>',
 'desk': '<rect x="2" y="4" width="20" height="13" rx="2"/><path d="M8 21h8M12 17v4"/>',
 'shield': '<path d="M12 3l8 3v6q0 6.500-8 9-8-2.500-8-9V6z"/><path d="M8.500 12l2.500 2.500 4.500-5"/>',
 'arrow': '<path d="M5 3l14 8-6 1.500L10 19z"/>',
 'list': '<path d="M8 6h13M8 12h13M8 18h13"/><path d="M3.500 6h.01M3.500 12h.01M3.500 18h.01"/>',
 'eyeoff': '<path d="M3 12q9-11 18 0-9 11-18 0z"/><path d="M4 4l16 16"/>',
 'bag': '<path d="M5 8h14l1 13H4zM8.500 8V6.500a3.500 3.500 0 0 1 7 0V8"/>',
 'moon': '<path d="M20 14A8.500 8.500 0 1 1 10 4a7 7 0 0 0 10 10z"/>',
 'half': '<circle cx="12" cy="12" r="9"/><path d="M12 3a9 9 0 0 1 0 18z" fill="currentColor" stroke="none"/>',
 'book': '<path d="M12 6q-4-3-9-2v14q5-1 9 2 4-3 9-2V4q-5-1-9 2zM12 6v14"/>',
 'globe': '<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3q-8 9 0 18 8-9 0-18z"/>',
 'skip': '<path d="M4 5l8 7-8 7zM12 5l8 7-8 7zM21 5v14"/>',
 'cookie': '<path d="M12 3a9 9 0 1 0 9 9q-3.500.500-4-3-4 0-5-6z"/><path d="M8.500 10h.01M9 15.500h.01M14.500 15h.01"/>',
 'mic': '<rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5.500 11.500a6.500 6.500 0 0 0 13 0M12 18v3"/>',
 'key': '<circle cx="8" cy="15" r="4.500"/><path d="M11.500 11.500L20 3M16 7l3 3"/>',
 'phone': '<rect x="7" y="2.500" width="10" height="19" rx="2.500"/><path d="M11 18.500h2"/>',
 'sync': '<path d="M4 11a8 8 0 0 1 14-4.500L20.500 9M20.500 4v5h-5M20 13a8 8 0 0 1-14 4.500L3.500 15M3.500 20v-5h5"/>',
 'pad': '<rect x="3" y="4" width="18" height="16" rx="3"/><path d="M3 15h18M12 15v5"/>',
 'page': '<path d="M6 3h8l5 5v13H6zM14 3v5h5M9 13h7M9 17h5"/>',
 'group': '<rect x="3" y="3" width="8" height="8" rx="2"/><rect x="13" y="3" width="8" height="8" rx="2"/><rect x="3" y="13" width="8" height="8" rx="2"/><rect x="13" y="13" width="8" height="8" rx="2"/>',
 'cam': '<rect x="2" y="6" width="13" height="12" rx="3"/><path d="M15 11l6-3.500v9L15 13"/>',
 'undo': '<path d="M8 4L4 8l4 4M4 8h10a6 6 0 0 1 0 12H8"/>',
 'gear': '<circle cx="12" cy="12" r="3.500"/><path d="M12 2v4M12 18v4M2 12h4M18 12h4M5 5l2.800 2.800M16.200 16.200L19 19M19 5l-2.800 2.800M7.800 16.200L5 19"/>',
}
def ic(name, color='#1d1d1f', size=48, w=1.8):
    return f'<svg width="{size}" height="{size}" viewBox="0 0 24 24" fill="none" color="{color}" stroke="{color}" stroke-width="{w}" stroke-linecap="round" stroke-linejoin="round">{P[name]}</svg>'
def face(w): return f'<svg width="{w}" height="{w*.9:.0f}" style="filter:drop-shadow(0 8px 14px #0003)"><use href="#face"/></svg>'
def puzzle(size, a, b, i): return f'<svg width="{size}" height="{size}"><defs><linearGradient id="{i}" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="{a}"/><stop offset="1" stop-color="{b}"/></linearGradient></defs><use href="#puz" fill="url(#{i})"/></svg>'
def t(r, c, h, w, body, style='', cls=''):
    return f'<div class="t {cls}" style="grid-area:{r}/{c}/span {h}/span {w};{style}">{body}</div>'
def cap(text, sub='', size=20):
    return f'<div class="cap" style="font-size:{size}px">{text}</div>' + (f'<div class="sub">{sub}</div>' if sub else '')
def small(r, c, icon, text, color='#1d1d1f', h=2, w=3, sub='', cls='', size=34):
    picture = SPLIT.replace('width=74 height=74', f'width={size + 6} height={size + 6}', 1) if icon == 'blue' else ic(icon, color, size)
    return t(r, c, h, w, picture + f'<div class="cap" style="font-size:16.500px;margin-top:8px">{text}</div>' + (f'<div class="sub" style="font-size:13px;margin-top:3px">{sub}</div>' if sub else ''), '', cls)
def stars(w, h, n, seed=7):
    r, o = seed, ''
    def R():
        nonlocal r
        r = r * 16807 % 2147483647
        return r / 2147483647
    for _ in range(n): o += f'<circle cx="{R()*w:.0f}" cy="{R()*h:.0f}" r="{.6+R()*1.3:.1f}" fill="#fff" opacity="{.3+R()*.6:.2f}"/>'
    return f'<svg style="position:absolute;left:0;top:0" width="{w}" height="{h}">{o}</svg>'
def screen(img, w, crop=0):
    return f'<div style="width:{w}px;border:7px solid #000;border-radius:14px;overflow:hidden;box-shadow:0 0 0 1.500px #55555c,0 16px 40px #0005;line-height:0"><img src="{img}" style="width:100%;margin-top:{crop}px"></div>'
REMOTE = re.search(r'<svg width=112.*?</svg>', product, re.S).group(0)
SPLIT = re.search(r'<svg width=74 height=74 viewBox="0 0 74 74"><defs><clipPath id=L>.*?</svg>', product, re.S).group(0)
WAVE = '<svg style="position:absolute;inset:0" width="100%" height="100%" viewBox="0 0 640 280" preserveAspectRatio="none"><defs><linearGradient id="w1"><stop offset="0" stop-color="#6d3df5"/><stop offset=".6" stop-color="#3a1a8c"/><stop offset="1" stop-color="#1c0f4a"/></linearGradient><linearGradient id="w2"><stop offset="0" stop-color="#c04bff"/><stop offset="1" stop-color="#ff5fa2"/></linearGradient></defs><path d="M0 170C110 110 220 130 330 180S540 230 640 130V280H0z" fill="url(#w2)" opacity=".75"/><path d="M0 215C120 165 230 175 340 215S550 255 640 180V280H0z" fill="url(#w1)"/></svg>'
SUNSET = 'background:linear-gradient(120deg,#ffb03a,#ff6b3d 32%,#f0386b 60%,#a13df0)'
SKY = 'background:linear-gradient(140deg,#7ee8ff,#6f8bff 45%,#ff7a8a)'
SPACE = 'background:radial-gradient(circle at 50% 38%,#4b2fa8,#1b1040 70%);color:#fff'
GREEN = 'background:linear-gradient(90deg,#7ef7a4,#03fc6f);-webkit-background-clip:text;color:transparent'
TOGGLE = '<div style="width:70px;height:42px;border-radius:30px;background:#30d158;position:relative"><div style="position:absolute;right:4px;top:4px;width:34px;height:34px;border-radius:50%;background:#fff;box-shadow:0 3px 7px #0003"></div></div>'
NOADS = '<div class="h" style="font-size:40px;letter-spacing:-1.300px;line-height:1.05"><span style="color:#b9b9be;text-decoration:line-through;text-decoration-thickness:5px">Ads</span><br><span style="color:#ff3b30">YouTube</span></div>'
CHAT = '<div style="width:190px;border-radius:20px;background:#fff;box-shadow:0 10px 24px #0002;padding:14px"><div style="background:#0a84ff;color:#fff;border-radius:15px 15px 4px 15px;padding:9px 13px;font-size:15px;font-weight:500;margin-left:36px">space movies</div><div style="background:#e5e5ea;border-radius:15px 15px 15px 4px;padding:9px 13px;font-size:15px;font-weight:500;margin:9px 56px 0 0">On the TV</div></div>'
def number(n, text, sub, color): return f'<div class="h" style="font-size:62px;letter-spacing:-3px;background:{color};-webkit-background-clip:text;color:transparent;padding:0 6px 4px 0">{n}</div>' + cap(text, sub, 19)

def themes(sub='Light or dark, in any color', dots=8, size=30):
    colors = ['#6fcf87', '#4c8dff', '#5ac8fa', '#b07cff', '#ff6fb5', '#ff5c5c', '#ff9f2e', '#ffd83d'][:dots]
    row = ''.join(f'<span style="width:{size}px;height:{size}px;border-radius:50%;background:{c};margin-left:{-size // 5 if i else 0}px;box-shadow:0 0 0 3px #ececee"></span>' for i, c in enumerate(colors))
    half = f'<span style="width:{size + 26}px;height:{size + 6}px;border-radius:10px;background:linear-gradient(115deg,#fff 50%,#17171a 50.500%);box-shadow:0 2px 8px #0003;margin-right:18px"></span>'
    return f'<div style="display:flex;align-items:center">{half}{row}</div>' + cap('Themes', sub, 19)

def note(text='* As far as we know, December 2026', color='#6e6e73', x='left:24px'): return f'<div style="position:absolute;{x};bottom:13px;font-size:12.500px;font-weight:500;letter-spacing:0;color:{color}">{text}</div>'

def everything():
    line = 'World’s smallest modern TV browser*<br>World’s first with Chrome extensions*'
    a = [t(4, 8, 4, 10, WAVE + f'<div class="in" style="display:flex;align-items:center;gap:18px">{face(160)}<div class="h" style="text-align:left;color:#fff;font-size:60px;line-height:.98">PanGalactic<br><span style="font-weight:300">Monkey</span><div style="font-size:23px;font-weight:700;letter-spacing:-.5px;line-height:1.25;margin-top:14px">{line}</div></div></div>' + note(color='#ffffffc0', x='right:24px'), SUNSET)]
    # The three
    a += [t(8, 8, 5, 3, face(74) + '<div style="font-size:46px;font-weight:200;letter-spacing:-1px;margin-top:10px">Slim</div><div class="sub"><b style="color:#1f9d45">World’s smallest*</b><br>120 KB<br>For almost any Fire TV</div>'),
          t(8, 11, 5, 4, face(112) + '<div style="font-size:44px;font-weight:900;letter-spacing:-2px;margin-top:10px">Chunky</div><div class="sub" style="color:#1d1d1fcc"><b>Firefox add-ons on TV</b><br>Lighter blue video fix</div>', SKY),
          t(8, 15, 5, 3, stars(230, 360, 45) + f'<img class="in" src="{HEFTY}" style="width:128px"><div class="in h" style="font-size:44px;line-height:1.2;{GREEN}">Hefty</div><div class="in" style="font-size:14.500px;font-weight:600;color:#d9d2f3;line-height:1.3">World’s first with<br>Chrome extensions*</div>' + (f'<div class="in pill" style="font-size:13px;margin-top:9px">{HEFTY_STATE}</div>' if HEFTY_STATE else ''), SPACE)]
    # Above the middle
    a += [t(1, 8, 3, 3, puzzle(66, '#ffbd2e', '#e0357a', 'pa') + cap('Firefox add-ons', 'Chunky', 17), 'background:linear-gradient(160deg,#fff7ec,#ffe3cf)'),
          t(1, 11, 3, 4, puzzle(66, '#34c759', '#5e5ce6', 'pb') + cap('Chrome extensions', 'Hefty. First on any TV*', 17), 'background:linear-gradient(160deg,#edf5ff,#d6ecff)'),
          t(1, 15, 3, 3, ic('js', '#c77700', 54, 2) + cap('Userscripts', 'Slim', 17), 'background:linear-gradient(160deg,#fffbe6,#fff0b3)')]
    # Left
    a += [t(1, 1, 3, 4, NOADS), t(1, 5, 3, 3, ic('shield', '#1f9d45', 56) + cap('Ad blocker', 'Slim', 17)),
          t(4, 1, 4, 7, screen('start.png', 340) + cap('Start page', '', 17), '', 'dark'), t(8, 1, 2, 7, themes(size=26)),
          t(10, 1, 3, 3, REMOTE.replace('width=112 height=112', 'width=96 height=96', 1) + cap('Made for the remote', '', 16.5)),
          small(10, 4, 'arrow', 'Cursor or<br>tabbing', '#0a84ff', w=2, h=3, size=40), small(10, 6, 'half', 'Dark<br>pages', '#5e5ce6', w=2, h=3, size=40)]
    # Right: everything else
    items = [('tabs', 'Tabs', '#0a84ff'), ('star', 'Bookmark folders', '#ff9f0a'), ('clock', 'History', '#5e5ce6'), ('down', 'Downloads', '#1f9d45'),
             ('hold', 'Hold OK to save', '#ff375f'), ('bell', 'Update notices', '#ff9f0a'), ('brush', 'Clear data', '#bf5af2'), ('save', 'Backup', '#0a84ff')]
    a += [t(1, 18, 4, 4, CHAT + cap('Type from your phone', 'and send pages to the TV', 18)),
          t(1, 22, 4, 3, SPLIT + cap('Fixes blue<br>videos', '', 18)),
          t(5, 18, 2, 4, f'<div style="display:flex;align-items:center;gap:14px">{TOGGLE}<div style="text-align:left;font-size:18px">Settings for<br>each site</div></div>'),
          small(5, 22, 'mask', 'Private browsing', '#bf5af2', cls='dark')]
    # Slots: rows 7, 9, 11 in cols 18-24 (7 columns): 3 + 2 + 2
    slots = [(7, 18, 3), (7, 21, 2), (7, 23, 2), (9, 18, 2), (9, 20, 3), (9, 23, 2), (11, 18, 2), (11, 20, 2), (11, 22, 3)]
    more = [('skip', 'Skip video sponsors', '#ff375f'), items[0], ('book', 'Reader', '#5e5ce6'), items[7], ('globe', 'Translate pages', '#0a84ff'), items[1][:1] + ('Bookmarks',) + items[1][2:], items[3], ('search', 'Search', '#5e5ce6'), items[4]]
    for (r, c, w), (i, name, col) in zip(slots, more): a.append(small(r, c, i, name, col, w=w, size=32))
    return a

def slim():
    lime = 'linear-gradient(120deg,#1f9d45,#30d158)'
    a = [t(1, 1, 5, 7, face(104) + '<div style="font-size:80px;font-weight:100;letter-spacing:-3.500px;line-height:1;margin-top:6px">Slim</div><div style="font-size:23px;font-weight:700;letter-spacing:-.6px;line-height:1.15;margin-top:8px">The world’s smallest modern<br>Android TV web browser*</div>' + note('* By app size, among current general-purpose TV browsers<br>we know of, December 2026. ** Where the device offers it').replace('font-size:12.500px', 'font-size:11.500px;text-align:left'), 'background:linear-gradient(160deg,#f4fff7,#d9f7e2);padding-bottom:44px'),
         t(1, 8, 3, 4, number('120 KB', 'A whole TV browser', '', lime)), t(4, 8, 2, 4, NOADS),
         t(1, 12, 5, 7, screen('slim-dark.png', 372) + cap('Dark pages', 'One button turns web pages dark. Photos keep their colors.', 23), '', 'dark'),
         t(1, 19, 5, 6, CHAT + cap('Type from your phone', 'and send pages to the TV', 23), 'background:linear-gradient(160deg,#edf5ff,#d6ecff)'),
         t(6, 1, 3, 4, REMOTE.replace('width=112 height=112', 'width=104 height=104', 1) + cap('Made for the remote', 'A pointer, or link by link', 18)),
         t(6, 5, 3, 5, screen('start.png', 206) + cap('Start page', '', 18), '', 'dark'),
         t(6, 10, 3, 5, screen('slim-ads.png', 206) + cap('Ad blocker built in', '', 18), '', 'dark'),
         t(6, 15, 3, 5, themes('Light or dark, in any color', 6, 28)),
         t(6, 20, 3, 5, ic('js', '#c77700', 58, 2) + cap('Userscripts', 'Your own scripts on any site', 19), 'background:linear-gradient(160deg,#fffbe6,#fff0b3)')]
    B, G, O, V, R = '#0a84ff', '#1f9d45', '#ff9f0a', '#bf5af2', '#ff375f'
    rest = [('book', 'Reader view', '#5e5ce6'), ('globe', 'Translate pages', B), ('skip', 'Skip video sponsors', R), ('cookie', 'Hide cookie pop-ups', '#c77700'),
            ('search', 'Find on the page', '#5e5ce6'), ('mic', 'Voice search**', R), ('tabs', 'Tabs', B), ('star', 'Bookmark folders', O),
            ('mask', 'Private browsing', V), ('down', 'Downloads', G), ('clock', 'History', '#5e5ce6'), ('list', '8 search engines', B),
            ('id', 'User agents', G), ('gear', 'Settings per site', '#5e5ce6'), ('zoom', 'Zoom', R), ('desk', 'Desktop sites', B),
            ('blue', 'Fixes blue videos', B), ('chip', 'Low-memory mode', G), ('save', 'Backup', B), ('bell', 'Update notices', O),
            ('brush', 'Clear data', V), ('arrow', 'Pointer speed', B), ('hold', 'Hold OK to save', R), ('phone', 'Phones and tablets', G)]
    return a + [small(9 + 2 * (i // 8), 1 + 3 * (i % 8), n, x, c) for i, (n, x, c) in enumerate(rest)]

def chunky():
    hot = 'linear-gradient(120deg,#ff9f0a,#ff375f)'
    row = lambda n, c, s='ON': f'<div style="display:flex;align-items:center;gap:14px;background:#2a2a2e;border-radius:13px;padding:12px 16px;margin-top:10px;font-size:18px;font-weight:500"><span style="width:30px;height:30px;border-radius:8px;background:{c}"></span>{n}<span style="margin-left:auto;color:#6fcf87;font-size:15px;font-weight:600">{s}</span></div>'
    return [t(1, 9, 7, 9, '<svg style="position:absolute;inset:0" width="100%" height="100%" viewBox="0 0 600 500" preserveAspectRatio="none"><circle cx="70" cy="30" r="190" fill="#fff" opacity=".16"/><circle cx="560" cy="470" r="230" fill="#fff" opacity=".14"/></svg>' + f'<div class="in">{face(230)}</div><div class="in" style="font-size:112px;font-weight:900;letter-spacing:-6px;line-height:1;margin-top:8px">Chunky</div><div class="in sub" style="font-size:27px;font-weight:700;letter-spacing:-.8px;color:#1d1d1f">Firefox add-ons,<br>made for your TV remote</div>', SKY),
        t(1, 1, 7, 8, f'<div style="width:380px;text-align:left"><div style="display:flex;align-items:center;gap:14px">{puzzle(52, "#ffbd2e", "#e0357a", "pc")}<span style="font-size:27px;font-weight:700;letter-spacing:-.8px">Firefox add-ons</span></div><div style="height:8px"></div>{row("uBlock Origin", "linear-gradient(#ff5a4f,#a3140c)")}{row("Tampermonkey", "linear-gradient(#5c5c66,#222)")}{row("Dark Reader", "linear-gradient(#3b6fd1,#17233f)")}<div class="sub" style="margin-top:14px">Install them from Mozilla\'s own site, with the remote.</div></div>' + note('* Off until you turn it on', '#a1a1a6'), '', 'dark'),
        t(1, 18, 4, 4, number('29 fps', 'With the blue fix on', '30 fps video in a page,<br>emulator test', hot).replace('62px', '56px')), t(1, 22, 4, 3, ic('key', '#ff6a3d', 60) + cap('Saved<br>passwords', 'Behind your PIN', 19)),
        t(5, 18, 3, 7, f'<div style="display:flex;align-items:center;gap:26px">{NOADS}<div style="text-align:left"><div style="font-size:19px">No ads, and no<br>one-minute stop</div><div class="sub">Built in and on from the start</div></div></div>'),
        t(8, 1, 3, 4, SPLIT.replace('width=74 height=74', 'width=66 height=66', 1) + cap('Fixes blue videos', 'With almost no frames lost', 18)),
        t(8, 5, 3, 4, ic('sync', '#ff6a3d', 62) + cap('Sync', 'Bookmarks and tabs, no account', 18), 'background:linear-gradient(160deg,#fff7ec,#ffe3cf)'),
        t(8, 9, 3, 5, screen('start-chunky.png', 196) + cap('Start page', '', 17), '', 'dark'),
        t(8, 14, 3, 4, themes('Firefox themes too', 4, 30)),
        t(8, 18, 3, 4, ic('pad', '#0a84ff', 62) + cap('Your phone is the touchpad', 'And the keyboard', 17)),
        small(8, 22, 'group', 'Tab groups', '#bf5af2', h=3, size=46)] + [small(11, 1 + 3 * n, i, x, c, h=2) for n, (i, x, c) in enumerate([
            ('page', 'Save as PDF', '#ff375f'), ('half', 'Dark pages', '#5e5ce6'), ('shield', 'Private DNS*', '#1f9d45'), ('cam', 'Camera and mic', '#0a84ff'),
            ('gear', 'Your own remote buttons', '#ff6a3d'), ('undo', 'Undo', '#bf5af2'), ('globe', 'Translation', '#0a84ff'), ('chip', 'Low memory', '#1f9d45')])]

def hefty():
    violet = 'background:linear-gradient(150deg,#2b1b66,#170d38);color:#fff'
    sub = lambda s: f'<div class="sub" style="color:#b9afe0">{s}</div>'
    def v(r, c, h, w, body, extra=''): return t(r, c, h, w, body, violet + ';' + extra)
    row = lambda n, c: f'<span style="width:62px;height:62px;border-radius:16px;background:{c};display:flex;align-items:center;justify-content:center">{ic(n, "#fff", 34, 2)}</span>'
    stick = lambda n, y: f'<div style="display:flex;align-items:center;gap:14px;font-size:18px;font-weight:600;margin-top:13px"><span style="width:16px;height:44px;border-radius:5px;background:linear-gradient(90deg,#4a4a52,#111);box-shadow:0 0 0 1px #6a5a9e"></span><span style="text-align:left">{n}<br><span style="font-size:14px;font-weight:500;color:#b9afe0">{y}</span></span></div>'
    return [t(1, 8, 9, 10, stars(660, 680, 150) + f'<img class="in" src="{HEFTY}" style="width:356px;filter:drop-shadow(0 18px 30px #0009)"><div class="in h" style="font-size:120px;letter-spacing:-5px;line-height:1.12;padding-right:8px;{GREEN}">Hefty</div><div class="in" style="font-size:29px;font-weight:700;letter-spacing:-.8px;line-height:1.15;color:#fff">The world’s first TV browser<br>with Chrome extensions*</div>' + note(color='#b9afe0') + (f'<div class="in pill" style="font-size:17px">{HEFTY_STATE}</div>' if HEFTY_STATE else ''), SPACE),
        v(1, 1, 5, 7, puzzle(112, '#34c759', '#0a84ff', 'pd') + cap('Chrome extensions', '', 28) + sub('Straight from the Chrome Web Store')),
        v(6, 1, 4, 7, f'<div style="display:flex;gap:16px">{row("shield", "linear-gradient(#ff5a4f,#a3140c)")}{row("eyeoff", "linear-gradient(#0a84ff,#2440a8)")}</div>' + cap('uBlock Origin included', '', 22) + sub('And no Google tracking')),
        v(1, 18, 4, 7, f'<div class="h" style="font-size:96px;letter-spacing:-5px;padding:0 8px 6px 0;{GREEN}">159</div>' + cap('Chromium, up to date', '', 22) + sub('With the latest web features')),
        v(5, 18, 5, 7, '<div>' + '<div style="font-size:22px;font-weight:700">For newer sticks</div>' + stick('Fire TV Stick 4K', '2nd generation') + stick('Fire TV Stick 4K Max', '2nd generation') + stick('Fire TV Stick 4K Plus', '2025') + '</div>'),
        v(10, 1, 3, 7, f'<div style="display:flex;align-items:center;gap:22px">{REMOTE.replace("width=112 height=112", "width=104 height=104", 1)}<div style="text-align:left"><div style="font-size:21px">Remote ready</div>{sub("Jump between links, or hold<br>OK for a pointer")}</div></div>'),
        v(10, 8, 3, 5, ic('chip', '#7ef7a4', 56) + cap('2 GB of memory', '', 20) + sub('With a low-memory mode')),
        v(10, 13, 3, 5, ic('phone', '#7ef7a4', 56, 2) + cap('Type from your phone', '', 20) + sub('And send links to the TV')),
        v(10, 18, 3, 7, f'<div style="display:flex;align-items:center;gap:20px">{face(104)}<div style="text-align:left"><div style="font-size:21px">Big sibling of<br>Slim and Chunky</div>{sub("Install it next to them")}</div></div>')]

def draw(item):
    name, tiles, bg, rows = item
    high = 36 + 14 * (rows - 1) + round(rows * (864 - 154) / 12)
    css = CSS.replace('900px', f'{high}px').replace('repeat(12,', f'repeat({rows},')
    page = os.path.join(HERE, f'.{name}.html')
    open(page, 'w').write(f'<!doctype html><meta charset=utf-8><style>{css}body{{background:{bg}}}</style>{DEFS}<div class=g>{"".join(tiles)}</div>')
    d = tempfile.mkdtemp()
    png = os.path.join(d, 'p.png')
    subprocess.run([CHROME, '--headless=new', '--disable-gpu', '--hide-scrollbars', '--allow-file-access-from-files', '--force-device-scale-factor=2',
                    f'--window-size=1600,{high}', '--virtual-time-budget=1500', f'--user-data-dir={d}/c', f'--screenshot={png}', 'file://' + page], stderr=subprocess.DEVNULL, check=True)
    Image.open(png).convert('RGB').resize((2400, high * 3 // 2), Image.LANCZOS).save(os.path.join(OUT, name + '.jpg'), quality=88, optimize=True, subsampling=0)
    shutil.rmtree(d, ignore_errors=True)
    os.remove(page)

if __name__ == '__main__':
    with ThreadPoolExecutor(2) as pool:
        list(pool.map(draw, [('slide-all', everything(), '#fff', 12), ('slide-slim', slim(), '#fff', 14), ('slide-chunky', chunky(), '#fff', 12), ('slide-hefty', hefty(), '#0b0620', 12)]))
