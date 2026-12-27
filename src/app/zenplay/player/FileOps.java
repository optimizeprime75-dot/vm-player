package app.zenplay.player;

import android.app.Activity;
import android.app.PendingIntent;
import android.app.RecoverableSecurityException;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/**
 * File management (v3.5): delete, rename, open containing folder.
 *
 * Deletion and rename go through MediaStore so the library, gallery
 * and other apps stay consistent. Files owned by other apps need
 * the system consent dialog on Android 11+ (createDeleteRequest /
 * createWriteRequest); Android 10 uses RecoverableSecurityException;
 * older versions delete directly. Nothing is deleted without our
 * confirm dialog first, and failures are reported, never hidden.
 * Online (http/smb/ftp) items cannot be deleted from a server; the
 * user can only remove them from history.
 */
public class FileOps {
    public static final int REQ_DELETE = 9101;
    public static final int REQ_RENAME = 9102;

    public interface DeleteDone {
        void onDone(ArrayList<String> deletedUris, int failed);
    }

    public interface RenameDone {
        void onDone(boolean ok, String newDisplayName, String newPath, String newUri);
    }

    private static final Handler UI = new Handler(Looper.getMainLooper());

    // Pending consent state (one operation at a time).
    private static ArrayList<MediaItem> pendingDelete;
    private static ArrayList<String> pendingDeleted;
    private static int pendingFailed;
    private static DeleteDone pendingDeleteDone;
    private static MediaItem pendingRenameItem;
    private static String pendingRenameName;
    private static RenameDone pendingRenameDone;

    // ---------- Pure helpers (unit-tested on desktop) ----------

    public static boolean isNetwork(String uri) {
        if (uri == null) return false;
        String u = uri.toLowerCase();
        return u.startsWith("http://") || u.startsWith("https://")
                || u.startsWith("smb://") || u.startsWith("ftp://")
                || u.startsWith("rtsp://") || u.startsWith("mms://")
                || u.startsWith("rtmp://");
    }

    /** Split "name.ext" into {base, ".ext"}; ext may be "". */
    public static String[] splitName(String displayName) {
        if (displayName == null) return new String[]{"", ""};
        int dot = displayName.lastIndexOf('.');
        if (dot <= 0 || dot == displayName.length() - 1)
            return new String[]{displayName, ""};
        return new String[]{displayName.substring(0, dot),
                displayName.substring(dot)};
    }

    /** 0 ok, 1 empty, 2 invalid chars, 3 too long. */
    public static int validateBaseName(String base) {
        if (base == null || base.trim().isEmpty()) return 1;
        String b = base.trim();
        if (b.length() > 200) return 3;
        for (int i = 0; i < b.length(); i++) {
            char c = b.charAt(i);
            if (c < 32 || "/\\:*?\"<>|".indexOf(c) >= 0) return 2;
        }
        if (b.startsWith(".") || b.endsWith(".") || b.endsWith(" ")) return 2;
        return 0;
    }

    public static String parentPath(String path) {
        if (path == null || path.isEmpty()) return "";
        int slash = path.lastIndexOf('/');
        return slash > 0 ? path.substring(0, slash) : "";
    }

