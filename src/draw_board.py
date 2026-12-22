import cairo, math, os
from PIL import Image

OUT = '/tmp/rpw/tex2'
os.makedirs(OUT, exist_ok=True)


def rgba(h, a=1.0):
    h = h.lstrip('#')
    return (int(h[0:2], 16) / 255, int(h[2:4], 16) / 255, int(h[4:6], 16) / 255, a)


def surf(w, h):
    s = cairo.ImageSurface(cairo.FORMAT_ARGB32, w, h)
    c = cairo.Context(s)
    c.set_antialias(cairo.ANTIALIAS_NONE)
    return s, c


def box(c, x, y, w, h, fill, border, bw=1):
    c.rectangle(x, y, w, h)
    c.set_source_rgba(*fill)
    c.fill()
    if border:
        c.set_source_rgba(*border)
        c.rectangle(x + bw / 2, y + bw / 2, w - bw, h - bw)
        c.set_line_width(bw)
        c.stroke()


GOLD = '#D4AC52'
GOLD_D = '#8C6A2A'


def board():
    W, H = 240, 200
    s, c = surf(W, H)
    box(c, 0, 0, W, H, rgba('#17130D', 0.90), rgba(GOLD, 1.0), 2)
    c.set_source_rgba(*rgba(GOLD_D, 0.9))
    c.rectangle(3.5, 3.5, W - 7, H - 7)
    c.set_line_width(1)
    c.stroke()
    s.write_to_png(f'{OUT}/board.png')


def header():
    W, H = 240, 16
    s, c = surf(W, H)
    g = cairo.LinearGradient(0, 0, 0, H)
    g.add_color_stop_rgba(0, *rgba('#7A5F2C', 0.95))
    g.add_color_stop_rgba(1, *rgba('#5E4820', 0.95))
    c.rectangle(0, 0, W, H)
    c.set_source(g)
    c.fill()
    c.set_source_rgba(*rgba(GOLD, 0.9))
    c.rectangle(0, H - 1, W, 1)
    c.fill()
    s.write_to_png(f'{OUT}/header.png')


ROWS = {
    'normal': ('#2B2518', '#231E13', '#4A3D22'),
    'first': ('#C99A3E', '#A97D2C', '#F1CF7A'),
    'second': ('#6F7A8C', '#596374', '#B9C3D2'),
    'third': ('#9A6440', '#7E4F31', '#D69A6E'),
}


def cell(kind, part, W, H):
    top, bot, line = ROWS[kind]
    s, c = surf(W, H)
    g = cairo.LinearGradient(0, 0, 0, H)
    g.add_color_stop_rgba(0, *rgba(top, 0.95))
    g.add_color_stop_rgba(1, *rgba(bot, 0.95))
    c.rectangle(0, 0, W, H)
    c.set_source(g)
    c.fill()
    # gold column separators + row lines
    c.set_source_rgba(*rgba(GOLD, 0.85 if kind == 'normal' else 0.55))
    c.rectangle(0, 0, 1, H); c.fill()
    c.rectangle(W - 1, 0, 1, H); c.fill()
    c.set_source_rgba(*rgba(line, 0.9))
    c.rectangle(0, H - 1, W, 1); c.fill()
    if kind != 'normal':
        c.set_source_rgba(1, 1, 1, 0.12)
        c.rectangle(1, 0, W - 2, 1); c.fill()
    s.write_to_png(f'{OUT}/{part}_{kind}.png')


def personal():
    W, H = 240, 16
    s, c = surf(W, H)
    g = cairo.LinearGradient(0, 0, 0, H)
    g.add_color_stop_rgba(0, *rgba('#4E3E1F', 0.95))
    g.add_color_stop_rgba(1, *rgba('#3D3017', 0.95))
    c.rectangle(0, 0, W, H); c.set_source(g); c.fill()
    c.set_source_rgba(*rgba(GOLD, 0.95))
    c.rectangle(0, 0, W, 1); c.fill()
    c.rectangle(0, H - 1, W, 1); c.fill()
    c.rectangle(0, 0, 1, H); c.fill()
    c.rectangle(W - 1, 0, 1, H); c.fill()
    s.write_to_png(f'{OUT}/personal.png')


def footer():
    W, H = 200, 18
    s, c = surf(W, H)
    box(c, 0, 0, W, H, rgba('#17130D', 0.92), rgba(GOLD, 1.0), 2)
    s.write_to_png(f'{OUT}/footer.png')


# ---- 8x8 pixel icons ----
ICONS = {
    'person': ["...##...", "..####..", "..####..", "...##...", "..####..", ".######.", ".######.", "........"],
    'sword': [".......#", "......##", ".....##.", "#..##...", ".###....", "..##....", ".#.##...", "#......."],
    'coin': ["..####..", ".#oooo#.", "#oo##oo#", "#o#oo#o#", "#o#oo#o#", "#oo##oo#", ".#oooo#.", "..####.."],
    'clock': ["..####..", ".#....#.", "#...#..#", "#...#..#", "#...###.", "#......#", ".#....#.", "..####.."],
    'refresh': ["..####.#", ".#....##", "#....###", "#.......", ".......#", "###....#", "##....#.", "#.####.."],
}
COL = {
    'person': {'#': (235, 235, 235, 255)},
    'sword': {'#': (255, 120, 120, 255)},
    'coin': {'#': (196, 140, 40, 255), 'o': (255, 214, 110, 255)},
    'clock': {'#': (150, 205, 255, 255)},
    'refresh': {'#': (240, 240, 240, 255)},
}


def icons():
    for n, rows in ICONS.items():
        im = Image.new('RGBA', (8, 8), (0, 0, 0, 0))
        for y, r in enumerate(rows):
            for x, ch in enumerate(r):
                if ch in COL[n]:
                    im.putpixel((x, y), COL[n][ch])
        im.save(f'{OUT}/icon_{n}.png')


board(); header(); personal(); footer(); icons()
for k in ROWS:
    cell(k, 'place', 40, 16)
    cell(k, 'name', 240, 16)
    cell(k, 'value', 110, 16)
print(sorted(os.listdir(OUT)))
