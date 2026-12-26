package app.zenplay.player;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.provider.MediaStore;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Network download engine (v2.7): foreground service (dataSync) so a
 * download keeps running after leaving the browse/online screen.
 * Downloads run one at a time from a queue; progress shows in a
 * notification (with Cancel) and in DownloadsActivity. Destination
 * is Download/VM Player via MediaStore Downloads on API 29+, or the
 * app-specific external Downloads/VM Player folder below that.
 * Partial files are deleted on cancel/failure.
 *
 * Protocols: HTTP/HTTPS (DLNA items are HTTP URLs) and FTP really
 * download via DownloadCore. SMB and live streams are rejected with
 * an honest localized message before anything starts.
 */
public class DownloadService extends Service {
    public static final String ACTION_PROCESS = "app.zenplay.DOWNLOAD_PROCESS";
    public static final String ACTION_CANCEL = "app.zenplay.DOWNLOAD_CANCEL";
    public static final String ACTION_RETRY = "app.zenplay.DOWNLOAD_RETRY";
    private static final String CHANNEL = "downloads";
    private static final int FG_ID = 1003;

    public static final int QUEUED = 0;
    public static final int ACTIVE = 1;
    public static final int DONE = 2;
    public static final int FAILED = 3;
    public static final int CANCELLED = 4;

    public static class Task {
        public final long id;
        public final String url;
        public final String title;
        public volatile String fileName;
        public volatile int status = QUEUED;
        public volatile long done = 0;
        public volatile long total = -1;
        public volatile long speedBps = 0;
        public volatile String error = "";
        public volatile String resultUri = "";
        public volatile String resultPath = "";
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        volatile DownloadCore.Source source;

        Task(long id, String url, String title) {
            this.id = id;
            this.url = url;
            this.title = title == null ? "" : title;
            this.fileName = DownloadCore.preferredFileName(url, title, "", "");
        }

        public int percent() {
            if (total <= 0) return -1;
            return (int) Math.min(100, done * 100 / total);
        }
    }

    private static final ArrayList<Task> TASKS = new ArrayList<>();
    private static long nextId = 1;
    private Thread worker;
    private volatile boolean workerRunning = false;

    /** Snapshot for the downloads screen (newest last). */
    public static List<Task> tasks() {
        synchronized (TASKS) { return new ArrayList<>(TASKS); }
    }

    public static boolean hasActive() {
        synchronized (TASKS) {
            for (Task t : TASKS) {
                if (t.status == QUEUED || t.status == ACTIVE) return true;
            }
        }
        return false;
    }

    /**
     * Validate + queue a download. Shows a localized toast for SMB /
     * live-stream / unsupported links and for a duplicate, and the
     * started toast otherwise. Returns true when queued.
     */
    public static boolean enqueue(Activity act, String url, String title) {
        if (url == null || url.trim().isEmpty()) {
            Toast.makeText(act, Lang.tr("আগে একটা link বসান"),
                    Toast.LENGTH_SHORT).show();
            return false;
        }
        String u = url.trim();
        if (DownloadCore.isSmb(u)) {
            Toast.makeText(act, Lang.t("smb_download_unsupported"),
                    Toast.LENGTH_LONG).show();
            return false;
        }
        if (DownloadCore.isLiveStream(u)) {
            Toast.makeText(act, Lang.t("stream_download_unsupported"),
                    Toast.LENGTH_LONG).show();
            return false;
        }
        if (!DownloadCore.isDownloadable(u)) {
            Toast.makeText(act, Lang.t("download_unsupported_link"),
                    Toast.LENGTH_LONG).show();
            return false;
        }
        synchronized (TASKS) {
            for (Task t : TASKS) {
                if (t.url.equals(u) && (t.status == QUEUED || t.status == ACTIVE)) {
                    Toast.makeText(act, Lang.t("already_downloading"),
                            Toast.LENGTH_SHORT).show();
                    return false;
                }
            }
            // Drop old finished tasks so the list stays small; the
            // persisted history lives in Store.
            for (int i = TASKS.size() - 1; i >= 0; i--) {
                int s = TASKS.get(i).status;
                if (s == DONE || s == CANCELLED) TASKS.remove(i);
            }
            TASKS.add(new Task(nextId++, u, title));
        }
        requestNotifPermission(act);
        Intent i = new Intent(act, DownloadService.class).setAction(ACTION_PROCESS);
        try {
            if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(i);
            else act.startService(i);
        } catch (Exception e) {
            Toast.makeText(act, Lang.t("download_failed") + ": " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
            return false;
        }
        Toast.makeText(act, Lang.t("download_started"), Toast.LENGTH_SHORT).show();
        return true;
    }

    /** Same pattern as MainActivity: ask once, never block on it. */
    private static void requestNotifPermission(Activity act) {
        try {
            if (Build.VERSION.SDK_INT >= 33
                    && act.checkSelfPermission(
                            android.Manifest.permission.POST_NOTIFICATIONS)
                            != PackageManager.PERMISSION_GRANTED) {
                act.requestPermissions(new String[]{
                        android.Manifest.permission.POST_NOTIFICATIONS}, 21);
            }
        } catch (Exception ignored) {}
    }

    public static void cancel(Context c, long id) {
        Intent i = new Intent(c, DownloadService.class)
                .setAction(ACTION_CANCEL).putExtra("id", id);
        try { c.startService(i); } catch (Exception ignored) {}
    }

    public static void retry(Context c, long id) {
        Intent i = new Intent(c, DownloadService.class)
                .setAction(ACTION_RETRY).putExtra("id", id);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Exception ignored) {}
    }

