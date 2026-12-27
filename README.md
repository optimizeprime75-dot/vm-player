# VM Player — Video Music Player

An all-in-one Android player for your videos, your music, and online
links/streams — in a single app, with no forced ads and no tracking.

একটাই app-এ ফোনের ভিডিও, গান আর অনলাইন link/stream চালানোর player।
কোনো জোর করে বিজ্ঞাপন নেই, কোনো tracking নেই, offline-friendly।

**Latest release: v4.2.8** (versionCode 44) · Android 7.0 (API 24) or newer ·
APK size ~49 MB · SHA-256 of `VMPlayer.apk`:
`651aeb57fd33eb74c93c573e26a500641cb0c13481c511c56027c66cc6d0c02f`

## What's new in v4.2.8

- Power subtitle extraction is fast and cached: embedded
  ASS extraction from a 2.9GB MKV took 20-49 seconds, so
  VLC's small subtitle stayed and size/drag did nothing.
  Now the MKV Cues index jumps straight to subtitle
  blocks, scanning uses a large sequential buffer, the
  raw path is tried before the content descriptor, and
  extracted cues are kept in a persistent disk cache so
  reopening engages the big overlay in under a second.
  One extraction job per file/track (size changes never
  restart it), probe track-index bug fixed. No subtitle
  background, fullscreen correct aspect and Auto HEVC
  to Power unchanged.

## What's new in v4.2.7

- Power subtitle size + drag fixed again: the own
  subtitle overlay no longer depends on VLC enumerating
  or auto-selecting a subtitle track - the player probes
  the container directly at start and extracts embedded
  text cues (content fd, raw path, and other text tracks
  all tried). VLC-rendered fallback is retryable instead
  of terminal, stuck extraction resets, and changing
  subtitle size always shows a live preview at the exact
  size and re-triggers overlay engagement. Hold-to-drag
  gets touch priority at the root in both engines, so
  the controls overlay cannot steal the hold. No
  subtitle background, fullscreen correct aspect and
  Auto HEVC to Power unchanged.

## What's new in v4.2.6

- Auto HEVC goes straight to the Power (VLC) engine:
  any HEVC video (HEVC/x265 in the name or detected by
  codec probe, any container, every device tier) opens
  in Power immediately with a toast, no Built-in attempt
  first - Built-in software HEVC repeatedly froze on
  weak phones while Power plays it smooth. Explicit
  Built-in still uses the own HEVC software decoder;
  H.264/AV1/VP9 still open in Built-in.

## What's new in v4.2.5

- Built-in HEVC one-frame-then-stuck fix: audio+video
  started, one frame appeared, then the picture froze.
  The RGBA blit ran on the playback thread, where a
  stalled surface lock could block indefinitely and stall
  audio rendering, output-buffer release and decoding.
  Blitting now runs on a dedicated latest-frame mailbox
  thread - playback copies the frame and returns at once,
  the output buffer is released immediately, overwritten
  frames drop instead of queueing into lag, and a stuck
  surface only stalls the blit thread (watchdog still
  escalates Auto to Power).
- Native decoder: FFmpeg parser removed, samples sent as
  direct packets with exact timestamps (host-verified
  240/240 frames, presentation order, Main10 B-frames);
  blit window cache keeps its reference (was a dangling
  pointer); HEVC diag adds queueDepth, mailboxDropped,
  blitMs, blitStuckMs.

## What's new in v4.2.4

- Built-in HEVC black-screen fix (audio played, screen
  black on the RGBA weak-tier path): RGBA alpha forced
  opaque after conversion, blit surface format RGBX
  (compositor cannot blend it transparent), buffer
  geometry set only on size change (not every frame),
  holder format OPAQUE, frame buffer RGBA-sized from the
  start, centre-pixel colour added to HEVC diag.
- Host Main10 sample conversion is non-black
  (RGBA mean 124.6/130.2/125.7, alpha 255).

## What's new in v4.2.3

