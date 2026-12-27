package app.zenplay.player;

/**
 * Pure-Java 4K performance decisions for the Built-in player (v3.3),
 * kept Android-free so they can be unit-tested on a desktop JVM:
 * buffer profiles, 4K-boost trigger, decoder classification and the
 * sustained frame-drop watchdog.
 */
public final class PerfCore {
    private PerfCore() {}

    /** Buffer profile for DefaultLoadControl. */
    public static final class BufferProfile {
        public final int minBufferMs, maxBufferMs;
        public final int bufferForPlaybackMs, bufferForPlaybackAfterRebufferMs;
        public final int targetBufferBytes, backBufferMs;
        BufferProfile(int min, int max, int play, int rebuffer, int bytes, int back) {
            minBufferMs = min; maxBufferMs = max;
            bufferForPlaybackMs = play;
            bufferForPlaybackAfterRebufferMs = rebuffer;
            targetBufferBytes = bytes; backBufferMs = back;
        }
    }

    private static final int MB = 1024 * 1024;

    /**
     * Local files: fast start, modest memory (a 4K file at 80 Mbps is
     * 10 MB/s, so time-based buffering alone could eat hundreds of MB;
     * the byte cap is the real limit). Network: deeper buffer to ride
     * out bitrate spikes, still byte-capped for low-RAM phones.
     */
    public static BufferProfile bufferProfile(boolean network, boolean boost) {
        if (network) {
            return boost
                    ? new BufferProfile(30000, 90000, 1500, 4000, 128 * MB, 15000)
                    : new BufferProfile(20000, 60000, 1200, 3000, 96 * MB, 10000);
        }
        return boost
                ? new BufferProfile(15000, 45000, 800, 2000, 96 * MB, 15000)
                : new BufferProfile(10000, 30000, 700, 1500, 64 * MB, 10000);
    }

    /** True for 1440p-and-up or very high bitrate video. */
    public static boolean isHighRes(int width, int height, int bitrateBps) {
        return width >= 2560 || height >= 1440 || bitrateBps >= 25_000_000;
    }

    /** 4K boost: setting auto/on/off against the actual video. */
    public static boolean boostActive(String mode, int width, int height,
                                      int bitrateBps) {
        if ("on".equals(mode)) return true;
        if ("off".equals(mode)) return false;
        return isHighRes(width, height, bitrateBps); // auto (default)
    }

    /**
     * Classify a decoder by name when the platform flag is unknown.
     * Android software decoders are c2.android.* / OMX.google.*;
     * vendor hardware decoders are c2.qti.*, OMX.MTK.*, OMX.Exynos.*,
     * c2.exynos.*, OMX.hisi.* etc.
     */
    public static boolean looksSoftwareDecoder(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(java.util.Locale.US);
        return n.startsWith("c2.android.") || n.startsWith("omx.google.")
                || n.contains(".android.") && n.contains("sw")
                || n.endsWith(".sw") || n.contains("software");
    }

    /**
     * Sustained heavy frame dropping: more than 30% of the frames
     * expected in the window were dropped, with an absolute floor so
     * a brief seek/rotation hiccup never triggers an engine switch.
     */
    public static boolean heavyDropping(long droppedInWindow, long windowMs,
                                        float fps) {
        if (windowMs < 8000 || droppedInWindow < 90) return false;
        float rate = fps > 1f ? fps : 30f;
        double expected = rate * (windowMs / 1000.0);
        return droppedInWindow > expected * 0.30;
    }

    /** Refresh rate that divides evenly for a video frame rate. */
    public static boolean refreshMatches(float fps, float refresh) {
        if (fps <= 0 || refresh <= 0) return false;
        double ratio = refresh / fps;
        double rounded = Math.round(ratio);
        return rounded >= 1 && Math.abs(ratio - rounded) < 0.02;
    }
}
