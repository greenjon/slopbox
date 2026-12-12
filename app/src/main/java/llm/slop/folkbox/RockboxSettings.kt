/*
 * Folkbox - https://github.com/greenjon/folkbox
 * Copyright (C) 2026 greenjon and the Folkbox contributors
 *
 * Derived from Rockbox (https://www.rockbox.org/):
 *   apps/settings.c - Copyright (C) 2002 by Stuart Martin
 *   apps/settings_list.c - Copyright (C) 2007 Jonathan Gordon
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

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/*
 * Rockbox's settings, as extracted from its own source by settings-gen/
 * (apps/settings_list.c and the Settings menus in apps/menus/), plus the
 * user's values, stored as a Rockbox-format config.cfg.
 */

/** Rockbox settings_list.h flags used here. */
object RbFlags {
    const val F_T_MASK = 0x7L
    const val F_T_BOOL = 3L
    const val F_T_CUSTOM = 6L
    const val F_RGB = 0x20L
    const val F_TABLE_SETTING = 0x2000L
    const val F_ALLOW_ARBITRARY_VALS = 0x4000L
    const val F_TIME_SETTING = 0x10000L
    const val F_THEMESETTING = 0x800000L
    const val F_EQSETTING = 0x2000000L
    const val F_SOUNDSETTING = 0x4000000L
    const val F_DEPRECATED = 0x40000000L
}

class RbSetting(
    val index: Int,
    val cfg: String?,
    val flags: Long,
    val title: String,
    /** "bool", "choice", "int", "table", "sound", "custom", ... */
    val kind: String,
    val defaultInt: Int,
    /** Default as .cfg text, for custom settings. */
    val defaultText: String?,
    /** Every selectable value with Rockbox's display text, in screen order. */
    val labels: List<Pair<Int, String>>,
    /** Symbolic .cfg values; the i'th maps to value i (or table value i). */
    val cfgVals: List<String>?,
    val tableValues: List<Int>?,
) {
    val isCustom get() = kind == "custom"
    /**
     * Rockbox is_setting_quickscreenable(): a titled bool, or an int/choice
     * setting with its value table, not F_BANFROMQS. (Also what may become a
     * settings shortcut.)
     */
    val quickscreenable get() = flags and 0x80000000L == 0L && labels.isNotEmpty() &&
        kind in setOf("bool", "choice", "int", "table", "sound")
    /** Kept as text in config.cfg: custom settings and Rockbox's string settings (F_T_CHARPTR/UCHARPTR). */
    val isText get() = isCustom || (flags and RbFlags.F_T_MASK).let { it == 4L || it == 5L }
    fun has(flag: Long) = flags and flag != 0L

    fun label(value: Int): String =
        labels.firstOrNull { it.first == value }?.second ?: value.toString()

    /** Rockbox cfg_to_string(). */
    fun toCfg(value: Int): String {
        // Rockbox cfg_to_string(): colours as rrggbb.
        if (flags and RbFlags.F_RGB != 0L) return "%06x".format(value and 0xFFFFFF)
        val vals = cfgVals
        if (vals != null) {
            val i = if (tableValues != null) tableValues.indexOf(value) else value
            vals.getOrNull(i)?.let { return it }
        }
        if (flags and RbFlags.F_T_MASK == RbFlags.F_T_BOOL) return if (value != 0) "on" else "off"
        return value.toString()
    }

    /** Rockbox cfg_string_to_int(), falling back to a number. */
    fun fromCfg(text: String): Int? {
        val t = text.trim()
        // Rockbox hex_to_rgb(): six hex digits.
        if (flags and RbFlags.F_RGB != 0L) return t.takeIf { it.length == 6 }?.toIntOrNull(16)
        cfgVals?.indexOf(t)?.takeIf { it >= 0 }?.let { i ->
            return tableValues?.getOrNull(i) ?: i
        }
        if (flags and RbFlags.F_T_MASK == RbFlags.F_T_BOOL) {
            return when (t.lowercase()) { "on", "yes", "true" -> 1; "off", "no", "false" -> 0; else -> null }
        }
        return t.toIntOrNull()
    }
}

