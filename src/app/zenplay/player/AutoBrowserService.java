package app.zenplay.player;

import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.media.MediaDescription;
import android.media.browse.MediaBrowser;
import android.media.session.MediaSession;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.service.media.MediaBrowserService;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/**
 * Android Auto / media-browser front-end for VM Player music.
 *
 * Browsing tree:
 *   root
 *     cat:all        -> every song (playable leaves)
 *     cat:albums     -> album:<enc album>   -> songs of that album
 *     cat:artists    -> artist:<enc artist> -> songs of that artist
 *     cat:playlists  -> playlist:<enc id>   -> songs of that playlist
 *
 * Playable leaf mediaId scheme (parts Uri.encode'd, so ':' never appears
 * inside a part and splitting on ':' is safe):
 *   play:<contextType>:<enc contextKey>:<enc songUri>
 *   contextType = all | album | artist | playlist | search
 *   contextKey  = album name / artist name / playlist id / search query,
 *                 empty for "all".
 * The context lets playback rebuild the exact queue the user was browsing
 * (so next/previous stay inside that album/artist/playlist), instead of
 * playing a single isolated song.
 *
 * Playback itself stays in PlaybackService: this service hands Auto the
 * PlaybackService MediaSession token (see trySetSessionToken), and the
 * static handlePlayFromMediaId / handlePlayFromSearch methods below are
 * meant to be called from PlaybackService's MediaSession.Callback.
 *
 * Framework APIs only (no AndroidX), minSdk 24.
 */
public class AutoBrowserService extends MediaBrowserService {

    private static final String ROOT_ID = "root";
    private static final String CAT_ALL = "cat:all";
    private static final String CAT_ALBUMS = "cat:albums";
    private static final String CAT_ARTISTS = "cat:artists";
    private static final String CAT_PLAYLISTS = "cat:playlists";

    private static String unknownArtist() { return Lang.tr("অজানা শিল্পী"); }
    private static String unknownAlbum() { return Lang.tr("অজানা অ্যালবাম"); }

    // Short-lived cache so Auto's repeated onLoadChildren calls (root,
    // category, album...) do not re-query MediaStore every time, and so
    // the browse list and the rebuilt queue use identical ordering.
    private static final long CACHE_TTL_MS = 30_000;
    private static ArrayList<MediaItem> cachedSongs;
    private static long cachedAtMs;

    private MediaSession.Token lastToken;

    // ------------------------------------------------------------------
    // Lifecycle / session token
    // ------------------------------------------------------------------

    @Override
    public void onCreate() {
        super.onCreate();
        // If PlaybackService has never run in this process there is no
        // MediaSession token to give Auto, and taps in the car would go
        // nowhere. Try to create it (plain startService, NOT
        // startForegroundService: with an empty queue PlaybackService
        // never calls startForeground, which would crash an FGS start).
        // ACTION_PREPARE_QUEUE with a stale queue only prepares paused;
        // with an empty queue it just creates the service + session.
        // Background-start restrictions may reject this; browsing still
        // works and the token is retried in onGetRoot/onLoadChildren.
        if (PlaybackService.getSessionToken() == null) {
            try {
                Intent i = new Intent(this, PlaybackService.class);
                i.setAction(PlaybackService.ACTION_PREPARE_QUEUE);
                i.putExtra("index", QueueHolder.musicIndex);
                startService(i);
            } catch (Exception ignored) {
            }
        }
        trySetSessionToken();
    }

