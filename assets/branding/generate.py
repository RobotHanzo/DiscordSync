#!/usr/bin/env python3
"""
Generates the DiscordSync brand assets: logo, icon and banner (SVG + PNG).

Everything is pixel art on an integer grid, so the SVG and the PNG are produced from the very same pixel
buffer (no SVG rasterizer is needed). The SVGs contain only <path> rectangles with crisp edges and no fonts:
the wordmark is drawn with the small bitmap font defined below.

    python assets/branding/generate.py          # writes next to this script (PNG needs Pillow: pip install pillow)

Edit the palette / geometry below and re-run to tweak the look.
"""
import os
import random
import sys

HERE = os.path.dirname(os.path.abspath(__file__))

# --------------------------------------------------------------------------------------------------------------
# Palette
# --------------------------------------------------------------------------------------------------------------
OUTLINE = "#14152b"       # near-black navy outline around the bubbles
BLURPLE = "#5865f2"       # Discord's brand blurple
GRASS = ["#5cae3f", "#6fc24c", "#4a9633"]
DIRT = ["#8b5d3b", "#73492c", "#a1714a"]
WHITE = "#ffffff"
GREEN_TEXT = "#86d956"


def _rgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def mix(a, b, t):
    ra, rb = _rgb(a), _rgb(b)
    return "#%02x%02x%02x" % tuple(round(ra[i] + (rb[i] - ra[i]) * t) for i in range(3))


def lighten(c, t):
    return mix(c, "#ffffff", t)


def darken(c, t):
    return mix(c, "#000000", t)


def noise(x, y, salt=0):
    """Deterministic pseudo random 0..99 for a cell (so the art never changes between runs)."""
    n = (x * 374761393 + y * 668265263 + salt * 2147483647) & 0xFFFFFFFF
    n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
    return (n ^ (n >> 16)) % 100


# --------------------------------------------------------------------------------------------------------------
# Pixel canvas with PNG / SVG writers
# --------------------------------------------------------------------------------------------------------------
class Canvas:
    def __init__(self, w, h):
        self.w, self.h = w, h
        self.px = [[None] * w for _ in range(h)]

    def set(self, x, y, c):
        if 0 <= x < self.w and 0 <= y < self.h:
            self.px[y][x] = c

    def get(self, x, y):
        if 0 <= x < self.w and 0 <= y < self.h:
            return self.px[y][x]
        return None

    def rect(self, x, y, w, h, c):
        for yy in range(y, y + h):
            for xx in range(x, x + w):
                self.set(xx, yy, c)

    def blit(self, src, ox, oy, scale=1):
        """Copy the non-transparent pixels of `src` here, each one becoming a scale x scale block."""
        for y in range(src.h):
            for x in range(src.w):
                c = src.px[y][x]
                if c is not None:
                    self.rect(ox + x * scale, oy + y * scale, scale, scale, c)

    # -- writers ---------------------------------------------------------------------------------------------
    def save_png(self, path, scale):
        try:
            from PIL import Image
        except ImportError:
            print("  (skipping %s: Pillow is not installed)" % os.path.basename(path))
            return
        img = Image.new("RGBA", (self.w, self.h), (0, 0, 0, 0))
        put = img.load()
        for y in range(self.h):
            for x in range(self.w):
                c = self.px[y][x]
                if c is not None:
                    put[x, y] = _rgb(c) + (255,)
        img = img.resize((self.w * scale, self.h * scale), Image.NEAREST)
        img.save(path, optimize=True)

    def save_svg(self, path, scale, title, desc):
        by_color = {}
        for y in range(self.h):
            x = 0
            while x < self.w:
                c = self.px[y][x]
                if c is None:
                    x += 1
                    continue
                x2 = x
                while x2 + 1 < self.w and self.px[y][x2 + 1] == c:
                    x2 += 1
                by_color.setdefault(c, []).append((x, y, x2 - x + 1))
                x = x2 + 1
        paths = []
        for color in sorted(by_color):
            # merge vertically stacked identical runs into taller rectangles
            runs = sorted(by_color[color], key=lambda r: (r[0], r[2], r[1]))
            merged, cur = [], None
            for x, y, w in runs:
                if cur and cur[0] == x and cur[2] == w and cur[1] + cur[3] == y:
                    cur[3] += 1
                else:
                    if cur:
                        merged.append(cur)
                    cur = [x, y, w, 1]
            if cur:
                merged.append(cur)
            d = "".join("M%d %dh%dv%dh-%dz" % (x, y, w, h, w) for x, y, w, h in merged)
            paths.append('<path fill="%s" d="%s"/>' % (color, d))
        svg = (
            '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d" width="%d" height="%d" '
            'shape-rendering="crispEdges" role="img" aria-labelledby="t d">\n'
            "<title id=\"t\">%s</title>\n<desc id=\"d\">%s</desc>\n%s\n</svg>\n"
            % (self.w, self.h, self.w * scale, self.h * scale, title, desc, "\n".join(paths))
        )
        with open(path, "w", encoding="utf-8", newline="\n") as f:
            f.write(svg)


