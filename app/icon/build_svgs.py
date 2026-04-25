#!/usr/bin/env python3
"""Generate the three Mark A SVG variants used to build PdaCross.icns.

We bake the Inter-ExtraBold "P" glyph into a static SVG path so the
SVG renderers in the build pipeline (rsvg-convert, browsers, IDE
previewers) do not need the Inter font installed.

All three variants share a 256x256 viewBox; rsvg-convert scales them
to whatever pixel size each iconset slot needs.

Variant guide (matches Icons.html "Recommendation"):
  * full  — 64px and up: gradient ground, brackets, P, bit row.
  * small — 32px        : gradient ground, thicker brackets, P. No bit row.
  * min   — 16px        : gradient ground, P only. No brackets, no bits.
"""

from __future__ import annotations

import sys
from pathlib import Path

from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.ttLib import TTFont


# --- Glyph extraction --------------------------------------------------------


def glyph_path_d(font: TTFont, char: str) -> str:
    """Return SVG path 'd' for the unscaled glyph in font units (Y-up)."""
    cmap = font.getBestCmap()
    glyph_name = cmap[ord(char)]
    pen = SVGPathPen(font.getGlyphSet())
    font.getGlyphSet()[glyph_name].draw(pen)
    return pen.getCommands()


def baked_p(
    font: TTFont,
    *,
    font_size: float,
    cx: float,
    baseline_y: float,
    letter_spacing: float = 0.0,
) -> str:
    """Return an SVG <path> element for letter "P" centered horizontally
    on `cx` with baseline at `baseline_y`, mimicking the original
    text-anchor="middle" + letter-spacing behavior used in Icons.html.
    """
    upm = font["head"].unitsPerEm
    advance, _lsb = font["hmtx"]["P"]
    scale = font_size / upm

    # text-anchor="middle" with one glyph: pen position offset by
    # half the total advance (advance + letter-spacing for a single glyph).
    total_advance = advance * scale + letter_spacing
    pen_x = cx - total_advance / 2.0

    d = glyph_path_d(font, "P")

    # SVG transform order applies right-to-left:
    #   translate(pen_x, baseline_y) then scale(s, -s)   — flip Y.
    return (
        f'  <path d="{d}" fill="white" '
        f'transform="translate({pen_x:.4f} {baseline_y:.4f}) '
        f'scale({scale:.6f} -{scale:.6f})"/>'
    )


# --- SVG templates -----------------------------------------------------------


DEFS = """  <defs>
    <linearGradient id="bg" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0%" stop-color="#7783e6"/>
      <stop offset="100%" stop-color="#4751b8"/>
    </linearGradient>
    <linearGradient id="glass" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0%" stop-color="white" stop-opacity="0.35"/>
      <stop offset="55%" stop-color="white" stop-opacity="0"/>
    </linearGradient>
  </defs>"""


GROUND = """  <rect x="8" y="8" width="240" height="240" rx="56" fill="url(#bg)"/>
  <rect x="8" y="8" width="240" height="240" rx="56" fill="url(#glass)"/>"""


BRACKETS_FULL = """  <path d="M62 86 L46 86 L46 170 L62 170" stroke="white" stroke-width="10" fill="none" stroke-linecap="round" stroke-linejoin="round"/>
  <path d="M194 86 L210 86 L210 170 L194 170" stroke="white" stroke-width="10" fill="none" stroke-linecap="round" stroke-linejoin="round"/>"""


BRACKETS_HEAVY = """  <path d="M62 86 L46 86 L46 170 L62 170" stroke="white" stroke-width="14" fill="none" stroke-linecap="round" stroke-linejoin="round"/>
  <path d="M194 86 L210 86 L210 170 L194 170" stroke="white" stroke-width="14" fill="none" stroke-linecap="round" stroke-linejoin="round"/>"""


BITROW = """  <g transform="translate(64,196)">
    <rect x="0"   y="0" width="14" height="6" rx="2" fill="white" fill-opacity="0.95"/>
    <rect x="20"  y="0" width="14" height="6" rx="2" fill="white" fill-opacity="0.4"/>
    <rect x="40"  y="0" width="14" height="6" rx="2" fill="white" fill-opacity="0.95"/>
    <rect x="60"  y="0" width="14" height="6" rx="2" fill="white" fill-opacity="0.95"/>
    <rect x="80"  y="0" width="14" height="6" rx="2" fill="white" fill-opacity="0.4"/>
    <rect x="100" y="0" width="14" height="6" rx="2" fill="white" fill-opacity="0.95"/>
    <rect x="120" y="0" width="14" height="6" rx="2" fill="white" fill-opacity="0.4"/>
  </g>"""


def wrap(body: str) -> str:
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256">\n'
        f"{DEFS}\n{GROUND}\n{body}\n</svg>\n"
    )


# --- Main --------------------------------------------------------------------


def main(argv: list[str]) -> int:
    if len(argv) != 3:
        print("usage: build_svgs.py <Inter-ExtraBold.ttf> <out_dir>", file=sys.stderr)
        return 2

    font_path, out_dir = argv[1], Path(argv[2])
    out_dir.mkdir(parents=True, exist_ok=True)
    font = TTFont(font_path)

    p_full = baked_p(font, font_size=120, cx=128, baseline_y=158, letter_spacing=-4)
    p_small = baked_p(font, font_size=124, cx=128, baseline_y=160, letter_spacing=-4)
    p_min = baked_p(font, font_size=160, cx=128, baseline_y=170, letter_spacing=0)

    (out_dir / "mark-a-full.svg").write_text(
        wrap(f"{BRACKETS_FULL}\n{p_full}\n{BITROW}"),
        encoding="utf-8",
    )
    (out_dir / "mark-a-small.svg").write_text(
        wrap(f"{BRACKETS_HEAVY}\n{p_small}"),
        encoding="utf-8",
    )
    (out_dir / "mark-a-min.svg").write_text(
        wrap(p_min),
        encoding="utf-8",
    )

    for name in ("mark-a-full.svg", "mark-a-small.svg", "mark-a-min.svg"):
        print(f"wrote {out_dir / name}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
