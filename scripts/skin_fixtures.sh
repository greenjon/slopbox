#!/usr/bin/env bash
# Parses the bundled cabbiev2 skins with Rockbox's skin parser built for the host (the same
# lib/skin_parser and app/src/main/cpp/skin_jni.c the app runs) and writes the trees the JNI
# call would return to app/src/test/resources/skin/, for the JVM tests (which can't load the
# app's native library). Run it after changing skin_jni.c, the parser or the bundled skins.
#   scripts/skin_fixtures.sh
# With files named, writes each one's tree beside it instead (FILE.bin), e.g. for a folder of
# unzipped themes for CorpusSurveyTest:
#   find corpus -name '*.wps' -o -name '*.sbs' | xargs scripts/skin_fixtures.sh
# SPDX-License-Identifier: GPL-2.0-or-later
set -euo pipefail
cd "$(dirname "$0")/.."
rb=third_party/rockbox
out=app/src/test/resources/skin
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
# A JDK's jni.h: JAVA_HOME's, else the one Gradle provisioned.
jdk=${JAVA_HOME:-}
[ -f "$jdk/include/jni.h" ] || jdk=$(dirname "$(dirname "$(find ~/.gradle/jdks /usr/lib/jvm -name jni.h -path '*/include/jni.h' 2>/dev/null | head -1)")")
cat > "$tmp/host.c" <<'C'
#include "skin_jni.c"
#include <stdio.h>
int main(int argc, char **argv) {
    FILE *f = fopen(argv[1], "rb");
    if (!f) return 1;
    fseek(f, 0, SEEK_END); long n = ftell(f); rewind(f);
    char *doc = malloc(n + 1);
    if (fread(doc, 1, n, f) != (size_t)n) return 1;
    doc[n] = 0; fclose(f);
    strip_cr(doc);
    struct out o = {0};
    struct skin_element *tree = skin_parse(doc);
    if (tree) { put_u8(&o, 0); put_list(&o, tree); }
    else { put_u8(&o, 1); put_i32(&o, skin_error_line()); put_str(&o, skin_error_message()); }
    FILE *w = fopen(argv[2], "wb");
    fwrite(o.p, 1, o.n, w); fclose(w);
    return 0;
}
C
cc -std=gnu11 -D__PCTOOL__ -I"$jdk/include" -I"$jdk/include/linux" -I"$rb/lib/skin_parser" \
  -Iapp/src/main/cpp -o "$tmp/skindump" "$tmp/host.c" \
  $rb/lib/skin_parser/{skin_parser,skin_scan,skin_buffer,skin_debug,tag_table}.c
if [ $# -gt 0 ]; then
  for f in "$@"; do "$tmp/skindump" "$f" "$f.bin"; done
  exit 0
fi
mkdir -p "$out"
for f in app/src/main/assets/rockbox/wps/*.wps; do
  "$tmp/skindump" "$f" "$out/$(basename "$f" .wps).bin"
done
ls -l "$out"
