# Changelog

## v4.2.9 — 2026-12-28
- Custom subtitle delay: preset lists removed (Built-in
  -5..+5s, Power -2..+2s). Shared panel both engines:
  tap -/+ for 0.1s steps, hold to repeat faster, type a
  value in seconds (2.5, -1.25, 12) or ms (2500ms),
  invalid input keeps previous value, reset (0s),
  unified +/-60s range, persisted, live apply (Power
  overlay + VLC fallback). 5 new strings, 44 languages.
  Logic tests 18/18. Compile x2, dex 0 missing (8969
  types), versionCode 45, APK 50,939,135 bytes,
  SHA-256 0f266f4b70c1e2d05cd732052363a86a8e7c769a63f5c8918362ced811b78ff3.

## v4.2.8 — 2026-12-27
- Power subtitle extraction slow (user log v4.2.7):
  embedded ASS from 2.9GB MKV took 20-49s with duplicate
  restarts (stuck>20s reset) and probe track index -1
  error; overlay late, size/drag dead; memory cache lost
  on restart. Fix: MKV Cues index jump (CueTime absolute,
  cluster-scan fallback), 1MB sequential buffer with
  small far-jump refill, raw path before content fd,
  persistent disk cue cache (uri|size|ordinal, <1s
  reopen), single extraction job, probe -1 = first text
  track. Host synthetic MKV ASS test: cues-index, correct
  timestamps, 83 reads. Compile x2, dex 0 missing (8961
  types), versionCode 44, APK 50,935,039 bytes,
  SHA-256 651aeb57fd33eb74c93c573e26a500641cb0c13481c511c56027c66cc6d0c02f.

## v4.2.7 — 2026-12-27
- Power subtitle size+drag broken again (Auto HEVC->Power):
  own overlay depended on VLC spu enumeration and
  vlcSubFallback was terminal (size change only recreated
  freetype, which does not enlarge on the user's phone;
  VLC-drawn text cannot drag); controls overlay could
  steal hold touch. Fix: container probe at start
  independent of VLC tracks, extract retries (content
  fd/raw path/other text ordinal), retryable fallback,
  stuck-extraction reset, size change always live exact-sp
  preview + re-engage probe (freetype recreate last
  resort), root dispatchTouchEvent drag priority both
  engines, subtitle non-clickable/front, grab pad 28dp.
  Compile x2, dex 0 missing (8960 types), versionCode 43,
  APK 50,930,943 bytes, SHA-256 467d998bdb69ef68482c346f0ab748fc6ad8db3a82be7a02dcb0fbe34a9c58b3.

## v4.2.6 — 2026-12-27
- Auto HEVC straight to Power (user choice): HEVC/x265
  name hint any container pre-routes to Power with toast,
  every tier, no Built-in attempt; no-hint codec probe
  HEVC any container switches to Power; next/prev too.
  Explicit Built-in (own SW decoder) and explicit Power
  unchanged; H.264/AV1/VP9 Built-in unchanged. Routing
  tests 18/18. Compile x2, dex 0 missing (8955 types),
  versionCode 42, APK 50,926,847 bytes,
  SHA-256 c27c55b9a9210f5e68fc68b96d51ea8b3b87621b9a8c06878ca0bf700e7b2be2.

## v4.2.5 — 2026-12-27
- Built-in HEVC one-frame-then-stuck fix (audio+video start,
  one frame, freeze). RGBA blit moved off the playback
  thread to a latest-frame mailbox thread (double-buffered
  copy, output buffer released immediately, latest wins,
  rendered counted on actual post, watchdog escalation
  kept). Native parser removed - direct packets
  pts=sample pts, dts=AV_NOPTS (host Main10 B-frame
  harness: parser 239/240, direct 240/240, monotonic
  presentation pts); blit window cache holds its
  ANativeWindow reference (dangling-pointer geometry-skip
  fixed); meta[4]=queueDepth; diag queueDepth/
  mailboxDropped/blitMs/blitStuckMs. Mailbox host sim
  stuck-lock producer unblocked, normal 24/24 posted.
  Native rebuilt both ABI. Compile x2, dex 0 missing
  (8955 types), versionCode 41, APK 50,926,847 bytes,
  SHA-256 5200080baedd5067e2a9d6d28fbb69bc59162a25619e24ad1baaf73ecdb21fda.

