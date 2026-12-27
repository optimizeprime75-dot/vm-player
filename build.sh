#!/usr/bin/env bash
# Build VMPlayer.apk manually (renamed from ZenPlay in v2.8; no Gradle/AndroidX): aapt2 + javac + d8 (multidex)
# + zipalign + apksigner. Toolchain from $VM_TOOLS (JDK + Android SDK).
# v2.0 adds libVLC (Power engine) from libs/libvlc-all-3.7.8.aar
# (fetch/verify with libs/fetch-libvlc.sh). Only arm64-v8a + armeabi-v7a
# native libs are packaged; x86/x86_64 are stripped to keep the APK smaller.
# v3.3 adds AndroidX Media3 ExoPlayer 1.4.1 (Built-in engine, Apache-2.0)
# + AndroidX Core/ExifInterface/Lifecycle + Guava from libs/
# (fetch/verify with libs/fetch-media3.sh).
# v2.1 adds JAudioTagger (real audio tag editing, LGPL) from
# libs/jaudiotagger-3.0.1.jar (fetch/verify with libs/fetch-jaudiotagger.sh).
set -euo pipefail
cd "$(dirname "$0")"

TOOLS="${VM_TOOLS:-$HOME/workspace/vm-tools}"
export JAVA_HOME="$TOOLS/jdk"
export PATH="$JAVA_HOME/bin:$PATH"
SDK="$TOOLS/android-sdk"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
BUILD="$PWD/build"
VLC_AAR="$PWD/libs/libvlc-all-3.7.8.aar"
TAG_JAR="$PWD/libs/jaudiotagger-3.0.1.jar"
# AndroidX annotation+collection: libVLC and Media3 classes reference
# these (RendererDiscoverer: LongSparseArray; Media3 async codec
# callback: CircularIntArray). MUST be the real class jars at the
# versions Media3 1.4.1's POM requires (annotation 1.3.0, collection
# 1.2.0). v3.3 shipped annotation-1.9.1/collection-1.4.5, which are
# Kotlin-multiplatform metadata jars containing ZERO classes, so
# every video crashed with NoClassDefFoundError (v3.3.1 hotfix).
ANN_JAR="$PWD/libs/annotation-1.3.0.jar"
COL_JAR="$PWD/libs/collection-1.2.0.jar"

if [ ! -f "$VLC_AAR" ]; then
  echo "Missing $VLC_AAR - run libs/fetch-libvlc.sh first" >&2
  exit 1
fi
if [ ! -f "$TAG_JAR" ]; then
  echo "Missing $TAG_JAR - run libs/fetch-jaudiotagger.sh first" >&2
  exit 1
fi
for j in "$ANN_JAR" "$COL_JAR"; do
  if [ ! -f "$j" ]; then echo "Missing $j" >&2; exit 1; fi
done
MEDIA3_AARS="media3-exoplayer-1.4.1 media3-common-1.4.1 media3-container-1.4.1 media3-datasource-1.4.1 media3-decoder-1.4.1 media3-extractor-1.4.1 media3-database-1.4.1 media3-exoplayer-hls-1.4.1 core-1.8.0 exifinterface-1.3.6 lifecycle-runtime-2.3.1 lifecycle-livedata-core-2.3.1 core-runtime-2.1.0 versionedparcelable-1.1.1 annotation-experimental-1.3.1"
MEDIA3_JARS="lifecycle-common-2.3.1 core-common-2.1.0 concurrent-futures-1.0.0 guava-33.0.0-android failureaccess-1.0.2 jsr305-3.0.2 checker-qual-3.41.0 error_prone_annotations-2.23.0 j2objc-annotations-2.8 annotations-13.0"
for a in $MEDIA3_AARS; do
  if [ ! -f "$PWD/libs/$a.aar" ]; then
    echo "Missing libs/$a.aar - run libs/fetch-media3.sh first" >&2; exit 1
  fi
done
for j in $MEDIA3_JARS; do
  if [ ! -f "$PWD/libs/$j.jar" ]; then
    echo "Missing libs/$j.jar - run libs/fetch-media3.sh first" >&2; exit 1
  fi
done

rm -rf "$BUILD"
mkdir -p "$BUILD/compiled" "$BUILD/classes" "$BUILD/dex" "$BUILD/gen" "$BUILD/vlc" "$BUILD/aar"

# 0. Extract libVLC AAR (classes.jar + native libs + assets)
(cd "$BUILD/vlc" && unzip -o -q "$VLC_AAR" classes.jar 'jni/*' 'assets/*')
VLC_JAR="$BUILD/vlc/classes.jar"

# 0b. Extract Media3/AndroidX AARs (classes.jar + res where present)
MEDIA3_CP=""
MEDIA3_DEX=""
for a in $MEDIA3_AARS; do
  mkdir -p "$BUILD/aar/$a"
  (cd "$BUILD/aar/$a" && unzip -o -q "$OLDPWD/libs/$a.aar" classes.jar 'res/*' 2>/dev/null || true)
  MEDIA3_CP="$MEDIA3_CP:$BUILD/aar/$a/classes.jar"
  MEDIA3_DEX="$MEDIA3_DEX $BUILD/aar/$a/classes.jar"
