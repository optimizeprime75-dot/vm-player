# VM Player — Video Music Player

একটাই app-এ ফোনের ভিডিও, গান আর অনলাইন link/stream চালানোর player।
Short name **VM Player**, full name **Video Music Player** (আগের নাম
ZenPlay, v2.8 থেকে বদলানো)। **Version 4.2.9** — সবচেয়ে বড় update: Built-in player-এর নিজস্ব
HEVC software decoder (FFmpeg) — ফোনের chip HEVC না পারলেও
Black Panther-এর মতো HEVC MKV এখন Built-in-এই smooth চলবে,
ছবি ফাটবে না; sound boost smooth (জীর জীর কম); নতুন
Documents tab — PDF, HTML আর text file পড়া যাবে। সঙ্গে
v3.6.2-র HEVC Power routing + fast switch, v3.6.1-র sound boost
আর v3.5-র delete, folder
খোলা আর rename। সঙ্গে v3.4.1-র dialog UI, v3.4-র
customization (44টা ভাষা, 12টা UI theme, 120টা accent color +
নিজের custom color) আর v3.3-র Built-in
4K upgrade (Media3 ExoPlayer) আগের মতোই আছে। আগের সব feature একই আছে,
আগের version-এর উপরেই update হবে, data/settings/playlist থাকবে।
কোনো জোর করে বিজ্ঞাপন নেই, offline friendly।

## Install / Update করার নিয়ম

1. `VMPlayer.apk` ফাইলটা ফোনে নিন (WhatsApp/Telegram/USB — যেভাবে সুবিধা)।
2. ফাইলটায় tap করুন। Android যদি বলে "অজানা app install করা যাবে না",
   তাহলে **Settings → ওই app-কে (যেমন Files/Chrome) "Allow" করুন**, তারপর আবার install করুন।
3. Play Protect সতর্কতা দিলে **"Install anyway / তবুও install করুন"** চাপুন —
   এটা নিজেদের বানানো app, Play Store-এ নেই বলেই এই সতর্কতা আসে।
4. **আগের version থেকে update:** একই key দিয়ে sign করা, তাই আগেরটার উপরেই install হবে
   এবং settings/playlist/পছন্দ সব থেকে যাবে। Uninstall করার দরকার নেই।
   তবে এবার APK অনেক বড় (নিচে কারণ বলা আছে) — download/install-এ একটু সময় লাগতে পারে।
5. App খুললে ভিডিও/গানের **permission** চাইবে — "Allow" করুন। Permission শুধু
   list দেখার জন্য, কোনো ফাইল কোথাও পাঠানো হয় না।

## v4.2.9-তে যা বদলালো (custom subtitle delay)

- **Preset delay বাদ:** আগে Built-in-এ −5s..+5s আর Power-এ
  −2s..+2s preset ছিল। এখন দুই engine-এই একই custom panel:
  বর্তমান মান বড় করে (`+1.35s`), **− / +** চাপলে 0.1s করে
  বদল, ধরে রাখলে দ্রুত; যত খুশি বাড়ানো-কমানো যাবে
  (±60s পর্যন্ত, দুই engine-এ একই range — engine বদলালে
  delay কাটবে না)।
- **লিখে মান দেওয়া:** সেকেন্ডে লিখলেই সরাসরি বসবে
  (যেমন `2.5`, `-1.25`, বড় মান `12`), `2500ms`-ও চলবে।
  ভুল লিখলে আগের মানই থাকবে। Reset (0s) button আছে।
- Delay মনে থাকে (app বন্ধ করে খুললেও), সঙ্গে সঙ্গে live
  বসে দুই engine-এই (Power overlay + VLC fallback-সহ)।
  Subtitle background নেই, size/drag, Auto HEVC Power,
  fullscreen ঠিক aspect — সব আগের মতোই।

## v4.2.8-তে যা ঠিক হলো (Power subtitle extraction fast + cache)

- **Subtitle সঙ্গে সঙ্গে বড়:** 2.9GB MKV থেকে embedded
  ASS subtitle বের করতে 20-49 সেকেন্ড লাগছিল (ছোট
  ছোট read), ততক্ষণ VLC-র ছোট লেখা থাকত, size/drag
  কাজ করত না। এখন MKV Cues index দিয়ে সরাসরি
  subtitle block-এ jump, বড় buffered sequential scan,
  raw path আগে (FUSE bypass) — extraction অনেক দ্রুত।
- **Persistent cache:** একবার বের করা subtitle disk-এ
  cache থাকে, app বন্ধ করে আবার খুললেও 1 সেকেন্ডের
  মধ্যে বড় overlay বসবে।
- **একটাই extraction job:** size বদলালে বা দেরি হলে
  duplicate extraction আর শুরু হবে না; probe track
  index -1 bug ঠিক। Background নেই, fullscreen ঠিক
  aspect, Auto HEVC Power — সব একই।

## v4.2.7-তে যা ঠিক হলো (Power subtitle size + drag)

- **Power-এ subtitle আবার বড় + নাড়ানো যাবে:** Auto HEVC
  Power-এ যাওয়ার পর subtitle ছোট থেকে যাচ্ছিল, size
  বাছলেও বড় হচ্ছিল না, 3 সেকেন্ড ধরে drag-ও হচ্ছিল না
  — কারণ আমাদের নিজের overlay চালু হওয়া নির্ভর করত VLC
  track চেনার ওপর, আর একবার fallback হলে সেটাই স্থায়ী
  হয়ে যেত (VLC-র ছোট লেখা, size/drag কোনোটাই কাজ করে
  না)। এখন player নিজে container probe করে embedded
  subtitle বের করে overlay চালু করে (VLC-র অপেক্ষা
  নয়), content fd/raw path আর অন্য text track-ও চেষ্টা
  হয়, fallback হলেও আবার চেষ্টা চলে, আটকে থাকা
  extraction reset হয়।
- **Size সঙ্গে সঙ্গে live:** 14-40 যেটাই বাছুন, লেখা
  তখনই সেই size-এ বড় হয়ে preview দেখাবে; overlay
  চালু না থাকলে size বদলানোই আবার চালু করার চেষ্টা
  trigger করবে।
- **Drag touch priority:** subtitle 3 সেকেন্ড চেপে
  ধরলে controls overlay আর touch চুরি করতে পারবে না
  (root-এ সবার আগে ধরা হয়, দুই engine-এই), ধরার
  জায়গা বড় করা হয়েছে। Background আগের মতোই নেই,
  fullscreen ঠিক aspect, Auto HEVC Power — সব একই।

## v4.2.6-তে যা বদলালো (Auto HEVC সরাসরি Power)

- **HEVC দেখলেই Power engine:** Auto mode-এ যেকোনো HEVC
  video (নামে HEVC/x265 থাকুক বা ভেতরের codec probe-এ
  ধরা পড়ুক, MKV/MP4 যেকোনো container, সব ফোনেই)
  সরাসরি Power (VLC) engine-এ খুলবে, toast-এ জানিয়েও
  দেবে — Built-in-এ চেষ্টা করে ছবি আটকে movie নষ্ট
  হবে না। Power-এ HEVC smooth চলে, subtitle বড় +
  background ছাড়া + drag, fullscreen ঠিক aspect —
  সব আগের মতোই।
- **Built-in চাইলে নিজে বাছুন:** Settings-এ engine
  Built-in বেছে নিলে (বা player-এর Video engine menu
  থেকে) Built-in-এর নিজস্ব HEVC software decoder আগের
  মতোই চলবে। H.264/AV1/VP9 আগের মতোই Built-in-এ।

## v4.2.5-তে যা ঠিক হলো (এক frame এসে আটকে যাওয়া)

- Built-in HEVC-তে অডিও+ভিডিও শুরু হয়ে একটা frame এসে
  ছবি আটকে যাওয়ার fix: RGBA blit এখন আলাদা mailbox
  thread-এ হয়। Surface lock আটকালেও playback/decode/
  অডিও আটকাবে না, output buffer সঙ্গে সঙ্গে ছাড়া পাবে,
  সর্বশেষ frame-টাই দেখানো হবে (মাঝের frame জমে lag
  হবে না)। ছবি সত্যিই আটকে থাকলে Auto আগের মতোই
  Power-এ যাবে।
- Native decoder থেকে parser সরানো: sample সরাসরি packet
  হিসেবে যায়, timestamp হুবহু থাকে (host test: 240/240
  frame, ঠিক presentation order)।
- Blit window-র reference ঠিকমতো ধরা থাকে (আগে dangling
  pointer ছিল, geometry বসা বাদ পড়তে পারত)।
- Video info diag-তে এখন queueDepth, mailboxDropped,
  blitMs আর blitStuckMs-ও থাকবে।

## v4.2.4-তে যা ঠিক হলো (Built-in কালো screen)

- Built-in HEVC-তে অডিও চললেও screen কালো থাকার
  সম্ভাব্য কারণ সরানো: RGBA frame-এর alpha এখন জোর করে
  opaque (255), surface format RGBX (compositor alpha
  blend করে কালো করতে পারবে না), holder format OPAQUE,
  আর buffer geometry প্রতি frame-এ বদলানো বন্ধ (শুধু
  size বদলালে)। Frame buffer শুরু থেকেই RGBA আকারের।
- Video info diag-তে এখন centre pixel-এর রঙও থাকবে,
  আবার কালো হলে log-এই বোঝা যাবে frame কালো নাকি
  surface কালো।

## v4.2.3-তে যা ঠিক হলো (HEVC skip starvation)

