/*
 * Folkbox - https://github.com/greenjon/folkbox
 * Copyright (C) 2026 greenjon and the Folkbox contributors
 *
 * Derived from Rockbox (https://www.rockbox.org/):
 *   cabbiev2 theme by Johannes Voggenthaler, Apoo Maha, Marc Guay, Alex Vanderpol,
 *   Jerry Lange, Keith Perri, Mark Fawcus and Marianne Arnold, based on Cabbie
 *   by Yohann Misquitta (Rockbox wps/cabbiev2); icons after the Tango icon set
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

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.composed
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** The bar above a list: back button, title, optional actions on the right. */
@Composable
fun TitleBar(
    title: String,
    onBack: (() -> Unit)?,
    /** Drawn instead of [title] when given (e.g. the Files breadcrumbs); fills the middle. */
    titleContent: (@Composable RowScope.() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    // A theme's status bar with %Lt draws the title itself (sb_skin_has_title()); otherwise the
    // bar stays at the top of its UI viewport.
    val theme = LocalTheme.current
    if (theme != null && theme.sbs.hasTitle) {
        androidx.compose.runtime.SideEffect { theme.title = title }
        return
    }
    // Otherwise the title is the list's first line (draw_title()), with the menu's icon; a tap goes back.
    val lists = LocalThemeLists.current
    if (theme != null && lists != null) {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val showIcons = llm.slop.folkbox.SettingsStore.get(ctx).int("show icons") != 0
        val back = rememberSay().back
        Box(Modifier.fillMaxWidth()
            .themedLine(lists, listOf(title), theme.titleIcon, showIcons, false, null, false, title = true)
            .then(if (onBack != null) Modifier.clickable(onClickLabel = back, onClick = onBack) else Modifier)
            .semantics { heading(); contentDescription = title })
        return
    }
    // Folkbox Navigation at Bottom: hand the bar to the app, which draws it at the bottom.
    if (theme == null && Cabbie.palette.bottomNav) {
        val token = remember { Any() }
        val bar by androidx.compose.runtime.rememberUpdatedState<@Composable () -> Unit>({
            Column {
                Box(Modifier.fillMaxWidth().height(1.dp).background(Cabbie.Separator))
                TitleRow(title, onBack, titleContent, actions)
            }
        })
        androidx.compose.runtime.SideEffect { BottomNav.show(token) { bar() } }
        androidx.compose.runtime.DisposableEffect(token) { onDispose { BottomNav.hide(token) } }
        return
    }
    Column {
        TitleRow(title, onBack, titleContent, actions)
        Box(Modifier.fillMaxWidth().height(1.dp).background(Cabbie.Separator))
    }
}

/** Where a screen's title bar goes with Navigation at Bottom; [App] draws [bar]. */
object BottomNav {
    var bar by androidx.compose.runtime.mutableStateOf<(@Composable () -> Unit)?>(null)
        private set
    private var owner: Any? = null
    fun show(token: Any, content: @Composable () -> Unit) {
        if (owner === token && bar != null) return
        owner = token; bar = content
    }
    fun hide(token: Any) { if (owner === token) { owner = null; bar = null } }
}

@Composable
private fun TitleRow(
    title: String,
    onBack: (() -> Unit)?,
    titleContent: (@Composable RowScope.() -> Unit)?,
    actions: @Composable RowScope.() -> Unit,
) {
        Row(
            Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                val back = rememberSay().back
                Box(Modifier.size(48.dp).clickable(role = Role.Button, onClick = onBack)
                    .semantics { contentDescription = back }, contentAlignment = Alignment.Center) {
                    Glyph(G.Back, Modifier.size(22.dp))
                }
            } else {
                Spacer(Modifier.width(12.dp))
            }
            if (titleContent != null) titleContent() else BasicText(
                title,
                Modifier.weight(1f),
                style = Cabbie.body.copy(color = Cabbie.Text),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            actions()
        }
}

/** A square touch target holding a glyph, for title bar actions; [label] is what TalkBack says. */
@Composable
fun BarButton(g: G, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Glyph(g, Modifier.size(26.dp))
    }
}

