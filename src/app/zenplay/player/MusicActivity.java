package app.zenplay.player;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.media.audiofx.Virtualizer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;

/** Now-playing screen; playback lives in PlaybackService. */
public class MusicActivity extends Activity {
    private static final int REQ_LRC = 71;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private ImageView art;
    private TextView title, artist, curTime, totalTime, empty;
    private SeekBar seek;
    private android.widget.ImageButton playBtn, shuffleBtn, repeatBtn, favBtn, lyricsBtn;
    private ListView lyricsList;
    private boolean seeking = false;
    private String shownUri = null;
    private String builtSignature = "";
    private Store store;
    private AlbumArtEditor artEditor;

    private static class LyricLine { long time; String text; }
    private final ArrayList<LyricLine> lyrics = new ArrayList<>();
    private int lyricIndex = -1;
    private boolean lyricsShown = false;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            refresh();
            ui.postDelayed(this, 500);
        }
    };

    /** Hardware volume keys go past 100% into boost (v3.6),
     *  same shared level as the video players. */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP
                || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            int percent = VolumeBoost.adjust(this,
                    keyCode == KeyEvent.KEYCODE_VOLUME_UP ? 1 : -1);
            PlaybackService svc = PlaybackService.get();
            if (svc != null) svc.applyVolumeBoost();
            Toast.makeText(this,
                    Lang.t(percent > 100 ? "volume_boost" : "volume")
                            + " " + percent + "%",
                    Toast.LENGTH_SHORT).show();
            if (VolumeBoost.consumeWarning(this, percent)) {
                Toast.makeText(this, Lang.t("volume_boost_warning"),
                        Toast.LENGTH_LONG).show();
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.install(this);
        Ui.init(this);
        Ui.applyDirection(this);
        builtSignature = Ui.themeSignature(this);
        store = new Store(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setPadding(Ui.dp(this, 22), Ui.dp(this, 18), Ui.dp(this, 22), Ui.dp(this, 22));
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        scroll.addView(root);

        android.widget.ImageButton back = Ui.iconButton(this, R.drawable.ic_back, Lang.t("back"));
        back.setOnClickListener(v -> finish());
        android.widget.ImageButton moreBtn = Ui.iconButton(this, R.drawable.ic_more, Lang.t("more"));
        moreBtn.setOnClickListener(v -> showMorePanel());
        LinearLayout top = new LinearLayout(this);
        top.addView(back);
        View topSpacer = new View(this);
        top.addView(topSpacer, new LinearLayout.LayoutParams(0, 1, 1));
        top.addView(moreBtn);
        root.addView(top, new LinearLayout.LayoutParams(-1, -2));

        empty = Ui.text(this, Lang.t("no_song"), 16, Ui.MUTED, false);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(0, Ui.dp(this, 40), 0, 0);
        root.addView(empty);

        art = new ImageView(this);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setBackground(Ui.rounded(Ui.SURFACE2, 18, this));
        int artSize = Ui.dp(this, 260);
        LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(artSize, artSize);
        artLp.topMargin = Ui.dp(this, 20);
        root.addView(art, artLp);

        lyricsList = new ListView(this);
        lyricsList.setDivider(null);
        lyricsList.setAdapter(new LyricsAdapter());
        lyricsList.setVisibility(View.GONE);
        LinearLayout.LayoutParams lyrLp = new LinearLayout.LayoutParams(-1, Ui.dp(this, 260));
        lyrLp.topMargin = Ui.dp(this, 20);
        root.addView(lyricsList, lyrLp);

        title = Ui.text(this, "", 22, Ui.TEXT, true);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, Ui.dp(this, 18), 0, 0);
        root.addView(title);
        artist = Ui.text(this, "", 16, Ui.MUTED, false);
        artist.setGravity(Gravity.CENTER);
        artist.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 14));
        root.addView(artist);

        seek = new SeekBar(this);
        Ui.styleSeek(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser) curTime.setText(Ui.fmtTime(p));
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { seeking = true; }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                seeking = false;
                PlaybackService s = PlaybackService.get();
                if (s != null) s.seekTo(sb.getProgress());
            }
        });
        root.addView(seek, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout times = new LinearLayout(this);
        times.setOrientation(LinearLayout.HORIZONTAL);
        curTime = Ui.text(this, "0:00", 14, Ui.MUTED, false);
        totalTime = Ui.text(this, "0:00", 14, Ui.MUTED, false);
        totalTime.setGravity(Gravity.END);
        times.addView(curTime, new LinearLayout.LayoutParams(0, -2, 1));
        times.addView(totalTime, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(times);

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);
        controls.setPadding(0, Ui.dp(this, 16), 0, 0);
        shuffleBtn = Ui.iconButton(this, R.drawable.ic_shuffle, Lang.t("shuffle"));
        shuffleBtn.setOnClickListener(v -> {
            PlaybackService s = PlaybackService.get();
            if (s != null) s.setShuffle(!s.isShuffle());
            refresh();
        });
        android.widget.ImageButton prev = Ui.iconButton(this, R.drawable.ic_prev, Lang.t("prev"));
        prev.setOnClickListener(v -> { PlaybackService s = PlaybackService.get(); if (s != null) s.prev(); });
        playBtn = Ui.bigPlayButton(this, Lang.t("pause"));
        playBtn.setOnClickListener(v -> {
            PlaybackService s = PlaybackService.get();
            if (s != null) s.toggle();
            ui.postDelayed(this::refresh, 120);
        });
        android.widget.ImageButton next = Ui.iconButton(this, R.drawable.ic_next, Lang.t("next"));
        next.setOnClickListener(v -> { PlaybackService s = PlaybackService.get(); if (s != null) s.next(false); });
        repeatBtn = Ui.iconButton(this, R.drawable.ic_repeat, Lang.t("repeat"));
        repeatBtn.setOnClickListener(v -> {
            PlaybackService s = PlaybackService.get();
            if (s != null) s.cycleRepeat();
            refresh();
        });
        controls.addView(shuffleBtn);
        addSpacer(controls, 8);
        controls.addView(prev);
        addSpacer(controls, 8);
        controls.addView(playBtn);
        addSpacer(controls, 8);
        controls.addView(next);
        addSpacer(controls, 8);
        controls.addView(repeatBtn);
        root.addView(controls);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER);
        row2.setPadding(0, Ui.dp(this, 14), 0, 0);
        favBtn = Ui.iconButton(this, R.drawable.ic_star, Lang.t("favorites"));
        favBtn.setOnClickListener(v -> {
            PlaybackService s = PlaybackService.get();
            MediaItem item = s == null ? null : s.currentItem();
            if (item != null) {
                boolean now = store.toggleFavorite(item.uri);
                Toast.makeText(this, now ? Lang.tr("পছন্দে যোগ হলো ") : Lang.tr("পছন্দ থেকে সরানো হলো"),
                        Toast.LENGTH_SHORT).show();
                refresh();
            }
        });
        android.widget.ImageButton queueBtn = Ui.iconButton(this, R.drawable.ic_queue, Lang.t("queue"));
        queueBtn.setOnClickListener(v -> showQueue());
        lyricsBtn = Ui.iconButton(this, R.drawable.ic_lyrics, Lang.t("lyrics"));
        lyricsBtn.setOnClickListener(v -> toggleLyrics());
        row2.addView(favBtn);
        addSpacer(row2, 8);
        row2.addView(queueBtn);
        addSpacer(row2, 8);
        row2.addView(lyricsBtn);
        root.addView(row2);

        LinearLayout row3 = new LinearLayout(this);
        row3.setOrientation(LinearLayout.HORIZONTAL);
        row3.setGravity(Gravity.CENTER);
        row3.setPadding(0, Ui.dp(this, 10), 0, 0);
        android.widget.ImageButton eqBtn = Ui.iconButton(this, R.drawable.ic_eq, Lang.t("equalizer"));
        eqBtn.setOnClickListener(v -> showEqualizer());
        android.widget.ImageButton sleepBtn = Ui.iconButton(this, R.drawable.ic_timer, Lang.t("sleep"));
        sleepBtn.setOnClickListener(v -> showSleep());
        android.widget.ImageButton spBtn = Ui.iconButton(this, R.drawable.ic_speed, Lang.t("speed_pitch"));
        spBtn.setOnClickListener(v -> showSpeedPitch());
        android.widget.ImageButton abBtn = Ui.iconButton(this, R.drawable.ic_ab, Lang.t("ab_repeat"));
        abBtn.setOnClickListener(v -> showAbDialog());
        row3.addView(eqBtn);
        addSpacer(row3, 8);
        row3.addView(sleepBtn);
        addSpacer(row3, 8);
        row3.addView(spBtn);
        addSpacer(row3, 8);
        row3.addView(abBtn);
        root.addView(row3);

        TextView note = Ui.text(this,
                Lang.tr("গান ব্যাকগ্রাউন্ডে চলবে — app বন্ধ করলেও, screen off থাকলেও।\nNotification / lock screen থেকে নিয়ন্ত্রণ করা যাবে।"),
                13, Ui.MUTED, false);
        note.setGravity(Gravity.CENTER);
        note.setPadding(0, Ui.dp(this, 20), 0, 0);
        root.addView(note);

        setContentView(scroll);
    }

    private void addSpacer(LinearLayout parent, int dp) {
        View sp = new View(this);
        parent.addView(sp, new LinearLayout.LayoutParams(Ui.dp(this, dp), 1));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!Ui.themeSignature(this).equals(builtSignature)) {
            recreate();
            return;
        }
        PlaybackService s = PlaybackService.get();
        if (s != null) s.setListener(() -> ui.post(this::refresh));
        ui.post(ticker);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(ticker);
        PlaybackService s = PlaybackService.get();
        if (s != null) s.setListener(null);
        super.onPause();
    }

    private void refresh() {
        PlaybackService s = PlaybackService.get();
        MediaItem item = s == null ? null : s.currentItem();
        boolean has = item != null;
        empty.setVisibility(has ? View.GONE : View.VISIBLE);
        art.setVisibility(has && !lyricsShown ? View.VISIBLE : View.GONE);
        lyricsList.setVisibility(has && lyricsShown ? View.VISIBLE : View.GONE);
        if (!has) return;
        if (!item.uri.equals(shownUri)) {
            shownUri = item.uri;
            title.setText(item.title);
            artist.setText(item.artist);
            loadArt(item);
            autoLoadLyrics(item);
        }
        int dur = s.getDuration();
        int pos = s.getPosition();
        if (dur > 0) {
            seek.setMax(dur);
            totalTime.setText(Ui.fmtTime(dur));
        }
        if (!seeking) {
            seek.setProgress(pos);
            curTime.setText(Ui.fmtTime(pos));
        }
        Ui.setPlayIcon(playBtn, s.isPlaying(), Lang.t("play"), Lang.t("pause"));
        shuffleBtn.setColorFilter(s.isShuffle() ? Ui.ACCENT : Ui.TEXT);
        int rm = s.getRepeatMode();
        repeatBtn.setImageResource(rm == 2 ? R.drawable.ic_repeat_one : R.drawable.ic_repeat);
        repeatBtn.setColorFilter(rm != 0 ? Ui.ACCENT : Ui.TEXT);
        repeatBtn.setContentDescription(rm == 2 ? "Repeat one" : Lang.t("repeat"));
        favBtn.setColorFilter(store.isFavorite(item.uri) ? Ui.ACCENT : Ui.TEXT);
        lyricsBtn.setColorFilter(lyricsShown ? Ui.ACCENT : Ui.TEXT);
        updateLyricHighlight(pos);
    }

    private void loadArt(final MediaItem item) {
        art.setImageBitmap(null);
        if (item.albumId <= 0) return;
        new Thread(() -> {
            try {
                Uri uri = Uri.parse("content://media/external/audio/albumart/" + item.albumId);
                InputStream in = getContentResolver().openInputStream(uri);
                if (in != null) {
                    final Bitmap b = BitmapFactory.decodeStream(in);
                    in.close();
                    if (b != null) ui.post(() -> {
                        if (item.uri.equals(shownUri)) art.setImageBitmap(b);
                    });
                }
            } catch (Exception ignored) {}
        }).start();
    }


    // ---------- More panel + album art (v2.7) ----------
    private AlbumArtEditor artEditor() {
        if (artEditor == null) {
            artEditor = new AlbumArtEditor(this, (item, jpeg, removed) -> {
                // Show the new picture at once; MediaStore rescan
                // catches up for lists/notification/widget.
                if (item.uri.equals(shownUri)) {
                    if (removed || jpeg == null) {
                        art.setImageBitmap(null);
                    } else {
                        Bitmap b = BitmapFactory.decodeByteArray(
                                jpeg, 0, jpeg.length);
                        if (b != null) art.setImageBitmap(b);
                    }
                }
            });
        }
        return artEditor;
    }

    private void showMorePanel() {
        PlaybackService s = PlaybackService.get();
        final MediaItem item = s == null ? null : s.currentItem();
        if (item == null) {
            Toast.makeText(this, Lang.tr("আগে একটা গান চালান"), Toast.LENGTH_SHORT).show();
            return;
        }
        ArrayList<Ui.PanelItem> items = new ArrayList<>();
        items.add(new Ui.PanelItem(R.drawable.ic_image,
                Lang.t("set_album_art"), null, false, false,
                () -> artEditor().showStandalone(item)));
        if (!FileOps.isNetwork(item.uri)) {
            items.add(new Ui.PanelItem(R.drawable.ic_rename, Lang.t("rename"),
                    null, false, false,
                    () -> FileOps.showRename(this, item,
                            (ok, name, path, uri) -> refresh())));
            items.add(new Ui.PanelItem(R.drawable.ic_folder, Lang.t("open_folder"),
                    null, false, false, () -> FileOps.openFolder(this, item)));
            items.add(new Ui.PanelItem(R.drawable.ic_delete, Lang.t("delete"),
                    null, false, false, () -> {
                        PlaybackService sv = PlaybackService.get();
                        if (sv != null) sv.pause();
                        ArrayList<MediaItem> one = new ArrayList<>();
                        one.add(item);
                        // FileOps advances playback if the playing
                        // song was deleted.
                        FileOps.confirmDelete(this, one,
                                (deleted, failed) -> refresh());
                    }));
        }
        Ui.showSidePanel(this, Lang.t("more"), items);
    }

    // ---------- A-B repeat (v2.1) ----------
    private void showAbDialog() {
        final PlaybackService s = PlaybackService.get();
        if (s == null || s.currentItem() == null) {
            Toast.makeText(this, Lang.tr("আগে একটা গান চালান"), Toast.LENGTH_SHORT).show();
            return;
        }
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        labels.add(Lang.tr("এখনকার জায়গা A করুন (") + Ui.fmtTime(s.getPosition()) + ")");
        actions.add(() -> {
            s.setAbA(s.getPosition());
            Toast.makeText(this, Lang.tr("A বসানো হলো — এবার B বসান"), Toast.LENGTH_SHORT).show();
        });
        labels.add(Lang.tr("এখনকার জায়গা B করুন (") + Ui.fmtTime(s.getPosition()) + ")");
        actions.add(() -> {
            if (s.getAbA() < 0) {
                Toast.makeText(this, Lang.tr("আগে A বসান"), Toast.LENGTH_SHORT).show();
            } else if (s.getPosition() <= s.getAbA()) {
                Toast.makeText(this, Lang.tr("B, A-এর পরে হতে হবে"), Toast.LENGTH_LONG).show();
            } else {
                s.setAbB(s.getPosition());
                Toast.makeText(this, Lang.tr("A-B চালু: ") + Ui.fmtTime(s.getAbA())
                        + " → " + Ui.fmtTime(s.getAbB()), Toast.LENGTH_SHORT).show();
            }
        });
        if (s.getAbA() >= 0) {
            labels.add(Lang.tr("A-B বন্ধ করুন (এখন ")
                    + Ui.fmtTime(s.getAbA()) + " → "
                    + (s.getAbB() > s.getAbA() ? Ui.fmtTime(s.getAbB()) : Lang.tr("B বসানো হয়নি"))
                    + ")");
            actions.add(() -> {
                s.clearAb();
                Toast.makeText(this, Lang.tr("A-B Repeat বন্ধ"), Toast.LENGTH_SHORT).show();
            });
        }
        Ui.showSideChoice(this, Lang.tr("A-B Repeat (একই অংশ বারবার)"),
                R.drawable.ic_ab, labels.toArray(new String[0]), -1,
                which -> actions.get(which).run());
    }

    // ---------- Queue ----------
    private void showQueue() {
        PlaybackService s = PlaybackService.get();
        if (s == null || s.getQueue().isEmpty()) {
            Toast.makeText(this, Lang.tr("Queue খালি"), Toast.LENGTH_SHORT).show();
            return;
        }
        ListView list = new ListView(this);
        final BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() {
                PlaybackService sv = PlaybackService.get();
                return sv == null ? 0 : sv.getQueue().size();
            }
            @Override public Object getItem(int pos) { return PlaybackService.get().getQueue().get(pos); }
            @Override public long getItemId(int pos) { return pos; }
            @Override public View getView(int pos, View convert, ViewGroup parent) {
                PlaybackService sv = PlaybackService.get();
                ArrayList<MediaItem> q = sv.getQueue();
                TextView t;
                if (convert instanceof TextView) t = (TextView) convert;
                else {
                    t = Ui.text(MusicActivity.this, "", 15, Ui.TEXT, false);
                    t.setPadding(Ui.dp(MusicActivity.this, 16), Ui.dp(MusicActivity.this, 12),
                            Ui.dp(MusicActivity.this, 16), Ui.dp(MusicActivity.this, 12));
                }
                if (pos < q.size()) {
                    MediaItem m = q.get(pos);
                    boolean cur = pos == sv.getIndex();
                    t.setText((cur ? "" : (pos + 1) + ". ") + m.title + " — " + m.artist);
                    t.setTextColor(cur ? Ui.ACCENT : Ui.TEXT);
                }
                return t;
            }
        };
        list.setAdapter(adapter);
        android.app.Dialog dialog = Ui.dialog(this)
                .setTitle(Lang.tr("Queue (চাপ দিলে সেই গান, লম্বা চাপে সরান)"))
                .setView(list)
                .setPositiveButton(Lang.t("ok"), null)
                .create();
        list.setOnItemClickListener((parent, view, pos, id) -> {
            PlaybackService sv = PlaybackService.get();
            if (sv != null) sv.playAtIndex(pos);
            dialog.dismiss();
        });
        list.setOnItemLongClickListener((parent, view, pos, id) -> {
            PlaybackService sv = PlaybackService.get();
            if (sv != null) {
                if (pos == sv.getIndex()) {
                    Toast.makeText(this, Lang.tr("চলমান গান সরানো যাবে না"), Toast.LENGTH_SHORT).show();
                } else {
                    sv.removeFromQueue(pos);
                    adapter.notifyDataSetChanged();
                }
            }
            return true;
        });
        dialog.show();
    }

    // ---------- Lyrics ----------
    private void toggleLyrics() {
        if (!lyricsShown && lyrics.isEmpty()) {
            Ui.dialog(this)
                    .setTitle(Lang.tr("Lyrics"))
                    .setMessage(Lang.tr("এই গানের পাশে একই নামের .lrc ফাইল পাওয়া যায়নি।\n")
                            + Lang.tr("নিজে .lrc ফাইল বেছে দিতে পারেন।"))
                    .setPositiveButton(Lang.tr(".lrc ফাইল বাছুন"), (d, w) -> {
                        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        pick.setType("*/*");
                        pick.addCategory(Intent.CATEGORY_OPENABLE);
                        try { startActivityForResult(pick, REQ_LRC); }
                        catch (Exception e) {
                            Toast.makeText(this, Lang.tr("ফাইল বাছার app পাওয়া যায়নি"),
                                    Toast.LENGTH_LONG).show();
                        }
                    })
                    .setNegativeButton(Lang.t("cancel"), null)
                    .show();
            return;
        }
        lyricsShown = !lyricsShown;
        refresh();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (FileOps.handleResult(this, requestCode, resultCode)) {
            refresh();
            return;
        }
        if (artEditor != null && artEditor.handleResult(requestCode, resultCode, data)) {
            return;
        }
        if (requestCode == REQ_LRC && resultCode == RESULT_OK && data != null
                && data.getData() != null) {
            final Uri uri = data.getData();
            new Thread(() -> {
                ArrayList<LyricLine> parsed = new ArrayList<>();
                try {
                    InputStream in = getContentResolver().openInputStream(uri);
                    if (in != null) {
                        parsed = parseLrc(in);
                        in.close();
                    }
                } catch (Exception ignored) {}
                final ArrayList<LyricLine> fp = parsed;
                ui.post(() -> {
                    if (fp.isEmpty()) {
                        Toast.makeText(this, Lang.tr("এই ফাইল থেকে lyrics পড়া গেল না (.lrc দিন)"),
                                Toast.LENGTH_LONG).show();
                    } else {
                        lyrics.clear();
                        lyrics.addAll(fp);
                        lyricsShown = true;
                        lyricIndex = -1;
                        ((BaseAdapter) lyricsList.getAdapter()).notifyDataSetChanged();
                        refresh();
                    }
                });
            }).start();
        }
    }

    private void autoLoadLyrics(final MediaItem item) {
        lyrics.clear();
        lyricIndex = -1;
        if (lyricsList != null && lyricsList.getAdapter() != null) {
            ((BaseAdapter) lyricsList.getAdapter()).notifyDataSetChanged();
        }
        if (item.path == null || item.path.isEmpty()) return;
        new Thread(() -> {
            try {
                String base = item.path;
                int dot = base.lastIndexOf('.');
                if (dot > 0) base = base.substring(0, dot);
                File f = new File(base + ".lrc");
                if (f.exists() && f.canRead()) {
                    InputStream in = new FileInputStream(f);
                    ArrayList<LyricLine> parsed = parseLrc(in);
                    in.close();
                    if (!parsed.isEmpty()) {
                        ui.post(() -> {
                            if (item.uri.equals(shownUri)) {
                                lyrics.clear();
                                lyrics.addAll(parsed);
                                ((BaseAdapter) lyricsList.getAdapter()).notifyDataSetChanged();
                            }
                        });
                    }
                }
            } catch (Exception ignored) {}
        }).start();
    }

    private ArrayList<LyricLine> parseLrc(InputStream in) throws Exception {
        ArrayList<LyricLine> out = new ArrayList<>();
        BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        while ((line = br.readLine()) != null) {
            line = line.trim();
            // [mm:ss.xx] text  (possibly multiple time tags)
            ArrayList<Long> times = new ArrayList<>();
            while (line.startsWith("[")) {
                int close = line.indexOf(']');
                if (close < 0) break;
                String tag = line.substring(1, close);
                Long t = parseLrcTime(tag);
                if (t == null) break;
                times.add(t);
                line = line.substring(close + 1).trim();
            }
            if (!times.isEmpty()) {
                for (long t : times) {
                    LyricLine ll = new LyricLine();
                    ll.time = t;
                    ll.text = line.isEmpty() ? "\u00b7" : line;
                    out.add(ll);
                }
            }
        }
        Collections.sort(out, (a, b) -> Long.compare(a.time, b.time));
        return out;
    }

    private Long parseLrcTime(String tag) {
        try {
            String[] p = tag.split(":");
            if (p.length != 2) return null;
            long m = Long.parseLong(p[0].trim());
            double sec = Double.parseDouble(p[1].trim());
            return m * 60000 + Math.round(sec * 1000);
        } catch (Exception e) { return null; }
    }

    private void updateLyricHighlight(int pos) {
        if (!lyricsShown || lyrics.isEmpty()) return;
        int idx = -1;
        for (int i = 0; i < lyrics.size(); i++) {
            if (lyrics.get(i).time <= pos) idx = i;
            else break;
        }
        if (idx != lyricIndex) {
            lyricIndex = idx;
            ((BaseAdapter) lyricsList.getAdapter()).notifyDataSetChanged();
            if (idx >= 0) lyricsList.smoothScrollToPosition(Math.max(0, idx - 2));
        }
    }

    private class LyricsAdapter extends BaseAdapter {
        @Override public int getCount() { return lyrics.size(); }
        @Override public Object getItem(int pos) { return lyrics.get(pos); }
        @Override public long getItemId(int pos) { return pos; }
        @Override public View getView(int pos, View convert, ViewGroup parent) {
            TextView t;
            if (convert instanceof TextView) t = (TextView) convert;
            else {
                t = Ui.text(MusicActivity.this, "", 16, Ui.MUTED, false);
                t.setGravity(Gravity.CENTER);
                t.setPadding(Ui.dp(MusicActivity.this, 10), Ui.dp(MusicActivity.this, 7),
                        Ui.dp(MusicActivity.this, 10), Ui.dp(MusicActivity.this, 7));
            }
            t.setText(lyrics.get(pos).text);
            boolean cur = pos == lyricIndex;
            t.setTextColor(cur ? Ui.ACCENT : Ui.MUTED);
            t.setTextSize(cur ? 19 : 16);
            return t;
        }
    }

    // ---------- Equalizer / effects ----------
    private void showEqualizer() {
        PlaybackService s = PlaybackService.get();
        if (s == null || s.equalizer() == null) {
            Toast.makeText(this, Lang.tr("আগে একটা গান চালান, তারপর Equalizer খুলুন"),
                    Toast.LENGTH_LONG).show();
            return;
        }
        final Equalizer eq = s.equalizer();
        final BassBoost bass = s.bassBoost();
        final Virtualizer virt = s.virtualizer();

        ScrollView scroll = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 20), Ui.dp(this, 10));
        scroll.addView(box);

        CheckBox enable = new CheckBox(this);
        enable.setText(Lang.tr("Equalizer চালু"));
        try { enable.setChecked(eq.getEnabled()); } catch (Exception ignored) {}
        enable.setOnCheckedChangeListener((b, c) -> {
            try { eq.setEnabled(c); } catch (Exception ignored) {}
            s.saveEffectState();
        });
        box.addView(enable);

        final short[] presetIdx = {0};
        try { presetIdx[0] = eq.getCurrentPreset(); } catch (Exception ignored) {}
        Button presetBtn = Ui.button(this, Lang.tr("Preset: ") + presetName(eq, presetIdx[0]), false);
        presetBtn.setOnClickListener(v -> {
            try {
                short count = eq.getNumberOfPresets();
                if (count <= 0) return;
                presetIdx[0] = (short) ((presetIdx[0] + 1) % count);
                eq.usePreset(presetIdx[0]);
                eq.setEnabled(true);
                enable.setChecked(true);
                presetBtn.setText(Lang.tr("Preset: ") + presetName(eq, presetIdx[0]));
                s.saveEffectState();
                // Rebuild dialog to refresh band sliders
                showEqualizerRefresh(presetBtn);
            } catch (Exception ignored) {}
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
        plp.topMargin = Ui.dp(this, 10);
        plp.bottomMargin = Ui.dp(this, 6);
        box.addView(presetBtn, plp);

        try {
            short[] range = eq.getBandLevelRange();
            final int min = range[0], max = range[1];
            for (short b = 0; b < eq.getNumberOfBands(); b++) {
                final short band = b;
                int freq = 0;
                try { freq = eq.getCenterFreq(band) / 1000; } catch (Exception ignored) {}
                TextView label = Ui.text(this,
                        freq >= 1000 ? (freq / 1000) + " kHz" : freq + " Hz", 13, Ui.TEXT, false);
                box.addView(label);
                SeekBar sb = new SeekBar(this);
                    Ui.styleSeek(sb);
                sb.setMax(max - min);
                try { sb.setProgress(eq.getBandLevel(band) - min); } catch (Exception ignored) {}
                sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                    @Override public void onProgressChanged(SeekBar bar, int p, boolean fromUser) {
                        if (!fromUser) return;
                        try {
                            eq.setBandLevel(band, (short) (p + min));
                            eq.setEnabled(true);
                            enable.setChecked(true);
                        } catch (Exception ignored) {}
                    }
                    @Override public void onStartTrackingTouch(SeekBar bar) {}
                    @Override public void onStopTrackingTouch(SeekBar bar) { s.saveEffectState(); }
                });
                box.addView(sb);
            }
        } catch (Exception ignored) {}

        if (bass != null) {
            TextView label = Ui.text(this, Lang.tr("Bass Boost"), 14, Ui.TEXT, true);
            label.setPadding(0, Ui.dp(this, 12), 0, 0);
            box.addView(label);
            SeekBar sb = new SeekBar(this);
                    Ui.styleSeek(sb);
            sb.setMax(1000);
            try { sb.setProgress(bass.getRoundedStrength()); } catch (Exception ignored) {}
            sb.setOnSeekBarChangeListener(effectListener(p -> {
                try {
                    if (bass.getStrengthSupported()) bass.setStrength((short) p);
                    bass.setEnabled(p > 0);
                } catch (Exception ignored) {}
            }, s));
            box.addView(sb);
        }
        if (virt != null) {
            TextView label = Ui.text(this, Lang.tr("Virtualizer (surround ভাব)"), 14, Ui.TEXT, true);
            label.setPadding(0, Ui.dp(this, 12), 0, 0);
            box.addView(label);
            SeekBar sb = new SeekBar(this);
                    Ui.styleSeek(sb);
            sb.setMax(1000);
            try { sb.setProgress(virt.getRoundedStrength()); } catch (Exception ignored) {}
            sb.setOnSeekBarChangeListener(effectListener(p -> {
                try {
                    if (virt.getStrengthSupported()) virt.setStrength((short) p);
                    virt.setEnabled(p > 0);
                } catch (Exception ignored) {}
            }, s));
            box.addView(sb);
        }

        Ui.dialog(this)
                .setTitle(Lang.tr("Equalizer"))
                .setView(scroll)
                .setPositiveButton(Lang.t("ok"), (d, w) -> s.saveEffectState())
                .show();
    }

    private void showEqualizerRefresh(Button btn) {
        // Band sliders refresh next time the dialog opens; preset name already updated.
        Toast.makeText(this, Lang.tr("Preset বদল হলো — band দেখতে dialog আবার খুলুন"),
                Toast.LENGTH_SHORT).show();
    }

    private String presetName(Equalizer eq, short idx) {
        try {
            if (idx < 0 || idx >= eq.getNumberOfPresets()) return "Custom";
            return eq.getPresetName(idx);
        } catch (Exception e) { return "Custom"; }
    }

    private interface IntAction { void run(int v); }

    private SeekBar.OnSeekBarChangeListener effectListener(IntAction action, PlaybackService s) {
        return new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int p, boolean fromUser) {
                if (fromUser) action.run(p);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) { s.saveEffectState(); }
        };
    }

    // ---------- Sleep / speed-pitch ----------
    private void showSleep() {
        PlaybackService s = PlaybackService.get();
        if (s == null) {
            Toast.makeText(this, Lang.tr("আগে গান চালান"), Toast.LENGTH_SHORT).show();
            return;
        }
        final int[] mins = {0, 5, 15, 30, 45, 60, 90};
        String[] labels = new String[mins.length];
        labels[0] = Lang.tr("বন্ধ");
        for (int i = 1; i < mins.length; i++) labels[i] = mins[i] + Lang.tr(" মিনিট পর থামবে");
        long rem = s.sleepRemainingMs();
        String title = Lang.tr("Sleep Timer")
                + (rem > 0 ? Lang.tr(" (বাকি ") + Ui.fmtTime(rem) + ")" : "");
        Ui.showSideChoice(this, title, R.drawable.ic_more,
                        labels, -1, which -> {
                    s.setSleepTimer(mins[which]);
                    Toast.makeText(this, mins[which] == 0
                            ? Lang.tr("Sleep timer বন্ধ")
                            : mins[which] + Lang.tr(" মিনিট পর গান থামবে "), Toast.LENGTH_SHORT).show();
                });
    }

    private void showSpeedPitch() {
        PlaybackService s = PlaybackService.get();
        if (s == null) {
            Toast.makeText(this, Lang.tr("আগে গান চালান"), Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 20), Ui.dp(this, 10));
        final TextView speedLabel = Ui.text(this,
                String.format(Locale.US, "Speed: %.2fx", s.getSpeedVal()), 15, Ui.TEXT, true);
        box.addView(speedLabel);
        final SeekBar speedBar = new SeekBar(this);
        Ui.styleSeek(speedBar);
        speedBar.setMax(175); // 0.25x .. 2.0x in 0.01 steps
        speedBar.setProgress(Math.round((s.getSpeedVal() - 0.25f) * 100));
        box.addView(speedBar);
        final TextView pitchLabel = Ui.text(this,
                String.format(Locale.US, "Pitch: %.2fx", s.getPitchVal()), 15, Ui.TEXT, true);
        pitchLabel.setPadding(0, Ui.dp(this, 12), 0, 0);
        box.addView(pitchLabel);
        final SeekBar pitchBar = new SeekBar(this);
        Ui.styleSeek(pitchBar);
        pitchBar.setMax(150); // 0.5x .. 2.0x
        pitchBar.setProgress(Math.round((s.getPitchVal() - 0.5f) * 100));
        box.addView(pitchBar);

        SeekBar.OnSeekBarChangeListener l = new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int p, boolean fromUser) {
                float speed = 0.25f + speedBar.getProgress() / 100f;
                float pitch = 0.5f + pitchBar.getProgress() / 100f;
                speedLabel.setText(String.format(Locale.US, Lang.tr("Speed: %.2fx"), speed));
                pitchLabel.setText(String.format(Locale.US, Lang.tr("Pitch: %.2fx"), pitch));
                if (fromUser) s.setSpeedPitch(speed, pitch);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        };
        speedBar.setOnSeekBarChangeListener(l);
        pitchBar.setOnSeekBarChangeListener(l);

        Ui.dialog(this)
                .setTitle(Lang.tr("Speed ও Pitch"))
                .setView(box)
                .setPositiveButton(Lang.t("ok"), null)
                .setNeutralButton(Lang.tr("স্বাভাবিক (1x)"), (d, w) -> s.setSpeedPitch(1f, 1f))
                .show();
    }
}
