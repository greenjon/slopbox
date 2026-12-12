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
 * A Rockbox .fnt font (firmware/font.c, written by tools/convbdf): a 36-byte
 * "RB12" header, the glyph bits, their offsets and their widths.
 */
class RbFont private constructor(
    val maxWidth: Int,
    val height: Int,
    val ascent: Int,
    /** 0: one bit per pixel; 1: 4-bit anti-aliased. */
    val depth: Int,
    private val first: Int,
    private val default: Int,
    private val size: Int,
    private val bits: ByteArray,
    private val bitsStart: Int,
    private val offsets: IntArray?,
    private val widths: ByteArray?,
) {
    /** font_get_width(): out-of-range characters use the default one. */
    fun width(cp: Int): Int {
        val i = index(cp)
        return widths?.let { it[i].toInt() and 0xFF } ?: maxWidth
    }

    @PublishedApi internal fun index(cp: Int): Int =
        ((if (cp < first || cp >= first + size) default else cp) - first).coerceIn(0, size - 1)

    fun stringWidth(s: String): Int {
        var w = 0
        var k = 0
        while (k < s.length) {
            val cp = s.codePointAt(k)
            w += width(cp)
            k += Character.charCount(cp)
        }
        return w
    }

    /**
     * Calls [ink] for each inked pixel of [cp] from column [ofs], with its x and
     * y inside the glyph and its coverage, 0..255 (255 for 1-bit fonts).
     */
    inline fun forEachPixel(cp: Int, ofs: Int, ink: (x: Int, y: Int, a: Int) -> Unit) {
        val w = width(cp)
        val base = glyphStart(cp)
        for (x in ofs until w) for (y in 0 until height) {
            val a = coverage(base, w, x, y)
            if (a > 0) ink(x - ofs, y, a)
        }
    }

    @PublishedApi internal fun glyphStart(cp: Int): Int {
        val i = index(cp)
        return bitsStart + (offsets?.get(i) ?: (((height + 7) / 8) * maxWidth * i))
    }

    /**
     * Mono glyphs are column bytes, the low bit at the top, in bands of 8 rows
     * (stride = glyph width). Anti-aliased glyphs are 4-bit, row by row, low
     * nibble first, 0 meaning full ink (lcd_alpha_bitmap_part()).
     */
    @PublishedApi internal fun coverage(base: Int, w: Int, x: Int, y: Int): Int {
        if (depth == 0) {
            val p = base + (y / 8) * w + x
            if (p >= bits.size) return 0
            return if ((bits[p].toInt() shr (y % 8)) and 1 != 0) 255 else 0
        }
        val n = y * w + x
        val p = base + n / 2
        if (p >= bits.size) return 0
        val b = bits[p].toInt() and 0xFF
        val v = if (n and 1 == 0) b and 0x0F else b shr 4
        return (15 - v) * 17
    }

    companion object {
        /** Bits sizes from here on use 32-bit offsets (MAX_FONTSIZE_FOR_16_BIT_OFFSETS). */
        private const val LONG_OFFSETS = 0xFFDB

        fun read(b: ByteArray): RbFont? {
            if (b.size < 36 || String(b, 0, 4, Charsets.ISO_8859_1) != "RB12") return null
            fun u16(p: Int) = (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8)
            fun u32(p: Int) = u16(p) or (u16(p + 2) shl 16)
            val maxWidth = u16(4)
            val height = u16(6)
            val ascent = u16(8)
            val depth = u16(10)
            val first = u32(12)
            val default = u32(16)
            val size = u32(20)
            val bitsSize = u32(24)
            val nOffset = u32(28)
            val nWidth = u32(32)
            if (height <= 0 || size <= 0 || bitsSize < 0 || 36L + bitsSize > b.size) return null
            var p = 36 + bitsSize
            val long = bitsSize >= LONG_OFFSETS
            p = if (long) (p + 3) and 3.inv() else (p + 1) and 1.inv()
            val offsets = if (nOffset > 0) {
                val step = if (long) 4 else 2
                if (p + nOffset.toLong() * step > b.size) return null
                IntArray(nOffset) { i -> if (long) u32(p + i * 4) else u16(p + i * 2) }.also { p += nOffset * step }
            } else null
            val widths = if (nWidth > 0) {
                if (p + nWidth > b.size) return null
                b.copyOfRange(p, p + nWidth)
            } else null
            if (offsets != null && offsets.size < size) return null
            if (widths != null && widths.size < size) return null
            return RbFont(maxWidth, height, ascent, depth, first, default, size, b, 36, offsets, widths)
        }
    }
}
