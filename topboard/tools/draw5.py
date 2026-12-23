"""OKSMP TopBoard textures: everything is pixel-exact (1 texture px = 1 text-display px = 0.025 block)."""
import base64, io, json, os, sys
from PIL import Image
sys.path.insert(0, '/tmp/rpw/mcfont')
from fonts import ASCII_B64, NLE_B64, ASCII_ROWS, NLE_ROWS

OUT = '/tmp/rpw/tex5'
os.makedirs(OUT, exist_ok=True)

# ---------------- Minecraft font ----------------
ascii_img = Image.open(io.BytesIO(base64.b64decode(ASCII_B64))).convert('RGBA')
nle_img = Image.open(io.BytesIO(base64.b64decode(NLE_B64))).convert('RGBA')
GLYPHS = {}
for img, rows in ((ascii_img, ASCII_ROWS), (nle_img, NLE_ROWS)):
    for r, row in enumerate(rows):
        for c, ch in enumerate(row):
            if ch == '\0' or ch in GLYPHS:
                continue
            a = img.crop((c * 8, r * 8, c * 8 + 8, r * 8 + 8)).getchannel('A')
            bb = a.getbbox()
            GLYPHS[ch] = (a, bb[2] if bb else 0)
_a, _w = GLYPHS['и']; _a = _a.copy(); _p = _a.load()
for xy in ((1, 0), (3, 0), (2, 1)):
    _p[xy] = 255
GLYPHS['й'] = (_a, _w)


def adv(ch, bold=False):
    if ch == ' ':
        return 4
    return GLYPHS[ch][1] + 1 + (1 if bold else 0)


def text_w(s, bold=False):
    return sum(adv(c, bold) for c in s) - 1


def draw_text(im, x, y, s, col, bold=False, shadow=True):
    def put(dx, dy, c):
        cx = x + dx
        for ch in s:
            if ch == ' ':
                cx += 4; continue
            a, w = GLYPHS[ch]
            layer = Image.new('RGBA', (8, 8), c)
            im.paste(layer, (cx, y + dy), a)
            if bold:
                im.paste(layer, (cx + 1, y + dy), a)
            cx += adv(ch, bold)
    if shadow:
        put(1, 1, tuple(int(v * 0.25) for v in col[:3]) + (255,))
    put(0, 0, col)


# ---------------- palette ----------------
GOLD_L = (247, 220, 150, 255)
GOLD = (219, 178, 86, 255)
GOLD_D = (128, 98, 44, 255)
SEP = (200, 160, 76, 255)
ROW = {'n': ((44, 38, 26, 246), (36, 31, 21, 246)),
       'g': ((212, 164, 66, 250), (186, 140, 50, 250)),
       's': ((116, 128, 146, 250), (96, 106, 122, 250)),
       'b': ((164, 108, 66, 250), (136, 86, 50, 250))}
W = 256
SEP1, SEP2 = 30, 152


def vgrad(im, top, bot, y0=0, y1=None):
    px = im.load()
    y1 = im.height if y1 is None else y1
    for y in range(y0, y1):
        t = (y - y0) / max(1, y1 - y0 - 1)
        c = tuple(int(top[i] + (bot[i] - top[i]) * t) for i in range(4))
        for x in range(im.width):
            px[x, y] = c


def frame_sides(im, y0, y1):
    px = im.load()
    for y in range(y0, y1):
        px[0, y] = GOLD; px[1, y] = GOLD; px[2, y] = GOLD_D
        px[W - 1, y] = GOLD; px[W - 2, y] = GOLD; px[W - 3, y] = GOLD_D


def row(kind):
    im = Image.new('RGBA', (W, 13))
    vgrad(im, *ROW[kind])
    px = im.load()
    for x in range(W):
        px[x, 12] = (60, 50, 32, 255) if kind == 'n' else (0, 0, 0, 70)
        if kind != 'n':
            px[x, 0] = tuple(min(255, v + 28) for v in ROW[kind][0][:3]) + (250,)
    for y in range(13):
        px[SEP1, y] = SEP; px[SEP2, y] = SEP
    frame_sides(im, 0, 13)
    return im


