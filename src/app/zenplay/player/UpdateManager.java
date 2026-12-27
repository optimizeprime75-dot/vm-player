package app.zenplay.player;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * In-app update check (v3.1). Asks GitHub for the latest public
 * release, and when it is newer than the running version offers
 * to download the APK, verify it (size, SHA-256 when GitHub
 * provides a digest, package name, higher versionCode and the
 * same signing certificate as the installed app) and hand it to
 * the system installer. No account, no token, no tracking: the
 * only network call is to api.github.com / the asset URL.
 */
public final class UpdateManager {
    private UpdateManager() {}

    private static final String PREFS = "settings";
    private static final String KEY_AUTO = "autoUpdateCheck";
    private static final String KEY_LAST_CHECK = "lastUpdateCheck";
    private static final String KEY_NOTIFIED = "updateNotifiedVersion";
    // v4.0.9: cache last good answer + GitHub rate-limit reset,
    // so repeated checks do not burn the unauthenticated quota
    // (60/hour/IP) and the user sees when to retry.
    private static final String KEY_CACHE_JSON = "updateCacheJson";
    private static final String KEY_CACHE_AT = "updateCacheAt";
    private static final String KEY_RATE_RESET = "updateRateResetAt";
    public static final String RELEASES_URL =
            "https://github.com/optimizeprime75-dot/vm-player/releases";
    private static final long AUTO_INTERVAL_MS = 24L * 60 * 60 * 1000;

    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean BUSY = new AtomicBoolean(false);

    private interface Callback {
        void onResult(UpdateCore.Release release, String errorKey,
                      long retryAtMs);
    }

    // ---------- Entry points ----------

    /** Manual check from Settings / About: always shows a result. */
    public static void checkManually(final Activity act) {
        if (!BUSY.compareAndSet(false, true)) return;
        final android.app.Dialog checking = Ui.dialog(act)
                .setTitle(Lang.t("check_updates"))
                .setView(progressBox(act, Lang.t("checking_updates"), -1))
                .setCancelable(true)
                .show();
        fetch(act, true, (release, errorKey, retryAtMs) -> {
            BUSY.set(false);
            if (act.isFinishing() || act.isDestroyed()) return;
            checking.dismiss();
            if (errorKey != null) {
                // Rate-limited but a cached newer release exists:
                // still offer it instead of a dead end.
                String cur = CrashLog.versionName(act);
                if ("update_rate_limited".equals(errorKey)
                        && release != null && !release.draft
                        && UpdateCore.isNewer(release.version, cur)) {
                    showUpdateDialog(act, release, false);
                    return;
                }
                errorDialog(act, errorKey, retryAtMs,
                        () -> checkManually(act));
                return;
            }
            String current = CrashLog.versionName(act);
            if (release == null || release.draft
                    || !UpdateCore.isNewer(release.version, current)) {
                Ui.dialog(act)
                        .setTitle(Lang.t("check_updates"))
                        .setMessage(Lang.t("up_to_date")
                                + "\n\n" + Lang.t("update_current") + "v" + current)
                        .setPositiveButton(Lang.t("ok"), null)
                        .show();
                return;
            }
            showUpdateDialog(act, release, false);
        });
    }

