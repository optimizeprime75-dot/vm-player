package app.zenplay.player;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.MediaDescription;
import android.media.session.MediaSession;
import android.media.PlaybackParams;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.media.audiofx.Virtualizer;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.widget.Toast;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Random;

/**
 * Foreground service owning music playback (and video background-audio hand-off).
 * Keeps playing when the app is backgrounded / screen off, with a media
 * notification + MediaSession (lock-screen controls).
 */
public class PlaybackService extends Service {
    public static final String ACTION_PLAY_QUEUE = "app.zenplay.PLAY_QUEUE";
    public static final String ACTION_HANDOFF = "app.zenplay.HANDOFF";
    public static final String ACTION_TOGGLE = "app.zenplay.TOGGLE";
    public static final String ACTION_NEXT = "app.zenplay.NEXT";
    public static final String ACTION_PREV = "app.zenplay.PREV";
    public static final String ACTION_STOP = "app.zenplay.STOP";
    public static final String ACTION_PREPARE_QUEUE = "app.zenplay.PREPARE_QUEUE";

    public interface Listener { void onChanged(); }

    private static PlaybackService instance;
    public static PlaybackService get() { return instance; }

    /** MediaSession token for Android Auto (AutoBrowserService), or null. */
    public static MediaSession.Token getSessionToken() {
        PlaybackService s = instance;
        return (s == null || s.session == null) ? null : s.session.getSessionToken();
    }

    private MediaPlayer player;
    private ArrayList<MediaItem> queue = new ArrayList<>();
    private int index = 0;
    private boolean prepared = false;
    private boolean shuffle = false;
    private int repeatMode = 0; // 0 off, 1 all, 2 one
    private boolean isHandoff = false;
    private Listener listener;
    private MediaSession session;
    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private boolean focusHeld = false;
    private final Random random = new Random();
    // v1.1
    private MediaPlayer nextPlayer;
    private int nextIndex = -1;
    private boolean nextPrepared = false;
    private int generation = 0;
    private boolean preparePaused = false;
    private float speedVal = 1f;
    private float pitchVal = 1f;
    private Equalizer equalizer;
    private BassBoost bassBoost;
    private Virtualizer virtualizer;
    // Sound boost (v3.6): gain+limiter beside EQ/bass/virtualizer.
    private final VolumeBoost.Effect boostEffect = new VolumeBoost.Effect();
    private final Handler sleepHandler = new Handler(Looper.getMainLooper());
    private Runnable sleepRunnable;
    private long sleepAtMs = 0;
    private BroadcastReceiver noisyReceiver;
    // v2.0 crossfade: second player preloaded like gapless nextPlayer, but
    // started early near track end and volume-ramped instead of
    // setNextMediaPlayer. fadePlayer is the incoming track; crossfading is
    // true only while the ramp is actually running.
    private MediaPlayer fadePlayer;
    private int fadeIndex = -1;
    private boolean fadePrepared = false;
    private boolean crossfading = false;
    private int fadeWindowMs = 0;
    private float lastFadeProgress = 0f;
    private int crossfadeGeneration = 0;
    // Incoming track that errored / was unusable for this track generation:
    // don't keep re-preparing it on every seek/resume setup decision.
    private int suppressedFadeGeneration = -1;
    private String suppressedFadeUri;
    private boolean ducked = false;
    // v2.1 A-B repeat (music): loop between two points of current track.
    private int abA = -1, abB = -1;
    private final Handler abHandler = new Handler(Looper.getMainLooper());
    private final Runnable abRunnable = new Runnable() {
        @Override public void run() {
            if (abA >= 0 && abB > abA && isPlaying() && getPosition() >= abB) {
                try { if (player != null && prepared) player.seekTo(abA); }
                catch (Exception ignored) {}
            }
            if (abA >= 0) abHandler.postDelayed(this, 200);
        }
    };
    private final Handler crossfadeHandler = new Handler(Looper.getMainLooper());
    private final Runnable crossfadeRunnable = () -> crossfadeStep();

    public void setListener(Listener l) { listener = l; }
    public boolean isShuffle() { return shuffle; }
    public void setShuffle(boolean s) { shuffle = s; cancelCrossfade(); cancelNext(); setupNext(); notifyChanged(); }
    public int getRepeatMode() { return repeatMode; }
    public int getAbA() { return abA; }
    public int getAbB() { return abB; }
    public void setAbA(int ms) {
        abA = Math.max(0, ms);
        if (abB <= abA) abB = -1;
        restartAbTicker();
        notifyChanged();
    }
    public void setAbB(int ms) {
        if (abA < 0 || ms <= abA) return;
        abB = ms;
        try { if (player != null && prepared) player.seekTo(abA); }
        catch (Exception ignored) {}
        restartAbTicker();
        notifyChanged();
    }
    public void clearAb() {
        abA = -1; abB = -1;
        abHandler.removeCallbacks(abRunnable);
        notifyChanged();
    }
    private void restartAbTicker() {
        abHandler.removeCallbacks(abRunnable);
        if (abA >= 0) abHandler.postDelayed(abRunnable, 200);
    }
    public void cycleRepeat() { repeatMode = (repeatMode + 1) % 3; cancelCrossfade(); cancelNext(); setupNext(); notifyChanged(); }
    public MediaItem currentItem() {
        return (index >= 0 && index < queue.size()) ? queue.get(index) : null;
    }
    public boolean hasActivePlayer() { return player != null && prepared; }
    public boolean isPlaying() {
        try { return player != null && prepared && player.isPlaying(); }
        catch (Exception e) { return false; }
    }
    public int getPosition() {
        try { return (player != null && prepared) ? player.getCurrentPosition() : 0; }
        catch (Exception e) { return 0; }
    }
    public int getDuration() {
        try { return (player != null && prepared) ? Math.max(0, player.getDuration()) : 0; }
        catch (Exception e) { return 0; }
    }
    public void seekTo(int ms) {
        // Seeking mid-ramp cancels the fade cleanly (incoming discarded,
        // outgoing volume restored); setupNext below re-evaluates from the
        // new position. Seeking while merely armed needs no re-setup: the
        // checker polls position, so it adapts to the jump by itself.
        if (crossfading) cancelCrossfade();
        try { if (player != null && prepared) player.seekTo(ms); } catch (Exception ignored) {}
        updateSessionState();
        // Re-arm if no fade is prepared (e.g. seek back after a too-late
        // abort, or crossfade was just enabled). While paused, resume()
        // does this instead.
        if (crossfadeEligible() && fadePlayer == null && isPlaying()) setupNext();
    }

