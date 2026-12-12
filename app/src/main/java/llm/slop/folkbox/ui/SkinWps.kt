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
package llm.slop.folkbox.ui

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.BatteryManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import llm.slop.folkbox.R
import llm.slop.folkbox.SettingsStore
import llm.slop.folkbox.skin.RbBmp
import llm.slop.folkbox.skin.ScrollSettings
import llm.slop.folkbox.skin.Skin
import llm.slop.folkbox.skin.SkinError
import llm.slop.folkbox.skin.SkinLoader
import llm.slop.folkbox.skin.SkinParser
import llm.slop.folkbox.skin.SkinRenderer
import llm.slop.folkbox.skin.SkinState
import llm.slop.folkbox.skin.SkinTokens
import llm.slop.folkbox.skin.ThemeFiles
import llm.slop.folkbox.skin.TokenValue
import llm.slop.folkbox.skin.TouchRegion
import llm.slop.folkbox.tr
import org.json.JSONObject
import java.io.File
import kotlin.math.floor
import kotlin.math.min

/** Loading Rockbox .wps skins with the theme settings in use. */
object Skins {
    /** Rockbox lang_english_to_id(): English text to its LANG_ id, for %Sx. */
    @Volatile private var english: Map<String, String>? = null

    private fun english(ctx: Context): Map<String, String> = english ?: run {
        val o = JSONObject(ctx.assets.open("rockbox_settings.json").bufferedReader().readText()).getJSONObject("lang")
        val m = HashMap<String, String>()
        for (k in o.keys()) m.putIfAbsent(o.getString(k), k)
        m.also { english = it }
    }

    /** The .wps file a "wps" setting names, if it's there. */
    fun file(ctx: Context, wps: String): File? {
        return ThemeFiles.skinFile(ThemeFiles.files(ctx), wps)?.takeIf { it.isFile }
    }

    /** [lcd]: the screen's size when it's known (a status bar takes its .wps's); [doc]: the skin's text, instead of [file]'s. */
    fun load(ctx: Context, file: File, lcd: Pair<Int, Int>? = null, doc: String? = null): Skin {
        ThemeFiles.ensureBundled(ctx)
        val store = SettingsStore.get(ctx)
        fun text(cfg: String) = store.catalog.byCfg[cfg]?.let { store.text(it) }.orEmpty()
        val en = english(ctx)
        return SkinLoader.load(file, ThemeFiles.files(ctx), text("font"), store.int("foreground color"), store.int("background color"),
            { t -> en[t]?.let { store.catalog.str(it) } }, doc?.let { SkinParser.parse(it.toByteArray()) }, lcd, text("backdrop"))
    }

    fun renderer(ctx: Context, skin: Skin): SkinRenderer {
        val store = SettingsStore.get(ctx)
        return SkinRenderer(skin, SkinTokens(skin, { store.catalog.str(it) }, { name, limit -> settingValue(store, name, limit) },
            store.catalog.rtl))
    }

    /** What install reports for one skin: null when it loads with nothing to say. */
    fun check(ctx: Context, file: File, lcd: Pair<Int, Int>? = null): List<String>? = try {
        val skin = load(ctx, file, lcd)
        skin.unsupported.distinctBy { it.second }.map { (line, tag) -> "line $line: %$tag isn't supported here and draws nothing" }
            .takeIf { it.isNotEmpty() }
    } catch (e: SkinError) {
        listOf("Error, line ${e.line}: ${e.message}")
    } catch (e: Exception) {
        listOf("Error: ${e.message ?: e}")
    }
}

/** One touch on the skin, for [SkinWps]'s caller to act on as Rockbox's WPS would. */
enum class SkinTouch { TAP, LONG, HOLD, RELEASE, DRAG }

/**
 * The While Playing Screen drawn by a Rockbox skin: its virtual LCD scaled up by
 * a whole number, nearest-neighbour, centred on the theme's background colour.
 * Touch goes to the skin's %T regions; a skin without any gets [fallback]'s
 * gestures. [state] is read each frame.
 */
