/*
 * Folkbox - https://github.com/greenjon/folkbox
 * Copyright (C) 2026 greenjon and the Folkbox contributors
 *
 * SPDX-License-Identifier: GPL-2.0-or-later
 */
package llm.slop.folkbox.skin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ListLineTest {
    private val font = RbFont.read(File("build/generated/fontAssets/rbfonts/08-Rockfont.fnt").readBytes())!!
    private val icons = RbBmp.read(File("src/main/assets/rockbox/icons/tango_icons.16x16.bmp").readBytes())!!

    private fun look(selector: Int) = ListLook(font, 0xFFFFFF, 0x000000, selector, 0xFF0000, 0x0000FF, 0x00FF00,
        icons, false, 20, 1, 0x808080)

    @Test fun plainLineIsTransparentButItsTextIconAndSeparator() {
        val l = look(3)
        val px = l.draw(100, 20, listOf("Files"), Icons.FOLDER, true, false)
        // The text starts after the icon and its padding (ICON_PADDING each side).
        val textX = l.iconWidth + 2
        val y0 = (20 - font.height) / 2
        val inked = (y0 until y0 + font.height).any { y -> (textX until 60).any { x -> px[y * 100 + x] == -0x1 } }
        assertTrue("text in the foreground", inked)
        assertTrue("icon drawn", (2 until 18).any { y -> (1 until 17).any { x -> px[y * 100 + x] ushr 24 != 0 } })
        assertEquals("background shows through", 0, px[5 * 100 + 95] ushr 24)
        assertEquals("separator at the bottom", 0x808080, px[19 * 100 + 50] and 0xFFFFFF)
    }

    @Test fun selectors() {
        // Gradient: start colour at the top, end colour at the bottom (before the separator row).
        val g = look(3).draw(50, 20, listOf(""), -1, false, true)
        assertEquals(0xFF0000, g[0] and 0xFFFFFF)
        assertTrue((g[18 * 50 + 10] and 0xFF) > 200 && (g[18 * 50 + 10] shr 16 and 0xFF) < 40)
        // Solid colour bar; inverse fills with the foreground.
        assertEquals(0xFF0000, look(2).draw(50, 20, listOf(""), -1, false, true)[5 * 50 + 5] and 0xFFFFFF)
        assertEquals(0xFFFFFF, look(1).draw(50, 20, listOf(""), -1, false, true)[5 * 50 + 5] and 0xFFFFFF)
        // Pointer: no bar, the cursor icon where the bar would be.
        val p = look(0).draw(50, 20, listOf(""), -1, false, true)
        assertEquals(0, p[5 * 50 + 40] ushr 24)
        assertTrue((2 until 18).any { y -> (1 until 17).any { x -> p[y * 50 + x] ushr 24 != 0 } })
    }

    @Test fun twoLinesShareOneItem() {
        val l = look(3)
        assertEquals(20, l.height(1))
        assertEquals(maxOf(20, font.height * 3), l.height(3))
    }
}
