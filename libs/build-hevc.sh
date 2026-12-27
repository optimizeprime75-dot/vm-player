#!/usr/bin/env bash
# Build libvmhevc.so: VM Player's own HEVC software decoder.
# FFmpeg 6.1.2 (LGPL-2.1-or-later configuration: no --enable-gpl,
# no --enable-nonfree), HEVC decoder + swscale only, static,
# linked into one small .so per ABI (arm64-v8a + armeabi-v7a).
# Requires Android NDK r26+ in $ANDROID_NDK_HOME or
# ~/workspace/zenplay/tools/android-ndk.
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT="$PWD"
NDK="${ANDROID_NDK_HOME:-$ROOT/tools/android-ndk}"
if [ ! -d "$NDK/toolchains" ]; then
  echo "Android NDK not found at $NDK" >&2
  echo "Download android-ndk-r26d-linux.zip and unzip to tools/android-ndk" >&2
  exit 1
fi
WORK="${VMHEVC_WORK:-/tmp/vmhevc-build}"
mkdir -p "$WORK"
FFVER="6.1.2"
if [ ! -d "$WORK/ffmpeg-$FFVER" ]; then
  cd "$WORK"
  curl -L -C - -o "ffmpeg-$FFVER.tar.xz" \
    "https://ffmpeg.org/releases/ffmpeg-$FFVER.tar.xz"
  tar xf "ffmpeg-$FFVER.tar.xz"
fi
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64"
build_abi() {
  local abi="$1" arch="$2" cpu="$3" triple="$4"
  local build="$WORK/build-$abi"
  local prefix="$WORK/prefix-$abi"
  mkdir -p "$build" "$ROOT/libs/hevc/$abi"
  cd "$build"
  if [ ! -f "$prefix/lib/libavcodec.a" ]; then
    "$WORK/ffmpeg-$FFVER/configure" \
      --prefix="$prefix" \
      --target-os=android --arch="$arch" --cpu="$cpu" \
      --enable-cross-compile \
      --cc="$TOOLCHAIN/bin/${triple}24-clang" \
      --ar="$TOOLCHAIN/bin/llvm-ar" \
      --ranlib="$TOOLCHAIN/bin/llvm-ranlib" \
      --strip="$TOOLCHAIN/bin/llvm-strip" \
      --nm="$TOOLCHAIN/bin/llvm-nm" \
      --disable-everything \
      --enable-decoder=hevc --enable-parser=hevc \
      --enable-avcodec --enable-avutil --enable-swscale \
      --disable-avformat --disable-avfilter --disable-avdevice \
      --disable-swresample --disable-postproc \
      --disable-programs --disable-doc --disable-network \
      --disable-iconv --disable-zlib --disable-bzlib --disable-lzma \
      --enable-pic --enable-static --disable-shared \
      --extra-cflags="-O3 -fPIC -ffunction-sections -fdata-sections -fno-math-errno" \
      --enable-neon \
      --extra-ldflags="-Wl,--gc-sections"
    make -j"$(nproc)"
    make install
  fi
  "$TOOLCHAIN/bin/${triple}24-clang" -O3 -fPIC -shared \
    -I"$prefix/include" \
    "$ROOT/native/hevc/vmhevc.c" \
    -o "$ROOT/libs/hevc/$abi/libvmhevc.so" \
    -Wl,--gc-sections -Wl,-z,max-page-size=16384 \
    "$prefix/lib/libavcodec.a" \
    "$prefix/lib/libswscale.a" \
    "$prefix/lib/libavutil.a" \
    -landroid -llog -lm
  "$TOOLCHAIN/bin/llvm-strip" "$ROOT/libs/hevc/$abi/libvmhevc.so"
  ls -lh "$ROOT/libs/hevc/$abi/libvmhevc.so"
}
build_abi arm64-v8a aarch64 armv8-a aarch64-linux-android
build_abi armeabi-v7a arm armv7-a armv7a-linux-androideabi
echo "Built libvmhevc.so for arm64-v8a + armeabi-v7a"