# --------------------------------------------------------------------------------------------------------------
# Bitmap font (5 px wide, caps are 7 rows tall; lowercase x-height is 5 rows; `y` has a descender)
# Header line: <char>|<top row offset>; the rows follow, '#' is ink.
# --------------------------------------------------------------------------------------------------------------
_FONT_SRC = """
A|0
.###.
#...#
#...#
#####
#...#
#...#
#...#

B|0
####.
#...#
#...#
####.
#...#
#...#
####.

C|0
.###.
#...#
#....
#....
#....
#...#
.###.

D|0
####.
#...#
#...#
#...#
#...#
#...#
####.

E|0
#####
#....
#....
####.
#....
#....
#####

F|0
#####
#....
#....
####.
#....
#....
#....

G|0
.###.
#...#
#....
#.###
#...#
#...#
.###.

H|0
#...#
#...#
#...#
#####
#...#
#...#
#...#

I|0
.###.
..#..
..#..
..#..
..#..
..#..
.###.

J|0
..###
...#.
...#.
...#.
...#.
#..#.
.##..

K|0
#...#
#..#.
#.#..
##...
#.#..
#..#.
#...#

L|0
#....
#....
#....
#....
#....
#....
#####

M|0
#...#
##.##
#.#.#
#.#.#
#...#
#...#
#...#

N|0
#...#
##..#
#.#.#
#..##
#...#
#...#
#...#

O|0
.###.
#...#
#...#
#...#
#...#
#...#
.###.

P|0
####.
#...#
#...#
####.
#....
#....
#....

Q|0
.###.
#...#
#...#
#...#
#.#.#
#..#.
.##.#

R|0
####.
#...#
#...#
####.
#.#..
#..#.
#...#

S|0
.####
#....
#....
.###.
....#
....#
####.

T|0
#####
..#..
..#..
..#..
..#..
..#..
..#..

U|0
#...#
#...#
#...#
#...#
#...#
#...#
.###.

V|0
#...#
#...#
#...#
#...#
#...#
.#.#.
..#..

W|0
#...#
#...#
#...#
#.#.#
#.#.#
##.##
#...#

X|0
#...#
#...#
.#.#.
..#..
.#.#.
#...#
#...#

Y|0
#...#
#...#
.#.#.
..#..
..#..
..#..
..#..

Z|0
#####
....#
...#.
..#..
.#...
#....
#####

0|0
.###.
#...#
#..##
#.#.#
##..#
#...#
.###.

1|0
..#..
.##..
..#..
..#..
..#..
..#..
.###.

2|0
.###.
#...#
....#
...#.
..#..
.#...
#####

3|0
####.
....#
....#
.###.
....#
....#
####.

4|0
...#.
..##.
.#.#.
#..#.
#####
...#.
...#.

5|0
#####
#....
####.
....#
....#
#...#
.###.

6|0
.###.
#....
#....
####.
#...#
#...#
.###.

7|0
#####
....#
...#.
..#..
.#...
.#...
.#...

8|0
.###.
#...#
#...#
.###.
#...#
#...#
.###.

9|0
.###.
#...#
#...#
.####
....#
....#
.###.

i|0
#
.
#
#
#
#
#

s|2
.####
#....
.###.
....#
####.

c|2
.####
#....
#....
#....
.####

o|2
.###.
#...#
#...#
#...#
.###.

r|2
#.##.
##..#
#....
#....
#....

d|0
....#
....#
.####
#...#
#...#
#...#
.####

y|2
#...#
#...#
#...#
.####
....#
....#
.###.

n|2
#.##.
##..#
#...#
#...#
#...#

.|6
#

,|6
#
#

-|3
###

*|3
#

+|1
..#..
..#..
#####
..#..
..#..

~|1
..#...#..
.#.....#.
#########
.#.....#.
..#...#..
"""


