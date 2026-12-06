#!/usr/bin/env python3
"""Builds every Hudl-dl logo asset from one parametric geometry.

    python3 docs/brand/make_logo.py        (needs fontTools; rsvg-convert for the PNGs)

The mark is a film strip with a download arrow dropping through a gap in its top bar.
Everything is built from axis-aligned rects plus one arrow polygon, so it stays crisp at
any size and maps 1:1 onto Android VectorDrawable paths.
"""
import math
import os
import shutil
import subprocess
from dataclasses import dataclass

HERE = os.path.dirname(os.path.abspath(__file__))
OUT_ANDROID = os.path.join(HERE, "android")

INK = "#0B0D10"      # app background
WHITE = "#FFFFFF"
AMBER = "#FFC53D"    # app accent

FONT_VF = "/usr/share/fonts/Adwaita/AdwaitaSans-Regular.ttf"  # Adwaita Sans (OFL), variable
FONT_WEIGHT = 800
# Adwaita Sans draws "l" with a tail; its capital I is a plain bar at the same height
# (ascender = cap height), which matches the straight "l" in the draft.
GLYPH_SWAP = {"l": "I"}


@dataclass
class Geo:
    s: float        # stroke: legs, bars and rungs
    hw: float       # sprocket hole width
    W: float        # frame interior width
    stub: float     # how far the legs run past the bars
    H: float        # frame interior height
    n: int          # sprocket holes per rail
    t: float        # arrow stroke (shaft and chevron)
    A: float        # chevron half-span, outer edge
    tip_gap: float  # interior bottom to arrow tip
    gap: float      # clearance either side of the shaft in the top bar

    @property
    def width(self):
        return 4 * self.s + 2 * self.hw + self.W

    @property
    def height(self):
        return 2 * self.stub + 2 * self.s + self.H

    def frame_rects(self):
        s, hw, W, stub, H = self.s, self.hw, self.W, self.stub, self.H
        w, h, cx = self.width, self.height, self.width / 2
        top, bot = stub, stub + s + H          # y of top bar, y of bottom bar
        legs = [0, s + hw, s + hw + s + W, w - s]
        rects = [(x, 0, s, h) for x in legs]
        rects += [(0, top, cx - self.t / 2 - self.gap, s),
                  (cx + self.t / 2 + self.gap, top, w - (cx + self.t / 2 + self.gap), s),
                  (0, bot, w, s)]
        hole = (H - (self.n - 1) * s) / self.n
        for i in range(1, self.n):
            y = top + s + i * hole + (i - 1) * s
            rects += [(s, y, hw, s), (w - s - hw, y, hw, s)]
        return rects

    def arrow(self):
        cx, t, A, r2 = self.width / 2, self.t, self.A, math.sqrt(2)
        ytop = self.stub
        yt = self.stub + self.s + self.H - self.tip_gap
        notch = yt - t * r2 - t / 2
        e = t / r2
        return [(cx - t / 2, ytop), (cx + t / 2, ytop), (cx + t / 2, notch),
                (cx + A - e, yt - A - e), (cx + A, yt - A), (cx, yt),
                (cx - A, yt - A), (cx - A + e, yt - A - e), (cx - t / 2, notch)]


MAIN = Geo(s=8, hw=12, W=96, stub=8, H=102, n=5, t=12, A=31, tip_gap=18, gap=5)
# Notification glyph: drawn straight onto the 24dp grid, heavier and with fewer holes.
NOTIF = Geo(s=1.75, hw=1.75, W=9.5, stub=1.5, H=11.5, n=3, t=2, A=3.6, tip_gap=2, gap=1)


def f(v):
    return f"{v:.3f}".rstrip("0").rstrip(".")


def rect_d(rects, k=1.0, ox=0.0, oy=0.0):
    return "".join(f"M{f(ox + x * k)},{f(oy + y * k)}h{f(w * k)}v{f(h * k)}h{f(-w * k)}z"
                   for x, y, w, h in rects)


def poly_d(pts, k=1.0, ox=0.0, oy=0.0):
    return "M" + "L".join(f"{f(ox + x * k)},{f(oy + y * k)}" for x, y in pts) + "z"


def mark_paths(g, k=1.0, ox=0.0, oy=0.0, frame=WHITE, arrow=AMBER):
    return [(frame, rect_d(g.frame_rects(), k, ox, oy)), (arrow, poly_d(g.arrow(), k, ox, oy))]


# ---- text -------------------------------------------------------------------------

def load_font():
    from fontTools.ttLib import TTFont
    from fontTools.varLib.instancer import instantiateVariableFont
    font = TTFont(FONT_VF)
    return instantiateVariableFont(font, {"wght": FONT_WEIGHT, "opsz": 32})


def text_paths(font, runs, cap_px, x0, baseline):
    """Lays out [(text, colour)] with advance widths; returns (paths, ink_right)."""
    from fontTools.pens.svgPathPen import SVGPathPen
    from fontTools.pens.transformPen import TransformPen
    from fontTools.pens.boundsPen import BoundsPen
    gs, cmap, hmtx = font.getGlyphSet(), font.getBestCmap(), font["hmtx"]
    k = cap_px / font["OS/2"].sCapHeight
    first = cmap[ord(runs[0][0][0])]
    x = x0 - hmtx[first][1] * k           # put the first glyph's ink exactly at x0
    out, right = [], x0
    for text, colour in runs:
        d = ""
        for ch in text:
            name = cmap[ord(GLYPH_SWAP.get(ch, ch))]
            pen = SVGPathPen(gs, ntos=f)
            gs[name].draw(TransformPen(pen, (k, 0, 0, -k, x, baseline)))
            d += pen.getCommands()
            bp = BoundsPen(gs)
            gs[name].draw(bp)
            if bp.bounds:
                right = x + bp.bounds[2] * k
            x += hmtx[name][0] * k
        out.append((colour, d))
    return out, right


