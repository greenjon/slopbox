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

/**
 * Rockbox's inbuilt status bar (%wi): apps/gui/statusbar.c gui_statusbar_draw() on a colour LCD.
 *
 * A port of statusbar.c (Copyright (C) Robert E. Hak, Linus Nielsen Feltzing 2002, GPL-2.0-or-later)
 * with the icon bitmaps of apps/recorder/icons.c. Built for CONFIG_RTC and CONFIG_CHARGING, without
 * recording, a remote LCD or a disk LED; the settings battery_display and volume_type are at their
 * defaults (graphic battery, volume gauge).
 *
 * Simplified against Rockbox: the low-battery blink and the animated charging battery are not
 * reproduced (a charging battery is a static fill), and there is no redraw bookkeeping, since the
 * caller redraws every frame.
 *
 * Volume: Rockbox's volume is in dB (-74..6 assumed). SkinState gives 0..volumeMax, mapped linearly
 * onto that range; 0 is the minimum (mute icon). For a second after a change the dB number is shown,
 * otherwise the 14-step gauge (volume_type 0).
 */
internal object RbStatusBar {
    /** Rockbox STATUSBAR_HEIGHT: the system font's height. */
    const val HEIGHT = 8

    private const val SPACING = 2                 // ICONS_SPACING
    private const val SYSFONT_WIDTH = 5
    private const val BATTERY_WIDTH = 2 + 2 * SYSFONT_WIDTH
    private const val BATTERY_HEIGHT = 8 - 1      // SB_ICON_HEIGHT - 1
    private const val PLUG_WIDTH = 7
    private const val VOLUME_WIDTH = 2 + 2 * SYSFONT_WIDTH
    private const val STATE_WIDTH = 7
    private const val MODE_WIDTH = 7
    private const val SHUFFLE_WIDTH = 7
    private const val LOCK_WIDTH = 5

    private const val BATTERY_X = 0 * SPACING
    private const val PLUG_X = BATTERY_WIDTH + SPACING
    private const val VOLUME_X = BATTERY_WIDTH + PLUG_WIDTH + 2 * SPACING
    private const val STATE_X = BATTERY_WIDTH + PLUG_WIDTH + VOLUME_WIDTH + 3 * SPACING
    private const val MODE_X = BATTERY_WIDTH + PLUG_WIDTH + VOLUME_WIDTH + STATE_WIDTH + 4 * SPACING
    private const val SHUFFLE_X = BATTERY_WIDTH + PLUG_WIDTH + VOLUME_WIDTH + STATE_WIDTH + MODE_WIDTH + 5 * SPACING
    private const val LOCK_X = BATTERY_WIDTH + PLUG_WIDTH + VOLUME_WIDTH + STATE_WIDTH + MODE_WIDTH +
        SHUFFLE_WIDTH + 6 * SPACING

    private const val LCD_DARKGRAY = 0x555555

    // enum icons_7x8 order
    private const val ICON_PLUG = 0
    private const val ICON_MUTE = 2
    private const val ICON_PLAY = 3
    private const val ICON_STOP = 4
    private const val ICON_PAUSE = 5
    private const val ICON_REPEAT = 12
    private const val ICON_REPEAT_ONE = 13
    private const val ICON_SHUFFLE = 14
    private const val ICON_REPEAT_AB = 17