@Composable
internal fun SkinWps(
    file: File,
    state: SkinState,
    art: ImageBitmap?,
    modifier: Modifier,
    fallback: Modifier,
    onTouch: (action: String, region: TouchRegion, touch: SkinTouch, fraction: Float) -> Unit,
) {
    val ctx = LocalContext.current
    val loaded by produceState<Result<Skin>?>(null, file, file.lastModified()) {
        value = withContext(Dispatchers.IO) { runCatching { Skins.load(ctx, file) } }
    }
    val result = loaded ?: return
    val skin = result.getOrElse { e ->
        val line = (e as? SkinError)?.line ?: 0
        Box(modifier.padding(16.dp), contentAlignment = Alignment.Center) {
            BasicText(tr(R.string.playback_skin_error, file.name, line, e.message ?: e.toString()),
                style = Cabbie.body.copy(textAlign = TextAlign.Center, color = Cabbie.Dim))
        }
        return
    }
    val renderer = remember(skin) { Skins.renderer(ctx, skin) }
    // With a theme's status bar showing on this screen, the WPS draws over it (skin_has_sbs()).
    val theme = LocalTheme.current
    val under = theme?.takeIf { it.wps === skin || it.wpsFile == file }?.takeIf { it.showsOnWps(ctx) }
    SkinView(renderer, state, art, modifier, fallback, under = under?.renderer, onTouch = onTouch)
}

/**
 * [renderer]'s skin on its virtual LCD, redrawn every frame from [state]: see [SkinWps].
 * [under]: a status bar drawn with it (see [SkinRenderer.under]). [afterRender]: after each frame.
 * [onMiss]: a tap or hold on no touch region, at that LCD point (Rockbox's ACTION_TOUCHSCREEN).
 */
