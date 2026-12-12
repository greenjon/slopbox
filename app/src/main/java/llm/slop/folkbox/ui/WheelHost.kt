/*
 * Folkbox - https://github.com/greenjon/folkbox
 * Copyright (C) 2026 greenjon and the Folkbox contributors
 *
 * Derived from Rockbox (https://www.rockbox.org/): apps/gui/list.c,
 * apps/menu.c, apps/tree.c and apps/root_menu.c, by the Rockbox contributors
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

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.activity.OnBackPressedDispatcher
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.media3.session.MediaController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import llm.slop.folkbox.FolkboxSettings
import llm.slop.folkbox.SettingsStore
import llm.slop.folkbox.Talk

/** A screen's use of the wheel: its Rockbox context, and its actions (true when handled). */
class WheelHandler(val context: RbContext, var onAction: (act: Act, data: Int) -> Boolean)

/**
 * The click wheel's side of the app: whether it's on, the screen handlers,
 * Rockbox's action lookup, and what the standard list and tree contexts do
 * for screens that don't handle an action themselves.
 */
class WheelHost {
    /** The Click Wheel setting, with TalkBack off (TalkBack has its own way round the screen). */
    var on by mutableStateOf(false)
        internal set

    private val keymap = Keymap()
    private val handlers = mutableListOf<WheelHandler>()

    /** Where the cursor was on each screen of the stack (depth, screen), to put it back on return. */
    internal val memory = mutableMapOf<Pair<Int, Screen>, MutableMap<Any?, Pair<Int, Int>>>()

    /** The screen's cursor, given to the screen by [ProvideWheel]. */
    internal var page = ListCursor(null)

    internal lateinit var ctx: Context
    internal lateinit var nav: Nav
    internal lateinit var scope: CoroutineScope
    internal var controller: MediaController? = null
    internal var back: OnBackPressedDispatcher? = null

    fun push(h: WheelHandler) { handlers += h }
    fun remove(h: WheelHandler) { handlers.remove(h) }

    /** A button event from the wheel; [data] is the wheel's speed for scroll events. */
    fun button(code: Int, data: Int = 0) {
        val h = handlers.lastOrNull()
        val act = keymap.action(h?.context ?: RbContext.TREE, code)
        if (act == Act.NONE || act == Act.UNKNOWN) return
        if (h?.onAction?.invoke(act, data) != true) standard(act, data)
        // Like the Rockbox screens that call action_wait_for_release(): once a press has
        // taken us somewhere, the rest of it (its release, more repeats) does nothing there.
        if (act in LEAVES) keymap.waitForRelease()
    }

    /**
     * A corner key: what holding Select ([context]) or Menu does here, at once. The top
     * screen gets it first, as its own context's action, as a held button would give.
     */
    fun hotkey(context: Boolean) {
        val h = handlers.lastOrNull()
        val wps = h?.context == RbContext.WPS
        val act = when {
            context -> if (wps) Act.WPS_CONTEXT else Act.STD_CONTEXT
            else -> if (wps) Act.WPS_QUICKSCREEN else Act.STD_QUICKSCREEN
        }
        if (h?.onAction?.invoke(act, 0) != true) standard(act, 0)
    }

    private fun standard(act: Act, data: Int) {
        val list = page.active
        when (act) {
            Act.STD_PREV, Act.STD_PREVREPEAT, Act.STD_NEXT, Act.STD_NEXTREPEAT -> {
                val n = WheelMotion.acceleration(data) * (if (act == Act.STD_PREV || act == Act.STD_PREVREPEAT) -1 else 1)
                // gui_synclist_do_button(): no wraparound on repeats.
                val wrap = (act == Act.STD_PREV || act == Act.STD_NEXT) &&
                    SettingsStore.get(ctx).int("list wraparound") != 0
                scope.launch {
                    val before = list.current
                    list.move(n, wrap)
                    val now = list.current
                    if (now != null && now !== before && SettingsStore.get(ctx).int("talk menu") != 0) Talk.say(ctx, listOf(now.text))
                }
            }
            Act.STD_OK -> list.select()
            Act.STD_CONTEXT -> list.context()
            Act.STD_CANCEL -> back?.let { if (it.hasEnabledCallbacks()) it.onBackPressed() }
            // menu.c / tree.c: Menu goes to the main menu; in the main menu, back where it came from.
            Act.STD_MENU, Act.WPS_MENU -> if (nav.top == Screen.MainMenu) nav.toPrevious() else nav.toRoot()
            Act.STD_QUICKSCREEN, Act.WPS_QUICKSCREEN ->
                if (nav.top != Screen.QuickScreen && nav.top != Screen.Shortcuts) openQuick(ctx, nav)
            // GO_TO_PREVIOUS_MUSIC: the While Playing Screen when there's something to play.
            Act.TREE_WPS -> if ((controller?.mediaItemCount ?: 0) > 0) nav.toNowPlaying()
            Act.TREE_STOP, Act.WPS_STOP -> controller?.let { it.pause(); it.seekTo(0) }
            else -> {}
        }
    }

