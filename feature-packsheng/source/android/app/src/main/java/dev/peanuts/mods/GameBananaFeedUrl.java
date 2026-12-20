package dev.peanuts.mods;

import java.nio.charset.StandardCharsets;

/** Builds GameBanana v11 listing URLs using the endpoint and query shape the site supports. */
final class GameBananaFeedUrl {
    private static final String HEX = "0123456789ABCDEF";

    private GameBananaFeedUrl() {}

    /** page is zero-based in the app; GameBanana's API uses one-based pages. */
    static String path(int gameId, String query, int page) {
        String q = query == null ? "" : query.trim();
        if (q.length() > 100) {
            int end = 100;
            if (Character.isHighSurrogate(q.charAt(end - 1))) end--;
            q = q.substring(0, end);
        }
        int apiPage = page + 1;
        if (q.isEmpty()) {
            return "Mod/Index?_aFilters%5BGeneric_Game%5D=" + gameId
                    + "&_nPage=" + apiPage
                    + "&_nPerpage=30&_sSort=Generic_Newest";
        }
        return "Game/" + gameId + "/Subfeed?_nPage=" + apiPage
                + "&_nPerpage=30&_sName=" + encode(q)
                + "&_csvModelInclusions=Mod";
    }

    /** RFC 3986 query-value encoding: spaces and reserved characters cannot become API parameters. */
    private static String encode(String value) {
        StringBuilder out = new StringBuilder(value.length() * 3);
        for (byte raw : value.getBytes(StandardCharsets.UTF_8)) {
            int b = raw & 0xff;
            if ((b >= 'a' && b <= 'z') || (b >= 'A' && b <= 'Z') || (b >= '0' && b <= '9')
                    || b == '-' || b == '.' || b == '_' || b == '~') {
                out.append((char) b);
            } else {
                out.append('%').append(HEX.charAt(b >>> 4)).append(HEX.charAt(b & 0x0f));
            }
        }
        return out.toString();
    }
}
