package app.zenplay.player;

import android.app.Activity;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Documents library (v4.0): PDF / HTML / text files only, never
 * images. Scanning goes through MediaStore.Files so no broad
 * storage permission is needed; on Android 11+ other apps'
 * documents may still be hidden by scoped storage, which is why
 * DocumentsActivity also offers an "open a file" picker (SAF) and
 * remembers those files in the recent list with a persisted grant.
 *
 * Recent documents, per-document resume positions and PDF page
 * bookmarks live in the "documents" SharedPreferences as JSON,
 * the same pattern Store uses for media.
 */
public class DocLibrary {

    public enum Type { PDF, HTML, TEXT }

    public static class DocItem {
        public String uri = "";
        public String name = "";       // display name incl. extension
        public String path = "";       // filesystem path when known
        public String mime = "";
        public String ext = "";        // lower-case, no dot
        public long size = 0;
        public long modified = 0;      // epoch millis, 0 when unknown
        public Type type = Type.TEXT;
        public long lastOpened = 0;    // recent list only

        /** Folder display name (parent dir name), for FileOps. */
        public String folderName() {
            String parent = FileOps.parentPath(path);
            return parent.isEmpty() ? "" : FileOps.baseName(parent);
        }

        /**
         * Adapt to MediaItem so FileOps delete/rename (confirm
         * dialog, MediaStore consent on Android 10/11+) is reused
         * unchanged. isVideo=false; title carries the file name.
         */
        public MediaItem toMediaItem() {
            MediaItem m = new MediaItem(uri, name, "", 0, size, 0, false);
            m.displayName = name;
            m.path = path;
            m.folder = folderName();
            m.mime = mime;
            m.dateAdded = modified / 1000;
            return m;
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("uri", uri); o.put("name", name); o.put("path", path);
                o.put("mime", mime); o.put("ext", ext); o.put("size", size);
                o.put("modified", modified); o.put("type", type.name());
                o.put("opened", lastOpened);
            } catch (Exception ignored) {}
            return o;
        }