## v4.2.4 — 2026-12-27
- Built-in black screen fix (audio playing, screen black,
  RGBA weak-tier). Alpha forced 255 post-conversion, blit
  WINDOW_FORMAT_RGBX_8888 + geometry cached, holder
  PixelFormat.OPAQUE, frameBuf RGBA-sized, centre-pixel
  diag. Native rebuilt both ABI. Host Main10 RGBA mean
  R124.6 G130.2 B125.7 A255. Compile x2, dex 0 missing
  (8954 types), versionCode 40, APK 50,935,039 bytes,
  SHA-256 09c7136c5747ad2b39de1c708fe611a1954237fad310c574ffeee37db5784bcc.

## v4.2.3 — 2026-12-27
- Built-in HEVC skip-starvation fix (device diag v4.2.2:
  inputs=1213, frames=7, rendered=1, skipped=1206,
  skipNonRef=true, path=software-RGBA-weak-tier).
  AVDISCARD_NONREF discarded ~99% of packets; removed
  entirely (renderer/decoder/native JNI, .so rebuilt both
  ABI, skip_frame always AVDISCARD_NONE, diag
  skipNonRef=false, skipped ~0). Late drop only at render
  queue, latest frame always rendered. Explicit Built-in
  watchdog patience (dialog after 20s no frame / 60s
  buffering no progress); Auto recovery->Power unchanged.
  Weak threads stay 4 (host 4t 77fps vs 6t 70fps,
  288 packets -> 288 frames). Compile x2, dex 0 missing
  (8954 types), versionCode 39, APK 50,935,039 bytes,
  SHA-256 0330c887fff10209140ddda251399b67124e72d36a8239039d3a21d7c4b6874e.

## v4.2.2 — 2026-12-27
- Built-in HEVC GL stall decisive fix (device diag: rendered=8,
  lastFrameAgeMs=15334, inputs starved, skipNonRef=true,
  path=software-GPU-NV12 on SM-A047F). Weak/mid tier (<6GB)
  defaults to proven RGBA blit; GL NV12 only high/flagship.
  Stall >2.5s recovers internally once GL->RGBA preserving
  position (explicit Built-in no dialog first), then Power/
  dialog if still stuck; slow GL swap >1.5s also recovers.
  skipNonRef hard cap 3s on decode thread; weak threads cap 4.
  Diag path+recovery. HevcPerf logic tests 8/8. Compile x2,
  dex 0 missing (8954 types), versionCode 38, APK 50,935,039
  bytes, SHA-256 7afef82b7c97ed9ea156fb20d708bdbf4911a8da638636e2fdc5f5bc813826c5.

## v4.2.1 — 2026-12-27
- Built-in HEVC stuck picture (audio playing) fix: removed
  eglPresentationTimeANDROID fed with media pts (wrong clock
  domain, swap blocked); never drop all frames (render latest
  after 600ms without a frame); skip-nonref capped 3s;
  stuck-picture watchdog 2.5s -> Auto Power / dialog;
  diag lastFrameAgeMs. Compile x2, dex 0 missing,
  versionCode 37, APK 50,935,039 bytes, SHA-256
  123762416f38dff02a5cb1c612f85395c3e7dfe1235f8788c220117448f25c71.

## v4.2.0 — 2026-12-27
- Built-in HEVC performance (user plan: GPU rendering,
  optimized decoder, silently drop late frames). NV12
  output + OpenGL ES YUV->RGB shader replaces CPU RGBA
  swscale + memcpy blit (host Main10 1920x808 bench:
  decode+RGBA 73-75fps, decode+NV12 91fps, decode-only
  112fps); RGBA blit kept as GL-failure fallback.
  Late frames dropped pre-conversion, skip-nonref while
  behind (loop filter kept), watchdog switches only on
  truly low rendered fps sustained.
- Adaptive tiers: threads/buffers/software cap scale
  with cores/RAM; hardware HEVC first in Auto on
  higher-tier (6GB+) Main10-capable chips, weak phones
  keep software/GPU path. Native rebuilt -O3/NEON.
- HevcPerf logic tests 15/15. Compile x2, dex 0 missing
  (8955 types). APK 50,935,039 bytes, SHA-256 188812efba731e7a70b000a6029342c6d1777b211b87ae87f9e196da383db74d.