    private companion object {
        val LEAVES = setOf(Act.STD_OK, Act.STD_CANCEL, Act.STD_CONTEXT, Act.STD_MENU, Act.STD_QUICKSCREEN,
            Act.TREE_WPS, Act.WPS_BROWSE, Act.WPS_CONTEXT, Act.WPS_MENU, Act.WPS_QUICKSCREEN,
            Act.BMS_DELETE, Act.YESNO_ACCEPT, Act.PS_EXIT, Act.PLA_UP)
    }
}

val LocalWheelHost = staticCompositionLocalOf<WheelHost?> { null }

/** Whether the click wheel drives the app (for drawing the cursor). */
@Composable
fun wheelOn(): Boolean = LocalWheelHost.current?.on == true

/** Handle the wheel's actions on this screen, in Rockbox [context]; return false to leave one to the standard lists. */
@Composable
fun WheelContext(context: RbContext, onAction: (act: Act, data: Int) -> Boolean) {
    val host = LocalWheelHost.current ?: return
    val latest by rememberUpdatedState(onAction)
    DisposableEffect(host, context) {
        val h = WheelHandler(context) { a, d -> latest(a, d) }
        host.push(h)
        onDispose { host.remove(h) }
    }
}

/**
 * Gives [content] (one screen) its list cursor, and places the cursor once
 * the screen's lines are laid out.
 */
@Composable
fun ProvideWheel(host: WheelHost, depth: Int, screen: Screen, content: @Composable () -> Unit) {
    val key = depth to screen
    val cursor = remember(key) {
        // Deeper screens are behind us now (or ahead, new): forget where they were.
        host.memory.keys.removeAll { it.first > depth }
        ListCursor(null, memory = host.memory.getOrPut(key) { mutableMapOf() }).also { it.restoreTo = it.memory[null] }
    }
    androidx.compose.runtime.SideEffect { host.page = cursor }
    androidx.compose.runtime.CompositionLocalProvider(LocalListCursor provides cursor) { content() }
    LaunchedEffect(cursor, host.on) {
        if (!host.on) return@LaunchedEffect
        launch {
            // Like Rockbox, a menu keeps its selection while you're in a submenu.
            snapshotFlow { cursor.active.current }.collect { cursor.active.let { a -> a.saved()?.let { cursor.memory[a.key] = it } } }
        }
        snapshotFlow { Triple(cursor.version, cursor.child, cursor.child?.version) }.collect {
            androidx.compose.runtime.withFrameNanos { }
            cursor.active.place()
        }
    }
}

/** Keeps [WheelHost.on] in step with the Click Wheel setting and TalkBack. */
@Composable
fun TrackWheelSetting(host: WheelHost) {
    val ctx = LocalContext.current
    var setting by remember { mutableIntStateOf(SettingsStore.get(ctx).int(FolkboxSettings.WHEEL)) }
    var talkBack by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val store = SettingsStore.get(ctx)
        val l: () -> Unit = { setting = store.int(FolkboxSettings.WHEEL) }
        store.addListener(l)
        val am = ctx.getSystemService(AccessibilityManager::class.java)
        talkBack = am.isTouchExplorationEnabled
        val t = AccessibilityManager.TouchExplorationStateChangeListener { talkBack = it }
        am.addTouchExplorationStateChangeListener(t)
        onDispose { store.removeListener(l); am.removeTouchExplorationStateChangeListener(t) }
    }
    host.on = setting != 0 && !talkBack
}

/**
 * The screen and the wheel: the wheel below in portrait; in landscape at the
 * side Wheel Side in Landscape picks, or not at all. [screen] is one piece
 * with its own size, so a theme can take it over later (docs/skin-plan.md).
 */
@Composable
fun WheelFrame(host: WheelHost, screen: @Composable () -> Unit) {
    if (!host.on) { screen(); return }
    val ctx = LocalContext.current
    val store = remember { SettingsStore.get(ctx) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth
        val h = maxHeight
        val landscape = w > h
        val side = store.int(FolkboxSettings.WHEEL_SIDE) // 0 right, 1 left, 2 none
        val sens = WheelMotion.STEP_DEGREES.getOrElse(store.int(FolkboxSettings.WHEEL_SENSITIVITY)) { 15f }
        when {
            !landscape -> Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) { screen() }
                val d = min(w * 0.8f, h * 0.42f)
                Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                    ClickWheelWithKeys(host, sens, Modifier.size(d))
                }
            }
            side == 2 -> screen()
            else -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Start) {
                val d = min(h * 0.85f, w * 0.42f)
                val wheel = @Composable {
                    Box(Modifier.fillMaxHeight().padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                        ClickWheelWithKeys(host, sens, Modifier.size(d))
                    }
                }
                if (side == 1) wheel()
                Box(Modifier.weight(1f).fillMaxHeight()) { screen() }
                if (side == 0) wheel()
            }
        }
    }
}
