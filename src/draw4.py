"""Buttons/footer/header/personal with notched pixel frames + labels in the real Minecraft font."""
import base64, io, os, sys
from PIL import Image, ImageDraw
sys.path.insert(0, '/tmp/rpw/mcfont')
from fonts import ASCII_B64, NLE_B64, ASCII_ROWS, NLE_ROWS

OUT = '/tmp/rpw/tex4'
os.makedirs(OUT, exist_ok=True)

ascii_img = Image.open(io.BytesIO(base64.b64decode(ASCII_B64))).convert('RGBA')
nle_img = Image.open(io.BytesIO(base64.b64decode(NLE_B64))).convert('RGBA')
GLYPHS = {}
for img, rows in ((ascii_img, ASCII_ROWS), (nle_img, NLE_ROWS)):
    for r, row in enumerate(rows):
        for c, ch in enumerate(row):
            if ch == '\0' or ch in GLYPHS:
                continue
            cell = img.crop((c * 8, r * 8, c * 8 + 8, r * 8 + 8))
            a = cell.getchannel('A')
            bbox = a.getbbox()
            w = (bbox[2] if bbox else 0)
            GLYPHS[ch] = (a, w)


def text_width(s, bold=False):
    w = 0
    for ch in s:
        if ch == ' ':
            w += 4
            continue
        w += GLYPHS[ch][1] + 1 + (1 if bold else 0)
    return w - 1


def draw_text(im, x, y, s, color, shadow=True, bold=False):
    def put(dx, dy, col):
        cx = x + dx
        for ch in s:
            if ch == ' ':
                cx += 4
                continue
            a, w = GLYPHS[ch]
            layer = Image.new('RGBA', (8, 8), col)
            im.paste(layer, (cx, y + dy), a)
            if bold:
                im.paste(layer, (cx + 1, y + dy), a)
            cx += w + 1 + (1 if bold else 0)
    if shadow:
        sc = tuple(int(v * 0.25) for v in color[:3]) + (255,)
        put(1, 1, sc)
    put(0, 0, color)


def notched(W, H, fill, border, inner=None, notch=2, corners=(1, 1, 1, 1)):
    """Pixel panel with stepped (notched) corners. corners = (tl, tr, bl, br)."""
    im = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    px = im.load()
    def corner_cut(x, y):
        tl, tr, bl, br = corners
        for (on, cx, cy) in ((tl, 0, 0), (tr, W - 1, 0), (bl, 0, H - 1), (br, W - 1, H - 1)):
            if not on:
                continue
            dx, dy = abs(x - cx), abs(y - cy)
            if dx + dy < notch:
                return True
        return False
    for y in range(H):
        for x in range(W):
            if corner_cut(x, y):
                continue
            px[x, y] = fill
    # border: pixels in shape adjacent to outside
    def inside(x, y):
        return 0 <= x < W and 0 <= y < H and not corner_cut(x, y)
    edge = []
    for y in range(H):
        for x in range(W):
            if not inside(x, y):
                continue
            if any(not inside(x + dx, y + dy) for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                edge.append((x, y))
    for x, y in edge:
        px[x, y] = border
    if inner:
        es = set(edge)
        for y in range(H):
            for x in range(W):
                if inside(x, y) and (x, y) not in es and any((x + dx, y + dy) in es for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                    px[x, y] = inner
    return im


GOLD_L = (245, 214, 140, 255)
GOLD = (214, 174, 84, 255)
GOLD_D = (120, 92, 40, 255)
SEL_FILL = (184, 134, 40, 255)
SEL_IN = (150, 106, 28, 255)
DARK = (24, 20, 14, 245)
DARK_IN = (52, 42, 24, 255)

# synth 'й' from 'и' + breve
_a, _w = GLYPHS['и']
_a = _a.copy(); _px = _a.load()
for (x, y) in ((1, 0), (3, 0), (2, 1)):
    _px[x, y] = 255
GLYPHS['й'] = (_a, _w)

BW, BH = 88, 16
LABELS = {'A': 'Богатые', 'B': 'Время в игре', 'C': 'Убийства'}
for ch, label in LABELS.items():
    # normal
    im = notched(BW, BH, DARK, GOLD, DARK_IN, notch=3)
    tw = text_width(label)
    draw_text(im, (BW - tw) // 2, (BH - 8) // 2 + 1, label, (226, 220, 206, 255))
    im.save(f'{OUT}/btn_{ch}.png')
    # selected
    im = notched(BW, BH, SEL_FILL, GOLD_L, SEL_IN, notch=3)
    tw = text_width(label, bold=True)
    draw_text(im, (BW - tw) // 2, (BH - 8) // 2 + 1, label, (255, 244, 214, 255), bold=True)
    im.save(f'{OUT}/btn_{ch.lower()}.png')

# footer frame (text is drawn by the game)
notched(200, 20, DARK, GOLD, GOLD_D, notch=3).save(f'{OUT}/footer.png')
print('ok', {k: text_width(v) for k, v in LABELS.items()})
