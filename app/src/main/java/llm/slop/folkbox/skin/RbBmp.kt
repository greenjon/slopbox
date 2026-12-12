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
 * A Windows .bmp as Rockbox reads them (apps/recorder/bmp.c): uncompressed
 * 1, 4, 8, 16 (bitfields or 5-5-5), 24 and 32 bit, either row order.
 * [pixels] are 0xRRGGBB. A 32-bit one whose fourth bytes vary keeps them as [alpha],
 * as Rockbox does; when they're all the same (0 or FF) the image is opaque. A 1-bit one is
 * [mono]: Rockbox draws it as a mono bitmap, dark pixels in the viewport's foreground colour and
 * the rest in its background colour.
 */
class RbBmp(val width: Int, val height: Int, val pixels: IntArray, val alpha: ByteArray? = null, val mono: Boolean = false) {
    operator fun get(x: Int, y: Int) = pixels[y * width + x]

    companion object {
        fun read(b: ByteArray): RbBmp? {
            if (b.size < 26 || b[0] != 'B'.code.toByte() || b[1] != 'M'.code.toByte()) return null
            fun u16(p: Int) = (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8)
            fun u32(p: Int) = u16(p) or (u16(p + 2) shl 16)
            val dataOff = u32(10)
            val hdr = u32(14)
            val w: Int
            var h: Int
            val bpp: Int
            val compression: Int
            var colours = 0
            if (hdr == 12) { // OS/2 BITMAPCOREHEADER
                w = u16(18); h = u16(20).toShort().toInt(); bpp = u16(24); compression = 0
            } else {
                if (b.size < 54) return null
                w = u32(18); h = u32(22); bpp = u16(28); compression = u32(30); colours = u32(46)
            }
            val topDown = h < 0
            if (topDown) h = -h
            if (w <= 0 || h <= 0 || w > 4096 || h > 4096) return null
            // BI_RGB, or BI_BITFIELDS for 16 and 32 bit.
            if (compression != 0 && compression != 3) return null
            var rMask = 0x7C00; var gMask = 0x03E0; var bMask = 0x001F
            if (bpp == 32) { rMask = 0xFF0000; gMask = 0x00FF00; bMask = 0x0000FF }
            if (compression == 3) {
                val mp = if (hdr >= 52) 54 else 14 + hdr
                if (mp + 12 > b.size) return null
                rMask = u32(mp); gMask = u32(mp + 4); bMask = u32(mp + 8)
            }
            val palette = if (bpp <= 8) {
                val n = if (colours in 1..256) colours else 1 shl bpp
                val entry = if (hdr == 12) 3 else 4
                val p0 = 14 + hdr
                IntArray(n) { i ->
                    val p = p0 + i * entry
                    if (p + 2 >= b.size) 0
                    else ((b[p + 2].toInt() and 0xFF) shl 16) or ((b[p + 1].toInt() and 0xFF) shl 8) or (b[p].toInt() and 0xFF)
                }
            } else null
            val stride = ((w * bpp + 31) / 32) * 4
            if (dataOff.toLong() + stride.toLong() * h > b.size) return null
            fun channel(v: Int, mask: Int): Int {
                if (mask == 0) return 0
                val shift = Integer.numberOfTrailingZeros(mask)
                val bits = Integer.bitCount(mask)
                val c = (v and mask) ushr shift
                return if (bits >= 8) c ushr (bits - 8) else (c * 255 + ((1 shl bits) - 1) / 2) / ((1 shl bits) - 1)
            }
            val px = IntArray(w * h)
            val alpha = if (bpp == 32) ByteArray(w * h) else null
            var alphaUsed = false
            for (row in 0 until h) {
                val y = if (topDown) row else h - 1 - row
                val r0 = dataOff + row * stride
                for (x in 0 until w) {
                    px[y * w + x] = when (bpp) {
                        1 -> palette!!.getOrElse((b[r0 + x / 8].toInt() shr (7 - x % 8)) and 1) { 0 }
                        4 -> palette!!.getOrElse((b[r0 + x / 2].toInt() shr (if (x % 2 == 0) 4 else 0)) and 0xF) { 0 }
                        8 -> palette!!.getOrElse(b[r0 + x].toInt() and 0xFF) { 0 }
                        16 -> { val v = u16(r0 + x * 2); (channel(v, rMask) shl 16) or (channel(v, gMask) shl 8) or channel(v, bMask) }
                        24 -> { val p = r0 + x * 3
                            ((b[p + 2].toInt() and 0xFF) shl 16) or ((b[p + 1].toInt() and 0xFF) shl 8) or (b[p].toInt() and 0xFF) }
                        32 -> { val v = u32(r0 + x * 4)
                            alpha!![y * w + x] = b[r0 + x * 4 + 3]
                            if (b[r0 + x * 4 + 3] != b[r0 + 3]) alphaUsed = true
                            (channel(v, rMask) shl 16) or (channel(v, gMask) shl 8) or channel(v, bMask) }
                        else -> return null
                    }
                }
            }
            return RbBmp(w, h, px, alpha.takeIf { alphaUsed }, mono = bpp == 1)
        }

        /** The size a .bmp's header gives, without reading its pixels. */
        fun size(b: ByteArray): Pair<Int, Int>? {
            if (b.size < 26 || b[0] != 'B'.code.toByte() || b[1] != 'M'.code.toByte()) return null
            fun u16(p: Int) = (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8)
            fun u32(p: Int) = u16(p) or (u16(p + 2) shl 16)
            return if (u32(14) == 12) u16(18) to u16(20)
            else Math.abs(u32(18)) to Math.abs(u32(22))
        }
    }
}
