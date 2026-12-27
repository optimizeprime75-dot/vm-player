package app.zenplay.player;

import android.graphics.Color;

/** v3.4 customization data: 12 UI themes, 120 accent colors, 44 languages. */
public class Customize {
    // id, display name (English canonical, translated via Lang), bg, surface, surface2, text, muted, border
    public static final String[][] THEMES = {
        {"midnight", "Midnight", "#0B0B10", "#17171F", "#1F1F2A", "#FFFFFF", "#9A9AA5", "#262633"},
        {"amoled", "AMOLED Black", "#000000", "#0A0A0A", "#161616", "#FFFFFF", "#8E8E99", "#1E1E1E"},
        {"neon", "Neon Ring", "#04040E", "#101024", "#1B1B38", "#FFFFFF", "#A5A5D6", "#2E2E5C"},
        {"ocean", "Ocean", "#04121E", "#0A2233", "#12314A", "#FFFFFF", "#9FC3D9", "#1D425F"},
        {"sunset", "Sunset", "#1D0B12", "#2E1420", "#3F1D2C", "#FFF5F0", "#D9A8B6", "#55283C"},
        {"forest", "Forest", "#07140C", "#10231A", "#183324", "#F2FFF5", "#A8C9B2", "#244A33"},
        {"royal", "Royal Purple", "#140826", "#221040", "#2F1857", "#FFFFFF", "#C4AEE8", "#42236E"},
        {"crimson", "Crimson", "#180608", "#2A0E12", "#3A151C", "#FFF5F5", "#D9A3AB", "#52202A"},
        {"golden", "Golden", "#171106", "#28200E", "#382D15", "#FFF9EC", "#D6C08F", "#4D3E1C"},
        {"sakura", "Sakura Pink", "#1C0E16", "#2E1826", "#3F2234", "#FFF5FA", "#DCAEC6", "#552F47"},
        {"ice", "Ice Light", "#EDF5FA", "#FFFFFF", "#DCEBF4", "#10222E", "#4E6B7A", "#C3D9E6"},
        {"paper", "Paper Light", "#F7F3EA", "#FFFDF7", "#EFE7D8", "#241D12", "#6B5F4C", "#E0D4BE"},
    };

    public static String migrateTheme(String old) {
        if (old == null) return "midnight";
        switch (old) {
            case "dark": return "midnight";
            case "light": return "ice";
            case "amoled": return "amoled";
            default:
                for (String[] t : THEMES) if (t[0].equals(old)) return old;
                return "midnight";
        }
    }

    public static String[] theme(String id) {
        for (String[] t : THEMES) if (t[0].equals(id)) return t;
        return THEMES[0];
    }

    public static final String[] COLOR_GROUPS = {
        "Reds", "Oranges", "Yellows", "Greens", "Teals",
        "Blues", "Purples", "Pinks", "Browns", "Neutrals"};

    public static final String[][] COLOR_HEX = {
        {"#EF4444","#DC2626","#B91C1C","#F87171","#E11D48","#BE123C","#FF3B30","#C0392B","#E74C3C","#922B21","#F1948A","#7B241C"},
        {"#FF7A1A","#F97316","#EA580C","#FB923C","#FF8C42","#E67E22","#D35400","#F39C12","#FF6B35","#CA6F1E","#F5B041","#A04000"},
        {"#FACC15","#EAB308","#FDE047","#F1C40F","#D4AC0D","#F9E79F","#B7950B","#FFD60A","#E9C46A","#D9A441","#F4D03F","#9A7D0A"},
        {"#22C55E","#16A34A","#15803D","#4ADE80","#2ECC71","#27AE60","#1E8449","#82E0AA","#00A86B","#145A32","#A3E635","#65A30D"},
        {"#14B8A6","#0D9488","#2DD4BF","#1ABC9C","#17A589","#148F77","#76D7C4","#00BFA6","#00897B","#26A69A","#4DB6AC","#00695C"},
        {"#3B82F6","#2563EB","#1D4ED8","#60A5FA","#3498DB","#2980B9","#1A5276","#85C1E9","#00A8E8","#0077B6","#023E8A","#90E0EF"},
        {"#A855F7","#9333EA","#7E22CE","#C084FC","#8E44AD","#6C3483","#BB8FCE","#5B2C6F","#7B2CBF","#9D4EDD","#E0AAFF","#3C096C"},
        {"#EC4899","#DB2777","#F472B6","#FF5D8F","#E84393","#C2185B","#F8BBD0","#FF8FA3","#D6336C","#A4133C","#FFB3C6","#590D22"},
        {"#A0522D","#8B4513","#6F4E37","#BC8F8F","#795548","#5D4037","#D7CCC8","#4E342E","#A1887F","#3E2723","#B08968","#7F5539"},
        {"#FFFFFF","#E5E7EB","#9CA3AF","#6B7280","#4B5563","#374151","#1F2937","#111827","#000000","#B0BEC5","#78909C","#455A64"},
    };

