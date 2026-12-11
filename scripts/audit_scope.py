#!/usr/bin/env python3
"""Decide which audit lanes are due (see docs/audit.md).

For each lane, the baseline is the newest of the last full-audit tag (audit-YYYY-MM-DD) and the last targeted tag
naming that lane (audit-YYYY-MM-DD-A4+A7). Files changed since the baseline (committed, staged, unstaged and
untracked) are mapped to lanes with LANES below. A full audit is required when a SHARED file changed, a changed
file maps to no lane, or the last full audit is too old.

Usage: scripts/audit_scope.py [--release] [--since REV] [--committed] [--table]
"""
# SPDX-License-Identifier: GPL-2.0-or-later
import argparse
import datetime as dt
import fnmatch
import os
import re
import subprocess
import sys

P = "app/src/main/java/llm/slop/folkbox/"
UI = P + "ui/"
T = "app/src/test/java/llm/slop/folkbox/"
A = "app/src/main/assets/"

# fnmatch's * also matches "/", so UI + "[A-Z]*" is every file directly in ui/ but not ui/db/.
LANES = {
    "A1": ("Native engine, JNI, Rockbox build", [
        "engine/*", "app/src/main/cpp/*", P + "Engine.kt", "android-native/*", "host/*", "third_party/rockbox",
        ".gitmodules"]),
    "A2": ("Playback, playlists, media session", [
        P + "SlopPlayer.kt", P + "PlaybackService.kt", P + "PlaybackMemory.kt", P + "PlaylistFiles.kt",
        P + "FolderWalk.kt", P + "HeadsetButton.kt", P + "PowerMgmt.kt", P + "Bookmarks.kt", P + "Cuesheet.kt",
        P + "Pitch.kt", P + "Engine.kt", P + "MainActivity.kt", UI + "BookmarksUi.kt", UI + "PlaylistsUi.kt",
        UI + "PlaylistMenu.kt", UI + "PitchScreen.kt", T + "CuesheetTest.kt", T + "PitchTest.kt",
        "app/src/test/resources/pitch_vectors.txt"]),
    "A3": ("Settings, config.cfg, shortcuts", [
        P + "RockboxSettings.kt", A + "rockbox_settings.json", "settings-gen/*", "engine/sb_settings.*",
        UI + "SettingsTree.kt", UI + "GraphicalEq.kt", P + "Shortcuts.kt", UI + "ShortcutsUi.kt",
        T + "ShortcutsTest.kt", "scripts/manual_menu_tree.py"]),
    "A4": ("Database, tagnavi, ratings", [
        UI + "db/*", P + "RockboxTagFile.kt", UI + "Database.kt", UI + "Rater.kt", UI + "RatingFilter.kt",
        T + "ui/db/*"]),
    "A5": ("Files on the card, data safety", [
        P + "FileOps.kt", UI + "Browser.kt", UI + "Files.kt", UI + "FileView.kt", UI + "FolderSelect.kt",
        UI + "ContextMenus.kt", T + "ui/FileViewTest.kt",
        # Everything else that writes to the card or to app storage:
        P + "PlaylistFiles.kt", P + "PlaybackMemory.kt", P + "Bookmarks.kt", P + "RockboxSettings.kt",
        P + "Shortcuts.kt", UI + "db/TagDb.kt", P + "plugins/RandomFolderAdvance.kt", P + "plugins/Scrobbler.kt",
        UI + "ScrobblerScreen.kt", UI + "SettingsTree.kt"]),
    "A6": ("Plugins", [
        P + "plugins/*", UI + "PluginsUi.kt", UI + "LrcPlayerScreen.kt", UI + "ScrobblerScreen.kt",
        UI + "AlarmClockScreen.kt", T + "plugins/*"]),
    "A7": ("UI shell, themes, accessibility", [
        UI + "[A-Z]*", P + "MainActivity.kt", A + "themes/*", "app/src/main/res/drawable*",
        "app/src/main/res/mipmap*", "app/src/main/res/values/ic_launcher.xml", "app/src/main/ic_launcher-*",
        T + "ColourCfgTest.kt", T + "ui/FileViewTest.kt"]),
    "A8": ("Languages, text, speech", [
        "app/src/main/res/values*/strings*.xml", A + "langs/*", P + "Languages.kt", P + "Talk.kt",
        "settings-gen/gen_langs.py", T + "LanguagesTest.kt", UI + "A11y.kt"]),
    "A9": ("Permissions, privacy, licensing", [
        "*AndroidManifest.xml", "LICENSE", "docs/manual/COPYING-MANUAL", "third_party/rockbox", ".gitmodules"]),
    "A10": ("Build, release, F-Droid", [
        "*build.gradle.kts", "settings.gradle.kts", "gradle/*", "gradlew*", "gradle.properties", ".github/*",
        "scripts/release.sh", "scripts/fdroid_check.sh", "docs/fdroid/*", "android-native/*",
        "app/src/main/cpp/CMakeLists.txt", ".gitignore", ".gitmodules"]),
    "A11": ("Docs, manual, store text", [
        "README.md", "docs/*", "fastlane/metadata/*", "scripts/audit_scope.py", "scripts/manual_menu_tree.py"]),
}

# Touching any of these needs a full audit: they can break every area.
SHARED = [
    "*AndroidManifest.xml", "*build.gradle.kts", "settings.gradle.kts", "gradle/libs.versions.toml",
    "gradle/wrapper/*", "gradle.properties", "third_party/rockbox", ".gitmodules", "android-native/build_rockbox.sh",
    "app/src/main/cpp/CMakeLists.txt",
]