def _load_font():
    font = {}
    for block in _FONT_SRC.strip().split("\n\n"):
        lines = block.strip().split("\n")
        ch, top = lines[0].split("|")
        rows = lines[1:]
        font[ch] = (int(top), rows, len(rows[0]))
    return font


FONT = _load_font()
SPACE = 3  # width of a space, in font pixels


def text_width(s, spacing=1):
    total = 0
    for i, ch in enumerate(s):
        total += SPACE if ch == " " else FONT[ch][2]
        if i < len(s) - 1:
            total += spacing
    return total


def draw_text(cv, s, x, y, color, scale=1, spacing=1):
    """Draws `s` with its top-left at (x, y); x/y/scale are in canvas pixels. Returns the advance in canvas px."""
    cx = x
    for ch in s:
        if ch == " ":
            cx += (SPACE + spacing) * scale
            continue
        top, rows, w = FONT[ch]
        for ry, row in enumerate(rows):
            for rx, v in enumerate(row):
                if v == "#":
                    cv.rect(cx + rx * scale, y + (top + ry) * scale, scale, scale, color)
        cx += (w + spacing) * scale
    return cx - x


def draw_segments(cv, segments, x, y, scale, spacing=1, shadow_offset=1):
    """segments = [(text, color, shadow_color), ...] drawn as one line, shadows first so letters never get overdrawn."""
    cx = x
    for text, color, shadow in segments:
        draw_text(cv, text, cx + shadow_offset * scale, y + shadow_offset * scale, shadow, scale, spacing)
        cx += (text_width(text, spacing) + spacing) * scale
    cx = x
    for text, color, shadow in segments:
        cx += draw_text(cv, text, cx, y, color, scale, spacing) + spacing * scale
    return cx - x


def segments_width(segments, spacing=1):
    return sum(text_width(t, spacing) + spacing for t, _, _ in segments) - spacing


# --------------------------------------------------------------------------------------------------------------
# The mark: a grass-block speech bubble (Minecraft) talking to a blurple speech bubble (Discord)
# --------------------------------------------------------------------------------------------------------------
def rounded_rect(x0, y0, w, h, cut=(2, 1)):
    pts = set()
    for y in range(y0, y0 + h):
        for x in range(x0, x0 + w):
            dy = min(y - y0, y0 + h - 1 - y)
            dx = min(x - x0, x0 + w - 1 - x)
            if dy < len(cut) and dx < cut[dy]:
                continue
            pts.add((x, y))
    return pts


def tail_pixels(x, y, widths, align):
    """A staircase tail hanging below a bubble. `align` is the side its straight edge is on."""
    pts = set()
    anchor = x
    for i, w in enumerate(widths):
        if align == "left":
            xs = range(anchor, anchor + w)
        else:
            xs = range(anchor - w + 1, anchor + 1)
        for xx in xs:
            pts.add((xx, y + i))
    return pts


def dilate(mask):
    out = set()
    for x, y in mask:
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            p = (x + dx, y + dy)
            if p not in mask:
                out.add(p)
    return out