- Built-in HEVC-তে ছবি আটকে "buffering too long" dialog
  আসার আসল কারণ: decoder-এর ভেতরে non-reference frame
  skip চালু হলে এই stream-এর প্রায় সব packet-ই বাদ
  পড়ে যাচ্ছিল (device diag: inputs=1213, frames=7,
  skipped=1206, rendered=1)। Skip পুরোপুরি সরানো
  হয়েছে — Java, native দুই জায়গা থেকেই; এখন প্রতিটা
  packet decode হবে, diag-তে skipped প্রায় 0 থাকবে,
  skipNonRef সবসময় false।
- দেরি frame শুধু render queue-তেই ফেলা হবে, সর্বশেষ
  frame সবসময় দেখানো হবে — ছবি আটকে থাকবে না, কম
  fps হলেও চলবে।
- Explicit Built-in বেছে নিলে watchdog তাড়াতাড়ি dialog
  দেখাবে না: কম fps-এও চেষ্টা চালিয়ে যাবে, dialog
  শুধু 20 সেকেন্ড একটাও frame না এলে / 60 সেকেন্ড
  buffering-এ frame progress না হলে। Auto আগের মতোই
  recover করে Power-এ যাবে।
- Weak tier thread 4-ই থাকল: host bench-এ (1920x808
  Main10, decode+RGBA) 4 thread 77fps, 6 thread 70fps;
  288 packet থেকে 288 frame-ই পাওয়া গেছে skip ছাড়া।

## v4.2.2-তে যা ঠিক হলো (HEVC ছবি আটকানো, এবার decisive)

- দুর্বল/mid ফোনে (6GB-র কম RAM, A04s শ্রেণি) GL
  rendering ~8 frame পরেই চিরদিনের জন্য আটকে যেত —
  ছবি freeze, অডিও চলত। এখন ওই ফোনে Built-in HEVC
  সরাসরি proven RGBA পথে চলবে; GL শুধু বড় chip-এ।
- ছবি 2.5 সেকেন্ড আটকালে আগে নিজে render path বদলে
  recover করবে (position ঠিক রেখে), dialog/Power পরে।
- skipNonRef সর্বোচ্চ 3 সেকেন্ড, ছবি starve হবে না।

## v4.2.1-তে যা ঠিক হলো (ভিডিও আটকে থাকা)

- Built-in HEVC-তে ভিডিও আটকে থেকে অডিও চলার সমস্যা
  ঠিক: GL renderer ভুল clock-এ frame-এর সময় দিচ্ছিল,
  তাই ছবি আটকে যেত। এখন frame সঙ্গে সঙ্গে screen-এ যাবে।
- দেরি frame ফেলতে গিয়ে সব frame আর ফেলা হবে না;
  ছবি 2.5 সেকেন্ড আটকে থাকলে Auto নিজে Power-এ যাবে,
  movie আটকাবে না।

## v4.2.0-তে যা এলো (Built-in HEVC smooth)

- **GPU rendering:** Built-in HEVC এখন CPU দিয়ে RGBA
  বানিয়ে copy করে না; decoder NV12 দেয়, GPU shader
  রঙ বদলায় — VLC-র মতোই সরাসরি screen-এ। দুর্বল
  ফোনে আগের buffering কমার কথা।
- **দেরি frame চুপচাপ ফেলা:** পিছিয়ে পড়লে পুরোনো
  frame conversion-এর আগেই বাদ, দরকারে non-reference
  frame skip — ছবি ফাটবে না (loop filter চালুই থাকে),
  buffering দেখিয়ে আটকাবে না।
- **সব chip-এর জন্য adaptive:** শুধু A04s নয় — cores/
  RAM অনুযায়ী thread/buffer বাড়ে; বড় chip-এ (6GB+,
  Main10 hardware decoder থাকলে) Auto আগে hardware
  HEVC চেষ্টা করবে, দুর্বল ফোনে software/GPU পথই থাকবে।
- Video info-তে HEVC path, tier, threads, rendered fps
  আর late-dropped সংখ্যা দেখা যাবে।
- সৎ কথা: 1080p 10-bit HEVC software decode দুর্বল
  chip-এ এখনো ভারী; fps সত্যিই কম থাকলে Auto আগের
  মতোই Power-এ যাবে যাতে movie আটকায় না।

## v4.1.0-তে যা ঠিক হলো (full screen, stretch ছাড়া)

- **Video ঠিক থাকবে, stretch হবে না:** aspect ratio
  সবসময় আসলটাই থাকবে। Landscape-এ video-র width
  screen-এর width-এর সমান, মাঝখানে centered, শুধু
  ওপরে-নিচে ছোট সমান কালো bar — বামে/ডানে কোনো
  কালো bar নয়, একদিকে সরে থাকাও নয়।
- **Cutout পর্যন্ত full screen:** camera-র দিকের কালো
  bar সরাতে player এখন display cutout এলাকা পর্যন্ত
  আঁকে।
- **Aspect mode:** Auto (default, আসল অনুপাত) /
  Fit (পুরো ছবি) / Fill (আসল অনুপাতেই হালকা crop
  করে screen ভরাট)। Stretch/16:9/4:3 সরানো হয়েছে,
  কারণ ওগুলো ছবি টেনে বিকৃত করত। বাছাই মনে থাকে,
  দুই engine-এই একই। Pinch zoom আগের মতোই।

## v4.0.9-তে যা এলো (subtitle টেনে সরানো + update check ঠিক)

- **Subtitle নিজের জায়গায় বসান:** player-এ subtitle
  লেখাটা **3 সেকেন্ড চেপে ধরে রাখলে** (border-এ progress
  দেখা যাবে, আগে ছেড়ে দিলে বাতিল) drag mode চালু হবে —
  তারপর লেখাটা টেনে screen-এর যেকোনো জায়গায় বসানো
  যাবে। ছেড়ে দিলে জায়গাটা save হয়ে থাকবে, app বন্ধ
  করে আবার খুললেও, engine বদলালেও একই জায়গায় থাকবে
  (portrait/landscape আলাদা করে মনে রাখে)। বাইরে tap
  বা Back চাপলে drag mode বন্ধ। আগের জায়গায় ফেরাতে
  subtitle panel বা Settings থেকে **Reset subtitle
  position**। Subtitle-এর পেছনে background আগের মতোই
  নেই (border শুধু ধরে রাখা/drag-এর সময়), size বড়ই
  থাকবে, Power ছবি কালো হবে না।
- **Update check-এ "Too many checks" কমবে:** GitHub
  বিনা login-এ ঘণ্টায় সীমিত check দেয়। এখন শেষ ভালো
  উত্তর cache থাকে, সীমা শেষ হলে কত মিনিট পরে আবার
  চেষ্টা করা যাবে তা দেখায়, আর সরাসরি releases page
  খোলার button থাকে। নিজে check করলে সবসময় নতুন
  উত্তর আনার চেষ্টা হয়, তবে GitHub-এর সীমা মানা হয়।

## v4.0.8-তে যা ঠিক হলো (subtitle background পুরোপুরি নেই)

- **Subtitle-এর পেছনে কোনো background থাকবে না — এবার
  সব পথেই:** v4.0.6-এ কালো pill সরলেও লেখার চারপাশে
  6dp কালো shadow halo আর padding ছিল, যেটা background-এর
  মতোই দেখাত। এখন দুই engine-এর overlay আর Settings
  preview-তে background একদম null, padding শূন্য, শুধু
  হালকা পাতলা shadow — কোনো বাক্স/আভা নেই।
- **VLC fallback-এর plain retry-তেও background নেই:**
  আগে plain mode-এ VLC-র default background box আসত।
  এখন instance আর media — দুই জায়গাতেই সব mode-এ
  `freetype-background-opacity=0`, পাতলা outline/shadow।
- Subtitle আগের মতোই বড় (26/32/40 live), Power ছবি
  কালো হবে না।

## v4.0.7-তে যা ঠিক হলো (Power black screen fix)

- **Power engine-এ ছবি কালো হবে না:** v4.0.6-এ subtitle
  ঠিক হলেও overlay চালু হওয়ার সময় VLC-র subtitle
  surface লুকিয়ে ফেলা (GONE) হচ্ছিল; ওই surface ধ্বংস
  হলেই এই ফোনে video rendering ভেঙে ছবি কালো হয়ে
  যেত, শব্দ আর subtitle চলত। এখন surface সবসময়
  VISIBLE + transparent থাকে (VLC subtitle off, আঁকে
  না), আমাদের বড় subtitle তার ওপরে আঁকা হয়।
  Subtitle বড় + background ছাড়াই থাকবে, ছবিও থাকবে।
- Problem log-এ surface lifecycle লেখা থাকবে।

## v4.0.6-তে যা ঠিক হলো (Power subtitle overlay সত্যিই চালু + background নেই)

- **Overlay এখন নিজে নিজেই চালু হবে:** v4.0.5-এ overlay
  শুধু প্রথম Playing মুহূর্তে একবার চেষ্টা করত; তখন VLC
  subtitle track তৈরি না থাকায় extraction শুরুই হতো না
  (device log-এ কোনো overlay line ছিল না), ছোট VLC
  subtitle-ই থেকে যেত। এখন প্রতি সেকেন্ডে আবার চেষ্টা
  হয় যতক্ষণ না overlay/fallback ঠিক হয় — saved choice,
  VLC-র বাছাই, default ভাষা, শেষে প্রথম track।
  Size বদলালেও extraction trigger হয়।
- **Subtitle-এর পেছনে কোনো background নেই:** কালো pill
  সরানো হয়েছে দুই engine-এই; শুধু shadow/outline দিয়ে
  পড়া যাবে। VLC fallback-এও background transparent।
- Video info-তে subtitle অবস্থা দেখা যাবে (overlay /
  VLC fallback + কারণ + cue সংখ্যা + size), problem log-এ
  extraction-এর প্রতিটা ধাপ লেখা থাকবে।

