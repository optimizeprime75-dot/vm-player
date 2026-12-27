package app.zenplay.player;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.view.SurfaceView;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.SeekParameters;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;

/**
 * Built-in video engine, upgraded in v3.3 from framework MediaPlayer
 * to AndroidX Media3 ExoPlayer for lag-free 4K on phones whose chip
 * has a hardware decoder: hardware MediaCodec first (async queueing),
 * direct SurfaceView rendering, tuned buffers, exact track control
 * (dual audio / embedded subtitles), dropped-frame and decoder
 * statistics for the video-info panel and the Auto fallback watchdog.
 *
 * The public surface mirrors the small MediaPlayer subset
 * PlayerActivity used, so the approved UI and every feature
 * (gestures, PiP, dialogue list, A-B, bookmarks...) stay untouched.
 */
public class BuiltInPlayer {
    public interface Listener {
        void onPrepared();
        void onCompletion();
        void onError(String why);
        void onBuffering(boolean buffering);
        void onVideoSize(int width, int height);
        void onTimedText(String text);
        void onTracksChanged();
    }

    /** One selectable track, flattened across ExoPlayer track groups. */
    public static final class Track {
        public int index, type; // C.TRACK_TYPE_AUDIO / TEXT / VIDEO
        public String language, label, mime, codecs;
        public int bitrate, channels, sampleRate;
        public boolean selected, supported;
        TrackGroup group;
        int indexInGroup;
    }

    private final Context ctx;
    private final ExoPlayer exo;
    private final DefaultTrackSelector trackSelector;
    private Listener listener;
    // Sound boost (v3.6.1): gain inside the audio sink itself.
    // v3.6's session LoudnessEnhancer was inaudible on the user's
    // Samsung; PCM gain here cannot be ignored by the device.
    private final BoostGainProcessor boostGain = new BoostGainProcessor();
    private boolean preparedFired = false;
    private boolean released = false;
    private int videoW = 0, videoH = 0;
    private final ArrayList<Track> tracks = new ArrayList<>();
    private final HashMap<String, Boolean> decoderHwByName = new HashMap<>();

    // Live statistics for video info + watchdogs.
    public String videoDecoderName = null;
    public String audioDecoderName = null;
    public long droppedFrames = 0;
    public Format videoFormat = null;
    public Format audioFormat = null;
    // v3.6.2: true once a real video frame reached the surface.
    // The Auto watchdog switches to Power when playback advances
    // but no frame ever renders (HEVC the chip cannot decode).
    public volatile boolean firstFrameRendered = false;

    public BuiltInPlayer(Context context, SurfaceView surface, boolean network) {
        ctx = context.getApplicationContext();
        SharedPreferences p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE);
        final String decoderPref = p.getString("decoder", "auto");
        final boolean tunneling = p.getBoolean("tunneling", false);
        final String perfMode = p.getString("perf4k", "auto");
        final boolean boost = !"off".equals(perfMode);
        configureHevcPerf(ctx, decoderPref);