## v4.1.0 — 2026-12-27
- Fullscreen correct aspect, no stretch: Auto default
  Fit (width=screen width landscape, centred, equal
  top/bottom bars, no side bars), Fill same-ratio crop,
  stretch modes removed, choice persisted both engines,
  display cutout SHORT_EDGES. Aspect tests 5/5.
  Compile x2, dex 0 missing (8951 types). APK 50,926,847
  bytes, SHA-256 fa50994275a13a1793ce7a93646dea04286144c79890223fde49f8ed5c018a54.

## v4.0.9 — 2026-12-27
- Subtitle drag position: hold subtitle text 3 seconds
  (progress border, early release cancels), drag anywhere,
  release saves centre fraction per orientation; re-grab
  in drag mode, tap-outside/Back exits, Reset in subtitle
  panel + Settings. Both engines, no subtitle background,
  exact size kept.
- Update check: cache last good release, manual check
  bypasses cache but respects GitHub rate-limit reset,
  retry-minutes message + Open releases page fallback,
  cached newer release still offered.
- 6 new strings, 44 languages. Logic tests 12/12.
  Compile x2, dex 0 missing (8950 types). APK 50,926,847
  bytes, SHA-256 a2061b62ea8e5cf01a39e443fd216805b587fcde781687a464982b2843e7fa06.

## v4.0.8 — 2026-12-27
- Subtitle background fully removed (user repeated:
  still saw one). Own overlay in both engines + Settings
  preview: background null, padding 0, thin 2dp shadow
  only (was 6dp black halo + 12dp padding reading as a
  box). VLC fallback: freetype-background-opacity=0 +
  background-color=0 + outline 2 + shadow 180 in ALL
  modes incl. plain retry, instance (VlcPrewarm) and
  per-media options. Compile x2, dex 0 missing
  (8931 types). APK 50,914,559 bytes, SHA-256 59f8110eed80597dfb9e791aa715e4eda4ac8b4090d7a345e6325f51e576c759.

## v4.0.7 — 2026-12-27
- Power black screen fix. User: subtitles finally right,
  but Power picture went black. Root cause: v4.0.6 set
  VLC's subtitle SurfaceView GONE when the own-overlay
  engaged; destroying that surface tears down libVLC
  vout on the device (black video, audio/subtitle fine).
  Now subSurface is never GONE — visible, translucent,
  spu off — own subtitle TextView draws above it;
  video surface re-asserted on engage; surface
  lifecycle diag logged. Compile x2, dex 0 missing
  (8931 types). APK 50,914,559 bytes, SHA-256 e7d1b2af5b02121c8cafddd3e50fac35c76f6363aadbb87ed56bc65bcb215476.

## v4.0.6 — 2026-12-27
- Power subtitle overlay trigger fix. Device log v4.0.5
  had no overlay/fallback line at all: adoption ran once
  on first Playing before VLC enumerated/selected the
  subtitle track and never retried; saved-track flag
  burned when audio enumerated first; size change was a
  no-op when neither overlay nor fallback had engaged;
  freetypeFontPx=0 (videoH unknown at media-set time).
  Now: ticker retries adoption every 1s (saved -> VLC
  selection -> default language -> first track after
  grace, saved Off respected), extraction start/source/
  tracks/cues always logged, size change triggers
  extraction, absolute freetype size always set, overlay
  hides VLC subtitle surface, Video info subtitle diag.
- No background behind subtitles (user): pill removed in
  both engines + Settings preview, transparent + shadow;
  VLC fallback background-opacity=0 with outline/shadow.
- Host extraction test via FileChannel fd on HEVC MKV
  dual-audio + dual-subtitle sample PASS. Compile x2,
  dex 0 missing (8930 types). APK 50,914,559 bytes,
  SHA-256 `d7f269dd17050cf7038f825e37916cb024a8cae796f8b5231061c7b35de23db1`.

## v4.0.5 — 2026-12-27
- Power subtitle own overlay: VLC freetype size stayed
  small on the user's phone while Built-in grew. Embedded
  text cues are now extracted from the container (MKV
  S_TEXT/UTF8/ASS/SSA/WebVTT, MP4 tx3g) and drawn by the
  app at the exact sp size, live, no engine restart.
- External files same overlay; delay/colour/position and
  per-video choice kept; embedded dialogue list in Power.