    // ---------- v1.1 public API ----------
    public ArrayList<MediaItem> getQueue() { return new ArrayList<>(queue); }
    public int getIndex() { return index; }
    public float getSpeedVal() { return speedVal; }
    public float getPitchVal() { return pitchVal; }
    /** Crossfade length in seconds, 0 = off. Re-read from settings on
     *  every call, so UI changes apply at the next setup decision. */
    public int getCrossfadeSec() {
        try {
            int v = getSharedPreferences("settings", MODE_PRIVATE)
                    .getInt("crossfadeSec", 0);
            return Math.max(0, Math.min(12, v));
        } catch (Exception e) { return 0; }
    }
    public Equalizer equalizer() { return equalizer; }
    public BassBoost bassBoost() { return bassBoost; }
    public Virtualizer virtualizer() { return virtualizer; }

    public void playAtIndex(int i) {
        if (i < 0 || i >= queue.size()) return;
        preparePaused = false;
        playAt(i, 0);
    }

    public void addToQueue(MediaItem item, boolean playNext) {
        if (item == null) return;
        if (queue.isEmpty()) {
            queue.add(item);
            index = 0;
            playAt(0, 0);
            return;
        }
        if (playNext) queue.add(Math.min(index + 1, queue.size()), item);
        else queue.add(item);
        // Queue changed: any armed/running fade target may be wrong now
        // (e.g. play-next inserted ahead of it), so cancel and re-setup.
        cancelCrossfade();
        cancelNext();
        setupNext();
        notifyChanged();
    }

    /** v3.5: current song file was deleted; drop it and advance. */
    public void deleteCurrentAndAdvance() {
        if (index < 0 || index >= queue.size()) return;
        queue.remove(index);
        cancelCrossfade();
        cancelNext();
        if (queue.isEmpty()) {
            index = 0;
            stopAll();
            notifyChanged();
            return;
        }
        if (index >= queue.size()) index = queue.size() - 1;
        preparePaused = false;
        playAt(index, 0);
        notifyChanged();
    }

    public void removeFromQueue(int i) {
        if (i < 0 || i >= queue.size() || i == index) return;
        queue.remove(i);
        if (i < index) index--;
        cancelCrossfade();
        cancelNext();
        setupNext();
        notifyChanged();
    }

    public void setSleepTimer(int minutes) {
        if (sleepRunnable != null) sleepHandler.removeCallbacks(sleepRunnable);
        sleepRunnable = null;
        sleepAtMs = 0;
        if (minutes > 0) {
            sleepAtMs = System.currentTimeMillis() + minutes * 60000L;
            sleepRunnable = () -> {
                pause();
                Toast.makeText(this, Lang.tr("Sleep timer: গান থামলো"), Toast.LENGTH_LONG).show();
                sleepAtMs = 0;
                notifyChanged();
            };
            sleepHandler.postDelayed(sleepRunnable, minutes * 60000L);
        }
        notifyChanged();
    }

    public long sleepRemainingMs() {
        return sleepAtMs > 0 ? Math.max(0, sleepAtMs - System.currentTimeMillis()) : 0;
    }

    public void setSpeedPitch(float speed, float pitch) {
        speedVal = speed;
        pitchVal = pitch;
        applySpeedPitch(player);
        // Incoming track must match, or it would keep the old speed after
        // promotion. Only while actually fading: an armed-but-not-started
        // player gets speed/pitch in startFade() instead.
        if (crossfading && fadePlayer != null) applySpeedPitch(fadePlayer);
        notifyChanged();
    }

    private void applySpeedPitch(MediaPlayer mp) {
        if (mp == null) return;
        try {
            boolean playing = false;
            try { playing = mp.isPlaying(); } catch (Exception ignored) {}
            mp.setPlaybackParams(new PlaybackParams().setSpeed(speedVal).setPitch(pitchVal));
            if (!playing) { try { mp.pause(); } catch (Exception ignored) {} }
        } catch (Exception ignored) {}
    }

