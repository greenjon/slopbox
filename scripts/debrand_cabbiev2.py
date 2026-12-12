#!/usr/bin/env python3
# Replaces the Rockbox logo that cabbiev2's backdrops carry with a "folkbox" wordmark, so the bundled
# theme doesn't brand Folkbox as Rockbox. Called by scripts/bundle_cabbiev2.sh with the asset folder.
# The logo sits on a vertical gradient: each row of its box is refilled from a plain pixel to its right.
# SPDX-License-Identifier: GPL-2.0-or-later
import sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

FONT = "/usr/share/fonts/dejavu-sans-fonts/DejaVuSansCondensed-Bold.ttf"
# size: logo box (left, top, right, bottom), inclusive. 240x320 has no logo.
BOXES = {
    "320x240": (7, 206, 85, 230),
    "400x240": (32, 206, 110, 230),
    "480x272": (10, 214, 126, 261),
    "320x480": (5, 438, 84, 463),
}

out = Path(sys.argv[1])
for size, (l, t, r, b) in BOXES.items():
    path = out / f"wps/cabbiev2.{size}x16/backdrop-{size}x16.bmp"
    im = Image.open(path).convert("RGB")
    px = im.load()
    ref = r + 12
    grey = max(px[x, y] for x in range(l, r + 1) for y in range(t, b + 1))
    for y in range(t, b + 1):
        for x in range(l, r + 1):
            px[x, y] = px[ref, y]
    # The wordmark: as wide as the logo was, baseline at its bottom.
    draw = ImageDraw.Draw(im)
    pt = 40
    while True:
        font = ImageFont.truetype(FONT, pt)
        x0, y0, x1, y1 = draw.textbbox((0, 0), "folkbox", font=font)
        if x1 - x0 <= r - l or pt <= 6:
            break
        pt -= 1
    draw.text((l - x0, b - y1), "folkbox", font=font, fill=grey)
    im.save(path)
