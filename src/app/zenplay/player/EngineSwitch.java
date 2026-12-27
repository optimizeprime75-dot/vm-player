package app.zenplay.player;

import android.content.Context;

/**
 * Safe video-engine switching (v3.0).
 *
 * Before v3.0 a switch could crash or wedge the app:
 *  - Power -> Built-in had no guard, so the watchdog, the error event
 *    and a More-menu tap could each start a new player activity.
 *  - libVLC was stopped/released synchronously on the UI thread in
 *    onDestroy while the next player was already starting; switching
 *    straight back created a second LibVLC while the first was still
 *    tearing down natively.
 *  - The safe-mode marker (powerInitInProgress) stayed set when the
 *    user switched away before the first Playing event, so the next
 *    Auto launch wrongly forced the Built-in player.
 *  - Position was kept, but paused state, speed, the external
 *    subtitle file and its delay were all lost on a switch.
 *
 * This holder serialises switches (one at a time, debounced), carries
 * the playback state across, and serialises LibVLC create/release on
 * one lock so rapid back-and-forth switching cannot overlap native
 * teardown with native startup.
 */
public class EngineSwitch {

    /** Playback state carried from one engine to the other. */
    public static class State {
        public long positionMs = 0;
        public boolean paused = false;
        public float speed = 1f;
        public String subtitleUri = null;   // external subtitle file, if any
        public long subtitleDelayMs = 0;
        public String audioTrackName = null; // best-effort track restore
        public String subTrackName = null;
        public long createdAtMs = 0;
    }

    private static State pending;
    /** When the current switch began (switch-time debug log). */
    public static volatile long switchStartedAtMs = 0;
    private static long lastSwitchAtMs = 0;
    private static boolean switching = false;

    /** Serialises LibVLC creation vs release across activity instances. */
    public static final java.util.concurrent.locks.ReentrantLock VLC_LOCK =
            new java.util.concurrent.locks.ReentrantLock();

    /**
     * Claim a switch. Returns false when a switch is already running
     * or one happened within the debounce window, so double taps and
     * racing error/watchdog callbacks cannot stack player activities.
     */
    public static synchronized boolean begin(Context ctx, String from, String to) {
        long now = System.currentTimeMillis();
        if (switching || now - lastSwitchAtMs < 1200) {
            CrashLog.note(ctx, "engine switch ignored (already switching): "
                    + from + " -> " + to);
            return false;
        }
        switching = true;
        lastSwitchAtMs = now;
        switchStartedAtMs = now;
        CrashLog.note(ctx, "engine switch: " + from + " -> " + to);
        return true;
    }

    public static synchronized void end() {
        switching = false;
    }

    public static synchronized void put(State s) {
        s.createdAtMs = System.currentTimeMillis();
        pending = s;
    }

    /** Take the pending state once; stale state (>30s) is dropped. */
    public static synchronized State take() {
        State s = pending;
        pending = null;
        if (s == null) return null;
        if (System.currentTimeMillis() - s.createdAtMs > 30000) return null;
        return s;
    }

    public static synchronized void clear() {
        pending = null;
        switching = false;
    }
}