def header():
    im = Image.new('RGBA', (W, 15))
    vgrad(im, (132, 102, 46, 250), (102, 78, 34, 250), 2, 15)
    px = im.load()
    for x in range(W):
        px[x, 0] = GOLD; px[x, 1] = GOLD; px[x, 2] = GOLD_D; px[x, 14] = GOLD
    for y in range(3, 15):
        px[SEP1, y] = SEP; px[SEP2, y] = SEP
    frame_sides(im, 0, 15)
    # notched top corners
    for (x, y) in ((0, 0), (1, 0), (0, 1), (W - 1, 0), (W - 2, 0), (W - 1, 1)):
        px[x, y] = (0, 0, 0, 0)
    px[1, 1] = GOLD; px[W - 2, 1] = GOLD
    return im


def personal():
    im = Image.new('RGBA', (W, 15))
    vgrad(im, (82, 66, 32, 250), (66, 52, 24, 250), 0, 13)
    px = im.load()
    for x in range(W):
        px[x, 0] = GOLD; px[x, 12] = GOLD_D; px[x, 13] = GOLD; px[x, 14] = GOLD
    for y in range(1, 12):
        px[SEP1, y] = SEP; px[SEP2, y] = SEP
    frame_sides(im, 0, 15)
    for (x, y) in ((0, 14), (1, 14), (0, 13), (W - 1, 14), (W - 2, 14), (W - 1, 13)):
        px[x, y] = (0, 0, 0, 0)
    px[1, 13] = GOLD; px[W - 2, 13] = GOLD
    return im


