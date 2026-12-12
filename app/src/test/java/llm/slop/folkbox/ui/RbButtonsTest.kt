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

    @Test fun settingsScreens() {
        assertEquals(listOf(Act.SETTINGS_INC, Act.SETTINGS_INCREPEAT, Act.SETTINGS_DEC),
            actions(RbContext.SETTINGS, Btn.SCROLL_FWD, Btn.SCROLL_FWD or rep, Btn.SCROLL_BACK))
        assertEquals(Act.STD_PREV, actions(RbContext.SETTINGS, Btn.LEFT)[0])
        assertEquals(Act.STD_NEXT, actions(RbContext.SETTINGS, Btn.RIGHT)[0])
        assertEquals(listOf(Act.UNKNOWN, Act.STD_OK), actions(RbContext.SETTINGS, Btn.SELECT, Btn.SELECT or rel))
        assertEquals(Act.STD_CANCEL, actions(RbContext.SETTINGS, Btn.MENU, Btn.MENU or rel)[1])
    }

    @Test fun yesNoAcceptsOnSelectPress() {
        assertEquals(Act.YESNO_ACCEPT, actions(RbContext.YESNO, Btn.SELECT)[0])
        assertEquals(Act.STD_CANCEL, actions(RbContext.YESNO, Btn.PLAY)[0])
        // The wheel falls through to the standard map, which the screen treats as No.
        assertEquals(Act.STD_NEXT, actions(RbContext.YESNO, Btn.SCROLL_FWD)[0])
    }

    @Test fun bookmarksHeldMenuDeletes() {
        assertEquals(Act.BMS_DELETE, actions(RbContext.BOOKMARKS, Btn.MENU, Btn.MENU or rep)[1])
        assertEquals(Act.STD_MENU, actions(RbContext.BOOKMARKS, Btn.MENU, Btn.MENU or rel)[1])
        // Deleting waits for the release, so holding on deletes only one.
        val km = Keymap()
        assertEquals(Act.BMS_DELETE, actions(RbContext.BOOKMARKS, Btn.MENU, Btn.MENU or rep, km = km)[1])
        km.waitForRelease()
        assertEquals(listOf(Act.NONE, Act.NONE, Act.STD_NEXT),
            actions(RbContext.BOOKMARKS, Btn.MENU or rep, Btn.MENU or rel, Btn.SCROLL_FWD, km = km))
    }

    @Test fun quickScreen() {
        assertEquals(listOf(Act.QS_TOP, Act.QS_DOWN, Act.QS_LEFT, Act.QS_RIGHT).map { listOf(it) },
            listOf(Btn.MENU, Btn.PLAY, Btn.LEFT, Btn.RIGHT).map { actions(RbContext.QUICKSCREEN, it) })
        assertEquals(Act.STD_CANCEL, actions(RbContext.QUICKSCREEN, Btn.SELECT, Btn.SELECT or rel)[1])
        assertEquals(Act.STD_CONTEXT, actions(RbContext.QUICKSCREEN, Btn.SELECT, Btn.SELECT or rep)[1])
        assertEquals(Act.QS_VOLUP, actions(RbContext.QUICKSCREEN, Btn.SCROLL_FWD)[0])
    }

    @Test fun pitchScreen() {
        assertEquals(listOf(Act.PS_INC_SMALL, Act.PS_INC_BIG),
            actions(RbContext.PITCH, Btn.SCROLL_FWD, Btn.SCROLL_FWD or rep))
        assertEquals(listOf(Act.PS_NUDGE_LEFT, Act.PS_SLOWER, Act.PS_NUDGE_LEFTOFF),
            actions(RbContext.PITCH, Btn.LEFT, Btn.LEFT or rep, Btn.LEFT or rel))
        assertEquals(Act.PS_TOGGLE_MODE, actions(RbContext.PITCH, Btn.PLAY)[0])
        assertEquals(Act.PS_EXIT, actions(RbContext.PITCH, Btn.MENU)[0])
        assertEquals(Act.PS_RESET, actions(RbContext.PITCH, Btn.SELECT, Btn.SELECT or rep)[1])
        assertEquals(Act.PS_EXIT, actions(RbContext.PITCH, Btn.SELECT, Btn.SELECT or rel)[1])
    }

    @Test fun pluginContext() {
        assertEquals(listOf(Act.PLA_UP, Act.PLA_UP_REPEAT), actions(RbContext.PLUGIN, Btn.MENU, Btn.MENU or rep))
        assertEquals(Act.PLA_DOWN, actions(RbContext.PLUGIN, Btn.PLAY)[0])
        assertEquals(listOf(Act.PLA_SELECT, Act.PLA_SELECT_REL),
            actions(RbContext.PLUGIN, Btn.SELECT, Btn.SELECT or rel))
        assertEquals(Act.PLA_SCROLL_FWD, actions(RbContext.PLUGIN, Btn.SCROLL_FWD)[0])
        // No standard map behind it.
        assertEquals(Act.UNKNOWN, actions(RbContext.PLUGIN, Btn.MENU, Btn.MENU or rel)[1])
    }
}
