package app.zenplay.player;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.audiofx.LoudnessEnhancer;
import android.os.Handler;
import android.os.Looper;

/**
 * Volume boost (v3.6, strengthened v3.6.1): volume goes 0-200%
 * like MX/VLC. The system stream volume covers 0-100%; above that
 * a software gain adds up to +12 dB at 200% (150% = +6 dB), the
 * MX-style perceived doubling. v3.6 used only +6.02 dB through a
 * session LoudnessEnhancer plus a DynamicsProcessing limiter
 * (ratio 20, -1 dB threshold); on the user's Samsung the effect
 * was inaudible at 200% -- session effects can be ignored or
 * attenuated by the device, and the limiter squashed what gain
 * remained. v3.6.1 therefore applies Built-in gain inside the
 * Media3 audio sink (BoostGainProcessor, cannot be ignored),
 * drops the limiter, and doubles the gain curve.
 *
 * One shared state for both video engines and music, kept in the
 * settings preferences so an engine switch, PiP, background audio
 * or an app restart keeps the same level:
 *   volBoostMax   "200" (default) / "150" / "100" (boost off)
 *   volBoostExtra 0..100, the part above 100%
 *   volBoostWarned distortion note shown once
 *
 * Built-in (ExoPlayer) applies gain in its own audio-sink
 * processor with soft clipping. Music (MediaPlayer) uses a
 * LoudnessEnhancer on its audio session at the same stronger
 * curve, no limiter. Power (libVLC) takes setVolume(100..200)
 * directly (VLC's own ceiling) and re-applies after Playing so a
 * system-volume sync cannot silently reset it.
 */
public final class VolumeBoost {
    private VolumeBoost() {}

    // ---------- Pure math (desktop-tested) ----------

    public static int clampPercent(int percent, int maxPercent) {
        int max = Math.max(100, Math.min(200, maxPercent));
        return Math.max(0, Math.min(max, percent));
    }

    /** Extra gain above 100%, 0..100. */
    public static int extraFor(int percent) {
        return Math.max(0, Math.min(100, percent - 100));
    }

    /** System stream index for a percent at or below 100. */
    public static int systemIndexFor(int percent, int maxSteps) {
        int steps = Math.max(1, maxSteps);
        int p = Math.max(0, Math.min(100, percent));
        return Math.round(p / 100f * steps);
    }

    /** Displayed percent from system index + stored extra. If the
     *  system volume was lowered outside the app, extra no longer
     *  applies (the caller clears it). */
    public static int percentFrom(int systemIndex, int maxSteps, int extra) {
        int steps = Math.max(1, maxSteps);
        if (systemIndex >= steps) return 100 + Math.max(0, Math.min(100, extra));
        return Math.round(systemIndex / (float) steps * 100f);
    }

    /** One hardware-key / gesture step, same size below and above
     *  100% so 200% takes the same number of presses again. */
    public static float stepPercent(int maxSteps) {
        return 100f / Math.max(1, maxSteps);
    }

    public static int nextPercent(int current, int deltaSteps,
                                  int maxSteps, int maxPercent) {
        float target = current + deltaSteps * stepPercent(maxSteps);
        return clampPercent(Math.round(target), maxPercent);
    }

    /** Gain in dB for an extra percent (v3.6.1 stronger curve):
     *  125% = +3 dB, 150% = +6 dB, 175% = +9 dB, 200% = +12 dB. */
    public static double gainDb(int extraPercent) {
        int extra = Math.max(0, Math.min(100, extraPercent));
        return extra * 12.0 / 100.0;
    }

    /** Linear amplitude multiplier: 150% = x2.0, 200% = x3.98. */
    public static float gainLinear(int extraPercent) {
        return (float) Math.pow(10.0, gainDb(extraPercent) / 20.0);
    }

    /** LoudnessEnhancer gain in millibels (music route). */
    public static int gainMillibels(int extraPercent) {
        return (int) Math.round(gainDb(extraPercent) * 100.0);
    }

    /** Soft clipping for boosted samples: linear to 0.8, then a
     *  smooth knee approaching 1.0, so loud parts saturate gently
     *  instead of hard-clipping. Only used when gain > 1. */
    public static float softClip(float x) {
        float a = Math.abs(x);
        if (a <= 0.8f) return x;
        float y = 0.8f + 0.2f * (float) Math.tanh((a - 0.8f) / 0.2f);
        return x < 0 ? -y : y;
    }

    // ---------- Shared state ----------

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    /** Configured cap: 200 default, 150, or 100 = boost off. */
    public static int maxPercent(Context c) {
        try {
            int v = Integer.parseInt(prefs(c).getString("volBoostMax", "200"));
            return Math.max(100, Math.min(200, v));
        } catch (Exception e) {
            return 200;
        }
    }

