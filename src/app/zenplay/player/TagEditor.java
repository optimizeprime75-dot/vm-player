package app.zenplay.player;

import android.content.Context;
import android.net.Uri;
import android.os.Build;

import org.jaudiotagger.audio.AudioFile;
import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.tag.FieldKey;
import org.jaudiotagger.tag.Tag;
import org.jaudiotagger.tag.TagOptionSingleton;
import org.jaudiotagger.tag.images.Artwork;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Real audio tag editing (v2.1) via JAudioTagger (LGPL): MP3 ID3v2,
 * FLAC/OGG Vorbis comments, M4A/MP4 atoms, WMA/WAV where supported.
 *
 * Safety: the original file is never edited in place. We copy it to a
 * temp file, edit + verify by re-reading the temp copy, and only then
 * replace the original (MainActivity handles MediaStore consent).
 * Any failure before the replace leaves the original untouched.
 *
 * JAudioTagger uses java.nio.file on its read/write path, which needs
 * API 26+; callers must gate on isSupported() (minSdk stays 24).
 */
public class TagEditor {
    // Staged album-art change (v2.7), applied together with tags.
    public static final int ART_KEEP = 0;
    public static final int ART_SET = 1;
    public static final int ART_REMOVE = 2;

    public static final String[] KEYS = {"title", "artist", "album", "genre", "year", "track"};
    private static final FieldKey[] FIELD_KEYS = {
            FieldKey.TITLE, FieldKey.ARTIST, FieldKey.ALBUM,
            FieldKey.GENRE, FieldKey.YEAR, FieldKey.TRACK};

    static {
        try {
            TagOptionSingleton.getInstance().setAndroid(true);
            Logger.getLogger("org.jaudiotagger").setLevel(Level.OFF);
        } catch (Throwable ignored) {}
    }

    public static boolean isSupported() {
        return Build.VERSION.SDK_INT >= 26;
    }

    public static String extensionOf(MediaItem item) {
        String src = item.path != null && !item.path.isEmpty() ? item.path : item.uri;
        String s = src.toLowerCase(Locale.US);
        int q = s.indexOf('?');
        if (q > 0) s = s.substring(0, q);
        int dot = s.lastIndexOf('.');
        return dot >= 0 ? s.substring(dot + 1) : "";
    }

    public static boolean isTagEditable(MediaItem item) {
        if (item == null || item.isVideo || !isSupported()) return false;
        switch (extensionOf(item)) {
            case "mp3": case "flac": case "ogg": case "oga":
            case "m4a": case "m4b": case "mp4": case "wma": case "wav":
                return true;
            default:
                return false;
        }
    }

    /**
     * Album-art embedding is offered only where JAudioTagger writes
     * a real picture field reliably: MP3 (ID3 APIC), FLAC (picture
     * block), OGG/OGA (Vorbis picture comment), M4A/M4B/MP4 (covr).
     * WAV/WMA tags stay editable, but art is reported unsupported.
     */
    public static boolean isArtEditable(MediaItem item) {
        if (item == null || item.isVideo || !isSupported()) return false;
        switch (extensionOf(item)) {
            case "mp3": case "flac": case "ogg": case "oga":
            case "m4a": case "m4b": case "mp4":
                return true;
            default:
                return false;
        }
    }

    /** Current embedded cover bytes from a temp copy, or null. */
    public static byte[] readArtwork(File temp, String ext) throws Exception {
        AudioFile af = AudioFileIO.readAs(temp, ext);
        Tag tag = af.getTag();
        if (tag == null) return null;
        Artwork art = tag.getFirstArtwork();
        if (art == null || art.isLinked()) return null;
        byte[] data = art.getBinaryData();
        return data == null || data.length == 0 ? null : data;
    }

