package app.zenplay.player;

import java.util.List;
import java.util.Locale;

/**
 * Per-video audio/subtitle track choice persistence (v4.0.2).
 * Pure logic, no Android types, desktop-testable.
 *
 * User report: select English, exit the app, reopen the same
 * dual-audio video and Hindi comes back. The choice is now
 * saved per file identity (uri/path + size/duration guard) as
 * language + ordinal + label, and re-applied when tracks are
 * enumerated on reopen, in both engines. Matching order:
 * language (+ ordinal among same-language tracks), then label,
 * then ordinal index; no match falls back to the default track
 * gracefully. Language codes are normalised across engines:
 * Built-in reports ISO codes (hin/eng), Power/VLC reports names
 * (Hindi/English) inside track labels.
 */
public final class TrackChoice {
    private TrackChoice() {}

    /** One enumerated track candidate. */
    public static final class Cand {
        public final String lang;   // code or name, may be ""
        public final String label;  // display label, may be ""
        public Cand(String lang, String label) {
            this.lang = lang == null ? "" : lang;
            this.label = label == null ? "" : label;
        }
    }

    /** Saved choice for one track type of one file. */
    public static final class Saved {
        public String lang = "";
        public String label = "";
        public int ordinal = -1;      // index among tracks of this type
        public int langOrdinal = -1;  // index among same-language tracks
        public boolean off = false;   // subtitle explicitly off
        public boolean isEmpty() {
            return !off && ordinal < 0
                    && lang.isEmpty() && label.isEmpty();
        }
    }

