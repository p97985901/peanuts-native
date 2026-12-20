package dev.peanuts.mods;

/** Small, platform-independent decisions for choosing a GameBanana search query. */
public final class GameBananaSearchQuery {
    private GameBananaSearchQuery() {}

    /** Whether a query includes Han characters and should first try the Chinese-to-English on-device search path. */
    public static boolean needsEnglishTranslation(String query) {
        if (query == null || query.isEmpty()) return false;
        for (int offset = 0; offset < query.length();) {
            int codePoint = query.codePointAt(offset);
            if (Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN) return true;
            offset += Character.charCount(codePoint);
        }
        return false;
    }

    /** A usable translated query wins; otherwise retain the user's exact trimmed term for the original-language fallback. */
    public static String translatedOrOriginal(String original, String translated, boolean available) {
        String source = original == null ? "" : original.trim();
        String target = translated == null ? "" : translated.trim();
        return available && target.codePointCount(0, target.length()) >= 2 && !target.equals(source) ? target : source;
    }
}
