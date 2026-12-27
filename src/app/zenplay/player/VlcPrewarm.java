package app.zenplay.player;

import android.content.Context;

import org.videolan.libvlc.LibVLC;

import java.util.ArrayList;

/**
 * libVLC pre-warm (v3.6.2): creating LibVLC cold (native library
 * load + module init) was the slow part of switching to the Power
 * engine - the user felt lag/freeze on every switch. One instance
 * is created lazily on a background thread when a video is likely
 * (library open in Auto/Power mode, or Built-in playback started
 * in Auto), and the Power player takes ownership of it, so the
 * switch goes straight to MediaPlayer + play.
 *
 * Safety: creation serialises on EngineSwitch.VLC_LOCK like every
 * other LibVLC create/release (v3.0 crash fix), an unused instance
 * is released after a few minutes so it does not sit in memory,
 * and a failed pre-warm simply leaves the cold path in place.
 */
public final class VlcPrewarm {
    private static LibVLC held;
    private static String heldAout;
    private static boolean warming;
    private static long heldSinceMs;

    private VlcPrewarm() {}

    public static ArrayList<String> options(Context ctx) {
        return options(ctx, false);
    }

    /** plain=true: no subtitle-size options at all (v4.0.4
     *  Power-regression retry - playback first, size second). */
    public static ArrayList<String> options(Context ctx, boolean plain) {
        ArrayList<String> options = new ArrayList<>();
        options.add("--no-video-title-show");
        options.add("--network-caching=2000");
        options.add("--subsdec-encoding=UTF-8");
        // v4.0.2: VLC renders subtitles itself; without this the
        // app subtitle-size setting did nothing in Power engine.
        if (!plain) {
            int subSize = SubSize.get(ctx);
            options.add("--freetype-rel-fontsize="
                    + TrackChoice.freetypeRelFontSize(subSize));
            options.add("--sub-text-scale="
                    + TrackChoice.subTextScale(subSize));
        }
        // v4.0.8: no background behind subtitles (user) in
        // ANY mode incl. plain retry; thin outline/shadow only.
        options.add("--freetype-background-opacity=0");
        options.add("--freetype-background-color=0");
        options.add("--freetype-outline-thickness=2");
        options.add("--freetype-shadow-opacity=180");
        String aout = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
                .getString("aout", "auto");
        if ("aaudio".equals(aout)) options.add("--aout=aaudio");
        else if ("opensles".equals(aout)) options.add("--aout=opensles");
        return options;
    }

    private static String aoutOf(Context ctx) {
        // Staleness key: audio output + subtitle size both bake
        // into the LibVLC options, so either change must not
        // hand over a pre-warmed instance with old values.
        android.content.SharedPreferences p = ctx.getSharedPreferences(
                "settings", Context.MODE_PRIVATE);
        return p.getString("aout", "auto")
                + "|" + SubSize.get(ctx);
    }

    /** Start warming in the background if not already warm/warming. */
    public static synchronized void warm(Context ctx) {
        if (held != null || warming) return;
        warming = true;
        final Context app = ctx.getApplicationContext();
        final String aout = aoutOf(app);
        Thread t = new Thread(() -> {
            LibVLC vlc = null;
            boolean lockHeld = false;
            try {
                lockHeld = EngineSwitch.VLC_LOCK.tryLock(5,
                        java.util.concurrent.TimeUnit.SECONDS);
                vlc = new LibVLC(app, options(app));
            } catch (Throwable ignored) {
                vlc = null;
            } finally {
                if (lockHeld) EngineSwitch.VLC_LOCK.unlock();
            }
            synchronized (VlcPrewarm.class) {
                warming = false;
                if (vlc != null && held == null) {
                    held = vlc;
                    heldAout = aout;
                    heldSinceMs = System.currentTimeMillis();
                    scheduleExpiry();
                    return;
                }
            }
            if (vlc != null) releaseQuietly(vlc);
        }, "vlc-prewarm");
        t.setPriority(Thread.MIN_PRIORITY + 1);
        t.start();
    }

    /** Take the warm instance (ownership moves to the caller). */
    public static synchronized LibVLC take(Context ctx) {
        if (held == null) return null;
        if (!aoutOf(ctx).equals(heldAout)) {
            // Audio-output setting changed since warming: do not
            // hand over an instance built with stale options.
            LibVLC stale = held;
            held = null;
            heldAout = null;
            releaseQuietly(stale);
            return null;
        }
        LibVLC vlc = held;
        held = null;
        heldAout = null;
        return vlc;
    }

    private static void scheduleExpiry() {
        Thread t = new Thread(() -> {
            try { Thread.sleep(3 * 60 * 1000L); }
            catch (InterruptedException ignored) { return; }
            LibVLC stale = null;
            synchronized (VlcPrewarm.class) {
                if (held != null
                        && System.currentTimeMillis() - heldSinceMs
                                >= 3 * 60 * 1000L) {
                    stale = held;
                    held = null;
                    heldAout = null;
                }
            }
            if (stale != null) releaseQuietly(stale);
        }, "vlc-prewarm-expiry");
        t.setDaemon(true);
        t.start();
    }

    private static void releaseQuietly(final LibVLC vlc) {
        new Thread(() -> {
            EngineSwitch.VLC_LOCK.lock();
            try { vlc.release(); } catch (Throwable ignored) {}
            finally { EngineSwitch.VLC_LOCK.unlock(); }
        }, "vlc-prewarm-release").start();
    }
}
