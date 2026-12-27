package app.zenplay.player;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Single source of truth for subtitle text size (v4.0.4).
 *
 * User log v4.0.3: diag showed subSize=18 although 26 was
 * selected - the chosen size was not reaching Power start.
 * Every read/write (Settings, both in-player panels, VLC
 * prewarm, Power start) now goes through here: one prefs file,
 * one key, synchronous commit() on selection (apply() could
 * lose the value if the process died before the async disk
 * write, e.g. during an engine restart), read-back verify,
 * and a diag note on every selection so the problem log shows
 * selection and Power start agreeing.
 */
public final class SubSize {
    public static final String PREFS = "settings";
    public static final String KEY = "subSize";
    public static final int DEFAULT = 18;

    private SubSize() {}

    public static int get(Context ctx) {
        int v = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY, DEFAULT);
        // Snap any legacy/odd stored value to an offered size.
        return TrackChoice.SUB_SIZES[TrackChoice.subSizeIndex(v)];
    }

    /** Save immediately (commit) and log selection + read-back. */
    public static int set(Context ctx, int size, String source) {
        int snapped = TrackChoice.SUB_SIZES[
                TrackChoice.subSizeIndex(size)];
        SharedPreferences p = ctx.getSharedPreferences(
                PREFS, Context.MODE_PRIVATE);
        boolean ok = p.edit().putInt(KEY, snapped).commit();
        int readBack = p.getInt(KEY, DEFAULT);
        CrashLog.note(ctx, "subtitle size selected: source=" + source
                + " requested=" + size + " saved=" + snapped
                + " commitOk=" + ok + " readBack=" + readBack);
        return readBack;
    }
}