    @Override
    public void onCreate() {
        super.onCreate();
        Ui.init(this);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL, Lang.t("downloads"),
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription(Lang.t("download_channel_desc"));
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_PROCESS : intent.getAction();
        if (action == null) action = ACTION_PROCESS;
        long id = intent == null ? -1 : intent.getLongExtra("id", -1);
        switch (action) {
            case ACTION_CANCEL:
                cancelTask(id);
                if (!hasActive()) stopSelfClean();
                break;
            case ACTION_RETRY: {
                synchronized (TASKS) {
                    for (Task t : TASKS) {
                        if (t.id == id && t.status == FAILED) {
                            t.status = QUEUED;
                            t.done = 0;
                            t.total = -1;
                            t.speedBps = 0;
                            t.error = "";
                            t.cancelled.set(false);
                        }
                    }
                }
                startWorker();
                break;
            }
            default:
                startWorker();
                break;
        }
        return START_NOT_STICKY;
    }

    private void cancelTask(long id) {
        synchronized (TASKS) {
            for (Task t : TASKS) {
                if (t.id != id) continue;
                t.cancelled.set(true);
                if (t.status == QUEUED) t.status = CANCELLED;
                DownloadCore.Source s = t.source;
                if (s != null) {
                    // Unblock a read stuck on a slow server.
                    new Thread(s::close).start();
                }
            }
        }
    }

    private synchronized void startWorker() {
        if (workerRunning) {
            updateForeground(null);
            return;
        }
        workerRunning = true;
        // Foreground immediately: startForegroundService() requires
        // startForeground() within a few seconds.
        updateForeground(null);
        worker = new Thread(this::runQueue, "zenplay-download");
        worker.start();
    }

    private void runQueue() {
        try {
            while (true) {
                Task next = null;
                synchronized (TASKS) {
                    for (Task t : TASKS) {
                        if (t.status == QUEUED) { next = t; break; }
                    }
                }
                if (next == null) break;
                runTask(next);
            }
        } finally {
            synchronized (this) { workerRunning = false; }
            if (!hasActive()) stopSelfClean();
            else startWorker();
        }
    }

    private void stopSelfClean() {
        try { stopForeground(true); } catch (Exception ignored) {}
        stopSelf();
    }

