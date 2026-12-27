package app.zenplay.player;

import org.json.JSONObject;

public class MediaItem {
    public String uri;
    public String title;
    public String artist;
    public long durationMs;
    public long sizeBytes;
    public long albumId;
    public boolean isVideo;
    // v1.1 metadata
    public long id = 0;
    public String path = "";
    public String folder = "";
    public String album = "";
    public long dateAdded = 0;
    public String mime = "";
    public String displayName = ""; // real file name incl. extension (v3.5)

    public MediaItem(String uri, String title, String artist, long durationMs,
                     long sizeBytes, long albumId, boolean isVideo) {
        this.uri = uri == null ? "" : uri;
        this.title = title == null || title.isEmpty() ? Lang.tr("অজানা") : title;
        this.artist = artist == null ? "" : artist;
        this.durationMs = durationMs;
        this.sizeBytes = sizeBytes;
        this.albumId = albumId;
        this.isVideo = isVideo;
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("uri", uri); o.put("title", title); o.put("artist", artist);
            o.put("dur", durationMs); o.put("size", sizeBytes);
            o.put("albumId", albumId); o.put("video", isVideo);
            o.put("id", id); o.put("path", path); o.put("folder", folder);
            o.put("album", album); o.put("date", dateAdded); o.put("mime", mime);
            o.put("displayName", displayName);
        } catch (Exception ignored) {}
        return o;
    }

    public static MediaItem fromJson(JSONObject o) {
        if (o == null) return null;
        MediaItem m = new MediaItem(o.optString("uri"), o.optString("title"),
                o.optString("artist"), o.optLong("dur"), o.optLong("size"),
                o.optLong("albumId"), o.optBoolean("video"));
        m.id = o.optLong("id");
        m.path = o.optString("path");
        m.folder = o.optString("folder");
        m.album = o.optString("album");
        m.dateAdded = o.optLong("date");
        m.mime = o.optString("mime");
        m.displayName = o.optString("displayName");
        return m.uri.isEmpty() ? null : m;
    }
}