@Composable
internal fun SkinView(
    renderer: SkinRenderer,
    state: SkinState,
    art: ImageBitmap?,
    modifier: Modifier,
    fallback: Modifier,
    under: SkinRenderer? = null,
    afterRender: () -> Unit = {},
    onMiss: ((x: Float, y: Float) -> Unit)? = null,
    onTouch: (action: String, region: TouchRegion, touch: SkinTouch, fraction: Float) -> Unit,
) {
    val ctx = LocalContext.current
    val store = remember { SettingsStore.get(ctx) }
    val skin = renderer.skin
    val bitmap = remember(skin) { Bitmap.createBitmap(skin.width, skin.height, Bitmap.Config.ARGB_8888) }
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    var frame by remember { mutableIntStateOf(0) }
    val current by rememberUpdatedState(state)
    val sbs by rememberUpdatedState(under)
    val after by rememberUpdatedState(afterRender)
    val miss by rememberUpdatedState(onMiss)

    // The art, scaled to fit %Cl's box as Rockbox does when it loads it.
    val scaledArt = remember(art, skin) {
        val aa = skin.albumArt
        if (art == null || aa == null || aa.width <= 0 || aa.height <= 0) null
        else {
            val src = art.asAndroidBitmap()
            val k = min(aa.width.toFloat() / src.width, aa.height.toFloat() / src.height)
            val w = (src.width * k).toInt().coerceAtLeast(1)
            val h = (src.height * k).toInt().coerceAtLeast(1)
            val b = Bitmap.createScaledBitmap(src.copy(Bitmap.Config.ARGB_8888, false), w, h, true)
            val px = IntArray(w * h)
            b.getPixels(px, 0, w, 0, 0, w, h)
            for (i in px.indices) px[i] = px[i] and 0xFFFFFF
            RbBmp(w, h, px)
        }
    }
    val artNow by rememberUpdatedState(scaledArt)
    var battery by remember { mutableStateOf(Triple(-1, false, false)) }
    LaunchedEffect(Unit) {
        while (true) {
            battery = withContext(Dispatchers.IO) { batteryState(ctx) }
            delay(15_000)
        }
    }
    LaunchedEffect(renderer) {
        val px = IntArray(skin.width * skin.height)
        while (true) {
            val now = System.currentTimeMillis()
            renderer.scroll = ScrollSettings(store.int("scroll speed"), store.int("scroll delay"),
                store.int("scroll step").coerceAtLeast(1), store.int("bidir limit"))
            renderer.tokens.state = current.copy(now = now, battery = battery.first, plugged = battery.second,
                charging = battery.third, hasArt = artNow != null)
            renderer.art = artNow
            renderer.under = sbs
            renderer.render(now)
            after()
            val lcd = renderer.lcd
            for (i in px.indices) px[i] = lcd[i] or -0x1000000
            bitmap.setPixels(px, 0, skin.width, 0, 0, skin.width, skin.height)
            frame++
            delay(if (renderer.animating) 40 else 200)
        }
    }

    val bg = Color(0xFF000000.toInt() or skin.viewports[0].baseBg)
    val touch = if (skin.touch.isEmpty() && onMiss == null) fallback else Modifier.pointerInput(skin) {
        val longMs = viewConfiguration.longPressTimeoutMillis
        awaitEachGesture {
            val down = awaitFirstDown()
            val geo = fit(skin, size.width.toFloat(), size.height.toFloat())
            fun lcd(o: Offset) = ((o.x - geo.second.x) / geo.first) to ((o.y - geo.second.y) / geo.first)
            val (lx, ly) = lcd(down.position)
            val live = skin.touch.filter { !renderer.isHidden(it.vp) &&
                (!renderer.tokens.touchLocked || it.action == "lock" || it.allowLocked) }
            // A bar: follows the finger, as Rockbox's ACTION_TOUCH_SCROLLBAR / VOLUME.
            val bar = live.firstOrNull { (it.action == "progressbar" || it.action == "volume") && hit(it, lx, ly, true) }
            if (bar != null) {
                down.consume()
                bar.label?.let { renderer.tokens.lastPress[it] = System.currentTimeMillis() }
                renderer.tokens.lastTouch = System.currentTimeMillis()
                onTouch(bar.action, bar, SkinTouch.DRAG, fraction(bar, lx, ly))
                while (true) {
                    val ev = awaitPointerEvent()
                    val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                    val (x, y) = lcd(c.position)
                    c.consume()
                    if (!c.pressed) { onTouch(bar.action, bar, SkinTouch.RELEASE, fraction(bar, x, y)); break }
                    onTouch(bar.action, bar, SkinTouch.DRAG, fraction(bar, x, y))
                }
                return@awaitEachGesture
            }
            val up = withTimeoutOrNull(longMs) {
                while (true) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                    if (c == null || !c.pressed) break
                }
                true
            }
            renderer.tokens.lastTouch = System.currentTimeMillis()
            fun pressed(r: TouchRegion) { r.label?.let { renderer.tokens.lastPress[it] = System.currentTimeMillis() } }
            if (up == true) {
                live.firstOrNull { it.press == "press" && it.bar == null && hit(it, lx, ly, false) }?.let {
                    pressed(it)
                    // Rockbox ACTION_TOUCH_SOFTLOCK: the skin's own touch lock (%mh shows it).
                    if (it.action == "lock") renderer.tokens.touchLocked = !renderer.tokens.touchLocked
                    else onTouch(it.action, it, SkinTouch.TAP, 0f)
                } ?: miss?.invoke(lx, ly)
                return@awaitEachGesture
            }
            val held = live.firstOrNull { it.press != "press" && it.bar == null && hit(it, lx, ly, false) }
            if (held == null) {
                // Held past a tap with no hold region: wait for the release.
                miss?.invoke(lx, ly)
                while (awaitPointerEvent().changes.any { it.id == down.id && it.pressed }) Unit
                return@awaitEachGesture
            }
            pressed(held)
            if (held.press == "long_press") {
                onTouch(held.action, held, SkinTouch.LONG, 0f)
                while (awaitPointerEvent().changes.any { it.id == down.id && it.pressed }) Unit
                return@awaitEachGesture
            }
            // repeat_press: again and again while held, then the release.
            while (true) {
                onTouch(held.action, held, SkinTouch.HOLD, 0f)
                val released = withTimeoutOrNull(100) {
                    while (awaitPointerEvent().changes.any { it.id == down.id && it.pressed }) Unit
                    true
                }
                if (released == true) break
            }
            onTouch(held.action, held, SkinTouch.RELEASE, 0f)
        }
    }
    Box(modifier.background(bg)) {
        Canvas(Modifier.fillMaxSize().then(touch)) {
            @Suppress("UNUSED_EXPRESSION") frame
            val (k, at) = fit(skin, size.width, size.height)
            drawImage(image, IntOffset.Zero, IntSize(skin.width, skin.height),
                IntOffset(at.x.toInt(), at.y.toInt()), IntSize((skin.width * k).toInt(), (skin.height * k).toInt()),
                filterQuality = FilterQuality.None)
        }
    }
}

