package app.zenplay.player;

import android.app.Activity;
import android.app.PictureInPictureParams;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.content.ContentValues;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Environment;
import android.os.PowerManager;
import android.util.Rational;
import android.provider.MediaStore;
import android.view.GestureDetector;
import android.view.PixelCopy;
import android.view.ScaleGestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Video + online stream player (Built-in engine: Media3 ExoPlayer
 * since v3.3 for hardware-decoded 4K, + SurfaceView).
 * Dual-audio track switching, embedded/external subtitles, gestures,
 * PiP, background audio hand-off, resume.
 */
public class PlayerActivity extends Activity implements SurfaceHolder.Callback {
    private static final int REQ_SRT = 42;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private BuiltInPlayer player;
    private SurfaceView surface;
    private boolean surfaceReady = false;
    private boolean prepared = false;
    private boolean wasPlaying = false;
    private boolean handedOff = false;
    private boolean locked = false;
    private boolean bgAudio = false;
    private Boolean manualLandscape; // null = follow setting/video
    private boolean controlsVisible = true;
    private boolean seeking = false;
    private boolean hasVideo = true;
    private int videoW = 0, videoH = 0;
    private float speed = 1f;

    private ArrayList<MediaItem> queue = new ArrayList<>();
    private int index = 0;
    private MediaItem item;

    private FrameLayout controls;
    private TextView titleView, curTime, totalTime, subtitleView, gestureLabel;
    private SubtitleDrag subtitleDrag; // v4.0.9
    private SideIndicator brightBar, volumeBar;
    private SeekSideIndicator seekIndicator;
    // v3.2: Built-in is the default engine; Auto switches to Power
    // (VLC) by itself when Built-in hits a problem, once per video.
    private String engineMode = "auto";
    private boolean autoSwitchDone = false;
    private boolean safeModeLaunch = false;
    private boolean bufferingNow = false;
    private long bufferingSinceMs = 0;
    private int lastTickPos = -1;
    // v3.3 4K: boost state, dropped-frame watchdog window, tick caches
    private boolean boost4k = false;
    private long dropWindowStartMs = 0;
    private long dropWindowStartCount = 0;
    private boolean software4kChecked = false;
    private int lastShownPosSec = -1;
    private Boolean lastShownPlaying = null;
    private String lastShownSub = null;
    private long lastAdvanceAtMs = 0;
    // v4.2.0: rendered-frame progress for the buffering watchdog
    // (frames rendering = not stuck, however ExoPlayer labels it).
    private long lastRenderedCount = 0;
    private long lastRenderedAtMs = 0;
    // v4.2.2: one internal render-path recovery (GL->RGBA)
    // before Power/dialog on a stuck HEVC picture.
    private boolean hevcRecoveryTried = false;
    // v4.2.3: explicit Built-in keeps trying at low fps
    // instead of a quick dialog; only a long sustained
    // no-frame stretch (20s) surfaces the dialog.
    private long hevcStuckSinceMs = 0;
    // v3.6.2 no-frame watchdog: when playing started (pushed
    // forward while paused/buffering) for the HEVC black-screen
    // fallback.
    private long playingSinceMs = 0;
    private static final java.util.concurrent.ConcurrentHashMap<String, Boolean>
            hevcProbeCache = new java.util.concurrent.ConcurrentHashMap<>();
    private SeekBar seek;
    private android.widget.ImageButton playBtn, lockBtn, unlockBtn;
    private Button speedBtn;
    private ProgressBar buffering;

    private final ArrayList<Integer> audioTrackIdx = new ArrayList<>();
    private final ArrayList<String> audioTrackLabels = new ArrayList<>();
    private int selectedAudioTrack = -1;
    private final ArrayList<Integer> subTrackIdx = new ArrayList<>();
    private final ArrayList<String> subTrackLabels = new ArrayList<>();
    private final ArrayList<String> audioTrackLangs = new ArrayList<>();
    private final ArrayList<String> subTrackLangs = new ArrayList<>();
    private int selectedSubTrack = -1;

    private final ArrayList<Subtitles.Cue> cues = new ArrayList<>();
    private boolean subEnabled = true;
    private boolean externalSub = false;
    private String externalSubUri = null; // loaded subtitle file (v3.0)
    private String cuesForItemUri = null;
    private boolean startPaused = false;  // engine switch kept pause (v3.0)
    private String pendingAudioLang = null, pendingSubLang = null;
    private boolean savedTracksApplied = false; // v4.0.2 per-video choice

    private AudioManager audioManager;
    private Store store;
    private String aspectMode = AspectMode.AUTO; // auto, fit, fill, stretch, 16:9, 4:3
    private float zoomScale = 1f;
    private float panX = 0f, panY = 0f;
    private long subDelayMs = 0;
    private final Handler sleepHandler = new Handler(Looper.getMainLooper());
    private Runnable sleepRunnable;
    private long sleepAtMs = 0;
    private boolean historyRecordedFor = false;
    private AudioFocusRequest focusRequest;
    private boolean focusHeld = false;
    private int saveCounter = 0;
    private Gestures gestures = new Gestures();
    private long abA = -1, abB = -1; // A-B repeat points (ms), -1 = unset
    private boolean boostActive = false;
    private float speedBeforeBoost = 1f;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            tick();
            // 4K boost: half the UI wake-ups while the decoder works.
            ui.postDelayed(this, boost4k ? 500 : 250);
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
        // Engine routing (v3.2): Built-in is the DEFAULT player.
        // Auto = Built-in first, auto-switch to Power (VLC) on a
        // problem (see problemDetected). Known Built-in-hostile
        // formats/schemes pre-route straight to Power in Auto.
        // Explicit Power always uses Power; explicit Built-in never
        // auto-switches (error dialog still offers Power manually).
        boolean forceBuiltin = getIntent() != null
                && getIntent().getBooleanExtra("forceBuiltin", false);
        autoSwitchDone = getIntent() != null
                && getIntent().getBooleanExtra("autoSwitchDone", false);
        android.content.SharedPreferences sp =
                getSharedPreferences("settings", MODE_PRIVATE);
        engineMode = sp.getString("engine", "auto");
        // Safe mode (v2.2): Power died during init/playback on a
        // previous run (marker still set) -> stay on Built-in this
        // launch and do not auto-switch back into the crash.
        if (!forceBuiltin && "auto".equals(engineMode)
                && sp.getBoolean("powerInitInProgress", false)) {
            sp.edit().putBoolean("powerInitInProgress", false)
                    .putBoolean("powerSafeMode", true).apply();
            safeModeLaunch = true;
            Toast.makeText(this, Lang.t("safe_mode"), Toast.LENGTH_LONG).show();
        }
        boolean toPower = false;
        if (!forceBuiltin && !safeModeLaunch) {
            if ("power".equals(engineMode)) {
                toPower = true;
            } else if ("auto".equals(engineMode) && !autoSwitchDone
                    && needsPowerUpFront(peekItem())) {
                toPower = true;
            }
        }
        if (toPower) {
            // v3.6.2: tell the user why an HEVC file opened in Power.
            MediaItem peek = peekItem();
            if ("auto".equals(engineMode) && peek != null
                    && HevcRoute.powerUpFrontByName(itemName(peek), HevcNative.isAvailable())) {
                Toast.makeText(this, Lang.t("hevc_power"),
                        Toast.LENGTH_LONG).show();
            }
            Intent power = new Intent(this, PowerPlayerActivity.class);
            if (getIntent() != null) {
                power.setAction(getIntent().getAction());
                power.setData(getIntent().getData());
                if (getIntent().getExtras() != null) power.putExtras(getIntent().getExtras());
            }
            startActivity(power);
            finish();
            return;
        }
        store = new Store(this);
        // v3.6.2: warm libVLC in the background during Built-in
        // playback in Auto, so a fallback/manual switch is fast.
        if ("auto".equals(engineMode) && !safeModeLaunch) {
            VlcPrewarm.warm(this);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        speed = getSharedPreferences("settings", MODE_PRIVATE).getFloat("speed", 1f);
        gestures = Gestures.load(this);

        // Determine queue / item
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

        // v3.0 engine switch: restore paused/speed/subtitle/delay.
        EngineSwitch.end();
        EngineSwitch.State sw = EngineSwitch.take();
        if (sw != null) {
            speed = sw.speed;
            startPaused = sw.paused;
            subDelayMs = sw.subtitleDelayMs;
            pendingAudioLang = sw.audioTrackName;
            pendingSubLang = sw.subTrackName;
            if (sw.subtitleUri != null) {
                externalSubUri = sw.subtitleUri;
                loadSubtitleFile(Uri.parse(sw.subtitleUri), true);
            }
        }

        buildUi();
        immersive();
    }

    /** The item that is about to play, for engine pre-routing. */
    private MediaItem peekItem() {
        Intent intent = getIntent();
        if (intent != null && Intent.ACTION_VIEW.equals(intent.getAction())
                && intent.getData() != null) {
            String seg = null;
            try { seg = intent.getData().getLastPathSegment(); } catch (Exception ignored) {}
            return new MediaItem(intent.getData().toString(),
                    seg == null ? "" : seg, "", 0, 0, 0, true);
        }
        if (!QueueHolder.videoQueue.isEmpty()) {
            int i = Math.max(0, Math.min(QueueHolder.videoIndex,
                    QueueHolder.videoQueue.size() - 1));
            return QueueHolder.videoQueue.get(i);
        }
        return null;
    }

    /**
     * Formats/schemes the framework player cannot handle, so Auto
     * goes straight to Power instead of failing first (v3.2).
     */
    /** Best real filename for routing: displayName, path, title, uri. */
    static String itemName(MediaItem it) {
        if (it == null) return "";
        if (it.displayName != null && !it.displayName.isEmpty()) {
            return it.displayName;
        }
        if (it.path != null && !it.path.isEmpty()) return it.path;
        if (it.title != null && it.title.contains(".")) return it.title;
        return it.uri == null ? "" : it.uri;
    }

