package dev.peanuts.mods;

import java.io.IOException;
import java.net.URL;

/** URL allow-list and redirect checks for GameBanana preview requests. */
public final class GameBananaImagePolicyJvmTest {
    public static void main(String[] args) throws Exception {
        check(GameBananaImagePolicy.allows("https://images.gamebanana.com/img/ss/mods/example.jpg"), "GameBanana image CDN");
        check(GameBananaImagePolicy.allows("https://cdn.gamebanana.com/image.webp"), "GameBanana subdomain");
        check(GameBananaImagePolicy.allows("https://images.gamebanana.com:443/image.jpg"), "explicit HTTPS port");
        check(!GameBananaImagePolicy.allows("http://images.gamebanana.com/image.jpg"), "HTTP refused");
        check(!GameBananaImagePolicy.allows("https://images.gamebanana.com.evil.example/image.jpg"), "lookalike host refused");
        check(!GameBananaImagePolicy.allows("https://gamebanana.com.evil.example/image.jpg"), "suffix host refused");
        check(!GameBananaImagePolicy.allows("https://images.gamebanana.com:444/image.jpg"), "nonstandard port refused");
        check(!GameBananaImagePolicy.allows("https://user@images.gamebanana.com/image.jpg"), "userinfo refused");
        check(!GameBananaImagePolicy.allows("https://example.com/image.jpg"), "untrusted host refused");

        URL base = new URL("https://images.gamebanana.com/img/ss/mods/first.jpg");
        eq("https://images.gamebanana.com/img/ss/mods/second.jpg",
                GameBananaImagePolicy.redirect(base, "second.jpg").toString(), "same-host relative redirect");
        eq("https://cdn.gamebanana.com/second.jpg",
                GameBananaImagePolicy.redirect(base, "https://cdn.gamebanana.com/second.jpg").toString(), "trusted CDN redirect");
        rejects(base, "https://example.com/image.jpg", "untrusted redirect refused");
        rejects(base, "http://images.gamebanana.com/image.jpg", "insecure redirect refused");
        System.out.print("ok");
    }

    private static void rejects(URL base, String location, String name) throws Exception {
        try { GameBananaImagePolicy.redirect(base, location); }
        catch (IOException expected) { return; }
        throw new AssertionError(name);
    }

    private static void check(boolean value, String name) {
        if (!value) throw new AssertionError(name);
    }

    private static void eq(String want, String got, String name) {
        if (!want.equals(got)) throw new AssertionError(name + ": " + got);
    }
}
