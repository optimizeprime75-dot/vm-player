package app.zenplay.player;

import android.app.Activity;
import android.content.ContentUris;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Folder browsing (v3.5): open folders and subfolders with a
 * breadcrumb, mixed video+music with filter pills, sort, play,
 * long-press rename/delete, delete-all-media in a folder, and a
 * SAF "choose a folder" grant for folders the library cannot see
 * (persisted permission). MediaStore paths drive the normal tree,
 * so no broad storage permission is needed.
 */
public class FolderActivity extends Activity {
    private static final int REQ_TREE = 9201;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Store store;
    private ArrayList<MediaItem> all = new ArrayList<>();
    private String currentPath;          // null = roots screen
    private String highlightUri;
    private int filter = 0;              // 0 all, 1 video, 2 music
    private String sortMode = "nameAsc";

    // SAF browsing state
    private Uri safTree;
    private final ArrayList<String[]> safStack = new ArrayList<>(); // {docId,name}

    private TextView titleView;
    private LinearLayout crumbBox;
    private LinearLayout pillRow;
    private TextView emptyView;
    private ListView list;
    private final ArrayList<Object> rows = new ArrayList<>(); // FolderRow|MediaItem
    private BaseAdapter adapter;
    // Multi-select (v3.6): tick badges + selection bar like Main.
    private boolean selectionMode = false;
    private final java.util.HashSet<String> selectedUris = new java.util.HashSet<>();
    private LinearLayout selBar;
    private TextView selCount;