- PGS/VobSub, network streams and extraction failures
  fall back to VLC rendering with diagnostics.
- Parser host tests 19/19. APK 50,914,559 bytes,
  SHA-256 `4e1b18d636cc5fa701b27343447701b6e1bf4ad90553032b60daca1350b60d4a`.

## v4.0.4 — 2026-12-27
- Subtitle size still small at 26; device diag showed
  subSize=18 reaching Power start. Single source of truth
  (SubSize), synchronous commit + read-back + selection
  diag, explicit in-player size list in both engines.
- Stronger mapping 14->16, 18->12, 22->9, 26->7, 32->6,
  40->5 (freetype-rel-fontsize) plus absolute
  freetype-fontsize pixels by frame height; size change
  recreates the LibVLC instance (media restart kept the
  old freetype config).
- Power guard: watchdog/error before first Playing retries
  once with plain LibVLC options; vlc init/media/playing
  diag notes. Mapping tests 31/31.

## v4.0.3 — 2026-12-27
- Subtitle size urgent fix: Power engine used VLC
  --sub-text-scale, ignored for embedded subtitles (40
  stayed tiny). Now freetype-rel-fontsize mapped
  14->19, 18->16, 22->13, 26->11, 32->9, 40->7
  (smaller = bigger), LibVLC + media options, diag note
  in problem log, Settings preview at actual size.
  Built-in 40sp live unchanged.

## v4.0.2 — 2026-12-27
- HEVC render root-cause fix: decoded frames were all dropped
  because output buffer mode was never set (0 vs Surface 1).
  Rendered/blit counters in diagnostics; blit failure fails
  fast to Power; error dialog carries HEVC diag; prepare
  timeout distinguishes decoded-but-not-rendered. Main10
  accepted, 10-bit converted to RGBA, larger keyframe input
  buffers. Unsupported AC3/EAC3/DTS audio keeps HEVC video in
  Built-in (supported track or silent + notice).
- Per-video audio/subtitle track choice persists across app
  restarts and engines (language/label/ordinal matching,
  size/duration identity guard, subtitle Off remembered).
- Subtitle black-screen and size fixes in both engines;
  sizes to 40sp, live in Built-in, VLC sub-text-scale in
  Power with in-player size option.

## v4.0.1 — 2026-12-27
- HEVC prepare-timeout hotfix. On the user's phone v4.0
  Built-in HEVC never reached first frame (8s prepare
  watchdog, then Power fallback). Native decoder now feeds
  samples through the FFmpeg HEVC parser, retains packets
  across send-EAGAIN instead of dropping them, queues decoded
  frames (bounded), uses frame threading only (max 4) and a
  microsecond packet timebase. Java side normalises extradata
  (Annex B or raw hvcC) and length-prefixed samples to Annex B,
  and uses larger decoder buffer pools. The MediaCodec
  selector reports no HEVC decoder (unless Hardware is chosen
  explicitly in Settings) so the own software renderer is
  always the one selected for HEVC. Fail-fast: HEVC prepare
  watchdog 4s, no-frame watchdog 3.5s on the software path,
  then Auto switches to Power - never a stuck spinner.
  Diagnostics (native lib load state/error, format, csd size,
  input/frame/skip/error counters) in Video info and in
  Report-a-problem log notes.

## v4.0 — 2026-12-27
- Own HEVC software decoder in Built-in engine: FFmpeg 6.1.2
  HEVC decoder + swscale (LGPL-2.1-or-later config, no GPL/
  nonfree), static-linked into libvmhevc.so per ABI
  (arm64 1.7 MB, armv7 1.4 MB), built by libs/build-hevc.sh
  with NDK r26. Media3 DecoderVideoRenderer + SimpleDecoder,
  RGBA frames blitted to Surface, frame threading (2-6
  threads), loop filter/IDCT never skipped (no breakup), late
  frames dropped by renderer, colorspace-aware conversion
  (BT.601/709/2020, limited/full range), corrupt packets
  skipped instead of erroring out. Claims HEVC up to 1440p;
  above that hardware/Power. Auto no longer pre-routes HEVC
  to Power when the decoder loads; Power remains fallback on
  error/no-frame/heavy dropping. Explicit Hardware decoder
  setting still wins.
