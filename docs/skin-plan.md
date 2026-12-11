# Folkbox: Rockbox skins with the click wheel

Status: planned 2026-12-11, not started. Goes with `docs/wheel-plan.md`; that plan comes first and is changed
only where noted below.

## Goal

Load real Rockbox themes (the `.zip` packages people already have, or the ones Rockbox ships) and show their While
Playing Screen in a "virtual LCD" above the click wheel, pixel for pixel, scaled up. Whether the wheel is on or off,
the theme draws the screen. Menus stay native at first (phase S3 decides whether to theme them).

Rules:

- Rockbox's grammar and meaning. Parsing uses Rockbox's own `lib/skin_parser` (the library behind checkwps and the
  theme editor), not a home-grown parser. Each tag behaves as in `apps/gui/skin_engine/skin_tokens.c` /
  `skin_render.c`. A tag Folkbox can't support draws nothing, as an unknown tag does in Rockbox, and is listed in
  `docs/DIFFERENCES.md`.
- Themes are user files. Folkbox bundles only cabbiev2 from `third_party/rockbox/wps` (GPL, already credited). It
  doesn't ship or link to look-alike themes of commercial players.
- With no skin theme chosen, nothing changes: the built-in layouts stay the default.
- Accessibility doesn't regress: the skinned screen carries the same TalkBack semantics as the native one.

## Why not compile Rockbox's skin engine

`apps/gui/skin_engine` (about 8,000 lines) draws through Rockbox's viewport and LCD layer, its font cache, its
backdrop buffers and the global playback, settings and battery state. Building it means bringing most of `apps/` and
`firmware/drivers/lcd-*` into the app: in effect Rockbox's own Android port. `LCD_WIDTH`/`LCD_HEIGHT` are also fixed
when it's compiled, but themes come in many sizes. Rendering in Kotlin from Rockbox's parse tree keeps the exact
grammar and lets the screen size change at run time.

## Screen size: no fixed target

A Rockbox theme is drawn for one LCD size. Folkbox takes the theme's size as the virtual LCD:

1. The size of the `.wps` backdrop (`%X`) or of the `.cfg` `backdrop:` bitmap, if there is one. It always matches
   the LCD.
2. If neither exists, the size in the file name (`name.320x240x16.wps`, the convention in Rockbox's `WPSLIST` and on
   the themes site).
3. If that's missing too, the largest extent of the theme's `%V` viewports, rounded up to a known Rockbox LCD size.

The virtual LCD is drawn at 1:1 into an `ImageBitmap`. It's scaled up by the largest whole-number factor that fits
the screen area, with nearest-neighbour filtering, and centred on the theme's background colour. Viewports that use
`-` (fill) take the virtual LCD's size, as in Rockbox. A 320×240 theme fills a 1080-pixel-wide phone at 3× above the
wheel. A 240×320 or 320×480 theme in portrait without the wheel fills most of the screen. Any size works; sizes that
suit the space simply look best.

## Phases

### S1. Theme files

- Theme Settings › Browse Theme Files › "Install Theme Package…" takes a Rockbox theme `.zip` (Storage Access
  Framework `OpenDocument`). It unpacks the `.rockbox/` tree into `filesDir/rockbox/` with the same paths (`wps/`,
  `themes/`, `fonts/`, `backdrops/`, `icons/`), so the paths in `.cfg` and `.wps` resolve as they do on a player.
  Zip paths are checked against escaping the folder. Size is capped.
- The installed themes' `.cfg` files join the bundled ones in Browse Theme Files. Applying one sets colours as
  today, and sets `wps:`, `sbs:`, `font:`, `backdrop:`, `iconset:` and so on to the installed files.
- Cabbiev2 at every size in `third_party/rockbox/wps` is copied into assets at build time. It's the test corpus and
  a theme that works with nothing installed.
- `WpsLayout.of` keeps its built-in names. A `wps` value that names an installed `.wps` file selects the new
  `SKIN` layout. The While Playing Screen list shows the built-in layouts, then the installed skins.

### S2. Skinned While Playing Screen

- **Parser.** Build `lib/skin_parser` (`skin_parser.c`, `skin_scan.c`, `skin_buffer.c`, `tag_table.c`) in
  `CMakeLists.txt`, in the host-tool configuration (plain pointers, no `ROCKBOX`). A JNI call returns the tree as a
  flat array (element type, tag id, parameters, children), which Kotlin turns into a small `SkinNode` model.
  Parse errors report Rockbox's line and message, as checkwps does.
- **Fonts.** A Kotlin reader for Rockbox `.fnt` files (format in `firmware/font.c` and `tools/convbdf.c`): a 36-byte
  header, bitmaps, offsets and widths, with glyphs drawn as alpha masks. `%Fl` loads fonts; slot 1 is the `.cfg`
  `font:` or, failing that, a bundled Rockbox font (from `third_party/rockbox/fonts`, converted at build time).
