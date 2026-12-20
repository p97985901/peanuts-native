package dev.nxnative.android;

public final class NoticeFlowJvmTest {
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    public static void main(String[] a) {
        NoticeFlow.Cfg c = new NoticeFlow.Cfg();
        NoticeFlow.Seen s = new NoticeFlow.Seen();
        // the version compare (0.1.25 > 0.1.24; a suffix does not count; no version is never newer)
        check(!NoticeFlow.newer("0.1.24", "0.1.24"), "the same version is not newer");
        check(NoticeFlow.newer("0.1.25", "0.1.24"), "0.1.25 > 0.1.24");
        check(!NoticeFlow.newer("0.1.24", "0.1.25"), "0.1.24 < 0.1.25");
        check(NoticeFlow.newer("0.1.24-dev", "0.1.23"), "a suffix does not count");
        check(NoticeFlow.newer("1.0", "0.9.9"), "1.0 > 0.9.9");
        check(NoticeFlow.newer("0.1.24", "0.1-bringup"), "0.1.24 > 0.1-bringup's 0.1");
        check(!NoticeFlow.newer("", "0.1.24"), "no server version");
        check(!NoticeFlow.newer(null, "0.1.24"), "null server version");
        // the frequencies
        check(NoticeFlow.pick(c, s, "0.1.24", "2026-12-10") == 0, "the master switch off: nothing");
        c.enabled = true;
        check(NoticeFlow.pick(c, s, "0.1.24", "2026-12-10") == 3, "on: the announcement");
        s = NoticeFlow.mark(s, c, "2026-12-10");
        check(NoticeFlow.pick(c, s, "0.1.24", "2026-12-10") == 3, "open: every launcher entry, even after a previous display");
        c.frequency = "once";
        c.id = "a";
        check(NoticeFlow.pick(c, s, "0.1.24", "2026-12-10") == 3, "once: the first time");
        s.id = "a";
        check(NoticeFlow.pick(c, s, "0.1.24", "2026-12-10") == 0, "once: its id seen");
        c.id = "b";
        check(NoticeFlow.pick(c, s, "0.1.24", "2026-12-10") == 3, "once: a new id shows again");
        c.frequency = "daily";
        c.dailyTimes = 2;
        s = new NoticeFlow.Seen();
        s.id = "b";
        s.day = "2026-12-10";
        s.count = 2;
        check(NoticeFlow.pick(c, s, "0.1.24", "2026-12-10") == 0, "daily: two today");
        check(NoticeFlow.pick(c, s, "0.1.24", "2026-12-11") == 3, "daily: a new day starts again");
        s.count = 1;
        check(NoticeFlow.pick(c, s, "0.1.24", "2026-12-10") == 3, "daily: one of two today");
        NoticeFlow.Seen m = NoticeFlow.mark(s, c, "2026-12-10");
        check(m.count == 2 && "2026-12-10".equals(m.day) && "b".equals(m.id), "mark counts today");
        check(NoticeFlow.mark(s, c, "2026-12-11").count == 1, "mark on a new day starts at one");
        // the priority: maintenance, then the update, then the announcement
        c.frequency = "open";
        c.updateEnabled = true;
        c.updateVersion = "0.1.25";
        check(NoticeFlow.pick(c, s, "0.1.24", "2026-12-10") == 2, "update: the server is newer");
        check(NoticeFlow.pick(c, s, "0.1.25", "2026-12-10") == 3, "update: current keeps the announcement");
        c.updateVersion = "0.1.23";
        check(NoticeFlow.pick(c, s, "0.1.24", "2026-12-10") == 3, "update: an older server version is ignored");
        c.maintEnabled = true;
        check(NoticeFlow.pick(c, s, "0.1.24", "2026-12-10") == 1, "maintenance wins over everything");
        c.enabled = false;
        check(NoticeFlow.pick(c, s, "0.1.24", "2026-12-10") == 0, "the master switch gates all three");
        // min_version: only a client below it
        c = new NoticeFlow.Cfg();
        c.enabled = true;
        c.minVersion = "0.1.24";
        check(NoticeFlow.pick(c, s, "0.1.23", "2026-12-10") == 3, "min_version: below shows");
        check(NoticeFlow.pick(c, s, "0.1.24", "2026-12-10") == 0, "min_version: at it does not");
        check(NoticeFlow.pick(c, s, "0.1.25", "2026-12-10") == 0, "min_version: above does not");
        // a config from a server that sends no frequency at all reads as every open
        c = new NoticeFlow.Cfg();
        c.enabled = true;
        c.frequency = null;
        check(NoticeFlow.announce(c, s, "0.1.24", "2026-12-10"), "a null frequency is every open");
    }
}