    private void attachEffects() {
        releaseEffects();
        if (player == null) return;
        int sessionId;
        try { sessionId = player.getAudioSessionId(); } catch (Exception e) { return; }
        SharedPreferences p = getSharedPreferences("settings", MODE_PRIVATE);
        try {
            equalizer = new Equalizer(0, sessionId);
            short preset = (short) p.getInt("eqPreset", -1);
            if (preset >= 0 && preset < equalizer.getNumberOfPresets()) {
                try { equalizer.usePreset(preset); } catch (Exception ignored) {}
            }
            String bands = p.getString("eqBands", "");
            if (bands != null && !bands.isEmpty()) {
                String[] parts = bands.split(",");
                for (short b = 0; b < equalizer.getNumberOfBands() && b < parts.length; b++) {
                    try { equalizer.setBandLevel(b, Short.parseShort(parts[b].trim())); }
                    catch (Exception ignored) {}
                }
            }
            equalizer.setEnabled(p.getBoolean("eqEnabled", false));
        } catch (Exception ignored) { equalizer = null; }
        try {
            bassBoost = new BassBoost(0, sessionId);
            int strength = p.getInt("bassStrength", 0);
            if (bassBoost.getStrengthSupported()) bassBoost.setStrength((short) strength);
            bassBoost.setEnabled(strength > 0);
        } catch (Exception ignored) { bassBoost = null; }
        boostEffect.attach(sessionId);
        boostEffect.setExtra(VolumeBoost.extra(this));
        try {
            virtualizer = new Virtualizer(0, sessionId);
            int strength = p.getInt("virtStrength", 0);
            if (virtualizer.getStrengthSupported()) virtualizer.setStrength((short) strength);
            virtualizer.setEnabled(strength > 0);
        } catch (Exception ignored) { virtualizer = null; }
    }

    /** Apply the shared boost level (v3.6) to the music session. */
    public void applyVolumeBoost() {
        boostEffect.setExtra(VolumeBoost.extra(this));
    }

    private void releaseEffects() {
        boostEffect.release();
        try { if (equalizer != null) equalizer.release(); } catch (Exception ignored) {}
        try { if (bassBoost != null) bassBoost.release(); } catch (Exception ignored) {}
        try { if (virtualizer != null) virtualizer.release(); } catch (Exception ignored) {}
        equalizer = null; bassBoost = null; virtualizer = null;
    }

    /** Persist current effect settings (called by MusicActivity UI). */
    public void saveEffectState() {
        SharedPreferences.Editor e = getSharedPreferences("settings", MODE_PRIVATE).edit();
        if (equalizer != null) {
            try {
                e.putBoolean("eqEnabled", equalizer.getEnabled());
                e.putInt("eqPreset", equalizer.getCurrentPreset());
                StringBuilder sb = new StringBuilder();
                for (short b = 0; b < equalizer.getNumberOfBands(); b++) {
                    if (b > 0) sb.append(",");
                    sb.append(equalizer.getBandLevel(b));
                }
                e.putString("eqBands", sb.toString());
            } catch (Exception ignored) {}
        }
        if (bassBoost != null) {
            try { e.putInt("bassStrength", bassBoost.getRoundedStrength()); }
            catch (Exception ignored) {}
        }
        if (virtualizer != null) {
            try { e.putInt("virtStrength", virtualizer.getRoundedStrength()); }
            catch (Exception ignored) {}
        }
        e.apply();
    }

    // ---------- Crossfade (v2.0) ----------
    // setupNext() decides per track: crossfade enabled -> setupCrossfade()
    // preloads the incoming track on fadePlayer (never setNextMediaPlayer)
    // and a checker polls position; at duration - window it starts the
    // incoming track and ramps volumes on ~100ms ticks; at the end (or on
    // outgoing completion, whichever first) promoteFade() makes the
    // incoming player the main player. Any interruption (pause, seek,
    // queue/shuffle/repeat change, next/prev/stop/playAt) cancels the fade
    // and discards the incoming player; the next setup decision re-arms.
    private boolean crossfadeEligible() {
        return getCrossfadeSec() > 0 && !isHandoff && repeatMode != 2;
    }

    /** Effective full volume: 1 normally, 0.3 while ducked for another app.
     *  Fade ramps multiply this, so duck/gain work mid-fade too. */
    private float volumeFactor() { return ducked ? 0.3f : 1f; }

    private void restorePlayerVolume() {
        try {
            if (player != null) {
                float f = volumeFactor();
                player.setVolume(f, f);
            }
        } catch (Exception ignored) {}
    }

    private void scheduleCrossfadeCheck(long delayMs) {
        // Single checker/ticker: removing first guarantees no duplicates.
        crossfadeHandler.removeCallbacks(crossfadeRunnable);
        crossfadeHandler.postDelayed(crossfadeRunnable, Math.max(0, delayMs));
    }

    /** Discard any armed/running fade, restore outgoing volume. Safe to
     *  call anytime; bumps crossfadeGeneration so stale prepared/error
     *  callbacks from the discarded player are ignored. */
    private void cancelCrossfade() {
        crossfadeGeneration++;
        crossfadeHandler.removeCallbacks(crossfadeRunnable);
        crossfading = false;
        lastFadeProgress = 0f;
        if (fadePlayer != null) {
            try { fadePlayer.release(); } catch (Exception ignored) {}
            fadePlayer = null;
        }
        fadeIndex = -1;
        fadePrepared = false;
        fadeWindowMs = 0;
        restorePlayerVolume();
    }

    /** Next index exactly as next(auto=true) would pick it, or -1 at end
     *  of queue with repeat off. Shuffle target is chosen once here and
     *  held until a queue/shuffle/repeat change re-runs setup. A single
     *  track with repeat-all crossfades into itself. */
    private int pickCrossfadeTarget() {
        if (queue.isEmpty() || index < 0 || index >= queue.size()) return -1;
        if (shuffle && queue.size() > 1) {
            int n;
            do { n = random.nextInt(queue.size()); } while (n == index);
            return n;
        }
        int n = index + 1;
        if (n >= queue.size()) {
            if (repeatMode != 1) return -1;
            n = 0;
        }
        return n;
    }