    private static class FolderRow {
        String name;
        String path;        // absolute dir, or null for special rows
        String special;     // "choose" | "saf:<treeUri>" | null
        int count;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.install(this);
        Ui.init(this);
        Ui.applyDirection(this);
        Lang.init(this);
        store = new Store(this);
        sortMode = getSharedPreferences("settings", MODE_PRIVATE)
                .getString("sortMode", "nameAsc");
        highlightUri = getIntent().getStringExtra("highlight");
        String path = getIntent().getStringExtra("path");
        String bucket = getIntent().getStringExtra("bucket");
        if (path != null && !path.isEmpty()) currentPath = path;
        else if (bucket != null && !bucket.isEmpty()) currentPath = "bucket:" + bucket;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setPadding(Ui.dp(this, 16), Ui.dp(this, 10),
                Ui.dp(this, 16), Ui.dp(this, 8));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageButton back = Ui.iconButton(this,
                R.drawable.ic_back, Lang.t("back"));
        back.setOnClickListener(v -> onBackPressed());
        head.addView(back, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        titleView = Ui.text(this, Lang.t("folders"), 20, Ui.TEXT, true);
        titleView.setMaxLines(1);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleView.setPadding(Ui.dp(this, 8), 0, 0, 0);
        head.addView(titleView, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.ImageButton sortBtn = Ui.iconButton(this,
                R.drawable.ic_sort, Lang.t("sort"));
        sortBtn.setOnClickListener(v -> showSortDialog());
        head.addView(sortBtn, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        root.addView(head);

        HorizontalScrollView crumbScroll = new HorizontalScrollView(this);
        crumbScroll.setHorizontalScrollBarEnabled(false);
        crumbBox = new LinearLayout(this);
        crumbBox.setOrientation(LinearLayout.HORIZONTAL);
        crumbBox.setGravity(Gravity.CENTER_VERTICAL);
        crumbBox.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 2));
        crumbScroll.addView(crumbBox);
        root.addView(crumbScroll);

        pillRow = new LinearLayout(this);
        pillRow.setOrientation(LinearLayout.HORIZONTAL);
        pillRow.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        root.addView(pillRow);
        buildPills();
        selBar = buildSelectionBar();
        root.addView(selBar);

        emptyView = Ui.text(this, Lang.t("empty_folder"), 15, Ui.MUTED, false);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(0, Ui.dp(this, 36), 0, 0);
        root.addView(emptyView);

        list = new ListView(this);
        list.setDivider(null);
        adapter = new RowAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> onRowClick(pos));
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            onRowLongClick(pos);
            return true;
        });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        loadMedia();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Ui.init(this);
    }

    private LinearLayout buildSelectionBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4));
        bar.setBackground(Ui.card(this, Ui.tint(Ui.ACCENT, 30), 16));
        android.widget.ImageButton close = Ui.iconButton(this,
                R.drawable.ic_close, Lang.t("cancel"));
        close.setOnClickListener(v -> exitSelection());
        bar.addView(close, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        selCount = Ui.text(this, "", 15, Ui.TEXT, true);
        selCount.setPadding(Ui.dp(this, 8), 0, 0, 0);
        bar.addView(selCount, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.ImageButton all = Ui.iconButton(this,
                R.drawable.ic_select, Lang.t("select_all"));
        all.setOnClickListener(v -> {
            for (Object r : rows)
                if (r instanceof MediaItem) selectedUris.add(((MediaItem) r).uri);
            updateSelectionBar();
            adapter.notifyDataSetChanged();
        });
        bar.addView(all, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        android.widget.ImageButton more = Ui.iconButton(this,
                R.drawable.ic_more, Lang.t("more"));
        more.setOnClickListener(v -> {
            ArrayList<MediaItem> sel = selectedItems();
            if (sel.size() == 1) showMediaMenu(sel.get(0));
            else Toast.makeText(this, Lang.t("select"), Toast.LENGTH_SHORT).show();
        });
        bar.addView(more, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        android.widget.ImageButton del = Ui.iconButton(this,
                R.drawable.ic_delete, Lang.t("delete"));
        del.setColorFilter(android.graphics.Color.parseColor("#E53935"));
        del.setOnClickListener(v -> {
            ArrayList<MediaItem> sel = selectedItems();
            if (!sel.isEmpty())
                FileOps.confirmDelete(this, sel, (deleted, failed) -> {
                    exitSelection();
                    loadMedia();
                });
        });
        bar.addView(del, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        bar.setVisibility(View.GONE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(this, 6);
        bar.setLayoutParams(lp);
        return bar;
    }

    private ArrayList<MediaItem> selectedItems() {
        ArrayList<MediaItem> out = new ArrayList<>();
        for (Object r : rows)
            if (r instanceof MediaItem
                    && selectedUris.contains(((MediaItem) r).uri))
                out.add((MediaItem) r);
        return out;
    }

    private void updateSelectionBar() {
        if (selBar != null)
            selBar.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
        if (selCount != null)
            selCount.setText(selectedUris.size() + " " + Lang.t("selected"));
    }

    private void exitSelection() {
        selectionMode = false;
        selectedUris.clear();
        updateSelectionBar();
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private void toggleSelect(MediaItem item) {
        if (!selectedUris.remove(item.uri)) selectedUris.add(item.uri);
        if (selectedUris.isEmpty()) { exitSelection(); return; }
        updateSelectionBar();
        adapter.notifyDataSetChanged();
    }

    private void buildPills() {
        pillRow.removeAllViews();
        String[] labels = {Lang.t("all"), Lang.t("videos_label"),
                Lang.t("songs_label")};
        for (int i = 0; i < labels.length; i++) {
            final int f = i;
            TextView pill = Ui.text(this, labels[i], 14,
                    filter == i ? Ui.ON_ACCENT : Ui.TEXT, filter == i);
            pill.setGravity(Gravity.CENTER);
            pill.setPadding(Ui.dp(this, 18), Ui.dp(this, 8),
                    Ui.dp(this, 18), Ui.dp(this, 8));
            pill.setBackground(Ui.rounded(
                    filter == i ? Ui.ACCENT : Ui.SURFACE, 20, this));
            pill.setClickable(true);
            pill.setOnClickListener(v -> {
                filter = f;
                buildPills();
                refresh();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = Ui.dp(this, 8);
            pillRow.addView(pill, lp);
        }
    }

    private void showSortDialog() {
        final String[][] modes = {
                {"nameAsc", Lang.tr("নাম (A→Z)")}, {"nameDesc", Lang.tr("নাম (Z→A)")},
                {"recent", Lang.tr("সাম্প্রতিক আগে")},
                {"sizeDesc", Lang.tr("Size বড় আগে")},
                {"durDesc", Lang.tr("সময় লম্বা আগে")}};
        String[] labels = new String[modes.length];
        int checked = 0;
        for (int i = 0; i < modes.length; i++) {
            labels[i] = modes[i][1];
            if (modes[i][0].equals(sortMode)) checked = i;
        }
        Ui.dialog(this)
                .setTitle(Lang.t("sort"))
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    sortMode = modes[which][0];
                    d.dismiss();
                    refresh();
                })
                .show();
    }

    private void applySort(ArrayList<MediaItem> items) {
        Comparator<MediaItem> cmp;
        switch (sortMode) {
            case "nameDesc": cmp = (a, b) -> b.title.compareToIgnoreCase(a.title); break;
            case "sizeDesc": cmp = (a, b) -> Long.compare(b.sizeBytes, a.sizeBytes); break;
            case "durDesc": cmp = (a, b) -> Long.compare(b.durationMs, a.durationMs); break;
            case "recent": cmp = (a, b) -> Long.compare(b.dateAdded, a.dateAdded); break;
            default: cmp = (a, b) -> a.title.compareToIgnoreCase(b.title);
        }
        Collections.sort(items, cmp);
    }

    // ---------- Media scan (paths drive the folder tree) ----------

    private void loadMedia() {
        new Thread(() -> {
            ArrayList<MediaItem> out = new ArrayList<>();
            scanInto(out, true);
            scanInto(out, false);
            ui.post(() -> {
                if (isFinishing()) return;
                all = out;
                refresh();
            });
        }).start();
    }

    private void scanInto(ArrayList<MediaItem> out, boolean video) {
        Uri base = video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        String[] proj = {MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.TITLE,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DURATION,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_ADDED,
                MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
                MediaStore.MediaColumns.DATA,
                MediaStore.MediaColumns.MIME_TYPE,
                video ? MediaStore.Video.Media._ID
                        : MediaStore.Audio.Media.ALBUM_ID};
        Cursor c = null;
        try {
            c = getContentResolver().query(base, proj,
                    video ? null : MediaStore.Audio.Media.IS_MUSIC + "!=0",
                    null, null);
            if (c != null) {
                while (c.moveToNext()) {
                    long id = c.getLong(0);
                    Uri uri = ContentUris.withAppendedId(base, id);
                    MediaItem m = new MediaItem(uri.toString(), c.getString(1),
                            "", c.getLong(3), c.getLong(4),
                            video ? 0 : c.getLong(9), video);
                    m.id = id;
                    m.displayName = c.isNull(2) ? "" : c.getString(2);
                    m.dateAdded = c.getLong(5);
                    m.folder = c.isNull(6) ? "" : c.getString(6);
                    m.path = c.isNull(7) ? "" : c.getString(7);
                    m.mime = c.isNull(8) ? "" : c.getString(8);
                    if (!m.path.isEmpty()) out.add(m);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
    }

    // ---------- Row building ----------

    private boolean passes(MediaItem m) {
        return filter == 0 || (filter == 1) == m.isVideo;
    }

    private void refresh() {
        rows.clear();
        if (safTree != null) {
            refreshSaf();
            return;
        }
        if (currentPath == null) {
            titleView.setText(Lang.t("folders"));
            buildCrumbs(null);
            // Storage roots derived from media paths.
            LinkedHashMap<String, Integer> roots = new LinkedHashMap<>();
            for (MediaItem m : all) {
                String r = storageRoot(m.path);
                if (!r.isEmpty()) roots.put(r, roots.containsKey(r)
                        ? roots.get(r) + 1 : 1);
            }
            for (String r : roots.keySet()) {
                FolderRow fr = new FolderRow();
                fr.path = r;
                fr.name = r.contains("emulated")
                        ? Lang.t("internal_storage") : FileOps.baseName(r);
                fr.count = countUnder(r);
                rows.add(fr);
            }
            // Quick entry: app downloads folder.
            String dl = downloadFolderPath();
            if (dl != null) {
                FolderRow fr = new FolderRow();
                fr.path = dl;
                fr.name = Lang.t("downloads") + " / VM Player";
                fr.count = countUnder(dl);
                rows.add(fr);
            }
            // Granted SAF folders.
            for (android.content.UriPermission perm
                    : getContentResolver().getPersistedUriPermissions()) {
                if (!perm.isReadPermission()) continue;
                FolderRow fr = new FolderRow();
                fr.special = "saf:" + perm.getUri().toString();
                fr.name = safName(perm.getUri());
                fr.count = -1;
                rows.add(fr);
            }
            FolderRow choose = new FolderRow();
            choose.special = "choose";
            choose.name = Lang.t("choose_folder");
            choose.count = -2;
            rows.add(choose);
        } else if (currentPath.startsWith("bucket:")) {
            String bucket = currentPath.substring(7);
            titleView.setText(bucket);
            buildCrumbs(null);
            ArrayList<MediaItem> items = new ArrayList<>();
            for (MediaItem m : all)
                if (bucket.equals(m.folder) && passes(m)) items.add(m);
            applySort(items);
            rows.addAll(items);
        } else {
            titleView.setText(FileOps.baseName(currentPath));
            buildCrumbs(currentPath);
            LinkedHashMap<String, Integer> subs = new LinkedHashMap<>();
            ArrayList<MediaItem> items = new ArrayList<>();
            String prefix = currentPath.endsWith("/")
                    ? currentPath : currentPath + "/";
            for (MediaItem m : all) {
                String parent = FileOps.parentPath(m.path);
                if (parent.equals(currentPath)) {
                    if (passes(m)) items.add(m);
                } else if (parent.startsWith(prefix)) {
                    String rest = parent.substring(prefix.length());
                    String first = rest.split("/")[0];
                    String subPath = prefix + first;
                    subs.put(subPath, subs.containsKey(subPath)
                            ? subs.get(subPath) + 1 : 1);
                }
            }
            ArrayList<String> subPaths = new ArrayList<>(subs.keySet());
            Collections.sort(subPaths, String.CASE_INSENSITIVE_ORDER);
            for (String sp : subPaths) {
                FolderRow fr = new FolderRow();
                fr.path = sp;
                fr.name = FileOps.baseName(sp);
                fr.count = subs.get(sp);
                rows.add(fr);
            }
            applySort(items);
            rows.addAll(items);
        }
        emptyView.setText(currentPath == null
                ? Lang.t("grant_folder_hint") : Lang.t("folder_no_media"));
        emptyView.setVisibility(rows.isEmpty()
                || (rows.size() == 1 && rows.get(0) instanceof FolderRow
                    && "choose".equals(((FolderRow) rows.get(0)).special))
                ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
        scrollToHighlight();
    }

    private int countUnder(String dir) {
        String prefix = dir.endsWith("/") ? dir : dir + "/";
        int n = 0;
        for (MediaItem m : all)
            if (m.path.startsWith(prefix) && passes(m)) n++;
        return n;
    }

    private String storageRoot(String path) {
        if (path == null) return "";
        String[] seg = path.split("/");
        // /storage/emulated/0/... or /storage/XXXX-XXXX/...
        if (seg.length > 3 && "storage".equals(seg[1])) {
            if ("emulated".equals(seg[2]) && seg.length > 4)
                return "/storage/emulated/" + seg[3];
            return "/storage/" + seg[2];
        }
        return "";
    }

    private String downloadFolderPath() {
        try {
            File d = android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_DOWNLOADS);
            if (d != null) return new File(d, "VM Player").getAbsolutePath();
        } catch (Throwable ignored) {}
        return null;
    }

    private void buildCrumbs(String path) {
        crumbBox.removeAllViews();
        addCrumb(Lang.t("folders"), null, path == null && safTree == null);
        if (safTree != null) {
            for (int i = 0; i < safStack.size(); i++) {
                final int idx = i;
                addCrumb(safStack.get(i)[1], () -> {
                    while (safStack.size() > idx + 1)
                        safStack.remove(safStack.size() - 1);
                    refresh();
                }, i == safStack.size() - 1);
            }
            return;
        }
        if (path == null || path.startsWith("bucket:")) return;
        String root = storageRoot(path);
        if (root.isEmpty()) root = "/";
        final String fRoot = root;
        addCrumb(Lang.t("internal_storage"), () -> {
            currentPath = fRoot;
            refresh();
        }, path.equals(root));
        String rest = path.length() > root.length()
                ? path.substring(root.length()) : "";
        StringBuilder acc = new StringBuilder(root);
        for (String seg : rest.split("/")) {
            if (seg.isEmpty()) continue;
            acc.append("/").append(seg);
            final String target = acc.toString();
            addCrumb(seg, () -> {
                currentPath = target;
                refresh();
            }, target.equals(path));
        }
    }

    private void addCrumb(String label, Runnable action, boolean current) {
        if (crumbBox.getChildCount() > 0) {
            TextView sep = Ui.text(this, "›", 14, Ui.MUTED, false);
            sep.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
            crumbBox.addView(sep);
        }
        TextView t = Ui.text(this, label, 14,
                current ? Ui.ACCENT : Ui.MUTED, current);
        t.setPadding(Ui.dp(this, 8), Ui.dp(this, 5),
                Ui.dp(this, 8), Ui.dp(this, 5));
        t.setBackground(Ui.rounded(Ui.SURFACE, 14, this));
        if (action != null && !current) {
            t.setClickable(true);
            t.setOnClickListener(v -> action.run());
        } else if (action == null && !current) {
            t.setClickable(true);
            t.setOnClickListener(v -> {
                currentPath = null;
                safTree = null;
                safStack.clear();
                refresh();
            });
        }
        crumbBox.addView(t);
    }

    private void scrollToHighlight() {
        if (highlightUri == null) return;
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i) instanceof MediaItem
                    && highlightUri.equals(((MediaItem) rows.get(i)).uri)) {
                final int pos = i;
                list.post(() -> list.setSelection(pos));
                return;
            }
        }
    }

    // ---------- SAF ----------

    private String safName(Uri tree) {
        try {
            String docId = DocumentsContract.getTreeDocumentId(tree);
            Uri doc = DocumentsContract.buildDocumentUriUsingTree(tree, docId);
            Cursor c = getContentResolver().query(doc,
                    new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                    null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst() && !c.isNull(0)) return c.getString(0);
                } finally { c.close(); }
            }
        } catch (Throwable ignored) {}
        return Lang.t("folders");
    }

    private void openSaf(Uri tree) {
        safTree = tree;
        safStack.clear();
        try {
            String docId = DocumentsContract.getTreeDocumentId(tree);
            safStack.add(new String[]{docId, safName(tree)});
        } catch (Throwable ignored) {}
        refresh();
    }

    private void refreshSaf() {
        titleView.setText(safStack.isEmpty()
                ? Lang.t("folders") : safStack.get(safStack.size() - 1)[1]);
        buildCrumbs(null);
        final String docId = safStack.isEmpty() ? null
                : safStack.get(safStack.size() - 1)[0];
        if (docId == null) {
            adapter.notifyDataSetChanged();
            return;
        }
        new Thread(() -> {
            ArrayList<Object> out = new ArrayList<>();
            ArrayList<MediaItem> items = new ArrayList<>();
            Cursor c = null;
            try {
                Uri children = DocumentsContract
                        .buildChildDocumentsUriUsingTree(safTree, docId);
                c = getContentResolver().query(children, new String[]{
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_SIZE}, null, null, null);
                if (c != null) {
                    while (c.moveToNext()) {
                        String id = c.getString(0);
                        String name = c.isNull(1) ? "" : c.getString(1);
                        String mime = c.isNull(2) ? "" : c.getString(2);
                        long size = c.isNull(3) ? 0 : c.getLong(3);
                        if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                            FolderRow fr = new FolderRow();
                            fr.special = "safdir:" + id;
                            fr.name = name;
                            fr.count = -1;
                            out.add(fr);
                        } else if (mime.startsWith("video/")
                                || mime.startsWith("audio/")) {
                            boolean video = mime.startsWith("video/");
                            Uri doc = DocumentsContract
                                    .buildDocumentUriUsingTree(safTree, id);
                            MediaItem m = new MediaItem(doc.toString(),
                                    FileOps.splitName(name)[0], "", 0, size, 0, video);
                            m.displayName = name;
                            m.folder = titleView.getText().toString();
                            m.mime = mime;
                            if (passes(m)) items.add(m);
                        }
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (c != null) c.close();
            }
            Collections.sort(out, (a, b) -> ((FolderRow) a).name
                    .compareToIgnoreCase(((FolderRow) b).name));
            applySort(items);
            out.addAll(items);
            ui.post(() -> {
                if (isFinishing()) return;
                rows.clear();
                rows.addAll(out);
                emptyView.setText(Lang.t("folder_no_media"));
                emptyView.setVisibility(rows.isEmpty()
                        ? View.VISIBLE : View.GONE);
                adapter.notifyDataSetChanged();
                scrollToHighlight();
            });
        }).start();
    }

    private void chooseFolder() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(i, REQ_TREE);
        } catch (Throwable t) {
            Toast.makeText(this, Lang.t("choose_folder"),
                    Toast.LENGTH_LONG).show();
        }
    }

    // ---------- Clicks ----------

    private void onRowClick(int pos) {
        if (pos < 0 || pos >= rows.size()) return;
        Object row = rows.get(pos);
        if (selectionMode && row instanceof MediaItem) {
            toggleSelect((MediaItem) row);
            return;
        }
        if (selectionMode) exitSelection();
        if (row instanceof FolderRow) {
            FolderRow fr = (FolderRow) row;
            if ("choose".equals(fr.special)) {
                chooseFolder();
            } else if (fr.special != null && fr.special.startsWith("saf:")) {
                openSaf(Uri.parse(fr.special.substring(4)));
            } else if (fr.special != null && fr.special.startsWith("safdir:")) {
                safStack.add(new String[]{fr.special.substring(7), fr.name});
                refresh();
            } else if (fr.path != null) {
                currentPath = fr.path;
                refresh();
            }
            return;
        }
        MediaItem item = (MediaItem) row;
        ArrayList<MediaItem> queue = new ArrayList<>();
        int idx = 0;
        for (Object r : rows) {
            if (r instanceof MediaItem
                    && ((MediaItem) r).isVideo == item.isVideo) {
                if (r == item) idx = queue.size();
                queue.add((MediaItem) r);
            }
        }
        if (item.isVideo) {
            QueueHolder.videoQueue = queue;
            QueueHolder.videoIndex = idx;
            startActivity(new Intent(this, PlayerActivity.class));
        } else {
            QueueHolder.musicQueue = queue;
            QueueHolder.musicIndex = idx;
            Intent i = new Intent(this, PlaybackService.class)
                    .setAction(PlaybackService.ACTION_PLAY_QUEUE)
                    .putExtra("index", idx);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
            startActivity(new Intent(this, MusicActivity.class));
        }
    }

    private void onRowLongClick(int pos) {
        if (pos < 0 || pos >= rows.size()) return;
        Object row = rows.get(pos);
        if (row instanceof FolderRow) {
            FolderRow fr = (FolderRow) row;
            if (fr.path == null) return;
            ArrayList<String> labels = new ArrayList<>();
            ArrayList<Runnable> actions = new ArrayList<>();
            labels.add(Lang.t("open_folder"));
            actions.add(() -> {
                currentPath = fr.path;
                refresh();
            });
            labels.add(Lang.t("delete_folder_media"));
            actions.add(() -> {
                ArrayList<MediaItem> under = new ArrayList<>();
                String prefix = fr.path.endsWith("/")
                        ? fr.path : fr.path + "/";
                for (MediaItem m : all)
                    if (m.path.startsWith(prefix)) under.add(m);
                if (under.isEmpty()) {
                    Toast.makeText(this, Lang.t("folder_no_media"),
                            Toast.LENGTH_SHORT).show();
                } else {
                    FileOps.confirmDelete(this, under,
                            (deleted, failed) -> loadMedia());
                }
            });
            Ui.dialog(this)
                    .setIcon(R.drawable.ic_folder)
                    .setTitle(fr.name)
                    .setItems(labels.toArray(new String[0]),
                            (d, which) -> actions.get(which).run())
                    .show();
            return;
        }
        final MediaItem item = (MediaItem) row;
        if (!selectionMode) {
            selectionMode = true;
            selectedUris.clear();
            selectedUris.add(item.uri);
            updateSelectionBar();
            adapter.notifyDataSetChanged();
        } else {
            toggleSelect(item);
        }
    }

    private void showMediaMenu(final MediaItem item) {
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        labels.add(Lang.t("play"));
        actions.add(() -> onRowClick(rows.indexOf(item)));
        labels.add(Lang.t("rename"));
        actions.add(() -> FileOps.showRename(this, item,
                (ok, name, path, uri) -> { if (ok) loadMedia(); }));
        labels.add(Lang.t("select"));
        actions.add(() -> {
            selectionMode = true;
            selectedUris.clear();
            selectedUris.add(item.uri);
            updateSelectionBar();
            adapter.notifyDataSetChanged();
        });
        labels.add(Lang.t("delete"));
        actions.add(() -> {
            ArrayList<MediaItem> one = new ArrayList<>();
            one.add(item);
            FileOps.confirmDelete(this, one, (deleted, failed) -> loadMedia());
        });
        Ui.dialog(this)
                .setIcon(item.isVideo ? R.drawable.ic_video : R.drawable.ic_music)
                .setTitle(item.title)
                .setItems(labels.toArray(new String[0]),
                        (d, which) -> actions.get(which).run())
                .show();
    }

    @Override
    public void onBackPressed() {
        if (selectionMode) { exitSelection(); return; }
        if (safTree != null) {
            if (safStack.size() > 1) {
                safStack.remove(safStack.size() - 1);
                refresh();
            } else {
                safTree = null;
                safStack.clear();
                currentPath = null;
                refresh();
            }
            return;
        }
        if (currentPath != null) {
            if (currentPath.startsWith("bucket:")) {
                currentPath = null;
            } else {
                String parent = FileOps.parentPath(currentPath);
                String root = storageRoot(currentPath);
                currentPath = parent.isEmpty() || currentPath.equals(root)
                        ? null : parent;
            }
            refresh();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (FileOps.handleResult(this, requestCode, resultCode)) return;
        if (requestCode == REQ_TREE && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            Uri tree = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(tree,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Throwable ignored) {}
            openSaf(tree);
        }
    }

    // ---------- Adapter ----------

    private class RowAdapter extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int pos) { return rows.get(pos); }
        @Override public long getItemId(int pos) { return pos; }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            LinearLayout row;
            ImageView icon, badge;
            TextView title, sub;
            if (convert instanceof LinearLayout) {
                row = (LinearLayout) convert;
                FrameLayout wrap = (FrameLayout) row.getChildAt(0);
                icon = (ImageView) wrap.getChildAt(0);
                badge = (ImageView) wrap.getChildAt(1);
                LinearLayout texts = (LinearLayout) row.getChildAt(1);
                title = (TextView) texts.getChildAt(0);
                sub = (TextView) texts.getChildAt(1);
            } else {
                row = new LinearLayout(FolderActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Ui.dp(FolderActivity.this, 12),
                        Ui.dp(FolderActivity.this, 10),
                        Ui.dp(FolderActivity.this, 12),
                        Ui.dp(FolderActivity.this, 10));
                LinearLayout.LayoutParams rlp =
                        new LinearLayout.LayoutParams(-1, -2);
                rlp.bottomMargin = Ui.dp(FolderActivity.this, 8);
                row.setLayoutParams(rlp);
                icon = new ImageView(FolderActivity.this);
                icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
                FrameLayout wrap = new FrameLayout(FolderActivity.this);
                wrap.addView(icon, new FrameLayout.LayoutParams(-1, -1));
                badge = Ui.selectionBadge(FolderActivity.this);
                FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                        Ui.dp(FolderActivity.this, 24), Ui.dp(FolderActivity.this, 24),
                        Gravity.TOP | Gravity.END);
                blp.topMargin = Ui.dp(FolderActivity.this, 3);
                blp.setMarginEnd(Ui.dp(FolderActivity.this, 3));
                wrap.addView(badge, blp);
                row.addView(wrap, new LinearLayout.LayoutParams(
                        Ui.dp(FolderActivity.this, 56),
                        Ui.dp(FolderActivity.this, 56)));
                LinearLayout texts = new LinearLayout(FolderActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.setPadding(Ui.dp(FolderActivity.this, 12), 0, 0, 0);
                title = Ui.text(FolderActivity.this, "", 16, Ui.TEXT, true);
                title.setMaxLines(1);
                title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                sub = Ui.text(FolderActivity.this, "", 13, Ui.MUTED, false);
                texts.addView(title);
                texts.addView(sub);
                row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
            }
            if (pos >= rows.size()) return row;
            Object r = rows.get(pos);
            boolean highlighted = r instanceof MediaItem
                    && highlightUri != null
                    && highlightUri.equals(((MediaItem) r).uri);
            boolean selected = r instanceof MediaItem && selectionMode
                    && selectedUris.contains(((MediaItem) r).uri);
            Ui.updateSelectionBadge(badge,
                    selectionMode && r instanceof MediaItem, selected);
            row.setBackground(Ui.card(FolderActivity.this,
                    selected || highlighted ? Ui.tint(Ui.ACCENT, 40)
                            : Ui.SURFACE, 14));
            if (r instanceof FolderRow) {
                FolderRow fr = (FolderRow) r;
                icon.setImageResource("choose".equals(fr.special)
                        ? R.drawable.ic_add : R.drawable.ic_folder);
                icon.setColorFilter(Ui.ACCENT);
                icon.setBackground(Ui.rounded(Ui.SURFACE2, 12, FolderActivity.this));
                icon.setPadding(Ui.dp(FolderActivity.this, 14),
                        Ui.dp(FolderActivity.this, 14),
                        Ui.dp(FolderActivity.this, 14),
                        Ui.dp(FolderActivity.this, 14));
                title.setText(fr.name);
                sub.setText(fr.count >= 0
                        ? fr.count + " " + Lang.t("items_count")
                        : fr.count == -2 ? Lang.t("grant_folder_hint") : "");
            } else {
                MediaItem m = (MediaItem) r;
                icon.setPadding(0, 0, 0, 0);
                icon.setColorFilter(null);
                icon.setBackground(Ui.rounded(Ui.SURFACE2, 10, FolderActivity.this));
                icon.setImageResource(m.isVideo
                        ? R.drawable.ic_video : R.drawable.ic_music);
                icon.setColorFilter(Ui.MUTED);
                title.setText(m.title);
                String s = m.durationMs > 0 ? Ui.fmtTime(m.durationMs) : "";
                if (m.sizeBytes > 0)
                    s += (s.isEmpty() ? "" : "  •  ") + Ui.fmtSize(m.sizeBytes);
                if (!m.displayName.isEmpty() && !m.displayName.equals(m.title))
                    s += (s.isEmpty() ? "" : "  •  ") + m.displayName;
                sub.setText(s);
                loadThumb(icon, m);
            }
            return row;
        }
    }

    private void loadThumb(final ImageView iv, final MediaItem item) {
        iv.setTag(item.uri);
        if (!item.isVideo || Build.VERSION.SDK_INT < 29) return;
        new Thread(() -> {
            try {
                Bitmap b = null;
                try {
                    b = getContentResolver().loadThumbnail(
                            Uri.parse(item.uri), new Size(160, 160), null);
                } catch (Throwable ignored) { b = null; }
                // v3.6.2: HEVC MKV frame fallback; the styled icon
                // stays as placeholder if no frame can be read.
                if (b == null) {
                    MediaMetadataRetriever r = new MediaMetadataRetriever();
                    try {
                        r.setDataSource(this, Uri.parse(item.uri));
                        b = r.getFrameAtTime(1000000,
                                MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                        if (b != null) {
                            b = Bitmap.createScaledBitmap(b, 160, 160, true);
                        }
                    } catch (Throwable ignored) { b = null; }
                    finally {
                        try { r.release(); } catch (Exception ignored) {}
                    }
                }
                if (b != null) {
                    final Bitmap fb = b;
                    ui.post(() -> {
                        if (item.uri.equals(iv.getTag())) {
                            iv.setColorFilter(null);
                            iv.setImageBitmap(fb);
                        }
                    });
                }
            } catch (Throwable ignored) {}
        }).start();
    }
}