    public static int extra(Context c) {
        int e = prefs(c).getInt("volBoostExtra", 0);
        int cap = extraFor(maxPercent(c));
        return Math.max(0, Math.min(cap, e));
    }

    /** Current displayed percent 0..200. Reconciles external system
     *  volume changes: lowering below max clears the extra gain. */
    public static int currentPercent(Context c) {
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return 100;
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        int extra = extra(c);
        if (cur < max && extra > 0) {
            extra = 0;
            prefs(c).edit().putInt("volBoostExtra", 0).apply();
        }
        return percentFrom(cur, max, extra);
    }

    /**
     * Set an absolute percent: system volume up to 100%, software
     * extra above it. Returns the percent actually applied.
     */
    public static int setPercent(Context c, int percent) {
        int target = clampPercent(percent, maxPercent(c));
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        int max = am != null ? am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) : 15;
        int extra = extraFor(target);
        if (am != null) {
            try {
                am.setStreamVolume(AudioManager.STREAM_MUSIC,
                        systemIndexFor(target, max), 0);
            } catch (Exception ignored) {}
        }
        prefs(c).edit().putInt("volBoostExtra", extra).apply();
        int cur = am != null ? am.getStreamVolume(AudioManager.STREAM_MUSIC) : max;
        return percentFrom(cur, max, extra);
    }

    /** One key/gesture step up (+1) or down (-1). */
    public static int adjust(Context c, int deltaSteps) {
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        int max = am != null ? am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) : 15;
        int target = nextPercent(currentPercent(c), deltaSteps, max, maxPercent(c));
        return setPercent(c, target);
    }

    /** Cap the level after the user lowers/off the boost setting:
     *  extra gain shrinks gracefully, system volume untouched. */
    public static void enforceCap(Context c) {
        int cap = extraFor(maxPercent(c));
        if (prefs(c).getInt("volBoostExtra", 0) > cap) {
            prefs(c).edit().putInt("volBoostExtra", cap).apply();
        }
    }

    /** True the first time the user goes past 100% (then never). */
    public static boolean consumeWarning(Context c, int percent) {
        if (percent <= 100) return false;
        SharedPreferences p = prefs(c);
        if (p.getBoolean("volBoostWarned", false)) return false;
        p.edit().putBoolean("volBoostWarned", true).apply();
        return true;
    }

    // ---------- Audio-session effect (Built-in + music) ----------

    /**
     * LoudnessEnhancer gain on one audio session (music route;
     * Built-in uses BoostGainProcessor instead). No limiter since
     * v3.6.1 -- the v3.6 limiter cancelled the boost. Gain ramps
     * over ~300ms so crossing 100% never blasts suddenly.
     */
    public static final class Effect {
        private LoudnessEnhancer enhancer;
        private int sessionId = 0;
        private int currentMb = 0;
        private final Handler handler = new Handler(Looper.getMainLooper());
        private Runnable ramp;

        public void attach(int audioSessionId) {
            if (audioSessionId == 0 || audioSessionId == sessionId) return;
            release();
            sessionId = audioSessionId;
            try {
                enhancer = new LoudnessEnhancer(audioSessionId);
                enhancer.setTargetGain(currentMb);
                enhancer.setEnabled(currentMb > 0);
            } catch (Throwable t) {
                enhancer = null;
            }
        }

        /** Apply an extra percent (0..100), ramped. */
        public void setExtra(int extraPercent) {
            final int targetMb = gainMillibels(extraPercent);
            if (ramp != null) handler.removeCallbacks(ramp);
            if (enhancer == null) { currentMb = targetMb; return; }
            final int fromMb = currentMb;
            if (fromMb == targetMb) { applyMb(targetMb); return; }
            final long start = System.currentTimeMillis();
            ramp = new Runnable() {
                @Override public void run() {
                    float f = Math.min(1f,
                            (System.currentTimeMillis() - start) / 300f);
                    int mb = Math.round(fromMb + (targetMb - fromMb) * f);
                    applyMb(mb);
                    if (f < 1f) handler.postDelayed(this, 30);
                }
            };
            handler.post(ramp);
        }

        private void applyMb(int mb) {
            currentMb = mb;
            try {
                if (enhancer != null) {
                    enhancer.setTargetGain(mb);
                    enhancer.setEnabled(mb > 0);
                }
            } catch (Throwable ignored) {}
        }

        public void release() {
            if (ramp != null) handler.removeCallbacks(ramp);
            ramp = null;
            try { if (enhancer != null) enhancer.release(); } catch (Throwable ignored) {}
            enhancer = null;
            sessionId = 0;
        }
    }
}
