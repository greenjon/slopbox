# Audit Protocol

How we audit Folkbox. There are two kinds of audit:

- A **full audit** runs every lane.
- A **targeted audit** runs only the lanes whose files changed since each lane was last audited.

`scripts/audit_scope.py` decides which kind you need and which lanes are due.

The protocol follows Liquid LSD's audit blueprint (`liquid-lsd/docs/developer/audit.md`) and Spaz Radio's
`docs/audit.md`. It uses the same goal, finding format and method, with lanes of its own.

## Goal

After an audit:

1. Code changed since the baseline has no known correctness bug. This covers the native engine and its threads,
   the playback service, process death, and every write to the user's music card.
2. Folkbox still behaves like Rockbox, and every place where it doesn't is in `docs/DIFFERENCES.md`.
3. The manual, `README.md`, the store text and the changelogs match what the app does.
4. The release build is shippable and still builds reproducibly for F-Droid.
5. Licensing is intact: Rockbox is unmodified, derived files credit their sources, and nothing brands Folkbox as
   Rockbox.
6. Each audit costs less than the last. A finding type seen in two audits becomes an automatic check.

An audit does not cover new features, redesigns or taste. Those go to `docs/ROADMAP.md`.

## Full or targeted?

Run `python3 scripts/audit_scope.py` (add `--release` before a release). It prints the lanes that are due and
whether a full audit is required. The rules it applies:

1. **Lane A0 (smoke) always runs.** Every audit runs it, even a one-lane audit.
2. **A lane is due** when a file mapped to it changed since that lane's baseline. The baseline is the newest of the
   last full-audit tag and the last targeted-audit tag that names the lane. A file can map to several lanes.
   `PlaylistFiles.kt`, for example, maps to A2 (playlists) and A5 (it writes to the card).
3. **A full audit is required** when any of these is true:
   - A *shared* file changed: the manifest, Gradle files, `gradle/libs.versions.toml`, the Gradle wrapper,
     `gradle.properties`, the Rockbox submodule (`third_party/rockbox`, `.gitmodules`),
     `android-native/build_rockbox.sh` or `app/src/main/cpp/CMakeLists.txt`. A dependency bump, a Rockbox update
     or a native build change can break any area.
   - A changed file matches no lane. Fix the table in the script first, then rerun. Unknown files are never
     waved through.
   - There has been no full audit yet, the last one is more than 60 days old, or three releases have shipped
     since it.
4. **Before a release** (`--release`), lanes A10 (build and release) and A11 (docs and store text) are due
   whatever changed.
5. When the diff is small, one reviewer may take several due lanes together.

Examples:

- A new playing-screen layout runs A0 and A7, and A8 if it adds strings.
- A database change runs A0 and A4, and A5 if `TagDb.kt` changed (it writes `database_changelog.txt`).
- A new plugin runs A0, A6 and A8, plus A5 if it writes a file.
- Updating the Rockbox submodule, or any dependency bump, runs a full audit.

To see the whole file-to-lane table, run `python3 scripts/audit_scope.py --table`. The table lives in the script
only, so the doc and the script cannot drift apart. If you add a source file, add it to the table in the same
commit.

## Baseline and tags

| Kind | Tag | Example |
|---|---|---|
| Full audit | `audit-YYYY-MM-DD` | `audit-2026-12-15` |
| Targeted audit | `audit-YYYY-MM-DD-<lanes>` | `audit-2026-12-22-A4+A7` |

Tag the commit the audit closed on. A targeted tag lists exactly the lanes that were run. A0 is implied, so leave
it out. Use `--since <rev>` to scope from somewhere else, such as a release tag.

| Audit | Tag | Kind | Notes |
|---|---|---|---|
| | | | No audit yet. The first one is full. |

## Testing without touching the owner's library

The owner's phone holds their real library, playlist, resume point, settings, playback log and runtime database.
An audit must never change them.

- Test on the emulator (AVD `lsd_test`) with a small test library: a few FLAC, MP3, Opus and AAC files, one album
  with a `.cue` sheet, one track with an `.lrc` file and one with embedded art. Push it to
  `/sdcard/Music/folkbox-audit/`.
- If the emulator won't start (it has died with a KVM error on some kernels), use the host driver `host/sb_cli`
  for engine checks and leave the device checks as **decision** items for the owner. Do not fall back to the
  owner's phone without asking.
- If the owner agrees to a phone test, install a separate copy with `-PappIdSuffix=.audit`. It has its own app
  data, so the real install is untouched. Still ask before playing anything, and never use the debug intents
  (`--es path`, `--es ab`, `--es sleep`) on the real install.

