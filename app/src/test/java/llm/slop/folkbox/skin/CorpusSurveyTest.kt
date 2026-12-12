/*
 * Folkbox - https://github.com/greenjon/folkbox
 * Copyright (C) 2026 greenjon and the Folkbox contributors
 *
 * SPDX-License-Identifier: GPL-2.0-or-later
 */
package llm.slop.folkbox.skin

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Loads and draws every theme in a folder of unzipped Rockbox themes (one subfolder each, holding
 * its .rockbox/), to see what real themes need. Skipped unless FOLKBOX_SKIN_CORPUS (environment or
 * system property) or build/skin-corpus-path.txt names the folder. Each skin needs its parse tree
 * beside it (FILE.bin, from scripts/skin_fixtures.sh with the files named). Writes report.txt and a
 * .ppm per skin into _out/ there.
 */
class CorpusSurveyTest {
    private fun corpus(): File? {
        val p = System.getenv("FOLKBOX_SKIN_CORPUS") ?: System.getProperty("FOLKBOX_SKIN_CORPUS")
            ?: File("build/skin-corpus-path.txt").takeIf { it.isFile }?.readText()?.trim()
        return p?.takeIf { it.isNotEmpty() }?.let(::File)?.takeIf { it.isDirectory }
    }

    private val state = SkinState(
        track = SkinTrack(title = "Pathways", artist = "Some Artist", album = "An Album", year = "2024",
            path = "/Music/Some Artist/An Album/01 Pathways.flac", lengthMs = 245_000, codec = "FLAC", bitrate = 900,
            frequency = 44100),
        next = SkinTrack(title = "Second Song", artist = "Some Artist"),
        elapsedMs = 61_000, status = 1, position = 3, count = 12, repeat = 1,
        volume = 9, volumeMax = 15, battery = 80, now = 1_765_000_000_000,
    )

    private fun ppm(r: SkinRenderer, f: File) {
        val out = java.io.ByteArrayOutputStream()
        out.write("P6\n${r.width} ${r.height}\n255\n".toByteArray())
        for (p in r.lcd) { out.write(p shr 16 and 0xFF); out.write(p shr 8 and 0xFF); out.write(p and 0xFF) }
        f.writeBytes(out.toByteArray())
    }

    @Test fun survey() {
        val dir = corpus()
        assumeTrue("no theme corpus named", dir != null)
        val outDir = File(dir!!, "_out").also { it.mkdirs() }
        val pack = File("build/generated/fontAssets/rbfonts")
        val report = StringBuilder()
        for (theme in dir.listFiles { f -> File(f, ".rockbox").isDirectory }.orEmpty().sortedBy { it.name }) {
            val files = RbFiles(File(theme, ".rockbox")) { File(pack, it).takeIf { f -> f.isFile }?.readBytes() }
            for (cfg in File(files.root, "themes").listFiles { f -> f.name.endsWith(".cfg") }.orEmpty().sortedBy { it.name }) {
                val kv = cfg.readLines().map { it.trim() }.filter { !it.startsWith("#") && ':' in it }
                    .associate { it.substringBefore(':').trim() to it.substringAfter(':').trim() }
                fun colour(k: String, d: Int) = kv[k]?.removePrefix("0x")?.toIntOrNull(16) ?: d
                var lcd: Pair<Int, Int>? = null // the .wps's, for the .sbs
                for (key in listOf("wps", "sbs")) {
                    val f = ThemeFiles.skinFile(files, kv[key] ?: continue, key) ?: continue
                    val tag = "${theme.name}/${cfg.name}/$key"
                    val bin = File(f.path + ".bin")
                    val result = when {
                        !f.isFile -> "ERROR missing ${f.name}"
                        !bin.isFile -> "ERROR no parse tree (scripts/skin_fixtures.sh ${f.name})"
                        else -> try {
                            val skin = SkinLoader.load(f, files, kv["font"]?.takeIf { it != "-" } ?: SkinLoader.SYSFONT,
                                colour("foreground color", 0xCCCCCC), colour("background color", 0), { null },
                                SkinParser.decode(bin.readBytes()), if (key == "sbs") lcd else null)
                            if (key == "wps") lcd = skin.width to skin.height
                            val tokens = SkinTokens(skin, { it }, { _, _ -> null }, false).also { it.state = state }
                            val r = SkinRenderer(skin, tokens).also { it.render(state.now) }
                            ppm(r, File(outDir, "${theme.name}__${cfg.name.removeSuffix(".cfg")}__${f.name}.ppm".replace(' ', '_')))
                            val uns = skin.unsupported.groupBy { it.second }.keys.joinToString(" ") { "%$it" }
                            "OK ${skin.width}x${skin.height}" + if (uns.isEmpty()) "" else " unsupported: $uns"
                        } catch (e: SkinError) {
                            "ERROR line ${e.line}: ${e.message}"
                        } catch (e: Exception) {
                            "CRASH $e ${e.stackTrace.take(3).joinToString(" < ")}"
                        }
                    }
                    report.appendLine("$tag $result")
                }
            }
        }
        File(dir, "report.txt").writeText(report.toString())
        print(report)
    }
}
