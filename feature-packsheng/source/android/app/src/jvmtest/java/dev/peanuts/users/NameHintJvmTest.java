// PEANUTS: a test of the fork's own classes (Peanuts Local: what the name field says, DESIGN 5 and the canvas' P9)
package dev.peanuts.users;

/** NameHint on the JVM (no argument; prints "ok" or throws) */
public final class NameHintJvmTest {
    private static void eq(Object got, Object want, String what) {
        if (got == null ? want != null : !got.equals(want)) throw new AssertionError(what + ": got " + got + ", want " + want);
    }

    public static void main(String[] args) {
        eq(NameHint.SEEN, "游戏内会显示此名称，联机游玩时其他玩家也能看到。", "P9's first sentence");
        eq(NameHint.LONG, "Switch 游戏最多显示 10 个字符。更长的名称仍会保存，但游戏中可能会截断显示。", "P9's second sentence");
        eq(NameHint.count("Lena"), "4 / 10", "short");
        eq(NameHint.count("Player"), "6 / 10", "the first user's name");
        eq(NameHint.count(""), "0 / 10", "empty");
        eq(NameHint.count(null), "0 / 10", "none");
        eq(NameHint.count("Alexandria"), "10 / 10", "10 characters");
        eq(NameHint.over("Alexandria"), false, "10 is not over");
        eq(NameHint.count("Alexandrian"), "11 / 10", "11 characters");
        eq(NameHint.over("Alexandrian"), true, "11 is over");
        eq(NameHint.count("  Alexandria  "), "10 / 10", "trimmed as Users.clean does");
        eq(NameHint.count("Jürgen Müll"), "11 / 10", "11 characters, 13 bytes");
        eq(NameHint.count("🍜🍜🍜🍜🍜🍜🍜🍜🍜🍜"), "10 / 10",
                "10 characters outside the BMP (20 UTF-16 units)");
        System.out.println("ok");
    }
}