## Lanes

Each lane has a fixed checklist. The reviewer works through the whole checklist and records the clean items too,
so "checked and clean" can be told apart from "not looked at". Grow these checklists as findings come in.

### A0. Smoke (always)

- `git submodule status` shows `third_party/rockbox` at the pinned commit, with no `+` or `-`.
- `android-native/build_rockbox.sh` (from scratch when native code or the submodule changed), then
  `./gradlew testDebugUnitTest assembleRelease` passes. Record test counts and any new compiler warnings in
  changed files, including C warnings from `engine/` and `app/src/main/cpp/`.
- `make -C host rockbox && make -C host` builds `sb_cli`.
- On the emulator, with the release APK installed as `-PappIdSuffix=.audit`: launch, pick the test folder, play an
  album, skip, seek, pause and resume, background the app, use the notification controls, lock and unlock, rotate,
  then force-stop and relaunch (resume should come back).
- `adb logcat` for the app process shows no crash, ANR, native abort or `StrictMode` violation.

### A1. Native engine, JNI, Rockbox build

Files: `engine/*`, `app/src/main/cpp/*`, `Engine.kt`, `android-native/*`, `host/*`, the Rockbox submodule.

- Rockbox is unmodified: `git -C third_party/rockbox status --porcelain` is empty. Any change Rockbox needs goes
  in Folkbox's own files or in the build script's wrappers, never in the submodule.
- JNI contract: every `external fun` in `Engine.kt` has a matching `Java_llm_slop_folkbox_Engine_*` function in
  `jni.c`, with the same arguments and return type. Strings and arrays returned to Kotlin are built safely
  (null checks, local references released, UTF-8 handled as the codepage fix intended).
- File descriptors: each fd passed to `nativePlayFd`, `nativeQueueNext`, `nativeSkipTo`, `nativeReadTags` and
  `nativeReadEmbeddedCue` is closed exactly once, by a single owner, including on error paths and when a queued
  track is dropped.
- Threads: the decode and output threads in `sb_engine.c` and `sb_pcmbuf.c` and the JNI callers share state only
  under a lock or through atomics. Track and decode serials stay in step across skip, seek, stop and crossfade.
  `sb_settings.c` changes are made under its mutex.
- AAudio: a disconnected stream (headphones unplugged, Bluetooth switch) is reopened. An underrun does not stop
  playback. `nativeStop` releases the stream.
- Codecs load with `dlopen` by name. A missing codec (`sid` everywhere, `ape` on x86_64) fails cleanly, with no
  crash. The known gaps match `README.md` and `docs/DIFFERENCES.md`.
- Bounds: buffer sizes and indexes in `sb_pcmbuf.c` hold at the largest crossfade (fade-out delay + duration
  + 1 s) and at the extreme timestretch and pitch values.
- Regression: `sb_cli` decodes a FLAC bit-exact against `ffmpeg` with the DSP off. The `-X`/`-M` crossfade tests
  still produce a click-free join.

### A2. Playback, playlists, media session

Files: `SlopPlayer.kt`, `PlaybackService.kt`, `PlaybackMemory.kt`, `PlaylistFiles.kt`, `FolderWalk.kt`,
`HeadsetButton.kt`, `PowerMgmt.kt`, `Bookmarks.kt`, `Cuesheet.kt`, `Pitch.kt`, `MainActivity.kt`, and their screens
and tests.

- Foreground service: it starts with the `mediaPlayback` type, the notification appears in time, and it stops (no
  zombie notification) on pause, stop and swipe-away.
- Audio focus: a call or another app ducks or pauses playback, and focus comes back correctly. Unplugging
  headphones pauses.
- Media session: metadata and art update. Lock-screen, notification, Bluetooth and headset buttons work, including
  the multi-press headset actions.
- Rockbox rules still hold for shuffle, repeat (All, One, Shuffle), Play Selected First, Play Next and the queue
  variants, queued tracks dropping out once played, Skip Length, Prevent Track Skipping, Rewind on Pause and Fade
  on Pause. Compare with `apps/playlist.c` and `apps/playback.c` where the code changed.
- Resume: process death, a reboot and a force-stop come back with the right playlist, track and position. Rewind
  Before Resume and Automatic Resume apply. No stale "playing" state.
- Formats: `.m3u`/`.m3u8` (relative, absolute and Windows paths), bookmarks and cuesheets (embedded, chapter and
  `.cue`) still read and write files Rockbox accepts.
