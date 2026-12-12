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

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * The on-screen click wheel: a ring that scrolls when turned, four buttons on
 * it (Menu at the top, Play at the bottom, Left and Right) and Select in the
 * middle. It sends Rockbox button events to [host]: a press, repeats while
 * held (Rockbox's timing) and a release; and scroll events every [stepDeg]
 * degrees of turn, with the wheel driver's repeat flag and speed.
 *
 * A touch on a button counts as a press once it has stayed put for a moment
 * or is lifted; if it moves first, it's a turn of the wheel instead. A turn
 * keeps going if the thumb drifts off the ring. Drawn in the theme's colours.
 */
@Composable
fun ClickWheel(host: WheelHost, stepDeg: Float, modifier: Modifier = Modifier) {
    val haptics = rememberHaptics()
    val say = rememberSay()
    val step by rememberUpdatedState(stepDeg)
    var pressed by remember { mutableIntStateOf(Btn.NONE) }

    BoxWithConstraints(modifier.clearAndSetSemantics { }) {
        val glyph = maxWidth * 0.11f
        Canvas(Modifier.fillMaxSize().pointerInput(host) {
            val slop = 10.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val c = Offset(size.width / 2f, size.height / 2f)
                val r = size.width / 2f
                val start = down.position - c
                val dist = hypot(start.x, start.y)
                if (dist > r) return@awaitEachGesture
                down.consume()
                val zone = zoneOf(start, r)
                val motion = WheelMotion(step)
                motion.moveTo(angleOf(start), down.uptimeMillis)
                var mode = PENDING
                var repeats = 0
                var nextAt = SystemClock.uptimeMillis() + if (zone == Btn.SELECT) CONFIRM_CENTRE_MS else CONFIRM_RING_MS
                fun press() { mode = HELD; pressed = zone; haptics.tick(); host.button(zone) }
                while (true) {
                    val wait = nextAt - SystemClock.uptimeMillis()
                    val ev = if (mode == SCROLLING) awaitPointerEvent()
                    else withTimeoutOrNull(wait.coerceAtLeast(1)) { awaitPointerEvent() }
                    if (ev == null) {
                        // Held still: the press, then Rockbox's repeats.
                        if (mode == PENDING) press() else { host.button(zone or Btn.REPEAT); repeats++ }
                        nextAt = SystemClock.uptimeMillis() + RbRepeat.intervalMs(repeats)
                        continue
                    }
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) {
                        ch.consume()
                        if (mode == PENDING) press()
                        if (mode == HELD) host.button(zone or Btn.REL)
                        break
                    }
                    ch.consume()
                    val p = ch.position - c
                    if (mode == PENDING && (ch.position - down.position).getDistance() > slop) mode = SCROLLING
                    if (mode == SCROLLING) {
                        // Near the middle the angle jumps about; turns count from the ring outward.
                        if (hypot(p.x, p.y) < r * 0.2f) { motion.reset(); continue }
                        for (s in motion.moveTo(angleOf(p), ch.uptimeMillis)) {
                            haptics.tick()
                            host.button(s.button, s.velocity)
                        }
                    }
                }
                pressed = Btn.NONE
            }
        }) {
            val r = size.minDimension / 2f
            val c = center
            val rin = r * INNER
            val p = Cabbie.palette
            drawCircle(lerp(p.bg, p.fg, 0.22f), r, c)
            drawCircle(Cabbie.Separator, r - 0.5.dp.toPx(), c, style = Stroke(1.dp.toPx()))
            // The pressed button lights up.
            if (pressed != Btn.NONE && pressed != Btn.SELECT) {
                val startAngle = when (pressed) { Btn.MENU -> 225f; Btn.RIGHT -> 315f; Btn.PLAY -> 45f; else -> 135f }
                drawArc(p.fg.copy(alpha = 0.18f), startAngle, 90f, true, Offset(c.x - r, c.y - r), Size(2 * r, 2 * r))
            }
            val centre: Brush = if (p.flat) SolidColor(Cabbie.Gold)
            else Brush.verticalGradient(listOf(Cabbie.GoldLight, Cabbie.Gold, Cabbie.GoldDark), startY = c.y - rin, endY = c.y + rin)
            drawCircle(lerp(p.bg, p.fg, 0.30f), rin + 1.dp.toPx(), c)
            drawCircle(centre, rin, c, alpha = if (pressed == Btn.SELECT) 0.7f else 1f)
        }
        // Labels: Menu at the top, previous / next at the sides, play / pause at the bottom.
        val off = maxWidth * ((1f + INNER) / 4f)
        BasicText(say.menu, Modifier.align(Alignment.Center).offset(y = -off),
            style = Cabbie.small.copy(color = Cabbie.Text, fontWeight = FontWeight.Bold))
        Glyph(G.Prev, Modifier.align(Alignment.Center).offset(x = -off).size(glyph))
        Glyph(G.Next, Modifier.align(Alignment.Center).offset(x = off).size(glyph))
        Row(Modifier.align(Alignment.Center).offset(y = off)) {
            Glyph(G.Play, Modifier.size(glyph * 0.8f))
            Glyph(G.Pause, Modifier.size(glyph * 0.8f))
        }
    }
}