- Built-in HEVC skip-starvation fix: device diag showed
  inputs=1213, frames=7, skipped=1206, rendered=1 -
  FFmpeg AVDISCARD_NONREF was discarding ~99% of packets
  on this Main10 stream and starving the decoder.
  Skip-non-reference is removed entirely (Java + native);
  every packet is decoded, diag skipped stays ~0,
  skipNonRef always false.
- Late frames drop only at the render queue, latest frame
  always rendered - picture keeps moving at low fps
  instead of freezing.
- Explicit Built-in keeps trying: dialog only after 20s
  with no rendered frame / 60s buffering without frame
  progress. Auto still recovers, then switches to Power.
- Weak-tier threads stay 4 (host bench 1920x808 Main10
  decode+RGBA: 4 threads 77fps vs 6 threads 70fps;
  288 packets -> 288 frames without skipping).

## What's new in v4.2.2

- Built-in HEVC GL stall fix, decisive: on weak/mid phones
  (under 6GB RAM, Galaxy A04s class) the GL NV12 renderer
  stalled forever after ~8 frames (device diag rendered=8,
  lastFrameAgeMs=15334, decoder starved). Weak tier now uses
  the proven RGBA blit path directly; GL only on high/
  flagship tier.
- Internal recovery: a rendered stall over 2.5s first
  switches the render path once (GL to RGBA, position
  untouched) - explicit Built-in recovers internally instead
  of showing the error dialog first. Only if still stuck
  does Auto switch to Power / explicit Built-in get dialog.
  A slow GL swap (>1.5s) also recovers to RGBA immediately.
- skipNonRef hard-capped at 3s on the decode thread, so it
  can never stay on and starve the picture. Weak-tier decode
  threads capped at 4, leaving cores for RGBA conversion,
  blit and audio. Diag shows path + recovery reason.

## What's new in v4.2.1

- Built-in HEVC stuck-picture fix: video froze while audio
  kept playing. Root cause: the GL renderer fed a MEDIA
  timestamp to eglPresentationTimeANDROID, which expects a
  CLOCK_MONOTONIC time - frames were held for a wrong-clock
  moment and swap blocked. Removed; ExoPlayer already times
  rendering, frames swap immediately.
- Late-frame dropping can no longer drop everything: if no
  frame rendered for 600ms the latest frame renders however
  late. Non-reference skipping capped at 3 seconds.
- Stuck-picture watchdog: no new frame for 2.5s while audio
  advances switches Auto to Power (explicit Built-in gets
  the Power dialog) instead of sitting frozen.
- Video info diag adds lastFrameAgeMs.

## What's new in v4.2.0

- Built-in HEVC performance: GPU rendering. The software
  decoder now outputs NV12 and the GPU converts YUV to RGB
  in a shader, instead of CPU RGBA conversion plus a
  full-frame copy every frame.
- Late frames are dropped before conversion and
  non-reference frames are skipped while behind, so
  playback keeps moving instead of buffering. Loop filter
  stays on: the picture does not break up.
- Adaptive by chip tier, not one phone: thread count,
  buffer depth and the software resolution cap scale with
  cores/RAM; higher-tier devices with a capable hardware
  HEVC decoder (incl. Main10) try hardware first in Auto,
  weak phones keep the proven software/GPU path.
- Video info HEVC diag now shows decoder path, tier,
  threads, rendered fps and late-dropped count.
- Honest limit: 1080p 10-bit HEVC software decoding is
  still heavy on weak chips; if rendered fps stays truly
  low, Auto still switches to Power so the movie plays.

## What's new in v4.1.0

- Full screen with correct aspect — never stretched.
  Landscape video width equals screen width, centred,
  only small equal top/bottom bars, no left/right black
  bar. Player now draws into the display cutout area.
- Aspect modes: Auto (default, original ratio) / Fit
  (whole picture) / Fill (same ratio, slight crop to
  cover). Stretch/16:9/4:3 removed (they distorted the
  picture); choice remembered across both engines.
- APK size 50,926,847 bytes, SHA-256 fa50994275a13a1793ce7a93646dea04286144c79890223fde49f8ed5c018a54.

## What's new in v4.0.9

