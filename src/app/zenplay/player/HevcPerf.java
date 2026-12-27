package app.zenplay.player;

/**
 * Adaptive HEVC performance tiers (v4.2.0). The Built-in HEVC
 * path must scale from weak phones (Galaxy A04s class: 8x
 * Cortex-A55, 3-4GB RAM) up to flagships instead of being tuned
 * for one chip: thread count, buffer counts and the software
 * resolution cap grow with cores/RAM, and capable higher-tier
 * devices try the hardware HEVC decoder first (the software
 * renderer only claims HEVC the chip cannot do, or when the
 * user explicitly picks Software).
 *
 * Pure logic + a small static device profile filled in by
 * BuiltInPlayer (which has a Context); desktop-testable.
 */
final class HevcPerf {
    private HevcPerf() {}

    // Device profile (set once per BuiltInPlayer construction).
    static volatile int cores = 4;
    static volatile long ramMb = 4096;
    static volatile boolean hwHevc = false;
    static volatile boolean hwMain10 = false;
    static volatile int hwMaxWidth = 0;
    static volatile int hwMaxHeight = 0;
    static volatile String hwName = null;
    static volatile String decoderPref = "auto";
    static volatile String diagPath = "software";
    static volatile String diagRecovery = "none";

    static void configure(int coresIn, long ramMbIn, String pref) {
        cores = Math.max(1, coresIn);
        ramMb = Math.max(512, ramMbIn);
        decoderPref = pref == null ? "auto" : pref;
    }

    /** Decoder frame threads: leave cores for audio/UI/GPU upload. */
    static int threads(int coresIn, long ramMbIn) {
        int t;
        if (coresIn <= 4) t = 3;
        else if (coresIn <= 6) t = 5;
        else if (coresIn <= 8) t = 6;
        else t = 8;
        if (ramMbIn < 3072) t = Math.min(t, 4);
        // v4.2.2: weak tier renders via CPU RGBA conversion+blit;
        // leave cores for that + audio instead of 6 decode threads
        // contending on 8xA55 (A04s class). v4.2.3 host bench
        // (1920x808 Main10, decode+RGBA): 4 threads 77fps vs
        // 6 threads 70fps, 288 packets -> 288 frames - 4 stays.
        if (ramMbIn < 6144) t = Math.min(t, 4);
        return Math.max(2, t);
    }

    static int threads() { return threads(cores, ramMb); }

    /** Media3 output buffers (decode-ahead depth). */
    static int outputBuffers(long ramMbIn) {
        if (ramMbIn >= 6144) return 12;
        if (ramMbIn >= 4096) return 10;
        return 8;
    }

    static int inputBuffers(long ramMbIn) {
        return ramMbIn >= 4096 ? 24 : 16;
    }

    /**
     * Software HEVC pixel cap by tier: weak phones 1440p,
     * flagships (8GB+) may software-decode 4K HEVC.
     */
    static long maxSoftwarePixels(long ramMbIn, int coresIn) {
        if (ramMbIn >= 8192 && coresIn >= 8) return 3840L * 2160L;
        if (ramMbIn >= 6144) return 2560L * 1600L;
        return 2560L * 1440L;
    }

    /**
     * Hardware-first in Auto only on higher-tier devices whose
     * chip advertises HEVC. Weak phones keep the proven software
     * path: on the A04s class the chip decoder black-screened /
     * prepare-timed-out in earlier versions, so Auto must not
     * gamble the user's movie on it. Explicit Hardware setting
     * always wins (handled by the caller).
     */
    static boolean hardwareFirst(long ramMbIn, boolean hw, boolean main10,
                                 boolean needsMain10) {
        if (!hw) return false;
        if (needsMain10 && !main10) return false;
        return ramMbIn >= 6144;
    }

    static boolean needsMain10(String codecs) {
        if (codecs == null) return false;
        String c = codecs.toLowerCase(java.util.Locale.US);
        return c.contains("hvc1.2") || c.contains("hev1.2");
    }

    /** True when the probed hardware decoder can take this format. */
    static boolean hardwareCanTake(int width, int height, String codecs) {
        if (!hwHevc) return false;
        if (needsMain10(codecs) && !hwMain10) return false;
        if (hwMaxWidth > 0 && width > hwMaxWidth) return false;
        if (hwMaxHeight > 0 && height > hwMaxHeight) return false;
        return true;
    }

    static boolean useHardwareFirst(int width, int height, String codecs) {
        if ("hardware".equals(decoderPref)) return hwHevc;
        if ("software".equals(decoderPref)) return false;
        return hardwareFirst(ramMb, hwHevc, hwMain10, needsMain10(codecs))
                && hardwareCanTake(width, height, codecs);
    }

    /**
     * Watchdog decision: only give up on the software path when
     * rendered fps is truly low sustained. Dropping some frames
     * while rendering at a watchable rate is the VLC behaviour
     * the user asked for, not a failure.
     */
    static boolean shouldSwitchForLowFps(double renderedFps,
                                         long windowMs) {
        return windowMs >= 8000 && renderedFps > 0 && renderedFps < 12.0;
    }

    /**
     * v4.2.2 decisive: GL NV12 rendering stalls forever on the
     * weak tier (SM-A047F device diag: rendered=8, then
     * lastFrameAgeMs=15334, inputs starved at 50 because the
     * blocked eglSwapBuffers never releases the output buffer).
     * Weak/mid phones use the proven RGBA blit path (rendered
     * before, just slower; late-drop keeps it moving). GL only
     * on high/flagship tier, with stall recovery to RGBA.
     */
    static boolean useGlRender(long ramMbIn) {
        return ramMbIn >= 6144;
    }

    static boolean useGlRender() { return useGlRender(ramMb); }

    static String tierLabel() {
        if (ramMb >= 8192) return "flagship";
        if (ramMb >= 6144) return "high";
        if (ramMb >= 4096) return "mid";
        return "low";
    }

    static String diagnostic() {
        return "path=" + diagPath
                + ", recovery=" + diagRecovery
                + ", tier=" + tierLabel()
                + ", cores=" + cores
                + ", ramMb=" + ramMb
                + ", threads=" + threads()
                + ", hwHevc=" + (hwHevc ? hwName : "none")
                + ", hwMain10=" + hwMain10;
    }
}
