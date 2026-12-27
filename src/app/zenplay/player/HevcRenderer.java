package app.zenplay.player;

import android.os.Handler;
import android.view.Surface;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.decoder.CryptoConfig;
import androidx.media3.decoder.Decoder;
import androidx.media3.decoder.DecoderException;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.decoder.VideoDecoderOutputBuffer;
import androidx.media3.exoplayer.RendererCapabilities;
import androidx.media3.exoplayer.video.DecoderVideoRenderer;
import androidx.media3.exoplayer.video.VideoRendererEventListener;

/**
 * Built-in HEVC software renderer (v4.0, performance v4.2.0).
 * Claims HEVC up to the tier's software cap so it plays inside
 * the Built-in engine on phones whose chip cannot decode it.
 * On higher-tier devices with a capable hardware HEVC decoder,
 * Auto lets MediaCodec take HEVC first and this renderer only
 * claims what the chip cannot do (see HevcPerf).
 *
 * v4.2.0 rendering: NV12 frames converted to RGB on the GPU
 * (HevcGlRenderer), late frames dropped before conversion,
 * non-reference frames skipped inside the decoder while behind.
 * RGBA CPU blit remains only as a GL-failure fallback.
 */
final class HevcRenderer extends DecoderVideoRenderer {
    static final String NAME = "VMHevcSoftwareDecoder";
    private HevcDecoder decoder;
    private final HevcGlRenderer gl = new HevcGlRenderer();
    // v4.2.2: GL only on high/flagship tier. On weak phones
    // (A04s) eglSwapBuffers stalls forever after ~8 frames,
    // the output buffer never releases, decoder starves and
    // picture freezes while audio plays. Weak tier starts on
    // the proven RGBA blit path directly.
    private boolean glFailed = !HevcPerf.useGlRender();
    // Watchdog (PlayerActivity) requests one internal render-
    // path recovery before giving up to Power/dialog.
    static volatile boolean recoveryRequested = false;
    private boolean recoveryDone = false;
    private int consecutiveBlitFailures = 0;
    private int colorSpace = 1; // BT709 default for HD
    private boolean fullRange = false;
    private int dropStreak = 0;
    private long dropWindowStartMs = 0;
    private long lastRenderOkMs = 0;
    private long skipNonRefSinceMs = 0;

