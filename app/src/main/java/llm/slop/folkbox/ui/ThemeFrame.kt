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
import android.media.AudioManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import llm.slop.folkbox.skin.splash
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.media3.session.MediaController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import llm.slop.folkbox.SettingsStore
import llm.slop.folkbox.skin.ListCfg
import llm.slop.folkbox.skin.ListLook
import llm.slop.folkbox.skin.RbBmp
import llm.slop.folkbox.skin.Skin
import llm.slop.folkbox.skin.SkinRenderer
import llm.slop.folkbox.skin.ThemeFiles
import llm.slop.folkbox.skin.Viewport
import java.io.File
import kotlin.math.roundToInt

/**
 * A theme in use: a .wps skin as the While Playing Screen, with its status bar
 * (the "sbs" setting, or the one Rockbox makes from the Status Bar and UI
 * viewport settings). Together they're one virtual LCD above the click wheel:
 * the status bar draws it, menus go in its UI viewport, and the WPS draws over
 * it (docs/skin-plan.md, S3-a).
 */
internal class Theme(
    val wpsFile: File, val wps: Skin, val sbs: Skin, val renderer: SkinRenderer,
    /** The "iconset" setting's icons, or Rockbox's inbuilt mono ones ([iconsMono]). */
    val icons: RbBmp?, val iconsMono: Boolean,
) {
    /** Where menus go, as of the status bar's last frame (%Vi / %VI); null, the whole LCD. */
    var ui by mutableStateOf<Viewport?>(null)
    /** The screen's title, for the status bar's %Lt. */
    var title by mutableStateOf("")
    /** The screen's title icon (enum themable_icons), for %Li and a list's title line. */
    var titleIcon = -1
    /** The status bar's %Lb as of the last frame: lists draw their items with it. */
    var listCfg by mutableStateOf<ListCfg?>(null)
    /** The selected %Lb item of the list on screen (what skinlist_draw() leaves for %LT and the like). */
    var listItem by mutableStateOf<llm.slop.folkbox.skin.ListItem?>(null)
    /**
     * Draws %Lb items: its own LCD, so the status bar's frame isn't disturbed, with the status
     * bar's tokens (the same state; both draw on the main thread).
     */
    val items = SkinRenderer(sbs, renderer.tokens)
    /** Screens on now that turn the theme off (viewportmanager_theme_enable(false)): see [ThemeOff]. */
    var off by androidx.compose.runtime.mutableIntStateOf(0)
    /** The screen's handler for taps on the LCD that miss the status bar's touch regions. */
    var lcdTap: ((x: Float, y: Float) -> Unit)? = null
    /** The UI viewport's colours as of the last frame. */
    var uiColours by mutableStateOf(sbs.viewports[0].baseFg to sbs.viewports[0].baseBg)

    /** skin_has_sbs(): %we / %wd, else the Status Bar setting. */
    fun showsOnWps(ctx: Context): Boolean = wps.sbOnWps ?: (SettingsStore.get(ctx).int("statusbar") != 0)
}

internal val LocalTheme = staticCompositionLocalOf<Theme?> { null }

/** How lists draw in the theme's UI viewport, and the LCD's scale (screen pixels per LCD pixel). */
internal class ThemeLists(val look: ListLook, val scale: Float, val theme: Theme)

internal val LocalThemeLists = staticCompositionLocalOf<ThemeLists?> { null }

/** The theme in use, or null when the While Playing Screen is one of Folkbox's own layouts. */
@Composable
internal fun rememberTheme(): Theme? {
    val ctx = LocalContext.current
    val store = remember { SettingsStore.get(ctx) }
    fun key() = THEME_SETTINGS.joinToString("\u0000") { cfg ->
        store.catalog.byCfg[cfg]?.let { if (it.isText) store.text(it) else store.int(it).toString() }.orEmpty()
    }
    var key by remember { mutableStateOf(key()) }
    DisposableEffect(store) {
        val l: () -> Unit = { key = key() }
        store.addListener(l)
        onDispose { store.removeListener(l) }
    }
    // The theme and the settings it was loaded with. The first load is before the first frame, so the
    // app doesn't open without its theme and then change; unless the bundled files need unpacking first.
    val loaded = remember {
        mutableStateOf(if (ThemeFiles.isBundled(ctx)) key to loadTheme(ctx) else null)
    }
    androidx.compose.runtime.LaunchedEffect(key) {
        if (loaded.value?.first != key) {
            val k = key
            val t = withContext(Dispatchers.IO) { loadTheme(ctx) }
            loaded.value = k to t
        }
    }
    return loaded.value?.second
}

/** The settings a theme's look comes from. */
private val THEME_SETTINGS = listOf("wps", "sbs", "statusbar", "ui viewport", "font", "backdrop",
    "foreground color", "background color", "iconset")

