/*
 * Folkbox - https://github.com/greenjon/folkbox
 * Copyright (C) 2026 greenjon and the Folkbox contributors
 *
 * Derived from Rockbox (https://www.rockbox.org/):
 *   apps/misc.c (talk_timedate(), the SYS_BATTERY_UPDATE announcement),
 *   firmware/powermgmt.c (send_battery_level_event())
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
import android.media.AudioAttributes
import android.os.BatteryManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Rockbox's voice, spoken by Android's text-to-speech instead of Rockbox's
 * prerecorded .voice clips. The words are Rockbox's <voice> strings in the
 * language in use (RbCatalog.voice); numbers, times and dates are left to
 * the speech engine. Like Rockbox's voice it is mixed over the music at
 * Voice Prompt Volume ("talk mixer level"), without pausing or ducking it.
 */
object Talk {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var engineLocale: Locale? = null
    private val waiting = mutableListOf<String>()

    /** Speak [parts] (joined as a sentence); [enqueue] waits for what's being said, else it's cut off. */
    fun say(context: Context, parts: List<String>, enqueue: Boolean = false) {
        val text = parts.filter { it.isNotBlank() }.joinToString(", ")
        if (text.isEmpty()) return
        val app = context.applicationContext
        val t = tts ?: TextToSpeech(app) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) { setUp(app); waiting.toList().forEach { speak(app, it, true) } }
            waiting.clear()
        }.also {
            tts = it
            it.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        }
        if (!ready) { if (!enqueue) waiting.clear(); waiting += text; return }
        if (t.voice == null || engineLocale != locale(app)) setUp(app)
        speak(app, text, enqueue)
    }

    private fun speak(context: Context, text: String, enqueue: Boolean) {
        val volume = SettingsStore.get(context).int("talk mixer level").coerceIn(0, 100) / 100f
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume) }
        tts?.speak(text, if (enqueue) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH, params, "folkbox")
    }

    /** The speech engine speaks the language Rockbox's strings are in, or English if it can't. */
    private fun setUp(context: Context) {
        val t = tts ?: return
        val want = locale(context)
        engineLocale = want
        if (t.setLanguage(want) < TextToSpeech.LANG_AVAILABLE) t.setLanguage(Locale.ENGLISH)
    }

    private fun locale(context: Context): Locale {
        val lang = SettingsStore.get(context).catalog.language
        val tag = Languages.all(context).firstOrNull { it.file == lang }?.locale?.replace('_', '-')
        return if (tag.isNullOrEmpty()) Locale.ENGLISH else Locale.forLanguageTag(tag)
    }

    fun shutdown() {
        tts?.shutdown()
        tts = null
        ready = false
        waiting.clear()
    }

    /**
     * Rockbox talk_timedate(), with Voice Menus on: "Current time", then the
     * time and the date.
     */
    fun timeDate(context: Context) { timeDateText(context)?.let { say(context, listOf(it)) } }

    /** What [timeDate] says, or null with Voice Menus off. */
    fun timeDateText(context: Context): String? {
        val store = SettingsStore.get(context)
        if (store.int("talk menu") == 0) return null
        val loc = locale(context)
        val now = Date()
        // Folkbox has no Time Format setting (Rockbox's needs a clock chip); the phone's 12/24-hour choice.
        val time = java.text.SimpleDateFormat(
            if (android.text.format.DateFormat.is24HourFormat(context)) "H:mm" else "h:mm a", loc).format(now)
        return listOf(store.catalog.voice("LANG_CURRENT_TIME"), time,
            DateFormat.getDateInstance(DateFormat.FULL, loc).format(now)).joinToString(", ")
    }

    /**
     * Rockbox's battery announcement (Announce Battery Level): the level when it
     * falls to 50, 30, 15 and 5 percent, once each, as send_battery_level_event()
     * does; none while charging, and counting again from unplugging.
     */
    class BatteryWatch(private val context: Context) : BroadcastReceiver() {
        private var lastSent = 100
        private var charging: Boolean? = null

        fun start() = context.registerReceiver(this, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        fun stop() = runCatching { context.unregisterReceiver(this) }

        override fun onReceive(c: Context, i: Intent) {
            val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            if (plugged != charging) {
                // Rockbox: plugging in sets the last level sent to 0, unplugging to 100.
                if (charging != null || plugged) lastSent = if (plugged) 0 else 100
                charging = plugged
            }
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            if (level < 0) return
            val percent = level * 100 / scale
            val crossed = LEVELS.firstOrNull { percent <= it && lastSent > it } ?: return
            lastSent = crossed
            val store = SettingsStore.get(c)
            if (store.int("Announce Battery Level") == 0) return
            val cat = store.catalog
            // misc.c says battery_level(), the level now, not the step reached.
            say(c, listOf(cat.voice("LANG_BATTERY_TIME"), "$percent ${cat.voice("VOICE_PERCENT")}"), enqueue = true)
        }
    }

    private val LEVELS = listOf(5, 15, 30, 50)
}
