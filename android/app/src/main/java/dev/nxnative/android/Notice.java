package dev.nxnative.android;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * PEANUTS: 登录后的后台公告 (0.1.24, 弹出时机 0.1.25 修复): after the session check, fetch api.php?action=notice
 * (hs.xzbbk.cn) off the UI thread — silent when anything fails, never in the way — and show NoticeDialog the moment
 * the answer lands (a normal launch resumes before the fetch returns, so waiting for the next resume showed nothing);
 * fetch once per session token, while display frequency is evaluated once per actual launcher entry (not for every
 * resume or rotation). The announcement's frequency is kept locally (SharedPreferences "notice": its id, the day,
 * the count that day).
 */
final class Notice {
    private Notice() {}

    private static final String PREFS = "notice";
    private static volatile NoticeFlow.Cfg pending;
    private static String fetched = "";   // the session already fetched: one pull per token, a re-login pulls again
    private static boolean pendingOpen;   // one display opportunity per actual launcher entry, not every resume/rotation

    /** One display opportunity per app entry (onCreate without saved state or a new launcher intent). */
    static void opened(MainActivity a) {
        if (a == null || !Auth.hasSession(a)) return;
        String token = Auth.token(a);
        if (token == null) return;
        if (!token.equals(fetched)) pending = null;   // do not replay a previous account's announcement after re-login
        pendingOpen = true;
        deliver(a);
    }

    /** The fetch, from MainActivity.onCreate and every onResume: once per session, and the dialog comes up the moment
     * the answer lands — a normal launch resumes before the fetch returns, so waiting for the next resume showed
     * nothing (the "announcement never pops" bug, fixed in 0.1.25). */
    static void start(MainActivity a) {
        String tok = Auth.token(a);
        if (tok == null || !Auth.hasSession(a) || tok.equals(fetched)) return;
        fetched = tok;
        pending = null;
        String dev = Auth.deviceId(a);
        new Thread(() -> {
            JSONObject body = new JSONObject();
            try {
                body.put("device_id", dev).put("token", tok);
            } catch (Exception ignored) { /* a body the server reads as missing fields: it answers, we stay silent */ }
            Auth.Result r = Auth.call("notice", body);
            if (!tok.equals(Auth.token(a))) return;   // a slow response from a logged-out session cannot replace the next one
            NoticeFlow.Cfg cfg = r.ok() && r.body != null ? parse(r.body.optJSONObject("notice")) : null;
            if (cfg != null) {
                pending = cfg;
                a.runOnUiThread(() -> deliver(a));   // shown from the fetch's own landing, not the next resume
            }
        }, "nx-notice").start();
    }

    /** The dialog when the fetch has landed and the launcher is in front (MainActivity.onResume, or the fetch itself) */
    static void deliver(MainActivity a) {
        NoticeFlow.Cfg cfg = pending;
        // A slow fetch waits for Home to be in front; the new-open flag survives a covered screen and a rotation.
        if (cfg == null || !pendingOpen || a == null || a.isFinishing() || a.isDestroyed() || !a.noticeForeground()) return;
        pendingOpen = false;
        String today = day();
        NoticeFlow.Seen seen = seen(a);
        int kind = NoticeFlow.pick(cfg, seen, BuildConfig.VERSION_NAME, today);
        if (kind == 0) return;
        if (kind == 3) save(a, NoticeFlow.mark(seen, cfg, today));   // the announcement counts as shown the moment it comes up
        NoticeDialog.show(a, cfg, kind);
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    private static NoticeFlow.Seen seen(Context c) {
        NoticeFlow.Seen s = new NoticeFlow.Seen();
        SharedPreferences p = prefs(c);
        s.id = p.getString("id", "");
        s.day = p.getString("day", "");
        s.count = p.getInt("count", 0);
        return s;
    }

    private static void save(Context c, NoticeFlow.Seen s) {
        prefs(c).edit().putString("id", s.id).putString("day", s.day).putInt("count", s.count).apply();
    }

    private static String day() { return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date()); }

    /** The server's notice object as the flow's config; null when there is no object to read */
    static NoticeFlow.Cfg parse(JSONObject n) {
        if (n == null) return null;
        NoticeFlow.Cfg c = new NoticeFlow.Cfg();
        c.enabled = n.optBoolean("enabled", false);
        c.id = n.optString("id", "");
        c.title = n.optString("title", "");
        c.html = n.optString("html", "");
        c.frequency = n.optString("frequency", "open");
        c.dailyTimes = n.optInt("daily_times", 1);
        c.minVersion = n.optString("min_version", "");
        JSONObject u = n.optJSONObject("update");
        if (u != null) {
            c.updateEnabled = u.optBoolean("enabled", false);
            c.updateForce = u.optBoolean("force", false);
            c.updateVersion = u.optString("version", "");
            c.updateUrl = u.optString("url", "");
            c.updateNote = u.optString("note", "");
        }
        JSONObject m = n.optJSONObject("maintenance");
        if (m != null) {
            c.maintEnabled = m.optBoolean("enabled", false);
            c.maintBlock = m.optBoolean("block", true);
            c.maintHtml = m.optString("html", "");
        }
        return c;
    }
}