    /**
     * Give Auto the PlaybackService session so transport controls and
     * playFromMediaId/playFromSearch land in PlaybackService's callback.
     * Requires PlaybackService.getSessionToken() (static, may return null
     * when the service is not running).
     */
    private void trySetSessionToken() {
        try {
            MediaSession.Token token = PlaybackService.getSessionToken();
            if (token != null && token != lastToken) {
                setSessionToken(token);
                lastToken = token;
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    public BrowserRoot onGetRoot(String clientPackageName, int clientUid,
                                 Bundle rootHints) {
        // Accept all clients (Android Auto, Assistant, other media
        // browsers). Note: this exposes library metadata (titles/artists)
        // to any app that binds; restrict by clientPackageName here if
        // that ever matters.
        if (lastToken == null) {
            // PlaybackService may still be starting from onCreate above;
            // its onCreate runs on the main thread while we are on a
            // binder thread, so a short wait usually lets the token
            // arrive before the client finishes connecting and asks for it.
            for (int i = 0; i < 12 && PlaybackService.getSessionToken() == null; i++) {
                try { Thread.sleep(50); } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        trySetSessionToken();

        Bundle extras = new Bundle();
        // Content-style hints (string keys read by Android Auto; harmless
        // if ignored). 1 = list item style.
        extras.putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true);
        extras.putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", 1);
        extras.putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1);
        return new BrowserRoot(ROOT_ID, extras);
    }

    // ------------------------------------------------------------------
    // Browsing
    // ------------------------------------------------------------------

    @Override
    public void onLoadChildren(final String parentId,
                               final Result<List<MediaBrowser.MediaItem>> result) {
        trySetSessionToken();
        result.detach();
        new Thread(() -> {
            List<MediaBrowser.MediaItem> out;
            try {
                out = childrenFor(getApplicationContext(), parentId);
            } catch (Exception e) {
                out = new ArrayList<>();
            }
            result.sendResult(out);
        }, "zenplay-auto-browse").start();
    }

    // Framework MediaBrowserService has no onSearch callback (compat-only);
    // voice search arrives via MediaSession onPlayFromSearch instead.
    public void onSearch(final String query, Bundle extras,
                         final Result<List<MediaBrowser.MediaItem>> result) {
        result.detach();
        new Thread(() -> {
            List<MediaBrowser.MediaItem> out = new ArrayList<>();
            try {
                String q = query == null ? "" : query.trim();
                for (MediaItem m : searchSongs(loadAllSongs(getApplicationContext()), q)) {
                    out.add(playableItem(m, "search", q));
                }
            } catch (Exception ignored) {
            }
            result.sendResult(out);
        }, "zenplay-auto-search").start();
    }

    private static List<MediaBrowser.MediaItem> childrenFor(Context ctx, String parentId) {
        List<MediaBrowser.MediaItem> out = new ArrayList<>();
        if (parentId == null) return out;

        if (ROOT_ID.equals(parentId)) {
            ArrayList<MediaItem> songs = loadAllSongs(ctx);
            int playlists = 0;
            try { playlists = new Store(ctx).playlists().size(); } catch (Exception ignored) {}
            out.add(browsableItem(CAT_ALL, Lang.tr("সব গান"),
                    songs.size() + Lang.tr("টি গান"), null));
            out.add(browsableItem(CAT_ALBUMS, Lang.tr("অ্যালবাম"),
                    groupBy(songs, true).size() + Lang.tr("টি অ্যালবাম"), null));
            out.add(browsableItem(CAT_ARTISTS, Lang.tr("শিল্পী"),
                    groupBy(songs, false).size() + Lang.tr("জন শিল্পী"), null));
            out.add(browsableItem(CAT_PLAYLISTS, Lang.tr("প্লেলিস্ট"),
                    playlists + Lang.tr("টি প্লেলিস্ট"), null));
            return out;
        }

        if (CAT_ALL.equals(parentId)) {
            for (MediaItem m : loadAllSongs(ctx)) out.add(playableItem(m, "all", ""));
            return out;
        }

        if (CAT_ALBUMS.equals(parentId) || CAT_ARTISTS.equals(parentId)) {
            boolean byAlbum = CAT_ALBUMS.equals(parentId);
            LinkedHashMap<String, ArrayList<MediaItem>> groups =
                    groupBy(loadAllSongs(ctx), byAlbum);
            for (String key : groups.keySet()) {
                ArrayList<MediaItem> items = groups.get(key);
                String title = key.isEmpty()
                        ? (byAlbum ? unknownAlbum() : unknownArtist()) : key;
                String subtitle = byAlbum
                        ? items.get(0).artist + " • " + items.size() + Lang.tr("টি গান")
                        : items.size() + Lang.tr("টি গান");
                out.add(browsableItem(
                        (byAlbum ? "album:" : "artist:") + Uri.encode(key),
                        title, subtitle, albumArtUri(items.get(0).albumId)));
            }
            return out;
        }

        if (CAT_PLAYLISTS.equals(parentId)) {
            for (Store.Playlist pl : new Store(ctx).playlists()) {
                ArrayList<MediaItem> music = musicOnly(pl.items);
                Uri icon = music.isEmpty() ? null : albumArtUri(music.get(0).albumId);
                out.add(browsableItem("playlist:" + Uri.encode(pl.id),
                        pl.name, music.size() + Lang.tr("টি গান"), icon));
            }
            return out;
        }

        if (parentId.startsWith("album:") || parentId.startsWith("artist:")
                || parentId.startsWith("playlist:")) {
            String type = parentId.substring(0, parentId.indexOf(':'));
            String key = Uri.decode(parentId.substring(parentId.indexOf(':') + 1));
            for (MediaItem m : queueForContext(ctx, type, key)) {
                out.add(playableItem(m, type, key));
            }
            return out;
        }

        return out; // unknown node -> empty, never crash Auto
    }

    private static MediaBrowser.MediaItem browsableItem(String id, String title,
                                                        String subtitle, Uri iconUri) {
        MediaDescription.Builder b = new MediaDescription.Builder()
                .setMediaId(id)
                .setTitle(title == null || title.isEmpty() ? Lang.tr("অজানা") : title);
        if (subtitle != null && !subtitle.isEmpty()) b.setSubtitle(subtitle);
        if (iconUri != null) b.setIconUri(iconUri);
        return new MediaBrowser.MediaItem(b.build(),
                MediaBrowser.MediaItem.FLAG_BROWSABLE);
    }

    private static MediaBrowser.MediaItem playableItem(MediaItem m,
                                                       String contextType,
                                                       String contextKey) {
        String mediaId = "play:" + contextType + ":"
                + Uri.encode(contextKey == null ? "" : contextKey) + ":"
                + Uri.encode(m.uri);
        MediaDescription.Builder b = new MediaDescription.Builder()
                .setMediaId(mediaId)
                .setTitle(m.title)
                .setSubtitle(m.artist);
        if (m.album != null && !m.album.isEmpty()) b.setDescription(m.album);
        Uri art = albumArtUri(m.albumId);
        if (art != null) b.setIconUri(art);
        return new MediaBrowser.MediaItem(b.build(),
                MediaBrowser.MediaItem.FLAG_PLAYABLE);
    }

    private static Uri albumArtUri(long albumId) {
        if (albumId <= 0) return null;
        return ContentUris.withAppendedId(
                Uri.parse("content://media/external/audio/albumart"), albumId);
    }

    // ------------------------------------------------------------------
    // Library loading + queue building (shared by browse and play)
    // ------------------------------------------------------------------

    /** All music from MediaStore, title order. Empty on no permission. */
    static synchronized ArrayList<MediaItem> loadAllSongs(Context ctx) {
        long now = System.currentTimeMillis();
        if (cachedSongs != null && now - cachedAtMs < CACHE_TTL_MS) {
            return cachedSongs;
        }
        ArrayList<MediaItem> out = new ArrayList<>();
        String[] proj = {
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DATE_ADDED,
        };
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj,
                    MediaStore.Audio.Media.IS_MUSIC + "!=0", null,
                    MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC");
            if (c != null) {
                while (c.moveToNext()) {
                    long id = c.getLong(0);
                    Uri uri = ContentUris.withAppendedId(
                            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id);
                    String artist = c.getString(2);
                    if (artist == null || artist.contains("<unknown>")) {
                        artist = unknownArtist();
                    }
                    MediaItem m = new MediaItem(uri.toString(), c.getString(1),
                            artist, c.getLong(4), c.getLong(5), c.getLong(6), false);
                    m.id = id;
                    m.album = c.isNull(3) ? "" : c.getString(3);
                    if (m.album.contains("<unknown>")) m.album = "";
                    m.dateAdded = c.getLong(7);
                    out.add(m);
                }
            }
        } catch (Exception ignored) {
            // Missing READ_MEDIA_AUDIO / READ_EXTERNAL_STORAGE, provider
            // error, etc. -> empty library in the car, no crash. The user
            // must grant the permission in the phone app first; Android
            // Auto cannot show a permission prompt.
            out = new ArrayList<>();
        } finally {
            if (c != null) c.close();
        }
        // Only cache non-empty results so a permission grant (or songs
        // being added) is picked up on the next browse instead of after
        // the TTL.
        if (!out.isEmpty()) {
            cachedSongs = out;
            cachedAtMs = now;
        }
        return out;
    }

    /** Group songs by album (true) or artist (false), keys sorted A-Z. */
    private static LinkedHashMap<String, ArrayList<MediaItem>> groupBy(
            ArrayList<MediaItem> songs, boolean byAlbum) {
        LinkedHashMap<String, ArrayList<MediaItem>> map = new LinkedHashMap<>();
        for (MediaItem m : songs) {
            String key = byAlbum ? (m.album == null ? "" : m.album)
                                 : (m.artist == null ? "" : m.artist);
            ArrayList<MediaItem> list = map.get(key);
            if (list == null) {
                list = new ArrayList<>();
                map.put(key, list);
            }
            list.add(m);
        }
        ArrayList<String> keys = new ArrayList<>(map.keySet());
        Collections.sort(keys, new Comparator<String>() {
            @Override public int compare(String a, String b) {
                if (a.isEmpty() != b.isEmpty()) return a.isEmpty() ? 1 : -1;
                return a.compareToIgnoreCase(b);
            }
        });
        LinkedHashMap<String, ArrayList<MediaItem>> sorted = new LinkedHashMap<>();
        for (String k : keys) sorted.put(k, map.get(k));
        return sorted;
    }

    private static ArrayList<MediaItem> musicOnly(List<MediaItem> items) {
        ArrayList<MediaItem> out = new ArrayList<>();
        if (items != null) {
            for (MediaItem m : items) if (m != null && !m.isVideo) out.add(m);
        }
        return out;
    }

    /** Songs whose title/artist/album contains the query (any case). */
    private static ArrayList<MediaItem> searchSongs(ArrayList<MediaItem> songs,
                                                    String query) {
        ArrayList<MediaItem> out = new ArrayList<>();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return new ArrayList<>(songs);
        for (MediaItem m : songs) {
            if (contains(m.title, q) || contains(m.artist, q)
                    || contains(m.album, q)) {
                out.add(m);
            }
        }
        return out;
    }

    private static boolean contains(String s, String lowerQuery) {
        return s != null && s.toLowerCase(Locale.ROOT).contains(lowerQuery);
    }

    /**
     * Rebuild the queue for a browse context, in the same order the user
     * saw it. Used both to list children and to start playback.
     */
    static ArrayList<MediaItem> queueForContext(Context ctx, String type, String key) {
        if (type == null) return new ArrayList<>();
        switch (type) {
            case "all":
                return new ArrayList<>(loadAllSongs(ctx));
            case "album": {
                ArrayList<MediaItem> out = new ArrayList<>();
                for (MediaItem m : loadAllSongs(ctx)) {
                    if ((m.album == null ? "" : m.album).equals(key)) out.add(m);
                }
                return out;
            }
            case "artist": {
                ArrayList<MediaItem> out = new ArrayList<>();
                for (MediaItem m : loadAllSongs(ctx)) {
                    if ((m.artist == null ? "" : m.artist).equals(key)) out.add(m);
                }
                return out;
            }
            case "playlist": {
                for (Store.Playlist pl : new Store(ctx).playlists()) {
                    if (pl.id != null && pl.id.equals(key)) {
                        return musicOnly(pl.items);
                    }
                }
                return new ArrayList<>();
            }
            case "search":
                return searchSongs(loadAllSongs(ctx), key);
            default:
                return new ArrayList<>();
        }
    }

    // ------------------------------------------------------------------
    // Playback entry points for PlaybackService's MediaSession.Callback
    // ------------------------------------------------------------------

    /**
     * Wire from PlaybackService session callback:
     *   onPlayFromMediaId(mediaId, extras) ->
     *       AutoBrowserService.handlePlayFromMediaId(this, mediaId)
     * Decodes the leaf mediaId, rebuilds its browse-context queue, sets
     * QueueHolder and starts PlaybackService ACTION_PLAY_QUEUE.
     * Runs the MediaStore work on a background thread; returns true if
     * the request was accepted (non-empty mediaId), not a guarantee the
     * song was still found.
     */
    public static boolean handlePlayFromMediaId(final Context ctx,
                                                final String mediaId) {
        if (ctx == null || mediaId == null || mediaId.isEmpty()) return false;
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            try {
                String[] parts = mediaId.split(":", -1);
                if (parts.length != 4 || !"play".equals(parts[0])) return;
                String type = parts[1];
                String key = Uri.decode(parts[2]);
                String uri = Uri.decode(parts[3]);

                ArrayList<MediaItem> queue = queueForContext(app, type, key);
                int index = indexOfUri(queue, uri);
                if (index < 0) {
                    // Context gone/changed (playlist deleted, song moved):
                    // fall back to the full library if the song still exists.
                    queue = new ArrayList<>(loadAllSongs(app));
                    index = indexOfUri(queue, uri);
                }
                if (index < 0 || queue.isEmpty()) return;
                startPlayback(app, queue, index);
            } catch (Exception ignored) {
            }
        }, "zenplay-auto-play").start();
        return true;
    }

