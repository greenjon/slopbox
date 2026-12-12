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

import java.util.IdentityHashMap

/** Rockbox's Scroll Speed, Scroll Delay, Scroll Step and Bidirectional Scroll Limit. */
data class ScrollSettings(val speed: Int = 9, val delayMs: Int = 1000, val step: Int = 6, val bidirLimit: Int = 50) {
    /** lcd_scroll_speed()'s table, in 10 ms ticks. */
    val tickMs get() = TICKS[speed.coerceIn(0, TICKS.lastIndex)] * 10L
    companion object { private val TICKS = intArrayOf(100, 80, 64, 50, 40, 32, 25, 20, 16, 12, 10, 8, 6, 5, 4, 3, 2, 1) }
}

/**
 * Draws a [Skin] into a virtual LCD of 0xRRGGBB pixels, as Rockbox's
 * skin_render.c and skin_display.c do, a whole frame at a time: viewports in
 * order, each line's text aligned and written, then the viewport's images.
 * What Rockbox keeps between refreshes is kept here too: which %Vl viewports
 * are shown, each conditional's last value, %Vf / %Vb colours, sublines and
 * scrolling lines.
 */
class SkinRenderer(
    val skin: Skin,
    val tokens: SkinTokens,
    var scroll: ScrollSettings = ScrollSettings(),
) {
    val width = skin.width
    val height = skin.height
    val lcd = IntArray(width * height)

    private val vps = skin.viewports
    private val hidden = BooleanArray(vps.size) { vps[it].hideable }
    private val fg = IntArray(vps.size) { vps[it].baseFg }
    private val bg = IntArray(vps.size) { vps[it].baseBg }
    private val lastValue = IdentityHashMap<Node, Int>()
    private val altLine = IdentityHashMap<Node, Int>()
    private val altNext = IdentityHashMap<Node, Long>()
    private val display = IdentityHashMap<SkinImage, Int>()
    private var drawArt = false
    private var visibilityChanged = false

    /** The album art, already scaled to fit %Cl's box (Rockbox scales it on load), or null. */
    var art: RbBmp? = null

    /** A seek being previewed (ms), shown by %pb and the times instead of the position. */
    var now = 0L

    private class Scroller(val text: String, var offset: Int, var backward: Boolean, var next: Long, val bidir: Boolean, val width: Int)
    private val scrollers = HashMap<Long, Scroller>()
    private val seenScrollers = HashSet<Long>()

    /** Whether something moves on its own (a scrolling line or alternating sublines). */
    var animating = false
        private set

    /** The %Vi menus go in, as the last %VI picked it (sb_skin_get_info_vp()); null, the whole screen. */
    var uiLabel = Skin.UI_DEFAULT
        private set
    fun uiViewport(): Viewport? = skin.uiViewports[uiLabel]

    /** Whether the screen draws in the UI viewport (a list does; a quick screen the status bar draws doesn't). */
    var uiDrawn = true

    /** The %Lb last drawn (skinlist_set_cfg()): how lists draw their items; null, the usual way. */
    var listCfg: ListCfg? = null
        private set

    /** Drawing a %Lb item: cleared areas stay see-through instead of showing the backdrop. */
    private var itemMode = false

    /**
     * One list item as skinlist_draw() draws it: [cfg]'s labelled viewports, at their own
     * positions in a [w] x [h] item, for [item]. ARGB, transparent where nothing is drawn.
     */
    fun renderItem(cfg: ListCfg, item: ListItem, w: Int, h: Int, nowMs: Long): IntArray {
        now = nowMs
        tokens.item = item
        itemMode = true
        partial.clear()
        lcd.fill(SEE_THROUGH)
        for ((i, vp) in vps.withIndex()) {
            if (vp.label != cfg.label || vp.lines.isEmpty()) continue
            cv = vp; cvi = i
            // Each item from the viewport's own colours: items are drawn in no set order, so one's
            // %Vf / %Vb can't carry to the next as it does down Rockbox's list.
            fg[i] = vp.baseFg; bg[i] = vp.baseBg
            clear(0, 0, vp.width, vp.height)
            renderViewport(vp, true)
        }
        itemMode = false
        tokens.item = null
        val out = IntArray(w * h)
        for (y in 0 until minOf(h, height)) for (x in 0 until minOf(w, width)) {
            val c = lcd[y * width + x]
            if (c != SEE_THROUGH) out[y * w + x] = c or ((partial[y * width + x] ?: 255) shl 24)
        }
        return out
    }

    /** A viewport's colours as its %Vf / %Vb left them on the last frame (foreground, background). */
    fun colours(vp: Viewport): Pair<Int, Int> = vps.indexOf(vp).let { i -> if (i < 0) vp.baseFg to vp.baseBg else fg[i] to bg[i] }

    /**
     * The status bar this While Playing Screen shows (skin_has_sbs()): its drawn viewports
     * go over this skin's backdrop before this skin's own viewports, as in Rockbox.
     */
    var under: SkinRenderer? = null

    /** The viewports drawn on the last frame, as x, y, width, height. */
    fun shownRects(): List<IntArray> = vps.withIndex().filter { (i, vp) ->
        !vp.neverVisible && !hidden[i] && !(i == 0 && vp.isDefault && vps.size > 1)
    }.map { (_, vp) -> intArrayOf(vp.x, vp.y, vp.width, vp.height) }

    /** The viewports as shown, for touch regions. */
    fun isHidden(vp: Viewport) = hidden[vps.indexOf(vp)]

    // ---- drawing, in the current viewport's coordinates, clipped to it ----

    private lateinit var cv: Viewport
    private var cvi = 0

    private fun put(x: Int, y: Int, c: Int) {
        val ax = cv.x + x; val ay = cv.y + y
        if (x < 0 || y < 0 || x >= cv.width || y >= cv.height || ax >= width || ay >= height) return
        lcd[ay * width + ax] = c
        if (itemMode && partial.isNotEmpty()) partial.remove(ay * width + ax)
    }

    /** [put] with [a] (0-255) of [c] over what's there: a 32-bit image's alpha. */
    private fun putBlend(x: Int, y: Int, c: Int, a: Int) {
        val ax = cv.x + x; val ay = cv.y + y
        if (x < 0 || y < 0 || x >= cv.width || y >= cv.height || ax >= width || ay >= height) return
        blendAt(ay * width + ax, c, a)
    }

    /**
     * [c] at [a] over pixel [i]. Over a %Lb item's see-through, the colour itself with [a] as its
     * alpha ([partial]), so the list's background shows through the edges, not the marker colour.
     */
    private fun blendAt(i: Int, c: Int, a: Int) {
        if (itemMode && lcd[i] == SEE_THROUGH) {
            if (a <= 0) return
            lcd[i] = c
            if (a < 255) partial[i] = a else partial.remove(i)
            return
        }
        lcd[i] = blend(lcd[i], c, a)
    }

    /** An item's pixels drawn partly over its see-through, and how much (see [blendAt]). */
    private val partial = HashMap<Int, Int>()

    private fun fill(x: Int, y: Int, w: Int, h: Int, c: Int) {
        val x0 = maxOf(0, x); val y0 = maxOf(0, y)
        val x1 = minOf(cv.width, x + w); val y1 = minOf(cv.height, y + h)
        for (yy in y0 until y1) {
            val ay = cv.y + yy
            if (ay >= height) break
            val row = ay * width
            for (xx in x0 until x1) {
                val ax = cv.x + xx
                if (ax < width) { lcd[row + ax] = c; if (itemMode && partial.isNotEmpty()) partial.remove(row + ax) }
            }
        }
    }

    /**
     * The backdrop as this frame's %VB viewports have drawn on it (Rockbox's backdrop buffer):
     * what a clear shows. Null with no backdrop.
     */
    private val layer: IntArray? = skin.backdrop?.let { IntArray(width * height) }

    /** The viewports with %VB, which draw on the backdrop (skin_parser.c: output_to_backdrop_buffer). */
    private val onBackdrop = BooleanArray(vps.size) { i -> hasTag(vps[i].node, "VB") }

    private fun hasTag(n: Node, tag: String): Boolean =
        n.tag == tag && n.type == Node.TAG || n.children.any { l -> l.any { hasTag(it, tag) } }

    /** [layer] as the backdrop alone, at the start of a frame. */
    private fun resetLayer() {
        val l = layer ?: return
        val bd = skin.backdrop!!
        l.fill(vps[0].baseBg)
        for (y in 0 until minOf(height, bd.height)) System.arraycopy(bd.pixels, y * bd.width, l, y * width, minOf(width, bd.width))
    }

    /** DRMODE_INVERSEVID fill: the backdrop (with what %VB viewports drew on it) if there is one, else the background colour. */
    private fun clear(x: Int, y: Int, w: Int, h: Int) {
        val l = layer
        if (itemMode && l != null) { fill(x, y, w, h, SEE_THROUGH); return }
        if (l == null) { fill(x, y, w, h, bg[cvi]); return }
        val x0 = maxOf(0, x); val y0 = maxOf(0, y)
        val x1 = minOf(cv.width, x + w); val y1 = minOf(cv.height, y + h)
        for (yy in y0 until y1) {
            val ay = cv.y + yy
            if (ay >= height) break
            for (xx in x0 until x1) {
                val ax = cv.x + xx
                if (ax < width) lcd[ay * width + ax] = l[ay * width + ax]
            }
        }
    }

    /** bmp_part() with FORMAT_TRANSPARENT: magenta isn't drawn, cyan takes the foreground colour. */
    private fun blit(b: RbBmp, sx: Int, sy: Int, dx: Int, dy: Int, w: Int, h: Int, transparent: Boolean = true) {
        for (yy in 0 until h) {
            val by = sy + yy
            if (by < 0 || by >= b.height) continue
            for (xx in 0 until w) {
                val bx = sx + xx
                if (bx < 0 || bx >= b.width) continue
                val p = b.pixels[by * b.width + bx]
                if (b.mono) {
                    // read_bmp(): brightness below 128 sets the bit; mono_bitmap_part() in DRMODE_SOLID.
                    val bright = (((p shr 16) and 0xFF) * 77 + ((p shr 8) and 0xFF) * 150 + (p and 0xFF) * 29) shr 8
                    put(dx + xx, dy + yy, if (bright < 128) fg[cvi] else bg[cvi])
                    continue
                }
                val a = b.alpha?.let { it[by * b.width + bx].toInt() and 0xFF } ?: 255
                if (a == 0) continue
                if (a < 255) { putBlend(dx + xx, dy + yy, p, a); continue }
                if (transparent) {
                    val r = (p shr 19) and 0x1F; val g = (p shr 10) and 0x3F; val bl = (p shr 3) and 0x1F
                    if (r == 31 && g == 0 && bl == 31) continue
                    if (r == 0 && g == 63 && bl == 31) { put(dx + xx, dy + yy, fg[cvi]); continue }
                }
                put(dx + xx, dy + yy, p)
            }
        }
    }

    private fun blend(dst: Int, src: Int, a: Int): Int {
        if (a >= 255) return src
        val r = (((src shr 16) and 0xFF) * a + ((dst shr 16) and 0xFF) * (255 - a)) / 255
        val g = (((src shr 8) and 0xFF) * a + ((dst shr 8) and 0xFF) * (255 - a)) / 255
        val b = ((src and 0xFF) * a + (dst and 0xFF) * (255 - a)) / 255
        return (r shl 16) or (g shl 8) or b
    }

    /** putsxyofs(): [s] from pixel column [ofs], in the viewport's font. */
    private fun text(font: RbFont, x0: Int, y: Int, s: String, colour: Int, ofs0: Int = 0, limit: Int = cv.width) {
        var x = x0
        var ofs = ofs0
        var k = 0
        while (k < s.length && x < limit) {
            val cp = s.codePointAt(k)
            k += Character.charCount(cp)
            val w = font.width(cp)
            if (ofs > w) { ofs -= w; continue }
            val gx = x
            font.forEachPixel(cp, ofs) { px, py, a ->
                val xx = gx + px
                if (xx < limit) {
                    val ax = cv.x + xx; val ay = cv.y + y + py
                    if (xx >= 0 && y + py >= 0 && xx < cv.width && y + py < cv.height && ax < width && ay < height) {
                        val i = ay * width + ax
                        blendAt(i, colour, a)
                    }
                }
            }
            x += w - ofs
            ofs = 0
        }
    }

    // ---- the frame ----

    fun render(nowMs: Long) {
        now = nowMs
        listCfg = null
        animating = false
        seenScrollers.clear()
        // A %Vd in a later viewport shows an earlier one on the next refresh in
        // Rockbox; drawing the frame again shows it at once.
        for (pass in 0 until 3) {
            visibilityChanged = false
            frame()
            if (!visibilityChanged) break
        }
        scrollers.keys.retainAll(seenScrollers)
        // The list's clear_viewport() in the UI viewport, which the status bar itself never draws.
        if (uiDrawn) uiViewport()?.let { vp -> cv = vp; cvi = vps.indexOf(vp); clear(0, 0, vp.width, vp.height) }
    }

    private fun frame() {
        // skin_render(): the screen is cleared, in the default viewport's colours.
        cv = vps[0]; cvi = 0
        resetLayer()
        val bd = skin.backdrop
        if (bd != null && bd.width >= width && bd.height >= height) {
            for (y in 0 until height) System.arraycopy(bd.pixels, y * bd.width, lcd, y * width, width)
        } else lcd.fill(vps[0].baseBg)
        under?.takeIf { it.width == width && it.height == height }?.let { sb ->
            for (r in sb.shownRects()) for (y in r[1] until minOf(r[1] + r[3], height))
                System.arraycopy(sb.lcd, y * width + r[0], lcd, y * width + r[0], minOf(r[2], width - r[0]))
        }
        for ((i, vp) in vps.withIndex()) {
            // The implicit default viewport draws no text when there are others.
            var refresh = !(i == 0 && vp.isDefault && vps.size > 1)
            if (vp.neverVisible) refresh = false
            else if (hidden[i]) continue
            cv = vp; cvi = i
            if (refresh) clear(0, 0, vp.width, vp.height)
            renderViewport(vp, refresh)
            // A %VB viewport's drawing becomes part of the backdrop that later clears show.
            if (onBackdrop[i]) layer?.let { l ->
                for (y in maxOf(0, vp.y) until minOf(height, vp.y + vp.height)) {
                    val x0 = maxOf(0, vp.x); val x1 = minOf(width, vp.x + vp.width)
                    if (x1 > x0) System.arraycopy(lcd, y * width + x0, l, y * width + x0, x1 - x0)
                }
            }
        }
    }

    private class Line(var refresh: Boolean) {
        var left: StringBuilder? = StringBuilder()
        var center: StringBuilder? = null
        var right: StringBuilder? = null
        var cur: StringBuilder = left!!
        var noBreak = false
        var scrolls = false
        var needsUpdate = false
        var style = LineStyle()
        var number = 0
    }

    private fun renderViewport(vp: Viewport, refresh: Boolean) {
        for (img in skin.images) display[img] = -1
        drawArt = false
        val font = vp.font ?: skin.uiFont
        val l = Line(refresh)
        for (line in vp.lines) {
            l.left = StringBuilder(); l.center = null; l.right = null; l.cur = l.left!!
            l.noBreak = false; l.scrolls = false; l.needsUpdate = false
            if (l.style.style and LineStyle.GRADIENT != 0) {
                l.style = l.style.copy(line = l.style.line + 1)
                if (l.style.line > l.style.nlines) l.style = LineStyle()
            }
            val upd = if (line.type == Node.LINE_ALTERNATOR) alternator(line, l) else renderLine(line, l)
            if (refresh && (upd || l.needsUpdate)) writeLine(font, l)
            if (!l.noBreak) l.number++
        }
        // wps_display_images(): the album art, then the images, in declaration order.
        if (drawArt) drawAlbumArt()
        for (img in skin.images) {
            val d = display[img] ?: -1
            if (d >= 0) blit(img.bmp, 0, img.subHeight * d, img.x, img.y, img.bmp.width, img.subHeight)
        }
    }

    private fun contents(line: Node?): List<Node> = line?.children?.firstOrNull() ?: emptyList()

    /** skin_render_line(); true when the line has something to write. */
    private fun renderLine(line: Node, l: Line): Boolean {
        val kids = contents(line)
        if (kids.isEmpty()) return false
        var update = false
        for (c in kids) when (c.type) {
            Node.CONDITIONAL -> {
                val last = lastValue[c] ?: -1
                val value = evaluate(c)
                lastValue[c] = value
                if (c.children.size == 1) {
                    if (value == -1) {
                        if (last == 0) hiddenConditional(branch(c, 0))
                        continue
                    }
                } else if (last >= 0 && value != last && last < c.children.size) hiddenConditional(branch(c, last))
                val b = branch(c, value) ?: continue
                val u = if (b.type == Node.LINE_ALTERNATOR) alternator(b, l) else renderLine(b, l)
                if (u) update = true
            }
            Node.TAG -> {
                val t = c.tag ?: continue
                if (t in NOBREAK) l.noBreak = true
                if (t == "s") l.scrolls = true
                if (align(t, l)) continue
                if (nonText(c, l)) continue
                if (t == "t") continue
                val v = tokens.value(c).text
                if (v != null) {
                    l.cur.append(v)
                    update = true
                }
            }
            Node.TEXT -> { l.cur.append(c.text ?: ""); update = true }
        }
        return update
    }

    private fun branch(c: Node, i: Int): Node? = c.children.getOrNull(i)?.firstOrNull()

    /** evaluate_conditional(). */
    private fun evaluate(c: Node): Int {
        val n = c.children.size
        val v = tokens.value(c, if (n < 2) 2 else n)
        var iv = v.intval
        if (iv == -1) iv = if (n == 1) (if (!v.text.isNullOrEmpty()) 1 else 0) else (if (!v.text.isNullOrEmpty()) 1 else n)
        else if (iv > n || iv < 1) iv = n
        return iv - 1
    }

    /** skin_render_alternator(): a subline shows for its %t time, empty ones are passed over. */
    private fun alternator(a: Node, l: Line): Boolean {
        val n = a.children.size
        if (n == 0) return false
        val cur = altLine[a]
        if (cur == null || now >= (altNext[a] ?: 0L)) {
            var tryLine = cur ?: (n - 1)
            val start = tryLine
            var found = -1
            var timeout = DEFAULT_SUBLINE_MS
            do {
                tryLine = (tryLine + 1) % n
                val child = a.children[tryLine].firstOrNull()
                if (child != null && contents(child).isNotEmpty()) {
                    timeout = sublineTimeout(child)
                    if (timeout > 0) found = tryLine
                }
            } while (tryLine != start && found < 0)
            if (found >= 0) {
                altLine[a] = found
                altNext[a] = now + timeout
            } else if (cur == null) altLine[a] = 0
        }
        if (n > 1) animating = true
        return renderLine(a.children[altLine[a] ?: 0].firstOrNull() ?: return false, l)
    }

    /** get_subline_timeout(). */
    private fun sublineTimeout(line: Node): Long {
        var ret = DEFAULT_SUBLINE_MS
        val kids = contents(line)
        if (kids.isEmpty()) return ret
        for (e in kids) when (e.type) {
            Node.TAG -> if (e.tag == "t") {
                val p = e.params
                ret = if (p.isNotEmpty()) p[0].num * 100L else ret
                if (p.size == 2) {
                    // %t(show, hide): shown for show, then not for hide.
                    val hideUntil = (tHide[e] ?: 0L)
                    if (now < hideUntil) ret = 0 else tHide[e] = now + p[1].num * 100L
                }
            }
            Node.CONDITIONAL -> {
                val v = evaluate(e)
                if (v >= 0) {
                    val b = branch(e, v)
                    if (b != null) {
                        val t = sublineTimeout(b)
                        if (t >= 0) return maxOf(ret, t)
                    }
                }
            }
            Node.COMMENT -> ret = 0
        }
        return ret
    }
    private val tHide = IdentityHashMap<Node, Long>()

    /** do_tags_in_hidden_conditional(). */
    private fun hiddenConditional(b: Node?) {
        if (b == null) return
        if (b.type == Node.LINE_ALTERNATOR) { b.children.forEach { hiddenConditional(it.firstOrNull()) }; return }
        for (c in contents(b)) {
            if (c.type == Node.CONDITIONAL) { for (i in c.children.indices) hiddenConditional(branch(c, i)); continue }
            if (c.type != Node.TAG) continue
            when (c.tag) {
                "xd" -> (skin.data[c] as? ImageDisplay)?.let { clearImage(it.img) }
                "Vd" -> {
                    val label = c.params.firstOrNull()?.str
                    for ((i, vp) in vps.withIndex()) {
                        if (vp.label != label || vp.neverVisible || !vp.hideable || hidden[i]) continue
                        val saved = cv; val si = cvi
                        cv = vp; cvi = i
                        clear(0, 0, vp.width, vp.height)
                        cv = saved; cvi = si
                        hidden[i] = true
                        visibilityChanged = true
                    }
                }
                "Cd" -> skin.albumArt?.let { aa -> clear(aa.x, aa.y, aa.width, aa.height) }
            }
        }
    }

    private fun clearImage(img: SkinImage) = clear(img.x, img.y, img.bmp.width, img.subHeight)

    /** fix_line_alignment(). */
    private fun align(t: String, l: Line): Boolean {
        val rtl = false
        when (t) {
            "al" -> { l.left = StringBuilder(); l.cur = l.left!! }
            "aL" -> if (rtl) { l.right = StringBuilder(); l.cur = l.right!! } else { l.left = StringBuilder(); l.cur = l.left!! }
            "ac" -> { l.center = StringBuilder(); l.cur = l.center!! }
            "ar" -> { l.right = StringBuilder(); l.cur = l.right!! }
            "aR" -> if (rtl) { l.left = StringBuilder(); l.cur = l.left!! } else { l.right = StringBuilder(); l.cur = l.right!! }
            else -> return false
        }
        return true
    }

    /** do_non_text_tags(); true when the tag isn't text. */
    private fun nonText(c: Node, l: Line): Boolean {
        val data = skin.data[c]
        when (c.tag) {
            "Vf" -> { fg[cvi] = data as? Int ?: return true }
            "Vb" -> { bg[cvi] = data as? Int ?: return true }
            "Vs" -> {
                val s = data as? LineStyle ?: return true
                l.style = if (s.style and LineStyle.GRADIENT != 0)
                    s.copy(textColor = l.style.textColor, lineColor = l.style.lineColor, lineEndColor = l.style.lineEndColor)
                else s
            }
            "Vg" -> {
                val g = data as? Gradient ?: return true
                l.style = l.style.copy(textColor = g.text ?: fg[cvi], lineColor = g.start, lineEndColor = g.end)
            }
            "Vd" -> {
                val label = c.params.firstOrNull()?.str
                for ((i, vp) in vps.withIndex()) if (vp.label == label && !vp.neverVisible && vp.hideable) {
                    if (hidden[i]) { hidden[i] = false; visibilityChanged = true }
                }
            }
            "pb", "pv", "bl" -> {
                val bar = data as? Bar ?: return c.tag == "pb"
                if (l.refresh) drawBar(bar, l.number)
            }
            "x" -> (data as? SkinImage)?.let { if (l.refresh) display[it] = 0 }
            "xd" -> {
                val id = data as? ImageDisplay ?: return true
                if (id.token == null) display[id.img] = id.subimage
                else {
                    val n = id.img.subimages
                    val v = tokens.value(id.token, n)
                    var a = v.intval
                    if (a == -1) a = if (!v.text.isNullOrEmpty()) 1 else 2
                    a = a - 1 + id.offset
                    clearImage(id.img)
                    if (a in 0 until n) display[id.img] = a
                }
            }
            "Cd" -> if (l.refresh) drawArt = true
            "dr" -> (data as? DrawRect)?.let { r ->
                if (!l.refresh) return true
                // gradient_fillrect(): top to bottom.
                if (r.start == r.end) fill(r.x, r.y, r.w, r.h, r.start)
                else for (yy in 0 until r.h) fill(r.x, r.y + yy, r.w, 1, blend(r.start, r.end, yy * 255 / r.h.coerceAtLeast(1)))
            }
            "tr" -> {}
            // gui_statusbar_draw() over the viewport.
            "wi" -> if (l.refresh) RbStatusBar.draw(lcd, width, cv.x, cv.y, cv.width, cv.height, fg[cvi], bg[cvi],
                skin.sysFont, tokens.state, tokens.touchLocked)
            // sb_set_info_vp(): menus go in this %Vi from now on.
            "Lb" -> listCfg = data as? ListCfg
            "VI" -> uiLabel = c.params.firstOrNull()?.takeUnless { it.isDefault }?.str ?: Skin.UI_DEFAULT
            "vs" -> tokens.setVar(c)
            // %VB: see [onBackdrop].
            "X", "xl", "Fl", "Cl", "T", "we", "wd", "ax", "VB" -> return true
            else -> return false
        }
        return true
    }

    // ---- bars, art and text ----

    /** draw_progressbar(). */
    private fun drawBar(pb: Bar, line: Int) {
        val font = cv.font ?: skin.uiFont
        var height = if (pb.height < 0) font.height else pb.height
        var y = pb.y
        if (y < 0) {
            val center = (font.height - height) / 2
            y = line * font.height + maxOf(0, center)
        }
        val x = pb.x
        var width = pb.width
        val s = tokens.state
        var length: Long = 1
        var end: Long = 0
        when (pb.type) {
            "pv" -> { length = 1000; end = 1000L * s.volume / s.volumeMax.coerceAtLeast(1) }
            "bl" -> { length = 100; end = s.battery.coerceAtLeast(0).toLong() }
            else -> s.track?.let { if (it.lengthMs > 0) { length = it.lengthMs; end = s.elapsedMs } }
        }
        if (length <= 0) { length = 1; end = 0 }
        var invert = !pb.horizontal
        if (pb.invert) invert = !invert
        val horizontal = pb.horizontal
        pb.slider?.let {
            clear(x, y, width, height)
            if (horizontal) width -= it.bmp.width else height -= it.bmp.height
        }
        var dontClear = false
        pb.backdrop?.let { blit(it.bmp, 0, 0, x, y, pb.width, height); dontClear = true }
        if (!pb.nobar) {
            val img = pb.image
            if (img != null) bitmapScrollbar(img.bmp, x, y, width, height, length, end, horizontal, invert, pb.nofill, dontClear)
            else scrollbar(x, y, width, height, length, end, horizontal, invert, pb.nofill, pb.noborder)
        }
        pb.slider?.let {
            var xo = 0; var yo = 0; var w = width; var h = height
            if (horizontal) { w = it.bmp.width; xo = (width * end / length).toInt(); if (invert) xo = width - xo }
            else { h = it.bmp.height; yo = (height * end / length).toInt(); if (invert) yo = height - yo }
            blit(it.bmp, 0, 0, x + xo, y + yo, w, h)
        }
    }

    /** scrollbar_helper() for min_shown 0, max_shown [end]. */
    private fun knob(items0: Long, min0: Long, max0: Long, inner: Int): Pair<Int, Int> {
        var items = items0
        var min = minOf(min0, max0).coerceIn(0, items); var max = maxOf(min0, max0).coerceIn(0, items)
        var range = max - min
        while (inner > 0 && items > Int.MAX_VALUE / inner) { items = items shr 1; range = range shr 1; min = min shr 1 }
        return if (items > 0 && items > range) {
            var size = (inner * range / items).toInt()
            val start = if (size == 0) { size = 1; ((inner - 1) * min / items).toInt() }
            else ((inner - size) * min / (items - range)).toInt()
            start to size
        } else 0 to inner
    }

    private fun scrollbar(x: Int, y: Int, w: Int, h: Int, items: Long, end: Long, horiz: Boolean, invert: Boolean,
                          nofill: Boolean, noborder: Boolean) {
        var minS = 0L; var maxS = end
        if (invert) { minS = items - end; maxS = items }
        var ix = x; var iy = y; var iw = w; var ih = h
        if (!noborder) { ix = x + 1; iy = y + 1; iw = w - 2; ih = h - 2 }
        if ((iw or ih) < 0) return
        val (start, size) = knob(items, minS, maxS, if (horiz) iw else ih)
        val f = fg[cvi]
        if (!noborder) {
            fill(ix, y, x + iw - ix + 1, 1, f)
            fill(ix, y + h - 1, x + iw - ix + 1, 1, f)
            fill(x, iy, 1, y + ih - iy + 1, f)
            fill(x + w - 1, iy, 1, y + ih - iy + 1, f)
        }
        clear(x, y, 1, 1); clear(x + w - 1, y, 1, 1); clear(x, y + h - 1, 1, 1); clear(x + w - 1, y + h - 1, 1, 1)
        clear(ix, iy, iw, ih)
        if (nofill) return
        if (horiz) fill(ix + start, iy, size, ih, f) else fill(ix, iy + start, iw, size, f)
    }

    private fun bitmapScrollbar(bm: RbBmp, x0: Int, y0: Int, w0: Int, h0: Int, items: Long, end: Long, horiz: Boolean,
                                invert: Boolean, nofill: Boolean, dontClear: Boolean) {
        if (!dontClear) clear(x0, y0, w0, h0)
        if (nofill) return
        var minS = 0L; var maxS = end
        if (invert) { minS = items - end; maxS = items }
        val (start, size) = knob(items, minS, maxS, if (horiz) w0 else h0)
        var x = x0; var y = y0; var w = w0; var h = h0; var sx = 0; var sy = 0
        if (horiz) { x += start; w = size; if (invert) sx = start } else { y += start; h = size; if (invert) sy = start }
        if (bm.width < sx) w = 0 else if (bm.width < sx + w) w = bm.width - sx
        if (bm.height < sy) h = 0 else if (bm.height < sy + h) h = bm.height - sy
        blit(bm, sx, sy, x, y, w, h)
    }

    /** draw_album_art(): cropped to %Cl's box and aligned in it. */
    private fun drawAlbumArt() {
        val aa = skin.albumArt ?: return
        val b = art ?: return
        var x = aa.x; var y = aa.y
        var w = b.width; var h = b.height
        if (aa.width > 0) {
            w = minOf(b.width, aa.width)
            x += when (aa.xalign) { 'r' -> aa.width - w; 'l' -> 0; else -> (aa.width - w) / 2 }
        }
        if (aa.height > 0) {
            h = minOf(b.height, aa.height)
            y += when (aa.yalign) { 'b' -> aa.height - h; 't' -> 0; else -> (aa.height - h) / 2 }
        }
        blit(b, 0, 0, x, y, w, h, transparent = false)
    }

    /** write_line(): merge overlapping parts, then draw, or scroll a line too wide for the viewport. */
    private fun writeLine(font: RbFont, l: Line) {
        var left = l.left?.toString()
        var center = l.center?.toString()
        var right = l.right?.toString()
        val vw = cv.width
        val space = font.width(' '.code)
        var lw = left?.let { font.stringWidth(it) } ?: 0
        var cw = center?.let { font.stringWidth(it) } ?: 0
        var rw = right?.let { font.stringWidth(it) } ?: 0
        var rx = vw - rw
        val cx = (vw - cw) / 2
        if (cw != 0) {
            if (lw != 0 && lw + space > cx) { left = "$left $center"; lw = lw + space + cw; center = null; cw = 0 }
            else if (lw == 0 && cx < 0) { left = center; lw = cw; center = null; cw = 0 }
        }
        if (cw != 0) {
            val cr = cx + cw
            if (rw != 0 && cr + space > rx) { right = "$center $right"; rw = cw + space + rw; rx = vw - rw; center = null; cw = 0 }
            else if (rw == 0 && cr > rx) { right = center; rw = cw; rx = vw - rw; center = null; cw = 0 }
        }
        if (cw == 0 && rw != 0) {
            if (lw != 0 && lw + space > rx) { left = "$left $right"; lw = lw + space + rw; right = null; rw = 0 }
            else if (lw == 0 && rx < 0) { left = right; lw = rw; right = null; rw = 0 }
        }
        val h = font.height
        val y = l.number * h
        if (y >= cv.height) return
        val key = (cvi.toLong() shl 32) or l.number.toLong()
        val style = l.style
        val (textColour, lineBg) = lineColours(style)
        if (l.scrolls && (lw > vw || cw > vw || rw > vw)) {
            val s = left ?: ""
            seenScrollers += key
            var sc = scrollers[key]
            if (sc == null || sc.text != s) {
                val bidir = scroll.bidirLimit > 0 && lw < vw * (100 + scroll.bidirLimit) / 100
                sc = Scroller(s, 0, false, now + scroll.delayMs, bidir, if (bidir) lw else lw + space * 3)
                scrollers[key] = sc
            }
            advance(sc, vw)
            animating = true
            lineBackground(y, h, style, lineBg)
            val shown = if (sc.bidir) s else "$s   $s"
            text(font, 0, y, shown, textColour, sc.offset)
            return
        }
        scrollers.remove(key)
        lineBackground(y, h, style, lineBg)
        val cxp = (vw - cw) / 2
        val rxp = vw - rw
        if (lw > 0 && left != null) text(font, 0, y, left, textColour)
        if (cw > 0 && center != null) text(font, cxp, y, center, textColour)
        if (rw > 0 && right != null) text(font, rxp, y, right, textColour)
    }

    /** The scroll engine's steps since the last frame (scroll_worker() / scroll_now()). */
    private fun advance(s: Scroller, vw: Int) {
        val tick = scroll.tickMs.coerceAtLeast(10)
        var guard = 0
        while (now >= s.next && guard++ < 10000) {
            s.next += tick
            if (s.backward) s.offset -= scroll.step else s.offset += scroll.step
            var ended = false
            if (s.bidir) {
                if (s.offset <= 0) { s.offset = 0; s.backward = false; ended = true }
                else if (s.offset >= s.width - vw) { s.offset = s.width - vw; s.backward = true; ended = true }
            } else if (s.offset >= s.width) { s.offset = 0; ended = true }
            if (ended) s.next += scroll.delayMs + tick
        }
    }

    private fun lineColours(style: LineStyle): Pair<Int, Int?> = when {
        style.style and LineStyle.INVERT != 0 -> bg[cvi] to fg[cvi]
        style.style and LineStyle.GRADIENT != 0 -> style.textColor to null
        style.style and LineStyle.COLORED != 0 -> style.textColor to null
        else -> fg[cvi] to null
    }

    private fun lineBackground(y: Int, h: Int, style: LineStyle, solid: Int?) {
        val vw = cv.width
        when {
            solid != null -> fill(0, y, vw, h, solid)
            style.style and LineStyle.GRADIENT != 0 -> {
                // A vertical gradient over the style's lines; this line takes its part of it.
                val total = (style.nlines.coerceAtLeast(1)) * h
                val part = (style.line - 1).coerceIn(0, style.nlines.coerceAtLeast(1) - 1) * h
                for (yy in 0 until h) {
                    val t = ((part + yy) * 255) / total.coerceAtLeast(1)
                    fill(0, y + yy, vw, 1, blend(style.lineColor, style.lineEndColor, t))
                }
            }
            else -> clear(0, y, vw, h)
        }
    }

    companion object {
        /** DEFAULT_SUBLINE_TIME_MULTIPLIER x TIMEOUT_UNIT: 2 s. */
        const val DEFAULT_SUBLINE_MS = 2000L
        /** Rockbox's transparent colour, marking what a %Lb item leaves undrawn. */
        private const val SEE_THROUGH = 0xFF00FF
        /** Tags that don't make a line of their own (NOBREAK in tag_table.c). */
        val NOBREAK = setOf("xl", "X", "x", "Vp", "Vf", "Vb", "Vg", "VB", "we", "wd", "wi", "Fl", "Cl", "T")
    }
}
