package app.zenplay.player;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Pure-Java download core (v2.7): no Android imports, so the stream
 * copy / filename / collision logic can be unit-tested on a desktop
 * JVM against a local server.
 *
 * Protocols that really download here: HTTP, HTTPS (including DLNA /
 * UPnP items, which are plain HTTP URLs) and FTP (manual PASV RETR,
 * same approach as the FTP LIST fallback in NetworkBrowseActivity).
 * SMB is NOT supported: libVLC exposes no file-download API and no
 * SMB client library is bundled, so callers show an honest message
 * instead of pretending. Live streams (RTSP/MMS/RTMP/HLS playlists)
 * are likewise rejected - they are not single files.
 */
public final class DownloadCore {
    private DownloadCore() {}

    public interface Progress {
        void onProgress(long done, long total);
        boolean isCancelled();
    }

    public static class CancelledException extends IOException {
        public CancelledException() { super("cancelled"); }
    }

    public static class UnsupportedException extends IOException {
        public UnsupportedException(String msg) { super(msg); }
    }

    /** An opened remote file: stream + known length/mime/name hints. */
    public static class Source implements Closeable {
        public InputStream in;
        public long total = -1;
        public String mime = "";
        public String suggestedName = "";
        private Closeable extra;
        private Runnable finish;

        @Override
        public void close() {
            try { if (in != null) in.close(); } catch (Exception ignored) {}
            try { if (finish != null) finish.run(); } catch (Exception ignored) {}
            try { if (extra != null) extra.close(); } catch (Exception ignored) {}
        }
    }

    /** Lowercase scheme of a URL, or "" if none. */
    public static String schemeOf(String url) {
        if (url == null) return "";
        int i = url.indexOf("://");
        if (i <= 0) return "";
        return url.substring(0, i).trim().toLowerCase(Locale.US);
    }

    /** True when this URL can really be downloaded as a single file. */
    public static boolean isDownloadable(String url) {
        String s = schemeOf(url);
        if (!s.equals("http") && !s.equals("https") && !s.equals("ftp")) return false;
        String path = pathOf(url).toLowerCase(Locale.US);
        // HLS/DASH playlists are not single media files.
        return !path.endsWith(".m3u8") && !path.endsWith(".mpd");
    }

    public static boolean isSmb(String url) { return "smb".equals(schemeOf(url)); }

    public static boolean isLiveStream(String url) {
        String s = schemeOf(url);
        if (s.equals("rtsp") || s.equals("mms") || s.equals("rtmp")) return true;
        String path = pathOf(url).toLowerCase(Locale.US);
        return path.endsWith(".m3u8") || path.endsWith(".mpd");
    }

    private static String pathOf(String url) {
        if (url == null) return "";
        String u = url;
        int hash = u.indexOf('#');
        if (hash >= 0) u = u.substring(0, hash);
        int q = u.indexOf('?');
        if (q >= 0) u = u.substring(0, q);
        int scheme = u.indexOf("://");
        if (scheme >= 0) {
            int slash = u.indexOf('/', scheme + 3);
            return slash >= 0 ? u.substring(slash) : "/";
        }
        return u;
    }

    /** Percent-decode a URL path segment as UTF-8; '+' stays literal. */
    public static String percentDecode(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder();
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '%' && i + 2 < s.length()) {
                int hi = Character.digit(s.charAt(i + 1), 16);
                int lo = Character.digit(s.charAt(i + 2), 16);
                if (hi >= 0 && lo >= 0) {
                    bytes.write(hi * 16 + lo);
                    i += 2;
                    continue;
                }
            }
            if (bytes.size() > 0) {
                out.append(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
                bytes.reset();
            }
            out.append(c);
        }
        if (bytes.size() > 0) {
            out.append(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
        }
        return out.toString();
    }

