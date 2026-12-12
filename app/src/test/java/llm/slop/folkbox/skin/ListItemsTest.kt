/*
 * Folkbox - https://github.com/greenjon/folkbox
 * Copyright (C) 2026 greenjon and the Folkbox contributors
 *
 * SPDX-License-Identifier: GPL-2.0-or-later
 */
package llm.slop.folkbox.skin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** %Lb: a status bar drawing list items with its labelled viewports (list-skinned.c). */
class ListItemsTest {
    private val res = File("src/test/resources/skin")
    private val files = RbFiles(File("src/main/assets/rockbox")) {
        File("build/generated/fontAssets/rbfonts/$it").takeIf { f -> f.isFile }?.readBytes()
    }

    private fun renderer(): SkinRenderer {
        val skin = SkinLoader.load(File(res, "listitems.sbs"), files, "", 0xFFFFFF, 0x000000, { null },
            SkinParser.decode(File(res, "listitems.sbs.bin").readBytes()), 100 to 60)
        return SkinRenderer(skin, SkinTokens(skin, { it }, { _, _ -> null }, false))
    }

    @Test fun listConfigAndItems() {
        val r = renderer()
        assertTrue(r.skin.unsupported.isEmpty())
        r.render(0)
        val cfg = r.listCfg
        assertNotNull("%Lb sets the list's items", cfg)
        assertEquals("item", cfg!!.label)
        assertEquals(12, cfg.height)
        assertNull("the item viewport isn't drawn on the bar's own frame", r.skin.viewports.firstOrNull { it.label == "item" && !r.isHidden(it) })

        val plain = r.renderItem(cfg, ListItem("Files", -1, 0, false, 0, 1), 100, 12, 0)
        val picked = r.renderItem(cfg, ListItem("Files", -1, 0, true, 0, 1), 100, 12, 0)
        fun inked(px: IntArray) = px.count { it and 0xFFFFFF == 0xFFFFFF }
        assertTrue("text drawn", inked(plain) > 10)
        assertTrue("the selected item has its marker", inked(picked) > inked(plain))
        assertFalse(plain.contentEquals(picked))
        // No trace of the see-through marker: anti-aliased edges carry alpha, not magenta.
        assertTrue(plain.none { it ushr 24 != 0 && (it and 0xFFFFFF) == 0xFF00FF })
        // The bar's own frame is unchanged by drawing items.
        assertEquals(null, r.tokens.item)
    }
}
