package app.zenplay.player;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Text viewer (v4.0): TXT / MD / log / SRT / VTT / JSON / XML /
 * CSV / RTF (formatting stripped, text only).
 *
 * UTF-8 first (Bangla included), UTF-16/UTF-32 BOM honored,
 * windows-1252 fallback for legacy files. Font size, night mode,
 * line-wrap toggle, find with highlight + next/previous and
 * scroll resume. Very large files are capped and the user is
 * told only the first part is shown.
 */
public class TextViewerActivity extends Activity {
    private static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final int MAX_MATCHES = 2000;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private String docUri = "";
    private String docName = "";
    private String ext = "";
    private String content = "";
    private boolean truncated = false;
    private boolean rtfStripped = false;
    private boolean night = false;
    private boolean wrap = true;
    private int fontSp = 16;
    private boolean destroyed = false;
    private float pendingScrollFraction = -1f;

    private LinearLayout root;
    private ScrollView scroll;
    private HorizontalScrollView hScroll;
    private TextView textView;
    private TextView titleView;
    private LinearLayout findBar;
    private EditText findInput;
    private TextView findCount;
    private TextView fontLabel;

    private final ArrayList<Integer> matches = new ArrayList<>();
    private int currentMatch = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.install(this);
        Ui.init(this);
        Ui.applyDirection(this);
        night = DocLibrary.setting(this, "text_night", false);
        wrap = DocLibrary.setting(this, "text_wrap", true);
        fontSp = DocLibrary.settingInt(this, "text_font", 16);

        Intent in = getIntent();
        Uri data = in.getData();
        docUri = in.getStringExtra("uri");
        if (docUri == null && data != null) docUri = data.toString();
        if (docUri == null) docUri = "";
        docName = in.getStringExtra("name");
        if (docName == null) docName = "";
        ext = DocLibrary.extOf(docName);

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.addView(buildTopBar());
        findBar = buildFindBar();
        findBar.setVisibility(View.GONE);
        root.addView(findBar);
        buildTextArea();
        root.addView(buildBottomBar());
        setContentView(root);
        applyNight();

