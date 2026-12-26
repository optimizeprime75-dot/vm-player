package app.zenplay.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.RecoverableSecurityException;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Album art editing UI + write flow (v2.7), shared by the tag editor
 * dialog in MainActivity, the song long-press menu and the
 * now-playing More panel in MusicActivity.
 *
 * Changes are staged (preview first) and only embedded when the user
 * saves: OK in the tag dialog (together with the text tags, one file
 * replace) or Save in the standalone dialog here. The original file
 * is never edited in place: a temp copy is edited and verified by
 * TagEditor, a pre-edit backup is kept until the replace succeeds,
 * and a failed replace tries to restore that backup. MediaStore
 * write consent follows the existing tag-editor pattern
 * (createWriteRequest on API 30+, RecoverableSecurityException
 * intent on API 29). No broad storage permission: the picture comes
 * from the system document/photo picker.
 */
public class AlbumArtEditor {
    public static final int REQ_PICK = 81;
    public static final int REQ_WRITE = 82;
    private static final int MAX_ART_PX = 1000;

    /** Called on the UI thread after a successful art change. */
    public interface Callback {
        void onArtChanged(MediaItem item, byte[] jpegOrNull, boolean removed);
    }

    private final Activity act;
    private final Callback callback;
    private final Handler ui = new Handler(Looper.getMainLooper());

    // Staged change for the section currently on screen.
    private MediaItem item;
    private byte[] currentArt;
    private int stagedAction = TagEditor.ART_KEEP;
    private byte[] stagedJpeg;
    private int stagedWidth;
    private int stagedHeight;
    private ImageView preview;
    private TextView status;
    private Button changeBtn;
    private Button removeBtn;

    // Standalone dialog + pending replace (consent retry) state.
    private File standaloneTemp;
    private MediaItem pendingItem;
    private File pendingTemp;
    private File pendingBackup;
    private boolean backupMade;
    private int pendingAction = TagEditor.ART_KEEP;
    private byte[] pendingJpeg;
    private int pendingWidth;
    private int pendingHeight;

    public AlbumArtEditor(Activity act, Callback callback) {
        this.act = act;
        this.callback = callback;
    }

    public int stagedAction() { return stagedAction; }
    public byte[] stagedJpeg() { return stagedJpeg; }
    public int stagedWidth() { return stagedWidth; }
    public int stagedHeight() { return stagedHeight; }

    /** Localized reason art editing is unavailable, or null if OK. */
    public static String unavailableReason(MediaItem item) {
        if (!TagEditor.isSupported()) return Lang.t("art_api");
        if (!TagEditor.isArtEditable(item)) return Lang.t("art_unsupported");
        return null;
    }

    // ---------- Section view (tag dialog + standalone dialog) ----------

    /**
     * Build the cover-art section: current preview, Change/Set and
     * Remove buttons, save hint. Resets any previously staged change.
     * For tag-editable but art-unsupported formats (WAV/WMA) the
     * preview still shows with an explanation instead of buttons.
     */
    public View createSection(MediaItem mediaItem, byte[] embeddedArt) {
        item = mediaItem;
        currentArt = embeddedArt;
        stagedAction = TagEditor.ART_KEEP;
        stagedJpeg = null;
        stagedWidth = 0;
        stagedHeight = 0;

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(0, Ui.dp(act, 6), 0, Ui.dp(act, 10));

        TextView label = Ui.text(act, Lang.t("album_art"), 15, Ui.TEXT, true);
        label.setGravity(Gravity.CENTER);
        box.addView(label);

        preview = new ImageView(act);
        preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        preview.setBackground(Ui.rounded(Ui.SURFACE2, 14, act));
        preview.setContentDescription(Lang.t("album_art"));
        int size = Ui.dp(act, 180);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(size, size);
        plp.topMargin = Ui.dp(act, 10);
        box.addView(preview, plp);

        status = Ui.text(act, "", 13, Ui.MUTED, false);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, Ui.dp(act, 8), 0, 0);
        box.addView(status);

