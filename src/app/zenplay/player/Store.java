package app.zenplay.player;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

/**
 * Persistent user data: favorites, history, play counts, playlists,
 * hidden folders, video bookmarks, resume positions, app-lock PIN,
 * backup/restore. Stored in SharedPreferences as JSON.
 */
public class Store {
    private final SharedPreferences p;

    public Store(Context c) {
        p = c.getSharedPreferences("store", Context.MODE_PRIVATE);
    }

    public SharedPreferences prefs() { return p; }

    // ---------- Favorites ----------
    public Set<String> favorites() {
        return new HashSet<>(p.getStringSet("favorites", new HashSet<>()));
    }

    public boolean isFavorite(String uri) {
        return p.getStringSet("favorites", new HashSet<>()).contains(uri);
    }

    public boolean toggleFavorite(String uri) {
        Set<String> s = favorites();
        boolean now;
        if (s.contains(uri)) { s.remove(uri); now = false; }
        else { s.add(uri); now = true; }
        p.edit().putStringSet("favorites", s).apply();
        return now;
    }

    // ---------- History (recently played) ----------
    public static class HistoryEntry {
        public MediaItem item;
        public long time;
    }

    public void addHistory(MediaItem item) {
        if (item == null || item.uri == null || item.uri.isEmpty()) return;
        ArrayList<HistoryEntry> list = history();
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).item.uri.equals(item.uri)) list.remove(i);
        }
        HistoryEntry e = new HistoryEntry();
        e.item = item;
        e.time = System.currentTimeMillis();
        list.add(0, e);
        while (list.size() > 100) list.remove(list.size() - 1);
        saveHistory(list);
        bumpPlayCount(item.uri);
    }

    public ArrayList<HistoryEntry> history() {
        ArrayList<HistoryEntry> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p.getString("history", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                MediaItem m = MediaItem.fromJson(o.optJSONObject("item"));
                if (m == null) continue;
                HistoryEntry e = new HistoryEntry();
                e.item = m;
                e.time = o.optLong("time");
                out.add(e);
            }
        } catch (Exception ignored) {}
        return out;
    }

    private void saveHistory(ArrayList<HistoryEntry> list) {
        JSONArray a = new JSONArray();
        try {
            for (HistoryEntry e : list) {
                JSONObject o = new JSONObject();
                o.put("item", e.item.toJson());
                o.put("time", e.time);
                a.put(o);
            }
        } catch (Exception ignored) {}
        p.edit().putString("history", a.toString()).apply();
    }

    public void clearHistory() {
        p.edit().remove("history").apply();
    }

    /** Playback history as shareable JSON (v2.1 export). */
    public String historyExportJson() {
        JSONObject root = new JSONObject();
        try {
            root.put("app", "VM Player");
            root.put("kind", "playback-history");
            root.put("exportedAt", System.currentTimeMillis());
            JSONArray a = new JSONArray();
            for (HistoryEntry e : history()) {
                JSONObject o = new JSONObject();
                o.put("title", e.item.title);
                o.put("artist", e.item.artist);
                o.put("uri", e.item.uri);
                o.put("video", e.item.isVideo);
                o.put("playedAt", e.time);
                a.put(o);
            }
            root.put("history", a);
        } catch (Exception ignored) {}
        return root.toString();
    }

    // ---------- Play counts ----------
    public HashMap<String, Integer> playCounts() {
        HashMap<String, Integer> out = new HashMap<>();
        try {
            JSONObject o = new JSONObject(p.getString("counts", "{}"));
            Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                out.put(k, o.optInt(k));
            }
        } catch (Exception ignored) {}
        return out;
    }

    public void bumpPlayCount(String uri) {
        HashMap<String, Integer> m = playCounts();
        Integer cur = m.get(uri);
        m.put(uri, cur == null ? 1 : cur + 1);
        JSONObject o = new JSONObject();
        try {
            for (String k : m.keySet()) o.put(k, m.get(k));
        } catch (Exception ignored) {}
        p.edit().putString("counts", o.toString()).apply();
    }

    // ---------- Resume positions (uri -> ms, with item snapshot) ----------
    public void saveResume(MediaItem item, int posMs) {
        if (item == null) return;
        try {
            JSONObject all = new JSONObject(p.getString("resume2", "{}"));
            if (posMs <= 0) {
                all.remove(item.uri);
            } else {
                JSONObject o = new JSONObject();
                o.put("pos", posMs);
                o.put("item", item.toJson());
                o.put("time", System.currentTimeMillis());
                all.put(item.uri, o);
            }
            p.edit().putString("resume2", all.toString()).apply();
        } catch (Exception ignored) {}
    }

    public int resumePos(String uri) {
        try {
            JSONObject all = new JSONObject(p.getString("resume2", "{}"));
            JSONObject o = all.optJSONObject(uri);
            return o == null ? 0 : o.optInt("pos");
        } catch (Exception e) { return 0; }
    }

    // ---------- Per-video track choice (v4.0.2) ----------
    // Selected audio/subtitle track remembered per file, so
    // reopening a dual-audio video keeps English/Hindi as the
    // user left it, in both engines, across app restarts.
    private static String trackKey(MediaItem item) {
        if (item == null) return "";
        if (item.path != null && !item.path.isEmpty()) {
            return "path:" + item.path;
        }
        return item.uri == null ? "" : item.uri;
    }

    private JSONObject trackChoiceEntry(MediaItem item) {
        try {
            JSONObject all = new JSONObject(
                    p.getString("trackChoice", "{}"));
            JSONObject o = all.optJSONObject(trackKey(item));
            if (o == null && item != null && item.uri != null) {
                o = all.optJSONObject(item.uri);
            }
            if (o == null) return null;
            if (!TrackChoice.identityMatches(o.optLong("size"),
                    item.sizeBytes, o.optLong("dur"),
                    item.durationMs)) {
                return null;
            }
            return o;
        } catch (Exception e) { return null; }
    }

    private static TrackChoice.Saved savedFrom(JSONObject o,
                                               String prefix) {
        TrackChoice.Saved s = new TrackChoice.Saved();
        if (o == null) return s;
        s.lang = o.optString(prefix + "Lang", "");
        s.label = o.optString(prefix + "Label", "");
        s.ordinal = o.optInt(prefix + "Ord", -1);
        s.langOrdinal = o.optInt(prefix + "LangOrd", -1);
        s.off = o.optBoolean(prefix + "Off", false);
        return s;
    }

    public TrackChoice.Saved savedAudioChoice(MediaItem item) {
        return savedFrom(trackChoiceEntry(item), "a");
    }

    public TrackChoice.Saved savedSubtitleChoice(MediaItem item) {
        return savedFrom(trackChoiceEntry(item), "s");
    }

    public void saveAudioChoice(MediaItem item, TrackChoice.Saved s) {
        saveTrackChoice(item, "a", s);
    }

    public void saveSubtitleChoice(MediaItem item, TrackChoice.Saved s) {
        saveTrackChoice(item, "s", s);
    }

    private void saveTrackChoice(MediaItem item, String prefix,
                                 TrackChoice.Saved s) {
        if (item == null || s == null) return;
        String key = trackKey(item);
        if (key.isEmpty()) return;
        try {
            JSONObject all = new JSONObject(
                    p.getString("trackChoice", "{}"));
            JSONObject o = all.optJSONObject(key);
            if (o == null) o = new JSONObject();
            o.put("size", item.sizeBytes);
            o.put("dur", item.durationMs);
            o.put(prefix + "Lang", s.lang);
            o.put(prefix + "Label", s.label);
            o.put(prefix + "Ord", s.ordinal);
            o.put(prefix + "LangOrd", s.langOrdinal);
            o.put(prefix + "Off", s.off);
            o.put("time", System.currentTimeMillis());
            all.put(key, o);
            // Keep the table bounded: drop oldest past 500 files.
            while (all.length() > 500) {
                String oldestKey = null;
                long oldest = Long.MAX_VALUE;
                Iterator<String> it = all.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    long t = all.optJSONObject(k) == null ? 0
                            : all.optJSONObject(k).optLong("time");
                    if (t < oldest) { oldest = t; oldestKey = k; }
                }
                if (oldestKey == null) break;
                all.remove(oldestKey);
            }
            p.edit().putString("trackChoice", all.toString()).apply();
        } catch (Exception ignored) {}
    }

    public static class ResumeEntry {
        public MediaItem item;
        public int pos;
        public long time;
    }

    public ArrayList<ResumeEntry> continueWatching() {
        ArrayList<ResumeEntry> out = new ArrayList<>();
        try {
            JSONObject all = new JSONObject(p.getString("resume2", "{}"));
            Iterator<String> it = all.keys();
            while (it.hasNext()) {
                JSONObject o = all.optJSONObject(it.next());
                if (o == null) continue;
                MediaItem m = MediaItem.fromJson(o.optJSONObject("item"));
                if (m == null || !m.isVideo) continue;
                ResumeEntry e = new ResumeEntry();
                e.item = m;
                e.pos = o.optInt("pos");
                e.time = o.optLong("time");
                if (e.pos > 5000) out.add(e);
            }
        } catch (Exception ignored) {}
        java.util.Collections.sort(out, (a, b) -> Long.compare(b.time, a.time));
        return out;
    }

    // ---------- Playlists ----------
    public static class Playlist {
        public String id;
        public String name;
        public ArrayList<MediaItem> items = new ArrayList<>();
    }

    public ArrayList<Playlist> playlists() {
        ArrayList<Playlist> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p.getString("playlists", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                Playlist pl = new Playlist();
                pl.id = o.optString("id");
                pl.name = o.optString("name", "Playlist");
                JSONArray items = o.optJSONArray("items");
                if (items != null) {
                    for (int j = 0; j < items.length(); j++) {
                        MediaItem m = MediaItem.fromJson(items.optJSONObject(j));
                        if (m != null) pl.items.add(m);
                    }
                }
                out.add(pl);
            }
        } catch (Exception ignored) {}
        return out;
    }

    public void savePlaylists(ArrayList<Playlist> list) {
        JSONArray a = new JSONArray();
        try {
            for (Playlist pl : list) {
                JSONObject o = new JSONObject();
                o.put("id", pl.id);
                o.put("name", pl.name);
                JSONArray items = new JSONArray();
                for (MediaItem m : pl.items) items.put(m.toJson());
                o.put("items", items);
                a.put(o);
            }
        } catch (Exception ignored) {}
        p.edit().putString("playlists", a.toString()).apply();
    }

    public Playlist createPlaylist(String name) {
        ArrayList<Playlist> list = playlists();
        Playlist pl = new Playlist();
        pl.id = "pl" + System.currentTimeMillis();
        pl.name = name;
        list.add(pl);
        savePlaylists(list);
        return pl;
    }

    public void addToPlaylist(String playlistId, MediaItem item) {
        ArrayList<Playlist> list = playlists();
        for (Playlist pl : list) {
            if (pl.id.equals(playlistId)) {
                for (MediaItem m : pl.items) if (m.uri.equals(item.uri)) return;
                pl.items.add(item);
                break;
            }
        }
        savePlaylists(list);
    }

    // ---------- Hidden folders ----------
    public Set<String> hiddenFolders() {
        return new HashSet<>(p.getStringSet("hiddenFolders", new HashSet<>()));
    }

    public void setFolderHidden(String folder, boolean hidden) {
        Set<String> s = hiddenFolders();
        if (hidden) s.add(folder); else s.remove(folder);
        p.edit().putStringSet("hiddenFolders", s).apply();
    }

    // ---------- Video bookmarks ----------
    public static class Bookmark {
        public int pos;
        public String label;
    }

    public ArrayList<Bookmark> bookmarks(String uri) {
        ArrayList<Bookmark> out = new ArrayList<>();
        try {
            JSONObject all = new JSONObject(p.getString("bookmarks", "{}"));
            JSONArray a = all.optJSONArray(uri);
            if (a != null) {
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o == null) continue;
                    Bookmark b = new Bookmark();
                    b.pos = o.optInt("pos");
                    b.label = o.optString("label");
                    out.add(b);
                }
            }
        } catch (Exception ignored) {}
        java.util.Collections.sort(out, (a, b) -> Integer.compare(a.pos, b.pos));
        return out;
    }

    public void saveBookmarks(String uri, ArrayList<Bookmark> list) {
        try {
            JSONObject all = new JSONObject(p.getString("bookmarks", "{}"));
            JSONArray a = new JSONArray();
            for (Bookmark b : list) {
                JSONObject o = new JSONObject();
                o.put("pos", b.pos);
                o.put("label", b.label);
                a.put(o);
            }
            if (list.isEmpty()) all.remove(uri); else all.put(uri, a);
            p.edit().putString("bookmarks", all.toString()).apply();
        } catch (Exception ignored) {}
    }

    // ---------- File management cleanup (v3.5) ----------
    /** Remove deleted items everywhere they were remembered. */
    public void removeItems(Set<String> uris) {
        if (uris == null || uris.isEmpty()) return;
        Set<String> fav = favorites();
        fav.removeAll(uris);
        p.edit().putStringSet("favorites", fav).apply();
        ArrayList<HistoryEntry> hist = history();
        for (int i = hist.size() - 1; i >= 0; i--)
            if (uris.contains(hist.get(i).item.uri)) hist.remove(i);
        saveHistory(hist);
        ArrayList<Playlist> pls = playlists();
        for (Playlist pl : pls)
            for (int i = pl.items.size() - 1; i >= 0; i--)
                if (uris.contains(pl.items.get(i).uri)) pl.items.remove(i);
        savePlaylists(pls);
        try {
            JSONObject resume = new JSONObject(p.getString("resume2", "{}"));
            JSONObject counts = new JSONObject(p.getString("counts", "{}"));
            JSONObject marks = new JSONObject(p.getString("bookmarks", "{}"));
            for (String u : uris) {
                resume.remove(u);
                counts.remove(u);
                marks.remove(u);
            }
            p.edit().putString("resume2", resume.toString())
                    .putString("counts", counts.toString())
                    .putString("bookmarks", marks.toString()).apply();
        } catch (Exception ignored) {}
        for (String u : uris) removeDownload(u);
    }

    /** Reflect a file rename in remembered snapshots (uri unchanged). */
    public void renameItem(String uri, String newTitle, String newDisplayName,
                           String newPath) {
        ArrayList<HistoryEntry> hist = history();
        for (HistoryEntry e : hist) if (e.item.uri.equals(uri)) {
            e.item.title = newTitle;
            e.item.displayName = newDisplayName;
            if (newPath != null && !newPath.isEmpty()) e.item.path = newPath;
        }
        saveHistory(hist);
        ArrayList<Playlist> pls = playlists();
        for (Playlist pl : pls) for (MediaItem m : pl.items)
            if (m.uri.equals(uri)) {
                m.title = newTitle;
                m.displayName = newDisplayName;
                if (newPath != null && !newPath.isEmpty()) m.path = newPath;
            }
        savePlaylists(pls);
        try {
            JSONObject resume = new JSONObject(p.getString("resume2", "{}"));
            JSONObject o = resume.optJSONObject(uri);
            if (o != null) {
                JSONObject item = o.optJSONObject("item");
                if (item != null) {
                    item.put("title", newTitle);
                    item.put("displayName", newDisplayName);
                    if (newPath != null && !newPath.isEmpty()) item.put("path", newPath);
                }
                p.edit().putString("resume2", resume.toString()).apply();
            }
        } catch (Exception ignored) {}
        ArrayList<DownloadRecord> dls = downloads();
        boolean changed = false;
        for (DownloadRecord r : dls) if (r.uri.equals(uri)) {
            r.name = newDisplayName;
            if (newPath != null && !newPath.isEmpty()) r.path = newPath;
            changed = true;
        }
        if (changed) saveDownloads(dls);
    }

    // ---------- Completed downloads (v2.7) ----------
    // Source URLs are deliberately not persisted (they may carry a
    // password); only the saved file's identity is kept.
    public static class DownloadRecord {
        public String name;
        public String uri;   // content:// (API 29+) or file path (older)
        public String path;  // filesystem path when known, for scanning
        public long size;
        public long date;
        public boolean isVideo;
    }

    public ArrayList<DownloadRecord> downloads() {
        ArrayList<DownloadRecord> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p.getString("downloads", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                DownloadRecord r = new DownloadRecord();
                r.name = o.optString("name");
                r.uri = o.optString("uri");
                r.path = o.optString("path");
                r.size = o.optLong("size");
                r.date = o.optLong("date");
                r.isVideo = o.optBoolean("video", true);
                if (!r.uri.isEmpty()) out.add(r);
            }
        } catch (Exception ignored) {}
        return out;
    }

    public void addDownload(DownloadRecord rec) {
        if (rec == null || rec.uri == null || rec.uri.isEmpty()) return;
        ArrayList<DownloadRecord> list = downloads();
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).uri.equals(rec.uri)) list.remove(i);
        }
        list.add(0, rec);
        while (list.size() > 200) list.remove(list.size() - 1);
        saveDownloads(list);
    }

    public void removeDownload(String uri) {
        ArrayList<DownloadRecord> list = downloads();
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).uri.equals(uri)) list.remove(i);
        }
        saveDownloads(list);
    }

    private void saveDownloads(ArrayList<DownloadRecord> list) {
        JSONArray a = new JSONArray();
        try {
            for (DownloadRecord r : list) {
                JSONObject o = new JSONObject();
                o.put("name", r.name);
                o.put("uri", r.uri);
                o.put("path", r.path);
                o.put("size", r.size);
                o.put("date", r.date);
                o.put("video", r.isVideo);
                a.put(o);
            }
        } catch (Exception ignored) {}
        p.edit().putString("downloads", a.toString()).apply();
    }

    // ---------- App lock PIN (hashed) ----------
    public boolean hasPin() {
        String h = p.getString("pinHash", "");
        return h != null && !h.isEmpty();
    }

    public void setPin(String pin) {
        if (pin == null || pin.isEmpty()) {
            p.edit().remove("pinHash").apply();
        } else {
            p.edit().putString("pinHash", hash(pin)).apply();
        }
    }

    public boolean checkPin(String pin) {
        return hasPin() && hash(pin == null ? "" : pin).equals(p.getString("pinHash", ""));
    }

    private String hash(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(("zenplay:" + s).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) { return ""; }
    }

    // ---------- Backup / restore ----------
    public String exportJson(Context c) {
        JSONObject root = new JSONObject();
        try {
            root.put("app", "VM Player");
            root.put("version", 1);
            JSONObject store = new JSONObject();
            for (String k : new String[]{"history", "counts", "resume2", "playlists", "bookmarks"}) {
                store.put(k, p.getString(k, ""));
            }
            store.put("favorites", new JSONArray(p.getStringSet("favorites", new HashSet<>())));
            store.put("hiddenFolders", new JSONArray(p.getStringSet("hiddenFolders", new HashSet<>())));
            root.put("store", store);
            SharedPreferences s = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
            JSONObject settings = new JSONObject();
            for (String k : s.getAll().keySet()) {
                Object v = s.getAll().get(k);
                if (v instanceof String || v instanceof Boolean || v instanceof Integer
                        || v instanceof Float || v instanceof Long) {
                    settings.put(k, v);
                }
            }
            root.put("settings", settings);
        } catch (Exception ignored) {}
        return root.toString();
    }

    public boolean importJson(Context c, String json) {
        try {
            JSONObject root = new JSONObject(json);
            String appTag = root.optString("app");
            // Accept pre-rename backups too (old app name).
            if (!"VM Player".equals(appTag) && !"ZenPlay".equals(appTag)) return false;
            JSONObject store = root.optJSONObject("store");
            if (store != null) {
                SharedPreferences.Editor e = p.edit();
                for (String k : new String[]{"history", "counts", "resume2", "playlists", "bookmarks"}) {
                    String v = store.optString(k, "");
                    if (!v.isEmpty()) e.putString(k, v);
                }
                JSONArray fav = store.optJSONArray("favorites");
                if (fav != null) {
                    Set<String> s = new HashSet<>();
                    for (int i = 0; i < fav.length(); i++) s.add(fav.optString(i));
                    e.putStringSet("favorites", s);
                }
                JSONArray hid = store.optJSONArray("hiddenFolders");
                if (hid != null) {
                    Set<String> s = new HashSet<>();
                    for (int i = 0; i < hid.length(); i++) s.add(hid.optString(i));
                    e.putStringSet("hiddenFolders", s);
                }
                e.apply();
            }
            JSONObject settings = root.optJSONObject("settings");
            if (settings != null) {
                SharedPreferences.Editor e =
                        c.getSharedPreferences("settings", Context.MODE_PRIVATE).edit();
                Iterator<String> it = settings.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    Object v = settings.opt(k);
                    if (v instanceof String) e.putString(k, (String) v);
                    else if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
                    else if (v instanceof Integer) e.putInt(k, (Integer) v);
                    else if (v instanceof Double) e.putFloat(k, ((Double) v).floatValue());
                    else if (v instanceof Long) e.putLong(k, (Long) v);
                }
                e.apply();
            }
            return true;
        } catch (Exception e) { return false; }
    }
}