private fun loadTheme(ctx: Context): Theme? {
    val store = SettingsStore.get(ctx)
    if (WpsLayout.of(store) != WpsLayout.SKIN) return null
    val wpsFile = Skins.file(ctx, WpsLayout.value(store)) ?: return null
    val wps = runCatching { Skins.load(ctx, wpsFile) }.getOrNull() ?: return null
    val lcd = wps.width to wps.height
    val files = ThemeFiles.files(ctx)
    val name = store.catalog.byCfg["sbs"]?.let { store.text(it) }.orEmpty().trim()
    // A custom .sbs, else (or when it won't load) the one sb_create_from_settings() writes.
    val custom = name.takeIf { it.isNotEmpty() && it != "-" }?.let { ThemeFiles.skinFile(files, it, "sbs") }?.takeIf { it.isFile }
    val sbs = custom?.let { runCatching { Skins.load(ctx, it, lcd) }.getOrNull() }
        ?: runCatching { Skins.load(ctx, File(files.root, "wps/statusbar.sbs"), lcd, inbuiltSbs(store, lcd.second)) }.getOrNull()
        ?: return null
    // iconset: a strip of Icon_Last_Themeable icons; "-" is Rockbox's inbuilt one (mono, 6x8).
    val iconset = store.catalog.byCfg["iconset"]?.let { store.text(it) }.orEmpty().trim()
    val user = iconset.takeIf { it.isNotEmpty() && it != "-" }?.let { files.resolve(it) }?.takeIf { it.isFile }
        ?.let { runCatching { RbBmp.read(it.readBytes()) }.getOrNull() }
    val icons = user ?: runCatching { RbBmp.read(ctx.assets.open("rockbox_default_icons.bmp").use { it.readBytes() }) }.getOrNull()
    return Theme(wpsFile, wps, sbs, Skins.renderer(ctx, sbs), icons, user == null)
}

/** Rockbox sb_create_from_settings(): the inbuilt bar where the Status Bar setting puts it, and the UI viewport. */
internal fun inbuiltSbs(store: SettingsStore, lcdHeight: Int): String {
    val bar = store.int("statusbar") // 0 off, 1 top, 2 bottom
    val h = llm.slop.folkbox.skin.RbStatusBar.HEIGHT
    val sb = StringBuilder()
    if (bar != 0) sb.append("%V(0,${if (bar == 2) lcdHeight - h else 0},-,$h,0)\n%wi\n")
    // "x,y,w,h,font" and, in a theme's config, ",fg,bg" after.
    val ui = store.catalog.byCfg["ui viewport"]?.let { store.text(it) }.orEmpty().trim().split(',')
    when {
        // Rockbox takes the setting only with its colours; without them it's "-".
        ui.size >= 7 -> sb.append("%ax%Vi(-,${ui.take(5).joinToString(",")}) %Vf(${ui[5]}) %Vb(${ui[6]})\n")
        else -> {
            val y = if (bar == 1) h else 0
            sb.append("%ax%Vi(-,0,$y,-,${if (bar == 0) lcdHeight else lcdHeight - h},1)\n")
        }
    }
    return sb.toString()
}

/**
 * For a screen Rockbox shows with the theme off (the pitch screen, the graphical EQ): while it's
 * on, the LCD has no status bar or backdrop, just the Foreground and Background colours and the
 * UI font, and the screen gets all of it.
 */
@Composable
internal fun ThemeOff() {
    val theme = LocalTheme.current ?: return
    DisposableEffect(theme) {
        theme.off++
        onDispose { theme.off-- }
    }
}

/** The list look in [font] and [fg] on [bg] at scale [k]. */
@Composable
private fun themeLists(theme: Theme, font: llm.slop.folkbox.skin.RbFont, fg: Int, bg: Int, k: Float): ThemeLists? {
    val ctx = LocalContext.current
    val store = remember { SettingsStore.get(ctx) }
    val density = LocalDensity.current.density
    val p = Cabbie.palette
    val padding = store.int("list padding")
    if (k <= 0f) return null // no room at all (a zero-sized window)
    return remember(theme, font, k, p, fg, bg, padding, density) {
        fun rgb(c: androidx.compose.ui.graphics.Color) = c.toArgb() and 0xFFFFFF
        // list_init_item_height(): on a touchscreen, Auto is a third of an inch (4/12 of the dpi).
        val lcdDpi = density * 160f / k
        val line = (if (padding < 0) maxOf((lcdDpi * 4 / 12).toInt(), font.height) else font.height + padding)
            .coerceAtMost(1024)
        val sep = when { p.separatorPx < 0 -> 1; else -> p.separatorPx }
        ThemeLists(ListLook(font, fg, bg, p.selectorType, rgb(p.selStart), rgb(p.selEnd), rgb(p.selText),
            theme.icons, theme.iconsMono, line, sep, rgb(p.separator)), k, theme)
    }
}

