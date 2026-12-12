#!/bin/sh
# Rockbox's font pack: every fonts/*.bdf converted to .fnt with Rockbox's own tools/convbdf, as
# Rockbox's "make fontzip" does, so themes find the fonts they name (served from the APK's assets,
# not copied to storage: skin/ThemeFiles.kt).
# Usage: make_fonts.sh <output dir>
set -e
here=$(cd "$(dirname "$0")/.." && pwd)
rb="$here/third_party/rockbox"
out="$1"
mkdir -p "$out"
tmp=$(mktemp -d)
cc -O2 -o "$tmp/convbdf" "$rb/tools/convbdf.c"
for f in "$rb"/fonts/*.bdf; do
  "$tmp/convbdf" -f -o "$out/$(basename "$f" .bdf).fnt" "$f" >/dev/null
done
rm -rf "$tmp"
