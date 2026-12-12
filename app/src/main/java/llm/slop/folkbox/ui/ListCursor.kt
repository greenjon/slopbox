/*
 * Folkbox - https://github.com/greenjon/folkbox
 * Copyright (C) 2026 greenjon and the Folkbox contributors
 *
 * Derived from Rockbox (https://www.rockbox.org/): apps/gui/list.c, by the
 * Rockbox contributors (third_party/rockbox/docs/CREDITS).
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
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos

/**
 * The click wheel's list cursor: Rockbox's selected line. Each [RockRow]
 * registers here while it's on screen, and the wheel moves among them, in
 * order down the screen, or by item for a lazy list ([lazy]), scrolling to
 * lines that aren't composed yet. The app gives each screen one; a [RockList]
 * on the screen gives its own, which then takes the wheel ([active]).
 */
@OptIn(ExperimentalFoundationApi::class)
class ListCursor(
    private val lazy: LazyListState?,
    /** Names this list among those that take turns on one screen (the Settings submenus), see [memory]. */
    val key: Any? = null,
    /**
     * The screen cursor's record of where each keyed list's cursor was ([saved]), so a submenu
     * opens where it was left, as Rockbox menus do. Shared with the [WheelHost] for the screen.
     */
    val memory: MutableMap<Any?, Pair<Int, Int>> = mutableMapOf(),
) {
    /** One registered line. */
    class Row {
        /** The item's index in a lazy list, -1 outside one. */
        var item = -1
        /** Top in the window, to order the lines of a plain column. */
        var top = 0f
        var enabled = true
        var text = ""
        var onClick: () -> Unit = {}
        var onLongClick: (() -> Unit)? = null
        val bring = BringIntoViewRequester()
    }

    private val rows = mutableListOf<Row>()
    var current by mutableStateOf<Row?>(null)

    /** Bumped when lines come and go, so a cursor can be placed once they're laid out. */
    internal var version by mutableIntStateOf(0)
        private set

    /** Where the cursor was when this screen was last shown ([saved]); it wins over a line's selected. */
    var restoreTo: Pair<Int, Int>? = null

    /**
     * Cursors of a [RockList] or a dialog on this screen ([ProvideListCursor]); the newest
     * takes the wheel, and the first gets the place to restore.
     */
    private val children = androidx.compose.runtime.mutableStateListOf<ListCursor>()
    val child: ListCursor? get() = children.lastOrNull()
    val active: ListCursor get() = child ?: this

    fun attach(c: ListCursor) {
        if (c.restoreTo == null) {
            c.restoreTo = if (c.key != null) memory[c.key] else restoreTo
            if (c.key == null) restoreTo = null
        }
        children += c
    }

    fun detach(c: ListCursor) { children.remove(c) }

    /** Rows are registered in composition order; [selected] places the cursor, as Rockbox starts a choice on its value. */
    fun register(row: Row, selected: Boolean) {
        rows += row
        if (selected && current == null && restoreTo == null) current = row
        version++
    }

    fun unregister(row: Row) {
        rows.remove(row)
        if (current === row) current = null
        version++
    }

    private fun ordered() = rows.sortedWith(compareBy<Row>({ it.item }, { it.top }))

    /** With no cursor yet, the line [restoreTo] names when it's on screen, else the first. */
    suspend fun place() {
        val saved = restoreTo
        restoreTo = null
        if (current != null) return
        fun find() = ordered().let { list ->
            saved?.let { (item, n) -> if (item >= 0) list.firstOrNull { it.item == item } else list.getOrNull(n) }
        }
        var row = find()
        // A lazy list's line that isn't composed: scroll to it first.
        if (row == null && lazy != null && saved != null && saved.first >= 0) {
            lazy.scrollToItem(saved.first)
            withFrameNanos { }
            if (current != null) return
            row = find()
        }
        current = row ?: ordered().firstOrNull()
    }

    /** Where the cursor is, for [place] when the screen comes back: its item and place in order. */
    fun saved(): Pair<Int, Int>? {
        val c = current ?: return null
        return c.item to ordered().indexOf(c)
    }

    /**
     * Rockbox gui_list_select_at_offset(): move [n] lines (negative is up).
     * Past an end it stops there, or with [wrap] goes round to the other end.
     */
    suspend fun move(n: Int, wrap: Boolean) {
        val list = ordered()
        if (list.isEmpty() || n == 0) return
        val cur = current ?: run { place(); return }
        val i = list.indexOf(cur).coerceAtLeast(0)
        val lazy = lazy
        if (lazy == null) {
            current = list[target(i, n, list.size, wrap)]
        } else if (i + n in list.indices) {
            current = list[i + n]
        } else {
            val total = lazy.layoutInfo.totalItemsCount
            if (total == 0) return
            val to = target(cur.item, n, total, wrap)
            val seen = lazy.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
            when {
                to == 0 || to == total - 1 -> lazy.scrollToItem(to)
                n > 0 -> lazy.scrollToItem((to - seen + 2).coerceAtLeast(0))
                else -> lazy.scrollToItem(to)
            }
            withFrameNanos { }
            val after = ordered()
            current = (if (to >= cur.item) after.firstOrNull { it.item >= to } else after.lastOrNull { it.item <= to })
                ?: after.minByOrNull { kotlin.math.abs(it.item - to) } ?: return
        }
        current?.bring?.bringIntoView()
    }

    /** SELECT: the line's tap. */
    fun select() { current?.takeIf { it.enabled }?.onClick?.invoke() }

    /** SELECT held: the line's long press (its context menu), if it has one. */
    fun context(): Boolean {
        val l = current?.takeIf { it.enabled }?.onLongClick ?: return false
        l(); return true
    }

    companion object {
        /** The line [n] from [i] in a list of [size], stopping at the ends or with [wrap] going round. */
        fun target(i: Int, n: Int, size: Int, wrap: Boolean): Int {
            val t = i + n
            return when {
                t >= size -> if (wrap) 0 else size - 1
                t < 0 -> if (wrap) size - 1 else 0
                else -> t
            }
        }
    }
}