def draw_bubble(cv, mask, fill_fn, hi=0.22, lo=0.24):
    for p in dilate(mask):
        cv.set(p[0], p[1], OUTLINE)
    for x, y in mask:
        c = fill_fn(x, y)
        up = (x, y - 1) not in mask
        left = (x - 1, y) not in mask
        down = (x, y + 1) not in mask
        right = (x + 1, y) not in mask
        if up:
            c = lighten(c, hi)
        elif left and not down:
            c = lighten(c, hi)
        elif down or right:
            c = darken(c, lo)
        cv.set(x, y, c)


def grass_block_texture(x0, y0):
    depth = [3, 3, 4, 3, 3, 5, 4, 3, 3, 4, 3, 3, 4, 5, 3, 3, 4]

    def fn(x, y):
        col, row = x - x0, y - y0
        d = depth[col % len(depth)]
        n = noise(x, y, 3)
        if row < d:
            return GRASS[0] if n < 62 else (GRASS[1] if n < 82 else GRASS[2])
        return DIRT[0] if n < 70 else (DIRT[1] if n < 86 else DIRT[2])

    return fn


def build_mark(symbol="dots"):
    """28 x 28 mark, transparent background."""
    m = Canvas(28, 28)

    # Discord side: a blurple speech bubble (behind), tail bottom-right.
    b_body = rounded_rect(10, 1, 17, 12)
    b = b_body | tail_pixels(23, 13, [4, 3, 2, 1], "right")
    draw_bubble(m, b, lambda x, y: BLURPLE)

    # Minecraft side: a grass-block speech bubble (in front, so its green top is fully visible), tail bottom-left.
    a_body = rounded_rect(1, 10, 17, 12)
    a = a_body | tail_pixels(4, 22, [4, 3, 2, 1], "left")
    draw_bubble(m, a, grass_block_texture(1, 10))

    if symbol == "dots":          # "typing..." — a conversation
        for cx in (13, 17, 21):
            m.rect(cx, 5, 3, 3, WHITE)
            m.rect(cx, 8, 3, 1, "#b5bcff")
    elif symbol == "lines":       # two lines of chat text
        m.rect(13, 4, 12, 2, WHITE)
        m.rect(13, 8, 8, 2, WHITE)
    elif symbol == "arrow":       # the sync arrow
        arrow = ["..#...#..", ".#.....#.", "#########", ".#.....#.", "..#...#.."]
        for ry, row in enumerate(arrow):
            for rx, v in enumerate(row):
                if v == "#":
                    m.set(14 + rx, 4 + ry, WHITE)
    return m