        boostGain.setTargetGain(VolumeBoost.gainLinear(VolumeBoost.extra(ctx)));
        DefaultRenderersFactory renderers = new DefaultRenderersFactory(ctx) {
                    @Override
                    protected void buildVideoRenderers(
                            android.content.Context context,
                            int extensionRendererMode,
                            MediaCodecSelector selector,
                            boolean enableDecoderFallback,
                            android.os.Handler eventHandler,
                            androidx.media3.exoplayer.video.VideoRendererEventListener eventListener,
                            long allowedVideoJoiningTimeMs,
                            ArrayList<Renderer> out) {
                        // v4.0: own HEVC software decoder first for
                        // HEVC only (claims nothing else), so HEVC
                        // plays in Built-in even when the chip
                        // cannot decode it. Explicit Hardware
                        // decoder choice in Settings still wins.
                        if (!"hardware".equals(decoderPref)) {
                            out.add(new HevcRenderer(
                                    allowedVideoJoiningTimeMs,
                                    eventHandler, eventListener,
                                    DefaultRenderersFactory
                                            .MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY));
                        }
                        super.buildVideoRenderers(context,
                                extensionRendererMode, selector,
                                enableDecoderFallback, eventHandler,
                                eventListener, allowedVideoJoiningTimeMs,
                                out);
                    }

                    @Override
                    protected AudioSink buildAudioSink(Context context,
                            boolean enableFloatOutput,
                            boolean enableAudioTrackPlaybackParams) {
                        return new DefaultAudioSink.Builder(context)
                                .setEnableFloatOutput(enableFloatOutput)
                                .setEnableAudioTrackPlaybackParams(
                                        enableAudioTrackPlaybackParams)
                                .setAudioProcessors(
                                        new AudioProcessor[]{boostGain})
                                .build();
                    }
                }
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
                .setEnableDecoderFallback(true)
                .forceEnableMediaCodecAsynchronousQueueing()
                .setMediaCodecSelector(new MediaCodecSelector() {
                    @Override
                    public List<MediaCodecInfo> getDecoderInfos(
                            String mimeType, boolean requiresSecureDecoder,
                            boolean requiresTunnelingDecoder)
                            throws MediaCodecUtil.DecoderQueryException {
                        // v4.0.1: HEVC belongs to our own software
                        // renderer (first in the renderer list).
                        // Reporting no MediaCodec HEVC decoder makes
                        // the MediaCodec renderer unsupported for
                        // HEVC, so track selection can never pick
                        // the chip decoder that black-screens /
                        // prepare-times-out on this phone class.
                        // Explicit Hardware choice in Settings
                        // restores the chip path. HEVC above the
                        // software cap then fails fast and Auto
                        // falls back to Power instead of hanging.
                        if (MimeTypes.VIDEO_H265.equals(mimeType)
                                && !"hardware".equals(decoderPref)
                                && !HevcPerf.hardwareFirst(HevcPerf.ramMb,
                                        HevcPerf.hwHevc, true, false)
                                && HevcNative.isAvailable()) {
                            return new ArrayList<>();
                        }
                        List<MediaCodecInfo> infos = new ArrayList<>(
                                MediaCodecUtil.getDecoderInfos(mimeType,
                                        requiresSecureDecoder, requiresTunnelingDecoder));
                        for (MediaCodecInfo info : infos) {
                            decoderHwByName.put(info.name,
                                    info.hardwareAccelerated && !info.softwareOnly);
                        }
                        boolean anyHw = false;
                        for (MediaCodecInfo info : infos) {
                            if (info.hardwareAccelerated && !info.softwareOnly) anyHw = true;
                        }
                        if ("hardware".equals(decoderPref) && anyHw) {
                            infos.removeIf(i -> i.softwareOnly || !i.hardwareAccelerated);
                        }
                        // Hardware first (vendor before generic), adaptive
                        // before non-adaptive; software only as last resort.
                        // The user's explicit Software choice flips this.
                        final boolean softwareFirst = "software".equals(decoderPref);
                        Collections.sort(infos, new Comparator<MediaCodecInfo>() {
                            @Override public int compare(MediaCodecInfo a, MediaCodecInfo b) {
                                int ah = a.hardwareAccelerated && !a.softwareOnly ? 0 : 1;
                                int bh = b.hardwareAccelerated && !b.softwareOnly ? 0 : 1;
                                if (softwareFirst) { ah = 1 - ah; bh = 1 - bh; }
                                if (ah != bh) return ah - bh;
                                if (a.vendor != b.vendor) return a.vendor ? -1 : 1;
                                if (a.adaptive != b.adaptive) return a.adaptive ? -1 : 1;
                                return a.name.compareTo(b.name);
                            }
                        });
                        return infos;
                    }
                });

