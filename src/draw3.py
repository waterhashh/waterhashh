import os
from PIL import Image, ImageDraw

OUT = '/tmp/rpw/tex3'
os.makedirs(OUT, exist_ok=True)

GOLD = (214, 174, 84, 255)
GOLD_IN = (120, 92, 40, 255)
SEP = (196, 158, 74, 235)
LINE = (58, 48, 30, 255)
ROWS = {
    'normal': ((43, 37, 25, 242), (35, 30, 20, 242)),
    'first': ((205, 158, 66, 245), (176, 132, 48, 245)),
    'second': ((112, 124, 142, 245), (92, 102, 118, 245)),
    'third': ((158, 104, 66, 245), (130, 82, 50, 245)),
}


def vgrad(im, top, bot, box=None):
    x0, y0, x1, y1 = box or (0, 0, im.width, im.height)
    d = ImageDraw.Draw(im)
    h = y1 - y0
    for y in range(h):
        t = y / max(1, h - 1)
        c = tuple(int(top[i] + (bot[i] - top[i]) * t) for i in range(4))
        d.line([(x0, y0 + y), (x1 - 1, y0 + y)], fill=c)


def frame_side(d, x, h, left):
    # 3px outer frame: gold, dark gold, gold-in
    if left:
        d.rectangle([x, 0, x + 1, h - 1], fill=GOLD)
        d.rectangle([x + 2, 0, x + 2, h - 1], fill=GOLD_IN)
    else:
        d.rectangle([x - 1, 0, x, h - 1], fill=GOLD)
        d.rectangle([x - 2, 0, x - 2, h - 1], fill=GOLD_IN)


def cell(kind, part, W, H=20):
    im = Image.new('RGBA', (W, H))
    top, bot = ROWS[kind]
    vgrad(im, top, bot)
    d = ImageDraw.Draw(im)
    d.line([(0, H - 1), (W - 1, H - 1)], fill=LINE if kind == 'normal' else (0, 0, 0, 90))
    if kind != 'normal':
        d.line([(0, 0), (W - 1, 0)], fill=(255, 255, 255, 40))
    if part == 'place':
        frame_side(d, 0, H, True)
        d.line([(W - 1, 0), (W - 1, H - 1)], fill=SEP)
    if part == 'value':
        d.line([(0, 0), (0, H - 1)], fill=SEP)
        frame_side(d, W - 1, H, False)
    im.save(f'{OUT}/{part}_{kind}.png')


def header(W=256, H=21):
    im = Image.new('RGBA', (W, H))
    vgrad(im, (128, 99, 46, 248), (96, 73, 32, 248))
    d = ImageDraw.Draw(im)
    d.rectangle([0, 0, W - 1, 2], fill=GOLD)
    d.line([(0, 3), (W - 1, 3)], fill=GOLD_IN)
    d.rectangle([0, 0, 1, H - 1], fill=GOLD)
    d.rectangle([W - 2, 0, W - 1, H - 1], fill=GOLD)
    d.line([(0, H - 1), (W - 1, H - 1)], fill=GOLD)
    im.save(f'{OUT}/header.png')


def personal(W=256, H=21):
    im = Image.new('RGBA', (W, H))
    vgrad(im, (78, 62, 31, 248), (62, 49, 23, 248))
    d = ImageDraw.Draw(im)
    d.line([(0, 0), (W - 1, 0)], fill=GOLD)
    d.rectangle([0, H - 3, W - 1, H - 1], fill=GOLD)
    d.line([(0, H - 4), (W - 1, H - 4)], fill=GOLD_IN)
    d.rectangle([0, 0, 1, H - 1], fill=GOLD)
    d.rectangle([W - 2, 0, W - 1, H - 1], fill=GOLD)
    im.save(f'{OUT}/personal.png')


def footer(W=200, H=20):
    im = Image.new('RGBA', (W, H), (24, 20, 13, 238))
    d = ImageDraw.Draw(im)
    d.rectangle([0, 0, W - 1, H - 1], outline=GOLD, width=2)
    d.rectangle([2, 2, W - 3, H - 3], outline=GOLD_IN, width=1)
    im.save(f'{OUT}/footer.png')


header(); personal(); footer()
for k in ROWS:
    cell(k, 'place', 38)
    cell(k, 'name', 208)
    cell(k, 'value', 108)

# icons reused
import shutil
for f in os.listdir('/tmp/rpw/tex2'):
    if f.startswith('icon_'):
        shutil.copy(f'/tmp/rpw/tex2/{f}', f'{OUT}/{f}')
print(sorted(os.listdir(OUT)))