def tile(size, cut=3):
    """Dark rounded-square app-icon tile with a banded night-sky gradient and a few stars."""
    t = Canvas(size, size)
    bands = ["#3b4389", "#323979", "#2a2f68", "#232757"]  # light -> dark, keeps the dark outline readable everywhere
    for y in range(size):
        c = bands[min(len(bands) - 1, y * len(bands) // size)]
        for x in range(size):
            t.set(x, y, c)
    for (sx, sy, sc) in ((5, 5, "#c9cffa"), (4, 5, "#8d96e0"), (6, 5, "#8d96e0"), (5, 4, "#8d96e0"), (5, 6, "#8d96e0"),
                         (9, 3, "#8d96e0"), (3, 10, "#8d96e0"), (28, 18, "#8d96e0"), (27, 27, "#6d76c8")):
        t.set(sx, sy, sc)
    # chamfered corners
    for dy in range(cut):
        for dx in range(cut - dy):
            for (cx, cy) in ((dx, dy), (size - 1 - dx, dy), (dx, size - 1 - dy), (size - 1 - dx, size - 1 - dy)):
                t.px[cy][cx] = None
    return t


# --------------------------------------------------------------------------------------------------------------
# Banner scene: a Minecraft night with a square moon, stars, two trees and a strip of grass / dirt / ore
# Built on a coarse grid (one cell = 2 banner pixels) so the terrain blocks are chunky like in game.
# --------------------------------------------------------------------------------------------------------------
SKY = ["#0d0e22", "#111330", "#161939", "#1c2046", "#232855", "#2b3162"]
SKY_BAND = 9          # cells per sky band (6 bands = 54 rows)
GROUND_GRASS = ["#4f9a3a", "#5fae45", "#438a30"]
GROUND_DIRT = ["#7a5334", "#6a452b", "#8a6140"]
STONE = ["#656a7c", "#575c6d", "#737888"]
LEAVES = ["#2f6a34", "#3a7d3c", "#265a2c"]
TRUNK = ["#5b3d24", "#4a301c"]


def _ground_height(x, anchors):
    for (x0, y0), (x1, y1) in zip(anchors, anchors[1:]):
        if x0 <= x <= x1:
            return round(y0 + (y1 - y0) * (x - x0) / float(x1 - x0))
    return anchors[-1][1]


def build_scene(cw=128, ch=64):
    s = Canvas(cw, ch)

    # sky, banded with a 2-row checkerboard dither between bands
    for y in range(ch):
        idx = min(len(SKY) - 1, y // SKY_BAND)
        for x in range(cw):
            c = SKY[idx]
            r = y % SKY_BAND
            if r == 0 and idx > 0 and (x + y) % 2 == 0:
                c = SKY[idx - 1]
            elif r == SKY_BAND - 1 and idx < len(SKY) - 1 and (x + y) % 2 == 1:
                c = SKY[idx + 1]
            s.set(x, y, c)

    # stars, kept away from the logo / wordmark area
    rnd = random.Random(11)
    placed = 0
    while placed < 34:
        x, y = rnd.randrange(1, cw - 1), rnd.randrange(1, 46)
        if 11 <= x <= 117 and 5 <= y <= 44:
            continue
        if x >= 106 and y <= 16:      # keep clear of the moon
            continue
        bright = rnd.random()
        if bright < 0.18:
            for dx, dy in ((0, 0), (1, 0), (-1, 0), (0, 1), (0, -1)):
                s.set(x + dx, y + dy, "#8d96e0" if (dx or dy) else "#e1e5ff")
        else:
            s.set(x, y, "#3f4690" if bright < 0.7 else "#6a73c6")
        placed += 1

    # the (square, like in game) moon with a flat halo
    mx, my = 108, 5
    s.rect(mx - 1, my - 1, 9, 9, "#2f3570")
    s.rect(mx, my, 7, 7, "#e6e9ff")
    for (cx, cy, cw_, chh) in ((1, 1, 2, 2), (4, 3, 2, 2), (2, 5, 2, 1)):
        s.rect(mx + cx, my + cy, cw_, chh, "#c4caf2")

    # terrain
    anchors = [(0, 50), (13, 51), (30, 54), (60, 55), (96, 55), (111, 52), (127, 50)]
    heights = [_ground_height(x, anchors) for x in range(cw)]
    for x in range(cw):
        top = heights[x]
        for y in range(top, ch):
            d = y - top
            n = noise(x, y, 5)
            if d == 0:
                c = GROUND_GRASS[0] if n < 55 else (GROUND_GRASS[1] if n < 80 else GROUND_GRASS[2])
            elif d == 1:
                c = (GROUND_GRASS[2] if n < 40 else GROUND_DIRT[0]) if noise(x, 0, 9) < 60 else GROUND_DIRT[0]
            elif d >= 5 and noise(x // 2, y // 2, 2) < 45:
                c = STONE[0] if n < 60 else (STONE[1] if n < 82 else STONE[2])
            else:
                c = GROUND_DIRT[0] if n < 65 else (GROUND_DIRT[1] if n < 85 else GROUND_DIRT[2])
            s.set(x, y, c)
    # a few ore flecks: Discord-blurple "amethyst", coal and one diamond-ish cyan
    for (ox, oy, oc) in ((14, 59, BLURPLE), (15, 59, BLURPLE), (15, 60, lighten(BLURPLE, 0.3)),
                         (47, 61, "#2b2b36"), (48, 61, "#2b2b36"), (48, 62, "#2b2b36"),
                         (99, 60, BLURPLE), (100, 60, BLURPLE), (100, 61, lighten(BLURPLE, 0.3)),
                         (73, 62, "#5fe0d4"), (74, 62, "#5fe0d4"), (122, 62, "#2b2b36"), (121, 61, "#2b2b36")):
        s.set(ox, oy, oc)

    # two oak trees, one on each side
    def tree(tx, top_y, flip=False):
        leaves = ["..######..", ".########.", "##########", "##########", ".########."]
        for ry, row in enumerate(leaves):
            for rx, v in enumerate(row):
                if v == "#":
                    n = noise(tx + rx, top_y + ry, 8)
                    c = LEAVES[0] if n < 55 else (LEAVES[1] if n < 80 else LEAVES[2])
                    if ry == len(leaves) - 1:
                        c = darken(c, 0.15)
                    s.set(tx + rx, top_y + ry, c)
        trunk_x = tx + 4
        for ty in range(top_y + 5, heights[trunk_x] + 1):
            s.set(trunk_x, ty, TRUNK[0])
            s.set(trunk_x + 1, ty, TRUNK[1])

    tree(-3, heights[2] - 11)
    tree(116, heights[121] - 10)
    return s


def build_banner(symbol="dots", mark_scale=3):
    W, H = 256, 128                      # 1 px = 5 real px  ->  1280 x 640
    bn = Canvas(W, H)
    bn.blit(build_scene(), 0, 0, 2)

    mark = build_mark(symbol)
    wm = [("Discord", WHITE, "#2d3392"), ("Sync", GREEN_TEXT, "#2a5c1d")]
    wm_scale = 2
    wm_w = segments_width(wm) * wm_scale
    gap = 10
    mark_w, mark_h = 28 * mark_scale, 26 * mark_scale
    total = mark_w + gap + wm_w
    x0 = (W - total) // 2
    cy = 53                               # vertical centre of the lockup

    bn.blit(mark, x0, cy - mark_h // 2, mark_scale)

    tx = x0 + mark_w + gap
    wm_h = 9 * wm_scale                   # caps (7 rows) + descender (2 rows)
    tag_h = 7
    block = wm_h + 7 + tag_h
    ty = cy - block // 2
    draw_segments(bn, wm, tx, ty, wm_scale)

    tagline = "MINECRAFT ~ DISCORD"
    draw_text(bn, tagline, tx, ty + wm_h + 7, "#aeb6ff", 1, spacing=1)
    return bn


# --------------------------------------------------------------------------------------------------------------
# Outputs
# --------------------------------------------------------------------------------------------------------------
def make_logo(symbol):
    canvas = Canvas(32, 32)
    canvas.blit(build_mark(symbol), 2, 3)
    return canvas


def make_icon(symbol):
    ic = tile(32)
    mark = build_mark(symbol)
    # soft drop shadow, then the mark
    sh = Canvas(28, 28)
    for y in range(28):
        for x in range(28):
            if mark.px[y][x] is not None:
                sh.px[y][x] = "#0f1030"
    ic.blit(sh, 2, 4)
    ic.blit(mark, 2, 3)
    return ic


def main():
    symbol = "dots"
    for a in sys.argv[1:]:
        if a.startswith("--symbol="):
            symbol = a.split("=", 1)[1]

    logo = make_logo(symbol)
    logo.save_svg(os.path.join(HERE, "logo.svg"), 16, "DiscordSync logo",
                  "A grass-block speech bubble talking to a Discord-blurple speech bubble")
    logo.save_png(os.path.join(HERE, "logo.png"), 16)

    icon = make_icon(symbol)
    icon.save_svg(os.path.join(HERE, "icon.svg"), 16, "DiscordSync icon",
                  "The DiscordSync logo on a night-sky tile")
    icon.save_png(os.path.join(HERE, "icon.png"), 16)

    banner = build_banner(symbol)
    banner.save_svg(os.path.join(HERE, "banner.svg"), 5, "DiscordSync banner",
                    "DiscordSync wordmark and logo over a pixel-art Minecraft night landscape")
    banner.save_png(os.path.join(HERE, "banner.png"), 5)
    print("wrote logo, icon and banner")


if __name__ == "__main__":
    main()