/** Rockbox's enum current_activity (apps/misc.h) for a screen, as %cs reads it. */
private fun activityOf(screen: Screen): Int = when (screen) {
    Screen.MainMenu -> 1
    Screen.NowPlaying, Screen.AlbumArt -> 2
    Screen.Playlist, Screen.Cuesheet -> 5
    Screen.Settings, Screen.Sound, Screen.SettingsAt -> 6
    Screen.Browser -> 7
    Screen.Database -> 8
    Screen.Plugins -> 9
    Screen.QuickScreen -> 10
    Screen.Pitch -> 11
    Screen.Playlists, Screen.AddToPlaylist -> 13
    Screen.PluginRfa, Screen.PluginLrc, Screen.PluginScrobbler, Screen.PluginAlarm -> 14
    Screen.ContextMenu, Screen.CurrentPlaylist -> 15
    Screen.System -> 16
    Screen.Bookmarks, Screen.BookmarkList -> 18
    Screen.Shortcuts -> 19
    Screen.TrackInfo -> 20
}

/**
 * The icon Rockbox gives a screen's title (enum themable_icons in apps/gui/icon.h), as %Li reads it:
 * the menu's own icon, Icon_Rockbox for the main menu.
 */
private fun titleIconOf(screen: Screen): Int = when (screen) {
    Screen.MainMenu -> 31                                   // Icon_Rockbox
    Screen.Browser -> 1                                     // Icon_Folder
    Screen.Database, Screen.Sound -> 0                      // Icon_Audio
    Screen.Settings, Screen.SettingsAt -> 23                // Icon_General_settings_menu
    Screen.Playlist, Screen.Playlists, Screen.CurrentPlaylist, Screen.AddToPlaylist -> 2 // Icon_Playlist
    Screen.Plugins, Screen.PluginRfa, Screen.PluginLrc, Screen.PluginScrobbler, Screen.PluginAlarm -> 9 // Icon_Plugin
    Screen.Bookmarks, Screen.BookmarkList -> 10             // Icon_Bookmark
    Screen.System -> 24                                     // Icon_System_menu
    Screen.NowPlaying, Screen.AlbumArt -> 4                 // Icon_Wps
    else -> 19                                              // Icon_Submenu
}

/**
 * The theme's LCD: the status bar drawn whole, scaled as the WPS is, and
 * [content] (the screen) in its UI viewport. The While Playing Screen gets the
 * whole LCD and draws the status bar under itself when it shows there.
 */
