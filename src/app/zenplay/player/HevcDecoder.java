package app.zenplay.player;

import androidx.media3.common.Format;
import androidx.media3.decoder.DecoderException;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.decoder.SimpleDecoder;
import androidx.media3.decoder.VideoDecoderOutputBuffer;

import java.nio.ByteBuffer;
import java.util.List;

/**
 * Media3 SimpleDecoder backed by the bundled FFmpeg HEVC
 * software decoder (v4.0). Output frames are packed RGBA in a
 * direct ByteBuffer owned by each output buffer, blitted to the
 * Surface by HevcRenderer. Frame threading inside FFmpeg keeps
 * 1080p HEVC smooth on multi-core phones; late frames are
 * dropped by DecoderVideoRenderer, never queued up into lag.
 */
final class HevcDecoder extends SimpleDecoder<DecoderInputBuffer,
        VideoDecoderOutputBuffer, DecoderException> {

    static final class OutputBuffer extends VideoDecoderOutputBuffer {
        ByteBuffer rgba;
        int rgbaWidth;
        int rgbaHeight;

        OutputBuffer(Owner<VideoDecoderOutputBuffer> owner) {
            super(owner);
        }

        @Override
        public void release() {
            super.release();
        }
    }

    private long handle = 0;
    private final long[] meta = new long[3];
    private boolean eosSent = false;

    HevcDecoder(Format format) throws DecoderException {
        super(new DecoderInputBuffer[8], new VideoDecoderOutputBuffer[6]);
        setInitialInputBufferSize(1024 * 1024);
        if (!HevcNative.ensureLoaded()) {
            throw new DecoderException("HEVC software decoder unavailable");
        }
        byte[] csd = null;
        List<byte[]> init = format.initializationData;
        if (init != null && !init.isEmpty()) {
            int total = 0;
            for (byte[] b : init) total += b.length;
            csd = new byte[total];
            int off = 0;
            for (byte[] b : init) {
                System.arraycopy(b, 0, csd, off, b.length);
                off += b.length;
            }
        }
        int cores = Runtime.getRuntime().availableProcessors();
        int threads = Math.max(2, Math.min(6, cores));
        handle = HevcNative.create(csd, threads);
        if (handle == 0) {
            throw new DecoderException("HEVC software decoder init failed");
        }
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
        return new DecoderException("HEVC decode failed", t);
    }

    @Override
    protected DecoderException decode(DecoderInputBuffer input,
                                      VideoDecoderOutputBuffer output,
                                      boolean reset) {
        try {
            if (reset) {
                HevcNative.flush(handle);
                eosSent = false;
            }
            OutputBuffer out = (OutputBuffer) output;
            if (out.rgba == null) {
                out.rgba = ByteBuffer.allocateDirect(1920 * 1088 * 4);
            }
            ByteBuffer in = null;
            int inLen = 0;
            long ptsUs = input.timeUs;
            if (input.isEndOfStream()) {
                if (eosSent) {
                    out.addFlag(androidx.media3.common.C.BUFFER_FLAG_END_OF_STREAM);
                    return null;
                }
                eosSent = true;
                // Drain one delayed frame if available, else EOS.
                int r = HevcNative.decode(handle, null, 0, ptsUs,
                        out.rgba, out.rgba.capacity(), meta);
                if (r == 1) {
                    fillOutput(out);
                } else {
                    out.addFlag(androidx.media3.common.C.BUFFER_FLAG_END_OF_STREAM);
                }
                return null;
            }
            if (input.data != null) {
                in = input.data.position() == 0
                        ? input.data : input.data.slice();
                inLen = in.remaining();
            }
            int r = HevcNative.decode(handle, in, inLen, ptsUs,
                    out.rgba, out.rgba.capacity(), meta);
            if (r == -2) {
                // Frame bigger than the preallocated buffer (e.g.
                // 1440p): grow once and retry with no input (the
                // frame is held natively until taken).
                long need = meta[0] * meta[1] * 4L;
                if (need > out.rgba.capacity() && need < 64L * 1024 * 1024) {
                    out.rgba = ByteBuffer.allocateDirect((int) need);
                    r = HevcNative.decode(handle, null, 0, ptsUs,
                            out.rgba, out.rgba.capacity(), meta);
                }
            }
            if (r == 1) {
                fillOutput(out);
            } else if (r == 0) {
                out.shouldBeSkipped = true;
            } else {
                return new DecoderException("HEVC decode error " + r);
            }
            return null;
        } catch (Throwable t) {
            return createUnexpectedDecodeException(t);
        }
    }

    private void fillOutput(OutputBuffer out) {
        out.rgbaWidth = (int) meta[0];
        out.rgbaHeight = (int) meta[1];
        out.initForPrivateFrame(out.rgbaWidth, out.rgbaHeight);
        out.timeUs = meta[2];
        out.data = out.rgba;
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