    /** icons.c bitmap_icons_7x8: one byte per column, bit 0 the top row. */
    private val icons7x8 = arrayOf(
        intArrayOf(0x08, 0x1c, 0x3e, 0x3e, 0x3e, 0x14, 0x14), // Power plug
        intArrayOf(0x1c, 0x14, 0x3e, 0x2a, 0x22, 0x1c, 0x08), // USB plug
        intArrayOf(0x01, 0x1e, 0x1c, 0x3e, 0x7f, 0x20, 0x40), // Speaker mute
        intArrayOf(0x00, 0x7f, 0x7f, 0x3e, 0x1c, 0x08, 0x00), // Play
        intArrayOf(0x7f, 0x7f, 0x7f, 0x7f, 0x7f, 0x7f, 0x7f), // Stop
        intArrayOf(0x00, 0x7f, 0x7f, 0x00, 0x7f, 0x7f, 0x00), // Pause
        intArrayOf(0x7f, 0x3e, 0x1c, 0x7f, 0x3e, 0x1c, 0x08), // Fast forward
        intArrayOf(0x08, 0x1c, 0x3e, 0x7f, 0x1c, 0x3e, 0x7f), // Fast backward
        intArrayOf(0x1c, 0x3e, 0x7f, 0x7f, 0x7f, 0x3e, 0x1c), // Record
        intArrayOf(0x1c, 0x3e, 0x7f, 0x00, 0x7f, 0x3e, 0x1c), // Record pause
        intArrayOf(0x40, 0xa0, 0xa0, 0xa0, 0x7f, 0x02, 0x02), // Radio on
        intArrayOf(0x42, 0xa4, 0xa8, 0xb0, 0x7f, 0x22, 0x42), // Radio mute
        intArrayOf(0x44, 0x4e, 0x5f, 0x44, 0x44, 0x44, 0x38), // Repeat playmode
        intArrayOf(0x44, 0x4e, 0x5f, 0x44, 0x38, 0x02, 0x7f), // Repeat-one playmode
        intArrayOf(0x3e, 0x41, 0x51, 0x41, 0x45, 0x41, 0x3e), // Shuffle playmode (dice)
        intArrayOf(0x04, 0x0c, 0x1c, 0x3c, 0x1c, 0x0c, 0x04), // Down-arrow
        intArrayOf(0x20, 0x30, 0x38, 0x3c, 0x38, 0x30, 0x20), // Up-arrow
        intArrayOf(0x7f, 0x04, 0x4e, 0x5f, 0x44, 0x38, 0x7f), // Repeat-AB playmode
    )

    /** icons.c bitmap_icons_5x8, Icon_Lock_Main. */
    private val lock5x8 = intArrayOf(0x78, 0x7f, 0x49, 0x7f, 0x78)