## v4.0.5-তে যা ঠিক হলো (Power subtitle নিজেদের overlay)

- **Power engine-এ subtitle এখন app নিজে আঁকে:**
  VLC-র freetype size এই ফোনে কাজ করছিল না বলে
  Built-in-এ বড় হলেও Power-এ ছোটই থাকত। এখন
  embedded text subtitle (MKV S_TEXT/UTF8, ASS/SSA,
  WebVTT; MP4 tx3g) ফাইল থেকে বের করে Built-in-এর
  একই pill overlay-তে আঁকা হয় — 26 মানে 26sp,
  40 মানে 40sp, size বদলালে সঙ্গে সঙ্গে live বদলায়,
  engine restart লাগে না।
- External subtitle file-ও একই overlay-তে চলে;
  delay, রঙ, অবস্থান, per-video পছন্দ আগের মতোই।
  Embedded subtitle-এর dialogue list-ও এখন Power-এ
  পাওয়া যাবে।
- Image subtitle (PGS/VobSub) বা বের করা না গেলে
  VLC-র নিজের rendering-ই fallback — subtitle
  চুপচাপ হারাবে না, diag log-এ কারণ থাকবে।

## v4.0.4-তে যা ঠিক হলো (subtitle size সত্যিই বড় + Power guard)

- **26 বাছলে 26-ই থাকবে:** subtitle size-এর একটাই
  source of truth (`SubSize`), Settings আর দুই player-এর
  panel একই জায়গায় synchronous save করে, selection-এর
  diag log-এ read-back দেখা যায়। In-player size এখন
  cycle নয়, সরাসরি তালিকা থেকে বাছা যায়।
- **আরো বড় mapping:** 14→16, 18→12, 22→9, 26→7, 32→6,
  40→5 (freetype-rel-fontsize, ছোট মান = বড় লেখা);
  26 এখন স্পষ্ট বড়, 40 বিশাল। Frame height জানা থাকলে
  absolute `freetype-fontsize` pixel-ও দেওয়া হয়।
- **Size বদলালে LibVLC instance নতুন করে তৈরি হয়:**
  আগের media-restart-এ পুরোনো freetype size থেকে যেত।
  Position, pause, speed আর saved track choice থাকে।
- **Power playback guard:** Power-এ video শুরু না হলে
  subtitle option ছাড়া plain LibVLC দিয়ে একবার retry
  হয় — আগে চলা, তারপর font size। Diag log-এ vlc init,
  media set আর playing event লেখা থাকে।

## v4.0.3-তে যা ঠিক হলো (subtitle size)

- **Subtitle size সত্যিই বড় হবে:** Power (VLC) engine-এ
  আগের option (`sub-text-scale`) embedded subtitle-এ কাজ
  করছিল না বলে 40 দিলেও লেখা ছোটই থাকত। এখন VLC-র
  আসল option `freetype-rel-fontsize` ব্যবহার হয়
  (14→19, 18→16, 22→13, 26→11, 32→9, 40→7; ছোট মান =
  বড় লেখা), তাই 40-এ subtitle অনেক বড় দেখাবে।
  Built-in-এও 40sp live বদলায়। Settings-এ size বাছার
  সময় আসল size-এ preview দেখা যাবে।

## v4.0.2-তে যা ঠিক হলো (HEVC render + track memory + subtitle)

- **HEVC ছবি আসবে:** v4.0/v4.0.1-এ decoder frame বানাত
  (device diag: 92 frame) কিন্তু একটাও screen-এ যেত না —
  output buffer-এর mode set হয়নি বলে Media3 প্রতিটা frame
  drop করত। এখন mode ঠিকমতো set হয়, rendered/blit
  counter Video info-তে দেখা যাবে। Main10 (10-bit) HEVC
  Built-in-এই চলবে; AC3/EAC3/DTS অডিওতে decoder না থাকলেও
  video আটকাবে না (supported অডিও track বাছবে, না থাকলে
  নীরব video + notice)।
- **অডিও/subtitle choice মনে থাকবে:** dual-audio video-তে
  English বেছে app বন্ধ করে আবার খুললেও English-ই আসবে
  (Hindi বাছলে Hindi), দুই engine-এই। Subtitle choice-ও
  একইভাবে, বন্ধ রাখলেও মনে থাকবে।
- **Subtitle black/size ঠিক:** subtitle বাছলে video কালো
  হবে না; size এখন 40 পর্যন্ত, Built-in-এ সঙ্গে সঙ্গে বদলায়,
  Power (VLC)-এও size কাজ করে।

## v4.0.1-তে যা ঠিক হলো (HEVC hotfix)

- v4.0-তে কিছু ফোনে Built-in HEVC prepare timeout-এ আটকে
  যাচ্ছিল (ছবি আসত না, 8 সেকেন্ড পর Power-এ যেত)। Native
  decoder এখন parser দিয়ে sample নেয়, packet হারায় না
  (EAGAIN হলে ধরে রেখে আবার পাঠায়), frame queue থাকে;
  extradata/sample Annex B-তে normalize হয়; HEVC-র জন্য
  MediaCodec renderer বন্ধ থাকে যাতে নিজস্ব software
  decoder-ই বাছাই হয়। HEVC prepare timeout এখন 4 সেকেন্ড,
  frame না এলে 3.5 সেকেন্ডে Power-এ যাবে — spinner-এ
  আটকে থাকবে না। Video info-তে HEVC diagnostics
  (native lib, input/frame/error সংখ্যা) দেখা যাবে।

## v4.0-তে যা এলো (সবচেয়ে বড় update)

- **নিজস্ব HEVC decoder:** Built-in engine-এর ভেতরে FFmpeg
  HEVC software decoder (libvmhevc, LGPL)। HEVC/x265 MKV/MP4
  এখন Auto-তে Built-in-এই খোলে — Power-এ পাঠানো হয় না।
  Frame threading-এ 1080p smooth, loop filter বন্ধ করা হয় না
  বলে ছবি ফাটে/ভাঙে না, দেরি হওয়া frame ফেলে দেওয়া হয় যাতে
  lag জমে না। Dual audio, subtitle, boost, speed, PiP সব
  আগের মতো। 1440p-র ওপরে HEVC hardware/Power পথে থাকে।
  সমস্যা বা বেশি frame drop হলে Auto আগের মতোই Power-এ যাবে।
- **Sound boost smooth:** 200%-এর হালকা জীর জীর কমাতে
  soft-knee peak limiter + attack/release smoothing; 200%
  আগের মতোই স্পষ্ট জোরে।
- **Documents tab:** ফোনের PDF, HTML, TXT/MD/log/SRT-সহ
  text file এক জায়গায় — search, sort, tick multi-select,
  delete, rename, recent। Image viewer নেই (ইচ্ছে করেই)।
- **PDF viewer:** page swipe, pinch zoom, page jump,
  thumbnail, night mode, resume, bookmark, share, print।
  Password-ওয়ালা PDF খোলা যাবে না (Android PdfRenderer-এর
  সীমা) — পরিষ্কার message দেখাবে।
- **HTML viewer:** local HTML, zoom, find in page, dark mode,
  ভেতরের link, ছবি। JavaScript default বন্ধ।
- **Text reader:** TXT/MD/log/SRT/VTT/JSON/XML/CSV, বাংলা
  UTF-8, font size, night mode, find, resume।
- File manager থেকে PDF/HTML/TXT চাপলে VM Player দিয়ে
  খোলা যাবে। সব নতুন লেখা 44 ভাষাতেই।

## v3.6.3-তে যা ঠিক হলো (UI correction)

- ওপরে ডানদিকের বাড়তি audio-track button + badge সরানো হলো
  দুই player থেকেই। Dual audio বদলানো আগের মতোই নিচের
  সারির audio button থেকে (Hindi/English list, tick, সঙ্গে
  সঙ্গে বদল, position থাকে)।
- Video-র মাঝখানে "VM Player" লেখা overlay সরানো হলো।
  কারণ: Power engine-এ video size জানতে দেরি হলে app
  audio-only ভেবে ওই লেখা দেখাত, video চললেও থেকে যেত।
  এখন কোনো engine-এই video-র ওপরে নাম/logo লেখা উঠবে না;
  logo শুধু menu/About-এ।

## v3.6.2-তে যা ঠিক হলো (HEVC + fast Power switch)

- HEVC/H.265 MKV (যেমন Black Panther 1080p HEVC) Built-in
  player-এ চলছিল না। কারণ দুটো: routing আসল filename
  (displayName) দেখত না বলে HEVC hint ধরা পড়ত না, আর শব্দ
  চললেও ছবি না এলে ধরার কোনো watchdog ছিল না।
- এখন Auto mode-এ HEVC/x265 নামের MKV (MP4 ছাড়া অন্য
  container) সরাসরি Power (VLC) engine-এ খোলে, জানিয়েও দেয়।
  নামে hint না থাকলে আসল codec পড়ে (probe, cache-সহ) একই
  সিদ্ধান্ত হয়। HEVC MP4 Built-in-এই চেষ্টা হয় (hardware
  decoder থাকলে), না চললে নিজে Power-এ যায়। H.264/AV1/VP9
  আগের মতোই Built-in-এ।
- ছবি না-আসা watchdog: শব্দ/position এগোলেও 6 সেকেন্ডে কোনো
  frame না এলে Auto নিজে Power-এ switch করে, position/audio/
  subtitle/speed/boost সঙ্গে নিয়ে।