    /** Normalise a language code/name to a short canonical key. */
    public static String normLang(String s) {
        if (s == null) return "";
        String t = s.trim().toLowerCase(Locale.US);
        if (t.isEmpty() || "und".equals(t) || "unknown".equals(t)) return "";
        // Strip region/script suffixes: en-US, zh-Hans, pt_BR.
        int cut = t.length();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '-' || c == '_' || c == ' ' || c == '(') { cut = i; break; }
        }
        t = t.substring(0, cut);
        switch (t) {
            case "hin": case "hindi": return "hi";
            case "eng": case "english": return "en";
            case "ben": case "bengali": case "bangla": return "bn";
            case "urd": case "urdu": return "ur";
            case "tam": case "tamil": return "ta";
            case "tel": case "telugu": return "te";
            case "mal": case "malayalam": return "ml";
            case "kan": case "kannada": return "kn";
            case "mar": case "marathi": return "mr";
            case "guj": case "gujarati": return "gu";
            case "pan": case "punjabi": return "pa";
            case "ara": case "arabic": return "ar";
            case "spa": case "spanish": return "es";
            case "fra": case "fre": case "french": return "fr";
            case "deu": case "ger": case "german": return "de";
            case "por": case "portuguese": return "pt";
            case "rus": case "russian": return "ru";
            case "jpn": case "japanese": return "ja";
            case "kor": case "korean": return "ko";
            case "zho": case "chi": case "chinese": return "zh";
            case "ita": case "italian": return "it";
            case "ind": case "indonesian": return "id";
            case "tur": case "turkish": return "tr";
            case "vie": case "vietnamese": return "vi";
            case "tha": case "thai": return "th";
            default: return t.length() > 3 ? t.substring(0, 3) : t;
        }
    }

    /** Language key for a candidate: explicit lang, else label scan. */
    static String candLang(Cand c) {
        String n = normLang(c.lang);
        if (!n.isEmpty()) return n;
        // VLC labels look like "Hindi - [Hindi] ..." or
        // "Track 1 - [English]"; scan words for a known language.
        String label = c.label.toLowerCase(Locale.US);
        String[] names = {"hindi", "english", "bengali", "bangla",
                "urdu", "tamil", "telugu", "malayalam", "kannada",
                "marathi", "gujarati", "punjabi", "arabic",
                "spanish", "french", "german", "portuguese",
                "russian", "japanese", "korean", "chinese",
                "italian", "indonesian", "turkish", "vietnamese",
                "thai"};
        for (String name : names) {
            if (label.contains(name)) return normLang(name);
        }
        return "";
    }

    /** Build the Saved record for the track at {@code ordinal}. */
    public static Saved capture(List<Cand> tracks, int ordinal) {
        Saved s = new Saved();
        if (tracks == null || ordinal < 0 || ordinal >= tracks.size()) {
            return s;
        }
        Cand c = tracks.get(ordinal);
        s.lang = candLang(c);
        s.label = c.label;
        s.ordinal = ordinal;
        if (!s.lang.isEmpty()) {
            int lo = 0;
            for (int i = 0; i < ordinal; i++) {
                if (s.lang.equals(candLang(tracks.get(i)))) lo++;
            }
            s.langOrdinal = lo;
        }
        return s;
    }

    /**
     * Index of the candidate matching {@code saved}, or -1.
     * Language first (with same-language ordinal), then exact /
     * contained label, then plain ordinal.
     */
    public static int match(List<Cand> tracks, Saved saved) {
        if (tracks == null || tracks.isEmpty() || saved == null
                || saved.isEmpty() || saved.off) {
            return -1;
        }
        String wantLang = normLang(saved.lang);
        if (!wantLang.isEmpty()) {
            int seen = 0;
            int firstLang = -1;
            for (int i = 0; i < tracks.size(); i++) {
                if (wantLang.equals(candLang(tracks.get(i)))) {
                    if (firstLang < 0) firstLang = i;
                    if (saved.langOrdinal >= 0 && seen == saved.langOrdinal) {
                        return i;
                    }
                    seen++;
                }
            }
            if (firstLang >= 0) return firstLang;
        }
        String wantLabel = saved.label.trim().toLowerCase(Locale.US);
        if (!wantLabel.isEmpty()) {
            for (int i = 0; i < tracks.size(); i++) {
                String l = tracks.get(i).label.trim()
                        .toLowerCase(Locale.US);
                if (l.equals(wantLabel)) return i;
            }
            for (int i = 0; i < tracks.size(); i++) {
                String l = tracks.get(i).label.trim()
                        .toLowerCase(Locale.US);
                if (!l.isEmpty() && (l.contains(wantLabel)
                        || wantLabel.contains(l))) return i;
            }
        }
        if (saved.ordinal >= 0 && saved.ordinal < tracks.size()) {
            return saved.ordinal;
        }
        return -1;
    }

    /** Subtitle size choices (sp) shared by Settings + both players. */
    public static final int[] SUB_SIZES = {14, 18, 22, 26, 32, 40};

    /** Nearest offered size index for a stored value. */
    public static int subSizeIndex(int stored) {
        int best = 1;
        for (int i = 0; i < SUB_SIZES.length; i++) {
            if (Math.abs(SUB_SIZES[i] - stored)
                    < Math.abs(SUB_SIZES[best] - stored)) best = i;
        }
        return best;
    }

    /**
     * VLC --sub-text-scale percent for a stored sp size
     * (18sp = 100%, the old default; 40sp = 222%, clearly big).
     * Power/VLC renders subtitles itself and ignored the app
     * size setting entirely before v4.0.2.
     */
    public static int subTextScale(int sizeSp) {
        int s = sizeSp <= 0 ? 18 : sizeSp;
        // v4.0.4: stronger - 18 is already medium-large, so it
        // maps past 100%; 26 must read clearly BIG, 40 huge.
        return Math.max(60, Math.min(350, Math.round(s * 100f / 14f)));
    }

    /**
     * VLC freetype-fontsize: ABSOLUTE font size in video-frame
     * pixels. Bundled libVLC help (strings in libvlc.so):
     * "If set to something different than 0 this option will
     * override the relative font size." Scaled by frame height
     * so the on-screen proportion is resolution independent:
     * at 808p (Black Panther) 18->48px, 26->70px, 40->108px,
     * i.e. roughly 6% / 8.6% / 13% of frame height.
     */
    public static int freetypeFontSizePx(int sizeSp, int videoHeight) {
        int s = sizeSp <= 0 ? 18 : sizeSp;
        int h = videoHeight > 0 ? videoHeight : 808;
        return Math.max(24, Math.min(288, Math.round(h * s / 300f)));
    }

    /**
     * VLC freetype relative font size for a stored sp size.
     * ROOT CAUSE v4.0.3: Power used only --sub-text-scale, which
     * the bundled libVLC text renderer ignores for embedded
     * subtitles, so 40 stayed tiny (user screenshot). The option
     * VLC Android itself uses is freetype-rel-fontsize, where
     * SMALLER means BIGGER (19 small, 16 normal, 13 big, 10
     * huge). v4.0.4: user at 26 still saw small text, so the
     * whole ladder shifts much stronger - 18 is already past
     * VLC "big", 26 is well past "huge", 40 is enormous:
     * 14->16, 18->12, 22->9, 26->7, 32->6, 40->5.
     */
    public static int freetypeRelFontSize(int sizeSp) {
        int s = sizeSp <= 0 ? 18 : sizeSp;
        if (s <= 14) return 16;
        if (s <= 18) return 12;
        if (s <= 22) return 9;
        if (s <= 26) return 7;
        if (s <= 32) return 6;
        return 5;
    }

    /**
     * Identity guard: a saved choice applies only when the file
     * still looks like the same file. Unknown (0) size/duration
     * on either side does not block; a real mismatch does, so a
     * replaced file at the same uri never inherits a wrong track.
     */
    public static boolean identityMatches(long savedSize, long size,
                                          long savedDurMs, long durMs) {
        if (savedSize > 0 && size > 0 && savedSize != size) return false;
        if (savedDurMs > 0 && durMs > 0
                && Math.abs(savedDurMs - durMs) > 2000) return false;
        return true;
    }
}
