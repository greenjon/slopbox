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

/**
 * How a theme draws list lines in its UI viewport: Rockbox's apps/gui/bitmap/list.c
 * (list_draw(), _default_listdraw_fn()) and put_line(), in LCD pixels.
 */
class ListLook(
    val font: RbFont,
    /** The UI viewport's colours (0xRRGGBB). */
    val fg: Int,
    val bg: Int,
    /** "selector type": 0 pointer, 1 bar (inverse), 2 bar (colour), 3 bar (gradient). */
    val selector: Int,
    val selStart: Int,
    val selEnd: Int,
    val selText: Int,
    /** The iconset: [Icons.COUNT] icons one above the other; [iconsMono], drawn in the text colour. */
    val icons: RbBmp?,
    val iconsMono: Boolean,
    /** A line's height (list_init_item_height()). */
    val lineHeight: Int,
    /** "list separator height" in pixels (0 none) and colour. */
    val separator: Int,
    val separatorColour: Int,
) {
    val iconWidth get() = icons?.width ?: 0
    val iconHeight get() = icons?.let { it.height / Icons.COUNT } ?: 0

    /** An item of [lines] lines: one line's height, or the lines' if they need more. */
    fun height(lines: Int) = maxOf(lineHeight, font.height * lines)

    /** Rockbox ICON_PADDING. */
    private val pad = 1

    /**
     * One line, [w] x [h], as ARGB (transparent where the viewport shows through):
     * [icon] an enum themable_icons value or -1, [selected] drawn with the selector,
     * [lines] one under another, centred together as put_line() centres one, [right]
     * at the right edge, [dim] in a colour between the text's and the background's, [title]
     * the list's title line.
     */
    fun draw(w: Int, h: Int, lines: List<String>, icon: Int, showIcons: Boolean, selected: Boolean,
             right: String? = null, dim: Boolean = false, title: Boolean = false): IntArray {
        val px = IntArray(w * h)
        fun fill(x: Int, y: Int, fw: Int, fh: Int, c: Int) {
            for (yy in maxOf(y, 0) until minOf(y + fh, h)) for (xx in maxOf(x, 0) until minOf(x + fw, w))
                px[yy * w + xx] = c or -0x1000000
        }
        // The selector: STYLE_INVERT, STYLE_COLORBAR or STYLE_GRADIENT over the item's lines.
        val bar = selected && selector != 0
        var text = if (bar) (if (selector == 1) bg else selText) else fg
        if (dim && !bar) text = blend(fg, bg, 128)
        if (bar) when (selector) {
            1 -> fill(0, 0, w, h, fg)
            2 -> fill(0, 0, w, h, selStart)
            else -> for (y in 0 until h) fill(0, y, w, 1, blend(selStart, selEnd, y * 255 / maxOf(h - 1, 1)))
        }
        // "$*s$<pad>I$*t": the cursor icon (pointer selector), the item's icon, then the text.
        var x = 0
        val iconY = (h - iconHeight) / 2
        // The title line has no cursor slot ("$1I$t").
        if (selector == 0 && icons != null && !title) {
            if (selected) icon(px, w, h, x + pad, iconY, Icons.CURSOR, text)
            x += iconWidth + 2 * pad
        }
        if (showIcons && icons != null) {
            if (icon >= 0) icon(px, w, h, x + pad, iconY, icon, text)
            x += iconWidth + 2 * pad
        }
        val rightW = right?.let { font.stringWidth(it) } ?: 0
        val top = (h - font.height * lines.size) / 2
        for ((i, s) in lines.withIndex()) {
            val y = top + i * font.height
            val limit = if (i == 0 && right != null) w - rightW - pad * 2 else w
            text(px, w, h, x, y, s, text, limit)
        }
        if (right != null) text(px, w, h, w - rightW - pad, top, right, text, w)
        if (separator > 0) fill(0, h - separator, w, separator, separatorColour)
        return px
    }

    internal fun text(px: IntArray, w: Int, h: Int, x0: Int, y: Int, s: String, c: Int, limit: Int) {
        var x = x0
        var k = 0
        while (k < s.length && x < limit) {
            val cp = s.codePointAt(k)
            val cw = font.width(cp)
            font.forEachPixel(cp, 0) { gx, gy, a ->
                val xx = x + gx; val yy = y + gy
                if (xx in 0 until minOf(w, limit) && yy in 0 until h) {
                    val i = yy * w + xx
                    px[i] = if (a >= 255 || px[i] ushr 24 == 0 && a >= 128) c or -0x1000000
                    else if (px[i] ushr 24 == 0) (c and 0xFFFFFF) or (a shl 24)
                    else blend(px[i] and 0xFFFFFF, c, a) or -0x1000000
                }
            }
            x += cw
            k += Character.charCount(cp)
        }
    }

    private fun icon(px: IntArray, w: Int, h: Int, x0: Int, y0: Int, n: Int, c: Int) {
        val bmp = icons ?: return
        val ih = iconHeight
        if (n < 0 || (n + 1) * ih > bmp.height) return
        for (y in 0 until ih) for (x in 0 until bmp.width) {
            val xx = x0 + x; val yy = y0 + y
            if (xx !in 0 until w || yy !in 0 until h) continue
            val si = (n * ih + y) * bmp.width + x
            val p = bmp.pixels[si]
            if (iconsMono || bmp.mono) {
                // A mono icon: set bits in the text colour; the rest shows what's under it.
                val bright = ((p shr 16 and 0xFF) + (p shr 8 and 0xFF) + (p and 0xFF)) / 3
                if (bright < 128) px[yy * w + xx] = c or -0x1000000
                continue
            }
            val a = bmp.alpha?.let { it[si].toInt() and 0xFF } ?: if (p and 0xFFFFFF == 0xFF00FF) 0 else 255
            if (a == 0) continue
            val i = yy * w + xx
            px[i] = if (a == 255 || px[i] ushr 24 == 0) (p and 0xFFFFFF) or (a shl 24)
            else blend(px[i] and 0xFFFFFF, p and 0xFFFFFF, a) or -0x1000000
        }
    }

    private fun blend(a: Int, b: Int, t: Int): Int {
        fun ch(s: Int) = (((a shr s) and 0xFF) * (255 - t) + ((b shr s) and 0xFF) * t) / 255
        return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}

/** Rockbox's enum themable_icons (apps/gui/icon.h). */
object Icons {
    const val COUNT = 32 // Icon_Last_Themeable
    const val AUDIO = 0
    const val FOLDER = 1
    const val PLAYLIST = 2
    const val CURSOR = 3
    const val WPS = 4
    const val CONFIG = 8
    const val REVERSE_CURSOR = 15
    const val MENU_SETTING = 17
    const val MENU_FUNCTIONCALL = 18
    const val SUBMENU = 19
}
