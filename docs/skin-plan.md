# Folkbox: Rockbox themes with the click wheel

Status: S1 and S2 done 2026-12-12 (see the notes under each); S3 not started. Goes with `docs/wheel-plan.md`, which comes first and is written to leave
room for this.

## Goal

Load real Rockbox themes (the `.zip` packages people already have, and cabbiev2 as Rockbox ships it) and draw them
as Rockbox does: the While Playing Screen, the status bar and the menus. They're drawn pixel for pixel in a "virtual
LCD" above the click wheel and scaled up. Someone who has used Rockbox should pick up a favourite theme, put it on,
and find it looks and moves the way they remember.

Rules:

- Rockbox's grammar and meaning. Parsing uses Rockbox's own `lib/skin_parser` (the library behind checkwps and the
  theme editor), compiled into the app. Each tag behaves as in `apps/gui/skin_engine/skin_tokens.c` /
  `skin_render.c`, and lists as in `apps/gui/bitmap/list.c`. A tag Folkbox can't support draws nothing, as an unknown
  tag does in Rockbox. Install reports it, and `docs/DIFFERENCES.md` lists it.
- Themes are user files. Folkbox bundles only cabbiev2 from `third_party/rockbox` (GPL, already credited) and
  doesn't ship or link to look-alike themes of commercial players.
- With no skin theme chosen, nothing changes: the native screens and built-in layouts stay the default.
- Accessibility doesn't regress: skinned screens carry the same TalkBack semantics as native ones, because lists
  stay real Compose rows (S3).
- Each phase ends in something worth releasing on its own.

## Why the parser and not the engine

`apps/gui/skin_engine` (about 8,000 lines) draws through Rockbox's viewport and LCD layer, its font cache, its
backdrop buffers and global playback, settings and battery state. Building it would bring most of `apps/` and
`firmware/drivers/lcd-*` into the app: in effect Rockbox's own Android port. Its LCD size is also fixed when it's
compiled. `lib/skin_parser` (about 1,900 lines, no LCD or `apps/` dependencies) gives the exact grammar. Kotlin draws
from its tree, with a screen size chosen at run time.

## Screen size: no fixed target

A Rockbox theme is drawn for one LCD size. Folkbox takes the theme's size as the virtual LCD:

1. The size of the `.cfg` `backdrop:` bitmap or the skin's `%X` backdrop. A backdrop is always the LCD's size.
2. If there's none, the size in the file names (`name.320x240x16.wps`, the convention in Rockbox's `WPSLIST` and on
   the themes site).
3. If that's missing too, the largest extent of the theme's `%V` viewports, rounded up to a known Rockbox LCD size.

The virtual LCD is scaled up by the largest whole-number factor that fits the screen area, with nearest-neighbour
filtering, and centred on the theme's background colour. Viewports that use `-` (fill) take the virtual LCD's size,
as in Rockbox. A 320×240 theme fills a 1080-pixel-wide phone at 3× above the wheel. In portrait, a 240×320 or
320×480 theme without the wheel fills most of the screen. Any size works; sizes that suit the space look best.

## Phases

### S1. Theme files

- Theme Settings › Browse Theme Files › Install Theme Package… takes a Rockbox theme `.zip` (Storage Access Framework
  `OpenDocument`) and unpacks its `.rockbox/` tree into `filesDir/rockbox/`. It keeps the same paths (`wps/`,
  `themes/`, `fonts/`, `backdrops/`, `icons/`), so the paths in `.cfg` and `.wps` resolve as they do on a player.
  Paths that would escape the folder are refused, and the package size is capped.
- Install runs the parser over each `.wps` / `.sbs` and the font and bitmap readers over what they load, and reports
  the result the way checkwps does: parse errors with Rockbox's line and message, and tags Folkbox doesn't support.
  A theme that fails to parse isn't listed.
- Installed themes join the bundled ones in Browse Theme Files, with a Delete action in the context menu. Applying
  one sets colours as today, and `wps:`, `sbs:`, `font:`, `backdrop:`, `iconset:`, `viewers iconset:` and
  `ui viewport:` to the installed files.
