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
}

/** Rockbox's button contexts (apps/action.h) that Folkbox's screens use. */
enum class RbContext { STD, LIST, TREE, MAINMENU, WPS }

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

        // get_context_mapping(): the tree and main menu share the tree map (Hold Left/Right
        // for Scroll isn't a Folkbox setting); a list is the standard map.
        fun table(c: RbContext) = when (c) {
            RbContext.WPS -> WPS
            RbContext.TREE, RbContext.MAINMENU -> TREE
            RbContext.STD, RbContext.LIST -> STANDARD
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