@Composable
internal fun ThemeFrame(theme: Theme, controller: MediaController?, nav: Nav, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val pb = rememberPlayback(controller)
    theme.titleIcon = titleIconOf(nav.top)
    val store = remember { SettingsStore.get(ctx) }
    val quick = if (theme.sbs.drawsQuickScreen) rememberQuickItems(store).tags(store) else emptyMap()
    val state = pb.skinState(ctx).copy(activity = activityOf(nav.top), listTitle = theme.title, titleIcon = theme.titleIcon,
        quick = quick, listItem = theme.listItem)
    // A new screen has no list drawn yet (Rockbox's skinlist_set_cfg(NULL) on an activity change).
    DisposableEffect(nav.top) { onDispose { theme.listItem = null } }
    // A quick screen the status bar draws leaves the UI viewport to it.
    val uiDrawn = !(theme.sbs.drawsQuickScreen && nav.top == Screen.QuickScreen)
    androidx.compose.runtime.SideEffect { theme.renderer.uiDrawn = uiDrawn }
    val wpsShown = nav.top == Screen.NowPlaying && pb.s.count > 0
    // Splashes while Folkbox is in front: the theme's box (Rockbox splash()), until its time is up.
    var splash by remember { mutableStateOf<Pair<String, Long>?>(null) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(theme, lifecycle) {
        val show: (String, Long) -> Boolean = { text, ms ->
            lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
                .also { if (it) splash = text to System.currentTimeMillis() + ms }
        }
        Splash.themed = show
        onDispose { if (Splash.themed === show) Splash.themed = null }
    }
    splash?.let { (_, until) ->
        androidx.compose.runtime.LaunchedEffect(splash) {
            kotlinx.coroutines.delay(until - System.currentTimeMillis())
            splash = null
        }
    }
    CompositionLocalProvider(LocalTheme provides theme, LocalPlayback provides pb) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            SkinView(theme.renderer, state, pb.tags.art, Modifier.fillMaxSize(), Modifier,
                afterRender = {
                    val ui = theme.renderer.uiViewport()
                    theme.ui = ui
                    theme.uiColours = ui?.let { theme.renderer.colours(it) } ?: theme.uiColours
                    theme.listCfg = theme.renderer.listCfg
                }, onMiss = { x, y ->
                    // Only on the LCD: Rockbox's touchscreen has no margins.
                    if (x >= 0f && y >= 0f && x < theme.sbs.width && y < theme.sbs.height) theme.lcdTap?.invoke(x, y)
                }) { action, region, touch, f ->
                when (action) {
                    "progressbar" -> if (touch == SkinTouch.RELEASE && pb.s.durationMs > 0)
                        controller?.seekTo((f * pb.s.durationMs).toLong())
                    "volume" -> {
                        val am = ctx.getSystemService(AudioManager::class.java)
                        am.setStreamVolume(AudioManager.STREAM_MUSIC,
                            (f * am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).roundToInt(), 0)
                        pb.volumeAt = System.currentTimeMillis()
                    }
                    else -> if (touch == SkinTouch.TAP || touch == SkinTouch.LONG) skinAction(action, region, controller, nav, ctx)
                }
            }
            val density = LocalDensity.current
            val w = constraints.maxWidth.toFloat()
            val h = constraints.maxHeight.toFloat()
            val (k, at) = fit(theme.sbs.width, theme.sbs.height, w, h)
            val off = theme.off > 0
            val vp = if (wpsShown || off) null else theme.ui
            // The whole frame for the WPS; the whole LCD with the theme off; else the UI viewport.
            val x = if (off) at.x else if (vp == null) 0f else at.x + vp.x * k
            val y = if (off) at.y else if (vp == null) 0f else at.y + vp.y * k
            val vw = if (off) theme.sbs.width * k else if (vp == null) w else vp.width * k
            val vh = if (off) theme.sbs.height * k else if (vp == null) h else vp.height * k
            // viewport_set_fullscreen(): the Foreground and Background Color settings.
            val offFg = store.int("foreground color") and 0xFFFFFF
            val offBg = store.int("background color") and 0xFFFFFF
            val lists = if (off) themeLists(theme, theme.sbs.uiFont, offFg, offBg, k)
                else themeLists(theme, vp?.font ?: theme.sbs.uiFont, theme.uiColours.first, theme.uiColours.second, k)
            Box(Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .size(with(density) { vw.toDp() }, with(density) { vh.toDp() })
                .then(if (off) Modifier.background(androidx.compose.ui.graphics.Color(offBg or -0x1000000))
                    // The theme off: the status bar's touch regions are too (sb_bypass_touchregions()),
                    // so a touch here stops here rather than reaching them.
                    .pointerInput(Unit) {} else Modifier)) {
                // Lines are as tall as the theme draws them, often under 48 dp: without Compose's
                // minimum touch target, TalkBack's bounds are the lines' own (not a slice above).
                val vc = LocalViewConfiguration.current
                val exact = remember(vc) {
                    object : ViewConfiguration by vc { override val minimumTouchTargetSize = DpSize.Zero }
                }
                CompositionLocalProvider(LocalThemeLists provides lists, LocalViewConfiguration provides exact) { content() }
                val text = splash?.first
                if (text != null && lists != null)
                    SplashBox(lists, text, (vw / k).toInt(), (vh / k).toInt(), theme.sbs.height)
                // TalkBack reads a splash as a change to this live region, which stays put: a node
                // that only appears with the text isn't announced reliably.
                Box(Modifier.size(1.dp).semantics {
                    liveRegion = LiveRegionMode.Polite
                    if (text != null) contentDescription = text
                })
            }
        }
    }
}

/**
 * A splash ([Splash]) in the [vw] x [vh] LCD-pixel viewport of an LCD [lcdHeight] high, drawn as
 * the theme draws it; taps go through to what's under it (TalkBack hears it from [ThemeFrame]).
 */
@Composable
private fun SplashBox(lists: ThemeLists, text: String, vw: Int, vh: Int, lcdHeight: Int) {
    val k = lists.scale
    val img = remember(lists, text, vw, vh, lcdHeight) { lists.look.splash(vw, vh, text, lcdHeight) } ?: return
    val bitmap = remember(img) {
        android.graphics.Bitmap.createBitmap(img.px, img.w, img.h, android.graphics.Bitmap.Config.ARGB_8888)
            .asImageBitmap()
    }
    val density = LocalDensity.current
    androidx.compose.foundation.Canvas(Modifier
        .offset { IntOffset((img.x * k).roundToInt(), (img.y * k).roundToInt()) }
        .size(with(density) { (img.w * k).toDp() }, with(density) { (img.h * k).toDp() })) {
        drawImage(bitmap, IntOffset.Zero, androidx.compose.ui.unit.IntSize(img.w, img.h), IntOffset.Zero,
            androidx.compose.ui.unit.IntSize((img.w * k).roundToInt(), (img.h * k).roundToInt()),
            filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
    }
}