- **Fast Power switch:** libVLC আগেই background-এ তৈরি
  (pre-warm) থাকে — library খুললে বা Built-in চলার সময় —
  তাই switch-এ cold start-এর অপেক্ষা নেই। Local file-এ cache
  কম, resume position সরাসরি start-time হিসেবে যায়
  (play-then-seek নয়), switch-এর সঙ্গে সঙ্গে indicator দেখায়।
- HEVC MKV-র thumbnail: system thumbnail না পেলে আসল frame,
  তাও না পেলে সাজানো placeholder (HEVC badge) — ভাঙা ছবির
  মতো দেখাবে না।
- **Audio switch নিচের button-এ:** dual audio (Hindi/English)
  বদলানো নিচের সারির audio icon থেকেই — চাপলেই track list,
  tick-সহ; বাছলেই সঙ্গে সঙ্গে বদল, position নষ্ট হয় না।
  (v3.6.2-তে ওপরে ডানদিকে বাড়তি button ছিল, v3.6.3-তে সরানো
  হয়েছে — দরকার ছিল না।)
- সৎ কথা: Built-in-এ HEVC চলা ফোনের codec-এর ওপর নির্ভর
  করে; Power (VLC) engine HEVC চালায়।

## v3.6.1-এ যা ঠিক হলো (sound boost hotfix)

- v3.6-তে 200% করলেও শব্দ 100%-এর মতোই শোনাচ্ছিল। কারণ:
  Built-in/music-এ boost ছিল ফোনের session effect দিয়ে, যেটা
  কিছু ফোনে (Samsung-সহ) কার্যত কাজই করে না, আর পাশের limiter
  বাকি gain-টুকুও চেপে দিচ্ছিল; gain-ও ছিল কম (+6dB)।
- এখন Built-in player-এ gain সরাসরি শব্দের ভেতরেই বসে
  (150% = +6dB, 200% = +12dB, MX-এর মতো), soft clipping-সহ —
  ফোন এটা উপেক্ষা করতে পারবে না। Music-এ limiter বাদ, gain
  দ্বিগুণ শক্ত। Power (VLC) engine-এ level আবার বসানো হয় যাতে
  system sync মুছে দিতে না পারে।
- সৎ কথা: gain বেশি মানেই আগে থেকে জোরে অংশে বিকৃতি বেশি
  হতে পারে; আস্তে video/গানেই boost-এর আসল লাভ।

## v3.6-এ যা এলো (sound boost + selection tick)

- **শব্দ বুস্ট 200% পর্যন্ত:** volume এখন 0-200%। 100% পর্যন্ত
  ফোনের নিজের volume, তার ওপরে software boost (MX/VLC-র মতো)।
  ডান পাশের volume bar-এ 100%-এর জায়গায় সাদা দাগ, তার ওপরের
  অংশ কমলা রঙে আর লেখায় আসল percent (যেমন 150%)। Gesture আর
  ফোনের volume button — দুটোতেই 100 পেরোনো যাবে। দুই video
  engine (Built-in + Power/VLC) আর গান — সব জায়গায় একই level
  থাকবে, engine বদলালেও। Settings → Playback → শব্দ বুস্ট থেকে
  সর্বোচ্চ 200% / 150% / বন্ধ বেছে নেওয়া যাবে।
- বিকৃতি কমাতে limiter আছে, আর boost ধীরে ধীরে বাড়ে যাতে
  হঠাৎ জোরে শব্দে চমকে না যান। প্রথমবার 100% পেরোলে একবার
  জানিয়ে দেবে। সৎ কথা: আস্তে recording জোরে শোনা যাবে, কিন্তু
  আগে থেকেই জোরে অংশে একটু বিকৃতি আসতে পারে।
- **Selection tick:** video/music/folder/downloads list-এ
  long-press করে বেছে নিলে প্রতিটা বেছে নেওয়া item-এর thumbnail/
  card-এর কোণে accent রঙের গোল tick চিহ্ন উঠবে, না-বাছাগুলোয়
  খালি গোল দাগ। Folder আর Downloads-এও এখন multi-select
  (select all + একসঙ্গে delete) আছে।

## v3.5-এ যা এলো (file management)

- **Delete:** video/music list-এ long-press করলেই multi-select —
  একটা বা অনেকগুলো বেছে delete, select all-সহ। Player-এর More
  panel আর music now-playing থেকেও delete করা যাবে। মুছার আগে
  confirm dialog-এ নাম/সংখ্যা/মোট size দেখাবে। অন্য app-এর file
  (যেমন camera video) মুছতে Android নিজে permission dialog দেখাবে
  — সেটা মেনে নিলেই মুছবে। চলমান গান মুছলে পরের গান নিজে চলবে।
  Playlist/favorite/recent থেকেও সরে যাবে। Online link সার্ভার
  থেকে মোছা যায় না, শুধু history থেকে সরানো যাবে — app সেটা
  পরিষ্কার বলবে।
- **Folder খোলা:** section menu থেকে Browse folders — storage,
  Download/VM Player, subfolder breadcrumbসহ ঘোরা যাবে, ভেতরের
  video+music filter (সব/ভিডিও/গান) আর sortসহ। যেকোনো file-এর
  menu থেকে "Open folder" দিলে সরাসরি তার folder খুলবে। Library
  যেই folder দেখতে পায় না, SAF দিয়ে সেই folder-এর অনুমতি দিয়ে
  browse করা যাবে (অনুমতি মনে থাকবে)।
- **Rename:** long-press menu, player More, Downloads — সব জায়গা
  থেকে file-এর নাম বদলানো যাবে। Extension একই থাকবে যাতে file
  ঠিকমতো চলে; খালি/অবৈধ/আগে-থাকা নাম app আটকে দেবে। অন্য
  app-এর file-এ Android permission dialog আসতে পারে।
- সৎ সীমা: কিছু SD card/protected file Android মুছতে বা নাম
  বদলাতে নাও দিতে পারে — তখন app সেটা জানিয়ে দেবে, মিথ্যা
  সফল দেখাবে না।

## v3.4.1-তে যা ঠিক হলো

- **কালো বাক্স সরানো:** সব video-তে seekbar-এর ওপরে ছোট্ট কালো
  আয়তক্ষেত্র দেখা যেত — ওটা ছিল খালি subtitle view-এর background।
  এখন subtitle লেখা না থাকলে ওটা পুরোপুরি লুকানো থাকে; লেখা
  থাকলে গোল pill-এর ভেতরে সুন্দরভাবে দেখায়।
- **Video info crash fix:** ভিডিও তথ্য খুললেই app crash করত —
  কারণ ExoPlayer-এর তথ্য background thread থেকে পড়া হচ্ছিল।
  এখন সব তথ্য main thread-এ নেওয়া হয়, আর কোনো তথ্য না পেলে
  crash না করে জানিয়ে দেয়।
- **সব dialog-এর নতুন UI:** আগের plain ধূসর চারকোণা dialog বাদ।
  এখন গোল কোণা, theme-এর রঙ, ওপরে accent icon + title + বন্ধের
  X, option-গুলো card আকারে (বেছে নেওয়াটায় accent আভা + check),
  pill button। Theme/language/color picker, confirm, error — সব
  একই style-এ, 12টা theme-এর সঙ্গেই মিলবে। বাংলা mode-এ color
  picker-এর ইংরেজি লেখা ("Tap a color...", Reds/Oranges) এখন
  বাংলায়।

## v3.4-তে যা এলো (customization update)

- **44টা ভাষা:** English আর বাংলার সঙ্গে Hindi, Urdu, Arabic,
  Spanish, French, German, Portuguese, Russian, Japanese, Korean,
  Chinese, Indonesian, Turkish, Italian, Dutch, Polish, Vietnamese,
  Thai, Malay, Filipino, Persian, Tamil, Telugu, Marathi, Gujarati,
  Punjabi, Kannada, Malayalam, Nepali, Sinhala, Burmese, Khmer,
  Ukrainian, Romanian, Czech, Greek, Swedish, Norwegian, Danish,
  Finnish, Hungarian, Hebrew। Settings → Language-এ search করে
  বেছে নেওয়া যাবে, প্রতিটা নিজের ভাষায় নামসহ। Arabic/Urdu/Persian/
  Hebrew-তে ডান-থেকে-বাঁ (RTL) layout। সৎ কথা: অনুবাদ best-effort,
  ছোট ভাষায় কিছু শব্দ অদ্ভুত লাগতে পারে।
- **12টা UI theme:** Midnight, AMOLED Black, Neon Ring, Ocean,
  Sunset, Forest, Royal Purple, Crimson, Golden, Sakura Pink,
  Ice Light, Paper Light। Settings → Theme-এ preview দেখে tap
  করলেই পুরো app বদলে যাবে। আগের Dark/Light/AMOLED পছন্দ নিজে
  নিজে নতুন theme-এ চলে যাবে।
- **120টা accent color + custom:** 10 group-এ 120 রঙ, সঙ্গে
  Hue/Saturation/Brightness slider আর hex code দিয়ে নিজের যেকোনো
  রঙ। Theme আর color আলাদা — যেকোনো মিশ্রণ চলবে, রঙের ওপরের
  লেখা নিজে কালো/সাদা হবে যাতে পড়া যায়।

## v3.3.1 hotfix (crash fix)

- **v3.3-তে ভিডিও চালালেই app crash করত** — কারণ: ভুল
  androidx.collection jar বসেছিল, যার ভেতরে কোনো class-ই ছিল না,
  তাই ExoPlayer চালু হতেই `NoClassDefFoundError`। v3.3.1-এ সঠিক
  collection/annotation jar (Media3-র দরকারি version) বসানো হয়েছে,
  সঙ্গে lifecycle-এর বাকি dependency-ও। এখন build-এর সময়ই
  যাচাই হয় কোনো class বাদ পড়েছে কিনা — বাদ পড়লে build-ই থামবে।
