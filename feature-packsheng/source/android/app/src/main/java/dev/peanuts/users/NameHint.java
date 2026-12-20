package dev.peanuts.users;

/**
 * What the name field of Rename and Add a user says (Peanuts Local, DESIGN 5, the canvas' P9): a user's name is the nickname games show, also to the others
 * when playing together, and a Switch game is made for 10 characters (name tags), while a name may have up to 32 bytes (Users.NAME_MAX). A counter under the
 * field ("5 of 10") and two sentences; a longer name is kept, nothing is refused. Plain Java: NameHintJvmTest.
 */
public final class NameHint {
    private NameHint() {}

    public static final int GAME_CHARS = 10;
    public static final String SEEN = "游戏内会显示此名称，联机游玩时其他玩家也能看到。";
    public static final String LONG = "Switch 游戏最多显示 10 个字符。更长的名称仍会保存，但游戏中可能会截断显示。";

    /** The characters of a name as the player sees them (code points), after trimming as Users.clean does */
    public static int chars(String name) {
        String s = name == null ? "" : name.trim();
        return s.codePointCount(0, s.length());
    }

    /** The counter under the field: "5 of 10" ("12 of 10" for a longer one) */
    public static String count(String name) { return chars(name) + " / " + GAME_CHARS; }

    /** Whether a game may cut the name: the counter shows it in the warning colour */
    public static boolean over(String name) { return chars(name) > GAME_CHARS; }
}
