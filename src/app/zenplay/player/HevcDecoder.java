package app.zenplay.player;

import androidx.media3.common.Format;
import androidx.media3.decoder.DecoderException;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.decoder.SimpleDecoder;
import androidx.media3.decoder.VideoDecoderOutputBuffer;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.List;

/**
 * Media3 SimpleDecoder backed by the bundled FFmpeg HEVC
 * software decoder (v4.0). v4.2.0: output frames are NV12 in a
 * direct ByteBuffer owned by each output buffer, converted to
 * RGB on the GPU by HevcGlRenderer (RGBA blit only as fallback).
 * Adaptive frame threading scales with the chip tier; late
 * frames are dropped before conversion, never queued into lag.
 *
 * v4.0.1 (prepare-timeout fix): the v4.0 path could sit in
 * STATE_BUFFERING forever on the user's phone - no first frame,
 * no error, prepare watchdog fired at 8s and Auto fell back to
 * Power. Hardening here + in native code:
 *  - extradata is normalised to Annex B whether the extractor
 *    handed us Annex-B csd entries or a raw hvcC box;
 *  - samples are normalised to Annex B when they arrive
 *    length-prefixed (MP4-style) instead of start-code style;
 *  - more input/output buffers and fewer frame threads, so
 *    decoder delay can never starve the renderer queue;
 *  - every input/frame/error is counted for Video info and
 *    Report a problem diagnostics.
 */