        if (docName.isEmpty()) {
            final Uri u = Uri.parse(docUri);
            new Thread(() -> {
                DocLibrary.DocItem d = DocLibrary.describe(this, u, "");
                ui.post(() -> {
                    if (d != null && !destroyed) {
                        docName = d.name;
                        ext = d.ext;
                        titleView.setText(docName);
                        DocLibrary.addRecent(this, d);
                    }
                });
            }).start();
        }
        pendingScrollFraction = DocLibrary.resume(this, docUri) / 100000f;
        loadText();
    }

    private LinearLayout buildTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.SURFACE);
        bar.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        android.widget.ImageButton back = Ui.iconButton(this,
                R.drawable.ic_back, Lang.t("back"));
        back.setOnClickListener(v -> onBackPressed());
        bar.addView(back, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        titleView = Ui.text(this, docName, 16, Ui.TEXT, true);
        titleView.setMaxLines(1);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleView.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        bar.addView(titleView, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.ImageButton find = Ui.iconButton(this,
                R.drawable.ic_search, Lang.t("doc_find"));
        find.setOnClickListener(v -> toggleFind(true));
        bar.addView(find, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        android.widget.ImageButton more = Ui.iconButton(this,
                R.drawable.ic_more, Lang.t("more"));
        more.setOnClickListener(v -> showMenu());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48));
        lp.setMarginStart(Ui.dp(this, 8));
        bar.addView(more, lp);
        return bar;
    }

    private LinearLayout buildFindBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.SURFACE);
        bar.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 8));
        findInput = new EditText(this);
        Ui.styleInput(findInput);
        findInput.setHint(Lang.t("doc_find_hint"));
        findInput.setSingleLine(true);
        findInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                runFind(s.toString());
            }
        });
        bar.addView(findInput, new LinearLayout.LayoutParams(0, -2, 1));
        findCount = Ui.text(this, "", 13, Ui.MUTED, false);
        findCount.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 4), 0);
        bar.addView(findCount);
        android.widget.ImageButton prev = Ui.iconButton(this,
                R.drawable.ic_prev, Lang.t("doc_find_prev"));
        prev.setOnClickListener(v -> stepMatch(-1));
        bar.addView(prev, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        android.widget.ImageButton next = Ui.iconButton(this,
                R.drawable.ic_next, Lang.t("doc_find_next"));
        next.setOnClickListener(v -> stepMatch(1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48));
        lp.setMarginStart(Ui.dp(this, 6));
        bar.addView(next, lp);
        android.widget.ImageButton close = Ui.iconButton(this,
                R.drawable.ic_close, Lang.t("cancel"));
        close.setOnClickListener(v -> toggleFind(false));
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48));
        lp2.setMarginStart(Ui.dp(this, 6));
        bar.addView(close, lp2);
        return bar;
    }

    private LinearLayout buildBottomBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.SURFACE);
        bar.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        android.widget.ImageButton smaller = Ui.iconButton(this,
                R.drawable.ic_zoom, Lang.t("doc_font_smaller"));
        smaller.setOnClickListener(v -> changeFont(-1));
        bar.addView(smaller, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        fontLabel = Ui.text(this, String.valueOf(fontSp), 15, Ui.TEXT, true);
        fontLabel.setGravity(Gravity.CENTER);
        bar.addView(fontLabel, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.ImageButton bigger = Ui.iconButton(this,
                R.drawable.ic_zoom, Lang.t("doc_font_bigger"));
        bigger.setOnClickListener(v -> changeFont(1));
        bar.addView(bigger, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        return bar;
    }

    /**
     * (Re)build the scrolling text area for wrap on/off, keeping
     * content, font and scroll fraction.
     */
    private void buildTextArea() {
        float fraction = scroll == null ? pendingScrollFraction
                : scrollFraction();
        if (scroll != null) root.removeView(scroll);
        textView = new TextView(this);
        textView.setTextIsSelectable(true);
        textView.setTextSize(fontSp);
        textView.setLineSpacing(Ui.dp(this, 3), 1.15f);
        textView.setPadding(Ui.dp(this, 16), Ui.dp(this, 14),
                Ui.dp(this, 16), Ui.dp(this, 24));
        if (isCodeExt(ext)) textView.setTypeface(Typeface.MONOSPACE);
        textView.setHorizontallyScrolling(!wrap);
        scroll = new ScrollView(this);
        if (wrap) {
            scroll.addView(textView, new ScrollView.LayoutParams(-1, -2));
        } else {
            hScroll = new HorizontalScrollView(this);
            hScroll.addView(textView,
                    new HorizontalScrollView.LayoutParams(-2, -2));
            scroll.addView(hScroll, new ScrollView.LayoutParams(-1, -2));
        }
        // Insert above the bottom bar (last child when present).
        int index = root.getChildCount();
        if (index > 0 && root.getChildAt(index - 1) != findBar
                && scroll.getParent() == null && index >= 3)
            index = index - 1;
        root.addView(scroll, index,
                new LinearLayout.LayoutParams(-1, 0, 1));
        if (!content.isEmpty()) textView.setText(content);
        applyNight();
        if (fraction > 0.001f) {
            final float f = fraction;
            scroll.post(() -> restoreScroll(f));
        }
    }

    private boolean isCodeExt(String e) {
        return "log".equals(e) || "json".equals(e) || "xml".equals(e)
                || "csv".equals(e) || "srt".equals(e) || "vtt".equals(e);
    }

    private void applyNight() {
        int bg = night ? Color.BLACK : Ui.BG;
        int fg = night ? Color.parseColor("#E8E8E8") : Ui.TEXT;
        root.setBackgroundColor(bg);
        if (scroll != null) scroll.setBackgroundColor(bg);
        if (textView != null) textView.setTextColor(fg);
    }

    private void changeFont(int delta) {
        int next = Math.max(11, Math.min(30, fontSp + delta));
        if (next == fontSp) return;
        fontSp = next;
        DocLibrary.putSettingInt(this, "text_font", fontSp);
        fontLabel.setText(String.valueOf(fontSp));
        textView.setTextSize(fontSp);
    }

    // ---------- Loading / decoding ----------

    private void loadText() {
        new Thread(() -> {
            String text = null;
            boolean cut = false;
            boolean rtf = false;
            try {
                InputStream in = getContentResolver()
                        .openInputStream(Uri.parse(docUri));
                if (in == null) throw new java.io.IOException("no stream");
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[64 * 1024];
                int n;
                try {
                    while ((n = in.read(buf)) > 0) {
                        if (bos.size() + n > MAX_BYTES) {
                            bos.write(buf, 0, MAX_BYTES - bos.size());
                            cut = true;
                            break;
                        }
                        bos.write(buf, 0, n);
                    }
                } finally {
                    in.close();
                }
                text = decodeText(bos.toByteArray());
                if ("rtf".equals(ext) || text.trim().startsWith("{\\rtf")) {
                    text = stripRtf(text);
                    rtf = true;
                }
            } catch (Throwable t) {
                text = null;
            }
            final String fText = text;
            final boolean fCut = cut;
            final boolean fRtf = rtf;
            ui.post(() -> {
                if (destroyed || isFinishing()) return;
                if (fText == null) {
                    Toast.makeText(this, Lang.t("doc_open_failed"),
                            Toast.LENGTH_LONG).show();
                    return;
                }
                content = fText;
                truncated = fCut;
                rtfStripped = fRtf;
                if (content.trim().isEmpty()) {
                    textView.setText(Lang.t("doc_text_empty"));
                } else {
                    textView.setText(content);
                }
                if (isCodeExt(ext)) textView.setTypeface(Typeface.MONOSPACE);
                if (truncated)
                    Toast.makeText(this, Lang.t("doc_text_truncated"),
                            Toast.LENGTH_LONG).show();
                else if (rtfStripped)
                    Toast.makeText(this, Lang.t("doc_rtf_note"),
                            Toast.LENGTH_LONG).show();
                if (pendingScrollFraction > 0.001f) {
                    final float f = pendingScrollFraction;
                    scroll.postDelayed(() -> restoreScroll(f), 120);
                }
            });
        }).start();
    }

    /**
     * Decode bytes: UTF-32/UTF-16/UTF-8 BOM, then strict UTF-8
     * (Bangla-safe), then windows-1252 for legacy files.
     */
    static String decodeText(byte[] bytes) {
        if (bytes.length >= 4) {
            int b0 = bytes[0] & 0xFF, b1 = bytes[1] & 0xFF;
            int b2 = bytes[2] & 0xFF, b3 = bytes[3] & 0xFF;
            if (b0 == 0xFF && b1 == 0xFE && b2 == 0 && b3 == 0)
                return new String(bytes, 4, bytes.length - 4,
                        Charset.forName("UTF-32LE"));
            if (b0 == 0 && b1 == 0 && b2 == 0xFE && b3 == 0xFF)
                return new String(bytes, 4, bytes.length - 4,
                        Charset.forName("UTF-32BE"));
        }
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB
                && (bytes[2] & 0xFF) == 0xBF)
            return new String(bytes, 3, bytes.length - 3,
                    Charset.forName("UTF-8"));
        if (bytes.length >= 2
                && ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE
                || (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF))
            return new String(bytes, Charset.forName("UTF-16"));
        try {
            return Charset.forName("UTF-8").newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return new String(bytes, Charset.forName("windows-1252"));
        }
    }

    /**
     * Minimal RTF text extraction: drops font/color/info groups,
     * control words and braces, keeps paragraph breaks and
     * hex escapes and unicode escapes. Formatting is lost.
     */
    static String stripRtf(String rtf) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        int skipDepth = 0;
        while (i < rtf.length()) {
            char c = rtf.charAt(i);
            if (c == '{') {
                // Peek: destination groups we never want as text.
                String rest = rtf.substring(i, Math.min(rtf.length(), i + 24));
                if (rest.startsWith("{\\fonttbl") || rest.startsWith("{\\colortbl")
                        || rest.startsWith("{\\stylesheet")
                        || rest.startsWith("{\\info")
                        || rest.startsWith("{\\*")) {
                    if (skipDepth == 0) skipDepth = 1;
                    else skipDepth++;
                    i++;
                    continue;
                }
                if (skipDepth > 0) skipDepth++;
                i++;
            } else if (c == '}') {
                if (skipDepth > 0) skipDepth--;
                i++;
            } else if (c == '\\' && i + 1 < rtf.length()) {
                char next = rtf.charAt(i + 1);
                if (next == '\'') {
                    if (skipDepth == 0 && i + 3 < rtf.length()) {
                        try {
                            int v = Integer.parseInt(
                                    rtf.substring(i + 2, i + 4), 16);
                            out.append((char) v);
                        } catch (NumberFormatException ignored) {}
                    }
                    i += 4;
                } else if (Character.isLetter(next)) {
                    int j = i + 1;
                    while (j < rtf.length()
                            && Character.isLetter(rtf.charAt(j))) j++;
                    String word = rtf.substring(i + 1, j);
                    int k = j;
                    if (k < rtf.length() && rtf.charAt(k) == '-') k++;
                    while (k < rtf.length()
                            && Character.isDigit(rtf.charAt(k))) k++;
                    String num = rtf.substring(j, k);
                    if (k < rtf.length() && rtf.charAt(k) == ' ') k++;
                    if (skipDepth == 0) {
                        if (word.equals("par") || word.equals("line"))
                            out.append('\n');
                        else if (word.equals("tab")) out.append('\t');
                        else if (word.equals("u") && !num.isEmpty()) {
                            try {
                                int v = Integer.parseInt(num);
                                if (v < 0) v += 65536;
                                out.append((char) v);
                                // Skip the fallback character.
                                if (k < rtf.length() && rtf.charAt(k) != '\\'
                                        && rtf.charAt(k) != '{'
                                        && rtf.charAt(k) != '}') k++;
                            } catch (NumberFormatException ignored) {}
                        }
                    }
                    i = k;
                } else {
                    if (skipDepth == 0
                            && (next == '\\' || next == '{' || next == '}'))
                        out.append(next);
                    i += 2;
                }
            } else {
                if (skipDepth == 0 && c != '\r' && c != '\n') out.append(c);
                i++;
            }
        }
        return out.toString().trim();
    }

    // ---------- Find ----------

    private void toggleFind(boolean show) {
        findBar.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            findInput.requestFocus();
        } else {
            matches.clear();
            currentMatch = -1;
            findCount.setText("");
            if (!content.isEmpty()) textView.setText(content);
        }
    }

    private void runFind(String query) {
        matches.clear();
        currentMatch = -1;
        if (query == null || query.isEmpty() || content.isEmpty()) {
            findCount.setText("");
            if (!content.isEmpty()) textView.setText(content);
            return;
        }
        String hay = content.toLowerCase(Locale.US);
        String needle = query.toLowerCase(Locale.US);
        int from = 0;
        while (matches.size() < MAX_MATCHES) {
            int at = hay.indexOf(needle, from);
            if (at < 0) break;
            matches.add(at);
            from = at + Math.max(1, needle.length());
        }
        if (matches.isEmpty()) {
            findCount.setText(Lang.t("doc_no_matches"));
            textView.setText(content);
            return;
        }
        currentMatch = 0;
        paintMatches(needle.length());
        scrollToMatch();
    }

    private void paintMatches(int len) {
        SpannableString sp = new SpannableString(content);
        int soft = Ui.tint(Ui.ACCENT, 70);
        for (int i = 0; i < matches.size(); i++) {
            int start = matches.get(i);
            int end = Math.min(content.length(), start + len);
            sp.setSpan(new BackgroundColorSpan(
                    i == currentMatch ? Ui.ACCENT : soft),
                    start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        textView.setText(sp);
        findCount.setText((currentMatch + 1) + " / " + matches.size());
    }

    private void stepMatch(int delta) {
        if (matches.isEmpty()) return;
        currentMatch = (currentMatch + delta + matches.size()) % matches.size();
        String q = findInput.getText().toString();
        paintMatches(q.length());
        scrollToMatch();
    }

    private void scrollToMatch() {
        if (currentMatch < 0 || currentMatch >= matches.size()) return;
        final int offset = matches.get(currentMatch);
        textView.post(() -> {
            if (destroyed || textView.getLayout() == null) return;
            int line = textView.getLayout().getLineForOffset(offset);
            int y = textView.getLayout().getLineTop(line)
                    + textView.getPaddingTop() - Ui.dp(this, 80);
            scroll.smoothScrollTo(0, Math.max(0, y));
        });
    }

    // ---------- Menu / scroll resume / lifecycle ----------

    private void showMenu() {
        List<Ui.PanelItem> items = new ArrayList<>();
        items.add(new Ui.PanelItem(R.drawable.ic_brightness,
                Lang.t("doc_night_mode"), null, false, night, () -> {
                    night = !night;
                    DocLibrary.putSetting(this, "text_night", night);
                    applyNight();
                }));
        items.add(new Ui.PanelItem(R.drawable.ic_list,
                Lang.t("doc_line_wrap"), null, false, wrap, () -> {
                    wrap = !wrap;
                    DocLibrary.putSetting(this, "text_wrap", wrap);
                    buildTextArea();
                }));
        items.add(new Ui.PanelItem(R.drawable.ic_zoom,
                Lang.t("doc_font_bigger"), null, false, false,
                () -> changeFont(1)));
        items.add(new Ui.PanelItem(R.drawable.ic_zoom,
                Lang.t("doc_font_smaller"), null, false, false,
                () -> changeFont(-1)));
        items.add(new Ui.PanelItem(R.drawable.ic_search,
                Lang.t("doc_find"), null, false, false,
                () -> toggleFind(true)));
        items.add(new Ui.PanelItem(R.drawable.ic_forward,
                Lang.t("doc_share"), null, false, false, this::share));
        Ui.showSidePanel(this, docName.isEmpty()
                ? Lang.t("doc_documents") : docName, items);
    }

    private void share() {
        DocLibrary.DocItem d = new DocLibrary.DocItem();
        d.uri = docUri;
        d.name = docName;
        d.ext = ext;
        d.mime = DocLibrary.mimeForExt(ext);
        d.type = DocLibrary.Type.TEXT;
        DocLibrary.share(this, d);
    }

    private float scrollFraction() {
        if (scroll == null || textView == null) return 0f;
        int total = textView.getHeight() - scroll.getHeight();
        if (total <= 0) return 0f;
        return Math.max(0f, Math.min(1f, scroll.getScrollY() / (float) total));
    }

    private void restoreScroll(float fraction) {
        if (scroll == null || textView == null) return;
        int total = textView.getHeight() - scroll.getHeight();
        if (total > 0) scroll.scrollTo(0, (int) (total * fraction));
    }

    @Override
    protected void onPause() {
        super.onPause();
        DocLibrary.saveResume(this, docUri,
                Math.round(scrollFraction() * 100000f));
    }

    @Override
    public void onBackPressed() {
        if (findBar.getVisibility() == View.VISIBLE) {
            toggleFind(false);
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        super.onDestroy();
    }
}