class RbMenuItem(
    val type: Int,
    val text: String,
    val setting: Int,
    val function: String?,
    val param: String?,
    val items: List<RbMenuItem>,
    /** Rockbox's dynamic-text callback for function items (e.g. "wps_context_menu_get_name"). */
    val textFn: String? = null,
) {
    companion object {
        const val MT_MENU = 0
        const val MT_SETTING = 1
        const val MT_SETTING_W_TEXT = 2
        const val MT_FUNCTION_CALL = 3
        const val MT_FUNCTION_CALL_W_PARAM = 4
    }
    val isMenu get() = type == MT_MENU
    val isSetting get() = type == MT_SETTING || type == MT_SETTING_W_TEXT
}

class RbCatalog(
    val settings: List<RbSetting>,
    val menu: RbMenuItem,
    val lang: Map<String, String>,
    val rockboxRevision: String,
    /** The Rockbox language these texts are in ([Languages]), and whether it's right-to-left. */
    val language: String = Languages.ENGLISH,
    val rtl: Boolean = false,
    /** Rockbox's <voice> text for what Folkbox speaks (Talk), English where the language has none. */
    val voiceText: Map<String, String> = emptyMap(),
) {
    val byCfg: Map<String, RbSetting> = settings.filter { it.cfg != null }.associateBy { it.cfg!! }
    fun str(id: String): String = lang[id] ?: id
    /** What Rockbox's voice says for [id]: its <voice> string, else its text. */
    fun voice(id: String): String = voiceText[id] ?: lang[id] ?: id

    companion object {
        /**
         * Rockbox's settings and menus in [language]: English, with what that
         * language's .lng changes (Rockbox lang_core_load(): strings it doesn't
         * translate stay English), from assets/langs/<language>.json.
         */
        fun load(context: Context, language: String = Languages.ENGLISH): RbCatalog {
            val json = JSONObject(context.assets.open("rockbox_settings.json").bufferedReader().readText())
            val over = language.takeIf { it != Languages.ENGLISH }?.let {
                runCatching { JSONObject(context.assets.open("langs/$it.json").bufferedReader().readText()) }.getOrNull()
            }
            val lang = HashMap<String, String>()
            for (o in listOfNotNull(json.getJSONObject("lang"), over?.optJSONObject("strings")))
                for (k in o.keys()) lang[k] = o.getString(k)
            val names = json.optJSONArray("lang_names")
            val tr = Texts(lang, names, over?.optJSONObject("labels"))
            val rockbox = json.getJSONArray("settings").objects().map { tr.parseSetting(it) }
                .map { if (it.cfg == "volume") mediaVolume(context, it) else it }
            val extra = FolkboxSettings.ALL.mapIndexed { i, x -> x.setting(rockbox.size + i, lang) }
            val settings = rockbox + extra
            val limit = rockbox.firstOrNull { it.cfg == "volume limit" }?.index ?: -1
            val menu = FolkboxSettings.addMenu(
                withoutSetting(tr.parseMenu(json.getJSONObject("menu"), settings), limit), lang, rockbox.size)
            val voice = HashMap<String, String>()
            val english = runCatching { JSONObject(context.assets.open("langs/english.json").bufferedReader().readText()) }.getOrNull()
            for (o in listOfNotNull(english?.optJSONObject("voice"), over?.optJSONObject("voice")))
                for (k in o.keys()) voice[k] = o.getString(k)
            return RbCatalog(settings, menu, lang, json.optString("rockbox_revision"),
                if (over != null) language else Languages.ENGLISH, over?.optInt("rtl") == 1, voice)
        }

        /**
         * Folkbox: Volume is Android's media volume, in its own steps (as in
         * Rockbox's Android port, RockboxPCM.java), so there is one volume.
         */
        private fun mediaVolume(context: Context, s: RbSetting): RbSetting {
            val max = context.getSystemService(AudioManager::class.java)
                .getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            return RbSetting(s.index, s.cfg, s.flags, s.title, "int", max / 2, null,
                (0..max).map { it to "$it / $max" }, null, null)
        }

        /** Folkbox drops Maximum Volume Limit: Android's media volume can't be capped. */
        private fun withoutSetting(m: RbMenuItem, setting: Int): RbMenuItem =
            if (!m.isMenu) m
            else RbMenuItem(m.type, m.text, m.setting, m.function, m.param,
                m.items.filter { it.setting != setting || !it.isSetting }.map { withoutSetting(it, setting) }, m.textFn)


        /**
         * Defaults Folkbox changes from Rockbox's (each listed in DIFFERENCES.md).
         * Status Bar: Bottom, where the mini-player is in thumb reach (Rockbox: Top).
         * Colours: cabbiev2's (wps/WPSLIST), the theme Rockbox installs as its default.
         */
        private val FOLKBOX_DEFAULTS: Map<String, Any> = mapOf(
            "statusbar" to 2,
            "foreground color" to 0xCCCCCC,
            "background color" to 0x000000,
            "line selector start color" to 0xFDE89E,
            "line selector end color" to 0xB58C00,
            "line selector text color" to 0x000000,
            // WPSLIST "list separator height..+&touchscreen: auto"
            "list separator height" to -1,
        )

        /** Texts in the catalog's language: {"lang": id} by its LANG_* name, labels from the language's own. */
        private class Texts(val lang: Map<String, String>, val names: JSONArray?, val labels: JSONObject?) {
            fun text(v: Any?): String? = when (v) {
                is JSONObject -> v.optInt("lang", -1).takeIf { it >= 0 }?.let { names?.optString(it) }?.let { lang[it] }
                    ?: v.optString("text")
                is String -> v
                else -> null
            }

            fun parseSetting(o: JSONObject): RbSetting {
                val kind = o.getString("kind")
                val sub = o.optJSONObject(kind)
                val labels = (labels?.optJSONArray(o.getInt("index").toString()) ?: o.optJSONArray("labels"))?.let { a ->
                    (0 until a.length()).map { a.getJSONArray(it).let { p -> p.getInt(0) to p.getString(1) } }
                } ?: when (kind) {
                    "bool" -> listOf(
                        0 to (text(sub?.opt("no")) ?: "Off"),
                        1 to (text(sub?.opt("yes")) ?: "On"),
                    )
                    "choice" -> sub!!.getJSONArray("options").let { a ->
                        (0 until a.length()).map { it to (text(a.get(it)) ?: it.toString()) }
                    }
                    else -> emptyList()
                }
                val cfgVals = (sub?.optString("cfg_vals")?.takeIf { it.isNotEmpty() && it != "null" }
                    ?: o.optString("cfg_vals").takeIf { it.isNotEmpty() && it != "null" })
                    ?.split(',')
                val def = FOLKBOX_DEFAULTS[o.optString("cfg")] ?: o.opt("default")
                return RbSetting(
                    index = o.getInt("index"),
                    cfg = o.optString("cfg").takeIf { !o.isNull("cfg") },
                    flags = o.getLong("flags"),
                    title = text(o.opt("title")) ?: o.optString("cfg"),
                    kind = kind,
                    defaultInt = when (def) {
                        is Boolean -> if (def) 1 else 0
                        is Int -> def
                        else -> 0
                    },
                    defaultText = o.optString("default_cfg").takeIf { o.has("default_cfg") }
                        ?: (def as? String)?.takeIf { !it.startsWith("?") && kind != "custom" },
                    labels = labels,
                    cfgVals = cfgVals,
                    tableValues = sub?.optJSONArray("values")?.let { a -> (0 until a.length()).map { a.getInt(it) } },
                )
            }

            fun parseMenu(o: JSONObject, settings: List<RbSetting>): RbMenuItem {
                val type = o.getInt("type")
                val setting = o.optInt("setting", -1)
                val text = text(o.opt("text"))
                    ?: settings.getOrNull(setting)?.title
                    ?: when (o.optString("text_fn")) {
                        "sleeptimer_getname" -> lang["LANG_SLEEP_TIMER"]
                        else -> null
                    }
                    ?: "?"
                val items = o.optJSONArray("items")?.objects()?.map { parseMenu(it, settings) } ?: emptyList()
                return RbMenuItem(
                    type = type,
                    text = text,
                    setting = setting,
                    function = o.optString("function").takeIf { o.has("function") && !o.isNull("function") },
                    param = o.optString("param").takeIf { o.has("param") },
                    items = items,
                    textFn = o.optString("text_fn").takeIf { o.has("text_fn") && !o.isNull("text_fn") },
                )
            }
        }

        private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    }
}