/** The scale (a whole number when the LCD fits at least once) and the top-left corner. */
private fun fit(skin: Skin, w: Float, h: Float): Pair<Float, Offset> = fit(skin.width, skin.height, w, h)

/** An LCD of [lw] x [lh] in [w] x [h] pixels: the scale and the top-left corner. */
internal fun fit(lw: Int, lh: Int, w: Float, h: Float): Pair<Float, Offset> {
    val f = min(w / lw, h / lh)
    val k = if (f >= 1f) floor(f) else f
    return k to Offset((w - lw * k) / 2f, (h - lh * k) / 2f)
}

/** Inside the region (and, for a bar, its padding), in LCD pixels. */
private fun hit(r: TouchRegion, lx: Float, ly: Float, padded: Boolean): Boolean {
    val x = lx - r.vp.x; val y = ly - r.vp.y
    if (x < 0 || y < 0 || x >= r.vp.width || y >= r.vp.height) return false
    val wp = if (padded) r.wpad else 0; val hp = if (padded) r.hpad else 0
    return x >= r.x - wp && x < r.x + r.width + wp && y >= r.y - hp && y < r.y + r.height + hp
}

/** skin_get_touchaction()'s edge_offset, as 0..1. */
private fun fraction(r: TouchRegion, lx: Float, ly: Float): Float {
    val x = lx - r.vp.x - r.x; val y = ly - r.vp.y - r.y
    var reverse = r.reverse || r.bar?.invert == true
    val f = if (r.width > r.height) {
        x.coerceIn(0f, (r.width - 1).toFloat()) / (r.width - 1).coerceAtLeast(1)
    } else {
        reverse = !reverse
        y.coerceIn(0f, (r.height - 1).toFloat()) / (r.height - 1).coerceAtLeast(1)
    }
    return if (reverse) 1f - f else f
}

private fun batteryState(ctx: Context): Triple<Int, Boolean, Boolean> {
    val i: Intent = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return Triple(-1, false, false)
    val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
    val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
    val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING
    return Triple(if (level < 0) -1 else level * 100 / scale, plugged, charging)
}

/** %St and %?St: a setting's value as Rockbox's get_token_value() gives it. */
private fun settingValue(store: SettingsStore, name: String, limit: Int?): TokenValue? {
    val s = store.catalog.byCfg[name] ?: return null
    if (s.isText) {
        val t = store.text(s)
        return TokenValue(t, if (limit != null) (if (t.isNotEmpty()) 1 else 2) else -1)
    }
    val v = store.int(s)
    val iv = when {
        limit == null -> -1
        s.kind == "bool" -> if (v != 0) 1 else 2
        s.labels.isNotEmpty() -> s.labels.indexOfFirst { it.first == v }.let { if (it < 0) v + 1 else it + 1 }
        else -> v + 1
    }
    return TokenValue(s.toCfg(v), iv)
}
