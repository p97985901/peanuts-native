package dev.nxnative.android;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

/**
 * Account session & server API client (strict online check + LibKey fetch + logout),
 * plus launch-gating helpers across :main and child processes.
 */
public final class Auth {
    static final String SERVER = "https://hs.xzbbk.cn/api.php?action=";   // PEANUTS: 0.1.24 后台迁移到 hs.xzbbk.cn
    public static final String GROUP = "1135442077";
    static final String EXTRA_AFTER_INTENT = "nx_auth_after_intent";
    static final String EXTRA_AFTER_PENDING = "nx_auth_after_pending";
    private static final String PREFS = "auth";
    private static volatile boolean sessionVerified;

    private Auth() {}

    static final class Result {
        final int code;
        final JSONObject body;

        Result(int code, JSONObject body) {
            this.code = code;
            this.body = body;
        }

        boolean ok() { return code == 200 && body != null && body.optBoolean("ok"); }

        String error() {
            if (body == null) return "网络错误";
            String e = body.optString("error", "");
            return e.isEmpty() ? "错误 " + code : e;
        }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static synchronized String deviceId(Context c) {
        SharedPreferences p = prefs(c);
        String id = p.getString("device", null);
        if (id != null && !id.isEmpty()) return id;
        String aid = Settings.Secure.getString(c.getApplicationContext().getContentResolver(), Settings.Secure.ANDROID_ID);
        id = sha256((aid == null ? "" : aid) + ":" + UUID.randomUUID());
        p.edit().putString("device", id).commit();
        return id;
    }

    static String token(Context c) {
        String t = prefs(c).getString("token", null);
        return t == null || t.isEmpty() ? null : t;
    }

    public static boolean hasSession(Context c) { return token(c) != null; }

    public static String username(Context c) { return prefs(c).getString("username", ""); }

    static void saveSession(Context c, String user, String token) {
        prefs(c).edit().putString("username", user).putString("token", token).commit();
    }

    static void clearSession(Context c) {
        sessionVerified = false;
        LibKey.forget();
        LibKey.clearCache(c);
        prefs(c).edit().remove("token").remove("username").commit();
    }

    static void markVerified() { sessionVerified = true; }

    static boolean isVerifiedInMain(Context c) {
        return sessionVerified && hasSession(c) && (!LibKey.encrypted(c) || LibKey.hasKey());
    }

    /** True if the calling process belongs to a verified, integrity-clean session. */
    public static boolean isVerified(Context c) {
        if (Integrity.problem(c) != null) return false;
        if (!hasSession(c)) return false;
        return AuthBridgeProvider.queryStatus(c);
    }

    /** Redirects unverified interactive activities to LoginActivity; returns true if redirected. */
    public static boolean requireGate(Activity a, Intent pendingReplay) {
        if (Integrity.problem(a) == null && isVerified(a)) return false;
        Intent login = new Intent(a, LoginActivity.class);
        if (pendingReplay != null) {
            if (a instanceof GameActivity) {
                Intent replay = new Intent(pendingReplay);
                replay.setComponent(a.getComponentName());
                PendingIntent pi = PendingIntent.getActivity(
                        a, 0, replay,
                        PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                login.putExtra(EXTRA_AFTER_PENDING, pi);
            } else {
                Intent replay = new Intent(pendingReplay);
                replay.setComponent(a.getComponentName());
                Uri u = replay.getData();
                if (u != null && (replay.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0) {
                    try { a.grantUriPermission(a.getPackageName(), u, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
                    catch (SecurityException ignored) {}
                }
                login.putExtra(EXTRA_AFTER_INTENT, replay);
            }
        }
        a.startActivity(login);
        return true;
    }

    /** Logs out both server-side (best-effort) and locally, then returns cleanly to LoginActivity. */
    public static void performLogout(Activity a) {
        Context app = a.getApplicationContext();
        new Thread(() -> {
            logout(app);
            killChildProcesses(app);
            a.runOnUiThread(() -> {
                if (a.isDestroyed()) return;
                Intent login = new Intent(app, LoginActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                a.startActivity(login);
                a.finishAffinity();
            });
        }, "nx-logout").start();
    }

    private static void killChildProcesses(Context c) {
        try {
            android.app.ActivityManager am = c.getSystemService(android.app.ActivityManager.class);
            java.util.List<android.app.ActivityManager.RunningAppProcessInfo> procs = am == null ? null : am.getRunningAppProcesses();
            if (procs == null) return;
            String pkg = c.getPackageName();
            int me = android.os.Process.myPid();
            for (android.app.ActivityManager.RunningAppProcessInfo p : procs) {
                if (p.pid != me && p.processName != null && (p.processName.equals(pkg + ":game")
                        || p.processName.equals(pkg + ":readiness")
                        || p.processName.equals(pkg + ":selftest"))) {
                    android.os.Process.killProcess(p.pid);
                }
            }
        } catch (Exception ignored) {}
    }

    static Result register(String user, String password, String passphrase) {
        return post("register", obj("username", user, "password", password, "passphrase", passphrase));
    }

    static Result login(Context c, String user, String password) {
        Result r = post("login", obj("device_id", deviceId(c), "username", user, "password", password));
        if (r.ok()) {
            String canonical = r.body.optString("username", "");
            saveSession(c, canonical.isEmpty() ? user : canonical, r.body.optString("token", ""));
        }
        return r;
    }

    static Result check(Context c) {
        String tok = token(c);
        if (tok == null) return new Result(401, null);
        return post("check", obj("device_id", deviceId(c), "token", tok));
    }

    static Result libKey(Context c) {
        String tok = token(c);
        if (tok == null) return new Result(401, null);
        return post("libkey", obj("device_id", deviceId(c), "token", tok));
    }

    static Result logout(Context c) {
        String tok = token(c);
        String dev = deviceId(c);
        clearSession(c);
        if (tok == null) return new Result(200, null);
        return post("logout", obj("device_id", dev, "token", tok));
    }

    @SuppressWarnings("deprecation")
    static Intent getIntentExtra(Intent i, String key) {
        if (i == null) return null;
        if (Build.VERSION.SDK_INT >= 33) return i.getParcelableExtra(key, Intent.class);
        return i.getParcelableExtra(key);
    }

    @SuppressWarnings("deprecation")
    static PendingIntent getPendingExtra(Intent i, String key) {
        if (i == null) return null;
        if (Build.VERSION.SDK_INT >= 33) return i.getParcelableExtra(key, PendingIntent.class);
        return i.getParcelableExtra(key);
    }

    private static JSONObject obj(String... kv) {
        JSONObject j = new JSONObject();
        try {
            for (int i = 0; i < kv.length; i += 2) j.put(kv[i], kv[i + 1]);
        } catch (Exception ignored) {}
        return j;
    }

    /** PEANUTS: another action for a caller in this package (Notice: the backend's announcement, 0.1.24) */
    static Result call(String action, JSONObject body) { return post(action, body); }

    private static Result post(String action, JSONObject body) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(SERVER + action).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(15000);
            c.setReadTimeout(15000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            byte[] out = body.toString().getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(out.length);
            try (OutputStream os = c.getOutputStream()) { os.write(out); }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String s = in == null ? "" : readUtf8(in);
            return new Result(code, s.isEmpty() ? null : new JSONObject(s));
        } catch (Exception e) {
            return new Result(-1, null);
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String readUtf8(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
        return out.toString(StandardCharsets.UTF_8.name());
    }

    private static String sha256(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(64);
            for (byte b : d) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
