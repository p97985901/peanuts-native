package dev.peanuts.mods;

import java.time.Instant;
import java.time.ZoneId;

/** Deterministic checks for the install-time label shown by ModsSection. */
public final class ModAddedTimeJvmTest {
    private static void eq(String expected, String actual) {
        if (!expected.equals(actual)) throw new AssertionError("expected <" + expected + ">, got <" + actual + ">");
    }

    public static void main(String[] args) {
        ZoneId zone = ZoneId.of("America/Los_Angeles");
        long now = Instant.parse("2024-03-10T20:00:00Z").toEpochMilli();
        eq("添加于 2024-03-10（今天）", ModAddedTime.label(Instant.parse("2024-03-10T18:30:00Z").toEpochMilli(), now, zone));
        eq("添加于 2024-03-09（昨天）", ModAddedTime.label(Instant.parse("2024-03-09T20:00:00Z").toEpochMilli(), now, zone));
        eq("添加于 2024-01-01（2 个月前）", ModAddedTime.label(Instant.parse("2024-01-01T20:00:00Z").toEpochMilli(), now, zone));
        eq("添加于 2024-03-11（明天）", ModAddedTime.label(Instant.parse("2024-03-11T20:00:00Z").toEpochMilli(), now, zone));
        eq("历史时间未记录", ModAddedTime.label(0, now, zone));
        eq("历史时间未记录", ModAddedTime.label(Long.MAX_VALUE, now, zone));
        System.out.println("ok");
    }
}
