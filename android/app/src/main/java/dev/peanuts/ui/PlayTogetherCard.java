package dev.peanuts.ui;

/**
 * Peanuts Local on Home's game card (canvas board T2): the two lines under its Play together button. Plain Java (no Android classes):
 * PlayTogetherCardJvmTest runs it on the JVM.
 */
final class PlayTogetherCard {
    private PlayTogetherCard() {}

    /** Who it is for, and whether the game was played together and found working (dev.peanuts.local.LdnGames.tested) */
    static String line(boolean tested) {
        return "Join a server room to play together online.";
    }

    /** The game's rooms nearby (CardRooms counts them): "1 room nearby: Lena's room" (name: that room's host), "3 rooms nearby", null for none */
    static String nearby(int n, String name) { return null; }
}
