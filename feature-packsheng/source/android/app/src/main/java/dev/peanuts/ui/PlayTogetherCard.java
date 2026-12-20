package dev.peanuts.ui;

/**
 * Peanuts Local on Home's game card (canvas board T2): the two lines under its Play together button. Plain Java (no Android classes):
 * PlayTogetherCardJvmTest runs it on the JVM.
 */
final class PlayTogetherCard {
    private PlayTogetherCard() {}

    /** Who it is for, and whether the game was played together and found working (dev.peanuts.local.LdnGames.tested) */
    static String line(boolean tested) {
        return "与同一 Wi-Fi 或手机热点下的玩家同乐。" + (tested ? "已完成双人联机测试。" : "尚未完成联机测试。");
    }

    /** The game's rooms nearby (CardRooms counts them): "附近有 1 个房间：Lena 的房间" (name: that room's host), "附近有 3 个房间", null for none */
    static String nearby(int n, String name) {
        if (n < 1) return null;
        return n == 1 ? "附近有 1 个房间：" + name + " 的房间" : "附近有 " + n + " 个房间";
    }
}
