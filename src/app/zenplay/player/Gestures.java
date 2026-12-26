package app.zenplay.player;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Custom gesture settings (v2.1), shared by Built-in and Power players.
 * Defaults match the old fixed behaviour (double-tap 10s, normal
 * sensitivity, brightness/volume swipe on, horizontal seek off,
 * long-press boost off) so upgrades change nothing until the user opts in.
 */
public class Gestures {
    public int seekSec = 10;            // double-tap seek seconds
    public float sensitivity = 1f;      // swipe sensitivity multiplier
    public float longPressSpeed = 0f;   // 0 = off, else hold-to-boost speed
    public boolean horizSeek = false;   // horizontal swipe to seek
    public boolean brightVol = true;    // vertical brightness/volume swipe

    public static Gestures load(Context c) {
        Gestures g = new Gestures();
        SharedPreferences p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        g.seekSec = p.getInt("gestSeekSec", 10);
        if (g.seekSec != 5 && g.seekSec != 10 && g.seekSec != 15 && g.seekSec != 30) {
            g.seekSec = 10;
        }
        g.sensitivity = p.getFloat("gestSensitivity", 1f);
        if (g.sensitivity < 0.25f || g.sensitivity > 3f) g.sensitivity = 1f;
        g.longPressSpeed = p.getFloat("gestLongPressSpeed", 0f);
        if (g.longPressSpeed < 0f || g.longPressSpeed > 4f) g.longPressSpeed = 0f;
        g.horizSeek = p.getBoolean("gestHorizSeek", false);
        g.brightVol = p.getBoolean("gestBrightVol", true);
        return g;
    }

    /** Vertical swipe step threshold in dp, scaled by sensitivity. */
    public int stepDp() {
        return Math.max(6, Math.round(18f / sensitivity));
    }

    /** Scroll-start threshold in dp, scaled by sensitivity. */
    public int startDp() {
        return Math.max(8, Math.round(24f / sensitivity));
    }
}
