package dev.nxnative.android;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Debug;

import java.io.BufferedReader;
import java.io.FileReader;
import java.security.MessageDigest;

/**
 * Runtime self-checks for hardened release builds: blocks debuggable builds,
 * attached debuggers/tracers, and re-signed/tampered APKs. Debug builds skip checks.
 */
public final class Integrity {
    private Integrity() {}

    /** Returns null if OK, or a short reason code if tampered / debugged. */
    public static String problem(Context c) {
        if (BuildConfig.DEBUG || !BuildConfig.NX_INTEGRITY_ENFORCE) return null;
        if ((c.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) return "debuggable";
        if (Debug.isDebuggerConnected()) return "debugger";
        if (tracerAttached()) return "tracer";
        String cert = signerSha256(c);
        if (cert == null || BuildConfig.EXPECTED_CERT_SHA256.isEmpty()
                || !BuildConfig.EXPECTED_CERT_SHA256.equalsIgnoreCase(cert)) return "signature";
        return null;
    }

    private static boolean tracerAttached() {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/self/status"))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("TracerPid:")) {
                    return Integer.parseInt(line.substring(10).trim()) != 0;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    @SuppressWarnings("deprecation")
    private static String signerSha256(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(
                    c.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
            SigningInfo info = pi.signingInfo;
            if (info == null || info.hasMultipleSigners()) return null;
            Signature[] sigs = info.getApkContentsSigners();
            if (sigs == null || sigs.length != 1) return null;
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(sigs[0].toByteArray());
            StringBuilder sb = new StringBuilder(64);
            for (byte b : digest) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }
}