    private void suppressCrossfadeTarget(int target) {
        suppressedFadeGeneration = generation;
        suppressedFadeUri = (target >= 0 && target < queue.size())
                ? queue.get(target).uri : null;
    }

    private void setupCrossfade(int cfSec) {
        cancelCrossfade();
        if (isHandoff || repeatMode == 2 || queue.isEmpty()
                || player == null || !prepared) return;
        int window = cfSec * 1000;
        int duration = getDuration();
        if (duration <= 0) return; // unknown duration / live stream
        if (duration < 2 * window) return; // track too short to fade out of
        if (duration - getPosition() <= 400) return; // too late; completion advances
        int target = pickCrossfadeTarget();
        if (target < 0) return; // end of queue, repeat off
        final MediaItem item = queue.get(target);
        if (suppressedFadeGeneration == generation && item.uri != null
                && item.uri.equals(suppressedFadeUri)) return;
        final int fadeGen = crossfadeGeneration;
        MediaPlayer fp = null;
        try {
            fp = new MediaPlayer();
            fp.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
            fp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            try { fp.setVolume(0f, 0f); } catch (Exception ignored) {}
            fp.setOnPreparedListener(mp -> {
                if (mp != fadePlayer || fadeGen != crossfadeGeneration) {
                    if (mp != player) {
                        try { mp.release(); } catch (Exception ignored) {}
                    }
                    return;
                }
                fadePrepared = true;
                if (isPlaying()) scheduleCrossfadeCheck(50);
            });
            fp.setOnCompletionListener(mp -> {
                if (mp == player) { handleCompletion(); return; }
                if (mp == fadePlayer) {
                    // Incoming finished before promotion (very short or
                    // unknown-duration track): abort the fade, let the
                    // current track finish, and the normal advance then
                    // replays this track in full.
                    suppressCrossfadeTarget(fadeIndex);
                    cancelCrossfade();
                }
            });
            fp.setOnErrorListener((mp, what, extra) -> {
                if (mp == player) {
                    // Promoted player errored: same handling as playAt error.
                    cancelCrossfade();
                    cancelNext();
                    Toast.makeText(this, Lang.tr("এই ফাইলটি চালানো গেল না (codec সমর্থিত নয় হতে পারে)"),
                            Toast.LENGTH_LONG).show();
                    notifyChanged();
                    return true;
                }
                if (mp == fadePlayer) {
                    // Incoming broken: abort fade, current keeps playing
                    // untouched; completion advance will surface the error
                    // normally if the user reaches that track.
                    suppressCrossfadeTarget(fadeIndex);
                    cancelCrossfade();
                }
                return true;
            });
            Uri u = Uri.parse(item.uri);
            if ("http".equals(u.getScheme()) || "https".equals(u.getScheme())) {
                fp.setDataSource(item.uri);
            } else {
                fp.setDataSource(this, u);
            }
            fadePlayer = fp;
            fadeIndex = target;
            fadePrepared = false;
            fadeWindowMs = window;
            crossfading = false;
            lastFadeProgress = 0f;
            fp.prepareAsync();
            // Checker only runs while playing; if prepared-paused, resume()
            // arms it. Polling position (instead of one long timer) makes
            // seek/speed changes self-correcting.
            if (isPlaying()) scheduleCrossfadeCheck(50);
        } catch (Exception ignored) {
            if (fp != null) {
                try { fp.release(); } catch (Exception ignored2) {}
            }
            fadePlayer = null;
            fadeIndex = -1;
            fadePrepared = false;
            fadeWindowMs = 0;
        }
    }

    private void crossfadeStep() {
        if (fadePlayer == null || player == null || !prepared) return;
        // pause() cancels the fade outright, so a non-playing step means
        // prepared-paused/buffering: stop polling, resume() re-arms, and
        // handleCompletion can still promote a prepared incoming track.
        if (!isPlaying()) return;
        int duration = getDuration();
        if (duration <= 0) { cancelCrossfade(); return; }
        int remaining = duration - getPosition();
        if (!crossfading) {
            if (remaining > fadeWindowMs) {
                long delay = (long) ((remaining - fadeWindowMs)
                        / Math.max(0.25f, speedVal));
                scheduleCrossfadeCheck(Math.max(50, Math.min(250, delay)));
                return;
            }
            // Inside the window. Too close to the end to fade meaningfully:
            // discard incoming, completion advances normally (seeking back
            // re-arms via seekTo).
            if (remaining < 400) { cancelCrossfade(); return; }
            // Incoming still preparing (stream): wait, then start a
            // shortened fade once ready if time remains.
            if (!fadePrepared) { scheduleCrossfadeCheck(100); return; }
            startFade(remaining);
            return;
        }
        // Ramp progress from outgoing position, not wall clock, so speed
        // changes and buffering stalls stay in sync with the audio.
        float progress = fadeWindowMs > 0
                ? 1f - (float) remaining / fadeWindowMs : 1f;
        progress = Math.max(0f, Math.min(1f, progress));
        lastFadeProgress = progress;
        applyFadeVolumes(progress);
        if (remaining <= 120 || progress >= 1f) { promoteFade(); return; }
        long delay = (long) (remaining / Math.max(0.25f, speedVal));
        scheduleCrossfadeCheck(Math.max(30, Math.min(100, delay)));
    }