- Sleep timer, Idle Poweroff and the alarm stop or start playback as documented.
- The debug intents in `MainActivity` (`path`, `ab`, `sleep`) are still behind `BuildConfig.DEBUG`. "Open with
  Folkbox" handles an unreadable or vanished `content://` URI without crashing.

### A3. Settings, config.cfg, shortcuts

Files: `RockboxSettings.kt`, `assets/rockbox_settings.json`, `settings-gen/*`, `engine/sb_settings.*`,
`SettingsTree.kt`, `GraphicalEq.kt`, `Shortcuts.kt`, `ShortcutsUi.kt`, `scripts/manual_menu_tree.py`.

- `rockbox_settings.json` is up to date: `settings-gen/gen_settings.sh` on the pinned submodule leaves no diff.
- `docs/manual/menu-tree.md` is up to date: `scripts/manual_menu_tree.py` leaves no diff.
- The dimmed set is honest. A setting in `ENGINE_IDS`, `PLAYER_SETTINGS` or `VOICE_SETTINGS` really changes
  behaviour, and a setting that does act is not left dimmed.
- `config.cfg` round-trips: save, load and compare. A `.cfg` saved by Folkbox loads in Rockbox's format, and old
  `slopbox ...`/`sockhop ...` names still load. Volume and Maximum Volume Limit stay out of `.cfg` files, as
  `docs/DIFFERENCES.md` says.
- Sound settings reach the DSP in the same order and units as Rockbox's `settings_apply()`.
- `shortcuts.txt` reads and writes Rockbox's format for every shortcut type. Unknown lines survive a save.

### A4. Database, tagnavi, ratings

Files: `ui/db/*`, `RockboxTagFile.kt`, `Database.kt`, `Rater.kt`, `RatingFilter.kt`, and their tests.

- `tagnavi.config` comes from the submodule at build time, and the interpreter handles every construct in it.
  `TagNaviTest` still covers the menus in use.
- Scans: an interrupted scan resumes, Auto Update picks up added and removed files, and a library of about 6,000
  tracks scans in acceptable time with no memory growth.
- Runtime data: the play-count rule, autoscore, last played and ratings match Rockbox. A rating set in the Rater
  or with Set Song Rating is never lost by a rescan, a crash or an app update.
- `database_changelog.txt` export and import use Rockbox's format and round-trip.
- Minimum Stars and the other filters give the same list as the equivalent Rockbox query.

### A5. Files on the card, data safety

Files: `FileOps.kt`, the browser screens, `ContextMenus.kt`, and every file that writes to the card or to app
storage (see the table).

- List every write with `grep -rn "openOutputStream\|createDocument\|deleteDocument\|renameDocument\|writeText\|renameTo" app/src/main/java`.
  Each one is in this checklist's scope.
- Writes do not destroy data when they fail: a full card, a revoked folder grant or a crash mid-write leaves the
  old file intact (write to a temporary file, then rename) or the loss is a **decision** item.
- Delete, cut, paste and rename ask for confirmation where Rockbox does, and never touch files outside the chosen
  music folder.
- A revoked or stale folder grant (SAF) is detected and the user is asked to pick the folder again. Nothing
  crashes or silently writes nowhere.
- App-private state (`resume_playlist.json`, `playback.log` and its rotation, settings) survives an update and is
  not corrupted by a kill during a write.
- Large folders (thousands of files) list without an ANR. File I/O stays off the main thread.

### A6. Plugins

Files: `plugins/*`, `PluginsUi.kt`, `LrcPlayerScreen.kt`, `ScrobblerScreen.kt`, `AlarmClockScreen.kt`, and their tests.

