package app.zenplay.player;

import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Local-only crash log: an UncaughtExceptionHandler appends the stack
 * trace to app-private files/crash-log.txt, then chains to the previous
 * handler (the app still crashes normally — nothing is hidden or
 * auto-uploaded). The user can view/share the log from Settings.
 */
public class CrashLog {
    private static boolean installed = false;
    private static final String FILE = "crash-log.txt";
    private static final long MAX_BYTES = 256 * 1024;

    public static synchronized void install(final Context ctx) {
        if (installed) return;
        installed = true;
        final Context app = ctx.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                StringWriter sw = new StringWriter();
                error.printStackTrace(new PrintWriter(sw));
                String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                        .format(new Date());
                String entry = "\n==== VM Player crash " + stamp + " ====\n"
                        + "Version: " + versionName(app) + "\n"
                        + "Device: " + Build.MANUFACTURER + " " + Build.MODEL
                        + " (Android " + Build.VERSION.RELEASE
                        + ", API " + Build.VERSION.SDK_INT + ")\n"
                        + "Thread: " + thread.getName() + "\n"
                        + sw + "\n";
                File f = new File(app.getFilesDir(), FILE);
                // Keep the log bounded: start fresh once it grows too big.
                boolean append = f.exists() && f.length() < MAX_BYTES;
                FileOutputStream out = new FileOutputStream(f, append);
                out.write(entry.getBytes(StandardCharsets.UTF_8));
                out.close();
            } catch (Throwable ignored) {}
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }

    /** Append a diagnostic note (e.g. engine switch) to the log file
     *  so Report a problem shows what happened before a crash. */
    public static void note(Context ctx, String msg) {
        try {
            Context app = ctx.getApplicationContext();
            String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                    .format(new Date());
            File f = new File(app.getFilesDir(), FILE);
            boolean append = f.exists() && f.length() < MAX_BYTES;
            FileOutputStream out = new FileOutputStream(f, append);
            out.write(("\n[note " + stamp + "] " + msg + "\n")
                    .getBytes(StandardCharsets.UTF_8));
            out.close();
        } catch (Throwable ignored) {}
    }

    public static String versionName(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    public static File file(Context c) {
        return new File(c.getFilesDir(), FILE);
    }

    public static String read(Context c) {
        try {
            File f = file(c);
            if (!f.exists() || f.length() == 0) return "";
            byte[] buf = new byte[(int) Math.min(f.length(), MAX_BYTES)];
            FileInputStream in = new FileInputStream(f);
            int n = in.read(buf);
            in.close();
            return n <= 0 ? "" : new String(buf, 0, n, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    public static void clear(Context c) {
        try { file(c).delete(); } catch (Exception ignored) {}
    }

    /** Device/app info header for problem reports. */
    public static String deviceInfo(Context c) {
        return "VM Player v" + versionName(c) + "\n"
                + "Device: " + Build.MANUFACTURER + " " + Build.MODEL + "\n"
                + "Android: " + Build.VERSION.RELEASE
                + " (API " + Build.VERSION.SDK_INT + ")\n"
                + "Language: " + Lang.lang + "\n";
    }

    /** Share-sheet intent carrying the log text (user chooses where). */
    public static Intent shareIntent(Context c) {
        String log = read(c);
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_SUBJECT, "VM Player problem report (v" + versionName(c) + ")");
        i.putExtra(Intent.EXTRA_TEXT, deviceInfo(c) + "\n"
                + (log.isEmpty() ? Lang.tr("— কোনো crash log নেই।") : log));
        return Intent.createChooser(i, Lang.t("report_problem"));
    }
}
