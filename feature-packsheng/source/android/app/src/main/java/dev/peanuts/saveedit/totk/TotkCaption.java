package dev.peanuts.saveedit.totk;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Parser for Zelda: Tears of the Kingdom save slot folders (slot_00..slot_05)
 * and caption.sav metadata + JPEG preview thumbnail (MIT). Pure Java, Android-free.
 */
public final class TotkCaption implements Comparable<TotkCaption> {

    private static final int MAGIC = 0x01020304;
    private static final int HASH_YEAR = 0x9811A3F7;
    private static final int HASH_MONTH = 0xDFD840D3;
    private static final int HASH_DAY = 0xBD46F485;
    private static final int HASH_HOUR = 0x23F3D75E;
    private static final int HASH_MINUTE = 0x27853BF7;
    private static final int HASH_IS_AUTOSAVE = 0x25F03CAA;
    private static final int HASH_JPG_OFFSET = 0x63696a32;

    public final String slotName;
    public final File slotDir;
    public final File progressFile;
    public final long progressSize;
    public final int year, month, day, hour, minute;
    public final boolean hasDate;
    public final boolean isAutosave;
    public final byte[] jpegBytes;

    private TotkCaption(String slotName, File slotDir, File progressFile, long progressSize,
                        int year, int month, int day, int hour, int minute, boolean hasDate,
                        boolean isAutosave, byte[] jpegBytes) {
        this.slotName = slotName;
        this.slotDir = slotDir;
        this.progressFile = progressFile;
        this.progressSize = progressSize;
        this.year = year;
        this.month = month;
        this.day = day;
        this.hour = hour;
        this.minute = minute;
        this.hasDate = hasDate;
        this.isAutosave = isAutosave;
        this.jpegBytes = jpegBytes;
    }

    public static List<TotkCaption> scanSlots(File saveRoot) {
        List<TotkCaption> out = new ArrayList<>();
        if (saveRoot == null || !saveRoot.isDirectory()) return out;
        for (int i = 0; i <= 5; i++) {
            String name = "slot_0" + i;
            File slotDir = new File(saveRoot, name);
            File progress = new File(slotDir, "progress.sav");
            if (!progress.isFile()) continue;
            File caption = new File(slotDir, "caption.sav");
            TotkCaption c = null;
            if (caption.isFile()) {
                try {
                    c = parse(name, slotDir, progress, Files.readAllBytes(caption.toPath()));
                } catch (IOException | RuntimeException ignored) {
                }
            }
            if (c == null) {
                long lm = progress.lastModified();
                java.util.Calendar cal = java.util.Calendar.getInstance();
                cal.setTimeInMillis(lm);
                c = new TotkCaption(name, slotDir, progress, progress.length(),
                        cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH) + 1,
                        cal.get(java.util.Calendar.DAY_OF_MONTH), cal.get(java.util.Calendar.HOUR_OF_DAY),
                        cal.get(java.util.Calendar.MINUTE), lm > 0, false, null);
            }
            out.add(c);
        }
        out.sort(null);
        return out;
    }

    public static TotkCaption parse(String slotName, File slotDir, File progressFile, byte[] data) {
        if (data == null || data.length < 0x30 || readI32(data, 0) != MAGIC) return null;
        int year = 0, month = 0, day = 0, hour = 0, minute = 0;
        boolean hasDate = false, isAutosave = false;
        int jpgOffset = -1;
        int limit = Math.min(data.length - 8, 0x1c0);
        for (int i = 0x28; i <= limit; i += 8) {
            int h = readI32(data, i);
            int v = readI32(data, i + 4);
            if (h == HASH_YEAR) { year = v; hasDate = true; }
            else if (h == HASH_MONTH) month = v;
            else if (h == HASH_DAY) day = v;
            else if (h == HASH_HOUR) hour = v;
            else if (h == HASH_MINUTE) minute = v;
            else if (h == HASH_IS_AUTOSAVE) isAutosave = (data[i + 4] & 0xff) == 1;
            else if (h == HASH_JPG_OFFSET) jpgOffset = v;
        }
        byte[] jpg = null;
        if (jpgOffset > 0 && jpgOffset + 4 <= data.length) {
            int jpgSize = readI32(data, jpgOffset);
            if (jpgSize > 0 && jpgOffset + 4L + jpgSize <= data.length) {
                jpg = new byte[jpgSize];
                System.arraycopy(data, jpgOffset + 4, jpg, 0, jpgSize);
            }
        }
        long pSize = progressFile != null ? progressFile.length() : 0L;
        return new TotkCaption(slotName, slotDir, progressFile, pSize,
                year, month, day, hour, minute, hasDate && year > 0, isAutosave, jpg);
    }

    public String formattedDate() {
        if (!hasDate) return "未知时间";
        return String.format(Locale.ROOT, "%04d-%02d-%02d %02d:%02d", year, month, day, hour, minute);
    }

    public String formattedSize() {
        if (progressSize <= 0) return "";
        double mb = progressSize / (1024.0 * 1024.0);
        return String.format(Locale.ROOT, "%.1f MB", mb);
    }

    private long timeKey() {
        if (!hasDate) return progressFile != null ? progressFile.lastModified() : 0L;
        return ((((long) year * 100 + month) * 100 + day) * 100 + hour) * 100 + minute;
    }

    @Override
    public int compareTo(TotkCaption o) {
        int cmp = Long.compare(o.timeKey(), this.timeKey());
        if (cmp != 0) return cmp;
        if (this.isAutosave != o.isAutosave) return this.isAutosave ? 1 : -1; // manual save ranks higher on tie
        return this.slotName.compareTo(o.slotName);
    }

    private static int readI32(byte[] b, int off) {
        return (b[off] & 0xff)
                | ((b[off + 1] & 0xff) << 8)
                | ((b[off + 2] & 0xff) << 16)
                | ((b[off + 3] & 0xff) << 24);
    }
}
