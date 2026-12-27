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
 * (HevcGlRenderer), late frames dropped at the render queue.
 * v4.2.3: NO skipping inside the decoder - device diag
 * inputs=1213/frames=7/skipped=1206 proved AVDISCARD_NONREF
 * starves it. Weak tier renders RGBA blit (v4.2.2).
 * v4.2.5: RGBA blit is ASYNC through a latest-frame mailbox
 * thread. ANativeWindow_lock can block indefinitely when the
 * surface buffer queue stops being consumed (one frame shown,
 * then freeze while audio plays); on the playback thread that
 * also stalls audio rendering and output-buffer release. Now
 * the playback thread copies the frame into the mailbox and
 * returns immediately (output buffer released at once), the
 * blit thread posts latest-wins, and a stuck surface lock can
 * only stall that thread - watchdog diag shows blitStuckMs
 * and Auto still escalates to Power.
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
    private volatile long lastRenderOkMs = 0;

    // v4.2.5 async blit mailbox (RGBA path only). Double
    // buffered: playback thread fills mailboxBuf, blit thread
    // posts blitBuf; they swap on take. Latest frame wins -
    // an overwritten frame is counted, never queued into lag.
    private final Object blitLock = new Object();
    private java.nio.ByteBuffer mailboxBuf = null;
    private java.nio.ByteBuffer blitBuf = null;
    private int mailboxW = 0, mailboxH = 0;
    private long mailboxTimeUs = 0;
    private Surface mailboxSurface = null;
    private boolean mailboxFull = false;
    private volatile boolean blitThreadRun = false;
    private Thread blitThread = null;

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
        synchronized (blitLock) {
            mailboxFull = false;
            mailboxSurface = null;
            blitThreadRun = true;
        }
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
     * v4.2.3: late-frame drop happens ONLY here at the render
     * queue (Media3 shouldDropOutputBuffer + native queue
     * dropBeforePtsUs, which always keeps the latest frame).
     * The decoder itself never skips packets: v4.2.2 diag
     * inputs=1213, frames=7, skipped=1206 was skip-nonref
     * starvation, not a slow decoder.
     */
    private void noteDropped() {
        HevcDecoder.diagLateDropped++;
    }

    @Override
    protected void onPositionReset(long positionUs, boolean joining)
            throws androidx.media3.exoplayer.ExoPlaybackException {
        HevcDecoder.dropBeforePtsUs = 0;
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
                }
                HevcPerf.diagPath = "software-RGBA-recovery";
                HevcPerf.diagRecovery = "GL->RGBA stall watchdog";
                return; // drop this NV12 frame; next are RGBA
            }
            HevcPerf.diagRecovery = "already-RGBA stall watchdog";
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
            // v4.2.4 black-screen diag: sample centre pixel.
            try {
                int ci = ((out.frameHeight / 2) * out.frameWidth
                        + out.frameWidth / 2) * 4;
                HevcDecoder.diagCenterPixel = String.format(
                        java.util.Locale.US, "%02x%02x%02x%02x",
                        out.frameBuf.get(ci) & 0xFF,
                        out.frameBuf.get(ci + 1) & 0xFF,
                        out.frameBuf.get(ci + 2) & 0xFF,
                        out.frameBuf.get(ci + 3) & 0xFF);
            } catch (Throwable ignored) { }
            // v4.2.5: hand the frame to the blit mailbox and
            // return at once. The output buffer is released by
            // Media3 right after this call, decode/playback
            // never wait on the surface lock.
            enqueueBlit(out, surface);
            return;
        }
        if (ok) {
            HevcDecoder.noteRendered();
            consecutiveBlitFailures = 0;
            // Everything up to this frame is now in the past:
            // queued older frames drop before conversion.
            HevcDecoder.dropBeforePtsUs = out.timeUs + 1;
            lastRenderOkMs = System.currentTimeMillis();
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
        synchronized (blitLock) {
            blitThreadRun = false;
            mailboxFull = false;
            mailboxSurface = null;
            blitLock.notifyAll();
        }
        if (blitThread != null) blitThread.interrupt();
        gl.release();
        super.onDisabled();
    }

    /** Copy the frame into the mailbox (latest wins), wake blit thread. */
    private void enqueueBlit(HevcDecoder.OutputBuffer out,
                             Surface surface) {
        int bytes = out.frameWidth * out.frameHeight * 4;
        synchronized (blitLock) {
            if (mailboxBuf == null
                    || mailboxBuf.capacity() < bytes) {
                mailboxBuf = java.nio.ByteBuffer.allocateDirect(bytes);
            }
            if (mailboxFull) HevcDecoder.diagMailboxDropped++;
            mailboxBuf.clear();
            java.nio.ByteBuffer src = out.frameBuf.duplicate();
            src.position(0);
            src.limit(Math.min(bytes, src.capacity()));
            mailboxBuf.put(src);
            mailboxBuf.flip();
            mailboxW = out.frameWidth;
            mailboxH = out.frameHeight;
            mailboxTimeUs = out.timeUs;
            mailboxSurface = surface;
            mailboxFull = true;
            if (blitThread == null || !blitThread.isAlive()) {
                blitThreadRun = true;
                blitThread = new Thread(this::blitLoop,
                        "VMHevcBlit");
                blitThread.setDaemon(true);
                blitThread.start();
            }
            blitLock.notifyAll();
        }
    }

    /**
     * Posts mailbox frames to the surface. This thread is the
     * only one that can block in ANativeWindow_lock; if the
     * surface queue stalls it blocks here alone while audio,
     * decode and the watchdog keep running (diag blitStuckMs).
     */
    private void blitLoop() {
        while (true) {
            java.nio.ByteBuffer buf;
            int w, h;
            long timeUs;
            Surface surface;
            synchronized (blitLock) {
                while (blitThreadRun && !mailboxFull) {
                    try {
                        blitLock.wait();
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                if (!blitThreadRun) return;
                // Swap buffers so the mailbox can accept the
                // next frame while this one is being posted.
                java.nio.ByteBuffer tmp = blitBuf;
                blitBuf = mailboxBuf;
                mailboxBuf = tmp;
                buf = blitBuf;
                w = mailboxW;
                h = mailboxH;
                timeUs = mailboxTimeUs;
                surface = mailboxSurface;
                mailboxFull = false;
            }
            if (buf == null || surface == null
                    || !surface.isValid()) {
                continue; // transient surface swap; next frame posts
            }
            long startMs = System.currentTimeMillis();
            HevcDecoder.diagBlitStartMs = startMs;
            boolean ok = HevcNative.blit(buf, w, h, surface);
            HevcDecoder.diagBlitMs =
                    System.currentTimeMillis() - startMs;
            HevcDecoder.diagBlitStartMs = 0;
            if (ok) {
                HevcDecoder.noteRendered();
                consecutiveBlitFailures = 0;
                HevcDecoder.dropBeforePtsUs = timeUs + 1;
                lastRenderOkMs = System.currentTimeMillis();
            } else {
                HevcDecoder.diagBlitFailures++;
                if (++consecutiveBlitFailures >= 30) {
                    HevcDecoder.diagLastError =
                            "surface blit failed x"
                                    + consecutiveBlitFailures;
                    // Rendered counter stops advancing, so the
                    // stuck-picture watchdog escalates (Auto ->
                    // Power, explicit Built-in -> dialog).
                    consecutiveBlitFailures = 0;
                }
            }
        }
    }

    @Override
    protected void setDecoderOutputMode(int mode) {
        if (decoder != null) decoder.setOutputMode(mode);
    }
}
