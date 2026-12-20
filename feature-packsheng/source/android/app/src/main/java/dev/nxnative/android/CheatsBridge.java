package dev.nxnative.android;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import dev.peanuts.mods.CheatFile;
import dev.peanuts.mods.CheatImport;
import dev.peanuts.mods.CheatPick;
import dev.peanuts.mods.CheatSources;

/**
 * PEANUTS: Game settings' Cheat files for every game, on the game's cheat sources (dev.peanuts.mods.CheatSources) instead of upstream's imported/ folder. A
 * Peanuts Native file in upstream's launcher package, as ModCheats.java: Prefs, Pack, Profile, Ui and PadFocus are package-private. CheatsUi.rows asks
 * {@link #filesRow} for the row (PEANUTS hook); the sheet, its pickers and their results are here (LibrarySettings.result asks {@link #result} first).
 * <ul>
 * <li>Import cheat file… takes a .txt or a .zip, Import cheat folder… a folder, each in the Atmosphère, Eden / Yuzu or Ryujinx layout or as a bare build file
 *     (dev.peanuts.mods.CheatImport): the files of the game's build become a source, the other versions' files are kept with it; another game's, a file that
 *     names no build, or another version alone are refused with upstream's words.</li>
 * <li>A source's line: on or off as a whole, or removed. Export cheats… writes the sources in upstream's export format; Import cheats… reads one as before (into
 *     imported/, which a start or this sheet makes sources: CheatSources.migrate).</li>
 * </ul>
 */
public final class CheatsBridge {
    private CheatsBridge() {}

    /** Request codes: a cheat file (.txt, .zip), a cheat folder, an export, an export to import (60 to 73: LibrarySettings and its neighbours; 80 to 82: CheatsUi's) */
    public static final int REQ_FILE = 83, REQ_FOLDER = 84, REQ_EXPORT = 85, REQ_IMPORT_ZIP = 86;
    private static Game pendingFor;
    private static Runnable pendingAgain;

    /** The game's cheats folder: the merged file a start writes (DM_CHEATS) and sources/ with the player's imports */
    public static File folder(Context c, String titleId) { return CheatsUi.folder(c, titleId); }

    /** The game's main builds, first 16 hex digits upper case: its pack's build rows, else its profile's builds (a game not prepared yet); empty when neither knows */
    public static Set<String> builds(String titleId, String packDir) {
        if (packDir != null && !packDir.isEmpty()) {
            try { Set<String> b = Cheats.builds16(String.join(" ", Pack.read(new File(packDir)).builds)); if (!b.isEmpty()) return b; } catch (IOException | RuntimeException ignored) { }
        }
        Profile p = Profile.of(titleId);
        return Cheats.builds16(p == null ? "" : p.builds);
    }

    /** The version game.tsv names for a main build ("2.0.2"), null when it names none */
    public static String version(String titleId, String build16) {
        Profile p = Profile.of(titleId);
        if (p == null || build16 == null) return null;
        try {
            for (Map.Entry<Long, Map<String, String>> e : p.buildMap().entrySet()) {
                String main = e.getValue().get("main");
                if (main != null && main.length() >= 16 && main.substring(0, 16).equalsIgnoreCase(build16)) return p.display(e.getKey());
            }
        } catch (RuntimeException ignored) { }
        return null;
    }

