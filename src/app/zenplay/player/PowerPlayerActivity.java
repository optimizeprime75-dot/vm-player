package app.zenplay.player;

import android.app.Activity;
import android.app.PictureInPictureParams;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.content.ContentValues;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.MediaStore;
import android.util.Rational;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.ScaleGestureDetector;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.RendererDiscoverer;
import org.videolan.libvlc.RendererItem;
import org.videolan.libvlc.interfaces.IMedia;
import org.videolan.libvlc.interfaces.IVLCVout;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Power engine player (libVLC): software decoding, virtually all formats
 * (MKV/AVI/FLV/WMA/AC3/DTS...), SMB/FTP/RTSP network streams, audio/subtitle
 * delay, renderer (Chromecast/DLNA) discovery. Falls back to the built-in
 * framework player (PlayerActivity) in Auto mode when playback fails.
 */
public class PowerPlayerActivity extends Activity {
    private static final int REQ_SUB = 71;
    // Host for PowerBgService notification controls (v2.1). Weak via
    // explicit clear in onDestroy; service checks for null/dead host.
    private static PowerPlayerActivity hostInstance;
    public static PowerPlayerActivity bgHost() { return hostInstance; }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private LibVLC libVlc;
    private ParcelFileDescriptor mediaFd;
    private MediaPlayer player;
    private Media media;
    private boolean viewsAttached = false;
    private boolean everPlayed = false;
    private boolean wantPlaying = false;
    private boolean stopping = false;
    private boolean locked = false;
    private Boolean manualLandscape; // null = follow setting/video
    private boolean bgAudio = false;
    private boolean controlsVisible = true;
    private boolean seeking = false;
    private boolean historyRecorded = false;
    private boolean resumeApplied = false;
    private int pendingStartPos = 0;
    private int videoW = 0, videoH = 0;
    private float speed = 1f;
    private String engineMode = "auto";
    private int generation = 0;
    // v3.0 engine switch + subtitle dialogue list
    private final ArrayList<Subtitles.Cue> cues = new ArrayList<>();
    private String externalSubUri = null;
    private long subDelayMs = 0;
    private boolean startPaused = false;
    private String pendingSubtitleUri = null;
    private String pendingAudioName = null, pendingSubName = null;
    private boolean switchStateApplied = false;
    private boolean savedTracksApplied = false; // v4.0.2 per-video choice
    // v4.0.4 subtitle size: freetype options bake into the LibVLC
    // instance when its text renderer module first loads, so a
    // size change must recreate the instance (media options on a
    // live instance are ignored - user at 26 still saw small).
    private int appliedSubSize = -1;
    private boolean instanceRecreated = false;
    private boolean recreatingEngine = false;
    private String measuredUri = null;
    // v4.0.4 Power regression guard: if playback never starts,
    // retry once with plain LibVLC options (no subtitle-size
    // options) before any fallback - playing beats font size.
    private boolean plainMode = false;
    private boolean plainRetryDone = false;
    private boolean playingDiagDone = false;
    // v4.0.5: Power subtitles are rendered by OUR overlay, not
    // VLC freetype (size stayed small on the user's A04s at
    // every setting while Built-in grew). Embedded text cues
    // are extracted from the container (EmbeddedSubtitles),
    // VLC spu is switched off, and the same pill TextView as
    // Built-in draws cues at the exact sp size, live.
    private TextView subtitleView;
    private SubtitleDrag subtitleDrag; // v4.0.9
    private boolean overlayActive = false;
    private int overlayOrdinal = -1;
    private int overlaySpuId = -1;
    private String overlayLabel = "";
    private String cuesForUri = null;
    private String lastOverlayText = null;
    private boolean subOffChosen = false;
    private boolean vlcSubFallback = false;
    private int subGen = 0;
    // v4.0.6: overlay trigger diagnostics. Device log v4.0.5
    // had NO overlay/fallback line at all: adoption ran only
    // once on the first Playing event, before VLC had
    // enumerated/selected the subtitle track, and never again.
    private boolean extractionInFlight = false;
    // v4.2.7: overlay engagement must be guaranteed, not
    // one-shot. Fallback is retryable, extraction has a
    // stuck timeout, and a container probe (independent of
    // VLC track enumeration) can engage the overlay.
    private long extractionStartedMs = 0;
    private long lastProbeMs = 0;
    private int probeAttempts = 0;
    private int fallbackRetries = 0;
    private boolean savedAudioApplied = false;
    private long lastAdoptCheckMs = 0;
    private long playbackStartedMs = 0;
    private int adoptAttempts = 0;
    private String subDiagState = "not started";
    private String subDiagDetail = "";
    private String overlaySource = "";
    private String lastSourceError = "";
    private static final java.util.LinkedHashMap<String,
            ArrayList<Subtitles.Cue>> CUE_CACHE =
            new java.util.LinkedHashMap<String,
                    ArrayList<Subtitles.Cue>>(8, 0.75f, true) {
                @Override protected boolean removeEldestEntry(
                        java.util.Map.Entry<String,
                                ArrayList<Subtitles.Cue>> e) {
                    return size() > 4;
                }
            };

    private ArrayList<MediaItem> queue = new ArrayList<>();
    private int index = 0;
    private MediaItem item;

    private SurfaceView videoSurface, subSurface;
    private FrameLayout controls;
    private TextView titleView, curTime, totalTime, gestureLabel;
    private SideIndicator brightBar, volumeBar;
    private SeekSideIndicator seekIndicator;
    // v3.2 loop guard: true when this Power session came from an
    // Auto switch out of Built-in (or a manual switch), so a Power
    // failure shows the error dialog instead of bouncing back.
    private boolean autoSwitchDone = false;
    private SeekBar seek;
    private android.widget.ImageButton playBtn, unlockBtn;
    private Button speedBtn;
    private ProgressBar buffering;

    private Store store;
    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private boolean focusHeld = false;
    private PowerManager.WakeLock wakeLock;
    private String aspectMode = AspectMode.AUTO;
    private float zoomScale = 1f, panX = 0f, panY = 0f;
    private final Handler sleepHandler = new Handler(Looper.getMainLooper());
    private Runnable sleepRunnable;
    private long sleepAtMs = 0;
    private int saveCounter = 0;
    private Gestures gestures = new Gestures();
    private long abA = -1, abB = -1; // A-B repeat points (ms), -1 = unset
    private boolean boostActive = false;
    private float speedBeforeBoost = 1f;