- Drag the subtitle anywhere: press and hold the subtitle
  text for 3 seconds in the player (progress border,
  release early to cancel), then drag it to any position.
  Release saves it — kept after restart and engine switch,
  separately for portrait and landscape. Tap outside or
  Back leaves drag mode; Reset subtitle position in the
  subtitle panel or Settings restores the default. Both
  engines, no background behind subtitles, exact size.
- Update check clarity: last good GitHub answer cached,
  manual checks try fresh but respect GitHub's rate
  limit, with retry-minutes message and an Open releases
  page fallback instead of a dead-end error.
- APK size 50,926,847 bytes, SHA-256 a2061b62ea8e5cf01a39e443fd216805b587fcde781687a464982b2843e7fa06.

## What's new in v4.0.8

- No background behind subtitles — in every path.
  v4.0.6 removed the dark pill, but a 6dp black shadow
  halo plus padding still read as a background box, and
  the VLC fallback plain-retry mode drew VLC's default
  background. Now both engines' overlay and the Settings
  preview have a null background, zero padding and only
  a thin shadow; VLC rendering gets
  freetype-background-opacity=0 in all modes, at both
  instance and media level. Subtitles stay big, Power
  picture stays.
- APK size 50,914,559 bytes, SHA-256 59f8110eed80597dfb9e791aa715e4eda4ac8b4090d7a345e6325f51e576c759.

## What's new in v4.0.7

- Power black screen fix: v4.0.6 hid VLC's subtitle
  surface (GONE) when the big-subtitle overlay engaged;
  destroying that surface tore down video rendering on
  some phones — black picture with audio and subtitles
  still running. The surface now stays visible and
  transparent with VLC subtitles off, and the app's own
  subtitle text draws above it. Big subtitles, no
  background, picture stays.
- Surface lifecycle is logged for problem reports.
- APK size 50,914,559 bytes, SHA-256 e7d1b2af5b02121c8cafddd3e50fac35c76f6363aadbb87ed56bc65bcb215476.

## What's new in v4.0.6

- Power subtitle overlay now actually engages: v4.0.5
  tried adoption once on the first Playing event, before
  VLC had enumerated/selected the subtitle track, so
  extraction never started and VLC's small rendering
  stayed. Adoption now retries every second until the
  overlay or fallback settles (saved choice, VLC
  selection, default language, then first track), and a
  size change triggers extraction too.
- No background behind subtitles in either engine: the
  dark pill is gone, text uses shadow/outline only; VLC
  fallback rendering is transparent-background too.
- Video info shows subtitle state (overlay / VLC
  fallback + reason + cues + size); extraction stages
  are logged for problem reports.
- APK size 50,914,559 bytes, SHA-256 `d7f269dd17050cf7038f825e37916cb024a8cae796f8b5231061c7b35de23db1`.

## What's new in v4.0.5

- Power engine subtitles are now drawn by the app itself:
  embedded text subtitles (MKV S_TEXT/UTF8, ASS/SSA,
  WebVTT; MP4 tx3g) are extracted from the container and
  shown in the same overlay as the Built-in player, so
  size 26 is really 26sp and 40 is really 40sp, changing
  live with no engine restart. VLC font scaling was
  unreliable on some phones and subtitles stayed small.
- External subtitle files use the same overlay; delay,
  colour, position and per-video choice are kept, and the
  subtitle dialogue list now works for embedded tracks
  in Power too.
- Image subtitles (PGS/VobSub) and anything that cannot
  be extracted fall back to VLC rendering, never to a
  silently missing subtitle.
- APK size 50,914,559 bytes, SHA-256 `4e1b18d636cc5fa701b27343447701b6e1bf4ad90553032b60daca1350b60d4a`.

## What's new in v4.0.4

- Subtitle size selection now always reaches playback:
  one source of truth, synchronous save with read-back
  logging, explicit size list in both players (tap 26,
  get 26), much stronger size mapping (26 clearly big,
  40 huge), absolute font-size pixels scaled by frame
  height, and the LibVLC instance is recreated on size
  change so the new size really applies.
- Power playback guard: if playback never starts, one
  retry with plain LibVLC options before any fallback.
