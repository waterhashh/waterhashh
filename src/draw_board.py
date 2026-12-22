import cairo, math, random, os

OUT = '/tmp/rpw/tex'
os.makedirs(OUT, exist_ok=True)


def rgba(h, a=1.0):
    h = h.lstrip('#')
    return (int(h[0:2], 16) / 255, int(h[2:4], 16) / 255, int(h[4:6], 16) / 255, a)


def rrect(ctx, x, y, w, h, r):
    r = min(r, h / 2, w / 2)
    ctx.new_sub_path()
    ctx.arc(x + w - r, y + r, r, -math.pi / 2, 0)
    ctx.arc(x + w - r, y + h - r, r, 0, math.pi / 2)
    ctx.arc(x + r, y + h - r, r, math.pi / 2, math.pi)
    ctx.arc(x + r, y + r, r, math.pi, 3 * math.pi / 2)
    ctx.close_path()


def surface(w, h):
    s = cairo.ImageSurface(cairo.FORMAT_ARGB32, w, h)
    return s, cairo.Context(s)


def snowflake(ctx, cx, cy, size, alpha):
    ctx.save()
    ctx.set_source_rgba(1, 1, 1, alpha)
    ctx.set_line_width(max(0.8, size / 7))
    ctx.set_line_cap(cairo.LINE_CAP_ROUND)
    for i in range(6):
        a = i * math.pi / 3
        dx, dy = math.cos(a), math.sin(a)
        ctx.move_to(cx, cy)
        ctx.line_to(cx + dx * size, cy + dy * size)
        for t in (0.55,):
            bx, by = cx + dx * size * t, cy + dy * size * t
            for s in (-1, 1):
                b = a + s * math.pi / 4
                ctx.move_to(bx, by)
                ctx.line_to(bx + math.cos(b) * size * 0.3, by + math.sin(b) * size * 0.3)
    ctx.stroke()
    ctx.restore()


# ---------- board background ----------
def board():
    W, H = 256, 196
    s, c = surface(W, H)
    r = 12
    # soft outer glow border
    rrect(c, 0.5, 0.5, W - 1, H - 1, r)
    g = cairo.LinearGradient(0, 0, 0, H)
    g.add_color_stop_rgba(0, *rgba('#13233D', 0.93))
    g.add_color_stop_rgba(0.55, *rgba('#171D38', 0.93))
    g.add_color_stop_rgba(1, *rgba('#1C1733', 0.93))
    c.set_source(g)
    c.fill_preserve()
    # border: soft ice -> lavender
    bg = cairo.LinearGradient(0, 0, W, H)
    bg.add_color_stop_rgba(0, *rgba('#A9DEFF', 0.55))
    bg.add_color_stop_rgba(1, *rgba('#C7B6FF', 0.45))
    c.set_source(bg)
    c.set_line_width(1.6)
    c.stroke()
    # inner subtle highlight on top
    c.save()
    rrect(c, 2, 2, W - 4, H - 4, r - 2)
    c.clip()
    hg = cairo.LinearGradient(0, 0, 0, 40)
    hg.add_color_stop_rgba(0, 1, 1, 1, 0.07)
    hg.add_color_stop_rgba(1, 1, 1, 1, 0.0)
    c.set_source(hg)
    c.paint()
    # aurora-like soft blob
    rg = cairo.RadialGradient(W * 0.82, H * 0.12, 4, W * 0.82, H * 0.12, 120)
    rg.add_color_stop_rgba(0, *rgba('#8FDEFD', 0.10))
    rg.add_color_stop_rgba(1, *rgba('#8FDEFD', 0.0))
    c.set_source(rg)
    c.paint()
    rg = cairo.RadialGradient(W * 0.12, H * 0.95, 4, W * 0.12, H * 0.95, 130)
    rg.add_color_stop_rgba(0, *rgba('#B9A6FF', 0.09))
    rg.add_color_stop_rgba(1, *rgba('#B9A6FF', 0.0))
    c.set_source(rg)
    c.paint()
    # faint snowflakes
    random.seed(7)
    for _ in range(16):
        snowflake(c, random.uniform(8, W - 8), random.uniform(8, H - 8), random.uniform(2.5, 5.5), random.uniform(0.035, 0.07))
    c.restore()
    s.write_to_png(f'{OUT}/board.png')