- Each plugin still matches its Rockbox source file named in its header. Differences are in `docs/DIFFERENCES.md`.
- Random Folder Advance: `folder_advance_list.dat` reads and writes Rockbox's format.
- LRC Player: `.lrc`, `.lrc8`, `.snc`, `.txt`, SYLT and USLT. Bad timestamps and odd encodings don't crash it.
- Last.fm Logger: `.scrobbler.log` lines are valid Audioscrobbler format and nothing is logged twice.
- Alarm Clock: the alarm fires with the screen off and the app in the background, or the limits are documented.
- Only music plugins are ported (the owner's rule). A new non-music plugin is a **decision** item.

### A7. UI shell, themes, accessibility

Files: every file directly in `ui/`, `MainActivity.kt`, `assets/themes/*`, launcher resources, `ColourCfgTest`.

- All five bundled themes (Cabbie, Ocean, OLED Black, Light, High Contrast) and a custom colour from the colour
  picker have readable contrast on every changed screen. Check at least the main menu, a list, the playing screen
  in each layout, the mini-player and a dialog.
- TalkBack: every control has a label, and the playing-screen gestures have accessible actions (`A11y.kt`).
  Icon-only buttons have a `contentDescription`.
- Font scale at 200%, a small screen (360 dp) and landscape: nothing clips or overlaps. Rotation keeps the current
  screen and list position (`configChanges` is set, so check nothing depends on recreation).
- Long lists (thousands of items) scroll smoothly, and the draggable scroll bar maps to the right position.
- Haptics follow the setting.

### A8. Languages, text, speech

Files: `res/values*/strings*.xml`, `assets/langs/*`, `Languages.kt`, `Talk.kt`, `settings-gen/gen_langs.py`,
`A11y.kt`, `LanguagesTest`.

- Every locale under `res/values-*` has the same string keys as `values/`, and each translation has the same
  placeholders (`%1$s`, `%d`) as the English. New English strings have translations, or are listed as pending.
- Composables contain no hard-coded user-visible strings.
- `assets/langs/*.json` is up to date with the submodule's `.lang` files (rerun `gen_langs.py`), and
  `langs/index.json` lists exactly the files present.
- Right-to-left languages (Arabic, Hebrew) lay out right to left on the changed screens.
- Talk: the battery and time announcements use the chosen language's voice strings, and TTS is released when not
  in use.

### A9. Permissions, privacy, licensing

Files: the manifest (shared), `LICENSE`, `docs/manual/COPYING-MANUAL`, the submodule. Also every source file added
since the baseline.

- The merged release manifest
  (`app/build/intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml`) asks for no
  permission beyond the four in `app/src/main/AndroidManifest.xml`. In particular there is no `INTERNET`: Folkbox
  makes no network connections, and a dependency that adds one is a **bug**.
- Each permission is used. `POST_NOTIFICATIONS` is there "for later". Whether to keep it is a **decision**.
- Exported components: `PlaybackService` is exported for media controllers. Check what a foreign controller can do
  (browse, play, nothing that writes files).
- `allowBackup="true"` with no backup rules: check that backing up and restoring app data is intended.
- Every new source file has the GPL-2.0-or-later header. A file that ports or derives from Rockbox names the
  Rockbox files and their copyright holders.
- Branding: the app name, icon, store text and manual never present Folkbox as Rockbox. Naming Rockbox as the base,
  with "not made or endorsed by the Rockbox project", is correct.
- Credits, `LICENSES` and Legal Notices still come from the submodule and show in System › Credits.

### A10. Build, release, F-Droid

Files: Gradle files and `libs.versions.toml` (shared), `.github/workflows/*`, `scripts/release.sh`,
`scripts/fdroid_check.sh`, `docs/fdroid/*`, `android-native/*`, `CMakeLists.txt`, `.gitignore`.

- `versionCode` is greater than the last released one, and
  `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` exists and is at most 500 characters.
- The NDK version (`29.0.14206865`) and CMake version agree in `app/build.gradle.kts`, `.github/workflows/ci.yml`
  and `docs/fdroid/llm.slop.folkbox.yml`.
- Reproducibility (see `docs/fdroid/README.md`): `-ffile-prefix-map` is still set in both native builds,
  `libfolkbox.so` has no build ID, the ART profile and the dependency-info blob are still off, and the release is
  built from the clean, tagged commit. After a release, `scripts/fdroid_check.sh <versionCode>` passes.
- The release asset is named `folkbox-vX.Y.Z.apk`, the tag is plain `vX.Y.Z`, and both match the `Binaries:` URL
  in the F-Droid metadata.
- Signing comes from `key.properties`, and no secrets are tracked (`git ls-files | grep -E 'key.properties$|\.jks$'`
  is empty).
- CI builds the codecs, runs the unit tests and builds the APK on every push.
- Dependency bumps are reviewed one by one, with no unexplained version jumps. R8 is off. If it is ever turned on,
  keep rules for the JNI methods and Media3 are needed.
- No junk is tracked (build output, `__pycache__`, logs).

### A11. Docs, manual, store text

Files: `README.md`, `docs/*`, `fastlane/metadata/**`.

- Every deviation from Rockbox introduced since the baseline is in `docs/DIFFERENCES.md` (the owner's rule: the
  entry goes in with the change). Walk the commits since the baseline and check each behaviour change against it.
  Entries for gaps that have since closed are removed.
- The manual describes the current UI and menus. Its version line ("For Folkbox 1.1") is current, and
  `menu-tree.md` is regenerated (A3).
- `README.md`: the feature list, the layout table and the build steps still work as written.
- Every user-visible commit since the baseline is in the next changelog.
- `full_description.txt`, `short_description.txt` and the screenshots match the current UI and features.
- `docs/ROADMAP.md` and the plan docs (`ui-plan.md`, `wheel-plan.md`, `skin-plan.md`, `track-rating-plan.md`)
  mark finished items as done.
- The old names (SlopBox, Sockhop) appear only where they are meant to: the legacy `.cfg` prefixes, the rename
  changelogs and the DIFFERENCES entry. Find them with `git grep -i "slopbox\|sockhop"`. The `llm.slop` app ID and
  the `SlopPlayer` class name are intended.

## Checks only the owner can run

These are listed in the report as **decision** items and are never marked clean by an agent:

- The real phone with the real library: long playback (battery), gapless and crossfade by ear, the EQ by ear,
  Bluetooth and car head units, lock-screen and headset buttons.
- TalkBack in daily use.
- The F-Droid listing after a release.
- Whether a finding is worth delaying a release for.

## Method

1. **Scope.** Run `scripts/audit_scope.py`, then `git log --oneline <baseline>..HEAD` for each due lane.
2. **Review (read-only).** Use one reviewer per due lane, or group the lanes when the diff is small. Findings go
   to `.planning/audit-YYYY-MM-DD/<lane>.md`.
3. **Verify.** A second reader confirms every **bug** and **wrong** at the cited line before it is fixed.
4. **Triage.** Merge into `.planning/audit-YYYY-MM-DD.md` under A (bugs), B (docs false), C (stale),
   D (polish), E (owner decisions) and F (new checks).
5. **Fix**, with a test where practical. User-visible fixes get a changelog line, and deviations from Rockbox get
   a `docs/DIFFERENCES.md` entry.
6. **Docs pass** last. Covers `docs/DIFFERENCES.md`, the manual, the changelog, the store text and this page.
7. **New checks.** Turn any finding type seen twice into an automatic check.
8. **Close.** Tag the commit (see above), add a row to the audit table, and move open items to
   `docs/ROADMAP.md`. Keep the merged report and the lane files until the next audit closes, then delete them (git
   history keeps them).

## Who runs what

| Work | Agent | Model |
|---|---|---|
| A1, A2, A5 (native threads, playback lifecycle, data safety) | `general-purpose` | Opus |
| A3, A4, A6 | `general-purpose` | Sonnet, or Opus if the diff touches threading or file writes |
| A7, A8, A9, A10, A11 and the docs pass | `general-purpose` | Sonnet |
| Verify step | `general-purpose` | Opus for A1, A2, A5 findings; Sonnet otherwise |
| A0 | run directly | none |
| Fixes | `general-purpose` | Sonnet |

## Finding format

```
### A<lane>-<n> [bug|wrong|stale|polish|decision] Short title
- Where: path/File.kt:123
- Evidence: what the code does vs. what Rockbox, the doc or the user expects
- Impact: who notices and when
- Fix: the smallest change that resolves it
- Verified: yes / no, false positive because ...
```

Severity:

- **bug:** wrong behaviour, a crash, a stall or data loss.
- **wrong:** a doc, the manual or the store text says something false.
- **stale:** something that was true once and is now incomplete.
- **polish:** consistency or wording.
- **decision:** the owner has to choose.

## Automatic checks

| Check | Catches | Status |
|---|---|---|
| `audit_scope.py` | which lanes are due; shared and unmapped files | exists |
| unit tests in CI | regressions in the tested ports (pitch, cuesheet, LRC, scrobbler, tagnavi, shortcuts) | exists |
| `strings_parity` | locale key sets or placeholders differ (A8) | proposed |
| `generated_fresh` | `rockbox_settings.json`, `langs/*` or `menu-tree.md` out of date (A3, A8, A11) | proposed |
| `no_network_permission` | `INTERNET` or another new permission in the merged manifest (A9) | proposed |
| `rockbox_unmodified` | changes inside `third_party/rockbox` (A1, A9) | proposed |
| `source_headers` | a source file without the GPL header (A9) | proposed |
| `version_pins` | NDK or CMake versions that differ between Gradle, CI and the F-Droid metadata (A10) | proposed |
| `changelog_for_version` | missing or oversize `changelogs/<versionCode>.txt` (A10) | proposed |
