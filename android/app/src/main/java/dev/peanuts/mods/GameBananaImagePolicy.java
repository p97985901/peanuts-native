package dev.peanuts.mods;

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.Locale;

/** HTTPS-only URL checks for preview images returned by GameBanana. */
public final class GameBananaImagePolicy {
    private GameBananaImagePolicy() {}

    public static boolean allows(String address) {
        if (address == null || address.length() > 4096) return false;
        try { return allows(new URL(address)); }
        catch (MalformedURLException e) { return false; }
    }

    static boolean allows(URL url) {
        if (url == null || !"https".equalsIgnoreCase(url.getProtocol())
                || url.getUserInfo() != null || (url.getPort() != -1 && url.getPort() != 443)) return false;
        String host = url.getHost() == null ? "" : url.getHost().toLowerCase(Locale.ROOT);
        return host.equals("gamebanana.com") || host.endsWith(".gamebanana.com");
    }

    static URL redirect(URL from, String location) throws IOException {
        if (from == null || location == null || location.trim().isEmpty()) throw new IOException("GameBanana image redirect is invalid");
        final URL next;
        try { next = new URL(from, location.trim()); }
        catch (MalformedURLException e) { throw new IOException("GameBanana image redirect is invalid", e); }
        if (!allows(next)) throw new IOException("GameBanana image redirect host is not allowed");
        return next;
    }
}