def notched(w, h, fill, border, inner, n=3):
    im = Image.new('RGBA', (w, h))
    px = im.load()
    def cut(x, y):
        for cx, cy in ((0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1)):
            if abs(x - cx) + abs(y - cy) < n:
                return True
        return False
    def ins(x, y):
        return 0 <= x < w and 0 <= y < h and not cut(x, y)
    for y in range(h):
        for x in range(w):
            if ins(x, y):
                px[x, y] = fill
    edge = {(x, y) for y in range(h) for x in range(w) if ins(x, y) and any(not ins(x + a, y + b) for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1)))}
    for p in edge:
        px[p] = border
    for y in range(h):
        for x in range(w):
            if ins(x, y) and (x, y) not in edge and any((x + a, y + b) in edge for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                px[x, y] = inner
    return im


BUTTONS = [('rich', 'Богатые'), ('time', 'Время в игре'), ('kills', 'Убийства')]
BTN_H = 15


def button(label, sel):
    tw = text_w(label, bold=sel)
    w = text_w(label, bold=True) + 9
    if sel:
        tw = text_w(label)
        im = notched(w, BTN_H, (184, 134, 40, 255), GOLD_L, (150, 106, 28, 255))
        draw_text(im, (w - tw) // 2, 4, label, (255, 248, 226, 255))
    else:
        im = notched(w, BTN_H, (24, 20, 14, 246), GOLD, (52, 42, 24, 255))
        draw_text(im, (w - tw) // 2, 4, label, (228, 222, 208, 255))
    return im


def title(s='ТОП ИГРОКОВ'):
    # bold MC font at 2x, white with black outline and a deep 3D shadow
    w = text_w(s, bold=True) + 1
    base = Image.new('L', (w, 8))
    cx = 0
    for ch in s:
        if ch != ' ':
            a, _ = GLYPHS[ch]
            base.paste(255, (cx, 0), a); base.paste(255, (cx + 1, 0), a)
        cx += adv(ch, True)
    big = base.resize((w * 2, 16), Image.NEAREST)
    Wt, Ht = big.width + 4, big.height + 6
    im = Image.new('RGBA', (Wt, Ht))
    m = big.load()
    out = im.load()
    def lit(x, y):
        return 0 <= x < big.width and 0 <= y < big.height and m[x, y] > 0
    # shadow (3px down), then outline, then fill
    for y in range(Ht):
        for x in range(Wt):
            gx, gy = x - 2, y - 1
            if any(lit(gx, gy - d) for d in (2, 3)) and not lit(gx, gy):
                out[x, y] = (40, 34, 30, 255)
    for y in range(Ht):
        for x in range(Wt):
            gx, gy = x - 2, y - 1
            if not lit(gx, gy) and any(lit(gx + a, gy + b) for a in (-1, 0, 1) for b in (-1, 0, 1)):
                out[x, y] = (12, 10, 9, 255)
    for y in range(Ht):
        for x in range(Wt):
            gx, gy = x - 2, y - 1
            if lit(gx, gy):
                out[x, y] = (255, 255, 255, 255) if gy < 12 else (222, 222, 222, 255)
    return im


ICONS = {
    'person': ["...##...", "..####..", "..####..", "...##...", "..####..", ".######.", ".######.", "........"],
    'coin': ["..####..", ".#oooo#.", "#oo##oo#", "#o#oo#o#", "#o#oo#o#", "#oo##oo#", ".#oooo#.", "..####.."],
    'clock': ["..####..", ".#oooo#.", "#ooo#oo#", "#ooo#oo#", "#ooo##o#", "#oooooo#", ".#oooo#.", "..####.."],
    'sword': [".......#", "......##", ".....##.", "#..##...", ".###....", "..##....", ".#.##...", "#......."],
    'refresh': ["..####.#", ".#....##", "#....###", "#.......", ".......#", "###....#", "##....#.", "#.####.."],
}
ICOL = {'person': {'#': (240, 240, 240, 255)},
        'coin': {'#': (190, 132, 36, 255), 'o': (255, 212, 104, 255)},
        'clock': {'#': (120, 150, 190, 255), 'o': (214, 234, 255, 255)},
        'sword': {'#': (255, 118, 118, 255)},
        'refresh': {'#': (240, 240, 240, 255)}}


def icon(n):
    im = Image.new('RGBA', (8, 8))
    for y, r in enumerate(ICONS[n]):
        for x, c in enumerate(r):
            if c in ICOL[n]:
                im.putpixel((x, y), ICOL[n][c])
    return im


# ---------------- build ----------------
FONT = []  # (char, file, height, ascent)
def add(ch, name, im, ascent):
    im.save(f'{OUT}/{name}.png')
    FONT.append((ch, name, im.height, ascent))

add('\ue100', 'row_n', row('n'), 10)
add('\ue101', 'row_g', row('g'), 10)
add('\ue102', 'row_s', row('s'), 10)
add('\ue103', 'row_b', row('b'), 10)
add('\ue104', 'header', header(), 12)
add('\ue105', 'personal', personal(), 10)
add('\ue106', 'footer', notched(200, 15, (24, 20, 14, 246), GOLD, (52, 42, 24, 255)), 10)
t = title()
add('\ue110', 'title', t, t.height - 3)
for i, n in enumerate(['person', 'coin', 'clock', 'sword', 'refresh']):
    add(chr(0xE120 + i), f'icon_{n}', icon(n), 7)
BTN_W = {}
for i, (key, label) in enumerate(BUTTONS):
    n = button(label, False); s = button(label, True)
    add(chr(0xE130 + i * 2), f'btn_{key}_n', n, 11)
    add(chr(0xE131 + i * 2), f'btn_{key}_s', s, 11)
    BTN_W[key] = n.width

providers = [{"type": "bitmap", "file": f"oksmp:font/topboard/{n}.png", "height": h, "ascent": a, "chars": [c]} for c, n, h, a in FONT]
spaces = {}
for i in range(9):
    spaces[chr(0xE001 + i)] = -(1 << i)
    spaces[chr(0xE011 + i)] = (1 << i)
providers.append({"type": "space", "advances": spaces})
json.dump({"providers": providers}, open(f'{OUT}/board.json', 'w'), ensure_ascii=False, indent=1)

# widths for the plugin (default MC font advances)
widths = {c: adv(c) for c in GLYPHS}
json.dump({"widths": widths, "buttons": BTN_W, "title_w": t.width}, open(f'{OUT}/metrics.json', 'w'), ensure_ascii=False)
print('title', t.size, 'buttons', BTN_W, 'glyphs', len(widths))
