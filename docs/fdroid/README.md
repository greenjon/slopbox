# F-Droid

Folkbox is published on F-Droid as a **reproducible build**: F-Droid builds each tagged release from source and
compares it with our signed `folkbox-vX.Y.Z.apk` on the GitHub release. If they are identical apart from the
signature, F-Droid ships **our** signed APK, so F-Droid and GitHub installs update each other without a key mismatch.

- `llm.slop.folkbox.yml` is the metadata file that lives in fdroiddata as `metadata/llm.slop.folkbox.yml`. This copy
  is the source for the merge request; after the merge, the fdroiddata copy is the live one (the checkupdates bot
  edits it there).
- `scripts/fdroid_check.sh [versionCode]` runs F-Droid's own build in its buildserver container (podman) and checks the
  result against the GitHub APK. It builds from GitHub, so the tag and the release must be published first.
- Store text, icon, screenshots and changelogs come from `fastlane/metadata/android/` in this repo.

## What keeps the build reproducible

- The native code is compiled with `-ffile-prefix-map`, so the checkout path does not end up in the `.so` files
  (`android-native/build_rockbox.sh`, `app/src/main/cpp/CMakeLists.txt`).
- `libfolkbox.so` has no GNU build ID: it is hashed over the unstripped library, whose debug info holds the NDK and
  CMake build paths, so it differed between machines even though the stripped code was identical.
- No ART baseline profile and no dependency-info blob in the APK (`app/build.gradle.kts`).
- The NDK version is pinned in both `app/build.gradle.kts` and the metadata (`ndk:`).
- `scripts/release.sh` commits the version bump first, rebuilds the native code from scratch and builds from the
  committed, clean tree: AGP writes the commit hash into the APK.

## Releasing (each version)

1. Commit `fastlane/metadata/android/en-US/changelogs/<next versionCode>.txt` (What's New on F-Droid).
2. `scripts/release.sh X.Y.Z [notes-file]`. The tag must stay `vX.Y.Z` (other tags are ignored by F-Droid) and the
   asset name `folkbox-vX.Y.Z.apk` (the `Binaries:` URL).
3. Optional insurance: `scripts/fdroid_check.sh <versionCode>`.
4. Nothing to do on F-Droid: the checkupdates bot sees the tag, adds the build, and F-Droid publishes within a few days.

Never replace an asset on an existing release: if a release is wrong, ship a new version.

## If F-Droid reports a mismatch

The bot disables a build that does not match. Run `scripts/fdroid_check.sh <versionCode>`, then compare
`build/fdroid-check/tmp/llm.slop.folkbox_<versionCode>.apk` (F-Droid's unsigned build) with the GitHub APK, e.g. with
`diffoscope`. Fix the cause and release a new version.

## First submission (once)

1. In the fork https://gitlab.com/greenjon23/fdroiddata: branch `llm.slop.folkbox` from `master`, copy
   `llm.slop.folkbox.yml` to `metadata/`, commit as `New app: llm.slop.folkbox`, push.
2. Open a merge request against `fdroid/fdroiddata` `master` titled `New app: Folkbox`, with the "App inclusion"
   template filled in.
3. The MR pipeline's "fdroid build" job repeats the check. Answer reviewer comments on the MR.
