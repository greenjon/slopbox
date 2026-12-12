/*
 * Folkbox - https://github.com/greenjon/folkbox
 * Copyright (C) 2026 greenjon and the Folkbox contributors
 *
 * Derived from Rockbox (https://www.rockbox.org/): apps/action.c,
 * apps/keymaps/keymap-ipod.c, firmware/drivers/button.c and
 * firmware/target/arm/ipod/button-clickwheel.c, by the Rockbox contributors
 * (third_party/rockbox/docs/CREDITS).
 *
 * This program is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by the Free
 * Software Foundation; either version 2 of the License, or (at your option)
 * any later version.
 *
 * SPDX-License-Identifier: GPL-2.0-or-later
 */
package llm.slop.folkbox.ui

/**
 * Rockbox's scroll-wheel buttons, with the values of the iPod targets
 * (firmware/target/arm/ipod/button-target.h), and its modifiers (button.h).
 */
object Btn {
    const val NONE = 0
    const val SELECT = 0x01
    const val MENU = 0x02
    const val LEFT = 0x04
    const val RIGHT = 0x08
    const val SCROLL_FWD = 0x10
    const val SCROLL_BACK = 0x20
    const val PLAY = 0x40
    const val REL = 0x02000000
    const val REPEAT = 0x04000000
    const val SCROLL = SCROLL_FWD or SCROLL_BACK
}

/** The Rockbox actions the wheel's contexts give (apps/action.h). */
enum class Act {
    NONE, UNKNOWN,
    STD_PREV, STD_PREVREPEAT, STD_NEXT, STD_NEXTREPEAT, STD_OK, STD_CANCEL, STD_MENU, STD_QUICKSCREEN, STD_CONTEXT,
    TREE_WPS, TREE_STOP,
    WPS_PLAY, WPS_STOP, WPS_SKIPPREV, WPS_SEEKBACK, WPS_STOPSEEK, WPS_SKIPNEXT, WPS_SEEKFWD,
    WPS_VOLDOWN, WPS_VOLUP, WPS_BROWSE, WPS_CONTEXT, WPS_MENU, WPS_QUICKSCREEN,
    SETTINGS_INC, SETTINGS_INCREPEAT, SETTINGS_DEC, SETTINGS_DECREPEAT,
    YESNO_ACCEPT, BMS_DELETE,
    QS_TOP, QS_DOWN, QS_LEFT, QS_RIGHT, QS_VOLUP, QS_VOLDOWN,
    PS_INC_SMALL, PS_INC_BIG, PS_DEC_SMALL, PS_DEC_BIG, PS_NUDGE_LEFT, PS_NUDGE_LEFTOFF, PS_NUDGE_RIGHT,
    PS_NUDGE_RIGHTOFF, PS_TOGGLE_MODE, PS_EXIT, PS_RESET, PS_SLOWER, PS_FASTER,
    PLA_UP, PLA_UP_REPEAT, PLA_DOWN, PLA_DOWN_REPEAT, PLA_LEFT, PLA_LEFT_REPEAT, PLA_RIGHT, PLA_RIGHT_REPEAT,
    PLA_SCROLL_FWD, PLA_SCROLL_FWD_REPEAT, PLA_SCROLL_BACK, PLA_SCROLL_BACK_REPEAT,
    PLA_SELECT, PLA_SELECT_REL, PLA_SELECT_REPEAT,
}

/** Rockbox's button contexts (apps/action.h) that Folkbox's screens use. */
enum class RbContext {
    STD, LIST, TREE, MAINMENU, WPS, SETTINGS, YESNO, BOOKMARKS, QUICKSCREEN, PITCH,
    /** The plugin library's main context (apps/plugins/lib/pluginlib_actions.c pla_main_ctx). */
    PLUGIN,
}

/**
 * Rockbox's action lookup (apps/action.c get_action_worker()) over the iPod
 * keymap (apps/keymaps/keymap-ipod.c): turns button events into actions,
 * remembering the last button for pre-button matches, eating the rest of a
 * press that changed the context, and waiting for a release when asked.
 */
class Keymap {
    private class Mapping(val action: Act, val button: Int, val pre: Int)
    private class Table(val items: List<Mapping>, val next: RbContext?)

    private var lastButton = Btn.NONE or Btn.REL
    private var lastContext: RbContext? = null
    private var waitForRelease = false

    /** Rockbox action_wait_for_release(): ignore the held button until it's let go. */
    fun waitForRelease() { if (lastButton and Btn.REL == 0) waitForRelease = true }

