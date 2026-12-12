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

import java.util.Calendar

/** What Rockbox's struct mp3entry gives a skin about one track. */
data class SkinTrack(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val albumArtist: String = "",
    val composer: String = "",
    val grouping: String = "",
    val genre: String = "",
    val year: String = "",
    val trackNo: String = "",
    val discNo: String = "",
    val comment: String = "",
    /** A path as Rockbox would show it ("/Music/Artist/Album/01 Song.flac"). */
    val path: String = "",
    val lengthMs: Long = 0,
    val codec: String = "",
    val bitrate: Int = 0,
    val frequency: Long = 0,
    val sizeBytes: Long = 0,
    val playcount: Int = 0,
    /** Rockbox's 0..10. */
    val rating: Int = 0,
)

/** Everything a skin's tags read, snapshotted for one frame (Rockbox's globals). */
data class SkinState(
    val track: SkinTrack? = null,
    val next: SkinTrack? = null,
    val elapsedMs: Long = 0,
    /** Rockbox's playback status: 0 stopped, 1 playing, 2 paused (current_playmode()). */
    val status: Int = 0,
    /** 1-based, as playlist_get_display_index(). */
    val position: Int = 0,
    val count: Int = 0,
    val shuffle: Boolean = false,
    /** Rockbox's repeat setting: 0 off, 1 all, 2 one, 3 shuffle, 4 A-B. */
    val repeat: Int = 0,
    val volume: Int = 0,
    val volumeMax: Int = 1,
    /** When the volume last changed (ms, System.currentTimeMillis()), or 0. */
    val volumeChangedAt: Long = 0,
    /** 0..100, or -1 when unknown. */
    val battery: Int = -1,
    val charging: Boolean = false,
    val plugged: Boolean = false,
    val hasArt: Boolean = false,
    val pitchPercent: Int = 100,
    val speedPercent: Int = 100,
    val sleepTimerMs: Long = 0,
    val playlistName: String = "",
    val clock24: Boolean = true,
    /** Rockbox's current activity (%cs): enum current_activity in apps/misc.h. */
    val activity: Int = 2,
    /** The screen's title, for a status bar's %Lt. */
    val listTitle: String = "",
    /** Its icon (%Li): Rockbox's enum themable_icons, -1 for none. */
    val titleIcon: Int = -1,
    /** The quick screen's items for %QT %Qt ... : name to value, keyed T, R, B and L. */
    val quick: Map<Char, Pair<String, String>> = emptyMap(),
    /** The list's selected item, for %LT %LI %LN outside an item (null: no themed list). */
    val listItem: ListItem? = null,
    val now: Long = System.currentTimeMillis(),
)

/** The list item a %Lb item viewport is being drawn for (list-skinned.c): 0-based number, row, column. */
data class ListItem(val text: String, val icon: Int, val number: Int, val selected: Boolean, val row: Int, val column: Int)

/** A tag's value: its text (null when it has none) and, for conditionals, the option it picks (1-based), or -1. */
class TokenValue(val text: String?, val intval: Int)

/**
 * Rockbox get_token_value() (apps/gui/skin_engine/skin_tokens.c) over a
 * [SkinState]. [settingText] and [settingInt] answer %St.
 */
