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

import android.content.Context
import android.net.Uri
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Rockbox's /.rockbox folder of theme files, kept in filesDir/rockbox: the
 * cabbiev2 files Folkbox bundles (assets/rockbox, unpacked once per install)
 * and the theme packages the user installs. Each package's files are listed
 * in .packages/NAME so Delete takes away what it brought.
 */
object ThemeFiles {
    /** A theme .cfg in themes/. */
    class Theme(val name: String, val file: File, val bundled: Boolean) {
        val text: String get() = file.readText()
        /** The .cfg's name: value pairs. */
        val values: List<Pair<String, String>> get() = text.lineSequence().map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && ':' in it }
            .map { it.substringBefore(':').trim() to it.substringAfter(':').trim() }.toList()
    }

    /** What installing a package found, in the manner of Rockbox's checkwps. */
    class Report(val packageName: String, val lines: List<String>, val themes: List<String>, val failed: Boolean)

    private const val MAX_BYTES = 64L shl 20
    private const val MAX_FILES = 4000
    private const val BUNDLE_STAMP = ".bundled"
    private const val PACKAGES = ".packages"
    /** Rockbox's font pack in the app's assets (app/build.gradle.kts makeFonts). */
    private const val FONT_PACK = "rbfonts"

    fun root(ctx: Context) = File(ctx.filesDir, "rockbox")
    /**
     * The skin file a "wps" (or "sbs") setting names, as Rockbox reads it: a name or a path,
     * with or without the extension. Null for "-" or nothing.
     */
    fun skinFile(files: RbFiles, value: String, ext: String = "wps"): File? {
        if (value.isBlank() || value == "-") return null
        return files.resolve(if ('/' in value) value else "/.rockbox/wps/$value")
            .let { if (it.name.endsWith(".$ext")) it else File(it.path + ".$ext") }
    }

    fun files(ctx: Context) = RbFiles(root(ctx)) { name ->
        runCatching { ctx.assets.open("$FONT_PACK/$name").use { it.readBytes() } }.getOrNull()
    }

    /** Unpacks the bundled files when this install hasn't yet (they change only with the app). */
    @Synchronized
    private fun stamp(ctx: Context) =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).lastUpdateTime.toString() }.getOrDefault("0")

    /** Whether this version's bundled files are unpacked already ([ensureBundled] would do nothing). */
    fun isBundled(ctx: Context): Boolean {
        val marker = File(root(ctx), BUNDLE_STAMP)
        return marker.isFile && marker.bufferedReader().use { it.readLine() } == stamp(ctx)
    }

    fun ensureBundled(ctx: Context) {
        val root = root(ctx)
        val stamp = stamp(ctx)
        val marker = File(root, BUNDLE_STAMP)
        if (marker.isFile && marker.readLines().firstOrNull() == stamp) return
        val list = ArrayList<String>()
        fun copy(asset: String) {
            val kids = ctx.assets.list(asset).orEmpty()
            if (kids.isEmpty()) {
                val rel = asset.removePrefix("rockbox/")
                val out = File(root, rel)
                out.parentFile?.mkdirs()
                ctx.assets.open(asset).use { i -> out.outputStream().use { i.copyTo(it) } }
                list += rel
            } else kids.forEach { copy("$asset/$it") }
        }
        copy("rockbox")
        // Files an earlier version bundled and this one doesn't (its fonts, now in the font pack).
        val earlier = if (marker.isFile) marker.readLines().drop(1) else emptyList()
        (earlier - list.toSet()).forEach { File(root, it).delete() }
        marker.writeText((listOf(stamp) + list).joinToString("\n"))
    }

    private fun bundledFiles(ctx: Context): Set<String> =
        File(root(ctx), BUNDLE_STAMP).takeIf { it.isFile }?.readLines()?.drop(1)?.toSet() ?: emptySet()

    /** The theme .cfg files, bundled first, then by name; ones whose skin wouldn't load are left out. */
    fun themes(ctx: Context): List<Theme> {
        ensureBundled(ctx)
        val bundled = bundledFiles(ctx)
        val broken = packages(ctx).flatMap { it.second.filter { l -> l.startsWith("broken ") }.map { l -> l.removePrefix("broken ") } }.toSet()
        return File(root(ctx), "themes").listFiles { f -> f.isFile && f.name.endsWith(".cfg") }.orEmpty()
            .filter { "themes/${it.name}" !in broken }
            .map { Theme(it.name.removeSuffix(".cfg"), it, "themes/${it.name}" in bundled) }
            .sortedWith(compareBy({ !it.bundled }, { it.name.lowercase() }))
    }

    /** The .wps files, for the While Playing Screen list. */
    fun skins(ctx: Context): List<File> {
        ensureBundled(ctx)
        return File(root(ctx), "wps").listFiles { f -> f.isFile && f.name.endsWith(".wps") }.orEmpty()
            .sortedBy { it.name.lowercase() }
    }

    private fun packages(ctx: Context): List<Pair<String, List<String>>> =
        File(root(ctx), PACKAGES).listFiles().orEmpty().map { it.name to it.readLines() }

    /**
     * Installs a Rockbox theme package: the .zip's ".rockbox/" tree goes into
     * [root], paths kept. Then each .wps and .sbs is loaded as Rockbox would
     * ([check], given the screen size when it's known: a status bar takes its
     * theme's .wps's, from [size]), and what fails or isn't supported is reported.
     */
    fun install(ctx: Context, uri: Uri, displayName: String, check: (File, Pair<Int, Int>?) -> List<String>?,
                size: (File) -> Pair<Int, Int>?): Report {
        ensureBundled(ctx)
        val root = root(ctx)
        val canon = root.canonicalFile
        val name = displayName.substringAfterLast('/').removeSuffix(".zip").ifEmpty { "theme" }
        val written = ArrayList<String>()
        val lines = ArrayList<String>()
        var total = 0L
        val bundled = bundledFiles(ctx)
        // Unpacked beside the tree first, so a package that fails part way leaves nothing behind.
        val stage = File(root, ".staging")
        stage.deleteRecursively()
        try {
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                ZipInputStream(input.buffered()).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        val path = e.name.replace('\\', '/')
                        val at = path.indexOf(".rockbox/")
                        if (at < 0 || e.isDirectory) continue
                        val rel = path.substring(at + ".rockbox/".length)
                        if (rel.isEmpty() || rel.startsWith(".")) continue
                        val out = File(root, rel).canonicalFile
                        // Nothing may land outside the folder (a "../" in the zip).
                        if (!out.path.startsWith(canon.path + File.separator)) throw SecurityException("Unsafe path in package: $path")
                        if (written.size >= MAX_FILES) throw IllegalStateException("Package has too many files")
                        val relCanon = out.path.removePrefix(canon.path + File.separator)
                        if (relCanon in bundled) { lines += "Skipped $relCanon: Folkbox's own copy is kept."; continue }
                        val staged = File(stage, relCanon)
                        staged.parentFile?.mkdirs()
                        staged.outputStream().use { o ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = zip.read(buf)
                                if (n < 0) break
                                total += n
                                if (total > MAX_BYTES) throw IllegalStateException("Package is over ${MAX_BYTES shr 20} MB")
                                o.write(buf, 0, n)
                            }
                        }
                        written += relCanon
                    }
                }
            } ?: throw IllegalStateException("Couldn't open the file")
            for (rel in written) {
                val out = File(root, rel)
                out.parentFile?.mkdirs()
                File(stage, rel).copyTo(out, overwrite = true)
            }
        } catch (e: Exception) {
            return Report(name, listOf(e.message ?: e.toString()), emptyList(), true)
        } finally {
            stage.deleteRecursively()
        }
        if (written.isEmpty()) return Report(name, listOf("No .rockbox folder in this package."), emptyList(), true)

        // Check each skin, and each theme's skin.
        val cfgs = written.filter { it.startsWith("themes/") && it.endsWith(".cfg") }
        fun setting(cfg: String, key: String) = File(root, cfg).readLines().map { it.trim() }
            .firstOrNull { it.startsWith("$key:") }?.substringAfter(':')?.trim()?.takeIf { it.isNotEmpty() && it != "-" }
        fun skinRel(value: String?, ext: String) = value?.let { skinFile(files(ctx), it, ext)?.relativeToOrNull(root)?.path }
        val lcdOf = HashMap<String, Pair<Int, Int>>()
        for (cfg in cfgs) {
            val sbs = skinRel(setting(cfg, "sbs"), "sbs") ?: continue
            val wps = skinRel(setting(cfg, "wps"), "wps")?.let { File(root, it) }?.takeIf { it.isFile } ?: continue
            size(wps)?.let { lcdOf[sbs] = it }
        }
        val bad = HashSet<String>()
        for (rel in written.filter { it.endsWith(".wps") || it.endsWith(".sbs") }) {
            val problems = check(File(root, rel), lcdOf[rel])
            if (problems == null) { lines += "$rel: OK"; continue }
            lines += problems.map { "$rel: $it" }
            if (problems.any { it.startsWith("Error") }) bad += rel
        }
        val themes = ArrayList<String>()
        val broken = ArrayList<String>()
        for (rel in cfgs) {
            val wps = setting(rel, "wps")
            val wpsRel = skinRel(wps, "wps")
            if (wpsRel != null && (wpsRel in bad || !File(root, wpsRel).isFile)) {
                broken += rel
                lines += "${rel.removePrefix("themes/")}: not listed, its skin ${wps} doesn't load."
            } else themes += rel.removePrefix("themes/").removeSuffix(".cfg")
        }
        File(root, PACKAGES).mkdirs()
        File(File(root, PACKAGES), name).writeText((written + broken.map { "broken $it" }).joinToString("\n"))
        return Report(name, lines, themes, themes.isEmpty() && broken.isNotEmpty())
    }

    /** The package [theme] came in and the themes it lists, as delete() would take them; null if none. */
    fun packageOf(ctx: Context, theme: Theme): Pair<String, List<String>>? {
        val rel = "themes/${theme.file.name}"
        val (name, files) = packages(ctx).firstOrNull { (_, files) -> rel in files } ?: return null
        return name to files.filter { it.startsWith("themes/") && it.endsWith(".cfg") }
            .map { it.removePrefix("themes/").removeSuffix(".cfg") }
    }

    /** Takes away the package [theme] came in (every file it brought that no other package has). */
    fun delete(ctx: Context, theme: Theme): Boolean {
        if (theme.bundled) return false
        val root = root(ctx)
        val rel = "themes/${theme.file.name}"
        val pkgs = packages(ctx)
        val mine = pkgs.firstOrNull { (_, files) -> rel in files }
        if (mine == null) return theme.file.delete()
        val others = pkgs.filter { it !== mine }.flatMap { it.second }.toSet()
        for (f in mine.second) if (!f.startsWith("broken ") && f !in others) File(root, f).delete()
        File(File(root, PACKAGES), mine.first).delete()
        // Folders the package left empty.
        root.walkBottomUp().filter { it.isDirectory && it != root && it.list()?.isEmpty() == true }.forEach { it.delete() }
        return true
    }
}