        public static DocItem fromJson(JSONObject o) {
            if (o == null) return null;
            DocItem d = new DocItem();
            d.uri = o.optString("uri");
            d.name = o.optString("name");
            d.path = o.optString("path");
            d.mime = o.optString("mime");
            d.ext = o.optString("ext");
            d.size = o.optLong("size");
            d.modified = o.optLong("modified");
            d.lastOpened = o.optLong("opened");
            Type t = typeFor(d.name, d.mime);
            d.type = t != null ? t : Type.TEXT;
            if (d.ext.isEmpty()) d.ext = extOf(d.name);
            return d.uri.isEmpty() ? null : d;
        }
    }

    // ---------- Pure type detection (unit-testable) ----------

    private static final String[] PDF_EXTS = {"pdf"};
    private static final String[] HTML_EXTS = {"html", "htm", "xhtml"};
    private static final String[] TEXT_EXTS = {
            "txt", "text", "md", "markdown", "log", "srt", "vtt",
            "json", "xml", "csv", "rtf"};

    public static String[] allExts() {
        ArrayList<String> out = new ArrayList<>();
        for (String e : PDF_EXTS) out.add(e);
        for (String e : HTML_EXTS) out.add(e);
        for (String e : TEXT_EXTS) out.add(e);
        return out.toArray(new String[0]);
    }

    /** Lower-case extension without dot; "" when there is none. */
    public static String extOf(String name) {
        if (name == null) return "";
        String n = name.trim();
        int slash = Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\'));
        if (slash >= 0) n = n.substring(slash + 1);
        int q = n.indexOf('?');
        if (q >= 0) n = n.substring(0, q);
        int dot = n.lastIndexOf('.');
        if (dot <= 0 || dot == n.length() - 1) return "";
        return n.substring(dot + 1).toLowerCase(Locale.US);
    }

    private static boolean in(String[] set, String ext) {
        for (String e : set) if (e.equals(ext)) return true;
        return false;
    }

    /**
     * Document type for a name/mime pair, or null when this is not
     * a document we open (images, video, audio, archives, office
     * formats...). A known extension wins over the mime type,
     * because MediaStore often reports text files as
     * application/octet-stream; an unknown extension falls back to
     * the mime type.
     */
    public static Type typeFor(String name, String mime) {
        String ext = extOf(name);
        if (in(PDF_EXTS, ext)) return Type.PDF;
        if (in(HTML_EXTS, ext)) return Type.HTML;
        if (in(TEXT_EXTS, ext)) return Type.TEXT;
        String m = mime == null ? "" : mime.toLowerCase(Locale.US).trim();
        int semi = m.indexOf(';');
        if (semi >= 0) m = m.substring(0, semi).trim();
        if (m.equals("application/pdf") || m.equals("application/x-pdf"))
            return Type.PDF;
        if (m.equals("text/html") || m.equals("application/xhtml+xml"))
            return Type.HTML;
        if (m.startsWith("text/") || m.equals("application/json")
                || m.equals("application/xml") || m.equals("application/rtf")
                || m.equals("text/rtf"))
            return Type.TEXT;
        return null;
    }

    public static boolean isDocument(String name, String mime) {
        return typeFor(name, mime) != null;
    }

    /** Canonical mime for an extension; used for share/print. */
    public static String mimeForExt(String ext) {
        if (ext == null) return "application/octet-stream";
        switch (ext.toLowerCase(Locale.US)) {
            case "pdf": return "application/pdf";
            case "html": case "htm": case "xhtml": return "text/html";
            case "md": case "markdown": return "text/markdown";
            case "csv": return "text/csv";
            case "json": return "application/json";
            case "xml": return "text/xml";
            case "srt": return "application/x-subrip";
            case "vtt": return "text/vtt";
            case "rtf": return "application/rtf";
            default: return "text/plain";
        }
    }

    public static boolean matchesQuery(DocItem d, String query) {
        if (query == null || query.trim().isEmpty()) return true;
        String q = query.trim().toLowerCase(Locale.US);
        return d.name.toLowerCase(Locale.US).contains(q)
                || d.ext.contains(q)
                || d.folderName().toLowerCase(Locale.US).contains(q);
    }

    /** Sort modes shared with DocumentsActivity: name/date/size. */
    public static Comparator<DocItem> comparator(String mode) {
        if (mode == null) mode = "dateDesc";
        switch (mode) {
            case "nameAsc":
                return (a, b) -> a.name.compareToIgnoreCase(b.name);
            case "nameDesc":
                return (a, b) -> b.name.compareToIgnoreCase(a.name);
            case "dateAsc":
                return (a, b) -> Long.compare(a.modified, b.modified);
            case "sizeDesc":
                return (a, b) -> Long.compare(b.size, a.size);
            case "sizeAsc":
                return (a, b) -> Long.compare(a.size, b.size);
            default: // dateDesc
                return (a, b) -> Long.compare(b.modified, a.modified);
        }
    }

    // ---------- MediaStore scan ----------

    private static final String[] DOC_MIMES = {
            "application/pdf", "application/x-pdf",
            "text/html", "application/xhtml+xml",
            "text/plain", "text/markdown", "text/csv", "text/xml",
            "text/vtt", "application/json", "application/xml",
            "application/rtf", "text/rtf", "application/x-subrip"};

    /**
     * All documents MediaStore can see. Blocking: call off the UI
     * thread. Media rows (image/video/audio) are excluded twice:
     * by the mime/extension selection and by typeFor() per row, so
     * a photo can never slip into the documents list.
     */
    public static ArrayList<DocItem> scan(Context c) {
        LinkedHashMap<String, DocItem> byUri = new LinkedHashMap<>();
        Uri base = MediaStore.Files.getContentUri("external");
        String[] proj = {
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.DATA};
        StringBuilder sel = new StringBuilder("(");
        ArrayList<String> args = new ArrayList<>();
        for (int i = 0; i < DOC_MIMES.length; i++) {
            if (i > 0) sel.append(" OR ");
            sel.append(MediaStore.MediaColumns.MIME_TYPE).append("=?");
            args.add(DOC_MIMES[i]);
        }
        for (String ext : allExts()) {
            sel.append(" OR ").append(MediaStore.MediaColumns.DISPLAY_NAME)
                    .append(" LIKE ?");
            args.add("%." + ext);
        }
        sel.append(")");
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(base, proj, sel.toString(),
                    args.toArray(new String[0]),
                    MediaStore.MediaColumns.DATE_MODIFIED + " DESC");
            if (cur != null) {
                while (cur.moveToNext()) {
                    String name = cur.isNull(1) ? "" : cur.getString(1);
                    String mime = cur.isNull(4) ? "" : cur.getString(4);
                    Type t = typeFor(name, mime);
                    if (t == null || name.isEmpty()) continue;
                    DocItem d = new DocItem();
                    d.uri = ContentUris.withAppendedId(base, cur.getLong(0))
                            .toString();
                    d.name = name;
                    d.size = cur.isNull(2) ? 0 : cur.getLong(2);
                    d.modified = (cur.isNull(3) ? 0 : cur.getLong(3)) * 1000L;
                    d.mime = mime.isEmpty() ? mimeForExt(extOf(name)) : mime;
                    d.path = cur.isNull(5) ? "" : cur.getString(5);
                    d.ext = extOf(name);
                    d.type = t;
                    if (!byUri.containsKey(d.uri)) byUri.put(d.uri, d);
                }
            }
        } catch (Throwable ignored) {
            // No permission / provider quirk: empty list, the picker
            // in DocumentsActivity still opens any file.
        } finally {
            if (cur != null) cur.close();
        }
        return new ArrayList<>(byUri.values());
    }

    /**
     * Describe one uri (SAF pick, VIEW intent): real display name,
     * size and mime from the provider, with name fallbacks.
     * Blocking: call off the UI thread. Null when not a document.
     */
    public static DocItem describe(Context c, Uri uri, String fallbackName) {
        if (uri == null) return null;
        DocItem d = new DocItem();
        d.uri = uri.toString();
        d.name = fallbackName == null ? "" : fallbackName;
        try {
            d.mime = c.getContentResolver().getType(uri);
            if (d.mime == null) d.mime = "";
        } catch (Throwable ignored) { d.mime = ""; }
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(uri, new String[]{
                    OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE},
                    null, null, null);
            if (cur != null && cur.moveToFirst()) {
                if (!cur.isNull(0) && !cur.getString(0).isEmpty())
                    d.name = cur.getString(0);
                if (!cur.isNull(1)) d.size = cur.getLong(1);
            }
        } catch (Throwable ignored) {
        } finally {
            if (cur != null) cur.close();
        }
        if (d.name.isEmpty()) {
            String seg = uri.getLastPathSegment();
            if (seg != null) d.name = FileOps.baseName(Uri.decode(seg));
        }
        if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
            d.path = uri.getPath();
            File f = new File(d.path);
            if (d.name.isEmpty()) d.name = f.getName();
            if (d.size <= 0) d.size = f.length();
            d.modified = f.lastModified();
        }
        Type t = typeFor(d.name, d.mime);
        if (t == null) return null;
        d.type = t;
        d.ext = extOf(d.name);
        if (d.mime.isEmpty()) d.mime = mimeForExt(d.ext);
        return d;
    }

    // ---------- Opening / sharing ----------

    /** Viewer intent for a document, by type. */
    public static Intent openIntent(Context c, DocItem d) {
        Class<?> cls = d.type == Type.PDF ? PdfViewerActivity.class
                : d.type == Type.HTML ? HtmlViewerActivity.class
                : TextViewerActivity.class;
        Intent i = new Intent(c, cls);
        i.setData(Uri.parse(d.uri));
        i.putExtra("uri", d.uri);
        i.putExtra("name", d.name);
        i.putExtra("mime", d.mime);
        i.putExtra("path", d.path);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return i;
    }

    public static void open(Activity act, DocItem d) {
        addRecent(act, d);
        try {
            act.startActivity(openIntent(act, d));
        } catch (Throwable t) {
            Toast.makeText(act, Lang.t("doc_open_failed"),
                    Toast.LENGTH_LONG).show();
        }
    }

    public static void share(Activity act, DocItem d) {
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType(d.mime == null || d.mime.isEmpty()
                    ? mimeForExt(d.ext) : d.mime);
            send.putExtra(Intent.EXTRA_STREAM, Uri.parse(d.uri));
            send.putExtra(Intent.EXTRA_TITLE, d.name);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            act.startActivity(Intent.createChooser(send, Lang.t("doc_share")));
        } catch (Throwable t) {
            Toast.makeText(act, Lang.t("doc_share_failed"),
                    Toast.LENGTH_LONG).show();
        }
    }

    // ---------- Persistence (recent / resume / bookmarks) ----------

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("documents", Context.MODE_PRIVATE);
    }

    private static final int MAX_RECENT = 50;

    public static ArrayList<DocItem> recent(Context c) {
        ArrayList<DocItem> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("recent", "[]"));
            for (int i = 0; i < a.length(); i++) {
                DocItem d = DocItem.fromJson(a.optJSONObject(i));
                if (d != null) out.add(d);
            }
        } catch (Exception ignored) {}
        Collections.sort(out, (a, b) -> Long.compare(b.lastOpened, a.lastOpened));
        return out;
    }

    public static void addRecent(Context c, DocItem d) {
        if (d == null || d.uri == null || d.uri.isEmpty()) return;
        ArrayList<DocItem> list = recent(c);
        for (int i = list.size() - 1; i >= 0; i--)
            if (list.get(i).uri.equals(d.uri)) list.remove(i);
        DocItem copy = DocItem.fromJson(d.toJson());
        if (copy == null) return;
        copy.lastOpened = System.currentTimeMillis();
        list.add(0, copy);
        while (list.size() > MAX_RECENT) list.remove(list.size() - 1);
        saveRecent(c, list);
    }

    public static void removeRecent(Context c, Set<String> uris) {
        if (uris == null || uris.isEmpty()) return;
        ArrayList<DocItem> list = recent(c);
        for (int i = list.size() - 1; i >= 0; i--)
            if (uris.contains(list.get(i).uri)) list.remove(i);
        saveRecent(c, list);
        // Resume positions and bookmarks of deleted files go too.
        try {
            SharedPreferences p = prefs(c);
            JSONObject resume = new JSONObject(p.getString("resume", "{}"));
            JSONObject marks = new JSONObject(p.getString("bookmarks", "{}"));
            for (String u : uris) { resume.remove(u); marks.remove(u); }
            p.edit().putString("resume", resume.toString())
                    .putString("bookmarks", marks.toString()).apply();
        } catch (Exception ignored) {}
    }

    public static void clearRecent(Context c) {
        prefs(c).edit().remove("recent").apply();
    }

    private static void saveRecent(Context c, ArrayList<DocItem> list) {
        JSONArray a = new JSONArray();
        for (DocItem d : list) a.put(d.toJson());
        prefs(c).edit().putString("recent", a.toString()).apply();
    }

    /**
     * Resume position per document. Meaning depends on the viewer:
     * PDF page index, HTML/text scroll fraction x 100000.
     */
    public static void saveResume(Context c, String uri, long pos) {
        if (uri == null || uri.isEmpty()) return;
        try {
            SharedPreferences p = prefs(c);
            JSONObject all = new JSONObject(p.getString("resume", "{}"));
            if (pos <= 0) all.remove(uri); else all.put(uri, pos);
            p.edit().putString("resume", all.toString()).apply();
        } catch (Exception ignored) {}
    }

    public static long resume(Context c, String uri) {
        if (uri == null) return 0;
        try {
            JSONObject all = new JSONObject(prefs(c).getString("resume", "{}"));
            return all.optLong(uri, 0);
        } catch (Exception e) { return 0; }
    }

    // ---------- PDF page bookmarks (per document) ----------

    public static TreeSet<Integer> bookmarks(Context c, String uri) {
        TreeSet<Integer> out = new TreeSet<>();
        if (uri == null) return out;
        try {
            JSONObject all = new JSONObject(prefs(c).getString("bookmarks", "{}"));
            JSONArray a = all.optJSONArray(uri);
            if (a != null)
                for (int i = 0; i < a.length(); i++) out.add(a.optInt(i));
        } catch (Exception ignored) {}
        return out;
    }

    public static boolean isBookmarked(Context c, String uri, int page) {
        return bookmarks(c, uri).contains(page);
    }

    /** Toggle one page bookmark; returns true when now bookmarked. */
    public static boolean toggleBookmark(Context c, String uri, int page) {
        TreeSet<Integer> set = bookmarks(c, uri);
        boolean now;
        if (set.contains(page)) { set.remove(page); now = false; }
        else { set.add(page); now = true; }
        try {
            SharedPreferences p = prefs(c);
            JSONObject all = new JSONObject(p.getString("bookmarks", "{}"));
            if (set.isEmpty()) {
                all.remove(uri);
            } else {
                JSONArray a = new JSONArray();
                for (int pg : set) a.put(pg);
                all.put(uri, a);
            }
            p.edit().putString("bookmarks", all.toString()).apply();
        } catch (Exception ignored) {}
        return now;
    }

    // ---------- Viewer settings (shared by the three viewers) ----------

    public static boolean setting(Context c, String key, boolean def) {
        return prefs(c).getBoolean(key, def);
    }

    public static void putSetting(Context c, String key, boolean v) {
        prefs(c).edit().putBoolean(key, v).apply();
    }

    public static int settingInt(Context c, String key, int def) {
        return prefs(c).getInt(key, def);
    }

    public static void putSettingInt(Context c, String key, int v) {
        prefs(c).edit().putInt(key, v).apply();
    }

    /** Uris of a selection, for recent cleanup after delete. */
    public static HashSet<String> uriSet(ArrayList<DocItem> items) {
        HashSet<String> out = new HashSet<>();
        for (DocItem d : items) out.add(d.uri);
        return out;
    }
}
