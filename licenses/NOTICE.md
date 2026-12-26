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

## AndroidX annotation 1.9.1 / collection 1.4.5

- License: Apache License 2.0 (`Apache-2.0.txt` in this folder)
- Source: https://github.com/androidx/androidx

The in-app About screen (Settings → About VM Player) carries the same
license notices.
