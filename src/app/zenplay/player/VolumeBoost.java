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
 * processor. Music (MediaPlayer) uses a LoudnessEnhancer on its
 * audio session at the same stronger curve, no limiter. Power
 * (libVLC) takes setVolume(100..200) directly (VLC's own
 * ceiling) and re-applies after Playing so a system-volume sync
 * cannot silently reset it.
 *
 * v4.0 smoothing: 200% was clearly louder but crackled lightly.
 * The old chain multiplied then soft-clipped every sample, so at
 * x3.98 every loud peak was waveshaped flat each cycle (a
 * full-scale sine measured ~34% THD). Now a lookahead-free peak
 * limiter (Limiter below) does the work by turning the gain
 * down smoothly instead of bending the waveform: quiet parts
 * keep the full +6/+12 dB, mid-level parts keep most of it, and
 * only peaks near full scale are held at the ceiling. Soft
 * clipping remains only as a safety net for the first fraction
 * of a millisecond of a sudden transient. The music
 * LoudnessEnhancer keeps the same +12 dB mapping (it has its own
 * internal limiter; lowering it would make music quieter than
 * video at the same percent) but its gain now ramps in small
 * eased steps instead of 1.2 dB jumps, which could zipper.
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

    /**
     * Safety soft clipping for boosted samples (v4.0): linear to
     * 0.88, then a tanh knee approaching 0.99, never full scale.
     * The slope at the knee is exactly 1 (tanh derivative), so
     * there is no kink. The knee sits just under the limiter
     * ceiling (0.92) on purpose: the limiter holds steady peaks
     * there, so this curve only rounds the brief overshoot while
     * the limiter attack catches a transient, instead of bending
     * every loud cycle the way the old 0.8 knee did. Only used
     * when gain > 1.
     */
    public static float softClip(float x) {
        float a = Math.abs(x);
        if (a <= 0.88f) return x;
        float y = 0.88f + 0.11f * (float) Math.tanh((a - 0.88f) / 0.11f);
        return x < 0 ? -y : y;
    }

    /**
     * Lookahead-free peak limiter for the Built-in boost path
     * (v4.0), pure math so it is desktop-tested. One linked gain
     * for all channels of a frame, so the stereo image never
     * wobbles. Per frame:
     *   1. remove a slow DC estimate per channel (6 Hz one-pole;
     *      a DC offset boosted x4 clips one-sided and crackles),
     *   2. apply the user boost gain,
     *   3. peak-detect with instant attack, 5 ms hold and a
     *      90 ms release decay, so the detector follows the
     *      envelope, not the waveform inside a cycle,
     *   4. soft-knee (6 dB) gain reduction toward a 0.92 ceiling
     *      (-0.7 dBFS): reduction starts gradually at a boosted
     *      peak of ~0.65 and is full above ~1.30,
     *   5. smooth the limiter gain itself (0.15 ms attack,
     *      90 ms release) so gain changes never step or follow
     *      the waveform, then the softClip safety net.
     * Quiet material (boosted peak under ~0.65) passes at exactly
     * the user gain: 150% = +6 dB, 200% = +12 dB. Already-loud
     * peaks stay near their original level instead of distorting;
     * that is the honest trade for removing the crackle.
     * Not thread-safe: one instance per audio processor, driven
     * from the audio thread after configure().
     */
    public static final class Limiter {
        private static final float CEILING = 0.92f;
        private static final double KNEE_DB = 6.0;
        // Boosted peak where gain reduction starts (soft knee).
        private static final float KNEE_START =
                (float) (CEILING * Math.pow(10.0, -KNEE_DB / 40.0));

        private int sampleRate = 0;
        private float[] dc = new float[0];
        private float dcAlpha;
        private float attackCoeff;
        private float releaseCoeff;
        private float envDecay;
        private int holdFrames;
        private float env = 0f;
        private float gain = 1f;
        private int holdLeft = 0;

        /** (Re)configure; state survives an unchanged format. */
        public void configure(int sampleRate, int channelCount) {
            int sr = sampleRate > 0 ? sampleRate : 48000;
            int ch = Math.max(1, Math.min(32, channelCount));
            boolean changed = sr != this.sampleRate || ch != dc.length;
            this.sampleRate = sr;
            if (ch != dc.length) dc = new float[ch];
            dcAlpha = 1f - (float) Math.exp(-2.0 * Math.PI * 6.0 / sr);
            attackCoeff = 1f - (float) Math.exp(-1.0 / (0.00015 * sr));
            releaseCoeff = 1f - (float) Math.exp(-1.0 / (0.090 * sr));
            envDecay = (float) Math.exp(-1.0 / (0.090 * sr));
            holdFrames = Math.max(1, Math.round(0.005f * sr));
            if (changed) reset();
        }

        public void reset() {
            env = 0f;
            gain = 1f;
            holdLeft = 0;
            java.util.Arrays.fill(dc, 0f);
        }

        /** Current limiter gain (1 = no reduction); for tests. */
        float currentGain() { return gain; }

        private float updateDc(int channel, float x) {
            float clamped = Math.max(-1f, Math.min(1f, x));
            float estimate = dc[channel]
                    + dcAlpha * (clamped - dc[channel]);
            dc[channel] = estimate;
            return x - estimate;
        }

        /**
         * Passthrough bookkeeping at gain 1: keep the DC estimate
         * converged (so raising the boost never thumps) and let
         * any limiter reduction relax back to unity. The samples
         * themselves are not touched.
         */
        public void observePassthrough(float[] frame, int channels) {
            int ch = Math.min(channels,
                    Math.min(frame.length, dc.length));
            for (int i = 0; i < ch; i++) {
                if (Float.isFinite(frame[i])) updateDc(i, frame[i]);
            }
            env *= envDecay;
            if (gain < 1f) {
                gain += (1f - gain) * releaseCoeff;
                if (gain > 0.9995f) gain = 1f;
            }
        }

        /** Process one frame in place at the given user gain. */
        public void process(float[] frame, int channels,
                            float userGain) {
            int ch = Math.min(channels,
                    Math.min(frame.length, dc.length));
            float peak = 0f;
            for (int i = 0; i < ch; i++) {
                float x = frame[i];
                if (!Float.isFinite(x)) x = 0f; // never poison env
                float v = updateDc(i, x) * userGain;
                frame[i] = v;
                float a = Math.abs(v);
                if (a > peak) peak = a;
            }
            if (peak >= env) {
                env = peak;
                holdLeft = holdFrames;
            } else if (holdLeft > 0) {
                holdLeft--;
            } else {
                env = Math.max(peak, env * envDecay);
            }
            float desired = 1f;
            if (env > KNEE_START) {
                double overDb = 20.0 * Math.log10(env / CEILING);
                double reductionDb = overDb >= KNEE_DB / 2.0
                        ? overDb
                        : (overDb + KNEE_DB / 2.0)
                                * (overDb + KNEE_DB / 2.0)
                                / (2.0 * KNEE_DB);
                desired = (float) Math.pow(10.0, -reductionDb / 20.0);
            }
            float coeff = desired < gain ? attackCoeff : releaseCoeff;
            gain += (desired - gain) * coeff;
            if (Math.abs(desired - gain) < 0.00001f) gain = desired;
            for (int i = 0; i < ch; i++) {
                frame[i] = softClip(frame[i] * gain);
            }
        }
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
     * v3.6.1 -- the v3.6 limiter cancelled the boost, and the
     * enhancer has its own internal limiter. Same +12 dB mapping
     * as video (v4.0 keeps it; see class comment). What changed
     * in v4.0 is the ramp: gain moves in 15 ms eased steps over
     * 200-600 ms (longer for bigger jumps) instead of 30 ms
     * linear steps of up to 1.2 dB, and a fresh session ramps up
     * from 0 instead of starting at full boost, so crossing 100%,
     * pressing volume keys or starting a track never blasts or
     * zippers.
     */
    public static final class Effect {
        private LoudnessEnhancer enhancer;
        private int sessionId = 0;
        private int currentMb = 0;
        private int targetMb = 0;
        private final Handler handler = new Handler(Looper.getMainLooper());
        private Runnable ramp;

        public void attach(int audioSessionId) {
            if (audioSessionId == 0 || audioSessionId == sessionId) return;
            release();
            sessionId = audioSessionId;
            try {
                enhancer = new LoudnessEnhancer(audioSessionId);
                currentMb = 0;
                applyMb(0);
                rampTo(targetMb);
            } catch (Throwable t) {
                enhancer = null;
                currentMb = targetMb;
            }
        }

        /** Apply an extra percent (0..100), ramped. */
        public void setExtra(int extraPercent) {
            targetMb = gainMillibels(extraPercent);
            rampTo(targetMb);
        }

        private void rampTo(final int target) {
            if (ramp != null) handler.removeCallbacks(ramp);
            ramp = null;
            if (enhancer == null) { currentMb = target; return; }
            final int fromMb = currentMb;
            if (fromMb == target) { applyMb(target); return; }
            final float durationMs = 200f + 400f * Math.min(1f,
                    Math.abs(target - fromMb) / 1200f);
            // Step-count based, not wall-clock: if the main thread
            // is busy and a step fires late, the ramp just takes
            // longer instead of jumping further in one step.
            final int totalSteps = Math.max(1,
                    Math.round(durationMs / 15f));
            ramp = new Runnable() {
                private int step = 0;
                @Override public void run() {
                    step++;
                    float f = Math.min(1f, step / (float) totalSteps);
                    // Smoothstep: no abrupt start or stop.
                    float eased = f * f * (3f - 2f * f);
                    applyMb(Math.round(
                            fromMb + (target - fromMb) * eased));
                    if (f < 1f) handler.postDelayed(this, 15);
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
            currentMb = 0; // targetMb kept: next attach ramps to it
        }
    }
}
