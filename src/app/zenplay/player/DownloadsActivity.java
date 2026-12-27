package app.zenplay.player;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Downloads screen (v2.7): active/queued/failed downloads from
 * DownloadService (live progress, cancel, retry) plus the persisted
 * completed history from Store (tap to play, delete with confirm).
 */
public class DownloadsActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Store store;
    private ListView list;
    private TextView emptyView;
    private BaseAdapter adapter;
    private final ArrayList<Object> rows = new ArrayList<>(); // Task | DownloadRecord
    // Multi-select (v3.6): tick badges on completed downloads.
    private boolean selectionMode = false;
    private final java.util.HashSet<String> selectedUris = new java.util.HashSet<>();
    private LinearLayout selBar;
    private TextView selCount;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            refresh();
            ui.postDelayed(this, 600);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.install(this);
        Ui.init(this);
        Ui.applyDirection(this);
        store = new Store(this);
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.removeCallbacks(ticker);
        ui.post(ticker);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(ticker);
        super.onPause();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 10));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageButton back = Ui.iconButton(this, R.drawable.ic_back, Lang.t("back"));
        back.setOnClickListener(v -> finish());
        top.addView(back);
        TextView title = Ui.text(this, Lang.t("downloads"), 20, Ui.TEXT, true);
        title.setPadding(Ui.dp(this, 12), 0, 0, 0);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(top);

        emptyView = Ui.text(this, Lang.t("no_downloads"), 14, Ui.MUTED, false);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(Ui.dp(this, 16), Ui.dp(this, 40), Ui.dp(this, 16), 0);
        root.addView(emptyView);

        selBar = buildSelectionBar();
        root.addView(selBar);

        list = new ListView(this);
        list.setDivider(null);
        adapter = new BaseAdapter() {
            @Override public int getCount() { return rows.size(); }
            @Override public Object getItem(int pos) { return rows.get(pos); }
            @Override public long getItemId(int pos) { return pos; }

            @Override
            public View getView(int pos, View convert, ViewGroup parent) {
                return rowView(rows.get(pos));
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, pos, id) -> {
            Object row = rows.get(pos);
            if (selectionMode && row instanceof Store.DownloadRecord) {
                toggleSelect((Store.DownloadRecord) row);
                return;
            }
            if (row instanceof Store.DownloadRecord) {
                playRecord((Store.DownloadRecord) row);
            }
        });
        list.setOnItemLongClickListener((parent, view, pos, id) -> {
            Object row = rows.get(pos);
            if (row instanceof Store.DownloadRecord) {
                Store.DownloadRecord r = (Store.DownloadRecord) row;
                if (!selectionMode) {
                    selectionMode = true;
                    selectedUris.clear();
                    selectedUris.add(r.uri);
                    updateSelectionBar();
                    adapter.notifyDataSetChanged();
                } else {
                    toggleSelect(r);
                }
            } else {
                showRowMenu(row);
            }
            return true;
        });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        refresh();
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
                if (r instanceof Store.DownloadRecord)
                    selectedUris.add(((Store.DownloadRecord) r).uri);
            updateSelectionBar();
            adapter.notifyDataSetChanged();
        });
        bar.addView(all, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        android.widget.ImageButton del = Ui.iconButton(this,
                R.drawable.ic_delete, Lang.t("delete"));
        del.setColorFilter(android.graphics.Color.parseColor("#E53935"));
        del.setOnClickListener(v -> confirmDeleteSelected());
        bar.addView(del, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        bar.setVisibility(View.GONE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(this, 6);
        bar.setLayoutParams(lp);
        return bar;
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

    private void toggleSelect(Store.DownloadRecord r) {
        if (!selectedUris.remove(r.uri)) selectedUris.add(r.uri);
        if (selectedUris.isEmpty()) { exitSelection(); return; }
        updateSelectionBar();
        adapter.notifyDataSetChanged();
    }

    private void confirmDeleteSelected() {
        ArrayList<Store.DownloadRecord> sel = new ArrayList<>();
        for (Object r : rows)
            if (r instanceof Store.DownloadRecord
                    && selectedUris.contains(((Store.DownloadRecord) r).uri))
                sel.add((Store.DownloadRecord) r);
        if (sel.isEmpty()) return;
        Ui.dialog(this)
                .setTitle(Lang.t("delete_files_title"))
                .setMessage(sel.size() + " " + Lang.t("selected_files") + "\n"
                        + Lang.t("will_be_deleted"))
                .setPositiveButton(Lang.t("delete"), (d, w) -> {
                    for (Store.DownloadRecord r : sel) deleteRecord(r);
                    exitSelection();
                    refresh();
                })
                .setNegativeButton(Lang.t("cancel"), null)
                .show();
    }

    @Override
    public void onBackPressed() {
        if (selectionMode) { exitSelection(); return; }
        super.onBackPressed();
    }

    private void refresh() {
        rows.clear();
        List<DownloadService.Task> tasks = DownloadService.tasks();
        // Active/queued/failed first, newest first; done tasks are
        // already in the persisted history below.
        for (int i = tasks.size() - 1; i >= 0; i--) {
            DownloadService.Task t = tasks.get(i);
            if (t.status == DownloadService.ACTIVE
                    || t.status == DownloadService.QUEUED
                    || t.status == DownloadService.FAILED) {
                rows.add(t);
            }
        }
        rows.addAll(store.downloads());
        emptyView.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
        list.setVisibility(rows.isEmpty() ? View.GONE : View.VISIBLE);
        adapter.notifyDataSetChanged();
    }

    private View rowView(Object row) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.card(this, Ui.SURFACE, 14));
        box.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.bottomMargin = Ui.dp(this, 8);
        box.setLayoutParams(blp);

        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);

        String name;
        String sub;
        if (row instanceof DownloadService.Task) {
            DownloadService.Task t = (DownloadService.Task) row;
            name = t.fileName;
            if (t.status == DownloadService.FAILED) {
                sub = Lang.t("download_failed") + "  " + t.error;
            } else if (t.status == DownloadService.QUEUED) {
                sub = Lang.t("download_waiting");
            } else {
                StringBuilder sb = new StringBuilder(Lang.t("downloading"));
                int pct = t.percent();
                if (pct >= 0) sb.append("  ").append(pct).append('%');
                sb.append("  ").append(Ui.fmtSize(Math.max(1, t.done)));
                if (t.total > 0) sb.append(" / ").append(Ui.fmtSize(t.total));
                if (t.speedBps > 0) {
                    sb.append("  ").append(Ui.fmtSize(t.speedBps)).append("/s");
                }
                sub = sb.toString();
            }
        } else {
            Store.DownloadRecord r = (Store.DownloadRecord) row;
            name = r.name;
            String date = new SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US)
                    .format(new Date(r.date));
            sub = Ui.fmtSize(Math.max(1, r.size)) + "  " + date
                    + "  " + Lang.t("tap_to_play");
        }

        if (row instanceof Store.DownloadRecord) {
            Store.DownloadRecord r = (Store.DownloadRecord) row;
            boolean selected = selectionMode && selectedUris.contains(r.uri);
            if (selected) box.setBackground(Ui.card(this, Ui.tint(Ui.ACCENT, 44), 14));
            android.widget.ImageView badge = Ui.selectionBadge(this);
            Ui.updateSelectionBadge(badge, selectionMode, selected);
            badge.animate().cancel();
            badge.setScaleX(1f);
            badge.setScaleY(1f);
            LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                    Ui.dp(this, 26), Ui.dp(this, 26));
            badgeLp.setMarginEnd(Ui.dp(this, 10));
            line.addView(badge, badgeLp);
        }
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = Ui.text(this, name, 15, Ui.TEXT, true);
        title.setMaxLines(2);
        TextView subView = Ui.text(this, sub, 12, Ui.MUTED, false);
        subView.setMaxLines(2);
        subView.setPadding(0, Ui.dp(this, 2), 0, 0);
        texts.addView(title);
        texts.addView(subView);
        line.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));

        if (row instanceof DownloadService.Task) {
            DownloadService.Task t = (DownloadService.Task) row;
            if (t.status == DownloadService.FAILED) {
                ImageButton retry = Ui.iconButton(
                        this, R.drawable.ic_refresh, Lang.t("retry"));
                retry.setOnClickListener(v -> {
                    DownloadService.retry(this, t.id);
                    refresh();
                });
                line.addView(retry);
            } else {
                ImageButton cancel = Ui.iconButton(
                        this, R.drawable.ic_delete, Lang.t("cancel"));
                cancel.setOnClickListener(v -> {
                    DownloadService.cancel(this, t.id);
                    refresh();
                });
                line.addView(cancel);
            }
        } else {
            Store.DownloadRecord r = (Store.DownloadRecord) row;
            ImageButton play = Ui.iconButton(this, R.drawable.ic_play, Lang.t("play"));
            play.setOnClickListener(v -> playRecord(r));
            line.addView(play);
            ImageButton del = Ui.iconButton(this, R.drawable.ic_delete, Lang.t("delete"));
            del.setOnClickListener(v -> confirmDelete(r));
            line.addView(del);
        }
        box.addView(line);

        if (row instanceof DownloadService.Task) {
            DownloadService.Task t = (DownloadService.Task) row;
            if (t.status == DownloadService.ACTIVE
                    || t.status == DownloadService.QUEUED) {
                ProgressBar bar = new ProgressBar(
                        this, null, android.R.attr.progressBarStyleHorizontal);
                int pct = t.percent();
                if (pct >= 0) {
                    bar.setIndeterminate(false);
                    bar.setMax(100);
                    bar.setProgress(pct);
                } else {
                    bar.setIndeterminate(true);
                }
                LinearLayout.LayoutParams plp =
                        new LinearLayout.LayoutParams(-1, Ui.dp(this, 6));
                plp.topMargin = Ui.dp(this, 8);
                plp.rightMargin = Ui.dp(this, 4);
                box.addView(bar, plp);
            }
        }
        return box;
    }

    private void showRowMenu(Object row) {
        ArrayList<Ui.PanelItem> items = new ArrayList<>();
        String title;
        if (row instanceof DownloadService.Task) {
            DownloadService.Task t = (DownloadService.Task) row;
            title = t.fileName;
            if (t.status == DownloadService.FAILED) {
                items.add(new Ui.PanelItem(R.drawable.ic_refresh, Lang.t("retry"),
                        () -> { DownloadService.retry(this, t.id); refresh(); }));
            } else {
                items.add(new Ui.PanelItem(R.drawable.ic_delete, Lang.t("cancel"),
                        () -> { DownloadService.cancel(this, t.id); refresh(); }));
            }
        } else {
            Store.DownloadRecord r = (Store.DownloadRecord) row;
            title = r.name;
            items.add(new Ui.PanelItem(R.drawable.ic_play, Lang.t("play"),
                    () -> playRecord(r)));
            items.add(new Ui.PanelItem(R.drawable.ic_rename, Lang.t("rename"),
                    () -> {
                        MediaItem m = new MediaItem(r.uri, r.name, "", 0,
                                r.size, 0, r.isVideo);
                        m.displayName = r.name;
                        m.path = r.path == null ? "" : r.path;
                        FileOps.showRename(this, m,
                                (ok, name, path, uri) -> refresh());
                    }));
            items.add(new Ui.PanelItem(R.drawable.ic_folder, Lang.t("open_folder"),
                    () -> {
                        MediaItem m = new MediaItem(r.uri, r.name, "", 0,
                                r.size, 0, r.isVideo);
                        m.displayName = r.name;
                        m.path = r.path == null ? "" : r.path;
                        m.folder = "VM Player";
                        FileOps.openFolder(this, m);
                    }));
            items.add(new Ui.PanelItem(R.drawable.ic_select, Lang.t("select"),
                    () -> {
                        selectionMode = true;
                        selectedUris.clear();
                        selectedUris.add(r.uri);
                        updateSelectionBar();
                        adapter.notifyDataSetChanged();
                    }));
            items.add(new Ui.PanelItem(R.drawable.ic_delete, Lang.t("delete"),
                    () -> confirmDelete(r)));
        }
        Ui.showSidePanel(this, title, items);
    }

    private void playRecord(Store.DownloadRecord r) {
        boolean exists;
        if (r.uri.startsWith("content://")) {
            exists = true; // MediaStore entry; player reports if gone
        } else {
            exists = new File(r.uri).exists();
        }
        if (!exists) {
            Toast.makeText(this, Lang.t("download_file_missing"),
                    Toast.LENGTH_LONG).show();
            return;
        }
        ArrayList<MediaItem> queue = new ArrayList<>();
        queue.add(new MediaItem(r.uri, r.name, "", 0, r.size, 0, r.isVideo));
        QueueHolder.videoQueue = queue;
        QueueHolder.videoIndex = 0;
        startActivity(new Intent(this, PlayerActivity.class));
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (FileOps.handleResult(this, requestCode, resultCode)) refresh();
    }

    private void confirmDelete(Store.DownloadRecord r) {
        Ui.dialog(this)
                .setTitle(Lang.t("delete_download_title"))
                .setMessage(r.name + "\n" + Lang.t("delete_download_msg"))
                .setPositiveButton(Lang.t("delete"), (d, w) -> deleteRecord(r))
                .setNegativeButton(Lang.t("cancel"), null)
                .show();
    }

    private void deleteRecord(Store.DownloadRecord r) {
        boolean ok = false;
        try {
            if (r.uri.startsWith("content://")) {
                ok = getContentResolver().delete(Uri.parse(r.uri), null, null) > 0;
            } else {
                File f = new File(r.uri);
                ok = !f.exists() || f.delete();
            }
        } catch (Exception ignored) {}
        if (ok) {
            store.removeDownload(r.uri);
            Toast.makeText(this, Lang.t("download_deleted"),
                    Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, Lang.t("download_delete_failed"),
                    Toast.LENGTH_LONG).show();
        }
        refresh();
    }
}
