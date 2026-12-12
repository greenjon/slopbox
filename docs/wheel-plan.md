# Folkbox click wheel

Status: phase 1 built 2026-12-11 (wheel, keymap, list cursor, Now Playing, layout, settings, docs); phase 2 built 2026-12-11 (value pages, Quick Screen, Yes/No, Graphical EQ, Pitch, Colour Picker, Bookmarks, Alarm Clock, LRC player; playlist editing through the context menu; Rater keys touch only). Rockbox themes follow in `docs/skin-plan.md`; the steps marked
"(themes)" below leave room for them.

## Goal

An optional on-screen click wheel that drives Folkbox the way Rockbox drives a scroll-wheel player. Rockbox users
should find it behaves exactly as they expect; everyone else gets a one-thumb way to use the app.

Rules for every step:

- Behaviour comes from Rockbox's scroll-wheel keymap, `third_party/rockbox/apps/keymaps/keymap-ipod.c`, context by
  context, not from any commercial player. Where Folkbox differs, it goes in `docs/DIFFERENCES.md` in the same change.
- Use the Rockbox setting when one exists (`keyclick`, voice menus, list wraparound); new Folkbox settings only where
  Rockbox has nothing.
- The wheel is a generic ring drawn in the theme's colours. No product names, trademarked colourways or look-alike
  skins.
- Touch keeps working everywhere. With the wheel off, nothing changes.

## Approach

The wheel emits Rockbox buttons (SCROLL_FWD, SCROLL_BACK, SELECT, MENU, PLAY, LEFT, RIGHT), each as press, repeat
and release, and the top screen interprets them like the matching keymap context.

Not D-pad key events with Compose focus: nothing in the app handles key events or draws focus today, the meaning of
the wheel changes by screen (volume on Now Playing, value in settings) so every screen would need overrides anyway,
and nine screens use custom gestures that focus cannot reach (`NowPlaying.kt`, `MiniPlayer.kt`, `Menus.kt`,
`GraphicalEq.kt`, `PitchScreen.kt`, `ColorPicker.kt`, `AlarmClockScreen.kt`, `LrcPlayerScreen.kt`, the `RockList.kt`
scrollbar). Hardware keys (keyboard, Bluetooth remote, car D-pad) can be mapped onto the same Rockbox buttons later
at little cost.

## Phase 1: wheel, lists, Now Playing, layout

### 1. Wheel control

New `ui/ClickWheel.kt`:

- Finger angle → steps, with a sensitivity setting (degrees per step).
- Acceleration on fast spins, ported from Rockbox's `HAVE_WHEEL_ACCELERATION` curve in
  `firmware/drivers/button.c`.
- Four outer buttons (MENU top, PLAY bottom, LEFT, RIGHT) and centre SELECT, with press / repeat / release using
  Rockbox's repeat timing.
- Each step gives `Haptics.tick()`, plus Rockbox's `keyclick` sound if the engine plays it (check first).
- Once a drag starts on the ring it keeps tracking angle if the thumb drifts off; a centre deadzone stops a scroll
  start from counting as SELECT. Fixed, well-tuned values, not settings.
- Step and acceleration maths is pure Kotlin with unit tests.

### 2. Dispatch

The top screen in `App.kt`'s nav stack registers a wheel handler; a screen without one gets the standard list
context (`button_context_standard`).

(themes) Each context's actions live in one table that the wheel, touch gestures and, later, a skin's `%T` touch
regions all call, so the skinned and native Now Playing screens share `button_context_wps`.

### 3. List cursor

The core of the work. `RockList` / `RockRow` get a list-level cursor, drawn with the existing selector bar or
pointer (`Lists.kt`), shown only when the wheel is on.

- Scroll moves the cursor and keeps it visible; SELECT = tap; SELECT held = long-press (context menu).
- Touching a row moves the cursor there.
- (themes) The cursor belongs to the list, not to the composable that draws the line. `RockRow` reads "selected"
  from it, so S3's themed line drawing in `RockRow` gets the cursor, touch and TalkBack for free. Moving the cursor
  scrolls by whole lines.
- Choice lists start on the current value, as in Rockbox.
- With Rockbox voice menus on, `Talk.kt` speaks the row under the cursor on each move.
- MENU / LEFT behave as in the standard and tree contexts (back, Quick Screen on MENU held, PLAY returns to Now
  Playing, PLAY held stops).

### 4. Now Playing and browsers

From `button_context_wps`:

- Scroll = volume.
- LEFT / RIGHT = previous / next; held = seek.
- SELECT = back to browsing; SELECT held = context menu.
- MENU = menu; MENU held = Quick Screen (via `openQuick`, which already honours "shortcuts instead of Quick
  Screen").
- PLAY = play / pause; PLAY held = stop.

These call the engine directly, not through `HeadsetButton.kt` (which only accepts legacy controllers).

### 5. Layout and settings

One container in `App.kt`: wheel below the screen in portrait; on the right, left or hidden in landscape.

(themes) The container is "screen area + wheel". The screen area can be given an aspect ratio and an
integer-scaled virtual LCD: a skin theme asks for its LCD's size, while native screens fill whatever is there.
Phase 1 builds only the plain case, but keeps the screen area one composable with its own size, so the skin can
take it over later. Rotation
already works (no orientation lock; Now Playing has a landscape layout at `NowPlaying.kt:244`).

New Folkbox settings under Theme Settings › Folkbox:

- Click Wheel: Off / On (default Off)
- Wheel Side in Landscape: Right / Left / None (default Right)
- Wheel Sensitivity

## Phase 2: remaining screens

Each follows its keymap context; until done, they work by touch only.

- Setting value pages (`button_context_settings`: scroll = value, SELECT = OK, MENU = cancel)
- Graphical EQ, Pitch (`button_context_pitchscreen`), Colour Picker
- Yes/No dialogs (`button_context_yesno`), Quick Screen (`button_context_quickscreen`), Bookmarks
  (`button_context_bmark`)
- Alarm Clock, LRC player, Rater, plugins
- Playlist viewer editing (move / remove) via the context menu rather than drag and swipe

## Docs

- `docs/DIFFERENCES.md` entry for each wheel behaviour that differs from Rockbox.
- Manual section on the wheel.

## Open questions

- Decided 2026-12-11: the wheel hides under TalkBack; the mini-player stays; Q and C keys sit in the corners
  beside the wheel; the While Playing Screen drops its previous / next buttons with the wheel on.

## Not doing

Haptic style / intensity menus and custom waveforms; click routing to the phone speaker; user-loaded images for the wheel itself (Rockbox themes skin the screen above it: `docs/skin-plan.md`);
a wheel in the home-screen widget; centre-press scrubber or rating modes on Now Playing (not Rockbox behaviour);
fold-phone cover screens. Maybe later: a Hold lock, and wheel control for PictureFlow if it runs in Folkbox.
