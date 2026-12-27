package app.zenplay.player;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.DateFormat;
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

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;

/**
 * Documents tab (v4.0): PDF / HTML / text files from MediaStore,
 * with search, type filter chips (All/PDF/HTML/Text/Recent), sort,
 * tick multi-select with delete, and a long-press menu (open,
 * rename, open folder, share, select, delete). Delete and rename
 * reuse FileOps, including the Android 11+ consent dialog.
 *
 * Scoped storage can hide other apps' documents from MediaStore,
 * so the header also has an "open a file" picker (SAF, persisted
 * grant); picked files land in Recent and stay openable.
 * No image ever appears here: DocLibrary.typeFor rejects them.
 */
public class DocumentsActivity extends Activity {
    private static final int REQ_PICK = 9301;
    private static final int REQ_PERM = 9302;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private ArrayList<DocLibrary.DocItem> all = new ArrayList<>();
    private final ArrayList<DocLibrary.DocItem> shown = new ArrayList<>();
    private int filter = 0; // 0 all, 1 pdf, 2 html, 3 text, 4 recent
    private String sortMode = "dateDesc";
    private String query = "";
    private boolean loading = false;
    private boolean loadedOnce = false;

    private TextView countView;
    private TextView emptyView;
    private LinearLayout pillRow;
    private ListView list;
    private BaseAdapter adapter;

