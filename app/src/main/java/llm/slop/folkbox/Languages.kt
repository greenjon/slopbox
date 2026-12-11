/*
 * Folkbox - https://github.com/greenjon/folkbox
 * Copyright (C) 2026 greenjon and the Folkbox contributors
 *
 * Derived from Rockbox (https://www.rockbox.org/):
 *   apps/language.c, utils/rbutilqt/rbutil.ini [languages]
 * and the other Rockbox contributors (third_party/rockbox/docs/CREDITS).
 *
 * This program is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by the Free
 * Software Foundation; either version 2 of the License, or (at your option)
 * any later version.
 *
 * SPDX-License-Identifier: GPL-2.0-or-later
 */
package llm.slop.folkbox

import android.content.Context
import org.json.JSONArray
import java.util.Locale

/**
 * Rockbox's languages, as built from apps/lang (assets/langs, made by
 * settings-gen/gen_langs.py). The "lang" setting holds a .lng path as in
 * Rockbox ("/.rockbox/langs/deutsch.lng"); empty is Rockbox's built-in
 * English, which Folkbox reads as "the phone's language, if Rockbox has it".
 */
object Languages {
    /** One language: its Rockbox file name, Rockbox Utility's locale and native name. */
    data class Lang(val file: String, val locale: String, val name: String)

    const val ENGLISH = "english"
    private const val DIR = "/.rockbox/langs/"

    @Volatile private var cache: List<Lang>? = null

    fun all(context: Context): List<Lang> = cache ?: run {
        val a = JSONArray(context.assets.open("langs/index.json").bufferedReader().readText())
        (0 until a.length()).map { a.getJSONObject(it) }
            .map { Lang(it.getString("file"), it.getString("locale"), it.getString("name")) }
            .sortedBy { it.file }
            .also { cache = it }
    }

    /** The "lang" setting's value for a language file. */
    fun cfgValue(file: String) = "$DIR$file.lng"

    /** The language file a "lang" value names, or null when it's empty. */
    fun fileOf(cfg: String): String? =
        cfg.trim().substringAfterLast('/').removeSuffix(".lng").takeIf { it.isNotEmpty() }

    /** The language in use for a "lang" value: the one named, else the phone's, else English. */
    fun effective(context: Context, cfg: String): String {
        val known = all(context).map { it.file }.toSet()
        return fileOf(cfg)?.takeIf { it in known } ?: system(context) ?: ENGLISH
    }

    /**
     * The phone's language as a Rockbox language, matched on Rockbox Utility's
     * locales: language and region first (pt_BR, zh_TW), then the language.
     */
    fun system(context: Context, locale: Locale = Locale.getDefault()): String? = match(all(context), locale)

    internal fun match(all: List<Lang>, locale: Locale): String? {
        val lang = when (val l = locale.language) {
            "iw" -> "he"; "in" -> "id"; "no" -> "nb"
            else -> l
        }
        val region = when {
            lang == "zh" && (locale.script == "Hant" || locale.country in setOf("TW", "HK", "MO")) -> "TW"
            lang == "zh" -> "CN"
            else -> locale.country
        }
        return all.firstOrNull { it.locale == "${lang}_$region" }?.file
            ?: all.firstOrNull { it.locale == lang }?.file
    }
}

/**
 * Folkbox's own text (res/values/strings*.xml), in the language Folkbox is
 * showing Rockbox's strings in, not necessarily the phone's: the resources
 * are looked up with that language's locale. A language without Folkbox
 * translations falls back to English, as Rockbox's strings do.
 */
object SlopText {
    @Volatile private var res: android.content.res.Resources? = null
    @Volatile private var app: Context? = null

    /** Called when the catalog's language is set (SettingsStore). */
    fun use(context: Context, language: String) {
        val app = context.applicationContext.also { this.app = it }
        val tag = Languages.all(app).firstOrNull { it.file == language }?.locale?.replace('_', '-')
            ?.takeIf { it.isNotEmpty() } ?: "en"
        val conf = android.content.res.Configuration(app.resources.configuration)
        conf.setLocale(Locale.forLanguageTag(tag))
        res = app.createConfigurationContext(conf).resources
    }

    fun str(@androidx.annotation.StringRes id: Int, vararg args: Any): String {
        val r = res ?: app?.resources ?: error("SlopText used before SettingsStore")
        return if (args.isEmpty()) r.getString(id) else r.getString(id, *args)
    }

    fun plural(@androidx.annotation.PluralsRes id: Int, n: Int, vararg args: Any): String {
        val r = res ?: app?.resources ?: error("SlopText used before SettingsStore")
        return r.getQuantityString(id, n, *(if (args.isEmpty()) arrayOf<Any>(n) else args))
    }
}

/** Folkbox's own text in the language in use: [SlopText.str]. */
fun tr(@androidx.annotation.StringRes id: Int, vararg args: Any): String = SlopText.str(id, *args)

/** A Rockbox menu path ("Database › Update Now") in the language in use, for Folkbox's messages that point to it. */
fun menuPath(cat: RbCatalog, vararg ids: String): String = ids.joinToString(" › ") { cat.str(it) }
