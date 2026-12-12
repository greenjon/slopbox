# Native part of Folkbox: the playback engine plus Rockbox's DSP/metadata
# libraries. Codecs are separate .so files built by
# android-native/build_rockbox.sh, which must run first.
#
# SPDX-License-Identifier: GPL-2.0-or-later
cmake_minimum_required(VERSION 3.22)
project(folkbox C)

get_filename_component(ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../.." ABSOLUTE)
set(RB "${ROOT}/third_party/rockbox")
set(RBBUILD "${ROOT}/build-android/${ANDROID_ABI}")

if(NOT EXISTS "${RBBUILD}/lib/librbcodec.a")
    message(FATAL_ERROR "Run android-native/build_rockbox.sh first (missing ${RBBUILD})")
endif()

add_library(folkbox SHARED
    jni.c
    aaudio_sink.c
    ${ROOT}/engine/sb_engine.c
    ${ROOT}/engine/sb_settings.c
    ${ROOT}/engine/sb_pcmbuf.c
    # Rockbox's own sound settings code (bass/treble/balance/channels/width).
    ${RB}/firmware/sound.c
    ${RB}/firmware/drivers/audio/audiohw-swcodec.c
    # The same firmware helpers Rockbox's warble links.
    ${RB}/firmware/common/strmemccpy.c
    ${RB}/firmware/common/strlcpy.c
    ${RB}/firmware/common/unicode.c
    ${RB}/firmware/common/pathfuncs.c
    ${RB}/firmware/common/crc32.c
    ${RB}/firmware/buflib_mempool.c
    ${RB}/firmware/core_alloc.c
)

# Same defines and include order as Rockbox's own warble build; the order
# matters (lib/rbcodec/test/file.h must win over firmware/include/file.h).
target_compile_definitions(folkbox PRIVATE
    APPLICATION ROCKBOX SDLAPP WARBLE __PCTOOL__ DEBUG MEMORYSIZE=8
    TARGET_ID=25 TARGET_NAME="sdlapp" OS_USE_BYTESWAP_H
)
target_compile_options(folkbox PRIVATE
    -std=gnu11 -O2 -include ${RBBUILD}/autoconf.h
    # No checkout path in __FILE__: the same bytes from any build directory.
    -ffile-prefix-map=${ROOT}/=
    -Wno-pointer-sign -Wno-override-init -Wno-unknown-warning-option
)
target_include_directories(folkbox PRIVATE
    ${ROOT}/engine ${RBBUILD} ${RB}/lib/fixedpoint ${RB}/lib/rbcodec/test
    ${RB}/apps ${RB}/apps/gui ${RB}/firmware/kernel/include
    ${RB}/firmware/export ${RB}/firmware/include
    ${RB}/firmware/target/hosted ${RB}/firmware/target/hosted/sdl
    ${RB}/lib/tlsf/src ${RB}/lib/rbcodec ${RB}/lib/rbcodec/codecs
    ${RB}/lib/rbcodec/dsp ${RB}/lib/rbcodec/metadata
)
# Rockbox's skin parser as the standalone library checkwps uses (no ROCKBOX:
# plain malloc'd trees), for themes. Built apart from the engine's defines.
add_library(skinparser STATIC
    skin_jni.c
    ${RB}/lib/skin_parser/skin_parser.c
    ${RB}/lib/skin_parser/skin_scan.c
    ${RB}/lib/skin_parser/skin_buffer.c
    ${RB}/lib/skin_parser/skin_debug.c
    ${RB}/lib/skin_parser/tag_table.c
)
target_include_directories(skinparser PRIVATE ${RB}/lib/skin_parser)
target_compile_definitions(skinparser PRIVATE __PCTOOL__)
target_compile_options(skinparser PRIVATE -std=gnu11 -O2 -ffile-prefix-map=${ROOT}/= -Wno-unknown-warning-option)

target_link_libraries(folkbox
    -Wl,--whole-archive skinparser -Wl,--no-whole-archive
    ${RBBUILD}/lib/librbcodec.a
    ${RBBUILD}/lib/libfixedpoint.a
    ${RBBUILD}/lib/libtlsf.a
    aaudio log dl m
)
# No build ID: the NDK hashes it over the unstripped library, whose debug info holds this
# machine's NDK and build paths, so it would differ in F-Droid's build (docs/fdroid/README.md).
target_link_options(folkbox PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,--build-id=none")

# Rockbox's unicode.c reads its codepage tables from ROCKBOX_DIR "/codepages"
# with open(); point that at the app's own storage (sb_rb_open() in
# sb_engine.c) without changing Rockbox's source. Fortify off for this one
# file so open() is a plain call that can be renamed.
set_source_files_properties(${RB}/firmware/common/unicode.c PROPERTIES
    COMPILE_OPTIONS "-U_FORTIFY_SOURCE;-D_FORTIFY_SOURCE=0;-Dopen=sb_rb_open")