- Cabbiev2 at every size in `third_party/rockbox/wps`, its backdrops and icons, and the fonts it names (converted
  from `third_party/rockbox/fonts` with Rockbox's `convbdf` at build time) are bundled. That gives a theme that works
  with nothing installed, and the test corpus.
- `WpsLayout.of` keeps its built-in names. A `wps` value that names an installed `.wps` file selects the new `SKIN`
  layout. The While Playing Screen list shows the built-in layouts, then the installed skins.

### S2. Skinned While Playing Screen

- **Parser.** Build `lib/skin_parser` (`skin_parser.c`, `skin_scan.c`, `skin_buffer.c`, `tag_table.c`) in
  `CMakeLists.txt` in the host-tool configuration (plain pointers, no `ROCKBOX`). One JNI call parses a file. It
  returns the tree as flat arrays (element type, tag id, parameters, child ranges), which Kotlin turns into a small
  `SkinNode` model, or the error line and message.
- **Fonts.** A Kotlin reader for Rockbox `.fnt` files (format in `firmware/font.c` and `tools/convbdf.c`: a 36-byte
  header, bitmaps, offsets and widths), with glyphs as alpha masks. `%Fl` loads fonts into slots; slot 1 is the
  `.cfg` `font:`.
- **Bitmaps.** A reader for Rockbox `.bmp` files (1, 4, 8, 16, 24 and 32 bit, uncompressed). Android's decoder
  refuses some of these, and Rockbox treats magenta `FF00FF` as transparent.
- **Renderer** (`ui/skin/`), into the virtual LCD:
  - viewports `%V` / `%Vl` / `%Vd`, with foreground, background, gradient and text style (`%Vf`, `%Vb`, `%Vg`,
    `%Vs`)
  - text lines with alignment, scrolling lines (`%s`, at Rockbox's Scroll Speed / Scroll Delay / Scroll Step
    settings) and alternating sublines (`%t`)
  - conditionals `%?…<|>`, `%if` / `%and` / `%or`
  - images `%x` / `%xl` / `%xd` with subimages, and the backdrop `%X`
  - progress `%pb` (bitmap, slider, `vertical`, `nobar`) and volume `%pv`
  - album art `%Cl` / `%Cd`, from the art Folkbox already loads
  - `%wd` / `%we` (status bar off / on for this screen)
- **Tokens.** One `SkinState` snapshot, built from what Now Playing already observes, answers each token:
  - track metadata for the current and next track (`%i?`, `%I?`, `%f?`, `%F?`)
  - time, length and remaining (`%pc` / `%pt` / `%pr`), and playlist position and count (`%pp` / `%pe`)
  - playback status, shuffle and repeat (`%mp` / `%ps` / `%mm`)
  - volume, battery and charging (`%bl` / `%bc` / `%bp`)
  - clock (`%c*`), rating (`%rr`, from Folkbox's ratings) and hold (`%mh`, false)
  - setting values (`%St`) and the current screen (`%cs`)

  Tokens with no meaning on a phone (`%lh`, the disk LED) give Rockbox's "empty" value.
- **Touch.** `%T` regions dispatch the same actions as in Rockbox, mapped back through the scale. Where the skin
  has no regions, the existing Now Playing gestures apply.
- **`%Tp` stays true, even with the wheel on.** Checked 2026-12-11 against `skin_tokens.c`, `skin_touchsupport.c` and
  cabbiev2: `%Tp` means "touchscreen in pointing mode", and Rockbox never consults it for `%T` regions (a region is
  live whenever its viewport is shown). cabbiev2 uses it only to choose its play icon; its transport buttons are
  drawn regardless. Reporting false would misdescribe the phone and remove almost nothing, and could hide a
  theme's seek bar or volume regions where they share a viewport hidden by `%?Tp`. A Folkbox-only tag isn't an
  option either: Rockbox's parser rejects unknown tags, so the theme would no longer load on a player. So touch
  themes keep their transport buttons beside the wheel. Most themes people use with a wheel are made for iPod-
  style players and have none.
- **Redraw.** A Compose `Canvas` shows the bitmap. The skin redraws when `SkinState` changes, and on a timer only
  while a line scrolls or a sub-line or the time changes.
- **TalkBack.** The skin area is one node carrying the title, artist, album and time, with the same custom actions
  as the native Now Playing screen.
- **Tests.**
  - JVM unit tests for the renderer, the `.fnt` and `.bmp` readers and token formatting, on small hand-made trees.
  - An instrumented test parses every bundled cabbiev2 `.wps` / `.sbs`.
  - It also renders the 320×240, 240×320 and 480×800 versions with a fixed `SkinState` and compares them with golden
    images, checked by hand once against Rockbox's simulator or a player.

- **As built (2026-12-12).** Where it differs from the above:
  - The code is in `llm.slop.folkbox.skin` (parser glue, readers, loader, tokens, renderer, theme files) and
    `ui/SkinWps.kt` (the Compose screen). The JNI call returns one serialized buffer (`skin_jni.c`), not flat arrays.
  - Install checks `.sbs` files too and reports their problems, but only the `.wps` decides whether a theme is
    listed. Nothing draws `.sbs`, `iconset:` or `ui viewport:` until S3; their `.cfg` lines load but do nothing.
  - Tests are JVM only (`SkinRenderTest`): the parser output for each bundled cabbiev2 comes from host fixtures
    (`scripts/skin_fixtures.sh`), every size loads and renders to `app/build/skin-test/*.ppm`, and those frames
    were checked by eye against Rockbox's cabbiev2. No golden-image comparison yet.
  - The bundled sizes are 320×240, 400×240, 480×272, 240×320 and 320×480 (`scripts/bundle_cabbiev2.sh`), with the
    backdrops' Rockbox logo swapped for a wordmark (`scripts/debrand_cabbiev2.py`).

### S3. Status bar and themed menus

Rockbox themes draw the status bar from `.sbs` and put every menu in its UI viewport (`%Vi`, or the `.cfg`
`ui viewport:`) in the theme's font, with its iconset and line selector. Many themes go further with `%Lb`, which
draws each list line through a skin viewport, using `%LT` text, `%LI` icon, `%LN` number and `%Lc` selected.

Approach: lists stay Compose. `RockRow` is the one place that draws a list line (`Lists.kt`), so it gets a second
look instead of every screen being rewritten.

- **Status bar.** With a skin theme, `App.kt`'s screen area draws the `.sbs` into the virtual LCD behind
  everything. List titles (`%Lt`, `%Li`) and the current screen (`%cs`) come from the top screen. Native
  `TitleBar` hides, because the theme draws the title. Its action buttons are reached via MENU or the context menu
  instead (S3 checks each screen's buttons and gives each one a home).
- **List area.** The `RockList` is placed exactly over the UI viewport, mapped through the scale. In skin mode,
  `RockRow` draws in the theme's style:
  - the line height from the theme font, the font's glyphs at the same integer scale, and the iconset's icon
  - the selector from the `.cfg` (bar, gradient or pointer), and long selected lines scrolling as in Rockbox
  - or, with `%Lb`, the line rendered through that viewport with the row's text, icon, number and selected state

  The rows remain real Compose rows: touch, the wheel cursor, TalkBack and the scroll bar work unchanged. Scrolling
  snaps to whole lines when the wheel moves the cursor, as on a player. Touch scrolling stays smooth.
- **Icons.** Folkbox's `G` glyphs are mapped to the theme iconset's slots in Rockbox's `themable_icons` order
  (`apps/gui/icon.h`). A glyph with no slot falls back to the native drawing at the same size.
- **Other screens.** Screens that aren't lists draw natively inside the UI viewport with the theme's colours, with
  the status bar still around them: dialogs, the Quick Screen, EQ, Pitch, the colour picker, text entry and plugins.
  A screen that doesn't fit the viewport scrolls. If one is unusable at a small theme size on a real phone, it gets
  the whole screen area instead, recorded in DIFFERENCES.
- **Before starting.** Check that every list line goes through `RockRow`; there are about 200 calls in 18 files.
  Move any hand-made rows onto it first.

## Not doing

- `.fms` (no radio), `.rwps` / `.rsbs` (remote LCDs), `.wrs` (recording screens).
- Emulating greyscale or mono LCDs: 2-bit and 1-bit themes draw in their own shades, with no LCD tint or ghosting.
- A theme downloader or catalogue in the app.
- Theme editing in the app.

## Order and size (S3, agreed 2026-12-12)

After S1 and S2 ship (1.6), S3 goes in four parts, each able to ship alone:

1. **Before starting.** The list-row audit (2026-12-12) found every list line uses `RockRow` except Track Info's and
   Properties' label/value lines (`ContextMenus.kt`), which move onto it with a label-above option and a passive
   (not clickable) mode. The colour picker's preview list, the Graphical EQ cells, About text and lyrics aren't
   list lines and stay as they are. A survey of popular themes (unsupported tags, `.sbs` / `%Lb` / iconset use)
   needs theme zips downloaded by hand: themes.rockbox.org refuses scripts. *Done: 32 themes surveyed
   (`CorpusSurveyTest` re-renders a local copy); the loading fixes went out in 1.6.1.*
2. **S3-a, status bar.** With a theme on, everything above the click wheel (the whole screen without it) is one
   virtual LCD: `.sbs`, menus and the While Playing Screen. *Done (`ui/ThemeFrame.kt`): the `.sbs` or Rockbox's
   inbuilt one (`sb_create_from_settings()`, `%wi` in `skin/RbStatusBar.kt`), `%Vi` / `%VI`, `%Lt` / `%Li`, `%cs`
   by screen, the WPS over the status bar when `skin_has_sbs()`, the theme's `backdrop:`. The bundled cabbiev2
   configs now carry WPSLIST's `sbs: -`, `statusbar: top` and menu backdrop (its logo flattened out). Menus are
   still Folkbox's lists placed in the UI viewport until S3-b.*
3. **S3-b, themed lists** (UI viewport, font, selector, iconset). Reviewed for correctness when done. *Done: `RockRow`
   draws a Rockbox list line in theme mode (`skin/ListLine.kt`, `themedLine` in `ui/Lists.kt`); Track Info and
   Properties moved onto it (`label`, `passive`); the bundled cabbiev2 configs carry WPSLIST's tango iconsets.*
4. **S3-c, `%Lb`.** *Done: `SkinRenderer.renderItem`, `themedItem` in `ui/Lists.kt`; tiles one to a line and
   neighbour offsets are left (DIFFERENCES.md).*
5. **S3-d, other screens** in the UI viewport. *Quick Screen done: `%QT` and the other `%Q` tags make the status
   bar draw it (`Skin.drawsQuickScreen`, `QuickItems.tags`, `Theme.lcdTap` for taps off its touch regions).
   Splashes done: `Splash.show` (in place of toasts) draws `ListLook.splash` in `ThemeFrame`; `ListNote` is a
   theme line, so Yes/No reads as the theme's text. Pitch and the graphical EQ done: `ThemeOff()` gives them the
   whole LCD with the theme off, as Rockbox does; `RbText` draws their text in the theme's font.*

## Order and size (original)

1. Wheel phase 1 (`docs/wheel-plan.md`). Release.
2. S1: theme files. Small. Release with S2.
3. S2: renderer and tokens make up most of it, roughly 2–3k lines of Kotlin for the common tags. Parser glue, fonts
   and bitmaps are each modest. Rare tags get added as themes need them.
4. S3: status bar first (it reuses S2's renderer), then `RockRow`'s skin look, then `%Lb`, then other screens in the
   viewport. Each can ship alone.
5. Wheel phase 2 alongside S3, since both touch the same screens.

## Docs

- In `docs/DIFFERENCES.md`, replace "Theme engine. There is none", "Folkbox doesn't read `.wps` skins" and "Fonts and
  skins aren't available" with what is supported. Cover scaling, installation, the unsupported tags, and any screen
  drawn outside the UI viewport.
- A manual section on installing and choosing themes.
