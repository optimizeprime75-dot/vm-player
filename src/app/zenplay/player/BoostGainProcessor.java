package app.zenplay.player;

import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.BaseAudioProcessor;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Sound-boost gain inside the Built-in (Media3 ExoPlayer) audio
 * sink (v3.6.1). v3.6 put a LoudnessEnhancer on the audio session;
 * on the user's Samsung 200% sounded like 100% -- device session
 * effects can be ignored/attenuated, and the limiter beside it
 * squashed the rest. Processing the PCM here cannot be ignored:
 * samples are multiplied by the boost gain (150% = +6 dB,
 * 200% = +12 dB) with soft clipping, before the AudioTrack.
 *
 * Gain changes ramp per-sample (~50 ms time constant) so crossing
 * 100% or restoring a boosted level never blasts. At gain 1.0 the
 * samples pass through byte-identical. Unknown encodings are
 * copied unchanged rather than failing playback.
 */
public final class BoostGainProcessor extends BaseAudioProcessor {
    private volatile float targetGain = 1f;
    private float currentGain = 1f;
    // Stored in onConfigure: BaseAudioProcessor only publishes
    // inputAudioFormat on flush(), and gain must never silently
    // fall back to passthrough because of call ordering.
    private volatile int encoding = C.ENCODING_PCM_16BIT;
    private volatile int sampleRate = 48000;

    /** Set from any thread (UI); applied smoothly in queueInput. */
    public void setTargetGain(float gain) {
        targetGain = Math.max(1f, Math.min(4f, gain));
    }

    public float getTargetGain() { return targetGain; }

    @Override
    protected AudioFormat onConfigure(AudioFormat input) {
        encoding = input.encoding;
        sampleRate = input.sampleRate;
        return input; // same format out; gain only
    }

    @Override
    public boolean isActive() {
        return true; // always in chain; passthrough at gain 1
    }

    @Override
    public void queueInput(ByteBuffer input) {
        int remaining = input.remaining();
        if (remaining == 0) return;
        ByteBuffer output = replaceOutputBuffer(remaining);
        output.order(ByteOrder.LITTLE_ENDIAN);
        input.order(ByteOrder.LITTLE_ENDIAN);
        int encoding = this.encoding;
        float gain = currentGain;
        float target = targetGain;
        // Per-sample smoothing coefficient (~50 ms at any rate).
        float coeff = 1f - (float) Math.exp(
                -1.0 / (0.05 * Math.max(8000, sampleRate)));
        if (encoding == C.ENCODING_PCM_16BIT) {
            while (input.remaining() >= 2) {
                short s = input.getShort();
                if (gain == 1f && target == 1f) {
                    output.putShort(s);
                } else {
                    gain += (target - gain) * coeff;
                    float v = VolumeBoost.softClip(s / 32768f * gain);
                    int out = Math.round(v * 32767f);
                    if (out > 32767) out = 32767;
                    if (out < -32768) out = -32768;
                    output.putShort((short) out);
                }
            }
            while (input.hasRemaining()) output.put(input.get());
        } else if (encoding == C.ENCODING_PCM_FLOAT) {
            while (input.remaining() >= 4) {
                float s = input.getFloat();
                if (gain == 1f && target == 1f) {
                    output.putFloat(s);
                } else {
                    gain += (target - gain) * coeff;
                    output.putFloat(VolumeBoost.softClip(s * gain));
                }
            }
            while (input.hasRemaining()) output.put(input.get());
        } else {
            // PCM 24/32-bit or anything else: copy unchanged.
            output.put(input);
        }
        currentGain = gain;
        output.flip();
    }

    @Override
    protected void onFlush() {
        // Keep currentGain: a seek must not restart the ramp/blast.
    }

    @Override
    protected void onReset() {
        currentGain = targetGain;
    }
}