    static boolean needsPowerUpFront(MediaItem it) {
        if (it == null) return false;
        String uri = it.uri == null ? "" : it.uri;
        String scheme = "";
        try {
            String sc = Uri.parse(uri).getScheme();
            if (sc != null) scheme = sc.toLowerCase(Locale.US);
        } catch (Exception ignored) {}
        if (scheme.equals("smb") || scheme.equals("ftp") || scheme.equals("rtsp")
                || scheme.equals("mms") || scheme.equals("rtmp")) return true;
        String mime = it.mime == null ? "" : it.mime.toLowerCase(Locale.US);
        if (mime.equals("video/x-msvideo") || mime.equals("video/x-flv")
                || mime.equals("video/x-ms-wmv") || mime.equals("video/x-ms-asf")
                || mime.equals("video/mp2t") || mime.equals("audio/x-ms-wma")) return true;
        String name = itemName(it);
        // v3.6.2: HEVC outside MP4 goes straight to Power in Auto.
        // The real filename (displayName) carries the HEVC/x265
        // hint; the display title often has no extension at all,
        // which is why Black Panther HEVC MKV reached Built-in.
        if (HevcRoute.powerUpFrontByName(name, HevcNative.isAvailable())) return true;
        int q = name.indexOf('?');
        if (q > 0) name = name.substring(0, q);
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) return false;
        String ext = name.substring(dot + 1).toLowerCase(Locale.US);
        switch (ext) {
            case "avi": case "flv": case "wmv": case "asf": case "rm":
            case "rmvb": case "vob": case "ts": case "m2ts": case "mts":
            case "divx": case "f4v": case "wma": case "ape": case "mka":
            case "ac3": case "eac3": case "dts":
                return true;
            default:
                return false;
        }
    }

    // ---------- UI ----------
    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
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

        surface = new SurfaceView(this);
        // v4.2.4: opaque holder - a translucent format can blend
        // the video surface to black over the black root.
        surface.getHolder().setFormat(android.graphics.PixelFormat.OPAQUE);
        surface.getHolder().addCallback(this);
        root.addView(surface, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));


        subtitleView = Ui.text(this, "", 18, Color.WHITE, true);
        subtitleView.setGravity(Gravity.CENTER);
        // v3.4.1: rounded pill behind actual subtitle text only.
        // Empty text must be GONE - a padded empty view with a dark
        // background showed as a small black rectangle above the
        // seekbar in every video (user screenshot).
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

        View gestureView = new View(this);
        gestureView.setOnTouchListener(new GestureTouch());
        root.addView(gestureView, new FrameLayout.LayoutParams(-1, -1));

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
        // Top bar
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
        lockBtn = Ui.playerIcon(this, R.drawable.ic_lock, Lang.t("lock"));
        lockBtn.setOnClickListener(v -> setLocked(true));
        top.addView(lockBtn);
        if (Build.VERSION.SDK_INT >= 26) {
            android.widget.ImageButton pip = Ui.playerIcon(this, R.drawable.ic_pip, Lang.t("pip"));
            pip.setOnClickListener(v -> enterPip());
            top.addView(pip);
        }
        controls.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        // Center controls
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

        // Bottom bar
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
                if (player != null && prepared) {
                    try { player.seekTo(sb.getProgress()); } catch (Exception ignored) {}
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
        android.widget.HorizontalScrollView btnScroll =
                new android.widget.HorizontalScrollView(this);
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
        // v4.1.0: draw into display cutout area too, otherwise
        // landscape leaves a black bar on the camera side.
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            android.view.WindowManager.LayoutParams lp =
                    getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = android.view.WindowManager
                    .LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        View decor = getWindow().getDecorView();
        decor.setFitsSystemWindows(false);
        decor.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    // ---------- Surface ----------
    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady = true;
        if (player == null) {
            int startPos = getIntent() == null ? 0 : getIntent().getIntExtra("startPos", 0);
            startPlayback(startPos);
        } else {
            player.setSurfaceView(surface);
        }
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {
        // Post: during PiP enter/exit the parent bounds can still be the
        // old ones at callback time; after layout they are correct.
        ui.post(this::adjustSurfaceSize);
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        // ExoPlayer's own SurfaceView listener detaches/reattaches the
        // surface (PiP, rotate, background) without losing playback.
    }

    private void adjustSurfaceSize() {
        if (surface == null) return;
        View parent = (View) surface.getParent();
        int pw = parent.getWidth(), ph = parent.getHeight();
        if (pw <= 0 || ph <= 0) return;
        int[] wh = AspectMode.size(aspectMode, pw, ph, videoW, videoH, isInPip());
        surface.setLayoutParams(new FrameLayout.LayoutParams(wh[0], wh[1], Gravity.CENTER));
    }

    private void applyZoom() {
        if (surface == null) return;
        surface.setScaleX(zoomScale);
        surface.setScaleY(zoomScale);
        surface.setTranslationX(panX);
        surface.setTranslationY(panY);
    }

    private void resetZoom() {
        zoomScale = 1f;
        panX = 0f;
        panY = 0f;
        applyZoom();
    }

    // ---------- Playback ----------
    private void startPlayback(final int startPosOverride) {
        // v3.6.2: next/previous inside Built-in must pre-route an
        // HEVC-risk file to Power too, not only the first open.
        if ("auto".equals(engineMode) && !autoSwitchDone && !safeModeLaunch
                && item != null && needsPowerUpFront(item)) {
            autoSwitchDone = true;
            if (HevcRoute.powerUpFrontByName(itemName(item), HevcNative.isAvailable())) {
                Toast.makeText(this, Lang.t("hevc_power"),
                        Toast.LENGTH_LONG).show();
            }
            if (switchToPowerFresh()) return;
        }
        playingSinceMs = 0;
        releasePlayer();
        prepared = false;
        hasVideo = true;
        surface.setVisibility(View.VISIBLE);
        titleView.setText(item.title);
        buffering.setVisibility(View.VISIBLE);
        setSubtitleText("");
        if (item == null || !item.uri.equals(cuesForItemUri)) {
            cues.clear();
            externalSub = false;
            externalSubUri = null;
        }
        historyRecordedFor = false;
        bufferingNow = false;
        bufferingSinceMs = 0;
        lastTickPos = -1;
        lastAdvanceAtMs = System.currentTimeMillis();
        resetZoom();
        selectedAudioTrack = -1;
        selectedSubTrack = -1;
        savedTracksApplied = false;

        // v3.3 Built-in engine: Media3 ExoPlayer, hardware decoder
        // first, direct SurfaceView, buffers tuned local vs network.
        String scheme0 = "";
        try {
            String sc = Uri.parse(item.uri).getScheme();
            if (sc != null) scheme0 = sc;
        } catch (Exception ignored) {}
        boolean network0 = !scheme0.isEmpty() && !"content".equals(scheme0)
                && !"file".equals(scheme0);
        boost4k = false;
        software4kChecked = false;
        dropWindowStartMs = 0;
        dropWindowStartCount = 0;
        lastShownPosSec = -1;
        lastShownPlaying = null;
        lastShownSub = null;
        // Defensive (v3.3.1): engine init must never crash the app.
        // v3.3 shipped a class-less androidx.collection metadata jar,
        // so ExoPlayer died with NoClassDefFoundError (an Error, not
        // an Exception) on the first video. Catch Throwable here and
        // let Auto switch to Power instead of exiting to home.
        try {
            player = new BuiltInPlayer(this, surface, network0);
        } catch (Throwable t) {
            buffering.setVisibility(View.GONE);
            CrashLog.note(this, "builtin init failed: " + t);
            problemDetected("builtin init: " + t);
            return;
        }
        final BuiltInPlayer playerRef = player;
        player.setListener(new BuiltInPlayer.Listener() {
            @Override public void onPrepared() {
                if (player != playerRef) return;
                prepared = true;
                buffering.setVisibility(View.GONE);
                int dur = Math.max(0, playerRef.getDuration());
                seek.setMax(Math.max(1, dur));
                totalTime.setText(Ui.fmtTime(dur));
                scanTracks(playerRef);
                applyDefaultTracks(playerRef);
                applySavedTracks(playerRef);
                if (!historyRecordedFor) {
                    historyRecordedFor = true;
                    store.addHistory(item);
                }
                videoW = playerRef.getVideoWidth();
                videoH = playerRef.getVideoHeight();
                if (videoW <= 0 || videoH <= 0) {
                    hasVideo = false;
                    surface.setVisibility(View.GONE);
                    if (!isInPip()) applyOrientation(0, 1);
                } else {
                    hasVideo = true;
                    adjustSurfaceSize();
                    applyDisplayMode();
                }
                int startPos = startPosOverride;
                if (startPos <= 0) startPos = resumePosition(dur);
                if (startPos > 0) {
                    playerRef.seekTo(startPos);
                    if (startPosOverride <= 0) {
                        Toast.makeText(PlayerActivity.this,
                                Lang.tr("যেখানে থামিয়েছিলেন সেখান থেকে চালু হলো (")
                                + Ui.fmtTime(startPos) + ")", Toast.LENGTH_SHORT).show();
                    }
                }
                restoreSwitchTracks(playerRef);
                checkCapability();
                applySpeed();
                requestFocus();
                if (startPaused) {
                    startPaused = false;
                    wasPlaying = false;
                    updatePlayIcon(false);
                    setControlsVisible(true);
                } else {
                    playerRef.start();
                    wasPlaying = true;
                    updatePlayIcon(true);
                    setControlsVisible(true);
                    scheduleHide();
                }
            }

            @Override public void onCompletion() {
                if (player != playerRef) return;
                clearResume();
                if (index + 1 < queue.size()) {
                    playIndex(index + 1);
                } else {
                    wasPlaying = false;
                    updatePlayIcon(false);
                    setControlsVisible(true);
                }
            }

            @Override public void onError(String why) {
                if (player != playerRef) return;
                buffering.setVisibility(View.GONE);
                problemDetected(why);
            }

            @Override public void onBuffering(boolean bufferingNow2) {
                if (player != playerRef) return;
                if (bufferingNow2) {
                    buffering.setVisibility(View.VISIBLE);
                    if (!bufferingNow) {
                        bufferingNow = true;
                        bufferingSinceMs = System.currentTimeMillis();
                    }
                } else {
                    buffering.setVisibility(View.GONE);
                    bufferingNow = false;
                    lastAdvanceAtMs = System.currentTimeMillis();
                }
            }

            @Override public void onVideoSize(int w, int h) {
                if (player != playerRef) return;
                videoW = w; videoH = h;
                if (w > 0 && h > 0) {
                    hasVideo = true;
                    surface.setVisibility(View.VISIBLE);
                    if (!isInPip()) applyOrientation(w, h);
                    ui.post(PlayerActivity.this::adjustSurfaceSize);
                    applyDisplayMode();
                }
            }

            @Override public void onTimedText(String text) {
                if (subEnabled && !externalSub) {
                    setSubtitleText(text);
                }
            }

            @Override public void onTracksChanged() {
                if (player == playerRef && prepared) {
                    scanTracks(playerRef);
                    // Tracks can enumerate after prepare; apply the
                    // saved per-video choice once they exist.
                    applySavedTracks(playerRef);
                }
            }
        });
        try {
            player.setDataSource(Uri.parse(item.uri));
            player.prepareAsync();
        } catch (Throwable e) {
            buffering.setVisibility(View.GONE);
            CrashLog.note(this, "builtin setDataSource failed: " + e);
            problemDetected("setDataSource: " + e);
        }
        // Prepared watchdog: never hang on a spinner forever. Local
        // files get 8s, network streams 15s, then Auto switches to
        // Power instead of showing an error (v3.2). v4.0.1: HEVC
        // files fail fast at 4s - the software decoder either
        // produces frames almost immediately or something is
        // wrong, and the user must not stare at a spinner (the
        // v4.0 device log showed repeated 8s prepare timeouts).
        final BuiltInPlayer mpRef = player;
        boolean hevcHint = item != null
                && HevcRoute.nameHintsHevc(itemName(item));
        ui.postDelayed(() -> {
            if (player == mpRef && !prepared && !isFinishing()) {
                buffering.setVisibility(View.GONE);
                CrashLog.note(this, "prepare timeout diag: "
                        + mpRef.hevcDiagnostic());
                // v4.0.2: frames decoded but none rendered is a
                // render/presentation bug, not a decoder failure -
                // name it precisely in log/dialog (Auto still
                // fail-fasts to Power so the user is never stuck).
                boolean decodedNotRendered = hevcHint
                        && HevcDecoder.diagFrames > 0
                        && HevcDecoder.diagRendered == 0
                        && !mpRef.firstFrameRendered;
                problemDetected(decodedNotRendered
                        ? "hevc frames decoded but not rendered"
                        : hevcHint ? "hevc prepare timeout"
                        : "prepare timeout");
            }
        }, network0 ? 15000 : (hevcHint ? 4000 : 8000));
        ui.removeCallbacks(ticker);
        ui.post(ticker);
    }

    private void scanTracks(BuiltInPlayer mp) {
        // Preserve the user's picks across track-list refreshes.
        int prevAudio = selectedAudioTrack, prevSub = selectedSubTrack;
        audioTrackIdx.clear();
        audioTrackLabels.clear();
        subTrackIdx.clear();
        subTrackLabels.clear();
        audioTrackLangs.clear();
        subTrackLangs.clear();
        int aNum = 0, sNum = 0;
        for (BuiltInPlayer.Track track : mp.getTracks()) {
            String lang = track.language;
            String langLabel = "";
            if (lang != null && !lang.isEmpty() && !"und".equals(lang)) {
                String display = new Locale(lang).getDisplayLanguage(Locale.ENGLISH);
                langLabel = " \u2014 " + (display.isEmpty() ? lang : display)
                        + " (" + lang + ")";
            }
            if (track.type == androidx.media3.common.C.TRACK_TYPE_AUDIO) {
                aNum++;
                audioTrackIdx.add(track.index);
                String extra = "";
                if (track.channels > 0) extra += " " + track.channels + "ch";
                if (track.mime != null && track.mime.contains("ac3")) extra += " AC3";
                else if (track.mime != null && track.mime.contains("dts")) extra += " DTS";
                String trackLabel = track.label == null ? ""
                        : track.label.trim();
                audioTrackLabels.add(Lang.tr("অডিও ") + aNum
                        + (langLabel.isEmpty() && !trackLabel.isEmpty()
                                ? " \u2014 " + trackLabel : langLabel)
                        + extra);
                audioTrackLangs.add(lang == null ? "" : lang.toLowerCase());
                if (track.selected) selectedAudioTrack = track.index;
            } else if (track.type == androidx.media3.common.C.TRACK_TYPE_TEXT) {
                sNum++;
                subTrackIdx.add(track.index);
                subTrackLabels.add("Subtitle " + sNum + langLabel);
                subTrackLangs.add(lang == null ? "" : lang.toLowerCase());
                if (track.selected) selectedSubTrack = track.index;
            }
        }
        if (prevAudio >= 0 && audioTrackIdx.contains(prevAudio)) {
            selectedAudioTrack = prevAudio;
        } else if (!audioTrackIdx.isEmpty()
                && !audioTrackIdx.contains(selectedAudioTrack)) {
            selectedAudioTrack = audioTrackIdx.get(0);
        }
        if (prevSub >= 0 && subTrackIdx.contains(prevSub)) {
            selectedSubTrack = prevSub;
        }
    }

    private void playIndex(int newIndex) {
        if (newIndex < 0 || newIndex >= queue.size()) {
            Toast.makeText(this, newIndex < 0 ? Lang.tr("এর আগের কিছু নেই") : Lang.tr("এর পরের কিছু নেই"),
                    Toast.LENGTH_SHORT).show();
            return;
        }
        saveResume();
        abA = -1; abB = -1;
        autoSwitchDone = false; hevcRecoveryTried = false; // new video
        index = newIndex;
        item = queue.get(index);
        startPlayback(0);
    }

    private void updatePlayIcon(boolean playing) {
        Ui.setPlayIcon(playBtn, playing, Lang.t("play"), Lang.t("pause"));
    }

    private void togglePlay() {
        if (player == null || !prepared) return;
        boolean playing;
        try { playing = player.isPlaying(); } catch (Exception e) { playing = false; }
        if (playing) {
            try { player.pause(); } catch (Exception ignored) {}
            wasPlaying = false;
            updatePlayIcon(false);
            saveResume();
            ui.removeCallbacks(hideControls);
        } else {
            requestFocus();
            try {
                player.start();
                wasPlaying = true;
                updatePlayIcon(true);
                scheduleHide();
            } catch (Exception e) {
                // Defensive: player in a bad state -- re-prepare at the
                // current position instead of leaving a dead Play button.
                int pos = 0;
                try { pos = player.getCurrentPosition(); } catch (Exception ignored) {}
                startPlayback(pos);
            }
        }
    }

    private void seekBy(int deltaMs) { seekBy(deltaMs, false); }

    private void seekBy(int deltaMs, boolean doubleTap) {
        if (player == null || !prepared) return;
        try {
            int pos = player.getCurrentPosition();
            int dur = Math.max(0, player.getDuration());
            if (abA >= 0 && abB > abA && pos >= abB && player.isPlaying()) {
                player.seekTo((int) abA);
                showGestureLabel(Lang.tr("A-B"));
            }
            int target = Math.max(0, Math.min(dur > 0 ? dur : pos + deltaMs, pos + deltaMs));
            player.seekTo(target);
            int secs = Math.abs(deltaMs) / 1000;
            if (doubleTap && seekIndicator != null && !locked) {
                // v3.2: side indicator, cumulative, no centre text.
                seekIndicator.show(deltaMs > 0, secs);
            } else {
                showGestureLabel(deltaMs < 0 ? "-" + secs + "s" : secs + "s ");
            }
        } catch (Exception ignored) {}
    }

    private void applySpeed() {
        if (player == null || !prepared) return;
        try { player.setSpeed(speed); } catch (Exception ignored) {}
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
        if (audioTrackIdx.isEmpty()) {
            Toast.makeText(this, Lang.tr("এই ভিডিওতে আলাদা অডিও track পাওয়া যায়নি"),
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (audioTrackIdx.size() == 1) {
            Toast.makeText(this, Lang.tr("এই ভিডিওতে একটাই অডিও track আছে: ")
                    + audioTrackLabels.get(0), Toast.LENGTH_LONG).show();
            return;
        }
        String[] labels = audioTrackLabels.toArray(new String[0]);
        int checked = audioTrackIdx.indexOf(selectedAudioTrack);
        Ui.showSideChoice(this, Lang.tr("অডিও ভাষা বেছে নিন (Dual Audio)"),
                R.drawable.ic_audio, labels, checked, which -> {
                    int track = audioTrackIdx.get(which);
                    try {
                        player.selectTrack(track);
                        selectedAudioTrack = track;
                        // v4.0.2: remember per video across restarts.
                        store.saveAudioChoice(item, TrackChoice.capture(
                                audioCands(), which));
                        Toast.makeText(this, Lang.tr("অডিও বদল হলো: ") + labels[which],
                                Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        Toast.makeText(this, Lang.tr("এই অডিও track চালানো গেল না"),
                                Toast.LENGTH_LONG).show();
                    }
                    scheduleHide();
                });
    }

    private void showSubtitleDialog() {
        ArrayList<String> options = new ArrayList<>();
        options.add(Lang.tr("Subtitle বন্ধ"));
        options.addAll(subTrackLabels);
        options.add(Lang.tr("Subtitle ফাইল থেকে নিন (.srt/.ass/.ssa/.vtt)"));
        if (!cues.isEmpty()) options.add(Lang.tr("বাইরের subtitle চালু (") + cues.size() + Lang.tr(" লাইন)"));
        options.add(Lang.t("subtitle_lines")
                + (cues.isEmpty() ? "" : " (" + cues.size() + ")"));
        options.add("Subtitle delay: " + (subDelayMs / 1000.0) + Lang.tr("s (বদলান)"));
        options.add(Lang.tr("Subtitle size/রঙ/অবস্থান"));
        Ui.showSideChoice(this, Lang.t("subtitles"), R.drawable.ic_subtitles,
                options.toArray(new String[0]), -1, which -> {
                    if (which == 0) {
                        subEnabled = false;
                        externalSub = false;
                        setSubtitleText("");
                        if (selectedSubTrack >= 0 && player != null) {
                            try { player.deselectTrack(selectedSubTrack); }
                            catch (Exception ignored) {}
                            selectedSubTrack = -1;
                        }
                        TrackChoice.Saved off = new TrackChoice.Saved();
                        off.off = true;
                        store.saveSubtitleChoice(item, off);
                    } else if (which <= subTrackIdx.size()) {
                        int track = subTrackIdx.get(which - 1);
                        try {
                            player.selectTrack(track);
                            selectedSubTrack = track;
                            store.saveSubtitleChoice(item,
                                    TrackChoice.capture(subCands(),
                                            which - 1));
                            subEnabled = true;
                            externalSub = false;
                            Toast.makeText(this, Lang.tr("Subtitle চালু: ") + subTrackLabels.get(which - 1),
                                    Toast.LENGTH_SHORT).show();
                        } catch (Exception e) {
                            Toast.makeText(this, Lang.tr("এই subtitle চালানো গেল না"),
                                    Toast.LENGTH_LONG).show();
                        }
                    } else if (which == subTrackIdx.size() + 1) {
                        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        pick.setType("*/*");
                        pick.addCategory(Intent.CATEGORY_OPENABLE);
                        try {
                            startActivityForResult(pick, REQ_SRT);
                        } catch (Exception e) {
                            Toast.makeText(this, Lang.tr("ফাইল বাছার app পাওয়া যায়নি"),
                                    Toast.LENGTH_LONG).show();
                        }
                    } else if (which == options.size() - 3) {
                        showSubtitleLines();
                    } else if (which == options.size() - 2) {
                        showSubDelayDialog();
                    } else if (which == options.size() - 1) {
                        showSubStyleDialog();
                    } else {
                        subEnabled = true;
                        externalSub = true;
                    }
                    scheduleHide();
                });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (FileOps.handleResult(this, requestCode, resultCode)) return;
        if (requestCode == REQ_SRT && resultCode == RESULT_OK && data != null
                && data.getData() != null) {
            loadSubtitleFile(data.getData());
        }
    }

    private void loadSubtitleFile(final Uri uri) { loadSubtitleFile(uri, false); }

    /** Load external subtitle: SRT, ASS/SSA or VTT (auto-detected by content). */
    private void loadSubtitleFile(final Uri uri, final boolean quiet) {
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {}
        new Thread(() -> {
            ArrayList<Subtitles.Cue> parsed = new ArrayList<>();
            try {
                InputStream in = getContentResolver().openInputStream(uri);
                if (in != null) {
                    BufferedReader br = new BufferedReader(
                            new InputStreamReader(in, StandardCharsets.UTF_8));
                    ArrayList<String> lines = new ArrayList<>();
                    String line;
                    while ((line = br.readLine()) != null) lines.add(line);
                    br.close();
                    parsed = Subtitles.parse(lines);
                }
            } catch (Exception ignored) {}
            final ArrayList<Subtitles.Cue> fp = parsed;
            ui.post(() -> {
                if (fp.isEmpty()) {
                    if (!quiet) Toast.makeText(this,
                            Lang.tr("এই ফাইল থেকে subtitle পড়া গেল না (.srt/.ass/.ssa/.vtt ফাইল দিন)"),
                            Toast.LENGTH_LONG).show();
                } else {
                    cues.clear();
                    cues.addAll(fp);
                    cuesForItemUri = item == null ? null : item.uri;
                    externalSubUri = uri.toString();
                    subEnabled = true;
                    externalSub = true;
                    if (!quiet) Toast.makeText(this, Lang.tr("Subtitle চালু হলো (") + fp.size() + Lang.tr(" লাইন)"),
                            Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
    }

    // ---------- Resume ----------
    private String resumeKey() {
        return "pos_" + Integer.toHexString(item.uri.hashCode());
    }

    private int resumePosition(int duration) {
        if (!getSharedPreferences("settings", MODE_PRIVATE).getBoolean("resume", true)) return 0;
        int pos = store.resumePos(item.uri);
        if (pos <= 0) pos = getSharedPreferences("resume", MODE_PRIVATE).getInt(resumeKey(), 0);
        if (pos < 10000) return 0;
        if (duration > 0 && pos > duration - 10000) return 0;
        return pos;
    }

    private void saveResume() {
        if (player == null || !prepared || item == null) return;
        try {
            int pos = player.getCurrentPosition();
            int dur = Math.max(0, player.getDuration());
            SharedPreferences.Editor e = getSharedPreferences("resume", MODE_PRIVATE).edit();
            if (dur > 0 && (pos > dur - 10000 || pos < 5000)) {
                e.remove(resumeKey());
                store.saveResume(item, 0);
            } else {
                e.putInt(resumeKey(), pos);
                store.saveResume(item, pos);
            }
            e.apply();
        } catch (Exception ignored) {}
    }

    private void clearResume() {
        if (item == null) return;
        getSharedPreferences("resume", MODE_PRIVATE).edit().remove(resumeKey()).apply();
        store.saveResume(item, 0);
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
        // Surface recomputes from the root layout-change listener;
        // these posts cover devices that report bounds late.
        ui.post(this::adjustSurfaceSize);
        ui.postDelayed(this::adjustSurfaceSize, 250);
    }

    private void toggleBgAudio() {
        bgAudio = !bgAudio;
        Toast.makeText(this, bgAudio
                ? Lang.tr("ব্যাকগ্রাউন্ড অডিও চালু — Home চাপলে বা screen off হলেও শব্দ চলবে")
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
            // PiP aspect ratio must be within system bounds
            double r = ratio.doubleValue();
            if (r > 2.39) ratio = new Rational(239, 100);
            if (r < 0.42) ratio = new Rational(42, 100);
            PictureInPictureParams.Builder builder =
                    new PictureInPictureParams.Builder().setAspectRatio(ratio);
            if (surface != null && surface.getWidth() > 0) {
                int[] loc = new int[2];
                surface.getLocationOnScreen(loc);
                builder.setSourceRectHint(new Rect(loc[0], loc[1],
                        loc[0] + surface.getWidth(), loc[1] + surface.getHeight()));
            }
            PictureInPictureParams params = builder.build();
            enterPictureInPictureMode(params);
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
            subtitleView.setVisibility(View.GONE);
            Ui.dismissTooltip();
        } else {
            // v2.4 PiP restore fix: the surface still carries the small
            // explicit size computed inside PiP. Recompute from the
            // restored window bounds - immediately, after layout, and
            // once more shortly after (some devices report the new
            // bounds late). The root layout-change listener also fires.
            setSubtitleText(subtitleView.getText() == null
                    ? "" : subtitleView.getText().toString());
            setControlsVisible(true);
            scheduleHide();
            immersive();
            if (surface != null) {
                try { surface.getHolder().setSizeFromLayout(); }
                catch (Exception ignored) {}
                surface.requestLayout();
            }
            ui.post(this::adjustSurfaceSize);
            ui.postDelayed(this::adjustSurfaceSize, 120);
            ui.postDelayed(this::adjustSurfaceSize, 350);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (!isInPip()) immersive();
        layoutSideBars();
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
        ui.removeCallbacksAndMessages(null);
        ui.post(ticker);
        ui.postDelayed(() -> gestureLabel.setVisibility(View.GONE), 700);
    }

    /**
     * Built-in hit a problem (v3.2). In Auto mode switch to Power
     * (VLC) by itself, once per video, keeping position/state; in
     * explicit Built-in (or after a switch already happened) show
     * the error dialog, which still offers Power manually.
     */
    private void problemDetected(String why) {
        if (isFinishing() || isDestroyed()) return;
        CrashLog.note(this, "builtin problem (" + why + ") engine=" + engineMode
                + " autoSwitchDone=" + autoSwitchDone
                + (player != null ? " diag: " + player.hevcDiagnostic() : ""));
        if ("auto".equals(engineMode) && !autoSwitchDone && !safeModeLaunch) {
            autoSwitchDone = true;
            if (switchToPower()) {
                Toast.makeText(this, Lang.t(why != null
                                && why.toLowerCase(Locale.US).contains("hevc")
                                ? "hevc_power" : "auto_switched_power"),
                        Toast.LENGTH_LONG).show();
                return;
            }
        }
        showError(why);
    }

    /**
     * AC3/DTS/WMA-style audio the phone has no decoder for plays
     * silently in Built-in; detect it from the container and let
     * Auto switch to Power, which decodes it (v3.2). Local files
     * only - network problems surface via error/buffering instead.
     */
    /**
     * Capability gate (v3.2 audio + v3.3 4K video): if the chip has
     * no hardware decoder for this video's size/rate, or no decoder
     * at all for its AC3/DTS-style audio, Auto switches to Power
     * instead of software-decoding 4K into lag. Explicit Built-in
     * and an explicit Software decoder choice are respected.
     */
    private void checkCapability() {
        if (!"auto".equals(engineMode) || autoSwitchDone || safeModeLaunch) return;
        if (item == null) return;
        String scheme = "";
        try {
            String sc = Uri.parse(item.uri).getScheme();
            if (sc != null) scheme = sc;
        } catch (Exception ignored) {}
        if (!"content".equals(scheme) && !"file".equals(scheme)
                && !scheme.isEmpty()) return;
        final String uriFor = item.uri;
        new Thread(() -> {
            MediaExtractor ex = new MediaExtractor();
            try {
                ex.setDataSource(this, Uri.parse(uriFor), null);
                // v3.6.2 HEVC probe: filename had no hint, so read
                // the real video codec. HEVC in MKV/other non-MP4
                // container switches to Power; MP4 HEVC only when
                // no decoder exists for the format. Cached per uri.
                Boolean cachedHevcSwitch = hevcProbeCache.get(uriFor);
                if (cachedHevcSwitch != null) {
                    if (cachedHevcSwitch) {
                        ui.post(() -> {
                            if (item != null && uriFor.equals(item.uri)) {
                                problemDetected("hevc container (cached)");
                            }
                        });
                        return;
                    }
                } else {
                    boolean hevcSwitch = false;
                    for (int i = 0; i < ex.getTrackCount(); i++) {
                        MediaFormat f = ex.getTrackFormat(i);
                        String mime = f.getString(MediaFormat.KEY_MIME);
                        if (mime == null || !mime.startsWith("video/")) continue;
                        boolean hasDecoder = true;
                        if ("video/hevc".equalsIgnoreCase(mime)
                                && HevcRoute.isMp4Family(HevcRoute.extension(
                                        itemName(item)))) {
                            try {
                                hasDecoder = new android.media.MediaCodecList(
                                        android.media.MediaCodecList.REGULAR_CODECS)
                                        .findDecoderForFormat(f) != null;
                            } catch (Exception ignored) { hasDecoder = true; }
                        }
                        if (HevcRoute.powerAfterProbe(mime,
                                itemName(item), hasDecoder,
                                HevcNative.isAvailable())) {
                            hevcSwitch = true;
                        }
                        break; // first video track decides
                    }
                    hevcProbeCache.put(uriFor, hevcSwitch);
                    if (hevcSwitch) {
                        ui.post(() -> {
                            if (item != null && uriFor.equals(item.uri)) {
                                problemDetected("hevc container");
                            }
                        });
                        return;
                    }
                }
                for (int i = 0; i < ex.getTrackCount(); i++) {
                    MediaFormat f = ex.getTrackFormat(i);
                    String mime = f.getString(MediaFormat.KEY_MIME);
                    if (mime == null || !mime.startsWith("audio/")) continue;
                    boolean risky = mime.equals("audio/ac3")
                            || mime.equals("audio/eac3")
                            || mime.equals("audio/vnd.dts")
                            || mime.equals("audio/vnd.dts.hd")
                            || mime.equals("audio/x-ms-wma")
                            || mime.equals("audio/vnd.ape");
                    if (!risky) continue;
                    boolean hasDecoder = false;
                    try {
                        hasDecoder = new android.media.MediaCodecList(
                                android.media.MediaCodecList.REGULAR_CODECS)
                                .findDecoderForFormat(f) != null;
                    } catch (Exception ignored) {}
                    if (!hasDecoder) {
                        // v4.0.2: HEVC in Built-in via the own
                        // decoder stays in Built-in even when its
                        // AC3/EAC3/DTS audio has no phone decoder
                        // (dual-audio MKV) - pick a supported
                        // audio track, else silent video + notice.
                        // Unsupported audio never blocks the video
                        // or shows the error dialog. Non-HEVC
                        // keeps Auto-to-Power so sound is kept.
                        boolean videoIsHevc = player != null
                                && ((player.videoFormat != null
                                        && "video/hevc".equalsIgnoreCase(
                                                player.videoFormat.sampleMimeType))
                                || HevcRenderer.NAME.equals(
                                        player.videoDecoderName)
                                || HevcRoute.nameHintsHevc(itemName(item)));
                        if (HevcRoute.keepBuiltinForUnsupportedAudio(
                                videoIsHevc, HevcNative.isAvailable())) {
                            ui.post(() -> {
                                if (item == null || !uriFor.equals(item.uri)
                                        || player == null) return;
                                if (!player.selectFirstSupportedAudio()) {
                                    player.disableAudio();
                                    Toast.makeText(this, Lang.tr(
                                            "এই অডিও track চালানো গেল না"),
                                            Toast.LENGTH_LONG).show();
                                }
                                CrashLog.note(this,
                                        "unsupported audio " + mime
                                        + " kept in builtin (hevc), "
                                        + "supportedAudio="
                                        + player.hasSupportedAudio());
                            });
                            return;
                        }
                        ui.post(() -> {
                            if (item != null && uriFor.equals(item.uri)) {
                                problemDetected("unsupported audio " + mime);
                            }
                        });
                        return;
                    }
                }
                // 4K video: need a hardware decoder that advertises
                // this size and frame rate.
                String decoderPref = getSharedPreferences("settings", MODE_PRIVATE)
                        .getString("decoder", "auto");
                if (!"software".equals(decoderPref)) {
                    for (int i = 0; i < ex.getTrackCount(); i++) {
                        MediaFormat f = ex.getTrackFormat(i);
                        String mime = f.getString(MediaFormat.KEY_MIME);
                        if (mime == null || !mime.startsWith("video/")) continue;
                        int w = f.containsKey(MediaFormat.KEY_WIDTH)
                                ? f.getInteger(MediaFormat.KEY_WIDTH) : 0;
                        int h = f.containsKey(MediaFormat.KEY_HEIGHT)
                                ? f.getInteger(MediaFormat.KEY_HEIGHT) : 0;
                        int br = f.containsKey(MediaFormat.KEY_BIT_RATE)
                                ? f.getInteger(MediaFormat.KEY_BIT_RATE) : 0;
                        if (!PerfCore.isHighRes(w, h, br)) continue;
                        double fps = f.containsKey(MediaFormat.KEY_FRAME_RATE)
                                ? f.getInteger(MediaFormat.KEY_FRAME_RATE) : 30;
                        if (fps <= 0) fps = 30;
                        boolean hwOk = false;
                        try {
                            for (android.media.MediaCodecInfo info
                                    : new android.media.MediaCodecList(
                                            android.media.MediaCodecList.REGULAR_CODECS)
                                            .getCodecInfos()) {
                                if (info.isEncoder()) continue;
                                if (Build.VERSION.SDK_INT >= 29
                                        && !info.isHardwareAccelerated()) continue;
                                if (PerfCore.looksSoftwareDecoder(info.getName())) continue;
                                boolean supports = false;
                                for (String t : info.getSupportedTypes()) {
                                    if (t.equalsIgnoreCase(mime)) supports = true;
                                }
                                if (!supports) continue;
                                android.media.MediaCodecInfo.VideoCapabilities vc =
                                        info.getCapabilitiesForType(mime)
                                                .getVideoCapabilities();
                                if (vc != null && vc.areSizeAndRateSupported(w, h, fps)) {
                                    hwOk = true;
                                    break;
                                }
                            }
                        } catch (Exception ignored) { hwOk = true; }
                        if (!hwOk) {
                            final double ffps = fps;
                            ui.post(() -> {
                                if (item != null && uriFor.equals(item.uri)) {
                                    problemDetected("no hardware decoder for "
                                            + w + "x" + h + "@" + ffps + " " + mime);
                                }
                            });
                            return;
                        }
                    }
                }
            } catch (Exception ignored) {
            } finally {
                try { ex.release(); } catch (Exception ignored) {}
            }
        }).start();
    }

    /**
     * v3.3 display tuning: HDR window color mode when the video is
     * HDR and the panel supports it, frame-rate matching so 24/30/60
     * fps video does not judder on a 90/120 Hz screen, and the 4K
     * boost flag that halves UI wake-ups.
     */
    private void applyDisplayMode() {
        if (player == null) return;
        String perfMode = getSharedPreferences("settings", MODE_PRIVATE)
                .getString("perf4k", "auto");
        int br = player.videoFormat != null ? player.videoFormat.bitrate : 0;
        boost4k = PerfCore.boostActive(perfMode, videoW, videoH, br);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                boolean hdrPanel = false;
                try {
                    android.view.Display display = getWindowManager().getDefaultDisplay();
                    if (display != null && display.getHdrCapabilities() != null) {
                        hdrPanel = display.getHdrCapabilities()
                                .getSupportedHdrTypes().length > 0;
                    }
                } catch (Exception ignored) {}
                getWindow().setColorMode(player.isHdr() && hdrPanel
                        ? ActivityInfo.COLOR_MODE_HDR
                        : ActivityInfo.COLOR_MODE_DEFAULT);
            }
            float fps = player.getFps();
            if (fps > 1f && surface != null && surface.getHolder() != null
                    && surface.getHolder().getSurface() != null
                    && surface.getHolder().getSurface().isValid()) {
                if (Build.VERSION.SDK_INT >= 31) {
                    surface.getHolder().getSurface().setFrameRate(fps,
                            android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                            android.view.Surface.CHANGE_FRAME_RATE_ALWAYS);
                } else if (Build.VERSION.SDK_INT >= 30) {
                    surface.getHolder().getSurface().setFrameRate(fps,
                            android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
                }
            }
            if (fps > 1f && Build.VERSION.SDK_INT >= 23) {
                android.view.Display display = getWindowManager().getDefaultDisplay();
                if (display != null) {
                    android.view.Display.Mode current = display.getMode();
                    android.view.Display.Mode best = null;
                    for (android.view.Display.Mode mode : display.getSupportedModes()) {
                        if (mode.getPhysicalWidth() != current.getPhysicalWidth()
                                || mode.getPhysicalHeight() != current.getPhysicalHeight()) {
                            continue;
                        }
                        if (!PerfCore.refreshMatches(fps, mode.getRefreshRate())) continue;
                        if (best == null
                                || mode.getRefreshRate() < best.getRefreshRate()) {
                            best = mode;
                        }
                    }
                    if (best != null && best.getModeId() != current.getModeId()) {
                        WindowManager.LayoutParams lp = getWindow().getAttributes();
                        lp.preferredDisplayModeId = best.getModeId();
                        getWindow().setAttributes(lp);
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    private void showError(String why) {
        if (isFinishing()) return;
        // v4.0.2: explicit Built-in failures carry the exact
        // reason + HEVC diagnostics in the dialog itself, so a
        // screenshot is enough to diagnose (v4.0.1 screenshot
        // showed only the generic text).
        String diag = "";
        if (player != null && (HevcRenderer.NAME.equals(
                        player.videoDecoderName)
                || (item != null
                        && HevcRoute.nameHintsHevc(itemName(item))))) {
            diag = "\n\n" + why + "\nHEVC diag: "
                    + player.hevcDiagnostic();
        } else if (why != null && !why.isEmpty()) {
            diag = "\n\n" + why;
        }
        Ui.dialog(this)
                .setTitle(Lang.tr("চালানো গেল না "))
                .setMessage(Lang.tr("এই ফাইল/link এই ফোনে চলছে না। কারণ হতে পারে:\n")
                        + Lang.tr("• ভিডিওর codec (যেমন কিছু MKV / AC3-DTS অডিও) ফোনে সমর্থিত নয়\n")
                        + Lang.tr("• অনলাইন link ভুল, মেয়াদ শেষ, বা সরাসরি media link নয়\n")
                        + Lang.tr("• ইন্টারনেট সংযোগ নেই\n\n")
                        + Lang.tr("অন্য ফাইল বা সঠিক সরাসরি link দিয়ে চেষ্টা করুন।")
                        + diag)
                .setPositiveButton(Lang.tr("আবার চেষ্টা"), (d, w) -> startPlayback(0))
                .setNeutralButton("Power", (d, w) -> switchToPower())
                .setNegativeButton(Lang.tr("পেছনে যান"), (d, w) -> finish())
                .show();
    }

    // ---------- Engine switch + subtitle lines (v3.0) ----------
    private void showEngineDialog() {
        Ui.showSideChoice(this, Lang.t("video_engine"), R.drawable.ic_engine,
                new String[]{"Power (VLC)", "Built-in"}, 1, which -> {
                    if (which == 0) switchToPower();
                    scheduleHide();
                });
    }

    /** Switch for a not-yet-started item (next/prev pre-route):
     *  position 0, playing, no stale track picks from the last
     *  video. */
    private boolean switchToPowerFresh() {
        prepared = false;
        boolean ok = switchToPowerInternal(true);
        return ok;
    }

    private boolean switchToPower() {
        return switchToPowerInternal(false);
    }

    private boolean switchToPowerInternal(boolean fresh) {
        if (isFinishing() || isDestroyed()) return false;
        if (!EngineSwitch.begin(this, "builtin", "power")) return false;
        // Immediate switching indicator: UI never looks frozen.
        try { buffering.setVisibility(View.VISIBLE); } catch (Exception ignored) {}
        try {
            EngineSwitch.State st = new EngineSwitch.State();
            st.positionMs = (!fresh && player != null && prepared)
                    ? Math.max(0, player.getCurrentPosition()) : 0;
            boolean playing = fresh;
            if (!fresh) {
                try { playing = player != null && prepared && player.isPlaying(); }
                catch (Exception ignored) {}
            }
            st.paused = !playing;
            st.speed = speed;
            st.subtitleUri = (!fresh && externalSub) ? externalSubUri : null;
            st.subtitleDelayMs = subDelayMs;
            if (!fresh) {
                int ai = audioTrackIdx.indexOf(selectedAudioTrack);
                if (ai >= 0 && ai < audioTrackLangs.size()) st.audioTrackName = audioTrackLangs.get(ai);
                int si = subTrackIdx.indexOf(selectedSubTrack);
                if (si >= 0 && si < subTrackLangs.size()) st.subTrackName = subTrackLangs.get(si);
            }
            EngineSwitch.put(st);
            QueueHolder.videoQueue = new ArrayList<>(queue);
            QueueHolder.videoIndex = index;
            saveResume();
            Intent i = new Intent(this, PowerPlayerActivity.class);
            i.putExtra("autoSwitchDone", true); // loop guard (v3.2)
            if (st.positionMs > 0) i.putExtra("startPos", (int) st.positionMs);
            startActivity(i);
            finish();
            return true;
        } catch (Throwable t) {
            EngineSwitch.clear();
            CrashLog.note(this, "engine switch builtin->power failed: " + t);
            Toast.makeText(this, Lang.t("switch_failed"), Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private void restoreSwitchTracks(BuiltInPlayer mp) {
        if (pendingAudioLang != null && !pendingAudioLang.isEmpty()) {
            for (int i = 0; i < audioTrackLangs.size(); i++) {
                if (audioTrackLangs.get(i).startsWith(pendingAudioLang)) {
                    try {
                        mp.selectTrack(audioTrackIdx.get(i));
                        selectedAudioTrack = audioTrackIdx.get(i);
                    } catch (Exception ignored) {}
                    break;
                }
            }
            pendingAudioLang = null;
        }
        if (pendingSubLang != null && !pendingSubLang.isEmpty() && !externalSub) {
            for (int i = 0; i < subTrackLangs.size(); i++) {
                if (subTrackLangs.get(i).startsWith(pendingSubLang)) {
                    try {
                        mp.selectTrack(subTrackIdx.get(i));
                        selectedSubTrack = subTrackIdx.get(i);
                        subEnabled = true;
                    } catch (Exception ignored) {}
                    break;
                }
            }
            pendingSubLang = null;
        }
    }

    private void showSubtitleLines() {
        if (cues.isEmpty()) {
            Toast.makeText(this, Lang.t("load_subtitle_first"), Toast.LENGTH_SHORT).show();
            return;
        }
        SubtitleLines.show(this, new ArrayList<>(cues), new SubtitleLines.Host() {
            @Override public long positionMs() {
                try {
                    return (player != null && prepared)
                            ? Math.max(0, player.getCurrentPosition()) : 0;
                } catch (Exception e) { return 0; }
            }
            @Override public long delayMs() { return subDelayMs; }
            @Override public void seekTo(long posMs) {
                if (player == null || !prepared) return;
                try {
                    player.seekTo((int) Math.max(0, posMs));
                    if (!player.isPlaying()) {
                        requestFocus();
                        player.start();
                        wasPlaying = true;
                        updatePlayIcon(true);
                    }
                } catch (Exception ignored) {}
            }
        });
    }

    // ---------- Ticker ----------
    private void tick() {
        if (player == null || !prepared) return;
        try {
            int pos = player.getCurrentPosition();
            int dur = Math.max(0, player.getDuration());
            if (!seeking) {
                // v3.3: only touch views when the shown value changes,
                // so the UI thread stays out of the decoder's way.
                int posSec = pos / 1000;
                if (posSec != lastShownPosSec) {
                    lastShownPosSec = posSec;
                    if (dur > 0) seek.setMax(dur);
                    seek.setProgress(pos);
                    curTime.setText(Ui.fmtTime(pos));
                    if (dur > 0) totalTime.setText(Ui.fmtTime(dur));
                }
            }
            if (subEnabled && externalSub) {
                // Binary search the cue list (was a linear scan).
                long eff = pos - subDelayMs;
                String text = "";
                int lo = 0, hi = cues.size() - 1, found = -1;
                while (lo <= hi) {
                    int mid = (lo + hi) >>> 1;
                    if (cues.get(mid).start <= eff) { found = mid; lo = mid + 1; }
                    else hi = mid - 1;
                }
                if (found >= 0 && eff <= cues.get(found).end) {
                    text = cues.get(found).text;
                }
                if (!text.equals(lastShownSub)) {
                    lastShownSub = text;
                    setSubtitleText(text);
                }
            }
            // A-B repeat loop.
            if (abA >= 0 && abB > abA && pos >= abB && player.isPlaying()) {
                player.seekTo(abA);
            }
            boolean playingNow = player.isPlaying();
            if (lastShownPlaying == null || lastShownPlaying != playingNow) {
                lastShownPlaying = playingNow;
                updatePlayIcon(playingNow);
            }
            // v3.2 problem watchdog: playing but position frozen, or
            // buffering continuously for a long stretch, means the
            // Built-in engine is stuck - Auto switches to Power.
            // Paused/seeking/buffering/near-end never count as frozen.
            long nowMs = System.currentTimeMillis();
            if (pos != lastTickPos) {
                lastTickPos = pos;
                lastAdvanceAtMs = nowMs;
            }
            // v3.6.2 no-frame watchdog: position advances (audio
            // plays) but no video frame ever rendered - the HEVC
            // black-screen case. Auto switches once to Power
            // carrying position/tracks/speed/boost; explicit
            // Built-in gets the error dialog offering Power.
            if (!playingNow || bufferingNow) {
                playingSinceMs = nowMs;
            } else if (playingSinceMs == 0) {
                playingSinceMs = nowMs;
            }
            // v4.0.1: 3.5s on the HEVC software path (frames or
            // fail fast to Power), 6s elsewhere as before.
            long noFrameLimitMs = HevcRenderer.NAME.equals(
                    player.videoDecoderName) ? 3500 : 6000;
            if (playingNow && !bufferingNow && hasVideo && prepared
                    && player.hasVideoTrack() && !player.firstFrameRendered
                    && playingSinceMs > 0
                    && nowMs - playingSinceMs > noFrameLimitMs
                    && pos > 1000) {
                playingSinceMs = nowMs;
                problemDetected("hevc/no video frames rendered");
                return;
            }
            if (playingNow && !seeking && !bufferingNow
                    && (dur <= 0 || pos < dur - 2000)
                    && nowMs - lastAdvanceAtMs > 6000) {
                lastAdvanceAtMs = nowMs;
                problemDetected("frozen playback");
                return;
            }
            // v4.2.0: while frames are actually rendering at a
            // watchable rate, "buffering" is not a failure - the
            // software HEVC path drops late frames and keeps
            // playing (VLC behaviour) instead of switching away.
            if (HevcDecoder.diagRendered != lastRenderedCount) {
                lastRenderedCount = HevcDecoder.diagRendered;
                lastRenderedAtMs = nowMs;
            }
            if (!playingNow || bufferingNow || seeking) {
                // Pause/buffer/seek is not a stuck picture; the
                // 2.5s clock starts when playback resumes.
                if (lastRenderedAtMs > 0) lastRenderedAtMs = nowMs;
            }
            boolean hevcSoftware = HevcRenderer.NAME.equals(
                    player.videoDecoderName);
            // v4.2.1 stuck-picture watchdog, v4.2.2 recovery,
            // v4.2.3 explicit patience: first frame rendered,
            // audio/position advancing, but no new frame for
            // 2.5s = video frozen with audio playing. First
            // recover internally once (render path GL->RGBA,
            // position untouched). Auto then switches to
            // Power; explicit Built-in keeps trying (low fps
            // is the user's choice) and only gets the dialog
            // after 20s with no rendered frame at all.
            if (hevcSoftware && lastRenderedAtMs > 0
                    && nowMs - lastRenderedAtMs <= 2500) {
                hevcStuckSinceMs = 0;
            }
            if (hevcSoftware && playingNow && !bufferingNow
                    && !seeking && hasVideo && prepared
                    && player.firstFrameRendered
                    && lastRenderedAtMs > 0
                    && nowMs - lastRenderedAtMs > 2500
                    && (dur <= 0 || pos < dur - 2000)) {
                if (hevcStuckSinceMs == 0) {
                    hevcStuckSinceMs = lastRenderedAtMs;
                }
                lastRenderedAtMs = nowMs;
                if (!hevcRecoveryTried) {
                    hevcRecoveryTried = true;
                    HevcRenderer.recoveryRequested = true;
                    CrashLog.note(this,
                            "hevc stuck: internal render-path recovery"
                            + " diag: " + player.hevcDiagnostic());
                    return;
                }
                boolean explicitBuiltin =
                        !"auto".equals(engineMode) || autoSwitchDone
                                || safeModeLaunch;
                if (!explicitBuiltin
                        || nowMs - hevcStuckSinceMs > 20000) {
                    hevcStuckSinceMs = 0;
                    problemDetected("hevc video stuck, audio playing");
                    return;
                }
                // Explicit Built-in: keep trying, no dialog yet.
            }
            // Buffering: Auto gives up at 20s unless rendering
            // watchably; explicit Built-in HEVC keeps trying
            // while any frame rendered recently, dialog only
            // after 60s of buffering with no frame progress.
            long bufferingLimitMs = hevcSoftware
                    && !"auto".equals(engineMode) ? 60000 : 20000;
            if (bufferingNow && bufferingSinceMs > 0
                    && nowMs - bufferingSinceMs > bufferingLimitMs) {
                boolean framesMoving = hevcSoftware
                        && lastRenderedAtMs > 0
                        && nowMs - lastRenderedAtMs < 8000
                        && (HevcDecoder.recentRenderedFps() >= 12.0
                                || !"auto".equals(engineMode));
                bufferingSinceMs = nowMs;
                if (!framesMoving) {
                    problemDetected("buffering too long");
                    return;
                }
            }
            // v3.3: software-decoding high-res video, or sustained
            // heavy frame dropping, means this chip cannot keep up in
            // Built-in - Auto switches to Power once, with a notice.
            // An explicit Software decoder choice is respected.
            boolean autoMode = "auto".equals(engineMode) && !autoSwitchDone
                    && !safeModeLaunch;
            if (autoMode && playingNow && !bufferingNow) {
                String decoderPref = getSharedPreferences("settings", MODE_PRIVATE)
                        .getString("decoder", "auto");
                if (!software4kChecked && !"software".equals(decoderPref)) {
                    Boolean hw = player.videoDecoderIsHardware();
                    int br = player.videoFormat != null
                            ? player.videoFormat.bitrate : 0;
                    if (hw != null) {
                        software4kChecked = true;
                        if (!hw && !HevcRenderer.NAME.equals(
                                        player.videoDecoderName)
                                && PerfCore.isHighRes(videoW, videoH, br)) {
                            problemDetected("software decoder for high-res video");
                            return;
                        }
                    }
                }
                if (dropWindowStartMs == 0) {
                    dropWindowStartMs = nowMs;
                    dropWindowStartCount = player.droppedFrames;
                } else if (nowMs - dropWindowStartMs >= 10000) {
                    long dropped = player.droppedFrames - dropWindowStartCount;
                    long window = nowMs - dropWindowStartMs;
                    dropWindowStartMs = nowMs;
                    dropWindowStartCount = player.droppedFrames;
                    // v4.2.0: dropping late frames while still
                    // rendering watchably is by design on the
                    // software HEVC path; only truly low rendered
                    // fps sustained over the window switches.
                    boolean hevcLowFps = hevcSoftware
                            && HevcPerf.shouldSwitchForLowFps(
                                    HevcDecoder.recentRenderedFps(),
                                    window);
                    if (hevcSoftware ? hevcLowFps
                            : PerfCore.heavyDropping(dropped, window,
                                    player.getFps())) {
                        problemDetected("heavy frame dropping " + dropped
                                + " in " + window + "ms renderedFps="
                                + HevcDecoder.recentRenderedFps());
                        return;
                    }
                }
            } else {
                dropWindowStartMs = 0;
            }
            saveCounter++;
            if (saveCounter >= (boost4k ? 10 : 20)) { // ~5s
                saveCounter = 0;
                if (playingNow) saveResume();
            }
        } catch (Exception ignored) {}
    }

    // ---------- v1.1 features ----------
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

    private ArrayList<TrackChoice.Cand> audioCands() {
        ArrayList<TrackChoice.Cand> out = new ArrayList<>();
        for (int i = 0; i < audioTrackIdx.size(); i++) {
            out.add(new TrackChoice.Cand(
                    i < audioTrackLangs.size() ? audioTrackLangs.get(i) : "",
                    i < audioTrackLabels.size() ? audioTrackLabels.get(i) : ""));
        }
        return out;
    }

    private ArrayList<TrackChoice.Cand> subCands() {
        ArrayList<TrackChoice.Cand> out = new ArrayList<>();
        for (int i = 0; i < subTrackIdx.size(); i++) {
            out.add(new TrackChoice.Cand(
                    i < subTrackLangs.size() ? subTrackLangs.get(i) : "",
                    i < subTrackLabels.size() ? subTrackLabels.get(i) : ""));
        }
        return out;
    }

    /**
     * v4.0.2: re-apply this video's saved audio/subtitle choice
     * (wins over the global default language). Once per open;
     * missing track falls back to whatever is already selected.
     */
    private void applySavedTracks(BuiltInPlayer mp) {
        if (savedTracksApplied || item == null) return;
        if (audioTrackIdx.isEmpty() && subTrackIdx.isEmpty()) return;
        savedTracksApplied = true;
        try {
            int ai = TrackChoice.match(audioCands(),
                    store.savedAudioChoice(item));
            if (ai >= 0 && ai < audioTrackIdx.size()) {
                mp.selectTrack(audioTrackIdx.get(ai));
                selectedAudioTrack = audioTrackIdx.get(ai);
            }
            TrackChoice.Saved sub = store.savedSubtitleChoice(item);
            if (sub.off) {
                if (selectedSubTrack >= 0) {
                    try { mp.deselectTrack(selectedSubTrack); }
                    catch (Exception ignored) {}
                    selectedSubTrack = -1;
                }
                subEnabled = false;
            } else {
                int si = TrackChoice.match(subCands(), sub);
                if (si >= 0 && si < subTrackIdx.size()) {
                    mp.selectTrack(subTrackIdx.get(si));
                    selectedSubTrack = subTrackIdx.get(si);
                    subEnabled = true;
                    externalSub = false;
                }
            }
        } catch (Exception ignored) {}
    }

    private void applyDefaultTracks(BuiltInPlayer mp) {
        SharedPreferences p = getSharedPreferences("settings", MODE_PRIVATE);
        String defAudio = p.getString("defAudioLang", "none");
        if (defAudio != null && !"none".equals(defAudio)) {
            for (int i = 0; i < audioTrackLangs.size(); i++) {
                if (audioTrackLangs.get(i).startsWith(defAudio)) {
                    try {
                        mp.selectTrack(audioTrackIdx.get(i));
                        selectedAudioTrack = audioTrackIdx.get(i);
                    } catch (Exception ignored) {}
                    break;
                }
            }
        }
        String defSub = p.getString("defSubLang", "none");
        if (defSub != null && !"none".equals(defSub)) {
            for (int i = 0; i < subTrackLangs.size(); i++) {
                if (subTrackLangs.get(i).startsWith(defSub)) {
                    try {
                        mp.selectTrack(subTrackIdx.get(i));
                        selectedSubTrack = subTrackIdx.get(i);
                        subEnabled = true;
                        externalSub = false;
                    } catch (Exception ignored) {}
                    break;
                }
            }
        }
    }

    /** Show subtitle text, or hide the pill completely when empty. */
    private void setSubtitleText(String text) {
        if (subtitleView == null) return;
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) {
            subtitleView.setText("");
            subtitleView.setVisibility(View.GONE);
        } else {
            subtitleView.setText(t);
            if (!isInPip()) subtitleView.setVisibility(View.VISIBLE);
            // v4.0.9: keep dragged centre when cue width changes.
            if (subtitleDrag == null || !subtitleDrag.isDragMode()) {
                subtitleView.post(
                        () -> SubtitleDrag.applyPosition(subtitleView));
            }
        }
    }

    private void applySubtitleStyle() {
        SharedPreferences p = getSharedPreferences("settings", MODE_PRIVATE);
        // v4.0.2: explicit SP unit + live relayout; sizes now go
        // to 40sp so max is clearly bigger (was capped at 28 and
        // the change was barely visible). Embedded cues and
        // external files both render through this same view.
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
                (top ? Gravity.TOP : Gravity.BOTTOM) | Gravity.CENTER_HORIZONTAL);
        if (top) lp.topMargin = Ui.dp(this, 70);
        else lp.bottomMargin = Ui.dp(this, 110);
        lp.leftMargin = Ui.dp(this, 20);
        lp.rightMargin = Ui.dp(this, 20);
        subtitleView.setLayoutParams(lp);
    }

    private void showSubDelayDialog() {
        final long[] delays = {-5000, -3000, -2000, -1000, -500, 0, 500, 1000, 2000, 3000, 5000};
        String[] labels = new String[delays.length];
        int checked = 5;
        for (int i = 0; i < delays.length; i++) {
            labels[i] = (delays[i] > 0 ? "+" : "") + (delays[i] / 1000.0) + "s"
                    + (delays[i] == 0 ? Lang.tr(" (স্বাভাবিক)") : "");
            if (delays[i] == subDelayMs) checked = i;
        }
        Ui.showSideChoice(this, Lang.tr("Subtitle delay (subtitle দেরিতে/আগে দেখানো)"),
                R.drawable.ic_timer, labels, checked, which -> {
                    subDelayMs = delays[which];
                    Toast.makeText(this, Lang.tr("Subtitle delay: ") + labels[which],
                            Toast.LENGTH_SHORT).show();
                    scheduleHide();
                });
    }

    private void showSubStyleDialog() {
        final SharedPreferences p = getSharedPreferences("settings", MODE_PRIVATE);
        String[] labels = {Lang.tr("Size বদলান"), Lang.tr("রঙ বদলান"), Lang.tr("অবস্থান বদলান (ওপরে/নিচে)"), Lang.t("subtitle_reset_position")};
        Ui.showSideChoice(this, Lang.tr("Subtitle style"), R.drawable.ic_subtitles,
                        labels, -1, which -> {
                    if (which == 0) {
                        // v4.0.4: explicit list, synchronous save.
                        int[] sizes = TrackChoice.SUB_SIZES;
                        String[] sizeLabels = new String[sizes.length];
                        for (int i = 0; i < sizes.length; i++) {
                            sizeLabels[i] = String.valueOf(sizes[i]);
                        }
                        int checked = TrackChoice.subSizeIndex(
                                SubSize.get(this));
                        Ui.showSideChoice(this,
                                Lang.tr("Subtitle text size"),
                                R.drawable.ic_subtitles, sizeLabels,
                                checked, pick -> {
                            int saved = SubSize.set(this,
                                    sizes[pick], "builtin-player");
                            Toast.makeText(this,
                                    Lang.tr("Subtitle size: ") + saved,
                                    Toast.LENGTH_SHORT).show();
                            applySubtitleStyle();
                            setSubtitleText("Subtitle " + saved);
                            ui.postDelayed(() -> {
                                if (subtitleView != null
                                        && ("Subtitle " + saved).equals(
                                                subtitleView.getText()
                                                        .toString())) {
                                    setSubtitleText("");
                                }
                            }, 1500);
                            scheduleHide();
                        });
                    } else if (which == 1) {
                        String[] colors = {"white", "yellow", "green", "cyan"};
                        String cur = p.getString("subColor", "white");
                        int idx = 0;
                        for (int i = 0; i < colors.length; i++) if (colors[i].equals(cur)) idx = i;
                        String next = colors[(idx + 1) % colors.length];
                        p.edit().putString("subColor", next).apply();
                        Toast.makeText(this, Lang.tr("Subtitle রঙ: ") + next, Toast.LENGTH_SHORT).show();
                    } else if (which == 3) {
                        // v4.0.9: clear dragged position.
                        SubtitleDrag.reset(this);
                        Toast.makeText(this,
                                Lang.t("subtitle_reset_position"),
                                Toast.LENGTH_SHORT).show();
                    } else {
                        String cur = p.getString("subPos", "bottom");
                        String next = "bottom".equals(cur) ? "top" : "bottom";
                        p.edit().putString("subPos", next).apply();
                        Toast.makeText(this, Lang.tr("Subtitle অবস্থান: ")
                                + ("top".equals(next) ? Lang.tr("ওপরে") : Lang.tr("নিচে")),
                                Toast.LENGTH_SHORT).show();
                    }
                    applySubtitleStyle();
                    scheduleHide();
                });
    }

    private void showMoreMenu() {
        java.util.List<Ui.PanelItem> items = new java.util.ArrayList<>();
        items.add(new Ui.PanelItem(R.drawable.ic_aspect, Lang.tr("Aspect ratio"),
                aspectLabel(), true, false, this::showAspectDialog));
        items.add(new Ui.PanelItem(R.drawable.ic_zoom,
                Lang.tr("Zoom reset (pinch করে zoom করুন)"), this::resetZoomAndHide));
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
        items.add(new Ui.PanelItem(R.drawable.ic_headphones, Lang.t("background_audio"),
                bgAudio ? Lang.tr("(চালু)") : null, false, bgAudio, this::toggleBgAudio));
        items.add(new Ui.PanelItem(R.drawable.ic_rotate, Lang.t("rotate"),
                this::toggleRotate));
        items.add(new Ui.PanelItem(R.drawable.ic_engine, Lang.t("video_engine"),
                "Built-in", true, false, this::showEngineDialog));
        items.add(new Ui.PanelItem(R.drawable.ic_info,
                Lang.tr("ভিডিওর তথ্য"), this::showVideoInfo));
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

    private void resetZoomAndHide() { resetZoom(); scheduleHide(); }

    private void deleteCurrent() {
        if (item == null) return;
        final MediaItem target = item;
        try { if (player != null) player.pause(); } catch (Exception ignored) {}
        wasPlaying = false;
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
            startPlayback(0);
        });
    }

    private String aspectLabel() {
        switch (aspectMode) {
            case "auto": return Lang.tr("Auto (full screen)");
            case "fill": return Lang.tr("Fill (screen ভরাট)");
            default: return Lang.tr("Fit (আসল অনুপাত)");
        }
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

    private void showFrameDialog() {
        Ui.showSideChoice(this, Lang.tr("ফ্রেম ধরে ধরে (pause অবস্থায়)"),
                R.drawable.ic_frame,
                new String[]{Lang.tr("এক ফ্রেম পেছনে"), Lang.tr("এক ফ্রেম সামনে")}, -1,
                which -> { frameStep(which == 0 ? -1 : 1); scheduleHide(); });
    }

    private void frameStep(int dir) {
        if (player == null || !prepared) return;
        try {
            if (player.isPlaying()) {
                player.pause();
                wasPlaying = false;
                updatePlayIcon(false);
            }
            int pos = player.getCurrentPosition();
            float fps = player.getFps();
            int step = fps > 1f ? Math.max(1, Math.round(1000f / fps)) : 33;
            int target = Math.max(0, pos + dir * step);
            player.seekExact(target);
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
                            if (player != null && prepared) {
                                try { player.pause(); } catch (Exception ignored) {}
                                wasPlaying = false;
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
        if (!hasVideo || surface == null || surface.getWidth() <= 0) {
            Toast.makeText(this, Lang.tr("Screenshot নেওয়ার মতো ভিডিও নেই"), Toast.LENGTH_SHORT).show();
            return;
        }
        if (Build.VERSION.SDK_INT < 24) {
            Toast.makeText(this, Lang.tr("এই Android version-এ screenshot সমর্থিত নয়"),
                    Toast.LENGTH_LONG).show();
            return;
        }
        try {
            final Bitmap bmp = Bitmap.createBitmap(
                    surface.getWidth(), surface.getHeight(), Bitmap.Config.ARGB_8888);
            PixelCopy.request(surface, bmp, result -> {
                if (result == PixelCopy.SUCCESS) {
                    saveScreenshot(bmp);
                } else {
                    Toast.makeText(this, Lang.tr("Screenshot নেওয়া গেল না"), Toast.LENGTH_SHORT).show();
                }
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
    private int curPos() {
        try { return (player != null && prepared) ? player.getCurrentPosition() : 0; }
        catch (Exception e) { return 0; }
    }

    private String abLabel() {
        if (abA >= 0 && abB > abA)
            return Lang.tr("A-B Repeat: ") + Ui.fmtTime(abA) + " → " + Ui.fmtTime(abB) + Lang.tr(" (চালু)");
        if (abA >= 0) return Lang.tr("A-B Repeat: A=") + Ui.fmtTime(abA) + Lang.tr(", B বসান");
        return Lang.tr("A-B Repeat (একই অংশ বারবার)");
    }

    private void showAbDialog() {
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        labels.add(Lang.tr("এখনকার জায়গা A করুন (") + Ui.fmtTime(curPos()) + ")");
        actions.add(() -> {
            abA = curPos();
            if (abB <= abA) abB = -1;
            Toast.makeText(this, Lang.tr("A বসানো হলো: ") + Ui.fmtTime(abA)
                    + (abB > abA ? "" : Lang.tr(" — এবার B বসান")), Toast.LENGTH_SHORT).show();
            scheduleHide();
        });
        labels.add(Lang.tr("এখনকার জায়গা B করুন (") + Ui.fmtTime(curPos()) + ")");
        actions.add(() -> {
            long now = curPos();
            if (abA < 0) {
                Toast.makeText(this, Lang.tr("আগে A বসান"), Toast.LENGTH_SHORT).show();
            } else if (now <= abA) {
                Toast.makeText(this, Lang.tr("B, A-এর পরে হতে হবে"), Toast.LENGTH_LONG).show();
            } else {
                abB = now;
                try { player.seekTo((int) abA); } catch (Exception ignored) {}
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
        labels.add(Lang.tr("এখনকার জায়গায় bookmark (") + currentPosLabel() + ")");
        for (Store.Bookmark b : list) {
            labels.add(Ui.fmtTime(b.pos)
                    + (b.label == null || b.label.isEmpty() ? "" : " — " + b.label));
        }
        if (!list.isEmpty()) labels.add(Lang.tr("Bookmark মুছুন…"));
        Ui.showSideChoice(this, Lang.tr("Bookmark"), R.drawable.ic_bookmark,
                labels.toArray(new String[0]), -1, which -> {
                    if (which == 0) {
                        int pos = 0;
                        try { pos = player.getCurrentPosition(); } catch (Exception ignored) {}
                        Store.Bookmark b = new Store.Bookmark();
                        b.pos = pos;
                        b.label = "";
                        list.add(b);
                        store.saveBookmarks(item.uri, list);
                        Toast.makeText(this, Lang.tr("Bookmark যোগ হলো: ") + Ui.fmtTime(pos),
                                Toast.LENGTH_SHORT).show();
                    } else if (which <= list.size()) {
                        int pos = list.get(which - 1).pos;
                        try { player.seekTo(pos); } catch (Exception ignored) {}
                        showGestureLabel(Ui.fmtTime(pos));
                    } else {
                        showDeleteBookmark(list);
                    }
                    scheduleHide();
                });
    }

    private String currentPosLabel() {
        try { return Ui.fmtTime(player.getCurrentPosition()); }
        catch (Exception e) { return "0:00"; }
    }

    private void showDeleteBookmark(final ArrayList<Store.Bookmark> list) {
        String[] labels = new String[list.size()];
        for (int i = 0; i < list.size(); i++) labels[i] = Ui.fmtTime(list.get(i).pos);
        Ui.showSideChoice(this, Lang.tr("কোন bookmark মুছবেন?"), R.drawable.ic_bookmark,
                        labels, -1, which -> {
                    list.remove(which);
                    store.saveBookmarks(item.uri, list);
                    Toast.makeText(this, Lang.tr("Bookmark মোছা হলো"), Toast.LENGTH_SHORT).show();
                });
    }

    private void showVideoInfo() {
        // v3.4.1 crash fix: ExoPlayer state (duration, buffered
        // position, format, decoder, dropped frames) is captured
        // HERE on the main thread. The background thread below only
        // reads file metadata - touching the player from it threw
        // IllegalStateException ("Player accessed on wrong thread")
        // and crashed the app when opening Video info.
        final MediaItem it = item;
        final StringBuilder head = new StringBuilder();
        try {
            head.append(Lang.tr("নাম: ")).append(it == null ? "" : it.title).append("\n");
            if (videoW > 0) head.append("Resolution: ").append(videoW)
                    .append("×").append(videoH).append("\n");
            int dur = 0;
            try { dur = player == null ? 0 : player.getDuration(); }
            catch (Throwable ignored) {}
            if (dur > 0) head.append(Lang.tr("সময়: "))
                    .append(Ui.fmtTime(dur)).append("\n");
            if (it != null && it.sizeBytes > 0)
                head.append("Size: ").append(Ui.fmtSize(it.sizeBytes)).append("\n");
            if (it != null && it.mime != null && !it.mime.isEmpty())
                head.append("Format: ").append(it.mime).append("\n");
            head.append(Lang.tr("অডিও track: ")).append(audioTrackIdx.size())
                    .append(Lang.tr("টি, Subtitle track: "))
                    .append(subTrackIdx.size()).append(Lang.tr("টি\n"));
            if (player != null) {
                head.append(Lang.t("engine_builtin_exo")).append("\n");
                androidx.media3.common.Format vf = player.videoFormat;
                if (vf != null) {
                    if (vf.sampleMimeType != null) {
                        head.append("Codec: ").append(vf.sampleMimeType);
                        if (vf.codecs != null)
                            head.append(" (").append(vf.codecs).append(")");
                        head.append("\n");
                    }
                    if (vf.frameRate > 0) head.append("FPS: ")
                            .append(String.format(Locale.US, "%.3f", vf.frameRate))
                            .append("\n");
                    if (vf.bitrate > 0) head.append("Bitrate: ")
                            .append(vf.bitrate / 1000).append(" kbps\n");
                    if (player.isHdr()) head.append("HDR\n");
                }
                if (player.videoDecoderName != null) {
                    Boolean hw = player.videoDecoderIsHardware();
                    head.append(hw != null && hw ? Lang.t("decoder_hw")
                            : Lang.t("decoder_sw"))
                            .append(": ").append(player.videoDecoderName).append("\n");
                }
                head.append(Lang.t("dropped_frames")).append(": ")
                        .append(player.droppedFrames).append("\n");
                // v4.0.1 diagnostics: native lib state, HEVC
                // input/frame/error counters - a screenshot of
                // this plus Report a problem pinpoints failures.
                head.append("HEVC diag: ")
                        .append(player.hevcDiagnostic()).append("\n");
                head.append(Lang.t("buffered")).append(": ")
                        .append(Ui.fmtTime(player.getBufferedPosition())).append("\n");
            }
        } catch (Throwable ignored) {
            // Video info must never crash; show what we have.
        }
        Toast.makeText(this, Lang.tr("তথ্য পড়া হচ্ছে…"), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            StringBuilder sb = new StringBuilder(head);
            try {
                if (it != null && it.uri != null) {
                    MediaMetadataRetriever r = new MediaMetadataRetriever();
                    try {
                        String scheme = Uri.parse(it.uri).getScheme();
                        if ("http".equals(scheme) || "https".equals(scheme)) {
                            r.setDataSource(it.uri, new java.util.HashMap<>());
                        } else {
                            r.setDataSource(this, Uri.parse(it.uri));
                        }
                        String br = r.extractMetadata(
                                MediaMetadataRetriever.METADATA_KEY_BITRATE);
                        if (br != null) {
                            try {
                                sb.append("Bitrate: ")
                                        .append(Long.parseLong(br) / 1000)
                                        .append(" kbps\n");
                            } catch (Throwable ignored) {}
                        }
                        String fps = r.extractMetadata(
                                MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE);
                        if (fps != null) sb.append("FPS: ").append(fps).append("\n");
                    } catch (Throwable ignored) {
                    } finally {
                        try { r.release(); } catch (Throwable ignored) {}
                    }
                    MediaExtractor ex = new MediaExtractor();
                    try {
                        String scheme = Uri.parse(it.uri).getScheme();
                        if ("http".equals(scheme) || "https".equals(scheme))
                            ex.setDataSource(it.uri);
                        else ex.setDataSource(this, Uri.parse(it.uri), null);
                        for (int i = 0; i < ex.getTrackCount(); i++) {
                            MediaFormat f = ex.getTrackFormat(i);
                            if (f == null) continue;
                            String mime = f.getString(MediaFormat.KEY_MIME);
                            sb.append("Track ").append(i + 1).append(": ")
                                    .append(mime == null ? "?" : mime);
                            try {
                                if (f.containsKey(MediaFormat.KEY_FRAME_RATE))
                                    sb.append(", ").append(f.getInteger(
                                            MediaFormat.KEY_FRAME_RATE)).append(" fps");
                                if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE))
                                    sb.append(", ").append(f.getInteger(
                                            MediaFormat.KEY_SAMPLE_RATE)).append(" Hz");
                                if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                                    sb.append(", ").append(f.getInteger(
                                            MediaFormat.KEY_CHANNEL_COUNT)).append("ch");
                            } catch (Throwable ignored) {}
                            sb.append("\n");
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        try { ex.release(); } catch (Throwable ignored) {}
                    }
                }
            } catch (Throwable ignored) {}
            final String msg = sb.toString().trim();
            ui.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                try {
                    Ui.dialog(this)
                            .setIcon(R.drawable.ic_info)
                            .setTitle(Lang.tr("ভিডিওর তথ্য"))
                            .setMessage(msg.isEmpty()
                                    ? Lang.tr("তথ্য পাওয়া গেল না") : msg)
                            .setPositiveButton(Lang.tr("ঠিক আছে"), null)
                            .show();
                } catch (Throwable ignored) {}
            });
        }).start();
        scheduleHide();
    }

    // ---------- Gestures ----------
    private class GestureTouch implements View.OnTouchListener {
        private float startX, startY, lastX, lastY, accumDy = 0;
        private boolean leftSide = true, scrolling = false;
        private boolean horizSeeking = false;
        private long horizStartPos = 0, horizDeltaMs = 0;
        private final ScaleGestureDetector scaleDetector =
                new ScaleGestureDetector(PlayerActivity.this,
                        new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                            @Override
                            public boolean onScale(ScaleGestureDetector d) {
                                zoomScale = Math.max(1f, Math.min(4f,
                                        zoomScale * d.getScaleFactor()));
                                if (zoomScale <= 1.01f) { panX = 0f; panY = 0f; }
                                applyZoom();
                                showGestureLabel("Zoom " + String.format(
                                        java.util.Locale.US, "%.1fx", zoomScale));
                                return true;
                            }
                        });
        private final GestureDetector detector = new GestureDetector(PlayerActivity.this,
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
                        int w = surface.getWidth() > 0 ? surface.getWidth() : getResources().getDisplayMetrics().widthPixels;
                        seekBy(e.getX() < w / 2f
                                ? -gestures.seekSec * 1000 : gestures.seekSec * 1000, true);
                        return true;
                    }
                    @Override
                    public void onLongPress(MotionEvent e) {
                        // Hold-to-boost speed (Settings > Gesture), if enabled.
                        if (locked || gestures.longPressSpeed <= 0 || boostActive) return;
                        if (!(player != null && prepared && player.isPlaying())) return;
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
            // v4.0.9: touches starting on the subtitle text
            // belong to hold-to-drag, not the other gestures.
            if (subtitleDrag != null && subtitleDrag.handleTouch(e)) {
                return true;
            }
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
                    horizStartPos = curPos();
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
                            && Math.abs(dx) > Ui.dp(PlayerActivity.this, gestures.startDp())
                            && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                        horizSeeking = true;
                    }
                    if (horizSeeking) {
                        float frac = v.getWidth() > 0 ? dx / v.getWidth() : 0;
                        horizDeltaMs = Math.round(frac * 120000f * gestures.sensitivity);
                        long target = Math.max(0, horizStartPos + horizDeltaMs);
                        long dur = (player != null && prepared ? Math.max(0, player.getDuration()) : 0);
                        if (dur > 0) target = Math.min(dur, target);
                        showGestureLabel((horizDeltaMs >= 0 ? "+" : "-")
                                + Ui.fmtTime(Math.abs(horizDeltaMs))
                                + "  →  " + Ui.fmtTime(target));
                        break;
                    }
                    if (!gestures.brightVol) break;
                    if (Math.abs(dy) > Ui.dp(PlayerActivity.this, gestures.startDp())) scrolling = true;
                    if (scrolling) {
                        float step = dy - accumDy;
                        if (Math.abs(step) > Ui.dp(PlayerActivity.this, gestures.stepDp())) {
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
                        long dur = (player != null && prepared ? Math.max(0, player.getDuration()) : 0);
                        if (dur > 0) target = Math.min(dur, target);
                        try { if (player != null && prepared) player.seekTo((int) target); } catch (Exception ignored) {}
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

    /** Volume 0-200% (v3.6): system volume to 100%, software
     *  boost above it. Gesture and hardware keys share this path. */
    private void adjustVolume(int delta) {
        if (audioManager == null) return;
        int percent = VolumeBoost.adjust(this, delta);
        if (player != null) player.applyVolumeBoost();
        showSideBar(false, percent / 100f,
                percent == 0 ? R.drawable.ic_volume_mute : R.drawable.ic_volume,
                Lang.t(percent > 100 ? "volume_boost" : "volume"));
        if (VolumeBoost.consumeWarning(this, percent)) {
            Toast.makeText(this, Lang.t("volume_boost_warning"),
                    Toast.LENGTH_LONG).show();
        }
    }

    // ---------- Audio focus ----------
    // ROOT-CAUSE FIX (v2.3) for "pause, then play does not resume":
    // requestFocus() used to build a NEW AudioFocusRequest + listener on
    // every call, and togglePlay() called it right before player.start().
    // The system then delivered AUDIOFOCUS_LOSS to the previous listener,
    // whose handler immediately paused the player again -- so Play looked
    // dead. Fix: one listener + one request object, reused; requesting
    // again while we already hold focus is a no-op.
    private final AudioManager.OnAudioFocusChangeListener focusListener = change -> {
        if (change == AudioManager.AUDIOFOCUS_LOSS
                || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            focusHeld = false;
            if (player != null && prepared) {
                try {
                    if (player.isPlaying()) {
                        player.pause();
                        wasPlaying = false;
                        updatePlayIcon(false);
                    }
                } catch (Exception ignored) {}
            }
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            try { if (player != null) player.setVolume(0.3f); } catch (Exception ignored) {}
        } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
            focusHeld = true;
            try { if (player != null) player.setVolume(1f); } catch (Exception ignored) {}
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

    // ---------- Lifecycle ----------
    @Override
    protected void onPause() {
        super.onPause();
        saveResume();
        if (isInPip()) return;
        if (player != null && prepared) {
            try { wasPlaying = player.isPlaying(); } catch (Exception ignored) {}
        }
        if (bgAudio && wasPlaying && !isFinishing()) {
            // Hand audio to the foreground service, keep playing in background.
            int pos = 0;
            try { pos = player.getCurrentPosition(); } catch (Exception ignored) {}
            try { player.pause(); } catch (Exception ignored) {}
            Intent i = new Intent(this, PlaybackService.class)
                    .setAction(PlaybackService.ACTION_HANDOFF)
                    .putExtra("uri", item.uri)
                    .putExtra("title", item.title)
                    .putExtra("pos", pos);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
            handedOff = true;
        } else if (player != null && prepared && !isFinishing()) {
            try { if (player.isPlaying()) player.pause(); } catch (Exception ignored) {}
            updatePlayIcon(false);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        immersive();
        ui.post(this::adjustSurfaceSize);
        if (handedOff) {
            handedOff = false;
            PlaybackService s = PlaybackService.get();
            int pos = s == null ? 0 : s.getPosition();
            if (s != null) s.stopAll();
            if (player != null && prepared && pos > 0) {
                try {
                    player.seekTo(pos);
                    requestFocus();
                    player.start();
                    updatePlayIcon(true);
                    wasPlaying = true;
                } catch (Exception ignored) {}
            }
        }
    }

    private void releasePlayer() {
        if (player != null) {
            try { player.release(); } catch (Exception ignored) {}
            player = null;
        }
        prepared = false;
    }

    @Override
    protected void onDestroy() {
        if (sleepRunnable != null) sleepHandler.removeCallbacks(sleepRunnable);
        ui.removeCallbacksAndMessages(null);
        saveResume();
        releasePlayer();
        abandonFocus();
        super.onDestroy();
    }
}
