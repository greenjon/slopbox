/*
 * Folkbox - https://github.com/greenjon/folkbox
 * Copyright (C) 2026 greenjon and the Folkbox contributors
 *
 * SPDX-License-Identifier: GPL-2.0-or-later
 */
package llm.slop.folkbox.skin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** %QT and friends: a status bar drawing the quick screen (quickscreen_set_skinned(), get_qs_token_value()). */
class QuickScreenSkinTest {
    private val res = File("src/test/resources/skin")
    private val files = RbFiles(File("src/main/assets/rockbox")) {
        File("build/generated/fontAssets/rbfonts/$it").takeIf { f -> f.isFile }?.readBytes()
    }

    private fun load(name: String) = SkinLoader.load(File(res, name), files, "", 0xFFFFFF, 0x000000, { null },
        SkinParser.decode(File(res, "$name.bin").readBytes()), 100 to 60)

    private fun tag(t: String) = Node(Node.TAG, 1, t, emptyList(), null, emptyList())

    @Test fun skinnedQuickScreen() {
        val skin = load("quickscreen.sbs")
        assertTrue(skin.unsupported.isEmpty())
        assertTrue("%QT anywhere makes the status bar draw the quick screen", skin.drawsQuickScreen)
        assertFalse(load("listitems.sbs").drawsQuickScreen)

        val tokens = SkinTokens(skin, { it }, { _, _ -> null }, false)
        tokens.state = SkinState(quick = mapOf('L' to ("Shuffle" to "Off"), 'R' to ("Repeat" to "All")))
        assertEquals("Shuffle", tokens.value(tag("QL")).text)
        assertEquals("Off", tokens.value(tag("Ql")).text)
        assertEquals("Repeat", tokens.value(tag("QR")).text)
        assertEquals("All", tokens.value(tag("Qr")).text)
        // An item with no setting.
        assertEquals("ERR", tokens.value(tag("QT")).text)
        assertEquals("ERR", tokens.value(tag("Qb")).text)
    }
}