# ---------- title pill ----------
def title():
    W, H = 240, 26
    s, c = surface(W, H)
    rrect(c, 0.5, 0.5, W - 1, H - 1, 9)
    g = cairo.LinearGradient(0, 0, W, 0)
    g.add_color_stop_rgba(0, *rgba('#2C4F80', 0.92))
    g.add_color_stop_rgba(0.5, *rgba('#37508C', 0.92))
    g.add_color_stop_rgba(1, *rgba('#4A4389', 0.92))
    c.set_source(g)
    c.fill_preserve()
    b = cairo.LinearGradient(0, 0, W, 0)
    b.add_color_stop_rgba(0, *rgba('#B5E4FF', 0.55))
    b.add_color_stop_rgba(1, *rgba('#D2C4FF', 0.50))
    c.set_source(b)
    c.set_line_width(1.2)
    c.stroke()
    c.save()
    rrect(c, 1.5, 1.5, W - 3, H / 2 - 1, 8)
    c.clip()
    hg = cairo.LinearGradient(0, 0, 0, H / 2)
    hg.add_color_stop_rgba(0, 1, 1, 1, 0.16)
    hg.add_color_stop_rgba(1, 1, 1, 1, 0.02)
    c.set_source(hg)
    c.paint()
    c.restore()
    s.write_to_png(f'{OUT}/title.png')


# ---------- header band ----------
def header():
    W, H = 240, 20
    s, c = surface(W, H)
    rrect(c, 0.5, 0.5, W - 1, H - 1, 6)
    c.set_source_rgba(*rgba('#0B1426', 0.55))
    c.fill()
    g = cairo.LinearGradient(0, 0, W, 0)
    g.add_color_stop_rgba(0, *rgba('#A9DEFF', 0.0))
    g.add_color_stop_rgba(0.5, *rgba('#BFD9FF', 0.45))
    g.add_color_stop_rgba(1, *rgba('#C7B6FF', 0.0))
    c.set_source(g)
    c.rectangle(10, H - 2, W - 20, 1)
    c.fill()
    s.write_to_png(f'{OUT}/header.png')


# ---------- cells ----------
STYLES = {
    'normal': dict(fill=('#FFFFFF', 0.055, '#FFFFFF', 0.035), border=('#DDEBFF', 0.13), accent=None),
    'first': dict(fill=('#FFD978', 0.40, '#FFB45E', 0.26), border=('#FFE29A', 0.80), accent='#FFD25C'),
    'second': dict(fill=('#E9F1FB', 0.32, '#A9BBD3', 0.20), border=('#EEF4FC', 0.75), accent='#E4EEFA'),
    'third': dict(fill=('#FFC39A', 0.36, '#E08A5E', 0.22), border=('#FFCBA6', 0.78), accent='#FFAE78'),
}


def cell(kind, part, W, H):
    st = STYLES[kind]
    s, c = surface(W, H)
    rad = 6
    rrect(c, 0.5, 0.5, W - 1, H - 1, rad)
    f1, a1, f2, a2 = st['fill']
    g = cairo.LinearGradient(0, 0, W, 0) if part != 'place' else cairo.LinearGradient(0, 0, 0, H)
    g.add_color_stop_rgba(0, *rgba(f1, a1))
    g.add_color_stop_rgba(1, *rgba(f2, a2))
    c.set_source(g)
    c.fill_preserve()
    bc, ba = st['border']
    c.set_source_rgba(*rgba(bc, ba))
    c.set_line_width(1.0)
    c.stroke()
    # top soft shine
    c.save()
    rrect(c, 1, 1, W - 2, H / 2, rad - 1)
    c.clip()
    hg = cairo.LinearGradient(0, 0, 0, H / 2)
    hg.add_color_stop_rgba(0, 1, 1, 1, 0.10 if kind != 'normal' else 0.05)
    hg.add_color_stop_rgba(1, 1, 1, 1, 0.0)
    c.set_source(hg)
    c.paint()
    c.restore()
    if st['accent'] and part == 'place':
        # medal glow behind the number
        rg = cairo.RadialGradient(W / 2, H / 2, 1, W / 2, H / 2, H * 0.75)
        rg.add_color_stop_rgba(0, *rgba(st['accent'], 0.55))
        rg.add_color_stop_rgba(1, *rgba(st['accent'], 0.0))
        c.save()
        rrect(c, 1, 1, W - 2, H - 2, rad - 1)
        c.clip()
        c.set_source(rg)
        c.paint()
        c.restore()
    s.write_to_png(f'{OUT}/{part}_{kind}.png')


def personal():
    W, H = 240, 20
    s, c = surface(W, H)
    rrect(c, 0.5, 0.5, W - 1, H - 1, 7)
    g = cairo.LinearGradient(0, 0, W, 0)
    g.add_color_stop_rgba(0, *rgba('#7DD3FC', 0.22))
    g.add_color_stop_rgba(1, *rgba('#B9A6FF', 0.20))
    c.set_source(g)
    c.fill_preserve()
    b = cairo.LinearGradient(0, 0, W, 0)
    b.add_color_stop_rgba(0, *rgba('#A9E4FF', 0.60))
    b.add_color_stop_rgba(1, *rgba('#CDBEFF', 0.55))
    c.set_source(b)
    c.set_line_width(1.0)
    c.stroke()
    s.write_to_png(f'{OUT}/personal.png')


board(); title(); header(); personal()
for k in STYLES:
    cell(k, 'place', 42, 20)
    cell(k, 'name', 252, 20)
    cell(k, 'value', 116, 20)
print(sorted(os.listdir(OUT)))