    private void startFade(int remainingMs) {
        if (fadePlayer == null || !fadePrepared) return;
        try {
            int inDur = fadePlayer.getDuration();
            // Incoming would end before the outgoing track does: don't
            // fade into it, let it play in full after normal advance.
            if (inDur > 0 && inDur <= remainingMs) {
                suppressCrossfadeTarget(fadeIndex);
                cancelCrossfade();
                return;
            }
        } catch (Exception ignored) {}
        crossfading = true;
        try {
            fadePlayer.setVolume(0f, 0f);
            fadePlayer.start();
        } catch (Exception e) {
            suppressCrossfadeTarget(fadeIndex);
            cancelCrossfade();
            return;
        }
        applySpeedPitch(fadePlayer);
        // Late start (incoming prepared slowly / seek into window) begins
        // part-way through the curve instead of extending past track end.
        float progress = fadeWindowMs > 0
                ? 1f - (float) remainingMs / fadeWindowMs : 0f;
        progress = Math.max(0f, Math.min(1f, progress));
        lastFadeProgress = progress;
        applyFadeVolumes(progress);
        scheduleCrossfadeCheck(100);
    }

    /** Equal-power curve: outgoing cos, incoming sin, both scaled by the
     *  duck factor so audio-focus ducking applies to the mix as a whole. */
    private void applyFadeVolumes(float progress) {
        float p = Math.max(0f, Math.min(1f, progress));
        float f = volumeFactor();
        float out = (float) Math.cos(p * Math.PI / 2) * f;
        float in = (float) Math.sin(p * Math.PI / 2) * f;
        try { if (player != null) player.setVolume(out, out); }
        catch (Exception ignored) {}
        try { if (fadePlayer != null) fadePlayer.setVolume(in, in); }
        catch (Exception ignored) {}
    }

    /** Incoming becomes the main player. Also used by handleCompletion
     *  when the outgoing track ends with a prepared incoming track. */
    private void promoteFade() {
        if (fadePlayer == null || fadeIndex < 0 || fadeIndex >= queue.size()) {
            cancelCrossfade();
            return;
        }
        MediaPlayer old = player;
        MediaPlayer incoming = fadePlayer;
        int newIndex = fadeIndex;
        // Detach fade state first and bump both generations, so no stale
        // checker/prepared callback can promote or release the wrong
        // player afterwards. The incoming player's completion/error
        // listeners check identity (mp == player) first, so they keep
        // working as the main player's listeners after promotion.
        crossfadeHandler.removeCallbacks(crossfadeRunnable);
        crossfadeGeneration++;
        generation++;
        fadePlayer = null;
        fadeIndex = -1;
        fadePrepared = false;
        crossfading = false;
        fadeWindowMs = 0;
        lastFadeProgress = 0f;
        player = incoming;
        index = newIndex;
        prepared = true;
        // Preserve live EQ/bass/virtualizer settings before re-attaching
        // effects to the new player's audio session.
        saveEffectState();
        if (old != null && old != incoming) {
            try { old.setNextMediaPlayer(null); } catch (Exception ignored) {}
            try { old.release(); } catch (Exception ignored) {}
        }
        attachEffects();
        restorePlayerVolume(); // back to 1,1 (or duck level if ducked)
        try { player.start(); } catch (Exception ignored) {}
        applySpeedPitch(player);
        if (!isHandoff) new Store(this).addHistory(queue.get(index));
        showNotification();
        updateSessionState();
        notifyChanged();
        setupNext(); // re-reads crossfadeSec for the following track
    }

    // ---------- Gapless next-track preloading ----------
    private void cancelNext() {
        if (nextPlayer != null) {
            try { if (player != null) player.setNextMediaPlayer(null); } catch (Exception ignored) {}
            try { nextPlayer.release(); } catch (Exception ignored) {}
            nextPlayer = null;
        }
        nextIndex = -1;
        nextPrepared = false;
    }

    private void setupNext() {
        // Crossfade takes precedence over gapless: when it is enabled the
        // setNextMediaPlayer path below must not run, and vice versa.
        // getCrossfadeSec() re-reads settings, so toggling the setting
        // applies at this setup decision without a restart. Repeat-one and
        // handoff never crossfade (repeat-one replays via handleCompletion).
        if (crossfadeEligible()) {
            cancelNext();
            setupCrossfade(getCrossfadeSec());
            return;
        }
        cancelCrossfade();
        cancelNext();
        if (isHandoff || shuffle || repeatMode == 2 || queue.size() < 2 || player == null) return;
        int n = index + 1;
        if (n >= queue.size()) {
            if (repeatMode != 1) return;
            n = 0;
        }
        final int target = n;
        final int gen = generation;
        final MediaItem item = queue.get(target);
        try {
            final MediaPlayer np = new MediaPlayer();
            np.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
            np.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            np.setOnPreparedListener(mp -> {
                if (gen != generation || nextPlayer != np) {
                    try { mp.release(); } catch (Exception ignored) {}
                    return;
                }
                nextPrepared = true;
                try { if (player != null) player.setNextMediaPlayer(np); }
                catch (Exception ignored) {}
            });
            // Identity guard: only the current player (after gapless
            // promotion this same instance) may advance playback; a stale
            // callback from a cancelled preload must not.
            np.setOnCompletionListener(mp -> {
                if (mp == player) handleCompletion();
            });
            np.setOnErrorListener((mp, what, extra) -> {
                if (mp == player) {
                    // Promoted gapless player errored: main-player handling.
                    cancelCrossfade();
                    cancelNext();
                    Toast.makeText(this, Lang.tr("এই ফাইলটি চালানো গেল না (codec সমর্থিত নয় হতে পারে)"),
                            Toast.LENGTH_LONG).show();
                    notifyChanged();
                } else if (nextPlayer == mp) {
                    cancelNext();
                }
                return true;
            });
            Uri u = Uri.parse(item.uri);
            if ("http".equals(u.getScheme()) || "https".equals(u.getScheme())) {
                np.setDataSource(item.uri);
            } else {
                np.setDataSource(this, u);
            }
            nextPlayer = np;
            nextIndex = target;
            nextPrepared = false;
            np.prepareAsync();
        } catch (Exception ignored) {
            nextPlayer = null;
            nextIndex = -1;
        }
    }

