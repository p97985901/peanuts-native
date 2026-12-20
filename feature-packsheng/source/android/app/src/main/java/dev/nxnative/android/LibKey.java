package dev.nxnative.android;

import android.content.Context;
import android.content.pm.ApplicationInfo;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.zip.ZipFile;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Holds the runtime native-library decryption key in memory only and decrypts
 * encrypted host/launch libraries from assets/nxlibs/<soname>.bin into codeCacheDir.
 * Format: "TLB1" (4 bytes) + 12-byte GCM IV + AES-256-GCM ciphertext+tag.
 */
final class LibKey {
    private static final String ASSET_DIR = "nxlibs";
    private static final byte[] MAGIC = {'T', 'L', 'B', '1'};
    private static byte[] key;
    private static volatile Boolean hasEncrypted;
    private static volatile String cachedHookDir;

    private LibKey() {}

    static boolean encrypted(Context c) {
        Boolean cached = hasEncrypted;
        if (cached != null) return cached;
        boolean res = false;
        try {
            String[] list = c.getAssets().list(ASSET_DIR);
            if (list != null) {
                for (String n : list) {
                    if (n.endsWith(".so.bin")) { res = true; break; }
                }
            }
        } catch (IOException ignored) {}
        hasEncrypted = res;
        return res;
    }

    /** Directory or APK zip-lib path where adrenotools' libhook_impl.so / libmain_hook.so reside. */
    static String hookDir(Context ctx) {
        String cached = cachedHookDir;
        if (cached != null) return cached;
        ApplicationInfo ai = ctx.getApplicationInfo();
        if (ai.nativeLibraryDir != null && new File(ai.nativeLibraryDir, "libhook_impl.so").isFile()) {
            return cachedHookDir = ai.nativeLibraryDir;
        }
        String entry = "lib/arm64-v8a/libhook_impl.so";
        if (ai.sourceDir != null && hasZipEntry(ai.sourceDir, entry)) {
            return cachedHookDir = ai.sourceDir + "!/lib/arm64-v8a";
        }
        if (ai.splitSourceDirs != null) {
            for (String split : ai.splitSourceDirs) {
                if (split != null && hasZipEntry(split, entry)) {
                    return cachedHookDir = split + "!/lib/arm64-v8a";
                }
            }
        }
        return cachedHookDir = (ai.sourceDir != null ? ai.sourceDir + "!/lib/arm64-v8a" : ai.nativeLibraryDir);
    }

    private static boolean hasZipEntry(String apkPath, String entryName) {
        try (ZipFile zf = new ZipFile(apkPath)) {
            return zf.getEntry(entryName) != null;
        } catch (IOException e) {
            return false;
        }
    }

    static synchronized boolean hasKey() { return key != null; }

    static synchronized boolean set(String hex) {
        if (hex == null || hex.length() != 64) return false;
        byte[] k = new byte[32];
        for (int i = 0; i < 32; i++) {
            int hi = Character.digit(hex.charAt(i * 2), 16);
            int lo = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return false;
            k[i] = (byte) ((hi << 4) | lo);
        }
        forget();
        key = k;
        return true;
    }

    static synchronized String hexCopy() {
        if (key == null) return null;
        StringBuilder sb = new StringBuilder(64);
        for (byte b : key) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }

    static synchronized void forget() {
        if (key != null) {
            Arrays.fill(key, (byte) 0);
            key = null;
        }
    }

    static synchronized File decryptFile(Context c, String libFileName) throws IOException {
        if (key == null) throw new IOException("lib key missing");
        byte[] all = readAsset(c, ASSET_DIR + "/" + libFileName + ".bin");
        if (all.length < 4 + 12 + 16) throw new IOException("bad encrypted lib header");
        for (int i = 0; i < 4; i++) {
            if (all[i] != MAGIC[i]) throw new IOException("bad encrypted lib magic");
        }
        byte[] plain;
        try {
            Cipher cp = Cipher.getInstance("AES/GCM/NoPadding");
            cp.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, all, 4, 12));
            plain = cp.doFinal(all, 16, all.length - 16);
        } catch (Exception e) {
            throw new IOException("lib decrypt failed", e);
        }
        File dir = new File(c.getCodeCacheDir(), ASSET_DIR);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create lib cache dir");
        File out = new File(dir, libFileName);
        File tmp = new File(dir, "." + libFileName + ".tmp." + android.os.Process.myPid());
        if (tmp.exists()) tmp.delete();
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(plain);
            fos.getFD().sync();
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
        tmp.setReadable(true, true);
        tmp.setWritable(false, false);
        tmp.setExecutable(true, true);
        if (out.exists()) out.delete();
        if (!tmp.renameTo(out)) {
            tmp.delete();
            throw new IOException("cannot finalize decrypted lib " + libFileName);
        }
        return out;
    }

    static synchronized void clearCache(Context c) {
        File dir = new File(c.getCodeCacheDir(), ASSET_DIR);
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) f.delete();
        }
    }

    private static byte[] readAsset(Context c, String assetPath) throws IOException {
        try (InputStream in = c.getAssets().open(assetPath)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(4096, in.available()));
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }
}