    public static String baseName(String path) {
        if (path == null) return "";
        int slash = path.lastIndexOf('/');
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    public static long totalSize(List<MediaItem> items) {
        long sum = 0;
        if (items != null) for (MediaItem m : items)
            if (m != null && m.sizeBytes > 0) sum += m.sizeBytes;
        return sum;
    }

    public static String displayNameOf(Context c, MediaItem item) {
        if (item.displayName != null && !item.displayName.isEmpty())
            return item.displayName;
        if (item.path != null && !item.path.isEmpty())
            return baseName(item.path);
        // Query MediaStore / SAF for the real file name.
        try {
            Uri uri = Uri.parse(item.uri);
            Cursor cur = c.getContentResolver().query(uri,
                    new String[]{MediaStore.MediaColumns.DISPLAY_NAME},
                    null, null, null);
            if (cur != null) {
                try {
                    if (cur.moveToFirst() && !cur.isNull(0)) {
                        String n = cur.getString(0);
                        if (n != null && !n.isEmpty()) return n;
                    }
                } finally { cur.close(); }
            }
        } catch (Throwable ignored) {}
        return item.title == null ? "" : item.title;
    }

    // ---------- Open containing folder ----------

    public static void openFolder(Activity act, MediaItem item) {
        Intent i = new Intent(act, FolderActivity.class);
        String parent = parentPath(item.path);
        if (!parent.isEmpty()) i.putExtra("path", parent);
        else if (item.folder != null && !item.folder.isEmpty())
            i.putExtra("bucket", item.folder);
        i.putExtra("highlight", item.uri);
        act.startActivity(i);
    }

    // ---------- Delete ----------

    public static void confirmDelete(final Activity act,
                                     final ArrayList<MediaItem> items,
                                     final DeleteDone done) {
        if (items == null || items.isEmpty()) return;
        final ArrayList<MediaItem> local = new ArrayList<>();
        final ArrayList<MediaItem> network = new ArrayList<>();
        for (MediaItem m : items) {
            if (isNetwork(m.uri)) network.add(m); else local.add(m);
        }
        if (local.isEmpty()) {
            // Online only: cannot delete from server, offer history removal.
            Ui.dialog(act)
                    .setIcon(R.drawable.ic_delete)
                    .setTitle(Lang.t("delete"))
                    .setMessage(Lang.t("network_no_delete"))
                    .setPositiveButton(Lang.t("remove_from_history"), (d, w) -> {
                        ArrayList<String> uris = new ArrayList<>();
                        for (MediaItem m : network) uris.add(m.uri);
                        new Store(act).removeItems(new HashSet<>(uris));
                        Toast.makeText(act, Lang.t("removed_from_history"),
                                Toast.LENGTH_SHORT).show();
                        if (done != null) done.onDone(uris, 0);
                    })
                    .setNegativeButton(Lang.t("cancel"), null)
                    .show();
            return;
        }
        StringBuilder msg = new StringBuilder();
        if (local.size() == 1) {
            msg.append(displayNameOf(act, local.get(0))).append("\n\n");
        } else {
            msg.append(local.size()).append(" ")
                    .append(Lang.t("selected_files")).append("\n");
            int show = Math.min(5, local.size());
            for (int i = 0; i < show; i++)
                msg.append("• ").append(displayNameOf(act, local.get(i))).append("\n");
            if (local.size() > show)
                msg.append("• … +").append(local.size() - show).append("\n");
            msg.append("\n");
        }
        long size = totalSize(local);
        if (size > 0)
            msg.append(Lang.t("total_size")).append(": ")
                    .append(Ui.fmtSize(size)).append("\n\n");
        msg.append(Lang.t("will_be_deleted"));
        if (!network.isEmpty())
            msg.append("\n\n").append(Lang.t("network_no_delete"))
                    .append(" (").append(network.size()).append(")");
        Ui.dialog(act)
                .setIcon(R.drawable.ic_delete)
                .setDestructive(true)
                .setTitle(local.size() == 1
                        ? Lang.t("delete_file_title")
                        : Lang.t("delete_files_title"))
                .setMessage(msg.toString())
                .setPositiveButton(Lang.t("delete"), (d, w) -> {
                    if (!network.isEmpty()) {
                        ArrayList<String> uris = new ArrayList<>();
                        for (MediaItem m : network) uris.add(m.uri);
                        new Store(act).removeItems(new HashSet<>(uris));
                    }
                    executeDelete(act, local, done);
                })
                .setNegativeButton(Lang.t("cancel"), null)
                .show();
    }

    private static void executeDelete(final Activity act,
                                      final ArrayList<MediaItem> items,
                                      final DeleteDone done) {
        new Thread(() -> {
            ArrayList<String> deleted = new ArrayList<>();
            ArrayList<MediaItem> needConsent = new ArrayList<>();
            int failed = 0;
            for (MediaItem m : items) {
                int r = tryDeleteOne(act, m);
                if (r == 1) deleted.add(m.uri);
                else if (r == 0) needConsent.add(m);
                else failed++;
            }
            final int fFailed = failed;
            UI.post(() -> {
                if (needConsent.isEmpty() || act.isFinishing()) {
                    finishDelete(act, deleted, fFailed, done);
                    return;
                }
                pendingDelete = needConsent;
                pendingDeleted = deleted;
                pendingFailed = fFailed;
                pendingDeleteDone = done;
                if (Build.VERSION.SDK_INT >= 30) {
                    try {
                        ArrayList<Uri> uris = new ArrayList<>();
                        for (MediaItem m : needConsent) uris.add(Uri.parse(m.uri));
                        PendingIntent pi = MediaStore.createDeleteRequest(
                                act.getContentResolver(), uris);
                        act.startIntentSenderForResult(pi.getIntentSender(),
                                REQ_DELETE, null, 0, 0, 0);
                        return;
                    } catch (Throwable ignored) {}
                } else if (Build.VERSION.SDK_INT == 29) {
                    // One consent at a time; retry after each grant.
                    if (launchRecoverable(act, needConsent.get(0), REQ_DELETE))
                        return;
                }
                // Consent screen unavailable: honest failure.
                finishDelete(act, deleted, fFailed + needConsent.size(), done);
                clearPendingDelete();
            });
        }).start();
    }

    /** 1 deleted, 0 needs consent, -1 failed. */
    private static int tryDeleteOne(Context c, MediaItem m) {
        try {
            Uri uri = Uri.parse(m.uri);
            String scheme = uri.getScheme();
            if ("content".equals(scheme)
                    && !"media".equals(uri.getAuthority())) {
                // SAF document.
                return DocumentsContract.deleteDocument(
                        c.getContentResolver(), uri) ? 1 : -1;
            }
            if ("content".equals(scheme)) {
                try {
                    int rows = c.getContentResolver().delete(uri, null, null);
                    if (rows > 0) return 1;
                    // Row already gone counts as deleted if file absent.
                    return exists(c, m) ? 0 : 1;
                } catch (RecoverableSecurityException e) {
                    return 0;
                } catch (SecurityException e) {
                    return Build.VERSION.SDK_INT >= 29 ? 0 : -1;
                }
            }
            // file:// or plain path (own downloads on old Android).
            String path = m.path != null && !m.path.isEmpty()
                    ? m.path : uri.getPath();
            if (path != null && new File(path).delete()) {
                scanRemove(c, path);
                return 1;
            }
            return path != null && !new File(path).exists() ? 1 : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    private static boolean exists(Context c, MediaItem m) {
        try {
            Cursor cur = c.getContentResolver().query(Uri.parse(m.uri),
                    new String[]{MediaStore.MediaColumns._ID}, null, null, null);
            if (cur != null) {
                try { return cur.moveToFirst(); } finally { cur.close(); }
            }
        } catch (Throwable ignored) {}
        return m.path != null && !m.path.isEmpty() && new File(m.path).exists();
    }

    private static void scanRemove(Context c, String path) {
        try {
            c.getContentResolver().delete(
                    MediaStore.Files.getContentUri("external"),
                    MediaStore.MediaColumns.DATA + "=?", new String[]{path});
        } catch (Throwable ignored) {}
    }

    private static boolean launchRecoverable(Activity act, MediaItem m, int req) {
        // Re-attempt to obtain the RecoverableSecurityException intent.
        try {
            if (req == REQ_DELETE) {
                act.getContentResolver().delete(Uri.parse(m.uri), null, null);
            } else {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.MediaColumns.DISPLAY_NAME, pendingRenameName);
                act.getContentResolver().update(Uri.parse(m.uri), cv, null, null);
            }
            return false; // succeeded without consent; caller retries flow
        } catch (RecoverableSecurityException e) {
            try {
                act.startIntentSenderForResult(
                        e.getUserAction().getActionIntent().getIntentSender(),
                        req, null, 0, 0, 0);
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        } catch (Throwable t) {
            return false;
        }
    }

    private static void finishDelete(Activity act, ArrayList<String> deleted,
                                     int failed, DeleteDone done) {
        if (!deleted.isEmpty()) {
            new Store(act).removeItems(new HashSet<>(deleted));
            // Playing song deleted from anywhere: advance gracefully.
            try {
                PlaybackService sv = PlaybackService.get();
                if (sv != null && sv.currentItem() != null
                        && deleted.contains(sv.currentItem().uri))
                    sv.deleteCurrentAndAdvance();
            } catch (Throwable ignored) {}
        }
        if (deleted.size() == 1 && failed == 0) {
            Toast.makeText(act, Lang.t("file_deleted"), Toast.LENGTH_SHORT).show();
        } else if (!deleted.isEmpty()) {
            String msg = deleted.size() + " " + Lang.t("files_deleted");
            if (failed > 0)
                msg += ", " + failed + " " + Lang.t("could_not_be_deleted");
            Toast.makeText(act, msg, Toast.LENGTH_LONG).show();
        } else if (failed > 0) {
            Toast.makeText(act, Lang.t("delete_failed"), Toast.LENGTH_LONG).show();
        }
        if (done != null) done.onDone(deleted, failed);
    }

    private static void clearPendingDelete() {
        pendingDelete = null;
        pendingDeleted = null;
        pendingFailed = 0;
        pendingDeleteDone = null;
    }

    // ---------- Rename ----------

    public static void showRename(final Activity act, final MediaItem item,
                                  final RenameDone done) {
        if (isNetwork(item.uri)) {
            Toast.makeText(act, Lang.t("network_no_delete"),
                    Toast.LENGTH_LONG).show();
            return;
        }
        final String current = displayNameOf(act, item);
        final String[] parts = splitName(current);
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView label = Ui.text(act, Lang.t("file_name"), 13, Ui.MUTED, false);
        box.addView(label);
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        final EditText input = new EditText(act);
        Ui.styleInput(input);
        input.setSingleLine(true);
        input.setText(parts[0]);
        input.setSelection(parts[0].length());
        row.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        if (!parts[1].isEmpty()) {
            TextView ext = Ui.text(act, parts[1], 15, Ui.MUTED, true);
            ext.setPadding(Ui.dp(act, 8), 0, 0, 0);
            row.addView(ext);
        }
        box.addView(row);
        TextView note = Ui.text(act, Lang.t("extension_locked"), 12, Ui.MUTED, false);
        note.setPadding(0, Ui.dp(act, 10), 0, 0);
        box.addView(note);
        Ui.dialog(act)
                .setIcon(R.drawable.ic_rename)
                .setTitle(Lang.t("rename_file"))
                .setView(box)
                .setPositiveButton(Lang.t("rename"), (d, w) -> {
                    String base = input.getText().toString().trim();
                    int v = validateBaseName(base);
                    if (v == 1) {
                        toast(act, Lang.t("name_empty"));
                        return;
                    }
                    if (v != 0) {
                        toast(act, Lang.t("name_invalid"));
                        return;
                    }
                    String newName = base + parts[1];
                    if (newName.equals(current)) {
                        toast(act, Lang.t("name_same"));
                        return;
                    }
                    if (nameTaken(act, item, newName)) {
                        toast(act, Lang.t("name_exists"));
                        return;
                    }
                    executeRename(act, item, newName, done);
                })
                .setNegativeButton(Lang.t("cancel"), null)
                .show();
    }

    private static boolean nameTaken(Context c, MediaItem item, String newName) {
        String parent = parentPath(item.path);
        if (!parent.isEmpty() && new File(parent, newName).exists())
            return true;
        // Same display name in the same bucket folder?
        try {
            Uri base = item.isVideo
                    ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
            Cursor cur = c.getContentResolver().query(base,
                    new String[]{MediaStore.MediaColumns._ID,
                            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME},
                    MediaStore.MediaColumns.DISPLAY_NAME + "=?",
                    new String[]{newName}, null);
            if (cur != null) {
                try {
                    while (cur.moveToNext()) {
                        long id = cur.getLong(0);
                        String bucket = cur.isNull(1) ? "" : cur.getString(1);
                        if (id != item.id && bucket.equals(
                                item.folder == null ? "" : item.folder))
                            return true;
                    }
                } finally { cur.close(); }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static void executeRename(final Activity act, final MediaItem item,
                                      final String newName,
                                      final RenameDone done) {
        new Thread(() -> {
            int r = tryRenameOne(act, item, newName);
            UI.post(() -> {
                if (r == 1) {
                    finishRename(act, item, newName,
                            safRenamedUri != null ? safRenamedUri : item.uri, done);
                    safRenamedUri = null;
                    return;
                }
                if (r == 0 && !act.isFinishing()) {
                    pendingRenameItem = item;
                    pendingRenameName = newName;
                    pendingRenameDone = done;
                    if (Build.VERSION.SDK_INT >= 30) {
                        try {
                            ArrayList<Uri> uris = new ArrayList<>();
                            uris.add(Uri.parse(item.uri));
                            PendingIntent pi = MediaStore.createWriteRequest(
                                    act.getContentResolver(), uris);
                            act.startIntentSenderForResult(pi.getIntentSender(),
                                    REQ_RENAME, null, 0, 0, 0);
                            return;
                        } catch (Throwable ignored) {}
                    } else if (Build.VERSION.SDK_INT == 29) {
                        if (launchRecoverable(act, item, REQ_RENAME)) return;
                        // Consent attempt itself may have renamed it.
                        if (newName.equals(displayNameOf(act, item))) {
                            clearPendingRename();
                            finishRename(act, item, newName, item.uri, done);
                            return;
                        }
                    }
                    clearPendingRename();
                }
                toast(act, Lang.t("rename_failed"));
                if (done != null) done.onDone(false, null, null, null);
            });
        }).start();
    }

    /** 1 renamed, 0 needs consent, -1 failed. SAF new uri via holder. */
    private static String safRenamedUri;

    private static int tryRenameOne(Context c, MediaItem item, String newName) {
        try {
            Uri uri = Uri.parse(item.uri);
            String scheme = uri.getScheme();
            if ("content".equals(scheme)
                    && !"media".equals(uri.getAuthority())) {
                Uri out = DocumentsContract.renameDocument(
                        c.getContentResolver(), uri, newName);
                if (out != null) {
                    safRenamedUri = out.toString();
                    return 1;
                }
                return -1;
            }
            if ("content".equals(scheme)) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.MediaColumns.DISPLAY_NAME, newName);
                if (item.isVideo)
                    cv.put(MediaStore.MediaColumns.TITLE, splitName(newName)[0]);
                try {
                    int rows = c.getContentResolver().update(uri, cv, null, null);
                    if (rows > 0) return 1;
                    return 0;
                } catch (RecoverableSecurityException e) {
                    return 0;
                } catch (SecurityException e) {
                    return Build.VERSION.SDK_INT >= 29 ? 0 : -1;
                }
            }
            String path = item.path != null && !item.path.isEmpty()
                    ? item.path : uri.getPath();
            if (path != null) {
                File from = new File(path);
                File to = new File(from.getParentFile(), newName);
                if (from.renameTo(to)) {
                    scanRemove(c, path);
                    android.media.MediaScannerConnection.scanFile(
                            c, new String[]{to.getAbsolutePath()}, null, null);
                    return 1;
                }
            }
            return -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    private static void finishRename(Activity act, MediaItem item,
                                     String newName, String newUri,
                                     RenameDone done) {
        String parent = parentPath(item.path);
        String newPath = parent.isEmpty() ? item.path : parent + "/" + newName;
        String newTitle = item.isVideo ? splitName(newName)[0] : item.title;
        String oldUri = item.uri;
        item.displayName = newName;
        item.path = newPath;
        if (item.isVideo) item.title = newTitle;
        if (newUri != null && !newUri.equals(oldUri)) item.uri = newUri;
        new Store(act).renameItem(oldUri, newTitle, newName, newPath);
        toast(act, Lang.t("renamed"));
        if (done != null) done.onDone(true, newName, newPath, item.uri);
    }

    private static void clearPendingRename() {
        pendingRenameItem = null;
        pendingRenameName = null;
        pendingRenameDone = null;
    }

    private static void toast(Activity act, String msg) {
        Toast.makeText(act, msg, Toast.LENGTH_LONG).show();
    }

    // ---------- Consent result routing ----------

    /** Call from every activity's onActivityResult. True if handled. */
    public static boolean handleResult(final Activity act, int requestCode,
                                       int resultCode) {
        if (requestCode == REQ_DELETE && pendingDelete != null) {
            final ArrayList<MediaItem> items = pendingDelete;
            final ArrayList<String> deleted = pendingDeleted;
            final int failed0 = pendingFailed;
            final DeleteDone done = pendingDeleteDone;
            clearPendingDelete();
            if (resultCode != Activity.RESULT_OK) {
                toast(act, Lang.t("delete_denied"));
                finishDelete(act, deleted, failed0 + items.size(), done);
                return true;
            }
            new Thread(() -> {
                int failed = failed0;
                for (MediaItem m : items) {
                    if (tryDeleteOne(act, m) == 1) deleted.add(m.uri);
                    else failed++;
                }
                final int f = failed;
                UI.post(() -> finishDelete(act, deleted, f, done));
            }).start();
            return true;
        }
        if (requestCode == REQ_RENAME && pendingRenameItem != null) {
            final MediaItem item = pendingRenameItem;
            final String newName = pendingRenameName;
            final RenameDone done = pendingRenameDone;
            clearPendingRename();
            if (resultCode != Activity.RESULT_OK) {
                toast(act, Lang.t("rename_denied"));
                if (done != null) done.onDone(false, null, null, null);
                return true;
            }
            new Thread(() -> {
                int r = tryRenameOne(act, item, newName);
                UI.post(() -> {
                    if (r == 1) finishRename(act, item, newName, item.uri, done);
                    else {
                        toast(act, Lang.t("rename_failed"));
                        if (done != null) done.onDone(false, null, null, null);
                    }
                });
            }).start();
            return true;
        }
        return false;
    }
}
