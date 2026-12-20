// PEANUTS: a test of the fork's own classes (Peanuts Local: the lines under Play together on Home's game card)
package dev.peanuts.ui;

/** PlayTogetherCard on the JVM (no argument; prints "ok" or throws) */
public final class PlayTogetherCardJvmTest {
    private static void eq(Object got, Object want, String what) {
        if (got == null ? want != null : !got.equals(want)) throw new AssertionError(what + ": got " + got + ", want " + want);
    }

    public static void main(String[] args) {
        eq(PlayTogetherCard.line(true), "与同一 Wi-Fi 或手机热点下的玩家同乐。已完成双人联机测试。", "tested (board T2)");
        eq(PlayTogetherCard.line(false), "与同一 Wi-Fi 或手机热点下的玩家同乐。尚未完成联机测试。", "not tested");
        eq(PlayTogetherCard.nearby(0, null), null, "no rooms: no line");
        eq(PlayTogetherCard.nearby(1, "Lena"), "附近有 1 个房间：Lena 的房间", "one room, by its host's name (board T2)");
        eq(PlayTogetherCard.nearby(3, "Lena"), "附近有 3 个房间", "several");
        System.out.println("ok");
    }
}