- বাড়তি সুরক্ষা: Built-in engine চালু হতে কোনো সমস্যা হলে app
  crash না করে নিজে Power (VLC) engine-এ চলে যাবে, জানিয়ে দিয়ে।
- v3.3-র 4K upgrade আর সব feature একই আছে।

## v3.3-তে যা বদলালো (Built-in 4K upgrade)

- **নতুন Built-in engine:** আগের সাধারণ framework player-এর বদলে
  এখন **AndroidX Media3 ExoPlayer** — YouTube-জাতীয় app-গুলো যেই
  প্রযুক্তি ব্যবহার করে। Video সরাসরি screen-এ যায়, মাঝখানে copy
  নেই; decoder বাছাইয়ে **hardware decoder সবার আগে** (vendor
  decoder অগ্রাধিকার পায়), software শুধু শেষ উপায়।
- **4K-র জন্য tuning:** local file আর network-এর জন্য আলাদা buffer
  (দ্রুত শুরু, bitrate বাড়লেও আটকায় না, memory সীমা বাঁধা), seek
  keyframe-এ দ্রুত, frame-step exact। HDR video হলে panel support
  করলে HDR mode, frame-rate matching (24/30/60fps video 90/120Hz
  screen-এ কাঁপবে না)।
- **4K performance mode** (Settings → Player Engine): Auto (default,
  1440p/4K বা বেশি bitrate-এ নিজে চালু), সবসময় চালু, বন্ধ। চালু
  থাকলে UI-এর কাজ কমে যায় যাতে decoder পুরো শক্তি পায়।
  **Tunneling** option-ও আছে (default বন্ধ, পরীক্ষামূলক — কিছু ফোনে
  4K আরও মসৃণ, সমস্যা হলে বন্ধই রাখুন)।
- **নিজে যাচাই করুন:** ভিডিওর তথ্য (More → Video info)-তে এখন
  codec, FPS, bitrate, কোন decoder চলছে (হার্ডওয়্যার/সফটওয়্যার +
  নাম), বাদ পড়া frame-এর সংখ্যা আর buffer দেখা যাবে।
- **স্মার্ট fallback আগের মতোই, আরও শক্ত:** Auto mode-এ chip-এ 4K
  hardware decoder না থাকলে, software decoder দিয়ে 4K চললে, বা
  টানা অনেক frame বাদ পড়লে app নিজে Power engine-এ যাবে একই
  জায়গা থেকে, জানিয়ে দিয়ে। Dual audio, subtitle dialogue list,
  PiP, gesture, A-B, bookmark — সব feature আগের মতোই আছে।
- **সৎ কথা:** lag-free 4K শেষ পর্যন্ত ফোনের chip-এর hardware
  decoder-এর ওপর নির্ভর করে। যেই codec chip চেনে না (যেমন কিছু
  ফোনে 4K AV1), সেখানে software দিয়ে চালালে দুর্বল ফোনে lag
  হবেই — কোনো app-ই সেটা জাদু করে ঠিক করতে পারে না। এই upgrade
  hardware-এর পুরো শক্তিটা কাজে লাগায়। APK এখন প্রায় 47 MB
  (ExoPlayer যোগ হয়েছে)।

## v3.2-তে যা বদলালো

- **Built-in player default:** এখন সব ভিডিও আগে হালকা Built-in
  player-এ চলবে। Auto mode-এ (default) Built-in-এ সমস্যা হলে —
  ফাইল না চলা, codec না থাকা (যেমন AC3/DTS শব্দ নেই), আটকে যাওয়া,
  অনেকক্ষণ buffering — app নিজে নিজে **Power (VLC) engine**-এ
  চলে যাবে, একই জায়গা থেকে, pause/speed/subtitleসহ, আর জানিয়ে
  দেবে। এক ভিডিওতে একবারই auto-switch হবে, ঘুরপাক খাবে না।
  AVI/FLV/WMV/TS-এর মতো format আর SMB/FTP/RTSP link সরাসরি
  Power-এ যাবে, ব্যর্থ চেষ্টায় সময় নষ্ট হবে না। Settings-এ
  Power বা Built-in বেছে নিলে সেই পছন্দই থাকবে; Built-in বেছে
  নিলে auto-switch হবে না, error-এ Power button পাওয়া যাবে।
- **Double-tap seek side-এ:** বাঁ পাশে দুইবার tap করলে বাঁদিকে
  rewind iconসহ "-10s", ডান পাশে tap করলে ডানদিকে "+10s" —
  MX Player/VLC-এর মতো। পরপর tap করলে যোগ হয়ে +20s, +30s
  দেখাবে। মাঝখানে লেখা আর উঠবে না। দুই engine-এই।

## v3.1-তে যা এলো

- **Check for updates:** Settings → About অংশে আর About screen-এ
  **Check for updates / আপডেট চেক করুন** — চাপলেই GitHub-এ নতুন
  version আছে কিনা দেখবে। থাকলে release notes আর আকার দেখিয়ে
  **Download and install** চাপলেই app-এর ভেতরেই ডাউনলোড হবে
  (% দেখা যাবে, cancel করা যাবে), তারপর ফাইল যাচাই করে (আকার,
  SHA-256, package, নতুন version, একই signing key) installer খুলবে।
  প্রথমবার Android অনুমতি চাইলে পরের পর্দায় VM Player-এর জন্য
  "Install unknown apps" চালু করে ফিরে আসতে হবে।
- **Automatic check:** Settings-এ toggle (default চালু) — app খুললে
  দিনে সর্বোচ্চ একবার নিজে চেক করবে, নতুন version না থাকলে কিছু
  বলবে না; থাকলে একবার জানাবে, "Later" চাপলে ওই version-এর জন্য
  আর বিরক্ত করবে না। বন্ধ করে দিলে নিজে চেক করবে না।
- আপডেট চেক শুধু GitHub-এর সঙ্গে যোগাযোগ করে, কোনো তথ্য পাঠায় না।
- **সৎ কথা:** v3.0-তে থাকলে v3.1 একবার হাতে install করতে হবে;
  app-এর ভেতর থেকে আপডেট v3.1 থেকে পরের version-গুলোতে কাজ করবে।

## v3.0-তে যা বদলালো

- **Engine switch crash fix:** ভিডিও চলার সময় More menu → **Video
  engine** থেকে Power ↔ Built-in বদলানো যাবে, দুই দিকেই। আগের
  crash-এর কারণগুলো ঠিক করা হয়েছে: একসঙ্গে দুইবার switch শুরু
  হওয়া, libVLC বন্ধ হওয়ার আগেই নতুন engine চালু হওয়া, আর
  safe-mode marker আটকে থেকে পরেরবার ভুল করে Built-in চালু হওয়া।
  Switch-এর পর ভিডিও একই জায়গা থেকে চলবে; pause থাকলে pause-ই
  থাকবে, speed, বাইরের subtitle ফাইল আর subtitle delay-ও থেকে
  যাবে। এই switch শুধু চলমান ভিডিওর জন্য, Settings-এর default
  engine বদলাবে না।
- **Subtitle dialogue list:** subtitle ফাইল (SRT/ASS/SSA/VTT) লোড
  করার পর subtitle menu → **Subtitle lines** চাপলে সব ডায়লগ
  সময়সহ list আকারে দেখা যাবে, CloudStream-এর মতো। চলমান লাইন
  highlight হয়ে নিজে নিজে scroll হবে; যেকোনো লাইনে tap করলেই
  ভিডিও সেই ডায়লগের জায়গায় চলে যাবে। ওপরে search box-এ ডায়লগ
  খোঁজা যাবে। নিজে scroll করলে auto-scroll থামবে, "Back to
  current line" চাপলে আবার চলমান লাইনে ফিরবে। দুই engine-এই
  কাজ করবে।
- **সৎ সীমা:** ভিডিওর ভেতরে embedded subtitle track-এর ডায়লগ
  list দেখা যাবে না (cue বের করা যায় না) — dialogue list শুধু
  বাইরের subtitle ফাইলের জন্য।

## v2.9-তে যা বদলালো

- **Brightness/Volume side bar:** ভিডিওতে বাঁ পাশে ওপর-নিচ swipe
  করলে বাঁদিকে সূর্যের iconসহ brightness-এর vertical bar, ডান পাশে
  swipe করলে ডানদিকে speaker iconসহ volume-এর vertical bar উঠবে —
  MX Player/VLC-এর মতো। মাঝখানে "Brightness 100%" লেখা আর আসবে
  না। Bar-এ % দেখা যাবে, volume 0 হলে mute icon। আঙুল ছাড়ার
  প্রায় 0.8 সেকেন্ড পর bar নিজে মিলিয়ে যাবে। Built-in আর Power —
  দুই player-এই, portrait/landscape দুটোতেই।
- **Hardware volume button:** player খোলা থাকলে ফোনের volume
  button চাপলেও ডানদিকের bar-টাই দেখাবে, system-এর আলাদা volume
  UI আসবে না। Screen lock থাকলে আগের মতোই system সামলাবে।
- Seek, speed boost-এর মাঝখানের লেখা আগের মতোই আছে।

## v2.8-তে যা বদলালো

- **নাম বদল:** app-এর নাম এখন **VM Player** (full name Video Music
  Player)। Home screen, app header, lock screen, About, Settings,
  notification, widget, Android Auto — সব জায়গায় নতুন নাম।
  Package আর signing key আগেরটাই, তাই update install হবে আর সব
  data থেকে যাবে।
- **নতুন logo/icon:** neon গোলাপি-নীল ring-এর ভেতরে V + play
  button + M + sound wave। Adaptive icon, round icon আর সব
  density-র launcher icon নতুন; app-এর header, lock screen,
  permission page আর About-এও logo দেখা যাবে।
