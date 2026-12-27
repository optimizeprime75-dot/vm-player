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
 * Built-in HEVC software renderer (v4.0). Claims HEVC up to
 * 1440p so it plays inside the Built-in engine on phones whose
 * chip cannot decode it; larger HEVC stays with the hardware
 * decoder / Power fallback, where software decoding would lag.
 * Placed before the MediaCodec renderer for HEVC only; every
 * other codec keeps the hardware-first path untouched.
 */
final class HevcRenderer extends DecoderVideoRenderer {
    static final String NAME = "VMHevcSoftwareDecoder";
    private static final long MAX_PIXELS = 2560L * 1440L;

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
        if (!HevcNative.isAvailable()) {
            return RendererCapabilities.create(
                    C.FORMAT_UNSUPPORTED_SUBTYPE);
        }
        long pixels = (long) Math.max(0, format.width)
                * Math.max(0, format.height);
        if (pixels > MAX_PIXELS) {
            return RendererCapabilities.create(
                    C.FORMAT_EXCEEDS_CAPABILITIES);
        }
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
        return new HevcDecoder(format);
    }

    @Override
    protected void renderOutputBufferToSurface(
            VideoDecoderOutputBuffer outputBuffer, Surface surface)
            throws DecoderException {
        HevcDecoder.OutputBuffer out = (HevcDecoder.OutputBuffer) outputBuffer;
        if (out.rgba == null || surface == null || !surface.isValid()) {
            return;
        }
        HevcNative.blit(out.rgba, out.rgbaWidth, out.rgbaHeight, surface);
    }

    @Override
    protected void setDecoderOutputMode(int mode) {
        // Frames are always RGBA in the output buffer; no mode switch.
    }
}