    /** Copy the media file into app cache with a proper extension. */
    public static File copyToTemp(Context c, MediaItem item) throws Exception {
        String ext = extensionOf(item);
        if (ext.isEmpty()) ext = "mp3";
        File dir = new File(c.getCacheDir(), "tagedit");
        if (!dir.exists()) dir.mkdirs();
        File temp = new File(dir, "edit-" + System.currentTimeMillis() + "." + ext);
        InputStream in = null;
        OutputStream out = null;
        try {
            if (item.path != null && !item.path.isEmpty()
                    && new File(item.path).canRead()) {
                in = new FileInputStream(item.path);
            } else {
                in = c.getContentResolver().openInputStream(Uri.parse(item.uri));
            }
            if (in == null) throw new Exception(Lang.tr("ফাইল পড়া গেল না"));
            out = new FileOutputStream(temp);
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) {}
            if (out != null) try { out.close(); } catch (Exception ignored) {}
        }
        if (temp.length() == 0) {
            temp.delete();
            throw new Exception(Lang.tr("ফাইল খালি বা পড়া যায়নি"));
        }
        return temp;
    }

    /** Read current tag values from a temp copy. Missing values = "". */
    public static HashMap<String, String> readTags(File temp, String ext) throws Exception {
        HashMap<String, String> out = new HashMap<>();
        for (String k : KEYS) out.put(k, "");
        AudioFile af = AudioFileIO.readAs(temp, ext);
        Tag tag = af.getTag();
        if (tag != null) {
            for (int i = 0; i < KEYS.length; i++) {
                try {
                    String v = tag.getFirst(FIELD_KEYS[i]);
                    out.put(KEYS[i], v == null ? "" : v);
                } catch (Exception ignored) {}
            }
        }
        return out;
    }

    /**
     * Apply values to the temp copy and verify by re-reading.
     * Empty value deletes that field. Throws on any failure; the
     * caller must not replace the original if this throws.
     */
    public static void writeTags(File temp, String ext,
                                 HashMap<String, String> values) throws Exception {
        writeTags(temp, ext, values, ART_KEEP, null, 0, 0);
    }

    /**
     * Apply tag values (null = leave text fields alone) plus a staged
     * album-art change to the temp copy, then verify by re-reading.
     * artJpeg is the already center-cropped JPEG for ART_SET, with its
     * pixel size (FLAC picture blocks store width/height). Throws on
     * any failure; the caller must not replace the original then.
     */
    public static void writeTags(File temp, String ext,
                                 HashMap<String, String> values,
                                 int artAction, byte[] artJpeg,
                                 int artWidth, int artHeight) throws Exception {
        AudioFile af = AudioFileIO.readAs(temp, ext);
        Tag tag = af.getTagOrCreateAndSetDefault();
        if (values != null) {
            for (int i = 0; i < KEYS.length; i++) {
                String v = values.get(KEYS[i]);
                if (v == null) continue;
                v = v.trim();
                if (v.isEmpty()) {
                    try { tag.deleteField(FIELD_KEYS[i]); } catch (Exception ignored) {}
                } else {
                    tag.setField(FIELD_KEYS[i], v);
                }
            }
        }
        if (artAction == ART_SET) {
            if (artJpeg == null || artJpeg.length == 0) {
                throw new Exception(Lang.t("art_verify_failed"));
            }
            // Own Artwork impl: JAudioTagger's AndroidArtwork throws
            // from setImageFromData(), which FLAC/OGG createField()
            // calls, so those formats could never embed art with it.
            // We already know the JPEG size, so report success.
            Artwork art = new CoverArt(artJpeg, artWidth, artHeight);
            try { tag.deleteArtworkField(); } catch (Exception ignored) {}
            tag.setField(art);
        } else if (artAction == ART_REMOVE) {
            tag.deleteArtworkField();
        }
        af.commit();
        // Verify: re-read and compare non-empty values.
        if (values != null) {
            HashMap<String, String> check = readTags(temp, ext);
            for (String k : KEYS) {
                String want = values.get(k);
                if (want == null || want.trim().isEmpty()) continue;
                String got = check.get(k);
                if (got == null || !got.trim().equals(want.trim())) {
                    throw new Exception(Lang.tr("tag যাচাই মিলল না (") + k + ")");
                }
            }
        }
        if (artAction == ART_SET || artAction == ART_REMOVE) {
            byte[] got = readArtwork(temp, ext);
            if (artAction == ART_REMOVE) {
                if (got != null) throw new Exception(Lang.t("art_verify_failed"));
            } else if (got == null || got.length < 3
                    || (got[0] & 0xFF) != 0xFF || (got[1] & 0xFF) != 0xD8) {
                // Embedded art must come back as a real JPEG.
                throw new Exception(Lang.t("art_verify_failed"));
            }
        }
    }

    /** Minimal front-cover JPEG artwork with known dimensions. */
    private static class CoverArt implements Artwork {
        private byte[] binaryData;
        private String mimeType = "image/jpeg";
        private String description = "";
        private int pictureType = 3; // front cover
        private int width;
        private int height;

        CoverArt(byte[] jpeg, int width, int height) {
            this.binaryData = jpeg;
            this.width = width;
            this.height = height;
        }

        @Override public byte[] getBinaryData() { return binaryData; }
        @Override public void setBinaryData(byte[] data) { binaryData = data; }
        @Override public String getMimeType() { return mimeType; }
        @Override public void setMimeType(String mime) { mimeType = mime; }
        @Override public String getDescription() { return description; }
        @Override public void setDescription(String desc) { description = desc; }
        @Override public int getWidth() { return width; }
        @Override public void setWidth(int w) { width = w; }
        @Override public int getHeight() { return height; }
        @Override public void setHeight(int h) { height = h; }
        @Override public int getPictureType() { return pictureType; }
        @Override public void setPictureType(int type) { pictureType = type; }
        @Override public boolean isLinked() { return false; }
        @Override public void setLinked(boolean linked) {}
        @Override public String getImageUrl() { return ""; }
        @Override public void setImageUrl(String url) {}
        @Override public boolean setImageFromData() {
            return binaryData != null && binaryData.length > 0;
        }
        @Override public Object getImage() { return null; }
        @Override public void setFromFile(File file) {}
        @Override public void setFromMetadataBlockDataPicture(
                org.jaudiotagger.audio.flac.metadatablock.MetadataBlockDataPicture block) {}
    }

    /** Plain file copy; used to keep a pre-edit backup for restore. */
    public static void copyFile(File from, File to) throws Exception {
        OutputStream out = new FileOutputStream(to);
        try {
            copyFileTo(from, out);
        } finally {
            out.close();
        }
    }

    /** Stream temp file bytes into an output stream (original replace). */
    public static void copyFileTo(File temp, OutputStream out) throws Exception {
        InputStream in = new FileInputStream(temp);
        try {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
        } finally {
            in.close();
        }
    }
}