- Download এখন **Download/VM Player** ফোল্ডারে যাবে, screenshot
  **Pictures/VM Player**-এ। আগের Download/ZenPlay-এর download
  history-তে আগের মতোই থাকবে, পুরোনো backup file-ও restore হবে।
- APK ফাইলের নাম এখন `VMPlayer.apk` (`ZenPlay.apk` নামেও একই
  ফাইলের copy রাখা আছে)।

## v2.7-তে যা এলো

- **Album art edit:** গানে লম্বা চাপ → **Set album art**, অথবা tag
  editor-এর ওপরে, অথবা গান চলার screen-এর তিন-ডট menu থেকে। বর্তমান
  cover ছবি দেখা যাবে; gallery থেকে নতুন ছবি বেছে (মাঝখান থেকে square
  crop, সর্বোচ্চ 1000×1000) ফাইলের ভেতরেই বসানো যাবে, আবার মুছেও
  ফেলা যাবে (মোছার আগে confirm চাইবে)। MP3/FLAC/OGG/M4A-তে কাজ
  করবে, Android 8 (API 26)+ লাগবে। আসল ফাইল সরাসরি বদলানো হয় না —
  আগে temp copy-তে বসিয়ে যাচাই করা হয়, তারপর অনুমতি নিয়ে বদলানো
  হয়; ব্যর্থ হলে আসল ফাইল আগের মতোই থাকে। বসানোর পর list, চলমান
  গান, notification আর widget-এ নতুন ছবি দেখা যাবে।
- **Network download:** network browse (FTP/DLNA) আর অনলাইন tab-এর
  সরাসরি HTTP/HTTPS link থেকে ফাইল **Download/VM Player** ফোল্ডারে
  নামানো যাবে। প্রতিটা ফাইলের পাশে download icon, লম্বা চাপের menu-
  তেও Download। Download চলার সময় app-এর ভেতরে আর notification-এ
  %/speed দেখা যাবে, cancel করা যাবে; screen ছেড়ে গেলেও চলতে
  থাকবে। শেষ হলে notification-এ tap করলেই ফাইল চলবে, আর library-
  তেও নিজে নিজে এসে যাবে। একই নামের ফাইল থাকলে "name (1).ext"
  হবে। Online tab থেকে **Downloads** screen-এ চলমান/শেষ হওয়া
  download দেখা, চালানো আর মোছা যাবে।
- **সৎ সীমা:** SMB থেকে download এখনো হয় না (SMB ফাইল সরাসরি
  চালানো যাবে, download চাপলে app জানিয়ে দেবে)। Live stream
  (RTSP/HLS ইত্যাদি) download হবে না। মাঝপথে বন্ধ হলে আবার শুরু
  থেকে নামাতে হবে (resume নেই); একসঙ্গে একটা download চলবে,
  বাকিগুলো queue-তে থাকবে।

## v2.6-তে যা বদলালো

- **More menu side panel:** Built-in আর Power — দুই ভিডিও player-এই
  তিন-ডট চাপলে menu এখন পুরো screen জুড়ে না খুলে ডানদিক থেকে
  slide হয়ে side panel আকারে খুলবে। প্রতিটা option-এর পাশে icon,
  দরকার হলে বর্তমান মান (যেমন Aspect ratio / Fit) আর submenu থাকলে
  chevron দেখা যাবে। বাইরে tap বা back চাপলে বন্ধ হবে, ভিডিও পেছনে
  চলতেই থাকবে। Speed, audio track, subtitles, aspect ratio, sleep
  timer, A-B repeat, bookmark, cast বাছার list-গুলোও একই side
  panel style-এ খুলবে।
- **ভাষা পুরোপুরি পরিষ্কার:** English সিলেক্ট থাকলে app-এর সব লেখা
  English (আগে কিছু জায়গায় বাংলা মিশে থাকত — যেমন "ভিডিও engine",
  "ডিফল্ট speed" — সব ঠিক করা হয়েছে)। বাংলা সিলেক্ট করলে সব বাংলা।
  শুধু নাম/format (VM Player, MKV, SMB, Auto, AMOLED, English/বাংলা
  ভাষার নাম) আগের মতোই থাকবে।
- **Modern Settings:** Settings এখন grouped card design-এ — Appearance,
  Language, Player Engine, Playback, Music, Subtitles, Gestures,
  Customize Home, Library, History and Cache, Privacy, Backup and
  Restore, About। প্রতিটা সারিতে icon, নাম, বর্তমান মান আর chevron
  বা switch। Theme (Dark/Light/AMOLED) আর ভাষা (English/বাংলা)
  segmented button-এ, accent color গোল রঙের dot-এ (সিলেক্ট হলে
  checkmark) — আগের মতো রঙের নাম ভেঙে দুই লাইনে যাবে না।
  সব setting আগের মতোই কাজ করবে, কোনোটা বাদ যায়নি।

## v2.5-তে যা বদলালো

- **নিচের control সারি:** Built-in আর Power — দুই ভিডিও player-এই
  আগের/পরের button বাঁদিকে থাকবে; speed (1.0x), audio track, subtitles,
  rotate আর more (তিন-ডট) button ডানদিকে থাকবে। মাঝখানে ফাঁকা জায়গা
  screen অনুযায়ী নিজে বদলাবে। Seekbar আগের মতোই ওপরে থাকবে, সব
  button-এর কাজ, long-press নাম আর screen lock আগের মতোই চলবে।

## v2.4-তে যা ঠিক হলো

- **PiP restore fix:** PiP (ছোট উইন্ডো) থেকে বড় করলে ভিডিও ছোটই
  থেকে যেত। কারণ: ভিডিওর surface-এর মাপ PiP-এর ছোট window অনুযায়ী
  বসানো ছিল, ফিরে আসার পর নতুন বড় window অনুযায়ী আবার হিসাব করা
  হতো না। এখন window-এর মাপ বদলালেই (PiP ঢোকা/বেরোনো, rotate,
  multi-window) surface আবার হিসাব হয় — Built-in আর Power, দুই
  engine-এই।
- **Manual rotate button:** ভিডিও player-এর নিচের সারিতে rotate icon —
  চাপলেই portrait/landscape বদলাবে, auto-rotate setting যাই থাকুক।
  Background audio এখন তিন-ডট menu থেকে চালু/বন্ধ করা যাবে।
- **Long-press tooltip:** যেকোনো icon button লম্বা চাপ দিয়ে ধরলে
  button-এর নাম ছোট করে ওপরে দেখাবে (প্রায় 3 সেকেন্ড), বর্তমান
  ভাষায় (English/বাংলা)। Button-এর কাজ তখন চালু হবে না।

## v2.3-তে যা ঠিক হলো

- **Pause → Play bug fix:** আগে Play চাপলেই নতুন করে audio focus চাওয়া
  হতো, আর system পুরোনো listener-কে "focus হারিয়েছ" বলে সঙ্গে সঙ্গে
  আবার pause করে দিত — তাই play চলত না। এখন একই focus request reuse
  হয়; Built-in, Power আর গান — তিন জায়গাতেই ঠিক করা।
- **Chips row সরানো:** search-এর নিচের Continue / Recent / Most Played /
  Recently Added / Folders / Playlists chip গুলো আর নেই। ওগুলো এখন
  ডানদিকের icon button আর তিন-ডট menu থেকে পাওয়া যাবে; playlist,
  favorites, history-র data আগের মতোই আছে।
- **সব button-এ icon:** Play লেখার বদলে play/pause icon, আগের/পরের,
  shuffle, repeat, queue, lyrics, equalizer, cast, lock, PiP, audio,
  subtitle — সব জায়গায় পরিষ্কার vector icon। Speed-এর মান (1.0x) আর
  menu/dialog-এর লেখা আগের মতোই থাকবে।

## v2.2-তে যা ঠিক হলো (bug fix + নতুন UI)

- **Video না চলার মূল কারণ ঠিক:** ফোনের library-র video এখন content
  permission দিয়ে file descriptor হিসেবে Power engine-কে দেওয়া হয়।
  আগে raw file path দেওয়া হতো, যা Android 11+ scoped storage-এ অন্য
  app-এর media-র জন্য পড়া যায় না — তাই local video আটকে যেত।
- **Crash fix:** libVLC-র দরকারি AndroidX collection library APK-তে
  যোগ করা হয়েছে (আগে Cast discovery-তে crash হতে পারত)। Power engine
  চালু হতে দেরি হলে এখন 6 সেকেন্ড (local) / 12 সেকেন্ড (network) পরেই
  নিজে Built-in player-এ চলে যাবে, 25 সেকেন্ড অপেক্ষা নয়।
- **Safe mode:** Power engine আগেরবার crash করে থাকলে পরেরবার Built-in
  player দিয়ে খুলবে আর জানিয়ে দেবে; Settings থেকে Power আবার চালু
  করা যাবে।
- **নতুন UI:** emoji নেই, clean vector icon, গোছানো top bar + bottom
  navigation (Video / Music / Online), পরিষ্কার media list, grouped
  Settings। **UI এখন English default** — Settings > Language থেকে
  বাংলা বেছে নেওয়া যাবে, পুরো app-এ apply হবে।
- **Report a problem:** Settings থেকে crash log + device তথ্য share
  করা যাবে (নিজে বেছে পাঠাতে হবে, auto-upload নেই)।
- আগের সব feature একই আছে: playlist, favorites, dual audio, subtitle,
  equalizer, lyrics, queue, crossfade, cast, network browse, widget,
  Android Auto, PIN lock, backup/restore ইত্যাদি।