    private void runTask(Task task) {
        task.status = ACTIVE;
        task.done = 0;
        task.speedBps = 0;
        updateForeground(task);
        Uri pendingUri = null;
        File outFile = null;
        OutputStream out = null;
        DownloadCore.Source src = null;
        try {
            if (task.cancelled.get()) throw new DownloadCore.CancelledException();
            src = DownloadCore.open(task.url);
            task.source = src;
            task.total = src.total;
            String mime = src.mime == null ? "" : src.mime;
            String name = DownloadCore.preferredFileName(
                    task.url, task.title, src.suggestedName, mime);
            if (mime.isEmpty() || mime.toLowerCase(Locale.US)
                    .startsWith("application/octet-stream")) {
                mime = DownloadCore.mimeForName(name);
            } else {
                int semi = mime.indexOf(';');
                if (semi >= 0) mime = mime.substring(0, semi).trim();
            }
            name = DownloadCore.collisionName(name, existingNames(task));
            task.fileName = name;
            updateForeground(task);

            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
                cv.put(MediaStore.Downloads.MIME_TYPE, mime);
                cv.put(MediaStore.Downloads.RELATIVE_PATH, "Download/VM Player");
                cv.put(MediaStore.Downloads.IS_PENDING, 1);
                pendingUri = getContentResolver().insert(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (pendingUri == null) throw new java.io.IOException("MediaStore");
                // MediaStore may still rename on a race; record the
                // name it actually kept.
                String actual = queryDisplayName(pendingUri);
                if (actual != null && !actual.isEmpty()) {
                    name = actual;
                    task.fileName = actual;
                }
                out = getContentResolver().openOutputStream(pendingUri, "w");
                if (out == null) throw new java.io.IOException("MediaStore");
            } else {
                File dir = new File(getExternalFilesDir(
                        Environment.DIRECTORY_DOWNLOADS), "VM Player");
                if (!dir.exists()) dir.mkdirs();
                outFile = new File(dir, name);
                out = new FileOutputStream(outFile);
            }

            final long[] lastTime = {System.currentTimeMillis()};
            final long[] lastBytes = {0};
            final long[] lastNotif = {0};
            long copied = DownloadCore.copy(src.in, out, src.total,
                    new DownloadCore.Progress() {
                        @Override
                        public void onProgress(long done, long total) {
                            task.done = done;
                            long now = System.currentTimeMillis();
                            long dt = now - lastTime[0];
                            if (dt >= 500) {
                                long inst = (done - lastBytes[0]) * 1000 / dt;
                                task.speedBps = task.speedBps == 0 ? inst
                                        : (task.speedBps * 2 + inst) / 3;
                                lastTime[0] = now;
                                lastBytes[0] = done;
                            }
                            if (now - lastNotif[0] >= 700) {
                                lastNotif[0] = now;
                                updateForeground(task);
                            }
                        }

                        @Override
                        public boolean isCancelled() {
                            return task.cancelled.get();
                        }
                    });
            out.flush();
            out.close();
            out = null;
            task.done = copied;
            if (task.total < 0) task.total = copied;

            String resultUri;
            String resultPath = "";
            if (pendingUri != null) {
                ContentValues doneValues = new ContentValues();
                doneValues.put(MediaStore.Downloads.IS_PENDING, 0);
                getContentResolver().update(pendingUri, doneValues, null, null);
                resultUri = pendingUri.toString();
                resultPath = queryDataPath(pendingUri);
                pendingUri = null; // published; no longer deletable partial
            } else {
                resultPath = outFile.getAbsolutePath();
                resultUri = resultPath;
                outFile = null;
            }
            task.resultUri = resultUri;
            task.resultPath = resultPath;
            task.status = DONE;

            Store.DownloadRecord rec = new Store.DownloadRecord();
            rec.name = task.fileName;
            rec.uri = resultUri;
            rec.path = resultPath;
            rec.size = copied;
            rec.date = System.currentTimeMillis();
            rec.isVideo = !DownloadCore.isAudioName(task.fileName);
            new Store(this).addDownload(rec);

            // Make it appear in the library right away.
            if (!resultPath.isEmpty()) {
                try {
                    MediaScannerConnection.scanFile(this,
                            new String[]{resultPath}, null, null);
                } catch (Exception ignored) {}
            }
            notifyComplete(task);
        } catch (DownloadCore.CancelledException e) {
            task.status = CANCELLED;
            cleanupPartial(pendingUri, outFile);
        } catch (Exception e) {
            if (task.cancelled.get()) {
                task.status = CANCELLED;
                cleanupPartial(pendingUri, outFile);
            } else {
                task.status = FAILED;
                task.error = e.getMessage() == null
                        ? e.getClass().getSimpleName() : e.getMessage();
                cleanupPartial(pendingUri, outFile);
                notifyFailed(task);
            }
        } finally {
            if (out != null) try { out.close(); } catch (Exception ignored) {}
            if (src != null) src.close();
            task.source = null;
            task.speedBps = 0;
        }
    }

    /** Delete the pending MediaStore entry / temp file of a partial. */
    private void cleanupPartial(Uri pendingUri, File outFile) {
        if (pendingUri != null) {
            try { getContentResolver().delete(pendingUri, null, null); }
            catch (Exception ignored) {}
        }
        if (outFile != null) {
            try { outFile.delete(); } catch (Exception ignored) {}
        }
    }