    public static int colorCount() {
        int n = 0;
        for (String[] g : COLOR_HEX) n += g.length;
        return n;
    }

    /** Old named accents migrate to their hex. */
    public static String migrateAccent(String old) {
        if (old == null) return "#FF7A1A";
        switch (old) {
            case "orange": return "#FF7A1A";
            case "green": return "#22C55E";
            case "blue": return "#3B82F6";
            case "purple": return "#A855F7";
            case "red": return "#EF4444";
            default:
                return parseHex(old) != null ? normalizeHex(old) : "#FF7A1A";
        }
    }

    /** Parse #RGB / #RRGGBB / RRGGBB; null when invalid. */
    public static Integer parseHex(String s) {
        if (s == null) return null;
        String h = s.trim();
        if (h.startsWith("#")) h = h.substring(1);
        if (h.length() == 3) {
            StringBuilder b = new StringBuilder();
            for (char c : h.toCharArray()) { b.append(c); b.append(c); }
            h = b.toString();
        }
        if (h.length() != 6) return null;
        try {
            return Color.rgb(Integer.parseInt(h.substring(0, 2), 16),
                    Integer.parseInt(h.substring(2, 4), 16),
                    Integer.parseInt(h.substring(4, 6), 16));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static String normalizeHex(String s) {
        Integer c = parseHex(s);
        if (c == null) return "#FF7A1A";
        return String.format("#%06X", c & 0xFFFFFF);
    }

    public static String hexOf(int color) {
        return String.format("#%06X", color & 0xFFFFFF);
    }

    /** Black or white text, whichever contrasts better on the color. */
    public static int onColor(int color) {
        double lum = luminance(color);
        double withBlack = (lum + 0.05) / 0.05;
        double withWhite = 1.05 / (lum + 0.05);
        return withBlack >= withWhite ? Color.BLACK : Color.WHITE;
    }

    public static double luminance(int color) {
        double r = channel(Color.red(color));
        double g = channel(Color.green(color));
        double b = channel(Color.blue(color));
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double channel(int v) {
        double s = v / 255.0;
        return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    public static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        double hi = Math.max(la, lb), lo = Math.min(la, lb);
        return (hi + 0.05) / (lo + 0.05);
    }

    // code, native name, English name
    public static final String[][] LANGUAGES = {
        {"en", "English", "English"},
        {"bn", "বাংলা", "Bangla"},
        {"hi", "हिन्दी", "Hindi"},
        {"ur", "اردو", "Urdu"},
        {"ar", "العربية", "Arabic"},
        {"es", "Español", "Spanish"},
        {"fr", "Français", "French"},
        {"de", "Deutsch", "German"},
        {"pt", "Português", "Portuguese"},
        {"ru", "Русский", "Russian"},
        {"ja", "日本語", "Japanese"},
        {"ko", "한국어", "Korean"},
        {"zh", "简体中文", "Chinese (Simplified)"},
        {"id", "Bahasa Indonesia", "Indonesian"},
        {"tr", "Türkçe", "Turkish"},
        {"it", "Italiano", "Italian"},
        {"nl", "Nederlands", "Dutch"},
        {"pl", "Polski", "Polish"},
        {"vi", "Tiếng Việt", "Vietnamese"},
        {"th", "ไทย", "Thai"},
        {"ms", "Bahasa Melayu", "Malay"},
        {"fil", "Filipino", "Filipino"},
        {"fa", "فارسی", "Persian"},
        {"ta", "தமிழ்", "Tamil"},
        {"te", "తెలుగు", "Telugu"},
        {"mr", "मराठी", "Marathi"},
        {"gu", "ગુજરાતી", "Gujarati"},
        {"pa", "ਪੰਜਾਬੀ", "Punjabi"},
        {"kn", "ಕನ್ನಡ", "Kannada"},
        {"ml", "മലയാളം", "Malayalam"},
        {"ne", "नेपाली", "Nepali"},
        {"si", "සිංහල", "Sinhala"},
        {"my", "မြန်မာ", "Burmese"},
        {"km", "ខ្មែរ", "Khmer"},
        {"uk", "Українська", "Ukrainian"},
        {"ro", "Română", "Romanian"},
        {"cs", "Čeština", "Czech"},
        {"el", "Ελληνικά", "Greek"},
        {"sv", "Svenska", "Swedish"},
        {"no", "Norsk", "Norwegian"},
        {"da", "Dansk", "Danish"},
        {"fi", "Suomi", "Finnish"},
        {"hu", "Magyar", "Hungarian"},
        {"he", "עברית", "Hebrew"},
    };

    public static boolean isRtl(String code) {
        return "ar".equals(code) || "ur".equals(code)
                || "fa".equals(code) || "he".equals(code);
    }

    public static String[] language(String code) {
        for (String[] l : LANGUAGES) if (l[0].equals(code)) return l;
        return LANGUAGES[0];
    }

    public static boolean isKnownLanguage(String code) {
        for (String[] l : LANGUAGES) if (l[0].equals(code)) return true;
        return false;
    }
}