        String unavailable = unavailableReason(item);
        if (unavailable != null) {
            status.setText(unavailable);
            changeBtn = null;
            removeBtn = null;
            showPreview(currentArt);
            return box;
        }

        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setPadding(0, Ui.dp(act, 10), 0, 0);
        changeBtn = Ui.button(act, Lang.t("set_picture"), true);
        changeBtn.setOnClickListener(v -> pickPicture());
        removeBtn = Ui.button(act, Lang.t("remove_picture"), false);
        removeBtn.setOnClickListener(v -> confirmRemove());
        row.addView(changeBtn);
        View gap = new View(act);
        row.addView(gap, new LinearLayout.LayoutParams(Ui.dp(act, 10), 1));
        row.addView(removeBtn);
        box.addView(row);

        TextView hint = Ui.text(act, Lang.t("art_save_hint"), 12, Ui.MUTED, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, Ui.dp(act, 8), 0, 0);
        box.addView(hint);

        updateSection();
        return box;
    }

    private void showPreview(byte[] artBytes) {
        if (preview == null) return;
        Bitmap b = null;
        if (artBytes != null && artBytes.length > 0) {
            try {
                b = BitmapFactory.decodeByteArray(artBytes, 0, artBytes.length);
            } catch (Exception ignored) {}
        }
        preview.setImageBitmap(b);
    }

    private void updateSection() {
        if (preview == null) return;
        if (stagedAction == TagEditor.ART_SET) {
            showPreview(stagedJpeg);
            status.setText("");
        } else if (stagedAction == TagEditor.ART_REMOVE) {
            showPreview(null);
            status.setText(Lang.t("no_album_art"));
        } else {
            showPreview(currentArt);
            status.setText(currentArt == null ? Lang.t("no_album_art") : "");
        }
        if (changeBtn != null) {
            boolean hasArt = stagedAction == TagEditor.ART_SET
                    || (stagedAction == TagEditor.ART_KEEP && currentArt != null);
            changeBtn.setText(hasArt
                    ? Lang.t("change_picture") : Lang.t("set_picture"));
        }
        if (removeBtn != null) {
            boolean canRemove = stagedAction == TagEditor.ART_SET
                    || (stagedAction == TagEditor.ART_KEEP && currentArt != null);
            removeBtn.setEnabled(canRemove);
            removeBtn.setAlpha(canRemove ? 1f : 0.45f);
        }
    }

    // ---------- Picture picking + processing ----------

    private void pickPicture() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.setType("image/*");
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            act.startActivityForResult(pick, REQ_PICK);
            return;
        } catch (Exception ignored) {}
        // Fallback: classic gallery pick, still no storage permission.
        try {
            Intent gallery = new Intent(Intent.ACTION_PICK,
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
            gallery.setType("image/*");
            act.startActivityForResult(gallery, REQ_PICK);
        } catch (Exception e) {
            Toast.makeText(act, Lang.t("art_pick_failed"), Toast.LENGTH_LONG).show();
        }
    }

    private void confirmRemove() {
        new AlertDialog.Builder(act)
                .setTitle(Lang.t("art_remove_title"))
                .setMessage(Lang.t("art_remove_msg"))
                .setPositiveButton(Lang.t("remove_picture"), (d, w) -> {
                    if (currentArt != null) {
                        stagedAction = TagEditor.ART_REMOVE;
                    } else {
                        // Only undoing a just-picked picture.
                        stagedAction = TagEditor.ART_KEEP;
                    }
                    stagedJpeg = null;
                    stagedWidth = 0;
                    stagedHeight = 0;
                    updateSection();
                })
                .setNegativeButton(Lang.t("cancel"), null)
                .show();
    }

    /**
     * Decode the picked image, apply EXIF rotation, center-crop to a
     * square, cap at 1000x1000 and re-encode as JPEG for embedding.
     */
    private void processPicked(final Uri uri) {
        new Thread(() -> {
            byte[] jpeg = null;
            int w = 0, h = 0;
            try {
                Bitmap bmp = decodeSampled(uri, MAX_ART_PX * 2);
                if (bmp != null) {
                    bmp = applyExifRotation(uri, bmp);
                    int side = Math.min(bmp.getWidth(), bmp.getHeight());
                    Bitmap square = Bitmap.createBitmap(bmp,
                            (bmp.getWidth() - side) / 2,
                            (bmp.getHeight() - side) / 2, side, side);
                    if (side > MAX_ART_PX) {
                        square = Bitmap.createScaledBitmap(
                                square, MAX_ART_PX, MAX_ART_PX, true);
                    }
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    if (square.compress(Bitmap.CompressFormat.JPEG, 88, out)) {
                        jpeg = out.toByteArray();
                        w = square.getWidth();
                        h = square.getHeight();
                    }
                }
            } catch (Throwable ignored) {}
            final byte[] fjpeg = jpeg;
            final int fw = w, fh = h;
            ui.post(() -> {
                if (fjpeg == null || fjpeg.length == 0) {
                    Toast.makeText(act, Lang.t("art_pick_failed"),
                            Toast.LENGTH_LONG).show();
                    return;
                }
                stagedAction = TagEditor.ART_SET;
                stagedJpeg = fjpeg;
                stagedWidth = fw;
                stagedHeight = fh;
                updateSection();
            });
        }).start();
    }

    private Bitmap decodeSampled(Uri uri, int maxDim) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        InputStream in = act.getContentResolver().openInputStream(uri);
        if (in == null) return null;
        try {
            BitmapFactory.decodeStream(in, null, bounds);
        } finally {
            in.close();
        }
        int sample = 1;
        int largest = Math.max(bounds.outWidth, bounds.outHeight);
        while (largest / (sample * 2) >= maxDim) sample *= 2;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        in = act.getContentResolver().openInputStream(uri);
        if (in == null) return null;
        try {
            return BitmapFactory.decodeStream(in, null, opts);
        } finally {
            in.close();
        }
    }

    private Bitmap applyExifRotation(Uri uri, Bitmap bmp) {
        try {
            InputStream in = act.getContentResolver().openInputStream(uri);
            if (in == null) return bmp;
            int orientation;
            try {
                orientation = new ExifInterface(in).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL);
            } finally {
                in.close();
            }
            int degrees = 0;
            if (orientation == ExifInterface.ORIENTATION_ROTATE_90) degrees = 90;
            else if (orientation == ExifInterface.ORIENTATION_ROTATE_180) degrees = 180;
            else if (orientation == ExifInterface.ORIENTATION_ROTATE_270) degrees = 270;
            if (degrees == 0) return bmp;
            Matrix m = new Matrix();
            m.postRotate(degrees);
            return Bitmap.createBitmap(bmp, 0, 0,
                    bmp.getWidth(), bmp.getHeight(), m, true);
        } catch (Throwable t) {
            return bmp;
        }
    }

    // ---------- Standalone dialog (menu entries) ----------

    public void showStandalone(final MediaItem mediaItem) {
        String unavailable = unavailableReason(mediaItem);
        if (unavailable != null) {
            Toast.makeText(act, unavailable, Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(act, Lang.t("art_reading"), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            File temp = null;
            byte[] art = null;
            String error = null;
            try {
                temp = TagEditor.copyToTemp(act, mediaItem);
                art = TagEditor.readArtwork(temp, TagEditor.extensionOf(mediaItem));
            } catch (Throwable t) {
                error = String.valueOf(t.getMessage());
                if (temp != null) temp.delete();
                temp = null;
            }
            final File ftemp = temp;
            final byte[] fart = art;
            final String ferror = error;
            ui.post(() -> {
                if (ftemp == null) {
                    Toast.makeText(act, Lang.t("tag_read_failed") + ferror,
                            Toast.LENGTH_LONG).show();
                    return;
                }
                standaloneTemp = ftemp;
                LinearLayout box = new LinearLayout(act);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setPadding(Ui.dp(act, 20), Ui.dp(act, 8),
                        Ui.dp(act, 20), Ui.dp(act, 8));
                box.addView(createSection(mediaItem, fart));
                LinearLayout row = new LinearLayout(act);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER);
                Button cancel = Ui.button(act, Lang.t("cancel"), false);
                Button save = Ui.button(act, Lang.t("save"), true);
                row.addView(cancel);
                View gap = new View(act);
                row.addView(gap, new LinearLayout.LayoutParams(Ui.dp(act, 10), 1));
                row.addView(save);
                box.addView(row);
                android.widget.ScrollView scroll = new android.widget.ScrollView(act);
                scroll.addView(box);
                AlertDialog dialog = new AlertDialog.Builder(act)
                        .setTitle(Lang.t("set_album_art"))
                        .setView(scroll)
                        .create();
                cancel.setOnClickListener(v -> {
                    dialog.dismiss();
                    cleanupStandaloneTemp();
                });
                dialog.setOnCancelListener(d -> cleanupStandaloneTemp());
                save.setOnClickListener(v -> {
                    if (stagedAction == TagEditor.ART_KEEP) {
                        Toast.makeText(act, Lang.t("art_no_change"),
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    dialog.dismiss();
                    startReplace(mediaItem, standaloneTemp, stagedAction,
                            stagedJpeg, stagedWidth, stagedHeight);
                    standaloneTemp = null; // owned by pending replace now
                });
                dialog.show();
            });
        }).start();
    }

    private void cleanupStandaloneTemp() {
        if (standaloneTemp != null) {
            try { standaloneTemp.delete(); } catch (Exception ignored) {}
            standaloneTemp = null;
        }
    }

    // ---------- Replace original (consent + backup + verify) ----------

    private void startReplace(MediaItem mediaItem, File temp, int action,
                              byte[] jpeg, int w, int h) {
        pendingItem = mediaItem;
        pendingTemp = temp;
        pendingAction = action;
        pendingJpeg = jpeg;
        pendingWidth = w;
        pendingHeight = h;
        pendingBackup = null;
        backupMade = false;
        if (Build.VERSION.SDK_INT >= 30) {
            // Ask write consent up front so the original is never
            // truncated before permission is granted.
            try {
                java.util.List<Uri> uris = new java.util.ArrayList<>();
                uris.add(Uri.parse(mediaItem.uri));
                android.app.PendingIntent pi = MediaStore.createWriteRequest(
                        act.getContentResolver(), uris);
                act.startIntentSenderForResult(pi.getIntentSender(),
                        REQ_WRITE, null, 0, 0, 0);
                return;
            } catch (Exception ignored) {}
        }
        doReplace();
    }

    private void doReplace() {
        final MediaItem mediaItem = pendingItem;
        final File temp = pendingTemp;
        final int action = pendingAction;
        final byte[] jpeg = pendingJpeg;
        final int w = pendingWidth, h = pendingHeight;
        if (mediaItem == null || temp == null) return;
        Toast.makeText(act, Lang.t("art_saving"), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String error = null;
            boolean readOnly = false;
            boolean replaceStarted = false;
            RecoverableSecurityException recoverable = null;
            try {
                // 1) Keep a pre-edit backup (once, even across a
                //    consent retry) so a failed replace can restore.
                if (!backupMade) {
                    pendingBackup = new File(temp.getParentFile(),
                            temp.getName() + ".bak");
                    TagEditor.copyFile(temp, pendingBackup);
                    backupMade = true;
                }
                // 2) Edit + verify the temp copy first.
                TagEditor.writeTags(temp, TagEditor.extensionOf(mediaItem),
                        null, action, jpeg, w, h);
                // 3) Only now replace the original.
                OutputStream out = act.getContentResolver()
                        .openOutputStream(Uri.parse(mediaItem.uri), "wt");
                if (out == null) throw new Exception(Lang.t("file_write_failed"));
                replaceStarted = true;
                try {
                    TagEditor.copyFileTo(temp, out);
                } finally {
                    out.close();
                }
            } catch (RecoverableSecurityException e) {
                recoverable = e;
            } catch (SecurityException e) {
                readOnly = true;
                error = String.valueOf(e.getMessage());
            } catch (Throwable t) {
                error = String.valueOf(t.getMessage());
            }
            if (error != null && replaceStarted) {
                // Original may be truncated: try to put the backup back.
                try {
                    OutputStream out = act.getContentResolver()
                            .openOutputStream(Uri.parse(mediaItem.uri), "wt");
                    if (out != null) {
                        try {
                            TagEditor.copyFileTo(pendingBackup, out);
                        } finally {
                            out.close();
                        }
                    }
                } catch (Throwable ignored) {}
            }
            final String ferror = error;
            final boolean fReadOnly = readOnly;
            final RecoverableSecurityException frec = recoverable;
            ui.post(() -> {
                if (frec != null && Build.VERSION.SDK_INT >= 29) {
                    try {
                        act.startIntentSenderForResult(
                                frec.getUserAction().getActionIntent().getIntentSender(),
                                REQ_WRITE, null, 0, 0, 0);
                    } catch (Exception ex) {
                        Toast.makeText(act, Lang.t("permission_screen_failed"),
                                Toast.LENGTH_LONG).show();
                        cleanupPending();
                    }
                    return;
                }
                if (ferror != null) {
                    Toast.makeText(act, fReadOnly
                                    ? Lang.t("art_readonly")
                                    : Lang.t("art_save_failed") + "\n"
                                            + Lang.t("reason") + ferror,
                            Toast.LENGTH_LONG).show();
                    cleanupPending();
                    return;
                }
                boolean removed = action == TagEditor.ART_REMOVE;
                Toast.makeText(act, removed
                                ? Lang.t("art_removed") : Lang.t("art_saved"),
                        Toast.LENGTH_LONG).show();
                cleanupPending();
                refreshAfterChange(mediaItem, removed ? null : jpeg, removed);
            });
        }).start();
    }

    private void cleanupPending() {
        if (pendingTemp != null) {
            try { pendingTemp.delete(); } catch (Exception ignored) {}
        }
        if (pendingBackup != null) {
            try { pendingBackup.delete(); } catch (Exception ignored) {}
        }
        pendingItem = null;
        pendingTemp = null;
        pendingBackup = null;
        backupMade = false;
        pendingAction = TagEditor.ART_KEEP;
        pendingJpeg = null;
    }

    /**
     * Make every surface show the new art: rescan so MediaStore
     * re-extracts the embedded picture, then refresh the music
     * service notification/session, the home widget and (via the
     * callback) the caller's list thumbnails / now-playing art.
     * The callback fires immediately with the new JPEG so the
     * now-playing screen does not wait for the scanner, and again
     * after the scan completes.
     */
    private void refreshAfterChange(final MediaItem mediaItem,
                                    final byte[] jpeg, final boolean removed) {
        if (callback != null) callback.onArtChanged(mediaItem, jpeg, removed);
        refreshArtSurfaces(act);
        if (mediaItem.path != null && !mediaItem.path.isEmpty()) {
            try {
                MediaScannerConnection.scanFile(act,
                        new String[]{mediaItem.path}, null,
                        (path, uri) -> ui.post(() -> {
                            refreshArtSurfaces(act);
                            if (callback != null) {
                                callback.onArtChanged(mediaItem, jpeg, removed);
                            }
                        }));
                return;
            } catch (Exception ignored) {}
        }
    }

    /**
     * Public entry for the combined tag+art save in MainActivity,
     * which runs its own replace and then reports success here.
     */
    public void notifyArtChanged(MediaItem mediaItem, byte[] jpeg,
                                 boolean removed) {
        refreshAfterChange(mediaItem, jpeg, removed);
    }

    /** Notification/session + widget refresh, if they exist. */
    public static void refreshArtSurfaces(android.content.Context context) {
        try {
            PlaybackService s = PlaybackService.get();
            if (s != null) s.refreshArtwork();
        } catch (Throwable ignored) {}
        try {
            MusicWidgetProvider.updateAll(context);
        } catch (Throwable ignored) {}
    }

    /** Forward from the host activity; true if the result was ours. */
    public boolean handleResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_PICK) {
            if (resultCode == Activity.RESULT_OK && data != null
                    && data.getData() != null) {
                processPicked(data.getData());
            }
            return true;
        }
        if (requestCode == REQ_WRITE && pendingItem != null) {
            if (resultCode == Activity.RESULT_OK) {
                doReplace();
            } else {
                Toast.makeText(act, Lang.t("art_permission_denied"),
                        Toast.LENGTH_LONG).show();
                cleanupPending();
            }
            return true;
        }
        return false;
    }
}
