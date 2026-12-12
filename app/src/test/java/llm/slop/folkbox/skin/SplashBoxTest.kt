/*
 * Folkbox - https://github.com/greenjon/folkbox
 * Copyright (C) 2026 greenjon and the Folkbox contributors
 *
 * SPDX-License-Identifier: GPL-2.0-or-later
 */
package llm.slop.folkbox.skin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Rockbox's splash box (splash.c splash_internal()) in a theme's viewport. */
class SplashBoxTest {
    private val font = RbFont.read(File("build/generated/fontAssets/rbfonts/08-Rockfont.fnt").readBytes())!!
    private fun look(fg: Int, bg: Int) = ListLook(font, fg, bg, 1, 0, 0, 0, null, false, 20, 0, 0)

    @Test fun boxedCentredAndWrapped() {
        val one = look(0x000000, 0xFFFFFF).splash(200, 100, "Saved")
        assertNotNull(one)
        one!!
        // One line, padded by RECT_SPACING, centred in the viewport.
        assertEquals(font.height + 6, one.h)
        assertEquals(font.stringWidth("Saved") + 6, one.w)
        assertEquals((200 - one.w) / 2, one.x)
        assertEquals((100 - one.h) / 2, one.y)
        // The border in the foreground, the inside in the background.
        assertEquals(0x000000, one.px[0] and 0xFFFFFF)
        assertEquals(0xFFFFFF, one.px[1 * one.w + 1] and 0xFFFFFF)
        assertTrue("text drawn", one.px.count { it and 0xFFFFFF == 0 } > 2 * (one.w + one.h))

        // Too wide for one line: wrapped at spaces, each line within the viewport.
        val long = look(0x000000, 0xFFFFFF).splash(60, 100, "Bookmark could not be created here")!!
        assertTrue(long.h >= font.height * 3 + 6)
        assertTrue(long.w <= 60)
        // "\n" breaks a line.
        assertEquals(font.height * 2 + 6, look(0, 0xFFFFFF).splash(200, 100, "a\nb")!!.h)
    }

    @Test fun brokenThemesAndTinyViewports() {
        // Foreground and background alike: light grey and black instead.
        val b = look(0x123456, 0x123456).splash(200, 100, "x")!!
        assertEquals(0x000000, b.px[0] and 0xFFFFFF)
        assertEquals(0xAAAAAA, b.px[1 * b.w + 1] and 0xFFFFFF)
        assertNull(look(0, 0xFFFFFF).splash(200, 3, "x"))
    }

    @Test fun breaksAndTabsAsRockbox() {
        val l = look(0, 0xFFFFFF)
        val one = font.height + 6
        // A trailing "\n" adds no line; "\n\n" leaves a blank one; "\r" ends a line.
        assertEquals(one, l.splash(200, 100, "a\n")!!.h)
        assertEquals(font.height * 3 + 6, l.splash(200, 100, "a\n\nb")!!.h)
        assertEquals(font.height * 2 + 6, l.splash(200, 100, "a\rb")!!.h)
        // "\t" starts a line, indented two spaces; a tab at the end only left-aligns.
        val tab = l.splash(200, 100, "ab\tcd")!!
        assertEquals(font.height * 2 + 6, tab.h)
        assertEquals(font.stringWidth("cd") + font.width(' '.code) * 2 + 6, tab.w)
        assertEquals(one, l.splash(200, 100, "ab\t")!!.h)
        // MAXLINES is the LCD's height / 6, not the viewport's.
        val many = (1..20).joinToString("\n") { "x" }
        assertEquals(font.height * 2 + 6, l.splash(200, 400, many, lcdHeight = 12)!!.h)
    }
}
