package app.zenplay.player;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.IBinder;

/**
 * Foreground-service wrapper for Power-player background audio (v2.1).
 * The libVLC player itself stays owned by PowerPlayerActivity; this
 * service only provides the media notification + lock-screen
 * MediaSession controls (play/pause, ±seek, stop, tap to return)
 * while the activity is in the background. If the activity dies,
 * actions stop the service instead of crashing.
 */
public class PowerBgService extends Service {
    public static final String ACTION_SHOW = "app.zenplay.POWER_BG_SHOW";
    public static final String ACTION_TOGGLE = "app.zenplay.POWER_BG_TOGGLE";
    public static final String ACTION_FWD = "app.zenplay.POWER_BG_FWD";
    public static final String ACTION_BACK = "app.zenplay.POWER_BG_BACK";
    public static final String ACTION_STOP = "app.zenplay.POWER_BG_STOP";

    private static boolean running = false;
    private MediaSession session;

    public static void show(Context c) {
        // One active playback at a time: pause music service if needed.
        try {
            PlaybackService music = PlaybackService.get();
            if (music != null && music.isPlaying()) music.pause();
        } catch (Exception ignored) {}
        Intent i = new Intent(c, PowerBgService.class).setAction(ACTION_SHOW);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Exception ignored) {}
    }

    /** Refresh notification if the service is up (title/state changed). */
    public static void refresh(Context c) {
        if (running) show(c);
    }

    public static void hide(Context c) {
        try { c.stopService(new Intent(c, PowerBgService.class)); }
        catch (Exception ignored) {}
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                    "power_bg", Lang.tr("VM Player ভিডিও অডিও"), NotificationManager.IMPORTANCE_LOW);
            ch.setDescription(Lang.tr("ব্যাকগ্রাউন্ডে চলা ভিডিওর অডিও নিয়ন্ত্রণ"));
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
        session = new MediaSession(this, "VM Player Power");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { hostToggle(true); }
            @Override public void onPause() { hostToggle(false); }
            @Override public void onSeekTo(long pos) {
                PowerPlayerActivity h = PowerPlayerActivity.bgHost();
                if (h != null) h.bgSeekTo(pos);
                updateNotification();
            }
            @Override public void onFastForward() { hostSeekBy(10000); }
            @Override public void onRewind() { hostSeekBy(-10000); }
            @Override public void onStop() { hostStop(); }
        });
        session.setActive(true);
    }

    private void hostToggle(Boolean play) {
        PowerPlayerActivity h = PowerPlayerActivity.bgHost();
        if (h == null) { stopSelfClean(); return; }
        if (play == null || play != h.bgIsPlaying()) h.bgToggle();
        updateNotification();
    }

    private void hostSeekBy(int deltaMs) {
        PowerPlayerActivity h = PowerPlayerActivity.bgHost();
        if (h == null) { stopSelfClean(); return; }
        h.bgSeekBy(deltaMs);
        updateNotification();
    }

    private void hostStop() {
        PowerPlayerActivity h = PowerPlayerActivity.bgHost();
        if (h != null) h.bgStop();
        stopSelfClean();
    }

    private void stopSelfClean() {
        try { stopForeground(true); } catch (Exception ignored) {}
        stopSelf();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_SHOW : intent.getAction();
        if (action == null) action = ACTION_SHOW;
        switch (action) {
            case ACTION_TOGGLE: hostToggle(null); break;
            case ACTION_FWD: hostSeekBy(10000); break;
            case ACTION_BACK: hostSeekBy(-10000); break;
            case ACTION_STOP: hostStop(); break;
            default:
                updateNotification();
                if (PowerPlayerActivity.bgHost() == null) stopSelfClean();
                break;
        }
        return START_NOT_STICKY;
    }

    private PendingIntent actionIntent(String action, int code) {
        Intent i = new Intent(this, PowerBgService.class).setAction(action);
        return PendingIntent.getService(this, code, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void updateNotification() {
        PowerPlayerActivity h = PowerPlayerActivity.bgHost();
        String title = h == null ? "VM Player" : h.bgTitle();
        boolean playing = h != null && h.bgIsPlaying();
        Intent open = new Intent(this, PowerPlayerActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent contentPi = PendingIntent.getActivity(this, 31, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, "power_bg");
        else b = new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(Lang.tr("ব্যাকগ্রাউন্ড অডিও চলছে"))
                .setContentIntent(contentPi)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(playing)
                .addAction(new Notification.Action.Builder(null, "10s",
                        actionIntent(ACTION_BACK, 32)).build())
                .addAction(new Notification.Action.Builder(null,
                        playing ? Lang.tr("থামাও") : Lang.tr("চালাও"),
                        actionIntent(ACTION_TOGGLE, 33)).build())
                .addAction(new Notification.Action.Builder(null, "10s ",
                        actionIntent(ACTION_FWD, 34)).build())
                .addAction(new Notification.Action.Builder(null, Lang.tr("বন্ধ"),
                        actionIntent(ACTION_STOP, 35)).build());
        if (session != null) {
            b.setStyle(new Notification.MediaStyle()
                    .setMediaSession(session.getSessionToken())
                    .setShowActionsInCompactView(0, 1, 2));
        }
        Notification n = b.build();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(1002, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(1002, n);
            }
        } catch (Exception e) {
            try { startForeground(1002, n); } catch (Exception ignored) {}
        }
        if (session != null) {
            long dur = h == null ? 0 : h.bgDuration();
            session.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, Lang.tr("VM Player "))
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, dur)
                    .build());
            long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                    | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_STOP
                    | PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_REWIND;
            session.setPlaybackState(new PlaybackState.Builder()
                    .setActions(actions)
                    .setState(playing ? PlaybackState.STATE_PLAYING
                                    : PlaybackState.STATE_PAUSED,
                            h == null ? 0 : h.bgPosition(), playing ? 1f : 0f)
                    .build());
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        if (session != null) {
            try { session.setActive(false); session.release(); }
            catch (Exception ignored) {}
            session = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