final class HevcDecoder extends SimpleDecoder<DecoderInputBuffer,
        VideoDecoderOutputBuffer, DecoderException> {

    static final class OutputBuffer extends VideoDecoderOutputBuffer {
        ByteBuffer frameBuf;
        int frameWidth;
        int frameHeight;
        int frameFormat = HevcNative.OUT_NV12;

        OutputBuffer(Owner<VideoDecoderOutputBuffer> owner) {
            super(owner);
        }
    }

    // Diagnostics (read by Video info / crash log). Static so the
    // last decoder's numbers survive an engine switch to Power.
    static volatile long diagInputs = 0;
    static volatile long diagFrames = 0;
    static volatile long diagRendered = 0;
    static volatile long diagBlitFailures = 0;
    static volatile int diagOutputMode = -99;
    static volatile long diagSkipped = 0;
    static volatile long diagErrors = 0;
    static volatile String diagLastError = null;
    static volatile String diagFormat = null;
    static volatile int diagCsdBytes = -1;
    static volatile String diagCsdHead = null;
    static volatile String diagFirstSampleHead = null;
    static volatile long diagLateDropped = 0;
    static volatile String diagCenterPixel = "none";
    // v4.2.5 one-frame-then-stuck diag: native queue depth,
    // async-blit mailbox overwrites, last blit duration and
    // when the current blit started (stuck surface lock shows
    // as a growing blitStuckMs while audio keeps playing).
    static volatile long diagQueueDepth = 0;
    static volatile long diagMailboxDropped = 0;
    static volatile long diagBlitMs = 0;
    static volatile long diagBlitStartMs = 0;
    // Rendered-frame timestamps (ring) for live fps diag +
    // watchdog decisions. Written on playback thread.
    private static final long[] renderTimes = new long[180];
    private static volatile int renderTimeIdx = 0;
    private static volatile long firstRenderAtMs = 0;
    static volatile long diagLastRenderAtMs = 0;

    static void noteRendered() {
        long now = System.currentTimeMillis();
        if (firstRenderAtMs == 0) firstRenderAtMs = now;
        diagLastRenderAtMs = now;
        renderTimes[renderTimeIdx % renderTimes.length] = now;
        renderTimeIdx++;
        diagRendered++;
    }

    /** Rendered fps over the last ~5 seconds (0 = unknown). */
    static double recentRenderedFps() {
        long now = System.currentTimeMillis();
        int count = 0;
        long oldest = now;
        int n = Math.min(renderTimeIdx, renderTimes.length);
        for (int i = 0; i < n; i++) {
            long t = renderTimes[i];
            if (t > 0 && now - t <= 5000) {
                count++;
                if (t < oldest) oldest = t;
            }
        }
        if (count < 2 || now - oldest < 500) return 0;
        return count * 1000.0 / Math.max(1, now - oldest);
    }

    static String diagnostic() {
        return HevcNative.diagnostic()
                + ", format=" + diagFormat
                + ", csdBytes=" + diagCsdBytes
                + ", csdHead=" + diagCsdHead
                + ", sampleHead=" + diagFirstSampleHead
                + ", inputs=" + diagInputs
                + ", frames=" + diagFrames
                + ", rendered=" + diagRendered
                + ", blitFailures=" + diagBlitFailures
                + ", outputMode=" + diagOutputMode
                + ", renderedFps="
                + String.format(java.util.Locale.US, "%.1f",
                        recentRenderedFps())
                + ", lateDropped=" + diagLateDropped
                + ", lastFrameAgeMs=" + (diagLastRenderAtMs > 0
                        ? System.currentTimeMillis() - diagLastRenderAtMs
                        : -1)
                + ", skipNonRef=false" // removed v4.2.3, see below
                + ", " + HevcPerf.diagnostic()
                + ", centerPixel=" + diagCenterPixel
                + ", queueDepth=" + diagQueueDepth
                + ", mailboxDropped=" + diagMailboxDropped
                + ", blitMs=" + diagBlitMs
                + ", blitStuckMs=" + (diagBlitStartMs > 0
                        ? System.currentTimeMillis() - diagBlitStartMs
                        : 0)
                + ", skipped=" + diagSkipped
                + ", errors=" + diagErrors
                + (diagLastError != null
                        ? ", lastError=" + diagLastError : "");
    }

    // DecoderVideoRenderer output modes (Media3 1.4.1):
    // 0 = VideoDecoderOutputBufferRenderer (GL/YUV), 1 = Surface.
    // This app always renders to a SurfaceView, so default to 1;
    // HevcRenderer forwards setDecoderOutputMode() here.
    static final int OUTPUT_MODE_SURFACE = 1;
    private volatile int outputMode = OUTPUT_MODE_SURFACE;
    private long handle = 0;
    private final long[] meta = new long[5];
    // Set by HevcRenderer: NV12/GPU default, RGBA fallback.
    volatile int outputFormat = HevcNative.OUT_NV12;
    // Frames older than this are dropped pre-conversion.
    static volatile long dropBeforePtsUs = 0;
    private boolean eosSent = false;
    private ByteBuffer convertBuf = null;

    HevcDecoder(Format format) throws DecoderException {
        super(new DecoderInputBuffer[HevcPerf.inputBuffers(HevcPerf.ramMb)],
                new VideoDecoderOutputBuffer[
                        HevcPerf.outputBuffers(HevcPerf.ramMb)]);
        // Keyframes at 1080p Main10 can exceed 1MB; size the
        // initial input buffer from the picture (SimpleDecoder
        // still grows on demand, this just avoids realloc churn).
        long px = (long) Math.max(0, format.width)
                * Math.max(0, format.height);
        setInitialInputBufferSize((int) Math.max(1024 * 1024,
                Math.min(4 * 1024 * 1024, px / 2)));
        if (!HevcNative.ensureLoaded()) {
            diagLastError = "native load: " + HevcNative.loadError;
            throw new DecoderException(
                    "HEVC software decoder unavailable: "
                            + HevcNative.loadError);
        }
        byte[] csd = normalizeCsd(format.initializationData);
        diagFormat = format.sampleMimeType + " " + format.width + "x"
                + format.height + " codecs=" + format.codecs;
        diagCsdBytes = csd == null ? 0 : csd.length;
        diagCsdHead = hexHead(csd, 0, csd == null ? 0 : csd.length);
        diagFirstSampleHead = null;
        diagInputs = 0;
        diagFrames = 0;
        diagRendered = 0;
        diagBlitFailures = 0;
        diagOutputMode = outputMode;
        diagSkipped = 0;
        diagErrors = 0;
        diagLastError = null;
        diagLateDropped = 0;
        diagQueueDepth = 0;
        diagMailboxDropped = 0;
        diagBlitMs = 0;
        diagBlitStartMs = 0;
        diagLastRenderAtMs = 0;
        HevcPerf.diagRecovery = "none";
        dropBeforePtsUs = 0;
        renderTimeIdx = 0;
        firstRenderAtMs = 0;
        java.util.Arrays.fill(renderTimes, 0);
        // v4.2.0 adaptive: threads scale with cores/RAM tier
        // (A04s 8xA55 -> 6, flagships -> 8, weak -> 3).
        int threads = HevcPerf.threads();
        handle = HevcNative.create(csd, threads);
        if (handle == 0) {
            diagLastError = "native create returned 0";
            throw new DecoderException("HEVC software decoder init failed");
        }
    }

    static String hexHead(byte[] b, int off, int len) {
        if (b == null || len <= 0) return "none";
        StringBuilder sb = new StringBuilder();
        int n = Math.min(8, len);
        for (int i = 0; i < n; i++) {
            sb.append(String.format("%02x", b[off + i] & 0xFF));
        }
        return sb.toString();
    }

    static String hexHead(ByteBuffer buf, int len) {
        if (buf == null || len <= 0) return "none";
        StringBuilder sb = new StringBuilder();
        int n = Math.min(8, len);
        int base = buf.position();
        for (int i = 0; i < n; i++) {
            sb.append(String.format("%02x", buf.get(base + i) & 0xFF));
        }
        return sb.toString();
    }

    // ---- Annex B normalisation (pure logic, desktop-testable) ----

    static boolean isAnnexB(byte[] b, int off, int len) {
        if (b == null || len < 3 || off < 0 || off + len > b.length) {
            return false;
        }
        if (b[off] == 0 && b[off + 1] == 0 && b[off + 2] == 1) return true;
        return len >= 4 && b[off] == 0 && b[off + 1] == 0
                && b[off + 2] == 0 && b[off + 3] == 1;
    }

    /**
     * Extractor csd -> Annex B VPS/SPS/PPS. Media3's Matroska and
     * MP4 extractors already give Annex-B entries; a raw hvcC box
     * (some containers) is converted here. Null when no csd.
     */
    static byte[] normalizeCsd(List<byte[]> init) {
        if (init == null || init.isEmpty()) return null;
        // Single raw hvcC box?
        if (init.size() == 1) {
            byte[] only = init.get(0);
            if (only != null && only.length > 23
                    && !isAnnexB(only, 0, only.length)) {
                byte[] converted = hvcCToAnnexB(only);
                if (converted != null) return converted;
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] b : init) {
            if (b == null || b.length == 0) continue;
            if (!isAnnexB(b, 0, b.length)) {
                out.write(0); out.write(0); out.write(0); out.write(1);
            }
            out.write(b, 0, b.length);
        }
        byte[] r = out.toByteArray();
        return r.length == 0 ? null : r;
    }

    /** hvcC box -> Annex B parameter sets, null when unparsable. */
    static byte[] hvcCToAnnexB(byte[] hvcc) {
        try {
            if (hvcc == null || hvcc.length < 23) return null;
            int numArrays = hvcc[22] & 0xFF;
            int pos = 23;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            for (int a = 0; a < numArrays; a++) {
                if (pos + 3 > hvcc.length) return null;
                pos += 1; // array_completeness + NAL type
                int numNalus = ((hvcc[pos] & 0xFF) << 8)
                        | (hvcc[pos + 1] & 0xFF);
                pos += 2;
                for (int n = 0; n < numNalus; n++) {
                    if (pos + 2 > hvcc.length) return null;
                    int len = ((hvcc[pos] & 0xFF) << 8)
                            | (hvcc[pos + 1] & 0xFF);
                    pos += 2;
                    if (len <= 0 || pos + len > hvcc.length) return null;
                    out.write(0); out.write(0); out.write(0); out.write(1);
                    out.write(hvcc, pos, len);
                    pos += len;
                }
            }
            byte[] r = out.toByteArray();
            return r.length == 0 ? null : r;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * True when the sample is 4-byte length-prefixed NAL units
     * (MP4 style) rather than Annex B start codes. Validates the
     * whole sample walks exactly, so Annex B data (whose first
     * bytes could look like a length) is never misconverted.
     */
    static boolean isLengthPrefixed(ByteBuffer buf, int len) {
        if (buf == null || len < 5) return false;
        int base = buf.position();
        if (buf.get(base) == 0 && buf.get(base + 1) == 0
                && (buf.get(base + 2) == 1
                        || (buf.get(base + 2) == 0
                                && buf.get(base + 3) == 1))) {
            return false; // Annex B
        }
        int pos = 0;
        int units = 0;
        while (pos + 4 <= len) {
            long n = ((buf.get(base + pos) & 0xFFL) << 24)
                    | ((buf.get(base + pos + 1) & 0xFFL) << 16)
                    | ((buf.get(base + pos + 2) & 0xFFL) << 8)
                    | (buf.get(base + pos + 3) & 0xFFL);
            if (n <= 0 || pos + 4 + n > len) return false;
            pos += 4 + (int) n;
            units++;
        }
        return units > 0 && pos == len;
    }

    /** Length-prefixed sample -> Annex B in a reusable direct buffer. */
    private ByteBuffer toAnnexB(ByteBuffer in, int inLen) {
        int need = inLen + 64;
        if (convertBuf == null || convertBuf.capacity() < need) {
            convertBuf = ByteBuffer.allocateDirect(
                    Math.max(need, 1024 * 1024));
        }
        convertBuf.clear();
        int base = in.position();
        int pos = 0;
        while (pos + 4 <= inLen) {
            int n = ((in.get(base + pos) & 0xFF) << 24)
                    | ((in.get(base + pos + 1) & 0xFF) << 16)
                    | ((in.get(base + pos + 2) & 0xFF) << 8)
                    | (in.get(base + pos + 3) & 0xFF);
            pos += 4;
            if (n <= 0 || pos + n > inLen) break;
            convertBuf.put((byte) 0).put((byte) 0)
                    .put((byte) 0).put((byte) 1);
            ByteBuffer slice = in.duplicate();
            slice.position(base + pos);
            slice.limit(base + pos + n);
            convertBuf.put(slice);
            pos += n;
        }
        convertBuf.flip();
        return convertBuf;
    }

    @Override
    public String getName() {
        return HevcRenderer.NAME;
    }

    @Override
    protected DecoderInputBuffer createInputBuffer() {
        return new DecoderInputBuffer(
                DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DIRECT);
    }

    @Override
    protected VideoDecoderOutputBuffer createOutputBuffer() {
        return new OutputBuffer(this::releaseOutputBuffer);
    }

    @Override
    protected DecoderException createUnexpectedDecodeException(Throwable t) {
        diagLastError = String.valueOf(t);
        return new DecoderException("HEVC decode failed", t);
    }

    @Override
    protected DecoderException decode(DecoderInputBuffer input,
                                      VideoDecoderOutputBuffer output,
                                      boolean reset) {
        // v4.2.3: no packet skipping in the decoder, ever.
        // v4.2.2 device diag: inputs=1213, frames=7,
        // skipped=1206 - AVDISCARD_NONREF discarded ~99% of
        // packets and starved the picture (rendered=1).
        // Every packet is decoded; late frames drop only at
        // the render queue (HevcRenderer), latest kept.
        try {
            if (reset) {
                HevcNative.flush(handle);
                eosSent = false;
                dropBeforePtsUs = 0;
            }
            OutputBuffer out = (OutputBuffer) output;
            if (out.frameBuf == null) {
                // RGBA-sized from the start (weak tier): an
                // NV12-sized buffer forced the -2 grow path,
                // whose retry goes through the EOS branch.
                out.frameBuf = ByteBuffer.allocateDirect(
                        1920 * 1088 * 4);
            }
            long ptsUs = input.timeUs;
            if (input.isEndOfStream()) {
                if (eosSent) {
                    out.addFlag(androidx.media3.common.C.BUFFER_FLAG_END_OF_STREAM);
                    return null;
                }
                eosSent = true;
                int r = HevcNative.decode(handle, null, 0, ptsUs,
                        out.frameBuf, out.frameBuf.capacity(), meta,
                        outputFormat, 0);
                if (r == 1) {
                    fillOutput(out);
                } else {
                    out.addFlag(androidx.media3.common.C.BUFFER_FLAG_END_OF_STREAM);
                }
                return null;
            }
            ByteBuffer in = null;
            int inLen = 0;
            if (input.data != null) {
                in = input.data;
                inLen = in.remaining();
                if (inLen > 0 && isLengthPrefixed(in, inLen)) {
                    in = toAnnexB(in, inLen);
                    inLen = in.remaining();
                } else if (in.position() != 0) {
                    in = in.slice();
                    inLen = in.remaining();
                }
            }
            if (diagFirstSampleHead == null && in != null && inLen > 0) {
                diagFirstSampleHead = hexHead(in, inLen);
            }
            diagInputs++;
            int r = HevcNative.decode(handle, in, inLen, ptsUs,
                    out.frameBuf, out.frameBuf.capacity(), meta,
                    outputFormat, dropBeforePtsUs);
            diagLateDropped = meta[3];
            diagQueueDepth = meta[4];
            if (r == -2) {
                long need = meta[0] * meta[1]
                        * (outputFormat == HevcNative.OUT_RGBA ? 4L : 3L)
                        / (outputFormat == HevcNative.OUT_RGBA ? 1L : 2L);
                if (need > out.frameBuf.capacity()
                        && need < 64L * 1024 * 1024) {
                    out.frameBuf = ByteBuffer.allocateDirect((int) need);
                    r = HevcNative.decode(handle, null, 0, ptsUs,
                            out.frameBuf, out.frameBuf.capacity(), meta,
                            outputFormat, 0);
                    diagLateDropped = meta[3];
            diagQueueDepth = meta[4];
                }
            }
            if (r == 1) {
                diagFrames++;
                fillOutput(out);
            } else if (r == 0) {
                diagSkipped++;
                // Fail fast instead of skipping forever: a healthy
                // stream produces its first frame within ~8
                // packets (frame-threading delay). 48 inputs with
                // zero frames means csd/sample format mismatch or
                // missing parameter sets (host-harness proven) -
                // surface an error so Auto switches to Power in
                // well under the prepare watchdog.
                if (diagFrames == 0 && diagInputs >= 48) {
                    diagLastError = "no frames after " + diagInputs
                            + " inputs, csdHead=" + diagCsdHead
                            + ", sampleHead=" + diagFirstSampleHead;
                    return new DecoderException(
                            "HEVC decoder produced no frames: "
                                    + diagLastError);
                }
                out.shouldBeSkipped = true;
            } else {
                diagErrors++;
                diagLastError = "native decode returned " + r
                        + " after " + diagInputs + " inputs";
                return new DecoderException("HEVC decode error " + r);
            }
            return null;
        } catch (Throwable t) {
            diagErrors++;
            return createUnexpectedDecodeException(t);
        }
    }

    void setOutputMode(int mode) {
        // Only Surface output is supported (RGBA blit); a GL/YUV
        // renderer output (mode 0) would need yuvPlanes, which
        // this decoder does not produce. Keep surface mode so
        // frames are never silently dropped for a mode mismatch.
        outputMode = OUTPUT_MODE_SURFACE;
        diagOutputMode = outputMode;
    }

    private void fillOutput(OutputBuffer out) {
        out.frameWidth = (int) meta[0];
        out.frameHeight = (int) meta[1];
        out.frameFormat = outputFormat;
        // ROOT CAUSE of v4.0/v4.0.1 "decodes but never renders"
        // (device diag: inputs=99, frames=92, firstFrame=false):
        // initForPrivateFrame() sets ONLY width/height - it does
        // not set VideoDecoderOutputBuffer.mode. Mode stayed at
        // its default 0 (GL/YUV renderer output), while the app
        // renders to a Surface (output mode 1), so
        // DecoderVideoRenderer.renderOutputBuffer() took the
        // dropOutputBuffer() branch for every single frame.
        // init(timeUs, mode, supplemental) is what sets mode.
        out.init(meta[2], outputMode, null);
        out.initForPrivateFrame(out.frameWidth, out.frameHeight);
        out.data = out.frameBuf;
    }

    @Override
    public void release() {
        super.release();
        if (handle != 0) {
            HevcNative.destroy(handle);
            handle = 0;
        }
    }
}