/** Rockbox EQ band ("eq filter N"): type 0 low shelf / 1 peak / 2 high shelf; Q, gain in tenths. */
data class EqBand(val type: Int, val cutoff: Int, val q: Int, val gain: Int) {
    /** Rockbox eq_write_to_cfg(). */
    fun toCfg() = "$cutoff, $q, $gain, ${TYPES[type]}"

    companion object {
        val TYPES = listOf("LOW_SHELF", "PEAK", "HIGH_SHELF")

        /** Rockbox eq_load_from_cfg() (new format). */
        fun parse(text: String): EqBand? {
            val p = text.split(',').map { it.trim() }
            if (p.size < 3) return null
            val type = TYPES.indexOf(p.getOrNull(3)?.uppercase()).takeIf { it >= 0 } ?: 1
            return EqBand(type, p[0].toIntOrNull() ?: return null, p[1].toIntOrNull() ?: return null,
                p[2].toIntOrNull() ?: return null)
        }
    }
}

/**
 * The user's settings: Rockbox values keyed by .cfg name, saved as
 * filesDir/config.cfg in Rockbox's format (changed settings only, like
 * Rockbox's own config.cfg), and pushed to the engine.
 */
class SettingsStore private constructor(private val context: Context, initial: RbCatalog) {
    /** Rockbox's settings and menus, in the language in use ([applyLanguage]). */
    var catalog: RbCatalog = initial
        private set
    private val ints = HashMap<String, Int>()
    private val texts = HashMap<String, String>()
    private val file = File(context.filesDir, "config.cfg")
    private val listeners = mutableListOf<() -> Unit>()

