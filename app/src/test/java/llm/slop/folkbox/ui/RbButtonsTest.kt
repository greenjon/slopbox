/*
 * Folkbox - https://github.com/greenjon/folkbox
 * Copyright (C) 2026 greenjon and the Folkbox contributors
 *
 * SPDX-License-Identifier: GPL-2.0-or-later
 */
package llm.slop.folkbox.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rockbox's iPod keymap, action lookup, button repeat and wheel driver. */
class RbButtonsTest {
    private val rep = Btn.REPEAT
    private val rel = Btn.REL

    private fun actions(ctx: RbContext, vararg buttons: Int, km: Keymap = Keymap()) =
        buttons.map { km.action(ctx, it) }

    @Test fun wpsShortPresses() {
        assertEquals(listOf(Act.UNKNOWN, Act.WPS_SKIPPREV), actions(RbContext.WPS, Btn.LEFT, Btn.LEFT or rel))
        assertEquals(listOf(Act.UNKNOWN, Act.WPS_PLAY), actions(RbContext.WPS, Btn.PLAY, Btn.PLAY or rel))
        assertEquals(listOf(Act.UNKNOWN, Act.WPS_BROWSE), actions(RbContext.WPS, Btn.SELECT, Btn.SELECT or rel))
        assertEquals(listOf(Act.UNKNOWN, Act.WPS_MENU), actions(RbContext.WPS, Btn.MENU, Btn.MENU or rel))
    }

    @Test fun wpsHeldSeekStopsOnRelease() {
        assertEquals(
            listOf(Act.UNKNOWN, Act.WPS_SEEKFWD, Act.WPS_SEEKFWD, Act.WPS_STOPSEEK),
            actions(RbContext.WPS, Btn.RIGHT, Btn.RIGHT or rep, Btn.RIGHT or rep, Btn.RIGHT or rel),
        )
    }

    @Test fun wpsHeldButtons() {
        assertEquals(Act.WPS_STOP, actions(RbContext.WPS, Btn.PLAY, Btn.PLAY or rep)[1])
        assertEquals(Act.WPS_CONTEXT, actions(RbContext.WPS, Btn.SELECT, Btn.SELECT or rep)[1])
        assertEquals(Act.WPS_QUICKSCREEN, actions(RbContext.WPS, Btn.MENU, Btn.MENU or rep)[1])
        // A release after the hold is nothing more in the WPS.
        assertEquals(Act.UNKNOWN, actions(RbContext.WPS, Btn.PLAY, Btn.PLAY or rep, Btn.PLAY or rel)[2])
    }

    @Test fun wpsWheelIsVolume() {
        assertEquals(listOf(Act.WPS_VOLUP, Act.WPS_VOLUP, Act.WPS_VOLDOWN),
            actions(RbContext.WPS, Btn.SCROLL_FWD, Btn.SCROLL_FWD or rep, Btn.SCROLL_BACK))
    }

    @Test fun treeFallsThroughToStandard() {
        assertEquals(listOf(Act.STD_NEXT, Act.STD_NEXTREPEAT, Act.STD_PREV),
            actions(RbContext.TREE, Btn.SCROLL_FWD, Btn.SCROLL_FWD or rep, Btn.SCROLL_BACK))
        assertEquals(listOf(Act.UNKNOWN, Act.STD_OK), actions(RbContext.TREE, Btn.SELECT, Btn.SELECT or rel))
        assertEquals(Act.STD_CANCEL, actions(RbContext.TREE, Btn.LEFT)[0])
        assertEquals(Act.STD_OK, actions(RbContext.TREE, Btn.RIGHT)[0])
        assertEquals(Act.STD_CONTEXT, actions(RbContext.TREE, Btn.SELECT, Btn.SELECT or rep)[1])
        assertEquals(Act.STD_MENU, actions(RbContext.TREE, Btn.MENU, Btn.MENU or rel)[1])
        assertEquals(Act.STD_QUICKSCREEN, actions(RbContext.TREE, Btn.MENU, Btn.MENU or rep)[1])
        assertEquals(Act.TREE_WPS, actions(RbContext.TREE, Btn.PLAY, Btn.PLAY or rel)[1])
        assertEquals(Act.TREE_STOP, actions(RbContext.TREE, Btn.PLAY, Btn.PLAY or rep)[1])
    }