- APK size 50,894,079 bytes, SHA-256 `db44fe22ef50f3ea27e47f5bc466ec14189eeefbbfbfcae5e04a01ae66ea2a29`.

## What's new in v4.0.3

- Subtitle size really works in the Power (VLC) engine:
  the previous option was ignored for embedded subtitles,
  so even size 40 stayed tiny. Now uses VLC's
  freetype-rel-fontsize (40 maps to 7, much bigger than
  VLC's own Huge), with a live size preview in Settings.
- APK size 50,894,079 bytes, SHA-256 `145065e3713cf669a224e802e00e13b289921de4a66bf8518945487dd01eff43`.

## What's new in v4.0.2

- **HEVC picture fix (root cause):** v4.0/v4.0.1 decoded frames
  (device diag: 92 frames) but rendered none — the decoder
  never set `VideoDecoderOutputBuffer.mode`, so
  DecoderVideoRenderer dropped every frame as a mode mismatch
  (buffer mode 0 vs Surface output mode 1;
  `initForPrivateFrame` sets only width/height). Frames now
  carry the surface mode, rendered/blit-failure counters are
  in Video info, and repeated blit failure fails fast to
  Power. Main10 10-bit HEVC plays in Built-in; unsupported
  AC3/EAC3/DTS audio no longer blocks the video (supported
  audio track is chosen, else silent video with a notice).
- **Per-video track memory:** the selected audio track (and
  subtitle track, including Off) is remembered per file and
  re-applied on reopen in both engines, across app restarts,
  matching by language first, then label, then ordinal, with
  a size/duration identity guard.
- **Subtitle fixes:** selecting a subtitle no longer blacks
  out the video (translucent subtitles surface in Power;
  render-mode fix in Built-in); subtitle size now goes to
  40sp, applies live in Built-in with preview, and works in
  Power via VLC `--sub-text-scale`.

## What's new in v4.0.1

- **HEVC prepare-timeout hotfix:** on some phones v4.0 Built-in
  HEVC never reached the first frame and fell back to Power
  after 8s. The native decoder now uses the FFmpeg HEVC
  parser, retains packets across send-EAGAIN, queues decoded
  frames, and extradata/samples are normalised to Annex B.
  The own software renderer is always selected for HEVC
  (unless Hardware is chosen in Settings). Fail-fast
  watchdogs (4s prepare / 3.5s no-frame) switch Auto to Power
  instead of hanging, and Video info shows HEVC diagnostics.

## What's new in v4.0

- **Own HEVC software decoder in the Built-in engine** (FFmpeg
  6.1.2 HEVC decoder, LGPL, bundled as libvmhevc.so, built by
  `libs/build-hevc.sh`). HEVC/x265 MKV and MP4 now play inside
  Built-in even when the phone chip cannot decode HEVC — no
  more automatic push to the Power engine. Frame threading for
  smooth 1080p, loop filtering kept on so the picture does not
  break up, late frames dropped instead of lagging. Dual audio,
  subtitles, sound boost, speed and PiP all preserved. HEVC
  above 1440p stays on the hardware/Power path; Auto still
  falls back to Power on errors or heavy frame dropping.
- **Smoother sound boost:** soft-knee peak limiter with
  attack/release envelope smoothing removes the light crackle
  at high boost; 200% stays clearly louder.
- **Documents tab:** PDF, HTML and text files (TXT/MD/log/SRT/
  VTT/JSON/XML/CSV/RTF) in one library with search, sort, tick
  multi-select, delete, rename and recents. No image viewer.
- **PDF viewer:** swipe, pinch zoom, page jump, thumbnails,
  night mode, resume page, bookmarks, share, print.
  Password-protected PDFs cannot be opened (Android
  PdfRenderer limit) and say so clearly.
- **HTML viewer:** local HTML with zoom, find in page, dark
  mode, internal links and images; JavaScript off by default.
- **Text reader:** Bangla/UTF-8 aware, font size, night mode,
  find, resume position.
- Open PDF/HTML/text from file managers with VM Player.
  All new strings in all 44 languages.

## What's new in v3.6.3

- Removed the duplicate top-right audio-track button from both
  players. Dual-audio (Hindi/English) switching stays where it
  always was: the audio icon in the bottom control row.
- Removed the "VM Player" text that could appear over the centre
  of the video in the Power engine (it was an audio-only label
  shown when the video size arrived late). No name or logo text
  overlays the video in either engine now.

## What's new in v3.6.2

- **HEVC hotfix** — HEVC/H.265 MKV files (e.g. a 1080p HEVC movie)
  would not play in the Built-in engine on some phones. In Auto
  mode they now open directly in the Power (VLC) engine, detected
  from the filename or the real codec, with a notice. HEVC in MP4
  is still tried in Built-in first when the phone has a decoder.
  A new watchdog also switches to Power if sound plays but no
  picture ever appears. H.264/AV1/VP9 are unchanged.
- **Fast Power switch** — libVLC is pre-warmed in the background
  while you browse or watch in Auto mode, so switching engines
  no longer waits for a cold start. Local files use a smaller
  cache and resume positions start directly at the right time.
- HEVC thumbnails fall back to a real frame or a styled
  placeholder instead of a broken image.
- Dual-audio switching is in the bottom control row (audio icon):
  one tap opens the Hindi/English track list and switching is
  instant, position kept. (A duplicate top-right button added in
  v3.6.2 was removed again in v3.6.3.)
- Honest note: Built-in HEVC depends on your phone's codec; the
  Power (VLC) engine plays HEVC.

## What's new in v3.6.1

- **Sound boost hotfix** — in v3.6, 200% could sound like 100%:
  the boost ran through a device audio-session effect that some
  phones ignore, with a limiter squashing what was left. The
  Built-in engine now applies gain directly to the audio inside
  the player (150% = +6 dB, 200% = +12 dB, MX-style) with soft
  clipping, so it is clearly audible; music boost is stronger
  with the limiter removed, and the Power (VLC) level is
  re-asserted so system volume sync cannot cancel it. Honest
  note: stronger gain can distort already-loud parts more.

## What's new in v3.6

- **Sound boost up to 200%** — volume now goes 0-200%: system
  volume up to 100%, software boost above it (like MX/VLC), with a
  limiter to soften distortion and a gentle ramp so it never
  blasts suddenly. The side volume bar shows a white tick at 100%
  and the boost zone in orange with the real percent. Works with
  swipe gestures and hardware keys in both video engines and in
  music; Settings > Playback > Volume boost caps it at 200%,
  150%, or off.
- **Selection tick marks** — in multi-select, every selected item
  shows an accent tick badge on its thumbnail/card corner and
  unselected items show an empty ring. Folder and Downloads lists
  gained full multi-select (select all + delete together).

## Download / Install

Download `VMPlayer.apk` from the
[Releases page](https://github.com/optimizeprime75-dot/vm-player/releases),
then:

1. Tap the downloaded `VMPlayer.apk` file.
2. If Android says installing unknown apps is blocked, open
   **Settings → Apps → (the app you downloaded with, e.g. Chrome/Files) →
   Install unknown apps → Allow**, then tap the file again.
3. If Play Protect warns about the app, choose **Install anyway** — this
   warning appears because the app is distributed outside the Play Store.
4. Open VM Player and allow the media permission so it can list your
   videos and songs. Nothing is uploaded anywhere (see
   [PRIVACY.md](PRIVACY.md)).

Updating: from v3.1 onward the app can update itself — Settings / About →
**Check for updates** downloads and installs the newest release (an
automatic once-a-day check can be turned off in Settings). You can also
install the new APK over the old one manually — settings, playlists and
history are kept either way.

ডাউনলোড করে ফাইলটায় tap করুন। Android বাধা দিলে Settings থেকে ওই
app-কে "Install unknown apps" Allow করুন। Play Protect সতর্কতা দিলে
"Install anyway" চাপুন। আগের version-এর ওপরেই update হবে, data থাকবে।

## Features

### Video
- Two engines: **Built-in** (AndroidX Media3 ExoPlayer, the default —
  hardware decoding first, tuned for smooth 4K, HDR and frame-rate
  matching) and **Power** (libVLC — MKV/AVI/FLV/MOV/TS/WebM, AC3/DTS
  audio, software decoding). In Auto mode a problem in Built-in
  (unsupported codec, no hardware decoder for 4K, heavy frame
  dropping, frozen playback) switches to Power by itself, keeping
  your place; in-player manual switching too
- **4K performance mode** (Settings, Auto by default) and a video-info
  panel showing codec, FPS, bitrate, hardware/software decoder name,
  dropped frames and buffered position, so you can verify playback
- Dual audio track switching, external subtitles (SRT/ASS/SSA/VTT) with
  delay, size, color and position controls
- **Subtitle dialogue list** (CloudStream-style): every line with its
  timestamp, current line highlighted and auto-scrolling, tap a line to
  jump to that dialogue, dialogue search
- Speed 0.25x–4x, aspect ratio, pinch zoom/pan, frame stepping, A-B
  repeat, bookmarks, sleep timer, screenshot, video info
- Gestures: left side brightness bar, right side volume bar (MX/VLC
  style), double-tap seek with side indicator (+10s/+20s cumulative),
  long-press speed boost, customizable
- Picture-in-picture, background audio, resume where you left off,
  screen lock, manual rotate

### Music
- Library by song/album/artist/genre/folder, playlists, favorites,
  queue with Play Next, recently played / most played / recently added
- Equalizer with presets, bass boost, virtualizer, crossfade, gapless,
  speed & pitch control, sleep timer, A-B repeat
- Synced lyrics (.lrc), real tag editing and album-art editing inside
  the file (MP3/FLAC/OGG/M4A, Android 8+)
- Notification/lock-screen controls, home-screen widget, Android Auto

### Online & network
- Direct HTTP/HTTPS/HLS/RTSP/SMB/FTP links and streams, saved network
  locations, SMB/FTP/DLNA folder browsing
- Download from HTTP/HTTPS/FTP/DLNA links with progress and cancel
- Cast to Chromecast/DLNA devices on your Wi-Fi

### App
- English and full Bangla interface, Dark/Light/AMOLED themes with accent
  colors, grid/list views, sorting, folder hiding, PIN app lock
- Backup/restore of settings and playlists, crash log you can share
  yourself (never auto-uploaded)
- No ads, no analytics, no accounts — see [PRIVACY.md](PRIVACY.md)

Screenshots: coming soon.

## Honest limits

- No Android Automotive OS (Android Auto from the phone works).
- Tag/album-art editing needs Android 8+; album art cannot be embedded
  in WAV/WMA.
- SMB files can be played but not downloaded; no network upload/delete.
- YouTube/Facebook page links and DRM content do not play — direct
  media/stream links are required.
- The subtitle dialogue list works for external subtitle files, not
  embedded subtitle tracks.

## Build from source

Pure Java, no Gradle. You need JDK 17+, Android SDK platform 34 and
build-tools 34.0.0.

```bash
export JAVA_HOME=/path/to/jdk
export ANDROID_SDK=/path/to/android-sdk
./libs/fetch-libvlc.sh        # libVLC AAR from Maven Central, SHA-1 checked
./libs/fetch-jaudiotagger.sh  # JAudioTagger jar, SHA-1 checked
./build.sh
```

`build.sh` signs with a keystore you provide via `KEYSTORE`, `KEY_ALIAS`
and `KEYSTORE_PASSWORD_FILE` environment variables. The official release
keystore is private and not in this repository, so a self-built APK will
not install as an update over the official release.

Note: launcher icon PNGs and the logo image are binary assets and are not
in this source snapshot; the vector drawables and layouts are.

## License

VM Player's own source code is published in this repository. Third-party
libraries keep their own licenses — libVLC and JAudioTagger under the GNU
Lesser General Public License, AndroidX under Apache 2.0. Full notices
and license texts are in [`licenses/`](licenses/NOTICE.md), and the same
notices are in the app under Settings → About VM Player.
