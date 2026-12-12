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
import android.os.Handler
import android.os.Looper
import android.widget.Toast

/**
 * Rockbox's splash(): a short message. With a theme on screen, it's the theme's splash box
 * in its UI viewport ([ThemeFrame]); otherwise, and when Folkbox isn't in front, a toast.
 */
object Splash {
    /** The theme's handler while one is on screen: takes the text and how long, or says it can't now. */
    @Volatile internal var themed: ((text: String, ms: Long) -> Boolean)? = null

    fun show(ctx: Context, text: String, long: Boolean = false) {
        val app = ctx.applicationContext
        val run = Runnable {
            if (themed?.invoke(text, if (long) 3500L else 2000L) != true)
                Toast.makeText(app, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) run.run() else Handler(Looper.getMainLooper()).post(run)
    }
}