    /** The action [button] gives in [context]. */
    fun action(context: RbContext, button: Int): Act {
        if (waitForRelease) {
            if (button and Btn.REL != 0) { waitForRelease = false; lastButton = button }
            return Act.NONE
        }
        val scroll = (lastButton or button) and Btn.SCROLL != 0
        // On a context change, eat the rest of the press that caused it, release included.
        // The wheel has no release events, so scrolling is let through.
        if (!scroll && lastContext != null && context != lastContext && lastButton and Btn.REL == 0) {
            if (button and Btn.REL != 0) lastButton = button
            return Act.NONE
        }
        lastContext = context
        var ctx: RbContext? = context
        var found = Act.UNKNOWN
        while (ctx != null) {
            val table = table(ctx)
            found = lookup(table.items, button)
            if (found != Act.UNKNOWN) break
            ctx = table.next
        }
        lastButton = button
        return found
    }

    /** action_code_worker(): an exact pre-button match wins over one with no pre-button. */
    private fun lookup(items: List<Mapping>, button: Int): Act {
        var loose: Act? = null
        for (m in items) {
            if (m.button != button) continue
            if (m.pre == lastButton) return m.action
            if (loose == null && m.pre == Btn.NONE) loose = m.action
        }
        return loose ?: Act.UNKNOWN
    }

