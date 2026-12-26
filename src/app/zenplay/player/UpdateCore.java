package app.zenplay.player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java update-check core (v3.1): no Android imports and no
 * org.json, so version comparison and GitHub release JSON parsing
 * can be unit-tested on a desktop JVM with sample payloads.
 *
 * The app asks GitHub for the latest release of
 * optimizeprime75-dot/vm-player, compares its tag (vX.Y[.Z]) with
 * the running version, and only offers the VMPlayer.apk asset.
 */
public final class UpdateCore {
    private UpdateCore() {}

    public static final String LATEST_URL =
            "https://api.github.com/repos/optimizeprime75-dot/vm-player/releases/latest";

    /** One downloadable release asset. */
    public static class Asset {
        public String name = "";
        public String url = "";       // browser_download_url
        public long size = -1;
        public String digest = "";    // e.g. "sha256:abc..." when present
    }

    /** Parsed GitHub "latest release" answer. */
    public static class Release {
        public String tag = "";       // e.g. "v3.1"
        public String version = "";   // tag without leading v
        public String name = "";
        public String notes = "";     // release body (markdown)
        public boolean prerelease = false;
        public boolean draft = false;
        public Asset apk = null;      // chosen .apk asset, or null
    }

    // ---------- Version comparison ----------

    /**
     * Compare two dotted versions ("3.1", "v3.1.0", "3.2-beta1").
     * Returns negative/zero/positive like Comparable. A prerelease
     * suffix sorts before the plain release ("3.1-beta" < "3.1").
     * Unparseable input compares as 0.0 so it never looks newer.
     */
    public static int compareVersions(String a, String b) {
        int[] pa = parseVersion(a);
        int[] pb = parseVersion(b);
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int x = i < pa.length ? pa[i] : 0;
            int y = i < pb.length ? pb[i] : 0;
            if (x != y) return x < y ? -1 : 1;
        }
        boolean preA = isPrerelease(a), preB = isPrerelease(b);
        if (preA && !preB) return -1;
        if (!preA && preB) return 1;
        if (preA && preB) return prereleaseOf(a).compareTo(prereleaseOf(b));
        return 0;
    }

    /** True when {@code candidate} is strictly newer than {@code current}. */
    public static boolean isNewer(String candidate, String current) {
        if (candidate == null || candidate.trim().isEmpty()) return false;
        return compareVersions(candidate, current) > 0;
    }

    private static int[] parseVersion(String v) {
        if (v == null) return new int[]{0};
        String s = v.trim().toLowerCase(Locale.US);
        if (s.startsWith("v")) s = s.substring(1);
        int dash = s.indexOf('-');
        if (dash >= 0) s = s.substring(0, dash);
        int plus = s.indexOf('+');
        if (plus >= 0) s = s.substring(0, plus);
        if (s.isEmpty()) return new int[]{0};
        String[] parts = s.split("\\.");
        List<Integer> out = new ArrayList<>();
        for (String part : parts) {
            String digits = "";
            for (int i = 0; i < part.length(); i++) {
                char c = part.charAt(i);
                if (c >= '0' && c <= '9') digits += c; else break;
            }
            if (digits.isEmpty()) return new int[]{0};
            try { out.add(Integer.parseInt(digits)); }
            catch (NumberFormatException e) { return new int[]{0}; }
        }
        int[] r = new int[out.size()];
        for (int i = 0; i < r.length; i++) r[i] = out.get(i);
        return r;
    }

    private static boolean isPrerelease(String v) {
        if (v == null) return false;
        String s = v.trim().toLowerCase(Locale.US);
        if (s.startsWith("v")) s = s.substring(1);
        return s.contains("-");
    }

    private static String prereleaseOf(String v) {
        String s = v.trim().toLowerCase(Locale.US);
        int dash = s.indexOf('-');
        return dash >= 0 ? s.substring(dash + 1) : "";
    }

    /** "v3.1" -> "3.1"; anything else is returned trimmed. */
    public static String stripV(String tag) {
        if (tag == null) return "";
        String s = tag.trim();
        if (s.length() > 1 && (s.charAt(0) == 'v' || s.charAt(0) == 'V')
                && Character.isDigit(s.charAt(1))) s = s.substring(1);
        return s;
    }

    // ---------- GitHub release JSON parsing ----------

    /**
     * Parse a GitHub releases/latest JSON body. Returns null when
     * the payload has no usable tag (malformed / error answer).
     * The chosen asset is VMPlayer.apk when present, otherwise the
     * first .apk asset; source archives are never chosen.
     */
    public static Release parseRelease(String json) {
        if (json == null || json.trim().isEmpty()) return null;
        String tag = stringField(json, "tag_name", 0, json.length());
        if (tag == null || tag.trim().isEmpty()) return null;
        Release r = new Release();
        r.tag = tag.trim();
        r.version = stripV(r.tag);
        String name = stringField(json, "name", 0, json.length());
        r.name = name == null ? "" : name;
        String body = stringField(json, "body", 0, json.length());
        r.notes = body == null ? "" : body.trim();
        r.prerelease = boolField(json, "prerelease");
        r.draft = boolField(json, "draft");

        int assetsAt = json.indexOf("\"assets\"");
        if (assetsAt >= 0) {
            int arrStart = json.indexOf('[', assetsAt);
            int arrEnd = arrStart >= 0 ? matching(json, arrStart, '[', ']') : -1;
            if (arrStart >= 0 && arrEnd > arrStart) {
                Asset firstApk = null;
                int i = arrStart;
                while (i < arrEnd) {
                    int objStart = json.indexOf('{', i);
                    if (objStart < 0 || objStart >= arrEnd) break;
                    int objEnd = matching(json, objStart, '{', '}');
                    if (objEnd < 0 || objEnd > arrEnd) break;
                    Asset a = parseAsset(json, objStart, objEnd);
                    if (a != null && a.name.toLowerCase(Locale.US).endsWith(".apk")
                            && !a.url.isEmpty()) {
                        if (a.name.equalsIgnoreCase("VMPlayer.apk")) { r.apk = a; break; }
                        if (firstApk == null) firstApk = a;
                    }
                    i = objEnd + 1;
                }
                if (r.apk == null) r.apk = firstApk;
            }
        }
        return r;
    }

    private static Asset parseAsset(String json, int from, int to) {
        String name = stringField(json, "name", from, to);
        String url = stringField(json, "browser_download_url", from, to);
        if (name == null || url == null) return null;
        Asset a = new Asset();
        a.name = name;
        a.url = url;
        a.size = longField(json, "size", from, to);
        String digest = stringField(json, "digest", from, to);
        a.digest = digest == null ? "" : digest.trim();
        return a;
    }

    /** Expected SHA-256 hex from an asset digest, or "" if none. */
    public static String sha256Of(Asset a) {
        if (a == null || a.digest == null) return "";
        String d = a.digest.trim().toLowerCase(Locale.US);
        if (d.startsWith("sha256:")) d = d.substring("sha256:".length());
        if (d.length() != 64) return "";
        for (int i = 0; i < d.length(); i++) {
            char c = d.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) return "";
        }
        return d;
    }

    // Minimal JSON field readers: enough for the GitHub release
    // shape, string-escape aware, no external dependency.

    static String stringField(String json, String key, int from, int to) {
        int at = findKey(json, key, from, to);
        if (at < 0) return null;
        int i = skipWs(json, at);
        if (i >= to || json.charAt(i) != '"') return null; // null / non-string
        StringBuilder b = new StringBuilder();
        i++;
        while (i < to) {
            char c = json.charAt(i);
            if (c == '"') return b.toString();
            if (c == '\\' && i + 1 < to) {
                char e = json.charAt(++i);
                switch (e) {
                    case 'n': b.append('\n'); break;
                    case 't': b.append('\t'); break;
                    case 'r': b.append('\r'); break;
                    case 'b': b.append('\b'); break;
                    case 'f': b.append('\f'); break;
                    case 'u':
                        if (i + 4 < to) {
                            try {
                                b.append((char) Integer.parseInt(
                                        json.substring(i + 1, i + 5), 16));
                                i += 4;
                            } catch (NumberFormatException ex) { b.append('u'); }
                        } else b.append('u');
                        break;
                    default: b.append(e); break; // \" \\ \/ and friends
                }
                i++;
                continue;
            }
            b.append(c);
            i++;
        }
        return null; // unterminated
    }

    static long longField(String json, String key, int from, int to) {
        int at = findKey(json, key, from, to);
        if (at < 0) return -1;
        int i = skipWs(json, at);
        long v = 0;
        boolean any = false;
        while (i < to && json.charAt(i) >= '0' && json.charAt(i) <= '9') {
            v = v * 10 + (json.charAt(i) - '0');
            any = true;
            i++;
        }
        return any ? v : -1;
    }

    static boolean boolField(String json, String key) {
        int at = findKey(json, key, 0, json.length());
        if (at < 0) return false;
        int i = skipWs(json, at);
        return json.startsWith("true", i);
    }

    /** Index just past `"key":` within [from,to), or -1. */
    private static int findKey(String json, String key, int from, int to) {
        String needle = "\"" + key + "\"";
        int i = from;
        while (i < to) {
            int at = json.indexOf(needle, i);
            if (at < 0 || at + needle.length() > to) return -1;
            int j = skipWs(json, at + needle.length());
            if (j < to && json.charAt(j) == ':') return j + 1;
            i = at + needle.length();
        }
        return -1;
    }

    private static int skipWs(String s, int i) {
        while (i < s.length() && (s.charAt(i) == ' ' || s.charAt(i) == '\t'
                || s.charAt(i) == '\n' || s.charAt(i) == '\r')) i++;
        return i;
    }

    /** Index of the closing bracket matching the opener at {@code start}. */
    private static int matching(String json, int start, char open, char close) {
        int depth = 0;
        boolean inStr = false;
        for (int i = start; i < json.length(); i++) {
            char c = json.charAt(i);
            if (inStr) {
                if (c == '\\') i++;
                else if (c == '"') inStr = false;
                continue;
            }
            if (c == '"') inStr = true;
            else if (c == open) depth++;
            else if (c == close) {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }
}