class SkinTokens(
    private val skin: Skin,
    private val str: (String) -> String,
    private val settingValue: (String, Int?) -> TokenValue?,
    private val rtl: Boolean,
) {
    var state = SkinState()
    /** The item being drawn by a %Lb viewport, or null outside one. */
    var item: ListItem? = null
    /** The %Tl regions' last press, and the touch lock (%mh's "t"). */
    var lastTouch = 0L
    var touchLocked = false
    /** When each labelled %T region was last pressed. */
    val lastPress = HashMap<String, Long>()

    /** Skin variables (%vs, %vg, %vl): value and when it last changed. */
    private class Var(var value: Int = 1, var changed: Long = -1)
    private val vars = HashMap<String, Var>()

    /** %vs(name, set|inc|dec|touch, n[, max]): skin_render.c's SKIN_TOKEN_VAR_SET. */
    fun setVar(n: Node) {
        val p = n.params
        val v = vars.getOrPut(p.getOrNull(0)?.str ?: return) { Var() }
        val op = p.getOrNull(1)?.str?.lowercase()
        var nv = p.getOrNull(2)?.takeIf { !it.isDefault }?.num ?: 0
        val max = p.getOrNull(3)?.num ?: 0
        if (op == "set") v.value = nv
        else {
            if (op == "dec") nv = -nv else if (op == "touch") nv = 0
            v.value += nv
            if (max != 0) { if (v.value > max) v.value = 1 else if (v.value < 1) v.value = max }
        }
        if (v.value < 1) v.value = 1
        v.changed = state.now
    }

    private fun num(text: String?, n: Int, limit: Int?) = TokenValue(text, if (limit != null) n else -1)

    /** get_token_value() for the tag [n], with [limit] the options a conditional has (or null). */
    fun value(n: Node, limit: Int? = null): TokenValue {
        val t = n.tag ?: return TokenValue(null, -1)
        val s = state
        val next = t.length >= 2 && (t[0] == 'I' || t[0] == 'F' || t == "Pt" || t == "D")
        val id3 = if (next) s.next else s.track
        val lim = limit ?: TOKEN_VALUE_ONLY
        when (t) {
            "if" -> return TokenValue(logicalIf(skin.data[n] as? LogicalIf ?: return TokenValue(null, -1)), -1)
            "and", "or" -> {
                var trueCount = 0
                for (p in n.params) {
                    val e = p.code?.firstOrNull() ?: return TokenValue(null, -1)
                    val v = value(e, limit)
                    if (!v.text.isNullOrEmpty()) trueCount++ else if (t == "and") return TokenValue(null, -1)
                }
                return TokenValue(if (trueCount > 0) "true" else null, -1)
            }
            "ss" -> {
                val e = n.params.getOrNull(2)?.code?.firstOrNull() ?: return TokenValue(null, -1)
                val v = value(e, limit).text ?: return TokenValue(null, -1)
                val cps = v.codePoints().toArray()
                val start = n.params[0].num
                val len = n.params[1].num
                if (cps.size < start) return TokenValue(null, -1)
                val s0 = if (start < 0) (start + cps.size).coerceAtLeast(0) else start
                val e0 = if (len < 0 || start + len > cps.size) cps.size else s0 + len
                val out = String(cps, s0, (e0 - s0).coerceAtLeast(0))
                val expect = n.params.getOrNull(3)?.str?.contains('n') == true
                val iv = if (expect && limit != null && out.firstOrNull()?.isDigit() == true)
                    (out.takeWhile { it.isDigit() }.toIntOrNull() ?: 0) + 1 else -1
                return TokenValue(out, iv)
            }
            "Sx" -> return TokenValue(skin.data[n] as? String, -1)
            "Sr" -> return TokenValue(if (rtl) "r" else null, -1)
            "St" -> return settingValue(n.params.firstOrNull()?.str ?: "", limit) ?: TokenValue(null, -1)
            "pe" -> return num(s.count.toString(), s.count, limit)
            "pp" -> return num(s.position.toString(), s.position, limit)
            "pn" -> return TokenValue(s.playlistName, -1)
            "tp", "Rp", "tt", "tm", "ts", "tf", "tr", "Ti", "Tn", "ty", "tz" -> return TokenValue(null, -1)
            "ps" -> return TokenValue(if (s.shuffle) "s" else null, -1)
            "pv" -> {
                val v = s.volume
                val text = v.toString()
                if (limit == null) return TokenValue(text, -1)
                val iv = when {
                    lim == TOKEN_VALUE_ONLY -> v
                    v <= 0 -> 1
                    v >= s.volumeMax -> lim
                    else -> ((lim - 3) * (v - 1) / (s.volumeMax - 1).coerceAtLeast(1) + 2).coerceIn(2, (lim - 1).coerceAtLeast(2))
                }
                return TokenValue(text, iv)
            }
            "C" -> return TokenValue(if (skin.albumArt != null && s.hasArt) "C" else null, -1)
            "bl" -> {
                val l = s.battery
                var iv = -1
                if (limit != null) {
                    iv = if (lim == TOKEN_VALUE_ONLY) l else {
                        val m = maxOf(lim, 3)
                        if (l > -1) (m - 2) * l / 100 + 2 else 1
                    }
                }
                return TokenValue(if (l > -1) l.toString() else "?", iv)
            }
            "bv" -> return TokenValue("?", -1)
            "bt" -> return TokenValue("?h ?m", -1)
            "bp" -> return TokenValue(if (s.plugged) "p" else null, -1)
            "bc" -> return TokenValue(if (s.charging) "c" else null, -1)
            "bu" -> return TokenValue(null, -1)
            "bs" -> return TokenValue(if (s.sleepTimerMs > 0) time(s.sleepTimerMs) else null, -1)
            "mp" -> {
                val r = when (s.status) { 0 -> 1; 1 -> 2; else -> s.status + 1 }
                return TokenValue((r - 1).toString(), if (limit != null) r else -1)
            }
            "mm" -> return TokenValue(s.repeat.toString(), if (limit != null) s.repeat + 1 else -1)
            "cc" -> return TokenValue("c", -1)
            "mh" -> return TokenValue(if (touchLocked) "t" else null, -1)
            "mr", "lh" -> return TokenValue(null, -1)
            "mv" -> {
                val ms = (n.params.firstOrNull()?.num ?: 10) * 100L
                return TokenValue(if (s.volumeChangedAt > 0 && s.now - s.volumeChangedAt < ms) "v" else null, -1)
            }
            "Tl" -> {
                val ms = (n.params.lastOrNull { it.kind == Param.DECIMAL || it.kind == Param.INTEGER }?.num ?: 10) * 100L
                val label = n.params.firstOrNull { it.kind == Param.STRING }?.str
                val at = if (label != null) lastPress[label] ?: 0L else lastTouch
                return TokenValue(if (at > 0 && s.now - at < ms) "t" else null, -1)
            }
            "vg" -> {
                val v = vars.getOrPut(n.params.firstOrNull()?.str ?: "") { Var() }
                return TokenValue(v.value.toString(), if (limit != null) v.value else -1)
            }
            "vl" -> {
                val v = vars.getOrPut(n.params.firstOrNull()?.str ?: "") { Var() }
                val ms = (n.params.getOrNull(1)?.num ?: 10) * 100L
                return TokenValue(if (v.changed >= 0 && s.now - v.changed < ms) "t" else null, -1)
            }
            "Tp" -> return TokenValue("t", -1)
            "pS", "pE" -> {
                val tr = s.track ?: return TokenValue(null, -1)
                val ms = (n.params.firstOrNull()?.num ?: 10) * 100L
                return if (t == "pS") TokenValue(if (s.elapsedMs < ms) "starting" else null, -1)
                else TokenValue(if (tr.lengthMs - s.elapsedMs < ms) "ending" else null, -1)
            }
            "cs" -> return num(s.activity.toString(), s.activity, limit)
            "Lt" -> return TokenValue(s.listTitle.ifEmpty { null }, -1)
            // get_qs_token_value(): the setting's name (%QT) or value (%Qt); "ERR" with none.
            "QT", "Qt", "QR", "Qr", "QB", "Qb", "QL", "Ql" -> {
                val q = s.quick[t[1].uppercaseChar()] ?: ("ERR" to "ERR")
                return TokenValue(if (t[1].isUpperCase()) q.first else q.second, -1)
            }
            // sb_set_title_text(): Icon_NOICON (-1) at 1, so the icon + 2.
            "Li" -> return num((s.titleIcon + 2).toString(), s.titleIcon + 2, limit)
            // The item's own text and icon (outside an item, the selected one's, as skinlist_draw()
            // leaves it); Folkbox's lists don't give a line its neighbours'.
            "LT", "LI" -> {
                val it = (item ?: s.listItem)?.takeIf { (skin.data[n] as? ListItemRef)?.offset ?: 0 == 0 }
                    ?: return TokenValue(null, -1)
                return if (t == "LT") TokenValue(it.text, -1) else num(it.icon.toString(), it.icon, limit)
            }
            "LN" -> return (item ?: s.listItem)?.let { num((it.number + 1).toString(), it.number + 1, limit) } ?: TokenValue(null, -1)
            // Outside an item Rockbox's row and column are -1: %LR and %LC give 0.
            "LR" -> return (item?.row ?: -1).let { num((it + 1).toString(), it + 1, limit) }
            "LC" -> return (item?.column ?: -1).let { num((it + 1).toString(), it + 1, limit) }
            "Lc" -> return TokenValue(if (item?.selected == true) "s" else null, -1)
            "xf" -> return num("0", 0, limit)
            "rg" -> return TokenValue(null, -1)
            "Sp", "Ss" -> {
                val pc = if (t == "Sp") s.pitchPercent else s.speedPercent
                return TokenValue("$pc.0", -1)
            }
        }
        if (t.length == 2 && t[0] == 'c') return rtc(t, limit)
        if (t == "d" || t == "D") return directory(n)
        // The next track's tags are the current track's in capitals (%Ia, %Fn, %Pt).
        val key = if (next) t[0].lowercaseChar() + t.substring(1) else t
        return id3Token(key, id3, limit)
    }

    private fun id3Token(key: String, id3: SkinTrack?, limit: Int?): TokenValue {
        val s = state
        if (id3 == null) {
            return when (key) {
                "ff", "fk", "fs", "rp", "rr", "ra" -> TokenValue("0", if (limit != null) 0 else -1)
                else -> TokenValue(null, -1)
            }
        }
        val length = id3.lengthMs
        val elapsed = if (id3 === s.track) s.elapsedMs else 0L
        fun nz(v: String) = v.ifEmpty { null }
        return when (key) {
            "ia" -> TokenValue(nz(id3.artist), -1)
            "ic" -> TokenValue(nz(id3.composer), -1)
            "id" -> TokenValue(nz(id3.album), -1)
            "iA" -> TokenValue(nz(id3.albumArtist), -1)
            "iG" -> TokenValue(nz(id3.grouping), -1)
            "ig" -> TokenValue(nz(id3.genre), -1)
            "iC" -> TokenValue(nz(id3.comment), -1)
            "ik" -> TokenValue(nz(id3.discNo), -1)
            "in" -> TokenValue(nz(id3.trackNo), -1)
            "it" -> TokenValue(nz(id3.title), -1)
            "iv" -> TokenValue(null, -1)
            "iy" -> TokenValue(nz(id3.year), -1)
            "fb" -> TokenValue(if (id3.bitrate > 0) id3.bitrate.toString() else "?", -1)
            "pc" -> TokenValue(time(elapsed), if (limit != null && limit == TOKEN_VALUE_ONLY) (elapsed / 1000).toInt() else -1)
            "pr" -> TokenValue(time(length - elapsed), -1)
            "pt" -> TokenValue(time(length), -1)
            "px" -> {
                if (length <= 0) return TokenValue(null, -1)
                val l = if (limit == null || limit == TOKEN_VALUE_ONLY) 100 else limit
                TokenValue((100 * elapsed / length).toString(), if (limit != null) (l * elapsed / length + 1).toInt() else -1)
            }
            "pS" -> TokenValue(null, -1)
            "fc" -> TokenValue(nz(id3.codec), if (limit != null) codecType(id3.codec) else -1)
            "ff" -> TokenValue(id3.frequency.toString(), -1)
            "fk" -> {
                val f = id3.frequency
                TokenValue(if (f % 1000 < 100) (f / 1000).toString() else "${f / 1000}.${(f % 1000) / 100}", -1)
            }
            "fv" -> TokenValue(null, -1)
            "fs" -> TokenValue((id3.sizeBytes / 1024).toString(), -1)
            "rp" -> TokenValue(id3.playcount.toString(), if (limit != null) id3.playcount + 1 else -1)
            "rr" -> TokenValue(id3.rating.toString(), if (limit != null) id3.rating + 1 else -1)
            "fp" -> TokenValue(id3.path, -1)
            "fn" -> TokenValue(dir(id3.path, 0)?.let { n -> n.substringBeforeLast('.').takeIf { '.' in n } ?: n }, -1)
            "fm" -> TokenValue(dir(id3.path, 0), -1)
            else -> TokenValue(null, -1)
        }
    }

    /** %d(n) / %D(n): the n'th folder up from the file. */
    fun directory(n: Node): TokenValue {
        val id3 = if (n.tag == "D") state.next else state.track
        return TokenValue(id3?.let { dir(it.path, n.params.firstOrNull()?.num ?: 1) }, -1)
    }

    private fun rtc(t: String, limit: Int?): TokenValue {
        val c = Calendar.getInstance().apply { timeInMillis = state.now }
        val h = c.get(Calendar.HOUR_OF_DAY)
        val h12 = if (h % 12 == 0) 12 else h % 12
        val wday = c.get(Calendar.DAY_OF_WEEK) - 1
        val (text, n) = when (t) {
            "cf" -> (if (state.clock24) "0" else "1") to (if (state.clock24) 1 else 2)
            "cd" -> "%02d".format(c.get(Calendar.DAY_OF_MONTH)) to c.get(Calendar.DAY_OF_MONTH) - 1
            "ce" -> "%2d".format(c.get(Calendar.DAY_OF_MONTH)) to c.get(Calendar.DAY_OF_MONTH) - 1
            "cH" -> "%02d".format(h) to h
            "ck" -> "%2d".format(h) to h
            "cI" -> "%02d".format(h12) to h12
            "cl" -> "%2d".format(h12) to h12
            "cm" -> "%02d".format(c.get(Calendar.MONTH) + 1) to c.get(Calendar.MONTH) + 1
            "cM" -> "%02d".format(c.get(Calendar.MINUTE)) to c.get(Calendar.MINUTE)
            "cS" -> "%02d".format(c.get(Calendar.SECOND)) to c.get(Calendar.SECOND)
            "cy" -> "%02d".format(c.get(Calendar.YEAR) % 100) to c.get(Calendar.YEAR) % 100
            "cY" -> "%04d".format(c.get(Calendar.YEAR)) to c.get(Calendar.YEAR)
            "cP" -> (if (h < 12) "AM" else "PM") to (if (h < 12) 0 else 1)
            "cp" -> (if (h < 12) "am" else "pm") to (if (h < 12) 0 else 1)
            "ca" -> return TokenValue(str(WEEKDAYS[wday]), -1)
            "cb" -> return TokenValue(str(MONTHS[c.get(Calendar.MONTH)]), -1)
            "cu" -> "%1d".format(wday + 1) to (if (wday == 0) 7 else wday)
            "cw" -> "%1d".format(wday) to wday + 1
            else -> return TokenValue("?", -1)
        }
        return TokenValue(text, if (limit != null) n else -1)
    }

    /** get_lif_token_value(). */
    private fun logicalIf(lif: LogicalIf): String? {
        val tok = value(lif.token, lif.options ?: TOKEN_VALUE_ONLY)
        var a = tok.intval
        var numberSet = true
        if (a == -1 && lif.token.tag != "pv") {
            a = if (!tok.text.isNullOrEmpty()) 1 else 0
            numberSet = false
        }
        val b: Int
        when (lif.operand.kind) {
            Param.STRING -> {
                val out = tok.text ?: return null
                a = out.compareTo(lif.operand.str ?: "").coerceIn(-1, 1)
                b = 0
            }
            Param.INTEGER, Param.PERCENT, Param.DECIMAL -> {
                if (lif.operand.kind == Param.INTEGER && !numberSet)
                    tok.text?.let { s -> Regex("^-?\\d+").find(s)?.value?.toIntOrNull()?.let { a = it } }
                b = lif.operand.num
            }
            Param.CODE -> {
                val e = lif.operand.code?.firstOrNull() ?: return null
                val ob = value(e, lif.options ?: TOKEN_VALUE_ONLY)
                var bb = ob.intval
                if (bb == -1 && lif.token.tag != "pv") {
                    if (tok.text == null || ob.text == null) return if (lif.op.startsWith("=")) null else "neq"
                    val equal = tok.text == ob.text
                    when {
                        lif.op.startsWith("=") -> return if (equal) "eq" else null
                        lif.op == "!=" -> return if (!equal) "neq" else null
                        else -> bb = if (!ob.text.isNullOrEmpty()) 1 else 0
                    }
                }
                b = bb
            }
            else -> b = 0
        }
        return when (lif.op) {
            "=", "==" -> if (a == b) "eq" else null
            "!=" -> if (a != b) "neq" else null
            "<" -> if (a < b) "lt" else null
            "<=" -> if (a <= b) "lte" else null
            ">" -> if (a > b) "gt" else null
            ">=" -> if (a >= b) "gte" else null
            else -> null
        }
    }

    companion object {
        const val TOKEN_VALUE_ONLY = 0x0DEADC0D

        private val WEEKDAYS = listOf("LANG_WEEKDAY_SUNDAY", "LANG_WEEKDAY_MONDAY", "LANG_WEEKDAY_TUESDAY",
            "LANG_WEEKDAY_WEDNESDAY", "LANG_WEEKDAY_THURSDAY", "LANG_WEEKDAY_FRIDAY", "LANG_WEEKDAY_SATURDAY")
        private val MONTHS = listOf("LANG_MONTH_JANUARY", "LANG_MONTH_FEBRUARY", "LANG_MONTH_MARCH",
            "LANG_MONTH_APRIL", "LANG_MONTH_MAY", "LANG_MONTH_JUNE", "LANG_MONTH_JULY", "LANG_MONTH_AUGUST",
            "LANG_MONTH_SEPTEMBER", "LANG_MONTH_OCTOBER", "LANG_MONTH_NOVEMBER", "LANG_MONTH_DECEMBER")

        /** Rockbox format_time(): m:ss, or h:mm:ss. */
        fun time(ms: Long): String {
            val neg = ms < 0
            val t = Math.abs(ms) / 1000
            val h = t / 3600; val m = (t / 60) % 60; val sec = t % 60
            return (if (neg) "-" else "") + if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
        }

        /** Rockbox get_dir(): the [level]'th part of [path] from the end (0 the file). */
        fun dir(path: String, level: Int): String? {
            val parts = path.split('/').filter { it.isNotEmpty() }
            val i = parts.size - 1 - level
            return parts.getOrNull(i)
        }

        /** The AFMT_* number of a codec label, for %?fc. */
        private fun codecType(label: String): Int {
            val l = label.uppercase()
            return when {
                l.contains("MP3") -> 3
                l.contains("MP2") -> 2
                l.contains("AIFF") -> 4
                l.contains("WAV") && !l.contains("PACK") -> 5
                l.contains("VORBIS") || l == "OGG" -> 6
                l.contains("FLAC") -> 7
                l.contains("WAVPACK") || l == "WV" -> 10
                l.contains("ALAC") -> 11
                l.contains("AAC") -> 12
                l.contains("APE") -> 20
                l.contains("WMA") -> 21
                l.contains("OPUS") -> 54
                else -> 55
            }
        }
    }
}