        trackSelector = new DefaultTrackSelector(ctx);
        DefaultTrackSelector.Parameters.Builder params =
                trackSelector.getParameters().buildUpon()
                        // Embedded subtitles stay off until the user (or a
                        // saved default language) picks one, as before.
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true);
        // Tunneling bypasses the audio sink, so boost gain would
        // not apply; keep it off while a boosted level is stored.
        if (tunneling && VolumeBoost.extra(ctx) == 0) {
            params.setTunnelingEnabled(true);
        }
        trackSelector.setParameters(params.build());

        PerfCore.BufferProfile buf = PerfCore.bufferProfile(network, boost);
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(buf.minBufferMs, buf.maxBufferMs,
                        buf.bufferForPlaybackMs,
                        buf.bufferForPlaybackAfterRebufferMs)
                .setTargetBufferBytes(buf.targetBufferBytes)
                .setPrioritizeTimeOverSizeThresholds(false)
                .setBackBuffer(buf.backBufferMs, true)
                .build();

        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent("VM Player")
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(20000);
        DefaultDataSource.Factory dataSource =
                new DefaultDataSource.Factory(ctx, http);

        exo = new ExoPlayer.Builder(ctx, renderers)
                .setTrackSelector(trackSelector)
                .setLoadControl(loadControl)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(dataSource))
                .setSeekParameters(SeekParameters.CLOSEST_SYNC)
                .setHandleAudioBecomingNoisy(false)
                .build();
        // Audio focus stays with PlayerActivity (one reused request,
        // v2.3 root-cause fix); ExoPlayer must not request its own.
        exo.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(), false);
        exo.setWakeMode(network ? C.WAKE_MODE_NETWORK : C.WAKE_MODE_LOCAL);
        if (surface != null) exo.setVideoSurfaceView(surface);

        exo.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int state) {
                if (released || listener == null) return;
                if (state == Player.STATE_BUFFERING) {
                    listener.onBuffering(true);
                } else if (state == Player.STATE_READY) {
                    listener.onBuffering(false);
                    if (!preparedFired) {
                        preparedFired = true;
                        listener.onPrepared();
                    }
                } else if (state == Player.STATE_ENDED) {
                    listener.onCompletion();
                }
            }

            @Override public void onPlayerError(PlaybackException error) {
                if (released || listener == null) return;
                listener.onError("exoplayer " + error.getErrorCodeName()
                        + " (" + error.errorCode + ")");
            }

            @Override public void onVideoSizeChanged(VideoSize size) {
                int w = size.width, h = size.height;
                if (size.pixelWidthHeightRatio > 0
                        && Math.abs(size.pixelWidthHeightRatio - 1f) > 0.01f) {
                    w = Math.round(w * size.pixelWidthHeightRatio);
                }
                if (size.unappliedRotationDegrees == 90
                        || size.unappliedRotationDegrees == 270) {
                    int t = w; w = h; h = t;
                }
                videoW = w; videoH = h;
                if (listener != null && w > 0 && h > 0) listener.onVideoSize(w, h);
            }

            @Override public void onRenderedFirstFrame() {
                firstFrameRendered = true;
            }

            @Override public void onTracksChanged(Tracks t) {
                rebuildTracks(t);
                if (listener != null) listener.onTracksChanged();
            }

            @Override public void onCues(CueGroup cueGroup) {
                if (listener == null) return;
                StringBuilder sb = new StringBuilder();
                for (Cue cue : cueGroup.cues) {
                    if (cue.text != null && cue.text.length() > 0) {
                        if (sb.length() > 0) sb.append('\n');
                        sb.append(cue.text);
                    }
                }
                listener.onTimedText(sb.toString());
            }
        });
        exo.addAnalyticsListener(new AnalyticsListener() {
            @Override public void onVideoDecoderInitialized(
                    EventTime eventTime, String decoderName,
                    long initializedTimestampMs, long initializationDurationMs) {
                videoDecoderName = decoderName;
            }

            @Override public void onAudioDecoderInitialized(
                    EventTime eventTime, String decoderName,
                    long initializedTimestampMs, long initializationDurationMs) {
                audioDecoderName = decoderName;
            }

            @Override public void onVideoInputFormatChanged(
                    EventTime eventTime, Format format,
                    androidx.media3.exoplayer.DecoderReuseEvaluation reuse) {
                videoFormat = format;
            }

            @Override public void onAudioInputFormatChanged(
                    EventTime eventTime, Format format,
                    androidx.media3.exoplayer.DecoderReuseEvaluation reuse) {
                audioFormat = format;
            }

            @Override public void onDroppedVideoFrames(
                    EventTime eventTime, int count, long elapsedMs) {
                droppedFrames += count;
            }
        });
    }

    /**
     * v4.2.0 adaptive HEVC: profile the chip once per player -
     * cores, RAM tier, hardware HEVC decoder + Main10 support -
     * so weak phones use the optimized software/GPU path and
     * higher chips try hardware first. Never hardcode a device.
     */
    private static void configureHevcPerf(Context ctx, String decoderPref) {
        try {
            long ramMb = 4096;
            android.app.ActivityManager am = (android.app.ActivityManager)
                    ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                android.app.ActivityManager.MemoryInfo mi =
                        new android.app.ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                if (mi.totalMem > 0) ramMb = mi.totalMem / (1024 * 1024);
            }
            HevcPerf.configure(
                    Runtime.getRuntime().availableProcessors(),
                    ramMb, decoderPref);
            HevcPerf.hwHevc = false;
            HevcPerf.hwMain10 = false;
            HevcPerf.hwName = null;
            HevcPerf.hwMaxWidth = 0;
            HevcPerf.hwMaxHeight = 0;
            for (android.media.MediaCodecInfo info
                    : new android.media.MediaCodecList(
                            android.media.MediaCodecList.REGULAR_CODECS)
                            .getCodecInfos()) {
                if (info.isEncoder()) continue;
                boolean hw = android.os.Build.VERSION.SDK_INT >= 29
                        ? info.isHardwareAccelerated()
                        : !PerfCore.looksSoftwareDecoder(info.getName());
                if (!hw) continue;
                boolean hevc = false;
                for (String t : info.getSupportedTypes()) {
                    if ("video/hevc".equalsIgnoreCase(t)) hevc = true;
                }
                if (!hevc) continue;
                android.media.MediaCodecInfo.CodecCapabilities caps =
                        info.getCapabilitiesForType("video/hevc");
                boolean main10 = false;
                if (caps != null && caps.profileLevels != null) {
                    for (android.media.MediaCodecInfo.CodecProfileLevel pl
                            : caps.profileLevels) {
                        if (pl.profile == android.media.MediaCodecInfo
                                .CodecProfileLevel.HEVCProfileMain10) {
                            main10 = true;
                        }
                    }
                }
                int maxW = 0, maxH = 0;
                if (caps != null
                        && caps.getVideoCapabilities() != null) {
                    android.util.Range<Integer> widths = caps
                            .getVideoCapabilities().getSupportedWidths();
                    android.util.Range<Integer> heights = caps
                            .getVideoCapabilities().getSupportedHeights();
                    if (widths != null) maxW = widths.getUpper();
                    if (heights != null) maxH = heights.getUpper();
                }
                // Prefer a Main10-capable decoder as the probe.
                if (!HevcPerf.hwHevc || (main10 && !HevcPerf.hwMain10)) {
                    HevcPerf.hwHevc = true;
                    HevcPerf.hwMain10 = main10;
                    HevcPerf.hwName = info.getName();
                    HevcPerf.hwMaxWidth = maxW;
                    HevcPerf.hwMaxHeight = maxH;
                }
            }
        } catch (Throwable ignored) {
            // Probe failure keeps the software path defaults.
        }
    }

    private void rebuildTracks(Tracks t) {
        tracks.clear();
        int idx = 0;
        for (Tracks.Group group : t.getGroups()) {
            for (int i = 0; i < group.length; i++) {
                Format f = group.getTrackFormat(i);
                Track track = new Track();
                track.index = idx++;
                track.type = group.getType();
                track.language = f.language;
                track.label = f.label;
                track.mime = f.sampleMimeType;
                track.codecs = f.codecs;
                track.bitrate = f.bitrate;
                track.channels = f.channelCount;
                track.sampleRate = f.sampleRate;
                track.selected = group.isTrackSelected(i);
                track.supported = group.isTrackSupported(i);
                track.group = group.getMediaTrackGroup();
                track.indexInGroup = i;
                tracks.add(track);
            }
        }
    }

    public void setListener(Listener l) { listener = l; }

    public boolean hasVideoTrack() {
        for (Track t : tracks) {
            if (t.type == C.TRACK_TYPE_VIDEO) return true;
        }
        return videoFormat != null;
    }

    public void setDataSource(Uri uri) {
        firstFrameRendered = false;
        MediaItem.Builder item = new MediaItem.Builder().setUri(uri);
        String s = uri == null ? "" : uri.toString().toLowerCase(java.util.Locale.US);
        int q = s.indexOf('?');
        String path = q > 0 ? s.substring(0, q) : s;
        if (path.endsWith(".m3u8")) item.setMimeType(MimeTypes.APPLICATION_M3U8);
        else if (path.endsWith(".mpd")) item.setMimeType(MimeTypes.APPLICATION_MPD);
        exo.setMediaItem(item.build());
    }

    public void prepareAsync() { exo.prepare(); }

    public void start() { exo.play(); }
    public void pause() { exo.pause(); }
    // ExoPlayer must be accessed from its application (main) thread;
    // a wrong-thread call throws IllegalStateException. These
    // getters are defensive so no caller can crash the app (the
    // v3.4 video-info crash was getBufferedPosition off-thread).
    public boolean isPlaying() {
        try { return exo.isPlaying(); } catch (Throwable t) { return false; }
    }
    public boolean isPrepared() { return preparedFired; }

    public void seekTo(long posMs) {
        exo.seekTo(Math.max(0, posMs));
    }

    /** Frame-step: exact seek once, then back to fast keyframe seek. */
    public void seekExact(long posMs) {
        exo.setSeekParameters(SeekParameters.EXACT);
        exo.seekTo(Math.max(0, posMs));
        exo.setSeekParameters(SeekParameters.CLOSEST_SYNC);
    }

    public int getCurrentPosition() {
        try {
            long pos = exo.getCurrentPosition();
            return (int) Math.max(0, Math.min(Integer.MAX_VALUE, pos));
        } catch (Throwable t) { return 0; }
    }

    public int getDuration() {
        try {
            long dur = exo.getDuration();
            if (dur == C.TIME_UNSET || dur < 0) return 0;
            return (int) Math.min(Integer.MAX_VALUE, dur);
        } catch (Throwable t) { return 0; }
    }

    public int getBufferedPosition() {
        try {
            long pos = exo.getBufferedPosition();
            return (int) Math.max(0, Math.min(Integer.MAX_VALUE, pos));
        } catch (Throwable t) { return 0; }
    }

    public int getVideoWidth() {
        if (videoW > 0) return videoW;
        return videoFormat != null ? Math.max(0, videoFormat.width) : 0;
    }

    public int getVideoHeight() {
        if (videoH > 0) return videoH;
        return videoFormat != null ? Math.max(0, videoFormat.height) : 0;
    }

    public float getFps() {
        return videoFormat != null ? videoFormat.frameRate : 0f;
    }

    public boolean isHdr() {
        return videoFormat != null && videoFormat.colorInfo != null
                && (videoFormat.colorInfo.colorTransfer == C.COLOR_TRANSFER_ST2084
                || videoFormat.colorInfo.colorTransfer == C.COLOR_TRANSFER_HLG);
    }

    /** True/false once known, null before the decoder initializes. */
    public Boolean videoDecoderIsHardware() {
        if (videoDecoderName == null) return null;
        Boolean hw = decoderHwByName.get(videoDecoderName);
        if (hw != null) return hw;
        return !PerfCore.looksSoftwareDecoder(videoDecoderName);
    }

    /** HEVC diagnostics for Video info / Report a problem. */
    public String hevcDiagnostic() {
        return "decoder=" + videoDecoderName
                + ", firstFrame=" + firstFrameRendered
                + ", " + HevcDecoder.diagnostic();
    }

    public void setSpeed(float speed) { exo.setPlaybackSpeed(speed); }
    public void setVolume(float volume) { exo.setVolume(volume); }

    /** Apply the shared boost level (v3.6.1). Ramped per-sample
     *  inside the processor, so restoring a boosted level or
     *  crossing 100% never blasts suddenly. */
    public void applyVolumeBoost() {
        boostGain.setTargetGain(VolumeBoost.gainLinear(VolumeBoost.extra(ctx)));
    }

    public List<Track> getTracks() { return tracks; }

    public void selectTrack(int index) {
        if (index < 0 || index >= tracks.size()) return;
        Track track = tracks.get(index);
        DefaultTrackSelector.Parameters.Builder builder =
                trackSelector.getParameters().buildUpon();
        if (track.type == C.TRACK_TYPE_TEXT) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false);
        }
        builder.setOverrideForType(
                new TrackSelectionOverride(track.group, track.indexInGroup));
        trackSelector.setParameters(builder.build());
    }

    /**
     * v4.0.2: unsupported audio (AC3/EAC3/DTS with no phone
     * decoder) must never block the video. Pick the first
     * supported audio track; returns false when none is playable
     * (caller then disables audio and the video plays silent
     * with a notice, instead of an error dialog).
     */
    public boolean selectFirstSupportedAudio() {
        for (Track track : tracks) {
            if (track.type == C.TRACK_TYPE_AUDIO && track.supported) {
                if (!track.selected) selectTrack(track.index);
                return true;
            }
        }
        return false;
    }

    public boolean hasSupportedAudio() {
        for (Track track : tracks) {
            if (track.type == C.TRACK_TYPE_AUDIO && track.supported) {
                return true;
            }
        }
        return false;
    }

    /** No playable audio track: silence, video keeps playing. */
    public void disableAudio() {
        DefaultTrackSelector.Parameters.Builder builder =
                trackSelector.getParameters().buildUpon();
        builder.setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true);
        trackSelector.setParameters(builder.build());
    }

    public void deselectTrack(int index) {
        if (index < 0 || index >= tracks.size()) return;
        Track track = tracks.get(index);
        DefaultTrackSelector.Parameters.Builder builder =
                trackSelector.getParameters().buildUpon();
        if (track.type == C.TRACK_TYPE_TEXT) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true);
            builder.clearOverridesOfType(C.TRACK_TYPE_TEXT);
        } else {
            builder.clearOverride(track.group);
        }
        trackSelector.setParameters(builder.build());
    }

    public void setSurfaceView(SurfaceView surface) {
        if (surface != null) exo.setVideoSurfaceView(surface);
    }

    public void clearSurface() { exo.clearVideoSurface(); }

    public void release() {
        if (released) return;
        released = true;
        try { exo.release(); } catch (Exception ignored) {}
    }
}
