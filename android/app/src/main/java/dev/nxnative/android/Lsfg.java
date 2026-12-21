package dev.nxnative.android;

import dev.peanuts.ui.UiZh;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;

/**
 * Lossless Scaling frame generation (LSFG): the user's own Lossless.dll and the settings. The DLL is never part of the APK: the launcher looks for it in a few known places on
 * the phone's storage (it has All files access), takes the first it finds, and keeps a copy in the app's private files; the user can also pick it by hand. The host reads
 * the copy (DM_LSFG_DLL) and the settings (DM_LSFG*), and takes changes made while the game runs through Native.frameGenSet.
 */
final class Lsfg {
    private Lsfg() {}

    /** The places looked in, in order; then the app's own folders */
    static final String[] KNOWN = {"/storage/emulated/0/Documents/Emulation/bios/Lossless.dll", "/storage/emulated/0/Switch2/Lossless.dll", "/storage/emulated/0/Download/Lossless.dll"};
    static final int[] MULTS = {2, 3, 4}, TARGETS = {0, 60, 90, 120}, FLOWS = {25, 50, 75, 100};

    static File privateCopy(Context c) { return new File(c.getFilesDir(), "lsfg/Lossless.dll"); }

    static String dllFingerprint(File f) {
        if (f == null || !f.isFile()) return "unavailable";
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] b = new byte[1 << 16]; int n;
            while ((n = in.read(b)) > 0) md.update(b, 0, n);
            StringBuilder s = new StringBuilder();
            for (byte x : md.digest()) { s.append(String.format(java.util.Locale.ROOT, "%02x", x & 0xff)); if (s.length() >= 16) break; }
            return "sha256:" + s;
        } catch (IOException | NoSuchAlgorithmException e) { return "unavailable"; }
    }

    private static SharedPreferences prefs(Context c) { return Prefs.of(c); }
    static boolean on(Context c) { return prefs(c).getBoolean("lsfg", false); }
    /** On or off for one game: its own (the game's page, the in-game panel), else Settings'. Only on / off is per game; the other three are for every game */
    static boolean on(Context c, String titleId) { return titleId == null ? on(c) : prefs(c).getBoolean(Prefs.gameKey("lsfg", titleId), on(c)); }
    static void on(Context c, String titleId, boolean v) {
        boolean before = on(c, titleId);
        prefs(c).edit().putBoolean(titleId == null ? "lsfg" : Prefs.gameKey("lsfg", titleId), v).commit();
        Native.note("[LSFG] switch " + (titleId == null ? "global" : titleId) + ": " + before + " -> " + v);
    }
    static int multiplier(Context c) { return prefs(c).getInt("lsfg_mult", 2); }
    static int target(Context c) { return prefs(c).getInt("lsfg_target", 60); }
    /** Motion estimation resolution, % of the picture: 50 by default (at 1280x720 on an Adreno 740, 3x at the game's own 33 fps where 100 % was not worth one
     *  generated frame). The old Auto (0) was the full size: read as 100 */
    static int flow(Context c) { int v = prefs(c).getInt("lsfg_flow", 50); return v <= 0 ? 100 : v; }

    /** Where the DLL in use came from (for the main screen and the log) */
    static String note = "";

    private static boolean looksLikeDll(File f) {
        return f.isFile() && f.length() >= 1024 && dev.peanuts.LsfgCheck.validate(f) == null;
    }

    static boolean isManualCopy(Context c) { return prefs(c).getBoolean("lsfg_manual", false) && looksLikeDll(privateCopy(c)); }

    private static void copy(InputStream in, File to) throws IOException {
        File dir = to.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
        File tmp = new File(to.getPath() + ".part");
        try (OutputStream out = new FileOutputStream(tmp)) {
            byte[] b = new byte[1 << 16]; int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
        }
        if (!tmp.renameTo(to)) throw new IOException("cannot replace " + to);
    }

    /** The DLL to use: the first known place that has one (copied into private files when the copy differs from it), else an earlier copy. Null = none. */
    static File find(Context c) {
        File copy = privateCopy(c);
        if (prefs(c).getBoolean("lsfg_manual", false)) {
            if (looksLikeDll(copy)) { note = "Using manually imported Lossless.dll"; return copy; }
            note = "The manually imported Lossless.dll failed validation; import it again.";
        }
        File ext = c.getExternalFilesDir(null);
        String[] where = ext != null ? new String[KNOWN.length + 1] : KNOWN;
        if (ext != null) { System.arraycopy(KNOWN, 0, where, 0, KNOWN.length); where[KNOWN.length] = new File(ext, "Lossless.dll").getPath(); }
        for (String p : where) {
            File f = new File(p);
            if (!f.isFile()) continue;
            String invalid = dev.peanuts.LsfgCheck.validate(f);
            if (invalid != null) { note = "Lossless.dll at " + p + " rejected: " + invalid; continue; }
            try {
                if (!copy.isFile() || copy.length() != f.length() || copy.lastModified() != f.lastModified()) {
                    try (InputStream in = new FileInputStream(f)) { copy(in, copy); }
                    copy.setLastModified(f.lastModified());
                }
                note = "Lossless.dll from " + p;
                return copy;
            } catch (IOException | SecurityException e) {
                note = "Lossless.dll at " + p + " could not be copied: " + e.getMessage();
            }
        }
        if (looksLikeDll(copy)) { note = "Lossless.dll: the copy picked earlier"; return copy; }
        if (note.isEmpty() || !note.contains("could not")) note = "Lossless.dll not found (looked in Documents/Emulation/bios, Switch2, Download and the app's files)";
        return null;
    }

    /** The manual pick (the fallback when it is in none of the known places): copied into private files. Null = done, else the error. */
    static String install(Context c, Uri uri) {
        String error;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            error = dev.peanuts.LsfgImport.install(in, privateCopy(c));
        } catch (IOException | SecurityException e) { error = "Unable to open the selected file: " + e.getMessage(); }
        if (error != null) {
            Native.note("[LSFG] import rejected: " + error);
            return error;
        }
        prefs(c).edit().putBoolean("lsfg_manual", true).commit();
        Native.note("[LSFG] import validated and installed: " + privateCopy(c).getName() + " (25 performance SPIR-V resources; " + dllFingerprint(privateCopy(c)) + ")");
        note = "Lossless.dll: manually imported and validated";
        return null;
    }

    /** The host's switches for a run (env.txt lines come after these and win) */
    static void migrateTotk(Context c) {
        final String id = "0100F2C0115B6000", marker = "totk_perf_migration";
        SharedPreferences sp = prefs(c);
        if (!TotkPerfMigration.shouldMigrate(sp.getInt(marker, 0))) return;
        SharedPreferences.Editor e = sp.edit();
        String cap = Prefs.gameKey("fps_cap", id);
        if (sp.contains(cap)) {
            int before = sp.getInt(cap, 0), after = TotkPerfMigration.cap(before);
            if (before != after) e.putInt(cap, after);
            Native.note("[migration v2] " + cap + ": " + before + " -> " + after);
        } else Native.note("[migration v2] " + cap + ": <unset/profile> -> <unset/profile; profile max 60>");
        String target = "lsfg_target";
        if (sp.contains(target)) {
            int before = sp.getInt(target, 0), after = TotkPerfMigration.target(before);
            if (before != after) e.putInt(target, after);
            Native.note("[migration v2] " + target + ": " + before + " -> " + after);
        } else Native.note("[migration v2] " + target + ": <unset/default 60> -> <unset/default 60>");
        String window = Prefs.gameKey("window", id);
        String beforeWindow = sp.getString(window, "<unset>"), afterWindow = "1280x720";
        if (!afterWindow.equals(beforeWindow)) e.putString(window, afterWindow);
        Native.note("[migration v2] " + window + ": " + beforeWindow + " -> " + afterWindow);
        String stretch = Prefs.gameKey("stretch", id);
        boolean beforeStretch = sp.getBoolean(stretch, false);
        if (beforeStretch) e.putBoolean(stretch, false);
        Native.note("[migration v2] " + stretch + ": " + (sp.contains(stretch) ? String.valueOf(beforeStretch) : "<default false>") + " -> false");
        String ndsr = Prefs.gameKey("ndsr_choice2", id);
        int beforeNdsr = sp.getInt(ndsr, -1);
        if (!sp.contains(ndsr) || beforeNdsr != 3) e.putInt(ndsr, 3);
        Native.note("[migration v2] " + ndsr + ": " + (sp.contains(ndsr) ? String.valueOf(beforeNdsr) : "<default>") + " -> 3 (Native; DM_VK_NDSR=0, PRESENT_SGSR=0)");
        String lsfg = Prefs.gameKey("lsfg", id);
        boolean beforeLsfg = sp.getBoolean(lsfg, on(c, id));
        if (!sp.contains(lsfg) || beforeLsfg) e.putBoolean(lsfg, false);
        Native.note("[migration v2] " + lsfg + ": " + (sp.contains(lsfg) ? String.valueOf(beforeLsfg) : "<inherited " + on(c, null) + ">") + " -> false");
        Native.note("[migration v2] DM_PRESENT_HZ: <profile/default> -> 60; DM_VSYNC_HZ: <profile/default> -> 60; DM_PRESENT_INTERVAL: <profile/default> -> game");
        e.putInt(marker, 2).commit();
        Native.note("[performance] TOTK one-time migration v2 applied; present/vsync forced to 60 Hz for this profile");
    }

    static void env(Context c, String titleId, List<String> env) {
        migrateTotk(c);
        File dll = find(c);
        if (dll != null) {
            env.add("DM_LSFG_DLL=" + dll.getPath());
            env.add("DM_LSFG_DLL_VERSION=sha256-" + dllFingerprint(dll).replace("sha256:", ""));
        }
        env.add("DM_LSFG=" + (on(c, titleId) ? 1 : 0));
        env.add("DM_LSFG_MULT=" + multiplier(c));
        env.add("DM_LSFG_TARGET=" + target(c));
        env.add("DM_LSFG_FLOW=" + flow(c));
    }

    private static RadioGroup choice(Context c, int[] values, int current, String[] labels, java.util.function.IntConsumer pick) {
        RadioGroup g = new RadioGroup(c);
        g.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < values.length; i++) {
            RadioButton b = new RadioButton(c);
            b.setText(labels[i]);
            b.setId(1000 + i);
            g.addView(b);
            if (values[i] == current) b.setChecked(true);
        }
        g.setOnCheckedChangeListener((gr, id) -> pick.accept(values[id - 1000]));
        return g;
    }

    /** The settings rows (main screen dialog and the in-game panel); apply runs after each change (in game: Native.frameGenSet). titleId: the game whose own on / off the
     *  switch keeps (the in-game panel), null for Settings'. Returns the status line (null without LSFG in this build) */
    static TextView rows(Context c, LinearLayout box, String status, String titleId, Runnable apply) {
        TextView head = new TextView(c);
        head.setText(dev.peanuts.ui.UiZh.text("Frame generation (Lossless Scaling, your own Lossless.dll)"));
        head.setPadding(0, 24, 0, 0);
        box.addView(head);
        if (!BuildConfig.NX_LSFG) { TextView t = new TextView(c); t.setText(UiZh.text(dev.peanuts.smooth.DevView.panel(c, "Not in this build (built with -PnxLsfg=false).")));   /* PEANUTS: Developer view off: player words */ box.addView(t); return null; }
        // The options only where they apply: everything below the switch only with frame generation on; the frames per game frame only with a fixed rate (with a
        // target the multiplier follows the target)
        LinearLayout opts = new LinearLayout(c), fixed = new LinearLayout(c);
        opts.setOrientation(LinearLayout.VERTICAL); fixed.setOrientation(LinearLayout.VERTICAL);
        Runnable vis = () -> { opts.setVisibility(on(c, titleId) ? View.VISIBLE : View.GONE); fixed.setVisibility(target(c) == 0 ? View.VISIBLE : View.GONE); };
        CheckBox on = new CheckBox(c);
        on.setText(dev.peanuts.ui.UiZh.text("Frame generation (LSFG)"));
        on.setChecked(on(c, titleId));
        on.setOnCheckedChangeListener((b, v) -> { on(c, titleId, v); vis.run(); apply.run(); });
        box.addView(on);
        if (titleId != null) { TextView own = new TextView(c); own.setText(dev.peanuts.ui.UiZh.text("On or off is kept for this game. The other choices count for every game.")); own.setTextSize(12); box.addView(own); }
        TextView st = new TextView(c);
        st.setText(status);
        st.setTextSize(12);
        box.addView(st);
        TextView l2 = new TextView(c); l2.setText(dev.peanuts.ui.UiZh.text("Target frame rate")); opts.addView(l2);
        opts.addView(choice(c, TARGETS, target(c), new String[]{"Fixed", "60", "90", "120"}, v -> { prefs(c).edit().putInt("lsfg_target", v).commit(); vis.run(); apply.run(); }));
        TextView l1 = new TextView(c); l1.setText(dev.peanuts.ui.UiZh.text("Frames per game frame")); fixed.addView(l1);
        fixed.addView(choice(c, MULTS, multiplier(c), new String[]{"2x", "3x", "4x"}, v -> { prefs(c).edit().putInt("lsfg_mult", v).commit(); apply.run(); }));
        opts.addView(fixed);
        TextView l3 = new TextView(c); l3.setText(dev.peanuts.ui.UiZh.text("Motion estimation resolution (lower is faster)")); opts.addView(l3);
        opts.addView(choice(c, FLOWS, flow(c), new String[]{"25%", "50%", "75%", "100%"}, v -> { prefs(c).edit().putInt("lsfg_flow", v).commit(); apply.run(); }));
        TextView mode = new TextView(c);   // Eden ports only the performance shader set (lossless_dll.h PerformanceShader); the quality set would need its own chain
        mode.setText(UiZh.text(dev.peanuts.smooth.DevView.panel(c, "Mode: performance (the only shader set Eden's LSFG uses)")));   // PEANUTS: Developer view off: player words
        mode.setTextSize(12);
        opts.addView(mode);
        box.addView(opts);
        vis.run();
        return st;
    }

    static void push(Context c, String titleId) {
        boolean enabled = on(c, titleId);
        File dll = find(c);
        Native.note("[LSFG] apply " + (titleId == null ? "global" : titleId) + ": enabled=" + enabled + "; multiplier=" + multiplier(c) + "; target=" + target(c) + " fps; DLL=" + (dll == null ? "missing" : dll.getName() + " " + dllFingerprint(dll)));
        dev.peanuts.display.RunningDisplayMode.beforeFrameGeneration(c, enabled);   // PEANUTS: release the window request before enabling FG
        Native.frameGenSet(enabled, multiplier(c), target(c), flow(c));
    }
}