    /**
     * Draws the bar into [lcd] (row width [lcdW]) over the viewport rect x,y,w,h, in [fg] on [bg]
     * (fill_viewport in DRMODE_INVERSEVID first), with [font] the system font (sysfixed, 5x8),
     * from [s]. [locked]: the key/touch lock icon.
     */
    fun draw(lcd: IntArray, lcdW: Int, x: Int, y: Int, w: Int, h: Int, fg: Int, bg: Int, font: RbFont, s: SkinState, locked: Boolean) {
        val lcdH = lcd.size / lcdW
        fun put(px: Int, py: Int, c: Int) {
            if (px < 0 || py < 0 || px >= w || py >= h) return
            val ax = x + px; val ay = y + py
            if (ax < 0 || ay < 0 || ax >= lcdW || ay >= lcdH) return
            lcd[ay * lcdW + ax] = c
        }
        fun rect(rx: Int, ry: Int, rw: Int, rh: Int, c: Int) {
            for (j in 0 until rh) for (i in 0 until rw) put(rx + i, ry + j, c)
        }
        fun blend(d: Int, c: Int, a: Int): Int {
            if (a >= 255) return c
            val ia = 255 - a
            val r = (((c shr 16) and 0xFF) * a + ((d shr 16) and 0xFF) * ia) / 255
            val g = (((c shr 8) and 0xFF) * a + ((d shr 8) and 0xFF) * ia) / 255
            val b = ((c and 0xFF) * a + (d and 0xFF) * ia) / 255
            return (r shl 16) or (g shl 8) or b
        }
        /** putsxy() in DRMODE_SOLID over the already cleared bar. */
        fun text(tx: Int, str: String) {
            var cx = tx
            var k = 0
            while (k < str.length) {
                val cp = str.codePointAt(k)
                k += Character.charCount(cp)
                val gx = cx
                font.forEachPixel(cp, 0) { px, py, a ->
                    val xx = gx + px
                    if (xx in 0 until w && py in 0 until h) {
                        val ax = x + xx; val ay = y + py
                        if (ax in 0 until lcdW && ay in 0 until lcdH) {
                            val i = ay * lcdW + ax
                            lcd[i] = blend(lcd[i], fg, a)
                        }
                    }
                }
                cx += font.width(cp)
            }
        }
        /** mono_bitmap() in DRMODE_SOLID: set bits are fg, clear bits bg. */
        fun mono(bm: IntArray, bx: Int) {
            for (i in bm.indices) for (j in 0 until 8) put(bx + i, j, if ((bm[i] shr j) and 1 != 0) fg else bg)
        }

        // fill_viewport() in DRMODE_INVERSEVID
        rect(0, 0, w, h, bg)

        // gui_statusbar_icon_battery(). Rockbox leaves battery_state false (nothing drawn) while the
        // level is unknown (-1) unless the charger is in, when it shows the outline and a "?".
        val pct = s.battery
        if (pct >= 0 || s.plugged || s.charging) {
            val fill: Int
            val endfill: Int
            if (s.charging) {
                // Rockbox animates endfill in 34% steps; here the whole remainder is dark grey.
                fill = pct * (BATTERY_WIDTH - 3) / 100
                endfill = BATTERY_WIDTH - 3
            } else {
                fill = (pct * (BATTERY_WIDTH - 3) + 50) / 100
                endfill = fill
            }
            // drawrect(BATTERY_X, 0, BATTERY_WIDTH - 1, BATTERY_HEIGHT)
            val bw = BATTERY_WIDTH - 1
            for (i in 0 until bw) { put(BATTERY_X + i, 0, fg); put(BATTERY_X + i, BATTERY_HEIGHT - 1, fg) }
            for (j in 0 until BATTERY_HEIGHT) { put(BATTERY_X, j, fg); put(BATTERY_X + bw - 1, j, fg) }
            for (j in 2..4) put(BATTERY_X + BATTERY_WIDTH - 1, j, fg) // the battery's terminal
            rect(BATTERY_X + 1, 1, maxOf(fill, 0), BATTERY_HEIGHT - 2, fg)
            rect(BATTERY_X + 1 + maxOf(fill, 0), 1, endfill - fill, BATTERY_HEIGHT - 2, LCD_DARKGRAY)
            if (pct < 0 || pct > 100) text(BATTERY_X + BATTERY_WIDTH / 2 - 4, "?")
        }

        if (s.plugged) mono(icons7x8[ICON_PLUG], PLUG_X)

        // gui_statusbar_icon_volume(), see the mapping note above.
        run {
            val minVol = -74
            val maxVol = 6
            val max = maxOf(s.volumeMax, 1)
            val vol = s.volume.coerceIn(0, max)
            if (vol == 0) {
                mono(icons7x8[ICON_MUTE], VOLUME_X + VOLUME_WIDTH / 2 - 4)
            } else {
                val db = minVol + vol * (maxVol - minVol) / max
                if (s.volumeChangedAt > 0 && s.now - s.volumeChangedAt < 1000) {
                    val str = String.format(java.util.Locale.ROOT, "%2d", db)
                    text(VOLUME_X + VOLUME_WIDTH / 2 - font.stringWidth(str) / 2, str)
                } else {
                    val bars = (db - minVol) * 14 / (maxVol - minVol)
                    for (i in 0 until bars) for (j in 6 - i / 2..6) put(VOLUME_X + i, j, fg)
                }
            }
        }

        // gui_statusbar_icon_play_state(): Icon_Play + current_playmode(), STATUS_PLAY/STOP/PAUSE = 0/1/2.
        mono(icons7x8[when (s.status) { 1 -> ICON_PLAY; 2 -> ICON_PAUSE; else -> ICON_STOP }], STATE_X)

        // gui_statusbar_icon_play_mode()
        when (s.repeat) {
            1, 3 -> mono(icons7x8[ICON_REPEAT], MODE_X)
            2 -> mono(icons7x8[ICON_REPEAT_ONE], MODE_X)
            4 -> mono(icons7x8[ICON_REPEAT_AB], MODE_X)
        }
        if (s.shuffle) mono(icons7x8[ICON_SHUFFLE], SHUFFLE_X)
        if (locked) mono(lock5x8, LOCK_X)

        // gui_statusbar_time(): right-aligned to width - 1 (no disk LED).
        val c = Calendar.getInstance().apply { timeInMillis = s.now }
        var hour = c.get(Calendar.HOUR_OF_DAY)
        if (!s.clock24) { hour %= 12; if (hour == 0) hour += 12 }
        val t = String.format(java.util.Locale.ROOT, "%02d:%02d", hour, c.get(Calendar.MINUTE))
        text(w - 1 - font.stringWidth(t), t)
    }
}
