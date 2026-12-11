#!/usr/bin/env bash
# Builds, signs (local key, key.properties) and publishes a Folkbox release on GitHub.
#   scripts/release.sh 1.0.0 [notes-file]
# Sets versionName (and bumps versionCode) in app/build.gradle.kts and commits that, rebuilds
# Rockbox's codecs from scratch, runs the tests, builds the signed APK from the committed tree,
# checks the signature, tags vVERSION, pushes, and creates the GitHub release with the APK.
# 0.x releases are pre-releases. The tag's Release workflow then only re-checks the build (no
# signing secrets in CI). F-Droid rebuilds the tag and must get the same bytes, so the APK is
# built from exactly the tagged commit with a clean tree (docs/fdroid/README.md).
# SPDX-License-Identifier: GPL-2.0-or-later
set -euo pipefail
cd "$(dirname "$0")/.."
ver="${1:?usage: scripts/release.sh VERSION [notes-file]}"
notes="${2:-}"
[[ "$ver" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "version must look like 1.0.0" >&2; exit 1; }
[ -f key.properties ] || { echo "no key.properties: the release key is needed to sign" >&2; exit 1; }
[ -z "$(git status --porcelain)" ] || { echo "working tree not clean" >&2; exit 1; }
git rev-parse "v$ver" >/dev/null 2>&1 && { echo "tag v$ver exists" >&2; exit 1; }
export JAVA_HOME="${JAVA_HOME:-$(ls -d ~/.gradle/jdks/eclipse_adoptium-17-amd64-linux/*/ | head -1)}"

code=$(grep -oP 'versionCode = \K[0-9]+' app/build.gradle.kts)
cur=$(grep -oP 'versionName = "\K[^"]+' app/build.gradle.kts)
if [ "$cur" != "$ver" ]; then
  code=$((code + 1))
  sed -i -E "s/versionCode = [0-9]+/versionCode = $code/; s/versionName = \"[^\"]+\"/versionName = \"$ver\"/" app/build.gradle.kts
  git add app/build.gradle.kts
  git commit -q -m "Release $ver"
  echo "committed the version bump; if the build fails, undo it with: git reset --hard HEAD~1"
fi
[ -f "fastlane/metadata/android/en-US/changelogs/$code.txt" ] ||
  echo "warning: no fastlane/metadata/android/en-US/changelogs/$code.txt (F-Droid's What's New)" >&2

# Native code from scratch, as F-Droid builds it: stale objects would not match its build.
rm -rf build-android app/.cxx app/build
android-native/build_rockbox.sh
./gradlew --no-daemon --console=plain -q testDebugUnitTest assembleRelease
apk=app/build/outputs/apk/release/app-release.apk
store=$(grep -oP '^storeFile=\K.*' key.properties)
want=$("$JAVA_HOME/bin/keytool" -list -v -keystore "$store" -storepass "$(grep -oP '^storePassword=\K.*' key.properties)" | grep -m1 'SHA256:' | awk '{print $2}' | tr -d ':' | tr 'A-F' 'a-f')
apksigner=$(ls "${ANDROID_HOME:-$HOME/Android/Sdk}"/build-tools/*/apksigner | sort -V | tail -1)
got=$("$apksigner" verify --print-certs "$apk" | grep -m1 'SHA-256 digest' | awk '{print $NF}')
[ "$want" = "$got" ] || { echo "APK is not signed with the release key ($got)" >&2; exit 1; }
[ -z "$(git status --porcelain)" ] || { echo "the build changed tracked files; F-Droid's build would differ" >&2; exit 1; }

out="folkbox-v$ver.apk"
cp "$apk" "/tmp/$out"
git tag -a "v$ver" -m "Folkbox $ver"
git push -q origin HEAD "v$ver"
pre=""; [[ "$ver" == 0.* ]] && pre="--prerelease"
if [ -n "$notes" ]; then
  gh release create "v$ver" "/tmp/$out" --title "Folkbox $ver" --notes-file "$notes" --verify-tag $pre
else
  gh release create "v$ver" "/tmp/$out" --title "Folkbox $ver" --generate-notes --verify-tag $pre
fi
echo "released v$ver (versionCode $code): $(gh release view "v$ver" --json url -q .url)"
