#!/usr/bin/env bash
# Builds the cabbiev2 theme files Folkbox bundles (app/src/main/assets/rockbox/) from Rockbox's own
# sources in third_party/rockbox, as wps/wpsbuild.pl lays them out on a player: the .wps for each
# screen size, its image folder (the backdrops' Rockbox logo replaced by scripts/debrand_cabbiev2.py), the fonts it uses (converted from fonts/*.bdf with tools/convbdf,
# built here), Rockbox's sysfont, and a theme .cfg for each size with WPSLIST's settings.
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
sysfont=08-Schumacher-Clean

cc -O2 -o "$tmp/convbdf" "$rb/tools/convbdf.c"

rm -rf "$out"
mkdir -p "$out/wps" "$out/fonts" "$out/themes"

font() {
  local name=$1
  [ -f "$out/fonts/$name.fnt" ] && return
  "$tmp/convbdf" -f -o "$out/fonts/$name.fnt" "$rb/fonts/$name.bdf" >/dev/null
}
font "$sysfont"

for entry in "${sizes[@]}"; do
  read -r size main <<<"$entry"
  name="cabbiev2.${size}x16"
  cp "$rb/wps/$name.wps" "$out/wps/$name.wps"
  mkdir -p "$out/wps/$name"
  # Every image the skin names, from the shared cabbiev2 folder.
  for img in $(grep -o '[A-Za-z0-9_-]*\.bmp' "$rb/wps/$name.wps" | sort -u); do
    cp "$rb/wps/cabbiev2/$img" "$out/wps/$name/$img"
  done
  font "$main"
  for f in $(grep -o 'Fl([0-9]*,[^,)]*\.fnt' "$rb/wps/$name.wps" | sed 's/.*,//; s/\.fnt$//' | sort -u); do
    font "$f"
  done
  w=${size%x*}; h=${size#*x}
  cat > "$out/themes/cabbiev2 ${w}x${h}.cfg" <<EOF
# cabbiev2 for a ${w}x${h} screen, as Rockbox's wps/WPSLIST makes it.
wps: /.rockbox/wps/$name.wps
font: /.rockbox/fonts/$main.fnt
foreground color: CCCCCC
background color: 000000
line selector start color: fde89e
line selector end color: b58c00
line selector text color: 000000
EOF
done

cp "$rb/wps/AUTHORS" "$out/wps/cabbiev2.AUTHORS"
# Folkbox isn't Rockbox: swap the logo in the backdrops for a wordmark.
python3 scripts/debrand_cabbiev2.py "$out"
echo "bundled into $out:"
du -sh "$out"