    // Tick multi-select, same pattern as FolderActivity.
    private boolean selectionMode = false;
    private final HashSet<String> selectedUris = new HashSet<>();
    private LinearLayout selBar;
    private TextView selCount;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.install(this);
        Ui.init(this);
        Ui.applyDirection(this);
        sortMode = getSharedPreferences("documents", MODE_PRIVATE)
                .getString("sortMode", "dateDesc");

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
        TextView title = Ui.text(this, Lang.t("doc_documents"), 20, Ui.TEXT, true);
        title.setMaxLines(1);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setPadding(Ui.dp(this, 8), 0, 0, 0);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.ImageButton openBtn = Ui.iconButton(this,
                R.drawable.ic_add, Lang.t("doc_open_file"));
        openBtn.setOnClickListener(v -> pickFile());
        head.addView(openBtn, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        android.widget.ImageButton sortBtn = Ui.iconButton(this,
                R.drawable.ic_sort, Lang.t("sort"));
        sortBtn.setOnClickListener(v -> showSortDialog());
        LinearLayout.LayoutParams sortLp = new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48));
        sortLp.setMarginStart(Ui.dp(this, 8));
        head.addView(sortBtn, sortLp);
        root.addView(head);

        EditText search = new EditText(this);
        Ui.styleInput(search);
        search.setHint(Lang.t("doc_search_hint"));
        search.setSingleLine(true);
        search.setBackground(Ui.card(this, Ui.SURFACE, 14));
        search.setCompoundDrawablesWithIntrinsicBounds(
                R.drawable.ic_search, 0, 0, 0);
        search.setCompoundDrawablePadding(Ui.dp(this, 10));
        if (search.getCompoundDrawables()[0] != null)
            search.getCompoundDrawables()[0].setTint(Ui.MUTED);
        search.setMinHeight(Ui.dp(this, 52));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                query = s.toString();
                refresh();
            }
        });
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(-1, -2);
        searchLp.topMargin = Ui.dp(this, 10);
        root.addView(search, searchLp);

        HorizontalScrollView pillScroll = new HorizontalScrollView(this);
        pillScroll.setHorizontalScrollBarEnabled(false);
        pillRow = new LinearLayout(this);
        pillRow.setOrientation(LinearLayout.HORIZONTAL);
        pillRow.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 4));
        pillScroll.addView(pillRow);
        root.addView(pillScroll);
        buildPills();

        countView = Ui.text(this, "", 13, Ui.MUTED, false);
        countView.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 6));
        root.addView(countView);

        selBar = buildSelectionBar();
        root.addView(selBar);

        emptyView = Ui.text(this, "", 15, Ui.MUTED, false);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(Ui.dp(this, 12), Ui.dp(this, 36),
                Ui.dp(this, 12), 0);
        emptyView.setLineSpacing(Ui.dp(this, 4), 1f);
        root.addView(emptyView);

        list = new ListView(this);
        list.setDivider(null);
        adapter = new DocAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> onRowClick(pos));
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            onRowLongClick(pos);
            return true;
        });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        if (Build.VERSION.SDK_INT < 33
                && checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                    Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_PERM);
        }
        load();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Ui.init(this);
        // Returning from a viewer: Recent/resume changed, files may
        // have been renamed or deleted elsewhere. Rescan quietly.
        if (loadedOnce) load();
    }

    @Override
    public void onBackPressed() {
        if (selectionMode) { exitSelection(); return; }
        super.onBackPressed();
    }

    // ---------- Loading / filtering ----------

    private void load() {
        if (loading) return;
        loading = true;
        if (!loadedOnce) {
            emptyView.setText(Lang.t("doc_loading"));
            emptyView.setVisibility(View.VISIBLE);
        }
        new Thread(() -> {
            ArrayList<DocLibrary.DocItem> out = DocLibrary.scan(this);
            ui.post(() -> {
                loading = false;
                loadedOnce = true;
                if (isFinishing()) return;
                all = out;
                refresh();
            });
        }).start();
    }

    private void refresh() {
        shown.clear();
        ArrayList<DocLibrary.DocItem> src;
        if (filter == 4) {
            src = DocLibrary.recent(this);
        } else {
            src = new ArrayList<>();
            for (DocLibrary.DocItem d : all) {
                if (filter == 1 && d.type != DocLibrary.Type.PDF) continue;
                if (filter == 2 && d.type != DocLibrary.Type.HTML) continue;
                if (filter == 3 && d.type != DocLibrary.Type.TEXT) continue;
                src.add(d);
            }
        }
        for (DocLibrary.DocItem d : src)
            if (DocLibrary.matchesQuery(d, query)) shown.add(d);
        if (filter != 4)
            Collections.sort(shown, DocLibrary.comparator(sortMode));
        // Recent keeps last-opened order unless searching/sorting
        // was asked for explicitly via the sort dialog.
        countView.setText(shown.size() + " " + Lang.t("doc_count_suffix"));
        if (shown.isEmpty()) {
            String msg;
            if (!query.trim().isEmpty()) msg = Lang.t("doc_no_match");
            else if (filter == 4) msg = Lang.t("doc_no_recent");
            else msg = Lang.t("doc_no_documents") + "\n\n"
                    + Lang.t("doc_no_documents_hint");
            emptyView.setText(msg);
            emptyView.setVisibility(View.VISIBLE);
        } else {
            emptyView.setVisibility(View.GONE);
        }
        adapter.notifyDataSetChanged();
    }

    private void buildPills() {
        pillRow.removeAllViews();
        String[] labels = {Lang.t("all"), Lang.t("doc_pdf"),
                Lang.t("doc_html"), Lang.t("doc_text"), Lang.t("recent")};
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
            pill.setContentDescription(labels[i]);
            pill.setOnClickListener(v -> {
                filter = f;
                buildPills();
                refresh();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMarginEnd(Ui.dp(this, 8));
            pillRow.addView(pill, lp);
        }
    }

    private void showSortDialog() {
        final String[][] modes = {
                {"nameAsc", Lang.t("doc_sort_name_asc")},
                {"nameDesc", Lang.t("doc_sort_name_desc")},
                {"dateDesc", Lang.t("doc_sort_date_desc")},
                {"dateAsc", Lang.t("doc_sort_date_asc")},
                {"sizeDesc", Lang.t("doc_sort_size_desc")},
                {"sizeAsc", Lang.t("doc_sort_size_asc")}};
        String[] labels = new String[modes.length];
        int checked = 0;
        for (int i = 0; i < modes.length; i++) {
            labels[i] = modes[i][1];
            if (modes[i][0].equals(sortMode)) checked = i;
        }
        Ui.dialog(this)
                .setIcon(R.drawable.ic_sort)
                .setTitle(Lang.t("sort"))
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    sortMode = modes[which][0];
                    getSharedPreferences("documents", MODE_PRIVATE).edit()
                            .putString("sortMode", sortMode).apply();
                    if (filter == 4) {
                        Collections.sort(shown, DocLibrary.comparator(sortMode));
                        adapter.notifyDataSetChanged();
                    } else {
                        refresh();
                    }
                })
                .show();
    }

    // ---------- Selection bar ----------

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
        android.widget.ImageButton allBtn = Ui.iconButton(this,
                R.drawable.ic_select, Lang.t("select_all"));
        allBtn.setOnClickListener(v -> {
            for (DocLibrary.DocItem d : shown) selectedUris.add(d.uri);
            updateSelectionBar();
            adapter.notifyDataSetChanged();
        });
        bar.addView(allBtn, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        android.widget.ImageButton del = Ui.iconButton(this,
                R.drawable.ic_delete, Lang.t("delete"));
        del.setColorFilter(Color.parseColor("#E53935"));
        del.setOnClickListener(v -> deleteSelected());
        bar.addView(del, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        bar.setVisibility(View.GONE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(this, 6);
        bar.setLayoutParams(lp);
        return bar;
    }

    private ArrayList<DocLibrary.DocItem> selectedItems() {
        ArrayList<DocLibrary.DocItem> out = new ArrayList<>();
        for (DocLibrary.DocItem d : shown)
            if (selectedUris.contains(d.uri)) out.add(d);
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

    private void toggleSelect(DocLibrary.DocItem d) {
        if (!selectedUris.remove(d.uri)) selectedUris.add(d.uri);
        if (selectedUris.isEmpty()) { exitSelection(); return; }
        updateSelectionBar();
        adapter.notifyDataSetChanged();
    }

    private void deleteSelected() {
        ArrayList<DocLibrary.DocItem> sel = selectedItems();
        if (sel.isEmpty()) return;
        ArrayList<MediaItem> media = new ArrayList<>();
        for (DocLibrary.DocItem d : sel) media.add(d.toMediaItem());
        FileOps.confirmDelete(this, media, (deleted, failed) -> {
            DocLibrary.removeRecent(this, new HashSet<>(deleted));
            exitSelection();
            load();
        });
    }

    // ---------- Row actions ----------

    private void onRowClick(int pos) {
        if (pos < 0 || pos >= shown.size()) return;
        DocLibrary.DocItem d = shown.get(pos);
        if (selectionMode) { toggleSelect(d); return; }
        DocLibrary.open(this, d);
    }

    private void onRowLongClick(int pos) {
        if (pos < 0 || pos >= shown.size()) return;
        final DocLibrary.DocItem d = shown.get(pos);
        if (selectionMode) { toggleSelect(d); return; }
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        labels.add(Lang.t("open"));
        actions.add(() -> DocLibrary.open(this, d));
        labels.add(Lang.t("rename"));
        actions.add(() -> FileOps.showRename(this, d.toMediaItem(),
                (ok, name, path, uri) -> { if (ok) load(); }));
        labels.add(Lang.t("open_folder"));
        actions.add(() -> {
            if (d.path == null || d.path.isEmpty()) {
                Toast.makeText(this, Lang.t("doc_folder_unknown"),
                        Toast.LENGTH_LONG).show();
            } else {
                FileOps.openFolder(this, d.toMediaItem());
            }
        });
        labels.add(Lang.t("doc_share"));
        actions.add(() -> DocLibrary.share(this, d));
        if (filter == 4) {
            labels.add(Lang.t("doc_remove_recent"));
            actions.add(() -> {
                HashSet<String> one = new HashSet<>();
                one.add(d.uri);
                DocLibrary.removeRecent(this, one);
                refresh();
            });
            labels.add(Lang.t("doc_clear_recent"));
            actions.add(() -> {
                DocLibrary.clearRecent(this);
                Toast.makeText(this, Lang.t("doc_recent_cleared"),
                        Toast.LENGTH_SHORT).show();
                refresh();
            });
        }
        labels.add(Lang.t("select"));
        actions.add(() -> {
            selectionMode = true;
            selectedUris.clear();
            selectedUris.add(d.uri);
            updateSelectionBar();
            adapter.notifyDataSetChanged();
        });
        labels.add(Lang.t("delete"));
        actions.add(() -> {
            ArrayList<MediaItem> one = new ArrayList<>();
            one.add(d.toMediaItem());
            FileOps.confirmDelete(this, one, (deleted, failed) -> {
                DocLibrary.removeRecent(this, new HashSet<>(deleted));
                load();
            });
        });
        Ui.dialog(this)
                .setIcon(R.drawable.ic_info)
                .setTitle(d.name)
                .setItems(labels.toArray(new String[0]),
                        (dlg, which) -> actions.get(which).run())
                .show();
    }

    // ---------- SAF picker ----------

    private void pickFile() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                    "application/pdf", "text/html", "text/plain",
                    "text/markdown", "text/csv", "text/xml",
                    "application/json", "application/xml",
                    "application/rtf", "text/*"});
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(i, REQ_PICK);
        } catch (Throwable t) {
            Toast.makeText(this, Lang.t("doc_open_failed"),
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (FileOps.handleResult(this, requestCode, resultCode)) return;
        if (requestCode == REQ_PICK && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            final Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Throwable ignored) {}
            new Thread(() -> {
                DocLibrary.DocItem d = DocLibrary.describe(this, uri, "");
                ui.post(() -> {
                    if (isFinishing()) return;
                    if (d == null) {
                        Toast.makeText(this, Lang.t("doc_unsupported"),
                                Toast.LENGTH_LONG).show();
                    } else {
                        DocLibrary.open(this, d);
                    }
                });
            }).start();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_PERM) load();
    }

    // ---------- Adapter ----------

    private class DocAdapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int pos) { return shown.get(pos); }
        @Override public long getItemId(int pos) { return pos; }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            LinearLayout row;
            TextView badgeText, title, sub;
            ImageView tick;
            if (convert instanceof LinearLayout) {
                row = (LinearLayout) convert;
                FrameLayout wrap = (FrameLayout) row.getChildAt(0);
                badgeText = (TextView) wrap.getChildAt(0);
                tick = (ImageView) wrap.getChildAt(1);
                LinearLayout texts = (LinearLayout) row.getChildAt(1);
                title = (TextView) texts.getChildAt(0);
                sub = (TextView) texts.getChildAt(1);
            } else {
                row = new LinearLayout(DocumentsActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Ui.dp(DocumentsActivity.this, 12),
                        Ui.dp(DocumentsActivity.this, 10),
                        Ui.dp(DocumentsActivity.this, 12),
                        Ui.dp(DocumentsActivity.this, 10));
                LinearLayout.LayoutParams rlp =
                        new LinearLayout.LayoutParams(-1, -2);
                rlp.bottomMargin = Ui.dp(DocumentsActivity.this, 8);
                row.setLayoutParams(rlp);
                // Type badge: short label in a tinted rounded box.
                badgeText = Ui.text(DocumentsActivity.this, "", 12,
                        Ui.ON_ACCENT, true);
                badgeText.setGravity(Gravity.CENTER);
                FrameLayout wrap = new FrameLayout(DocumentsActivity.this);
                wrap.addView(badgeText, new FrameLayout.LayoutParams(-1, -1));
                tick = Ui.selectionBadge(DocumentsActivity.this);
                FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                        Ui.dp(DocumentsActivity.this, 24),
                        Ui.dp(DocumentsActivity.this, 24),
                        Gravity.TOP | Gravity.END);
                blp.topMargin = Ui.dp(DocumentsActivity.this, 3);
                blp.setMarginEnd(Ui.dp(DocumentsActivity.this, 3));
                wrap.addView(tick, blp);
                row.addView(wrap, new LinearLayout.LayoutParams(
                        Ui.dp(DocumentsActivity.this, 56),
                        Ui.dp(DocumentsActivity.this, 56)));
                LinearLayout texts = new LinearLayout(DocumentsActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.setPadding(Ui.dp(DocumentsActivity.this, 12), 0, 0, 0);
                title = Ui.text(DocumentsActivity.this, "", 16, Ui.TEXT, true);
                title.setMaxLines(1);
                title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                sub = Ui.text(DocumentsActivity.this, "", 13, Ui.MUTED, false);
                sub.setMaxLines(1);
                sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
                texts.addView(title);
                texts.addView(sub);
                row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
            }
            if (pos >= shown.size()) return row;
            DocLibrary.DocItem d = shown.get(pos);
            boolean selected = selectionMode && selectedUris.contains(d.uri);
            Ui.updateSelectionBadge(tick, selectionMode, selected);
            row.setBackground(Ui.card(DocumentsActivity.this,
                    selected ? Ui.tint(Ui.ACCENT, 40) : Ui.SURFACE, 14));
            badgeText.setText(badgeLabel(d));
            badgeText.setTextColor(Ui.ON_ACCENT);
            badgeText.setBackground(Ui.rounded(badgeColor(d), 12,
                    DocumentsActivity.this));
            title.setText(d.name);
            StringBuilder s = new StringBuilder();
            if (!d.ext.isEmpty())
                s.append(d.ext.toUpperCase(java.util.Locale.US));
            if (d.size > 0) {
                if (s.length() > 0) s.append("  •  ");
                s.append(Ui.fmtSize(d.size));
            }
            long when = filter == 4 && d.lastOpened > 0
                    ? d.lastOpened : d.modified;
            if (when > 0) {
                if (s.length() > 0) s.append("  •  ");
                s.append(DateFormat.getDateFormat(DocumentsActivity.this)
                        .format(new Date(when)));
            }
            String folder = d.folderName();
            if (!folder.isEmpty()) {
                if (s.length() > 0) s.append("  •  ");
                s.append(folder);
            }
            sub.setText(s.toString());
            row.setContentDescription(d.name);
            return row;
        }
    }

    private String badgeLabel(DocLibrary.DocItem d) {
        switch (d.type) {
            case PDF: return "PDF";
            case HTML: return "HTML";
            default:
                String e = d.ext.isEmpty() ? "TXT"
                        : d.ext.toUpperCase(java.util.Locale.US);
                return e.length() > 4 ? e.substring(0, 4) : e;
        }
    }

    private int badgeColor(DocLibrary.DocItem d) {
        switch (d.type) {
            case PDF: return Color.parseColor("#D32F2F");
            case HTML: return Color.parseColor("#E65100");
            default: return Ui.ACCENT;
        }
    }
}
