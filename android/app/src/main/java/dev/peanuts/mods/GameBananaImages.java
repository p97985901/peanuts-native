package dev.peanuts.mods;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Loads bounded, cached GameBanana preview images without blocking the UI thread. */
public final class GameBananaImages {
    private GameBananaImages() {}

    private static final String TAG = "GameBananaImages";
    private static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final int MAX_EDGE = 2048;
    private static final int MAX_REDIRECTS = 4;
    private static final int CONNECT_TIMEOUT_MS = 8_000;
    private static final int READ_TIMEOUT_MS = 12_000;
    private static final long MAX_PIXELS = 48_000_000L;
    private static final long MAX_DISK_BYTES = 32L * 1024 * 1024;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService IO = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "peanuts-gamebanana-image");
        t.setDaemon(true);
        return t;
    });
    private static final LruCache<String, Picture> MEMORY = new LruCache<String, Picture>(16 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Picture value) { return value.bitmap.getByteCount(); }
    };

    public static final class Picture {
        public final Bitmap bitmap;
        public final int width;
        public final int height;

        Picture(Bitmap bitmap, int width, int height) {
            this.bitmap = bitmap;
            this.width = width;
            this.height = height;
        }
    }

    /** Calls back on the main thread with the image, or null if it could not be loaded safely. */
    public static void load(Context context, String address, Consumer<Picture> done) {
        if (done == null) return;
        if (context == null || !GameBananaImagePolicy.allows(address)) {
            deliver(done, null);
            return;
        }
        Picture cached = MEMORY.get(address);
        if (cached != null) {
            deliver(done, cached);
            return;
        }
        Context app = context.getApplicationContext();
        IO.execute(() -> {
            Picture picture = null;
            try {
                picture = loadPicture(app, address);
                if (picture != null) MEMORY.put(address, picture);
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                Log.i(TAG, "GameBanana preview unavailable: " + e.getClass().getSimpleName());
            }
            Picture result = picture;
            MAIN.post(() -> done.accept(result));
        });
    }

    private static void deliver(Consumer<Picture> done, Picture picture) {
        if (Looper.myLooper() == Looper.getMainLooper()) done.accept(picture);
        else MAIN.post(() -> done.accept(picture));
    }

    private static Picture loadPicture(Context context, String address) throws IOException {
        File directory = directory(context);
        if (Files.isSymbolicLink(directory.toPath())) throw new IOException("preview cache directory is a symbolic link");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("cannot create preview cache");
        File cached = new File(directory, fileName(address));
        if (Files.isSymbolicLink(cached.toPath())) throw new IOException("preview cache file is a symbolic link");

        byte[] bytes = readCache(cached);
        if (bytes != null) {
            Picture picture = decode(bytes);
            if (picture != null) return picture;
            cached.delete();
        }

        bytes = download(address);
        Picture picture = decode(bytes);
        if (picture == null) throw new IOException("response is not a supported image");
        writeCache(directory, cached, bytes);
        return picture;
    }

    private static File directory(Context context) {
        return new File(new File(context.getCacheDir(), "gamebanana"), "previews");
    }

    private static byte[] readCache(File file) throws IOException {
        if (!file.isFile()) return null;
        long size = file.length();
        if (size <= 0 || size > MAX_BYTES) {
            file.delete();
            return null;
        }
        try (InputStream in = new FileInputStream(file)) { return readBounded(in); }
    }

    private static byte[] download(String address) throws IOException {
        URL current = new URL(address);
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            if (!GameBananaImagePolicy.allows(current)) throw new IOException("image host is not allowed");
            HttpURLConnection connection = (HttpURLConnection) current.openConnection();
            try {
                connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                connection.setReadTimeout(READ_TIMEOUT_MS);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("User-Agent", "PeanutsNative/0.1 GameBanana preview");
                connection.setRequestProperty("Accept", "image/*");
                int status = connection.getResponseCode();
                if (isRedirect(status)) {
                    if (hop == MAX_REDIRECTS) throw new IOException("too many image redirects");
                    current = GameBananaImagePolicy.redirect(current, connection.getHeaderField("Location"));
                    continue;
                }
                if (status != HttpURLConnection.HTTP_OK) throw new IOException("image request returned HTTP " + status);
                String contentType = connection.getContentType();
                if (contentType != null) {
                    String mime = contentType.toLowerCase(Locale.ROOT).split(";", 2)[0].trim();
                    if (!mime.startsWith("image/") && !mime.equals("application/octet-stream"))
                        throw new IOException("image response has an invalid content type");
                }
                long length = connection.getContentLengthLong();
                if (length > MAX_BYTES) throw new IOException("image exceeds the size limit");
                try (InputStream in = connection.getInputStream()) { return readBounded(in); }
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("too many image redirects");
    }

    private static boolean isRedirect(int status) {
        return status == HttpURLConnection.HTTP_MOVED_PERM || status == HttpURLConnection.HTTP_MOVED_TEMP
                || status == HttpURLConnection.HTTP_SEE_OTHER || status == 307 || status == 308;
    }

    private static byte[] readBounded(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(64 * 1024);
        byte[] buffer = new byte[16 * 1024];
        int count;
        while ((count = in.read(buffer)) != -1) {
            if (count == 0) continue;
            if (out.size() + count > MAX_BYTES) throw new IOException("image exceeds the size limit");
            out.write(buffer, 0, count);
        }
        return out.toByteArray();
    }

    private static Picture decode(byte[] bytes) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0
                || (long) bounds.outWidth * bounds.outHeight > MAX_PIXELS) return null;
        int sample = 1;
        int edge = Math.max(bounds.outWidth, bounds.outHeight);
        while (edge / sample > MAX_EDGE && sample <= (1 << 20)) sample <<= 1;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        return bitmap == null ? null : new Picture(bitmap, bounds.outWidth, bounds.outHeight);
    }

    private static void writeCache(File directory, File target, byte[] bytes) {
        File temporary = null;
        try {
            if (!directory.isDirectory() && !directory.mkdirs()) return;
            if (Files.isSymbolicLink(directory.toPath()) || Files.isSymbolicLink(target.toPath())) return;
            temporary = File.createTempFile(".preview-", ".part", directory);
            Files.write(temporary.toPath(), bytes);
            try {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            trim(directory);
        } catch (IOException | RuntimeException e) {
            Log.i(TAG, "GameBanana preview cache was not saved: " + e.getClass().getSimpleName());
        } finally {
            if (temporary != null && temporary.exists()) temporary.delete();
        }
    }

    private static void trim(File directory) {
        File[] files = directory.listFiles(File::isFile);
        if (files == null) return;
        long total = 0;
        for (File file : files) total += file.length();
        if (total <= MAX_DISK_BYTES) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        for (File file : files) {
            if (total <= MAX_DISK_BYTES) break;
            long size = file.length();
            if (file.delete()) total -= size;
        }
    }

    private static String fileName(String address) throws IOException {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(address.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder name = new StringBuilder(64);
            for (byte value : digest) name.append(String.format(Locale.ROOT, "%02x", value & 0xff));
            return name.append(".img").toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 is unavailable", e);
        }
    }
}
