package app.zenplay.player;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Embedded subtitle extraction for the Built-in player (v4.0.5).
 *
 * Pure Java 8, no Android imports, so it can be unit-tested on a desktop
 * JVM. Reads through a random-access {@link Source}: only container
 * headers and the selected subtitle track's payloads are read, video /
 * audio payloads are skipped by seeking, so a 2-4 GB file costs a few
 * header reads plus the (small) subtitle blocks.
 *
 * Supported:
 *  - Matroska / WebM (EBML): Info TimestampScale, Tracks, Clusters with
 *    SimpleBlock and BlockGroup (+BlockDuration), Xiph / EBML / fixed
 *    lacing, unknown-size Segment and Cluster. Two-phase: the whole
 *    top level is scanned first (skipping cluster payloads), so Tracks
 *    appearing after Clusters still work. Text codecs S_TEXT/UTF8,
 *    S_TEXT/ASS, S_TEXT/SSA and S_TEXT/WEBVTT /
 *    D_WEBVTT/SUBTITLES are cleaned to plain text
 *    with '\n' line breaks. Image codecs (S_HDMV/PGS, S_VOBSUB, ...)
 *    are listed in {@link Result#subtitleTracks} but produce no cues
 *    and set {@link Result#error}.
 *  - MP4 / MOV: moov/trak with hdlr sbtl/text/subt (or an stsd entry of
 *    tx3g/text), mdhd timescale + language, stts (+ctts) timing and
 *    stsz/stsc/stco/co64 sample locations. Sample text is the uint16
 *    length-prefixed UTF-8 string; tx3g style boxes after the text are
 *    ignored.
 *
 * Defensive: malformed or truncated input yields an error string rather
 * than an exception (genuine Source I/O failures still propagate as
 * IOException), loops always advance or stop, cues are capped at
 * {@link #MAX_CUES} and any single payload read is capped.
 */
public class EmbeddedSubtitles {

    /** Random-access byte source (file, content resolver, ...). */
    public interface Source {
        long length() throws IOException;
        /** Read up to len bytes at pos; may return fewer. -1/0 = EOF. */
        int readAt(long pos, byte[] buf, int off, int len) throws IOException;
    }

    public static class Track {
        public int number;          // Matroska TrackNumber / MP4 track id
        public long uid;            // Matroska TrackUID / MP4 track id
        public int type;            // Matroska TrackType (17 = subtitle)
        public String codec = "";   // e.g. S_TEXT/UTF8, S_HDMV/PGS, tx3g
        public String language = "";
        public String name = "";
        public boolean isDefault;
        public boolean forced;
        public boolean textLike() { return isTextCodec(codec); }
    }

    public static class Result {
        public List<Track> subtitleTracks = new ArrayList<>();
        public ArrayList<Subtitles.Cue> cues = new ArrayList<>();
        public String error = "";
        public String container = "";   // "mkv", "webm", "mp4" or "mov"
        public int usedOrdinal = -1;    // subtitle ordinal extracted
        public String method = "";      // cues-index / cluster-scan / mp4
    }

    static final int MAX_CUES = 20000;
    private static final int MAX_PAYLOAD = 1 << 20;      // one block/sample
    private static final int MAX_PRIVATE = 1 << 20;      // CodecPrivate
    private static final int MAX_STRING = 64 << 10;      // name/language/codec
    private static final int MAX_SAMPLES = 200000;       // MP4 subtitle samples
    private static final long NO_END_CAP_MS = 10000;     // see finishCues
    private static final long DEFAULT_CUE_MS = 4000;

    /**
     * Extract cues for the subtitle track at {@code subtitleOrdinal}
     * (index among subtitle tracks only, in file order). The result
     * always lists every subtitle track found, even when extraction of
     * the selected one fails (unsupported codec, bad ordinal, ...).
     *
     * @param hintName file name used only as a container hint; the
     *                 container is sniffed from the bytes first.
     */
    public static Result extract(Source src, String hintName,
                                 int subtitleOrdinal) throws IOException {
        Result res = new Result();
        if (src == null) { res.error = "No source"; return res; }
        long len = src.length();
        if (len <= 0) { res.error = "Empty file"; return res; }
        Reader r = new Reader(src, len);
        try {
            byte[] magic = new byte[(int) Math.min(16, len)];
            r.readFully(magic, 0, magic.length);
            r.seek(0);
            String hint = hintExt(hintName);
            if (isEbml(magic)) {
                res.container = "webm".equals(hint) ? "webm" : "mkv";
                extractMkv(r, res, subtitleOrdinal);
            } else if (isMp4(magic) || isMp4Hint(hint)) {
                res.container = ("mov".equals(hint) || isQuickTime(magic))
                        ? "mov" : "mp4";
                extractMp4(r, res, subtitleOrdinal);
            } else if ("mkv".equals(hint) || "webm".equals(hint)
                    || "mka".equals(hint)) {
                res.container = "webm".equals(hint) ? "webm" : "mkv";
                extractMkv(r, res, subtitleOrdinal);
            } else {
                res.error = "Unsupported container"
                        + (hint.isEmpty() ? "" : " (." + hint + ")")
                        + ": embedded subtitles are read from MKV/WebM"
                        + " and MP4/MOV files";
            }
        } catch (ParseException e) {
            if (res.error.isEmpty()) res.error = e.getMessage();
        } catch (RuntimeException e) {
            // Defensive: a parser bug on hostile input must not crash
            // the player; surface it as an extraction error instead.
            if (res.error.isEmpty()) {
                res.error = "Could not parse embedded subtitles: " + e;
            }
        }
        return res;
    }

    /** True for codecs whose payloads are plain text we can render. */
    public static boolean isTextCodec(String codec) {
        if (codec == null) return false;
        String c = codec.trim().toUpperCase(Locale.US);
        return c.equals("S_TEXT/UTF8")
                || c.equals("S_TEXT/ASS")
                || c.equals("S_TEXT/SSA")
                || c.equals("S_TEXT/WEBVTT")
                || c.equals("D_WEBVTT/SUBTITLES")
                || c.equals("TX3G")
                || c.equals("TEXT")
                || c.equals("MOV_TEXT");
    }

    private static boolean isImageCodec(String codec) {
        if (codec == null) return false;
        String c = codec.trim().toUpperCase(Locale.US);
        return c.equals("S_HDMV/PGS") || c.equals("S_VOBSUB")
                || c.equals("S_HDMV/TEXTST") || c.equals("S_DVBSUB")
                || c.equals("S_KATE");
    }

    // ------------------------------------------------------------------
    // Shared helpers
    // ------------------------------------------------------------------

    private static class ParseException extends Exception {
        ParseException(String msg) { super(msg); }
    }

    /** Buffered random-access reader; seeking past payloads is free. */
    private static class Reader {
        final Source src;
        final long length;
        long pos;
        private final byte[] buf = new byte[1 << 20]; // v4.2.8: large sequential buffer; small positional reads through MediaStore FUSE took 20-49s on a 2.9GB MKV
        private long bufStart = -1;
        private int bufLen;

        Reader(Source src, long length) { this.src = src; this.length = length; }

        void seek(long p) { pos = p; }

        int readByte() throws IOException {
            if (pos >= length) return -1;
            if (pos < bufStart || pos >= bufStart + bufLen) {
                bufStart = pos;
                bufLen = 0;
                while (bufLen < buf.length && bufStart + bufLen < length) {
                    int want = (int) Math.min(buf.length - bufLen,
                            length - bufStart - bufLen);
                    int n = src.readAt(bufStart + bufLen, buf, bufLen, want);
                    if (n <= 0) break;
                    bufLen += n;
                }
                if (bufLen == 0) return -1;
            }
            return buf[(int) (pos++ - bufStart)] & 0xFF;
        }

        /** Read exactly len bytes or throw ParseException on EOF. */
        void readFully(byte[] dst, int off, int len)
                throws IOException, ParseException {
            int done = 0;
            while (done < len) {
                if (pos >= length) throw new ParseException("Truncated file");
                if (pos >= bufStart && pos < bufStart + bufLen) {
                    int avail = (int) (bufStart + bufLen - pos);
                    int take = Math.min(avail, len - done);
                    System.arraycopy(buf, (int) (pos - bufStart),
                            dst, off + done, take);
                    pos += take;
                    done += take;
                } else if (len - done >= 32) {
                    // Payload-sized read at a jumped-to position: read
                    // exactly what was asked for, do not fill the
                    // buffer with neighbouring payload bytes.
                    int want = (int) Math.min(len - done, length - pos);
                    int n = src.readAt(pos, dst, off + done, want);
                    if (n <= 0) throw new ParseException("Truncated file");
                    pos += n;
                    done += n;
                } else {
                    int b = readByte();
                    if (b < 0) throw new ParseException("Truncated file");
                    dst[off + done++] = (byte) b;
                }
            }
        }

        byte[] readBytes(int n) throws IOException, ParseException {
            byte[] out = new byte[n];
            readFully(out, 0, n);
            return out;
        }

        /**
         * Read up to n bytes at an absolute position without touching
         * the buffer or pos. Used for element/block headers while
         * skipping large payloads, so skipping never pulls payload
         * bytes through the buffer.
         */
        byte[] peek(long at, int n) throws IOException {
            if (n <= 0 || at >= length) return new byte[0];
            n = (int) Math.min(n, length - at);
            // v4.2.8: serve from the large sequential buffer,
            // refilling in one big read. Block-header scanning
            // is sequential, so one 1MB read covers thousands
            // of headers instead of one tiny positional read
            // (through FUSE) per block.
            if (at < bufStart || at + n > bufStart + bufLen) {
                if (n > buf.length) {
                    byte[] out = new byte[n];
                    int done = 0;
                    while (done < n) {
                        int got = src.readAt(at + done, out, done, n - done);
                        if (got <= 0) break;
                        done += got;
                    }
                    if (done < n) {
                        byte[] t = new byte[done];
                        System.arraycopy(out, 0, t, 0, done);
                        return t;
                    }
                    return out;
                }
                // Sequential scan: big refill. Far jump (Cues
                // index): small refill so 1835 subtitle jumps
                // do not each pull 1MB.
                boolean sequential = bufStart < 0
                        || (at >= bufStart
                            && at <= bufStart + bufLen + 4096);
                int refillCap = sequential ? buf.length : 8192;
                bufStart = at;
                bufLen = 0;
                while (bufLen < refillCap && bufStart + bufLen < length) {
                    int want = (int) Math.min(refillCap - bufLen,
                            length - bufStart - bufLen);
                    int got = src.readAt(bufStart + bufLen, buf, bufLen, want);
                    if (got <= 0) break;
                    bufLen += got;
                }
                if (bufLen == 0) return new byte[0];
                n = Math.min(n, bufLen);
            }
            byte[] out = new byte[n];
            System.arraycopy(buf, (int) (at - bufStart), out, 0, n);
            return out;
        }
    }

    private static String hintExt(String name) {
        if (name == null) return "";
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        int dot = name.lastIndexOf('.');
        if (dot <= slash || dot == name.length() - 1) return "";
        return name.substring(dot + 1).trim().toLowerCase(Locale.US);
    }

    private static boolean isEbml(byte[] m) {
        return m.length >= 4 && (m[0] & 0xFF) == 0x1A && (m[1] & 0xFF) == 0x45
                && (m[2] & 0xFF) == 0xDF && (m[3] & 0xFF) == 0xA3;
    }

    private static String boxType(byte[] m, int off) {
        if (m.length < off + 4) return "";
        return new String(m, off, 4, StandardCharsets.ISO_8859_1);
    }

    private static boolean isMp4(byte[] m) {
        String t = boxType(m, 4);
        return t.equals("ftyp") || t.equals("styp") || t.equals("moov")
                || t.equals("mdat") || t.equals("free") || t.equals("skip")
                || t.equals("wide") || t.equals("pnot");
    }

    private static boolean isMp4Hint(String hint) {
        return hint.equals("mp4") || hint.equals("mov") || hint.equals("m4v")
                || hint.equals("3gp") || hint.equals("3g2");
    }

    private static boolean isQuickTime(byte[] m) {
        return boxType(m, 8).startsWith("qt");
    }

    /**
     * Sort cues and fill in missing ends (end &lt;= start marks "unknown"
     * while collecting). Unknown end = next cue's start, capped at
     * start + {@link #NO_END_CAP_MS} so a long silence does not pin a
     * cue on screen; the last cue (or one followed by an overlapping
     * cue) gets ~4 s. Empty cues are dropped.
     */
    private static void finishCues(Result res) {
        ArrayList<Subtitles.Cue> cues = res.cues;
        Collections.sort(cues, new Comparator<Subtitles.Cue>() {
            @Override public int compare(Subtitles.Cue a, Subtitles.Cue b) {
                int c = Long.compare(a.start, b.start);
                return c != 0 ? c : Long.compare(a.end, b.end);
            }
        });
        ArrayList<Subtitles.Cue> out = new ArrayList<>(cues.size());
        for (int i = 0; i < cues.size() && out.size() < MAX_CUES; i++) {
            Subtitles.Cue c = cues.get(i);
            if (c.text == null || c.text.trim().isEmpty()) continue;
            if (c.start < 0) c.start = 0;
            if (c.end <= c.start) {
                long next = -1;
                for (int j = i + 1; j < cues.size(); j++) {
                    if (cues.get(j).start > c.start) {
                        next = cues.get(j).start;
                        break;
                    }
                }
                c.end = next > c.start
                        ? Math.min(next, c.start + NO_END_CAP_MS)
                        : c.start + DEFAULT_CUE_MS;
                if (c.end <= c.start) c.end = c.start + DEFAULT_CUE_MS;
            }
            out.add(c);
        }
        res.cues = out;
    }

    /** Select the ordinal-th subtitle track, or set res.error. */
    private static Track select(Result res, int ordinal) {
        if (res.subtitleTracks.isEmpty()) {
            res.error = "No embedded subtitle tracks found";
            return null;
        }
        if (ordinal < 0) {
            // v4.2.8: probe mode (ordinal -1) = first text track,
            // not an error (log: "track index out of range: -1").
            for (int i = 0; i < res.subtitleTracks.size(); i++) {
                if (res.subtitleTracks.get(i).textLike()) {
                    res.usedOrdinal = i;
                    return res.subtitleTracks.get(i);
                }
            }
            res.error = "No text subtitle tracks found";
            return null;
        }
        if (ordinal >= res.subtitleTracks.size()) {
            res.error = "Subtitle track index out of range: " + ordinal
                    + " (subtitle tracks: " + res.subtitleTracks.size() + ")";
            return null;
        }
        res.usedOrdinal = ordinal;
        Track t = res.subtitleTracks.get(ordinal);
        if (!t.textLike()) {
            res.error = isImageCodec(t.codec)
                    ? "Unsupported subtitle codec: " + t.codec
                            + " (image-based subtitles cannot be"
                            + " converted to text)"
                    : "Unsupported subtitle codec: "
                            + (t.codec.isEmpty() ? "(unknown)" : t.codec);
            return null;
        }
        return t;
    }

    // ---- text cleaning ------------------------------------------------

    private static String decodeUtf8(byte[] b, int off, int len) {
        if (len >= 3 && (b[off] & 0xFF) == 0xEF && (b[off + 1] & 0xFF) == 0xBB
                && (b[off + 2] & 0xFF) == 0xBF) {
            off += 3; len -= 3;                     // UTF-8 BOM
        } else if (len >= 2 && (b[off] & 0xFF) == 0xFF
                && (b[off + 1] & 0xFF) == 0xFE) {
            return new String(b, off, len, StandardCharsets.UTF_16LE)
                    .replace("\uFEFF", "");
        } else if (len >= 2 && (b[off] & 0xFF) == 0xFE
                && (b[off + 1] & 0xFF) == 0xFF) {
            return new String(b, off, len, StandardCharsets.UTF_16BE)
                    .replace("\uFEFF", "");
        }
        return new String(b, off, len, StandardCharsets.UTF_8);
    }

    /** Plain-text payload (S_TEXT/UTF8, WEBVTT, tx3g): strip markup. */
    private static String cleanPlainText(String raw) {
        if (raw == null) return "";
        String s = raw.replace("\r\n", "\n").replace('\r', '\n');
        s = s.replaceAll("(?s)<[^>]*>", "");        // <i>, <c.class>, <v ..>
        s = decodeEntities(s);
        return trimLines(s);
    }

    /** ASS/SSA dialogue text: drop override tags, \N/\n breaks, \h. */
    private static String cleanAssText(String raw) {
        if (raw == null) return "";
        String s = raw.replaceAll("\\{[^}]*\\}", "");
        s = s.replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ");
        return trimLines(s);
    }

    private static String decodeEntities(String s) {
        if (s.indexOf('&') < 0) return s;
        return s.replace("&nbsp;", " ")
                .replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&amp;", "&");            // last, avoids double-decode
    }

    private static String trimLines(String s) {
        String[] lines = s.split("\n", -1);
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty()) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(t);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // Matroska / WebM (EBML)
    // ------------------------------------------------------------------

    // Element IDs (marker bits kept).
    private static final long ID_EBML = 0x1A45DFA3L;
    private static final long ID_DOCTYPE = 0x4282L;
    private static final long ID_SEGMENT = 0x18538067L;
    private static final long ID_INFO = 0x1549A966L;
    private static final long ID_TIMESTAMP_SCALE = 0x2AD7B1L;
    private static final long ID_TRACKS = 0x1654AE6BL;
    private static final long ID_TRACK_ENTRY = 0xAEL;
    private static final long ID_CLUSTER = 0x1F43B675L;
    private static final long ID_CLUSTER_TIMESTAMP = 0xE7L;
    private static final long ID_SIMPLE_BLOCK = 0xA3L;
    private static final long ID_BLOCK_GROUP = 0xA0L;
    private static final long ID_BLOCK = 0xA1L;
    private static final long ID_BLOCK_DURATION = 0x9BL;
    private static final long ID_VOID = 0xECL;
    private static final long ID_CRC = 0xBFL;

    private static class MkvTrack extends Track {
        byte[] codecPrivate;
        long defaultDurationNs;     // 0 = unknown
        int compressionAlgo = -1;   // ContentCompression: 0 zlib, 3 header-strip
        byte[] compSettings;        // header bytes for algo 3
        int assTextField = -1;      // index into block fields, -1 = default
        int assFieldCount = -1;     // block field count, -1 = default
    }

    private static class MkvCtx {
        long timestampScale = 1000000L;             // ns per tick (default)
        final List<MkvTrack> tracks = new ArrayList<>();
        final List<long[]> clusters = new ArrayList<>(); // {contentStart, end}
        String docType = "";
        long segmentContentStart = 0;
        long absBlockTicks = -1; // Cues CueTime override
        // v4.2.8 Cues index: trackNumber -> {clusterPos, relPos, cueTime, duration}
        final java.util.Map<Integer, List<long[]>> cueIndex =
                new java.util.HashMap<>();
        String warning = "";
    }

    private static class Elem {
        long id;
        long size;                  // -1 = unknown size
        long contentStart;
        long end;                   // contentStart + size, or parent end
        byte[] peek;                // header (+ following) bytes, if peeked
        int headerLen;
    }

    /**
     * Read an element header with one small exact read (no buffering),
     * for scanning past large payloads. peekWanted may exceed the
     * header length to also capture the start of the content (e.g. a
     * block's track number). Sets r.pos to the content start.
     */
    private static Elem peekElem(Reader r, long parentEnd, int peekWanted)
            throws IOException, ParseException {
        if (r.pos >= parentEnd || r.pos >= r.length) return null;
        long start = r.pos;
        int want = (int) Math.min(peekWanted,
                Math.min(parentEnd - start, r.length - start));
        byte[] h = r.peek(start, want);
        if (h.length == 0) return null;
        int first = h[0] & 0xFF;
        if (first == 0) throw new ParseException(
                "Malformed EBML element id at " + start);
        int idLen = 1;
        while ((first & (0x80 >> (idLen - 1))) == 0) {
            idLen++;
            if (idLen > 4) throw new ParseException(
                    "Malformed EBML element id at " + start);
        }
        if (h.length < idLen + 1) throw new ParseException(
                "Truncated EBML element header");
        long id = 0;
        for (int i = 0; i < idLen; i++) id = (id << 8) | (h[i] & 0xFFL);
        int sFirst = h[idLen] & 0xFF;
        if (sFirst == 0) throw new ParseException(
                "Malformed EBML element size at " + start);
        int sizeLen = 1;
        while ((sFirst & (0x80 >> (sizeLen - 1))) == 0) {
            sizeLen++;
            if (sizeLen > 8) throw new ParseException(
                    "Malformed EBML element size at " + start);
        }
        int headerLen = idLen + sizeLen;
        if (h.length < headerLen) throw new ParseException(
                "Truncated EBML element header");
        long size = sFirst & (0xFF >> sizeLen);
        boolean unknown = size == (0xFF >> sizeLen);
        for (int i = 1; i < sizeLen; i++) {
            int b = h[idLen + i] & 0xFF;
            size = (size << 8) | b;
            if (b != 0xFF) unknown = false;
        }
        Elem e = new Elem();
        e.id = id;
        e.size = unknown ? -1 : size;
        e.contentStart = start + headerLen;
        e.end = unknown ? parentEnd
                : Math.min(parentEnd, e.contentStart + size);
        e.peek = h;
        e.headerLen = headerLen;
        r.seek(e.contentStart);
        return e;
    }

    /** Track number from a peeked block header, or -1 if unreadable. */
    private static long peekBlockTrack(Elem e) {
        if (e.peek == null || e.peek.length <= e.headerLen) return -1;
        int off = e.headerLen;
        int first = e.peek[off] & 0xFF;
        if (first == 0) return -1;
        int vintLen = 1;
        while ((first & (0x80 >> (vintLen - 1))) == 0) {
            vintLen++;
            if (vintLen > 8) return -1;
        }
        if (off + vintLen > e.peek.length) return -1;
        long track = first & (0xFF >> vintLen);
        for (int i = 1; i < vintLen; i++) {
            track = (track << 8) | (e.peek[off + i] & 0xFFL);
        }
        return track;
    }

    /** Unsigned integer element value via a small exact read. */
    private static long readUintPeek(Reader r, Elem e) throws IOException {
        long n = e.end - e.contentStart;
        if (n <= 0 || n > 8) return 0;
        byte[] b = r.peek(e.contentStart, (int) n);
        long v = 0;
        for (byte x : b) v = (v << 8) | (x & 0xFFL);
        return v;
    }

    /** Read an element header at r.pos; null at clean EOF / parent end. */
    private static Elem readElem(Reader r, long parentEnd)
            throws IOException, ParseException {
        if (r.pos >= parentEnd || r.pos >= r.length) return null;
        long start = r.pos;
        int first = r.readByte();
        if (first < 0) return null;
        if (first == 0) throw new ParseException(
                "Malformed EBML element id at " + start);
        int idLen = 1;
        while ((first & (0x80 >> (idLen - 1))) == 0) {
            idLen++;
            if (idLen > 4) throw new ParseException(
                    "Malformed EBML element id at " + start);
        }
        long id = first;
        for (int i = 1; i < idLen; i++) {
            int b = r.readByte();
            if (b < 0) throw new ParseException("Truncated EBML element id");
            id = (id << 8) | b;
        }
        // Data size: vint with marker bit stripped; all-ones = unknown.
        int sFirst = r.readByte();
        if (sFirst < 0) throw new ParseException("Truncated EBML element size");
        if (sFirst == 0) throw new ParseException(
                "Malformed EBML element size at " + start);
        int sizeLen = 1;
        while ((sFirst & (0x80 >> (sizeLen - 1))) == 0) {
            sizeLen++;
            if (sizeLen > 8) throw new ParseException(
                    "Malformed EBML element size at " + start);
        }
        long size = sFirst & (0xFF >> sizeLen);
        boolean unknown = size == (0xFF >> sizeLen);
        for (int i = 1; i < sizeLen; i++) {
            int b = r.readByte();
            if (b < 0) throw new ParseException("Truncated EBML element size");
            size = (size << 8) | b;
            if (b != 0xFF) unknown = false;
        }
        Elem e = new Elem();
        e.id = id;
        e.size = unknown ? -1 : size;
        e.contentStart = r.pos;
        e.end = unknown ? parentEnd
                : Math.min(parentEnd, e.contentStart + size);
        return e;
    }

    private static long readUint(Reader r, Elem e)
            throws IOException, ParseException {
        long n = e.end - e.contentStart;
        if (n < 0 || n > 8) { r.seek(e.end); return 0; }
        long v = 0;
        for (long i = 0; i < n; i++) {
            int b = r.readByte();
            if (b < 0) throw new ParseException("Truncated EBML integer");
            v = (v << 8) | b;
        }
        return v;
    }

    private static String readEbmlString(Reader r, Elem e)
            throws IOException, ParseException {
        long n = e.end - e.contentStart;
        if (n <= 0) { r.seek(e.end); return ""; }
        int take = (int) Math.min(n, MAX_STRING);
        byte[] b = r.readBytes(take);
        r.seek(e.end);
        String s = decodeUtf8(b, 0, b.length);
        int nul = s.indexOf('\0');
        if (nul >= 0) s = s.substring(0, nul);
        return s.trim();
    }

    private static void extractMkv(Reader r, Result res, int ordinal)
            throws IOException, ParseException {
        MkvCtx ctx = new MkvCtx();
        try {
            scanMkvTopLevel(r, ctx);
        } catch (ParseException e) {
            // Keep whatever tracks/clusters were found before the damage.
            if (ctx.warning.isEmpty()) ctx.warning = e.getMessage();
        }
        if ("webm".equals(ctx.docType)) res.container = "webm";
        else if ("matroska".equals(ctx.docType)) res.container = "mkv";

        List<MkvTrack> subs = new ArrayList<>();
        for (MkvTrack t : ctx.tracks) {
            if (t.type == 17) { subs.add(t); res.subtitleTracks.add(t); }
        }
        Track picked = select(res, ordinal);
        if (picked == null) {
            if (subs.isEmpty() && !ctx.warning.isEmpty()) {
                res.error = ctx.warning;
            }
            return;
        }
        MkvTrack sel = subs.get(res.usedOrdinal >= 0 ? res.usedOrdinal : ordinal);
        prepareAssFields(sel);
        try {
            boolean viaCues = parseViaCues(r, ctx, sel, res);
            res.method = viaCues ? "cues-index" : "cluster-scan";
            if (!viaCues) {
                res.cues.clear();
                for (long[] cluster : ctx.clusters) {
                    if (res.cues.size() >= MAX_CUES) break;
                    parseCluster(r, ctx, sel, cluster[0], cluster[1], res);
                }
            }
        } catch (ParseException e) {
            if (ctx.warning.isEmpty()) ctx.warning = e.getMessage();
        }
        finishCues(res);
        if (res.cues.isEmpty()) {
            res.error = !ctx.warning.isEmpty() ? ctx.warning
                    : "No subtitle cues found in selected track";
        }
    }

    /**
     * Phase 1: walk EBML header + Segment children, collecting Info,
     * Tracks and cluster ranges. Cluster payloads are skipped by
     * seeking (known size) or by scanning child headers (unknown size),
     * never read.
     */
    private static void scanMkvTopLevel(Reader r, MkvCtx ctx)
            throws IOException, ParseException {
        Elem e;
        while ((e = peekElem(r, r.length, 12)) != null) {
            if (e.id == ID_EBML) {
                parseEbmlHeader(r, ctx, e.end);
                r.seek(e.end);
            } else if (e.id == ID_SEGMENT) {
                scanSegment(r, ctx, e.end);
                // Segment normally runs to EOF; keep scanning in case
                // another segment follows (rare, concatenated files).
                r.seek(Math.max(e.end, r.pos));
            } else {
                if (e.size < 0) break;      // cannot skip unknown size
                r.seek(e.end);
            }
        }
    }

    private static void parseEbmlHeader(Reader r, MkvCtx ctx, long end)
            throws IOException, ParseException {
        Elem e;
        while ((e = readElem(r, end)) != null) {
            if (e.id == ID_DOCTYPE) ctx.docType = readEbmlString(r, e);
            r.seek(e.end);
            if (e.size < 0) break;
        }
    }

    private static void scanSegment(Reader r, MkvCtx ctx, long segEnd)
            throws IOException, ParseException {
        ctx.segmentContentStart = r.pos;
        Elem e;
        while ((e = peekElem(r, segEnd, 12)) != null) {
            if (e.id == ID_INFO) {
                parseInfo(r, ctx, e.end);
                r.seek(e.end);
            } else if (e.id == ID_TRACKS) {
                parseTracks(r, ctx, e.end);
                r.seek(e.end);
            } else if (e.id == ID_CLUSTER) {
                long clusterEnd = e.end;
                if (e.size < 0) {
                    // Unknown-size cluster: scan child headers to find
                    // where it ends (first non-cluster element).
                    clusterEnd = scanUnknownCluster(r, segEnd);
                }
                ctx.clusters.add(new long[]{e.contentStart, clusterEnd});
                r.seek(clusterEnd);
            } else if (e.id == 0x1C53BB6BL && e.size >= 0) { // Cues
                parseCues(r, ctx, e.end);
                r.seek(e.end);
            } else {
                // SeekHead, Tags, Chapters, Attachments, Void,
                // CRC-32, ...: skip by size.
                if (e.size < 0) {
                    if (ctx.warning.isEmpty()) {
                        ctx.warning = "Unknown-size element 0x"
                                + Long.toHexString(e.id)
                                + " in segment; scan stopped";
                    }
                    r.seek(segEnd);
                    return;
                }
                r.seek(e.end);
            }
        }
    }

    private static boolean isClusterChild(long id) {
        return id == ID_CLUSTER_TIMESTAMP || id == ID_SIMPLE_BLOCK
                || id == ID_BLOCK_GROUP || id == ID_VOID || id == ID_CRC
                || id == 0xA7L /* Position */
                || id == 0xABL /* PrevSize */ || id == 0x5854L /* SilentTracks */;
    }

    /** Returns the offset where an unknown-size cluster ends. */
    private static long scanUnknownCluster(Reader r, long segEnd)
            throws IOException, ParseException {
        while (r.pos < segEnd) {
            long elemStart = r.pos;
            Elem e = peekElem(r, segEnd, 12);
            if (e == null) return segEnd;
            if (!isClusterChild(e.id)) return elemStart;
            if (e.size < 0) {
                // Unknown-size BlockGroup inside: scan its children.
                if (e.id == ID_BLOCK_GROUP) {
                    r.seek(scanUnknownBlockGroup(r, segEnd));
                    continue;
                }
                return elemStart;
            }
            r.seek(e.end);
        }
        return segEnd;
    }

    private static boolean isBlockGroupChild(long id) {
        return id == ID_BLOCK || id == ID_BLOCK_DURATION
                || id == ID_VOID || id == ID_CRC
                || id == 0xA2L /* BlockVirtual */ || id == 0xFBL /* ReferenceBlock */
                || id == 0xFAL /* ReferencePriority */ || id == 0xA4L /* CodecState */
                || id == 0x75A2L /* DiscardPadding */ || id == 0x8EL /* Slices */;
    }

    private static long scanUnknownBlockGroup(Reader r, long parentEnd)
            throws IOException, ParseException {
        while (r.pos < parentEnd) {
            long elemStart = r.pos;
            Elem e = peekElem(r, parentEnd, 12);
            if (e == null) return parentEnd;
            if (!isBlockGroupChild(e.id) || e.size < 0) return elemStart;
            r.seek(e.end);
        }
        return parentEnd;
    }

    /** v4.2.8: parse Cues index (subtitle block positions). */
    private static void parseCues(Reader r, MkvCtx ctx, long end)
            throws IOException, ParseException {
        Elem cp;
        while ((cp = peekElem(r, end, 12)) != null) {
            if (cp.id != 0xBBL || cp.size < 0) { // CuePoint
                if (cp.size < 0) break;
                r.seek(cp.end); continue;
            }
            long cueTime = 0;
            r.seek(cp.contentStart);
            Elem e;
            while ((e = peekElem(r, cp.end, 12)) != null) {
                if (e.id == 0xB3L) { // CueTime
                    cueTime = readUintPeek(r, e);
                } else if (e.id == 0xB7L && e.size >= 0) { // CueTrackPositions
                    long track = -1, clusterPos = -1, relPos = -1, dur = -1;
                    r.seek(e.contentStart);
                    Elem f;
                    while ((f = peekElem(r, e.end, 12)) != null) {
                        if (f.id == 0xF7L) track = readUintPeek(r, f);
                        else if (f.id == 0xF1L) clusterPos = readUintPeek(r, f);
                        else if (f.id == 0xF0L) relPos = readUintPeek(r, f);
                        else if (f.id == 0xB2L) dur = readUintPeek(r, f);
                        if (f.size < 0) break;
                        r.seek(f.end);
                    }
                    if (track >= 0 && clusterPos >= 0 && relPos >= 0) {
                        List<long[]> list = ctx.cueIndex.get((int) track);
                        if (list == null) {
                            list = new ArrayList<>();
                            ctx.cueIndex.put((int) track, list);
                        }
                        if (list.size() < MAX_CUES)
                            list.add(new long[]{clusterPos, relPos, cueTime, dur});
                    }
                }
                if (e.size < 0) break;
                r.seek(e.end);
            }
            r.seek(cp.end);
        }
    }

    /**
     * v4.2.8: jump straight to subtitle blocks via the Cues
     * index. Returns false (caller falls back to cluster scan)
     * when the index has no usable entries for this track.
     */
    private static boolean parseViaCues(Reader r, MkvCtx ctx,
                                        MkvTrack sel, Result res)
            throws IOException, ParseException {
        List<long[]> entries = ctx.cueIndex.get(sel.number);
        if (entries == null || entries.size() < 2) return false;
        clusterContent.clear();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        long lastClusterAbs = -1, lastClusterTs = 0;
        for (long[] en : entries) {
            if (res.cues.size() >= MAX_CUES) break;
            long clusterAbs = ctx.segmentContentStart + en[0];
            if (clusterAbs < 0 || clusterAbs >= r.length) continue;
            if (clusterAbs != lastClusterAbs) {
                r.seek(clusterAbs);
                Elem cl = peekElem(r, r.length, 12);
                if (cl == null || cl.id != ID_CLUSTER) continue;
                lastClusterAbs = clusterAbs;
                lastClusterTs = 0;
                // Cluster Timestamp is normally the first child.
                r.seek(cl.contentStart);
                Elem first = peekElem(r, cl.end, 12);
                if (first != null && first.id == ID_CLUSTER_TIMESTAMP)
                    lastClusterTs = readUintPeek(r, first);
                // relPos counts from cluster content start.
                en = new long[]{en[0], en[1], en[2], en[3]};
                // stash content start in a map via lastClusterAbs key
                clusterContent.put(clusterAbs, cl.contentStart);
            }
            Long content = clusterContent.get(clusterAbs);
            if (content == null) continue;
            long blockAbs = content + en[1];
            if (!seen.add(blockAbs)) continue;
            if (blockAbs < 0 || blockAbs >= r.length) continue;
            r.seek(blockAbs);
            Elem e = peekElem(r, r.length, 24);
            if (e == null) continue;
            if (e.id == ID_SIMPLE_BLOCK
                    && peekBlockTrack(e) == sel.number) {
                ctx.absBlockTicks = en[2];
                parseBlock(r, ctx, sel, e, lastClusterTs,
                        en[3] > 0 ? en[3] : -1, res);
                ctx.absBlockTicks = -1;
            } else if (e.id == ID_BLOCK_GROUP) {
                long groupEnd = e.size < 0
                        ? scanUnknownBlockGroup(r, r.length) : e.end;
                ctx.absBlockTicks = en[2];
                parseBlockGroup(r, ctx, sel, e.contentStart, groupEnd,
                        lastClusterTs, res);
                ctx.absBlockTicks = -1;
            }
        }
        return res.cues.size() >= 2;
    }
    private static final java.util.Map<Long, Long> clusterContent =
            new java.util.HashMap<>();

    private static void parseInfo(Reader r, MkvCtx ctx, long end)
            throws IOException, ParseException {
        Elem e;
        while ((e = readElem(r, end)) != null) {
            if (e.id == ID_TIMESTAMP_SCALE) {
                long v = readUint(r, e);
                if (v > 0) ctx.timestampScale = v;
            }
            r.seek(e.end);
            if (e.size < 0) break;
        }
    }

    private static void parseTracks(Reader r, MkvCtx ctx, long end)
            throws IOException, ParseException {
        Elem e;
        while ((e = readElem(r, end)) != null) {
            if (e.id == ID_TRACK_ENTRY && e.size >= 0) {
                ctx.tracks.add(parseTrackEntry(r, e.end));
            }
            r.seek(e.end);
            if (e.size < 0) break;
        }
    }

    private static MkvTrack parseTrackEntry(Reader r, long end)
            throws IOException, ParseException {
        MkvTrack t = new MkvTrack();
        t.isDefault = true;     // FlagDefault defaults to 1 in Matroska
        boolean hasLanguage = false;
        Elem e;
        while ((e = readElem(r, end)) != null) {
            switch ((int) e.id) {
                case 0xD7:  t.number = (int) readUint(r, e); break;   // TrackNumber
                case 0x73C5: t.uid = readUint(r, e); break;            // TrackUID
                case 0x83:  t.type = (int) readUint(r, e); break;      // TrackType
                case 0x88:  t.isDefault = readUint(r, e) != 0; break;  // FlagDefault
                case 0x55AA: t.forced = readUint(r, e) != 0; break;    // FlagForced
                case 0x536E: t.name = readEbmlString(r, e); break;     // Name
                case 0x22B59C:                                          // Language
                    t.language = readEbmlString(r, e);
                    hasLanguage = true;
                    break;
                case 0x22B59D: {                                        // LanguageBCP47
                    String v = readEbmlString(r, e);
                    if (!v.isEmpty()) { t.language = v; hasLanguage = true; }
                    break;
                }
                case 0x86:  t.codec = readEbmlString(r, e); break;     // CodecID
                case 0x63A2: {                                          // CodecPrivate
                    long n = e.end - e.contentStart;
                    if (n > 0 && n <= MAX_PRIVATE) {
                        t.codecPrivate = r.readBytes((int) n);
                    }
                    break;
                }
                case 0x23E383:                                          // DefaultDuration
                    t.defaultDurationNs = readUint(r, e);
                    break;
                case 0x6D80:                                            // ContentEncodings
                    parseContentEncodings(r, e.end, t);
                    break;
                default:
                    break;  // Video/Audio/ContentEncodings/... skipped
            }
            r.seek(e.end);
            if (e.size < 0) break;
        }
        if (!hasLanguage || t.language.isEmpty()) t.language = "eng";
        return t;
    }

    /**
     * Track content compression (mkvmerge commonly zlib-compresses
     * subtitle tracks). Only block-scope compression is recorded;
     * zlib (0) and header stripping (3) are undone per frame in
     * parseBlock, bz2/lzo frames are skipped with a warning.
     */
    private static void parseContentEncodings(Reader r, long end, MkvTrack t)
            throws IOException, ParseException {
        Elem enc;
        while ((enc = peekElem(r, end, 12)) != null) {
            if (enc.id == 0x6240L && enc.size >= 0) {   // ContentEncoding
                int scope = 1, type = 0;
                Elem e;
                r.seek(enc.contentStart);
                while ((e = readElem(r, enc.end)) != null) {
                    if (e.id == 0x5032L) scope = (int) readUint(r, e);
                    else if (e.id == 0x5033L) type = (int) readUint(r, e);
                    else if (e.id == 0x5034L && e.size >= 0) {
                        Elem c;
                        while ((c = readElem(r, e.end)) != null) {
                            if (c.id == 0x4254L) {
                                t.compressionAlgo = (int) readUint(r, c);
                            } else if (c.id == 0x4255L) {
                                long n = c.end - c.contentStart;
                                if (n > 0 && n <= MAX_STRING) {
                                    t.compSettings = r.readBytes((int) n);
                                }
                            }
                            r.seek(c.end);
                            if (c.size < 0) break;
                        }
                    }
                    r.seek(e.end);
                    if (e.size < 0) break;
                }
                if ((scope & 1) == 0 || type != 0) t.compressionAlgo = -1;
            }
            r.seek(enc.end);
            if (enc.size < 0) break;
        }
    }

    /** Undo per-frame content compression; null if it cannot be read. */
    private static byte[] decompressFrame(MkvCtx ctx, MkvTrack sel,
                                          byte[] payload) {
        if (sel.compressionAlgo < 0) return payload;
        if (sel.compressionAlgo == 3) {                 // header stripping
            if (sel.compSettings == null) return payload;
            byte[] out = new byte[sel.compSettings.length + payload.length];
            System.arraycopy(sel.compSettings, 0, out, 0,
                    sel.compSettings.length);
            System.arraycopy(payload, 0, out, sel.compSettings.length,
                    payload.length);
            return out;
        }
        if (sel.compressionAlgo != 0) {                 // bz2 / lzo1x
            if (ctx.warning.isEmpty()) {
                ctx.warning = "Unsupported subtitle compression"
                        + " (algorithm " + sel.compressionAlgo + ")";
            }
            return null;
        }
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(payload);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            while (!inflater.finished()) {
                int n = inflater.inflate(chunk);
                if (n <= 0) break;
                out.write(chunk, 0, n);
                if (out.size() > MAX_PAYLOAD) return null;
            }
            return out.toByteArray();
        } catch (DataFormatException e) {
            return null;
        } finally {
            inflater.end();
        }
    }

    /** Phase 2: read only the selected track's blocks in one cluster. */
    private static void parseCluster(Reader r, MkvCtx ctx, MkvTrack sel,
                                     long start, long end, Result res)
            throws IOException, ParseException {
        r.seek(start);
        long clusterTs = 0;
        Elem e;
        while (res.cues.size() < MAX_CUES
                && (e = peekElem(r, end, 24)) != null) {
            if (e.id == ID_CLUSTER_TIMESTAMP) {
                clusterTs = readUintPeek(r, e);
                r.seek(e.end);
            } else if (e.id == ID_SIMPLE_BLOCK) {
                if (peekBlockTrack(e) == sel.number) {
                    parseBlock(r, ctx, sel, e, clusterTs, -1, res);
                }
                r.seek(e.end);
            } else if (e.id == ID_BLOCK_GROUP) {
                long groupEnd = e.size < 0
                        ? scanUnknownBlockGroup(r, end) : e.end;
                parseBlockGroup(r, ctx, sel, e.contentStart, groupEnd,
                        clusterTs, res);
                r.seek(groupEnd);
            } else if (isClusterChild(e.id)) {
                if (e.size < 0) break;
                r.seek(e.end);
            } else {
                break;  // next top-level element: cluster is over
            }
        }
    }

    private static void parseBlockGroup(Reader r, MkvCtx ctx, MkvTrack sel,
                                        long start, long end,
                                        long clusterTs, Result res)
            throws IOException, ParseException {
        // BlockDuration may come after Block, so first locate both
        // (headers only), then read the block payload if selected.
        Elem block = null;
        long durationTicks = -1;
        r.seek(start);
        Elem e;
        while ((e = peekElem(r, end, 24)) != null) {
            if (e.id == ID_BLOCK) {
                block = e;
            } else if (e.id == ID_BLOCK_DURATION) {
                durationTicks = readUintPeek(r, e);
            }
            if (e.size < 0) break;
            r.seek(e.end);
        }
        if (block != null && peekBlockTrack(block) == sel.number) {
            r.seek(block.contentStart);
            parseBlock(r, ctx, sel, block, clusterTs, durationTicks, res);
        }
    }

    /**
     * Parse one SimpleBlock/Block payload header; read frame payloads
     * only when the block belongs to the selected track.
     * durationTicks &lt; 0 = no BlockDuration.
     */
    private static void parseBlock(Reader r, MkvCtx ctx, MkvTrack sel,
                                   Elem e, long clusterTs,
                                   long durationTicks, Result res)
            throws IOException, ParseException {
        long payloadLen = e.end - e.contentStart;
        if (payloadLen < 4) return;
        r.seek(e.contentStart);
        // Track number: vint with marker stripped.
        int first = r.readByte();
        if (first <= 0) return;
        int vintLen = 1;
        while ((first & (0x80 >> (vintLen - 1))) == 0) {
            vintLen++;
            if (vintLen > 8) return;
        }
        long trackNumber = first & (0xFF >> vintLen);
        for (int i = 1; i < vintLen; i++) {
            int b = r.readByte();
            if (b < 0) return;
            trackNumber = (trackNumber << 8) | b;
        }
        int hi = r.readByte(), lo = r.readByte(), flags = r.readByte();
        if (hi < 0 || lo < 0 || flags < 0) return;
        int relTs = (short) ((hi << 8) | lo);
        if (trackNumber != sel.number) return;  // skip payload by seeking

        int lacing = (flags >> 1) & 0x3;
        int frames = 1;
        long headerEnd;
        int[] laceSizes = null;
        if (lacing != 0) {
            int n = r.readByte();
            if (n < 0) return;
            frames = n + 1;
            if (frames > 256) return;
            laceSizes = new int[frames];
            if (lacing == 1) {                  // Xiph
                for (int i = 0; i < frames - 1; i++) {
                    int size = 0, b;
                    do {
                        b = r.readByte();
                        if (b < 0) return;
                        size += b;
                        if (size > MAX_PAYLOAD) return;
                    } while (b == 255);
                    laceSizes[i] = size;
                }
            } else if (lacing == 3) {           // EBML
                long[] v = readBlockVint(r, false);
                if (v == null || v[0] < 0 || v[0] > MAX_PAYLOAD) return;
                laceSizes[0] = (int) v[0];
                for (int i = 1; i < frames - 1; i++) {
                    v = readBlockVint(r, true);
                    if (v == null) return;
                    long size = laceSizes[i - 1] + v[0];
                    if (size < 0 || size > MAX_PAYLOAD) return;
                    laceSizes[i] = (int) size;
                }
            }
            // Fixed-size lacing: sizes computed from what remains.
            headerEnd = r.pos;
            long dataLen = e.end - headerEnd;
            if (dataLen < 0) return;
            if (lacing == 2) {
                if (dataLen % frames != 0) return;
                for (int i = 0; i < frames; i++) {
                    laceSizes[i] = (int) (dataLen / frames);
                }
            } else {
                long sum = 0;
                for (int i = 0; i < frames - 1; i++) sum += laceSizes[i];
                long last = dataLen - sum;
                if (last < 0 || last > MAX_PAYLOAD) return;
                laceSizes[frames - 1] = (int) last;
            }
        } else {
            headerEnd = r.pos;
            long dataLen = e.end - headerEnd;
            if (dataLen < 0 || dataLen > MAX_PAYLOAD) {
                if (ctx.warning.isEmpty() && dataLen > MAX_PAYLOAD) {
                    ctx.warning = "Subtitle block too large, skipped";
                }
                return;
            }
            laceSizes = new int[]{(int) dataLen};
        }

        long startMs = ticksToMs(ctx.absBlockTicks >= 0 ? ctx.absBlockTicks : clusterTs + relTs, ctx.timestampScale);
        long durMs = durationTicks > 0
                ? ticksToMs(durationTicks, ctx.timestampScale) : -1;
        long laceStepMs = sel.defaultDurationNs > 0
                ? sel.defaultDurationNs / 1000000L : 0;
        r.seek(headerEnd);
        for (int i = 0; i < frames && res.cues.size() < MAX_CUES; i++) {
            int size = laceSizes[i];
            if (size < 0 || r.pos + size > e.end) return;
            byte[] payload = size == 0 ? new byte[0] : r.readBytes(size);
            payload = decompressFrame(ctx, sel, payload);
            if (payload == null) continue;
            String text = decodeMkvPayload(sel, payload);
            if (!text.isEmpty()) {
                long s = startMs + (frames > 1 ? i * laceStepMs : 0);
                long endMs = durMs > 0 ? s + durMs : s; // s = unknown end
                res.cues.add(new Subtitles.Cue(s, endMs, text));
            }
        }
    }

    /** Vint inside a block (EBML lacing); returns {value} or null. */
    private static long[] readBlockVint(Reader r, boolean signed)
            throws IOException {
        int first = r.readByte();
        if (first <= 0) return null;
        int len = 1;
        while ((first & (0x80 >> (len - 1))) == 0) {
            len++;
            if (len > 8) return null;
        }
        long v = first & (0xFF >> len);
        for (int i = 1; i < len; i++) {
            int b = r.readByte();
            if (b < 0) return null;
            v = (v << 8) | b;
        }
        if (signed) v -= (1L << (7 * len - 1)) - 1;
        return new long[]{v};
    }

    private static long ticksToMs(long ticks, long scaleNs) {
        // ticks * scaleNs = nanoseconds; split to avoid overflow.
        return ticks * (scaleNs / 1000000L)
                + ticks * (scaleNs % 1000000L) / 1000000L;
    }

    /**
     * ASS/SSA block fields follow the [Events] Format in CodecPrivate
     * minus Start/End. Work out the Text field index once.
     */
    private static void prepareAssFields(MkvTrack t) {
        String codec = t.codec.toUpperCase(Locale.US);
        if (!codec.equals("S_TEXT/ASS") && !codec.equals("S_TEXT/SSA")) return;
        // Block = ReadOrder + Format fields minus Start/End.
        // Defaults: ReadOrder,Layer,Style,Name,MarginL,MarginR,
        // MarginV,Effect,Text
        t.assFieldCount = 9;
        t.assTextField = 8;
        if (t.codecPrivate == null) return;
        String header = decodeUtf8(t.codecPrivate, 0, t.codecPrivate.length);
        boolean inEvents = false;
        for (String line : header.split("\n")) {
            String s = line.trim();
            if (s.startsWith("[")) {
                inEvents = s.equalsIgnoreCase("[Events]");
            } else if (inEvents && s.regionMatches(true, 0, "Format:", 0, 7)) {
                String[] fields = s.substring(7).split(",");
                int blockFields = 1, textField = -1; // +1 for ReadOrder
                for (String f : fields) {
                    String name = f.trim().toLowerCase(Locale.US);
                    if (name.equals("start") || name.equals("end")) continue;
                    if (name.equals("text")) textField = blockFields;
                    blockFields++;
                }
                if (blockFields > 0 && textField >= 0) {
                    t.assFieldCount = blockFields;
                    t.assTextField = textField;
                }
                return;
            }
        }
    }

    private static String decodeMkvPayload(MkvTrack sel, byte[] payload) {
        if (payload.length == 0) return "";
        String raw = decodeUtf8(payload, 0, payload.length);
        String codec = sel.codec.toUpperCase(Locale.US);
        if (codec.equals("S_TEXT/ASS") || codec.equals("S_TEXT/SSA")) {
            int fields = sel.assFieldCount > 0 ? sel.assFieldCount : 9;
            int textField = sel.assTextField >= 0 ? sel.assTextField : 8;
            String[] parts = raw.split(",", fields);
            String text = textField < parts.length
                    ? parts[textField] : parts[parts.length - 1];
            return cleanAssText(text);
        }
        // S_TEXT/UTF8 and S_TEXT/WEBVTT payloads are the cue text
        // itself (WebVTT cue id/settings live in BlockAdditional).
        return cleanPlainText(raw);
    }

    // ------------------------------------------------------------------
    // MP4 / MOV (tx3g / text)
    // ------------------------------------------------------------------

    private static class Mp4Track extends Track {
        String handler = "";
        long timescale;
        // Sample tables (filled only for subtitle tracks).
        long[] decodeTimes;         // in timescale units
        long[] durations;           // in timescale units
        long[] compOffsets;         // ctts, may be null
        long[] sampleOffsets;
        int[] sampleSizes;
    }

    private static class Box {
        String type;
        long start;
        long contentStart;
        long end;
    }

    /** Read a box header at r.pos; null at clean EOF / parent end. */
    private static Box readBox(Reader r, long parentEnd)
            throws IOException, ParseException {
        if (r.pos + 8 > parentEnd || r.pos + 8 > r.length) return null;
        long start = r.pos;
        byte[] h = r.readBytes(8);
        long size = u32(h, 0);
        Box b = new Box();
        b.start = start;
        b.type = new String(h, 4, 4, StandardCharsets.ISO_8859_1);
        b.contentStart = r.pos;
        if (size == 1) {                        // 64-bit largesize
            byte[] ext = r.readBytes(8);
            size = u64(ext, 0);
            b.contentStart = r.pos;
            if (size < 16) throw new ParseException(
                    "Malformed MP4 box size at " + start);
        } else if (size == 0) {                 // extends to parent end
            size = parentEnd - start;
        } else if (size < 8) {
            throw new ParseException("Malformed MP4 box size at " + start);
        }
        b.end = Math.min(parentEnd, start + size);
        if (b.end < b.contentStart) b.end = b.contentStart;
        return b;
    }

    private static long u32(byte[] b, int off) {
        return ((b[off] & 0xFFL) << 24) | ((b[off + 1] & 0xFFL) << 16)
                | ((b[off + 2] & 0xFFL) << 8) | (b[off + 3] & 0xFFL);
    }

    private static long u64(byte[] b, int off) {
        return (u32(b, off) << 32) | u32(b, off + 4);
    }

    private static int u16(byte[] b, int off) {
        return ((b[off] & 0xFF) << 8) | (b[off + 1] & 0xFF);
    }

    private static void extractMp4(Reader r, Result res, int ordinal)
            throws IOException, ParseException {
        List<Mp4Track> all = new ArrayList<>();
        String warning = "";
        try {
            // Top level: skip mdat etc. by seeking until moov is found.
            Box b;
            r.seek(0);
            while ((b = readBox(r, r.length)) != null) {
                if (b.type.equals("moov")) {
                    parseMoov(r, b.end, all);
                    break;
                }
                if (b.end <= b.start) break;    // no progress: stop
                r.seek(b.end);
            }
        } catch (ParseException e) {
            warning = e.getMessage();
        }
        List<Mp4Track> subs = new ArrayList<>();
        for (Mp4Track t : all) {
            if (isMp4Subtitle(t)) { subs.add(t); res.subtitleTracks.add(t); }
        }
        Track picked = select(res, ordinal);
        if (picked == null) {
            if (subs.isEmpty() && !warning.isEmpty()) res.error = warning;
            return;
        }
        Mp4Track sel = subs.get(ordinal);
        if (sel.sampleOffsets == null || sel.decodeTimes == null) {
            res.error = !warning.isEmpty() ? warning
                    : "Subtitle track has no readable sample table";
            return;
        }
        if (sel.timescale <= 0) sel.timescale = 1000;
        int count = Math.min(sel.sampleSizes.length, MAX_SAMPLES);
        for (int i = 0; i < count && res.cues.size() < MAX_CUES; i++) {
            int size = sel.sampleSizes[i];
            long off = sel.sampleOffsets[i];
            if (size <= 2 || size > MAX_PAYLOAD) continue;   // empty cue
            if (off < 0 || off + size > r.length) continue;
            r.seek(off);
            byte[] sample = r.readBytes(size);
            int textLen = u16(sample, 0);
            if (textLen == 0) continue;
            if (textLen > size - 2) textLen = size - 2;
            String text = cleanPlainText(decodeUtf8(sample, 2, textLen));
            if (text.isEmpty()) continue;
            long comp = sel.decodeTimes[i]
                    + (sel.compOffsets != null ? sel.compOffsets[i] : 0);
            long startMs = comp * 1000L / sel.timescale;
            long durMs = sel.durations[i] * 1000L / sel.timescale;
            long endMs = durMs > 0 ? startMs + durMs : startMs;
            res.cues.add(new Subtitles.Cue(startMs, endMs, text));
        }
        finishCues(res);
        if (res.cues.isEmpty()) {
            res.error = !warning.isEmpty() ? warning
                    : "No subtitle cues found in selected track";
        }
    }

    private static boolean isMp4Subtitle(Mp4Track t) {
        String h = t.handler;
        String c = t.codec.toLowerCase(Locale.US);
        return h.equals("sbtl") || h.equals("text") || h.equals("subt")
                || c.equals("tx3g") || c.equals("text")
                || c.equals("stpp") || c.equals("wvtt");
    }

    private static void parseMoov(Reader r, long end, List<Mp4Track> all)
            throws IOException, ParseException {
        Box b;
        while ((b = readBox(r, end)) != null) {
            if (b.type.equals("trak")) {
                Mp4Track t = new Mp4Track();
                t.type = 17;
                parseTrak(r, b.end, t);
                if (t.number == 0) t.number = all.size() + 1;
                if (t.uid == 0) t.uid = t.number;
                all.add(t);
            }
            if (b.end <= b.start) break;        // no progress: stop
            r.seek(b.end);
        }
    }

    private static void parseTrak(Reader r, long end, Mp4Track t)
            throws IOException, ParseException {
        Box b;
        while ((b = readBox(r, end)) != null) {
            if (b.type.equals("tkhd")) {
                parseTkhd(r, b, t);
            } else if (b.type.equals("mdia")) {
                parseMdia(r, b.end, t);
            } else if (b.type.equals("udta")) {
                parseUdta(r, b.end, t);
            }
            r.seek(b.end);
        }
    }

    private static void parseTkhd(Reader r, Box b, Mp4Track t)
            throws IOException, ParseException {
        long n = b.end - b.contentStart;
        if (n < 12) return;
        byte[] d = r.readBytes((int) Math.min(n, 32));
        int version = d[0] & 0xFF;
        int flags = (int) (u32(d, 0) & 0xFFFFFF);
        t.isDefault = (flags & 0x1) != 0;       // track enabled
        int idOff = version == 1 ? 20 : 12;
        if (d.length >= idOff + 4) t.number = (int) u32(d, idOff);
        t.uid = t.number;
    }

    private static void parseUdta(Reader r, long end, Mp4Track t)
            throws IOException, ParseException {
        Box b;
        while ((b = readBox(r, end)) != null) {
            if (b.type.equals("name")) {
                long n = b.end - b.contentStart;
                if (n > 0 && n <= MAX_STRING) {
                    byte[] d = r.readBytes((int) n);
                    // QuickTime name may carry a 4-byte lang/count prefix;
                    // keep it simple: strip leading non-printables.
                    String s = decodeUtf8(d, 0, d.length)
                            .replaceAll("^[^\\p{L}\\p{N}]+", "").trim();
                    if (!s.isEmpty()) t.name = s;
                }
            }
            r.seek(b.end);
        }
    }

    private static void parseMdia(Reader r, long end, Mp4Track t)
            throws IOException, ParseException {
        Box b;
        while ((b = readBox(r, end)) != null) {
            if (b.type.equals("mdhd")) {
                parseMdhd(r, b, t);
            } else if (b.type.equals("hdlr")) {
                long n = b.end - b.contentStart;
                if (n >= 12) {
                    byte[] d = r.readBytes(12);
                    t.handler = new String(d, 8, 4,
                            StandardCharsets.ISO_8859_1);
                }
            } else if (b.type.equals("elng")) {
                long n = b.end - b.contentStart;
                if (n > 4 && n <= MAX_STRING) {
                    byte[] d = r.readBytes((int) n);
                    String s = decodeUtf8(d, 4, d.length - 4)
                            .replace("\0", "").trim();
                    if (!s.isEmpty()) t.language = s;
                }
            } else if (b.type.equals("minf")) {
                parseMinf(r, b.end, t);
            }
            r.seek(b.end);
        }
    }

    private static void parseMdhd(Reader r, Box b, Mp4Track t)
            throws IOException, ParseException {
        long n = b.end - b.contentStart;
        if (n < 20) return;
        byte[] d = r.readBytes((int) Math.min(n, 32));
        int version = d[0] & 0xFF;
        if (version == 1) {
            if (d.length >= 32) {
                t.timescale = u32(d, 20);
                t.language = unpackLanguage(u16(d, 30));
            }
        } else {
            if (d.length >= 24) {
                t.timescale = u32(d, 12);
                t.language = unpackLanguage(u16(d, 20));
            }
        }
    }

    private static String unpackLanguage(int packed) {
        char[] c = new char[3];
        c[0] = (char) (((packed >> 10) & 0x1F) + 0x60);
        c[1] = (char) (((packed >> 5) & 0x1F) + 0x60);
        c[2] = (char) ((packed & 0x1F) + 0x60);
        return new String(c);
    }

    private static void parseMinf(Reader r, long end, Mp4Track t)
            throws IOException, ParseException {
        Box b;
        while ((b = readBox(r, end)) != null) {
            if (b.type.equals("stbl")) {
                // hdlr precedes minf in practice: do not read a video /
                // audio track's (potentially huge) sample tables.
                String h = t.handler;
                boolean knownNonSub = !h.isEmpty() && !h.equals("sbtl")
                        && !h.equals("text") && !h.equals("subt");
                if (!knownNonSub) parseStbl(r, b.end, t);
                else readStsdOnly(r, b.end, t);
            }
            r.seek(b.end);
        }
    }

    /** Codec name only, for non-subtitle tracks (tables not read). */
    private static void readStsdOnly(Reader r, long end, Mp4Track t)
            throws IOException, ParseException {
        Box b;
        while ((b = readBox(r, end)) != null) {
            long n = b.end - b.contentStart;
            if (b.type.equals("stsd") && n >= 16) {
                byte[] d = r.readBytes((int) Math.min(n, 64));
                if (u32(d, 4) > 0 && d.length >= 16) {
                    t.codec = new String(d, 12, 4,
                            StandardCharsets.ISO_8859_1).trim();
                }
                return;
            }
            r.seek(b.end);
        }
    }

    /**
     * Sample table for a (possible) subtitle track. Sample payloads
     * are read later, for the selected track only.
     */
    private static void parseStbl(Reader r, long end, Mp4Track t)
            throws IOException, ParseException {
        List<long[]> stts = null;       // {count, delta}
        List<long[]> ctts = null;       // {count, offset}
        List<long[]> stsc = null;       // {firstChunk, samplesPerChunk, desc}
        long[] chunkOffsets = null;
        int[] sampleSizes = null;
        Box b;
        while ((b = readBox(r, end)) != null) {
            long n = b.end - b.contentStart;
            if (b.type.equals("stsd") && n >= 16) {
                byte[] d = r.readBytes((int) Math.min(n, 64));
                // version/flags(4) entry_count(4) entry_size(4) format(4)
                if (u32(d, 4) > 0 && d.length >= 16) {
                    t.codec = new String(d, 12, 4,
                            StandardCharsets.ISO_8859_1).trim();
                }
                // Handler unknown and codec is not a subtitle codec:
                // skip this track's sample tables entirely.
                if (!isMp4Subtitle(t)) return;
            } else if (b.type.equals("stts")) {
                stts = readEntryPairs(r, b, false);
            } else if (b.type.equals("ctts")) {
                ctts = readEntryPairs(r, b, true);
            } else if (b.type.equals("stsc")) {
                stsc = readStsc(r, b);
            } else if (b.type.equals("stco") || b.type.equals("co64")) {
                chunkOffsets = readChunkOffsets(r, b,
                        b.type.equals("co64"));
            } else if (b.type.equals("stsz")) {
                sampleSizes = readSampleSizes(r, b);
            }
            // stss and everything else: skipped by seeking.
            r.seek(b.end);
        }
        if (sampleSizes == null || stts == null || stsc == null
                || chunkOffsets == null) {
            return;
        }
        int count = sampleSizes.length;
        t.sampleSizes = sampleSizes;
        t.decodeTimes = new long[count];
        t.durations = new long[count];
        int idx = 0;
        long time = 0;
        for (long[] e : stts) {
            for (long i = 0; i < e[0] && idx < count; i++) {
                t.decodeTimes[idx] = time;
                t.durations[idx] = e[1];
                time += e[1];
                idx++;
            }
        }
        while (idx < count) {           // short stts: pad with last delta
            t.decodeTimes[idx] = time;
            t.durations[idx] = count > 0 ? t.durations[idx - 1] : 0;
            time += t.durations[idx];
            idx++;
        }
        if (ctts != null) {
            t.compOffsets = new long[count];
            idx = 0;
            for (long[] e : ctts) {
                for (long i = 0; i < e[0] && idx < count; i++) {
                    t.compOffsets[idx++] = e[1];
                }
            }
        }
        t.sampleOffsets = computeSampleOffsets(stsc, chunkOffsets,
                sampleSizes);
    }

    /** stts/ctts: version/flags, entry_count, then (count, value) pairs. */
    private static List<long[]> readEntryPairs(Reader r, Box b,
                                               boolean signedValue)
            throws IOException, ParseException {
        long n = b.end - b.contentStart;
        if (n < 8) return new ArrayList<>();
        byte[] head = r.readBytes(8);
        int version = head[0] & 0xFF;
        long entries = Math.min(u32(head, 4), (n - 8) / 8);
        if (entries > MAX_SAMPLES) entries = MAX_SAMPLES;
        List<long[]> out = new ArrayList<>((int) entries);
        for (long i = 0; i < entries; i++) {
            byte[] d = r.readBytes(8);
            long value = u32(d, 4);
            if (signedValue && version == 1) value = (int) value;
            out.add(new long[]{u32(d, 0), value});
        }
        return out;
    }

    private static List<long[]> readStsc(Reader r, Box b)
            throws IOException, ParseException {
        long n = b.end - b.contentStart;
        if (n < 8) return new ArrayList<>();
        byte[] head = r.readBytes(8);
        long entries = Math.min(u32(head, 4), (n - 8) / 12);
        if (entries > MAX_SAMPLES) entries = MAX_SAMPLES;
        List<long[]> out = new ArrayList<>((int) entries);
        for (long i = 0; i < entries; i++) {
            byte[] d = r.readBytes(12);
            out.add(new long[]{u32(d, 0), u32(d, 4), u32(d, 8)});
        }
        return out;
    }

    private static long[] readChunkOffsets(Reader r, Box b, boolean is64)
            throws IOException, ParseException {
        long n = b.end - b.contentStart;
        if (n < 8) return new long[0];
        byte[] head = r.readBytes(8);
        int entrySize = is64 ? 8 : 4;
        long entries = Math.min(u32(head, 4), (n - 8) / entrySize);
        if (entries > MAX_SAMPLES) entries = MAX_SAMPLES;
        long[] out = new long[(int) entries];
        for (int i = 0; i < out.length; i++) {
            byte[] d = r.readBytes(entrySize);
            out[i] = is64 ? u64(d, 0) : u32(d, 0);
        }
        return out;
    }

    private static int[] readSampleSizes(Reader r, Box b)
            throws IOException, ParseException {
        long n = b.end - b.contentStart;
        if (n < 12) return new int[0];
        byte[] head = r.readBytes(12);
        long uniform = u32(head, 4);
        long count = u32(head, 8);
        if (count > MAX_SAMPLES) count = MAX_SAMPLES;
        int[] out = new int[(int) count];
        if (uniform != 0) {
            for (int i = 0; i < out.length; i++) out[i] = (int) uniform;
            return out;
        }
        long avail = Math.min(count, (n - 12) / 4);
        for (int i = 0; i < avail; i++) {
            out[i] = (int) u32(r.readBytes(4), 0);
        }
        return out;
    }

    private static long[] computeSampleOffsets(List<long[]> stsc,
                                               long[] chunkOffsets,
                                               int[] sampleSizes) {
        long[] offsets = new long[sampleSizes.length];
        int sample = 0;
        for (int chunk = 1; chunk <= chunkOffsets.length
                && sample < sampleSizes.length; chunk++) {
            long perChunk = 0;
            for (long[] e : stsc) {
                if (e[0] <= chunk) perChunk = e[1];
                else break;
            }
            if (perChunk <= 0) perChunk = 1;
            long off = chunkOffsets[chunk - 1];
            for (long i = 0; i < perChunk && sample < sampleSizes.length; i++) {
                offsets[sample] = off;
                off += sampleSizes[sample];
                sample++;
            }
        }
        // Samples beyond the chunk table keep offset 0 and are skipped
        // later by the size/range checks if they do not parse.
        return offsets;
    }
}
