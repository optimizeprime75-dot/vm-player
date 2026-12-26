package app.zenplay.player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * External subtitle parsing (SRT / ASS / SSA / VTT), pure Java with no
 * Android dependencies so it can be unit-tested on a desktop JVM and
 * shared by both players (v3.0). The Built-in player renders these
 * cues itself; the Power player hands the file to libVLC for rendering
 * but keeps the parsed cues for the dialogue list.
 */
public class Subtitles {

    public static class Cue {
        public long start; // ms
        public long end;   // ms
        public String text = "";
        public Cue() {}
        public Cue(long start, long end, String text) {
            this.start = start; this.end = end; this.text = text;
        }
    }

    /** Parse subtitle file lines; format auto-detected by content. */
    public static ArrayList<Cue> parse(List<String> lines) {
        ArrayList<Cue> out = new ArrayList<>();
        if (lines == null) return out;
        boolean isAss = false;
        for (String l : lines) {
            String t = l == null ? "" : l.trim();
            // Skip a UTF-8 BOM on the first line.
            if (t.startsWith("\uFEFF")) t = t.substring(1).trim();
            if (t.startsWith("[Script Info]") || t.startsWith("Dialogue:")
                    || t.startsWith("[Events]") || t.startsWith("[V4")) {
                isAss = true; break;
            }
            if (!t.isEmpty()) break;
        }
        if (isAss) parseAss(lines, out);
        else parseSrtVtt(lines, out);
        Collections.sort(out, (a, b) -> Long.compare(a.start, b.start));
        return out;
    }

    private static void parseAss(List<String> lines, ArrayList<Cue> out) {
        // Field order comes from the "Format:" line in [Events]; default
        // is Layer,Start,End,Style,Name,MarginL,MarginR,MarginV,Effect,Text.
        int startIdx = 1, endIdx = 2, textIdx = 9, fields = 10;
        for (String l : lines) {
            String t = l == null ? "" : l.trim();
            if (t.startsWith("Format:")) {
                String[] f = t.substring("Format:".length()).split(",");
                fields = f.length;
                for (int i = 0; i < f.length; i++) {
                    String name = f[i].trim().toLowerCase(Locale.US);
                    if (name.equals("start")) startIdx = i;
                    else if (name.equals("end")) endIdx = i;
                    else if (name.equals("text")) textIdx = i;
                }
            } else if (t.startsWith("Dialogue:")) {
                String[] parts = t.substring("Dialogue:".length())
                        .split(",", Math.max(fields, textIdx + 1));
                if (parts.length <= Math.max(startIdx, Math.max(endIdx, textIdx))) continue;
                long start = parseAssTime(parts[startIdx].trim());
                long end = parseAssTime(parts[endIdx].trim());
                String text = cleanAssText(parts[textIdx]);
                if (!text.isEmpty() && end > start) out.add(new Cue(start, end, text));
            }
            // "Comment:" lines are not dialogue - skipped.
        }
    }

    private static String cleanAssText(String raw) {
        return raw
                .replaceAll("\\{[^}]*\\}", "")      // override tags {\pos..} {\i1}
                .replace("\\N", "\n").replace("\\n", "\n")
                .replace("\\h", " ")
                .trim();
    }

    private static void parseSrtVtt(List<String> lines, ArrayList<Cue> out) {
        Cue cur = null;
        StringBuilder text = new StringBuilder();
        boolean inNote = false;
        for (String raw : lines) {
            String line = raw == null ? "" : raw.trim();
            if (line.startsWith("\uFEFF")) line = line.substring(1).trim();
            if (line.startsWith("WEBVTT")) continue;
            if (line.startsWith("NOTE") || line.startsWith("STYLE")
                    || line.startsWith("REGION")) { inNote = true; continue; }
            if (line.isEmpty()) {
                inNote = false;
                if (cur != null && text.length() > 0) {
                    cur.text = text.toString().trim();
                    if (!cur.text.isEmpty() && cur.end > cur.start) out.add(cur);
                    cur = null;
                    text = new StringBuilder();
                }
                continue;
            }
            if (inNote) continue;
            if (line.contains("-->")) {
                if (cur != null && text.length() > 0) {
                    cur.text = text.toString().trim();
                    if (!cur.text.isEmpty() && cur.end > cur.start) out.add(cur);
                }
                cur = new Cue();
                String[] parts = line.split("-->");
                cur.start = parseSrtTime(firstToken(parts[0]));
                cur.end = parts.length > 1
                        ? parseSrtTime(firstToken(parts[1])) : cur.start + 3000;
                text = new StringBuilder();
            } else if (cur != null && !line.matches("\\d+")) {
                String clean = line.replaceAll("<[^>]+>", "").trim();
                if (!clean.isEmpty()) {
                    if (text.length() > 0) text.append("\n");
                    text.append(clean);
                }
            }
            // Cue identifier lines before a timing line are ignored
            // (cur == null until the first "-->" line).
        }
        if (cur != null && text.length() > 0) {
            cur.text = text.toString().trim();
            if (!cur.text.isEmpty() && cur.end > cur.start) out.add(cur);
        }
    }

    private static String firstToken(String s) {
        String t = s.trim();
        int sp = t.indexOf(' ');
        return sp > 0 ? t.substring(0, sp) : t;
    }

    static long parseAssTime(String s) {
        try {
            String[] p = s.split(":");
            long h = Long.parseLong(p[0].trim());
            long m = Long.parseLong(p[1].trim());
            double sec = Double.parseDouble(p[2].trim());
            return (h * 3600 + m * 60) * 1000 + Math.round(sec * 1000);
        } catch (Exception e) { return 0; }
    }

    static long parseSrtTime(String s) {
        try {
            s = s.replace(',', '.');
            String[] p = s.split(":");
            if (p.length == 2) { // VTT mm:ss.mmm
                long m = Long.parseLong(p[0].trim());
                double sec = Double.parseDouble(p[1].trim());
                return m * 60000 + Math.round(sec * 1000);
            }
            long h = Long.parseLong(p[0].trim());
            long m = Long.parseLong(p[1].trim());
            double sec = Double.parseDouble(p[2].trim());
            return (h * 3600 + m * 60) * 1000 + Math.round(sec * 1000);
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * Index of the cue showing at effective time effMs (playback
     * position minus subtitle delay), or the last cue that started
     * before it, or -1 before the first cue. Binary search so the
     * dialogue list can follow playback on 2000+ cue files cheaply.
     */
    public static int indexAt(List<Cue> cues, long effMs) {
        if (cues == null || cues.isEmpty()) return -1;
        int lo = 0, hi = cues.size() - 1, ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (cues.get(mid).start <= effMs) { ans = mid; lo = mid + 1; }
            else hi = mid - 1;
        }
        return ans;
    }

    /** mm:ss (or h:mm:ss past an hour) for the dialogue list. */
    public static String fmtCueTime(long ms) {
        if (ms < 0) ms = 0;
        long s = ms / 1000;
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, sec);
        return String.format(Locale.US, "%02d:%02d", m, sec);
    }
}