- Sound boost smoothing: VolumeBoost.Limiter (DC removal,
  linked soft-knee peak limiting, attack/release envelope),
  tanh soft-clip knee moved to 0.88; 200% stays +12 dB.
- Documents: DocLibrary scan (MediaStore.Files), Documents
  tab + activity (search/sort/filter/recent/tick multi-select/
  delete/rename/share/SAF open), PdfViewerActivity
  (PdfRenderer, swipe/zoom/jump/thumbnails/night/resume/
  bookmarks/share/print, password PDFs honest message),
  HtmlViewerActivity (WebView, zoom/find/dark/links, JS off
  by default), TextViewerActivity (encoding-aware incl.
  Bangla UTF-8, font size/night/find/resume). Open-with
  intent filters for PDF/HTML/text. No image viewer.
- 68 new strings in all 44 languages (l10n 759 lines).
- Compile x2, dex audit 0 missing, versionCode 25,
  size 50,873,599 bytes, SHA-256 9276a87b71063c13aa209a0ab13f480c9db7b7d63770a54e932ed7286ebd9d17.

## v3.6.3 — 2026-12-27
- UI correction (user screenshots): removed the top-right
  audio-track button + count badge added in v3.6.2 from both
  players (it duplicated the bottom-row audio control; bottom
  dual-audio Hindi/English switching verified intact in both
  engines).
- Removed centre "VM Player" text overlay: the audioArt label
  could stay over playing video in Power when the vout size
  callback arrived after the audio-only check. Overlay removed
  from both players; logo remains in menus/About only.
- Compile x2, dex audit 0 missing, versionCode 24.

## v3.6.2 — 2026-12-27
- HEVC hotfix: HEVC/H.265 MKV would not play in Built-in on the
  user's phone (routing never saw the real filename's HEVC hint;
  no watchdog for audio-without-picture). Auto now pre-routes
  HEVC outside MP4-family containers to Power (filename hint or
  cached MediaExtractor codec probe), tries HEVC MP4 in Built-in
  when a decoder exists, and a 6s no-frame watchdog auto-switches
  once carrying position/tracks/speed/boost. Explicit Built-in
  still respected. H.264/AV1/VP9 unchanged.
- Fast Power switch: background libVLC pre-warm (library open /
  Auto Built-in playback, lock-serialised, expiring), synchronous
  take-over in Power, local file-caching=300, resume as
  :start-time, immediate switching indicator, switch time logged.
- HEVC thumbnail frame fallback + styled placeholder.
- Top-right audio-track button with count badge in both players
  (dual-audio discoverability, user screenshot); track labels
  fall back to metadata label / Audio N.
- 1 new string in all 44 languages (l10n 691 lines).

## v3.6.1 — 2026-12-27
- Sound boost hotfix: 200% sounded like 100% on device. Root
  cause was the session LoudnessEnhancer + DynamicsProcessing
  limiter route (device can ignore/attenuate session effects;
  limiter squashed the rest; +6 dB too subtle). Built-in engine
  now gains PCM inside the Media3 audio sink (BoostGainProcessor:
  150% = +6 dB, 200% = +12 dB, per-sample ramp, soft clipping,
  exact passthrough at 100%); tunneling stays off while boosted.
  Music: limiter removed, stronger LoudnessEnhancer curve.
  Power: libVLC volume re-asserted after playback settles.

## v3.6 — 2026-12-27
- Sound boost: volume 0-200%. System volume to 100%, software
  gain above it (150% = +3.52 dB, 200% = +6.02 dB) with a limiter
  and a gentle ramp. Side volume bar: white tick at 100%, orange
  boost zone, real percent. Gesture + hardware keys in both video
  engines (Built-in LoudnessEnhancer/limiter on the audio session,
  Power libVLC setVolume 100-200) and music; level carries across
  engine switch, PiP and background. Settings cap 200/150/off;
  one-time distortion note past 100%.
- Selection tick marks: accent check badge on selected items,
  empty ring on unselected, in video/music list+grid, folder and
  downloads. Folder and Downloads gained multi-select with
  select-all and batch delete.
- 6 new strings translated in all 44 languages.

## v3.5 — 2026-12-27
- File management: delete your own videos and songs from inside
  the app. Long-press starts multi-select (select all, count bar),
  delete from the long-press menu, both video players' More panel
  and music now-playing, with a confirm dialog showing name/count/
  total size. Other apps' files ask Android's system consent
  (Android 11+); deleting the playing song advances to the next.
  Playlists/favorites/history are cleaned up. Online items can
  only be removed from history, with a clear message.