/**
 * One list line: icon, text, optional second line. Selected (or pressed) lines
 * get the cabbiev2 gold gradient bar with black text.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RockRow(
    text: String,
    icon: G? = null,
    sub: String? = null,
    selected: Boolean = false,
    enabled: Boolean = true,
    /** Greyed but still clickable (e.g. a setting Folkbox doesn't act on yet). */
    dim: Boolean = false,
    /** Shown at the right, e.g. a value. */
    trailing: String? = null,
    onLongClick: (() -> Unit)? = null,
    /** What TalkBack calls [onLongClick]; a context menu unless given. */
    longClickLabel: String? = null,
    /** Said by TalkBack after the line, e.g. a setting's value. */
    state: String? = null,
    /** Rockbox's Say File Type word ("folder", "audio"), said after the name. */
    type: String? = null,
    /** TalkBack's stand-ins for gestures the line has (swipe to remove, drag to move). */
    actions: List<CustomAccessibilityAction> = emptyList(),
    /** Show the icon even with Show Icons off (Rockbox's folder picker does). */
    forceIcon: Boolean = false,
    /** A small line above [text], e.g. what a value is (Rockbox's two-line info items). */
    label: String? = null,
    /** Read, not acted on: not clickable (Track Info, Properties). */
    passive: Boolean = false,
    onClick: () -> Unit = {},
) {
    // Rockbox Theme Settings > Show Icons: list icons on or off everywhere.
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val showIcons = forceIcon || llm.slop.folkbox.SettingsStore.get(ctx).int("show icons") != 0
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val haptics = rememberHaptics()
    val say = rememberSay()
    // The click wheel's cursor: the line registers while it's on screen; with the wheel on,
    // the cursor (which [selected] places at first) is the highlighted line, and a touch moves it.
    val cursor = LocalListCursor.current
    val wheel = wheelOn() && cursor != null
    val row = if (cursor != null) remember(cursor) { ListCursor.Row() } else null
    if (row != null) {
        row.item = LocalLazyIndex.current
        row.enabled = enabled
        row.text = text
        row.onClick = onClick
        row.onLongClick = onLongClick
        androidx.compose.runtime.DisposableEffect(cursor, row) {
            cursor!!.register(row, selected)
            onDispose { cursor.unregister(row) }
        }
        androidx.compose.runtime.LaunchedEffect(pressed) { if (pressed && wheel) cursor!!.current = row }
    }
    val hit = (if (wheel) cursor!!.current === row || pressed else selected || pressed) && enabled
    // Rockbox Line Selector Type: a bar (inverse, solid or gradient), or Pointer (a cursor, no bar).
    val selBrush = Cabbie.selector
    val bar = hit && selBrush != null
    val pointer = hit && selBrush == null
    val color = when {
        !enabled || (dim && !bar) -> Cabbie.Dim
        bar -> Cabbie.selectorText
        else -> Cabbie.Text
    }
    // In a theme's UI viewport: a Rockbox list line in the theme's font, selector and icons.
    val lists = LocalThemeLists.current
    Column {
        Row(
            Modifier
                .then(if (row != null) Modifier
                    .bringIntoViewRequester(row.bring)
                    .onGloballyPositioned { row.top = it.positionInRoot().y } else Modifier)
                .fillMaxWidth()
                .then(if (lists != null) lists.theme.listCfg.let { cfg ->
                    // A theme whose status bar draws list items (%Lb) draws this line; else Rockbox's own way.
                    // Rockbox skins only one-line lists (skinlist_is_configured()); a line with more
                    // (a label, a second line, a value) is drawn the usual way.
                    if (cfg != null && label == null && sub == null && trailing == null) {
                        // Show Icons off: Rockbox's lists have no icon callback, so %LI gives none.
                        // list-skinned.c: a plain list's column is 1, its row the line; a tiled one's, its place in the grid.
                        val n = LocalLazyIndex.current.coerceAtLeast(0)
                        val item = llm.slop.folkbox.skin.ListItem(text, if (icon != null && showIcons) icon.rbIcon() else -1,
                            n, hit, n, if (cfg.tile) 0 else 1)
                        // After drawing, Rockbox's %LT and the like give the selected item (skinlist_draw()).
                        if (hit) androidx.compose.runtime.SideEffect { lists.theme.listItem = item }
                        Modifier.themedItem(lists, cfg, item)
                    }
                    else Modifier.themedLine(lists, listOfNotNull(label, text, sub),
                        if (icon != null && showIcons) icon.rbIcon() else -1, showIcons, hit, trailing, !enabled || dim)
                }
                else Modifier.heightIn(min = 56.dp * Cabbie.scale.coerceAtLeast(1f))
                    .then(if (bar) Modifier.background(selBrush!!) else Modifier))
                // A line only read (passive) isn't a button: TalkBack reads it as text, not "disabled".
                .then(if (passive) Modifier.semantics(mergeDescendants = true) {} else Modifier.combinedClickable(
                    interactionSource = source,
                    indication = null,
                    enabled = enabled,
                    onLongClick = onLongClick?.let { l -> { haptics.press(); l() } },
                    onLongClickLabel = if (onLongClick != null) longClickLabel ?: say.contextMenu else null,
                    onClick = onClick,
                ))
                .semantics {
                    if (selected) this.selected = true
                    val states = listOfNotNull(state, if (dim) say.notUsed else null)
                    if (states.isNotEmpty()) stateDescription = states.joinToString(", ")
                    // A themed line is drawn, not text: it says what the text would.
                    if (type != null || lists != null || label != null)
                        contentDescription = listOfNotNull(label, text, sub, trailing, type).joinToString(", ")
                    if (actions.isNotEmpty()) customActions = actions
                }
                .then(if (lists == null) Modifier.padding(horizontal = 12.dp, vertical = 6.dp) else Modifier),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (lists != null) return@Row
            if (selBrush == null) Box(Modifier.size(width = 18.dp, height = 24.dp)) {
                if (pointer) Glyph(G.Cursor, Modifier.matchParentSize())
            }
            if (icon != null && showIcons) Glyph(icon, Modifier.size(32.dp * Cabbie.scale.coerceAtLeast(1f)))
            Column(Modifier.weight(1f)) {
                if (label != null) BasicText(label, style = Cabbie.small.copy(color = if (bar) Cabbie.selectorText else Cabbie.Dim),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                // A value being read is shown whole; a line to pick fits on one.
                BasicText(text, style = Cabbie.body.copy(color = color), maxLines = if (passive) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis)
                if (sub != null) {
                    BasicText(
                        sub,
                        style = Cabbie.small.copy(color = if (bar) Cabbie.selectorText else Cabbie.Dim),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailing != null) BasicText(trailing, style = Cabbie.body.copy(color = color), maxLines = 1)
        }
        // Rockbox Line Separator: Auto ("list separator height..+&touchscreen: auto") is 1 dp, Off none.
        val px = Cabbie.palette.separatorPx
        if (px != 0 && lists == null) {
            val h = if (px < 0) 1.dp else with(androidx.compose.ui.platform.LocalDensity.current) { px.toDp() }
            Box(Modifier.fillMaxWidth().height(h).background(Cabbie.Separator.copy(alpha = if (px < 0) 0.5f else 1f)))
        }
    }
}

/** Centered grey message for empty or loading lists. */
@Composable
fun ListNote(text: String) {
    // In a theme, a line of the theme's text, as Rockbox puts a message in the UI viewport.
    LocalThemeLists.current?.let { lists ->
        Box(Modifier.fillMaxWidth().themedLine(lists, listOf(text), -1, false, false, null, false)
            .semantics { contentDescription = text })
        return
    }
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        BasicText(text, style = Cabbie.small.copy(color = Cabbie.Dim))
    }
}

/** The Rockbox icon (enum themable_icons) a list glyph stands for, in a theme's iconset. */
internal fun G.rbIcon(): Int = when (this) {
    G.Folder, G.TangoFolder -> llm.slop.folkbox.skin.Icons.FOLDER
    G.TangoNote, G.Volume -> llm.slop.folkbox.skin.Icons.AUDIO
    G.ListQ, G.ListC -> llm.slop.folkbox.skin.Icons.PLAYLIST
    // The wrench: Folkbox's mark for submenus and for config files alike, as its own lists draw them.
    G.Config -> llm.slop.folkbox.skin.Icons.CONFIG
    G.Cursor -> llm.slop.folkbox.skin.Icons.MENU_SETTING
    G.Back -> llm.slop.folkbox.skin.Icons.REVERSE_CURSOR
    G.Play, G.Pause, G.Stop, G.Next, G.Prev -> llm.slop.folkbox.skin.Icons.WPS
    else -> llm.slop.folkbox.skin.Icons.MENU_FUNCTIONCALL
}

/**
 * A list line drawn by [ThemeLists.look] at the LCD's pixels and scaled up as the theme is:
 * [lines] one per line height, [icon] -1 for none, [selected] with the theme's selector.
 */
internal fun Modifier.themedLine(lists: ThemeLists, lines: List<String>, icon: Int, showIcons: Boolean,
                                 selected: Boolean, right: String?, dim: Boolean, title: Boolean = false): Modifier = composed {
    val look = lists.look
    val k = lists.scale
    val h = look.height(lines.size.coerceAtLeast(1))
    val density = androidx.compose.ui.platform.LocalDensity.current
    height(with(density) { (h * k).toDp() }).drawWithCache {
        val w = (size.width / k).toInt().coerceAtLeast(1)
        val px = look.draw(w, h, lines, icon, showIcons, selected, right, dim, title)
        val image = android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888)
            .asImageBitmap()
        onDrawBehind {
            drawImage(image, androidx.compose.ui.unit.IntOffset.Zero, androidx.compose.ui.unit.IntSize(w, h),
                androidx.compose.ui.unit.IntOffset.Zero,
                androidx.compose.ui.unit.IntSize(Math.round(w * k), Math.round(h * k)),
                filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
        }
    }
}

/**
 * A list item drawn by the theme's status bar (%Lb, skinlist_draw()): its labelled viewports for
 * this item, [number] its place in the list. A tiled list's items come one to a line here.
 */
internal fun Modifier.themedItem(lists: ThemeLists, cfg: llm.slop.folkbox.skin.ListCfg,
                                 item: llm.slop.folkbox.skin.ListItem): Modifier = composed {
    val k = lists.scale
    val h = if (cfg.height > 0) cfg.height else lists.look.lineHeight
    val density = androidx.compose.ui.platform.LocalDensity.current
    height(with(density) { (h * k).toDp() }).drawWithCache {
        val full = (size.width / k).toInt().coerceAtLeast(1)
        val w = if (cfg.tile && cfg.width > 0) minOf(cfg.width, full) else full
        val px = lists.theme.items.renderItem(cfg, item, w, h, System.currentTimeMillis())
        val image = android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888)
            .asImageBitmap()
        onDrawBehind {
            drawImage(image, androidx.compose.ui.unit.IntOffset.Zero, androidx.compose.ui.unit.IntSize(w, h),
                androidx.compose.ui.unit.IntOffset.Zero,
                androidx.compose.ui.unit.IntSize(Math.round(w * k), Math.round(h * k)),
                filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
        }
    }
}

/**
 * [text] as Rockbox's putsxy() draws it on a theme's LCD: the theme's font and text colour at its
 * pixels, or with [inverse] the background colour on the foreground (DRMODE_INVERSEVID). Without
 * a theme, [style].
 */
@Composable
internal fun RbText(text: String, style: androidx.compose.ui.text.TextStyle, modifier: Modifier = Modifier,
                    inverse: Boolean = false) {
    val lists = LocalThemeLists.current
    if (lists == null) { BasicText(text, modifier, style); return }
    // Rockbox fonts rarely have the minus sign: the hyphen, as Rockbox's own strings use.
    @Suppress("NAME_SHADOWING") val text = text.replace('\u2212', '-')
    val look = lists.look
    val k = lists.scale
    val w = look.font.stringWidth(text).coerceAtLeast(1)
    val h = look.font.height.coerceAtLeast(1)
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Read as text, as BasicText is: a line's own description, where it has one, comes first.
    Box(modifier.size(with(density) { (w * k).toDp() }, with(density) { (h * k).toDp() })
        .semantics { this.text = androidx.compose.ui.text.AnnotatedString(text) }
        .drawWithCache {
            val px = IntArray(w * h) { if (inverse) look.fg or -0x1000000 else 0 }
            look.text(px, w, h, 0, 0, text, if (inverse) look.bg else look.fg, w)
            val image = android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888)
                .asImageBitmap()
            onDrawBehind {
                drawImage(image, androidx.compose.ui.unit.IntOffset.Zero, androidx.compose.ui.unit.IntSize(w, h),
                    androidx.compose.ui.unit.IntOffset.Zero,
                    androidx.compose.ui.unit.IntSize(Math.round(w * k), Math.round(h * k)),
                    filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
            }
        })
}

/** A line [lcdPx] of the theme's LCD pixels wide, in screen dp (for borders drawn as Rockbox's drawrect()). */
@Composable
internal fun ThemeLists.px(lcdPx: Int = 1): androidx.compose.ui.unit.Dp =
    with(androidx.compose.ui.platform.LocalDensity.current) { (lcdPx * scale).toDp() }