    @Test fun standardHeldPlayIsCancel() {
        assertEquals(Act.STD_CANCEL, actions(RbContext.STD, Btn.PLAY, Btn.PLAY or rep)[1])
    }

    @Test fun contextChangeEatsTheRestOfThePress() {
        val km = Keymap()
        // Left cancels on the press in a list; its release lands in the WPS and must not skip.
        assertEquals(Act.STD_CANCEL, km.action(RbContext.TREE, Btn.LEFT))
        assertEquals(Act.NONE, km.action(RbContext.WPS, Btn.LEFT or rel))
        // The next press works.
        assertEquals(Act.UNKNOWN, km.action(RbContext.WPS, Btn.LEFT))
        assertEquals(Act.WPS_SKIPPREV, km.action(RbContext.WPS, Btn.LEFT or rel))
    }

    @Test fun contextChangeLetsTheWheelThrough() {
        val km = Keymap()
        assertEquals(Act.STD_NEXT, km.action(RbContext.TREE, Btn.SCROLL_FWD))
        assertEquals(Act.WPS_VOLUP, km.action(RbContext.WPS, Btn.SCROLL_FWD))
    }

    @Test fun waitForRelease() {
        val km = Keymap()
        km.action(RbContext.WPS, Btn.SELECT)
        km.waitForRelease()
        assertEquals(Act.NONE, km.action(RbContext.WPS, Btn.SELECT or rep))
        assertEquals(Act.NONE, km.action(RbContext.WPS, Btn.SELECT or rel))
        assertEquals(Act.WPS_VOLUP, km.action(RbContext.WPS, Btn.SCROLL_FWD))
    }

    @Test fun repeatTiming() {
        assertEquals(300L, RbRepeat.intervalMs(0))
        assertEquals(160L, RbRepeat.intervalMs(1))
        assertEquals(150L, RbRepeat.intervalMs(2))
        assertEquals(50L, RbRepeat.intervalMs(12))
        assertEquals(50L, RbRepeat.intervalMs(100))
    }

    @Test fun accelerationIsOneUntil270DegreesASecond() {
        assertEquals(1, WheelMotion.acceleration(0))
        assertEquals(1, WheelMotion.acceleration(270))
        // (v / 270)^4: twice the threshold is 16 items, three times 81 (to the fixed point's rounding).
        assertTrue(WheelMotion.acceleration(540) in 14..16)
        assertTrue(WheelMotion.acceleration(810) in 70..81)
    }

    @Test fun wheelStepsEvery15Degrees() {
        val w = WheelMotion(15f)
        assertTrue(w.moveTo(0f, 0).isEmpty())
        assertTrue(w.moveTo(10f, 100).isEmpty())
        val one = w.moveTo(16f, 200)
        assertEquals(1, one.size)
        assertEquals(Btn.SCROLL_FWD, one[0].button) // first in this direction: no repeat
        val two = w.moveTo(46f, 300)
        assertEquals(2, two.size)
        assertEquals(Btn.SCROLL_FWD or rep, two[0].button)
        val back = w.moveTo(20f, 400)
        assertEquals(Btn.SCROLL_BACK, back[0].button)
    }

    @Test fun wheelWrapsAtTheTop() {
        val w = WheelMotion(15f)
        w.moveTo(350f, 0)
        val s = w.moveTo(10f, 50) // 20° clockwise across 0
        assertEquals(1, s.size)
        assertEquals(Btn.SCROLL_FWD, s[0].button)
    }

    @Test fun pauseEndsTheRepeat() {
        val w = WheelMotion(15f)
        w.moveTo(0f, 0); w.moveTo(15f, 100)
        assertEquals(Btn.SCROLL_FWD or rep, w.moveTo(30f, 200)[0].button)
        assertEquals(Btn.SCROLL_FWD, w.moveTo(45f, 600)[0].button)
    }

    @Test fun listMoveStopsOrWrapsAtTheEnds() {
        // gui_list_select_at_offset(): past an end, the end, or the other end with wraparound.
        assertEquals(3, ListCursor.target(1, 2, 5, wrap = true))
        assertEquals(4, ListCursor.target(3, 20, 5, wrap = false))
        assertEquals(0, ListCursor.target(4, 1, 5, wrap = true))
        assertEquals(0, ListCursor.target(1, -3, 5, wrap = false))
        assertEquals(4, ListCursor.target(0, -1, 5, wrap = true))
    }
}