- Open folders: browse storage folders and subfolders with a
  breadcrumb, mixed video+music with All/Videos/Songs filters and
  sort, Downloads/VM Player quick entry, "Open folder" from any
  file, and a SAF folder grant (persisted) for folders the library
  cannot see.
- Rename files from the long-press menu, player More and
  Downloads. The extension stays locked so files keep working;
  empty/invalid/duplicate names are blocked; Android may ask
  consent for other apps' files.
- 37 new UI strings translated in all 44 languages.
- Honest limit: some SD-card/protected files may refuse delete or
  rename; the app reports that instead of pretending success.

## v3.4.1 — 2026-12-27
- Removed the small black rectangle above the seekbar in every
  video: it was the empty subtitle view's background. The subtitle
  pill now hides completely when there is no cue text.
- Fixed a crash when opening Video info: ExoPlayer state was read
  from a background thread (IllegalStateException). All player
  state is now captured on the main thread; missing values show as
  unavailable instead of crashing.
- New dialog UI everywhere: rounded theme surface, accent icon
  header with close button, card option rows with check circle,
  pill buttons, styled inputs and sliders. Replaces the plain gray
  default dialogs in all 12 themes. Color-picker labels are now
  translated in Bangla mode too.

## v3.4 — 2026-12-27
- Customization update: 44 languages (English, Bangla + 42 new,
  searchable picker with native names, RTL for Arabic/Urdu/Persian/
  Hebrew; translations are best-effort), 12 selectable UI themes
  with preview cards (Midnight, AMOLED Black, Neon Ring, Ocean,
  Sunset, Forest, Royal Purple, Crimson, Golden, Sakura Pink, Ice
  Light, Paper Light; old Dark/Light/AMOLED choices migrate), and
  120 accent colors in 10 groups plus a custom color picker
  (HSV sliders + hex input). Accent is independent of theme; text
  on the accent auto-switches black/white for readability.

## v3.3.1 — 2026-12-27
- Hotfix: v3.3 crashed on every video start
  (NoClassDefFoundError: androidx/collection/CircularIntArray).
  The bundled annotation/collection jars were Kotlin-multiplatform
  metadata jars containing no classes. Now the exact versions
  Media3 1.4.1 requires (annotation 1.3.0, collection 1.2.0) plus
  the missing lifecycle transitive dependencies are included, and
  the build itself audits the dex for missing classes.
- Defensive fallback: if the Built-in engine fails to initialise,
  the app switches to the Power (VLC) engine with a notice instead
  of crashing.

## v3.3 — 2026-12-27
- Built-in player big upgrade for lag-free 4K: the engine internals
  are now AndroidX Media3 ExoPlayer with hardware-decoder-first
  selection (vendor decoder preferred, software only as last
  resort), direct SurfaceView rendering, async MediaCodec queueing,
  buffer tuning for local files vs network streams, fast keyframe
  seek, HDR window mode and frame-rate matching where the phone
  supports them.
- New Settings: 4K performance mode (Auto/On/Off, Auto default —
  reduces UI work on 1440p/4K/high-bitrate video) and an
  experimental Tunneling toggle (off by default).
- Video info now shows codec, FPS, bitrate, HDR, the actual decoder
  (hardware or software, with name), dropped frames and buffered
  position.
- Smarter Auto fallback: if the chip has no hardware decoder for a
  4K video, or high-res video is software-decoding, or frames drop
  heavily for a sustained stretch, Auto switches to the Power (VLC)
  engine once, keeping position/speed/subtitles, with a notice.
  Honest limit: lag-free 4K depends on the phone chipset's hardware
  codec; software-decoding 4K on a weak phone will lag in any app.
- All previous features preserved: dual audio, subtitle dialogue
  list, PiP, gestures, A-B repeat, bookmarks, background audio,
  in-app updates. APK grows to ~47 MB (ExoPlayer).

