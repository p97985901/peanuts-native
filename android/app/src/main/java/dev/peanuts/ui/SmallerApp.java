package dev.peanuts.ui;

import android.app.Activity;
import java.io.File;
import java.util.List;
import java.util.Map;

/** Build kits are assets in every APK; migration downloads and prompts are no longer used. */
final class SmallerApp {
    private SmallerApp() {}
    static boolean asking() { return false; }
    static void offer(Activity activity, List<String> titleIds, Map<String, File> packs) { /* no download prompt */ }
}
