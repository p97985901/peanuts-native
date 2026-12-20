// PEANUTS: dynamic mirror of app/game/selftest/build/pack logs into Download/PeanutsNative/logs/ (works via POSIX with All files access, and via MediaStore.Downloads without it)
package dev.peanuts;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.system.Os;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public final class DownloadLogMirror {
    private static final String BASE_REL = Environment.DIRECTORY_DOWNLOADS + "/PeanutsNative/logs";
    private static final long DEBOUNCE_MS = 250;
    private static final ConcurrentHashMap<String, Pending> PENDING = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Uri> URIS = new ConcurrentHashMap<>();
    private static final Object IO_LOCK = new Object();
    private static final ScheduledExecutorService EXEC = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "nxlog-mirror");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private static ScheduledFuture<?> scheduled;

    private static final class Pending {
        final Context c;
        final File src;
        Pending(Context c, File src) { this.c = c; this.src = src; }
    }

    private DownloadLogMirror() {}

    static String cleanRel(String rel) {
        if (rel == null) return null;
        String s = rel.replace('\\', '/').trim();
        while (s.startsWith("/")) s = s.substring(1);
        if (s.isEmpty() || s.contains("\0")) return null;
        for (String part : s.split("/", -1)) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) return null;
        }
        return s;
    }

    private static File posixFile(String cleanRel) {
        File dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (dl == null) return null;
        return new File(new File(dl, "PeanutsNative/logs"), cleanRel);
    }

    /** Queues an asynchronous mirror of src to Download/PeanutsNative/logs/<rel>. Coalesces rapid writes. */
    public static void mirror(Context c, String rel, File src) {
        if (c == null || src == null) return;
        String clean = cleanRel(rel);
        if (clean == null) return;
        PENDING.put(clean, new Pending(c.getApplicationContext(), src));
        synchronized (PENDING) {
            if (scheduled == null || scheduled.isDone()) {
                scheduled = EXEC.schedule(DownloadLogMirror::drainPending, DEBOUNCE_MS, TimeUnit.MILLISECONDS);
            }
        }
    }

    /** Flushes any queued async mirror requests synchronously. */
    public static void flush() {
        drainPending();
    }

    private static void drainPending() {
        for (Map.Entry<String, Pending> e : PENDING.entrySet()) {
            Pending p = PENDING.remove(e.getKey());
            if (p != null) mirrorSync(p.c, e.getKey(), p.src);
        }
    }

    /** Synchronously copies src to Download/PeanutsNative/logs/<rel>. Never throws. */
    public static void mirrorSync(Context c, String rel, File src) {
        if (c == null || src == null || !src.isFile()) return;
        String clean = cleanRel(rel);
        if (clean == null) return;
        PENDING.remove(clean);
        synchronized (IO_LOCK) {
            if (Environment.isExternalStorageManager() && copyPosix(clean, src)) return;
            copyMediaStore(c.getApplicationContext(), clean, src);
        }
    }

    /**
     * Opens (creating/truncating) Download/PeanutsNative/logs/<rel> as a detached writable fd for native continuous streaming.
     * Returns -1 if unavailable. Never throws.
     */
    public static int openFd(Context c, String rel) {
        if (c == null) return -1;
        String clean = cleanRel(rel);
        if (clean == null) return -1;
        synchronized (IO_LOCK) {
            if (Environment.isExternalStorageManager()) {
                int fd = openPosixFd(clean);
                if (fd >= 0) return fd;
            }
            return openMediaStoreFd(c.getApplicationContext(), clean);
        }
    }

    private static boolean copyPosix(String cleanRel, File src) {
        File dst = posixFile(cleanRel);
        if (dst == null) return false;
        File parent = dst.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) return false;
        File tmp = new File(parent, "." + dst.getName() + ".tmp");
        try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(tmp, false)) {
            copyStream(in, out);
            out.flush();
            if (!tmp.renameTo(dst)) {
                try (InputStream in2 = new FileInputStream(src); OutputStream out2 = new FileOutputStream(dst, false)) {
                    copyStream(in2, out2);
                    out2.flush();
                }
                tmp.delete();
            }
            return true;
        } catch (IOException | SecurityException e) {
            tmp.delete();
            return false;
        }
    }

    private static int openPosixFd(String cleanRel) {
        File dst = posixFile(cleanRel);
        if (dst == null) return -1;
        File parent = dst.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) return -1;
        try {
            ParcelFileDescriptor pfd = ParcelFileDescriptor.open(dst,
                    ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_READ_WRITE | ParcelFileDescriptor.MODE_TRUNCATE);
            return pfd.detachFd();
        } catch (IOException | SecurityException e) {
            return -1;
        }
    }

    private static String mediaDir(String cleanRel) {
        int slash = cleanRel.lastIndexOf('/');
        return slash < 0 ? BASE_REL + "/" : BASE_REL + "/" + cleanRel.substring(0, slash) + "/";
    }

    private static String mediaName(String cleanRel) {
        int slash = cleanRel.lastIndexOf('/');
        return slash < 0 ? cleanRel : cleanRel.substring(slash + 1);
    }

    private static Uri findOrCreateUri(Context c, String cleanRel, boolean forceNew) {
        ContentResolver cr = c.getContentResolver();
        String relDir = mediaDir(cleanRel);
        String name = mediaName(cleanRel);
        if (!forceNew) {
            Uri cached = URIS.get(cleanRel);
            if (cached != null) return cached;
            Uri existing = queryOwned(cr, relDir, name);
            if (existing != null) {
                URIS.put(cleanRel, existing);
                return existing;
            }
        }
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        v.put(MediaStore.MediaColumns.MIME_TYPE, name.endsWith(".txt") ? "text/plain" : "application/octet-stream");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, relDir);
        try {
            Uri created = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (created != null) URIS.put(cleanRel, created);
            return created;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Uri queryOwned(ContentResolver cr, String relDir, String name) {
        String noSlash = relDir.endsWith("/") ? relDir.substring(0, relDir.length() - 1) : relDir;
        String[] proj = {MediaStore.MediaColumns._ID};
        String sel = MediaStore.MediaColumns.DISPLAY_NAME + "=? AND (" + MediaStore.MediaColumns.RELATIVE_PATH + "=? OR "
                + MediaStore.MediaColumns.RELATIVE_PATH + "=?)";
        try (Cursor cur = cr.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, proj, sel, new String[] {name, relDir, noSlash},
                MediaStore.MediaColumns._ID + " DESC")) {
            if (cur != null && cur.moveToFirst()) {
                return ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cur.getLong(0));
            }
        } catch (RuntimeException ignored) {}
        return null;
    }

    private static void copyMediaStore(Context c, String cleanRel, File src) {
        ContentResolver cr = c.getContentResolver();
        for (int attempt = 0; attempt < 2; attempt++) {
            Uri uri = findOrCreateUri(c, cleanRel, attempt > 0);
            if (uri == null) return;
            try (InputStream in = new FileInputStream(src); OutputStream out = cr.openOutputStream(uri, "wt")) {
                if (out == null) throw new IOException("null stream");
                copyStream(in, out);
                out.flush();
                return;
            } catch (IOException | SecurityException | IllegalArgumentException e) {
                URIS.remove(cleanRel);
                if (attempt == 0) {
                    try { cr.delete(uri, null, null); } catch (RuntimeException ignored) {}
                }
            }
        }
    }

    private static int openMediaStoreFd(Context c, String cleanRel) {
        ContentResolver cr = c.getContentResolver();
        for (int attempt = 0; attempt < 2; attempt++) {
            Uri uri = findOrCreateUri(c, cleanRel, attempt > 0);
            if (uri == null) return -1;
            try {
                ParcelFileDescriptor pfd = cr.openFileDescriptor(uri, "rwt");
                if (pfd != null) return pfd.detachFd();
            } catch (IOException | SecurityException | IllegalArgumentException e) {
                try {
                    ParcelFileDescriptor pfd = cr.openFileDescriptor(uri, "rw");
                    if (pfd != null) {
                        try { Os.ftruncate(pfd.getFileDescriptor(), 0); } catch (Exception ignored) {}
                        return pfd.detachFd();
                    }
                } catch (IOException | SecurityException | IllegalArgumentException ignored) {}
                URIS.remove(cleanRel);
                if (attempt == 0) {
                    try { cr.delete(uri, null, null); } catch (RuntimeException ignored) {}
                }
            }
        }
        return -1;
    }

    private static void copyStream(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[16384];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
    }
}
