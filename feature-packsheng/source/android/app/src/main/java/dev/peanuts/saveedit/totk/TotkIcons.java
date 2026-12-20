package dev.peanuts.saveedit.totk;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Loads TOTK item metadata (totk_data.tsv) and WebP icons from the uncompressed
 * TKPK archive (assets/totk/totk_icons.bin) with O(1) positional reads and LRU caching.
 */
public final class TotkIcons {
    private TotkIcons() {}

    private static final String DATA_ASSET = "totk/totk_data.tsv";
    private static final String ICONS_ASSET = "totk/totk_icons.bin";
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final ExecutorService EXEC = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "totk-icons");
        t.setDaemon(true);
        return t;
    });
    private static final LruCache<String, Bitmap> CACHE = new LruCache<>(384);

    private static final class Entry {
        final int offset, length;
        Entry(int offset, int length) { this.offset = offset; this.length = length; }
    }

    private static volatile TotkCatalog catalog;
    private static volatile Map<String, Entry> toc;
    private static volatile byte[] fallbackBlob;
    private static final Object INIT_LOCK = new Object();

    public static TotkCatalog catalog(Context c) {
        TotkCatalog cat = catalog;
        if (cat != null) return cat;
        synchronized (INIT_LOCK) {
            if (catalog != null) return catalog;
            try (InputStream in = c.getApplicationContext().getAssets().open(DATA_ASSET)) {
                catalog = TotkCatalog.load(in);
            } catch (IOException e) {
                throw new IllegalStateException("无法读取《王国之泪》物品表: " + e.getMessage(), e);
            }
            return catalog;
        }
    }

    private static Map<String, Entry> ensureToc(Context c) {
        Map<String, Entry> m = toc;
        if (m != null) return m;
        synchronized (INIT_LOCK) {
            if (toc != null) return toc;
            Map<String, Entry> parsed = new HashMap<>(2500);
            try (InputStream raw = c.getApplicationContext().getAssets().open(ICONS_ASSET)) {
                byte[] hdr = readExact(raw, 8);
                if (hdr == null || hdr[0] != 'T' || hdr[1] != 'K' || hdr[2] != 'P' || hdr[3] != 'K') {
                    toc = parsed;
                    return parsed;
                }
                int count = (hdr[4] & 0xff) | ((hdr[5] & 0xff) << 8) | ((hdr[6] & 0xff) << 16) | ((hdr[7] & 0xff) << 24);
                for (int i = 0; i < count; i++) {
                    byte[] klb = readExact(raw, 2);
                    if (klb == null) break;
                    int klen = (klb[0] & 0xff) | ((klb[1] & 0xff) << 8);
                    byte[] kb = readExact(raw, klen);
                    byte[] ol = readExact(raw, 8);
                    if (kb == null || ol == null) break;
                    String key = new String(kb, StandardCharsets.UTF_8);
                    int off = (ol[0] & 0xff) | ((ol[1] & 0xff) << 8) | ((ol[2] & 0xff) << 16) | ((ol[3] & 0xff) << 24);
                    int len = (ol[4] & 0xff) | ((ol[5] & 0xff) << 8) | ((ol[6] & 0xff) << 16) | ((ol[7] & 0xff) << 24);
                    parsed.put(key, new Entry(off, len));
                }
            } catch (IOException ignored) {
            }
            toc = parsed;
            return parsed;
        }
    }

    public static void loadInto(Context c, ImageView view, String key) {
        String actualKey = key == null || key.isEmpty() ? "unknown" : key;
        view.setTag(actualKey);
        Bitmap cached = CACHE.get(actualKey);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        view.setImageDrawable(null);
        Context app = c.getApplicationContext();
        EXEC.execute(() -> {
            Bitmap bmp = decode(app, actualKey);
            if (bmp == null && !"unknown".equals(actualKey)) bmp = decode(app, "unknown");
            if (bmp != null) CACHE.put(actualKey, bmp);
            Bitmap finalBmp = bmp;
            UI.post(() -> {
                if (actualKey.equals(view.getTag()) && finalBmp != null) {
                    view.setImageBitmap(finalBmp);
                }
            });
        });
    }

    private static Bitmap decode(Context app, String key) {
        Map<String, Entry> index = ensureToc(app);
        Entry e = index.get(key);
        if (e == null) {
            // Try base icon if dyed armor variant does not exist
            if (key.startsWith("armors/dye/")) {
                String rest = key.substring("armors/dye/".length());
                int last = rest.lastIndexOf('_');
                if (last > 0) e = index.get("armors/" + rest.substring(0, last));
            }
            if (e == null) return null;
        }
        byte[] bytes = readEntryBytes(app, e);
        if (bytes == null) return null;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
    }

    private static byte[] readEntryBytes(Context app, Entry e) {
        try (AssetFileDescriptor afd = app.getAssets().openFd(ICONS_ASSET);
             FileInputStream fis = afd.createInputStream()) {
            FileChannel ch = fis.getChannel();
            ByteBuffer bb = ByteBuffer.allocate(e.length);
            long pos = afd.getStartOffset() + (long) e.offset;
            while (bb.hasRemaining()) {
                int r = ch.read(bb, pos + bb.position());
                if (r <= 0) break;
            }
            return bb.hasRemaining() ? null : bb.array();
        } catch (IOException compressedOrMissing) {
            // Fallback when asset is compressed inside APK in a custom build
            byte[] blob = fallbackBlob;
            if (blob == null) {
                synchronized (INIT_LOCK) {
                    blob = fallbackBlob;
                    if (blob == null) {
                        try (InputStream in = app.getAssets().open(ICONS_ASSET)) {
                            ByteArrayOutputStream bos = new ByteArrayOutputStream();
                            byte[] tmp = new byte[16384];
                            int n;
                            while ((n = in.read(tmp)) > 0) bos.write(tmp, 0, n);
                            blob = fallbackBlob = bos.toByteArray();
                        } catch (IOException ignored) {
                            return null;
                        }
                    }
                }
            }
            if (e.offset < 0 || e.offset + e.length > blob.length) return null;
            byte[] out = new byte[e.length];
            System.arraycopy(blob, e.offset, out, 0, e.length);
            return out;
        }
    }

    private static byte[] readExact(InputStream in, int len) throws IOException {
        byte[] out = new byte[len];
        int off = 0;
        while (off < len) {
            int n = in.read(out, off, len - off);
            if (n < 0) return null;
            off += n;
        }
        return out;
    }

    public static Bitmap decodeJpeg(byte[] jpeg) {
        if (jpeg == null || jpeg.length == 0) return null;
        return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
    }
}
