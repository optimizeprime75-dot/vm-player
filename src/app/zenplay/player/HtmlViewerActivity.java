package app.zenplay.player;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.LinearLayout;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HTML viewer (v4.0): saved/local HTML pages in a WebView.
 *
 * The file is read and loaded with loadDataWithBaseURL so the
 * base directory still resolves relative images/CSS, while we can
 * inject the dark-mode style. JavaScript is OFF by default for
 * safety with saved pages and can be turned on from the menu
 * (remembered). Pinch zoom, find-in-page with next/previous,
 * internal link navigation, dark mode and scroll resume included.
 */
public class HtmlViewerActivity extends Activity {
    private static final int MAX_BYTES = 20 * 1024 * 1024;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private String docUri = "";
    private String docName = "";
    private String docPath = "";
    private boolean dark = false;
    private boolean jsOn = false;
    private boolean destroyed = false;
    private float pendingScrollFraction = -1f;
    private boolean restoredScroll = false;

    private WebView web;
    private LinearLayout findBar;
    private EditText findInput;
    private TextView findCount;
    private TextView titleView;

    private static final String DARK_CSS =
            "<style id=\"vm-dark\">"
            + "html{filter:invert(1) hue-rotate(180deg);background:#111;}"
            + "img,video,canvas,picture{filter:invert(1) hue-rotate(180deg);}"
            + "</style>";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.install(this);
        Ui.init(this);
        Ui.applyDirection(this);
        dark = DocLibrary.setting(this, "html_dark", false);
        jsOn = DocLibrary.setting(this, "html_js", false);

        Intent in = getIntent();
        Uri data = in.getData();
        docUri = in.getStringExtra("uri");
        if (docUri == null && data != null) docUri = data.toString();
        if (docUri == null) docUri = "";
        docName = in.getStringExtra("name");
        if (docName == null) docName = "";
        docPath = in.getStringExtra("path");
        if (docPath == null) docPath = "";

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.addView(buildTopBar());
        findBar = buildFindBar();
        findBar.setVisibility(View.GONE);
        root.addView(findBar);

