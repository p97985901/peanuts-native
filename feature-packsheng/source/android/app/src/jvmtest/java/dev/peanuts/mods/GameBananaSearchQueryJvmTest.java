package dev.peanuts.mods;

/** Offline regression checks for Chinese-to-English GameBanana query selection and fallback. */
public final class GameBananaSearchQueryJvmTest {
    private GameBananaSearchQueryJvmTest() {}

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        check(GameBananaSearchQuery.needsEnglishTranslation("塞尔达 之泪"), "Han search terms use the translation path");
        check(GameBananaSearchQuery.needsEnglishTranslation("伙伴 2"), "mixed Han and Latin terms use the translation path");
        check(!GameBananaSearchQuery.needsEnglishTranslation("companion"), "English terms search as entered");
        check(!GameBananaSearchQuery.needsEnglishTranslation(""), "blank listing does not trigger translation");
        check(GameBananaSearchQuery.translatedOrOriginal("伴侣", "  companion  ", true).equals("companion"),
                "a successful translation is trimmed and used as the actual query");
        check(GameBananaSearchQuery.translatedOrOriginal("伴侣", "", false).equals("伴侣"),
                "a failed translation falls back to the original query");
        check(GameBananaSearchQuery.translatedOrOriginal("伴侣", "伴侣", true).equals("伴侣"),
                "an unchanged translation falls back to the original query");
        check(GameBananaSearchQuery.translatedOrOriginal("伴侣", "X", true).equals("伴侣"),
                "a translated query shorter than GameBanana's minimum falls back to the original");
        System.out.println("ok");
    }
}
