package dev.peanuts.mods;

import java.time.Instant;
import java.time.ZoneId;

/** Deterministic checks for the visible install date, relative age, future values, and missing legacy metadata. */
public final class ModAddedTimeJvmTest {
    private ModAddedTimeJvmTest() {}

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        ZoneId utc = ZoneId.of("UTC");
        long today = Instant.parse("2026-12-02T12:00:00Z").toEpochMilli();
        long yesterday = Instant.parse("2026-12-01T12:00:00Z").toEpochMilli();
        long monthAgo = Instant.parse("2026-11-02T12:00:00Z").toEpochMilli();
        long tomorrow = Instant.parse("2026-12-03T12:00:00Z").toEpochMilli();

        check(ModAddedTime.label(0, today, utc).equals("历史时间未记录"), "missing legacy timestamps stay unknown");
        check(ModAddedTime.label(today, today, utc).equals("添加于 2026-12-02（今天）"), "today includes absolute date and relative age");
        check(ModAddedTime.label(yesterday, today, utc).equals("添加于 2026-12-01（昨天）"), "yesterday is localized");
        check(ModAddedTime.label(monthAgo, today, utc).equals("添加于 2026-11-02（1 个月前）"), "month age is relative");
        check(ModAddedTime.label(tomorrow, today, utc).contains("（明天）"), "future clock values are not described as past");
        System.out.println("ok");
    }
}