    private companion object {
        fun m(action: Act, button: Int, pre: Int = Btn.NONE) = Mapping(action, button, pre)
        const val REL = Btn.REL
        const val REP = Btn.REPEAT

        val STANDARD = Table(listOf(
            m(Act.STD_PREV, Btn.SCROLL_BACK),
            m(Act.STD_PREVREPEAT, Btn.SCROLL_BACK or REP),
            m(Act.STD_NEXT, Btn.SCROLL_FWD),
            m(Act.STD_NEXTREPEAT, Btn.SCROLL_FWD or REP),
            m(Act.STD_CANCEL, Btn.LEFT),
            m(Act.STD_OK, Btn.RIGHT),
            m(Act.STD_OK, Btn.SELECT or REL, Btn.SELECT),
            m(Act.STD_MENU, Btn.MENU or REL, Btn.MENU),
            m(Act.STD_QUICKSCREEN, Btn.MENU or REP, Btn.MENU),
            m(Act.STD_CONTEXT, Btn.SELECT or REP, Btn.SELECT),
            m(Act.STD_CANCEL, Btn.PLAY or REP),
        ), null)

        val TREE = Table(listOf(
            m(Act.TREE_WPS, Btn.PLAY or REL, Btn.PLAY),
            m(Act.TREE_STOP, Btn.PLAY or REP, Btn.PLAY),
        ), RbContext.STD)

        val WPS = Table(listOf(
            m(Act.WPS_PLAY, Btn.PLAY or REL, Btn.PLAY),
            m(Act.WPS_STOP, Btn.PLAY or REP, Btn.PLAY),
            m(Act.WPS_SKIPPREV, Btn.LEFT or REL, Btn.LEFT),
            m(Act.WPS_SEEKBACK, Btn.LEFT or REP),
            m(Act.WPS_STOPSEEK, Btn.LEFT or REL, Btn.LEFT or REP),
            m(Act.WPS_SKIPNEXT, Btn.RIGHT or REL, Btn.RIGHT),
            m(Act.WPS_SEEKFWD, Btn.RIGHT or REP),
            m(Act.WPS_STOPSEEK, Btn.RIGHT or REL, Btn.RIGHT or REP),
            m(Act.WPS_VOLDOWN, Btn.SCROLL_BACK),
            m(Act.WPS_VOLDOWN, Btn.SCROLL_BACK or REP),
            m(Act.WPS_VOLUP, Btn.SCROLL_FWD),
            m(Act.WPS_VOLUP, Btn.SCROLL_FWD or REP),
            m(Act.WPS_BROWSE, Btn.SELECT or REL, Btn.SELECT),
            m(Act.WPS_CONTEXT, Btn.SELECT or REP, Btn.SELECT),
            m(Act.WPS_MENU, Btn.MENU or REL, Btn.MENU),
            m(Act.WPS_QUICKSCREEN, Btn.MENU or REP, Btn.MENU),
        ), null)

        // Used for the value screens, the Graphical EQ and the colour picker.
        val SETTINGS = Table(listOf(
            m(Act.SETTINGS_INC, Btn.SCROLL_FWD),
            m(Act.SETTINGS_INCREPEAT, Btn.SCROLL_FWD or REP),
            m(Act.SETTINGS_DEC, Btn.SCROLL_BACK),
            m(Act.SETTINGS_DECREPEAT, Btn.SCROLL_BACK or REP),
            m(Act.STD_PREV, Btn.LEFT),
            m(Act.STD_PREVREPEAT, Btn.LEFT or REP),
            m(Act.STD_NEXT, Btn.RIGHT),
            m(Act.STD_NEXTREPEAT, Btn.RIGHT or REP),
            m(Act.STD_OK, Btn.SELECT or REL),
            m(Act.STD_CANCEL, Btn.MENU or REL, Btn.MENU),
        ), RbContext.STD)

        val YESNO = Table(listOf(
            m(Act.YESNO_ACCEPT, Btn.SELECT),
            m(Act.STD_CANCEL, Btn.PLAY),
        ), RbContext.STD)

        val BOOKMARKS = Table(listOf(
            m(Act.BMS_DELETE, Btn.MENU or REP, Btn.MENU),
        ), RbContext.LIST)

        val QUICKSCREEN = Table(listOf(
            m(Act.QS_TOP, Btn.MENU),
            m(Act.QS_TOP, Btn.MENU or REP),
            m(Act.QS_DOWN, Btn.PLAY),
            m(Act.QS_DOWN, Btn.PLAY or REP),
            m(Act.QS_LEFT, Btn.LEFT),
            m(Act.QS_LEFT, Btn.LEFT or REP),
            m(Act.QS_RIGHT, Btn.RIGHT),
            m(Act.QS_RIGHT, Btn.RIGHT or REP),
            m(Act.STD_CANCEL, Btn.SELECT or REL, Btn.SELECT),
            m(Act.QS_VOLDOWN, Btn.SCROLL_BACK),
            m(Act.QS_VOLDOWN, Btn.SCROLL_BACK or REP),
            m(Act.QS_VOLUP, Btn.SCROLL_FWD),
            m(Act.QS_VOLUP, Btn.SCROLL_FWD or REP),
        ), RbContext.STD)

        val PITCH = Table(listOf(
            m(Act.PS_INC_SMALL, Btn.SCROLL_FWD),
            m(Act.PS_INC_BIG, Btn.SCROLL_FWD or REP),
            m(Act.PS_DEC_SMALL, Btn.SCROLL_BACK),
            m(Act.PS_DEC_BIG, Btn.SCROLL_BACK or REP),
            m(Act.PS_NUDGE_LEFT, Btn.LEFT),
            m(Act.PS_NUDGE_LEFTOFF, Btn.LEFT or REL),
            m(Act.PS_NUDGE_RIGHT, Btn.RIGHT),
            m(Act.PS_NUDGE_RIGHTOFF, Btn.RIGHT or REL),
            m(Act.PS_TOGGLE_MODE, Btn.PLAY),
            m(Act.PS_EXIT, Btn.MENU),
            m(Act.PS_EXIT, Btn.SELECT or REL, Btn.SELECT),
            m(Act.PS_RESET, Btn.SELECT or REP, Btn.SELECT),
            m(Act.PS_SLOWER, Btn.LEFT or REP),
            m(Act.PS_FASTER, Btn.RIGHT or REP),
        ), RbContext.STD)

        // pla_main_ctx for the iPod pads: Menu and Play are up and down. Not chained to the
        // standard map (pluginlib_getaction() searches only the contexts it's given).
        val PLUGIN = Table(listOf(
            m(Act.PLA_UP, Btn.MENU),
            m(Act.PLA_DOWN, Btn.PLAY),
            m(Act.PLA_LEFT, Btn.LEFT),
            m(Act.PLA_RIGHT, Btn.RIGHT),
            m(Act.PLA_UP_REPEAT, Btn.MENU or REP),
            m(Act.PLA_DOWN_REPEAT, Btn.PLAY or REP),
            m(Act.PLA_LEFT_REPEAT, Btn.LEFT or REP),
            m(Act.PLA_RIGHT_REPEAT, Btn.RIGHT or REP),
            m(Act.PLA_SCROLL_BACK, Btn.SCROLL_BACK),
            m(Act.PLA_SCROLL_FWD, Btn.SCROLL_FWD),
            m(Act.PLA_SCROLL_BACK_REPEAT, Btn.SCROLL_BACK or REP),
            m(Act.PLA_SCROLL_FWD_REPEAT, Btn.SCROLL_FWD or REP),
            m(Act.PLA_SELECT, Btn.SELECT),
            m(Act.PLA_SELECT_REL, Btn.SELECT or REL, Btn.SELECT),
            m(Act.PLA_SELECT_REPEAT, Btn.SELECT or REP),
        ), null)

        // get_context_mapping(): the tree and main menu share the tree map (Hold Left/Right
        // for Scroll isn't a Folkbox setting); a list is the standard map.
        fun table(c: RbContext) = when (c) {
            RbContext.WPS -> WPS
            RbContext.TREE, RbContext.MAINMENU -> TREE
            RbContext.STD, RbContext.LIST -> STANDARD
            RbContext.SETTINGS -> SETTINGS
            RbContext.YESNO -> YESNO
            RbContext.BOOKMARKS -> BOOKMARKS
            RbContext.QUICKSCREEN -> QUICKSCREEN
            RbContext.PITCH -> PITCH
            RbContext.PLUGIN -> PLUGIN
        }
    }
}