# ---- writers --------------------------------------------------------------------------

def svg(path, w, h, paths, bg=None):
    body = f'<rect width="{f(w)}" height="{f(h)}" fill="{bg}"/>' if bg else ""
    body += "".join(f'<path fill="{c}" d="{d}"/>' for c, d in paths)
    with open(path, "w") as fh:
        fh.write(f'<svg xmlns="http://www.w3.org/2000/svg" width="{f(w)}" height="{f(h)}" '
                 f'viewBox="0 0 {f(w)} {f(h)}">{body}</svg>\n')


def vector(path, w_dp, h_dp, vw, vh, paths, tint=None):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    attrs = f'\n    android:tint="{tint}"' if tint else ""
    body = "".join(f'\n    <path\n        android:fillColor="{c}"\n        android:pathData="{d}" />'
                   for c, d in paths)
    with open(path, "w") as fh:
        fh.write('<?xml version="1.0" encoding="utf-8"?>\n'
                 '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
                 f'    android:width="{f(w_dp)}dp"\n    android:height="{f(h_dp)}dp"\n'
                 f'    android:viewportWidth="{f(vw)}"\n    android:viewportHeight="{f(vh)}"{attrs}>'
                 f'{body}\n</vector>\n')


def write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as fh:
        fh.write(text)


def png(svg_path, png_path, width):
    if shutil.which("rsvg-convert"):
        subprocess.run(["rsvg-convert", "-w", str(width), "-o", png_path, svg_path], check=True)


def main():
    g = MAIN
    W, H = g.width, g.height
    os.makedirs(os.path.join(HERE, "png"), exist_ok=True)

    # Mark on its own.
    svg(os.path.join(HERE, "mark.svg"), W, H, mark_paths(g))
    svg(os.path.join(HERE, "mark-mono.svg"), W, H, mark_paths(g, frame=WHITE, arrow=WHITE))

    # App icon: 108-unit adaptive canvas; the mark sits inside the 66-unit safe circle.
    k = 52 / W
    ox, oy = (108 - W * k) / 2, (108 - H * k) / 2
    fg = mark_paths(g, k, ox, oy)
    svg(os.path.join(HERE, "app-icon.svg"), 108, 108, fg, bg=INK)

    # Wordmark: cap height centred on the mark, like the draft.
    font = load_font()
    cap = H / 2.2
    runs, right = text_paths(font, [("Hudl", WHITE), ("-dl", AMBER)], cap,
                             x0=W + 17, baseline=H / 2 + cap / 2)
    word = mark_paths(g) + runs
    svg(os.path.join(HERE, "wordmark.svg"), right, H, word)
    pad = 40
    svg(os.path.join(HERE, "wordmark-dark.svg"), right + 2 * pad, H + 2 * pad,
        mark_paths(g, 1, pad, pad) + text_paths(font, [("Hudl", WHITE), ("-dl", AMBER)], cap,
                                                x0=pad + W + 17, baseline=pad + H / 2 + cap / 2)[0],
        bg=INK)

    # Notification glyph: white on transparent, 24dp, 2dp padding.
    n = NOTIF
    nx, ny = (24 - n.width) / 2, (24 - n.height) / 2
    notif = mark_paths(n, 1, nx, ny, frame=WHITE, arrow=WHITE)
    svg(os.path.join(HERE, "notification.svg"), 24, 24, notif)

    # PNG exports.
    for name, width in [("app-icon", 512), ("app-icon", 192), ("mark", 512),
                        ("wordmark", 1200), ("wordmark-dark", 2000), ("notification", 96)]:
        png(os.path.join(HERE, f"{name}.svg"), os.path.join(HERE, "png", f"{name}-{width}.png"), width)

    # ---- Android ------------------------------------------------------------------
    res = OUT_ANDROID
    vector(f"{res}/drawable/ic_launcher_foreground.xml", 108, 108, 108, 108, fg)
    vector(f"{res}/drawable/ic_launcher_monochrome.xml", 108, 108, 108, 108,
           mark_paths(g, k, ox, oy, frame=WHITE, arrow=WHITE))
    # Legacy (API 24-25) icon: the same art on its own background.
    vector(f"{res}/drawable/ic_app.xml", 108, 108, 108, 108,
           [(INK, "M0,0h108v108h-108z")] + fg)
    write(f"{res}/mipmap-anydpi-v26/ic_launcher.xml",
          '<?xml version="1.0" encoding="utf-8"?>\n'
          '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
          '    <background android:drawable="@color/ic_launcher_background" />\n'
          '    <foreground android:drawable="@drawable/ic_launcher_foreground" />\n'
          '    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />\n'
          '</adaptive-icon>\n')
    write(f"{res}/values/ic_launcher_background.xml",
          '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
          f'    <color name="ic_launcher_background">{INK}</color>\n</resources>\n')
    vector(f"{res}/drawable/ic_notification.xml", 24, 24, 24, 24, notif)
    # In-app art: the mark at 24dp and the wordmark at 32dp tall (both scale freely).
    vector(f"{res}/drawable/ic_logo_mark.xml", 24 * W / H, 24, W, H, mark_paths(g))
    vector(f"{res}/drawable/logo_wordmark.xml", 32 * right / H, 32, right, H, word)
    print(f"mark {f(W)}x{f(H)}  wordmark {f(right)}x{f(H)}  ok")


if __name__ == "__main__":
    main()