/**
 * Gives [content] its own cursor, which takes the wheel from the screen's while it's
 * composed: a [RockList], or a dialog drawn over the screen.
 */
@Composable
fun ProvideListCursor(lazy: LazyListState? = null, key: Any? = null, content: @Composable () -> Unit) {
    val parent = LocalListCursor.current
    val cursor = androidx.compose.runtime.remember(lazy, key) { ListCursor(lazy, key) }
    androidx.compose.runtime.DisposableEffect(parent, cursor) {
        parent?.attach(cursor)
        onDispose { parent?.detach(cursor) }
    }
    CompositionLocalProvider(LocalListCursor provides cursor) { content() }
}

/** The screen's (or its [RockList]'s) cursor, for [RockRow]. */
val LocalListCursor = compositionLocalOf<ListCursor?> { null }

/** The lazy item a [RockRow] is in, -1 outside a [RockList]. */
internal val LocalLazyIndex = compositionLocalOf { -1 }

/**
 * A [LazyListScope] that tells each item its index ([LocalLazyIndex]),
 * counting in the order the items are declared, as LazyColumn does.
 */
@OptIn(ExperimentalFoundationApi::class)
internal class IndexingScope(private val base: LazyListScope) : LazyListScope {
    private var next = 0

    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        val i = next++
        base.item(key, contentType) { CompositionLocalProvider(LocalLazyIndex provides i) { content() } }
    }

    override fun items(
        count: Int,
        key: ((index: Int) -> Any)?,
        contentType: (index: Int) -> Any?,
        itemContent: @Composable LazyItemScope.(index: Int) -> Unit,
    ) {
        val start = next
        next += count
        base.items(count, key, contentType) { j -> CompositionLocalProvider(LocalLazyIndex provides start + j) { itemContent(j) } }
    }

    override fun stickyHeader(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        val i = next++
        base.stickyHeader(key, contentType) { CompositionLocalProvider(LocalLazyIndex provides i) { content() } }
    }
}
