package app.zenplay.player;

import java.util.Locale;

/**
 * HEVC (H.265) engine routing, v3.6.2. Pure logic, no Android
 * types, so the routing table is desktop-testable.
 *
 * Why: on the user's phone the Built-in (Media3/MediaCodec) engine
 * cannot play HEVC inside MKV (Black Panther 1080p HEVC MKV,
 * 2026-12-27) - black/broken picture - while the Power (VLC)
 * engine decodes it fine. Whether Built-in HEVC works depends on
 * the phone's codec, so Auto routes the risky combination
 * (HEVC in MKV or another non-MP4 container) straight to Power,
 * and only tries Built-in for HEVC in MP4/MOV where hardware
 * decoders are commonly advertised, with the no-frame watchdog
 * as the safety net. H.264/AV1/VP9 are never re-routed here.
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
     * filename hint alone: HEVC hint outside an MP4-family
     * container goes straight to Power. MP4-family HEVC is tried
     * in Built-in first (hardware decoder commonly present).
     */
    public static boolean powerUpFrontByName(String name) {
        return powerUpFrontByName(name, false);
    }

    /**
     * v4.0: with VM Player's own HEVC software decoder inside
     * Built-in, HEVC no longer needs Power up front at all.
     * Power stays the fallback for errors / heavy frame drops.
     */
    public static boolean powerUpFrontByName(String name,
                                             boolean ownHevcDecoder) {
        if (ownHevcDecoder) return false;
        return nameHintsHevc(name) && !isMp4Family(extension(name));
    }

    /**
     * Probe-based route once the real video codec mime is known
     * (MediaExtractor track format). hevcMime = "video/hevc".
     * Returns true when Auto should switch to Power: HEVC in a
     * non-MP4 container always; HEVC in MP4 only when the phone
     * has no decoder for the format at all.
     */
    public static boolean powerAfterProbe(String videoMime, String name,
                                          boolean hasDecoderForFormat) {
        return powerAfterProbe(videoMime, name, hasDecoderForFormat, false);
    }

    public static boolean powerAfterProbe(String videoMime, String name,
                                          boolean hasDecoderForFormat,
                                          boolean ownHevcDecoder) {
        if (ownHevcDecoder) return false;
        if (videoMime == null
                || !"video/hevc".equalsIgnoreCase(videoMime.trim())) {
            return false;
        }
        if (!isMp4Family(extension(name))) return true;
        return !hasDecoderForFormat;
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