    private val audio = context.getSystemService(AudioManager::class.java)

    init {
        if (file.exists()) loadCfg(file.readText(), save = false)
        // Volume is the media volume: show changes from the volume keys too.
        context.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1) == AudioManager.STREAM_MUSIC)
                    listeners.toList().forEach { it() }
            }
        }, IntentFilter("android.media.VOLUME_CHANGED_ACTION"), Context.RECEIVER_NOT_EXPORTED)
    }

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }

    fun int(s: RbSetting): Int =
        if (s.cfg == "volume") audio.getStreamVolume(AudioManager.STREAM_MUSIC) else ints[s.cfg] ?: s.defaultInt
    fun text(s: RbSetting): String = texts[s.cfg] ?: s.defaultText ?: ""
    fun int(cfg: String): Int = catalog.byCfg[cfg]?.let { int(it) } ?: 0

    fun set(s: RbSetting, value: Int) {
        val cfg = s.cfg ?: return
        if (cfg == "volume") {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0)
            listeners.toList().forEach { it() }
            return
        }
        if (value == s.defaultInt) ints.remove(cfg) else ints[cfg] = value
        applyToEngine(s)
        changed()
    }

    fun setText(s: RbSetting, value: String) {
        val cfg = s.cfg ?: return
        if (value == s.defaultText) texts.remove(cfg) else texts[cfg] = value
        applyToEngine(s)
        changed()
        if (cfg == "lang") applyLanguage()
    }

    /** Rockbox reset_setting(): back to the default. */
    fun reset(s: RbSetting) {
        if (s.cfg == "volume") return  // the media volume has no default
        if (s.isText) setText(s, s.defaultText ?: "") else set(s, s.defaultInt)
    }

    /** Rockbox cfg_to_string(): the value as .cfg text. */
    fun cfgText(s: RbSetting): String = if (s.isText) text(s) else s.toCfg(int(s))

    fun eqBand(band: Int): EqBand {
        val s = catalog.byCfg["eq filter $band"] ?: return DEFAULT_BANDS[band]
        return EqBand.parse(text(s)) ?: DEFAULT_BANDS[band]
    }

    fun setEqBand(band: Int, value: EqBand) {
        catalog.byCfg["eq filter $band"]?.let { setText(it, value.toCfg()) }
    }

    /** Rockbox reset_settings(): everything back to defaults. */
    fun resetAll() {
        ints.clear()
        texts.clear()
        applyAllToEngine()
        changed()
    }

    fun resetEq() {
        for (b in 0 until EQ_BANDS) catalog.byCfg["eq filter $b"]?.let { texts.remove(it.cfg) }
        applyAllToEngine()
        changed()
    }

    /** Rockbox settings_write_config(): [mode] is SAVE_ALL / SAVE_CHANGED / SAVE_SOUND / SAVE_THEME / SAVE_EQ. */
    fun toCfg(mode: Int): String {
        val sb = StringBuilder()
        sb.append("# .cfg file created by Folkbox (settings from Rockbox ${catalog.rockboxRevision})\r\n\r\n")
        for (s in catalog.settings) {
            val cfg = s.cfg ?: continue
            if (s.has(RbFlags.F_DEPRECATED) || cfg in MEDIA_VOLUME) continue
            when (mode) {
                SAVE_CHANGED -> if (cfg !in ints && cfg !in texts) continue
                SAVE_SOUND -> if (!s.has(RbFlags.F_SOUNDSETTING)) continue
                SAVE_THEME -> if (!s.has(RbFlags.F_THEMESETTING)) continue
                SAVE_EQ -> if (!s.has(RbFlags.F_EQSETTING)) continue
            }
            val value = if (s.isText) text(s) else s.toCfg(int(s))
            if (value.isEmpty()) continue
            sb.append(cfg).append(": ").append(value).append("\r\n")
        }
        return sb.toString()
    }

    /** Rockbox settings_load_config(): unknown names are ignored. Returns how many were applied. */
    fun loadCfg(text: String, save: Boolean = true): Int {
        var n = 0
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val colon = line.indexOf(':').takeIf { it > 0 } ?: continue
            // .cfg files saved under the app's earlier names call our own settings "slopbox ..." or "sockhop ...".
            val name = line.substring(0, colon).trim().let { n ->
                LEGACY_PREFIXES.firstOrNull { n.startsWith(it) }?.let { "folkbox " + n.substring(it.length) } ?: n
            }
            val value = line.substring(colon + 1).trim()
            val s = catalog.byCfg[name] ?: continue
            if (name in MEDIA_VOLUME) continue
            if (s.isText) {
                if (value == s.defaultText) texts.remove(name) else texts[name] = value
            } else {
                val v = s.fromCfg(value) ?: continue
                if (v == s.defaultInt) ints.remove(name) else ints[name] = v
            }
            n++
        }
        // Old-style EQ band names map onto the new "eq filter N".
        OLD_EQ_NAMES.forEachIndexed { band, old ->
            texts.remove(old)?.let { v ->
                EqBand.parse("$v, ${EqBand.TYPES[if (band == 0) 0 else if (band == 9) 2 else 1]}")
                    ?.let { texts["eq filter $band"] = it.toCfg() }
            }
        }
        if (save) {
            applyAllToEngine()
            changed()
            applyLanguage()
        }
        return n
    }

    /**
     * Rockbox settings_apply() loading "lang": switch the catalog to the
     * language now chosen (or the phone's, when none is). Screens that kept
     * the old catalog see it on their next start; MainActivity restarts them.
     */
    fun applyLanguage() {
        val l = Languages.effective(context, texts["lang"] ?: "")
        if (l != catalog.language) {
            SlopText.use(context, l)
            catalog = RbCatalog.load(context, l)
            listeners.toList().forEach { it() }
        }
    }

    private fun changed() {
        try {
            file.writeText(toCfg(SAVE_CHANGED))
        } catch (e: Exception) {
            Log.w("Folkbox", "can't save config.cfg", e)
        }
        listeners.toList().forEach { it() }
    }

    // ---- Engine ----------------------------------------------------------------

    /** Is this setting wired to anything in Folkbox yet? */
    fun isLive(s: RbSetting): Boolean =
        s.cfg in ENGINE_IDS || s.cfg in PLAYER_SETTINGS || s.cfg?.startsWith("eq filter ") == true ||
            s.cfg in VOICE_SETTINGS

    fun applyAllToEngine() {
        Engine.prepare(context)
        catalog.byCfg["default codepage"]?.let { Engine.setCodepage(int(it)) }
        for (s in catalog.settings) applyToEngine(s)
    }

    private fun applyToEngine(s: RbSetting) {
        val cfg = s.cfg ?: return
        if (cfg == "default codepage") { Engine.prepare(context); Engine.setCodepage(int(s)); return }
        ENGINE_IDS[cfg]?.let { id ->
            // Rockbox's software volume stays at 0 dB; Android's media volume is the volume.
            if (cfg in MEDIA_VOLUME) { Engine.setSetting(id, 0); return }
            val v = if (s.isCustom) text(s).trim().toIntOrNull() ?: 0 else int(s)
            Engine.setSetting(id, v)
            return
        }
        if (cfg.startsWith("eq filter ")) {
            val band = cfg.removePrefix("eq filter ").toIntOrNull() ?: return
            val b = eqBand(band)
            Engine.setEqBand(band, b.type, b.cutoff, b.q, b.gain)
        }
    }

    companion object {
        const val SAVE_CHANGED = 0
        const val SAVE_ALL = 1
        const val SAVE_THEME = 2
        const val SAVE_SOUND = 3
        const val SAVE_EQ = 100
        const val EQ_BANDS = 10

        /** Rockbox eq_defaults. */
        val DEFAULT_BANDS = listOf(
            EqBand(0, 32, 7, 0), EqBand(1, 64, 10, 0), EqBand(1, 125, 10, 0), EqBand(1, 250, 10, 0),
            EqBand(1, 500, 10, 0), EqBand(1, 1000, 10, 0), EqBand(1, 2000, 10, 0), EqBand(1, 4000, 10, 0),
            EqBand(1, 8000, 10, 0), EqBand(2, 16000, 7, 0),
        )
        private val LEGACY_PREFIXES = listOf("slopbox ", "sockhop ")
        private val OLD_EQ_NAMES = listOf("eq low shelf filter") +
            (1..8).map { "eq peak filter $it" } + "eq high shelf filter"

        /** Rockbox settings that Android's media volume replaces: not saved, loaded or sent to the engine. */
        val MEDIA_VOLUME = setOf("volume", "volume limit")

        /** .cfg name -> engine/sb_settings.h id. Keep in step with enum sb_setting_id. */
        val ENGINE_IDS = listOf(
            "volume", "volume limit", "bass", "treble", "balance", "channels", "stereo_width",
            "crossfeed", "crossfeed direct gain", "crossfeed cross gain", "crossfeed hf attenuation",
            "crossfeed hf cutoff", "eq enabled", "eq precut", "dithering enabled", "surround enabled",
            "surround balance", "surround_fx1", "surround_fx2", "side only", "surround mix", "pbe",
            "pbe precut", "afr enabled", "timestretch enabled", "compressor threshold",
            "compressor makeup gain", "compressor ratio", "compressor knee", "compressor attack time",
            "compressor release time", "replaygain type", "replaygain noclip", "replaygain preamp",
            "crossfade", "crossfade fade in delay", "crossfade fade in duration",
            "crossfade fade out delay", "crossfade fade out duration", "crossfade fade out mode",
        ).withIndex().associate { (i, name) -> name to i }

        /**
         * Voice settings Folkbox acts on: Say File Type (through TalkBack), Voice
         * Menus (the "talk" shortcut), Announce Battery Level and Voice Prompt
         * Volume (Talk, Android's text-to-speech).
         */
        val VOICE_SETTINGS = setOf("talk filetype", "talk menu", "Announce Battery Level", "talk mixer level")

        /** Playback Settings that SlopPlayer acts on. */
        val PLAYER_SETTINGS = setOf(
            "shuffle", "repeat", "play selected", "volume fade", "skip length",
            "prevent track skip", "rewind across tracks", "rewind duration on pause",
            "single mode", "party mode", "beep", "folder navigation", "constrain next folder",
            "resume rewind", "play log", "album art", "scan min step", "seek acceleration",
            "autoresume enable", "autoresume next track", "start in screen",
            "idle poweroff", "sleeptimer duration", "sleeptimer on startup",
            "keypress restarts sleeptimer", "show shutdown message",
            "autocreate bookmarks", "autoupdate bookmarks", "autoload bookmarks",
            "use most-recent-bookmarks", "cuesheet support",
            "sort playlists", "playlist viewer icons", "playlist viewer indices",
            "playlist viewer track display", "recursive directory insert",
            "warn when erasing dynamic playlist", "keep current track when replacing playlist",
            "show shuffled adding options", "show queue options",
            "context_wps", "Semitone pitch change", "Timestretch mode",
            "start directory", "playlist catalog directory", "gather runtime data",
            "qs top", "qs left", "qs right", "qs bottom", "shortcuts instead of quickscreen",
            "autoresume next track paths", "default codepage", "tagcache_autoupdate", "max files in dir", "max files in playlist", "root menu order", "sort case", "sort dirs", "sort files", "sort interpret number", "show files",
            "show filename exts", "follow playlist", "show path in browser", "keep directory", "show icons", "statusbar",
            "foreground color", "background color", "line selector start color", "line selector end color",
            "line selector text color", "list separator color", "list separator height", "selector type",
            "scrollbar", "scrollbar width",
            FolkboxSettings.SWIPE_TRACKS, FolkboxSettings.SWIPE_PLAYLIST, FolkboxSettings.DOUBLE_TAP,
            FolkboxSettings.LONG_PRESS, FolkboxSettings.EDGE_VOLUME, FolkboxSettings.HAPTICS,
            FolkboxSettings.ART_ACCENT, "wps", FolkboxSettings.FLAT, FolkboxSettings.TEXT_SIZE, FolkboxSettings.BOTTOM_NAV,
            FolkboxSettings.WHEEL, FolkboxSettings.WHEEL_SIDE, FolkboxSettings.WHEEL_SENSITIVITY, "list wraparound",
            FolkboxSettings.RATER_SKIP_RATED, FolkboxSettings.RATER_NEXT,
            FolkboxSettings.MIN_STARS, FolkboxSettings.PLAY_UNRATED, FolkboxSettings.HEADSET_MULTI_PRESS,
        )

        @Volatile private var instance: SettingsStore? = null

        fun get(context: Context): SettingsStore = instance ?: synchronized(this) {
            instance ?: context.applicationContext.let { app ->
                // The language comes first: config.cfg is read with the catalog it picks.
                val lang = File(app.filesDir, "config.cfg").takeIf { it.exists() }?.readLines()
                    ?.firstOrNull { it.trimStart().startsWith("lang:") }?.substringAfter(':')?.trim() ?: ""
                val language = Languages.effective(app, lang)
                SlopText.use(app, language)
                SettingsStore(app, RbCatalog.load(app, language))
            }.also { instance = it; it.applyAllToEngine() }
        }
    }
}

