package app.zenplay.player;

import java.util.Locale;

/**
 * HEVC (H.265) engine routing, v3.6.2. Pure logic, no Android
 * types, so the routing table is desktop-testable.
 *
 * v4.2.6 (user choice 2026-12-27): Auto HEVC goes straight to
 * Power on EVERY tier (flagship too, any container) - the
 * Built-in software HEVC path repeatedly froze/black-screened
 * on the A04s class while Power plays it smooth, and the movie
 * must not be gambled on a Built-in attempt. Explicit Built-in
 * still uses the own SW decoder unchanged; explicit Power
 * unchanged. H.264/AV1/VP9 never re-routed here.
 */
public final class HevcRoute {
    private HevcRoute() {}

    /** Filename/title hint: HEVC, x265, H265, H.265 as a token. */
    public static boolean nameHintsHevc(String name) {
        if (name == null || name.isEmpty()) return false;
        String s = name.toLowerCase(Locale.US);
        return containsToken(s, "hevc") || containsToken(s, "x265")
                || containsToken(s, "h265") || containsToken(s, "h.265");
    }

    private static boolean containsToken(String s, String token) {
        int i = s.indexOf(token);
        while (i >= 0) {
            char before = i == 0 ? ' ' : s.charAt(i - 1);
            int end = i + token.length();
            char after = end >= s.length() ? ' ' : s.charAt(end);
            if (!Character.isLetterOrDigit(before)
                    && !Character.isLetterOrDigit(after)) return true;
            i = s.indexOf(token, i + 1);
        }
        return false;
    }

    /** Lowercase extension without dot, "" when none. */
    public static String extension(String name) {
        if (name == null) return "";
        String s = name;
        int q = s.indexOf('?');
        if (q > 0) s = s.substring(0, q);
        int slash = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\'));
        if (slash >= 0) s = s.substring(slash + 1);
        int dot = s.lastIndexOf('.');
        if (dot < 0 || dot == s.length() - 1) return "";
        return s.substring(dot + 1).toLowerCase(Locale.US);
    }

    public static boolean isMp4Family(String ext) {
        return "mp4".equals(ext) || "m4v".equals(ext) || "mov".equals(ext);
    }

    /**
     * Synchronous pre-route (before Built-in starts), from the
     * filename hint alone: HEVC/x265 hint in ANY container goes
     * straight to Power in Auto, every tier, no Built-in attempt.
     */
    public static boolean powerUpFrontByName(String name) {
        return nameHintsHevc(name);
    }

    /**
     * Probe-based route once the real video codec mime is known
     * (filename had no hint): HEVC in any container switches to
     * Power in Auto, every tier.
     */
    public static boolean powerAfterProbe(String videoMime) {
        return videoMime != null
                && "video/hevc".equalsIgnoreCase(videoMime.trim());
    }

    /**
     * v4.0.2 unsupported-audio decision (AC3/EAC3/DTS with no
     * phone decoder, common in dual-audio HEVC MKV): when the
     * video is HEVC playing in Built-in through the own software
     * decoder, unsupported audio must not push the whole video
     * to Power or an error dialog - keep Built-in, select a
     * supported audio track if one exists, else play silent
     * with a notice. Non-HEVC keeps the v3.2 Auto-to-Power
     * behaviour so AC3 sound is preserved there.
     * Returns true = keep Built-in (handle audio in place).
     */
    public static boolean keepBuiltinForUnsupportedAudio(
            boolean videoIsHevc, boolean ownHevcDecoder) {
        return videoIsHevc && ownHevcDecoder;
    }
}
