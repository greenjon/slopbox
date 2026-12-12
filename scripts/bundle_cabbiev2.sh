#!/usr/bin/env bash
# Builds the cabbiev2 theme files Folkbox bundles (app/src/main/assets/rockbox/) from Rockbox's own
# sources in third_party/rockbox, as wps/wpsbuild.pl lays them out on a player: the .wps for each
# screen size, its image folder (the backdrops' Rockbox logo replaced by scripts/debrand_cabbiev2.py),
# the menus' backdrop (its gradient without the logo), and a theme .cfg for each size with WPSLIST's
# settings. Fonts aren't copied: the build converts
# Rockbox's whole font pack (android-native/make_fonts.sh), which the app reads them from.
#   scripts/bundle_cabbiev2.sh
# Run it again after updating third_party/rockbox; the output is committed.
# SPDX-License-Identifier: GPL-2.0-or-later
set -euo pipefail
cd "$(dirname "$0")/.."
rb=third_party/rockbox
out=app/src/main/assets/rockbox
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

# The 16-bit sizes that suit a phone: landscape sizes above the click wheel, portrait ones without it.
# size  main-font
sizes=(
  "320x240 15-Adobe-Helvetica"
  "240x320 18-Adobe-Helvetica"
  "320x480 27-Adobe-Helvetica"
  "400x240 15-Adobe-Helvetica"
  "480x272 18-Adobe-Helvetica"
)

rm -rf "$out"
mkdir -p "$out/wps" "$out/themes" "$out/backdrops" "$out/icons"

for entry in "${sizes[@]}"; do
  read -r size main <<<"$entry"
  name="cabbiev2.${size}x16"
  cp "$rb/wps/$name.wps" "$out/wps/$name.wps"
  mkdir -p "$out/wps/$name"
  # Every image the skin names, from the shared cabbiev2 folder.
  for img in $(grep -o '[A-Za-z0-9_-]*\.bmp' "$rb/wps/$name.wps" | sort -u); do
    cp "$rb/wps/cabbiev2/$img" "$out/wps/$name/$img"
  done
  # The fonts it names must be in Rockbox's font pack.
  for f in "$main" $(grep -o 'Fl([0-9]*,[^,)]*\.fnt' "$rb/wps/$name.wps" | sed 's/.*,//; s/\.fnt$//'); do
    [ -f "$rb/fonts/$f.bdf" ] || { echo "font $f isn't in $rb/fonts" >&2; exit 1; }
  done
  # The menus' backdrop is a top-to-bottom gradient with the logo at the right: each row in its own colour.
  python3 -I - "$rb/backdrops/$name.bmp" "$out/backdrops/$name.bmp" <<'PY'
import sys
from PIL import Image
im = Image.open(sys.argv[1]).convert("RGB")
w, h = im.size
px = im.load()
for y in range(h):
    row = sorted(px[x, y] for x in range(w * 6 // 10))
    c = row[len(row) // 2]
    for x in range(w):
        px[x, y] = c
im.save(sys.argv[2])
PY
  w=${size%x*}; h=${size#*x}
  # WPSLIST's iconset for the size.
  case $size in 320x480) icons=24x24 ;; 480x272) icons=18x18 ;; *) icons=16x16 ;; esac
  cp "$rb/icons/tango_icons.$icons.bmp" "$out/icons/"
  # As wpsbuild.pl writes it: "sbs: -" (cabbiev2 has none) puts back the inbuilt status bar.
  cat > "$out/themes/cabbiev2 ${w}x${h}.cfg" <<EOF
# cabbiev2 for a ${w}x${h} screen, as Rockbox's wps/WPSLIST makes it.
wps: /.rockbox/wps/$name.wps
sbs: -
font: /.rockbox/fonts/$main.fnt
backdrop: /.rockbox/backdrops/$name.bmp
foreground color: CCCCCC
background color: 000000
line selector start color: fde89e
line selector end color: b58c00
line selector text color: 000000
filetype colours: -
selector type: bar (gradient)
iconset: /.rockbox/icons/tango_icons.$icons.bmp
show icons: on
statusbar: top
ui viewport: -
EOF
done

cp "$rb/wps/AUTHORS" "$out/wps/cabbiev2.AUTHORS"
# Folkbox isn't Rockbox: swap the logo in the backdrops for a wordmark.
python3 scripts/debrand_cabbiev2.py "$out"
echo "bundled into $out:"
du -sh "$out"
