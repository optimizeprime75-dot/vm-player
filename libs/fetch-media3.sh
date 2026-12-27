#!/usr/bin/env bash
# Fetch + verify AndroidX Media3 ExoPlayer 1.4.1 (Built-in engine,
# v3.3) and its runtime dependencies. All Apache-2.0 (Guava and its
# annotation jars included). Artifacts come from Google Maven
# (dl.google.com) and Maven Central; SHA-256 pinned below.
set -euo pipefail
cd "$(dirname "$0")"
G=https://dl.google.com/dl/android/maven2
M=https://repo.maven.apache.org/maven2

fetch() { # file url sha256
  if [ -f "$1" ] && echo "$3  $1" | sha256sum -c - >/dev/null 2>&1; then
    echo "OK (cached) $1"; return
  fi
  curl -sfL --max-time 120 -o "$1" "$2"
  echo "$3  $1" | sha256sum -c -
}

for a in media3-exoplayer media3-common media3-container media3-datasource \
         media3-decoder media3-extractor media3-database media3-exoplayer-hls; do
  case "$a" in
    media3-common)         H=973e5e7b0ecf8e6c8cd825cab35145b84c56020af7c3ec52815e595ef71baa16;;
    media3-container)      H=65b6d22c96dfb5ce76754b08f5b004ee0dbdbe60793c5eab9f95c1f54f95f4b0;;
    media3-database)       H=2170ae6448cd499fc570dafa81e5687ad813995b7c2b7ff6801acaaa9a88bb4a;;
    media3-datasource)     H=1c0bb41ee88a6bfaf24720bbfe2d29a033abad21c30e0921efbdce6c1fa28842;;
    media3-decoder)        H=f7d97c5a39dca3c3c21bc8a70145d931d8633ed0dae89198c370e7b7e3c3f183;;
    media3-exoplayer)      H=66cd0f99209191660823d32c8fc329e383a8a7ff33e0d676632387361abcba70;;
    media3-exoplayer-hls)  H=43546b6b2ef0c2816f5d3af181c2179a5c1bddb9df85b7b84b3428cd37c887de;;
    media3-extractor)      H=1f51e4633e1e6137f0a4b80552afc399e269208b700352f96543d4513be6bf28;;
  esac
  fetch "$a-1.4.1.aar" "$G/androidx/media3/$a/1.4.1/$a-1.4.1.aar" "$H"
done
fetch core-1.8.0.aar "$G/androidx/core/core/1.8.0/core-1.8.0.aar" \
  48c64a15ec3eb11bfb33339e5ceb70ec7f821bd2dfa2eb8675ebd5353317e792
fetch exifinterface-1.3.6.aar "$G/androidx/exifinterface/exifinterface/1.3.6/exifinterface-1.3.6.aar" \
  1804105e9e05fdd8f760413bad5de498c381aa329f4f9d94c851bc891ac654c6
fetch lifecycle-runtime-2.3.1.aar "$G/androidx/lifecycle/lifecycle-runtime/2.3.1/lifecycle-runtime-2.3.1.aar" \
  dd294f4a689c71ff877fd41f3b67a3a62f7760d44ce420e6130f1fc3569d8f00
fetch versionedparcelable-1.1.1.aar "$G/androidx/versionedparcelable/versionedparcelable/1.1.1/versionedparcelable-1.1.1.aar" \
  57e8d93260d18d5b9007c9eed3c64ad159de90c8609ebfc74a347cbd514535a4
fetch annotation-experimental-1.3.1.aar "$G/androidx/annotation/annotation-experimental/1.3.1/annotation-experimental-1.3.1.aar" \
  e4d49dc3880b7b7437ea54ce71461e02897faa4e1ecc53e63ecadb1a14c20c9c
fetch lifecycle-common-2.3.1.jar "$G/androidx/lifecycle/lifecycle-common/2.3.1/lifecycle-common-2.3.1.jar" \
  15848fb56db32f4c7cdc72b324003183d52a4884d6bf09be708ac7f587d139b5
fetch concurrent-futures-1.0.0.jar "$G/androidx/concurrent/concurrent-futures/1.0.0/concurrent-futures-1.0.0.jar" \
  5595a40e278a7b39fa78a09490e3d7f3faa95c7b01447148bd38b5ade0605c35
fetch guava-33.0.0-android.jar "$M/com/google/guava/guava/33.0.0-android/guava-33.0.0-android.jar" \
  640535014a304c50221abad19d6b22a096f13119c7c447a655cc1e009a32208d
fetch failureaccess-1.0.2.jar "$M/com/google/guava/failureaccess/1.0.2/failureaccess-1.0.2.jar" \
  8a8f81cf9b359e3f6dfa691a1e776985c061ef2f223c9b2c80753e1b458e8064
# NOTE: no listenablefuture artifact needed; guava-android bundles it.
# annotation/collection MUST be the real class jars Media3's POM
# requires. Newer annotation/collection main jars are Kotlin-
# multiplatform metadata with zero classes (v3.3 crash, fixed v3.3.1).
fetch annotation-1.3.0.jar "$G/androidx/annotation/annotation/1.3.0/annotation-1.3.0.jar" \
  97dc45afefe3a1e421da42b8b6e9f90491477c45fc6178203e3a5e8a05ee8553
fetch collection-1.2.0.jar "$G/androidx/collection/collection/1.2.0/collection-1.2.0.jar" \
  16d77e8c443fa55fe9a6074d00445d520ca5c9f913cefdbf4828356255214e42
# lifecycle-runtime transitive deps (arch core + livedata-core)
fetch core-common-2.1.0.jar "$G/androidx/arch/core/core-common/2.1.0/core-common-2.1.0.jar" \
  fe1237bf029d063e7f29fe39aeaf73ef74c8b0a3658486fc29d3c54326653889
fetch core-runtime-2.1.0.aar "$G/androidx/arch/core/core-runtime/2.1.0/core-runtime-2.1.0.aar" \
  dd77615bd3dd275afb11b62df25bae46b10b4a117cd37943af45bdcbf8755852
fetch lifecycle-livedata-core-2.3.1.aar "$G/androidx/lifecycle/lifecycle-livedata-core/2.3.1/lifecycle-livedata-core-2.3.1.aar" \
  e55d38c372460f0a03997ddc950c67227511340fd74f8634d99d29653cd81ab1
fetch jsr305-3.0.2.jar "$M/com/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2.jar" \
  766ad2a0783f2687962c8ad74ceecc38a28b9f72a2d085ee438b7813e928d0c7
fetch checker-qual-3.41.0.jar "$M/org/checkerframework/checker-qual/3.41.0/checker-qual-3.41.0.jar" \
  2f9f245bf68e4259d610894f2406dc1f6363dc639302bd566e8272e4f4541172
fetch error_prone_annotations-2.23.0.jar "$M/com/google/errorprone/error_prone_annotations/2.23.0/error_prone_annotations-2.23.0.jar" \
  ec6f39f068b6ff9ac323c68e28b9299f8c0a80ca512dccb1d4a70f40ac3ec054
fetch j2objc-annotations-2.8.jar "$M/com/google/j2objc/j2objc-annotations/2.8/j2objc-annotations-2.8.jar" \
  f02a95fa1a5e95edb3ed859fd0fb7df709d121a35290eff8b74dce2ab7f4d6ed
fetch annotations-13.0.jar "$M/org/jetbrains/annotations/13.0/annotations-13.0.jar" \
  ace2a10dc8e2d5fd34925ecac03e4988b2c0f851650c94b8cef49ba1bd111478
echo "All Media3 dependencies verified."