    HevcRenderer(long allowedJoiningTimeMs, Handler handler,
                 VideoRendererEventListener listener,
                 int maxDroppedFramesToNotify) {
        super(allowedJoiningTimeMs, handler, listener,
                maxDroppedFramesToNotify);
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public int supportsFormat(Format format) {
        if (!MimeTypes.VIDEO_H265.equals(format.sampleMimeType)) {
            return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_TYPE);
        }
        if (format.cryptoType != C.CRYPTO_TYPE_NONE) {
            return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_DRM);
        }
        // Higher-tier chip can decode this HEVC: let the
        // MediaCodec renderer (next in list) take it hardware-
        // first. Weak phones keep the software path that is
        // proven on them.
        if (HevcPerf.useHardwareFirst(format.width, format.height,
                format.codecs)) {
            HevcPerf.diagPath = "hardware-first (" + HevcPerf.hwName + ")";
            return RendererCapabilities.create(
                    C.FORMAT_UNSUPPORTED_SUBTYPE);
        }
        if (!HevcNative.isAvailable()) {
            return RendererCapabilities.create(
                    C.FORMAT_UNSUPPORTED_SUBTYPE);
        }
        long pixels = (long) Math.max(0, format.width)
                * Math.max(0, format.height);
        if (pixels > HevcPerf.maxSoftwarePixels(HevcPerf.ramMb,
                HevcPerf.cores)) {
            return RendererCapabilities.create(
                    C.FORMAT_EXCEEDS_CAPABILITIES);
        }
        if (!HevcPerf.useGlRender()) glFailed = true;
        HevcPerf.diagPath = glFailed
                ? (HevcPerf.useGlRender()
                        ? "software-RGBA-fallback"
                        : "software-RGBA-weak-tier")
                : "software-GPU-NV12";
        return RendererCapabilities.create(
                C.FORMAT_HANDLED,
                RendererCapabilities.ADAPTIVE_NOT_SEAMLESS,
                RendererCapabilities.TUNNELING_NOT_SUPPORTED,
                RendererCapabilities.HARDWARE_ACCELERATION_NOT_SUPPORTED,
                RendererCapabilities.DECODER_SUPPORT_PRIMARY);
    }

    @Override
    public int supportsMixedMimeTypeAdaptation() {
        return RendererCapabilities.ADAPTIVE_NOT_SUPPORTED;
    }

    @Override
    protected Decoder<DecoderInputBuffer, ? extends VideoDecoderOutputBuffer,
            ? extends DecoderException> createDecoder(
            Format format, CryptoConfig cryptoConfig)
            throws DecoderException {
        if (format.colorInfo != null) {
            int cs = format.colorInfo.colorSpace;
            colorSpace = cs == C.COLOR_SPACE_BT2020 ? 2
                    : cs == C.COLOR_SPACE_BT601 ? 0 : 1;
            fullRange = format.colorInfo.colorRange == C.COLOR_RANGE_FULL;
        } else {
            colorSpace = format.width >= 1280 ? 1 : 0;
            fullRange = false;
        }
        if (!HevcPerf.useGlRender()) glFailed = true;
        recoveryRequested = false;
        recoveryDone = false;
        decoder = new HevcDecoder(format);
        decoder.outputFormat = glFailed
                ? HevcNative.OUT_RGBA : HevcNative.OUT_NV12;
        return decoder;
    }

    @Override
    protected boolean shouldDropOutputBuffer(long earlyUs,
                                             long elapsedRealtimeUs) {
        boolean drop = super.shouldDropOutputBuffer(earlyUs,
                elapsedRealtimeUs);
        // v4.2.1: never drop EVERYTHING. If decode runs slower
        // than realtime every frame is "late" and Media3 would
        // drop them all - frozen picture, audio playing. If no
        // frame has rendered for 600ms, render this latest one
        // however late it is; a moving picture at low fps beats
        // a stuck one.
        if (drop && lastRenderOkMs > 0
                && System.currentTimeMillis() - lastRenderOkMs > 600) {
            return false;
        }
        if (drop) noteDropped();
        return drop;
    }

    @Override
    protected void dropOutputBuffer(VideoDecoderOutputBuffer buffer) {
        noteDropped();
        super.dropOutputBuffer(buffer);
    }

    @Override
    protected void skipOutputBuffer(VideoDecoderOutputBuffer buffer) {
        noteDropped();
        super.skipOutputBuffer(buffer);
    }

    /**
     * Behind schedule: tell the decoder to drop everything
     * already passed before converting it, and skip
     * non-reference frames until rendering is smooth again.
     */
    private void noteDropped() {
        HevcDecoder.diagLateDropped++;
        long now = System.currentTimeMillis();
        if (dropWindowStartMs == 0 || now - dropWindowStartMs > 2000) {
            dropWindowStartMs = now;
            dropStreak = 0;
        }
        if (++dropStreak >= 3 && decoder != null) {
            decoder.setSkipNonRef(true);
            skipNonRefSinceMs = now;
        }
    }

    @Override
    protected void onPositionReset(long positionUs, boolean joining)
            throws androidx.media3.exoplayer.ExoPlaybackException {
        HevcDecoder.dropBeforePtsUs = 0;
        dropStreak = 0;
        if (decoder != null) decoder.setSkipNonRef(false);
        super.onPositionReset(positionUs, joining);
    }

    @Override
    protected void renderOutputBufferToSurface(
            VideoDecoderOutputBuffer outputBuffer, Surface surface)
            throws DecoderException {
        HevcDecoder.OutputBuffer out =
                (HevcDecoder.OutputBuffer) outputBuffer;
        if (out.frameBuf == null || surface == null
                || !surface.isValid()) {
            return; // transient surface swap; next frame renders
        }
        // v4.2.2 internal recovery: watchdog saw a rendered
        // stall >2.5s. Switch GL->RGBA once, in place, position
        // untouched; only if that also stalls does the watchdog
        // escalate to Power (Auto) / dialog (explicit Built-in).
        if (recoveryRequested && !recoveryDone) {
            recoveryRequested = false;
            recoveryDone = true;
            if (!glFailed) {
                glFailed = true;
                gl.release();
                if (decoder != null) {
                    decoder.outputFormat = HevcNative.OUT_RGBA;
                    decoder.setSkipNonRef(false);
                }
                HevcPerf.diagPath = "software-RGBA-recovery";
                HevcPerf.diagRecovery = "GL->RGBA stall watchdog";
                return; // drop this NV12 frame; next are RGBA
            }
            HevcPerf.diagRecovery = "already-RGBA stall watchdog";
            if (decoder != null) decoder.setSkipNonRef(false);
        }
        boolean ok;
        if (!glFailed
                && out.frameFormat == HevcNative.OUT_NV12) {
            long glStartMs = System.currentTimeMillis();
            ok = gl.render(out.frameBuf, out.frameWidth,
                    out.frameHeight, surface, out.timeUs,
                    colorSpace, fullRange);
            long glMs = System.currentTimeMillis() - glStartMs;
            if (ok && glMs > 1500) {
                // Swap nearly stalled: do not gamble the next
                // frame on GL again - recover to RGBA now.
                glFailed = true;
                gl.release();
                if (decoder != null) {
                    decoder.outputFormat = HevcNative.OUT_RGBA;
                    decoder.setSkipNonRef(false);
                }
                HevcPerf.diagPath = "software-RGBA-recovery";
                HevcPerf.diagRecovery =
                        "GL->RGBA slow swap " + glMs + "ms";
            }
            if (!ok) {
                // GL unavailable on this device: future frames
                // come out as RGBA for the CPU blit fallback.
                glFailed = true;
                HevcPerf.diagPath = "software-RGBA-fallback (GL: "
                        + gl.lastError + ")";
                HevcPerf.diagRecovery = "GL->RGBA error";
                if (decoder != null) {
                    decoder.outputFormat = HevcNative.OUT_RGBA;
                }
                return; // drop this NV12 frame quietly
            }
        } else {
            ok = HevcNative.blit(out.frameBuf, out.frameWidth,
                    out.frameHeight, surface);
        }
        if (ok) {
            HevcDecoder.noteRendered();
            consecutiveBlitFailures = 0;
            // Everything up to this frame is now in the past:
            // queued older frames drop before conversion.
            HevcDecoder.dropBeforePtsUs = out.timeUs + 1;
            long now = System.currentTimeMillis();
            if (lastRenderOkMs == 0) lastRenderOkMs = now;
            // Smooth for a while: stop skipping non-ref frames.
            // v4.2.1: also cap skip at 3s - left on, only
            // reference frames render and picture looks stuck.
            if (decoder != null && HevcDecoder.diagSkipNonRef
                    && (now - dropWindowStartMs > 5000
                        || now - skipNonRefSinceMs > 3000)) {
                decoder.setSkipNonRef(false);
                dropStreak = 0;
            }
            lastRenderOkMs = now;
        } else {
            HevcDecoder.diagBlitFailures++;
            if (++consecutiveBlitFailures >= 30) {
                HevcDecoder.diagLastError =
                        "surface blit failed x" + consecutiveBlitFailures;
                throw new DecoderException(
                        "HEVC surface blit failed repeatedly");
            }
        }
    }

    @Override
    protected void onDisabled() {
        gl.release();
        super.onDisabled();
    }

    @Override
    protected void setDecoderOutputMode(int mode) {
        if (decoder != null) decoder.setOutputMode(mode);
    }
}
