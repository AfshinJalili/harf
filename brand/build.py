#!/usr/bin/env python3
"""Draws every Harf logo file from the geometry below. Run it in brand/; needs rsvg-convert and
fontTools (uvx --with fonttools --with uharfbuzz python build.py)."""
import os
import subprocess
import uharfbuzz as hb
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.ttLib import TTFont

INK, PAPER, FIRUZEH, DEEP = "#12161B", "#F6F3EC", "#2BC8B7", "#0B7469"
# On a 256 grid: bar width, gap, heights. The outer bars are the stems of an H, the inner ones its
# crossbar and a voice.
MAIN = (28, 11, (184, 52, 88, 52, 184))
SMALL = (44, 20, (176, 64, 176))


def mark(cut, stem, voice, size=256.0, x0=0.0, y0=0.0):
    w, gap, heights = cut
    k = size / 256
    n = len(heights)
    x = (256 - n * w - (n - 1) * gap) / 2
    out = []
    for i, h in enumerate(heights):
        fill = stem if i in (0, n - 1) else voice
        out.append(f'<rect x="{x0 + x * k:g}" y="{y0 + (256 - h) / 2 * k:g}" width="{w * k:g}" height="{h * k:g}" rx="{w * k / 2:g}" fill="{fill}"/>')
        x += w + gap
    return "".join(out)


def svg(w, h, body, extra=""):
    return f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w:g} {h:g}" width="{w:g}" height="{h:g}"{extra}>{body}</svg>\n'


def save(name, text):
    os.makedirs(os.path.dirname(name) or ".", exist_ok=True)
    open(name, "w", encoding="utf-8").write(text)


def outline(text, font, size, rtl=False, tracking=0.0, weight=None):
    """The text as one path, with its advance width."""
    blob = hb.Blob.from_file_path(font)
    f = hb.Font(hb.Face(blob))
    tt = TTFont(font)
    glyphs = tt.getGlyphSet(location={"wght": weight} if weight else None)
    if weight:
        f.set_variations({"wght": weight, "opsz": 32})
        glyphs = tt.getGlyphSet(location={"wght": weight, "opsz": 32})
    buf = hb.Buffer()
    buf.add_str(text)
    buf.guess_segment_properties()
    hb.shape(f, buf, {"kern": True})
    k = size / tt["head"].unitsPerEm
    order = tt.getGlyphOrder()
    x, path = 0.0, []
    for info, pos in zip(buf.glyph_infos, buf.glyph_positions):
        pen = SVGPathPen(glyphs, ntos=lambda v: f"{v:.2f}".rstrip("0").rstrip("."))
        glyphs[order[info.codepoint]].draw(TransformPen(pen, (k, 0, 0, -k, x + pos.x_offset * k, -pos.y_offset * k)))
        path.append(pen.getCommands())
        x += pos.x_advance * k + tracking
    return "".join(path), x - tracking


SQUIRCLE = "M128 2C27 2 2 27 2 128s25 126 126 126 126-25 126-126S229 2 128 2Z"


def icon(cut, back="#1A2028", stem=PAPER, voice=FIRUZEH, scale=0.84):
    s = 256 * scale
    return svg(256, 256, f'<path d="{SQUIRCLE}" fill="{back}" stroke="#fff" stroke-opacity=".12" stroke-width="3"/>' + mark(cut, stem, voice, s, (256 - s) / 2, (256 - s) / 2))


def main():
    inter = "/usr/share/fonts/inter/InterVariable.ttf"
    vazir = "/usr/share/fonts/vazirmatn/Vazirmatn-Bold.ttf"
    for name, stem, voice in (("color", INK, FIRUZEH), ("color-dark", PAPER, FIRUZEH), ("ink", INK, INK), ("paper", PAPER, PAPER)):
        save(f"mark-{name}.svg", svg(256, 256, mark(MAIN, stem, voice)))
        save(f"mark-small-{name}.svg", svg(256, 256, mark(SMALL, stem, voice)))
        en, wen = outline("Harf", inter, 118, tracking=-2.5, weight=660)
        fa, wfa = outline("حرف", vazir, 104)
        m = 150.0
        inset = (256 - 28 * 5 - 11 * 4) / 2 * m / 256
        x = m - inset * 2 + 34
        body = mark(MAIN, stem, voice, m, -inset, 5)
        save(f"lockup-{name}.svg", svg(x + wen, 160, body + f'<path transform="translate({x:g} 122)" d="{en}" fill="{stem}"/>'))
        gap = 30
        both = body + f'<path transform="translate({x:g} 122)" d="{en}" fill="{stem}"/><path transform="translate({x + wen + gap:g} 118)" d="{fa}" fill="{voice}"/>'
        save(f"lockup-both-{name}.svg", svg(x + wen + gap + wfa, 160, both))
    save("icon.svg", icon(MAIN))
    save("icon-small.svg", icon(SMALL, scale=0.82))
    # Symbolic icons take the panel's own colour.
    for name, extra in (("harf-symbolic", ""), ("harf-recording-symbolic", ""), ("harf-off-symbolic", ' opacity="0.45"')):
        body = "".join(f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{w / 2}"/>' for x, y, w, h in ((1.75, 1.5, 3, 13), (6.5, 5.5, 3, 5), (11.25, 1.5, 3, 13)))
        if name == "harf-recording-symbolic":
            body = "".join(f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{w / 2}"/>' for x, y, w, h in ((1.75, 4.5, 3, 7), (6.5, 1.5, 3, 13), (11.25, 4.5, 3, 7)))
        save(f"symbolic/{name}.svg", f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 16 16" width="16" height="16"><g fill="#2e3436" class="foreground-fill"{extra}>{body}</g></svg>\n')
    for px in (16, 22, 24, 32, 48, 64, 128, 256, 512):
        src = "icon-small.svg" if px <= 32 else "icon.svg"
        os.makedirs("png", exist_ok=True)
        subprocess.run(["rsvg-convert", "-w", str(px), "-h", str(px), src, "-o", f"png/{px}.png"], check=True)


main()