    /** Names already in Download/VM Player (for "(1)" collision names). */
    private HashSet<String> existingNames(Task self) {
        HashSet<String> names = new HashSet<>();
        for (Store.DownloadRecord r : new Store(this).downloads()) {
            if (r.name != null) names.add(r.name);
        }
        synchronized (TASKS) {
            for (Task t : TASKS) {
                if (t != self && (t.status == ACTIVE || t.status == QUEUED)) {
                    names.add(t.fileName);
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 29) {
            Cursor c = null;
            try {
                c = getContentResolver().query(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        new String[]{MediaStore.Downloads.DISPLAY_NAME},
                        MediaStore.Downloads.RELATIVE_PATH + " LIKE ? OR "
                                + MediaStore.Downloads.RELATIVE_PATH + " LIKE ?",
                        // New folder + pre-rename folder, so old
                        // downloads still count for "(1)" names.
                        new String[]{"Download/VM Player%", "Download/ZenPlay%"},
                        null);
                if (c != null) {
                    while (c.moveToNext()) {
                        String n = c.getString(0);
                        if (n != null) names.add(n);
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.close();
            }
        } else {
            for (String sub : new String[]{"VM Player", "ZenPlay"}) {
                File dir = new File(getExternalFilesDir(
                        Environment.DIRECTORY_DOWNLOADS), sub);
                File[] files = dir.listFiles();
                if (files != null) for (File f : files) names.add(f.getName());
            }
        }
        return names;
    }

    private String queryDisplayName(Uri uri) {
        Cursor c = null;
        try {
            c = getContentResolver().query(uri,
                    new String[]{MediaStore.Downloads.DISPLAY_NAME},
                    null, null, null);
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return null;
    }

    private String queryDataPath(Uri uri) {
        Cursor c = null;
        try {
            c = getContentResolver().query(uri,
                    new String[]{MediaStore.Downloads.DATA}, null, null, null);
            if (c != null && c.moveToFirst()) {
                String p = c.getString(0);
                return p == null ? "" : p;
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return "";
    }

    // ---------- Notifications ----------

    private Notification.Builder builder() {
        if (Build.VERSION.SDK_INT >= 26) return new Notification.Builder(this, CHANNEL);
        return new Notification.Builder(this);
    }

    private PendingIntent serviceIntent(String action, long id, int code) {
        Intent i = new Intent(this, DownloadService.class)
                .setAction(action).putExtra("id", id);
        return PendingIntent.getService(this, code, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private PendingIntent downloadsIntent(int code) {
        Intent i = new Intent(this, DownloadsActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(this, code, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private String progressText(Task t) {
        StringBuilder sb = new StringBuilder();
        int pct = t.percent();
        if (pct >= 0) sb.append(pct).append("%  ");
        sb.append(Ui.fmtSize(Math.max(1, t.done)));
        if (t.total > 0) sb.append(" / ").append(Ui.fmtSize(t.total));
        if (t.speedBps > 0) {
            sb.append("  ").append(Ui.fmtSize(t.speedBps)).append("/s");
        }
        return sb.toString();
    }

    private void updateForeground(Task active) {
        Task t = active;
        if (t == null) {
            synchronized (TASKS) {
                for (Task x : TASKS) {
                    if (x.status == ACTIVE || x.status == QUEUED) { t = x; break; }
                }
            }
        }
        Notification.Builder b = builder()
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(t == null ? Lang.t("downloads") : t.fileName)
                .setContentText(t == null ? Lang.t("downloading")
                        : (t.status == QUEUED ? Lang.t("download_waiting")
                                : progressText(t)))
                .setContentIntent(downloadsIntent(40))
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setOnlyAlertOnce(true);
        if (t != null) {
            int pct = t.percent();
            if (t.status == ACTIVE && pct >= 0) b.setProgress(100, pct, false);
            else b.setProgress(0, 0, true);
            b.addAction(new Notification.Action.Builder(null, Lang.t("cancel"),
                    serviceIntent(ACTION_CANCEL, t.id, 41)).build());
        }
        Notification n = b.build();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(FG_ID, n,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(FG_ID, n);
            }
        } catch (Exception e) {
            try { startForeground(FG_ID, n); } catch (Exception ignored) {}
        }
    }

    private void notifyComplete(Task t) {
        Intent play = new Intent(Intent.ACTION_VIEW);
        play.setClass(this, PlayerActivity.class);
        Uri data = t.resultUri.startsWith("content://")
                ? Uri.parse(t.resultUri) : Uri.fromFile(new File(t.resultUri));
        play.setDataAndType(data, DownloadCore.mimeForName(t.fileName));
        play.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        PendingIntent pi = PendingIntent.getActivity(this, 100 + (int) t.id, play,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = builder()
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(Lang.t("download_complete"))
                .setContentText(t.fileName + "  " + Ui.fmtSize(Math.max(1, t.done)))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .build();
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(2000 + (int) t.id, n);
    }

    private void notifyFailed(Task t) {
        Notification n = builder()
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(Lang.t("download_failed"))
                .setContentText(t.fileName + "  " + t.error)
                .setContentIntent(downloadsIntent(42))
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(new Notification.Action.Builder(null, Lang.t("retry"),
                        serviceIntent(ACTION_RETRY, t.id, 43)).build())
                .build();
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(3000 + (int) t.id, n);
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
