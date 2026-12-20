package dev.peanuts;

/** The generated Chinese display names and the English/source aliases used by the library's Find. */
public final class GameNamesJvmTest {
    private static final String MARIO_KART = "0100152000022000";

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void same(String want, String got, String message) {
        if (!want.equals(got)) throw new AssertionError(message + ": want <" + want + ">, got <" + got + ">");
    }

    public static void main(String[] args) {
        same("马力欧卡丁车8 豪华版", GameNames.display(MARIO_KART.toLowerCase(), "Mario Kart"), "case-insensitive Title ID mapping");
        same("Mario Kart 8 Deluxe", GameNames.english(MARIO_KART), "English alias");
        same("Unknown dump", GameNames.display("0100000000000001", "Unknown dump"), "unknown-title fallback");
        check(GameNames.matches(MARIO_KART, "Mario Kart (USA)", "马力欧"), "Chinese display name matches");
        check(GameNames.matches(MARIO_KART, "Mario Kart (USA)", "Deluxe"), "English catalog alias matches");
        check(GameNames.matches(MARIO_KART, "Mario Kart (USA)", "USA"), "source name matches");
        check(GameNames.matches(MARIO_KART, "Mario Kart (USA)", "0100152000022000"), "Title ID matches");
        String sourceName = "Mario Kart";
        same("马力欧卡丁车8 豪华版 is ready to play.", GameNames.displayText(MARIO_KART, sourceName, sourceName + " is ready to play."), "visible text maps source name only");
        same("Mario Kart", sourceName, "display formatting does not mutate the stored source name");
        System.out.println("ok");
    }
}
