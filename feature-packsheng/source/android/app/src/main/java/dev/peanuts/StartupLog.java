// PEANUTS: early startup/crash logger across all 5 processes (:main, :game, :readiness, :selftest, :pack) installed in NxApp.onCreate()
package dev.peanuts;

import android.app.ActivityManager;
import android.app.Application;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import android.os.Process;
import android.util.Log;

import dev.nxnative.android.BuildConfig;
import dev.peanuts.build.BuildLog;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

public final class StartupLog {
    private static final String TAG = "nxstartup";
    private static final long ROLL = 1L << 20;
    private static final AtomicBoolean INSTALLED = new AtomicBoolean();
    private static final Object FILE_LOCK = new Object();

    private static volatile Context app;
    private static volatile String procTag = "main";
    private static volatile File logFile, olderFile;

    private StartupLog() {}

    /** Internal log folder: <externalFilesDir>/app-logs (falls back to <filesDir>/app-logs). */
    public static File dir(Context c) {
        File ext = c.getExternalFilesDir(null);
        return new File(ext != null ? ext : c.getFilesDir(), "app-logs");
    }

    /** Short process tag: main, game, readiness, selftest, pack, or sanitized suffix. */
    public static String processTag(Context c) {
        String proc = Application.getProcessName();
        String pkg = c.getPackageName();
        if (proc == null || proc.isEmpty() || proc.equals(pkg)) return "main";
        if (proc.startsWith(pkg + ":")) proc = proc.substring(pkg.length() + 1);
        else {
            int colon = proc.indexOf(':');
            if (colon >= 0) proc = proc.substring(colon + 1);
        }
        String clean = proc.replaceAll("[^a-zA-Z0-9._-]", "_");
        return clean.isEmpty() ? "main" : clean;
    }

    /** Called first in NxApp.onCreate() in every process. */
    public static void install(Context c) {
        if (c == null || !INSTALLED.compareAndSet(false, true)) return;
        Context a = c.getApplicationContext();
        app = a;
        procTag = processTag(a);
        File d = dir(a);
        logFile = new File(d, procTag + ".log");
        olderFile = new File(d, procTag + ".1.log");

        Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        if (!(prev instanceof OnCrash)) Thread.setDefaultUncaughtExceptionHandler(new OnCrash(prev));

        // Mirror every BuildLog write dynamically to Download/PeanutsNative/logs/build-logs/
        BuildLog.onWrite(f -> DownloadLogMirror.mirror(a, "build-logs/" + f.getName(), f));

        String abi = Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "unknown";
        log("start", "process=" + procTag + " pid=" + Process.myPid()
                + " version=" + BuildConfig.VERSION_NAME + " (" + BuildConfig.NX_COMMIT + ")"
                + " device=" + Build.MANUFACTURER + " " + Build.MODEL
                + " android=" + Build.VERSION.RELEASE + " sdk=" + Build.VERSION.SDK_INT + " abi=" + abi);
        logPreviousExit(a);
    }

    private static void logPreviousExit(Context c) {
        try {
            ActivityManager am = c.getSystemService(ActivityManager.class);
            String proc = Application.getProcessName();
            if (am == null || proc == null) return;
            List<ApplicationExitInfo> list = am.getHistoricalProcessExitReasons(c.getPackageName(), 0, 12);
            for (ApplicationExitInfo e : list) {
                if (!proc.equals(e.getProcessName())) continue;
                int reason = e.getReason();
                int status = e.getStatus();
                if (reason == ApplicationExitInfo.REASON_EXIT_SELF && status == 0) break;
                if (reason == ApplicationExitInfo.REASON_USER_REQUESTED || reason == ApplicationExitInfo.REASON_USER_STOPPED) break;
                String when = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date(e.getTimestamp()));
                String desc = e.getDescription();
                log("prev-exit", "pid=" + e.getPid() + " at=" + when + " reason=" + reason + " status=" + status
                        + " importance=" + e.getImportance() + " rssKb=" + e.getRss()
                        + (desc != null && !desc.isEmpty() ? " desc=" + desc : ""));
                break;
            }
        } catch (Throwable ignored) {}
    }

    public static void log(String tag, String msg) { log(tag, msg, null); }

    public static void log(String tag, String msg, Throwable err) {
        String body = "[" + (tag == null || tag.isEmpty() ? procTag : tag) + "] " + msg;
        if (err != null) {
            Log.w(TAG, body, err);
            StringWriter sw = new StringWriter();
            err.printStackTrace(new PrintWriter(sw));
            body = body + "\n" + sw.toString().trim();
        } else {
            Log.i(TAG, body);
        }
        append(body, false);
    }

    public static void syncNow() {
        Context a = app;
        File f = logFile;
        if (a != null && f != null && f.isFile()) DownloadLogMirror.mirrorSync(a, "app/" + procTag + ".log", f);
    }

    private static void append(String text, boolean sync) {
        File f = logFile;
        Context a = app;
        if (f == null || text == null) return;
        String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).format(new Date());
        StringBuilder sb = new StringBuilder();
        for (String line : text.split("\n", -1)) sb.append(stamp).append(' ').append(line).append('\n');
        byte[] bytes = sb.toString().getBytes(StandardCharsets.UTF_8);
        boolean rolled = false;
        synchronized (FILE_LOCK) {
            try {
                File dir = f.getParentFile();
                if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return;
                if (f.length() >= ROLL && olderFile != null) {
                    if (!olderFile.exists() || olderFile.delete()) {
                        if (f.renameTo(olderFile)) rolled = true;
                    }
                }
                try (FileOutputStream out = new FileOutputStream(f, true)) {
                    out.write(bytes);
                    out.flush();
                }
            } catch (IOException | RuntimeException ignored) {
                return;
            }
        }
        if (a != null) {
            if (rolled && olderFile != null && olderFile.isFile()) {
                DownloadLogMirror.mirror(a, "app/" + procTag + ".1.log", olderFile);
            }
            if (sync) DownloadLogMirror.mirrorSync(a, "app/" + procTag + ".log", f);
            else DownloadLogMirror.mirror(a, "app/" + procTag + ".log", f);
        }
    }

    private static final class OnCrash implements Thread.UncaughtExceptionHandler {
        private final Thread.UncaughtExceptionHandler prev;
        private final AtomicBoolean once = new AtomicBoolean();

        OnCrash(Thread.UncaughtExceptionHandler prev) { this.prev = prev; }

        @Override public void uncaughtException(Thread t, Throwable e) {
            try {
                if (once.compareAndSet(false, true)) {
                    StringWriter sw = new StringWriter();
                    e.printStackTrace(new PrintWriter(sw));
                    append("[CRASH] process=" + procTag + " thread=" + t.getName() + "\n" + sw.toString().trim(), true);
                }
            } catch (Throwable ignored) {
            } finally {
                if (prev != null) prev.uncaughtException(t, e);
                else {
                    Process.killProcess(Process.myPid());
                    System.exit(10);
                }
            }
        }
    }
}
