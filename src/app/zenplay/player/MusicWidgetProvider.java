package app.zenplay.player;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.widget.RemoteViews;

import java.io.InputStream;

/**
 * Home-screen music widget (v2.1): album art, title/artist and
 * prev / play-pause / next wired to PlaybackService. Tapping the
 * title/art opens the music screen. PlaybackService calls
 * updateAll() on every state change.
 */
public class MusicWidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) updateOne(context, manager, id);
    }

    public static void updateAll(Context context) {
        try {
            AppWidgetManager manager = AppWidgetManager.getInstance(context);
            int[] ids = manager.getAppWidgetIds(
                    new ComponentName(context, MusicWidgetProvider.class));
            for (int id : ids) updateOne(context, manager, id);
        } catch (Exception ignored) {}
    }

    private static void updateOne(Context context, AppWidgetManager manager, int id) {
        try {
            RemoteViews rv = new RemoteViews(context.getPackageName(),
                    R.layout.widget_music);
            PlaybackService s = PlaybackService.get();
            MediaItem item = s == null ? null : s.currentItem();
            boolean playing = s != null && s.isPlaying();
            rv.setTextViewText(R.id.widget_title,
                    item == null ? Lang.tr("VM Player ") : item.title);
            rv.setTextViewText(R.id.widget_artist,
                    item == null ? Lang.tr("গান চালাতে tap করুন") : item.artist);
            rv.setImageViewResource(R.id.widget_toggle,
                    playing ? R.drawable.ic_pause : R.drawable.ic_play);

            Bitmap art = null;
            if (item != null && item.albumId > 0) {
                try {
                    Uri uri = Uri.parse(
                            "content://media/external/audio/albumart/" + item.albumId);
                    InputStream in = context.getContentResolver().openInputStream(uri);
                    if (in != null) {
                        Bitmap full = BitmapFactory.decodeStream(in);
                        in.close();
                        if (full != null) {
                            art = Bitmap.createScaledBitmap(full, 160, 160, true);
                            if (art != full) full.recycle();
                        }
                    }
                } catch (Exception ignored) {}
            }
            if (art != null) rv.setImageViewBitmap(R.id.widget_art, art);
            else rv.setImageViewResource(R.id.widget_art, R.drawable.ic_stat);

            rv.setOnClickPendingIntent(R.id.widget_prev,
                    serviceIntent(context, PlaybackService.ACTION_PREV, 21));
            rv.setOnClickPendingIntent(R.id.widget_toggle,
                    serviceIntent(context, PlaybackService.ACTION_TOGGLE, 22));
            rv.setOnClickPendingIntent(R.id.widget_next,
                    serviceIntent(context, PlaybackService.ACTION_NEXT, 23));
            Intent open = new Intent(context, MusicActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent openPi = PendingIntent.getActivity(context, 24, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            rv.setOnClickPendingIntent(R.id.widget_title, openPi);
            rv.setOnClickPendingIntent(R.id.widget_art, openPi);
            rv.setOnClickPendingIntent(R.id.widget_artist, openPi);
            manager.updateAppWidget(id, rv);
        } catch (Exception ignored) {}
    }

    private static PendingIntent serviceIntent(Context context, String action, int code) {
        Intent i = new Intent(context, PlaybackService.class).setAction(action);
        // getForegroundService so tapping play can start playback from
        // the widget even when the service is not running yet (API 26+).
        if (Build.VERSION.SDK_INT >= 26) {
            return PendingIntent.getForegroundService(context, code, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        }
        return PendingIntent.getService(context, code, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