## v2.1-তে নতুন যা যা এলো 🔥

### 📂 Network ফোল্ডার ঘোরা (SMB / FTP / DLNA)
- অনলাইন tab-এ SMB/FTP ঠিকানা বসিয়ে **📂 ফোল্ডার ঘুরে দেখুন** চাপলে server-এর
  ফোল্ডার ঘুরে ঘুরে ফাইল বেছে চালানো যাবে (যেমন `smb://192.168.0.10/Movies/`)।
  সেভ করা location ফোল্ডার হলে tap করলেই browse খুলবে, লম্বা চাপে play/browse/মোছা।
- **📡 DLNA খুঁজুন:** একই Wi-Fi-তে থাকা DLNA/UPnP server ও network share
  নিজে নিজে খুঁজে list করবে।
- ফোল্ডারের ভেতরের গান/ভিডিও queue হিসেবে চলবে; back চাপলে আগের ফোল্ডারে ফিরবে।
- FTP-তে Power engine কিছু না পেলে সরাসরি FTP দিয়েও চেষ্টা হবে।

### 🎧 Power ব্যাকগ্রাউন্ড অডিওর notification নিয়ন্ত্রণ
- Power player-এ ব্যাকগ্রাউন্ড অডিও চালু করে Home চাপলে এখন **notification +
  lock screen** থেকে play/pause, ⏪10s/10s⏩, বন্ধ করা যাবে; notification-এ
  tap করলে player-এ ফিরে আসবে।

### ✏ আসল tag editing (ফাইলের ভেতরে)
- গানে লম্বা চাপ → **নাম/তথ্য বদলান**: এখন **Title, Artist, Album, Genre,
  Year, Track** — ফাইলের ভেতরের আসল tag-ই বদলাবে (MP3/FLAC/OGG/M4A/WMA/WAV),
  অন্য player-এও নতুন তথ্য দেখা যাবে।
- নিরাপত্তা: আগে temp copy-তে edit করে যাচাই করা হয়, তারপর Android-এর
  অনুমতি নিয়ে আসল ফাইল বদলানো হয়। মাঝপথে ব্যর্থ হলে আসল ফাইল আগের মতোই থাকে।
- শর্ত: Android 8 (API 26) বা তার উপরে লাগবে; তার নিচে আগের মতো শুধু নাম/শিল্পী।

### 👆 Custom gesture (Settings)
- Double tap-এ কত সেকেন্ড এগোবে/পেছাবে: **5/10/15/30** (button-গুলোও সেই অনুযায়ী)
- Swipe sensitivity: কম/স্বাভাবিক/বেশি/খুব বেশি
- **লম্বা চাপ ধরে রাখলে speed boost** (1.5x/2x/3x), ছাড়লেই আগের speed
- আড়াআড়ি swipe করে seek (চাইলে চালু), brightness/volume swipe বন্ধ করার option
- দুই engine-এই (Power + Built-in) কাজ করে।

### 🔁 A-B Repeat
- ভিডিও (দুই engine) আর গান — দুই জায়গাতেই: A আর B point বসালে ওই অংশটাই
  বারবার চলবে। Player-এর ⋮ আরো menu / গানের screen-এর 🔁 A-B button থেকে।

### 🏠 Home সাজানো + Widget + Android Auto queue
- Settings-এ home section (পছন্দ/চালিয়ে যান/সাম্প্রতিক/নতুন/বেশি চলা) **↑↓ দিয়ে
  সাজানো** আর লুকানো; app খুললে কোন tab আগে আসবে (ভিডিও/গান/অনলাইন/শেষবার)।
- **Home-screen widget:** album art, গানের নাম, prev/play-pause/next — home
  screen-এ লম্বা চাপ → Widgets → VM Player।
- Android Auto-তে এখন **চলমান queue**-ও দেখা যাবে, সেখান থেকে গান বেছে চালানো যাবে।

### ℹ About, crash log, storage, history export
- Settings → **ℹ VM Player সম্পর্কে**: version, engine, license notice।
- App crash করলে log শুধু ফোনেই সেভ থাকে; Settings থেকে দেখা/পাঠানো/মোছা যায়
  (নিজে না পাঠালে কোথাও যায় না)।
- Settings-এ **storage হিসাব** (cache/app ফাইল কত জায়গা নিচ্ছে) আর
  **চালানোর history JSON export** (share করে পাঠানো যায়)।

## v2.0-তে যা যা এসেছিল ⚡

### ⚡ Power engine (libVLC) — সব format, সব codec
- Settings → **ভিডিও engine**: **Auto** (আগে Power, না চললে নিজে নিজে Built-in
  player-এ চলে যাবে — সেরা), **Power** (সবসময় VLC engine), **Built-in**
  (আগের হালকা player)। Default হলো Auto।
- Power engine-এ **MKV, AVI, FLV, MOV, TS, MPEG, 3GP, WebM** ভিডিও আর
  **AC3/DTS অডিও, WMA, FLAC, OPUS** — প্রায় সবই চলবে, ফোনের codec-এর উপর
  আর নির্ভর করতে হবে না। **Software decoding** আছে।
- **Decoder বেছে নেওয়া:** Auto / Hardware (battery কম) / Software (সব codec,
  battery বেশি) — Settings থেকে।
- **Audio output বেছে নেওয়া:** Auto / AAudio / OpenSL ES — Settings থেকে।
- **⏱ অডিও sync delay:** শব্দ আগে/পরে হলে ±2 সেকেন্ড পর্যন্ত মেলানো যায়
  (অডিও menu থেকে)। Subtitle delay-ও Power player-এ আছে।
- Dual Audio, বাইরের subtitle ফাইল, speed 0.25–4x, aspect ratio, pinch zoom,
  frame-step, sleep timer, screenshot, bookmark, PiP, ব্যাকগ্রাউন্ড অডিও,
  resume, gesture — সব Power player-এও আছে। Title-এর পাশে ⚡ দেখলে বুঝবেন
  Power engine চলছে।

### 🌐 Network: SMB / FTP / RTSP
- অনলাইন tab-এ এখন **smb://, ftp://, rtsp://, mms://** link-ও চলবে, যেমন
  `smb://192.168.0.10/Movies/movie.mkv` বা
  `ftp://user:password@192.168.0.10/movie.mp4`।
- **💾 সেভ করা network location:** link সেভ করে নাম দিয়ে রাখা যায়, এক tap-এ চলবে।
  ⚠ link-এর ভেতরে password থাকলে সেটা এই ফোনের app-private জায়গায় সেভ থাকবে।

### 📡 Cast (Chromecast / DLNA)
- Player-এর ওপরে **📡 Cast** button: একই Wi-Fi-তে থাকা TV/Chromecast/DLNA
  device খুঁজে সেখানে ভিডিও পাঠানো যায়, আবার ফোনে ফিরিয়েও আনা যায়।

### 🚗 Android Auto
- গাড়ির screen-এ VM Player দেখা যাবে: **সব গান / অ্যালবাম / শিল্পী / প্লেলিস্ট**
  browse করে গান চালানো, search, play/pause/next/prev/seek।
- শর্ত: ফোনের app-এ আগে একবার গানের permission দেওয়া থাকতে হবে।

### 🎵 Crossfade
- Settings → Crossfade: **বন্ধ / 2 / 3 / 5 / 8 / 12 সেকেন্ড**। এক গান শেষ
  হওয়ার আগেই পরের গান আস্তে আস্তে মিশে শুরু হবে। Crossfade চালু থাকলে
  gapless-এর বদলে crossfade হবে; বন্ধ থাকলে আগের gapless-ই চলবে।

### ✏ Metadata editing
- গান/ভিডিওতে লম্বা চাপ → **নাম/তথ্য বদলান**: নাম (আর গানে শিল্পী) বদলানো যায়।
  Android অনুমতি চাইলে Allow করতে হবে। এটা ফোনের media তথ্য বদলায়,
  ফাইলের ভেতরের tag নয়।

### 📦 APK কেন বড় হলো (সৎ কথা)
v1.1 ছিল মাত্র ~106 KB, v2.0 এখন **প্রায় 43 MB (44,971,729 bytes)**। কারণ Power engine (libVLC)-এর
native code ফোনের দুই ধরনের processor-এর (arm64 + armv7) জন্য APK-র ভেতরে
থাকতে হয় — এটাই সব format চালানোর দাম। VLC/MX Player-ও একই কারণে বড়।
হালকা version চাইলে আগের `ZenPlay-v1.1.apk` backup রাখা আছে, তবে তাতে
AVI/FLV/AC3/DTS/SMB/Cast চলবে না।

## v1.1-এ যা যা এসেছিল

### 🏠 Library / Home
- **Playlist:** বানানো, নাম বদলানো, মোছা; আইটেমে লম্বা চাপ দিয়ে playlist-এ যোগ;
  playlist চালালে queue হিসেবে পরপর চলবে; playlist থেকে আইটেম সরানো যায়
- **⭐ পছন্দ (Favorites):** ভিডিও/গানে star, আলাদা section
- **▶ চালিয়ে যান:** অর্ধেক দেখা ভিডিও, কোথা থেকে শুরু হবে দেখায়
- **🕘 সাম্প্রতিক:** সম্প্রতি চালানো ভিডিও/গান (Settings থেকে history মোছা যায়)
- **🆕 নতুন যোগ** আর **🔥 বেশি চলা** section
- **📁 ফোল্ডার** অনুযায়ী browsing (ভিডিও + গান); গানে **💿 অ্যালবাম,
  🎤 শিল্পী, 🎼 ধারা (genre)** অনুযায়ীও সাজানো যায়
- ভিডিওতে **▦ Grid / ☰ List** view; সাজানো: সাম্প্রতিক, নাম A→Z/Z→A, size,
  সময়, পুরোনো আগে
