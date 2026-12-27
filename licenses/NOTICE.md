# Third-party license notices

VM Player itself is published with its full source code in this repository.
It uses the following third-party libraries, which remain under their own
licenses:

## libVLC 3.7.8 (Power engine)

- Artifact: `org.videolan.android:libvlc-all:3.7.8` from Maven Central
  (fetch + SHA-1 verify with `libs/fetch-libvlc.sh`)
- License: GNU Lesser General Public License — libVLC is LGPLv2.1 or later;
  VideoLAN publishes libVLC Android builds under LGPLv3+ terms for the
  combined work. Full texts: `LGPL-2.1.txt` and `LGPL-3.0.txt` in this folder.
  See https://www.videolan.org/legal.html
- Corresponding source: https://code.videolan.org/videolan/vlc-android and
  https://code.videolan.org/videolan/vlc (the exact binary used is the
  unmodified Maven Central artifact above, identified by its SHA-1 in
  `libs/`). The library is dynamically linked as a separate component and
  can be replaced/relinked as the LGPL requires; this app's own source is
  in this repository so the combined work can be rebuilt.

## JAudioTagger 3.0.1 (audio tag / album-art editing)

- Artifact: `net.jthink:jaudiotagger:3.0.1` from Maven Central
  (fetch + SHA-1 verify with `libs/fetch-jaudiotagger.sh`)
- License: GNU Lesser General Public License v2.1 or later
  (`LGPL-2.1.txt` in this folder)
- Corresponding source: https://bitbucket.org/ijabz/jaudiotagger

## AndroidX Media3 ExoPlayer 1.4.1 (Built-in engine) and friends

- Artifacts: `androidx.media3:media3-*:1.4.1` (exoplayer, common,
  container, datasource, decoder, extractor, database,
  exoplayer-hls), `androidx.core:core:1.8.0`,
  `androidx.exifinterface:exifinterface:1.3.6`,
  `androidx.lifecycle:lifecycle-*:2.3.1`,
  `androidx.versionedparcelable:versionedparcelable:1.1.1`,
  `androidx.annotation:annotation-experimental:1.3.1`,
  `androidx.concurrent:concurrent-futures:1.0.0`,
  `androidx.annotation:annotation:1.9.1`,
  `androidx.collection:collection:1.4.5` from Google Maven, and
  Guava `com.google.guava:guava:33.0.0-android` with its annotation
  jars from Maven Central (fetch + SHA-256 verify with
  `libs/fetch-media3.sh`)
- License: Apache License 2.0 (`Apache-2.0.txt` in this folder)
- Source: https://github.com/androidx/media,
  https://github.com/androidx/androidx, https://github.com/google/guava

## FFmpeg 6.1.2 (HEVC software decoder, libvmhevc.so)

- Built from the official FFmpeg 6.1.2 release tarball
  (https://ffmpeg.org/releases/ffmpeg-6.1.2.tar.xz) with
  `libs/build-hevc.sh`: HEVC decoder + parser, libavcodec,
  libavutil and libswscale only, static, per ABI
  (arm64-v8a, armeabi-v7a), Android NDK r26.
- License: GNU Lesser General Public License v2.1 or later
  (`LGPL-2.1.txt` in this folder). The build enables no GPL
  and no nonfree components, so FFmpeg stays LGPL in this
  configuration. See https://ffmpeg.org/legal.html
- Corresponding source: the unmodified FFmpeg 6.1.2 tarball
  above plus `native/hevc/vmhevc.c` (the JNI bridge) and
  `libs/build-hevc.sh` in this repository, which together
  rebuild libvmhevc.so exactly.

The in-app About screen (Settings → About VM Player) carries the same
license notices.
