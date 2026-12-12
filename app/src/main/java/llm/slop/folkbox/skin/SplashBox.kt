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

/** splash_internal()'s matchstr: the characters that end a run of text. */
private const val BREAKS = "\r\n\u000c\u000b\t\u0008"

/**
 * Rockbox's splash (apps/gui/splash.c splash_internal()) in a [vw] x [vh] viewport of an LCD
 * [lcdHeight] high, with [ListLook]'s font and colours: [text] word-wrapped to the viewport's
 * width, in a box filled with the background colour and edged with the foreground one, centred.
 * As in Rockbox, "\n" ends a line ("\n\n" leaves a blank one), "\t" starts one indented by two
 * spaces and left-aligns them all, and "\r", "\f", "\v" and "\b" end a line. Null when the
 * viewport is too small for any of it.
 */
fun ListLook.splash(vw: Int, vh: Int, text: String, lcdHeight: Int = vh): SplashImage? {
    val chrH = font.height
    val spaceW = font.width(' '.code)
    val width = vw - SPACING * 2
    if (text.isEmpty() || width < spaceW || vh < chrH) return null
    val maxLines = maxOf(1, lcdHeight / 6) // MAXLINES, LCD_HEIGHT/6
    var tabs = false
    class Line(var s: String = "", var x: Int = 0)
    var cur = Line()
    val lines = arrayListOf(cur)
    // The next line, unless the box is out of room ("y >= height || line >= MAXLINES-1").
    fun newLine(): Boolean {
        if (lines.size * chrH >= vh || lines.size >= maxLines) return false
        cur = Line(); lines += cur
        return true
    }
    // How much of a run fits on a line, and the space after it to skip: up to the last space
    // that fits, or, when the first word doesn't fit or the next is wider than a line with
    // room to spare, as many characters as fit.
    fun wrap(run: String): Pair<Int, Int> {
        var w = font.stringWidth(run)
        if (w <= width) return run.length to 0
        var len = run.length
        var skip = 0
        for (k in run.indices) {
            val end = k == run.length - 1
            if (run[k] != ' ' && !end) continue
            val n = if (end) run.length else k
            val nw = font.stringWidth(run.substring(0, n))
            if (nw > width) {
                if (nw - w > width && w + spaceW * 8 < width) w = nw
                break
            }
            w = nw; len = n; skip = 1
        }
        if (w <= width) return len to skip
        var n = 1
        while (n < run.length && font.stringWidth(run.substring(0, n + 1)) <= width) n++
        return n to 0
    }
    var i = 0
    fill@ while (true) {
        while (i < text.length && text[i] in BREAKS) {
            val c = text[i]
            if (c == '\t') tabs = true
            if ((c == '\n' || (c == '\t' && cur.s.isNotEmpty())) && !newLine()) break@fill
            // A tab as the last character only left-aligns.
            if (c == '\t' && i + 1 < text.length) cur.x += spaceW * 2
            i++
        }
        var j = i
        while (j < text.length && text[j] !in BREAKS) j++
        if (j == i) break
        var run = text.substring(i, j)
        i = j
        while (run.isNotEmpty()) {
            if (cur.s.isNotEmpty() && !newLine()) break@fill
            val (len, skip) = wrap(run)
            cur.s = run.substring(0, len)
            run = run.substring(minOf(run.length, len + skip))
        }
    }
    // A line begun and never written isn't shown (Rockbox draws the lines before the current one).
    if (cur.s.isEmpty() && cur !== lines.first()) lines.removeAt(lines.size - 1)
    if (lines.all { it.s.isEmpty() }) return null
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