- **Bitmaps.** A reader for Rockbox `.bmp` files (1, 4, 8, 16, 24 and 32 bit, uncompressed). Android's decoder
  rejects some of these, and Rockbox's magenta `FF00FF` means transparent.
- **Renderer** (`ui/skin/`), one pass per frame into the virtual LCD:
  - viewports `%V` / `%Vl` / `%Vd` with foreground, background and gradient (`%Vf`, `%Vb`, `%Vg`)
  - text lines with alignment (`%al` / `%ac` / `%ar`), scrolling lines (`%s`) and alternating sublines (`%t`)
  - conditionals `%?…<|>`, and `%if` / `%and` / `%or`
  - images `%x` / `%xl` / `%xd` with subimages, and the backdrop `%X`
  - progress `%pb` (bitmap, slider, the `vertical` and `nobar` options) and volume `%pv`
  - album art `%Cl` / `%Cd`, from the art Folkbox already loads
  - the playback-state tokens below
- **Tokens.** One `SkinState` snapshot, built from what Now Playing already observes, answers each token:
  - track metadata, current and next (`%i?`, `%I?`, `%f?`, `%F?`)
  - time, length and remaining (`%pc` / `%pt` / `%pr`), playlist position and count (`%pp` / `%pe`)
  - playback status, shuffle and repeat (`%mp` / `%ps` / `%mm`), volume, battery and charging (`%bl` / `%bc` /
    `%bp`), clock (`%c*`), rating (`%rr`, from Folkbox's ratings) and hold (`%mh`, false)
  - settings values (`%St`)
  - tokens with no meaning on a phone (for example `%lh`, the disk-activity LED) give Rockbox's "empty" value
- **Touch.** `%T` touch regions in the skin dispatch the same actions as Rockbox, mapped back through the integer
  scale. Outside any region, the existing Now Playing gestures apply, unless the skin defines regions that cover the
  screen.
- **Redraw.** A Compose `Canvas` shows the bitmap. The skin redraws when `SkinState` changes, and on a timer only
  while something scrolls or the time changes (Rockbox's `%s` and `%t` speeds).
- **TalkBack.** The skin area is one node with the title, artist, album and time, and the same custom actions as
  the native Now Playing screen.
- **Tests.** JVM unit tests for the renderer, the `.fnt` and `.bmp` readers, and token formatting, using small
  hand-made trees. An instrumented test parses every cabbiev2 `.wps`, `.sbs` and `.fms` in the corpus, then renders
  320×240 and 240×320 and compares them with golden images reviewed once by hand.

### S3. Status bar and themed menus: decide after S2

Rockbox themes also draw the status bar (`.sbs`) and place menus in its `%Vi` viewport, in the theme's font, with
its iconset and line selector. Doing this means a second renderer for `RockList` into the virtual LCD, driven by the
wheel's list cursor. Wheel phase 1 builds that cursor, so it's within reach, but it covers every menu screen. It
also needs a way back to native screens for dialogs, pickers and text entry, which themes can't draw. Decide on
real use after S2. The cheap step that comes first: draw the `.sbs` backdrop behind the native lists and take the
theme's `.cfg` colours, which already work.

## Changes to `docs/wheel-plan.md`

- **Layout (step 5).** The container is "screen area + wheel". Its screen area accepts an aspect ratio: a skin
  theme asks for its virtual LCD's ratio, and native screens fill whatever is there. Build the container that way in
  phase 1 so S2 fits without rework.
- **Dispatch (step 2).** Wheel buttons reach the skinned Now Playing screen through the same handler as the native
  one (`button_context_wps`). Skin touch regions call those handlers too, so the wheel, skin `%T` regions and
  gestures share one action table.
- **"Not doing".** "User-loaded skin images" stays: that's about skinning the wheel itself. Rockbox themes skin the
  screen above it, which this plan covers.

## Not doing

- `.fms` (no radio), `.rwps` / `.rsbs` (remote LCDs), `.wrs` (recording screens).
- Greyscale and mono themes draw in their own two or four shades; there's no attempt to emulate an LCD's look.
- A theme downloader or catalogue in the app.

## Order and size

1. Wheel phase 1 (`docs/wheel-plan.md`), with the layout change above.
2. S1: theme files. Small.
3. S2: the biggest piece. Parser, font and bitmap readers are each modest. Most of the work is the renderer and the
   token table, roughly 2–3k lines of Kotlin for the common tags. The long tail of rare tags gets added on request.
4. Wheel phase 2 and S3, as use shows.

## Docs

- In `docs/DIFFERENCES.md`, replace "Theme engine. There is none" and "Folkbox doesn't read `.wps` skins" with what
  is supported. List the unsupported tags, the scaling, and theme installation.
- A manual section on installing and choosing themes.