done
for j in $MEDIA3_JARS; do
  MEDIA3_CP="$MEDIA3_CP:$PWD/libs/$j.jar"
  MEDIA3_DEX="$MEDIA3_DEX $PWD/libs/$j.jar"
done

# 1. Compile + link resources, generate R.java (app + library packages
# whose AARs carry resources: media3-exoplayer, androidx.core,
# lifecycle-runtime; the rest have no resources)
"$BT/aapt2" compile --dir res -o "$BUILD/compiled/res.zip"
"$BT/aapt2" compile --dir "$BUILD/aar/media3-exoplayer-1.4.1/res" \
  -o "$BUILD/compiled/media3-exoplayer-res.zip"
"$BT/aapt2" compile --dir "$BUILD/aar/core-1.8.0/res" \
  -o "$BUILD/compiled/core-res.zip"
"$BT/aapt2" compile --dir "$BUILD/aar/lifecycle-runtime-2.3.1/res" \
  -o "$BUILD/compiled/lifecycle-res.zip"
"$BT/aapt2" link -o "$BUILD/app-unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml \
  --java "$BUILD/gen" \
  --extra-packages androidx.media3.exoplayer:androidx.core:androidx.lifecycle.runtime \
  --min-sdk-version 24 --target-sdk-version 34 \
  --version-code 30 --version-name 4.0.5 \
  "$BUILD/compiled/res.zip" \
  "$BUILD/compiled/media3-exoplayer-res.zip" \
  "$BUILD/compiled/core-res.zip" \
  "$BUILD/compiled/lifecycle-res.zip"

# 2. Compile Java (app + generated R, against android.jar + libVLC)
find src "$BUILD/gen" -name '*.java' > "$BUILD/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -classpath "$ANDROID_JAR:$VLC_JAR:$TAG_JAR$MEDIA3_CP" \
  -d "$BUILD/classes" @"$BUILD/sources.txt"

# 3. Dex (multidex: app classes + libVLC classes.jar; native multidex API 21+)
"$BT/d8" --lib "$ANDROID_JAR" --min-api 24 --output "$BUILD/dex" \
  $(find "$BUILD/classes" -name '*.class') "$VLC_JAR" "$TAG_JAR" "$ANN_JAR" "$COL_JAR" $MEDIA3_DEX
ls "$BUILD/dex"
# Fail here, not on the phone, if a referenced class is missing
# (v3.3.1: class-less collection metadata jar crash).
python3 libs/check-dex.py "$BUILD"/dex/classes*.dex

# 4. Package dex files, native libs (arm64 + armv7 only), VLC assets
cp "$BUILD/app-unsigned.apk" "$BUILD/app-with-dex.apk"
(cd "$BUILD/dex" && zip -q "$BUILD/app-with-dex.apk" classes*.dex)
mkdir -p "$BUILD/pkg/lib" "$BUILD/pkg/assets"
cp -r "$BUILD/vlc/jni/arm64-v8a" "$BUILD/pkg/lib/"
cp -r "$BUILD/vlc/jni/armeabi-v7a" "$BUILD/pkg/lib/"
# v4.0: own HEVC software decoder (FFmpeg, LGPL) per ABI
for abi in arm64-v8a armeabi-v7a; do
  if [ ! -f "$PWD/libs/hevc/$abi/libvmhevc.so" ]; then
    echo "Missing libs/hevc/$abi/libvmhevc.so - run libs/build-hevc.sh" >&2
    exit 1
  fi
  cp "$PWD/libs/hevc/$abi/libvmhevc.so" "$BUILD/pkg/lib/$abi/"
done
cp -r "$BUILD/vlc/assets/." "$BUILD/pkg/assets/"
# v3.4: app assets (42 language tables in assets/l10n/)
if [ -d "$PWD/assets" ]; then cp -r "$PWD/assets/." "$BUILD/pkg/assets/"; fi
(cd "$BUILD/pkg" && zip -q -r "$BUILD/app-with-dex.apk" lib assets)

# 5. Align + sign (same keystore as v1.x so it installs as an update)
"$BT/zipalign" -f -p 4 "$BUILD/app-with-dex.apk" "$BUILD/app-aligned.apk"
"$BT/apksigner" sign \
  --ks keystore/zenplay.keystore \
  --ks-key-alias zenplay \
  --ks-pass "file:keystore/password.txt" \
  --key-pass "file:keystore/password.txt" \
  --out VMPlayer.apk "$BUILD/app-aligned.apk"

"$BT/apksigner" verify --verbose VMPlayer.apk
# Keep the old filename as an identical copy for continuity.
cp VMPlayer.apk ZenPlay.apk
echo "Built: $PWD/VMPlayer.apk (+ ZenPlay.apk copy)"
ls -lh VMPlayer.apk ZenPlay.apk
