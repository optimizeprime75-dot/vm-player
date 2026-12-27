package app.zenplay.player;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.app.RecoverableSecurityException;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.media.MediaMetadataRetriever;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int REQ_MEDIA = 10;
    private static final int REQ_NOTIF = 11;
    private static final int REQ_EDIT = 12;
    private static final int REQ_TAG_WRITE = 13;
    private static boolean unlocked = false;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService thumbPool = Executors.newFixedThreadPool(4);
    // Byte-bounded thumbnail cache (~16 MB) instead of clear-all (v2.1).
    private final android.util.LruCache<String, Bitmap> thumbCache =
            new android.util.LruCache<String, Bitmap>(16 * 1024 * 1024) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value.getByteCount();
                }
            };
    private Store store;
    private String builtSignature = "";
    private boolean uiBuilt = false;

    private ArrayList<MediaItem> allVideos = new ArrayList<>();
    private ArrayList<MediaItem> allMusic = new ArrayList<>();
    private ArrayList<MediaItem> display = new ArrayList<>();
    private ArrayList<Group> groups = new ArrayList<>();
    private ArrayList<Genre> genres = new ArrayList<>();
    private boolean groupMode = false;
    private int tab = 0;
    private String videoSection = "all";
    private String musicSection = "all";
    private String selectedGroup = null;      // folder/album/artist/genre name
    private String selectedPlaylistId = null;
    private String sortMode = "recent";
    private boolean gridVideo = false;

    private LinearLayout videoPage, musicPage, onlinePage, permPage;
    private LinearLayout navVideo, navMusic, navOnline, navDocs;
    private android.widget.ImageView navVideoIcon, navMusicIcon, navOnlineIcon, navDocsIcon;
    private TextView navVideoLabel, navMusicLabel, navOnlineLabel, navDocsLabel;
    private ListView videoList, musicList, historyList;
    private GridView videoGrid;
    private TextView videoCount, musicCount, videoEmpty, musicEmpty;
    private EditText videoSearch, musicSearch, urlInput;
    private LinearLayout nowBar;
    private TextView nowTitle;
    private android.widget.ImageButton nowToggle;
    private ArrayList<String> history = new ArrayList<>();
    // v3.5 multi-select
    private boolean selectionMode = false;
    private final java.util.HashSet<String> selectedUris = new java.util.HashSet<>();
    private LinearLayout videoSelBar, musicSelBar;
    private TextView videoSelCount, musicSelCount;
    private LinearLayout savedBox;
    private MediaItem pendingEditItem;
    private String pendingEditTitle, pendingEditArtist;
    private MediaItem pendingTagItem;
    private File pendingTagTemp;
    private HashMap<String, String> pendingTagValues;
    private int pendingArtAction = TagEditor.ART_KEEP;
    private byte[] pendingArtJpeg;
    private int pendingArtWidth;
    private int pendingArtHeight;
    private File pendingTagBackup;
    private boolean tagBackupMade;
    private AlbumArtEditor artEditor;

    /** Shared album-art editor; refreshes list thumbnails on change. */
    private AlbumArtEditor artEditor() {
        if (artEditor == null) {
            artEditor = new AlbumArtEditor(this, (item, jpeg, removed) -> {
                // Evict cached thumbs for this song and every song
                // sharing its album art, then reload the library so
                // lists show the picture MediaStore re-extracted.
                thumbCache.remove(item.uri);
                for (MediaItem m : allMusic) {
                    if (m.albumId > 0 && m.albumId == item.albumId) {
                        thumbCache.remove(m.uri);
                    }
                }
                loadLibraries();
            });
        }
        return artEditor;
    }

    private static class Group {
        String key, name;
        int count;
        MediaItem thumb;
        long genreId = -1;
    }

    private static class Genre {
        long id;
        String name;
    }

    private final Runnable nowTicker = new Runnable() {
        @Override public void run() {
            updateNowBar();
            ui.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.install(this);
        Ui.init(this);
        Ui.applyDirection(this);
        store = new Store(this);
        if (store.hasPin() && !unlocked) {
            showLockScreen();
            return;
        }
        startMain();
    }

    private void showLockScreen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Ui.BG);
        root.setPadding(Ui.dp(this, 32), Ui.dp(this, 32), Ui.dp(this, 32), Ui.dp(this, 32));
        android.widget.ImageView lockLogo = Ui.logoView(this, 96);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                Ui.dp(this, 96), Ui.dp(this, 96));
        llp.gravity = Gravity.CENTER_HORIZONTAL;
        llp.bottomMargin = Ui.dp(this, 16);
        root.addView(lockLogo, llp);
        TextView t = Ui.text(this, "VM Player", 28, Ui.TEXT, true);
        t.setGravity(Gravity.CENTER);
        root.addView(t);
        TextView msg = Ui.text(this, Lang.tr("App lock চালু আছে। PIN দিন।"), 16, Ui.TEXT, false);
        msg.setGravity(Gravity.CENTER);
        msg.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 18));
        root.addView(msg);
        final EditText pin = new EditText(this);
        Ui.styleInput(pin);
        pin.setHint("PIN");
        pin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pin.setGravity(Gravity.CENTER);
        pin.setTextColor(Ui.TEXT);
        pin.setHintTextColor(Ui.MUTED);
        pin.setBackground(Ui.rounded(Ui.SURFACE, 24, this));
        pin.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));
        root.addView(pin, new LinearLayout.LayoutParams(-1, -2));
        Button open = Ui.button(this, Lang.tr("খুলুন"), true);
        open.setOnClickListener(v -> {
            if (store.checkPin(pin.getText().toString().trim())) {
                unlocked = true;
                startMain();
            } else {
                pin.setText("");
                Toast.makeText(this, Lang.tr("ভুল PIN — আবার চেষ্টা করুন"), Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(this, 16);
        root.addView(open, lp);
        setContentView(root);
    }

    private void startMain() {
        SharedPreferences p = getSharedPreferences("settings", MODE_PRIVATE);
        sortMode = p.getString("sortMode", "recent");
        gridVideo = p.getBoolean("gridVideo", false);
        buildUi();
        uiBuilt = true;
        builtSignature = Ui.themeSignature(this);
        loadHistory();
        if (hasMediaPermission()) {
            permPage.setVisibility(View.GONE);
            loadLibraries();
        } else {
            permPage.setVisibility(View.VISIBLE);
            requestMediaPermission();
        }
        String defTab = p.getString("defaultTab", "video");
        int startTab = 0;
        if ("music".equals(defTab)) startTab = 1;
        else if ("online".equals(defTab)) startTab = 2;
        else if ("last".equals(defTab)) startTab = p.getInt("lastTab", 0);
        if (startTab < 0 || startTab > 2) startTab = 0;
        selectTab(startTab);
        // Silent update check, at most once a day (v3.1).
        UpdateManager.maybeAutoCheck(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!uiBuilt) return;
        if (!Ui.themeSignature(this).equals(builtSignature)) {
            recreate();
            return;
        }
        refreshDisplay();
        ui.post(nowTicker);
        // v3.6.2: pre-warm libVLC while browsing so opening an
        // HEVC/Power video (or switching engines) starts fast.
        String eng = getSharedPreferences("settings", MODE_PRIVATE)
                .getString("engine", "auto");
        if ("auto".equals(eng) || "power".equals(eng)) {
            ui.postDelayed(() -> VlcPrewarm.warm(this), 1200);
        }
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(nowTicker);
        super.onPause();
    }

    // ---------- UI ----------
    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 8));
        android.widget.ImageView headerLogo = Ui.logoView(this, 44);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                Ui.dp(this, 44), Ui.dp(this, 44));
        hlp.rightMargin = Ui.dp(this, 12);
        header.addView(headerLogo, hlp);
        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        TextView logo = Ui.text(this, "VM Player", 24, Ui.TEXT, true);
        titleBox.addView(logo);
        TextView tagline = Ui.text(this, Lang.isEn()
                ? "Video \u00b7 Music \u00b7 Online" : "ভিডিও \u00b7 গান \u00b7 অনলাইন",
                12, Ui.MUTED, false);
        titleBox.addView(tagline);
        header.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.ImageButton settings =
                Ui.iconButton(this, R.drawable.ic_settings, Lang.t("settings"));
        settings.setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));
        header.addView(settings);
        root.addView(header);

        FrameLayout content = new FrameLayout(this);
        videoPage = buildMediaPage(true);
        musicPage = buildMediaPage(false);
        onlinePage = buildOnlinePage();
        permPage = buildPermPage();
        content.addView(videoPage);
        content.addView(musicPage);
        content.addView(onlinePage);
        content.addView(permPage);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));

        nowBar = new LinearLayout(this);
        nowBar.setOrientation(LinearLayout.HORIZONTAL);
        nowBar.setGravity(Gravity.CENTER_VERTICAL);
        nowBar.setBackgroundColor(Ui.SURFACE2);
        nowBar.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8));
        nowTitle = Ui.text(this, "", 15, Ui.TEXT, true);
        nowTitle.setSingleLine(true);
        nowBar.addView(nowTitle, new LinearLayout.LayoutParams(0, -2, 1));
        nowToggle = Ui.iconButton(this, R.drawable.ic_pause, Lang.t("pause"));
        nowToggle.setOnClickListener(v -> {
            PlaybackService s = PlaybackService.get();
            if (s != null) s.toggle();
            ui.postDelayed(this::updateNowBar, 150);
        });
        nowBar.addView(nowToggle);
        nowBar.setVisibility(View.GONE);
        nowBar.setOnClickListener(v -> startActivity(new Intent(this, MusicActivity.class)));
        root.addView(nowBar);

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(Ui.SURFACE);
        nav.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 8));
        navVideo = navButton(R.drawable.ic_video, Lang.t("video"), 0);
        navMusic = navButton(R.drawable.ic_music, Lang.t("music"), 1);
        navOnline = navButton(R.drawable.ic_online, Lang.t("online"), 2);
        navDocs = navButton(R.drawable.ic_documents, Lang.t("documents"), 3);
        navVideoIcon = (android.widget.ImageView) navVideo.getChildAt(0);
        navVideoLabel = (TextView) navVideo.getChildAt(1);
        navMusicIcon = (android.widget.ImageView) navMusic.getChildAt(0);
        navMusicLabel = (TextView) navMusic.getChildAt(1);
        navOnlineIcon = (android.widget.ImageView) navOnline.getChildAt(0);
        navOnlineLabel = (TextView) navOnline.getChildAt(1);
        navDocsIcon = (android.widget.ImageView) navDocs.getChildAt(0);
        navDocsLabel = (TextView) navDocs.getChildAt(1);
        nav.addView(navVideo, new LinearLayout.LayoutParams(0, -2, 1));
        nav.addView(navMusic, new LinearLayout.LayoutParams(0, -2, 1));
        nav.addView(navOnline, new LinearLayout.LayoutParams(0, -2, 1));
        nav.addView(navDocs, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(nav);

        setContentView(root);
    }

    private LinearLayout navButton(int iconRes, String label, int index) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        b.setMinimumHeight(Ui.dp(this, 56));
        b.setContentDescription(label);
        android.widget.ImageView icon = new android.widget.ImageView(this);
        icon.setImageResource(iconRes);
        b.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24)));
        TextView t = Ui.text(this, label, 12, Ui.MUTED, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(this, 2), 0, 0);
        b.addView(t);
        b.setOnClickListener(v -> selectTab(index));
        Ui.attachTooltip(b);
        return b;
    }

    private void selectTab(int index) {
        if (index == 3) {
            // v4.0 Documents tab: its own screen (PDF/HTML/text),
            // back returns here with the previous tab untouched.
            startActivity(new Intent(this, DocumentsActivity.class));
            return;
        }
        tab = index;
        getSharedPreferences("settings", MODE_PRIVATE).edit()
                .putInt("lastTab", index).apply();
        videoPage.setVisibility(index == 0 ? View.VISIBLE : View.GONE);
        musicPage.setVisibility(index == 1 ? View.VISIBLE : View.GONE);
        onlinePage.setVisibility(index == 2 ? View.VISIBLE : View.GONE);
        if (permPage != null) {
            permPage.setVisibility(!hasMediaPermission() && index != 2
                    ? View.VISIBLE : View.GONE);
        }
        styleNav(navVideo, navVideoIcon, navVideoLabel, index == 0);
        styleNav(navMusic, navMusicIcon, navMusicLabel, index == 1);
        styleNav(navOnline, navOnlineIcon, navOnlineLabel, index == 2);
        styleNav(navDocs, navDocsIcon, navDocsLabel, false);
        if (index != 2) refreshDisplay();
        updateSelectionBar();
    }

    private void styleNav(LinearLayout b, android.widget.ImageView icon,
                          TextView label, boolean active) {
        if (b == null) return;
        b.setBackground(active ? Ui.rounded(Ui.SURFACE2, 16, this) : null);
        if (icon != null) icon.setColorFilter(active ? Ui.ACCENT : Ui.MUTED);
        if (label != null) label.setTextColor(active ? Ui.ACCENT : Ui.MUTED);
    }

    private EditText searchBox(String hint) {
        EditText e = new EditText(this);
        Ui.styleInput(e);
        e.setHint(hint);
        e.setHintTextColor(Ui.MUTED);
        e.setTextColor(Ui.TEXT);
        e.setSingleLine(true);
        e.setBackground(Ui.card(this, Ui.SURFACE, 14));
        e.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0);
        e.setCompoundDrawablePadding(Ui.dp(this, 10));
        if (e.getCompoundDrawables()[0] != null) {
            e.getCompoundDrawables()[0].setTint(Ui.MUTED);
        }
        e.setMinHeight(Ui.dp(this, 52));
        e.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 10));
        return e;
    }

    private LinearLayout page() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
        return p;
    }

    // v2.3: the chips row under search was removed at the user's
    // request. Sections (favorites/continue/recent/folders/playlists...)
    // live in this overflow menu + folder/playlist icon buttons in the
    // count row, so no feature or user data is lost.
    private void setSection(boolean video, String sec) {
        if (video) videoSection = sec; else musicSection = sec;
        selectedGroup = null;
        selectedPlaylistId = null;
        refreshDisplay();
    }

    private void showSectionMenu(boolean video) {
        ArrayList<String[]> defs = new ArrayList<>();
        defs.add(new String[]{"all", Lang.t("all")});
        defs.add(new String[]{"fav", Lang.t("favorites")});
        if (video) defs.add(new String[]{"continue", Lang.t("continue")});
        defs.add(new String[]{"recent", Lang.t("recent")});
        defs.add(new String[]{"added", Lang.t("recently_added")});
        defs.add(new String[]{"most", Lang.t("most_played")});
        if (!video) {
            defs.add(new String[]{"albums", Lang.t("albums")});
            defs.add(new String[]{"artists", Lang.t("artists")});
            defs.add(new String[]{"genres", Lang.t("genres")});
        }
        defs.add(new String[]{"folders", Lang.t("folders")});
        defs.add(new String[]{"__browse", Lang.t("browse")});
        defs.add(new String[]{"playlists", Lang.t("playlists")});
        defs.add(new String[]{"__create", Lang.t("create_playlist")});
        String current = video ? videoSection : musicSection;
        String[] labels = new String[defs.size()];
        int checked = 0;
        for (int i = 0; i < defs.size(); i++) {
            labels[i] = defs.get(i)[1];
            if (defs.get(i)[0].equals(current)) checked = i;
        }
        Ui.dialog(this)
                .setTitle(video ? Lang.t("video") : Lang.t("music"))
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    String sec = defs.get(which)[0];
                    d.dismiss();
                    if ("__browse".equals(sec)) {
                        startActivity(new Intent(MainActivity.this,
                                FolderActivity.class));
                    } else if ("__create".equals(sec)) {
                        setSection(video, "playlists");
                        createPlaylistDialog(null);
                    } else {
                        setSection(video, sec);
                    }
                })
                .show();
    }

    private void addRowIcon(LinearLayout row, android.widget.ImageButton b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48));
        lp.leftMargin = Ui.dp(this, 6);
        row.addView(b, lp);
    }

    private LinearLayout buildMediaPage(boolean video) {
        LinearLayout p = page();
        EditText search = searchBox(video ? Lang.t("search_video") : Lang.t("search_music"));
        search.addTextChangedListener(simpleWatcher(this::refreshDisplay));
        if (video) videoSearch = search; else musicSearch = search;
        p.addView(search);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 4));
        TextView count = Ui.text(this, "", 14, Ui.MUTED, false);
        if (video) videoCount = count; else musicCount = count;
        row.addView(count, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.ImageButton folderBtn = Ui.iconButton(this,
                R.drawable.ic_folder, Lang.t("folders"));
        folderBtn.setOnClickListener(v -> setSection(video, "folders"));
        addRowIcon(row, folderBtn);
        android.widget.ImageButton playlistBtn = Ui.iconButton(this,
                R.drawable.ic_playlist, Lang.t("playlists"));
        playlistBtn.setOnClickListener(v -> setSection(video, "playlists"));
        addRowIcon(row, playlistBtn);
        if (video) {
            android.widget.ImageButton gridBtn = Ui.iconButton(this,
                    gridVideo ? R.drawable.ic_list : R.drawable.ic_grid,
                    gridVideo ? Lang.t("list") : Lang.t("grid"));
            gridBtn.setOnClickListener(v -> {
                gridVideo = !gridVideo;
                getSharedPreferences("settings", MODE_PRIVATE).edit()
                        .putBoolean("gridVideo", gridVideo).apply();
                gridBtn.setImageResource(gridVideo ? R.drawable.ic_list : R.drawable.ic_grid);
                gridBtn.setContentDescription(gridVideo ? Lang.t("list") : Lang.t("grid"));
                refreshDisplay();
            });
            addRowIcon(row, gridBtn);
        }
        android.widget.ImageButton sortBtn = Ui.iconButton(this,
                R.drawable.ic_sort, Lang.t("sort"));
        sortBtn.setOnClickListener(v -> showSortDialog());
        addRowIcon(row, sortBtn);
        android.widget.ImageButton moreBtn = Ui.iconButton(this,
                R.drawable.ic_more, Lang.t("more"));
        moreBtn.setOnClickListener(v -> showSectionMenu(video));
        addRowIcon(row, moreBtn);
        p.addView(row);
        p.addView(buildSelectionBar(video));

        TextView empty = Ui.text(this, video ? Lang.t("no_video") : Lang.t("no_music"),
                15, Ui.MUTED, false);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(0, Ui.dp(this, 30), 0, 0);
        if (video) videoEmpty = empty; else musicEmpty = empty;
        p.addView(empty);

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setAdapter(new MediaAdapter());
        list.setOnItemClickListener((parent, view, pos, id) -> onRowClick(pos));
        list.setOnItemLongClickListener((parent, view, pos, id) -> {
            onRowLongClick(pos);
            return true;
        });
        if (video) videoList = list; else musicList = list;
        p.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        if (video) {
            videoGrid = new GridView(this);
            videoGrid.setNumColumns(3);
            videoGrid.setHorizontalSpacing(Ui.dp(this, 8));
            videoGrid.setVerticalSpacing(Ui.dp(this, 8));
            videoGrid.setAdapter(new GridAdapter());
            videoGrid.setOnItemClickListener((parent, view, pos, id) -> onRowClick(pos));
            videoGrid.setOnItemLongClickListener((parent, view, pos, id) -> {
                onRowLongClick(pos);
                return true;
            });
            videoGrid.setVisibility(View.GONE);
            p.addView(videoGrid, new LinearLayout.LayoutParams(-1, 0, 1));
        }
        return p;
    }

    private LinearLayout buildSelectionBar(boolean video) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(this, 8), Ui.dp(this, 4),
                Ui.dp(this, 8), Ui.dp(this, 4));
        bar.setBackground(Ui.card(this, Ui.tint(Ui.ACCENT, 30), 16));
        android.widget.ImageButton close = Ui.iconButton(this,
                R.drawable.ic_close, Lang.t("cancel"));
        close.setOnClickListener(v -> exitSelection());
        bar.addView(close, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        TextView count = Ui.text(this, "", 15, Ui.TEXT, true);
        count.setPadding(Ui.dp(this, 8), 0, 0, 0);
        bar.addView(count, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.ImageButton all = Ui.iconButton(this,
                R.drawable.ic_select, Lang.t("select_all"));
        all.setOnClickListener(v -> {
            for (MediaItem m : display) selectedUris.add(m.uri);
            updateSelectionBar();
            refreshDisplay();
        });
        bar.addView(all, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        android.widget.ImageButton more = Ui.iconButton(this,
                R.drawable.ic_more, Lang.t("more"));
        more.setOnClickListener(v -> {
            ArrayList<MediaItem> sel = selectedItems();
            if (sel.size() == 1) mediaMenu(sel.get(0));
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
                    loadLibraries();
                });
        });
        bar.addView(del, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        bar.setVisibility(View.GONE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(this, 6);
        bar.setLayoutParams(lp);
        if (video) { videoSelBar = bar; videoSelCount = count; }
        else { musicSelBar = bar; musicSelCount = count; }
        return bar;
    }

    private ArrayList<MediaItem> selectedItems() {
        ArrayList<MediaItem> out = new ArrayList<>();
        for (MediaItem m : display)
            if (selectedUris.contains(m.uri)) out.add(m);
        // Items selected then filtered out by search still count.
        if (out.size() < selectedUris.size()) {
            for (MediaItem m : allVideos)
                if (selectedUris.contains(m.uri) && !out.contains(m)) out.add(m);
            for (MediaItem m : allMusic)
                if (selectedUris.contains(m.uri) && !out.contains(m)) out.add(m);
        }
        return out;
    }

    private void updateSelectionBar() {
        String label = selectedUris.size() + " " + Lang.t("selected");
        if (videoSelBar != null) {
            videoSelBar.setVisibility(selectionMode && tab == 0
                    ? View.VISIBLE : View.GONE);
            if (videoSelCount != null) videoSelCount.setText(label);
        }
        if (musicSelBar != null) {
            musicSelBar.setVisibility(selectionMode && tab == 1
                    ? View.VISIBLE : View.GONE);
            if (musicSelCount != null) musicSelCount.setText(label);
        }
    }

    private void exitSelection() {
        selectionMode = false;
        selectedUris.clear();
        updateSelectionBar();
        refreshDisplay();
    }

    private void toggleSelect(MediaItem item) {
        if (!selectedUris.remove(item.uri)) selectedUris.add(item.uri);
        if (selectedUris.isEmpty()) {
            exitSelection();
            return;
        }
        updateSelectionBar();
        refreshDisplay();
    }

    private void showSortDialog() {
        final String[][] modes = {
                {"recent", Lang.tr("সাম্প্রতিক আগে")}, {"nameAsc", Lang.tr("নাম (A→Z)")},
                {"nameDesc", Lang.tr("নাম (Z→A)")}, {"sizeDesc", Lang.tr("Size বড় আগে")},
                {"durDesc", Lang.tr("সময় লম্বা আগে")}, {"dateAsc", Lang.tr("পুরোনো আগে")}};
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
                    getSharedPreferences("settings", MODE_PRIVATE).edit()
                            .putString("sortMode", sortMode).apply();
                    d.dismiss();
                    refreshDisplay();
                })
                .show();
    }

    private void applySort(ArrayList<MediaItem> list) {
        Comparator<MediaItem> cmp;
        switch (sortMode) {
            case "nameAsc": cmp = (a, b) -> a.title.compareToIgnoreCase(b.title); break;
            case "nameDesc": cmp = (a, b) -> b.title.compareToIgnoreCase(a.title); break;
            case "sizeDesc": cmp = (a, b) -> Long.compare(b.sizeBytes, a.sizeBytes); break;
            case "durDesc": cmp = (a, b) -> Long.compare(b.durationMs, a.durationMs); break;
            case "dateAsc": cmp = (a, b) -> Long.compare(a.dateAdded, b.dateAdded); break;
            default: cmp = (a, b) -> Long.compare(b.dateAdded, a.dateAdded);
        }
        Collections.sort(list, cmp);
    }

    // ---------- Display logic ----------
    private String section() { return tab == 0 ? videoSection : musicSection; }
    private boolean isVideoTab() { return tab == 0; }

    private ArrayList<MediaItem> baseList() {
        Set<String> hidden = store.hiddenFolders();
        ArrayList<MediaItem> src = isVideoTab() ? allVideos : allMusic;
        ArrayList<MediaItem> out = new ArrayList<>();
        for (MediaItem m : src) {
            if (m.folder != null && hidden.contains(m.folder)) continue;
            out.add(m);
        }
        return out;
    }

    private void refreshDisplay() {
        if (!uiBuilt || tab == 2) return;
        boolean video = isVideoTab();
        String sec = section();
        groupMode = false;
        display = new ArrayList<>();
        groups = new ArrayList<>();

        if ("genres".equals(sec) && selectedGroup != null && genreDisplay != null) {
            display = new ArrayList<>(genreDisplay);
        } else if (selectedPlaylistId != null) {
            for (Store.Playlist pl : store.playlists()) {
                if (pl.id.equals(selectedPlaylistId)) {
                    for (MediaItem m : pl.items) {
                        if (m.isVideo == video) display.add(m);
                    }
                    break;
                }
            }
        } else if (selectedGroup != null) {
            for (MediaItem m : baseList()) {
                String key = groupKey(m, sec);
                if (selectedGroup.equals(key)) display.add(m);
            }
            applySort(display);
        } else {
            switch (sec) {
                case "fav": {
                    Set<String> fav = store.favorites();
                    for (MediaItem m : baseList()) if (fav.contains(m.uri)) display.add(m);
                    applySort(display);
                    break;
                }
                case "continue": {
                    Set<String> hiddenC = store.hiddenFolders();
                    for (Store.ResumeEntry e : store.continueWatching()) {
                        if (!hiddenC.contains(e.item.folder)) display.add(e.item);
                    }
                    break;
                }
                case "recent": {
                    Set<String> hiddenR = store.hiddenFolders();
                    for (Store.HistoryEntry e : store.history()) {
                        if (e.item.isVideo == video && !hiddenR.contains(e.item.folder)) {
                            display.add(e.item);
                        }
                    }
                    break;
                }
                case "added": {
                    display = baseList();
                    Collections.sort(display, (a, b) -> Long.compare(b.dateAdded, a.dateAdded));
                    if (display.size() > 60) display = new ArrayList<>(display.subList(0, 60));
                    break;
                }
                case "most": {
                    HashMap<String, Integer> counts = store.playCounts();
                    for (MediaItem m : baseList()) {
                        Integer c = counts.get(m.uri);
                        if (c != null && c > 0) display.add(m);
                    }
                    Collections.sort(display, (a, b) -> Integer.compare(
                            counts.containsKey(b.uri) ? counts.get(b.uri) : 0,
                            counts.containsKey(a.uri) ? counts.get(a.uri) : 0));
                    break;
                }
                case "folders":
                case "albums":
                case "artists": {
                    groupMode = true;
                    LinkedHashMap<String, Group> map = new LinkedHashMap<>();
                    for (MediaItem m : baseList()) {
                        String key = groupKey(m, sec);
                        if (key == null || key.isEmpty()) key = Lang.tr("অজানা");
                        Group g = map.get(key);
                        if (g == null) {
                            g = new Group();
                            g.key = key; g.name = key; g.thumb = m;
                            map.put(key, g);
                        }
                        g.count++;
                    }
                    groups = new ArrayList<>(map.values());
                    Collections.sort(groups, (a, b) -> a.name.compareToIgnoreCase(b.name));
                    break;
                }
                case "genres": {
                    groupMode = true;
                    for (Genre gn : genres) {
                        Group g = new Group();
                        g.key = gn.name; g.name = gn.name; g.genreId = gn.id;
                        groups.add(g);
                    }
                    Collections.sort(groups, (a, b) -> a.name.compareToIgnoreCase(b.name));
                    break;
                }
                case "playlists": {
                    groupMode = true;
                    for (Store.Playlist pl : store.playlists()) {
                        int cnt = 0;
                        MediaItem thumb = null;
                        for (MediaItem m : pl.items) {
                            if (m.isVideo == video) {
                                cnt++;
                                if (thumb == null) thumb = m;
                            }
                        }
                        Group g = new Group();
                        g.key = pl.id;
                        g.name = pl.name;
                        g.count = cnt;
                        g.thumb = thumb;
                        groups.add(g);
                    }
                    break;
                }
                default: {
                    display = baseList();
                    applySort(display);
                }
            }
        }

        // Search filter
        EditText search = video ? videoSearch : musicSearch;
        String q = search == null ? "" : search.getText().toString().trim().toLowerCase();
        if (!q.isEmpty()) {
            if (groupMode) {
                ArrayList<Group> f = new ArrayList<>();
                for (Group g : groups) if (g.name.toLowerCase().contains(q)) f.add(g);
                groups = f;
            } else {
                ArrayList<MediaItem> f = new ArrayList<>();
                for (MediaItem m : display) {
                    if (m.title.toLowerCase().contains(q)
                            || m.artist.toLowerCase().contains(q)) f.add(m);
                }
                display = f;
            }
        }

        int count = groupMode ? groups.size() : display.size();
        TextView countView = video ? videoCount : musicCount;
        String label = count + (video ? Lang.t("videos_count") : Lang.t("songs_count"));
        if (selectedGroup != null) label = "" + selectedGroup + "  •  " + label;
        if (selectedPlaylistId != null) label = Lang.tr("Playlist") + " • " + label;
        countView.setText(label);
        countView.setOnClickListener(v -> {
            if (selectedGroup != null || selectedPlaylistId != null) {
                selectedGroup = null;
                selectedPlaylistId = null;
                refreshDisplay();
            }
        });

        TextView empty = video ? videoEmpty : musicEmpty;
        empty.setText(emptyText(sec, video));
        empty.setVisibility(count == 0 ? View.VISIBLE : View.GONE);

        ListView list = video ? videoList : musicList;
        boolean showGrid = video && gridVideo && !groupMode;
        list.setVisibility(showGrid ? View.GONE : View.VISIBLE);
        if (videoGrid != null) videoGrid.setVisibility(showGrid ? View.VISIBLE : View.GONE);
        ((BaseAdapter) list.getAdapter()).notifyDataSetChanged();
        if (videoGrid != null) ((BaseAdapter) videoGrid.getAdapter()).notifyDataSetChanged();
    }

    private String emptyText(String sec, boolean video) {
        if (selectedPlaylistId != null) return Lang.tr("এই playlist খালি। কোনো আইটেমে লম্বা চাপ দিয়ে playlist-এ যোগ করুন।");
        switch (sec) {
            case "fav": return Lang.tr("এখনো পছন্দের কিছু নেই। আইটেমে লম্বা চাপ দিয়ে পছন্দে যোগ করুন।");
            case "continue": return Lang.tr("অর্ধেক দেখা ভিডিও নেই। ভিডিও মাঝপথে থামালে এখানে আসবে।");
            case "recent": return Lang.tr("এখনো কিছু চালানো হয়নি।");
            case "most": return Lang.tr("এখনো কিছু চালানো হয়নি।");
            case "playlists": return Lang.tr("কোনো playlist নেই। নিচের বোতামে নতুন playlist বানান, অথবা আইটেমে লম্বা চাপ দিন।");
            case "genres": return Lang.tr("কোনো ধারা (genre) পাওয়া যায়নি। গানের ফাইলে genre তথ্য থাকলে এখানে দেখাবে।");
            default: return video ? Lang.t("no_video") : Lang.t("no_music");
        }
    }

    private String groupKey(MediaItem m, String sec) {
        switch (sec) {
            case "albums": return m.album == null || m.album.isEmpty() ? Lang.tr("অজানা অ্যালবাম") : m.album;
            case "artists": return m.artist == null || m.artist.isEmpty() ? Lang.tr("অজানা শিল্পী") : m.artist;
            default: return m.folder == null || m.folder.isEmpty() ? Lang.tr("অজানা ফোল্ডার") : m.folder;
        }
    }

    private void onRowClick(int pos) {
        if (groupMode) {
            if (pos < 0 || pos >= groups.size()) return;
            Group g = groups.get(pos);
            if ("playlists".equals(section())) {
                selectedPlaylistId = g.key;
                refreshDisplay();
            } else if ("genres".equals(section())) {
                loadGenreMembers(g);
            } else {
                selectedGroup = g.key;
                refreshDisplay();
            }
            return;
        }
        if (pos < 0 || pos >= display.size()) return;
        MediaItem item = display.get(pos);
        if (selectionMode) {
            toggleSelect(item);
            return;
        }
        if (item.isVideo) playVideoFrom(display, pos);
        else playMusicFrom(display, pos);
    }

    private void loadGenreMembers(final Group g) {
        Toast.makeText(this, Lang.tr("লোড হচ্ছে…"), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            ArrayList<MediaItem> out = new ArrayList<>();
            HashMap<Long, MediaItem> byId = new HashMap<>();
            for (MediaItem m : allMusic) byId.put(m.id, m);
            Cursor c = null;
            try {
                Uri uri = MediaStore.Audio.Genres.Members.getContentUri("external", g.genreId);
                c = getContentResolver().query(uri,
                        new String[]{MediaStore.Audio.Genres.Members.AUDIO_ID},
                        null, null, null);
                if (c != null) {
                    while (c.moveToNext()) {
                        MediaItem m = byId.get(c.getLong(0));
                        if (m != null) out.add(m);
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.close();
            }
            ui.post(() -> {
                selectedGroup = g.name;
                // genre members bypass groupKey filtering: stash via display override
                display = out;
                groupMode = false;
                genreDisplay = out;
                refreshGenreDisplay(g.name);
            });
        }).start();
    }

    private ArrayList<MediaItem> genreDisplay = null;

    private void refreshGenreDisplay(String name) {
        // Show preloaded genre members without re-filtering by groupKey.
        groupMode = false;
        display = genreDisplay == null ? new ArrayList<>() : genreDisplay;
        musicCount.setText("" + name + "  •  " + display.size() + Lang.t("songs_count"));
        musicCount.setOnClickListener(v -> {
            selectedGroup = null;
            genreDisplay = null;
            refreshDisplay();
        });
        musicEmpty.setText(Lang.tr("এই ধারায় কোনো গান পাওয়া যায়নি।"));
        musicEmpty.setVisibility(display.isEmpty() ? View.VISIBLE : View.GONE);
        ((BaseAdapter) musicList.getAdapter()).notifyDataSetChanged();
    }

    private void playVideoFrom(ArrayList<MediaItem> list, int pos) {
        ArrayList<MediaItem> queue = new ArrayList<>();
        int idx = 0;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).isVideo) {
                if (i == pos) idx = queue.size();
                queue.add(list.get(i));
            }
        }
        if (queue.isEmpty()) return;
        QueueHolder.videoQueue = queue;
        QueueHolder.videoIndex = idx;
        startActivity(new Intent(this, PlayerActivity.class));
    }

    private void playMusicFrom(ArrayList<MediaItem> list, int pos) {
        requestNotifPermission();
        ArrayList<MediaItem> queue = new ArrayList<>();
        int idx = 0;
        for (int i = 0; i < list.size(); i++) {
            if (!list.get(i).isVideo) {
                if (i == pos) idx = queue.size();
                queue.add(list.get(i));
            }
        }
        if (queue.isEmpty()) return;
        QueueHolder.musicQueue = queue;
        QueueHolder.musicIndex = idx;
        Intent i = new Intent(this, PlaybackService.class)
                .setAction(PlaybackService.ACTION_PLAY_QUEUE)
                .putExtra("index", idx);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
        startActivity(new Intent(this, MusicActivity.class));
    }

    @Override
    public void onBackPressed() {
        if (selectionMode) {
            exitSelection();
            return;
        }
        if (tab != 2 && (selectedGroup != null || selectedPlaylistId != null)) {
            selectedGroup = null;
            selectedPlaylistId = null;
            genreDisplay = null;
            refreshDisplay();
            return;
        }
        super.onBackPressed();
    }

    // ---------- Long-press menus ----------
    private void onRowLongClick(int pos) {
        if (groupMode) {
            if (pos < 0 || pos >= groups.size()) return;
            Group g = groups.get(pos);
            if ("playlists".equals(section())) playlistMenu(g);
            else if ("folders".equals(section())) folderMenu(g);
            return;
        }
        if (pos < 0 || pos >= display.size()) return;
        MediaItem item = display.get(pos);
        if (!selectionMode) {
            selectionMode = true;
            selectedUris.clear();
            selectedUris.add(item.uri);
            updateSelectionBar();
            refreshDisplay();
        } else {
            toggleSelect(item);
        }
    }

    private void mediaMenu(final MediaItem item) {
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        labels.add(Lang.tr("চালাও"));
        actions.add(() -> {
            int p = display.indexOf(item);
            if (item.isVideo) playVideoFrom(display, Math.max(0, p));
            else playMusicFrom(display, Math.max(0, p));
        });
        boolean fav = store.isFavorite(item.uri);
        labels.add(fav ? Lang.tr("পছন্দ থেকে সরান") : Lang.tr("পছন্দে যোগ করুন"));
        actions.add(() -> {
            boolean now = store.toggleFavorite(item.uri);
            Toast.makeText(this, now ? Lang.tr("পছন্দে যোগ হলো ") : Lang.tr("পছন্দ থেকে সরানো হলো"),
                    Toast.LENGTH_SHORT).show();
            refreshDisplay();
        });
        labels.add(Lang.tr("Playlist-এ যোগ করুন"));
        actions.add(() -> addToPlaylistDialog(item));
        if (selectedPlaylistId != null) {
            labels.add(Lang.tr("এই playlist থেকে সরান"));
            actions.add(() -> {
                ArrayList<Store.Playlist> list = store.playlists();
                for (Store.Playlist pl : list) {
                    if (pl.id.equals(selectedPlaylistId)) {
                        for (int i = pl.items.size() - 1; i >= 0; i--) {
                            if (pl.items.get(i).uri.equals(item.uri)) pl.items.remove(i);
                        }
                    }
                }
                store.savePlaylists(list);
                refreshDisplay();
            });
        }
        if (!item.isVideo) {
            labels.add(Lang.tr("এর পরেই চালাও (Play Next)"));
            actions.add(() -> queueMusic(item, true));
            labels.add(Lang.tr("Queue-এর শেষে যোগ করুন"));
            actions.add(() -> queueMusic(item, false));
        }
        if (item.id > 0) {
            labels.add(Lang.tr("নাম/তথ্য বদলান (Metadata)"));
            actions.add(() -> editMetadataDialog(item));
        }
        if (!item.isVideo && item.id > 0) {
            labels.add(Lang.t("set_album_art"));
            actions.add(() -> artEditor().showStandalone(item));
        }
        labels.add(Lang.tr("↗ Share করুন"));
        actions.add(() -> shareItem(item));
        labels.add(Lang.tr("তথ্য (Info)"));
        actions.add(() -> showInfo(item));
        labels.add(Lang.t("rename"));
        actions.add(() -> FileOps.showRename(this, item,
                (ok, name, path, uri) -> { if (ok) loadLibraries(); }));
        labels.add(Lang.t("open_folder"));
        actions.add(() -> FileOps.openFolder(this, item));
        labels.add(Lang.t("select"));
        actions.add(() -> {
            selectionMode = true;
            selectedUris.clear();
            selectedUris.add(item.uri);
            updateSelectionBar();
            refreshDisplay();
        });
        labels.add(Lang.t("delete"));
        actions.add(() -> {
            ArrayList<MediaItem> one = new ArrayList<>();
            one.add(item);
            FileOps.confirmDelete(this, one, (deleted, failed) -> {
                exitSelection();
                loadLibraries();
            });
        });
        if (item.folder != null && !item.folder.isEmpty()) {
            labels.add(Lang.tr("এই ফোল্ডার লুকান (") + item.folder + ")");
            actions.add(() -> {
                store.setFolderHidden(item.folder, true);
                Toast.makeText(this, Lang.tr("ফোল্ডার লুকানো হলো। Settings থেকে আবার দেখানো যাবে।"),
                        Toast.LENGTH_LONG).show();
                refreshDisplay();
            });
        }
        Ui.dialog(this)
                .setTitle(item.title)
                .setItems(labels.toArray(new String[0]),
                        (d, which) -> actions.get(which).run())
                .show();
    }

    private void queueMusic(MediaItem item, boolean playNext) {
        requestNotifPermission();
        PlaybackService s = PlaybackService.get();
        if (s != null && s.currentItem() != null && s.hasActivePlayer()) {
            s.addToQueue(item, playNext);
            Toast.makeText(this, playNext ? Lang.tr("এর পরেই চলবে ") : Lang.tr("Queue-তে যোগ হলো "),
                    Toast.LENGTH_SHORT).show();
        } else {
            QueueHolder.musicQueue = new ArrayList<>();
            QueueHolder.musicQueue.add(item);
            QueueHolder.musicIndex = 0;
            Intent i = new Intent(this, PlaybackService.class)
                    .setAction(PlaybackService.ACTION_PLAY_QUEUE)
                    .putExtra("index", 0);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
            Toast.makeText(this, Lang.tr("গান চালু হলো "), Toast.LENGTH_SHORT).show();
        }
    }

    private void playlistMenu(final Group g) {
        String[] labels = {Lang.tr("Playlist চালাও"), Lang.tr("নাম বদলান"), Lang.tr("Playlist মুছুন")};
        Ui.dialog(this)
                .setTitle(g.name)
                .setItems(labels, (d, which) -> {
                    if (which == 0) {
                        selectedPlaylistId = g.key;
                        refreshDisplay();
                        if (!display.isEmpty()) {
                            if (isVideoTab()) playVideoFrom(display, 0);
                            else playMusicFrom(display, 0);
                        } else {
                            Toast.makeText(this, Lang.tr("Playlist খালি"), Toast.LENGTH_SHORT).show();
                        }
                    } else if (which == 1) {
                        renamePlaylistDialog(g.key);
                    } else {
                        Ui.dialog(this)
                                .setTitle(Lang.tr("Playlist মুছবেন?"))
                                .setMessage(g.name + Lang.tr(" মুছে যাবে। গান/ভিডিও ফাইল মুছবে না।"))
                                .setPositiveButton(Lang.t("delete"), (dd, w) -> {
                                    ArrayList<Store.Playlist> list = store.playlists();
                                    for (int i = list.size() - 1; i >= 0; i--) {
                                        if (list.get(i).id.equals(g.key)) list.remove(i);
                                    }
                                    store.savePlaylists(list);
                                    refreshDisplay();
                                })
                                .setNegativeButton(Lang.t("cancel"), null)
                                .show();
                    }
                })
                .show();
    }

    private void folderMenu(final Group g) {
        Ui.dialog(this)
                .setTitle(g.name)
                .setItems(new String[]{Lang.tr("খুলুন"), Lang.t("open_folder"),
                        Lang.t("delete_folder_media"),
                        Lang.tr("এই ফোল্ডার লুকান")}, (d, which) -> {
                    if (which == 0) {
                        selectedGroup = g.key;
                        refreshDisplay();
                    } else if (which == 1) {
                        Intent i = new Intent(this, FolderActivity.class);
                        i.putExtra("bucket", g.key);
                        startActivity(i);
                    } else if (which == 2) {
                        ArrayList<MediaItem> under = new ArrayList<>();
                        for (MediaItem m : baseList())
                            if (g.key.equals(groupKey(m, "folders"))) under.add(m);
                        if (!under.isEmpty())
                            FileOps.confirmDelete(this, under,
                                    (deleted, failed) -> loadLibraries());
                    } else {
                        store.setFolderHidden(g.key, true);
                        Toast.makeText(this,
                                Lang.tr("ফোল্ডার লুকানো হলো। Settings থেকে আবার দেখানো যাবে।"),
                                Toast.LENGTH_LONG).show();
                        refreshDisplay();
                    }
                })
                .show();
    }

    private void createPlaylistDialog(final MediaItem pendingItem) {
        final EditText input = new EditText(this);
        Ui.styleInput(input);
        input.setHint(Lang.tr("Playlist-এর নাম"));
        input.setSingleLine(true);
        Ui.dialog(this)
                .setTitle(Lang.tr("নতুন Playlist"))
                .setView(input)
                .setPositiveButton(Lang.tr("বানান"), (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) name = Lang.tr("আমার Playlist");
                    Store.Playlist pl = store.createPlaylist(name);
                    if (pendingItem != null) {
                        store.addToPlaylist(pl.id, pendingItem);
                        Toast.makeText(this, Lang.tr("Playlist-এ যোগ হলো "), Toast.LENGTH_SHORT).show();
                    }
                    refreshDisplay();
                })
                .setNegativeButton(Lang.t("cancel"), null)
                .show();
    }

    private void renamePlaylistDialog(final String playlistId) {
        final EditText input = new EditText(this);
        Ui.styleInput(input);
        input.setSingleLine(true);
        for (Store.Playlist pl : store.playlists()) {
            if (pl.id.equals(playlistId)) input.setText(pl.name);
        }
        Ui.dialog(this)
                .setTitle(Lang.tr("Playlist-এর নাম"))
                .setView(input)
                .setPositiveButton(Lang.t("ok"), (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (!name.isEmpty()) {
                        ArrayList<Store.Playlist> list = store.playlists();
                        for (Store.Playlist pl : list) {
                            if (pl.id.equals(playlistId)) pl.name = name;
                        }
                        store.savePlaylists(list);
                    }
                    refreshDisplay();
                })
                .setNegativeButton(Lang.t("cancel"), null)
                .show();
    }

    private void addToPlaylistDialog(final MediaItem item) {
        ArrayList<Store.Playlist> list = store.playlists();
        ArrayList<String> labels = new ArrayList<>();
        for (Store.Playlist pl : list) labels.add(pl.name + " (" + pl.items.size() + ")");
        labels.add(Lang.t("create_playlist"));
        Ui.dialog(this)
                .setTitle(Lang.tr("কোন playlist-এ যোগ করবেন?"))
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    if (which < list.size()) {
                        store.addToPlaylist(list.get(which).id, item);
                        Toast.makeText(this, Lang.tr("যোগ হলো: ") + list.get(which).name,
                                Toast.LENGTH_SHORT).show();
                    } else {
                        createPlaylistDialog(item);
                    }
                })
                .show();
    }

    private void shareItem(MediaItem item) {
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType(item.isVideo ? "video/*" : "audio/*");
            i.putExtra(Intent.EXTRA_STREAM, Uri.parse(item.uri));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "Share: " + item.title));
        } catch (Exception e) {
            Toast.makeText(this, Lang.tr("Share করা গেল না"), Toast.LENGTH_SHORT).show();
        }
    }

    private void showInfo(final MediaItem item) {
        Toast.makeText(this, Lang.tr("তথ্য পড়া হচ্ছে…"), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            StringBuilder sb = new StringBuilder();
            sb.append(Lang.tr("নাম: ")).append(item.title).append("\n");
            if (!item.artist.isEmpty()) sb.append(Lang.tr("শিল্পী: ")).append(item.artist).append("\n");
            if (!item.album.isEmpty()) sb.append(Lang.tr("অ্যালবাম: ")).append(item.album).append("\n");
            if (!item.folder.isEmpty()) sb.append(Lang.tr("ফোল্ডার: ")).append(item.folder).append("\n");
            sb.append(Lang.tr("সময়: ")).append(Ui.fmtTime(item.durationMs)).append("\n");
            if (item.sizeBytes > 0) sb.append("Size: ").append(Ui.fmtSize(item.sizeBytes)).append("\n");
            if (item.mime != null && !item.mime.isEmpty())
                sb.append("Format: ").append(item.mime).append("\n");
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            try {
                r.setDataSource(this, Uri.parse(item.uri));
                String w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
                String h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
                if (w != null && h != null) sb.append("Resolution: ").append(w).append("×").append(h).append("\n");
                String br = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);
                if (br != null) {
                    try {
                        sb.append("Bitrate: ").append(Long.parseLong(br) / 1000).append(" kbps\n");
                    } catch (Exception ignored) {}
                }
                String fps = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE);
                if (fps != null) sb.append("FPS: ").append(fps).append("\n");
            } catch (Throwable ignored) {
            } finally {
                try { r.release(); } catch (Throwable ignored) {}
            }
            final String msg = sb.toString().trim();
            ui.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                try {
                    Ui.dialog(this)
                            .setIcon(R.drawable.ic_info)
                            .setTitle(Lang.tr("তথ্য"))
                            .setMessage(msg.isEmpty()
                                    ? Lang.tr("তথ্য পাওয়া গেল না") : msg)
                            .setPositiveButton(Lang.t("ok"), null)
                            .show();
                } catch (Throwable ignored) {}
            });
        }).start();
    }

    // ---------- Online ----------
    private LinearLayout buildOnlinePage() {
        LinearLayout p = page();
        TextView info = Ui.text(this,
                Lang.tr("সরাসরি video / গান / live stream-এর link দিন (MP4, MKV, MP3, HLS .m3u8)।\n")
                        + Lang.tr("Power engine-এ SMB / FTP / RTSP link-ও চলবে, যেমন:\n")
                        + "smb://192.168.0.10/Movies/movie.mkv\n"
                        + "ftp://user:password@192.168.0.10/movie.mp4\n"
                        + Lang.tr("YouTube/Facebook পেজের link চলবে না — সরাসরি media link লাগবে।"),
                14, Ui.MUTED, false);
        p.addView(info);
        urlInput = searchBox(Lang.tr("https://… link বসান"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(this, 12);
        p.addView(urlInput, lp);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 6));
        LinearLayout paste = Ui.iconCaption(this, R.drawable.ic_paste,
                Lang.t("paste"), false);
        paste.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()) {
                ClipData clip = cm.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0) {
                    CharSequence t = clip.getItemAt(0).coerceToText(this);
                    if (t != null) urlInput.setText(t.toString().trim());
                }
            }
        });
        LinearLayout play = Ui.iconCaption(this, R.drawable.ic_play,
                Lang.t("play"), true);
        play.setOnClickListener(v -> playOnline(urlInput.getText().toString().trim()));
        LinearLayout saveLoc = Ui.iconCaption(this, R.drawable.ic_save,
                Lang.t("save"), false);
        saveLoc.setOnClickListener(v -> saveLocationDialog(urlInput.getText().toString().trim()));
        LinearLayout downloadBtn = Ui.iconCaption(this, R.drawable.ic_download,
                Lang.t("download"), false);
        downloadBtn.setOnClickListener(v -> {
            String url = urlInput.getText().toString().trim();
            String title = "";
            try {
                String seg = Uri.parse(url).getLastPathSegment();
                if (seg != null) title = Uri.decode(seg);
            } catch (Exception ignored) {}
            DownloadService.enqueue(this, url, title);
        });
        for (LinearLayout b : new LinearLayout[]{paste, play, saveLoc, downloadBtn}) {
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, -2, 1);
            blp.leftMargin = Ui.dp(this, 3);
            blp.rightMargin = Ui.dp(this, 3);
            row.addView(b, blp);
        }
        p.addView(row);
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 6));
        LinearLayout browseBtn = Ui.iconCaption(this, R.drawable.ic_folder,
                Lang.t("browse"), false);
        browseBtn.setOnClickListener(v -> openNetworkBrowse(urlInput.getText().toString().trim()));
        LinearLayout upnpBtn = Ui.iconCaption(this, R.drawable.ic_wifi,
                Lang.t("find_dlna"), false);
        upnpBtn.setOnClickListener(v -> {
            Intent i = new Intent(this, NetworkBrowseActivity.class);
            i.putExtra("discover", true);
            startActivity(i);
        });
        LinearLayout downloadsBtn = Ui.iconCaption(this, R.drawable.ic_download,
                Lang.t("downloads"), false);
        downloadsBtn.setOnClickListener(v ->
                startActivity(new Intent(this, DownloadsActivity.class)));
        for (LinearLayout b : new LinearLayout[]{browseBtn, upnpBtn, downloadsBtn}) {
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, -2, 1);
            blp.leftMargin = Ui.dp(this, 3);
            blp.rightMargin = Ui.dp(this, 3);
            row2.addView(b, blp);
        }
        p.addView(row2);
        TextView browseNote = Ui.text(this,
                Lang.tr("SMB/FTP server-এর ঠিকানা বসিয়ে চাপলে ফোল্ডার ঘুরে ঘুরে ")
                        + Lang.tr("ফাইল বেছে চালানো যাবে। যেমন: smb://192.168.0.10/Movies/ ")
                        + Lang.tr("বা ftp://user:password@192.168.0.10/"),
                13, Ui.MUTED, false);
        browseNote.setPadding(0, Ui.dp(this, 8), 0, 0);
        p.addView(browseNote);
        TextView savedTitle = Ui.text(this,
                Lang.tr("সেভ করা network location (চাপ দিলে চলবে, লম্বা চাপে মুছবে)"), 14, Ui.MUTED, true);
        savedTitle.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 4));
        p.addView(savedTitle);
        savedBox = new LinearLayout(this);
        savedBox.setOrientation(LinearLayout.VERTICAL);
        p.addView(savedBox);
        refreshSavedLocations();
        TextView histTitle = Ui.text(this, Lang.tr("আগের link গুলো (চাপ দিলে চলবে, লম্বা চাপে মুছবে)"),
                14, Ui.MUTED, true);
        histTitle.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 4));
        p.addView(histTitle);
        historyList = new ListView(this);
        historyList.setDivider(null);
        historyList.setAdapter(new HistoryAdapter());
        historyList.setOnItemClickListener((parent, view, pos, id) -> playOnline(history.get(pos)));
        historyList.setOnItemLongClickListener((parent, view, pos, id) -> {
            Ui.dialog(this)
                    .setTitle(Lang.tr("link মুছবেন?"))
                    .setMessage(history.get(pos))
                    .setPositiveButton(Lang.t("delete"), (d, w) -> {
                        history.remove(pos);
                        saveHistory();
                        ((BaseAdapter) historyList.getAdapter()).notifyDataSetChanged();
                    })
                    .setNegativeButton(Lang.t("cancel"), null)
                    .show();
            return true;
        });
        p.addView(historyList, new LinearLayout.LayoutParams(-1, 0, 1));
        return p;
    }

    private LinearLayout buildPermPage() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setGravity(Gravity.CENTER);
        p.setBackgroundColor(Ui.BG);
        p.setPadding(Ui.dp(this, 28), Ui.dp(this, 28), Ui.dp(this, 28), Ui.dp(this, 28));
        android.widget.ImageView permLogo = Ui.logoView(this, 104);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                Ui.dp(this, 104), Ui.dp(this, 104));
        plp.gravity = Gravity.CENTER_HORIZONTAL;
        plp.bottomMargin = Ui.dp(this, 16);
        p.addView(permLogo, plp);
        TextView t = Ui.text(this, "VM Player", 32, Ui.ACCENT, true);
        t.setGravity(Gravity.CENTER);
        p.addView(t);
        TextView msg = Ui.text(this,
                Lang.tr("আপনার ফোনের ভিডিও আর গান দেখাতে VM Player-এর media permission লাগবে।\n\n")
                        + Lang.tr("এই permission শুধু ফোনের ভিডিও/গানের list দেখার জন্য — কোনো ফাইল কোথাও পাঠানো হয় না।"),
                16, Ui.TEXT, false);
        msg.setGravity(Gravity.CENTER);
        msg.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 20));
        p.addView(msg);
        Button allow = Ui.button(this, Lang.tr("Permission দিন"), true);
        allow.setOnClickListener(v -> requestMediaPermission());
        p.addView(allow);
        Button settingsBtn = Ui.button(this, Lang.tr("Settings থেকে দিন"), false);
        settingsBtn.setOnClickListener(v -> {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Ui.dp(this, 12);
        p.addView(settingsBtn, lp);
        TextView onlineNote = Ui.text(this,
                Lang.tr("Permission না দিলেও নিচের অনলাইন tab থেকে link চালাতে পারবেন।"),
                13, Ui.MUTED, false);
        onlineNote.setGravity(Gravity.CENTER);
        onlineNote.setPadding(0, Ui.dp(this, 18), 0, 0);
        p.addView(onlineNote);
        p.setVisibility(View.GONE);
        return p;
    }

    private TextWatcher simpleWatcher(Runnable r) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { r.run(); }
            @Override public void afterTextChanged(Editable s) {}
        };
    }

    private void playOnline(String url) {
        if (url == null || url.isEmpty()) {
            Toast.makeText(this, Lang.tr("আগে একটা link বসান"), Toast.LENGTH_SHORT).show();
            return;
        }
        String lower = url.toLowerCase();
        boolean okScheme = lower.startsWith("http://") || lower.startsWith("https://")
                || lower.startsWith("smb://") || lower.startsWith("ftp://")
                || lower.startsWith("rtsp://") || lower.startsWith("mms://")
                || lower.startsWith("rtmp://");
        if (!okScheme) {
            Toast.makeText(this,
                    Lang.tr("সঠিক link নয় — http://, https://, smb://, ftp:// বা rtsp:// দিয়ে শুরু হতে হবে"),
                    Toast.LENGTH_LONG).show();
            return;
        }
        history.remove(url);
        history.add(0, url);
        while (history.size() > 30) history.remove(history.size() - 1);
        saveHistory();
        if (historyList != null && historyList.getAdapter() != null) {
            ((BaseAdapter) historyList.getAdapter()).notifyDataSetChanged();
        }
        String title = url;
        try {
            String path = Uri.parse(url).getLastPathSegment();
            if (path != null && !path.isEmpty()) title = Uri.decode(path);
        } catch (Exception ignored) {}
        QueueHolder.videoQueue = new ArrayList<>();
        QueueHolder.videoQueue.add(new MediaItem(url, title, "", 0, 0, 0, true));
        QueueHolder.videoIndex = 0;
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("online", true);
        startActivity(i);
    }

    /** True for smb/ftp URLs that point at a folder/share, not a file. */
    private boolean looksLikeFolder(String url) {
        if (url == null) return false;
        String u = url.trim().toLowerCase();
        if (!u.startsWith("smb://") && !u.startsWith("ftp://")) return false;
        if (u.endsWith("/")) return true;
        String last = u.substring(u.lastIndexOf('/') + 1);
        return !last.contains(".");
    }

    private void openNetworkBrowse(String url) {
        if (url == null || url.isEmpty()) {
            Toast.makeText(this,
                    Lang.tr("আগে SMB/FTP server-এর ঠিকানা বসান, যেমন smb://192.168.0.10/Movies/"),
                    Toast.LENGTH_LONG).show();
            return;
        }
        String lower = url.toLowerCase();
        if (!lower.startsWith("smb://") && !lower.startsWith("ftp://")) {
            Toast.makeText(this,
                    Lang.tr("ফোল্ডার ঘোরা শুধু SMB/FTP ঠিকানায় হবে — সরাসরি link হলে চালাও চাপুন"),
                    Toast.LENGTH_LONG).show();
            return;
        }
        Intent i = new Intent(this, NetworkBrowseActivity.class);
        i.putExtra("url", url);
        startActivity(i);
    }

    // ---------- Saved network locations (SMB/FTP/...) ----------
    private ArrayList<String[]> loadSavedLocations() {
        ArrayList<String[]> out = new ArrayList<>();
        String raw = getSharedPreferences("online", MODE_PRIVATE).getString("saved", "");
        if (raw != null && !raw.isEmpty()) {
            for (String line : raw.split("\n")) {
                String[] parts = line.split("\t", 2);
                if (parts.length == 2) out.add(parts);
            }
        }
        return out;
    }

    private void saveSavedLocations(ArrayList<String[]> list) {
        StringBuilder sb = new StringBuilder();
        for (String[] e : list) sb.append(e[0]).append("\t").append(e[1]).append("\n");
        getSharedPreferences("online", MODE_PRIVATE).edit()
                .putString("saved", sb.toString()).apply();
    }

    private void refreshSavedLocations() {
        if (savedBox == null) return;
        savedBox.removeAllViews();
        ArrayList<String[]> list = loadSavedLocations();
        if (list.isEmpty()) {
            savedBox.addView(Ui.text(this, Lang.tr("এখনো কিছু সেভ করা নেই।"), 13, Ui.MUTED, false));
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            final int idx = i;
            final String[] entry = list.get(i);
            Button b = Ui.button(this, entry[0], false);
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = Ui.dp(this, 6);
            b.setLayoutParams(lp);
            b.setOnClickListener(v -> {
                // Folder-like SMB/FTP locations open the browser;
                // direct file links play immediately.
                if (looksLikeFolder(entry[1])) openNetworkBrowse(entry[1]);
                else playOnline(entry[1]);
            });
            b.setOnLongClickListener(v -> {
                Ui.dialog(this)
                        .setTitle(entry[0])
                        .setMessage(entry[1])
                        .setItems(new String[]{Lang.tr("ফোল্ডার ঘুরে দেখুন"), Lang.tr("সরাসরি চালান"),
                                Lang.t("download"), Lang.tr("মুছুন")}, (d, which) -> {
                            if (which == 0) openNetworkBrowse(entry[1]);
                            else if (which == 1) playOnline(entry[1]);
                            else if (which == 2) {
                                DownloadService.enqueue(this, entry[1], entry[0]);
                            } else {
                                ArrayList<String[]> cur = loadSavedLocations();
                                if (idx < cur.size()) cur.remove(idx);
                                saveSavedLocations(cur);
                                refreshSavedLocations();
                            }
                        })
                        .setNegativeButton(Lang.t("cancel"), null)
                        .show();
                return true;
            });
            savedBox.addView(b);
        }
    }

    private void saveLocationDialog(final String url) {
        if (url == null || url.isEmpty()) {
            Toast.makeText(this, Lang.tr("আগে ওপরে একটা link বসান"), Toast.LENGTH_LONG).show();
            return;
        }
        final EditText nameInput = new EditText(this);
        Ui.styleInput(nameInput);
        nameInput.setHint(Lang.tr("নাম দিন, যেমন: বাড়ির PC / NAS"));
        nameInput.setSingleLine(true);
        Ui.dialog(this)
                .setTitle(Lang.tr("Network location সেভ করুন"))
                .setMessage(url + Lang.tr("\n\n link-এর ভেতরে password থাকলে সেটা এই ফোনেই সেভ থাকবে ")
                        + Lang.tr("(app-এর private জায়গায়)। অন্য কারো হাতে ফোন দিলে সাবধান।"))
                .setView(nameInput)
                .setPositiveButton(Lang.tr("সেভ করুন"), (d, w) -> {
                    String name = nameInput.getText().toString().trim();
                    if (name.isEmpty()) name = url;
                    ArrayList<String[]> list = loadSavedLocations();
                    list.add(0, new String[]{name.replace("\t", " ").replace("\n", " "), url});
                    saveSavedLocations(list);
                    refreshSavedLocations();
                    Toast.makeText(this, Lang.tr("সেভ হলো "), Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(Lang.t("cancel"), null)
                .show();
    }

    // ---------- Metadata editing (MediaStore title/artist) ----------
    private void editMetadataDialog(final MediaItem item) {
        if (TagEditor.isTagEditable(item)) {
            tagEditDialog(item);
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), Ui.dp(this, 8));
        final EditText titleInput = new EditText(this);
        Ui.styleInput(titleInput);
        titleInput.setHint(Lang.tr("নাম (Title)"));
        titleInput.setText(item.title);
        titleInput.setSingleLine(true);
        box.addView(titleInput);
        final EditText artistInput = new EditText(this);
        Ui.styleInput(artistInput);
        if (!item.isVideo) {
            artistInput.setHint(Lang.tr("শিল্পী (Artist)"));
            artistInput.setText(item.artist);
            artistInput.setSingleLine(true);
            box.addView(artistInput);
        }
        Ui.dialog(this)
                .setTitle(Lang.tr("নাম/তথ্য বদলান"))
                .setMessage(Lang.tr("শুধু ফোনের media তথ্য (নাম/শিল্পী) বদলাবে, ফাইলের ভেতরের tag নয়। ")
                        + Lang.tr("Android অনুমতি চাইলে Allow করুন।"))
                .setView(box)
                .setPositiveButton(Lang.t("ok"), (d, w) -> {
                    String t = titleInput.getText().toString().trim();
                    String a = item.isVideo ? item.artist : artistInput.getText().toString().trim();
                    if (t.isEmpty()) {
                        Toast.makeText(this, Lang.tr("নাম খালি রাখা যাবে না"), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    applyMetadataEdit(item, t, a);
                })
                .setNegativeButton(Lang.t("cancel"), null)
                .show();
    }


    // ---------- Real tag editing (v2.1, JAudioTagger) ----------
    private void tagEditDialog(final MediaItem item) {
        Toast.makeText(this, Lang.tr("গানের tag পড়া হচ্ছে…"), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            File temp = null;
            HashMap<String, String> current = null;
            byte[] currentArt = null;
            String error = null;
            try {
                temp = TagEditor.copyToTemp(this, item);
                current = TagEditor.readTags(temp, TagEditor.extensionOf(item));
                try {
                    currentArt = TagEditor.readArtwork(
                            temp, TagEditor.extensionOf(item));
                } catch (Throwable ignored) {}
            } catch (Throwable t) {
                error = String.valueOf(t.getMessage());
                if (temp != null) temp.delete();
            }
            final File ftemp = temp;
            final HashMap<String, String> fcurrent = current;
            final byte[] fcurrentArt = currentArt;
            final String ferror = error;
            ui.post(() -> {
                if (fcurrent == null) {
                    Toast.makeText(this, Lang.tr("Tag পড়া গেল না: ") + ferror
                            + Lang.tr("\nশুধু নাম বদলাতে চাইলে আবার চেষ্টা করুন।"),
                            Toast.LENGTH_LONG).show();
                    return;
                }
                String[][] fields = {
                        {"title", Lang.tr("নাম (Title)")}, {"artist", Lang.tr("শিল্পী (Artist)")},
                        {"album", Lang.tr("অ্যালবাম (Album)")}, {"genre", Lang.tr("ধারা (Genre)")},
                        {"year", Lang.tr("সাল (Year)")}, {"track", Lang.tr("Track নম্বর")}};
                LinearLayout box = new LinearLayout(this);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setPadding(Ui.dp(this, 20), Ui.dp(this, 8),
                        Ui.dp(this, 20), Ui.dp(this, 8));
                // Album art preview + Change/Remove (v2.7); the
                // staged change embeds together with the tags on OK.
                box.addView(artEditor().createSection(item, fcurrentArt));
                HashMap<String, EditText> inputs = new HashMap<>();
                for (String[] f : fields) {
                    EditText e = new EditText(this);
                    Ui.styleInput(e);
                    e.setHint(f[1]);
                    String v = fcurrent.get(f[0]);
                    if ((v == null || v.isEmpty()) && "title".equals(f[0])) v = item.title;
                    if ((v == null || v.isEmpty()) && "artist".equals(f[0])) v = item.artist;
                    if ((v == null || v.isEmpty()) && "album".equals(f[0])) v = item.album;
                    e.setText(v == null ? "" : v);
                    e.setSingleLine(true);
                    inputs.put(f[0], e);
                    box.addView(e);
                }
                ScrollViewWrap wrap = new ScrollViewWrap(this, box);
                Ui.dialog(this)
                        .setTitle(Lang.tr("গানের tag বদলান"))
                        .setMessage(Lang.tr("এবার ফাইলের ভেতরের আসল tag-ই বদলাবে ")
                                + Lang.tr("(অন্য player-এও দেখা যাবে)। খালি রাখলে ওই তথ্য মুছে যাবে। ")
                                + Lang.tr("Android অনুমতি চাইলে Allow করুন।"))
                        .setView(wrap.view)
                        .setPositiveButton(Lang.t("ok"), (d, w) -> {
                            HashMap<String, String> values = new HashMap<>();
                            for (String k : TagEditor.KEYS) {
                                values.put(k, inputs.get(k).getText().toString().trim());
                            }
                            if (values.get("title").isEmpty()) {
                                Toast.makeText(this, Lang.tr("নাম খালি রাখা যাবে না"),
                                        Toast.LENGTH_SHORT).show();
                                if (ftemp != null) ftemp.delete();
                                return;
                            }
                            startTagWrite(item, ftemp, values,
                                    artEditor().stagedAction(),
                                    artEditor().stagedJpeg(),
                                    artEditor().stagedWidth(),
                                    artEditor().stagedHeight());
                        })
                        .setNegativeButton(Lang.t("cancel"), (d, w) -> {
                            if (ftemp != null) ftemp.delete();
                        })
                        .show();
            });
        }).start();
    }

    /** Tiny holder so the tag dialog can scroll on small screens. */
    private static class ScrollViewWrap {
        final android.widget.ScrollView view;
        ScrollViewWrap(Context c, View child) {
            view = new android.widget.ScrollView(c);
            view.addView(child);
        }
    }

    private void startTagWrite(MediaItem item, File temp,
                               HashMap<String, String> values,
                               int artAction, byte[] artJpeg,
                               int artWidth, int artHeight) {
        pendingTagItem = item;
        pendingTagTemp = temp;
        pendingTagValues = values;
        pendingArtAction = artAction;
        pendingArtJpeg = artJpeg;
        pendingArtWidth = artWidth;
        pendingArtHeight = artHeight;
        pendingTagBackup = null;
        tagBackupMade = false;
        if (Build.VERSION.SDK_INT >= 30) {
            // Ask write consent up front so the original is never
            // truncated before permission is granted.
            try {
                java.util.List<Uri> uris = new ArrayList<>();
                uris.add(Uri.parse(item.uri));
                android.app.PendingIntent pi = MediaStore.createWriteRequest(
                        getContentResolver(), uris);
                startIntentSenderForResult(pi.getIntentSender(),
                        REQ_TAG_WRITE, null, 0, 0, 0);
                return;
            } catch (Exception ignored) {}
        }
        doTagReplace();
    }

    private void doTagReplace() {
        final MediaItem item = pendingTagItem;
        final File temp = pendingTagTemp;
        final HashMap<String, String> values = pendingTagValues;
        final int artAction = pendingArtAction;
        final byte[] artJpeg = pendingArtJpeg;
        final int artWidth = pendingArtWidth;
        final int artHeight = pendingArtHeight;
        if (item == null || temp == null || values == null) return;
        Toast.makeText(this, Lang.tr("Tag সেভ হচ্ছে…"), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String error = null;
            boolean replaceStarted = false;
            RecoverableSecurityException recoverable = null;
            try {
                // 1) Pre-edit backup (once, even across a consent
                //    retry) so a failed replace can restore.
                if (!tagBackupMade) {
                    pendingTagBackup = new File(temp.getParentFile(),
                            temp.getName() + ".bak");
                    TagEditor.copyFile(temp, pendingTagBackup);
                    tagBackupMade = true;
                }
                // 2) Edit + verify the temp copy first (tags + art).
                TagEditor.writeTags(temp, TagEditor.extensionOf(item), values,
                        artAction, artJpeg, artWidth, artHeight);
                // 3) Only now replace the original.
                OutputStream out = getContentResolver()
                        .openOutputStream(Uri.parse(item.uri), "wt");
                if (out == null) throw new Exception(Lang.tr("ফাইলে লেখা গেল না"));
                replaceStarted = true;
                try {
                    TagEditor.copyFileTo(temp, out);
                } finally {
                    out.close();
                }
            } catch (RecoverableSecurityException e) {
                recoverable = e;
            } catch (Throwable t) {
                error = String.valueOf(t.getMessage());
            }
            if (error != null && replaceStarted && pendingTagBackup != null) {
                // Original may be truncated: try to put the backup back.
                try {
                    OutputStream out = getContentResolver()
                            .openOutputStream(Uri.parse(item.uri), "wt");
                    if (out != null) {
                        try {
                            TagEditor.copyFileTo(pendingTagBackup, out);
                        } finally {
                            out.close();
                        }
                    }
                } catch (Throwable ignored) {}
            }
            final String ferror = error;
            final RecoverableSecurityException frec = recoverable;
            ui.post(() -> {
                if (frec != null && Build.VERSION.SDK_INT >= 29) {
                    try {
                        startIntentSenderForResult(
                                frec.getUserAction().getActionIntent().getIntentSender(),
                                REQ_TAG_WRITE, null, 0, 0, 0);
                    } catch (Exception ex) {
                        Toast.makeText(this, Lang.tr("অনুমতির screen খোলা গেল না"),
                                Toast.LENGTH_LONG).show();
                        cleanupPendingTag();
                    }
                    return;
                }
                if (ferror != null) {
                    Toast.makeText(this, Lang.tr("Tag সেভ হয়নি, আসল ফাইল আগের মতোই আছে।\nকারণ: ")
                            + ferror, Toast.LENGTH_LONG).show();
                    cleanupPendingTag();
                    return;
                }
                // Success: sync MediaStore columns + rescan + refresh.
                try {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.MediaColumns.TITLE, values.get("title"));
                    cv.put(MediaStore.Audio.Media.ARTIST, values.get("artist"));
                    cv.put(MediaStore.Audio.Media.ALBUM, values.get("album"));
                    getContentResolver().update(Uri.parse(item.uri), cv, null, null);
                } catch (Exception ignored) {}
                item.title = values.get("title");
                item.artist = values.get("artist");
                item.album = values.get("album");
                Toast.makeText(this, Lang.tr("Tag সেভ হলো (ফাইলের ভেতরেই)"),
                        Toast.LENGTH_LONG).show();
                cleanupPendingTag();
                if (artAction == TagEditor.ART_SET
                        || artAction == TagEditor.ART_REMOVE) {
                    // Rescan + thumb eviction + notification/widget/
                    // now-playing refresh (callback reloads library).
                    artEditor().notifyArtChanged(item,
                            artAction == TagEditor.ART_REMOVE ? null : artJpeg,
                            artAction == TagEditor.ART_REMOVE);
                } else {
                    if (item.path != null && !item.path.isEmpty()) {
                        try {
                            MediaScannerConnection.scanFile(this,
                                    new String[]{item.path}, null, null);
                        } catch (Exception ignored) {}
                    }
                    loadLibraries();
                }
            });
        }).start();
    }

    private void cleanupPendingTag() {
        if (pendingTagTemp != null) {
            try { pendingTagTemp.delete(); } catch (Exception ignored) {}
        }
        if (pendingTagBackup != null) {
            try { pendingTagBackup.delete(); } catch (Exception ignored) {}
        }
        pendingTagItem = null;
        pendingTagTemp = null;
        pendingTagValues = null;
        pendingArtAction = TagEditor.ART_KEEP;
        pendingArtJpeg = null;
        pendingArtWidth = 0;
        pendingArtHeight = 0;
        pendingTagBackup = null;
        tagBackupMade = false;
    }

    private void applyMetadataEdit(MediaItem item, String title, String artist) {
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.MediaColumns.TITLE, title);
        if (!item.isVideo) cv.put(MediaStore.Audio.Media.ARTIST, artist);
        Uri uri = Uri.parse(item.uri);
        try {
            int rows = getContentResolver().update(uri, cv, null, null);
            if (rows > 0) {
                item.title = title;
                item.artist = artist;
                Toast.makeText(this, Lang.tr("তথ্য বদল হলো "), Toast.LENGTH_SHORT).show();
                refreshDisplay();
            } else {
                Toast.makeText(this, Lang.tr("তথ্য বদলানো গেল না (এই ফাইলে অনুমতি নেই)"),
                        Toast.LENGTH_LONG).show();
            }
        } catch (RecoverableSecurityException e) {
            if (Build.VERSION.SDK_INT >= 29) {
                pendingEditItem = item;
                pendingEditTitle = title;
                pendingEditArtist = artist;
                try {
                    startIntentSenderForResult(
                            e.getUserAction().getActionIntent().getIntentSender(),
                            REQ_EDIT, null, 0, 0, 0);
                } catch (Exception ex) {
                    Toast.makeText(this, Lang.tr("অনুমতির screen খোলা গেল না"), Toast.LENGTH_LONG).show();
                }
            }
        } catch (Exception e) {
            Toast.makeText(this, Lang.tr("তথ্য বদলানো গেল না: ") + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (FileOps.handleResult(this, requestCode, resultCode)) {
            loadLibraries();
            return;
        }
        if (artEditor != null && artEditor.handleResult(requestCode, resultCode, data)) {
            return;
        }
        if (requestCode == REQ_TAG_WRITE && pendingTagItem != null) {
            if (resultCode == RESULT_OK) doTagReplace();
            else {
                Toast.makeText(this, Lang.tr("অনুমতি দেওয়া হয়নি, tag বদল হয়নি"),
                        Toast.LENGTH_LONG).show();
                cleanupPendingTag();
            }
            return;
        }
        if (requestCode == REQ_EDIT && pendingEditItem != null) {
            MediaItem item = pendingEditItem;
            String t = pendingEditTitle, a = pendingEditArtist;
            pendingEditItem = null;
            if (resultCode == RESULT_OK) applyMetadataEdit(item, t, a);
            else Toast.makeText(this, Lang.tr("অনুমতি দেওয়া হয়নি, তথ্য বদল হয়নি"),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void loadHistory() {
        SharedPreferences p = getSharedPreferences("online", MODE_PRIVATE);
        String raw = p.getString("history", "");
        history = new ArrayList<>();
        if (raw != null && !raw.isEmpty()) {
            for (String s : raw.split("\n")) if (!s.trim().isEmpty()) history.add(s.trim());
        }
    }

    private void saveHistory() {
        StringBuilder sb = new StringBuilder();
        for (String s : history) sb.append(s).append("\n");
        getSharedPreferences("online", MODE_PRIVATE).edit()
                .putString("history", sb.toString()).apply();
    }

    // ---------- Permissions ----------
    private boolean hasMediaPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            return checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO)
                    == PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestMediaPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_AUDIO}, REQ_MEDIA);
        } else {
            requestPermissions(new String[]{
                    Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_MEDIA);
        }
    }

    private void requestNotifPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_MEDIA) {
            if (hasMediaPermission()) {
                permPage.setVisibility(View.GONE);
                loadLibraries();
            } else {
                permPage.setVisibility(View.VISIBLE);
                Toast.makeText(this,
                        Lang.tr("Permission ছাড়া ফোনের ভিডিও/গান দেখানো যাবে না। অনলাইন link তবু চলবে।"),
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    // ---------- Library scan ----------
    private void loadLibraries() {
        new Thread(() -> {
            ArrayList<MediaItem> v = new ArrayList<>();
            ArrayList<MediaItem> m = new ArrayList<>();
            ArrayList<Genre> g = new ArrayList<>();
            try { v = scanVideos(); } catch (Throwable ignored) {}
            try { m = scanMusic(); } catch (Throwable ignored) {}
            try { g = scanGenres(); } catch (Throwable ignored) {}
            final ArrayList<MediaItem> fv = v, fm = m;
            final ArrayList<Genre> fg = g;
            ui.post(() -> {
                if (isFinishing()) return;
                allVideos = fv;
                allMusic = fm;
                genres = fg;
                try { refreshDisplay(); } catch (Throwable ignored) {}
            });
        }).start();
    }

    private ArrayList<MediaItem> scanVideos() {
        ArrayList<MediaItem> out = new ArrayList<>();
        String[] proj = {MediaStore.Video.Media._ID, MediaStore.Video.Media.TITLE,
                MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.DATE_ADDED, MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
                MediaStore.Video.Media.DATA, MediaStore.Video.Media.MIME_TYPE,
                MediaStore.Video.Media.DISPLAY_NAME};
        Cursor c = null;
        try {
            c = getContentResolver().query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    proj, null, null, MediaStore.Video.Media.DATE_ADDED + " DESC");
            if (c != null) {
                while (c.moveToNext()) {
                    long id = c.getLong(0);
                    Uri uri = ContentUris.withAppendedId(
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id);
                    MediaItem m = new MediaItem(uri.toString(), c.getString(1), "",
                            c.getLong(2), c.getLong(3), 0, true);
                    m.id = id;
                    m.dateAdded = c.getLong(4);
                    m.folder = c.isNull(5) ? "" : c.getString(5);
                    m.path = c.isNull(6) ? "" : c.getString(6);
                    m.mime = c.isNull(7) ? "" : c.getString(7);
                    m.displayName = c.isNull(8) ? "" : c.getString(8);
                    out.add(m);
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    private ArrayList<MediaItem> scanMusic() {
        ArrayList<MediaItem> out = new ArrayList<>();
        String[] proj = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DATE_ADDED,
                MediaStore.Audio.Media.BUCKET_DISPLAY_NAME, MediaStore.Audio.Media.DATA,
                MediaStore.Audio.Media.MIME_TYPE,
                MediaStore.Audio.Media.DISPLAY_NAME};
        Cursor c = null;
        try {
            c = getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    proj, MediaStore.Audio.Media.IS_MUSIC + "!=0", null,
                    MediaStore.Audio.Media.DATE_ADDED + " DESC");
            if (c != null) {
                while (c.moveToNext()) {
                    long id = c.getLong(0);
                    Uri uri = ContentUris.withAppendedId(
                            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id);
                    String artist = c.getString(2);
                    if (artist == null || artist.contains("<unknown>")) artist = Lang.tr("অজানা শিল্পী");
                    MediaItem m = new MediaItem(uri.toString(), c.getString(1), artist,
                            c.getLong(3), c.getLong(5), c.getLong(4), false);
                    m.id = id;
                    m.album = c.isNull(6) ? "" : c.getString(6);
                    if (m.album.contains("<unknown>")) m.album = "";
                    m.dateAdded = c.getLong(7);
                    m.folder = c.isNull(8) ? "" : c.getString(8);
                    m.path = c.isNull(9) ? "" : c.getString(9);
                    m.mime = c.isNull(10) ? "" : c.getString(10);
                    m.displayName = c.isNull(11) ? "" : c.getString(11);
                    out.add(m);
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    private ArrayList<Genre> scanGenres() {
        ArrayList<Genre> out = new ArrayList<>();
        Cursor c = null;
        try {
            c = getContentResolver().query(MediaStore.Audio.Genres.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.Audio.Genres._ID, MediaStore.Audio.Genres.NAME},
                    null, null, null);
            if (c != null) {
                while (c.moveToNext()) {
                    String name = c.getString(1);
                    if (name == null || name.trim().isEmpty()) continue;
                    Genre g = new Genre();
                    g.id = c.getLong(0);
                    g.name = name;
                    out.add(g);
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    private void updateNowBar() {
        PlaybackService s = PlaybackService.get();
        MediaItem item = s == null ? null : s.currentItem();
        if (item == null) {
            nowBar.setVisibility(View.GONE);
            return;
        }
        nowBar.setVisibility(View.VISIBLE);
        nowTitle.setText(item.title);
        Ui.setPlayIcon(nowToggle, s.isPlaying(), Lang.t("play"), Lang.t("pause"));
    }

    // ---------- Adapters ----------
    private class MediaAdapter extends BaseAdapter {
        @Override public int getCount() { return groupMode ? groups.size() : display.size(); }
        @Override public Object getItem(int pos) {
            return groupMode ? groups.get(pos) : display.get(pos);
        }
        @Override public long getItemId(int pos) { return pos; }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            LinearLayout row;
            ImageView thumb, badge;
            FrameLayout thumbWrap;
            TextView title, sub;
            if (convert instanceof LinearLayout) {
                row = (LinearLayout) convert;
                thumbWrap = (FrameLayout) row.getChildAt(0);
                thumb = (ImageView) thumbWrap.getChildAt(0);
                badge = (ImageView) thumbWrap.getChildAt(1);
                LinearLayout texts = (LinearLayout) row.getChildAt(1);
                title = (TextView) texts.getChildAt(0);
                sub = (TextView) texts.getChildAt(1);
            } else {
                row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Ui.dp(MainActivity.this, 10), Ui.dp(MainActivity.this, 10),
                        Ui.dp(MainActivity.this, 10), Ui.dp(MainActivity.this, 10));
                row.setBackground(Ui.card(MainActivity.this, Ui.SURFACE, 14));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                rlp.bottomMargin = Ui.dp(MainActivity.this, 8);
                row.setLayoutParams(rlp);
                thumb = new ImageView(MainActivity.this);
                thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                thumb.setBackground(Ui.rounded(Ui.SURFACE2, 10, MainActivity.this));
                thumbWrap = new FrameLayout(MainActivity.this);
                thumbWrap.addView(thumb, new FrameLayout.LayoutParams(-1, -1));
                badge = Ui.selectionBadge(MainActivity.this);
                FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                        Ui.dp(MainActivity.this, 26), Ui.dp(MainActivity.this, 26),
                        Gravity.TOP | Gravity.END);
                blp.topMargin = Ui.dp(MainActivity.this, 4);
                blp.setMarginEnd(Ui.dp(MainActivity.this, 4));
                thumbWrap.addView(badge, blp);
                row.addView(thumbWrap, new LinearLayout.LayoutParams(
                        Ui.dp(MainActivity.this, 104), Ui.dp(MainActivity.this, 58)));
                LinearLayout texts = new LinearLayout(MainActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.setPadding(Ui.dp(MainActivity.this, 12), 0, 0, 0);
                title = Ui.text(MainActivity.this, "", 16, Ui.TEXT, true);
                title.setMaxLines(1);
                title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                sub = Ui.text(MainActivity.this, "", 13, Ui.MUTED, false);
                texts.addView(title);
                texts.addView(sub);
                row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
            }
            boolean video = isVideoTab();
            LinearLayout.LayoutParams tlp = (LinearLayout.LayoutParams) thumbWrap.getLayoutParams();
            tlp.width = Ui.dp(MainActivity.this, video ? 104 : 56);
            tlp.height = Ui.dp(MainActivity.this, video ? 58 : 56);
            thumbWrap.setLayoutParams(tlp);

            if (groupMode) {
                Ui.updateSelectionBadge(badge, false, false);
                row.setBackground(Ui.card(MainActivity.this, Ui.SURFACE, 14));
                if (pos >= groups.size()) return row;
                Group g = groups.get(pos);
                title.setText(g.name);
                sub.setText(g.count + (video ? Lang.tr("টি ভিডিও") : Lang.tr("টি গান"))
                        + Lang.tr("  •  লম্বা চাপে আরো option"));
                if (g.thumb != null) loadThumb(thumb, g.thumb);
                else { thumb.setTag(null); thumb.setImageBitmap(null); }
                return row;
            }
            if (pos >= display.size()) return row;
            MediaItem item = display.get(pos);
            boolean selected = selectionMode && selectedUris.contains(item.uri);
            Ui.updateSelectionBadge(badge, selectionMode, selected);
            row.setBackground(Ui.card(MainActivity.this,
                    selected ? Ui.tint(Ui.ACCENT, 44) : Ui.SURFACE, 14));
            boolean fav = store.isFavorite(item.uri);
            title.setText(item.title);
            if (item.isVideo) {
                String s = Ui.fmtTime(item.durationMs)
                        + (item.sizeBytes > 0 ? "  •  " + Ui.fmtSize(item.sizeBytes) : "");
                int resume = store.resumePos(item.uri);
                if (resume > 5000 && item.durationMs > 0) {
                    s += " • " + Ui.fmtTime(resume) + Lang.tr(" থেকে");
                }
                sub.setText(s);
            } else {
                sub.setText((fav ? Lang.t("favorites") + "  \u00b7  " : "")
                        + item.artist + "  \u00b7  " + Ui.fmtTime(item.durationMs));
            }
            loadThumb(thumb, item);
            return row;
        }
    }

    private class GridAdapter extends BaseAdapter {
        @Override public int getCount() { return groupMode ? 0 : display.size(); }
        @Override public Object getItem(int pos) { return display.get(pos); }
        @Override public long getItemId(int pos) { return pos; }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            LinearLayout cell;
            ImageView thumb, badge;
            TextView title;
            if (convert instanceof LinearLayout) {
                cell = (LinearLayout) convert;
                FrameLayout wrap = (FrameLayout) cell.getChildAt(0);
                thumb = (ImageView) wrap.getChildAt(0);
                badge = (ImageView) wrap.getChildAt(1);
                title = (TextView) cell.getChildAt(1);
            } else {
                cell = new LinearLayout(MainActivity.this);
                cell.setOrientation(LinearLayout.VERTICAL);
                thumb = new ImageView(MainActivity.this);
                thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                thumb.setBackground(Ui.rounded(Ui.SURFACE2, 10, MainActivity.this));
                FrameLayout wrap = new FrameLayout(MainActivity.this);
                wrap.addView(thumb, new FrameLayout.LayoutParams(-1, -1));
                badge = Ui.selectionBadge(MainActivity.this);
                FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                        Ui.dp(MainActivity.this, 26), Ui.dp(MainActivity.this, 26),
                        Gravity.TOP | Gravity.END);
                blp.topMargin = Ui.dp(MainActivity.this, 4);
                blp.setMarginEnd(Ui.dp(MainActivity.this, 4));
                wrap.addView(badge, blp);
                cell.addView(wrap, new LinearLayout.LayoutParams(-1, Ui.dp(MainActivity.this, 72)));
                title = Ui.text(MainActivity.this, "", 12, Ui.TEXT, false);
                title.setMaxLines(1);
                title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                title.setPadding(0, Ui.dp(MainActivity.this, 4), 0, 0);
                cell.addView(title);
            }
            if (pos < display.size()) {
                MediaItem item = display.get(pos);
                boolean selected = selectionMode && selectedUris.contains(item.uri);
                Ui.updateSelectionBadge(badge, selectionMode, selected);
                cell.setBackground(selected
                        ? Ui.rounded(Ui.tint(Ui.ACCENT, 44), 12, MainActivity.this)
                        : null);
                title.setText(item.title);
                loadThumb(thumb, item);
            }
            return cell;
        }
    }

    private Bitmap retrieverFrame(MediaItem item) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(this, Uri.parse(item.uri));
            Bitmap f = r.getFrameAtTime(1000000,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (f == null) {
                f = r.getFrameAtTime(0,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            }
            if (f != null && (f.getWidth() != 320 || f.getHeight() != 180)) {
                Bitmap scaled = Bitmap.createScaledBitmap(f, 320, 180, true);
                if (scaled != f) f.recycle();
                return scaled;
            }
            return f;
        } catch (Throwable t) {
            return null;
        } finally {
            try { r.release(); } catch (Exception ignored) {}
        }
    }

    /** Styled placeholder: surface, play mark, format badge. */
    private Bitmap placeholderThumb(MediaItem item) {
        try {
            Bitmap b = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(Ui.SURFACE2);
            c.drawRect(0, 0, 320, 180, paint);
            paint.setColor(Ui.ACCENT);
            Path tri = new Path();
            tri.moveTo(140, 62);
            tri.lineTo(140, 118);
            tri.lineTo(188, 90);
            tri.close();
            c.drawPath(tri, paint);
            String name = item.displayName == null || item.displayName.isEmpty()
                    ? item.title : item.displayName;
            String badge = HevcRoute.nameHintsHevc(name) ? "HEVC"
                    : HevcRoute.extension(name).toUpperCase(java.util.Locale.US);
            if (badge.isEmpty()) badge = "VIDEO";
            paint.setColor(Ui.MUTED);
            paint.setTextSize(26f);
            paint.setTextAlign(Paint.Align.CENTER);
            c.drawText(badge, 160, 158, paint);
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    private void loadThumb(final ImageView iv, final MediaItem item) {
        String key = item.uri;
        iv.setTag(key);
        Bitmap cached = thumbCache.get(key);
        if (cached != null) {
            iv.setImageBitmap(cached);
            return;
        }
        iv.setImageBitmap(null);
        thumbPool.execute(() -> {
            Bitmap b = null;
            try {
                if (item.isVideo) {
                    if (Build.VERSION.SDK_INT >= 29) {
                        try {
                            b = getContentResolver().loadThumbnail(Uri.parse(item.uri),
                                    new Size(320, 180), null);
                        } catch (Exception ignored) { b = null; }
                    }
                    // v3.6.2: HEVC MKV often has no system thumbnail.
                    // Try a real frame, else a styled placeholder -
                    // never the broken-image look.
                    if (b == null) b = retrieverFrame(item);
                    if (b == null) b = placeholderThumb(item);
                } else if (item.albumId > 0) {
                    Uri art = Uri.parse("content://media/external/audio/albumart/" + item.albumId);
                    InputStream in = getContentResolver().openInputStream(art);
                    if (in != null) {
                        Bitmap full = BitmapFactory.decodeStream(in);
                        in.close();
                        if (full != null) b = Bitmap.createScaledBitmap(full, 160, 160, true);
                    }
                }
            } catch (Exception ignored) {}
            if (b != null) {
                final Bitmap fb = b;
                thumbCache.put(key, fb);
                ui.post(() -> {
                    if (key.equals(iv.getTag())) iv.setImageBitmap(fb);
                });
            }
        });
    }

    private class HistoryAdapter extends BaseAdapter {
        @Override public int getCount() { return history.size(); }
        @Override public Object getItem(int pos) { return history.get(pos); }
        @Override public long getItemId(int pos) { return pos; }
        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            TextView t;
            if (convert instanceof TextView) t = (TextView) convert;
            else {
                t = Ui.text(MainActivity.this, "", 14, Ui.TEXT, false);
                t.setPadding(Ui.dp(MainActivity.this, 10), Ui.dp(MainActivity.this, 12),
                        Ui.dp(MainActivity.this, 10), Ui.dp(MainActivity.this, 12));
                t.setBackground(Ui.rounded(Ui.SURFACE, 12, MainActivity.this));
            }
            t.setText(history.get(pos));
            t.setLayoutParams(new ListView.LayoutParams(-1, -2));
            return t;
        }
    }
}