/**
 * The wheel with two keys in the corners beside it, as players with a wheel and a few
 * buttons have: Quick Screen (top left) and context menu (top right). They do what
 * holding Menu or Select does, without the wait ([WheelHost.hotkey]).
 */
@Composable
fun ClickWheelWithKeys(host: WheelHost, stepDeg: Float, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        ClickWheel(host, stepDeg, Modifier.fillMaxSize())
        // The largest circle that fits in a corner of the square outside the wheel.
        val key = maxWidth * KEY
        CornerKey("Q", Modifier.align(Alignment.TopStart).size(key)) { host.hotkey(context = false) }
        CornerKey("C", Modifier.align(Alignment.TopEnd).size(key)) { host.hotkey(context = true) }
    }
}

@Composable
private fun CornerKey(letter: String, modifier: Modifier, onTap: () -> Unit) {
    val haptics = rememberHaptics()
    var down by remember { mutableStateOf(false) }
    Box(
        modifier.clearAndSetSemantics { }.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown().consume()
                down = true
                haptics.tick()
                val up = waitForUpOrCancellation()
                down = false
                if (up != null) { up.consume(); onTap() }
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val p = Cabbie.palette
            val r = size.minDimension / 2f
            drawCircle(lerp(p.bg, p.fg, 0.22f), r, alpha = if (down) 0.6f else 1f)
            drawCircle(Cabbie.Separator, r - 0.5.dp.toPx(), style = Stroke(1.dp.toPx()))
        }
        BasicText(letter, style = Cabbie.body.copy(color = Cabbie.Gold, fontWeight = FontWeight.Bold))
    }
}

/** A corner key's share of the wheel's width: the corner's largest circle is (√2 - 1) / (√2 + 1) ≈ 0.172 of it. */
private const val KEY = 0.165f

/** The centre button's share of the radius. */
private const val INNER = 0.36f

// A touch on a button waits this long for a turn before it counts as a press.
private const val CONFIRM_RING_MS = 120L
private const val CONFIRM_CENTRE_MS = 60L

private const val PENDING = 0
private const val HELD = 1
private const val SCROLLING = 2

/** Clockwise from the top, 0 to 360. */
private fun angleOf(p: Offset): Float {
    val a = Math.toDegrees(atan2(p.x.toDouble(), -p.y.toDouble())).toFloat()
    return if (a < 0) a + 360f else a
}

/** Which button a touch at [p] (from the centre) is on. */
private fun zoneOf(p: Offset, r: Float): Int {
    if (hypot(p.x, p.y) < r * INNER) return Btn.SELECT
    val a = angleOf(p)
    return when {
        a >= 315f || a < 45f -> Btn.MENU
        a < 135f -> Btn.RIGHT
        a < 225f -> Btn.PLAY
        else -> Btn.LEFT
    }
}