/**
 * Rockbox's button repeat (firmware/drivers/button.c): the first repeat
 * after [START_MS], then every [intervalMs], speeding up from 160 ms to 50 ms
 * by one 10 ms tick per repeat.
 */
object RbRepeat {
    const val START_MS = 300L
    private const val INTERVAL_START = 16
    private const val INTERVAL_FINISH = 5

    /** The wait before repeat number [n] (0 is the first) after the one before. */
    fun intervalMs(n: Int): Long = if (n == 0) START_MS else 10L * maxOf(INTERVAL_START - (n - 1), INTERVAL_FINISH)
}

/**
 * The iPod click wheel driver (firmware/target/arm/ipod/button-clickwheel.c),
 * fed with the finger's angle: a scroll event every [stepDeg] degrees, marked
 * repeat when it follows the last one in the same direction within 250 ms,
 * carrying the smoothed speed in degrees a second that list acceleration uses.
 */
class WheelMotion(private val stepDeg: Float) {
    class Step(val button: Int, val velocity: Int)

    private var lastAngle: Float? = null
    private var acc = 0f
    private var lastStepMs = 0L
    private var lastDir = Btn.NONE
    private var velocity = 0
    private var accDeg = 0f

    fun reset() { lastAngle = null; acc = 0f }

    /** The finger is at [angle] degrees (clockwise from the top) at [ms]; the scroll events it gives. */
    fun moveTo(angle: Float, ms: Long): List<Step> {
        val prev = lastAngle
        lastAngle = angle
        if (prev == null) return emptyList()
        var d = angle - prev
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        acc += d
        accDeg += kotlin.math.abs(d)
        val out = mutableListOf<Step>()
        while (kotlin.math.abs(acc) >= stepDeg) {
            val dir = if (acc > 0) Btn.SCROLL_FWD else Btn.SCROLL_BACK
            acc -= if (acc > 0) stepDeg else -stepDeg
            out += step(dir, ms)
        }
        return out
    }

    private fun step(dir: Int, ms: Long): Step {
        val dt = (ms - lastStepMs).coerceAtLeast(1)
        // Degrees a second over the turn since the last event, smoothed as the driver does.
        val v = (accDeg * 1000f / dt).toInt()
        accDeg = 0f
        velocity = minOf((15 * velocity + v) / 16, 0xffffff)
        var repeat = 0
        if (dir != lastDir) {
            lastDir = dir
            velocity = 0
        } else if (ms - lastStepMs < 250) {
            repeat = Btn.REPEAT
        }
        if (ms - lastStepMs > 250) velocity = 0
        lastStepMs = ms
        return Step(dir or repeat, velocity)
    }

    companion object {
        /** The iPod's 96 clicks a turn, 4 to an item: 15°. Folkbox's Wheel Sensitivity picks from these. */
        val STEP_DEGREES = listOf(22.5f, 15f, 10f)

        private const val ACCEL_START = 270 // degrees a second (ipodvideo.h WHEEL_ACCEL_START)

        /**
         * button_apply_acceleration() with WHEEL_ACCELERATION 3: how many items a
         * scroll event moves at [velocity] degrees a second, (v / 270)⁴ when over 1.
         */
        fun acceleration(velocity: Int): Int {
            val factor = (1 shl 16) / ACCEL_START
            // 28.4 fixed point; capped so the fourth power stays in range.
            var v = ((factor.toLong() * velocity) shr (16 - 4)).coerceAtMost(2000)
            v = (v * v * v * v + (1L shl 15)) shr 16
            return if (v > 1) v.coerceAtMost(10_000).toInt() else 1
        }
    }
}