    /** Make a string safe as a single file name (no separators). */
    public static String sanitizeFileName(String name) {
        if (name == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 0x20 || c == 0x7f || "/\\:*?\"<>|".indexOf(c) >= 0) b.append('_');
            else b.append(c);
        }
        String out = b.toString().trim();
        while (out.startsWith(".")) out = out.substring(1).trim();
        while (out.endsWith(".") || out.endsWith(" ")) {
            out = out.substring(0, out.length() - 1);
        }
        if (out.length() > 180) {
            String ext = extensionOf(out);
            int keep = 180 - (ext.isEmpty() ? 0 : ext.length() + 1);
            out = out.substring(0, Math.max(1, keep)).trim()
                    + (ext.isEmpty() ? "" : "." + ext);
        }
        return out;
    }

    public static String extensionOf(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) return "";
        String ext = name.substring(dot + 1).toLowerCase(Locale.US);
        if (ext.length() > 8 || !ext.matches("[a-z0-9]+")) return "";
        return ext;
    }

    /**
     * Original filename for a download: server-suggested name first,
     * then the URL path's last segment (URL-decoded), then the title
     * the user saw. A missing extension is filled from the MIME type.
     */
    public static String preferredFileName(String url, String title,
                                           String suggested, String mime) {
        String name = sanitizeFileName(suggested);
        if (name.isEmpty() || extensionOf(name).isEmpty()) {
            String path = pathOf(url);
            String seg = path.substring(path.lastIndexOf('/') + 1);
            String fromUrl = sanitizeFileName(percentDecode(seg));
            if (!fromUrl.isEmpty()
                    && (name.isEmpty() || !extensionOf(fromUrl).isEmpty())) {
                name = fromUrl;
            }
        }
        if (name.isEmpty() || extensionOf(name).isEmpty()) {
            // DLNA URLs often end in a bare numeric id; the title the
            // user saw is the real name then.
            String fromTitle = sanitizeFileName(title);
            if (!fromTitle.isEmpty()) name = fromTitle;
        }
        if (name.isEmpty()) name = "download";
        if (extensionOf(name).isEmpty()) {
            String ext = extensionForMime(mime);
            name = name + "." + (ext.isEmpty() ? "bin" : ext);
        }
        return name;
    }

    /**
     * Collision handling: "movie.mkv" -> "movie (1).mkv" -> "(2)"...
     * Existing names are compared case-insensitively.
     */
    public static String collisionName(String name, Set<String> existing) {
        if (existing == null || existing.isEmpty()) return name;
        HashSet<String> lower = new HashSet<>();
        for (String e : existing) if (e != null) lower.add(e.toLowerCase(Locale.US));
        if (!lower.contains(name.toLowerCase(Locale.US))) return name;
        String ext = extensionOf(name);
        String base = ext.isEmpty() ? name
                : name.substring(0, name.length() - ext.length() - 1);
        for (int i = 1; i < 10000; i++) {
            String cand = base + " (" + i + ")" + (ext.isEmpty() ? "" : "." + ext);
            if (!lower.contains(cand.toLowerCase(Locale.US))) return cand;
        }
        return base + " (" + System.currentTimeMillis() + ")"
                + (ext.isEmpty() ? "" : "." + ext);
    }

    public static String mimeForName(String name) {
        switch (extensionOf(name)) {
            case "mp4": case "m4v": return "video/mp4";
            case "mkv": return "video/x-matroska";
            case "avi": return "video/x-msvideo";
            case "mov": return "video/quicktime";
            case "webm": return "video/webm";
            case "flv": return "video/x-flv";
            case "mpg": case "mpeg": return "video/mpeg";
            case "3gp": return "video/3gpp";
            case "ts": case "m2ts": return "video/mp2t";
            case "wmv": return "video/x-ms-wmv";
            case "mp3": return "audio/mpeg";
            case "flac": return "audio/flac";
            case "wav": return "audio/wav";
            case "aac": return "audio/aac";
            case "m4a": return "audio/mp4";
            case "ogg": case "oga": return "audio/ogg";
            case "opus": return "audio/opus";
            case "wma": return "audio/x-ms-wma";
            case "srt": return "application/x-subrip";
            default: return "application/octet-stream";
        }
    }

    public static String extensionForMime(String mime) {
        if (mime == null) return "";
        String m = mime.toLowerCase(Locale.US);
        int semi = m.indexOf(';');
        if (semi >= 0) m = m.substring(0, semi).trim();
        switch (m) {
            case "video/mp4": return "mp4";
            case "video/x-matroska": return "mkv";
            case "video/x-msvideo": return "avi";
            case "video/quicktime": return "mov";
            case "video/webm": return "webm";
            case "video/x-flv": return "flv";
            case "video/mpeg": return "mpg";
            case "video/3gpp": return "3gp";
            case "video/mp2t": return "ts";
            case "video/x-ms-wmv": return "wmv";
            case "audio/mpeg": return "mp3";
            case "audio/flac": case "audio/x-flac": return "flac";
            case "audio/wav": case "audio/x-wav": return "wav";
            case "audio/aac": return "aac";
            case "audio/mp4": return "m4a";
            case "audio/ogg": return "ogg";
            case "audio/opus": return "opus";
            case "audio/x-ms-wma": return "wma";
            default: return "";
        }
    }

    public static boolean isAudioName(String name) {
        String ext = extensionOf(name);
        return ext.equals("mp3") || ext.equals("flac") || ext.equals("wav")
                || ext.equals("aac") || ext.equals("m4a") || ext.equals("ogg")
                || ext.equals("oga") || ext.equals("opus") || ext.equals("wma");
    }

    /**
     * Stream copy with a fixed 64 KB buffer (large files never load
     * into memory). Progress is reported per buffer; cancellation is
     * checked per buffer and aborts with CancelledException.
     */
    public static long copy(InputStream in, OutputStream out, long total,
                            Progress progress) throws IOException {
        byte[] buf = new byte[64 * 1024];
        long done = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
            if (progress != null && progress.isCancelled()) {
                throw new CancelledException();
            }
            if (n > 0) {
                out.write(buf, 0, n);
                done += n;
                if (progress != null) progress.onProgress(done, total);
            }
        }
        out.flush();
        if (progress != null && progress.isCancelled()) {
            throw new CancelledException();
        }
        return done;
    }

    /** Open a downloadable URL (http/https/ftp). Caller closes Source. */
    public static Source open(String url) throws IOException {
        String scheme = schemeOf(url);
        if (scheme.equals("http") || scheme.equals("https")) return openHttp(url);
        if (scheme.equals("ftp")) return openFtp(url);
        throw new UnsupportedException(scheme.isEmpty() ? "link" : scheme);
    }

    // ---------- HTTP / HTTPS (DLNA items are HTTP URLs) ----------

    private static Source openHttp(String url) throws IOException {
        String current = url;
        String auth = basicAuthOf(url);
        String authHost = hostOf(url);
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection conn =
                    (HttpURLConnection) new URL(stripUserInfo(current)).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("User-Agent", "VM Player");
            conn.setRequestProperty("Accept", "*/*");
            if (auth != null && authHost != null
                    && authHost.equalsIgnoreCase(hostOf(current))) {
                conn.setRequestProperty("Authorization", auth);
            }
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303
                    || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.isEmpty()) {
                    throw new IOException("HTTP " + code);
                }
                current = new URL(new URL(stripUserInfo(current)), loc).toString();
                String s = schemeOf(current);
                if (!s.equals("http") && !s.equals("https")) {
                    throw new UnsupportedException(s);
                }
                continue;
            }
            if (code < 200 || code >= 300) {
                conn.disconnect();
                throw new IOException("HTTP " + code);
            }
            Source src = new Source();
            src.in = conn.getInputStream();
            src.total = conn.getContentLengthLong();
            String ct = conn.getContentType();
            src.mime = ct == null ? "" : ct;
            src.suggestedName = contentDispositionName(
                    conn.getHeaderField("Content-Disposition"));
            if (src.mime.toLowerCase(Locale.US).startsWith("text/html")
                    && extensionOf(src.suggestedName).isEmpty()
                    && !pathOf(url).toLowerCase(Locale.US).endsWith(".html")
                    && !pathOf(url).toLowerCase(Locale.US).endsWith(".htm")) {
                // A web page, not a media file - do not save garbage.
                try { src.in.close(); } catch (Exception ignored) {}
                conn.disconnect();
                throw new UnsupportedException("html");
            }
            src.extra = conn::disconnect;
            return src;
        }
        throw new IOException("HTTP redirect");
    }

    private static String hostOf(String url) {
        try { return new URI(url).getHost(); } catch (Exception e) { return null; }
    }

    private static String basicAuthOf(String url) {
        try {
            String ui = new URI(url).getRawUserInfo();
            if (ui == null || ui.isEmpty()) return null;
            String decoded = percentDecode(ui);
            if (!decoded.contains(":")) decoded = decoded + ":";
            return "Basic " + Base64.getEncoder().encodeToString(
                    decoded.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }

    private static String stripUserInfo(String url) {
        try {
            URI u = new URI(url);
            if (u.getRawUserInfo() == null) return url;
            return new URI(u.getScheme(), null, u.getHost(), u.getPort(),
                    u.getPath(), u.getQuery(), u.getFragment()).toString();
        } catch (Exception e) {
            return url;
        }
    }

    static String contentDispositionName(String header) {
        if (header == null) return "";
        String lower = header.toLowerCase(Locale.US);
        int star = lower.indexOf("filename*=");
        if (star >= 0) {
            String v = header.substring(star + 10).trim();
            int semi = v.indexOf(';');
            if (semi >= 0) v = v.substring(0, semi).trim();
            // RFC 5987: charset'lang'percent-encoded
            int q1 = v.indexOf('\'');
            int q2 = q1 >= 0 ? v.indexOf('\'', q1 + 1) : -1;
            if (q2 >= 0) v = v.substring(q2 + 1);
            return sanitizeFileName(percentDecode(unquote(v)));
        }
        int idx = lower.indexOf("filename=");
        if (idx >= 0) {
            String v = header.substring(idx + 9).trim();
            int semi = v.indexOf(';');
            if (semi >= 0) v = v.substring(0, semi).trim();
            return sanitizeFileName(unquote(v));
        }
        return "";
    }

    private static String unquote(String v) {
        String s = v.trim();
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            s = s.substring(1, s.length() - 1);
        }
        return s;
    }

    // ---------- FTP (manual PASV RETR, auth from URL) ----------

    private static Source openFtp(String url) throws IOException {
        URI u;
        try {
            u = new URI(url);
        } catch (Exception e) {
            throw new IOException("FTP link");
        }
        String host = u.getHost();
        if (host == null || host.isEmpty()) throw new IOException("FTP host");
        int port = u.getPort() > 0 ? u.getPort() : 21;
        String user = "anonymous", pass = "zenplay@example.com";
        String ui = u.getRawUserInfo();
        if (ui != null && !ui.isEmpty()) {
            int colon = ui.indexOf(':');
            if (colon >= 0) {
                user = percentDecode(ui.substring(0, colon));
                pass = percentDecode(ui.substring(colon + 1));
            } else {
                user = percentDecode(ui);
            }
        }
        String path = u.getPath() == null || u.getPath().isEmpty() ? "/" : u.getPath();

        Socket control = new Socket();
        try {
            control.connect(new InetSocketAddress(host, port), 10000);
            control.setSoTimeout(30000);
            BufferedReader in = new BufferedReader(new InputStreamReader(
                    control.getInputStream(), StandardCharsets.UTF_8));
            OutputStream out = control.getOutputStream();
            readReply(in);
            send(out, "USER " + user);
            String r = readReply(in);
            if (r.startsWith("331")) {
                send(out, "PASS " + pass);
                r = readReply(in);
            }
            if (!r.startsWith("230")) throw new IOException("FTP login: " + r);
            try { send(out, "OPTS UTF8 ON"); readReply(in); }
            catch (Exception ignored) {}
            send(out, "TYPE I");
            readReply(in);
            long total = -1;
            try {
                send(out, "SIZE " + path);
                String sizeReply = readReply(in);
                if (sizeReply.startsWith("213")) {
                    total = Long.parseLong(sizeReply.substring(3).trim());
                }
            } catch (Exception ignored) {
                total = -1;
            }
            // PASV data connection. Some servers report an internal IP
            // that is unreachable from outside; fall back to the
            // control host with the PASV port in that case.
            Socket data = null;
            IOException lastError = null;
            for (int attempt = 0; attempt < 2 && data == null; attempt++) {
                send(out, "PASV");
                String pasv = readReply(in);
                int[] addr = parsePasv(pasv);
                if (addr == null) throw new IOException("FTP PASV: " + pasv);
                String dataHost = attempt == 0
                        ? addr[0] + "." + addr[1] + "." + addr[2] + "." + addr[3]
                        : host;
                int dataPort = addr[4] * 256 + addr[5];
                Socket s = new Socket();
                try {
                    s.connect(new InetSocketAddress(dataHost, dataPort), 8000);
                    s.setSoTimeout(30000);
                    data = s;
                } catch (IOException e) {
                    lastError = e;
                    try { s.close(); } catch (Exception ignored) {}
                }
            }
            if (data == null) {
                throw lastError != null ? lastError : new IOException("FTP data");
            }
            send(out, "RETR " + path);
            String retr = readReply(in);
            if (!retr.startsWith("150") && !retr.startsWith("125")) {
                try { data.close(); } catch (Exception ignored) {}
                throw new IOException("FTP " + retr);
            }
            final Socket fControl = control;
            final Socket fData = data;
            final BufferedReader fIn = in;
            final OutputStream fOut = out;
            Source src = new Source();
            src.in = data.getInputStream();
            src.total = total;
            src.mime = mimeForName(path);
            src.finish = () -> {
                try { fData.close(); } catch (Exception ignored) {}
                try {
                    fControl.setSoTimeout(5000);
                    readReply(fIn);
                    send(fOut, "QUIT");
                } catch (Exception ignored) {}
            };
            src.extra = fControl::close;
            return src;
        } catch (IOException e) {
            try { control.close(); } catch (Exception ignored) {}
            throw e;
        }
    }

    private static void send(OutputStream out, String cmd) throws IOException {
        out.write((cmd + "\r\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private static String readReply(BufferedReader in) throws IOException {
        String line = in.readLine();
        if (line == null) throw new IOException("FTP no reply");
        if (line.length() > 3 && line.charAt(3) == '-') {
            String code = line.substring(0, 3);
            String next;
            while ((next = in.readLine()) != null) {
                if (next.startsWith(code + " ")) { line = next; break; }
            }
        }
        return line;
    }

    private static int[] parsePasv(String reply) {
        try {
            int open = reply.indexOf('(');
            int close = reply.indexOf(')', open);
            if (open < 0 || close < 0) return null;
            String[] parts = reply.substring(open + 1, close).split(",");
            if (parts.length != 6) return null;
            int[] out = new int[6];
            for (int i = 0; i < 6; i++) out[i] = Integer.parseInt(parts[i].trim());
            return out;
        } catch (Exception e) {
            return null;
        }
    }
}