    private void handleCompletion() {
        // Crossfade incoming already prepared (ramp running, or armed and
        // the outgoing track ended before the checker started the ramp,
        // e.g. seek to end): promote it instead of advancing again. This
        // is what stops completion-during-fade from double-advancing.
        if (fadePlayer != null && fadePrepared && fadeIndex >= 0
                && fadeIndex < queue.size()) {
            promoteFade();
            return;
        }
        // Incoming not ready / invalid: discard it and fall through to the
        // normal advance, which prepares the target fresh.
        if (fadePlayer != null) cancelCrossfade();
        if (nextPlayer != null && nextPrepared && nextIndex >= 0
                && nextIndex < queue.size()) {
            MediaPlayer old = player;
            player = nextPlayer;
            index = nextIndex;
            nextPlayer = null;
            nextIndex = -1;
            nextPrepared = false;
            prepared = true;
            if (old != null) { try { old.release(); } catch (Exception ignored) {} }
            attachEffects();
            restorePlayerVolume();
            try { player.start(); } catch (Exception ignored) {}
            applySpeedPitch(player);
            if (!isHandoff) new Store(this).addHistory(queue.get(index));
            showNotification();
            updateSessionState();
            notifyChanged();
            setupNext();
            return;
        }
        cancelNext();
        if (repeatMode == 2) { seekTo(0); resume(); }
        else next(true);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        CrashLog.install(this);
        instance = this;
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        createChannel();
        session = new MediaSession(this, "VM Player");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { resume(); }
            @Override public void onPause() { pause(); }
            @Override public void onSkipToNext() { next(false); }
            @Override public void onSkipToPrevious() { prev(); }
            @Override public void onSeekTo(long pos) { seekTo((int) pos); }
            @Override public void onStop() { stopAll(); }
            @Override public void onSkipToQueueItem(long id) {
                // Queue item ids are queue indexes (see updateSessionQueue).
                if (id >= 0 && id < queue.size()) playAtIndex((int) id);
            }
            @Override public void onPlayFromMediaId(String mediaId, Bundle extras) {
                AutoBrowserService.handlePlayFromMediaId(PlaybackService.this, mediaId);
            }
            @Override public void onPlayFromSearch(String query, Bundle extras) {
                AutoBrowserService.handlePlayFromSearch(PlaybackService.this, query);
            }
        });
        session.setActive(true);
        noisyReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { pause(); }
        };
        try {
            registerReceiver(noisyReceiver,
                    new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        } catch (Exception ignored) {}
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (action == null) action = ACTION_TOGGLE;
        // Widget/notification may start us via startForegroundService:
        // we must call startForeground promptly even if there's
        // nothing to play, then stop cleanly below.
        if (player == null) showNotification();
        switch (action) {
            case ACTION_PREPARE_QUEUE: {
                isHandoff = false;
                preparePaused = true;
                queue = new ArrayList<>(QueueHolder.musicQueue);
                index = intent.getIntExtra("index", 0);
                playAt(index, 0);
                break;
            }
            case ACTION_PLAY_QUEUE: {
                isHandoff = false;
                preparePaused = false;
                queue = new ArrayList<>(QueueHolder.musicQueue);
                index = intent.getIntExtra("index", 0);
                playAt(index, 0);
                break;
            }
            case ACTION_HANDOFF: {
                isHandoff = true;
                preparePaused = false;
                String uri = intent.getStringExtra("uri");
                String title = intent.getStringExtra("title");
                int pos = intent.getIntExtra("pos", 0);
                queue = new ArrayList<>();
                queue.add(new MediaItem(uri, title, "VM Player", 0, 0, 0, true));
                index = 0;
                playAt(0, pos);
                break;
            }
            case ACTION_TOGGLE:
                if (currentItem() == null) {
                    // Nothing queued (e.g. widget tap after process death):
                    // open the app instead of sitting idle in foreground.
                    try {
                        Intent open = new Intent(this, MainActivity.class);
                        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                        startActivity(open);
                    } catch (Exception ignored) {}
                    stopAll();
                } else toggle();
                break;
            case ACTION_NEXT: next(false); break;
            case ACTION_PREV: prev(); break;
            case ACTION_STOP: stopAll(); break;
        }
        return START_STICKY;
    }

    private void playAt(final int i, final int startPos) {
        if (i < 0 || i >= queue.size()) return;
        abA = -1; abB = -1;
        abHandler.removeCallbacks(abRunnable);
        index = i;
        generation++;
        cancelCrossfade();
        cancelNext();
        final int gen = generation;
        final MediaItem item = queue.get(i);
        releasePlayer();
        prepared = false;
        player = new MediaPlayer();
        player.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(isHandoff ? AudioAttributes.CONTENT_TYPE_MOVIE
                        : AudioAttributes.CONTENT_TYPE_MUSIC)
                .build());
        player.setOnPreparedListener(mp -> {
            // Stale callback from a superseded player (rapid next/prev,
            // promotion, stop): never touch current state.
            if (mp != player || gen != generation) {
                if (mp != player) {
                    try { mp.release(); } catch (Exception ignored) {}
                }
                return;
            }
            prepared = true;
            if (startPos > 0) { try { mp.seekTo(startPos); } catch (Exception ignored) {} }
            attachEffects();
            restorePlayerVolume();
            if (preparePaused) {
                preparePaused = false;
                applySpeedPitch(mp);
                try { mp.pause(); } catch (Exception ignored) {}
            } else {
                requestFocus();
                mp.start();
                applySpeedPitch(mp);
                if (!isHandoff) new Store(this).addHistory(item);
            }
            showNotification();
            updateSessionState();
            notifyChanged();
            setupNext();
        });
        player.setOnCompletionListener(mp -> {
            if (mp == player) handleCompletion();
        });
        player.setOnErrorListener((mp, what, extra) -> {
            if (mp != player) return true;
            cancelCrossfade();
            cancelNext();
            Toast.makeText(this, Lang.tr("এই ফাইলটি চালানো গেল না (codec সমর্থিত নয় হতে পারে)"),
                    Toast.LENGTH_LONG).show();
            notifyChanged();
            return true;
        });
        showNotification(); // foreground immediately, even while buffering / on error
        try {
            Uri u = Uri.parse(item.uri);
            if ("http".equals(u.getScheme()) || "https".equals(u.getScheme())) {
                player.setDataSource(item.uri);
            } else {
                player.setDataSource(this, u);
            }
            player.prepareAsync();
        } catch (Exception e) {
            Toast.makeText(this, Lang.tr("চালানো গেল না: ") + item.title, Toast.LENGTH_LONG).show();
        }
        notifyChanged();
    }

    public void toggle() { if (isPlaying()) pause(); else resume(); }

    public void resume() {
        preparePaused = false;
        if (player != null && prepared) {
            requestFocus();
            if (!crossfading) restorePlayerVolume();
            try {
                player.start();
            } catch (Exception e) {
                // Defensive: bad player state -- re-prepare at position
                // instead of leaving Play dead.
                int pos = getPosition();
                playAt(index, pos);
                return;
            }
            showNotification();
            updateSessionState();
            notifyChanged();
            // Re-evaluate crossfade from the resume position: pause()
            // discarded any incoming player, and a prepared-paused track
            // has an armed fade whose checker never started.
            if (crossfadeEligible()) {
                if (fadePlayer == null) setupNext();
                else scheduleCrossfadeCheck(50);
            }
        } else if (currentItem() != null) {
            playAt(index, 0);
        }
    }

    public void pause() {
        // Pause during a fade (incl. sleep timer, focus loss, noisy):
        // cancel the ramp, discard the incoming track, restore outgoing
        // volume, then pause. resume() re-evaluates crossfade afresh, so
        // state stays consistent without freezing a half-faded mix.
        cancelCrossfade();
        try { if (player != null && prepared && player.isPlaying()) player.pause(); }
        catch (Exception ignored) {}
        showNotification();
        updateSessionState();
        notifyChanged();
    }

    public void next(boolean auto) {
        if (queue.isEmpty()) return;
        int n;
        if (shuffle && queue.size() > 1) {
            do { n = random.nextInt(queue.size()); } while (n == index);
        } else {
            n = index + 1;
            if (n >= queue.size()) {
                if (auto && repeatMode != 1) {
                    pause();
                    seekTo(0);
                    return;
                }
                n = 0;
            }
        }
        playAt(n, 0);
    }

    public void prev() {
        if (queue.isEmpty()) return;
        if (getPosition() > 3000) { seekTo(0); return; }
        int n = index - 1;
        if (n < 0) n = queue.size() - 1;
        playAt(n, 0);
    }

    public void stopAll() {
        generation++;
        cancelCrossfade();
        cancelNext();
        ducked = false; // focus abandoned below; don't carry duck into next session
        setSleepTimer(0);
        releasePlayer();
        prepared = false;
        abandonFocus();
        try { stopForeground(true); } catch (Exception ignored) {}
        notifyChanged();
        stopSelf();
    }

    private void releasePlayer() {
        releaseEffects();
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) {}
            try { player.release(); } catch (Exception ignored) {}
            player = null;
        }
    }

    // ROOT-CAUSE FIX (v2.3): one listener + one AudioFocusRequest,
    // reused. Building a fresh request on every resume() made the
    // system deliver AUDIOFOCUS_LOSS to the previous listener, which
    // paused playback immediately after Play. No-op while held.
    private final AudioManager.OnAudioFocusChangeListener focusListener = change -> {
        if (change == AudioManager.AUDIOFOCUS_LOSS
                || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            focusHeld = false;
            pause();
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            ducked = true;
            if (crossfading) applyFadeVolumes(lastFadeProgress);
            else restorePlayerVolume();
        } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
            focusHeld = true;
            ducked = false;
            if (crossfading) applyFadeVolumes(lastFadeProgress);
            else restorePlayerVolume();
        }
    };

    private void requestFocus() {
        if (audioManager == null || focusHeld) return;
        int result;
        if (Build.VERSION.SDK_INT >= 26) {
            if (focusRequest == null) {
                focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                        .setOnAudioFocusChangeListener(focusListener)
                        .build();
            }
            result = audioManager.requestAudioFocus(focusRequest);
        } else {
            result = audioManager.requestAudioFocus(focusListener,
                    AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        }
        focusHeld = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    private void abandonFocus() {
        focusHeld = false;
        try {
            if (audioManager != null && Build.VERSION.SDK_INT >= 26 && focusRequest != null) {
                audioManager.abandonAudioFocusRequest(focusRequest);
            } else if (audioManager != null) {
                audioManager.abandonAudioFocus(focusListener);
            }
        } catch (Exception ignored) {}
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                    "playback", Lang.tr("VM Player চলছে"), NotificationManager.IMPORTANCE_LOW);
            ch.setDescription(Lang.tr("গান / ব্যাকগ্রাউন্ড অডিও নিয়ন্ত্রণ"));
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private PendingIntent actionIntent(String action, int code) {
        Intent i = new Intent(this, PlaybackService.class).setAction(action);
        return PendingIntent.getService(this, code, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private Bitmap albumArt(MediaItem item) {
        if (item == null || item.albumId <= 0) return null;
        try {
            Uri art = Uri.parse("content://media/external/audio/albumart/" + item.albumId);
            InputStream in = getContentResolver().openInputStream(art);
            if (in == null) return null;
            Bitmap b = BitmapFactory.decodeStream(in);
            in.close();
            return b;
        } catch (Exception e) { return null; }
    }

    private void showNotification() {
        MediaItem item = currentItem();
        String title = item == null ? "VM Player" : item.title;
        String artist = item == null ? "" : item.artist;
        Intent open = new Intent(this, isHandoff ? MainActivity.class : MusicActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent contentPi = PendingIntent.getActivity(this, 99, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, "playback");
        else b = new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(artist)
                .setContentIntent(contentPi)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(isPlaying())
                .addAction(new Notification.Action.Builder(null, Lang.tr("আগের"), actionIntent(ACTION_PREV, 1)).build())
                .addAction(new Notification.Action.Builder(null,
                        isPlaying() ? Lang.tr("থামাও") : Lang.tr("চালাও"), actionIntent(ACTION_TOGGLE, 2)).build())
                .addAction(new Notification.Action.Builder(null, Lang.tr("পরের"), actionIntent(ACTION_NEXT, 3)).build())
                .addAction(new Notification.Action.Builder(null, Lang.tr("বন্ধ"), actionIntent(ACTION_STOP, 4)).build());
        Bitmap art = albumArt(item);
        if (art != null) b.setLargeIcon(art);
        if (session != null) {
            b.setStyle(new Notification.MediaStyle()
                    .setMediaSession(session.getSessionToken())
                    .setShowActionsInCompactView(0, 1, 2));
        }
        Notification n = b.build();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(1001, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(1001, n);
            }
        } catch (Exception e) {
            try { startForeground(1001, n); } catch (Exception ignored) {}
        }
        updateSessionMetadata(item, art);
    }

    private void updateSessionMetadata(MediaItem item, Bitmap art) {
        if (session == null || item == null) return;
        MediaMetadata.Builder mb = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, item.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, item.artist)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, getDuration());
        if (art != null) mb.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art);
        session.setMetadata(mb.build());
    }

    private void updateSessionState() {
        if (session == null) return;
        long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_STOP
                | PlaybackState.ACTION_PLAY_FROM_MEDIA_ID
                | PlaybackState.ACTION_PLAY_FROM_SEARCH
                | PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM;
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(actions)
                .setState(isPlaying() ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                        getPosition(), isPlaying() ? 1f : 0f)
                .setActiveQueueItemId(index)
                .build());
    }

    private void notifyChanged() {
        if (listener != null) listener.onChanged();
        updateSessionQueue();
        MusicWidgetProvider.updateAll(this);
    }

    /**
     * Album art was edited in the file (v2.7): rebuild the
     * notification large icon + media-session metadata from
     * MediaStore and refresh listener/widget. Playback untouched.
     */
    public void refreshArtwork() {
        try {
            if (currentItem() != null) showNotification();
        } catch (Throwable ignored) {}
        notifyChanged();
    }

    /** Expose current queue to Android Auto / lock-screen controllers. */
    private void updateSessionQueue() {
        if (session == null) return;
        try {
            if (queue.isEmpty() || isHandoff) {
                session.setQueue(null);
                session.setQueueTitle(null);
                return;
            }
            ArrayList<MediaSession.QueueItem> items = new ArrayList<>();
            for (int i = 0; i < queue.size(); i++) {
                MediaItem m = queue.get(i);
                MediaDescription.Builder db = new MediaDescription.Builder()
                        .setMediaId(m.uri)
                        .setTitle(m.title)
                        .setSubtitle(m.artist);
                if (m.albumId > 0) {
                    db.setIconUri(Uri.parse(
                            "content://media/external/audio/albumart/" + m.albumId));
                }
                items.add(new MediaSession.QueueItem(db.build(), i));
            }
            session.setQueue(items);
            session.setQueueTitle(Lang.tr("Queue"));
        } catch (Exception ignored) {}
    }

    @Override
    public void onDestroy() {
        abHandler.removeCallbacks(abRunnable);
        cancelCrossfade();
        cancelNext();
        if (sleepRunnable != null) sleepHandler.removeCallbacks(sleepRunnable);
        try { if (noisyReceiver != null) unregisterReceiver(noisyReceiver); }
        catch (Exception ignored) {}
        releasePlayer();
        if (session != null) { session.setActive(false); session.release(); }
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
