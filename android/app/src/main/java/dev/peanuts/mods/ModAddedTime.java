package dev.peanuts.mods;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/** Formats trustworthy local install timestamps; zero or malformed values stay explicitly unknown. */
public final class ModAddedTime {
    private ModAddedTime() {}

    public static String label(long addedAtMillis) {
        return label(addedAtMillis, System.currentTimeMillis(), ZoneId.systemDefault());
    }

    /** Deterministic overload for tests and callers that need a specific local day. */
    public static String label(long addedAtMillis, long nowMillis, ZoneId zone) {
        if (addedAtMillis <= 0) return "历史时间未记录";
        try {
            long ahead = Math.subtractExact(addedAtMillis, nowMillis);
            if (ahead > 366L * 24 * 60 * 60 * 1000) return "历史时间未记录";
            ZoneId localZone = zone == null ? ZoneId.systemDefault() : zone;
            LocalDate added = Instant.ofEpochMilli(addedAtMillis).atZone(localZone).toLocalDate();
            LocalDate today = Instant.ofEpochMilli(nowMillis).atZone(localZone).toLocalDate();
            long days = ChronoUnit.DAYS.between(added, today);
            String relative;
            if (days == 0) relative = "今天";
            else if (days == 1) relative = "昨天";
            else if (days > 1) {
                Period age = Period.between(added, today);
                if (age.getYears() > 0) relative = age.getYears() + " 年前";
                else if (age.getMonths() > 0) relative = age.getMonths() + " 个月前";
                else relative = days + " 天前";
            } else {
                long futureDays = -days;
                relative = futureDays == 1 ? "明天" : "未来 " + futureDays + " 天";
            }
            return "添加于 " + added + "（" + relative + "）";
        } catch (DateTimeException | ArithmeticException error) {
            return "历史时间未记录";
        }
    }
}