    /**
     * Silent check on app start: at most once per 24h, only when
     * the Settings toggle is on, and a found version is announced
     * once (Later keeps it quiet until an even newer version).
     */
    public static void maybeAutoCheck(final Activity act) {
        SharedPreferences p = act.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!p.getBoolean(KEY_AUTO, true)) return;
        long now = System.currentTimeMillis();
        if (now - p.getLong(KEY_LAST_CHECK, 0) < AUTO_INTERVAL_MS) return;
        if (!BUSY.compareAndSet(false, true)) return;
        p.edit().putLong(KEY_LAST_CHECK, now).apply();
        fetch(act, false, (release, errorKey, retryAtMs) -> {
            BUSY.set(false);
            if (errorKey != null || release == null || release.draft) return;
            if (act.isFinishing() || act.isDestroyed()) return;
            String current = CrashLog.versionName(act);
            if (!UpdateCore.isNewer(release.version, current)) return;
            SharedPreferences pp =
                    act.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            if (release.version.equals(pp.getString(KEY_NOTIFIED, ""))) return;
            pp.edit().putString(KEY_NOTIFIED, release.version).apply();
            showUpdateDialog(act, release, true);
        });
    }

    // ---------- Network ----------

    /**
     * Manual checks bypass the cache (fresh answer) but still
     * respect a known GitHub rate-limit reset: no network call
     * is made until then, the cached release is used instead.
     * Automatic checks may reuse a cache younger than a day.
     */
    private static void fetch(final Activity act, final boolean manual,
                              final Callback cb) {
        final SharedPreferences prefs = act.getSharedPreferences(
                PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long rateReset = prefs.getLong(KEY_RATE_RESET, 0);
        String cachedJson = prefs.getString(KEY_CACHE_JSON, "");
        UpdateCore.Release cached = cachedJson.isEmpty() ? null
                : UpdateCore.parseRelease(cachedJson);
        if (rateReset > now) {
            UI.post(() -> cb.onResult(cached,
                    "update_rate_limited", rateReset));
            return;
        }
        if (!manual && cached != null
                && now - prefs.getLong(KEY_CACHE_AT, 0)
                        < AUTO_INTERVAL_MS) {
            UI.post(() -> cb.onResult(cached, null, 0));
            return;
        }
        new Thread(() -> {
            String errorKey = null;
            long retryAt = 0;
            UpdateCore.Release release = null;
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(UpdateCore.LATEST_URL).openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(20000);
                conn.setRequestProperty("User-Agent",
                        "VM Player v" + CrashLog.versionName(act));
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                int code = conn.getResponseCode();
                if (code == 403 || code == 429) {
                    errorKey = "update_rate_limited";
                    retryAt = rateResetFrom(conn);
                    prefs.edit().putLong(KEY_RATE_RESET, retryAt)
                            .apply();
                    release = cached; // may still offer update
                } else if (code != 200) {
                    errorKey = "update_check_failed";
                } else {
                    StringBuilder b = new StringBuilder();
                    try (BufferedReader r = new BufferedReader(new InputStreamReader(
                            conn.getInputStream(), StandardCharsets.UTF_8))) {
                        char[] buf = new char[8192];
                        int n;
                        while ((n = r.read(buf)) > 0) b.append(buf, 0, n);
                    }
                    release = UpdateCore.parseRelease(b.toString());
                    if (release == null) {
                        errorKey = "update_check_failed";
                    } else {
                        prefs.edit()
                                .putString(KEY_CACHE_JSON, b.toString())
                                .putLong(KEY_CACHE_AT,
                                        System.currentTimeMillis())
                                .remove(KEY_RATE_RESET)
                                .apply();
                    }
                }
            } catch (java.net.UnknownHostException | java.net.ConnectException
                     | java.net.SocketTimeoutException e) {
                errorKey = "update_no_internet";
            } catch (Exception e) {
                errorKey = "update_check_failed";
            } finally {
                if (conn != null) conn.disconnect();
            }
            final UpdateCore.Release fr = release;
            final String fe = errorKey;
            final long frt = retryAt;
            UI.post(() -> cb.onResult(fr, fe, frt));
        }, "vm-update-check").start();
    }

    /** When GitHub will accept checks again (epoch ms). */
    private static long rateResetFrom(HttpURLConnection conn) {
        long now = System.currentTimeMillis();
        try {
            String retryAfter = conn.getHeaderField("Retry-After");
            if (retryAfter != null && !retryAfter.trim().isEmpty()) {
                return now + Long.parseLong(retryAfter.trim()) * 1000L;
            }
        } catch (Exception ignored) {}
        try {
            String reset = conn.getHeaderField("X-RateLimit-Reset");
            if (reset != null && !reset.trim().isEmpty()) {
                long at = Long.parseLong(reset.trim()) * 1000L;
                if (at > now) return at;
            }
        } catch (Exception ignored) {}
        return now + 15L * 60 * 1000; // sensible default
    }

    // ---------- Dialogs ----------

    private static LinearLayout progressBox(Activity act, String label, int percent) {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(act, 24), Ui.dp(act, 18), Ui.dp(act, 24), Ui.dp(act, 6));
        TextView t = Ui.text(act, label, 15, Ui.TEXT, false);
        box.addView(t);
        ProgressBar bar = new ProgressBar(act, null,
                percent < 0 ? android.R.attr.progressBarStyle
                        : android.R.attr.progressBarStyleHorizontal);
        if (percent >= 0) {
            bar.setMax(100);
            bar.setProgress(percent);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                percent < 0 ? Ui.dp(act, 44) : -1, -2);
        lp.topMargin = Ui.dp(act, 14);
        if (percent < 0) lp.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(bar, lp);
        box.setTag(new Object[]{t, bar});
        return box;
    }

    private static void errorDialog(Activity act, String errorKey,
                                    Runnable retry) {
        errorDialog(act, errorKey, 0, retry);
    }

    private static void errorDialog(Activity act, String errorKey,
                                    long retryAtMs, Runnable retry) {
        String message;
        boolean rateLimited = "update_rate_limited".equals(errorKey);
        if (rateLimited && retryAtMs > System.currentTimeMillis()) {
            long mins = Math.max(1, Math.round(
                    (retryAtMs - System.currentTimeMillis())
                            / 60000.0));
            message = String.format(java.util.Locale.US,
                    Lang.t("update_rate_retry"), mins);
        } else {
            message = Lang.t(errorKey);
        }
        Ui.DialogBuilder b = Ui.dialog(act)
                .setTitle(Lang.t("check_updates"))
                .setMessage(message)
                .setPositiveButton(Lang.t("retry"), (d, w) -> retry.run())
                .setNegativeButton(Lang.t("cancel"), null);
        if (rateLimited) {
            // Fallback that always works: the releases web page.
            b.setNeutralButton(Lang.t("open_releases_page"),
                    (d, w) -> {
                        try {
                            act.startActivity(new Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse(RELEASES_URL)));
                        } catch (Exception e) {
                            Toast.makeText(act,
                                    Lang.t("update_check_failed"),
                                    Toast.LENGTH_SHORT).show();
                        }
                    });
        }
        b.show();
    }

    private static void showUpdateDialog(final Activity act,
                                         final UpdateCore.Release release,
                                         boolean auto) {
        String current = CrashLog.versionName(act);
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(act, 24), Ui.dp(act, 14), Ui.dp(act, 24), Ui.dp(act, 4));
        StringBuilder head = new StringBuilder();
        head.append(Lang.t("update_current")).append("v").append(current).append("\n");
        head.append(Lang.t("update_new")).append("v").append(release.version);
        if (release.apk != null && release.apk.size > 0) {
            head.append("\n").append(Lang.t("update_size"))
                    .append(Ui.fmtSize(release.apk.size));
        }
        box.addView(Ui.text(act, head.toString(), 15, Ui.TEXT, false));
        if (!release.notes.isEmpty()) {
            ScrollView sv = new ScrollView(act);
            TextView notes = Ui.text(act, release.notes, 14, Ui.MUTED, false);
            notes.setPadding(0, Ui.dp(act, 12), 0, Ui.dp(act, 4));
            sv.addView(notes);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    -1, Ui.dp(act, 220));
            box.addView(sv, lp);
        }
        Ui.DialogBuilder b = Ui.dialog(act)
                .setTitle(Lang.t("update_available") + " — v" + release.version)
                .setView(box)
                .setPositiveButton(Lang.t("download_install"),
                        (d, w) -> startDownload(act, release))
                .setNegativeButton(Lang.t(auto ? "later" : "cancel"), null);
        b.show();
    }

    // ---------- Download + verify + install ----------

    private static void startDownload(final Activity act,
                                      final UpdateCore.Release release) {
        if (release.apk == null || release.apk.url.isEmpty()) {
            errorDialog(act, "update_no_apk", () -> checkManually(act));
            return;
        }
        if (!BUSY.compareAndSet(false, true)) return;
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final LinearLayout box = progressBox(act, Lang.t("update_downloading"), 0);
        final Object[] parts = (Object[]) box.getTag();
        final TextView label = (TextView) parts[0];
        final ProgressBar bar = (ProgressBar) parts[1];
        final android.app.Dialog dialog = Ui.dialog(act)
                .setTitle(Lang.t("update_available") + " — v" + release.version)
                .setView(box)
                .setCancelable(false)
                .setNegativeButton(Lang.t("cancel"),
                        (d, w) -> cancelled.set(true))
                .show();

        new Thread(() -> {
            File out = new File(UpdateFileProvider.updateDir(act), "VMPlayer.apk");
            File tmp = new File(UpdateFileProvider.updateDir(act), "VMPlayer.apk.part");
            String errorKey = null;
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(release.apk.url).openConnection();
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(30000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent",
                        "VM Player v" + CrashLog.versionName(act));
                if (conn.getResponseCode() != 200) {
                    throw new java.io.IOException("http " + conn.getResponseCode());
                }
                long total = release.apk.size > 0 ? release.apk.size
                        : conn.getContentLengthLong();
                long done = 0;
                int lastPct = -1;
                try (InputStream in = conn.getInputStream();
                     FileOutputStream fos = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (cancelled.get()) throw new InterruptedException();
                        fos.write(buf, 0, n);
                        done += n;
                        if (total > 0) {
                            int pct = (int) Math.min(100, done * 100 / total);
                            if (pct != lastPct) {
                                lastPct = pct;
                                final int fp = pct;
                                final long fd = done;
                                UI.post(() -> {
                                    bar.setProgress(fp);
                                    label.setText(Lang.t("update_downloading")
                                            + " " + fp + "%  ("
                                            + Ui.fmtSize(fd) + " / "
                                            + Ui.fmtSize(total) + ")");
                                });
                            }
                        }
                    }
                }
                if (cancelled.get()) throw new InterruptedException();
                UI.post(() -> label.setText(Lang.t("update_verifying")));
                if (!verify(act, tmp, release)) {
                    errorKey = "update_verify_failed";
                } else {
                    if (out.exists()) out.delete();
                    if (!tmp.renameTo(out)) throw new java.io.IOException("rename");
                }
            } catch (InterruptedException e) {
                tmp.delete();
                UI.post(() -> {
                    BUSY.set(false);
                    if (!act.isFinishing() && !act.isDestroyed()) {
                        dialog.dismiss();
                        Toast.makeText(act, Lang.t("download_cancelled"),
                                Toast.LENGTH_SHORT).show();
                    }
                });
                return;
            } catch (java.net.UnknownHostException | java.net.ConnectException
                     | java.net.SocketTimeoutException e) {
                errorKey = "update_no_internet";
            } catch (Exception e) {
                if (errorKey == null) errorKey = "update_download_failed";
            } finally {
                if (conn != null) conn.disconnect();
            }
            final String fe = errorKey;
            UI.post(() -> {
                BUSY.set(false);
                if (act.isFinishing() || act.isDestroyed()) return;
                dialog.dismiss();
                if (fe != null) {
                    tmp.delete();
                    errorDialog(act, fe, () -> startDownload(act, release));
                } else {
                    promptInstall(act, out);
                }
            });
        }, "vm-update-download").start();
    }

    /**
     * The downloaded file must be exactly the promised asset and a
     * real, newer VM Player signed with the same key as the
     * installed app; anything else is refused before installing.
     */
    private static boolean verify(Activity act, File apk,
                                  UpdateCore.Release release) {
        try {
            if (release.apk.size > 0 && apk.length() != release.apk.size) return false;
            String wantSha = UpdateCore.sha256Of(release.apk);
            if (!wantSha.isEmpty() && !wantSha.equals(sha256(apk))) return false;

            PackageManager pm = act.getPackageManager();
            int flags = Build.VERSION.SDK_INT >= 28
                    ? PackageManager.GET_SIGNING_CERTIFICATES
                    : PackageManager.GET_SIGNATURES;
            PackageInfo archive = pm.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
            if (archive == null) return false;
            if (!act.getPackageName().equals(archive.packageName)) return false;
            PackageInfo installed = pm.getPackageInfo(act.getPackageName(), flags);
            if (versionCode(archive) <= versionCode(installed)) return false;
            String a = certDigest(archive);
            String b = certDigest(installed);
            return !a.isEmpty() && a.equals(b);
        } catch (Exception e) {
            return false;
        }
    }

    private static long versionCode(PackageInfo pi) {
        if (Build.VERSION.SDK_INT >= 28) return pi.getLongVersionCode();
        return pi.versionCode;
    }

    private static String certDigest(PackageInfo pi) {
        try {
            Signature[] sigs;
            if (Build.VERSION.SDK_INT >= 28 && pi.signingInfo != null) {
                sigs = pi.signingInfo.getApkContentsSigners();
            } else {
                sigs = pi.signatures;
            }
            if (sigs == null || sigs.length == 0) return "";
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            StringBuilder b = new StringBuilder();
            for (Signature s : sigs) {
                byte[] d = md.digest(s.toByteArray());
                for (byte x : d) b.append(String.format("%02x", x));
                b.append(';');
            }
            return b.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder b = new StringBuilder();
        for (byte x : md.digest()) b.append(String.format("%02x", x));
        return b.toString();
    }

    private static void promptInstall(final Activity act, final File apk) {
        if (Build.VERSION.SDK_INT >= 26
                && !act.getPackageManager().canRequestPackageInstalls()) {
            Ui.dialog(act)
                    .setTitle(Lang.t("check_updates"))
                    .setMessage(Lang.t("update_install_permission"))
                    .setPositiveButton(Lang.t("open_settings"), (d, w) -> {
                        try {
                            Intent i = new Intent(
                                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + act.getPackageName()));
                            act.startActivity(i);
                        } catch (Exception e) {
                            Toast.makeText(act, Lang.t("permission_screen_failed"),
                                    Toast.LENGTH_SHORT).show();
                        }
                    })
                    .setNegativeButton(Lang.t("later"), null)
                    .show();
            return;
        }
        Ui.dialog(act)
                .setTitle(Lang.t("check_updates"))
                .setMessage(Lang.t("update_ready"))
                .setPositiveButton(Lang.t("install_now"), (d, w) -> {
                    try {
                        Uri uri = UpdateFileProvider.uriFor(apk);
                        Intent i = new Intent(Intent.ACTION_VIEW);
                        i.setDataAndType(uri, UpdateFileProvider.APK_MIME);
                        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_ACTIVITY_NEW_TASK);
                        act.startActivity(i);
                    } catch (Exception e) {
                        Toast.makeText(act, Lang.t("update_download_failed"),
                                Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton(Lang.t("later"), null)
                .show();
    }
}
