/*
 * Folkbox - https://github.com/greenjon/folkbox
 * Copyright (C) 2026 greenjon and the Folkbox contributors
 *
 * SPDX-License-Identifier: GPL-2.0-or-later
 */
package llm.slop.folkbox.skin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The bundled cabbiev2 skins, from trees Rockbox's parser made on the host
 * (scripts/skin_fixtures.sh), loaded and drawn as in the app.
 */
class SkinRenderTest {
    private val root = File("src/main/assets/rockbox")
    // The font pack as the build makes it (makeFonts runs before the unit tests compile).
    private val files = RbFiles(root) { File("build/generated/fontAssets/rbfonts/$it").takeIf { f -> f.isFile }?.readBytes() }

    private fun load(name: String, font: String): Skin {
        val bin = javaClass.classLoader!!.getResourceAsStream("skin/$name.bin")!!.readBytes()
        return SkinLoader.load(File(root, "wps/$name.wps"), files, font, 0xCCCCCC, 0x000000,
            { if (it == "Next Track:") "Next Track:" else null }, SkinParser.decode(bin))
    }

    private val state = SkinState(
        track = SkinTrack(title = "Pathways", artist = "Some Artist", album = "An Album", year = "2024",
            path = "/Music/Some Artist/An Album/01 Pathways.flac", lengthMs = 245_000, codec = "FLAC", bitrate = 900,
            frequency = 44100),
        next = SkinTrack(title = "Second Song", artist = "Some Artist"),
        elapsedMs = 61_000, status = 1, position = 3, count = 12, repeat = 1,
        volume = 9, volumeMax = 15, battery = 80, now = 1_765_000_000_000,
    )

    private fun render(skin: Skin, s: SkinState = state, art: RbBmp? = null): SkinRenderer {
        val tokens = SkinTokens(skin, { it }, { _, _ -> null }, false)
        tokens.state = s
        return SkinRenderer(skin, tokens).also { it.art = art; it.render(s.now) }
    }

    /** The frame as a .ppm in build/skin-test, to look at. */
    private fun save(r: SkinRenderer, name: String) {
        File("build/skin-test").mkdirs()
        val out = java.io.ByteArrayOutputStream()
        out.write("P6\n${r.width} ${r.height}\n255\n".toByteArray())
        for (p in r.lcd) { out.write(p shr 16 and 0xFF); out.write(p shr 8 and 0xFF); out.write(p and 0xFF) }
        File("build/skin-test/$name.ppm").writeBytes(out.toByteArray())
    }

    @Test fun everyBundledSkinLoads() {
        val sizes = mapOf("320x240" to "15-Adobe-Helvetica", "240x320" to "18-Adobe-Helvetica",
            "320x480" to "27-Adobe-Helvetica", "400x240" to "15-Adobe-Helvetica", "480x272" to "18-Adobe-Helvetica")
        for ((size, font) in sizes) {
            val skin = load("cabbiev2.${size}x16", font)
            assertEquals(size, "${skin.width}x${skin.height}")
            assertTrue("$size unsupported: ${skin.unsupported}", skin.unsupported.isEmpty())
            val r = render(skin)
            save(r, "cabbiev2.$size")
            val art = RbBmp(100, 100, IntArray(100 * 100) { 0x3366AA })
            save(render(skin, art = art), "cabbiev2.$size-art")
        }
    }

    @Test fun cabbie320Draws() {
        val skin = load("cabbiev2.320x240x16", "15-Adobe-Helvetica")
        val r = render(skin)
        fun px(x: Int, y: Int) = r.lcd[y * r.width + x]
        // "NOW PLAYING" in %Vf(0F0B00), in the header viewport (10,11,300,12).
        var dark = 0
        for (y in 11 until 23) for (x in 10 until 310) if (px(x, y) == 0x0F0B00) dark++
        assertTrue("header text drawn: $dark", dark > 50)
        // The time line (10,180,300,20): elapsed at the left in the foreground colour.
        var text = 0
        for (y in 180 until 200) for (x in 10 until 60) if (px(x, y) == 0xCCCCCC) text++
        assertTrue("elapsed time drawn: $text", text > 20)
        // Without art, viewport b shows; viewport a (the art's) stays hidden.
        assertTrue(r.isHidden(skin.viewports.first { it.label == "a" }))
        assertTrue(!r.isHidden(skin.viewports.first { it.label == "b" }))
        // With art, the other way round.
        val withArt = render(skin, state.copy(hasArt = true), RbBmp(120, 120, IntArray(120 * 120) { 0x123456 }))
        assertTrue(withArt.isHidden(skin.viewports.first { it.label == "b" }))
        assertEquals(0x123456, withArt.lcd[(32 + 60) * withArt.width + 16 + 60])
    }

    @Test fun fontAndBitmapReaders() {
        val f = files.font("15-Adobe-Helvetica")
        assertNotNull(f)
        assertEquals(15, f!!.height)
        assertTrue(f.width('W'.code) > f.width('i'.code))
        val b = RbBmp.read(File(root, "wps/cabbiev2.320x240x16/backdrop-320x240x16.bmp").readBytes())
        assertNotNull(b)
        assertEquals(320, b!!.width)
        assertEquals(240, b.height)
    }

    @Test fun tokens() {
        assertEquals("1:01", SkinTokens.time(61_000))
        assertEquals("1:00:00", SkinTokens.time(3_600_000))
        assertEquals("An Album", SkinTokens.dir("/Music/Some Artist/An Album/01 Pathways.flac", 1))
        assertEquals("01 Pathways.flac", SkinTokens.dir("/Music/Some Artist/An Album/01 Pathways.flac", 0))
    }
}
