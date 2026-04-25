#!/usr/bin/env bash
# Regenerate PdaCross.icns from Mark A SVG sources.
#
# Steps:
#   1. Generate 3 SVG variants (full, small, min) under sources/
#      from the embedded Python builder (uses Inter-ExtraBold to
#      bake glyph "P" into a vector path so renderers do not need
#      the font installed locally).
#   2. Render PNGs at the 10 canonical macOS iconset sizes via
#      rsvg-convert.
#   3. Bundle the iconset into PdaCross.icns via iconutil.
#   4. Also export a 256x256 PNG to app/src/main/resources/icons/
#      so the running Compose Window can use the same artwork.

set -euo pipefail

ICON_DIR="$(cd "$(dirname "$0")" && pwd)"
APP_DIR="$(cd "$ICON_DIR/.." && pwd)"
RES_DIR="$APP_DIR/src/main/resources/icons"
SRC_DIR="$ICON_DIR/sources"
ICONSET="$ICON_DIR/PdaCross.iconset"

FONT_TTF="${INTER_EXTRABOLD_TTF:-/tmp/icon-fonts/Inter-ExtraBold.ttf}"
PYTHON_BIN="${ICON_PYTHON:-/tmp/icon-venv/bin/python}"

if [[ ! -f "$FONT_TTF" ]]; then
  echo "Inter-ExtraBold.ttf not found at $FONT_TTF" >&2
  echo "Set INTER_EXTRABOLD_TTF to a valid path." >&2
  exit 1
fi
if [[ ! -x "$PYTHON_BIN" ]]; then
  echo "Python with fonttools not found at $PYTHON_BIN" >&2
  echo "Set ICON_PYTHON to a python that has 'fonttools' installed." >&2
  exit 1
fi

mkdir -p "$SRC_DIR" "$ICONSET" "$RES_DIR"

"$PYTHON_BIN" "$ICON_DIR/build_svgs.py" "$FONT_TTF" "$SRC_DIR"

render() {
  local src="$1"; local size="$2"; local out="$3"
  rsvg-convert -w "$size" -h "$size" "$src" -o "$out"
}

# size_px → variant
render "$SRC_DIR/mark-a-min.svg"   16   "$ICONSET/icon_16x16.png"
render "$SRC_DIR/mark-a-small.svg" 32   "$ICONSET/icon_16x16@2x.png"
render "$SRC_DIR/mark-a-small.svg" 32   "$ICONSET/icon_32x32.png"
render "$SRC_DIR/mark-a-full.svg"  64   "$ICONSET/icon_32x32@2x.png"
render "$SRC_DIR/mark-a-full.svg"  128  "$ICONSET/icon_128x128.png"
render "$SRC_DIR/mark-a-full.svg"  256  "$ICONSET/icon_128x128@2x.png"
render "$SRC_DIR/mark-a-full.svg"  256  "$ICONSET/icon_256x256.png"
render "$SRC_DIR/mark-a-full.svg"  512  "$ICONSET/icon_256x256@2x.png"
render "$SRC_DIR/mark-a-full.svg"  512  "$ICONSET/icon_512x512.png"
render "$SRC_DIR/mark-a-full.svg"  1024 "$ICONSET/icon_512x512@2x.png"

iconutil -c icns "$ICONSET" -o "$ICON_DIR/PdaCross.icns"

# Runtime window icon — keep a 256x256 PNG in resources.
cp "$ICONSET/icon_128x128@2x.png" "$RES_DIR/app-icon.png"

echo "OK  $ICON_DIR/PdaCross.icns  ($(stat -f %z "$ICON_DIR/PdaCross.icns") bytes)"
echo "OK  $RES_DIR/app-icon.png"