- **🙈 ফোল্ডার লুকানো:** private ফোল্ডার library থেকে লুকিয়ে রাখা যায়,
  Settings থেকে আবার দেখানো যায়
- লম্বা চাপে menu: চালাও, পছন্দ, playlist-এ যোগ, Play Next / Queue-তে যোগ (গান),
  **Share**, তথ্য (Info), ফোল্ডার লুকান

### 🎬 ভিডিও player
- Speed এখন **0.25x – 4x**
- **📐 Aspect ratio:** Fit / Fill / Stretch / 16:9 / 4:3
- **🔍 Pinch zoom** + zoom অবস্থায় টেনে pan; double tap-এ zoom reset
- **ফ্রেম ধরে ধরে** এগোনো/পেছানো (pause অবস্থায়, প্রায় এক ফ্রেম করে)
- **😴 Sleep timer:** 5/15/30/45/60/90 মিনিট
- **📸 Screenshot:** Pictures/VM Player ফোল্ডারে সেভ হয়
- **ℹ ভিডিওর তথ্য:** resolution, সময়, size, format, bitrate, FPS, codec/track তথ্য
- **Subtitle:** SRT-এর পাশাপাশি **ASS, SSA, VTT** ফাইলও চলবে;
  **subtitle delay** (±5s), size/রঙ (সাদা/হলুদ/সবুজ/আকাশি)/অবস্থান (ওপরে/নিচে)
- **🔖 Bookmark:** ভিডিওর যেকোনো জায়গা মনে রেখে পরে এক tap-এ সেখানে যাওয়া
- **Dual Audio** আগের মতোই; Settings-এ ডিফল্ট অডিও/subtitle ভাষা ঠিক করে দিলে
  মিল থাকা track নিজে নিজে বেছে নেবে
- Gesture (brightness/volume/double-tap seek), screen lock, PiP,
  ব্যাকগ্রাউন্ড অডিও, Resume — আগের সবই আছে

### 🎵 গান
- **🎚 Equalizer:** preset + প্রতিটা band-এর slider; **Bass Boost** আর
  **Virtualizer** slider — সেটিং মনে থাকে
- **🎤 Lyrics (.lrc):** গানের পাশে একই নামের .lrc থাকলে নিজে নিজে লোড হবে,
  না থাকলে ফাইল বেছে দেওয়া যায়; চলমান লাইন highlight হয়ে scroll হবে
- **📋 Queue view:** সামনে কী কী আছে দেখা, tap করে সেই গানে যাওয়া,
  লম্বা চাপে queue থেকে সরানো; library থেকে Play Next / Queue-তে যোগ
- **Gapless:** পরের গান আগে থেকে তৈরি থাকে, ফাঁক ছাড়াই বাজে
  (shuffle/repeat-one-এ স্বাভাবিকভাবে পরেরটা লোড হয়)
- **😴 Sleep timer**, **⏩ Speed ও Pitch** আলাদা আলাদা নিয়ন্ত্রণ
- Headphone খুললে গান নিজে থামবে; notification/lock screen নিয়ন্ত্রণ আগের মতোই

### ⚙ সেটিংস ও UI
- **Theme:** Dark / Light / **AMOLED Black**; **accent রঙ:** কমলা/সবুজ/নীল/বেগুনি/লাল
- **ভাষা:** বাংলা / English (মূল screen-এর লেখা বদলায়)
- ডিফল্ট speed, Auto-Resume, screen orientation (Auto/Landscape/Portrait/Sensor),
  ডিফল্ট অডিও/subtitle ভাষা, subtitle size/রঙ/অবস্থান
- Home-এ কোন section দেখাবে তা বেছে নেওয়া যায়
- লুকানো ফোল্ডার আবার দেখানো, history মোছা, cache পরিষ্কার
- **💾 Backup/Restore:** settings + playlist + পছন্দ + history JSON ফাইলে
  backup নেওয়া ও ফিরিয়ে আনা যায়
- **🔒 App Lock:** PIN দিয়ে lock (PIN hashed আকারে থাকে, app খোলার সময় চাইবে)

### 🌐 অনলাইন
- আগের মতোই: সরাসরি MP4/WebM/MP3/AAC/HLS (.m3u8) link, history,
  অন্য app থেকে "Open with VM Player"

## এখনো যা নেই / সীমিত (ভান করা হয়নি)

- **Android Automotive OS** (গাড়ির নিজের system) support নেই; Android Auto
  (ফোন থেকে গাড়ির screen) আছে, queue-সহ।
- Tag editing আর album art edit Android 7 (API 24/25)-এ হবে না
  (library-র সীমাবদ্ধতা) — সেখানে শুধু নাম/শিল্পী বদলানো যাবে।
  Album art WAV/WMA-তে বসানো যায় না।
- Network download HTTP/HTTPS/FTP/DLNA-তে হবে; **SMB download নেই**
  (শুধু চালানো), network-এ upload/মোছাও নেই।

## সৎ সীমাবদ্ধতা (আগে থেকে জেনে রাখুন)

- **Power engine-এ প্রায় সব format/codec চলবে** (MKV/AVI/FLV/WMA/AC3/DTSসহ),
  তবু নষ্ট ফাইল বা অসম্পূর্ণ download চলবে না। Auto mode-এ Power-এ না চললে
  Built-in player নিজে নিজে চেষ্টা করবে। Built-in engine বেছে নিলে আগের মতোই
  ফোনের codec-এর উপর নির্ভরশীল থাকবে।
- **Cast/Android Auto/SMB/DLNA browse/widget আসল device-এ test হয়নি** — TV, গাড়ি আর NAS-এ
  প্রথমবার চালিয়ে সমস্যা পেলে জানাবেন। Cast-এর জন্য TV আর ফোন একই Wi-Fi-তে
  থাকতে হবে।
- **YouTube/Facebook পেজের link চলবে না** — সরাসরি media/stream link লাগবে।
  DRM-সুরক্ষিত (Netflix ইত্যাদি) ভিডিও চলবে না।
- এই version এখনো **আসল ফোনে test করা হয়নি** — প্রথমবার চালিয়ে কোনো সমস্যা
  পেলে জানাবেন, ঠিক করে নতুন version দেওয়া হবে।
- Android 7.0 (API 24) বা তার উপরের ফোন লাগবে।
- নতুন permission: Wi-Fi multicast (Cast device খোঁজার জন্য)।

## Developer note

- Package: `app.zenplay.player` (rename-এর পরেও একই, update-এর জন্য), versionCode 16, versionName 3.3
- Pure Java; Built-in player = AndroidX Media3 ExoPlayer 1.4.1 (Apache-2.0, `libs/fetch-media3.sh`), Power player = libVLC 3.7.8,
  tag editing = JAudioTagger 3.0.1 (`libs/`, Maven Central থেকে, SHA-1 যাচাই করা;
  native lib শুধু arm64-v8a + armeabi-v7a)
- Build: `./build.sh` (JDK + Android SDK নেওয়া হয় `VM_TOOLS` থেকে;
  library না থাকলে আগে `libs/fetch-libvlc.sh` ও `libs/fetch-jaudiotagger.sh`)
- **License সতর্কতা:** libVLC ও JAudioTagger দুটোই LGPL লাইসেন্সের। নিজের
  ব্যবহারে সমস্যা নেই, কিন্তু app কখনো public করা হলে (Play Store/public
  download/বিক্রি) আগে `libs/README.md`-এর license note পড়তে হবে।
- **Publish অবস্থা (2026-12-26):** ফ্রি publish = শুধু GitHub (user-এর
  সিদ্ধান্ত; অন্য কোনো website-এর সঙ্গে app-এর কোনো যোগাযোগ থাকবে না)।
  Public repo live: https://github.com/optimizeprime75-dot/vm-player —
  `publish/repo/`-র 115টা ফাইল (source, README, PRIVACY.md, CHANGELOG.md,
  licenses/ LGPL/Apache পূর্ণ text + NOTICE, sanitized build.sh) push করা
  হয়েছে, commit `6ad7b739b00687ffad711758be1c459d3bf88724`
  ("VM Player v3.0 — initial public release"); keystore/password/secret/APK
  কিছুই repo-তে নেই, যাচাই করা। বাকি: GitHub release v3.0 + VMPlayer.apk
  asset upload (connector-এ release তৈরির tool নেই, web UI/browser দিয়ে
  হবে), release notes `publish/RELEASE-v3.0-notes.md`-এ তৈরি।
- Signing keystore: `keystore/` ফোল্ডারে private ভাবে রাখা — **কারো সঙ্গে share করবেন না**,
  পরের version গুলো একই key দিয়ে sign করতে হবে, নাহলে update install হবে না।
- আগের version-এর backup: `VMPlayer-v3.2.apk`, `VMPlayer-v3.1.apk`, `VMPlayer-v3.0.apk`, `VMPlayer-v2.9.apk`, `VMPlayer-v2.8.apk`, `ZenPlay-v2.7.apk`, `ZenPlay-v2.6.apk`, `ZenPlay-v2.5.apk`, `ZenPlay-v2.4.apk`, `ZenPlay-v2.3.apk`,
  `ZenPlay-v2.2.apk`, `ZenPlay-v2.1.apk`, `ZenPlay-v2.0.apk`,
  `ZenPlay-v1.1.apk` (হালকা, Power engine ছাড়া) ও `ZenPlay-v1.0.apk`

## Licence

VM Player is free software, licensed under the **GNU General
Public License v3.0 or later (GPL-3.0-or-later)** — see
[LICENSE](LICENSE). Third-party components keep their own
licences; see `licenses/NOTICE.md`.
