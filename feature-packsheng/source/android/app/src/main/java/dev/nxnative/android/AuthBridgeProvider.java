package dev.nxnative.android;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;

/**
 * Non-exported :main provider sharing verified online-session state and in-memory
 * LibKey with child processes (:game, :readiness, :selftest, :pack).
 */
public final class AuthBridgeProvider extends ContentProvider {
    private static final String CALL_STATUS = "status";
    private static final String CALL_KEY = "libkey";
    private static final String CALL_REFRESH = "refresh";
    private static final String EXTRA_OK = "ok";
    private static final String EXTRA_KEY = "key";

    private static Uri uri(Context c) {
        return Uri.parse("content://" + c.getPackageName() + ".authbridge");
    }

    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        if (Binder.getCallingUid() != Process.myUid()) throw new SecurityException("uid");
        Context c = getContext();
        Bundle res = new Bundle();
        if (c == null || Integrity.problem(c) != null) return res;
        if (CALL_STATUS.equals(method)) {
            res.putBoolean(EXTRA_OK, Auth.isVerifiedInMain(c));
        } else if (CALL_KEY.equals(method)) {
            boolean ok = Auth.isVerifiedInMain(c);
            res.putBoolean(EXTRA_OK, ok);
            if (ok) {
                String hex = LibKey.hexCopy();
                if (hex != null) res.putString(EXTRA_KEY, hex);
            }
        } else if (CALL_REFRESH.equals(method)) {
            if (Auth.isVerifiedInMain(c)) {
                res.putBoolean(EXTRA_OK, true);
                return res;
            }
            if (!Auth.hasSession(c)) return res;
            Auth.Result cr = Auth.check(c);
            if (!cr.ok()) {
                if (cr.code == 401 || cr.code == 403) Auth.clearSession(c);
                return res;
            }
            if (LibKey.encrypted(c) && !LibKey.hasKey()) {
                Auth.Result kr = Auth.libKey(c);
                if (!kr.ok() || !LibKey.set(kr.body == null ? null : kr.body.optString("key", ""))) {
                    if (kr.code == 401 || kr.code == 403) Auth.clearSession(c);
                    return res;
                }
            }
            Auth.markVerified();
            res.putBoolean(EXTRA_OK, true);
        }
        return res;
    }

    static boolean queryStatus(Context c) {
        try {
            Bundle b = c.getContentResolver().call(uri(c), CALL_STATUS, null, null);
            return b != null && b.getBoolean(EXTRA_OK, false);
        } catch (Exception e) {
            return false;
        }
    }

    static String fetchKey(Context c) {
        try {
            Bundle b = c.getContentResolver().call(uri(c), CALL_KEY, null, null);
            return b != null && b.getBoolean(EXTRA_OK, false) ? b.getString(EXTRA_KEY) : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Called off the UI thread by background build workers (:pack) in case :main was reclaimed mid-build. */
    public static boolean ensureBackgroundSession(Context c) {
        if (Integrity.problem(c) != null) return false;
        try {
            Bundle b = c.getContentResolver().call(uri(c), CALL_REFRESH, null, null);
            return b != null && b.getBoolean(EXTRA_OK, false);
        } catch (Exception e) {
            return false;
        }
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] sa, String so) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] sa) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] sa) { return 0; }
}
