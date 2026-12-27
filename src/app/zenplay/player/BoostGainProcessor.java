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
 * 200% = +12 dB) before the AudioTrack.
 *
 * v4.0 smoothing: multiply-then-soft-clip crackled lightly at
 * 200% because every loud peak was waveshaped flat. Frames now
 * go through VolumeBoost.Limiter (DC removal, linked soft-knee
 * peak limiting with attack/release envelope smoothing, soft
 * clip only as a transient safety net), so quiet and mid-level
 * parts keep the boost and peaks turn down smoothly instead of
 * distorting.
 *
 * Gain changes ramp per frame (~50 ms time constant, same gain
 * for every channel of the frame) and snap to the target, so
 * crossing 100% or restoring a boosted level never blasts or
 * zippers, and returning to 100% reaches true passthrough. At
 * gain 1.0 the samples pass through byte-identical (only the
 * limiter's DC estimate keeps tracking, so raising the boost
 * later does not thump). Unknown encodings are copied unchanged
 * rather than failing playback.
 */
public final class BoostGainProcessor extends BaseAudioProcessor {
    private volatile float targetGain = 1f;
    private float currentGain = 1f;
    // Stored in onConfigure: BaseAudioProcessor only publishes
    // inputAudioFormat on flush(), and gain must never silently
    // fall back to passthrough because of call ordering.
    private volatile int encoding = C.ENCODING_PCM_16BIT;
    private volatile int sampleRate = 48000;
    private volatile int channelCount = 2;
    private final VolumeBoost.Limiter limiter =
            new VolumeBoost.Limiter();
    private float[] frame = new float[2];
    private short[] frameShorts = new short[2];

    public BoostGainProcessor() {
        // Sane defaults until onConfigure reports the real format.
        limiter.configure(sampleRate, channelCount);
    }

    /** Set from any thread (UI); applied smoothly in queueInput. */
    public void setTargetGain(float gain) {
        targetGain = Math.max(1f, Math.min(4f, gain));
    }

    public float getTargetGain() { return targetGain; }

    @Override
    protected AudioFormat onConfigure(AudioFormat input) {
        encoding = input.encoding;
        sampleRate = input.sampleRate;
        channelCount = Math.max(1, input.channelCount);
        limiter.configure(sampleRate, channelCount);
        if (frame.length != channelCount) {
            frame = new float[channelCount];
            frameShorts = new short[channelCount];
        }
        return input; // same format out; gain only
    }

    @Override
    public boolean isActive() {
        return true; // always in chain; passthrough at gain 1
    }

    /** One frame of user-gain ramp; snaps so 1.0 is reachable. */
    private float rampGain(float gain, float target, float coeff) {
        if (gain == target) return gain;
        gain += (target - gain) * coeff;
        if (Math.abs(target - gain) < 0.0005f) gain = target;
        return gain;
    }

    @Override
    public void queueInput(ByteBuffer input) {
        int remaining = input.remaining();
        if (remaining == 0) return;
        ByteBuffer output = replaceOutputBuffer(remaining);
        output.order(ByteOrder.LITTLE_ENDIAN);
        input.order(ByteOrder.LITTLE_ENDIAN);
        int encoding = this.encoding;
        int channels = channelCount;
        float[] frame = this.frame;
        float gain = currentGain;
        float target = targetGain;
        // Per-frame smoothing coefficient (~50 ms at any rate).
        float coeff = 1f - (float) Math.exp(
                -1.0 / (0.05 * Math.max(8000, sampleRate)));
        if (encoding == C.ENCODING_PCM_16BIT) {
            int frameBytes = 2 * channels;
            while (input.remaining() >= frameBytes) {
                for (int ch = 0; ch < channels; ch++) {
                    short s = input.getShort();
                    frameShorts[ch] = s;
                    frame[ch] = s / 32768f;
                }
                if (gain == 1f && target == 1f) {
                    limiter.observePassthrough(frame, channels);
                    for (int ch = 0; ch < channels; ch++) {
                        output.putShort(frameShorts[ch]);
                    }
                } else {
                    gain = rampGain(gain, target, coeff);
                    limiter.process(frame, channels, gain);
                    for (int ch = 0; ch < channels; ch++) {
                        int out = Math.round(frame[ch] * 32767f);
                        if (out > 32767) out = 32767;
                        if (out < -32768) out = -32768;
                        output.putShort((short) out);
                    }
                }
            }
            while (input.hasRemaining()) output.put(input.get());
        } else if (encoding == C.ENCODING_PCM_FLOAT) {
            int frameBytes = 4 * channels;
            while (input.remaining() >= frameBytes) {
                for (int ch = 0; ch < channels; ch++) {
                    frame[ch] = input.getFloat();
                }
                if (gain == 1f && target == 1f) {
                    limiter.observePassthrough(frame, channels);
                    for (int ch = 0; ch < channels; ch++) {
                        output.putFloat(frame[ch]);
                    }
                } else {
                    gain = rampGain(gain, target, coeff);
                    limiter.process(frame, channels, gain);
                    for (int ch = 0; ch < channels; ch++) {
                        output.putFloat(frame[ch]);
                    }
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
        // Keep currentGain and limiter state: a seek must not
        // restart the ramp/blast.
    }

    @Override
    protected void onReset() {
        currentGain = targetGain;
        limiter.reset();
    }
}