    /**
     * Wire from PlaybackService session callback:
     *   onPlayFromSearch(query, extras) ->
     *       AutoBrowserService.handlePlayFromSearch(this, query)
     * Plays the first title/artist/album match, queue = all matches.
     * Empty query ("play music") plays the whole library from the top.
     * Same async/return-value contract as handlePlayFromMediaId.
     */
    public static boolean handlePlayFromSearch(final Context ctx,
                                               final String query) {
        if (ctx == null) return false;
        final Context app = ctx.getApplicationContext();
        final String q = query == null ? "" : query.trim();
        new Thread(() -> {
            try {
                ArrayList<MediaItem> queue =
                        searchSongs(loadAllSongs(app), q);
                if (queue.isEmpty()) return;
                startPlayback(app, queue, 0);
            } catch (Exception ignored) {
            }
        }, "zenplay-auto-play-search").start();
        return true;
    }

    private static int indexOfUri(ArrayList<MediaItem> queue, String uri) {
        for (int i = 0; i < queue.size(); i++) {
            if (uri.equals(queue.get(i).uri)) return i;
        }
        return -1;
    }

    private static void startPlayback(Context ctx, ArrayList<MediaItem> queue,
                                      int index) {
        QueueHolder.musicQueue = queue;
        QueueHolder.musicIndex = index;
        Intent i = new Intent(ctx, PlaybackService.class);
        i.setAction(PlaybackService.ACTION_PLAY_QUEUE);
        i.putExtra("index", index);
        try {
            // Valid queue => PlaybackService.playAt() calls
            // startForeground synchronously, satisfying the FGS contract.
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
        } catch (Exception e) {
            // FGS launch restriction or similar: plain start may still work
            // if the service is already running.
            try { ctx.startService(i); } catch (Exception ignored) {}
        }
    }
}
