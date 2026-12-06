#!/usr/bin/env bash
# Build a static libopus (float with DRED, NEON on ARM, no debug info) matching the
# in-tree opus configuration in TMessagesProj/jni/CMakeLists.txt. Sources live in
# third_party/xiph/opus. Produces libopus.a per ABI; not wired into the main
# build yet.
#
# Float build with DRED (Deep REDundancy) for calls: libopus rejects DRED in a
# fixed-point build. The neural weights stay out of the library
# (USE_WEIGHTS_FILE, about 2 MB): the app loads the blob at call start and hands
# it to tgcalls (Opus DRED in tgcalls). Without the blob libopus behaves as a
# plain float 1.6.1 build: no DRED, no neural concealment.
#
# The models' sources (dnn/*_data.c/h) are not in opus's git tree: like opus's
# autogen.sh, this script downloads the model archive autogen.sh pins (sha256
# checked) into build/opus-model/, never into the source tree. The
# release tarball ships the same files.
#
# Why an explicit source list instead of opus's own CMake: opus's CMake
# defines OPUS_ARM_MAY_HAVE_NEON / OPUS_ARM_PRESUME_NEON,
# which make the code reference celt_pitch_xcorr_neon -- a symbol provided ONLY by
# celt/arm/celt_pitch_xcorr_arm.s (ARMv7 hand assembly). opus's CMake never
# assembles that .s (it has no ARM-asm handling at all), so the symbol is left
# undefined on aarch64/armv7 -> the ffmpeg link probe fails with the misleading
# "opus not found using pkg-config" (xiph/opus #281).
#
# Here we compile the NEON *intrinsic* sources and enable ONLY the _INTR macros
# (OPUS_ARM_MAY_HAVE_NEON_INTR + OPUS_ARM_PRESUME_NEON_INTR). That routes the hot
# inner loop through xcorr_kernel_neon_fixed (a C intrinsic, present) while
# celt_pitch_xcorr stays the C wrapper that calls it -- so the asm-only
# celt_pitch_xcorr_neon is never referenced. No RTCD, no dispatch tables, no asm.
set -Eeuo pipefail

NDK_VERSION="27.2.12479018"
API=21
ABIS="arm64-v8a armeabi-v7a x86_64 x86"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
OPUS_SRC="${OPUS_SOURCE_DIR:-$SCRIPT_DIR/../third_party/xiph/opus}"
OUT_DIR="${OUT_DIR:-$SCRIPT_DIR/build/opus}"
GEN_DIR="$OUT_DIR/cmake"

: "${ANDROID_NDK_HOME:=${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}/ndk/$NDK_VERSION}"
TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake"

# Extract a make-style "VAR = a \ <nl> b \ ..." list from an opus *.mk file.
mkvar() {
    awk -v v="$2" '
        $0 ~ "^"v"[ \t]*=" { f=1; sub("^"v"[ \t]*=[ \t]*","") }
        f {
            cont = sub(/\\[ \t]*$/,"")
            gsub(/^[ \t]+|[ \t]+$/,"")
            if ($0 != "") print $0
            if (!cont) exit
        }
    ' "$1"
}

# Newline-separated relative paths -> ";"-joined absolute list for CMake.
to_cmake_list() {
    local out="" f
    while IFS= read -r f; do
        [ -z "$f" ] && continue
        case "$f" in
            dnn/*_data.c) out="$out;$MODEL_DIR/$f" ;;
            *) out="$out;$OPUS_SRC/$f" ;;
        esac
    done
    echo "${out#;}"
}

OPUS_MK="$OPUS_SRC/opus_sources.mk"
CELT_MK="$OPUS_SRC/celt_sources.mk"
SILK_MK="$OPUS_SRC/silk_sources.mk"
LPCNET_MK="$OPUS_SRC/lpcnet_sources.mk"
for m in "$OPUS_MK" "$CELT_MK" "$SILK_MK" "$LPCNET_MK"; do
    [ -f "$m" ] || { echo "ERROR: missing $m (is OPUS_SOURCE_DIR correct?)" >&2; exit 1; }
done

MODEL_SHA="$(sed -n 's/^dnn\/download_model.sh "\([0-9a-f]*\)".*/\1/p' "$OPUS_SRC/autogen.sh")"
[ -n "$MODEL_SHA" ] || { echo "ERROR: no model hash in $OPUS_SRC/autogen.sh" >&2; exit 1; }
MODEL_DIR="$SCRIPT_DIR/build/opus-model/$MODEL_SHA"
if [ ! -f "$MODEL_DIR/dnn/dred_rdovae_enc_data.c" ]; then
    mkdir -p "$MODEL_DIR"
    MODEL_TAR="$MODEL_DIR/opus_data-$MODEL_SHA.tar.gz"
    curl -fsSL -o "$MODEL_TAR" "https://media.xiph.org/opus/models/opus_data-$MODEL_SHA.tar.gz"
    [ "$(shasum -a 256 "$MODEL_TAR" | awk '{print $1}')" = "$MODEL_SHA" ] || {
        echo "ERROR: checksum mismatch for $MODEL_TAR" >&2
        rm -f "$MODEL_TAR"
        exit 1
    }
    # extracted aside and moved in whole, so an interrupted run leaves no half model behind
    rm -rf "$MODEL_DIR/extract"
    mkdir -p "$MODEL_DIR/extract"
    tar -xzf "$MODEL_TAR" -C "$MODEL_DIR/extract"
    rm -rf "$MODEL_DIR/dnn"
    mv "$MODEL_DIR/extract/dnn" "$MODEL_DIR/dnn"
    rm -rf "$MODEL_DIR/extract"
fi

BASE_LIST="$( { mkvar "$OPUS_MK" OPUS_SOURCES
                mkvar "$OPUS_MK" OPUS_SOURCES_FLOAT
                mkvar "$CELT_MK" CELT_SOURCES
                mkvar "$SILK_MK" SILK_SOURCES
                mkvar "$SILK_MK" SILK_SOURCES_FLOAT
                mkvar "$LPCNET_MK" DEEP_PLC_SOURCES
                mkvar "$LPCNET_MK" DRED_SOURCES; } | to_cmake_list )"
