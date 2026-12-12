# 4. The While Playing Screen

The While Playing Screen (WPS) shows what's playing. Open it with *Now
Playing* in the main menu, or the mini-player at the bottom of any list.

## The Cabbie layout

The default layout follows Rockbox's cabbiev2 theme:

- the **NOW PLAYING** bar
- the album art, then the album, title and artist (and the codec and bit
  rate). Without art, the track lines move up and the genre and codec lines
  fill the space.
- the next track, at the bottom of the track area
- the **progress bar**, then the elapsed time, the track's place in the
  playlist ("3 of 12") and the time left
- the **controls**: rewind/previous, fast forward/next, volume, shuffle,
  repeat and play/pause

Other layouts are described [below](#layouts).

## Controls

| Control | Tap | Hold |
|---|---|---|
| ⏮ | Previous track (or the start of this one, per *Rewind Across Tracks*) | Rewind, speeding up as you hold |
| ⏭ | Next track | Fast forward, speeding up as you hold |
| 🔊 | Shows the volume bar for a moment | |
| Shuffle | Turns shuffle on or off | |
| Repeat | Steps through Off, All, One, Shuffle and A-B | |
| ▶ / ❚❚ | Play or pause | Stop |
| Progress bar | Jumps there | Drag to seek; the bar thickens while you drag |
| Time left | Switches between the time left and the track's length | |

Rewind and fast forward follow Rockbox's *FF/RW Min Step* and *FF/RW Accel*
settings (*Playback Settings › Fast-Forward/Rewind*). With the phone's
volume keys, the volume bar appears too. Folkbox has one volume, the
phone's media volume, which the *Volume* setting also changes.

## Touch and gestures

**Tap the album art** to open the current playlist, as in cabbiev2.

**Tap the track lines or the space around the art** for the pop-up, which
holds three buttons for a few seconds:

- **Folder:** the file browser (at the playing track, if *Follow Playlist*
  is on) or the browser you started from.
- **Q:** the Quick Screen (or Shortcuts; see [Quick
  Screen](03-interface.md#quick-screen)).
- **C:** the WPS context menu (below). Holding **C** runs the *WPS
  Hotkey*.

**Gestures** work over the art and the track lines. Each can be turned off
in *Settings › Theme Settings › Folkbox › Now Playing Gestures*; all are on
by default.

| Gesture | Does |
|---|---|
| Swipe left | Next track |
| Swipe right | Previous track |
| Swipe up | The current playlist |
| Double-tap | Play or pause |
| Long-press | The context menu |
| Drag up or down along the right edge | Volume (the volume bar shows) |

With *Double-Tap* on, a single tap waits a moment to be sure it isn't a
double one, so the pop-up and the playlist open a little later. Turn
Double-Tap off if that bothers you.

## The context menu

The **C** button (or a long-press) opens the WPS context menu:

- **Current Playlist:** view, save, reshuffle, sort, and the playlist's
  playing time
- **Add to Playlist…**
- **Sound Settings**, **Playback Settings**
- **Minimum Stars:** pass over tracks rated below this (see
  [Playback Settings](07-settings.md#playback-settings))
- **Bookmarks:** create a bookmark, or list this playlist's bookmarks
- **Set Song Rating** (with *Gather Runtime Data* on)
- **Show Track Info:** every tag Rockbox's parser read, plus codec, bit
  rate, ReplayGain and file details
- **Show in Files:** opens the file browser at the track
- **Pitch:** the pitch screen (below)
- **Browse Cuesheet** (when the track has a cuesheet)
- **View Album Art**
- **Delete** the file (asks first)
- the items set in *General Settings › While Playing Screen* (*Set Context
  Item 1–4*): for example Open Plugin, Show Track Info, Delete

**The WPS Hotkey** (*General Settings › While Playing Screen › WPS Hotkey*)
is run by holding the **C** button. Set it to *Open Plugin* and choose a
plugin, such as the LRC Player, to open it with one press.

## A-B repeat

Set *Repeat* to **A-B** (tap the repeat button until it shows A-B). A row
of three buttons appears above the controls:

- **A:** sets the start point to where playback is now.
- **B:** sets the end point and jumps back to A. From then on, the part
  between A and B loops.
- **A-B ✕:** clears both points.

The points are marked on the progress bar with arrows, as in Rockbox.

## Cuesheets

When a track has a cuesheet (embedded, or a `.cue` file beside it; see
*Playback Settings › Cuesheet Support*), its sub-tracks are marked on the
progress bar, next/previous move between them, and *Browse Cuesheet* in
the WPS context menu lists them so you can jump to one.

## The pitch screen

*Pitch* in the context menu opens Rockbox's pitch screen, with the touch
layout of Rockbox's pitch screen plugin. It changes the playback speed and
pitch: by rate (both together, like a turntable), by semitones, or, with
*Sound Settings › Timestretch* on, speed and pitch separately. The cells
step the value; hold one to repeat. The setting is kept when Folkbox
restarts, as Rockbox does.

## Layouts

*Settings › Theme Settings › While Playing Screen* chooses the layout. It's
saved in Rockbox's `wps` setting, under the names in brackets.

- **Cabbie** (`cabbiev2`): the screen described above. The default.
- **Big Art** (`slop-bigart`): the album art as big as fits, with the title,
  artist and album over its bottom edge, on a blurred copy of the art
  (Android 12 and later). Tracks without art fall back to large type.
- **Large** (`slop-large`): no art; very large type and bigger buttons, for
  the car or the gym.
- **Minimal** (`slop-minimal`): no art; the track lines, the progress bar,
  skip and play/pause only.
- **Rater** (`slop-rater`): Minimal with keys for rating, described below.

The gestures, the pop-up and the controls work the same way in every
layout. When the phone is turned sideways, every layout puts the art and
track on the left and the progress bar and controls on the right.

**Album Art Colours** (*Theme Settings › Folkbox*, off by default) take the
bar and button colours from the album art while the playing screen is
showing, and go back to your theme's colours everywhere else.

## Rockbox themes

Folkbox can draw a Rockbox theme's While Playing Screen (its `.wps` skin)
as a player would, pixel for pixel, made bigger to fill the screen. The
rest of Folkbox keeps its own look in the theme's colours.

- **Bundled.** Rockbox's cabbiev2 theme comes in five sizes. In *Theme
  Settings › Browse Theme Files*, pick **cabbiev2 320x240**, **400x240** or
  **480x272** to go with the click wheel (they're wider than tall and sit
  above it), or **240x320** or **320x480** for the full screen.
- **Installing.** Themes from Rockbox's theme site come as `.zip` files.
  Download one to the phone, then choose *Browse Theme Files › Install Theme
  Package…* and pick it. Folkbox checks each skin and reports problems
  with the line they're on; a theme whose skin can't be drawn isn't listed.
  Choose a theme made for a screen like the phone's: a portrait one for a
  full screen, a landscape one (320×240 and similar) above the click wheel.
  Long press an installed theme to delete it, with the rest of the
  package it came in.
- **Fonts.** All of Rockbox's fonts are built in, so a theme that names
  one of them needs nothing else installed.
- **Choosing.** Picking a theme loads its colours, font and skin. *Theme
  Settings › While Playing Screen* also lists the installed skins on their
  own, after Folkbox's layouts.
- **Touch.** A touchscreen theme's buttons, progress bar and volume work
  as on a touchscreen player. In a theme without touch areas, the gestures
  above apply.
- **What's different.** There's no status bar; battery voltage and time
  show "?". The full list is in Folkbox's `docs/DIFFERENCES.md`.

## The Rater layout

Folkbox's own layout, not a Rockbox skin, for rating a large collection
quickly, for example to decide what to keep. Choose **Rater** in *Theme
Settings › While Playing Screen*, then play what you want to rate: a
playlist from the Playlist Catalogue, a folder, or an artist or album from
the database.

Under the track lines it shows the track's stars (or *unrated*). Above the
skip and play buttons is one large key for each rating from 1 to 5 stars,
and **Undo**, which puts the last rating back. A tap on a star key saves
the rating (stored as Rockbox's rating, stars × 2, the value *Set Song
Rating* sets) and, with *Next Track After Rating* on, moves to the next
unrated track. Tracks must be in the database to be rated (see [The
database](06-database.md)). After each rating Folkbox writes
`database_changelog.txt` (*Export Modifications*) to your music folder, so
other tools can read your ratings off the card.

While Rater is the layout, the context menu has two more items, both on by
default (they're also in *Theme Settings › Folkbox*):

- **Skip Rated Tracks**: whenever the player moves to another track (the
  track ends, you press ⏭, or you swipe), it passes over tracks that
  already have a rating. While it's on, *Playback Settings › Minimum
  Stars* is ignored.
- **Next Track After Rating**: a rating moves on to the next track.

To hear a track in steps, set *Playback Settings › Skip Length*: the ⏮ and
⏭ buttons then jump back and forward by that much. A swipe across the track
still changes track on this layout.