    /** The cheats that come with the app for this build (the profile's file in the pack), null when the pack has none */
    public static String appText(String packDir, String build) {
        File f = packDir == null || packDir.isEmpty() ? null : Cheats.packFile(new File(packDir), build);
        if (f == null) return null;
        try { return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); } catch (IOException e) { return null; }
    }

    /** Upstream's imported/ files made sources (once; CheatSources.migrate), quietly: a failure leaves them where they are, and a start reads them there */
    static void migrate(File folder) {
        try { CheatSources.migrate(folder, System.currentTimeMillis()); } catch (IOException | RuntimeException e) { android.util.Log.w("peanuts", "cheats: imported files not moved: " + e); }
    }

    private static String first(Set<String> s) { return s.isEmpty() ? null : s.iterator().next(); }

    // ---- For the Mods & Cheats page (dev.peanuts.mods.CheatsPage, Part D) ----

    /** The size of main's code in the pack (main.fixups.tsv "# TEXT_END"), which tells a code cheat from a data cheat; -1 when the pack has none */
    public static long textEnd(String packDir) {
        if (packDir == null || packDir.isEmpty()) return -1;
        File f = new File(packDir, "main.fixups.tsv");
        if (!f.isFile()) return -1;
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(f), StandardCharsets.UTF_8))) {
            for (String l; (l = r.readLine()) != null && l.startsWith("#"); ) {
                String[] w = l.substring(1).trim().split("\\s+");
                if (w.length >= 2 && w[0].equals("TEXT_END")) return Long.parseLong(w[1].replaceFirst("^0[xX]", ""), 16);
            }
        } catch (IOException | NumberFormatException ignored) { }
        return -1;
    }

    /**
     * The merge a start would make now (ModCheats.install): the app's cheats, the player's sources and the enabled mods' cheat files of this build, with every
     * cheat's key; textEnd gives the kinds (CheatFile.parse). The page switches by these keys
     */
    public static CheatSources.Merged merged(Context c, String titleId, String gameDir, String packDir, String build, long textEnd) {
        String app = appText(packDir, build);
        List<ModCheats.ModFile> mods = ModCheats.of(modDirs(gameDir, titleId, packDir), build, null);
        return CheatSources.merge(ModCheats.blocks(app == null ? "" : app, folder(c, titleId), build, mods, textEnd));
    }

    /** The enabled mods' cheats folders, as GameActivity.start finds them (dev.peanuts.mods.ModRuntime.cheatsDirs beside the game) */
    static List<File> modDirs(String gameDir, String titleId, String packDir) {
        if (gameDir == null || gameDir.isEmpty()) return java.util.Collections.emptyList();
        File game = new File(gameDir);
        try {
            return dev.peanuts.mods.ModRuntime.cheatsDirs(dev.peanuts.build.NspDirect.gameHome(game), titleId, packDir == null || packDir.isEmpty() ? null : new File(packDir));   // PEANUTS: the mods' home (beside direct/ for a direct NSP/XCI game)
        } catch (RuntimeException e) {
            return java.util.Collections.emptyList();
        }
    }

    /** The player's toggles, by key (the merged file's names) */
    public static Set<String> on(Context c, String titleId) { return Prefs.cheatsOn(c, titleId); }
    public static void on(Context c, String titleId, Set<String> keys) { Prefs.cheatsOn(c, titleId, keys); }
    public static void on(Context c, String titleId, String key, boolean on) { Prefs.cheatOn(c, titleId, key, on); }

    /**
     * Prefs.cheats (PEANUTS hook): whether a start hands the host the game's cheats. Any game may (the profile's cheats rows are no longer asked); it does when a
     * source is on. The first time for a game, its earlier state moves over: the app's own cheats are on when the game's old Cheats switch was (master), and upstream's
     * imported files become sources (CheatSources.migrate)
     */
    public static boolean wanted(Context c, String titleId, boolean master) {
        File folder = folder(c, titleId);
        try {
            Profile p = Profile.of(titleId);
            if (!CheatSources.appKnown(folder) && (master || p != null && p.cheats)) CheatSources.appEnabled(folder, master);   // only a game that has had the switch writes a state
            List<CheatSources.Source> moved = CheatSources.migrate(folder, System.currentTimeMillis());
            if (!moved.isEmpty()) android.util.Log.i("peanuts", "cheats: " + titleId + ": " + moved.size() + " imported file(s) are sources now");
        } catch (IOException | RuntimeException e) {
            android.util.Log.w("peanuts", "cheats: " + titleId + ": the earlier state could not be moved: " + e);
            return master;
        }
        if (Boolean.TRUE.equals(CheatSources.appEnabled(folder))) return true;
        for (CheatSources.Source s : CheatSources.list(folder)) if (s.enabled && !s.files().isEmpty()) return true;
        return false;
    }

    // ---- For the in-game Mods tab (dev.peanuts.mods.ModsTab, Part E), in the game's process ----

    /** Every entry of the host's cheat file: "key\tstate\tflags\treason" a line (Native.cheatStatus, Part B); null when no file is loaded or the host has no such call */
    public static String status() {
        try { return Native.cheatStatus(); } catch (UnsatisfiedLinkError e) { return null; }
    }

    /** The host reads the merged file and its .enabled again (Native.cheatsReload): the entries now loaded, -1 the file could not be read, -2 not in this host */
    public static int reload() {
        try { return Native.cheatsReload(); } catch (UnsatisfiedLinkError e) { return -2; }
    }

    /** A cheat on or off in the running game by its key (Native.cheatSet): 1 done, 0 not a plain cheat (refused, broken), -1 no such key, -2 not in this host */
    public static int set(String key, boolean on) {
        try { return Native.cheatSet(key, on); } catch (UnsatisfiedLinkError e) { return -2; }
    }

    /** The running game stopped and started again (the Mods tab's Restart: a mod's files and code are read at a start) */
    public static void restart(Activity a) { ModsPanel.restart(a); }

    /** The game's old Cheats switch (Game settings › Cheats, Experimental), kept for {@link #wanted}'s first look */
    public static boolean master(Context c, String titleId) { return Prefs.of(c).getBoolean(Prefs.gameKey("cheats", titleId), false); }

    // ---- The row and its sheet ----

    /** CheatsUi.rows (PEANUTS hook): Cheat files, what the game has, opening the sheet. Its tile is the Peanuts folder icon (the sheet imports files and folders) */
    static Ui.Setting filesRow(MainActivity a, Game g, Runnable again) {
        File folder = folder(a, g.titleId);
        migrate(folder);
        int n = CheatSources.list(folder).size();
        Profile p = Profile.of(g.titleId);
        boolean own = p != null && p.cheats;   // a profile with its own cheat file
        String value = own ? (n == 0 ? "仅内置" : "内置 + 已导入 " + n + " 个") : n == 0 ? "尚未导入" : "已导入 " + n + " 个";
        Ui.Setting row = new Ui.Setting(a, "", a.getString(R.string.cheats_files_title), v -> sheet(a, g, again)).value(value)
                .note("支持此游戏版本的 Atmosphère、Eden 或 Ryujinx 金手指（.txt、.zip 或文件夹）").chevron(a).sub();
        dev.peanuts.ui.Icons.tile(row.tile, "folder");   // after sub(): the icon fits the smaller tile
        return row;
    }

    /** The sheet: the game's own file, each source (a tap: on or off, remove), then Import cheat file…, Import cheat folder…, Export cheats…, Import cheats… */
    static void sheet(MainActivity a, Game g, Runnable again) {
        File folder = folder(a, g.titleId);
        migrate(folder);
        String build = first(builds(g.titleId, g.packDir));
        Profile p = Profile.of(g.titleId);
        File shipped = g.packDir != null && build != null ? Cheats.packFile(new File(g.packDir), build) : null;
        List<CheatSources.Source> sources = CheatSources.list(folder);
        List<String> items = new ArrayList<>();
        boolean own = p != null && p.cheats;
        if (own) items.add(shipped != null ? a.getString(R.string.cheats_shipped, shipped.getName()) : a.getString(R.string.cheats_shipped_missing));
        for (CheatSources.Source s : sources) items.add(sourceLine(s, build));
        items.add(a.getString(R.string.cheats_import_file));
        items.add("导入金手指文件夹…");
        items.add(a.getString(R.string.cheats_export));
        items.add(a.getString(R.string.cheats_import_zip));
        int base = own ? 1 : 0;
        new PadFocus.Builder(a).setTitle(a.getString(R.string.cheats_files_title)).setItems(items.toArray(new String[0]), (d, w) -> {
            if (w < base) return;   // the game's own file: nothing to do
            if (w < base + sources.size()) { source(a, folder, sources.get(w - base), build, again); return; }
            pendingFor = g;
            pendingAgain = again;
            int k = w - base - sources.size();
            if (k == 0) pick(a, new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_FILE);
            else if (k == 1) pick(a, new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_FOLDER);
            else if (k == 2) pick(a, new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip")
                    .putExtra(Intent.EXTRA_TITLE, Cheats.zipName(g.titleId, new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date()))), REQ_EXPORT);
            else pick(a, new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_IMPORT_ZIP);
        }).setNegativeButton("关闭", null).show();
    }

    /** A source's line in the sheet: its name, how many cheats it has for this build, off */
    static String sourceLine(CheatSources.Source s, String build) {
        String t = null;
        try { t = s.text(build); } catch (IOException ignored) { }
        String what = t == null ? "适用于其他版本" : CheatFile.parse(t, -1).switchable() + " 项金手指";
        return s.name + "（" + what + (s.enabled ? "" : "，已停用") + "）";
    }

    private static void source(MainActivity a, File folder, CheatSources.Source s, String build, Runnable again) {
        String t = null;
        try { t = s.text(build); } catch (IOException ignored) { }
        int n = t == null ? 0 : CheatFile.parse(t, -1).switchable();
        String msg = (t == null ? "其中没有适用于当前游戏构建版本的金手指，将在切换到匹配版本时自动生效。" : "包含适用于当前构建版本的 " + n + " 项金手指。")
                + (s.enabled ? "将从下次启动游戏起在快捷菜单中显示。" : "目前已停用，其金手指不会出现在快捷菜单中。");
        new PadFocus.Builder(a).setTitle(s.name).setMessage(msg)
                .setPositiveButton(s.enabled ? "停用" : "启用", (x, y) -> {
                    try { CheatSources.enabled(folder, s.id, !s.enabled); } catch (IOException e) { a.error(a.getString(R.string.cheats_refused, "无法修改状态，文件保持原状。")); }
                    again.run();
                })
                .setNeutralButton(a.getString(R.string.cheats_remove), (x, y) -> new PadFocus.Builder(a).setTitle(a.getString(R.string.cheats_remove) + " " + s.name + "？")
                        .setMessage("其中的金手指将在下次启动游戏时从快捷菜单移除，其文件将从本设备删除。游戏与存档不受影响。")
                        .setPositiveButton(a.getString(R.string.cheats_remove), (u, v) -> { CheatSources.remove(folder, s.id); again.run(); })
                        .setNegativeButton("取消", null).show())
                .setNegativeButton("取消", null).show();
    }

    private static void pick(Activity a, Intent i, int request) {
        try { a.startActivityForResult(i, request); }
        catch (android.content.ActivityNotFoundException e) { Toast.makeText(a, "当前设备没有可用的文件选择器。", Toast.LENGTH_LONG).show(); }
    }

    // ---- The pickers' results ----

    /** LibrarySettings.result (PEANUTS): the documents of the sheet's pickers; true when the request was one of them */
    public static boolean result(Activity act, int request, int result, Intent data) {
        if (request < REQ_FILE || request > REQ_IMPORT_ZIP) return false;
        Game g = pendingFor;
        Runnable again = pendingAgain;
        pendingFor = null; pendingAgain = null;
        if (result != Activity.RESULT_OK || data == null || data.getData() == null || g == null || !(act instanceof MainActivity)) return true;
        MainActivity a = (MainActivity) act;
        Uri doc = data.getData();
        File folder = folder(a, g.titleId);
        Set<String> builds = builds(g.titleId, g.packDir);
        if (request == REQ_FILE || request == REQ_FOLDER) {
            CheatPick.read(a, doc, request == REQ_FOLDER, g.titleId, builds, a.getString(R.string.cheats_import_file).replace("…", ""), r -> {
                taken(a, g, folder, builds, r);
                a.gameSettingsTop();
            });
            return true;
        }
        try {
            if (request == REQ_EXPORT) {
                try (OutputStream os = a.getContentResolver().openOutputStream(doc)) {
                    if (os == null) throw new IOException("无法写入所选位置");
                    CheatSources.exportZip(os, g.titleId, first(builds), folder, Prefs.cheats(a, g.titleId), Prefs.cheatsOn(a, g.titleId));
                }
                Toast.makeText(a, a.getString(R.string.cheats_exported), Toast.LENGTH_LONG).show();
            } else {   // upstream's Import cheats…: its zip into imported/, then made sources
                Cheats.ZipContent c;
                try (InputStream in = a.getContentResolver().openInputStream(doc)) {
                    if (in == null) throw new IOException("无法打开压缩包");
                    c = Cheats.readZip(in, g.titleId, builds);
                }
                Cheats.takeZip(folder, c, builds);
                int n = CheatSources.dropDuplicates(folder, CheatSources.migrate(folder, System.currentTimeMillis()), first(builds));   // its files as sources; one the game has already is not added twice
                if (c.master != null) Prefs.cheats(a, g.titleId, c.master);
                if (c.on != null) Prefs.cheatsOn(a, g.titleId, c.on);
                Toast.makeText(a, a.getString(R.string.cheats_zip_done, n), Toast.LENGTH_LONG).show();
            }
        } catch (IOException | RuntimeException e) {
            a.error(a.getString(R.string.cheats_refused, e.getMessage()));
        }
        if (again != null) a.gameSettingsTop();
        return true;
    }

    /** A pick read: its sources kept (the game's build and the other versions with it), or upstream's refusal with the reason */
    static void taken(MainActivity a, Game g, File folder, Set<String> builds, CheatPick.Result r) {
        if (r.error != null) { a.error(a.getString(R.string.cheats_refused, r.error)); return; }
        CheatImport.Found f = r.found;
        String build = first(builds);
        if (f.mod) { a.error(a.getString(R.string.cheats_refused, "所选内容为模组（包含 romfs 或 exefs 目录）。请在下方“模组”部分点击“安装模组…”添加。")); return; }
        if (builds.isEmpty()) { a.error(a.getString(R.string.cheats_refused, "此游戏的构建 ID 尚不明确：请先完成游戏准备。")); return; }
        if (f.forGame.isEmpty()) {
            String why;
            if (!f.otherVersion.isEmpty()) {
                List<String> theirs = new ArrayList<>();
                for (CheatImport.Hit h : f.otherVersion) if (!theirs.contains(h.bid)) theirs.add(h.bid);
                why = "文件适用于构建 " + String.join("、", theirs) + "，但当前游戏为构建 " + String.join("、", builds) + "。不同构建的金手指写入内存位置不同，未能导入。";
            } else if (!f.otherGame.isEmpty()) why = "该文件适用于其他游戏（" + f.otherGame.get(0).tid + "），而非 " + g.titleId + "。";
            else if (!f.noBuild.isEmpty()) why = "未指明适用的构建版本：请按 Atmosphère 格式命名为 <build ID>.txt，或在文件开头加上 \"build <build ID>\" 行。当前游戏构建为 " + build + "。";
            else why = "其中没有有效的金手指内容（缺少 [名称] 与代码行）。";
            a.error(a.getString(R.string.cheats_refused, why));
            return;
        }
        List<String> added = new ArrayList<>(), same = new ArrayList<>();
        try {
            long now = System.currentTimeMillis();
            for (Map.Entry<String, Map<String, String>> e : f.sources().entrySet()) {
                CheatSources.Source had = null;
                for (Map.Entry<String, String> file : e.getValue().entrySet()) if (builds.contains(file.getKey())) had = CheatSources.sameAs(folder, file.getKey(), file.getValue());
                if (had != null) { same.add(had.name); continue; }
                added.add(CheatSources.add(folder, e.getKey(), r.from, e.getValue(), now++).name);
            }
        } catch (IOException | RuntimeException e) {
            android.util.Log.w("peanuts", "cheats: keeping a source: " + e);
            a.error(a.getString(R.string.cheats_refused, "无法保存至应用存储空间。请清理部分空间后再重新导入。"));
            return;
        }
        if (added.isEmpty()) { Toast.makeText(a, "已经导入过了：" + String.join("、", same) + "。", Toast.LENGTH_LONG).show(); return; }
        Toast.makeText(a, a.getString(R.string.cheats_imported, String.join("、", added)), Toast.LENGTH_LONG).show();
    }
}