    private final ArrayList<RendererDiscoverer> discoverers = new ArrayList<>();
    private final ArrayList<RendererItem> renderers = new ArrayList<>();
    private RendererItem activeRenderer;
    private WifiManager.MulticastLock multicastLock;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            tick();
            ui.postDelayed(this, 250);
        }
    };
    private final Runnable hideControls = () -> setControlsVisible(false);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.install(this);
        Ui.init(this);
        aspectMode = AspectMode.get(this);
        Ui.applyDirection(this);
        store = new Store(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        SharedPreferences p = getSharedPreferences("settings", MODE_PRIVATE);
        speed = p.getFloat("speed", 1f);
        gestures = Gestures.load(this);
        engineMode = p.getString("engine", "auto");
        autoSwitchDone = getIntent() != null
                && getIntent().getBooleanExtra("autoSwitchDone", false);
        pendingStartPos = getIntent() == null ? 0 : getIntent().getIntExtra("startPos", 0);

        Intent intent = getIntent();
        if (intent != null && Intent.ACTION_VIEW.equals(intent.getAction())
                && intent.getData() != null) {
            String uri = intent.getData().toString();
            String title = uri;
            try {
                String seg = intent.getData().getLastPathSegment();
                if (seg != null && !seg.isEmpty()) title = Uri.decode(seg);
            } catch (Exception ignored) {}
            queue = new ArrayList<>();
            queue.add(new MediaItem(uri, title, "", 0, 0, 0, true));
            index = 0;
        } else {
            queue = new ArrayList<>(QueueHolder.videoQueue);
            index = QueueHolder.videoIndex;
        }
        if (queue.isEmpty()) {
            Toast.makeText(this, Lang.tr("চালানোর মতো কিছু পাওয়া যায়নি"), Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (index < 0 || index >= queue.size()) index = 0;
        item = queue.get(index);

        hostInstance = this;
        EngineSwitch.end();
        EngineSwitch.State sw = EngineSwitch.take();
        if (sw != null) {
            speed = sw.speed;
            startPaused = sw.paused;
            subDelayMs = sw.subtitleDelayMs;
            pendingSubtitleUri = sw.subtitleUri;
            pendingAudioName = sw.audioTrackName;
            pendingSubName = sw.subTrackName;
        }
        buildUi();
        immersive();
        initEngine();
    }

    // ---------- Engine ----------
    private void initEngine() {
        appliedSubSize = SubSize.get(this);
        buffering.setVisibility(View.VISIBLE);
        final long switchT0 = EngineSwitch.switchStartedAtMs;
        // v3.6.2 fast switch: a pre-warmed LibVLC skips the cold
        // native init entirely - straight to MediaPlayer + play.
        LibVLC warm = plainMode ? null : VlcPrewarm.take(this);
        if (warm != null) {
            getSharedPreferences("settings", MODE_PRIVATE).edit()
                    .putBoolean("powerInitInProgress", true).apply();
            libVlc = warm;
            try {
                player = new MediaPlayer(libVlc);
                player.setEventListener(event -> ui.post(() -> {
                    try { onPlayerEvent(event); } catch (Throwable ignored) {}
                }));
                attachViews();
                CrashLog.note(this, "vlc init ok: warm plain=" + plainMode
                        + " subSize=" + appliedSubSize);
                startPlayback(pendingStartPos);
                pendingStartPos = 0;
                if (switchT0 > 0) {
                    CrashLog.note(this, "power switch (prewarmed) play called in "
                            + (System.currentTimeMillis() - switchT0) + "ms");
                }
                return;
            } catch (Throwable t) {
                libVlc = null;
                player = null;
                // fall through to the cold path below
            }
        }
        // Safe-mode marker: if the process dies while the Power engine
        // is starting/playing, the next launch falls back to Built-in.
        getSharedPreferences("settings", MODE_PRIVATE).edit()
                .putBoolean("powerInitInProgress", true).apply();
        final int gen = generation;
        new Thread(() -> {
            LibVLC vlc = null;
            String error = null;
            // v3.0: never create a LibVLC while the previous player
            // instance is still releasing one natively (rapid engine
            // switching crashed there). Teardown holds the same lock.
            boolean lockHeld = false;
            try {
                lockHeld = EngineSwitch.VLC_LOCK.tryLock(5,
                        java.util.concurrent.TimeUnit.SECONDS);
                if (!lockHeld) CrashLog.note(getApplicationContext(),
                        "vlc init: previous teardown slow, proceeding");
            } catch (InterruptedException ignored) {}
            try {
                vlc = new LibVLC(getApplicationContext(),
                        VlcPrewarm.options(getApplicationContext(), plainMode));
            } catch (Throwable t) {
                error = String.valueOf(t);
            } finally {
                if (lockHeld) EngineSwitch.VLC_LOCK.unlock();
            }
            final LibVLC fvlc = vlc;
            final String ferror = error;
            ui.post(() -> {
                if (isFinishing() || isDestroyed() || gen != generation) {
                    if (fvlc != null) {
                        new Thread(() -> {
                            EngineSwitch.VLC_LOCK.lock();
                            try { fvlc.release(); } catch (Exception ignored) {}
                            finally { EngineSwitch.VLC_LOCK.unlock(); }
                        }).start();
                    }
                    return;
                }
                if (fvlc == null) {
                    onEngineFailure(Lang.tr("Power engine চালু করা গেল না: ") + ferror);
                    return;
                }
                libVlc = fvlc;
                try {
                    player = new MediaPlayer(libVlc);
                    player.setEventListener(event -> ui.post(() -> {
                        try { onPlayerEvent(event); } catch (Throwable ignored) {}
                    }));
                    attachViews();
                    CrashLog.note(this, "vlc init ok: cold plain="
                            + plainMode + " subSize=" + appliedSubSize);
                    startPlayback(pendingStartPos);
                } catch (Throwable t) {
                    onEngineFailure(Lang.tr("Power engine চালু করা গেল না: ") + t);
                }
                pendingStartPos = 0;
            });
        }).start();
    }

    private void attachViews() {
        if (player == null || viewsAttached) return;
        try {
            IVLCVout vout = player.getVLCVout();
            vout.setVideoView(videoSurface);
            vout.setSubtitlesView(subSurface);
            vout.attachViews((v, width, height, visibleWidth, visibleHeight, sarNum, sarDen) -> {
                if (width > 0 && height > 0) {
                    videoW = width;
                    videoH = height;
                    measuredUri = item == null ? null : item.uri;
                    ui.post(() -> {
                        videoSurface.setVisibility(View.VISIBLE);
                        // v4.0.7: never GONE subSurface (black video)
                        subSurface.setVisibility(View.VISIBLE);
                        if (!isInPip()) applyOrientation(width, height);
                        adjustSurfaceSize();
                    });
                }
            });
            viewsAttached = true;
        } catch (Throwable ignored) { viewsAttached = false; }
    }

    private void detachViews() {
        if (player == null || !viewsAttached) return;
        try { player.getVLCVout().detachViews(); } catch (Exception ignored) {}
        viewsAttached = false;
    }

    /**
     * v4.0.4: subtitle size change while playing. The freetype
     * text renderer reads its config once when the module loads
     * inside a LibVLC instance; restarting only the media on the
     * same instance (v4.0.2/v4.0.3) left the old size in place -
     * user selected 26 and subtitles stayed small. Tear the
     * whole instance down (background, VLC_LOCK, like onDestroy)
     * and build a fresh one with the new options, preserving
     * position, pause state, speed and saved track choices.
     */
    private void recreateEngineForSubtitleSize() {
        plainMode = false;
        plainRetryDone = false;
        recreateEngine(false);
    }

    private void recreateEngine(boolean plain) {
        plainMode = plain;
        if (recreatingEngine || isFinishing()) return;
        recreatingEngine = true;
        instanceRecreated = true;
        final int pos = (int) Math.max(0, safeTime());
        startPaused = !safePlaying();
        pendingStartPos = pos;
        generation++;
        stopping = true;
        buffering.setVisibility(View.VISIBLE);
        final MediaPlayer deadPlayer = player;
        final Media deadMedia = media;
        final LibVLC deadVlc = libVlc;
        final ParcelFileDescriptor deadFd = mediaFd;
        player = null;
        media = null;
        libVlc = null;
        mediaFd = null;
        if (deadPlayer != null) {
            try { deadPlayer.setEventListener(null); } catch (Exception ignored) {}
            if (viewsAttached) {
                try { deadPlayer.getVLCVout().detachViews(); }
                catch (Exception ignored) {}
                viewsAttached = false;
            }
        }
        CrashLog.note(this, "subtitle size: recreating LibVLC instance"
                + " subSize=" + SubSize.get(this)
                + " wasApplied=" + appliedSubSize + " pos=" + pos);
        new Thread(() -> {
            EngineSwitch.VLC_LOCK.lock();
            try {
                if (deadPlayer != null) {
                    try { deadPlayer.stop(); } catch (Exception ignored) {}
                    try { deadPlayer.release(); } catch (Exception ignored) {}
                }
                if (deadMedia != null) {
                    try { deadMedia.release(); } catch (Exception ignored) {}
                }
                if (deadFd != null) {
                    try { deadFd.close(); } catch (Exception ignored) {}
                }
                if (deadVlc != null) {
                    try { deadVlc.release(); } catch (Exception ignored) {}
                }
            } finally {
                EngineSwitch.VLC_LOCK.unlock();
            }
            ui.post(() -> {
                recreatingEngine = false;
                if (isFinishing() || isDestroyed()) return;
                stopping = false;
                initEngine();
            });
        }, "vlc-recreate-subtitle").start();
    }

    private void startPlayback(int startPosOverride) {
        if (player == null || libVlc == null) return;
        generation++;
        final int gen = generation;
        stopping = false;
        abA = -1; abB = -1;
        if (everPlayed) {
            // Moving to another queue item: previous file's subtitle
            // slave/cues do not carry over. Same uri (engine
            // recreate) keeps extracted cues + overlay state.
            if (item == null || !item.uri.equals(cuesForUri)) {
                cues.clear();
                cuesForUri = null;
                externalSubUri = null;
                overlayActive = false;
                overlayOrdinal = -1;
                overlaySpuId = -1;
                subOffChosen = false;
                vlcSubFallback = false;
                extractionInFlight = false;
                overlaySource = "";
                subDiagState = "not started";
                subDiagDetail = "";
                probeAttempts = 0;
                fallbackRetries = 0;
                lastProbeMs = 0;
                subGen++;
                setSubtitleText("");
            }
            switchStateApplied = true;
        }
        everPlayed = false;
        historyRecorded = false;
        resumeApplied = false;
        savedTracksApplied = false;
        savedAudioApplied = false;
        adoptAttempts = 0;
        lastAdoptCheckMs = 0;
        playbackStartedMs = System.currentTimeMillis();
        if (!overlayActive && !vlcSubFallback && !subOffChosen) {
            subDiagState = "waiting for subtitle track";
            subDiagDetail = "";
        }
        CrashLog.note(this, "subtitle overlay trigger: start"
                + " uriScheme=" + Uri.parse(item.uri).getScheme()
                + " overlayActive=" + overlayActive
                + " fallback=" + vlcSubFallback
                + " subSize=" + SubSize.get(this));
        pendingStartPos = startPosOverride;
        titleView.setText(item.title);
        buffering.setVisibility(View.VISIBLE);
        videoSurface.setVisibility(View.VISIBLE);
        subSurface.setVisibility(View.VISIBLE);
        resetZoom();
        updatePlayIcon(true);

        if (!viewsAttached) attachViews();
        try { player.stop(); } catch (Exception ignored) {}
        if (media != null) {
            try { media.release(); } catch (Exception ignored) {}
            media = null;
        }
        closeMediaFd();
        try {
            media = openMedia(item);
            String decoder = getSharedPreferences("settings", MODE_PRIVATE)
                    .getString("decoder", "auto");
            if ("software".equals(decoder)) media.setHWDecoderEnabled(false, false);
            else if ("hardware".equals(decoder)) media.setHWDecoderEnabled(true, true);
            else media.setHWDecoderEnabled(true, false);
            String scheme2 = Uri.parse(item.uri).getScheme();
            boolean local2 = scheme2 == null || "content".equals(scheme2)
                    || "file".equals(scheme2);
            // v3.6.2: local files need almost no cache - start fast.
            media.addOption(local2 ? ":file-caching=300"
                    : ":network-caching=2000");
            // v4.0.2: subtitle size for VLC-rendered subtitles
            // (embedded + external), from the shared setting.
            int subSize = SubSize.get(this);
            if (!plainMode) {
                media.addOption(":freetype-rel-fontsize="
                        + TrackChoice.freetypeRelFontSize(subSize));
                media.addOption(":sub-text-scale="
                        + TrackChoice.subTextScale(subSize));
            }
            // v4.0.8: no subtitle background in ANY mode, plain
            // retry included (it previously got VLC defaults,
            // which draw a background box).
            media.addOption(":freetype-background-opacity=0");
            media.addOption(":freetype-background-color=0");
            media.addOption(":freetype-outline-thickness=2");
            media.addOption(":freetype-shadow-opacity=180");
            // v4.0.4: absolute pixel size (overrides relative in
            // libVLC) when this file's frame height is known, so
            // the proportion is exact for this video.
            int fontPx = 0;
            if (!plainMode) {
                // v4.0.6: videoH is 0 at media-set time (vout
                // callback comes later), so the absolute size
                // was never applied (diag freetypeFontPx=0).
                // Always set it; helper defaults to 808p when
                // the real height is not measured yet.
                int knownH = (videoH > 0 && item.uri != null
                        && item.uri.equals(measuredUri)) ? videoH : 0;
                fontPx = TrackChoice.freetypeFontSizePx(subSize, knownH);
                media.addOption(":freetype-fontsize=" + fontPx);
            }
            CrashLog.note(this, "subtitle size diag: subSize=" + subSize
                    + " appliedSubSize=" + appliedSubSize
                    + " freetypeRel="
                    + TrackChoice.freetypeRelFontSize(subSize)
                    + " freetypeFontPx=" + fontPx
                    + " videoH=" + videoH
                    + " subTextScale="
                    + TrackChoice.subTextScale(subSize)
                    + " instanceRecreated=" + instanceRecreated
                    + " plainMode=" + plainMode);
            // Switch/resume position goes in as start-time so VLC
            // begins there directly instead of play-then-seek.
            if (startPosOverride > 0) {
                media.addOption(":start-time="
                        + (startPosOverride / 1000));
                resumeApplied = true;
            }
            player.setMedia(media);
            // v4.2.7: probe the container directly for embedded
            // text subtitles shortly after start, without
            // waiting for VLC to enumerate/select a spu track
            // (that dependency left VLC's small rendering in
            // place: size select did nothing, drag impossible).
            final String probeUri = item.uri;
            ui.postDelayed(() -> {
                if (!isFinishing() && item != null
                        && probeUri.equals(item.uri)) {
                    probeEmbeddedSubtitles("start");
                }
            }, 900);
            CrashLog.note(this, "vlc media set: plain=" + plainMode
                    + " startPos=" + startPosOverride);
            requestFocus();
            player.play();
            applySpeed();
        } catch (Throwable t) {
            onEngineFailure(Lang.tr("চালানো শুরু করা গেল না: ") + t);
            return;
        }
        ui.removeCallbacks(ticker);
        ui.post(ticker);
        setControlsVisible(true);
        scheduleHide();
        // Watchdog (v2.2, was 25s): local files must start within 6s,
        // network streams within 12s, else fall back / show error.
        String scheme = Uri.parse(item.uri).getScheme();
        boolean network = scheme != null && !"content".equals(scheme)
                && !"file".equals(scheme);
        ui.postDelayed(() -> {
            if (gen == generation && !everPlayed && !isFinishing() && !stopping) {
                if (!plainRetryDone && !plainMode) {
                    plainRetryDone = true;
                    CrashLog.note(this, "power watchdog: retry plain options");
                    recreateEngine(true);
                } else if ("auto".equals(engineMode) && !autoSwitchDone) {
                    fallbackToBuiltin(Lang.tr("Power engine-এ চালু হলো না, Built-in player দিয়ে চেষ্টা হচ্ছে…"));
                } else {
                    buffering.setVisibility(View.GONE);
                    showError();
                }
            }
        }, network ? 12000 : 6000);
    }

    private Media openMedia(MediaItem it) {
        Uri uri = Uri.parse(it.uri);
        String scheme = uri.getScheme();
        // ROOT-CAUSE FIX (v2.2): local library items are content://
        // MediaStore URIs. The raw DATA file path is NOT readable under
        // scoped storage (Android 11+) for media owned by other apps,
        // so handing VLC the file path made local videos fail/hang.
        // Open a file descriptor through ContentResolver (permission
        // granted via READ_MEDIA_*) and give VLC the descriptor.
        if ("content".equals(scheme)) {
            try {
                closeMediaFd();
                mediaFd = getContentResolver().openFileDescriptor(uri, "r");
                if (mediaFd != null) {
                    return new Media(libVlc, mediaFd.getFileDescriptor());
                }
            } catch (Throwable ignored) {}
        }
        if (("file".equals(scheme) || scheme == null)
                && it.path != null && !it.path.isEmpty()) {
            File f = new File(it.path);
            if (f.exists() && f.canRead()) return new Media(libVlc, Uri.fromFile(f));
        }
        // http(s)/smb/ftp/rtsp/mms and anything else: pass through.
        return new Media(libVlc, uri);
    }

    private void closeMediaFd() {
        if (mediaFd != null) {
            try { mediaFd.close(); } catch (Exception ignored) {}
            mediaFd = null;
        }
    }

    private void onPlayerEvent(MediaPlayer.Event event) {
        if (isFinishing()) return;
        switch (event.type) {
            case MediaPlayer.Event.Playing:
                if (!playingDiagDone) {
                    playingDiagDone = true;
                    CrashLog.note(this, "vlc playing event: plain="
                            + plainMode + " subSize=" + SubSize.get(this));
                }
                everPlayed = true;
                applyVolumeBoost();
                getSharedPreferences("settings", MODE_PRIVATE).edit()
                        .putBoolean("powerInitInProgress", false).apply();
                buffering.setVisibility(View.GONE);
                updatePlayIcon(true);
                if (!historyRecorded) {
                    historyRecorded = true;
                    store.addHistory(item);
                }
                if (!resumeApplied) {
                    resumeApplied = true;
                    long dur = safeLength();
                    int startPos = pendingStartPos;
                    pendingStartPos = 0;
                    if (startPos <= 0) startPos = resumePosition(dur);
                    if (startPos > 0) {
                        try { player.setTime(startPos); } catch (Exception ignored) {}
                        Toast.makeText(this, Lang.tr("যেখানে থামিয়েছিলেন সেখান থেকে চালু হলো (")
                                + Ui.fmtTime(startPos) + ")", Toast.LENGTH_SHORT).show();
                    }
                }
                applyDefaultTracks();
                applySwitchState();
                applySavedTracks();
                if (overlayActive) {
                    // Engine recreate re-enables VLC's own spu;
                    // our overlay is drawing, keep VLC's off.
                    try { player.setSpuTrack(-1); }
                    catch (Exception ignored) {}
                    if (subSurface != null)
                        subSurface.setVisibility(View.VISIBLE);
                } else {
                    adoptVlcSubtitle();
                }
                        if (startPaused) {
                    startPaused = false;
                    try { player.pause(); } catch (Exception ignored) {}
                    updatePlayIcon(false);
                    setControlsVisible(true);
                }
                break;
            case MediaPlayer.Event.Paused:
                updatePlayIcon(false);
                break;
            case MediaPlayer.Event.Buffering:
                buffering.setVisibility(event.getBuffering() < 100f
                        ? View.VISIBLE : View.GONE);
                break;
            case MediaPlayer.Event.EndReached:
                if (stopping) break;
                clearResume();
                if (index + 1 < queue.size()) playIndex(index + 1);
                else {
                    updatePlayIcon(false);
                    setControlsVisible(true);
                }
                break;
            case MediaPlayer.Event.EncounteredError:
                buffering.setVisibility(View.GONE);
                CrashLog.note(this, "vlc encountered error: plain="
                        + plainMode + " everPlayed=" + everPlayed);
                if (!everPlayed && !plainRetryDone && !plainMode) {
                    plainRetryDone = true;
                    recreateEngine(true);
                } else if ("auto".equals(engineMode) && !autoSwitchDone && !everPlayed) {
                    fallbackToBuiltin(Lang.tr("Power engine-এ চলল না, Built-in player দিয়ে চেষ্টা হচ্ছে…"));
                } else {
                    showError();
                }
                break;
            default:
                break;
        }
    }

    private void onEngineFailure(String msg) {
        buffering.setVisibility(View.GONE);
        if ("auto".equals(engineMode) && !autoSwitchDone) {
            fallbackToBuiltin(msg + Lang.tr("\nBuilt-in player দিয়ে চেষ্টা হচ্ছে…"));
        } else {
            Ui.dialog(this)
                    .setTitle(Lang.tr("Power engine সমস্যা "))
                    .setMessage(msg)
                    .setPositiveButton(Lang.tr("Built-in player দিয়ে চালান"), (d, w) -> fallbackToBuiltin(null))
                    .setNegativeButton(Lang.tr("পেছনে যান"), (d, w) -> finish())
                    .show();
        }
    }

    private void fallbackToBuiltin(String toast) {
        if (isFinishing() || isDestroyed()) return;
        if (!EngineSwitch.begin(this, "power", "builtin")) {
            // A switch just happened; an auto-fallback racing it must
            // not be lost - retry once after the debounce window.
            if (toast != null) {
                ui.postDelayed(() -> {
                    if (!isFinishing() && !isDestroyed() && !everPlayed) {
                        fallbackToBuiltin(toast);
                    }
                }, 1400);
            }
            return;
        }
        try {
            if (toast != null) Toast.makeText(this, toast, Toast.LENGTH_LONG).show();
            // Intentional switch: the safe-mode marker must not stay
            // set, or the next Auto launch forces Built-in (v3.0 fix).
            getSharedPreferences("settings", MODE_PRIVATE).edit()
                    .putBoolean("powerInitInProgress", false).apply();
            EngineSwitch.State st = new EngineSwitch.State();
            st.positionMs = safeTime();
            st.paused = !safePlaying();
            st.speed = speed;
            st.subtitleUri = externalSubUri;
            st.subtitleDelayMs = subDelayMs;
            try {
                int aid = player == null ? -1 : player.getAudioTrack();
                MediaPlayer.TrackDescription[] at =
                        player == null ? null : player.getAudioTracks();
                if (at != null) for (MediaPlayer.TrackDescription t : at) {
                    if (t.id == aid) { st.audioTrackName = t.name; break; }
                }
                int sid = player == null ? -1 : player.getSpuTrack();
                MediaPlayer.TrackDescription[] sp =
                        player == null ? null : player.getSpuTracks();
                if (overlayActive && externalSubUri == null
                        && !overlayLabel.isEmpty()) {
                    st.subTrackName = overlayLabel;
                } else if (sp != null && externalSubUri == null) {
                    for (MediaPlayer.TrackDescription t : sp) {
                        if (t.id == sid) { st.subTrackName = t.name; break; }
                    }
                }
            } catch (Exception ignored) {}
            EngineSwitch.put(st);
            QueueHolder.videoQueue = new ArrayList<>(queue);
            QueueHolder.videoIndex = index;
            saveResume();
            Intent i = new Intent(this, PlayerActivity.class);
            i.putExtra("forceBuiltin", true);
            i.putExtra("autoSwitchDone", true); // loop guard (v3.2)
            if (st.positionMs > 0) i.putExtra("startPos", (int) st.positionMs);
            startActivity(i);
            finish();
        } catch (Throwable t) {
            EngineSwitch.clear();
            CrashLog.note(this, "engine switch power->builtin failed: " + t);
            Toast.makeText(this, Lang.t("switch_failed"), Toast.LENGTH_LONG).show();
        }
    }

    /** Restore subtitle file/delay and track choices after a switch. */
    private void applySwitchState() {
        if (switchStateApplied || player == null) return;
        switchStateApplied = true;
        if (pendingSubtitleUri != null) {
            loadExternalSubtitle(Uri.parse(pendingSubtitleUri), true);
            pendingSubtitleUri = null;
        }
        if (subDelayMs != 0) {
            try { player.setSpuDelay(subDelayMs); } catch (Exception ignored) {}
        }
        if (pendingAudioName != null) {
            try {
                MediaPlayer.TrackDescription[] at = player.getAudioTracks();
                if (at != null) for (MediaPlayer.TrackDescription t : at) {
                    if (t.name != null && (t.name.equals(pendingAudioName)
                            || t.name.toLowerCase(Locale.US).contains(
                                    pendingAudioName.toLowerCase(Locale.US)))) {
                        player.setAudioTrack(t.id);
                        break;
                    }
                }
            } catch (Exception ignored) {}
            pendingAudioName = null;
        }
        if (pendingSubName != null && externalSubUri == null) {
            try {
                MediaPlayer.TrackDescription[] sp = player.getSpuTracks();
                int ordinal = -1;
                if (sp != null) for (MediaPlayer.TrackDescription t : sp) {
                    if (t.id < 0) continue;
                    ordinal++;
                    if (t.name != null && (t.name.equals(pendingSubName)
                            || t.name.toLowerCase(Locale.US).contains(
                                    pendingSubName.toLowerCase(Locale.US)))) {
                        selectEmbeddedSubtitle(ordinal, t.id, t.name, true);
                        break;
                    }
                }
            } catch (Exception ignored) {}
            pendingSubName = null;
        }
    }

    private void showEngineDialog() {
        Ui.showSideChoice(this, Lang.t("video_engine"), R.drawable.ic_engine,
                new String[]{"Power (VLC)", "Built-in"}, 0, which -> {
                    if (which == 1) fallbackToBuiltin(null);
                    scheduleHide();
                });
    }

    private void showSubtitleLines() {
        if (cues.isEmpty()) {
            Toast.makeText(this, Lang.t("load_subtitle_first"), Toast.LENGTH_SHORT).show();
            return;
        }
        SubtitleLines.show(this, new ArrayList<>(cues), new SubtitleLines.Host() {
            @Override public long positionMs() { return safeTime(); }
            @Override public long delayMs() { return subDelayMs; }
            @Override public void seekTo(long posMs) {
                if (player == null) return;
                try {
                    player.setTime(Math.max(0, posMs));
                    if (!safePlaying()) {
                        requestFocus();
                        player.play();
                        updatePlayIcon(true);
                    }
                } catch (Exception ignored) {}
            }
        });
    }

    /**
     * v4.0.5: external subtitle cues are parsed and drawn by
     * our overlay at the exact size (no VLC slave rendering).
     * Only if parsing yields nothing do we hand the file to
     * libVLC as before, so a subtitle never silently vanishes.
     */
    private void loadExternalSubtitle(final Uri uri, final boolean quiet) {
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {}
        final int gen = ++subGen;
        final String forUri = item == null ? null : item.uri;
        new Thread(() -> {
            ArrayList<Subtitles.Cue> parsed = new ArrayList<>();
            try {
                java.io.InputStream in = getContentResolver().openInputStream(uri);
                if (in != null) {
                    java.io.BufferedReader br = new java.io.BufferedReader(
                            new java.io.InputStreamReader(in,
                                    java.nio.charset.StandardCharsets.UTF_8));
                    ArrayList<String> lines = new ArrayList<>();
                    String line;
                    while ((line = br.readLine()) != null) lines.add(line);
                    br.close();
                    parsed = Subtitles.parse(lines);
                }
            } catch (Exception ignored) {}
            final ArrayList<Subtitles.Cue> fp = parsed;
            ui.post(() -> {
                if (gen != subGen || isFinishing() || isDestroyed()) return;
                if (item == null || !item.uri.equals(forUri)) return;
                externalSubUri = uri.toString();
                subOffChosen = false;
                overlayOrdinal = -1;
                overlaySpuId = -1;
                if (!fp.isEmpty()) {
                    activateOverlay(fp, "external");
                    if (!quiet) Toast.makeText(this,
                            Lang.tr("Subtitle চালু হলো "),
                            Toast.LENGTH_SHORT).show();
                } else {
                    // Fallback: VLC renders the slave file itself.
                    overlayActive = false;
                    extractionInFlight = false;
                    vlcSubFallback = true;
                    subDiagState = "VLC fallback";
                    subDiagDetail = "external parse empty";
                    if (subSurface != null)
                        subSurface.setVisibility(View.VISIBLE);
                    setSubtitleText("");
                    boolean ok = false;
                    if (player != null) {
                        try { ok = player.addSlave(0, uri, true); }
                        catch (Exception ignored) {}
                        if (subDelayMs != 0) {
                            try { player.setSpuDelay(subDelayMs); }
                            catch (Exception ignored) {}
                        }
                    }
                    CrashLog.note(this, "subtitle overlay fallback:"
                            + " source=external-parse-empty vlcSlave="
                            + ok + " subSize=" + SubSize.get(this));
                    if (!quiet) Toast.makeText(this, ok
                            ? Lang.tr("Subtitle চালু হলো ")
                            : Lang.tr("এই subtitle ফাইল চালানো গেল না"),
                            Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }

    // ---------- v4.0.5 own subtitle overlay (Power) ----------

    // v4.2.8: persistent disk cue cache. Extraction from a
    // 2.9GB MKV took 20-49s and the memory cache died with
    // the app, so every reopen showed VLC small text while
    // size/drag did nothing. Disk cache engages in <1s.
    private java.io.File cueCacheFile(String key) {
        try {
            java.security.MessageDigest md =
                    java.security.MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest(key.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format("%02x", b));
            java.io.File dir = new java.io.File(getCacheDir(), "subcues");
            if (!dir.exists()) dir.mkdirs();
            return new java.io.File(dir, sb.toString() + ".txt");
        } catch (Exception e) { return null; }
    }
    private ArrayList<Subtitles.Cue> loadDiskCues(String key) {
        java.io.File f = cueCacheFile(key);
        if (f == null || !f.isFile() || f.length() == 0) return null;
        try {
            java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(
                            new java.io.FileInputStream(f), "UTF-8"));
            ArrayList<Subtitles.Cue> out = new ArrayList<>();
            String line;
            while ((line = br.readLine()) != null) {
                String[] parts = line.split("\t", 3);
                if (parts.length < 3) continue;
                out.add(new Subtitles.Cue(
                        Long.parseLong(parts[0]),
                        Long.parseLong(parts[1]),
                        parts[2].replace("\\n", "\n")
                                .replace("\\t", "\t")));
            }
            br.close();
            return out.isEmpty() ? null : out;
        } catch (Exception e) { return null; }
    }
    private void saveDiskCues(String key,
                              ArrayList<Subtitles.Cue> cuesToSave) {
        if (cuesToSave == null || cuesToSave.isEmpty()) return;
        final ArrayList<Subtitles.Cue> copy =
                new ArrayList<>(cuesToSave);
        new Thread(() -> {
            java.io.File f = cueCacheFile(key);
            if (f == null) return;
            try {
                java.io.BufferedWriter bw = new java.io.BufferedWriter(
                        new java.io.OutputStreamWriter(
                                new java.io.FileOutputStream(f), "UTF-8"));
                for (Subtitles.Cue c : copy) {
                    bw.write(c.start + "\t" + c.end + "\t"
                            + c.text.replace("\t", "\\t")
                                    .replace("\n", "\\n"));
                    bw.newLine();
                }
                bw.close();
                CrashLog.note(getApplicationContext(),
                        "subtitle cue cache saved cues=" + copy.size());
            } catch (Exception ignored) {}
        }, "sub-cue-cache-save").start();
    }
    private String cueKey(String uri, long size, int ordinal) {
        return uri + "|" + size + "|" + ordinal;
    }

    /** Draw cues ourselves; VLC spu off so no double/small text. */
    private void activateOverlay(ArrayList<Subtitles.Cue> newCues,
                                 String source) {
        cues.clear();
        cues.addAll(newCues);
        cuesForUri = item == null ? null : item.uri;
        overlayActive = true;
        extractionInFlight = false;
        overlaySource = source;
        subDiagState = "overlay";
        subDiagDetail = source + ", cues=" + cues.size();
        vlcSubFallback = false;
        lastOverlayText = null;
        if (player != null) {
            try { player.setSpuTrack(-1); } catch (Exception ignored) {}
        }
        // v4.0.7 BLACK SCREEN FIX: do NOT hide subSurface.
        // v4.0.6 set it GONE here; destroying VLC's subtitles
        // surface tears down vout on this device - picture went
        // black while audio/subtitle kept going. Keep it
        // VISIBLE + TRANSLUCENT with spu off (draws nothing),
        // our TextView sits above it. Also re-assert video
        // surface visibility/layout after engage.
        if (subSurface != null) subSurface.setVisibility(View.VISIBLE);
        if (videoSurface != null) {
            videoSurface.setVisibility(View.VISIBLE);
            videoSurface.post(this::adjustSurfaceSize);
        }
        CrashLog.note(this, "power surface: overlay engage"
                + " videoVis=" + (videoSurface == null ? -1
                    : videoSurface.getVisibility())
                + " subVis=" + (subSurface == null ? -1
                    : subSurface.getVisibility()));
        if (subtitleView != null) {
            subtitleView.bringToFront();
            if (Build.VERSION.SDK_INT >= 21)
                subtitleView.setElevation(Ui.dp(this, 24));
        }
        applySubtitleStyle();
        updateOverlay(safeTime());
        CrashLog.note(this, "subtitle overlay: source=" + source
                + " cues=" + cues.size()
                + " ordinal=" + overlayOrdinal
                + " subSize=" + SubSize.get(this)
                + " delayMs=" + subDelayMs);
    }

    private void setSubtitleText(String text) {
        if (subtitleView == null) return;
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) {
            subtitleView.setText("");
            subtitleView.setVisibility(View.GONE);
        } else {
            subtitleView.setText(t);
            if (!isInPip()) subtitleView.setVisibility(View.VISIBLE);
            subtitleView.bringToFront();
            // v4.0.9: keep dragged centre when cue width changes.
            if (subtitleDrag == null || !subtitleDrag.isDragMode()) {
                subtitleView.post(
                        () -> SubtitleDrag.applyPosition(subtitleView));
            }
        }
    }

    /** Same style/size/colour/position as Built-in player. */
    private void applySubtitleStyle() {
        if (subtitleView == null) return;
        SharedPreferences p = getSharedPreferences("settings", MODE_PRIVATE);
        subtitleView.setBackground(null); // v4.0.8: never a box
        subtitleView.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,
                SubSize.get(this));
        subtitleView.requestLayout();
        subtitleView.invalidate();
        String color = p.getString("subColor", "white");
        int c = Color.WHITE;
        if ("yellow".equals(color)) c = Color.YELLOW;
        else if ("green".equals(color)) c = Color.parseColor("#7CFC00");
        else if ("cyan".equals(color)) c = Color.CYAN;
        subtitleView.setTextColor(c);
        // v4.0.9: dragged position wins over top/bottom.
        if ((subtitleDrag == null || !subtitleDrag.isDragMode())
                && SubtitleDrag.applyPosition(subtitleView)) return;
        boolean top = "top".equals(p.getString("subPos", "bottom"));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2,
                (top ? Gravity.TOP : Gravity.BOTTOM)
                        | Gravity.CENTER_HORIZONTAL);
        if (top) lp.topMargin = Ui.dp(this, 70);
        else lp.bottomMargin = Ui.dp(this, 110);
        lp.leftMargin = Ui.dp(this, 20);
        lp.rightMargin = Ui.dp(this, 20);
        subtitleView.setLayoutParams(lp);
    }

    private void updateOverlay(long posMs) {
        if (!overlayActive || subtitleView == null) return;
        long eff = posMs - subDelayMs;
        int idx = Subtitles.indexAt(cues, eff);
        String text = "";
        if (idx >= 0 && eff <= cues.get(idx).end) text = cues.get(idx).text;
        if (!text.equals(lastOverlayText)) {
            lastOverlayText = text;
            setSubtitleText(text);
        }
    }

    private void selectSubtitleOff() {
        subGen++;
        subOffChosen = true;
        extractionInFlight = false;
        subDiagState = "off";
        subDiagDetail = "";
        overlayActive = false;
        overlayOrdinal = -1;
        overlaySpuId = -1;
        vlcSubFallback = false;
        externalSubUri = null;
        lastOverlayText = null;
        setSubtitleText("");
        if (player != null) {
            try { player.setSpuTrack(-1); } catch (Exception ignored) {}
        }
        CrashLog.note(this, "subtitle overlay: off subSize="
                + SubSize.get(this));
    }

    /**
     * Embedded track chosen (dialog / saved / default / switch /
     * VLC auto-selected): extract its text cues in background
     * and draw them ourselves. Until extraction lands, VLC
     * keeps rendering the track so there is no gap; on failure
     * VLC rendering stays (fallback, diag + toast, never
     * silently no subtitle).
     */
    private void selectEmbeddedSubtitle(final int ordinal,
                                        final int spuId,
                                        final String label,
                                        final boolean quiet) {
        if (item == null || ordinal < 0) return;
        externalSubUri = null;
        subOffChosen = false;
        overlayOrdinal = ordinal;
        overlaySpuId = spuId;
        overlayLabel = label == null ? "" : label;
        final String forUri = item.uri;
        final String cacheKey = forUri + "|" + item.sizeBytes
                + "|" + ordinal;
        extractionInFlight = true;
        extractionStartedMs = System.currentTimeMillis();
        subDiagState = "extracting";
        subDiagDetail = "ordinal=" + ordinal + " label=" + overlayLabel;
        CrashLog.note(this, "subtitle overlay extraction start:"
                + " ordinal=" + ordinal + " spuId=" + spuId
                + " label=" + overlayLabel
                + " uriScheme=" + Uri.parse(forUri).getScheme()
                + " sizeBytes=" + item.sizeBytes
                + " displayName=" + item.displayName
                + " subSize=" + SubSize.get(this));
        synchronized (CUE_CACHE) {
            ArrayList<Subtitles.Cue> hit = CUE_CACHE.get(cacheKey);
            if (hit != null && !hit.isEmpty()) {
                subGen++;
                activateOverlay(new ArrayList<>(hit),
                        "embedded-cache");
                return;
            }
        }
        ArrayList<Subtitles.Cue> diskHit = loadDiskCues(cacheKey);
        if (diskHit != null) {
            synchronized (CUE_CACHE) {
                CUE_CACHE.put(cacheKey, new ArrayList<>(diskHit));
            }
            subGen++;
            activateOverlay(diskHit, "embedded-disk-cache");
            return;
        }
        final int gen = ++subGen;
        // Keep VLC showing it (small) while we extract.
        if (player != null && spuId >= 0) {
            try { player.setSpuTrack(spuId); } catch (Exception ignored) {}
        }
        final MediaItem forItem = item;
        new Thread(() -> {
            Object[] got = extractWithRetries(forItem, ordinal);
            EmbeddedSubtitles.Result res =
                    (EmbeddedSubtitles.Result) got[0];
            String error = (String) got[1];
            int usedOrdinal = (Integer) got[2];
            if (usedOrdinal >= 0 && usedOrdinal != ordinal) {
                CrashLog.note(getApplicationContext(),
                        "subtitle overlay extraction: ordinal remap "
                        + ordinal + " -> " + usedOrdinal);
            }
            final EmbeddedSubtitles.Result fres = res;
            final String ferror = error;
            final int fusedOrdinal = usedOrdinal;
            ui.post(() -> {
                if (gen != subGen || isFinishing() || isDestroyed()) return;
                if (item == null || !item.uri.equals(forUri)) return;
                // gen check above already drops superseded work;
                // ordinal may legitimately remap (see helper).
                if (fres != null && !fres.cues.isEmpty()) {
                    synchronized (CUE_CACHE) {
                        CUE_CACHE.put(cacheKey,
                                new ArrayList<>(fres.cues));
                    }
                    saveDiskCues(cueKey(forUri, forItem.sizeBytes,
                            fusedOrdinal >= 0 ? fusedOrdinal : ordinal),
                            fres.cues);
                    if (fusedOrdinal >= 0)
                        overlayOrdinal = fusedOrdinal;
                    activateOverlay(fres.cues,
                            "embedded-" + fres.container);
                } else {
                    overlayActive = false;
                    extractionInFlight = false;
                    vlcSubFallback = true;
                    subDiagState = "VLC fallback";
                    subDiagDetail = ferror;
                    if (subSurface != null)
                        subSurface.setVisibility(View.VISIBLE);
                    setSubtitleText("");
                    if (player != null && spuId >= 0) {
                        try { player.setSpuTrack(spuId); }
                        catch (Exception ignored) {}
                    }
                    CrashLog.note(this, "subtitle overlay fallback:"
                            + " source=embedded ordinal=" + ordinal
                            + " error=" + ferror
                            + " subSize=" + SubSize.get(this));
                    if (!quiet) Toast.makeText(this,
                            Lang.tr("এই subtitle চালানো গেল না"),
                            Toast.LENGTH_LONG).show();
                }
            });
        }, "embedded-sub-extract").start();
    }

    /** Seekable source for container parsing; null = network. */
    private Object[] openSubtitleSource(MediaItem it) {
        return openSubtitleSourceMode(it, false);
    }

    private Object[] openSubtitleSourceMode(MediaItem it,
                                            boolean preferPath) {
        lastSourceError = "";
        try {
            Uri uri = Uri.parse(it.uri);
            String scheme = uri.getScheme();
            if (preferPath && it.path != null
                    && !it.path.isEmpty()
                    && new File(it.path).canRead()) {
                scheme = "file";
            }
            final java.nio.channels.FileChannel channel;
            final java.io.Closeable closer;
            if ("content".equals(scheme)) {
                ParcelFileDescriptor pfd = null;
                try {
                    pfd = getContentResolver()
                            .openFileDescriptor(uri, "r");
                } catch (Throwable t) {
                    lastSourceError = "content fd: " + t;
                }
                if (pfd == null) {
                    // Fall through to the raw path if readable.
                    if (it.path == null || it.path.isEmpty()
                            || !new File(it.path).canRead()) {
                        if (lastSourceError.isEmpty())
                            lastSourceError = "content fd null";
                        return null;
                    }
                    java.io.RandomAccessFile raf =
                            new java.io.RandomAccessFile(it.path, "r");
                    channel = raf.getChannel();
                    closer = raf;
                } else {
                    final ParcelFileDescriptor fpfd = pfd;
                    java.io.FileInputStream fis =
                            new java.io.FileInputStream(
                                    fpfd.getFileDescriptor());
                    channel = fis.getChannel();
                    closer = () -> {
                        try { fis.close(); } catch (Exception ignored) {}
                        try { fpfd.close(); } catch (Exception ignored) {}
                    };
                }
            } else if ("file".equals(scheme) || scheme == null) {
                String path = it.path != null && !it.path.isEmpty()
                        ? it.path : uri.getPath();
                if (path == null || path.isEmpty()) {
                    lastSourceError = "file uri without path";
                    return null;
                }
                java.io.RandomAccessFile raf =
                        new java.io.RandomAccessFile(path, "r");
                channel = raf.getChannel();
                closer = raf;
            } else {
                lastSourceError = "network scheme " + scheme;
                return null; // network stream: VLC fallback
            }
            try {
                CrashLog.note(getApplicationContext(),
                        "subtitle overlay extraction: source length="
                        + channel.size());
            } catch (Throwable ignored) {}
            EmbeddedSubtitles.Source src =
                    new EmbeddedSubtitles.Source() {
                        @Override public long length()
                                throws java.io.IOException {
                            return channel.size();
                        }
                        @Override public int readAt(long pos, byte[] buf,
                                int off, int len)
                                throws java.io.IOException {
                            java.nio.ByteBuffer bb =
                                    java.nio.ByteBuffer.wrap(buf, off, len);
                            int total = 0;
                            while (bb.hasRemaining()) {
                                int n = channel.read(bb, pos + total);
                                if (n < 0) break;
                                total += n;
                            }
                            return total == 0 ? -1 : total;
                        }
                    };
            return new Object[]{src, closer};
        } catch (Throwable t) {
            lastSourceError = String.valueOf(t);
            return null;
        }
    }

    /**
     * v4.2.7: extract cues trying every route until one
     * works: content fd, then raw path; requested ordinal,
     * then any other text track (VLC track order can differ
     * from container order). Returns {Result, error,
     * usedOrdinal}. Runs on a background thread.
     */
    private Object[] extractWithRetries(MediaItem forItem,
                                        int ordinal) {
        String error = "";
        EmbeddedSubtitles.Result best = null;
        for (int mode = 0; mode < 2; mode++) {
            Object[] opened = null;
            java.io.Closeable closer = null;
            try {
                opened = openSubtitleSourceMode(forItem, mode == 0); // v4.2.8 raw path first (bypasses FUSE), content fd fallback
                if (opened == null) {
                    error = "no local source: " + lastSourceError;
                    CrashLog.note(getApplicationContext(),
                            "subtitle overlay extraction: source"
                            + " open failed mode=" + mode + ": "
                            + lastSourceError);
                    continue;
                }
                closer = (java.io.Closeable) opened[1];
                String hint = forItem.displayName != null
                        && !forItem.displayName.isEmpty()
                        ? forItem.displayName
                        : (forItem.path != null
                                && !forItem.path.isEmpty()
                                ? forItem.path : forItem.uri);
                EmbeddedSubtitles.Source src =
                        (EmbeddedSubtitles.Source) opened[0];
                EmbeddedSubtitles.Result res =
                        EmbeddedSubtitles.extract(src, hint, ordinal);
                if (res != null) {
                    best = res;
                    error = res.error;
                    StringBuilder tb = new StringBuilder();
                    for (EmbeddedSubtitles.Track t
                            : res.subtitleTracks) {
                        if (tb.length() > 0) tb.append("; ");
                        tb.append(t.number).append(":")
                                .append(t.codec).append("/")
                                .append(t.language).append("/")
                                .append(t.name);
                    }
                    CrashLog.note(getApplicationContext(),
                            "subtitle overlay extraction: mode="
                            + mode + " container=" + res.container
                            + " tracks=[" + tb + "] cues="
                            + res.cues.size()
                            + " error=" + res.error);
                    if (!res.cues.isEmpty()) {
                        return new Object[]{res, "", res.usedOrdinal >= 0 ? res.usedOrdinal : ordinal};
                    }
                    // Ordinal mismatch / empty track: try every
                    // other text track in the same container.
                    for (int i = 0;
                            i < res.subtitleTracks.size(); i++) {
                        if (i == ordinal) continue;
                        if (!res.subtitleTracks.get(i).textLike())
                            continue;
                        EmbeddedSubtitles.Result alt =
                                EmbeddedSubtitles.extract(
                                        src, hint, i);
                        if (alt != null && !alt.cues.isEmpty()) {
                            CrashLog.note(
                                    getApplicationContext(),
                                    "subtitle overlay extraction:"
                                    + " alternate ordinal " + i
                                    + " cues=" + alt.cues.size());
                            return new Object[]{alt, "", i};
                        }
                    }
                }
            } catch (Throwable t) {
                error = String.valueOf(t);
            } finally {
                if (closer != null) {
                    try { closer.close(); }
                    catch (Exception ignored) {}
                }
            }
            // Same source both modes (file uri): do not repeat.
            if (forItem.path == null || forItem.path.isEmpty())
                break;
        }
        return new Object[]{best, error, -1};
    }

    /**
     * v4.2.7: engage the overlay by probing the container
     * directly - no dependency on VLC enumerating or
     * auto-selecting a subtitle track. Saved Off respected;
     * saved choice / default language / first text track
     * wins. Failure leaves VLC rendering but is RETRYABLE
     * (ticker + size change), never terminal.
     */
    private void probeEmbeddedSubtitles(String reason) {
        if (item == null || overlayActive || subOffChosen
                || externalSubUri != null || extractionInFlight
                || isFinishing()) return;
        String scheme = Uri.parse(item.uri).getScheme();
        if (scheme != null && !"content".equals(scheme)
                && !"file".equals(scheme)) return;
        TrackChoice.Saved saved = store.savedSubtitleChoice(item);
        if (saved.off) { selectSubtitleOff(); return; }
        // v4.2.8: disk cache first - instant overlay on reopen.
        for (int ord = 0; ord < 4; ord++) {
            String k = cueKey(item.uri, item.sizeBytes, ord);
            ArrayList<Subtitles.Cue> hit = loadDiskCues(k);
            if (hit != null) {
                overlayOrdinal = ord;
                synchronized (CUE_CACHE) {
                    CUE_CACHE.put(k, new ArrayList<>(hit));
                }
                subGen++;
                activateOverlay(hit, "embedded-disk-cache");
                return;
            }
        }
        probeAttempts++;
        lastProbeMs = System.currentTimeMillis();
        extractionInFlight = true;
        extractionStartedMs = lastProbeMs;
        subDiagState = "extracting";
        subDiagDetail = "probe " + reason
                + " attempt=" + probeAttempts;
        CrashLog.note(this, "subtitle overlay probe: reason="
                + reason + " attempt=" + probeAttempts
                + " subSize=" + SubSize.get(this));
        final MediaItem forItem = item;
        final String forUri = item.uri;
        final int gen = ++subGen;
        new Thread(() -> {
            // List tracks first (ordinal -1), choose, extract.
            Object[] listed = extractWithRetries(forItem, -1);
            EmbeddedSubtitles.Result listRes =
                    (EmbeddedSubtitles.Result) listed[0];
            int chosen = -1;
            String label = "";
            if (listRes != null
                    && !listRes.subtitleTracks.isEmpty()) {
                ArrayList<TrackChoice.Cand> cands =
                        new ArrayList<>();
                for (EmbeddedSubtitles.Track t
                        : listRes.subtitleTracks) {
                    cands.add(new TrackChoice.Cand(
                            t.language, t.name));
                }
                int si = TrackChoice.match(cands, saved);
                if (si >= 0) chosen = si;
                if (chosen < 0) {
                    String defSub = getSharedPreferences(
                            "settings", MODE_PRIVATE)
                            .getString("defSubLang", "none");
                    if (defSub != null
                            && !"none".equals(defSub)) {
                        for (int i = 0; i < cands.size(); i++) {
                            String nm = (cands.get(i).lang + " "
                                    + cands.get(i).label)
                                    .toLowerCase(Locale.US);
                            if (nm.contains(defSub)) {
                                chosen = i; break;
                            }
                        }
                    }
                }
                if (chosen < 0) {
                    for (int i = 0;
                            i < listRes.subtitleTracks.size();
                            i++) {
                        if (listRes.subtitleTracks.get(i)
                                .textLike()) { chosen = i; break; }
                    }
                }
                if (chosen < 0) chosen = 0;
                EmbeddedSubtitles.Track ct =
                        listRes.subtitleTracks.get(chosen);
                label = ct.name == null || ct.name.isEmpty()
                        ? ct.language : ct.name;
            }
            Object[] got;
            if (listRes != null && !listRes.cues.isEmpty()
                    && ((Integer) listed[2] == chosen
                        || saved.isEmpty())) {
                got = listed; // already extracted, no re-parse
                if ((Integer) listed[2] >= 0)
                    chosen = (Integer) listed[2];
            } else {
                got = chosen >= 0
                        ? extractWithRetries(forItem, chosen)
                        : listed;
            }
            final EmbeddedSubtitles.Result fres =
                    (EmbeddedSubtitles.Result) got[0];
            final String ferror = (String) got[1];
            final int fused = (Integer) got[2];
            final int fchosen = chosen;
            final String flabel = label;
            ui.post(() -> {
                if (gen != subGen || isFinishing()
                        || isDestroyed()) return;
                if (item == null || !item.uri.equals(forUri))
                    return;
                extractionInFlight = false;
                if (fres != null && !fres.cues.isEmpty()) {
                    overlayOrdinal = fused >= 0
                            ? fused : fchosen;
                    overlayLabel = flabel == null
                            ? "" : flabel;
                    // VLC spu id for this ordinal, if known.
                    overlaySpuId = -1;
                    try {
                        MediaPlayer.TrackDescription[] sp =
                                player == null ? null
                                        : player.getSpuTracks();
                        int ord = -1;
                        if (sp != null) {
                            for (MediaPlayer.TrackDescription t
                                    : sp) {
                                if (t.id < 0) continue;
                                ord++;
                                if (ord == overlayOrdinal) {
                                    overlaySpuId = t.id; break;
                                }
                            }
                        }
                    } catch (Exception ignored) {}
                    String cacheKey = forUri + "|"
                            + forItem.sizeBytes + "|"
                            + overlayOrdinal;
                    synchronized (CUE_CACHE) {
                        CUE_CACHE.put(cacheKey,
                                new ArrayList<>(fres.cues));
                    }
                    saveDiskCues(cacheKey, fres.cues);
                    activateOverlay(fres.cues,
                            "probe-" + fres.container
                            + "-" + fres.method);
                } else {
                    vlcSubFallback = true;
                    fallbackRetries++;
                    subDiagState = "VLC fallback";
                    subDiagDetail = ferror
                            + " retries=" + fallbackRetries;
                    CrashLog.note(this,
                            "subtitle overlay fallback: probe"
                            + " error=" + ferror
                            + " retries=" + fallbackRetries
                            + " subSize=" + SubSize.get(this));
                }
            });
        }, "embedded-sub-probe").start();
    }

    /**
     * v4.0.6: adopt the subtitle track into our overlay.
     * v4.0.5 ran this once on the first Playing event; on the
     * user's A04s VLC had not enumerated/selected the track
     * yet, so extraction never started (log had no overlay
     * line at all) and VLC's small rendering stayed. Now the
     * ticker retries every second until the overlay, the VLC
     * fallback, Off, or an external file settles it. Choice
     * order: saved per-video choice, VLC's own selection,
     * default language, then (after a short grace) the first
     * subtitle track - a present track always triggers
     * extraction. Saved Off is always respected.
     */
    private void adoptVlcSubtitle() {
        if (player == null || item == null || overlayActive
                || externalSubUri != null || subOffChosen
                || overlayOrdinal >= 0 || vlcSubFallback
                || extractionInFlight) return;
        try {
            TrackChoice.Saved saved = store.savedSubtitleChoice(item);
            if (saved.off) { selectSubtitleOff(); return; }
            MediaPlayer.TrackDescription[] sp = player.getSpuTracks();
            ArrayList<MediaPlayer.TrackDescription> real =
                    new ArrayList<>();
            if (sp != null) {
                for (MediaPlayer.TrackDescription t : sp) {
                    if (t.id >= 0) real.add(t);
                }
            }
            adoptAttempts++;
            if (real.isEmpty()) {
                if (adoptAttempts == 1 || adoptAttempts % 5 == 0) {
                    CrashLog.note(this, "subtitle overlay trigger:"
                            + " no subtitle tracks yet, attempt="
                            + adoptAttempts);
                }
                subDiagState = "waiting for subtitle track";
                subDiagDetail = "attempts=" + adoptAttempts;
                return;
            }
            // 1) Saved per-video choice.
            if (!saved.isEmpty()) {
                int si = TrackChoice.match(trackCands(
                        real.toArray(
                                new MediaPlayer.TrackDescription[0])),
                        saved);
                if (si >= 0 && si < real.size()) {
                    CrashLog.note(this, "subtitle overlay trigger:"
                            + " saved choice ordinal=" + si);
                    selectEmbeddedSubtitle(si, real.get(si).id,
                            real.get(si).name, true);
                    return;
                }
            }
            // 2) VLC's own auto-selection.
            int sid = player.getSpuTrack();
            for (int i = 0; i < real.size(); i++) {
                if (real.get(i).id == sid) {
                    CrashLog.note(this, "subtitle overlay trigger:"
                            + " vlc selected ordinal=" + i
                            + " attempt=" + adoptAttempts);
                    selectEmbeddedSubtitle(i, sid,
                            real.get(i).name, true);
                    return;
                }
            }
            // 3) Default subtitle language setting.
            String defSub = getSharedPreferences("settings",
                    MODE_PRIVATE).getString("defSubLang", "none");
            if (defSub != null && !"none".equals(defSub)) {
                for (int i = 0; i < real.size(); i++) {
                    String nm = real.get(i).name;
                    if (nm != null && nm.toLowerCase(Locale.US)
                            .contains(defSub)) {
                        selectEmbeddedSubtitle(i, real.get(i).id,
                                nm, true);
                        return;
                    }
                }
            }
            // 4) Track present but VLC selected none: after a
            // grace period take the first track so extraction
            // (and a readable size) always engages.
            if (System.currentTimeMillis() - playbackStartedMs
                    > 2500) {
                CrashLog.note(this, "subtitle overlay trigger:"
                        + " first track ordinal=0 of "
                        + real.size() + " (vlc selected none)");
                selectEmbeddedSubtitle(0, real.get(0).id,
                        real.get(0).name, true);
            } else {
                subDiagState = "waiting for subtitle track";
                subDiagDetail = real.size() + " track(s), vlc"
                        + " selected none yet";
            }
        } catch (Throwable t) {
            CrashLog.note(this, "subtitle overlay trigger error: "
                    + t);
        }
    }

    private long safeTime() {
        try { return player == null ? 0 : Math.max(0, player.getTime()); }
        catch (Exception e) { return 0; }
    }

    private long safeLength() {
        try { return player == null ? 0 : Math.max(0, player.getLength()); }
        catch (Exception e) { return 0; }
    }

    private boolean safePlaying() {
        try { return player != null && player.isPlaying(); }
        catch (Exception e) { return false; }
    }

    // ---------- UI ----------
    private void buildUi() {
        // v4.2.7: subtitle hold-to-drag gets touch priority at
        // the root, before controls/gesture layers can steal
        // it (full-screen controls overlay sat above the
        // subtitle; holding it did nothing in Power).
        FrameLayout root = new FrameLayout(this) {
            @Override
            public boolean dispatchTouchEvent(MotionEvent e) {
                if (subtitleDrag != null
                        && subtitleDrag.handleTouch(e)) {
                    return true;
                }
                return super.dispatchTouchEvent(e);
            }
        };
        root.setBackgroundColor(Color.BLACK);
        // v2.4 PiP fix: whenever the window itself resizes (enter/leave
        // PiP, rotate, multi-window), recompute the surface size from the
        // new bounds AFTER layout. Before, the surface kept the explicit
        // small layout params computed inside PiP, so expanding PiP left
        // the video small in the middle of a full screen.
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> {
            if (r - l != orr - ol || b - t != ob - ot) {
                v.post(this::adjustSurfaceSize);
            }
        });

        videoSurface = new SurfaceView(this);
        root.addView(videoSurface, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        subSurface = new SurfaceView(this);
        // v4.0.2 subtitle-black fix: the subtitles surface sits
        // over the whole video; it must be truly translucent or
        // selecting a subtitle track paints an opaque black
        // sheet over the picture. Media-overlay z-order (above
        // video, below controls) + TRANSLUCENT holder format set
        // before attach + transparent view background.
        subSurface.setZOrderMediaOverlay(true);
        subSurface.setBackgroundColor(Color.TRANSPARENT);
        subSurface.getHolder().setFormat(PixelFormat.TRANSLUCENT);
        root.addView(subSurface, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        // v4.0.7 diag: surface lifecycle in problem log.
        android.view.SurfaceHolder.Callback surfCb =
                new android.view.SurfaceHolder.Callback() {
            public void surfaceCreated(android.view.SurfaceHolder h) {
                CrashLog.note(PowerPlayerActivity.this,
                        "power surface created overlay=" + overlayActive);
            }
            public void surfaceChanged(android.view.SurfaceHolder h,
                    int f, int w, int ht) {
                CrashLog.note(PowerPlayerActivity.this,
                        "power surface changed " + w + "x" + ht
                                + " overlay=" + overlayActive);
            }
            public void surfaceDestroyed(android.view.SurfaceHolder h) {
                CrashLog.note(PowerPlayerActivity.this,
                        "power surface destroyed overlay=" + overlayActive);
            }
        };
        videoSurface.getHolder().addCallback(surfCb);


        View gestureView = new View(this);
        gestureView.setOnTouchListener(new GestureTouch());
        root.addView(gestureView, new FrameLayout.LayoutParams(-1, -1));

        // v4.0.5 own subtitle overlay, identical pill to Built-in.
        subtitleView = Ui.text(this, "", 18, Color.WHITE, true);
        subtitleView.setGravity(Gravity.CENTER);
        subtitleView.setBackgroundColor(Color.TRANSPARENT);
        // v4.0.6: no background behind subtitles (user);
        // readability from a strong shadow/outline only.
        // v4.0.8: user still saw a background - the 6dp black
        // shadow halo was it. Thin shadow only, zero padding,
        // background explicitly null: no box/pill/halo at all.
        subtitleView.setBackground(null);
        subtitleView.setShadowLayer(Ui.dp(this, 2), 0,
                Ui.dp(this, 1), 0xB3000000);
        subtitleView.setPadding(0, 0, 0, 0);
        subtitleView.setClickable(false);
        subtitleView.setFocusable(false);
        subtitleView.setVisibility(View.GONE);
        root.addView(subtitleView, new FrameLayout.LayoutParams(-2, -2,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        applySubtitleStyle();
        // v4.0.9: hold subtitle 3s, then drag it anywhere.
        subtitleDrag = new SubtitleDrag(this, subtitleView,
                this::showGestureLabel,
                () -> {
                    if (!locked) {
                        setControlsVisible(!controlsVisible);
                        if (controlsVisible) scheduleHide();
                    }
                },
                () -> locked);

        buffering = new ProgressBar(this);
        buffering.setVisibility(View.GONE);
        root.addView(buffering, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        gestureLabel = Ui.text(this, "", 26, Color.WHITE, true);
        gestureLabel.setGravity(Gravity.CENTER);
        gestureLabel.setBackground(Ui.rounded(0xAA000000, 16, this));
        gestureLabel.setPadding(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 20), Ui.dp(this, 10));
        gestureLabel.setVisibility(View.GONE);
        root.addView(gestureLabel, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        // v2.9: MX/VLC-style side bars - brightness left, volume right.
        brightBar = new SideIndicator(this);
        root.addView(brightBar);
        volumeBar = new SideIndicator(this);
        root.addView(volumeBar);
        layoutSideBars();
        seekIndicator = new SeekSideIndicator(this, root);

        controls = new FrameLayout(this);
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(0x88000000);
        top.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        android.widget.ImageButton back = Ui.playerIcon(this, R.drawable.ic_back, Lang.t("back"));
        back.setOnClickListener(v -> finish());
        top.addView(back);
        titleView = Ui.text(this, item.title, 16, Color.WHITE, true);
        titleView.setSingleLine(true);
        titleView.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
        top.addView(titleView, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.ImageButton cast = Ui.playerIcon(this, R.drawable.ic_cast, Lang.t("cast"));
        cast.setOnClickListener(v -> showCastDialog());
        top.addView(cast);
        android.widget.ImageButton lock = Ui.playerIcon(this, R.drawable.ic_lock, Lang.t("lock"));
        lock.setOnClickListener(v -> setLocked(true));
        top.addView(lock);
        if (Build.VERSION.SDK_INT >= 26) {
            android.widget.ImageButton pip = Ui.playerIcon(this, R.drawable.ic_pip, Lang.t("pip"));
            pip.setOnClickListener(v -> enterPip());
            top.addView(pip);
        }
        controls.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.HORIZONTAL);
        center.setGravity(Gravity.CENTER);
        android.widget.ImageButton back10 = Ui.playerIcon(this, R.drawable.ic_rewind,
                Lang.t("rewind") + " " + Lang.t("forward") + " " + gestures.seekSec + "s");
        back10.setOnClickListener(v -> seekBy(-gestures.seekSec * 1000));
        playBtn = Ui.bigPlayButton(this, Lang.t("pause"));
        playBtn.setOnClickListener(v -> togglePlay());
        android.widget.ImageButton fwd10 = Ui.playerIcon(this, R.drawable.ic_forward,
                Lang.t("forward") + " " + gestures.seekSec + "s");
        fwd10.setOnClickListener(v -> seekBy(gestures.seekSec * 1000));
        center.addView(back10);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.leftMargin = Ui.dp(this, 18);
        clp.rightMargin = Ui.dp(this, 18);
        center.addView(playBtn, clp);
        center.addView(fwd10);
        controls.addView(center, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setBackgroundColor(0x88000000);
        bottom.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 10));
        LinearLayout seekRow = new LinearLayout(this);
        seekRow.setOrientation(LinearLayout.HORIZONTAL);
        seekRow.setGravity(Gravity.CENTER_VERTICAL);
        curTime = Ui.text(this, "0:00", 14, Color.WHITE, false);
        totalTime = Ui.text(this, "0:00", 14, Color.WHITE, false);
        seek = new SeekBar(this);
        Ui.styleSeek(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser) curTime.setText(Ui.fmtTime(p));
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {
                seeking = true;
                ui.removeCallbacks(hideControls);
            }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                seeking = false;
                if (player != null) {
                    try { player.setTime(sb.getProgress()); } catch (Exception ignored) {}
                }
                scheduleHide();
            }
        });
        seekRow.addView(curTime);
        seekRow.addView(seek, new LinearLayout.LayoutParams(0, -2, 1));
        seekRow.addView(totalTime);
        bottom.addView(seekRow);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageButton prev = Ui.playerIcon(this, R.drawable.ic_prev, Lang.t("prev"));
        prev.setOnClickListener(v -> playIndex(index - 1));
        android.widget.ImageButton next = Ui.playerIcon(this, R.drawable.ic_next, Lang.t("next"));
        next.setOnClickListener(v -> playIndex(index + 1));
        speedBtn = smallBtn(speed + "x");
        speedBtn.setContentDescription(Lang.t("playback_speed"));
        Ui.attachTooltip(speedBtn);
        speedBtn.setOnClickListener(v -> showSpeedDialog());
        android.widget.ImageButton audioBtn = Ui.playerIcon(this, R.drawable.ic_audio,
                Lang.t("audio_track"));
        audioBtn.setOnClickListener(v -> showAudioDialog());
        android.widget.ImageButton subBtn = Ui.playerIcon(this, R.drawable.ic_subtitles,
                Lang.t("subtitles"));
        subBtn.setOnClickListener(v -> showSubtitleDialog());
        android.widget.ImageButton rotateBtn = Ui.playerIcon(this,
                R.drawable.ic_rotate, Lang.t("rotate"));
        rotateBtn.setOnClickListener(v -> toggleRotate());
        android.widget.ImageButton moreBtn = Ui.playerIcon(this, R.drawable.ic_more,
                Lang.t("more"));
        moreBtn.setOnClickListener(v -> showMoreMenu());
        HorizontalScrollView btnScroll = new HorizontalScrollView(this);
        btnScroll.setHorizontalScrollBarEnabled(false);
        // Fill the viewport so the flexible spacer can push the circled
        // control group to the right; on very narrow screens the row can
        // still scroll instead of shrinking the 48dp touch targets.
        btnScroll.setFillViewport(true);
        for (View b : new View[]{prev, next, audioBtn, subBtn, rotateBtn, moreBtn}) {
            b.setLayoutParams(new LinearLayout.LayoutParams(
                    Ui.dp(this, 48), Ui.dp(this, 48)));
        }
        speedBtn.setLayoutParams(new LinearLayout.LayoutParams(
                Ui.dp(this, 52), Ui.dp(this, 48)));
        View btnSpacer = new View(this);
        btnRow.addView(prev);
        btnRow.addView(next);
        btnRow.addView(btnSpacer, new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1));
        btnRow.addView(speedBtn);
        btnRow.addView(audioBtn);
        btnRow.addView(subBtn);
        btnRow.addView(rotateBtn);
        btnRow.addView(moreBtn);
        btnScroll.addView(btnRow, new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        bottom.addView(btnScroll);
        controls.addView(bottom, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        root.addView(controls, new FrameLayout.LayoutParams(-1, -1));

        unlockBtn = Ui.playerIcon(this, R.drawable.ic_unlock, Lang.t("unlock"));
        unlockBtn.setVisibility(View.GONE);
        unlockBtn.setOnClickListener(v -> setLocked(false));
        FrameLayout.LayoutParams ulp = new FrameLayout.LayoutParams(-2, -2,
                Gravity.TOP | Gravity.END);
        ulp.topMargin = Ui.dp(this, 14);
        ulp.rightMargin = Ui.dp(this, 14);
        root.addView(unlockBtn, ulp);

        setContentView(root);
    }

    private Button smallBtn(String label) {
        Button b = Ui.button(this, label, false);
        b.setTextSize(13);
        b.setSingleLine(true);
        b.setPadding(0, 0, 0, 0);
        b.setBackground(Ui.rounded(0x99000000, 12, this));
        b.setTextColor(0xFFFFFFFF);
        b.setMinHeight(Ui.dp(this, 48));
        return b;
    }

    private void immersive() {
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            android.view.WindowManager.LayoutParams lp =
                    getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = android.view.WindowManager
                    .LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        getWindow().getDecorView().setFitsSystemWindows(false);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    private void adjustSurfaceSize() {
        if (videoSurface == null || subSurface == null) return;
        View parent = (View) videoSurface.getParent();
        if (parent == null) return;
        int pw = parent.getWidth(), ph = parent.getHeight();
        if (pw <= 0 || ph <= 0) return;
        int[] wh = AspectMode.size(aspectMode, pw, ph, videoW, videoH, isInPip());
        videoSurface.setLayoutParams(new FrameLayout.LayoutParams(wh[0], wh[1], Gravity.CENTER));
        subSurface.setLayoutParams(new FrameLayout.LayoutParams(wh[0], wh[1], Gravity.CENTER));
        if (player != null) {
            try {
                String eff = AspectMode.effective(aspectMode, pw, ph, isInPip());
                if ("fill".equals(eff))
                    player.setVideoScale(MediaPlayer.ScaleType.SURFACE_FILL);
                else
                    player.setVideoScale(MediaPlayer.ScaleType.SURFACE_BEST_FIT);
                player.setAspectRatio(null);
                player.getVLCVout().setWindowSize(wh[0], wh[1]);
            } catch (Exception ignored) {}
        }
    }

    private void applyZoom() {
        for (SurfaceView s : new SurfaceView[]{videoSurface, subSurface}) {
            s.setScaleX(zoomScale);
            s.setScaleY(zoomScale);
            s.setTranslationX(panX);
            s.setTranslationY(panY);
        }
    }

    private void resetZoom() {
        zoomScale = 1f; panX = 0f; panY = 0f;
        if (videoSurface != null) applyZoom();
    }

    // ---------- Controls ----------
    private void playIndex(int newIndex) {
        if (newIndex < 0 || newIndex >= queue.size()) {
            Toast.makeText(this, newIndex < 0 ? Lang.tr("এর আগের কিছু নেই") : Lang.tr("এর পরের কিছু নেই"),
                    Toast.LENGTH_SHORT).show();
            return;
        }
        saveResume();
        autoSwitchDone = false; // new video: one Auto fallback allowed
        index = newIndex;
        item = queue.get(index);
        videoW = 0; videoH = 0;
        startPlayback(0);
    }

    private void updatePlayIcon(boolean playing) {
        Ui.setPlayIcon(playBtn, playing, Lang.t("play"), Lang.t("pause"));
    }

    private void togglePlay() {
        if (player == null) return;
        if (safePlaying()) {
            wantPlaying = false;
            try { player.pause(); } catch (Exception ignored) {}
            updatePlayIcon(false);
            saveResume();
            ui.removeCallbacks(hideControls);
        } else {
            wantPlaying = true;
            requestFocus();
            try {
                // libVLC play() resumes a paused input (pause() toggles).
                player.play();
                updatePlayIcon(true);
                scheduleHide();
                // Defensive: if still not playing shortly after, restart
                // playback at the current position (dead-button guard).
                final int gen = generation;
                ui.postDelayed(() -> {
                    if (gen == generation && !isFinishing() && player != null
                            && !safePlaying() && everPlayed && wantPlaying) {
                        startPlayback((int) safeTime());
                    }
                }, 1500);
            } catch (Exception e) {
                startPlayback((int) safeTime());
            }
        }
        PowerBgService.refresh(this);
    }

    private void seekBy(int deltaMs) { seekBy(deltaMs, false); }

    private void seekBy(int deltaMs, boolean doubleTap) {
        if (player == null) return;
        long pos = safeTime();
        long dur = safeLength();
        long target = Math.max(0, dur > 0 ? Math.min(dur, pos + deltaMs) : pos + deltaMs);
        try { player.setTime(target); } catch (Exception ignored) {}
        int secs = Math.abs(deltaMs) / 1000;
        if (doubleTap && seekIndicator != null && !locked) {
            // v3.2: side indicator, cumulative, no centre text.
            seekIndicator.show(deltaMs > 0, secs);
        } else {
            showGestureLabel(deltaMs < 0 ? "-" + secs + "s" : secs + "s ");
        }
    }

    private void applySpeed() {
        if (player != null) {
            try { player.setRate(speed); } catch (Exception ignored) {}
        }
        speedBtn.setText(speed + "x");
    }

    private void showSpeedDialog() {
        final float[] speeds = {0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f, 4f};
        String[] labels = new String[speeds.length];
        int checked = 3;
        for (int i = 0; i < speeds.length; i++) {
            labels[i] = speeds[i] + "x" + (speeds[i] == 1f ? Lang.tr(" (স্বাভাবিক)") : "");
            if (Math.abs(speeds[i] - speed) < 0.01) checked = i;
        }
        Ui.showSideChoice(this, Lang.tr("Speed বেছে নিন"), R.drawable.ic_speed,
                        labels, checked, which -> {
                    speed = speeds[which];
                    applySpeed();
                    
                    scheduleHide();
                });
    }

    private void showAudioDialog() {
        if (player == null) return;
        MediaPlayer.TrackDescription[] tracks;
        try { tracks = player.getAudioTracks(); } catch (Exception e) { tracks = null; }
        if (tracks == null || tracks.length == 0) {
            Toast.makeText(this, Lang.tr("অডিও track পাওয়া যায়নি"), Toast.LENGTH_LONG).show();
            return;
        }
        if (tracks.length == 1) {
            Toast.makeText(this, Lang.tr("একটাই অডিও track আছে: ") + tracks[0].name,
                    Toast.LENGTH_LONG).show();
            return;
        }
        String[] labels = new String[tracks.length];
        int checked = -1;
        int current = -1;
        try { current = player.getAudioTrack(); } catch (Exception ignored) {}
        for (int i = 0; i < tracks.length; i++) {
            String nm = tracks[i].name == null ? "" : tracks[i].name.trim();
            labels[i] = nm.isEmpty()
                    ? Lang.tr("অডিও ") + (i + 1) : nm;
            if (tracks[i].id == current) checked = i;
        }
        final MediaPlayer.TrackDescription[] ft = tracks;
        String[] withDelay = java.util.Arrays.copyOf(labels, labels.length + 1);
        withDelay[labels.length] = Lang.tr("অডিও sync delay");
        Ui.showSideChoice(this, Lang.tr("অডিও ভাষা বেছে নিন (Dual Audio)"),
                R.drawable.ic_audio, withDelay, checked, which -> {
                    if (which == ft.length) { showDelayDialog(true); return; }
                    boolean ok = false;
                    try { ok = player.setAudioTrack(ft[which].id); } catch (Exception ignored) {}
                    if (ok) {
                        // v4.0.2: remember per video across restarts.
                        store.saveAudioChoice(item, TrackChoice.capture(
                                trackCands(ft), which));
                    }
                    Toast.makeText(this, ok ? Lang.tr("অডিও বদল হলো: ") + ft[which].name
                            : Lang.tr("এই অডিও track চালানো গেল না"), Toast.LENGTH_SHORT).show();
                    scheduleHide();
                });
    }

    /** v4.0.5: explicit size list; tap 26 saves 26 and our
     *  overlay redraws at 26sp instantly (no engine restart).
     *  Only the VLC-rendered fallback still needs the v4.0.4
     *  LibVLC instance recreate for freetype to notice. */
    private void showSubSizeChoice() {
        int[] sizes = TrackChoice.SUB_SIZES;
        String[] labels = new String[sizes.length];
        for (int i = 0; i < sizes.length; i++) {
            labels[i] = String.valueOf(sizes[i]);
        }
        int checked = TrackChoice.subSizeIndex(SubSize.get(this));
        Ui.showSideChoice(this, Lang.tr("Subtitle text size"),
                R.drawable.ic_subtitles, labels, checked, which -> {
                    int saved = SubSize.set(this, sizes[which],
                            "power-player");
                    Toast.makeText(this, Lang.tr("Subtitle size: ")
                            + saved, Toast.LENGTH_SHORT).show();
                    boolean wasApplied = saved != appliedSubSize;
                    appliedSubSize = saved;
                    applySubtitleStyle();
                    // v4.2.7: ALWAYS show the new size live on
                    // our overlay text (exact sp), whatever the
                    // engagement state - selecting 40 must
                    // visibly enlarge immediately.
                    if (subtitleView != null) {
                        subtitleView.bringToFront();
                        boolean hadCue = subtitleView
                                .getVisibility() == View.VISIBLE
                                && subtitleView.getText() != null
                                && subtitleView.getText().length() > 0
                                && overlayActive;
                        if (overlayActive) {
                            lastOverlayText = null;
                            updateOverlay(safeTime());
                        }
                        if (!hadCue) {
                            setSubtitleText("Subtitle " + saved);
                            ui.postDelayed(() -> {
                                if (("Subtitle " + saved).equals(
                                        String.valueOf(
                                                subtitleView
                                                        .getText()))) {
                                    lastOverlayText = null;
                                    if (overlayActive) {
                                        updateOverlay(safeTime());
                                    } else {
                                        setSubtitleText("");
                                    }
                                }
                            }, 1800);
                        }
                    }
                    if (!overlayActive && !subOffChosen
                            && externalSubUri == null
                            && !extractionInFlight) {
                        // v4.2.8: size change never restarts an
                        // in-flight extraction (single job).
                        // Overlay not engaged (VLC small text):
                        // size change retries engagement first;
                        // freetype instance recreate is only a
                        // last resort if probing still fails.
                        CrashLog.note(this, "subtitle overlay"
                                + " trigger: size change subSize="
                                + saved + " fallback="
                                + vlcSubFallback);
                        fallbackRetries = 0;
                        vlcSubFallback = false;
                        adoptAttempts = 0;
                        playbackStartedMs = 0;
                        probeEmbeddedSubtitles("size-change");
                        if (wasApplied) {
                            ui.postDelayed(() -> {
                                if (!overlayActive
                                        && vlcSubFallback
                                        && !isFinishing()) {
                                    recreateEngineForSubtitleSize();
                                }
                            }, 6000);
                        }
                    }
                    scheduleHide();
                });
    }

    private void showSubtitleDialog() {
        if (player == null) return;
        MediaPlayer.TrackDescription[] tracks;
        try { tracks = player.getSpuTracks(); } catch (Exception e) { tracks = null; }
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Integer> ids = new ArrayList<>();
        labels.add(Lang.tr("Subtitle বন্ধ"));
        ids.add(-1);
        if (tracks != null) {
            for (MediaPlayer.TrackDescription t : tracks) {
                if (t.id < 0) continue;
                labels.add(t.name);
                ids.add(t.id);
            }
        }
        labels.add(Lang.tr("Subtitle ফাইল থেকে নিন (.srt/.ass/.ssa/.vtt)"));
        labels.add(Lang.t("subtitle_lines")
                + (cues.isEmpty() ? "" : " (" + cues.size() + ")"));
        labels.add(Lang.tr("Subtitle delay বদলান"));
        labels.add(Lang.tr("Subtitle size/রঙ/অবস্থান"));
        labels.add(Lang.t("subtitle_reset_position"));
        final MediaPlayer.TrackDescription[] ftracks = tracks;
        final int fileIdx = labels.size() - 5;
        final int linesIdx = labels.size() - 4;
        final int delayIdx = labels.size() - 3;
        final int sizeIdx = labels.size() - 2;
        final int resetIdx = labels.size() - 1;
        int checkedSub = -1;
        if (subOffChosen) checkedSub = 0;
        else if (overlayActive && externalSubUri == null
                && overlayOrdinal >= 0) checkedSub = overlayOrdinal + 1;
        else if (vlcSubFallback && player != null) {
            try {
                int sid = player.getSpuTrack();
                for (int i = 1; i < ids.size(); i++) {
                    if (ids.get(i) == sid) { checkedSub = i; break; }
                }
            } catch (Exception ignored) {}
        }
        Ui.showSideChoice(this, Lang.t("subtitles"), R.drawable.ic_subtitles,
                labels.toArray(new String[0]), checkedSub, which -> {
                    if (which == fileIdx) {
                        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        pick.setType("*/*");
                        pick.addCategory(Intent.CATEGORY_OPENABLE);
                        try { startActivityForResult(pick, REQ_SUB); }
                        catch (Exception e) {
                            Toast.makeText(this, Lang.tr("ফাইল বাছার app পাওয়া যায়নি"),
                                    Toast.LENGTH_LONG).show();
                        }
                    } else if (which == linesIdx) {
                        showSubtitleLines();
                    } else if (which == delayIdx) {
                        showDelayDialog(false);
                    } else if (which == sizeIdx) {
                        showSubSizeChoice();
                    } else if (which == resetIdx) {
                        // v4.0.9: clear dragged position.
                        SubtitleDrag.reset(this);
                        applySubtitleStyle();
                        Toast.makeText(this,
                                Lang.t("subtitle_reset_position"),
                                Toast.LENGTH_SHORT).show();
                    } else if (ids.get(which) < 0) {
                        selectSubtitleOff();
                        TrackChoice.Saved off = new TrackChoice.Saved();
                        off.off = true;
                        store.saveSubtitleChoice(item, off);
                        Toast.makeText(this, labels.get(which),
                                Toast.LENGTH_SHORT).show();
                    } else {
                        // ids[0] is the Off entry; real subtitle
                        // ordinal is which-1 among id>=0 tracks.
                        ArrayList<TrackChoice.Cand> cands =
                                new ArrayList<>();
                        if (ftracks != null) {
                            for (MediaPlayer.TrackDescription t
                                    : ftracks) {
                                if (t.id >= 0) cands.add(
                                        new TrackChoice.Cand(
                                                "", t.name));
                            }
                        }
                        store.saveSubtitleChoice(item,
                                TrackChoice.capture(cands, which - 1));
                        selectEmbeddedSubtitle(which - 1,
                                ids.get(which), labels.get(which), false);
                        Toast.makeText(this, labels.get(which),
                                Toast.LENGTH_SHORT).show();
                    }
                    scheduleHide();
                });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (FileOps.handleResult(this, requestCode, resultCode)) return;
        if (requestCode == REQ_SUB && resultCode == RESULT_OK && data != null
                && data.getData() != null && player != null) {
            loadExternalSubtitle(data.getData(), false);
        }
    }

    private void showDelayDialog(boolean audio) {
        long current = audio ? 0 : subDelayMs;
        try { if (audio) current = player.getAudioDelay(); }
        catch (Exception ignored) {}
        final long[] steps = {-2000, -1000, -500, -250, -100, 0, 100, 250, 500, 1000, 2000};
        String[] labels = new String[steps.length];
        int checked = 5;
        for (int i = 0; i < steps.length; i++) {
            labels[i] = (steps[i] > 0 ? "+" : "") + steps[i] + " ms"
                    + (steps[i] == 0 ? Lang.tr(" (স্বাভাবিক)") : "");
            if (steps[i] == current) checked = i;
        }
        Ui.showSideChoice(this, audio ? Lang.tr("অডিও sync delay (শব্দ আগে/পরে)")
                        : Lang.tr("Subtitle delay (লেখা আগে/পরে)"),
                R.drawable.ic_timer, labels, checked, which -> {
                    boolean ok = false;
                    try {
                        if (audio) {
                            ok = player.setAudioDelay(steps[which]);
                        } else {
                            // Overlay delay is ours; also tell VLC
                            // for the fallback rendering path.
                            subDelayMs = steps[which];
                            ok = true;
                            try { player.setSpuDelay(steps[which]); }
                            catch (Exception ignored) {}
                            lastOverlayText = null;
                            updateOverlay(safeTime());
                        }
                    } catch (Exception ignored) {}
                    Toast.makeText(this, ok ? Lang.tr("Delay: ") + labels[which]
                            : Lang.tr("Delay বসানো গেল না"), Toast.LENGTH_SHORT).show();
                    scheduleHide();
                });
    }

    private static ArrayList<TrackChoice.Cand> trackCands(
            MediaPlayer.TrackDescription[] tracks) {
        ArrayList<TrackChoice.Cand> out = new ArrayList<>();
        if (tracks != null) {
            for (MediaPlayer.TrackDescription t : tracks) {
                out.add(new TrackChoice.Cand("", t.name));
            }
        }
        return out;
    }

    /**
     * v4.0.2: re-apply this video's saved audio/subtitle choice
     * (wins over global default + engine-switch state). VLC
     * track names carry the language ("Hindi - ..."), matched
     * by TrackChoice against Built-in's ISO codes too, so a
     * choice saved in one engine applies in the other.
     */
    private void applySavedTracks() {
        if (savedTracksApplied || player == null || item == null) return;
        try {
            MediaPlayer.TrackDescription[] at = player.getAudioTracks();
            MediaPlayer.TrackDescription[] sp = player.getSpuTracks();
            boolean hasAudio = at != null && at.length > 0;
            boolean hasSub = false;
            if (sp != null) {
                for (MediaPlayer.TrackDescription t : sp) {
                    if (t.id >= 0) { hasSub = true; break; }
                }
            }
            if (!hasAudio && !hasSub) return; // retry from ticker
            // v4.0.6: audio may enumerate before subtitles;
            // only mark applied once subtitles were handled,
            // else the saved subtitle choice was lost.
            if (hasSub) savedTracksApplied = true;
            if (hasAudio && !savedAudioApplied) {
                savedAudioApplied = true;
                int ai = TrackChoice.match(trackCands(at),
                        store.savedAudioChoice(item));
                if (ai >= 0 && ai < at.length) {
                    player.setAudioTrack(at[ai].id);
                }
            }
            TrackChoice.Saved sub = store.savedSubtitleChoice(item);
            if (sub.off) {
                if (externalSubUri == null) selectSubtitleOff();
            } else if (hasSub && externalSubUri == null) {
                ArrayList<MediaPlayer.TrackDescription> real =
                        new ArrayList<>();
                for (MediaPlayer.TrackDescription t : sp) {
                    if (t.id >= 0) real.add(t);
                }
                int si = TrackChoice.match(trackCands(
                        real.toArray(new MediaPlayer.TrackDescription[0])),
                        sub);
                if (si >= 0 && si < real.size()) {
                    selectEmbeddedSubtitle(si, real.get(si).id,
                            real.get(si).name, true);
                }
            }
        } catch (Exception ignored) {}
    }

    private void applyDefaultTracks() {
        if (player == null) return;
        SharedPreferences p = getSharedPreferences("settings", MODE_PRIVATE);
        String defAudio = p.getString("defAudioLang", "none");
        if (defAudio != null && !"none".equals(defAudio)) {
            try {
                MediaPlayer.TrackDescription[] tracks = player.getAudioTracks();
                if (tracks != null) {
                    for (MediaPlayer.TrackDescription t : tracks) {
                        if (t.name != null && t.name.toLowerCase(Locale.US).contains(defAudio)) {
                            player.setAudioTrack(t.id);
                            break;
                        }
                    }
                }
            } catch (Exception ignored) {}
        }
        String defSub = p.getString("defSubLang", "none");
        if (defSub != null && !"none".equals(defSub)
                && externalSubUri == null && overlayOrdinal < 0
                && !subOffChosen) {
            try {
                MediaPlayer.TrackDescription[] tracks = player.getSpuTracks();
                if (tracks != null) {
                    int ordinal = -1;
                    for (MediaPlayer.TrackDescription t : tracks) {
                        if (t.id < 0) continue;
                        ordinal++;
                        if (t.name != null
                                && t.name.toLowerCase(Locale.US).contains(defSub)) {
                            selectEmbeddedSubtitle(ordinal, t.id,
                                    t.name, true);
                            break;
                        }
                    }
                }
            } catch (Exception ignored) {}
        }
    }

    private String aspectLabel() {
        switch (aspectMode) {
            case "auto": return Lang.tr("Auto (full screen)");
            case "fill": return Lang.tr("Fill (screen ভরাট)");
            default: return Lang.tr("Fit (আসল অনুপাত)");
        }
    }

    // ---------- More menu ----------
    private void showMoreMenu() {
        java.util.List<Ui.PanelItem> items = new java.util.ArrayList<>();
        items.add(new Ui.PanelItem(R.drawable.ic_aspect, Lang.tr("Aspect ratio"),
                aspectLabel(), true, false, this::showAspectDialog));
        items.add(new Ui.PanelItem(R.drawable.ic_zoom,
                Lang.tr("Zoom reset (pinch করে zoom করুন)"),
                () -> { resetZoom(); scheduleHide(); }));
        items.add(new Ui.PanelItem(R.drawable.ic_frame,
                Lang.tr("ফ্রেম পেছনে • ফ্রেম সামনে"), null, true, false,
                this::showFrameDialog));
        items.add(new Ui.PanelItem(R.drawable.ic_timer, Lang.tr("Sleep timer"),
                sleepAtMs > System.currentTimeMillis()
                        ? Lang.tr("বাকি ") + Ui.fmtTime(sleepAtMs - System.currentTimeMillis())
                        : null,
                true, false, this::showSleepDialog));
        items.add(new Ui.PanelItem(R.drawable.ic_camera,
                Lang.tr("Screenshot নিন"), this::takeScreenshot));
        items.add(new Ui.PanelItem(R.drawable.ic_ab, abLabel(), this::showAbDialog));
        items.add(new Ui.PanelItem(R.drawable.ic_bookmark,
                Lang.tr("Bookmark (এই জায়গা মনে রাখুন)"), null, true, false,
                this::showBookmarks));
        items.add(new Ui.PanelItem(R.drawable.ic_star,
                store.isFavorite(item.uri) ? Lang.tr("পছন্দ থেকে সরান")
                        : Lang.tr("পছন্দে যোগ করুন"), () -> {
                    boolean now = store.toggleFavorite(item.uri);
                    Toast.makeText(this, now ? Lang.tr("পছন্দে যোগ হলো")
                            : Lang.tr("পছন্দ থেকে সরানো হলো"), Toast.LENGTH_SHORT).show();
                    scheduleHide();
                }));
        items.add(new Ui.PanelItem(R.drawable.ic_cast,
                Lang.tr("Cast (TV-তে পাঠান)"), null, true, false,
                this::showCastDialog));
        items.add(new Ui.PanelItem(R.drawable.ic_headphones, Lang.t("background_audio"),
                bgAudio ? Lang.tr("(চালু)") : null, false, bgAudio, this::toggleBgAudio));
        items.add(new Ui.PanelItem(R.drawable.ic_rotate, Lang.t("rotate"),
                this::toggleRotate));
        items.add(new Ui.PanelItem(R.drawable.ic_info,
                Lang.tr("ভিডিওর তথ্য"), this::showInfo));
        items.add(new Ui.PanelItem(R.drawable.ic_engine, Lang.t("video_engine"),
                "Power", true, false, this::showEngineDialog));
        if (item != null && !FileOps.isNetwork(item.uri)) {
            items.add(new Ui.PanelItem(R.drawable.ic_rename, Lang.t("rename"),
                    () -> FileOps.showRename(this, item, (ok, name, path, uri) -> {
                        if (ok && titleView != null) titleView.setText(item.title);
                        scheduleHide();
                    })));
            items.add(new Ui.PanelItem(R.drawable.ic_folder, Lang.t("open_folder"),
                    () -> FileOps.openFolder(this, item)));
            items.add(new Ui.PanelItem(R.drawable.ic_delete, Lang.t("delete"),
                    this::deleteCurrent));
        }
        Ui.showSidePanel(this, Lang.tr("আরো option"), items);
    }

    private void deleteCurrent() {
        if (item == null) return;
        final MediaItem target = item;
        wantPlaying = false;
        try { if (player != null) player.pause(); } catch (Exception ignored) {}
        updatePlayIcon(false);
        java.util.ArrayList<MediaItem> one = new java.util.ArrayList<>();
        one.add(target);
        FileOps.confirmDelete(this, one, (deleted, failed) -> {
            if (!deleted.contains(target.uri)) { scheduleHide(); return; }
            queue.remove(target);
            QueueHolder.videoQueue = new java.util.ArrayList<>(queue);
            if (queue.isEmpty()) { finish(); return; }
            if (index >= queue.size()) index = queue.size() - 1;
            QueueHolder.videoIndex = index;
            item = queue.get(index);
            autoSwitchDone = false;
            videoW = 0; videoH = 0;
            wantPlaying = true;
            startPlayback(0);
        });
    }

    private void showFrameDialog() {
        Ui.showSideChoice(this, Lang.tr("ফ্রেম ধরে ধরে (pause অবস্থায়)"),
                R.drawable.ic_frame,
                new String[]{Lang.tr("এক ফ্রেম পেছনে"), Lang.tr("এক ফ্রেম সামনে")}, -1,
                which -> { frameStep(which == 0 ? -1 : 1); scheduleHide(); });
    }

    private void showAspectDialog() {
        final String[][] modes = {{"auto", Lang.tr("Auto — landscape-এ full screen")},
                {"fit", Lang.tr("Fit — আসল অনুপাত")},
                {"fill", Lang.tr("Fill — screen ভরাট (কিনারা কাটতে পারে)")}};
        String[] labels = new String[modes.length];
        int checked = 0;
        for (int i = 0; i < modes.length; i++) {
            labels[i] = modes[i][1];
            if (modes[i][0].equals(aspectMode)) checked = i;
        }
        Ui.showSideChoice(this, Lang.tr("Aspect ratio"), R.drawable.ic_aspect,
                        labels, checked, which -> {
                    aspectMode = modes[which][0];
                    AspectMode.set(this, aspectMode);
                    resetZoom();
                    adjustSurfaceSize();
                    
                    scheduleHide();
                });
    }

    private void frameStep(int dir) {
        if (player == null) return;
        try {
            if (safePlaying()) {
                player.pause();
                updatePlayIcon(false);
            }
            player.setTime(Math.max(0, safeTime() + dir * 33));
            showGestureLabel(dir < 0 ? Lang.tr("ফ্রেম") : Lang.tr("ফ্রেম "));
        } catch (Exception ignored) {}
    }

    private void showSleepDialog() {
        final int[] mins = {0, 5, 15, 30, 45, 60, 90};
        String[] labels = new String[mins.length];
        labels[0] = Lang.tr("বন্ধ");
        for (int i = 1; i < mins.length; i++) labels[i] = mins[i] + Lang.tr(" মিনিট পর থামবে");
        Ui.showSideChoice(this, Lang.tr("Sleep timer"), R.drawable.ic_timer,
                        labels, -1, which -> {
                    if (sleepRunnable != null) sleepHandler.removeCallbacks(sleepRunnable);
                    sleepRunnable = null;
                    sleepAtMs = 0;
                    if (mins[which] > 0) {
                        sleepAtMs = System.currentTimeMillis() + mins[which] * 60000L;
                        sleepRunnable = () -> {
                            if (player != null) {
                                try { player.pause(); } catch (Exception ignored) {}
                                updatePlayIcon(false);
                                saveResume();
                            }
                            sleepAtMs = 0;
                            Toast.makeText(this, Lang.tr("Sleep timer: ভিডিও থামলো"),
                                    Toast.LENGTH_LONG).show();
                        };
                        sleepHandler.postDelayed(sleepRunnable, mins[which] * 60000L);
                        Toast.makeText(this, mins[which] + Lang.tr(" মিনিট পর থামবে "),
                                Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this, Lang.tr("Sleep timer বন্ধ"), Toast.LENGTH_SHORT).show();
                    }
                    scheduleHide();
                });
    }

    private void takeScreenshot() {
        if (videoW <= 0 || videoSurface.getWidth() <= 0) {
            Toast.makeText(this, Lang.tr("Screenshot নেওয়ার মতো ভিডিও নেই"), Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            final Bitmap bmp = Bitmap.createBitmap(
                    videoSurface.getWidth(), videoSurface.getHeight(), Bitmap.Config.ARGB_8888);
            PixelCopy.request(videoSurface, bmp, result -> {
                if (result == PixelCopy.SUCCESS) saveScreenshot(bmp);
                else Toast.makeText(this, Lang.tr("Power engine-এ screenshot নেওয়া গেল না"),
                        Toast.LENGTH_LONG).show();
            }, ui);
        } catch (Exception e) {
            Toast.makeText(this, Lang.tr("Screenshot নেওয়া গেল না"), Toast.LENGTH_SHORT).show();
        }
        scheduleHide();
    }

    private void saveScreenshot(final Bitmap bmp) {
        new Thread(() -> {
            String name = "VMPlayer-" + System.currentTimeMillis() + ".png";
            boolean ok = false;
            String where = "";
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                    cv.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                    cv.put(MediaStore.Images.Media.RELATIVE_PATH,
                            Environment.DIRECTORY_PICTURES + "/VM Player");
                    Uri uri = getContentResolver().insert(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                    if (uri != null) {
                        OutputStream out = getContentResolver().openOutputStream(uri);
                        if (out != null) {
                            ok = bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
                            out.close();
                            where = "Pictures/VM Player";
                        }
                    }
                } else {
                    File dir = new File(getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                            "VM Player");
                    if (!dir.exists()) dir.mkdirs();
                    File f = new File(dir, name);
                    OutputStream out = new FileOutputStream(f);
                    ok = bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
                    out.close();
                    where = f.getAbsolutePath();
                }
            } catch (Exception ignored) {}
            final boolean fok = ok;
            final String fwhere = where;
            ui.post(() -> Toast.makeText(this, fok
                    ? Lang.tr("Screenshot সেভ হলো: ") + fwhere
                    : Lang.tr("Screenshot সেভ করা গেল না"), Toast.LENGTH_LONG).show());
        }).start();
    }


    // ---------- A-B repeat (v2.1) ----------
    private String abLabel() {
        if (abA >= 0 && abB > abA)
            return Lang.tr("A-B Repeat: ") + Ui.fmtTime(abA) + " → " + Ui.fmtTime(abB) + Lang.tr(" (চালু)");
        if (abA >= 0) return Lang.tr("A-B Repeat: A=") + Ui.fmtTime(abA) + Lang.tr(", B বসান");
        return Lang.tr("A-B Repeat (একই অংশ বারবার)");
    }

    private void showAbDialog() {
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        labels.add(Lang.tr("এখনকার জায়গা A করুন (") + Ui.fmtTime(safeTime()) + ")");
        actions.add(() -> {
            abA = safeTime();
            if (abB <= abA) abB = -1;
            Toast.makeText(this, Lang.tr("A বসানো হলো: ") + Ui.fmtTime(abA)
                    + (abB > abA ? "" : Lang.tr(" — এবার B বসান")), Toast.LENGTH_SHORT).show();
            scheduleHide();
        });
        labels.add(Lang.tr("এখনকার জায়গা B করুন (") + Ui.fmtTime(safeTime()) + ")");
        actions.add(() -> {
            long now = safeTime();
            if (abA < 0) {
                Toast.makeText(this, Lang.tr("আগে A বসান"), Toast.LENGTH_SHORT).show();
            } else if (now <= abA) {
                Toast.makeText(this, Lang.tr("B, A-এর পরে হতে হবে"), Toast.LENGTH_LONG).show();
            } else {
                abB = now;
                try { player.setTime(abA); } catch (Exception ignored) {}
                Toast.makeText(this, Lang.tr("A-B চালু: ") + Ui.fmtTime(abA)
                        + " → " + Ui.fmtTime(abB), Toast.LENGTH_SHORT).show();
            }
            scheduleHide();
        });
        if (abA >= 0 || abB >= 0) {
            labels.add(Lang.tr("A-B বন্ধ করুন"));
            actions.add(() -> {
                abA = -1; abB = -1;
                Toast.makeText(this, Lang.tr("A-B Repeat বন্ধ"), Toast.LENGTH_SHORT).show();
                scheduleHide();
            });
        }
        Ui.showSideChoice(this, Lang.tr("A-B Repeat"), R.drawable.ic_ab,
                labels.toArray(new String[0]), -1,
                which -> actions.get(which).run());
    }

    private void showBookmarks() {
        final ArrayList<Store.Bookmark> list = store.bookmarks(item.uri);
        ArrayList<String> labels = new ArrayList<>();
        labels.add(Lang.tr("এখনকার জায়গায় bookmark (") + Ui.fmtTime(safeTime()) + ")");
        for (Store.Bookmark b : list) {
            labels.add(Ui.fmtTime(b.pos)
                    + (b.label == null || b.label.isEmpty() ? "" : " — " + b.label));
        }
        if (!list.isEmpty()) labels.add(Lang.tr("Bookmark মুছুন…"));
        Ui.showSideChoice(this, Lang.tr("Bookmark"), R.drawable.ic_bookmark,
                labels.toArray(new String[0]), -1, which -> {
                    if (which == 0) {
                        Store.Bookmark b = new Store.Bookmark();
                        b.pos = (int) safeTime();
                        b.label = "";
                        list.add(b);
                        store.saveBookmarks(item.uri, list);
                        Toast.makeText(this, Lang.tr("Bookmark যোগ হলো: ") + Ui.fmtTime(b.pos),
                                Toast.LENGTH_SHORT).show();
                    } else if (which <= list.size()) {
                        int pos = list.get(which - 1).pos;
                        try { player.setTime(pos); } catch (Exception ignored) {}
                        showGestureLabel(Ui.fmtTime(pos));
                    } else {
                        String[] del = new String[list.size()];
                        for (int i = 0; i < list.size(); i++)
                            del[i] = Ui.fmtTime(list.get(i).pos);
                        Ui.showSideChoice(this, Lang.tr("কোন bookmark মুছবেন?"),
                                R.drawable.ic_bookmark, del, -1, w -> {
                                    list.remove(w);
                                    store.saveBookmarks(item.uri, list);
                                    Toast.makeText(this, Lang.tr("Bookmark মোছা হলো"),
                                            Toast.LENGTH_SHORT).show();
                                });
                    }
                    scheduleHide();
                });
    }

    private void showInfo() {
        StringBuilder sb = new StringBuilder();
        sb.append(Lang.tr("নাম: ")).append(item.title).append("\n");
        sb.append(Lang.tr("Engine: Power (libVLC ")).append(safeVlcVersion()).append(")\n");
        if (videoW > 0) sb.append("Resolution: ").append(videoW).append("×").append(videoH).append("\n");
        long dur = safeLength();
        if (dur > 0) sb.append(Lang.tr("সময়: ")).append(Ui.fmtTime(dur)).append("\n");
        if (item.sizeBytes > 0) sb.append("Size: ").append(Ui.fmtSize(item.sizeBytes)).append("\n");
        sb.append("Subtitle: ").append(subDiagState);
        if (!subDiagDetail.isEmpty())
            sb.append(" (").append(subDiagDetail).append(")");
        sb.append(", size ").append(SubSize.get(this))
                .append(", cues ").append(cues.size())
                .append(", ordinal ").append(overlayOrdinal)
                .append("\n");
        try {
            if (media != null) {
                int n = media.getTrackCount();
                for (int i = 0; i < n; i++) {
                    IMedia.Track t = media.getTrack(i);
                    if (t == null) continue;
                    sb.append("Track ").append(i + 1).append(": ")
                            .append(t.codec == null ? "?" : t.codec);
                    if (t.language != null && !t.language.isEmpty())
                        sb.append(" (").append(t.language).append(")");
                    if (t instanceof IMedia.VideoTrack) {
                        IMedia.VideoTrack vt = (IMedia.VideoTrack) t;
                        sb.append(", ").append(vt.width).append("×").append(vt.height);
                        if (vt.frameRateDen > 0)
                            sb.append(", ").append(String.format(Locale.US, "%.2f",
                                    (double) vt.frameRateNum / vt.frameRateDen)).append(" fps");
                    }
                    if (t instanceof IMedia.AudioTrack) {
                        IMedia.AudioTrack at = (IMedia.AudioTrack) t;
                        sb.append(", ").append(at.channels).append("ch, ")
                                .append(at.rate).append(" Hz");
                    }
                    if (t.bitrate > 0) sb.append(", ").append(t.bitrate / 1000).append(" kbps");
                    sb.append("\n");
                }
            }
        } catch (Throwable ignored) {}
        if (isFinishing() || isDestroyed()) return;
        Ui.dialog(this)
                .setIcon(R.drawable.ic_info)
                .setTitle(Lang.tr("ভিডিওর তথ্য"))
                .setMessage(sb.toString().trim())
                .setPositiveButton(Lang.tr("ঠিক আছে"), null)
                .show();
        scheduleHide();
    }

    private String safeVlcVersion() {
        try { return LibVLC.version(); } catch (Throwable t) { return ""; }
    }

    // ---------- Cast (Chromecast / DLNA via libVLC renderer discovery) ----------
    private void showCastDialog() {
        if (libVlc == null || player == null) {
            Toast.makeText(this, Lang.tr("Engine এখনো তৈরি হয়নি"), Toast.LENGTH_SHORT).show();
            return;
        }
        stopDiscovery();
        renderers.clear();
        Toast.makeText(this, Lang.tr("TV / Cast device খোঁজা হচ্ছে… (একই Wi-Fi-তে থাকতে হবে)"),
                Toast.LENGTH_LONG).show();
        try {
            WifiManager wm = (WifiManager) getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                multicastLock = wm.createMulticastLock("zenplay-cast");
                multicastLock.setReferenceCounted(false);
                multicastLock.acquire();
            }
        } catch (Exception ignored) {}
        try {
            RendererDiscoverer.Description[] descs = RendererDiscoverer.list(libVlc);
            if (descs != null) {
                for (RendererDiscoverer.Description desc : descs) {
                    RendererDiscoverer rd = new RendererDiscoverer(libVlc, desc.name);
                    rd.setEventListener(event -> ui.post(() -> {
                        RendererItem ri = event.getItem();
                        if (ri == null) return;
                        if (event.type == RendererDiscoverer.Event.ItemAdded) {
                            boolean exists = false;
                            for (RendererItem r : renderers) if (r.equals(ri)) exists = true;
                            if (!exists) renderers.add(ri);
                        } else if (event.type == RendererDiscoverer.Event.ItemDeleted) {
                            renderers.remove(ri);
                        }
                    }));
                    if (rd.start()) discoverers.add(rd);
                    else try { rd.release(); } catch (Exception ignored) {}
                }
            }
        } catch (Throwable t) {
            Toast.makeText(this, Lang.tr("Cast খোঁজা শুরু করা গেল না: ") + t, Toast.LENGTH_LONG).show();
            return;
        }
        ui.postDelayed(() -> {
            if (isFinishing()) return;
            ArrayList<String> labels = new ArrayList<>();
            labels.add(Lang.tr("এই ফোনেই চালান") + (activeRenderer == null ? " *" : ""));
            for (RendererItem r : renderers) {
                String name = r.displayName != null && !r.displayName.isEmpty()
                        ? r.displayName : r.name;
                labels.add(name + " (" + r.type + ")"
                        + (r.equals(activeRenderer) ? " *" : ""));
            }
            if (renderers.isEmpty()) {
                labels.add(Lang.tr("কোনো TV/Cast device পাওয়া যায়নি — একই Wi-Fi-তে TV চালু আছে কিনা দেখুন"));
            }
            Ui.showSideChoice(this, Lang.tr("Cast — কোথায় চলবে?"),
                    R.drawable.ic_cast, labels.toArray(new String[0]), -1, which -> {
                        if (which == 0) {
                            try { player.setRenderer(null); } catch (Exception ignored) {}
                            activeRenderer = null;
                            Toast.makeText(this, Lang.tr("এই ফোনেই চলবে "), Toast.LENGTH_SHORT).show();
                        } else if (which - 1 < renderers.size()) {
                            RendererItem r = renderers.get(which - 1);
                            int rc = -1;
                            try { rc = player.setRenderer(r); } catch (Exception ignored) {}
                            if (rc == 0) {
                                activeRenderer = r;
                                Toast.makeText(this, Lang.tr("Cast চালু: ")
                                        + (r.displayName != null ? r.displayName : r.name),
                                        Toast.LENGTH_LONG).show();
                            } else {
                                Toast.makeText(this, Lang.tr("এই device-এ Cast করা গেল না"),
                                        Toast.LENGTH_LONG).show();
                            }
                        }
                        scheduleHide();
                    });
        }, 3000);
    }

    private void stopDiscovery() {
        for (RendererDiscoverer rd : discoverers) {
            try { rd.stop(); } catch (Exception ignored) {}
            try { rd.release(); } catch (Exception ignored) {}
        }
        discoverers.clear();
        if (multicastLock != null) {
            try { if (multicastLock.isHeld()) multicastLock.release(); }
            catch (Exception ignored) {}
            multicastLock = null;
        }
    }

    // ---------- Resume ----------
    private int resumePosition(long duration) {
        if (!getSharedPreferences("settings", MODE_PRIVATE).getBoolean("resume", true)) return 0;
        int pos = store.resumePos(item.uri);
        if (pos < 10000) return 0;
        if (duration > 0 && pos > duration - 10000) return 0;
        return pos;
    }

    private void saveResume() {
        if (player == null || item == null || !everPlayed) return;
        long pos = safeTime();
        long dur = safeLength();
        if (dur > 0 && (pos > dur - 10000 || pos < 5000)) store.saveResume(item, 0);
        else store.saveResume(item, (int) pos);
    }

    private void clearResume() {
        if (item != null) store.saveResume(item, 0);
    }

    // ---------- Controls / lock / PiP ----------
    @Override
    public void onBackPressed() {
        // v4.0.9: Back exits subtitle drag mode first.
        if (subtitleDrag != null && subtitleDrag.handleBack()) return;
        super.onBackPressed();
    }

    private void setControlsVisible(boolean visible) {
        controlsVisible = visible;
        controls.setVisibility(visible && !locked ? View.VISIBLE : View.GONE);
        if (visible) immersive();
        // v4.2.7: subtitle stays above controls so it is
        // visible and hold-to-drag can reach it.
        if (subtitleView != null
                && subtitleView.getVisibility() == View.VISIBLE) {
            subtitleView.bringToFront();
        }
    }

    private void scheduleHide() {
        ui.removeCallbacks(hideControls);
        ui.postDelayed(hideControls, 3500);
    }

    private void setLocked(boolean lock) {
        if (lock && seekIndicator != null) seekIndicator.hide();
        locked = lock;
        unlockBtn.setVisibility(lock ? View.VISIBLE : View.GONE);
        if (lock) {
            hideSideBars();
            controls.setVisibility(View.GONE);
            Toast.makeText(this, Lang.tr("Screen lock হলো — খুলতে চাপুন"), Toast.LENGTH_SHORT).show();
        } else {
            setControlsVisible(true);
            scheduleHide();
        }
    }

    /** Manual rotate (v2.4): toggles portrait/landscape, overriding
     *  the auto-rotate setting for this player session. The bottom
     *  row is hidden while screen-locked, so lock is respected. */
    private void toggleRotate() {
        if (locked) return;
        boolean landscape = getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
        manualLandscape = !landscape;
        setRequestedOrientation(manualLandscape
                ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        scheduleHide();
        ui.post(this::adjustSurfaceSize);
        ui.postDelayed(this::adjustSurfaceSize, 250);
    }

    private void toggleBgAudio() {
        bgAudio = !bgAudio;
        if (!bgAudio) PowerBgService.hide(this);
        Toast.makeText(this, bgAudio
                ? Lang.tr("ব্যাকগ্রাউন্ড অডিও চালু — Home চাপলেও শব্দ চলবে, ")
                        + Lang.tr("notification থেকে নিয়ন্ত্রণ করা যাবে")
                : Lang.tr("ব্যাকগ্রাউন্ড অডিও বন্ধ"), Toast.LENGTH_LONG).show();
        scheduleHide();
    }

    private boolean isInPip() {
        return Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode();
    }

    private void enterPip() {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            Rational ratio = (videoW > 0 && videoH > 0)
                    ? new Rational(videoW, videoH) : new Rational(16, 9);
            double r = ratio.doubleValue();
            if (r > 2.39) ratio = new Rational(239, 100);
            if (r < 0.42) ratio = new Rational(42, 100);
            PictureInPictureParams.Builder builder =
                    new PictureInPictureParams.Builder().setAspectRatio(ratio);
            if (videoSurface != null && videoSurface.getWidth() > 0) {
                int[] loc = new int[2];
                videoSurface.getLocationOnScreen(loc);
                builder.setSourceRectHint(new Rect(loc[0], loc[1],
                        loc[0] + videoSurface.getWidth(),
                        loc[1] + videoSurface.getHeight()));
            }
            enterPictureInPictureMode(builder.build());
        } catch (Exception e) {
            Toast.makeText(this, Lang.tr("এই ফোনে PiP চালু করা গেল না"), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean inPip) {
        super.onPictureInPictureModeChanged(inPip);
        if (inPip) {
            hideSideBars();
            controls.setVisibility(View.GONE);
            if (subtitleView != null)
                subtitleView.setVisibility(View.GONE);
            Ui.dismissTooltip();
        } else {
            // v2.4 PiP restore fix: surfaces + VLC window size still
            // carry the small PiP size. Recompute from restored bounds
            // after layout (root listener also fires), tell VLC about
            // the new surface, and retry shortly after for devices
            // that report bounds late.
            setControlsVisible(true);
            scheduleHide();
            immersive();
            lastOverlayText = null;
            updateOverlay(safeTime());
            if (videoSurface != null) videoSurface.requestLayout();
            if (subSurface != null) subSurface.requestLayout();
            ui.post(() -> {
                adjustSurfaceSize();
                if (player != null) {
                    try { player.updateVideoSurfaces(); } catch (Exception ignored) {}
                }
            });
            ui.postDelayed(this::adjustSurfaceSize, 120);
            ui.postDelayed(this::adjustSurfaceSize, 350);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        layoutSideBars();
        if (!isInPip()) immersive();
        ui.post(this::adjustSurfaceSize);
        ui.postDelayed(this::adjustSurfaceSize, 200);
    }


    /** Size/place side bars: 44dp wide, 42% of screen height,
     *  vertically centered, 24dp from the edge (notch/gesture safe). */
    private void layoutSideBars() {
        if (brightBar == null || volumeBar == null) return;
        int h = Math.round(getResources().getDisplayMetrics().heightPixels * 0.42f);
        int w = Ui.dp(this, 44);
        int m = Ui.dp(this, 24);
        FrameLayout.LayoutParams lpL = new FrameLayout.LayoutParams(
                w, h, Gravity.CENTER_VERTICAL | Gravity.LEFT);
        lpL.leftMargin = m;
        brightBar.setLayoutParams(lpL);
        FrameLayout.LayoutParams lpR = new FrameLayout.LayoutParams(
                w, h, Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        lpR.rightMargin = m;
        volumeBar.setLayoutParams(lpR);
    }

    private final Runnable hideBrightBar = () -> fadeOutBar(brightBar);
    private final Runnable hideVolumeBar = () -> fadeOutBar(volumeBar);

    private void fadeOutBar(SideIndicator bar) {
        if (bar == null || bar.getVisibility() != View.VISIBLE) return;
        bar.animate().cancel();
        bar.animate().alpha(0f).setDuration(200)
                .withEndAction(() -> bar.setVisibility(View.GONE)).start();
    }

    private void hideSideBars() {
        ui.removeCallbacks(hideBrightBar);
        ui.removeCallbacks(hideVolumeBar);
        for (SideIndicator bar : new SideIndicator[]{brightBar, volumeBar}) {
            if (bar == null) continue;
            bar.animate().cancel();
            bar.setAlpha(0f);
            bar.setVisibility(View.GONE);
        }
    }

    /** Show one side bar (the other hides at once), fade out 800ms
     *  after the last update / finger release. */
    private void showSideBar(boolean brightness, float frac, int icon, String label) {
        if (locked || isInPip()) return;
        SideIndicator bar = brightness ? brightBar : volumeBar;
        SideIndicator other = brightness ? volumeBar : brightBar;
        Runnable hide = brightness ? hideBrightBar : hideVolumeBar;
        Runnable hideOther = brightness ? hideVolumeBar : hideBrightBar;
        if (bar == null) return;
        ui.removeCallbacks(hideOther);
        if (other != null && other.getVisibility() == View.VISIBLE) {
            other.animate().cancel();
            other.setAlpha(0f);
            other.setVisibility(View.GONE);
        }
        if (brightness) bar.setValue(frac, icon, label);
        else bar.setVolumeValue(Math.round(frac * 100f),
                VolumeBoost.maxPercent(this), icon, label);
        bar.animate().cancel();
        if (bar.getVisibility() != View.VISIBLE) {
            bar.setAlpha(0f);
            bar.setVisibility(View.VISIBLE);
        }
        bar.animate().alpha(1f).setDuration(120).start();
        ui.removeCallbacks(hide);
        ui.postDelayed(hide, 800);
    }

    /** Finger released after a brightness/volume swipe: restart the
     *  800ms fade timer from release, MX/VLC style. */
    private void rescheduleSideBarHide() {
        if (brightBar != null && brightBar.getVisibility() == View.VISIBLE) {
            ui.removeCallbacks(hideBrightBar);
            ui.postDelayed(hideBrightBar, 800);
        }
        if (volumeBar != null && volumeBar.getVisibility() == View.VISIBLE) {
            ui.removeCallbacks(hideVolumeBar);
            ui.postDelayed(hideVolumeBar, 800);
        }
    }

    /** Hardware volume keys show the right-side bar and suppress the
     *  system volume UI (setStreamVolume flag 0). While screen-locked
     *  the system handles keys as before, no indicator. */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (!locked && !isInPip()
                && (keyCode == KeyEvent.KEYCODE_VOLUME_UP
                || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            adjustVolume(keyCode == KeyEvent.KEYCODE_VOLUME_UP ? 1 : -1);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void showGestureLabel(String text) {
        if (text == null || text.trim().isEmpty()) {
            gestureLabel.setVisibility(View.GONE);
            return;
        }
        gestureLabel.setText(text);
        gestureLabel.setVisibility(View.VISIBLE);
        ui.postDelayed(() -> gestureLabel.setVisibility(View.GONE), 700);
    }

    private void showError() {
        if (isFinishing()) return;
        Ui.dialog(this)
                .setTitle(Lang.tr("চালানো গেল না "))
                .setMessage(Lang.tr("Power engine-এও এই ফাইল/link চলল না। কারণ হতে পারে:\n")
                        + Lang.tr("• ফাইল নষ্ট বা অসম্পূর্ণ download\n")
                        + Lang.tr("• অনলাইন link ভুল, মেয়াদ শেষ, বা সরাসরি media link নয়\n")
                        + Lang.tr("• SMB/FTP-তে user/password ভুল, বা server বন্ধ\n")
                        + Lang.tr("• ইন্টারনেট সংযোগ নেই"))
                .setPositiveButton(Lang.tr("আবার চেষ্টা"), (d, w) -> startPlayback(0))
                .setNeutralButton(Lang.tr("Built-in player"), (d, w) -> fallbackToBuiltin(null))
                .setNegativeButton(Lang.tr("পেছনে যান"), (d, w) -> finish())
                .show();
    }

    private void applyOrientation(int w, int h) {
        if (manualLandscape != null) return; // user rotated manually
        String pref = getSharedPreferences("settings", MODE_PRIVATE)
                .getString("orientation", "auto");
        if ("landscape".equals(pref)) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        } else if ("portrait".equals(pref)) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        } else if ("sensor".equals(pref)) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR);
        } else {
            setRequestedOrientation(w >= h
                    ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        }
    }

    // ---------- Ticker ----------
    private void tick() {
        if (player == null) return;
        long pos = safeTime();
        long dur = safeLength();
        if (abA >= 0 && abB > abA && pos >= abB && safePlaying()) {
            try { player.setTime(abA); } catch (Exception ignored) {}
            showGestureLabel(Lang.tr("A-B"));
        }
        if (!seeking) {
            if (dur > 0) {
                seek.setMax((int) Math.min(Integer.MAX_VALUE, dur));
                totalTime.setText(Ui.fmtTime(dur));
            }
            seek.setProgress((int) Math.min(Integer.MAX_VALUE, pos));
            curTime.setText(Ui.fmtTime(pos));
        }
        updatePlayIcon(safePlaying());
        updateOverlay(pos);
        // v4.0.6/v4.2.7: keep trying to engage the overlay
        // until it settles. Fallback is NOT terminal: probe
        // the container again (bounded), and a stuck
        // extraction (>20s) is reset so it cannot deadlock
        // engagement forever.
        long nowMs = System.currentTimeMillis();
        // v4.2.8: single extraction job per file/track. The
        // old stuck>20s reset spawned duplicate extractions
        // competing for storage (log: many restarts, cues at
        // 22:48 after starting 22:44). Never reset in-flight;
        // it finishes and engages the overlay automatically.
        if (everPlayed && !overlayActive
                && !subOffChosen && externalSubUri == null
                && !extractionInFlight) {
            if (nowMs - lastAdoptCheckMs >= 1000) {
                lastAdoptCheckMs = nowMs;
                applySavedTracks();
                if (vlcSubFallback) {
                    if (fallbackRetries < 4
                            && nowMs - lastProbeMs >= 4000) {
                        vlcSubFallback = false;
                        probeEmbeddedSubtitles("fallback-retry");
                    }
                } else {
                    adoptVlcSubtitle();
                    if (!overlayActive && !extractionInFlight
                            && adoptAttempts >= 3
                            && nowMs - lastProbeMs >= 4000) {
                        probeEmbeddedSubtitles("no-vlc-track");
                    }
                }
            }
        }
        saveCounter++;
        if (saveCounter >= 20) {
            saveCounter = 0;
            if (safePlaying()) saveResume();
        }
    }

    // ---------- Gestures ----------
    private class GestureTouch implements View.OnTouchListener {
        private float startX, startY, lastX, lastY, accumDy = 0;
        private boolean leftSide = true, scrolling = false;
        private boolean horizSeeking = false;
        private long horizStartPos = 0, horizDeltaMs = 0;
        private final ScaleGestureDetector scaleDetector =
                new ScaleGestureDetector(PowerPlayerActivity.this,
                        new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                            @Override
                            public boolean onScale(ScaleGestureDetector d) {
                                zoomScale = Math.max(1f, Math.min(4f,
                                        zoomScale * d.getScaleFactor()));
                                if (zoomScale <= 1.01f) { panX = 0f; panY = 0f; }
                                applyZoom();
                                showGestureLabel("Zoom " + String.format(
                                        Locale.US, "%.1fx", zoomScale));
                                return true;
                            }
                        });
        private final GestureDetector detector = new GestureDetector(PowerPlayerActivity.this,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onSingleTapConfirmed(MotionEvent e) {
                        if (locked || boostActive) return true;
                        setControlsVisible(!controlsVisible);
                        if (controlsVisible) scheduleHide();
                        return true;
                    }
                    @Override
                    public boolean onDoubleTap(MotionEvent e) {
                        if (locked) return true;
                        if (zoomScale > 1.01f) { resetZoom(); return true; }
                        int w = getResources().getDisplayMetrics().widthPixels;
                        seekBy(e.getX() < w / 2f
                                ? -gestures.seekSec * 1000 : gestures.seekSec * 1000, true);
                        return true;
                    }
                    @Override
                    public void onLongPress(MotionEvent e) {
                        // Hold-to-boost speed (Settings > Gesture), if enabled.
                        if (locked || gestures.longPressSpeed <= 0 || boostActive) return;
                        if (!(safePlaying())) return;
                        boostActive = true;
                        speedBeforeBoost = speed;
                        speed = gestures.longPressSpeed;
                        applySpeed();
                        showGestureLabel("" + speed + "x");
                    }
                });

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            if (locked) return true;
            // v4.2.7: subtitle hold-to-drag is claimed earlier
            // in root dispatchTouchEvent (touch priority).
            scaleDetector.onTouchEvent(e);
            if (e.getPointerCount() > 1) return true;
            detector.onTouchEvent(e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    startX = e.getX();
                    startY = e.getY();
                    lastX = e.getX();
                    lastY = e.getY();
                    accumDy = 0;
                    scrolling = false;
                    horizSeeking = false;
                    horizDeltaMs = 0;
                    horizStartPos = safeTime();
                    leftSide = e.getX() < v.getWidth() / 2f;
                    break;
                case MotionEvent.ACTION_MOVE: {
                    if (zoomScale > 1.01f) {
                        panX += e.getX() - lastX;
                        panY += e.getY() - lastY;
                        float maxPanX = v.getWidth() * (zoomScale - 1) / 2f;
                        float maxPanY = v.getHeight() * (zoomScale - 1) / 2f;
                        panX = Math.max(-maxPanX, Math.min(maxPanX, panX));
                        panY = Math.max(-maxPanY, Math.min(maxPanY, panY));
                        applyZoom();
                        lastX = e.getX();
                        lastY = e.getY();
                        break;
                    }
                    float dx = e.getX() - startX;
                    float dy = startY - e.getY();
                    // Horizontal swipe seek (opt-in in Settings).
                    if (gestures.horizSeek && !scrolling && !boostActive
                            && Math.abs(dx) > Ui.dp(PowerPlayerActivity.this, gestures.startDp())
                            && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                        horizSeeking = true;
                    }
                    if (horizSeeking) {
                        float frac = v.getWidth() > 0 ? dx / v.getWidth() : 0;
                        horizDeltaMs = Math.round(frac * 120000f * gestures.sensitivity);
                        long target = Math.max(0, horizStartPos + horizDeltaMs);
                        long dur = safeLength();
                        if (dur > 0) target = Math.min(dur, target);
                        showGestureLabel((horizDeltaMs >= 0 ? "+" : "-")
                                + Ui.fmtTime(Math.abs(horizDeltaMs))
                                + "  →  " + Ui.fmtTime(target));
                        break;
                    }
                    if (!gestures.brightVol) break;
                    if (Math.abs(dy) > Ui.dp(PowerPlayerActivity.this, gestures.startDp())) scrolling = true;
                    if (scrolling) {
                        float step = dy - accumDy;
                        if (Math.abs(step) > Ui.dp(PowerPlayerActivity.this, gestures.stepDp())) {
                            accumDy = dy;
                            if (leftSide) adjustBrightness(step > 0 ? 0.06f : -0.06f);
                            else adjustVolume(step > 0 ? 1 : -1);
                        }
                    }
                    break;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (horizSeeking && Math.abs(horizDeltaMs) > 500) {
                        long target = Math.max(0, horizStartPos + horizDeltaMs);
                        long dur = safeLength();
                        if (dur > 0) target = Math.min(dur, target);
                        try { if (player != null) player.setTime(target); } catch (Exception ignored) {}
                        showGestureLabel("→ " + Ui.fmtTime(target));
                    }
                    horizSeeking = false;
                    if (scrolling) rescheduleSideBarHide();
                    scrolling = false;
                    if (boostActive) {
                        boostActive = false;
                        speed = speedBeforeBoost;
                        applySpeed();
                        showGestureLabel(speed + "x");
                    }
                    break;
            }
            return true;
        }
    }

    private void adjustBrightness(float delta) {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        float cur = lp.screenBrightness;
        if (cur < 0) cur = 0.5f;
        cur = Math.max(0.02f, Math.min(1f, cur + delta));
        lp.screenBrightness = cur;
        getWindow().setAttributes(lp);
        showSideBar(true, cur, R.drawable.ic_brightness, Lang.t("brightness"));
    }

    /** Push the shared boost level into libVLC (100 = normal,
     *  up to 200). Safe before playback starts; re-applied on the
     *  Playing event so engine switches keep the level. */
    private boolean boostDucked = false;
    private final Runnable boostReapply = () -> {
        // v3.6.1: libVLC/Android can sync volume back to the system
        // level shortly after the audio output opens, silently
        // cancelling a boost set on the Playing event. Re-assert
        // the level once the output has settled (unless ducked).
        if (!boostDucked && !isFinishing()) applyVolumeBoostNow();
    };

    private void applyVolumeBoostNow() {
        try {
            if (player != null) player.setVolume(100 + VolumeBoost.extra(this));
        } catch (Exception ignored) {}
    }

    private void applyVolumeBoost() {
        boostDucked = false;
        applyVolumeBoostNow();
        ui.removeCallbacks(boostReapply);
        ui.postDelayed(boostReapply, 700);
    }

    /** Volume 0-200% (v3.6): system volume to 100%, software
     *  boost above it. Gesture and hardware keys share this path. */
    private void adjustVolume(int delta) {
        if (audioManager == null) return;
        int percent = VolumeBoost.adjust(this, delta);
        applyVolumeBoost();
        showSideBar(false, percent / 100f,
                percent == 0 ? R.drawable.ic_volume_mute : R.drawable.ic_volume,
                Lang.t(percent > 100 ? "volume_boost" : "volume"));
        if (VolumeBoost.consumeWarning(this, percent)) {
            Toast.makeText(this, Lang.t("volume_boost_warning"),
                    Toast.LENGTH_LONG).show();
        }
    }

    // ---------- Audio focus ----------
    // ROOT-CAUSE FIX (v2.3): see PlayerActivity -- a fresh
    // AudioFocusRequest per requestFocus() call made the system send
    // AUDIOFOCUS_LOSS to the old listener, pausing playback right after
    // Play was tapped. One listener + one request, reused; no-op while
    // focus is already held.
    private final AudioManager.OnAudioFocusChangeListener focusListener = change -> {
        if (change == AudioManager.AUDIOFOCUS_LOSS
                || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            focusHeld = false;
            if (player != null && safePlaying()) {
                try { player.pause(); } catch (Exception ignored) {}
                updatePlayIcon(false);
            }
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            boostDucked = true;
            ui.removeCallbacks(boostReapply);
            try { if (player != null) player.setVolume(Math.round((100 + VolumeBoost.extra(this)) * 0.3f)); } catch (Exception ignored) {}
        } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
            focusHeld = true;
            applyVolumeBoost();
        }
    };

    private void requestFocus() {
        if (audioManager == null || focusHeld) return;
        int result;
        if (Build.VERSION.SDK_INT >= 26) {
            if (focusRequest == null) {
                focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                        .setOnAudioFocusChangeListener(focusListener)
                        .build();
            }
            result = audioManager.requestAudioFocus(focusRequest);
        } else {
            result = audioManager.requestAudioFocus(focusListener,
                    AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        }
        focusHeld = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    private void abandonFocus() {
        focusHeld = false;
        try {
            if (audioManager != null && Build.VERSION.SDK_INT >= 26 && focusRequest != null) {
                audioManager.abandonAudioFocusRequest(focusRequest);
            } else if (audioManager != null) {
                audioManager.abandonAudioFocus(focusListener);
            }
        } catch (Exception ignored) {}
    }

    // ---------- Background-audio notification callbacks (v2.1) ----------
    public String bgTitle() { return item == null ? "VM Player" : item.title; }
    public boolean bgIsPlaying() { return safePlaying(); }
    public long bgPosition() { return safeTime(); }
    public long bgDuration() { return safeLength(); }

    public void bgToggle() {
        ui.post(() -> {
            togglePlay();
            PowerBgService.refresh(this);
        });
    }

    public void bgSeekBy(int deltaMs) {
        ui.post(() -> {
            seekBy(deltaMs);
            PowerBgService.refresh(this);
        });
    }

    public void bgSeekTo(long posMs) {
        ui.post(() -> {
            if (player != null) {
                try { player.setTime(Math.max(0, posMs)); } catch (Exception ignored) {}
            }
            PowerBgService.refresh(this);
        });
    }

    public void bgStop() {
        ui.post(() -> {
            saveResume();
            finish();
        });
    }

    // ---------- Lifecycle ----------
    @Override
    protected void onPause() {
        super.onPause();
        saveResume();
        if (isInPip() || isFinishing()) return;
        if (bgAudio && safePlaying()) {
            // Keep audio going without the video surface.
            detachViews();
            try {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                if (pm != null && wakeLock == null) {
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zenplay:power-bg");
                    wakeLock.setReferenceCounted(false);
                    wakeLock.acquire(4 * 60 * 60 * 1000L);
                }
            } catch (Exception ignored) {}
            PowerBgService.show(this);
        } else if (player != null && safePlaying()) {
            try { player.pause(); } catch (Exception ignored) {}
            updatePlayIcon(false);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        PowerBgService.hide(this);
        immersive();
        if (wakeLock != null) {
            try { if (wakeLock.isHeld()) wakeLock.release(); } catch (Exception ignored) {}
            wakeLock = null;
        }
        if (player != null && !viewsAttached && everPlayed) {
            attachViews();
            try { player.updateVideoSurfaces(); } catch (Exception ignored) {}
            adjustSurfaceSize();
        }
        ui.post(this::adjustSurfaceSize);
    }

    @Override
    protected void onDestroy() {
        if (hostInstance == this) hostInstance = null;
        PowerBgService.hide(this);
        stopping = true;
        generation++;
        if (sleepRunnable != null) sleepHandler.removeCallbacks(sleepRunnable);
        ui.removeCallbacksAndMessages(null);
        saveResume();
        stopDiscovery();
        if (wakeLock != null) {
            try { if (wakeLock.isHeld()) wakeLock.release(); } catch (Exception ignored) {}
            wakeLock = null;
        }
        // Intentional teardown (switch/back): clear the safe-mode
        // marker. It only stays set when the process actually dies.
        getSharedPreferences("settings", MODE_PRIVATE).edit()
                .putBoolean("powerInitInProgress", false).apply();
        // v3.0 crash fix: detach + silence events on the UI thread,
        // then stop/release libVLC on a background thread under
        // VLC_LOCK. Releasing synchronously here while the next
        // player started (or creating a new LibVLC while this one
        // was still releasing) crashed on engine switch.
        final MediaPlayer deadPlayer = player;
        final Media deadMedia = media;
        final LibVLC deadVlc = libVlc;
        final ParcelFileDescriptor deadFd = mediaFd;
        player = null;
        media = null;
        libVlc = null;
        mediaFd = null;
        if (deadPlayer != null) {
            try { deadPlayer.setEventListener(null); } catch (Exception ignored) {}
            if (viewsAttached) {
                try { deadPlayer.getVLCVout().detachViews(); } catch (Exception ignored) {}
                viewsAttached = false;
            }
        }
        if (deadPlayer != null || deadMedia != null || deadVlc != null) {
            new Thread(() -> {
                EngineSwitch.VLC_LOCK.lock();
                try {
                    if (deadPlayer != null) {
                        try { deadPlayer.stop(); } catch (Exception ignored) {}
                        try { deadPlayer.release(); } catch (Exception ignored) {}
                    }
                    if (deadMedia != null) {
                        try { deadMedia.release(); } catch (Exception ignored) {}
                    }
                    if (deadFd != null) {
                        try { deadFd.close(); } catch (Exception ignored) {}
                    }
                    if (deadVlc != null) {
                        try { deadVlc.release(); } catch (Exception ignored) {}
                    }
                } finally {
                    EngineSwitch.VLC_LOCK.unlock();
                }
            }, "vlc-teardown").start();
        } else if (deadFd != null) {
            try { deadFd.close(); } catch (Exception ignored) {}
        }
        abandonFocus();
        super.onDestroy();
    }
}