/**
 * Settings Folkbox has and Rockbox doesn't, in Theme Settings › Folkbox
 * (and the rating filter and Headset Multi-Press Time, at the end of Playback Settings).
 * They live in config.cfg under "folkbox ..." names, which Rockbox ignores.
 */
object FolkboxSettings {
    /** [title] is a string resource, resolved when the settings are loaded (the language can change). */
    sealed class Extra(val cfg: String, @androidx.annotation.StringRes val title: Int) { abstract fun setting(index: Int, lang: Map<String, String>): RbSetting }
    class Bool(cfg: String, title: Int, val default: Boolean) : Extra(cfg, title) {
        // Rockbox's own Off and On (OFFON_SETTING), in the language in use.
        override fun setting(index: Int, lang: Map<String, String>) = RbSetting(index, cfg, RbFlags.F_T_BOOL, tr(title), "bool",
            if (default) 1 else 0, null, listOf(0 to (lang["LANG_OFF"] ?: tr(R.string.settings_off)),
                1 to (lang["LANG_ON"] ?: tr(R.string.settings_on))), listOf("off", "on"), null)
    }
    /** A choice: [labels] (string resources) shown, [cfgVals] written to config.cfg. */
    class Choice(cfg: String, title: Int, val labels: List<Int>, val cfgVals: List<String>, val default: Int) : Extra(cfg, title) {
        override fun setting(index: Int, lang: Map<String, String>) = RbSetting(index, cfg, 1L, tr(title), "choice", default,
            null, labels.mapIndexed { i, l -> i to tr(l) }, cfgVals, null)
    }
    /** A time in milliseconds from [millis]; 0 is Off. */
    class Millis(cfg: String, title: Int, val millis: List<Int>, val default: Int) : Extra(cfg, title) {
        override fun setting(index: Int, lang: Map<String, String>) = RbSetting(index, cfg, 1L, tr(title), "choice", default,
            null, millis.mapIndexed { i, ms -> i to if (ms == 0) (lang["LANG_OFF"] ?: tr(R.string.settings_off)) else tr(R.string.settings_ms, ms) },
            millis.map { if (it == 0) "off" else it.toString() }, null)
    }

