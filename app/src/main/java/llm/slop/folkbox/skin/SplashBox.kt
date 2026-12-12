/*
 * Folkbox - https://github.com/greenjon/folkbox
 * Copyright (C) 2026 greenjon and the Folkbox contributors
 *
 * This program is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by the Free
 * Software Foundation; either version 2 of the License, or (at your option)
 * any later version.
 *
 * SPDX-License-Identifier: GPL-2.0-or-later
 */
package llm.slop.folkbox.skin

/** A splash drawn for a viewport: its box at [x], [y] in the viewport, [w] x [h], as ARGB. */
class SplashImage(val x: Int, val y: Int, val w: Int, val h: Int, val px: IntArray)

/** Rockbox RECT_SPACING. */
private const val SPACING = 3

/**
 * Rockbox's splash (apps/gui/splash.c splash_internal()) in a [vw] x [vh] viewport with
 * [ListLook]'s font and colours: [text] word-wrapped to the viewport's width ("\n" breaks a
 * line, "\t" left-aligns them), in a box filled with the background colour and edged with the
 * foreground one, centred. Null when the viewport is too small for any of it.
 */
fun ListLook.splash(vw: Int, vh: Int, text: String): SplashImage? {
    val chrH = font.height
    val spaceW = font.width(' '.code)
    val width = vw - SPACING * 2
    if (text.isEmpty() || width < spaceW || vh < chrH) return null
    val maxLines = maxOf(1, vh / 6) // MAXLINES, LCD_HEIGHT/6
    val tabs = '\t' in text
    // The lines: the text between breaks, wrapped at a space where it can be, else where it fits.
    class Line(val s: String, val x: Int)
    val lines = ArrayList<Line>()
    fun full() = lines.size >= maxLines || (lines.size + 1) * chrH > vh
    for (para in text.split('\n')) {
        var rest = para.replace(Regex("[\\r\\f\\v\\u0008]"), " ")
        var indent = 0
        if (rest.startsWith('\t')) { indent = spaceW * 2; rest = rest.trimStart('\t') }
        rest = rest.replace('\t', ' ')
        if (rest.isEmpty()) { if (!full()) lines += Line("", 0); continue }
        while (rest.isNotEmpty() && !full()) {
            var take = rest.length
            if (font.stringWidth(rest) + indent > width) {
                // The longest run of words that fits, else as many characters as fit.
                var space = -1
                for (i in rest.indices) if (rest[i] == ' ' && font.stringWidth(rest.substring(0, i)) + indent <= width) space = i
                take = if (space > 0) space else {
                    var n = 1
                    while (n < rest.length && font.stringWidth(rest.substring(0, n + 1)) + indent <= width) n++
                    n
                }
            }
            lines += Line(rest.substring(0, take), indent)
            rest = rest.substring(take).trimStart(' ')
        }
    }
    if (lines.isEmpty()) return null
    val maxW = lines.maxOf { font.stringWidth(it.s) + it.x }
    val w = minOf(maxW + SPACING * 2, vw)
    val h = minOf(lines.size * chrH + SPACING * 2, vh)
    // A theme with the same foreground and background (or iPod reFresh's) gets light grey and black.
    val broken = fg == bg || (bg == 0xF4F4F4 && fg == 0xFFFFFF)
    val fill = if (broken) 0xAAAAAA else bg // LCD_LIGHTGRAY
    val ink = if (broken) 0x000000 else fg
    val px = IntArray(w * h) { fill or -0x1000000 }
    for (x in 0 until w) { px[x] = ink or -0x1000000; px[(h - 1) * w + x] = ink or -0x1000000 }
    for (y in 0 until h) { px[y * w] = ink or -0x1000000; px[y * w + w - 1] = ink or -0x1000000 }
    for ((i, l) in lines.withIndex()) {
        val y = SPACING + i * chrH
        if (y >= h) break
        // Centred, unless the text has tabs.
        val x = if (tabs) l.x else (w - font.stringWidth(l.s)) / 2
        text(px, w, h, x, y, l.s, ink, w)
    }
    return SplashImage((vw - w) / 2, (vh - h) / 2, w, h, px)
}
