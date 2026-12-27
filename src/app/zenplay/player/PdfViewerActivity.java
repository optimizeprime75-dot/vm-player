package app.zenplay.player;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PrintManager;
import android.text.InputType;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * PDF viewer (v4.0) on android.graphics.pdf.PdfRenderer.
 *
 * One page at a time with horizontal swipe, pinch zoom + pan,
 * double-tap zoom, page jump, thumbnail grid, night-mode invert,
 * per-document resume page and page bookmarks, share and print.
 * Rendering happens off the UI thread on a single executor;
 * PdfRenderer is not thread-safe, so every openPage/render/close
 * (including print) is serialized on rendererLock and only one
 * page is open at any moment. Rendered pages are cached.
 *
 * Honest limit: PdfRenderer cannot open password-protected PDFs
 * (it throws). That case shows a clear message instead of a
 * password prompt we cannot honor.
 */
public class PdfViewerActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Object rendererLock = new Object();
    private final ExecutorService renderExec = Executors.newSingleThreadExecutor();

    private String docUri = "";
    private String docName = "";
    private ParcelFileDescriptor fd;
    private PdfRenderer renderer;
    private int pageCount = 0;
    private int page = 0;
    private boolean night = false;
    private boolean barsVisible = true;
    private boolean destroyed = false;

    private PageView pageView;
    private LinearLayout topBar;
    private LinearLayout bottomBar;
    private TextView titleView;
    private TextView pageLabel;
    private android.widget.ImageButton bookmarkBtn;

    /** Rendered pages, byte-capped (about 3 full pages). */
    private final android.util.LruCache<Integer, Bitmap> pageCache =
            new android.util.LruCache<Integer, Bitmap>(24 * 1024 * 1024) {
                @Override protected int sizeOf(Integer k, Bitmap b) {
                    return b.getByteCount();
                }
            };
    private final android.util.LruCache<Integer, Bitmap> thumbCache =
            new android.util.LruCache<Integer, Bitmap>(8 * 1024 * 1024) {
                @Override protected int sizeOf(Integer k, Bitmap b) {
                    return b.getByteCount();
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.install(this);
        Ui.init(this);
        Ui.applyDirection(this);
        night = DocLibrary.setting(this, "pdf_night", false);

        Intent in = getIntent();
        Uri data = in.getData();
        docUri = in.getStringExtra("uri");
        if (docUri == null && data != null) docUri = data.toString();
        if (docUri == null) docUri = "";
        docName = in.getStringExtra("name");
        if (docName == null) docName = "";

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(night ? Color.BLACK : Ui.BG);

        topBar = buildTopBar();
        root.addView(topBar);
        pageView = new PageView(this);
        root.addView(pageView, new LinearLayout.LayoutParams(-1, 0, 1));
        bottomBar = buildBottomBar();
        root.addView(bottomBar);
        setContentView(root);

        if (docName.isEmpty()) {
            // Opened from another app: describe off-thread, then open.
            final Uri u = Uri.parse(docUri);
            new Thread(() -> {
                DocLibrary.DocItem d = DocLibrary.describe(this, u, "");
                ui.post(() -> {
                    if (d != null) {
                        docName = d.name;
                        titleView.setText(docName);
                        DocLibrary.addRecent(this, d);
                    }
                });
            }).start();
        }
        openDocument();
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
        bookmarkBtn = Ui.iconButton(this, R.drawable.ic_bookmark,
                Lang.t("doc_bookmark_add"));
        bookmarkBtn.setOnClickListener(v -> toggleBookmark());
        bar.addView(bookmarkBtn, new LinearLayout.LayoutParams(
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

    private LinearLayout buildBottomBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.SURFACE);
        bar.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        android.widget.ImageButton prev = Ui.iconButton(this,
                R.drawable.ic_prev, Lang.t("doc_prev_page"));
        prev.setOnClickListener(v -> goToPage(page - 1));
        bar.addView(prev, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        pageLabel = Ui.text(this, "", 15, Ui.TEXT, true);
        pageLabel.setGravity(Gravity.CENTER);
        pageLabel.setBackground(Ui.card(this, Ui.SURFACE2, 12));
        pageLabel.setMinHeight(Ui.dp(this, 48));
        pageLabel.setContentDescription(Lang.t("doc_go_to_page"));
        pageLabel.setClickable(true);
        pageLabel.setOnClickListener(v -> showJumpDialog());
        Ui.attachTooltip(pageLabel);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMarginStart(Ui.dp(this, 8));
        lp.setMarginEnd(Ui.dp(this, 8));
        bar.addView(pageLabel, lp);
        android.widget.ImageButton next = Ui.iconButton(this,
                R.drawable.ic_next, Lang.t("doc_next_page"));
        next.setOnClickListener(v -> goToPage(page + 1));
        bar.addView(next, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        return bar;
    }

    // ---------- Open / close ----------

    private void openDocument() {
        new Thread(() -> {
            String errorKey = null;
            try {
                Uri uri = Uri.parse(docUri);
                if ("file".equals(uri.getScheme())) {
                    fd = ParcelFileDescriptor.open(new File(uri.getPath()),
                            ParcelFileDescriptor.MODE_READ_ONLY);
                } else {
                    fd = getContentResolver().openFileDescriptor(uri, "r");
                }
                if (fd == null) throw new IOException("no fd");
                synchronized (rendererLock) {
                    renderer = new PdfRenderer(fd);
                    pageCount = renderer.getPageCount();
                }
                if (pageCount <= 0) errorKey = "doc_pdf_empty";
            } catch (SecurityException e) {
                // PdfRenderer throws for password-protected files.
                errorKey = "doc_pdf_password";
            } catch (Throwable t) {
                String m = t.getMessage();
                errorKey = m != null && m.toLowerCase().contains("password")
                        ? "doc_pdf_password" : "doc_pdf_corrupt";
            }
            final String err = errorKey;
            ui.post(() -> {
                if (destroyed || isFinishing()) return;
                if (err != null) {
                    showErrorAndFinish(err);
                    return;
                }
                long resume = DocLibrary.resume(this, docUri);
                page = (int) Math.max(0, Math.min(resume, pageCount - 1));
                updateChrome();
                pageView.requestPage(page);
            });
        }).start();
    }

    private void showErrorAndFinish(String key) {
        Ui.dialog(this)
                .setIcon(R.drawable.ic_info)
                .setTitle(docName.isEmpty() ? Lang.t("doc_documents") : docName)
                .setMessage(Lang.t(key))
                .setCancelable(false)
                .setPositiveButton(Lang.t("ok"), (d, w) -> finish())
                .show();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (pageCount > 0) DocLibrary.saveResume(this, docUri, page);
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        renderExec.shutdownNow();
        synchronized (rendererLock) {
            try { if (renderer != null) renderer.close(); } catch (Throwable ignored) {}
            renderer = null;
            try { if (fd != null) fd.close(); } catch (Throwable ignored) {}
            fd = null;
        }
        pageCache.evictAll();
        thumbCache.evictAll();
        super.onDestroy();
    }

    // ---------- Navigation / chrome ----------

    private void goToPage(int target) {
        if (pageCount <= 0) return;
        int t = Math.max(0, Math.min(target, pageCount - 1));
        if (t == page && pageView.hasBitmap()) return;
        page = t;
        pageView.resetZoom();
        updateChrome();
        pageView.requestPage(page);
        DocLibrary.saveResume(this, docUri, page);
    }

    private void updateChrome() {
        pageLabel.setText((page + 1) + " / " + pageCount);
        boolean marked = DocLibrary.isBookmarked(this, docUri, page);
        bookmarkBtn.setColorFilter(marked ? Ui.ACCENT : Ui.TEXT);
        bookmarkBtn.setContentDescription(Lang.t(marked
                ? "doc_bookmark_remove" : "doc_bookmark_add"));
    }

    private void toggleBars() {
        barsVisible = !barsVisible;
        topBar.setVisibility(barsVisible ? View.VISIBLE : View.GONE);
        bottomBar.setVisibility(barsVisible ? View.VISIBLE : View.GONE);
    }

    private void toggleBookmark() {
        if (pageCount <= 0) return;
        boolean now = DocLibrary.toggleBookmark(this, docUri, page);
        updateChrome();
        Toast.makeText(this, Lang.t(now
                        ? "doc_bookmarked" : "doc_bookmark_removed"),
                Toast.LENGTH_SHORT).show();
    }

    private void showMenu() {
        List<Ui.PanelItem> items = new ArrayList<>();
        items.add(new Ui.PanelItem(R.drawable.ic_grid,
                Lang.t("doc_thumbnails"), null, false, false,
                this::showThumbnails));
        items.add(new Ui.PanelItem(R.drawable.ic_bookmark,
                Lang.t("doc_bookmarks"), null, false, false,
                this::showBookmarks));
        items.add(new Ui.PanelItem(R.drawable.ic_brightness,
                Lang.t("doc_night_mode"), null, false, night, () -> {
                    night = !night;
                    DocLibrary.putSetting(this, "pdf_night", night);
                    pageView.invalidate();
                }));
        items.add(new Ui.PanelItem(R.drawable.ic_forward,
                Lang.t("doc_share"), null, false, false, this::share));
        items.add(new Ui.PanelItem(R.drawable.ic_download,
                Lang.t("doc_print"), null, false, false, this::print));
        Ui.showSidePanel(this, docName.isEmpty()
                ? Lang.t("doc_documents") : docName, items);
    }

    private void showJumpDialog() {
        if (pageCount <= 0) return;
        final EditText input = new EditText(this);
        Ui.styleInput(input);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setHint(Lang.t("doc_page_hint") + " (1 - " + pageCount + ")");
        input.setText(String.valueOf(page + 1));
        input.setSelection(input.getText().length());
        Ui.dialog(this)
                .setIcon(R.drawable.ic_list)
                .setTitle(Lang.t("doc_go_to_page"))
                .setView(input)
                .setPositiveButton(Lang.t("open"), (d, w) -> {
                    try {
                        int n = Integer.parseInt(input.getText().toString().trim());
                        if (n < 1 || n > pageCount) throw new NumberFormatException();
                        goToPage(n - 1);
                    } catch (NumberFormatException e) {
                        Toast.makeText(this, Lang.t("doc_page_invalid"),
                                Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton(Lang.t("cancel"), null)
                .show();
    }

    private void showBookmarks() {
        TreeSet<Integer> marks = DocLibrary.bookmarks(this, docUri);
        if (marks.isEmpty()) {
            Toast.makeText(this, Lang.t("doc_no_bookmarks"),
                    Toast.LENGTH_LONG).show();
            return;
        }
        final ArrayList<Integer> pages = new ArrayList<>(marks);
        String[] labels = new String[pages.size()];
        for (int i = 0; i < pages.size(); i++)
            labels[i] = Lang.t("doc_page") + " " + (pages.get(i) + 1);
        Ui.dialog(this)
                .setIcon(R.drawable.ic_bookmark)
                .setTitle(Lang.t("doc_bookmarks"))
                .setItems(labels, (d, which) -> goToPage(pages.get(which)))
                .show();
    }

    private void showThumbnails() {
        if (pageCount <= 0) return;
        GridView grid = new GridView(this);
        grid.setNumColumns(3);
        grid.setVerticalSpacing(Ui.dp(this, 8));
        grid.setHorizontalSpacing(Ui.dp(this, 8));
        grid.setPadding(0, Ui.dp(this, 4), 0, 0);
        final android.app.Dialog[] holder = new android.app.Dialog[1];
        grid.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return pageCount; }
            @Override public Object getItem(int pos) { return pos; }
            @Override public long getItemId(int pos) { return pos; }
            @Override public View getView(int pos, View convert, ViewGroup parent) {
                LinearLayout cell;
                ImageView img;
                TextView num;
                if (convert instanceof LinearLayout) {
                    cell = (LinearLayout) convert;
                    img = (ImageView) cell.getChildAt(0);
                    num = (TextView) cell.getChildAt(1);
                } else {
                    cell = new LinearLayout(PdfViewerActivity.this);
                    cell.setOrientation(LinearLayout.VERTICAL);
                    cell.setGravity(Gravity.CENTER);
                    cell.setPadding(Ui.dp(PdfViewerActivity.this, 6),
                            Ui.dp(PdfViewerActivity.this, 6),
                            Ui.dp(PdfViewerActivity.this, 6),
                            Ui.dp(PdfViewerActivity.this, 6));
                    img = new ImageView(PdfViewerActivity.this);
                    img.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    img.setBackgroundColor(Color.WHITE);
                    cell.addView(img, new LinearLayout.LayoutParams(
                            Ui.dp(PdfViewerActivity.this, 96),
                            Ui.dp(PdfViewerActivity.this, 128)));
                    num = Ui.text(PdfViewerActivity.this, "", 13, Ui.TEXT, false);
                    num.setGravity(Gravity.CENTER);
                    cell.addView(num);
                }
                cell.setBackground(Ui.card(PdfViewerActivity.this,
                        pos == page ? Ui.tint(Ui.ACCENT, 40) : Ui.SURFACE2, 12));
                num.setText(String.valueOf(pos + 1));
                img.setTag(pos);
                Bitmap cached = thumbCache.get(pos);
                if (cached != null) {
                    img.setImageBitmap(cached);
                } else {
                    img.setImageBitmap(null);
                    renderThumb(pos, img);
                }
                cell.setOnClickListener(v -> {
                    if (holder[0] != null) holder[0].dismiss();
                    goToPage(pos);
                });
                return cell;
            }
        });
        holder[0] = Ui.dialog(this)
                .setIcon(R.drawable.ic_grid)
                .setTitle(Lang.t("doc_thumbnails"))
                .setView(grid)
                .setNegativeButton(Lang.t("cancel"), null)
                .show();
        grid.post(() -> grid.setSelection(page));
    }

    private DocLibrary.DocItem asDocItem() {
        DocLibrary.DocItem d = new DocLibrary.DocItem();
        d.uri = docUri;
        d.name = docName;
        d.ext = DocLibrary.extOf(docName);
        d.mime = "application/pdf";
        d.type = DocLibrary.Type.PDF;
        return d;
    }

    private void share() {
        DocLibrary.share(this, asDocItem());
    }

    // ---------- Print ----------

    private void print() {
        PrintManager pm = (PrintManager) getSystemService(Context.PRINT_SERVICE);
        if (pm == null || pageCount <= 0) {
            Toast.makeText(this, Lang.t("doc_print_failed"),
                    Toast.LENGTH_LONG).show();
            return;
        }
        String job = docName.isEmpty() ? Lang.t("doc_documents") : docName;
        try {
            pm.print(job, new PrintDocumentAdapter() {
                @Override
                public void onLayout(PrintAttributes oldAttrs,
                                     PrintAttributes newAttrs,
                                     CancellationSignal signal,
                                     LayoutResultCallback callback,
                                     Bundle extras) {
                    if (signal.isCanceled()) { callback.onLayoutCancelled(); return; }
                    PrintDocumentInfo info = new PrintDocumentInfo.Builder(job)
                            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                            .setPageCount(pageCount)
                            .build();
                    callback.onLayoutFinished(info, true);
                }

                @Override
                public void onWrite(PageRange[] ranges,
                                    ParcelFileDescriptor destination,
                                    CancellationSignal signal,
                                    WriteResultCallback callback) {
                    PdfDocument doc = new PdfDocument();
                    try {
                        for (int i = 0; i < pageCount; i++) {
                            if (signal.isCanceled()) {
                                callback.onWriteCancelled();
                                return;
                            }
                            Bitmap bmp = renderPage(i, 1240);
                            if (bmp == null) continue;
                            PdfDocument.PageInfo info =
                                    new PdfDocument.PageInfo.Builder(
                                            bmp.getWidth(), bmp.getHeight(), i)
                                            .create();
                            PdfDocument.Page pg = doc.startPage(info);
                            pg.getCanvas().drawBitmap(bmp, 0, 0, null);
                            doc.finishPage(pg);
                        }
                        FileOutputStream out =
                                new FileOutputStream(destination.getFileDescriptor());
                        doc.writeTo(out);
                        out.flush();
                        callback.onWriteFinished(
                                new PageRange[]{PageRange.ALL_PAGES});
                    } catch (Throwable t) {
                        callback.onWriteFailed(t.getMessage());
                    } finally {
                        try { doc.close(); } catch (Throwable ignored) {}
                    }
                }
            }, null);
        } catch (Throwable t) {
            // Fallback: hand the file to another app to print/view.
            try {
                Intent view = new Intent(Intent.ACTION_VIEW);
                view.setDataAndType(Uri.parse(docUri), "application/pdf");
                view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(view, Lang.t("doc_open_with")));
            } catch (Throwable ignored) {
                Toast.makeText(this, Lang.t("doc_print_failed"),
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    // ---------- Rendering (serialized, off UI thread) ----------

    /**
     * Render one page at the given pixel width. Safe to call from
     * any thread; the renderer lock guarantees a single open page.
     */
    private Bitmap renderPage(int index, int targetWidth) {
        synchronized (rendererLock) {
            if (renderer == null || index < 0 || index >= pageCount) return null;
            PdfRenderer.Page pg = null;
            try {
                pg = renderer.openPage(index);
                int w = Math.max(64, Math.min(targetWidth, 2048));
                int h = Math.max(64, (int) ((long) w * pg.getHeight()
                        / Math.max(1, pg.getWidth())));
                Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                bmp.eraseColor(Color.WHITE);
                pg.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                return bmp;
            } catch (Throwable t) {
                return null;
            } finally {
                if (pg != null) try { pg.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private void renderThumb(final int index, final ImageView img) {
        if (destroyed) return;
        try {
            renderExec.execute(() -> {
                Bitmap bmp = renderPage(index, Ui.dp(this, 192));
                if (bmp != null) thumbCache.put(index, bmp);
                ui.post(() -> {
                    if (!destroyed && Integer.valueOf(index).equals(img.getTag())
                            && bmp != null)
                        img.setImageBitmap(bmp);
                });
            });
        } catch (Throwable ignored) {}
    }

    // ---------- Page view: swipe / pinch / pan ----------

    private class PageView extends View {
        private Bitmap bitmap;
        private int bitmapPage = -1;
        private float zoom = 1f;          // 1 = fit width
        private float panX = 0f, panY = 0f;
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final ScaleGestureDetector scaleDetector;
        private final GestureDetector gestureDetector;
        private float downX, downY, lastX, lastY;
        private boolean swiping = false;

        PageView(Context c) {
            super(c);
            setBackgroundColor(night ? Color.BLACK : Ui.BG);
            scaleDetector = new ScaleGestureDetector(c,
                    new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                        @Override
                        public boolean onScale(ScaleGestureDetector d) {
                            float old = zoom;
                            zoom = clamp(zoom * d.getScaleFactor(), 1f, 5f);
                            if (zoom != old) {
                                // Keep the pinch focus point stable.
                                float fx = d.getFocusX(), fy = d.getFocusY();
                                panX = fx - (fx - panX) * (zoom / old);
                                panY = fy - (fy - panY) * (zoom / old);
                                clampPan();
                                invalidate();
                            }
                            return true;
                        }
                    });
            gestureDetector = new GestureDetector(c,
                    new GestureDetector.SimpleOnGestureListener() {
                        @Override
                        public boolean onDoubleTap(MotionEvent e) {
                            if (zoom > 1.01f) {
                                resetZoom();
                            } else {
                                zoom = 2.5f;
                                panX = e.getX() - e.getX() * zoom
                                        + (getWidth() * (zoom - 1f)) / 2f;
                                panY = e.getY() - e.getY() * zoom;
                                clampPan();
                            }
                            invalidate();
                            return true;
                        }

                        @Override
                        public boolean onSingleTapConfirmed(MotionEvent e) {
                            toggleBars();
                            return true;
                        }
                    });
        }

        boolean hasBitmap() { return bitmap != null && bitmapPage == page; }

        void resetZoom() {
            zoom = 1f;
            panX = 0f;
            panY = 0f;
        }

        void requestPage(final int index) {
            Bitmap cached = pageCache.get(index);
            if (cached != null) {
                bitmap = cached;
                bitmapPage = index;
                clampPan();
                invalidate();
            }
            final int width = Math.max(getWidth(), Ui.dp(getContext(), 360));
            try {
                renderExec.execute(() -> {
                    // Render at 2x view width so pinch zoom stays sharp.
                    Bitmap bmp = renderPage(index, width * 2);
                    if (bmp != null) pageCache.put(index, bmp);
                    // Prefetch neighbours for smooth swiping.
                    if (index + 1 < pageCount && pageCache.get(index + 1) == null) {
                        Bitmap n = renderPage(index + 1, width * 2);
                        if (n != null) pageCache.put(index + 1, n);
                    }
                    if (index - 1 >= 0 && pageCache.get(index - 1) == null) {
                        Bitmap p = renderPage(index - 1, width * 2);
                        if (p != null) pageCache.put(index - 1, p);
                    }
                    ui.post(() -> {
                        if (destroyed || page != index || bmp == null) return;
                        bitmap = bmp;
                        bitmapPage = index;
                        clampPan();
                        invalidate();
                    });
                });
            } catch (Throwable ignored) {}
        }

        private float clamp(float v, float lo, float hi) {
            return Math.max(lo, Math.min(hi, v));
        }

        /** Displayed page size at current zoom. */
        private float[] displaySize() {
            if (bitmap == null) return new float[]{getWidth(), getHeight()};
            float fitW = getWidth();
            float fitH = fitW * bitmap.getHeight() / (float) bitmap.getWidth();
            if (fitH > getHeight() && zoom <= 1.01f) {
                // Tall page: fit height instead so it is fully visible.
                fitH = getHeight();
                fitW = fitH * bitmap.getWidth() / (float) bitmap.getHeight();
            }
            return new float[]{fitW * zoom, fitH * zoom};
        }

        private void clampPan() {
            float[] s = displaySize();
            float minX = Math.min(0, getWidth() - s[0]);
            float maxX = Math.max(0, (getWidth() - s[0]) / 2f);
            float minY = Math.min(0, getHeight() - s[1]);
            float maxY = Math.max(0, (getHeight() - s[1]) / 2f);
            panX = clamp(panX, minX, maxX);
            panY = clamp(panY, minY, maxY);
            if (zoom <= 1.01f) {
                // Centered when fitted.
                panX = (getWidth() - s[0]) / 2f;
                panY = (getHeight() - s[1]) / 2f;
            }
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            clampPan();
            if (pageCount > 0 && (bitmap == null
                    || bitmap.getWidth() < w * 1.8f)) requestPage(page);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            canvas.drawColor(night ? Color.BLACK : Ui.BG);
            if (bitmap == null) return;
            float[] s = displaySize();
            if (night) {
                ColorMatrix invert = new ColorMatrix(new float[]{
                        -1, 0, 0, 0, 255,
                        0, -1, 0, 0, 255,
                        0, 0, -1, 0, 255,
                        0, 0, 0, 1, 0});
                paint.setColorFilter(new ColorMatrixColorFilter(invert));
            } else {
                paint.setColorFilter(null);
            }
            android.graphics.RectF dst = new android.graphics.RectF(
                    panX, panY, panX + s[0], panY + s[1]);
            canvas.drawBitmap(bitmap, null, dst, paint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            scaleDetector.onTouchEvent(e);
            gestureDetector.onTouchEvent(e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = lastX = e.getX();
                    downY = lastY = e.getY();
                    swiping = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (e.getPointerCount() > 1) return true;
                    float dx = e.getX() - lastX;
                    float dy = e.getY() - lastY;
                    lastX = e.getX();
                    lastY = e.getY();
                    if (zoom > 1.01f) {
                        panX += dx;
                        panY += dy;
                        clampPan();
                        invalidate();
                    } else if (Math.abs(e.getX() - downX) > Ui.dp(getContext(), 24)
                            && Math.abs(e.getX() - downX)
                                    > Math.abs(e.getY() - downY) * 1.5f) {
                        swiping = true;
                        panX = (getWidth() - displaySize()[0]) / 2f
                                + (e.getX() - downX) * 0.6f;
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (swiping && zoom <= 1.01f) {
                        float total = e.getX() - downX;
                        boolean rtl = Lang.isRtl();
                        if (total < -Ui.dp(getContext(), 64))
                            goToPage(page + (rtl ? -1 : 1));
                        else if (total > Ui.dp(getContext(), 64))
                            goToPage(page + (rtl ? 1 : -1));
                        else {
                            clampPan();
                            invalidate();
                        }
                    }
                    swiping = false;
                    return true;
                default:
                    return true;
            }
        }
    }
}