    const val SWIPE_TRACKS = "folkbox swipe tracks"
    const val SWIPE_PLAYLIST = "folkbox swipe playlist"
    const val DOUBLE_TAP = "folkbox double tap play"
    const val LONG_PRESS = "folkbox long press menu"
    const val EDGE_VOLUME = "folkbox edge volume"
    const val HAPTICS = "folkbox haptics"
    const val ART_ACCENT = "folkbox art colours"
    const val FLAT = "folkbox flat style"
    const val TEXT_SIZE = "folkbox text size"
    const val BOTTOM_NAV = "folkbox navigation at bottom"
    const val WHEEL = "folkbox click wheel"
    const val WHEEL_SIDE = "folkbox wheel side"
    const val WHEEL_SENSITIVITY = "folkbox wheel sensitivity"
    const val RATER_SKIP_RATED = "folkbox rater skip rated"
    const val RATER_NEXT = "folkbox rater next after rating"
    const val MIN_STARS = "folkbox minimum stars"
    const val PLAY_UNRATED = "folkbox play unrated"
    const val HEADSET_MULTI_PRESS = "folkbox headset multi-press time"

    val ALL: List<Extra> = listOf(
        Bool(SWIPE_TRACKS, R.string.settings_swipe_tracks, true),
        Bool(SWIPE_PLAYLIST, R.string.settings_swipe_playlist, true),
        Bool(DOUBLE_TAP, R.string.settings_double_tap, true),
        Bool(LONG_PRESS, R.string.settings_long_press, true),
        Bool(EDGE_VOLUME, R.string.settings_edge_volume, true),
        Bool(HAPTICS, R.string.settings_haptics, true),
        Bool(ART_ACCENT, R.string.settings_art_accent, false),
        Bool(FLAT, R.string.settings_flat, false),
        Choice(TEXT_SIZE, R.string.settings_text_size,
            listOf(R.string.settings_size_small, R.string.settings_size_normal, R.string.settings_size_large, R.string.settings_size_huge), listOf("small", "normal", "large", "huge"), 1),
        Bool(BOTTOM_NAV, R.string.settings_bottom_nav, false),
        // The click wheel (ui/ClickWheel.kt); sensitivity indexes WheelMotion.STEP_DEGREES.
        Bool(WHEEL, R.string.settings_click_wheel, false),
        Choice(WHEEL_SIDE, R.string.settings_wheel_side,
            listOf(R.string.settings_side_right, R.string.settings_side_left, R.string.settings_side_none), listOf("right", "left", "none"), 0),
        Choice(WHEEL_SENSITIVITY, R.string.settings_wheel_sensitivity,
            listOf(R.string.settings_sens_low, R.string.settings_sens_normal, R.string.settings_sens_high), listOf("low", "normal", "high"), 1),
        // The Rater While Playing Screen's two settings (also in its context menu).
        Bool(RATER_SKIP_RATED, R.string.settings_rater_skip_rated, true),
        Bool(RATER_NEXT, R.string.settings_rater_next, true),
        // In Playback Settings, not the Folkbox menu (see [PLAYBACK]).
        Choice(MIN_STARS, R.string.settings_min_stars,
            listOf(R.string.settings_off, R.string.settings_stars_1, R.string.settings_stars_2, R.string.settings_stars_3, R.string.settings_stars_4, R.string.settings_stars_5),
            listOf("off", "1", "2", "3", "4", "5"), 0),
        Bool(PLAY_UNRATED, R.string.settings_play_unrated, true),
        Millis(HEADSET_MULTI_PRESS, R.string.settings_headset_multi_press, HeadsetButton.WINDOWS_MS, HeadsetButton.DEFAULT_INDEX),
    )

