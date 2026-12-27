package app.zenplay.player;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * Modern Settings (v2.6): grouped cards, icon rows with value +
 * chevron, switches, segmented theme/language, accent color dots.
 * Every label goes through Lang so English mode is fully English
 * and Bangla mode is fully Bangla.
 */
public class SettingsActivity extends Activity {
    private static final int REQ_EXPORT = 61;
    private static final int REQ_IMPORT = 62;
    private SharedPreferences p;
    private Store store;
    private LinearLayout root;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.install(this);
        Ui.init(this);
        Ui.applyDirection(this);
        p = getSharedPreferences("settings", MODE_PRIVATE);
        store = new Store(this);
        build();
    }

    // ---------- Building blocks ----------

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Ui.card(this, Ui.SURFACE, 16));
        c.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(this, 18);
        c.setLayoutParams(lp);
        root.addView(c);
        return c;
    }

    private void section(String title) {
        TextView t = Ui.text(this, Lang.tr(title), 13, Ui.MUTED, true);
        t.setAllCaps(true);
        t.setLetterSpacing(0.08f);
        t.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), 0, Ui.dp(this, 8));
        root.addView(t);
    }

    private LinearLayout rowBase(LinearLayout parent, int icon, String title,
                                 String summary) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(this, 60));
        row.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        row.setBackground(Ui.rounded(Ui.SURFACE, 12, this));
        row.setClickable(true);
        row.setFocusable(true);
        LinearLayout iconBox = new LinearLayout(this);
        iconBox.setGravity(Gravity.CENTER);
        int tint = Color.argb(38, Color.red(Ui.ACCENT), Color.green(Ui.ACCENT),
                Color.blue(Ui.ACCENT));
        iconBox.setBackground(Ui.rounded(tint, 12, this));
        ImageView iv = new ImageView(this);
        iv.setImageResource(icon);
        iv.setColorFilter(Ui.ACCENT);
        iconBox.addView(iv, new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22)));
        row.addView(iconBox, new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 8), 0);
        texts.addView(Ui.text(this, Lang.tr(title), 15, Ui.TEXT, false));
        if (summary != null && !summary.isEmpty()) {
            TextView s = Ui.text(this, Lang.tr(summary), 13, Ui.MUTED, false);
            s.setPadding(0, Ui.dp(this, 2), 0, 0);
            texts.addView(s);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        parent.addView(row);
        return row;
    }

    private void divider(LinearLayout parent) {
        android.view.View d = new android.view.View(this);
        d.setBackgroundColor(Ui.BORDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(this, 1) / 2));
        lp.leftMargin = Ui.dp(this, 64);
        lp.rightMargin = Ui.dp(this, 10);
        parent.addView(d, lp);
    }

    /** Row that shows current value and opens a side-panel choice list. */
    private void choiceRow(LinearLayout parent, int icon, String title,
                           String[][] options, String key, String def) {
        String cur = p.getString(key, def);
        String curLabel = options[0][1];
        int checked = 0;
        for (int i = 0; i < options.length; i++) {
            if (options[i][0].equals(cur)) { curLabel = options[i][1]; checked = i; }
        }
        LinearLayout row = rowBase(parent, icon, title, curLabel);
        ImageView ch = new ImageView(this);
        ch.setImageResource(R.drawable.ic_chevron);
        ch.setColorFilter(Ui.MUTED);
        row.addView(ch, new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));
        final int fChecked = checked;
        row.setOnClickListener(v -> {
            String[] labels = new String[options.length];
            for (int i = 0; i < options.length; i++) labels[i] = options[i][1];
            Ui.showSideChoice(this, Lang.tr(title), icon, labels, fChecked, which -> {
                SharedPreferences.Editor ed = p.edit().putString(key, options[which][0]);
                if ("engine".equals(key)) {
                    ed.putBoolean("powerSafeMode", false)
                            .putBoolean("powerInitInProgress", false);
                }
                ed.apply();
                build();
            });
        });
    }

    private void switchRow(LinearLayout parent, int icon, String title,
                           String summary, String key, boolean def) {
        LinearLayout row = rowBase(parent, icon, title, summary);
        Switch sw = new Switch(this);
        sw.setChecked(p.getBoolean(key, def));
        sw.setOnCheckedChangeListener((b, c) -> p.edit().putBoolean(key, c).apply());
        row.addView(sw);
        row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
    }

    private void actionRow(LinearLayout parent, int icon, String title,
                           String summary, Runnable action) {
        LinearLayout row = rowBase(parent, icon, title, summary);
        ImageView ch = new ImageView(this);
        ch.setImageResource(R.drawable.ic_chevron);
        ch.setColorFilter(Ui.MUTED);
        row.addView(ch, new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));
        row.setOnClickListener(v -> action.run());
    }

    private LinearLayout segmented(String[] labels, int active,
                                   java.util.function.IntConsumer onPick) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackground(Ui.rounded(Ui.SURFACE2, 14, this));
        bar.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView t = Ui.text(this, "বাংলা".equals(labels[i]) ? labels[i] : Lang.tr(labels[i]), 14,
                    i == active ? Ui.ON_ACCENT : Ui.TEXT, i == active);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setMinHeight(Ui.dp(this, 44));
            t.setPadding(Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10));
            if (i == active) t.setBackground(Ui.rounded(Ui.ACCENT, 11, this));
            t.setClickable(true);
            t.setOnClickListener(v -> onPick.accept(idx));
            bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        return bar;
    }

    private void note(LinearLayout parent, String text) {
        TextView t = Ui.text(this, Lang.tr(text), 13, Ui.MUTED, false);
        t.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 10));
        parent.addView(t);
    }

    // ---------- Screen ----------

    private void build() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        scroll.setVerticalScrollBarEnabled(false);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 28));
        scroll.addView(root);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(0, 0, 0, Ui.dp(this, 10));
        android.widget.ImageButton back =
                Ui.iconButton(this, R.drawable.ic_back, Lang.t("back"));
        back.setOnClickListener(v -> finish());
        top.addView(back);
        TextView title = Ui.text(this, "  " + Lang.t("settings"), 24, Ui.TEXT, true);
        top.addView(title);
        root.addView(top);

        // Appearance (v3.4: 12 themes, 120 colors + custom)
        section("Appearance");
        LinearLayout appearance = card();
        String[] curTheme = Customize.theme(Ui.themeName);
        actionRow(appearance, R.drawable.ic_palette, "Theme",
                Lang.tr(curTheme[1]), () -> showThemePicker());
        divider(appearance);
        actionRow(appearance, R.drawable.ic_palette, "Accent color",
                Ui.accentName, () -> showColorPicker());

        // Language (v3.4: 44 languages, searchable)
        section("Language");
        LinearLayout language = card();
        String[] curLang = Customize.language(Lang.lang);
        actionRow(language, R.drawable.ic_language, "Language",
                curLang[1] + " (" + curLang[2] + ")", () -> showLanguagePicker());

        // Player engine
        section("Player Engine");
        LinearLayout engine = card();
        choiceRow(engine, R.drawable.ic_engine, "Video engine",
                new String[][]{
                        {"auto", Lang.tr("Auto — Built-in আগে, সমস্যা হলে Power (VLC) (সেরা)")},
                        {"power", Lang.tr("Power — সব format/codec (VLC engine)")},
                        {"builtin", Lang.tr("Built-in — হালকা, ফোনের নিজের player")}},
                "engine", "auto");
        divider(engine);
        choiceRow(engine, R.drawable.ic_speed, "Decoder",
                new String[][]{
                        {"auto", Lang.tr("Auto (hardware আগে)")},
                        {"hardware", Lang.tr("Hardware decoding (battery কম)")},
                        {"software", Lang.tr("Software decoding (সব codec, battery বেশি)")}},
                "decoder", "auto");
        divider(engine);
        choiceRow(engine, R.drawable.ic_audio, "Audio output",
                new String[][]{
                        {"auto", "Auto"},
                        {"aaudio", Lang.tr("AAudio (নতুন ফোনে কম delay)")},
                        {"opensles", Lang.tr("OpenSL ES (পুরোনো ফোনে ভালো)")}},
                "aout", "auto");
        divider(engine);
        choiceRow(engine, R.drawable.ic_speed, "4K performance mode",
                new String[][]{
                        {"auto", Lang.t("perf4k_auto")},
                        {"on", Lang.t("perf4k_on")},
                        {"off", Lang.t("perf4k_off")}},
                "perf4k", "auto");
        divider(engine);
        switchRow(engine, R.drawable.ic_engine, "Tunneling (4K, experimental)",
                "Smoother 4K on some phones; keep off if problems appear",
                "tunneling", false);
        note(engine, "Built-in is the default player. In Auto, a problem "
                + "switches to the Power engine (VLC) by itself. "
                + "Music keeps equalizer and lyrics.");

        // Playback
        section("Playback");
        LinearLayout playback = card();
        final float[] speeds = {0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f, 4f};
        String[][] speedOpts = new String[speeds.length][2];
        for (int i = 0; i < speeds.length; i++) {
            speedOpts[i][0] = String.valueOf(speeds[i]);
            speedOpts[i][1] = speeds[i] + "x";
        }
        // speed stored as float; bridge through a string choice
        LinearLayout speedRow = rowBase(playback, R.drawable.ic_speed, "Default speed",
                p.getFloat("speed", 1f) + "x");
        ImageView speedCh = new ImageView(this);
        speedCh.setImageResource(R.drawable.ic_chevron);
        speedCh.setColorFilter(Ui.MUTED);
        speedRow.addView(speedCh, new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));
        speedRow.setOnClickListener(v -> {
            String[] labels = new String[speeds.length];
            int checked = 3;
            for (int i = 0; i < speeds.length; i++) {
                labels[i] = speeds[i] + "x";
                if (Math.abs(speeds[i] - p.getFloat("speed", 1f)) < 0.01) checked = i;
            }
            Ui.showSideChoice(this, Lang.tr("Default speed"), R.drawable.ic_speed,
                    labels, checked, which -> {
                        p.edit().putFloat("speed", speeds[which]).apply();
                        build();
                    });
        });
        divider(playback);
        switchRow(playback, R.drawable.ic_history, "Resume where you stopped",
                null, "resume", true);
        divider(playback);
        choiceRow(playback, R.drawable.ic_orientation, "Screen orientation",
                new String[][]{
                        {"auto", Lang.tr("Auto (match video)")},
                        {"landscape", Lang.tr("Always Landscape")},
                        {"portrait", Lang.tr("Always Portrait")},
                        {"sensor", Lang.tr("Rotate with phone")}},
                "orientation", "auto");
        divider(playback);
        String[][] langs = {{"none", Lang.tr("None")}, {"bn", Lang.tr("বাংলা (bn)")},
                {"en", "English (en)"}, {"hi", "Hindi (hi)"}, {"ja", "Japanese (ja)"}};
        choiceRow(playback, R.drawable.ic_audio, "Default audio language",
                langs, "defAudioLang", "none");
        divider(playback);
        choiceRow(playback, R.drawable.ic_subtitles, "Default subtitle language",
                langs, "defSubLang", "none");
        divider(playback);
        // Sound boost (v3.6): cap for volume past 100%.
        final String[] volBoostVals = {"200", "150", "100"};
        final String[] volBoostLabels = {Lang.t("volume_boost_upto200"),
                Lang.t("volume_boost_upto150"), Lang.t("volume_boost_off")};
        String curVolBoost = p.getString("volBoostMax", "200");
        int volBoostChecked = 0;
        for (int i = 0; i < volBoostVals.length; i++) {
            if (volBoostVals[i].equals(curVolBoost)) volBoostChecked = i;
        }
        LinearLayout volBoostRow = rowBase(playback, R.drawable.ic_volume,
                Lang.t("volume_boost"), volBoostLabels[volBoostChecked]);
        ImageView volBoostCh = new ImageView(this);
        volBoostCh.setImageResource(R.drawable.ic_chevron);
        volBoostCh.setColorFilter(Ui.MUTED);
        volBoostRow.addView(volBoostCh, new LinearLayout.LayoutParams(
                Ui.dp(this, 20), Ui.dp(this, 20)));
        final int fVolBoostChecked = volBoostChecked;
        volBoostRow.setOnClickListener(v -> Ui.showSideChoice(this,
                Lang.t("volume_boost"), R.drawable.ic_volume,
                volBoostLabels, fVolBoostChecked, which -> {
                    p.edit().putString("volBoostMax", volBoostVals[which]).apply();
                    VolumeBoost.enforceCap(this);
                    PlaybackService svc = PlaybackService.get();
                    if (svc != null) svc.applyVolumeBoost();
                    build();
                }));
        note(playback, Lang.t("volume_boost_summary"));

        // Music
        section("Music");
        LinearLayout music = card();
        final int[] xfades = {0, 2, 3, 5, 8, 12};
        int curX = p.getInt("crossfadeSec", 0);
        LinearLayout xRow = rowBase(music, R.drawable.ic_crossfade, "Crossfade",
                curX == 0 ? Lang.tr("Off") : curX + " " + Lang.tr("seconds"));
        ImageView xCh = new ImageView(this);
        xCh.setImageResource(R.drawable.ic_chevron);
        xCh.setColorFilter(Ui.MUTED);
        xRow.addView(xCh, new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));
        xRow.setOnClickListener(v -> {
            String[] labels = new String[xfades.length];
            int checked = 0;
            for (int i = 0; i < xfades.length; i++) {
                labels[i] = xfades[i] == 0 ? Lang.tr("Off")
                        : xfades[i] + " " + Lang.tr("seconds");
                if (xfades[i] == curX) checked = i;
            }
            Ui.showSideChoice(this, Lang.tr("Crossfade"), R.drawable.ic_crossfade,
                    labels, checked, which -> {
                        p.edit().putInt("crossfadeSec", xfades[which]).apply();
                        build();
                    });
        });
        note(music, "Songs blend into the next song. Off means gapless playback.");

        // Subtitles
        section("Subtitles");
        LinearLayout subs = card();
        final int[] sizes = TrackChoice.SUB_SIZES;
        LinearLayout sizeRow = rowBase(subs, R.drawable.ic_subtitles,
                "Subtitle text size", String.valueOf(SubSize.get(this)));
        ImageView sizeCh = new ImageView(this);
        sizeCh.setImageResource(R.drawable.ic_chevron);
        sizeCh.setColorFilter(Ui.MUTED);
        sizeRow.addView(sizeCh, new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));
        sizeRow.setOnClickListener(v -> {
            String[] labels = new String[sizes.length];
            int checked = TrackChoice.subSizeIndex(SubSize.get(this));
            for (int i = 0; i < sizes.length; i++) {
                labels[i] = String.valueOf(sizes[i]);
            }
            Ui.showSideChoice(this, Lang.tr("Subtitle text size"),
                    R.drawable.ic_subtitles, labels, checked, which -> {
                        SubSize.set(this, sizes[which], "settings");
                        build();
                    });
        });
        // v4.0.3: live preview at the actual chosen size, so
        // the user sees exactly how big subtitles will be.
        TextView subPreview = Ui.text(this,
                "Subtitle preview — সাবটাইটেল", 18, Ui.TEXT, true);
        subPreview.setGravity(android.view.Gravity.CENTER);
        subPreview.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,
                SubSize.get(this));
        subPreview.setBackground(null); // v4.0.8: no box
        subPreview.setShadowLayer(Ui.dp(this, 2), 0,
                Ui.dp(this, 1), 0xB3000000);
        subPreview.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(-1, -2);
        prevLp.leftMargin = Ui.dp(this, 16);
        prevLp.rightMargin = Ui.dp(this, 16);
        prevLp.topMargin = Ui.dp(this, 8);
        prevLp.bottomMargin = Ui.dp(this, 8);
        subs.addView(subPreview, prevLp);
        divider(subs);
        choiceRow(subs, R.drawable.ic_palette, "Subtitle color",
                new String[][]{{"white", Lang.tr("White")}, {"yellow", Lang.tr("Yellow")},
                        {"green", Lang.tr("Green")}, {"cyan", Lang.tr("Cyan")}},
                "subColor", "white");
        divider(subs);
        choiceRow(subs, R.drawable.ic_aspect, "Subtitle position",
                new String[][]{{"bottom", Lang.tr("Bottom")}, {"top", Lang.tr("Top")}},
                "subPos", "bottom");
        divider(subs);
        // v4.0.9: dragged subtitle position + reset.
        LinearLayout subResetRow = rowBase(subs, R.drawable.ic_subtitles,
                "Reset subtitle position",
                "Long-press the subtitle for 3 seconds in the player to drag it anywhere");
        subResetRow.setOnClickListener(v -> {
            SubtitleDrag.reset(this);
            android.widget.Toast.makeText(this,
                    Lang.t("subtitle_reset_position"),
                    android.widget.Toast.LENGTH_SHORT).show();
        });

        // Gestures
        section("Gestures");
        LinearLayout gestures = card();
        final int[] seekSecs = {5, 10, 15, 30};
        LinearLayout seekRow = rowBase(gestures, R.drawable.ic_forward,
                "Double-tap seek", p.getInt("gestSeekSec", 10) + " " + Lang.tr("seconds"));
        ImageView seekCh = new ImageView(this);
        seekCh.setImageResource(R.drawable.ic_chevron);
        seekCh.setColorFilter(Ui.MUTED);
        seekRow.addView(seekCh, new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));
        seekRow.setOnClickListener(v -> {
            String[] labels = new String[seekSecs.length];
            int checked = 1;
            for (int i = 0; i < seekSecs.length; i++) {
                labels[i] = seekSecs[i] + " " + Lang.tr("seconds");
                if (seekSecs[i] == p.getInt("gestSeekSec", 10)) checked = i;
            }
            Ui.showSideChoice(this, Lang.tr("Double-tap seek"), R.drawable.ic_forward,
                    labels, checked, which -> {
                        p.edit().putInt("gestSeekSec", seekSecs[which]).apply();
                        build();
                    });
        });
        divider(gestures);
        final float[] sens = {0.5f, 1f, 1.5f, 2f};
        final String[] sensLabels = {"Low", "Normal", "High", "Very high"};
        int senIdx = 1;
        for (int i = 0; i < sens.length; i++)
            if (Math.abs(sens[i] - p.getFloat("gestSensitivity", 1f)) < 0.01) senIdx = i;
        final int fSen = senIdx;
        LinearLayout senRow = rowBase(gestures, R.drawable.ic_gesture,
                "Swipe sensitivity", Lang.tr(sensLabels[senIdx]));
        ImageView senCh = new ImageView(this);
        senCh.setImageResource(R.drawable.ic_chevron);
        senCh.setColorFilter(Ui.MUTED);
        senRow.addView(senCh, new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));
        senRow.setOnClickListener(v -> {
            String[] labels = new String[sensLabels.length];
            for (int i = 0; i < sensLabels.length; i++) labels[i] = Lang.tr(sensLabels[i]);
            Ui.showSideChoice(this, Lang.tr("Swipe sensitivity"), R.drawable.ic_gesture,
                    labels, fSen, which -> {
                        p.edit().putFloat("gestSensitivity", sens[which]).apply();
                        build();
                    });
        });
        divider(gestures);
        final float[] boosts = {0f, 1.5f, 2f, 3f};
        float curBoost = p.getFloat("gestLongPressSpeed", 0f);
        LinearLayout boostRow = rowBase(gestures, R.drawable.ic_speed,
                "Long-press speed boost",
                curBoost == 0 ? Lang.tr("Off") : curBoost + "x");
        ImageView boostCh = new ImageView(this);
        boostCh.setImageResource(R.drawable.ic_chevron);
        boostCh.setColorFilter(Ui.MUTED);
        boostRow.addView(boostCh, new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));
        boostRow.setOnClickListener(v -> {
            String[] labels = new String[boosts.length];
            int checked = 0;
            for (int i = 0; i < boosts.length; i++) {
                labels[i] = boosts[i] == 0 ? Lang.tr("Off") : boosts[i] + "x";
                if (Math.abs(boosts[i] - curBoost) < 0.01) checked = i;
            }
            Ui.showSideChoice(this, Lang.tr("Long-press speed boost"),
                    R.drawable.ic_speed, labels, checked, which -> {
                        p.edit().putFloat("gestLongPressSpeed", boosts[which]).apply();
                        build();
                    });
        });
        divider(gestures);
        switchRow(gestures, R.drawable.ic_gesture, "Horizontal swipe to seek",
                null, "gestHorizSeek", false);
        divider(gestures);
        switchRow(gestures, R.drawable.ic_gesture,
                "Vertical swipe for brightness and volume",
                null, "gestBrightVol", true);

        // Home
        section("Customize Home");
        LinearLayout home = card();
        choiceRow(home, R.drawable.ic_home, "Open app on",
                new String[][]{{"video", Lang.tr("Video")}, {"music", Lang.tr("Music")},
                        {"online", Lang.tr("Online")}, {"last", Lang.tr("Last used tab")}},
                "defaultTab", "video");

        // Library
        section("Library");
        LinearLayout library = card();
        Set<String> hidden = store.hiddenFolders();
        if (hidden.isEmpty()) {
            note(library, "No hidden folders");
        } else {
            boolean first = true;
            for (final String folder : hidden) {
                if (!first) divider(library);
                first = false;
                actionRow(library, R.drawable.ic_folder, folder,
                        Lang.tr("Show again"), () -> {
                            store.setFolderHidden(folder, false);
                            Toast.makeText(this, Lang.tr("ফোল্ডার আবার দেখা যাবে: ") + folder,
                                    Toast.LENGTH_SHORT).show();
                            build();
                        });
            }
        }

        // History & storage
        section("History and Cache");
        LinearLayout hist = card();
        actionRow(hist, R.drawable.ic_history, "Clear playback history", null, () -> {
            store.clearHistory();
            Toast.makeText(this, Lang.tr("History মোছা হলো"), Toast.LENGTH_SHORT).show();
        });
        divider(hist);
        actionRow(hist, R.drawable.ic_delete, "Clear cache",
                Ui.fmtSize(dirSize(getCacheDir())), () -> {
                    deleteRecursive(getCacheDir());
                    Toast.makeText(this, Lang.tr("Cache পরিষ্কার হলো"),
                            Toast.LENGTH_SHORT).show();
                    build();
                });
        divider(hist);
        actionRow(hist, R.drawable.ic_save, "Export playback history", "JSON", () -> {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_SUBJECT, "VM Player playback history");
            i.putExtra(Intent.EXTRA_TEXT, store.historyExportJson());
            try { startActivity(Intent.createChooser(i, Lang.tr("History পাঠান"))); }
            catch (Exception e) { toast(Lang.tr("Share করা গেল না")); }
        });
        divider(hist);
        long cacheBytes = dirSize(getCacheDir());
        long filesBytes = dirSize(getFilesDir());
        long extBytes = 0;
        try { extBytes = dirSize(getExternalFilesDir(null)); } catch (Exception ignored) {}
        LinearLayout storageRow = rowBase(hist, R.drawable.ic_storage, "Storage used",
                "Cache " + Ui.fmtSize(cacheBytes) + "  •  "
                        + Ui.fmtSize(filesBytes + extBytes));
        storageRow.setClickable(false);

        // Privacy
        section("Privacy");
        LinearLayout privacy = card();
        if (store.hasPin()) {
            actionRow(privacy, R.drawable.ic_lock, "Change PIN", null,
                    () -> pinDialog(true));
            divider(privacy);
            actionRow(privacy, R.drawable.ic_unlock, "Turn off App Lock", null,
                    () -> pinDialog(false));
        } else {
            actionRow(privacy, R.drawable.ic_lock, "Turn on App Lock with a PIN",
                    null, () -> pinDialog(true));
        }

        // Backup
        section("Backup and Restore");
        LinearLayout backup = card();
        actionRow(backup, R.drawable.ic_save, "Back up settings", "JSON", () -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, "vm-player-backup.json");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            try { startActivityForResult(i, REQ_EXPORT); }
            catch (Exception e) { toast(Lang.tr("ফাইল বাছার app পাওয়া যায়নি")); }
        });
        divider(backup);
        actionRow(backup, R.drawable.ic_refresh, "Restore from backup", null, () -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.setType("*/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            try { startActivityForResult(i, REQ_IMPORT); }
            catch (Exception e) { toast(Lang.tr("ফাইল বাছার app পাওয়া যায়নি")); }
        });

        // About
        section("About");
        LinearLayout about = card();
        actionRow(about, R.drawable.ic_info, "About VM Player",
                "VM Player v" + CrashLog.versionName(this),
                () -> startActivity(new Intent(this, AboutActivity.class)));
        divider(about);
        actionRow(about, R.drawable.ic_update, Lang.t("check_updates"),
                "VM Player v" + CrashLog.versionName(this),
                () -> UpdateManager.checkManually(this));
        divider(about);
        switchRow(about, R.drawable.ic_refresh, Lang.t("auto_update_check"),
                Lang.t("auto_update_summary"), "autoUpdateCheck", true);
        divider(about);
        actionRow(about, R.drawable.ic_info, "Report a problem", null,
                () -> startActivity(CrashLog.shareIntent(this)));
        String crash = CrashLog.read(this);
        if (crash.isEmpty()) {
            divider(about);
            note(about, "No crash log");
        } else {
            divider(about);
            actionRow(about, R.drawable.ic_list, "View crash log", null,
                    () -> Ui.dialog(this)
                            .setTitle(Lang.tr("View crash log"))
                            .setMessage(CrashLog.read(this))
                            .setPositiveButton(Lang.t("ok"), null)
                            .show());
            divider(about);
            actionRow(about, R.drawable.ic_save, "Send crash log", null, () -> {
                try { startActivity(CrashLog.shareIntent(this)); }
                catch (Exception e) { toast(Lang.tr("Share করা গেল না")); }
            });
            divider(about);
            actionRow(about, R.drawable.ic_delete, "Delete crash log", null, () -> {
                CrashLog.clear(this);
                toast(Lang.tr("Crash log মোছা হলো"));
                build();
            });
        }

        TextView ver = Ui.text(this, "\nVM Player v" + CrashLog.versionName(this)
                        + Lang.tr(" Power engine • কোনো জোর করে বিজ্ঞাপন নেই • Offline friendly"),
                13, Ui.MUTED, false);
        ver.setGravity(Gravity.CENTER);
        root.addView(ver);

        setContentView(scroll);
    }


    // ---------- v3.4 pickers ----------

    private void showThemePicker() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 14));
        scroll.addView(grid);
        final android.app.Dialog[] dlg = new android.app.Dialog[1];
        for (int i = 0; i < Customize.THEMES.length; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = i; j < Math.min(i + 2, Customize.THEMES.length); j++) {
                final String[] t = Customize.THEMES[j];
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setPadding(Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10));
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor(t[2]));
                bg.setCornerRadius(Ui.dp(this, 14));
                bg.setStroke(Ui.dp(this, t[0].equals(Ui.themeName) ? 3 : 1),
                        t[0].equals(Ui.themeName) ? Ui.ACCENT : Color.parseColor(t[7]));
                cell.setBackground(bg);
                cell.setClickable(true);
                cell.setContentDescription(Lang.tr(t[1]));
                // Mini mock: surface card + accent bar + text lines.
                LinearLayout mock = new LinearLayout(this);
                mock.setOrientation(LinearLayout.VERTICAL);
                mock.setBackground(Ui.rounded(Color.parseColor(t[3]), 10, this));
                mock.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
                android.view.View bar = new android.view.View(this);
                bar.setBackground(Ui.rounded(Ui.ACCENT, 4, this));
                mock.addView(bar, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 8)));
                android.view.View line1 = new android.view.View(this);
                line1.setBackground(Ui.rounded(Color.parseColor(t[5]), 3, this));
                LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(-1, Ui.dp(this, 6));
                l1.topMargin = Ui.dp(this, 8);
                mock.addView(line1, l1);
                android.view.View line2 = new android.view.View(this);
                line2.setBackground(Ui.rounded(Color.parseColor(t[6]), 3, this));
                LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(Ui.dp(this, 70), Ui.dp(this, 6));
                l2.topMargin = Ui.dp(this, 5);
                mock.addView(line2, l2);
                cell.addView(mock);
                LinearLayout nameRow = new LinearLayout(this);
                nameRow.setOrientation(LinearLayout.HORIZONTAL);
                nameRow.setGravity(Gravity.CENTER_VERTICAL);
                nameRow.setPadding(0, Ui.dp(this, 8), 0, 0);
                TextView name = Ui.text(this, Lang.tr(t[1]), 14,
                        Color.parseColor(t[5]), true);
                nameRow.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
                if (t[0].equals(Ui.themeName)) {
                    LinearLayout badge = new LinearLayout(this);
                    badge.setGravity(Gravity.CENTER);
                    GradientDrawable bc = new GradientDrawable();
                    bc.setShape(GradientDrawable.OVAL);
                    bc.setColor(Ui.ACCENT);
                    badge.setBackground(bc);
                    ImageView chk = new ImageView(this);
                    chk.setImageResource(R.drawable.ic_check);
                    chk.setColorFilter(Ui.ON_ACCENT);
                    badge.addView(chk, new LinearLayout.LayoutParams(
                            Ui.dp(this, 14), Ui.dp(this, 14)));
                    nameRow.addView(badge, new LinearLayout.LayoutParams(
                            Ui.dp(this, 24), Ui.dp(this, 24)));
                }
                cell.addView(nameRow);
                cell.setOnClickListener(v -> {
                    if (dlg[0] != null) dlg[0].dismiss();
                    setThemePref("theme", t[0]);
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
                lp.leftMargin = lp.rightMargin = Ui.dp(this, 4);
                lp.bottomMargin = Ui.dp(this, 8);
                row.addView(cell, lp);
            }
            grid.addView(row);
        }
        dlg[0] = Ui.dialog(this)
                .setIcon(R.drawable.ic_palette)
                .setTitle(Lang.tr("Choose theme"))
                .setView(scroll)
                .setNegativeButton(Lang.t("cancel"), null)
                .show();
    }

    private void showColorPicker() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 14));
        scroll.addView(box);
        final android.app.Dialog[] dlg = new android.app.Dialog[1];
        TextView hint = Ui.text(this, Lang.tr("Tap a color to apply it"), 13, Ui.MUTED, false);
        box.addView(hint);
        for (int g = 0; g < Customize.COLOR_GROUPS.length; g++) {
            TextView head = Ui.text(this, Lang.tr(Customize.COLOR_GROUPS[g]), 13, Ui.ACCENT, true);
            head.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4));
            head.setBackground(Ui.rounded(Ui.tint(Ui.ACCENT, 30), 12, this));
            LinearLayout.LayoutParams headLp = new LinearLayout.LayoutParams(-2, -2);
            headLp.topMargin = Ui.dp(this, 14);
            headLp.bottomMargin = Ui.dp(this, 8);
            headLp.gravity = Gravity.START;
            box.addView(head, headLp);
            LinearLayout row = null;
            for (int i = 0; i < Customize.COLOR_HEX[g].length; i++) {
                if (i % 6 == 0) {
                    row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    box.addView(row);
                }
                final String hex = Customize.COLOR_HEX[g][i];
                int color = Color.parseColor(hex);
                LinearLayout dot = new LinearLayout(this);
                dot.setGravity(Gravity.CENTER);
                GradientDrawable circle = new GradientDrawable();
                circle.setShape(GradientDrawable.OVAL);
                circle.setColor(color);
                circle.setStroke(Ui.dp(this, hex.equalsIgnoreCase(Ui.accentName) ? 3 : 1),
                        hex.equalsIgnoreCase(Ui.accentName) ? Ui.TEXT : Ui.BORDER);
                dot.setBackground(circle);
                dot.setClickable(true);
                dot.setContentDescription(hex);
                if (hex.equalsIgnoreCase(Ui.accentName)) {
                    ImageView chk = new ImageView(this);
                    chk.setImageResource(R.drawable.ic_check);
                    chk.setColorFilter(Customize.onColor(color));
                    dot.addView(chk, new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));
                }
                dot.setOnClickListener(v -> {
                    if (dlg[0] != null) dlg[0].dismiss();
                    setThemePref("accent", hex);
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        Ui.dp(this, 44), Ui.dp(this, 44));
                lp.leftMargin = lp.rightMargin = Ui.dp(this, 3);
                lp.bottomMargin = Ui.dp(this, 6);
                row.addView(dot, lp);
            }
        }
        // Custom color: HSV sliders + hex input + preview.
        TextView customHead = Ui.text(this, Lang.tr("Custom color"), 15, Ui.TEXT, true);
        customHead.setPadding(0, Ui.dp(this, 18), 0, Ui.dp(this, 4));
        box.addView(customHead);
        TextView own = Ui.text(this, Lang.tr("Your own color"), 13, Ui.MUTED, false);
        box.addView(own);
        final float[] hsv = new float[3];
        Color.colorToHSV(Ui.ACCENT, hsv);
        final android.view.View preview = new android.view.View(this);
        final EditText hexField = new EditText(this);
        Ui.styleInput(hexField);
        hexField.setText(Ui.accentName);
        hexField.setSingleLine(true);
        hexField.setHint("#FF7A1A");
        final Runnable refreshPreview = () -> {
            int c = Color.HSVToColor(hsv);
            preview.setBackground(Ui.rounded(c, 12, this));
            hexField.setText(Customize.hexOf(c));
        };
        LinearLayout previewRow = new LinearLayout(this);
        previewRow.setOrientation(LinearLayout.HORIZONTAL);
        previewRow.setGravity(Gravity.CENTER_VERTICAL);
        previewRow.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 4));
        previewRow.addView(preview, new LinearLayout.LayoutParams(Ui.dp(this, 56), Ui.dp(this, 44)));
        LinearLayout.LayoutParams hexLp = new LinearLayout.LayoutParams(0, -2, 1);
        hexLp.leftMargin = Ui.dp(this, 12);
        previewRow.addView(hexField, hexLp);
        box.addView(previewRow);
        String[] sliderNames = {"রঙের ধরন", "রঙের গাঢ়তা", "Brightness"};
        float[] sliderMax = {360f, 100f, 100f};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView lab = Ui.text(this, Lang.tr(sliderNames[i]), 13, Ui.MUTED, false);
            lab.setPadding(0, Ui.dp(this, 8), 0, 0);
            box.addView(lab);
            android.widget.SeekBar seek = new android.widget.SeekBar(this);
            Ui.styleSeek(seek);
            Ui.styleSeek(seek);
            seek.setMax(1000);
            float val = idx == 0 ? hsv[0] / 360f : hsv[idx];
            seek.setProgress(Math.round(val * 1000));
            seek.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(android.widget.SeekBar sb, int prog, boolean user) {
                    if (!user) return;
                    if (idx == 0) hsv[0] = prog / 1000f * 360f;
                    else hsv[idx] = prog / 1000f;
                    refreshPreview.run();
                }
                @Override public void onStartTrackingTouch(android.widget.SeekBar sb) {}
                @Override public void onStopTrackingTouch(android.widget.SeekBar sb) {}
            });
            box.addView(seek);
        }
        refreshPreview.run();
        android.widget.Button apply = Ui.button(this, Lang.tr("Apply"), true);
        LinearLayout.LayoutParams applyLp = new LinearLayout.LayoutParams(-1, -2);
        applyLp.topMargin = Ui.dp(this, 12);
        apply.setLayoutParams(applyLp);
        apply.setOnClickListener(v -> {
            Integer parsed = Customize.parseHex(hexField.getText().toString());
            if (parsed == null) {
                toast(Lang.tr("Invalid hex color"));
                return;
            }
            if (dlg[0] != null) dlg[0].dismiss();
            setThemePref("accent", Customize.hexOf(parsed));
        });
        box.addView(apply);
        dlg[0] = Ui.dialog(this)
                .setIcon(R.drawable.ic_palette)
                .setTitle(Lang.tr("Accent color"))
                .setView(scroll)
                .setNegativeButton(Lang.t("cancel"), null)
                .show();
    }

    private void showLanguagePicker() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 8));
        EditText search = new EditText(this);
        Ui.styleInput(search);
        search.setHint(Lang.tr("Search language"));
        search.setSingleLine(true);
        box.addView(search);
        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        box.addView(scroll, new LinearLayout.LayoutParams(-1, Ui.dp(this, 420)));
        final android.app.Dialog[] dlg = new android.app.Dialog[1];
        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            list.removeAllViews();
            String q = search.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
            for (String[] lang : Customize.LANGUAGES) {
                if (!q.isEmpty()
                        && !lang[1].toLowerCase(java.util.Locale.ROOT).contains(q)
                        && !lang[2].toLowerCase(java.util.Locale.ROOT).contains(q)
                        && !lang[0].contains(q)) continue;
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(Ui.dp(this, 54));
                row.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
                boolean current = lang[0].equals(Lang.lang);
                GradientDrawable rowBg = new GradientDrawable();
                rowBg.setColor(current ? Ui.tint(Ui.ACCENT, 34) : Ui.SURFACE2);
                rowBg.setCornerRadius(Ui.dp(this, 16));
                rowBg.setStroke(Ui.dp(this, current ? 2 : 1),
                        current ? Ui.ACCENT : Ui.BORDER);
                row.setBackground(rowBg);
                row.setClickable(true);
                LinearLayout texts = new LinearLayout(this);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.addView(Ui.text(this, lang[1], 16, Ui.TEXT, lang[0].equals(Lang.lang)));
                texts.addView(Ui.text(this, lang[2], 13, Ui.MUTED, false));
                row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
                if (lang[0].equals(Lang.lang)) {
                    ImageView chk = new ImageView(this);
                    chk.setImageResource(R.drawable.ic_check);
                    chk.setColorFilter(Ui.ACCENT);
                    row.addView(chk, new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22)));
                }
                final String code = lang[0];
                row.setOnClickListener(v -> {
                    if (dlg[0] != null) dlg[0].dismiss();
                    setThemePref("language", code);
                });
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
                rowLp.bottomMargin = Ui.dp(this, 8);
                list.addView(row, rowLp);
            }
        };
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { rebuild[0].run(); }
            @Override public void afterTextChanged(android.text.Editable s) {}
        });
        rebuild[0].run();
        dlg[0] = Ui.dialog(this)
                .setIcon(R.drawable.ic_language)
                .setTitle(Lang.tr("Choose language"))
                .setView(box)
                .setNegativeButton(Lang.t("cancel"), null)
                .show();
    }

    private void setThemePref(String key, String value) {
        p.edit().putString(key, value).apply();
        Ui.init(this);
        Ui.applyDirection(this);
        recreate();
    }

    // ---------- PIN ----------
    private EditText pinField(String hint) {
        EditText e = new EditText(this);
        Ui.styleInput(e);
        e.setHint(Lang.tr(hint));
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setSingleLine(true);
        return e;
    }

    private void pinDialog(boolean setOrChange) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), Ui.dp(this, 8));
        final EditText current = store.hasPin() ? pinField("এখনকার PIN") : null;
        if (current != null) box.addView(current);
        final EditText newPin = setOrChange ? pinField("নতুন PIN (কমপক্ষে 4 সংখ্যা)") : null;
        final EditText confirm = setOrChange ? pinField("নতুন PIN আবার দিন") : null;
        if (newPin != null) box.addView(newPin);
        if (confirm != null) box.addView(confirm);
        Ui.dialog(this)
                .setTitle(setOrChange ? Lang.tr("PIN সেট করুন") : Lang.tr("App Lock বন্ধ করুন"))
                .setView(box)
                .setPositiveButton(Lang.t("ok"), (d, w) -> {
                    if (current != null && !store.checkPin(current.getText().toString().trim())) {
                        toast(Lang.tr("এখনকার PIN ভুল"));
                        return;
                    }
                    if (!setOrChange) {
                        store.setPin(null);
                        toast(Lang.tr("App Lock বন্ধ হলো"));
                        build();
                        return;
                    }
                    String np = newPin.getText().toString().trim();
                    if (np.length() < 4) { toast(Lang.tr("PIN কমপক্ষে 4 সংখ্যার হতে হবে")); return; }
                    if (!np.equals(confirm.getText().toString().trim())) {
                        toast(Lang.tr("দুইবার দেওয়া PIN মিলল না"));
                        return;
                    }
                    store.setPin(np);
                    toast(Lang.tr("App Lock চালু হলো"));
                    build();
                })
                .setNegativeButton(Lang.t("cancel"), null)
                .show();
    }

    // ---------- Backup ----------
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        if (requestCode == REQ_EXPORT) {
            new Thread(() -> {
                boolean ok = false;
                try {
                    OutputStream out = getContentResolver().openOutputStream(uri);
                    if (out != null) {
                        out.write(store.exportJson(this).getBytes(StandardCharsets.UTF_8));
                        out.close();
                        ok = true;
                    }
                } catch (Exception ignored) {}
                final boolean fok = ok;
                runOnUiThread(() -> toast(fok ? Lang.tr("Backup সেভ হলো") : Lang.tr("Backup সেভ করা গেল না")));
            }).start();
        } else if (requestCode == REQ_IMPORT) {
            new Thread(() -> {
                StringBuilder sb = new StringBuilder();
                try {
                    InputStream in = getContentResolver().openInputStream(uri);
                    if (in != null) {
                        BufferedReader br = new BufferedReader(
                                new InputStreamReader(in, StandardCharsets.UTF_8));
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                        br.close();
                    }
                } catch (Exception ignored) {}
                final boolean ok = store.importJson(this, sb.toString());
                runOnUiThread(() -> {
                    toast(ok ? Lang.tr("Restore হলো") : Lang.tr("এই ফাইল VM Player backup নয়"));
                    if (ok) { Ui.init(this);
        Ui.applyDirection(this); recreate(); }
                });
            }).start();
        }
    }

    private long dirSize(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        long total = 0;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) total += dirSize(k);
        return total;
    }

    private void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteRecursive(k);
        }
        if (!f.equals(getCacheDir())) {
            try { f.delete(); } catch (Exception ignored) {}
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}