## v3.2 — 2026-12-26
- Built-in player is now the default. In Auto mode, if Built-in hits a
  problem (file will not play, unsupported codec such as silent
  AC3/DTS audio, frozen playback, long buffering), the app switches
  to the Power (VLC) engine by itself, once per video, keeping
  position, pause state, speed and subtitles. Formats the Built-in
  player cannot handle (AVI/FLV/WMV/TS and similar, SMB/FTP/RTSP
  links) go straight to Power. Explicit Power/Built-in choices in
  Settings are respected.
- Double-tap seek indicator moved to the sides, MX Player/VLC style:
  left side shows rewind -10s, right side forward +10s, accumulating
  on repeated taps (+20s, +30s). No more centre text.

## v3.1 — 2026-12-26
- In-app update check: Settings / About → Check for updates asks GitHub
  for the latest release; when a newer version exists it shows the
  release notes and size, downloads the APK with progress and cancel,
  verifies it (size, SHA-256 when provided, package, higher version,
  same signing certificate) and opens the system installer.
- Optional automatic check (Settings toggle, on by default): at most
  once a day on app start, silent unless a new version is found.
- Note: v3.0 users install v3.1 once manually; in-app updates work
  from v3.1 onward.

## v3.0 — 2026-12-26
- Fixed crashes when switching the video engine while a video is playing
  (Power ↔ Built-in from the in-player Video engine menu, both ways).
  Position, paused state, speed, external subtitle file and subtitle
  delay now carry across the switch.
- Subtitle dialogue list (CloudStream-style) for external subtitle files
  (SRT/ASS/SSA/VTT): all lines with timestamps, current line highlighted
  with auto-scroll, tap a line to seek to that dialogue, dialogue search.

## v2.9
- Brightness/volume gesture indicators moved to MX Player/VLC-style side
  vertical bars (left = brightness, right = volume); center text pill
  removed. Hardware volume keys show the in-app bar.

## v2.8
- Renamed from ZenPlay to **VM Player** (Video Music Player) with a new
  neon-ring logo and launcher icon everywhere user-visible. Same package
  and signing key, so it installs as an update keeping all data.
  Downloads now go to `Download/VM Player`.

## v2.7
- Album-art editing inside audio files (MP3/FLAC/OGG/M4A, Android 8+):
  set/change/remove cover art with verification before replacing.
- Network download from HTTP/HTTPS/FTP/DLNA links with progress, cancel,
  queue and a Downloads screen. SMB download is not supported.

## v2.6
- More menus open as right side panels with an icon per option; full
  language purity (English mode all English, Bangla mode all Bangla);
  modern grouped-card Settings.

## v2.5
- Bottom player controls: previous/next on the left; speed, audio,
  subtitles, rotate and more on the right.

## v2.4
- Fixed Picture-in-Picture returning at small size; manual rotate button;
  long-press tooltips naming each icon button.

## v2.3
- Fixed pause → play instantly re-pausing (audio focus reuse); clean
  icon buttons everywhere; home section chips removed.

## v2.2
- Fixed local videos not playing in the Power engine (scoped storage:
  media is now handed over via content file descriptor); crash fixes,
  Power safe mode, Report a problem; clean organized UI, English default
  with full Bangla switch.

## v2.1
- SMB/FTP/DLNA network folder browsing; Power background-audio
  notification controls; real audio tag editing; custom gestures;
  A-B repeat; home-screen widget; Android Auto queue; About/license
  screen; crash log; history export.

## v2.0
- Power engine (libVLC): software decoding and broad format/codec support
  (AVI/FLV/WMA/AC3/DTS…), Auto/Power/Built-in engine choice with fallback,
  audio/subtitle sync delay, decoder/audio-output selection,
  SMB/FTP/RTSP links, Chromecast/DLNA cast, Android Auto, crossfade.
  APK grew to ~43 MB because of the native engine.

## v1.1
- Playlists, favorites, continue/recent/most-played, folder/album/artist/
  genre browsing, grid/list, sorting, hidden folders; speed 0.25x–4x,
  aspect ratio, pinch zoom, frame step, sleep timer, screenshot,
  ASS/SSA/VTT subtitles with delay/style, bookmarks; equalizer, bass
  boost, virtualizer, synced lyrics, queue, gapless, speed/pitch;
  Dark/Light/AMOLED themes, PIN app lock, backup/restore.

## v1.0
- First release: video with dual-audio switching, external SRT subtitles,
  gestures, speed, lock, PiP, background audio, resume; music with
  notification controls, shuffle/repeat; online direct media/HLS links.
