package app.zenplay.player;

import android.view.Surface;

import java.nio.ByteBuffer;

/**
 * JNI bridge to the bundled FFmpeg HEVC software decoder
 * (libvmhevc.so, built from FFmpeg 6.1.2, LGPL-2.1-or-later,
 * HEVC decoder only). This is VM Player's own Built-in HEVC
 * decoder (v4.0): phones whose chip cannot decode HEVC (or
 * 10-bit HEVC in MKV) still play it inside the Built-in engine
 * instead of being pushed to the Power engine.
 */
final class HevcNative {
    private static boolean loaded = false;
    private static boolean loadFailed = false;

    private HevcNative() {}

    static synchronized boolean ensureLoaded() {
        if (loaded) return true;
        if (loadFailed) return false;
        try {
            System.loadLibrary("vmhevc");
            loaded = true;
        } catch (Throwable t) {
            loadFailed = true;
        }
        return loaded;
    }

    static boolean isAvailable() {
        return ensureLoaded();
    }

    /** Create a decoder. csd = VPS/SPS/PPS Annex B bytes, may be null. */
    static native long create(byte[] csd, int threads);

    static native void destroy(long handle);

    /** Flush all buffered frames (seek). */
    static native void flush(long handle);

    /**
     * Feed one Annex B access unit and try to take one decoded
     * frame out as packed RGBA into outRgba (direct buffer).
     * meta[0]=width, meta[1]=height, meta[2..3]=ptsUs (long split
     * is avoided: meta is long[3]: width, height, ptsUs).
     * Returns 1 = frame written, 0 = need more input,
     * -1 = decode error, -2 = output buffer too small.
     * in may be null/empty to drain after EOS.
     */
    static native int decode(long handle, ByteBuffer in, int inLen,
                             long ptsUs, ByteBuffer outRgba,
                             int outCapacity, long[] meta);

    /** Blit packed RGBA to a Surface. Returns false if surface gone. */
    static native boolean blit(ByteBuffer rgba, int width, int height,
                               Surface surface);
}