NEON_LIST="$( { mkvar "$CELT_MK" CELT_SOURCES_ARM_NEON_INTR
                mkvar "$SILK_MK" SILK_SOURCES_ARM_NEON_INTR
                mkvar "$LPCNET_MK" DNN_SOURCES_NEON; } | to_cmake_list )"

INCLUDES="$OPUS_SRC;$OPUS_SRC/include;$OPUS_SRC/celt;$OPUS_SRC/silk;$OPUS_SRC/silk/float;$OPUS_SRC/dnn;$MODEL_DIR/dnn"
BASE_DEFS="OPUS_BUILD;USE_ALLOCA;restrict=;LOCALE_NOT_USED;HAVE_LRINT;HAVE_LRINTF;ENABLE_DEEP_PLC;ENABLE_DRED;USE_WEIGHTS_FILE;DISABLE_DEBUG_FLOAT"
# ONLY the intrinsic-NEON macros (no plain NEON, no RTCD) -- see header comment.
NEON_DEFS="OPUS_ARM_MAY_HAVE_NEON_INTR;OPUS_ARM_PRESUME_NEON_INTR"

mkdir -p "$GEN_DIR"
cat > "$GEN_DIR/CMakeLists.txt" <<'CMAKE'
cmake_minimum_required(VERSION 3.18)
project(opus_static C)
add_library(opus STATIC ${OPUS_SOURCES})
set_target_properties(opus PROPERTIES POSITION_INDEPENDENT_CODE ON)
target_compile_definitions(opus PRIVATE ${OPUS_DEFS})
target_include_directories(opus PRIVATE ${OPUS_INCLUDES})
# -g0 drops debug info.
target_compile_options(opus PRIVATE
    -std=c11 -O2 -g0 -funroll-loops -fno-strict-aliasing -fno-math-errno
    -ffunction-sections -fdata-sections -fvisibility=hidden -w)
CMAKE

for abi in $ABIS; do
    b="$OUT_DIR/$abi/build"
    rm -rf "$b"

    srcs="$BASE_LIST"
    defs="$BASE_DEFS"
    extra=()
    case "$abi" in
        arm64-v8a)
            srcs="$BASE_LIST;$NEON_LIST"; defs="$BASE_DEFS;$NEON_DEFS" ;;
        armeabi-v7a)
            srcs="$BASE_LIST;$NEON_LIST"; defs="$BASE_DEFS;$NEON_DEFS"
            extra+=(-DANDROID_ARM_NEON=ON) ;;   # armv7 needs NEON codegen for the intrinsics
    esac

    cmake -S "$GEN_DIR" -B "$b" -G Ninja \
        -DCMAKE_TOOLCHAIN_FILE="$TOOLCHAIN_FILE" \
        -DANDROID_ABI="$abi" \
        -DANDROID_PLATFORM="android-$API" \
        "${extra[@]}" \
        -DOPUS_SOURCES="$srcs" \
        -DOPUS_DEFS="$defs" \
        -DOPUS_INCLUDES="$INCLUDES"
    cmake --build "$b"
    install -D "$b/libopus.a" "$OUT_DIR/$abi/libopus.a"
    echo "==> $OUT_DIR/$abi/libopus.a"
done