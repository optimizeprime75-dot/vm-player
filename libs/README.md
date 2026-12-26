# ZenPlay third-party libraries

## libVLC 3.7.8 (Power engine, v2.0+)

- Artifact: `org.videolan.android:libvlc-all:3.7.8` from Maven Central
- File: `libvlc-all-3.7.8.aar` (~89 MB, all 4 ABIs)
- SHA-1 (matches Maven Central): `fc6f64f07720ed2fe3d69e955ad20afe81c85e0b`
- SHA-256: `ee3392ee90b8dc36bee683191aed1c77a250e8329b8688630d05f8f9486ed726`
- Re-fetch + verify: `./fetch-libvlc.sh`
- Build packaging: only `arm64-v8a` + `armeabi-v7a` native libs are put in
  the APK (x86/x86_64 stripped), plus `classes.jar` (dexed) and `assets/`
  (lua playlist scripts, HRTF). AAR `res/` is not used (own SurfaceViews).

### License note (important before any public distribution)
libVLC is licensed under **LGPLv2.1 or later** (the VLC engine modules
include GPL-licensed components depending on build configuration; VideoLAN
publishes libVLC Android builds under LGPLv3+ terms for the combined work —
check https://www.videolan.org/legal.html before distributing). Private /
personal use is fine. If ZenPlay is ever published (Play Store, public APK
download, selling), the app must comply: provide corresponding source (or a
written offer), keep license notices, and allow relinking/replacement of the
library as LGPL requires. Do not publish without reviewing this.

## JAudioTagger 3.0.1 (audio tag editing, v2.1+)

- Artifact: `net.jthink:jaudiotagger:3.0.1` from Maven Central
- File: `jaudiotagger-3.0.1.jar` (~1.2 MB, pure Java, no runtime deps)
- SHA-1 (matches Maven Central): `ca3075f6bd92da24daf853651adc8852ecccb999`
- SHA-256: `68aa0fe601b05df683a843acf6f8d4793ab476f47da1ac3dab57e0b1886b0aee`
- Re-fetch + verify: `./fetch-jaudiotagger.sh`
- License: **LGPL 2.1 or later** — same public-distribution caveat as
  libVLC above. Runtime note: uses `java.nio.file`, so tag editing is
  gated to API 26+ in the app (minSdk stays 24); `setAndroid(true)` is
  required to avoid AWT image classes.
