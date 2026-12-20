package dev.peanuts.saveedit.totk;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 32-bit x86 MurmurHash3 (seed=0) matching TOTK's savegame variable hashes (MIT). */
public final class TotkMurmur3 {
    private TotkMurmur3() {}

    private static final Map<String, Integer> HASH_CACHE = new ConcurrentHashMap<>();
    private static final Map<Integer, String> REVERSE_CACHE = new ConcurrentHashMap<>();

    public static int hash32(String text) {
        Integer cached = HASH_CACHE.get(text);
        if (cached != null) return cached;
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        int len = data.length;
        int h1 = 0;
        final int c1 = 0xcc9e2d51;
        final int c2 = 0x1b873593;
        int roundedEnd = len & ~3;
        for (int i = 0; i < roundedEnd; i += 4) {
            int k1 = (data[i] & 0xff)
                    | ((data[i + 1] & 0xff) << 8)
                    | ((data[i + 2] & 0xff) << 16)
                    | ((data[i + 3] & 0xff) << 24);
            k1 *= c1;
            k1 = Integer.rotateLeft(k1, 15);
            k1 *= c2;
            h1 ^= k1;
            h1 = Integer.rotateLeft(h1, 13);
            h1 = h1 * 5 + 0xe6546b64;
        }
        int k1 = 0;
        int rem = len & 3;
        if (rem >= 3) k1 ^= (data[roundedEnd + 2] & 0xff) << 16;
        if (rem >= 2) k1 ^= (data[roundedEnd + 1] & 0xff) << 8;
        if (rem >= 1) {
            k1 ^= (data[roundedEnd] & 0xff);
            k1 *= c1;
            k1 = Integer.rotateLeft(k1, 15);
            k1 *= c2;
            h1 ^= k1;
        }
        h1 ^= len;
        h1 ^= h1 >>> 16;
        h1 *= 0x85ebca6b;
        h1 ^= h1 >>> 13;
        h1 *= 0xc2b2ae35;
        h1 ^= h1 >>> 16;
        HASH_CACHE.putIfAbsent(text, h1);
        REVERSE_CACHE.putIfAbsent(h1, text);
        return h1;
    }

    public static void registerEnum(String enumName) {
        if (enumName != null && !enumName.isEmpty()) hash32(enumName);
    }

    public static String reverse(int hash) {
        return REVERSE_CACHE.get(hash);
    }

    public static String hex(int hash) {
        return String.format(java.util.Locale.ROOT, "0x%08x", hash);
    }
}