        web = new WebView(this);
        configureWeb();
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        if (docName.isEmpty()) {
            final Uri u = Uri.parse(docUri);
            new Thread(() -> {
                DocLibrary.DocItem d = DocLibrary.describe(this, u, "");
                ui.post(() -> {
                    if (d != null && !destroyed) {
                        docName = d.name;
                        docPath = d.path;
                        titleView.setText(docName);
                        DocLibrary.addRecent(this, d);
                    }
                });
            }).start();
        }
        pendingScrollFraction =
                DocLibrary.resume(this, docUri) / 100000f;
        loadDocument(Uri.parse(docUri));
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
                String q = s.toString();
                if (q.isEmpty()) {
                    web.clearMatches();
                    findCount.setText("");
                } else {
                    web.findAllAsync(q);
                }
            }
        });
        bar.addView(findInput, new LinearLayout.LayoutParams(0, -2, 1));
        findCount = Ui.text(this, "", 13, Ui.MUTED, false);
        findCount.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 4), 0);
        bar.addView(findCount);
        android.widget.ImageButton prev = Ui.iconButton(this,
                R.drawable.ic_prev, Lang.t("doc_find_prev"));
        prev.setOnClickListener(v -> web.findNext(false));
        bar.addView(prev, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        android.widget.ImageButton next = Ui.iconButton(this,
                R.drawable.ic_next, Lang.t("doc_find_next"));
        next.setOnClickListener(v -> web.findNext(true));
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

    private void toggleFind(boolean show) {
        findBar.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            findInput.requestFocus();
        } else {
            web.clearMatches();
            findCount.setText("");
        }
    }

    private void configureWeb() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(jsOn);
        s.setDomStorageEnabled(jsOn);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        // Saved pages must not read other local files through JS.
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setLoadsImagesAutomatically(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setSupportZoom(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setDefaultTextEncodingName("UTF-8");
        web.setBackgroundColor(dark ? Color.BLACK : Color.WHITE);
        web.setFindListener((active, count, done) -> {
            if (count <= 0) findCount.setText(Lang.t("doc_no_matches"));
            else findCount.setText((active + 1) + " / " + count);
        });
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view,
                                                    WebResourceRequest req) {
                return handleLink(req.getUrl());
            }

            @SuppressWarnings("deprecation")
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleLink(Uri.parse(url));
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (!restoredScroll && pendingScrollFraction > 0.001f) {
                    restoredScroll = true;
                    final float f = pendingScrollFraction;
                    view.postDelayed(() -> {
                        if (destroyed) return;
                        int total = (int) (view.getContentHeight()
                                * view.getScale());
                        if (total > 0)
                            view.scrollTo(0, (int) (total * f));
                    }, 250);
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest req,
                                        WebResourceError err) {
                super.onReceivedError(view, req, err);
                if (req.isForMainFrame() && !destroyed)
                    Toast.makeText(HtmlViewerActivity.this,
                            Lang.t("doc_html_load_failed"),
                            Toast.LENGTH_LONG).show();
            }
        });
    }

    /** Internal links stay in the viewer; other schemes go out. */
    private boolean handleLink(Uri uri) {
        if (uri == null) return true;
        String scheme = uri.getScheme();
        if (scheme == null) return false;
        scheme = scheme.toLowerCase(Locale.US);
        if (scheme.equals("http") || scheme.equals("https")
                || scheme.equals("about") || scheme.equals("data")) {
            return false; // WebView loads it; Back returns here.
        }
        if (scheme.equals("file") || scheme.equals("content")) {
            String name = FileOps.baseName(uri.getPath() == null
                    ? "" : uri.getPath());
            DocLibrary.Type t = DocLibrary.typeFor(name, null);
            if (t == DocLibrary.Type.HTML) {
                loadDocument(uri);
            } else if (t != null) {
                final Uri u = uri;
                new Thread(() -> {
                    DocLibrary.DocItem d = DocLibrary.describe(this, u, name);
                    ui.post(() -> {
                        if (d != null && !destroyed)
                            DocLibrary.open(this, d);
                    });
                }).start();
            } else {
                openExternal(uri);
            }
            return true;
        }
        openExternal(uri);
        return true;
    }

    private void openExternal(Uri uri) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, uri);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
        } catch (Throwable t) {
            Toast.makeText(this, Lang.t("doc_open_failed"),
                    Toast.LENGTH_LONG).show();
        }
    }

    // ---------- Loading ----------

    private void loadDocument(final Uri uri) {
        new Thread(() -> {
            String html = null;
            String errorKey = null;
            try {
                byte[] bytes = readAll(uri);
                if (bytes == null) errorKey = "doc_html_too_large";
                else html = decodeHtml(bytes);
            } catch (Throwable t) {
                errorKey = "doc_html_load_failed";
            }
            final String fHtml = html;
            final String fErr = errorKey;
            ui.post(() -> {
                if (destroyed || isFinishing()) return;
                if (fErr != null || fHtml == null) {
                    Toast.makeText(this, Lang.t(fErr == null
                                    ? "doc_html_load_failed" : fErr),
                            Toast.LENGTH_LONG).show();
                    return;
                }
                String out = dark ? injectDark(fHtml) : fHtml;
                web.loadDataWithBaseURL(baseUrl(uri), out,
                        "text/html", "UTF-8", null);
            });
        }).start();
    }

    private byte[] readAll(Uri uri) throws Exception {
        InputStream in = getContentResolver().openInputStream(uri);
        if (in == null) throw new java.io.IOException("no stream");
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > MAX_BYTES) return null;
            }
            return bos.toByteArray();
        } finally {
            in.close();
        }
    }

    /** Directory base so relative images/CSS keep working. */
    private String baseUrl(Uri uri) {
        String path = docPath;
        if ((path == null || path.isEmpty()) && "file".equals(uri.getScheme()))
            path = uri.getPath();
        if (path != null && !path.isEmpty()) {
            String parent = FileOps.parentPath(path);
            if (!parent.isEmpty())
                return Uri.fromFile(new java.io.File(parent)).toString() + "/";
        }
        return null;
    }

    static String injectDark(String html) {
        String lower = html.toLowerCase(Locale.US);
        int head = lower.indexOf("</head>");
        if (head >= 0) return html.substring(0, head) + DARK_CSS
                + html.substring(head);
        int body = lower.indexOf("<body");
        if (body >= 0) return html.substring(0, body) + DARK_CSS
                + html.substring(body);
        return DARK_CSS + html;
    }

    /** Charset from BOM or meta tag, else UTF-8 with 1252 fallback. */
    static String decodeHtml(byte[] bytes) {
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB
                && (bytes[2] & 0xFF) == 0xBF)
            return new String(bytes, 3, bytes.length - 3,
                    Charset.forName("UTF-8"));
        if (bytes.length >= 2
                && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE)
            return new String(bytes, Charset.forName("UTF-16"));
        if (bytes.length >= 2
                && (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF)
            return new String(bytes, Charset.forName("UTF-16"));
        // Meta charset lives in the first chunk, ASCII-safe to scan.
        int scan = Math.min(bytes.length, 4096);
        String head = new String(bytes, 0, scan,
                Charset.forName("ISO-8859-1"));
        Matcher m = Pattern.compile(
                "charset\\s*=\\s*[\"']?([A-Za-z0-9_\\-]+)",
                Pattern.CASE_INSENSITIVE).matcher(head);
        if (m.find()) {
            try {
                return new String(bytes, Charset.forName(m.group(1)));
            } catch (Throwable ignored) {}
        }
        try {
            return Charset.forName("UTF-8").newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return new String(bytes, Charset.forName("windows-1252"));
        }
    }

    // ---------- Menu / lifecycle ----------

    private void showMenu() {
        List<Ui.PanelItem> items = new ArrayList<>();
        items.add(new Ui.PanelItem(R.drawable.ic_brightness,
                Lang.t("doc_dark_mode"), null, false, dark, () -> {
                    saveScroll();
                    dark = !dark;
                    DocLibrary.putSetting(this, "html_dark", dark);
                    web.setBackgroundColor(dark ? Color.BLACK : Color.WHITE);
                    restoredScroll = false;
                    pendingScrollFraction = scrollFraction();
                    loadDocument(Uri.parse(docUri));
                }));
        items.add(new Ui.PanelItem(R.drawable.ic_shield,
                Lang.t("doc_js"),
                Lang.t(jsOn ? "doc_js_on_hint" : "doc_js_off_hint"),
                false, jsOn, () -> {
                    saveScroll();
                    jsOn = !jsOn;
                    DocLibrary.putSetting(this, "html_js", jsOn);
                    web.getSettings().setJavaScriptEnabled(jsOn);
                    web.getSettings().setDomStorageEnabled(jsOn);
                    restoredScroll = false;
                    pendingScrollFraction = scrollFraction();
                    loadDocument(Uri.parse(docUri));
                }));
        items.add(new Ui.PanelItem(R.drawable.ic_zoom,
                Lang.t("doc_zoom_in"), null, false, false,
                () -> web.zoomIn()));
        items.add(new Ui.PanelItem(R.drawable.ic_zoom,
                Lang.t("doc_zoom_out"), null, false, false,
                () -> web.zoomOut()));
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
        d.ext = DocLibrary.extOf(docName);
        d.mime = "text/html";
        d.type = DocLibrary.Type.HTML;
        DocLibrary.share(this, d);
    }

    private float scrollFraction() {
        int total = (int) (web.getContentHeight() * web.getScale());
        if (total <= 0) return 0f;
        return Math.max(0f, Math.min(1f, web.getScrollY() / (float) total));
    }

    private void saveScroll() {
        DocLibrary.saveResume(this, docUri,
                Math.round(scrollFraction() * 100000f));
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveScroll();
    }

    @Override
    public void onBackPressed() {
        if (findBar.getVisibility() == View.VISIBLE) {
            toggleFind(false);
            return;
        }
        if (web.canGoBack()) {
            web.goBack();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        try {
            web.stopLoading();
            web.destroy();
        } catch (Throwable ignored) {}
        super.onDestroy();
    }
}