# Never audited: editor and build noise, local instructions, audit working files.
IGNORE = [".idea/*", ".kotlin/*", ".claude/*", "CLAUDE.local.md", ".planning/*"]

ALWAYS = ["A0"]
RELEASE = ["A10", "A11"]
MAX_FULL_AGE_DAYS = 60
MAX_RELEASES_SINCE_FULL = 3
LIST_MAX = 12

FULL_RE = re.compile(r"^audit-\d{4}-\d{2}-\d{2}$")
LANE_RE = re.compile(r"^audit-\d{4}-\d{2}-\d{2}-(A\d+(?:\+A\d+)*)$")


def git(*args):
    return subprocess.run(["git", "-c", "core.quotepath=off", *args], check=True, capture_output=True, text=True).stdout


def match(path, globs):
    return any(fnmatch.fnmatch(path, g) for g in globs)


def tags_newest_first():
    out = git("for-each-ref", "--merged", "HEAD", "--sort=-creatordate",
              "--format=%(refname:short) %(creatordate:unix)", "refs/tags/audit-*")
    return [(n, int(t)) for n, t in (line.split() for line in out.splitlines())]


def changed_since(rev, committed_only):
    files = set(git("diff", "--name-only", f"{rev}..HEAD").splitlines())
    if not committed_only:
        files |= set(git("diff", "--name-only", "HEAD").splitlines())
        files |= set(git("ls-files", "--others", "--exclude-standard").splitlines())
    return sorted(f for f in files if not match(f, IGNORE))


def main():
    os.chdir(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--release", action="store_true", help="pre-release audit: " + " and ".join(RELEASE) + " always due")
    ap.add_argument("--since", help="scope every lane from this revision instead of the audit tags")
    ap.add_argument("--committed", action="store_true", help="ignore uncommitted and untracked files")
    ap.add_argument("--table", action="store_true", help="print the lane/file table and exit")
    a = ap.parse_args()

    if a.table:
        print("A0  Smoke: always runs\n")
        for lane, (title, globs) in LANES.items():
            print(f"{lane:<4}{title}")
            for g in globs:
                print(f"      {g}")
        print("\nSHARED (forces a full audit):")
        for g in SHARED:
            print(f"      {g}")
        return 0

    tags = tags_newest_first()
    full = next(((n, t) for n, t in tags if FULL_RE.match(n)), None)
    reasons = []

    if a.since:
        base = {lane: a.since for lane in LANES}
    else:
        base = {}
        for lane in LANES:
            for n, _ in tags:  # newest first, so the first hit is the lane's baseline
                m = LANE_RE.match(n)
                if FULL_RE.match(n) or (m and lane in m.group(1).split("+")):
                    base[lane] = n
                    break
        if full is None:
            reasons.append("no full audit yet")
        else:
            age = (dt.datetime.now().timestamp() - full[1]) / 86400
            if age > MAX_FULL_AGE_DAYS:
                reasons.append(f"last full audit {full[0]} is {age:.0f} days old")
            releases = git("tag", "--merged", "HEAD", "--no-merged", full[0], "v*").split()
            if len(releases) >= MAX_RELEASES_SINCE_FULL:
                reasons.append(f"{len(releases)} releases since {full[0]}")

    due, shared_hits, unmapped = {}, set(), set()
    for lane, (_, globs) in LANES.items():
        rev = base.get(lane)
        if rev is None:
            continue
        for f in changed_since(rev, a.committed):
            if match(f, globs):
                due.setdefault(lane, []).append(f)
    everything = changed_since(a.since or (full[0] if full else git("rev-list", "--max-parents=0", "HEAD").split()[0]),
                               a.committed)
    for f in everything:
        if match(f, SHARED):
            shared_hits.add(f)
        if os.path.exists(f) and not any(match(f, g) for _, g in LANES.values()):
            unmapped.add(f)  # a deleted file needs no lane
    if shared_hits:
        reasons.append("shared files changed: " + ", ".join(sorted(shared_hits)))
    if unmapped:
        reasons.append("files in no lane (add them to LANES in this script): " + ", ".join(sorted(unmapped)))

    if reasons and not a.since:
        print("FULL AUDIT required:")
        for r in reasons:
            print(f"  - {r}")
        print("\nRun every lane: A0 " + " ".join(LANES))
        return 0
    if reasons:
        print("Note (--since given, so this is informational only):")
        for r in reasons:
            print(f"  - {r}")
        print()

    lanes = list(ALWAYS) + [l for l in LANES if l in due or (a.release and l in RELEASE)]
    print("TARGETED AUDIT. Lanes due: " + " ".join(lanes) + "\n")
    print("A0   Smoke (always)")
    for lane in LANES:
        title = LANES[lane][0]
        files = due.get(lane, [])
        if files:
            print(f"{lane:<5}{title}  since {base[lane]}  ({len(files)} files)")
            for f in files[:LIST_MAX]:
                print(f"       {f}")
            if len(files) > LIST_MAX:
                print(f"       ... and {len(files) - LIST_MAX} more")
        elif a.release and lane in RELEASE:
            print(f"{lane:<5}{title}  (due for release)")
        else:
            print(f"{lane:<5}{title}  clean since {base.get(lane, '-')}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