    /** Text Size as a scale for type and line heights. */
    val TEXT_SCALES = listOf(0.85f, 1f, 1.2f, 1.45f)
    /** How many of [ALL] are Now Playing gestures (the rest sit directly in the Folkbox menu). */
    private const val GESTURES = 5
    /** The last [PLAYBACK] of [ALL] go at the end of Playback Settings. */
    private const val PLAYBACK = 3

    /** Theme Settings gets a Folkbox menu holding a Now Playing Gestures menu; Playback Settings gets the rating filter and Headset Multi-Press Time. */
    fun addMenu(root: RbMenuItem, lang: Map<String, String>, first: Int): RbMenuItem {
        val theme = lang["LANG_THEME_MENU"] ?: "Theme Settings"
        fun item(i: Int) = RbMenuItem(RbMenuItem.MT_SETTING, tr(ALL[i].title), first + i, null, null, emptyList())
        val gestures = RbMenuItem(RbMenuItem.MT_MENU, tr(R.string.settings_now_playing_gestures), -1, null, null,
            (0 until GESTURES).map(::item))
        val folkbox = RbMenuItem(RbMenuItem.MT_MENU, "Folkbox", -1, null, null,
            listOf(gestures) + (GESTURES until ALL.size - PLAYBACK).map(::item))
        val playback = lang["LANG_PLAYBACK"] ?: "Playback Settings"
        val playbackItems = (ALL.size - PLAYBACK until ALL.size).map(::item)
        return RbMenuItem(root.type, root.text, root.setting, root.function, root.param,
            root.items.map { m ->
                if (m.isMenu && m.text == theme) RbMenuItem(m.type, m.text, m.setting, m.function, m.param, m.items + folkbox, m.textFn)
                else if (m.isMenu && m.text == playback) RbMenuItem(m.type, m.text, m.setting, m.function, m.param, m.items + playbackItems, m.textFn)
                else m
            }, root.textFn)
    }
}
