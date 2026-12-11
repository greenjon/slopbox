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
package llm.slop.folkbox

import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaSession

/**
 * The single button on wired and Bluetooth headsets (Folkbox: Playback Settings ›
 * Headset Multi-Press Time): one press plays/pauses, two go to the next track,
 * three to the previous one. Presses count as one group while each follows the
 * last within the set time. Media3's own double-press detection uses Android's
 * fixed 300 ms, too short for many people; with the setting Off, every press is
 * play/pause straight away.
 */
@UnstableApi
class HeadsetButton(private val settings: () -> SettingsStore) {
    private val handler = Handler(Looper.getMainLooper())
    private var presses = 0
    private var player: Player? = null
    private val act = Runnable { fire() }

    /** From MediaSession.Callback.onMediaButtonEvent; true when the press was handled here. */
    fun onMediaButton(session: MediaSession, controller: MediaSession.ControllerInfo, intent: Intent): Boolean {
        val key = keyEvent(intent) ?: return false
        if (key.keyCode != KeyEvent.KEYCODE_HEADSETHOOK && key.keyCode != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) return false
        // Only buttons from outside (headsets, the system), as in Media3: not our own
        // notification or controllers, and not the auto-repeat of a held button.
        if (controller.controllerVersion != MediaSession.ControllerInfo.LEGACY_CONTROLLER_VERSION) return false
        if (key.action != KeyEvent.ACTION_DOWN) return true
        if (key.repeatCount != 0) return true
        PowerMgmt.userActivity()
        player = session.player
        val window = windowMs(settings())
        handler.removeCallbacks(act)
        presses++
        if (window == 0 || presses >= 3) fire() else handler.postDelayed(act, window.toLong())
        return true
    }

    private fun fire() {
        handler.removeCallbacks(act)
        val p = player
        val n = presses
        presses = 0
        player = null
        if (p == null) return
        when (n) {
            0 -> Unit
            1 -> Util.handlePlayPauseButtonAction(p)
            2 -> p.seekToNext()
            else -> p.seekToPrevious()
        }
    }

    fun release() {
        handler.removeCallbacks(act)
        presses = 0
        player = null
    }

    @Suppress("DEPRECATION")
    private fun keyEvent(intent: Intent): KeyEvent? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        else intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)

    companion object {
        /** The setting's choices in ms; 0 is Off. */
        val WINDOWS_MS = listOf(0, 300, 350, 400, 450, 500, 600, 700, 800)
        const val DEFAULT_INDEX = 4 // 450 ms

        fun windowMs(store: SettingsStore): Int =
            WINDOWS_MS.getOrElse(store.int(FolkboxSettings.HEADSET_MULTI_PRESS)) { WINDOWS_MS[DEFAULT_INDEX] }
    }
}
