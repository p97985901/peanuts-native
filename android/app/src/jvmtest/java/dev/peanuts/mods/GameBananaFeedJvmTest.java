package dev.peanuts.mods;

/** Offline regression checks for GameBanana's listing/search routes and query encoding. */
public final class GameBananaFeedJvmTest {
    private GameBananaFeedJvmTest() {}

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static String repeated(char c, int count) {
        StringBuilder result = new StringBuilder(count);
        for (int i = 0; i < count; i++) result.append(c);
        return result.toString();
    }

    public static void main(String[] args) {
        String latest = GameBananaFeedUrl.path(7617, "", 0);
        check(latest.equals("Mod/Index?_aFilters%5BGeneric_Game%5D=7617&_nPage=1&_nPerpage=30&_sSort=Generic_Newest"),
                "latest list uses the supported game filter and sort: " + latest);

        String secondPage = GameBananaFeedUrl.path(7617, "  ", 1);
        check(secondPage.equals("Mod/Index?_aFilters%5BGeneric_Game%5D=7617&_nPage=2&_nPerpage=30&_sSort=Generic_Newest"),
                "blank input stays on the listing route and pages are one-based: " + secondPage);

        String search = GameBananaFeedUrl.path(7617, "Sword & Shield", 2);
        check(search.equals("Game/7617/Subfeed?_nPage=3&_nPerpage=30&_sName=Sword%20%26%20Shield&_csvModelInclusions=Mod"),
                "search uses the game's Mod subfeed and safely encodes reserved characters: " + search);

        String unicode = GameBananaFeedUrl.path(7617, "\u585e\u5c14\u8fbe \u4e4b\u6cea", 0);
        check(unicode.equals("Game/7617/Subfeed?_nPage=1&_nPerpage=30&_sName=%E5%A1%9E%E5%B0%94%E8%BE%BE%20%E4%B9%8B%E6%B3%AA&_csvModelInclusions=Mod"),
                "Chinese searches are UTF-8 percent-encoded: " + unicode);

        String longQuery = GameBananaFeedUrl.path(7617, repeated('x', 101), 0);
        check(longQuery.endsWith("&_sName=" + repeated('x', 100) + "&_csvModelInclusions=Mod"),
                "search terms are bounded to 100 characters");

        System.out.println("ok");
    }
}
