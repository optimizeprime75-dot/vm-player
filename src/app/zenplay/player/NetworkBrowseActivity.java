package app.zenplay.player;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.interfaces.IMedia;
import org.videolan.libvlc.util.MediaBrowser;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;

/**
 * Network folder browsing (v2.1): SMB/FTP shares and UPnP/DLNA
 * discovery via libVLC's MediaBrowser (the same helper VLC-Android
 * uses), with a manual FTP LIST fallback if libVLC returns nothing.
 * Tap a folder to go in, tap a media file to play it in the Power
 * player (queue = media files in the current folder).
 */
public class NetworkBrowseActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private LibVLC libVlc;
    private MediaBrowser browser;
    private WifiManager.MulticastLock multicastLock;
    private boolean discoverMode = false;
    private boolean browseEnded = false;
    private int browseGen = 0;

    private static class Entry {
        String uri, title;
        boolean folder;
        long duration;
    }

    private final ArrayList<Entry> entries = new ArrayList<>();
    private final ArrayList<String> stack = new ArrayList<>(); // urls, top = current
    private ListView list;
    private TextView pathView, statusView;
    private ProgressBar progress;
    private BaseAdapter adapter;

    private static final HashSet<String> MEDIA_EXT = new HashSet<>();
    static {
        String[] exts = {"mp4", "mkv", "avi", "mov", "webm", "flv", "mpg", "mpeg",
                "3gp", "ts", "m2ts", "wmv", "m4v", "mp3", "flac", "wav", "aac",
                "m4a", "ogg", "oga", "opus", "wma", "m3u8"};
        Collections.addAll(MEDIA_EXT, exts);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.install(this);
        Ui.init(this);
        Ui.applyDirection(this);
        discoverMode = getIntent() != null && getIntent().getBooleanExtra("discover", false);
        String startUrl = getIntent() == null ? null : getIntent().getStringExtra("url");
        buildUi();
        initEngine(startUrl);
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 10));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageButton back = Ui.iconButton(this, R.drawable.ic_back, Lang.t("back"));
        back.setOnClickListener(v -> onBackPressed());
        top.addView(back);
        TextView title = Ui.text(this,
                discoverMode ? Lang.tr(" DLNA / Network খুঁজুন") : Lang.tr(" Network ফোল্ডার"),
                20, Ui.TEXT, true);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.ImageButton refresh = Ui.iconButton(this, R.drawable.ic_refresh, Lang.t("refresh"));
        refresh.setOnClickListener(v -> {
            if (!stack.isEmpty()) browse(stack.get(stack.size() - 1), false);
            else if (discoverMode) startDiscovery();
        });
        top.addView(refresh);
        android.widget.ImageButton downloads = Ui.iconButton(
                this, R.drawable.ic_download, Lang.t("downloads"));
        downloads.setOnClickListener(v ->
                startActivity(new Intent(this, DownloadsActivity.class)));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-2, -2);
        dlp.leftMargin = Ui.dp(this, 8);
        top.addView(downloads, dlp);
        root.addView(top);

        pathView = Ui.text(this, "", 13, Ui.MUTED, false);
        pathView.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 2));
        root.addView(pathView);

        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        statusRow.addView(progress, new LinearLayout.LayoutParams(
                Ui.dp(this, 22), Ui.dp(this, 22)));
        statusView = Ui.text(this, "", 14, Ui.MUTED, false);
        statusView.setPadding(Ui.dp(this, 10), 0, 0, 0);
        statusRow.addView(statusView, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(statusRow);

        list = new ListView(this);
        list.setDivider(null);
        adapter = new BaseAdapter() {
            @Override public int getCount() { return entries.size(); }
            @Override public Object getItem(int pos) { return entries.get(pos); }
            @Override public long getItemId(int pos) { return pos; }
            @Override
            public View getView(int pos, View convert, ViewGroup parent) {
                LinearLayout row;
                TextView icon, title, sub;
                android.widget.ImageButton downloadBtn;
                if (convert instanceof LinearLayout
                        && ((LinearLayout) convert).getChildCount() == 3) {
                    row = (LinearLayout) convert;
                    icon = (TextView) row.getChildAt(0);
                    LinearLayout texts = (LinearLayout) row.getChildAt(1);
                    title = (TextView) texts.getChildAt(0);
                    sub = (TextView) texts.getChildAt(1);
                    downloadBtn = (android.widget.ImageButton) row.getChildAt(2);
                } else {
                    row = new LinearLayout(NetworkBrowseActivity.this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(Ui.dp(NetworkBrowseActivity.this, 8),
                            Ui.dp(NetworkBrowseActivity.this, 10),
                            Ui.dp(NetworkBrowseActivity.this, 8),
                            Ui.dp(NetworkBrowseActivity.this, 10));
                    icon = Ui.text(NetworkBrowseActivity.this, "", 24, Ui.ACCENT, false);
                    row.addView(icon);
                    LinearLayout texts = new LinearLayout(NetworkBrowseActivity.this);
                    texts.setOrientation(LinearLayout.VERTICAL);
                    texts.setPadding(Ui.dp(NetworkBrowseActivity.this, 12), 0, 0, 0);
                    title = Ui.text(NetworkBrowseActivity.this, "", 16, Ui.TEXT, true);
                    title.setMaxLines(2);
                    sub = Ui.text(NetworkBrowseActivity.this, "", 12, Ui.MUTED, false);
                    sub.setMaxLines(1);
                    texts.addView(title);
                    texts.addView(sub);
                    row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
                    downloadBtn = Ui.iconButton(NetworkBrowseActivity.this,
                            R.drawable.ic_download, Lang.t("download"));
                    row.addView(downloadBtn);
                }
                if (pos < entries.size()) {
                    Entry e = entries.get(pos);
                    icon.setText(e.folder ? Lang.t("folders") : (isAudio(e.uri) ? Lang.t("music") : Lang.t("video")));
                    title.setText(e.title);
                    sub.setText(e.folder ? Lang.tr("ফোল্ডার — চাপ দিয়ে ঢুকুন")
                            : (e.duration > 0 ? Ui.fmtTime(e.duration) : Lang.tr("চাপ দিয়ে চালান")));
                    downloadBtn.setVisibility(e.folder ? View.GONE : View.VISIBLE);
                    downloadBtn.setContentDescription(Lang.t("download"));
                    downloadBtn.setOnClickListener(v ->
                            DownloadService.enqueue(
                                    NetworkBrowseActivity.this, e.uri, e.title));
                }
                return row;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, pos, id) -> onEntryClick(pos));
        list.setOnItemLongClickListener((parent, view, pos, id) -> {
            if (pos < 0 || pos >= entries.size()) return true;
            Entry e = entries.get(pos);
            ArrayList<Ui.PanelItem> items = new ArrayList<>();
            items.add(new Ui.PanelItem(
                    e.folder ? R.drawable.ic_folder : R.drawable.ic_play,
                    e.folder ? Lang.t("open") : Lang.t("play"),
                    () -> onEntryClick(pos)));
            if (!e.folder) {
                items.add(new Ui.PanelItem(R.drawable.ic_download,
                        Lang.t("download"),
                        () -> DownloadService.enqueue(this, e.uri, e.title)));
            }
            items.add(new Ui.PanelItem(R.drawable.ic_save, Lang.t("copy_link"),
                    () -> {
                        ClipboardManager cm = (ClipboardManager)
                                getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setPrimaryClip(ClipData.newPlainText("link", e.uri));
                            Toast.makeText(this, Lang.tr("link কপি হলো "),
                                    Toast.LENGTH_SHORT).show();
                        }
                    }));
            Ui.showSidePanel(this, e.title, items);
            return true;
        });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    private void initEngine(final String startUrl) {
        setStatus(true, Lang.tr("Power engine চালু হচ্ছে…"));
        new Thread(() -> {
            LibVLC vlc = null;
            String error = null;
            try {
                ArrayList<String> options = new ArrayList<>();
                options.add("--no-video-title-show");
                options.add("--network-caching=2000");
                vlc = new LibVLC(getApplicationContext(), options);
            } catch (Throwable t) {
                error = String.valueOf(t);
            }
            final LibVLC fvlc = vlc;
            final String ferror = error;
            ui.post(() -> {
                if (isFinishing()) {
                    if (fvlc != null) try { fvlc.release(); } catch (Exception ignored) {}
                    return;
                }
                if (fvlc == null) {
                    setStatus(false, Lang.tr("Power engine চালু করা গেল না: ") + ferror);
                    return;
                }
                libVlc = fvlc;
                browser = new MediaBrowser(libVlc, new MediaBrowser.EventListener() {
                    @Override
                    public void onMediaAdded(int index, IMedia media) {
                        ui.post(() -> addEntry(media));
                    }
                    @Override
                    public void onMediaRemoved(int index, IMedia media) {
                        ui.post(() -> {
                            try {
                                String uri = media.getUri() == null
                                        ? "" : media.getUri().toString();
                                for (int i = entries.size() - 1; i >= 0; i--) {
                                    if (entries.get(i).uri.equals(uri)) entries.remove(i);
                                }
                                adapter.notifyDataSetChanged();
                            } catch (Exception ignored) {}
                        });
                    }
                    @Override
                    public void onBrowseEnd() {
                        ui.post(() -> onBrowseFinished());
                    }
                }, ui);
                if (discoverMode) startDiscovery();
                else if (startUrl != null && !startUrl.isEmpty()) browse(startUrl, true);
                else setStatus(false, Lang.tr("কোনো ঠিকানা দেওয়া হয়নি।"));
            });
        }).start();
    }

    private void setStatus(boolean loading, String text) {
        progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        statusView.setText(text == null ? "" : text);
    }

    /** Hide password in shown path: smb://user:pass@host/share -> smb://user@host/share */
    private String maskUrl(String url) {
        if (url == null) return "";
        try {
            Uri u = Uri.parse(url);
            String userInfo = u.getUserInfo();
            if (userInfo != null && userInfo.contains(":")) {
                String user = userInfo.substring(0, userInfo.indexOf(':'));
                return url.replace(userInfo + "@", user + "@");
            }
        } catch (Exception ignored) {}
        return url;
    }

    private void browse(String url, boolean push) {
        if (browser == null) return;
        if (push) stack.add(url);
        else if (stack.isEmpty()) stack.add(url);
        else stack.set(stack.size() - 1, url);
        entries.clear();
        adapter.notifyDataSetChanged();
        browseEnded = false;
        final int gen = ++browseGen;
        pathView.setText(maskUrl(url));
        setStatus(true, Lang.tr("ফোল্ডার পড়া হচ্ছে… (server চালু ও একই Wi-Fi-তে থাকতে হবে)"));
        try {
            browser.browse(Uri.parse(url), MediaBrowser.Flag.Interact);
        } catch (Throwable t) {
            setStatus(false, Lang.tr("ঘোরা শুরু করা গেল না: ") + t);
            return;
        }
        // Timeout: if nothing arrives, explain + FTP manual fallback.
        ui.postDelayed(() -> {
            if (gen == browseGen && !browseEnded && entries.isEmpty() && !isFinishing()) {
                onBrowseFinished();
            }
        }, 30000);
    }

    private void startDiscovery() {
        if (browser == null) return;
        entries.clear();
        adapter.notifyDataSetChanged();
        browseEnded = false;
        browseGen++;
        pathView.setText(Lang.tr("একই Wi-Fi-র DLNA/UPnP ও network share খোঁজা হচ্ছে…"));
        setStatus(true, Lang.tr("খোঁজা হচ্ছে… কিছুক্ষণ অপেক্ষা করুন, পাওয়া গেলে list-এ আসবে।"));
        try {
            WifiManager wm = (WifiManager) getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm != null && multicastLock == null) {
                multicastLock = wm.createMulticastLock("zenplay-browse");
                multicastLock.setReferenceCounted(false);
                multicastLock.acquire();
            }
        } catch (Exception ignored) {}
        try {
            browser.discoverNetworkShares();
        } catch (Throwable t) {
            setStatus(false, Lang.tr("খোঁজা শুরু করা গেল না: ") + t);
        }
    }

    private void addEntry(IMedia media) {
        try {
            Uri uri = media.getUri();
            if (uri == null) return;
            String uriStr = uri.toString();
            for (Entry e : entries) if (e.uri.equals(uriStr)) return;
            Entry e = new Entry();
            e.uri = uriStr;
            String metaTitle = null;
            try { metaTitle = media.getMeta(IMedia.Meta.Title); } catch (Exception ignored) {}
            String seg = uri.getLastPathSegment();
            e.title = metaTitle != null && !metaTitle.trim().isEmpty()
                    ? metaTitle.trim()
                    : (seg != null && !seg.isEmpty() ? Uri.decode(seg) : uriStr);
            int type = IMedia.Type.Unknown;
            try { type = media.getType(); } catch (Exception ignored) {}
            e.folder = type == IMedia.Type.Directory
                    || uriStr.endsWith("/")
                    || (type == IMedia.Type.Unknown && !hasMediaExt(uriStr)
                            && !uriStr.toLowerCase(Locale.US).contains(".m3u8"));
            try { e.duration = Math.max(0, media.getDuration()); }
            catch (Exception ignored) {}
            entries.add(e);
            sortEntries();
            adapter.notifyDataSetChanged();
            setStatus(true, entries.size() + Lang.tr("টি পাওয়া গেছে…"));
        } catch (Exception ignored) {}
    }

    private void sortEntries() {
        Collections.sort(entries, (a, b) -> {
            if (a.folder != b.folder) return a.folder ? -1 : 1;
            return a.title.compareToIgnoreCase(b.title);
        });
    }

    private void onBrowseFinished() {
        if (browseEnded) return;
        browseEnded = true;
        if (!entries.isEmpty()) {
            setStatus(false, entries.size() + Lang.tr("টি আইটেম"));
            return;
        }
        String current = stack.isEmpty() ? "" : stack.get(stack.size() - 1);
        if (current.toLowerCase(Locale.US).startsWith("ftp://")) {
            setStatus(true, Lang.tr("Power engine-এ পাওয়া যায়নি — সরাসরি FTP দিয়ে চেষ্টা হচ্ছে…"));
            ftpListFallback(current);
            return;
        }
        if (discoverMode && stack.isEmpty()) {
            setStatus(false, Lang.tr("কিছু পাওয়া যায়নি এখনো। TV/NAS/PC একই Wi-Fi-তে চালু ")
                    + Lang.tr("আছে কিনা দেখুন, তারপর চাপুন। সরাসরি ঠিকানা জানা থাকলে ")
                    + Lang.tr("অনলাইন tab থেকে smb://… বসিয়ে ঘুরতে পারবেন।"));
            return;
        }
        setStatus(false, Lang.tr("এই ফোল্ডারে কিছু পাওয়া গেল না \n")
                + Lang.tr("• server/PC চালু আছে তো? একই Wi-Fi-তে আছে তো?\n")
                + Lang.tr("• user/password ঠিক আছে তো? (smb://user:password@host/Share/)\n")
                + Lang.tr("• ফোল্ডার share করা আছে তো?\n")
                + Lang.tr("ঠিক করে চাপুন।"));
    }

    private boolean hasMediaExt(String uri) {
        String u = uri.toLowerCase(Locale.US);
        int q = u.indexOf('?');
        if (q > 0) u = u.substring(0, q);
        int dot = u.lastIndexOf('.');
        if (dot < 0) return false;
        return MEDIA_EXT.contains(u.substring(dot + 1));
    }

    private boolean isAudio(String uri) {
        String u = uri.toLowerCase(Locale.US);
        return u.endsWith(".mp3") || u.endsWith(".flac") || u.endsWith(".wav")
                || u.endsWith(".aac") || u.endsWith(".m4a") || u.endsWith(".ogg")
                || u.endsWith(".oga") || u.endsWith(".opus") || u.endsWith(".wma");
    }

    private void onEntryClick(int pos) {
        if (pos < 0 || pos >= entries.size()) return;
        Entry e = entries.get(pos);
        if (e.folder) {
            browse(e.uri, true);
            return;
        }
        // Play with queue = media files in this folder.
        ArrayList<MediaItem> queue = new ArrayList<>();
        int idx = 0;
        for (Entry en : entries) {
            if (en.folder) continue;
            if (en.uri.equals(e.uri)) idx = queue.size();
            queue.add(new MediaItem(en.uri, en.title, "", en.duration, 0, 0,
                    !isAudio(en.uri)));
        }
        if (queue.isEmpty()) return;
        QueueHolder.videoQueue = queue;
        QueueHolder.videoIndex = idx;
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("online", true);
        startActivity(i);
    }

    @Override
    public void onBackPressed() {
        if (stack.size() > 1) {
            stack.remove(stack.size() - 1);
            browse(stack.get(stack.size() - 1), false);
            return;
        }
        super.onBackPressed();
    }

    // ---------- Manual FTP LIST fallback ----------
    private void ftpListFallback(final String url) {
        final int gen = browseGen;
        new Thread(() -> {
            ArrayList<Entry> out = new ArrayList<>();
            String error = null;
            Socket socket = null;
            try {
                Uri u = Uri.parse(url);
                String host = u.getHost();
                int port = u.getPort() > 0 ? u.getPort() : 21;
                String user = "anonymous", pass = "zenplay@example.com";
                String userInfo = u.getUserInfo();
                if (userInfo != null && !userInfo.isEmpty()) {
                    int colon = userInfo.indexOf(':');
                    if (colon >= 0) {
                        user = Uri.decode(userInfo.substring(0, colon));
                        pass = Uri.decode(userInfo.substring(colon + 1));
                    } else {
                        user = Uri.decode(userInfo);
                    }
                }
                String path = u.getPath() == null || u.getPath().isEmpty()
                        ? "/" : u.getPath();
                socket = new Socket();
                socket.connect(new InetSocketAddress(host, port), 10000);
                socket.setSoTimeout(15000);
                BufferedReader in = new BufferedReader(new InputStreamReader(
                        socket.getInputStream(), StandardCharsets.UTF_8));
                OutputStream outStream = socket.getOutputStream();
                readFtpReply(in);
                sendFtp(outStream, "USER " + user);
                String r = readFtpReply(in);
                if (r.startsWith("331")) {
                    sendFtp(outStream, "PASS " + pass);
                    r = readFtpReply(in);
                }
                if (!r.startsWith("230")) throw new Exception(Lang.tr("login হয়নি: ") + r);
                sendFtp(outStream, "TYPE I");
                readFtpReply(in);
                sendFtp(outStream, "PASV");
                String pasv = readFtpReply(in);
                int[] pasvAddr = parsePasv(pasv);
                if (pasvAddr == null) throw new Exception(Lang.tr("PASV হয়নি: ") + pasv);
                Socket data = new Socket();
                data.connect(new InetSocketAddress(
                        pasvAddr[0] + "." + pasvAddr[1] + "." + pasvAddr[2] + "." + pasvAddr[3],
                        pasvAddr[4] * 256 + pasvAddr[5]), 10000);
                data.setSoTimeout(15000);
                sendFtp(outStream, "LIST " + path);
                BufferedReader din = new BufferedReader(new InputStreamReader(
                        data.getInputStream(), StandardCharsets.UTF_8));
                String line;
                String base = url.endsWith("/") ? url : url + "/";
                while ((line = din.readLine()) != null) {
                    Entry e = parseFtpLine(line, base);
                    if (e != null) out.add(e);
                }
                din.close();
                data.close();
                readFtpReply(in);
                sendFtp(outStream, "QUIT");
            } catch (Exception e) {
                error = String.valueOf(e.getMessage());
            } finally {
                if (socket != null) try { socket.close(); } catch (Exception ignored) {}
            }
            final ArrayList<Entry> fout = out;
            final String ferror = error;
            ui.post(() -> {
                if (isFinishing() || gen != browseGen) return;
                if (!fout.isEmpty()) {
                    entries.clear();
                    entries.addAll(fout);
                    sortEntries();
                    adapter.notifyDataSetChanged();
                    setStatus(false, entries.size() + Lang.tr("টি আইটেম (FTP)"));
                } else {
                    setStatus(false, Lang.tr("FTP-তেও ফোল্ডার পড়া গেল না ")
                            + (ferror == null ? "" : Lang.tr("\nকারণ: ") + ferror)
                            + Lang.tr("\n• server চালু ও একই Wi-Fi-তে আছে তো?")
                            + Lang.tr("\n• user/password ঠিক আছে তো?"));
                }
            });
        }).start();
    }

    private void sendFtp(OutputStream out, String cmd) throws Exception {
        out.write((cmd + "\r\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private String readFtpReply(BufferedReader in) throws Exception {
        String line = in.readLine();
        if (line == null) throw new Exception(Lang.tr("server সাড়া দিচ্ছে না"));
        // Multi-line replies: "230-..." until "230 ..."
        if (line.length() > 3 && line.charAt(3) == '-') {
            String code = line.substring(0, 3);
            String next;
            while ((next = in.readLine()) != null) {
                if (next.startsWith(code + " ")) { line = next; break; }
            }
        }
        return line;
    }

    private int[] parsePasv(String reply) {
        try {
            int open = reply.indexOf('(');
            int close = reply.indexOf(')', open);
            if (open < 0 || close < 0) return null;
            String[] parts = reply.substring(open + 1, close).split(",");
            if (parts.length != 6) return null;
            int[] out = new int[6];
            for (int i = 0; i < 6; i++) out[i] = Integer.parseInt(parts[i].trim());
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    private Entry parseFtpLine(String line, String base) {
        if (line == null || line.trim().isEmpty()) return null;
        try {
            String name;
            boolean folder;
            if (line.length() > 10 && (line.charAt(0) == 'd' || line.charAt(0) == '-'
                    || line.charAt(0) == 'l')) {
                // Unix: drwxr-xr-x 2 user group 4096 Jan 01 2024 Name With Spaces
                folder = line.charAt(0) == 'd';
                String[] parts = line.trim().split("\\s+", 9);
                if (parts.length < 9) return null;
                name = parts[8];
                int arrow = name.indexOf(" -> ");
                if (arrow > 0) name = name.substring(0, arrow);
            } else {
                // Windows: 01-01-24  10:00AM <DIR>          Name
                folder = line.contains("<DIR>");
                int idx = line.lastIndexOf("  ");
                name = (idx >= 0 ? line.substring(idx + 2) : line).trim();
            }
            if (name.isEmpty() || name.equals(".") || name.equals("..")) return null;
            Entry e = new Entry();
            e.title = name;
            e.folder = folder;
            e.uri = base + Uri.encode(name) + (folder ? "/" : "");
            return e;
        } catch (Exception ex) {
            return null;
        }
    }

    @Override
    protected void onDestroy() {
        browseGen++;
        if (multicastLock != null) {
            try { if (multicastLock.isHeld()) multicastLock.release(); }
            catch (Exception ignored) {}
            multicastLock = null;
        }
        if (browser != null) {
            try { browser.release(); } catch (Exception ignored) {}
            browser = null;
        }
        if (libVlc != null) {
            try { libVlc.release(); } catch (Exception ignored) {}
            libVlc = null;
        }
        super.onDestroy();
    }
}
