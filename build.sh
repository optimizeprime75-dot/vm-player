#!/usr/bin/env bash
# Build VMPlayer.apk manually (renamed from ZenPlay in v2.8; no Gradle/AndroidX): aapt2 + javac + d8 (multidex)
# + zipalign + apksigner. No Gradle.
# v2.0 adds libVLC (Power engine) from libs/libvlc-all-3.7.8.aar
# (fetch/verify with libs/fetch-libvlc.sh). Only arm64-v8a + armeabi-v7a
# native libs are packaged; x86/x86_64 are stripped to keep the APK smaller.
# v2.1 adds JAudioTagger (real audio tag editing, LGPL) from
# libs/jaudiotagger-3.0.1.jar (fetch/verify with libs/fetch-jaudiotagger.sh).
set -euo pipefail
cd "$(dirname "$0")"

# Toolchain: set JAVA_HOME (JDK 17+) and ANDROID_SDK (or ANDROID_HOME)
# in your environment. Needs Android SDK platform 34 + build-tools 34.0.0.
export JAVA_HOME="${JAVA_HOME:?set JAVA_HOME to a JDK 17+}"
export PATH="$JAVA_HOME/bin:$PATH"
SDK="${ANDROID_SDK:-${ANDROID_HOME:?set ANDROID_SDK or ANDROID_HOME}}"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
BUILD="$PWD/build"
VLC_AAR="$PWD/libs/libvlc-all-3.7.8.aar"
TAG_JAR="$PWD/libs/jaudiotagger-3.0.1.jar"
# AndroidX annotation+collection: libVLC classes reference these
# (RendererDiscoverer uses androidx.collection.LongSparseArray); without
# them Cast discovery crashes with NoClassDefFoundError (v2.2 fix).
ANN_JAR="$PWD/libs/annotation-1.9.1.jar"
COL_JAR="$PWD/libs/collection-1.4.5.jar"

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

rm -rf "$BUILD"
mkdir -p "$BUILD/compiled" "$BUILD/classes" "$BUILD/dex" "$BUILD/gen" "$BUILD/vlc"

# 0. Extract libVLC AAR (classes.jar + native libs + assets)
(cd "$BUILD/vlc" && unzip -o -q "$VLC_AAR" classes.jar 'jni/*' 'assets/*')
VLC_JAR="$BUILD/vlc/classes.jar"

# 1. Compile + link resources, generate R.java
"$BT/aapt2" compile --dir res -o "$BUILD/compiled/res.zip"
"$BT/aapt2" link -o "$BUILD/app-unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml \
  --java "$BUILD/gen" \
  --min-sdk-version 24 --target-sdk-version 34 \
  --version-code 13 --version-name 3.0 \
  "$BUILD/compiled/res.zip"

# 2. Compile Java (app + generated R, against android.jar + libVLC)
find src "$BUILD/gen" -name '*.java' > "$BUILD/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -classpath "$ANDROID_JAR:$VLC_JAR:$TAG_JAR" \
  -d "$BUILD/classes" @"$BUILD/sources.txt"

# 3. Dex (multidex: app classes + libVLC classes.jar; native multidex API 21+)
"$BT/d8" --lib "$ANDROID_JAR" --min-api 24 --output "$BUILD/dex" \
  $(find "$BUILD/classes" -name '*.class') "$VLC_JAR" "$TAG_JAR" "$ANN_JAR" "$COL_JAR"
ls "$BUILD/dex"

# 4. Package dex files, native libs (arm64 + armv7 only), VLC assets
cp "$BUILD/app-unsigned.apk" "$BUILD/app-with-dex.apk"
(cd "$BUILD/dex" && zip -q "$BUILD/app-with-dex.apk" classes*.dex)
mkdir -p "$BUILD/pkg/lib" "$BUILD/pkg/assets"
cp -r "$BUILD/vlc/jni/arm64-v8a" "$BUILD/pkg/lib/"
cp -r "$BUILD/vlc/jni/armeabi-v7a" "$BUILD/pkg/lib/"
cp -r "$BUILD/vlc/assets/." "$BUILD/pkg/assets/"
(cd "$BUILD/pkg" && zip -q -r "$BUILD/app-with-dex.apk" lib assets)

# 5. Align + sign (same keystore as v1.x so it installs as an update)
"$BT/zipalign" -f -p 4 "$BUILD/app-with-dex.apk" "$BUILD/app-aligned.apk"
# Signing: point KEYSTORE / KEY_ALIAS / KEYSTORE_PASSWORD_FILE at your own
# keystore. The release keystore is private and is NOT in this repository;
# without it you can still build, you just sign with your own key.
"$BT/apksigner" sign \
  --ks "${KEYSTORE:-keystore/zenplay.keystore}" \
  --ks-key-alias "${KEY_ALIAS:-vmplayer}" \
  --ks-pass "file:${KEYSTORE_PASSWORD_FILE:-keystore/password.txt}" \
  --key-pass "file:${KEYSTORE_PASSWORD_FILE:-keystore/password.txt}" \
  --out VMPlayer.apk "$BUILD/app-aligned.apk"

"$BT/apksigner" verify --verbose VMPlayer.apk
# Keep the old filename as an identical copy for continuity.
cp VMPlayer.apk ZenPlay.apk
echo "Built: $PWD/VMPlayer.apk (+ ZenPlay.apk copy)"
ls -lh VMPlayer.apk ZenPlay.apk
