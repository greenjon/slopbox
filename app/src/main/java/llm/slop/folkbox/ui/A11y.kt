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
package llm.slop.folkbox.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import llm.slop.folkbox.R
import llm.slop.folkbox.RbCatalog
import llm.slop.folkbox.SlopText
import llm.slop.folkbox.tr
import llm.slop.folkbox.SettingsStore

/**
 * Words TalkBack says that aren't drawn on screen: labels for glyph buttons,
 * action names, states. Rockbox's lang strings where it has one, else
 * Folkbox's own (res/values/strings_say.xml).
 */
class Say(private val cat: RbCatalog) {
    val back get() = cat.str("LANG_BACK")
    val contextMenu get() = cat.str("LANG_ONPLAY_MENU_TITLE")
    val nowPlaying get() = cat.str("LANG_NOW_PLAYING")
    val remove get() = cat.str("LANG_REMOVE")
    val moveUp get() = cat.str("LANG_MOVE_ITEM_UP")
    val moveDown get() = cat.str("LANG_MOVE_ITEM_DOWN")

    val play get() = cat.str("LANG_PLAY")
    val pause get() = cat.str("LANG_PAUSE")
    val stop get() = cat.str("LANG_STOP_PLAYBACK")
    val prevTrack get() = cat.str("LANG_PREVTRACK")
    val nextTrack get() = cat.str("LANG_NEXTTRACK")
    val shuffle get() = cat.str("LANG_SHUFFLE")
    val repeat get() = cat.str("LANG_REPEAT")
    val on get() = cat.str("LANG_ON")
    val off get() = cat.str("LANG_OFF")
    val playlist get() = cat.str("LANG_PLAYLIST")
    val files get() = cat.str("LANG_DIR_BROWSER")
    val shortcuts get() = cat.str("LANG_SHORTCUTS")
    val remaining get() = cat.str("LANG_REMAINING")

    /** Repeat's current value as the setting names it (Off, All, One, Shuffle, A-B). */
    fun repeatMode(v: Int) = cat.byCfg["repeat"]?.label(v)?.trim() ?: v.toString()

    // Folkbox's own words (no Rockbox string, or not in the catalog): res/values/strings_say.xml.
    val volume get() = cat.lang["LANG_VOLUME"] ?: tr(R.string.say_volume)
    val quickScreen get() = tr(R.string.say_quick_screen)
    val progress get() = tr(R.string.say_progress)
    val setA get() = tr(R.string.say_set_a)
    val setB get() = tr(R.string.say_set_b)
    val clearAB get() = tr(R.string.say_clear_a_b)
    val quit get() = cat.str("LANG_MENU_QUIT")
    val decrease get() = tr(R.string.say_decrease)
    val increase get() = tr(R.string.say_increase)
    val bigDecrease get() = tr(R.string.say_big_decrease)
    val bigIncrease get() = tr(R.string.say_big_increase)
    val colourNames get() = listOf(tr(R.string.say_red), tr(R.string.say_green), tr(R.string.say_blue))
    val changeMode get() = tr(R.string.say_change_mode)
    val reset get() = tr(R.string.say_reset)
    val menu get() = tr(R.string.say_menu)
    val previousOrRestart get() = tr(R.string.say_previous_or_restart)
    val scrollBack get() = tr(R.string.say_scroll_back)
    val scrollAhead get() = tr(R.string.say_scroll_ahead)
    val volumeUp get() = tr(R.string.say_volume_up)
    val volumeDown get() = tr(R.string.say_volume_down)
    val hoursOrMinutes get() = tr(R.string.say_hours_or_minutes)
    val setAlarm get() = tr(R.string.say_set_alarm)
    fun of(a: String, b: String) = tr(R.string.say_of, a, b)
    fun stars(n: Int) = SlopText.plural(R.plurals.say_stars, n)

    /** A setting Folkbox shows but doesn't act on yet (a dimmed line). */
    val notUsed get() = tr(R.string.say_not_used)

    // Rockbox's Say File Type words. They are <voice> strings in english.lang
    // (VOICE_DIR, VOICE_EXT_MPA), which the catalog doesn't carry.
    val typeFolder get() = tr(R.string.say_type_folder)
    val typeAudio get() = tr(R.string.say_type_audio)
    val typePlaylist get() = tr(R.string.say_type_playlist)

    companion object {
        fun get(ctx: android.content.Context) = Say(SettingsStore.get(ctx).catalog)
    }
}

@Composable
fun rememberSay(): Say {
    val ctx = LocalContext.current
    return remember { Say.get(ctx) }
}
