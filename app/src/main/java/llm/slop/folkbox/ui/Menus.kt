/*
 * Folkbox - https://github.com/greenjon/folkbox
 * Copyright (C) 2026 greenjon and the Folkbox contributors
 *
 * Derived from Rockbox (https://www.rockbox.org/):
 *   apps/gui/quickscreen.c - Copyright (C) 2008 by Jonathan Gordon
 *   apps/playlist_viewer.c - Copyright (C) 2003 Hardeep Sidhu
 * and the other Rockbox contributors (third_party/rockbox/docs/CREDITS).
 *
 * This program is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by the Free
 * Software Foundation; either version 2 of the License, or (at your option)
 * any later version.
 *
 * SPDX-License-Identifier: GPL-2.0-or-later
 */
package llm.slop.folkbox.ui

import llm.slop.folkbox.tr
import llm.slop.folkbox.R
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.width
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import kotlinx.coroutines.delay
import llm.slop.folkbox.Engine

// ---- Playlist viewer -------------------------------------------------------

@Composable
fun PlaylistScreen(controller: MediaController?, nav: Nav) {
    var version by remember { mutableIntStateOf(0) }
    var current by remember { mutableIntStateOf(controller?.currentMediaItemIndex ?: 0) }
    var menuFor by remember { mutableStateOf<Int?>(null) }
    // Rockbox playlist viewer Move: pick a track, then where it goes.
    var moving by remember { mutableStateOf<Int?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val store = remember { llm.slop.folkbox.SettingsStore.get(ctx) }
    val showIcons = store.int("playlist viewer icons") != 0
    val items: List<MediaItem> = remember(controller, version) {
        controller?.let { c -> (0 until c.mediaItemCount).map { c.getMediaItemAt(it) } } ?: emptyList()
    }
    LaunchedEffect(controller) {
        while (controller != null) {
            current = controller.currentMediaItemIndex
            delay(500)
        }
    }

    var saving by remember { mutableStateOf(false) }
    BackHandler(enabled = menuFor != null || saving) { menuFor = null; saving = false }
    // playlist_viewer.c: Cancel while moving a track drops the move rather than leaving.
    BackHandler(enabled = moving != null && menuFor == null && !saving) { moving = null }
    if (saving) { SavePlaylistScreen(onDone = { saving = false }); return }
    menuFor?.let { i ->
        val item = items.getOrNull(i) ?: run { menuFor = null; return }
        ViewerTrackMenu(item, nav,
            onBack = { menuFor = null; version++ },
            onRemove = { controller?.removeMediaItem(i); menuFor = null; version++ },
            onMove = { moving = i; menuFor = null },
            onShuffle = { llm.slop.folkbox.SlopPlayer.current?.reshuffle(); menuFor = null; version++ },
            onSave = { menuFor = null; saving = true },
            onSort = { menuFor = null; version++ },
        )
        return
    }

    val listState = rememberLazyListState((current - 3).coerceAtLeast(0))
    // Folkbox: swipe a line left to remove it (with Undo); drag its ≡ handle to move it.
    var undo by remember { mutableStateOf<Pair<Int, MediaItem>?>(null) }
    LaunchedEffect(undo) { if (undo != null) { delay(5000); undo = null } }
    var dragFrom by remember { mutableStateOf<Int?>(null) }
    var dragDy by remember { mutableStateOf(0f) }
    var rowPx by remember { mutableIntStateOf(1) }
    val haptics = rememberHaptics()
    val say = rememberSay()
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        TitleBar(if (moving != null) store.catalog.str("LANG_MOVE") else tr(R.string.browse_playlist_title, items.size),
            onBack = { if (moving != null) moving = null else nav.pop() })
        if (items.isEmpty()) ListNote(tr(R.string.browse_playlist_empty))
        RockList(Modifier.fillMaxSize(), state = listState) {
            itemsIndexed(items, key = { i, it -> "${it.mediaId}#$i#$version" }) { i, item ->
                var dx by remember { mutableStateOf(0f) }
                val lifted = dragFrom == i
                Box(
                    Modifier
                        .onSizeChanged { rowPx = maxOf(it.height, 1) }
                        .zIndex(if (lifted) 1f else 0f)
                        .graphicsLayer {
                            translationX = dx
                            translationY = if (lifted) dragDy else 0f
                            alpha = if (dx < 0) (1f + dx / size.width).coerceIn(0.3f, 1f) else 1f
                        }
                        .pointerInput(i, version) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    if (dx < -size.width * 0.35f && controller != null && moving == null) {
                                        haptics.press()
                                        undo = i to item
                                        controller.removeMediaItem(i)
                                        version++
                                    }
                                    dx = 0f
                                },
                                onDragCancel = { dx = 0f },
                            ) { ch, d -> ch.consume(); dx = (dx + d).coerceAtMost(0f) }
                        },
                ) {
                    RockRow(
                        trackLabel(ctx, item, i),
                        icon = if (!showIcons) null else if (i == current) G.Cursor else G.TangoNote,
                        selected = lifted || (if (moving != null) i == moving else i == current),
                        onLongClick = { menuFor = i },
                        // TalkBack can't swipe a line away or drag its handle.
                        actions = if (controller == null || moving != null) emptyList() else listOfNotNull(
                            CustomAccessibilityAction(say.remove) {
                                undo = i to item; controller.removeMediaItem(i); version++; true
                            },
                            if (i > 0) CustomAccessibilityAction(say.moveUp) {
                                controller.moveMediaItem(i, i - 1); version++; true
                            } else null,
                            if (i < items.lastIndex) CustomAccessibilityAction(say.moveDown) {
                                controller.moveMediaItem(i, i + 1); version++; true
                            } else null,
                        ),
                    ) {
                        val m = moving
                        if (m != null) {
                            controller?.moveMediaItem(m, i)
                            moving = null
                            version++
                        } else {
                            controller?.run { seekTo(i, 0); play() }
                            nav.pop()
                        }
                    }
                    // The move handle (TalkBack has Move Item Up and Down instead).
                    Box(
                        Modifier.align(Alignment.CenterEnd).width(52.dp).fillMaxHeight()
                            .clearAndSetSemantics {}
                            .pointerInput(i, version) {
                                detectDragGestures(
                                    onDragStart = { dragFrom = i; dragDy = 0f; haptics.press() },
                                    onDragEnd = {
                                        val from = dragFrom
                                        if (from != null && controller != null) {
                                            val to = (from + (dragDy / rowPx).roundToInt()).coerceIn(0, items.lastIndex)
                                            if (to != from) { controller.moveMediaItem(from, to); version++ }
                                        }
                                        dragFrom = null; dragDy = 0f
                                    },
                                    onDragCancel = { dragFrom = null; dragDy = 0f },
                                ) { ch, d ->
                                    ch.consume()
                                    val before = (dragDy / rowPx).roundToInt()
                                    dragDy += d.y
                                    if ((dragDy / rowPx).roundToInt() != before) haptics.tick()
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("≡", style = Cabbie.body.copy(fontSize = 26.sp,
                            color = if (lifted || i == current) Cabbie.selectorText else Cabbie.Dim))
                    }
                }
            }
        }
    }
    undo?.let { (at, item) ->
        Row(
            Modifier.align(Alignment.BottomCenter).padding(12.dp).fillMaxWidth().height(52.dp)
                .background(Cabbie.Panel, androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                .padding(horizontal = 16.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(tr(R.string.browse_removed, name(item)), Modifier.weight(1f), style = Cabbie.body, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            BasicText(tr(R.string.browse_undo), Modifier.clickable(role = Role.Button) {
                controller?.addMediaItem(at.coerceAtMost(controller.mediaItemCount), item)
                undo = null
                version++
            }.padding(8.dp), style = Cabbie.body.copy(color = Cabbie.Gold, fontWeight = FontWeight.Bold))
        }
    }
    }
}

private fun name(item: MediaItem?): String =
    item?.mediaMetadata?.title?.toString()?.takeIf { it.isNotEmpty() } ?: item?.mediaId ?: ""

// ---- Quick Screen ----------------------------------------------------------

/** The quick screen's four settings ("qs top", "qs left", "qs right", "qs bottom"); null where there's none. */
internal class QuickItems(
    val top: llm.slop.folkbox.RbSetting?, val left: llm.slop.folkbox.RbSetting?,
    val right: llm.slop.folkbox.RbSetting?, val bottom: llm.slop.folkbox.RbSetting?,
) {
    /**
     * For a theme's %QT %Qt %QR %Qr %QB %Qb %QL %Ql (skin_tokens.c get_qs_token_value()): each
     * item's name and value, keyed T, R, B, L; Rockbox shows "ERR" for an item with no setting.
     */
    fun tags(store: llm.slop.folkbox.SettingsStore): Map<Char, Pair<String, String>> =
        mapOf('T' to top, 'R' to right, 'B' to bottom, 'L' to left).mapValues { (_, st) ->
            if (st == null) "ERR" to "ERR" else st.title to st.label(store.int(st)).trim()
        }
}

/** The quick screen's settings, as of now: the composition is redone when a setting changes. */
@Composable
internal fun rememberQuickItems(store: llm.slop.folkbox.SettingsStore): QuickItems {
    var rev by remember { mutableIntStateOf(0) }
    androidx.compose.runtime.DisposableEffect(store) {
        val l: () -> Unit = { rev++ }
        store.addListener(l)
        onDispose { store.removeListener(l) }
    }
    fun item(cfg: String, default: String): llm.slop.folkbox.RbSetting? {
        val qs = store.catalog.byCfg[cfg] ?: return null
        val name = store.text(qs).trim().ifEmpty { default }
        if (name == "-") return null
        return store.catalog.byCfg[name]?.takeIf { it.quickscreenable }
    }
    @Suppress("UNUSED_EXPRESSION") rev
    return QuickItems(item("qs top", "-"), item("qs left", "shuffle"), item("qs right", "repeat"), item("qs bottom", "-"))
}

/**
 * Rockbox's quick screen (apps/gui/quickscreen.c): the settings chosen as
 * "qs top", "qs left", "qs right" and "qs bottom" (default: Shuffle left,
 * Repeat right). With its touchscreen rule: a tap in the top, left, right or
 * bottom third changes that item (top and right to the next value, left and
 * bottom to the previous); a tap anywhere else leaves.
 *
 * A theme whose status bar has %QT draws it itself (quickscreen_set_skinned()):
 * then this draws nothing, and takes the taps that miss the status bar's touch
 * regions, by where they land on the LCD.
 */
@Composable
fun QuickScreen(@Suppress("UNUSED_PARAMETER") controller: MediaController?, nav: Nav) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val store = remember { llm.slop.folkbox.SettingsStore.get(ctx) }
    val qs = rememberQuickItems(store)
    val top = qs.top
    val left = qs.left
    val right = qs.right
    val bottom = qs.bottom

    // Rockbox option_select_next_val(): step through the values, wrapping
    // unless the setting says F_NO_WRAP.
    val haptics = rememberHaptics()
    fun step(st: llm.slop.folkbox.RbSetting?, previous: Boolean) {
        st ?: return
        val labels = st.labels
        val i = labels.indexOfFirst { it.first == store.int(st) }.coerceAtLeast(0)
        val noWrap = st.flags and 0x1000L != 0L
        val j = if (previous) (if (i == 0) (if (noWrap) 0 else labels.lastIndex) else i - 1)
            else (if (i == labels.lastIndex) (if (noWrap) i else 0) else i + 1)
        if (labels[j].first != store.int(st)) haptics.tick()
        store.set(st, labels[j].first)
    }
    // quickscreen_touchscreen_button(): a third of the way in from an edge, else leave.
    fun tap(col: Int, row: Int) = when {
        row == 0 && col == 1 -> step(top, false)
        row == 2 && col == 1 -> step(bottom, true)
        row == 1 && col == 0 -> step(left, true)
        row == 1 && col == 2 -> step(right, false)
        else -> nav.pop()
    }
    fun third(v: Float, size: Float) = when { v < size / 3f -> 0; v > 2 * size / 3f -> 2; else -> 1 }

    // The click wheel: Rockbox's Quick Screen keymap (button_context_quickscreen).
    WheelContext(RbContext.QUICKSCREEN) { a, _ ->
        when (a) {
            Act.QS_TOP -> step(top, false)
            Act.QS_DOWN -> step(bottom, true)
            Act.QS_LEFT -> step(left, true)
            Act.QS_RIGHT -> step(right, false)
            Act.QS_VOLUP, Act.QS_VOLDOWN -> ctx.getSystemService(android.media.AudioManager::class.java)
                .adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
                    if (a == Act.QS_VOLUP) android.media.AudioManager.ADJUST_RAISE else android.media.AudioManager.ADJUST_LOWER,
                    android.media.AudioManager.FLAG_SHOW_UI)
            Act.STD_CANCEL -> nav.pop()
            // QUICKSCREEN_GOTO_SHORTCUTS_MENU
            Act.STD_CONTEXT -> { nav.pop(); nav.push(Screen.Shortcuts) }
            else -> return@WheelContext false
        }
        true
    }

    val theme = LocalTheme.current
    val skinned = theme?.sbs?.drawsQuickScreen == true
    if (skinned) {
        val onTap by androidx.compose.runtime.rememberUpdatedState { x: Float, y: Float ->
            tap(third(x, theme!!.sbs.width.toFloat()), third(y, theme.sbs.height.toFloat()))
        }
        androidx.compose.runtime.DisposableEffect(theme) {
            val l: (Float, Float) -> Unit = { x, y -> onTap(x, y) }
            theme!!.lcdTap = l
            onDispose { if (theme.lcdTap === l) theme.lcdTap = null }
        }
        // toggle_theme() clears the title: %Lt has none here.
        androidx.compose.runtime.SideEffect { theme!!.title = "" }
    }

    Column(Modifier.fillMaxSize()) {
        if (!skinned) TitleBar(tr(R.string.browse_quick_screen), onBack = { nav.pop() })
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()
            .then(if (skinned) Modifier else Modifier.pointerInput(top, left, right, bottom) {
                detectTapGestures { o -> tap(third(o.x, size.width.toFloat()), third(o.y, size.height.toFloat())) }
            })) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { QsItem(top, store, skinned) { step(top, false) } }
                Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { QsItem(left, store, skinned) { step(left, true) } }
                    Box(Modifier.weight(1f))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { QsItem(right, store, skinned) { step(right, false) } }
                }
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { QsItem(bottom, store, skinned) { step(bottom, true) } }
            }
        }
    }
}

/**
 * One quick screen item: the setting's name and its value. The screen takes
 * taps by where they land; TalkBack gets [onStep] on the item itself. When the
 * theme draws the quick screen ([hidden]), the item is only there for TalkBack.
 */
@Composable
private fun QsItem(st: llm.slop.folkbox.RbSetting?, store: llm.slop.folkbox.SettingsStore, hidden: Boolean, onStep: () -> Unit) {
    st ?: return
    val value = st.label(store.int(st)).trim()
    if (hidden) {
        Box(Modifier.fillMaxSize().semantics {
            role = Role.Button
            contentDescription = "${st.title}, $value"
            onClick { onStep(); true }
        })
        return
    }
    Column(
        Modifier.semantics(mergeDescendants = true) { role = Role.Button; onClick { onStep(); true } },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BasicText(st.title, style = Cabbie.body.copy(textAlign = TextAlign.Center))
        BasicText(value, style = Cabbie.body.copy(color = Cabbie.SelTop, textAlign = TextAlign.Center))
    }
}
