package dev.nxnative.android;

/**
 * PEANUTS: 后台公告的纯逻辑 (0.1.24): what the server's notice config means after login — the master switch, the
 * announcement by its frequency (every open / N a day / once until its id changes), the min_version gate, the update
 * prompt and the maintenance block, in that priority (maintenance &gt; update &gt; announcement). No Android and no
 * JSON here, so jvmtest runs it (dm/tools/tests/test_android_noticeflow.py).
 */
public final class NoticeFlow {
    private NoticeFlow() {}

    /** The server's notice config, flattened (Notice fills it from action=notice's JSON) */
    public static final class Cfg {
        public boolean enabled;
        public String id = "", title = "", html = "", frequency = "open", minVersion = "";
        public int dailyTimes = 1;
        public boolean updateEnabled, updateForce;
        public String updateVersion = "", updateUrl = "", updateNote = "";
        public boolean maintEnabled, maintBlock = true;
        public String maintHtml = "";
    }

    /** The local record of the announcements already shown (SharedPreferences "notice": its id, the day, the count that day) */
    public static final class Seen {
        public String id = "", day = "";
        public int count;
    }

    /** "0.1.25" is newer than "0.1.24": the leading dot segments as numbers (a suffix like -dev does not count); false when either side has no version */
    public static boolean newer(String server, String client) {
        int[] a = version(server), b = version(client);
        if (a == null || b == null) return false;
        for (int i = 0; i < 4; i++) if (a[i] != b[i]) return a[i] > b[i];
        return false;
    }

    private static int[] version(String s) {
        if (s == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(\\d+)\\.(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?").matcher(s.trim());
        if (!m.find()) return null;
        int[] v = new int[4];
        for (int i = 0; i < 4; i++) { String g = m.group(i + 1); v[i] = g == null ? 0 : Integer.parseInt(g); }
        return v;
    }

    /** The announcement: its switch, only below min_version, once (its id not seen) or within today's count */
    public static boolean announce(Cfg c, Seen s, String client, String today) {
        if (c == null || !c.enabled) return false;
        if (!c.minVersion.isEmpty() && !newer(c.minVersion, client)) return false;   // 低于 min_version 的客户端才显示
        String freq = c.frequency == null ? "open" : c.frequency;
        if ("once".equals(freq)) return !c.id.equals(s.id);
        if ("daily".equals(freq)) return countToday(s, today) < Math.max(1, c.dailyTimes);
        return true;   // "open": every launch
    }

    private static int countToday(Seen s, String today) { return today != null && today.equals(s.day) ? s.count : 0; }

    /** What to show, in order: 1 the maintenance page, 2 the update prompt, 3 the announcement, 0 nothing */
    public static int pick(Cfg c, Seen s, String client, String today) {
        if (c == null || !c.enabled) return 0;
        if (c.maintEnabled) return 1;
        if (c.updateEnabled && newer(c.updateVersion, client)) return 2;
        return announce(c, s, client, today) ? 3 : 0;
    }

    /** The record after the announcement was shown: its id, the day, and how many times today (a new day starts at 0) */
    public static Seen mark(Seen s, Cfg c, String today) {
        Seen n = new Seen();
        n.id = c.id;
        n.day = today;
        n.count = countToday(s, today) + 1;
        return n;
    }
}
