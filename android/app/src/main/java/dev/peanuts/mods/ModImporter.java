package dev.peanuts.mods;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The layout normalizer (DESIGN-MODS.md "a Mods section per game", this task's step 1): given a plain folder on disk that already holds a copy of
 * whatever the player picked (a folder tree, or an extracted zip — the Android-side copy/extract into that staging folder is {@code ModImportUi}'s job,
 * not this class's), works out which of the three common mod layouts it is, and moves the right pieces into
 * {@code <modsRoot>/<modName>/} (the game's own mods folder) with a fresh {@code mod.json}. Plain Java (no {@code android.*}) so
 * {@code peanuts/tests/test_mod_importer.py} can drive it directly with javac/java on a real temp directory, the same way
 * {@code dev.peanuts.build.RuntimeShaderMap} is tested.
 * <p>
 * Layouts recognized, in this order:
 * <ol>
 * <li><b>Atmosphère</b>: {@code atmosphere/contents/<TITLEID>/{romfs,exefs}} and {@code atmosphere/exefs_patches/<name>/*.ips}. The title ID folder
 *     under {@code contents} must match the game this import is for (case-insensitive 16 hex digits) — a mismatch is rejected with the title ID it
 *     actually found, never silently imported under the wrong game.</li>
 * <li><b>Yuzu/Eden "load" layout</b>: the staging root holds exactly one subfolder (ignoring {@code atmosphere} and dotfiles/{@code __MACOSX}) that
 *     itself has {@code romfs/} and/or {@code exefs/} directly inside it — that subfolder's name is the mod's name, and its contents are the mod.</li>
 * <li><b>Bare</b>: the staging root itself has {@code romfs/} and/or {@code exefs/} directly inside it (no wrapper folder at all).</li>
 * </ol>
 * A {@code cheats/} folder is carried over from whichever level the romfs/exefs pair was found at (the Atmosphère case also accepts
 * {@code atmosphere/contents/<TITLEID>/cheats/}). Nothing is recognized is an error naming what was looked for, not a silent empty mod.
 */
public final class ModImporter {
    private ModImporter() {}

    public static final class Result {
        public final boolean ok;
        public final String error;     // null when ok
        public final String modName;   // the folder name actually used under <modsRoot>/<titleId>/, null when !ok
        public final String kind;      // ModStore.KIND_FILES / KIND_CODE, null when !ok
        private Result(boolean ok, String error, String modName, String kind) { this.ok = ok; this.error = error; this.modName = modName; this.kind = kind; }
        static Result fail(String msg) { return new Result(false, msg, null, null); }
        static Result ok(String name, String kind) { return new Result(true, null, name, kind); }
    }

    /** Reports copy progress for the (possibly large, GB-scale) romfs tree; {@code totalBytes} may be 0 when it could not be estimated cheaply */
    public interface Progress { void onProgress(long bytesDone, long totalBytes, String currentFile); }

    private static final Progress NONE = (d, t, f) -> {};

    /**
     * @param staging    a real folder already holding the picked content (a copied folder tree, or an extracted zip's contents)
     * @param modsRoot   {@code <app files>/mods}
     * @param titleId    the game's 16-hex-digit title ID this import is for
     * @param displayName the player's chosen name for the mod (from the picked folder/zip's own name, or a prompt); the actual folder name may differ
     *                   if it collides ({@link ModStore#freeName})
     */
    public static Result importFrom(File staging, File modsRoot, String titleId, String displayName, Progress progress) {
        return importFrom(staging, modsRoot, titleId, displayName, null, progress);
    }

    /**
     * Same, for a built game: gameBuilds is its pack's module → build ID rows ({@code dev.peanuts.build.ModdedBuild.buildIds}); a mod whose IPS patches
     * are all named for other builds is refused ({@link #buildIdProblem}). null or empty: nothing to compare with, no check. With or without them, a mod
     * whose exefs/main.npdm is another game's is refused ({@link #npdmTitleId}).
     */
    public static Result importFrom(File staging, File modsRoot, String titleId, String displayName, Map<String, String> gameBuilds, Progress progress) {
        return importFrom(staging, modsRoot, titleId, displayName, gameBuilds, null, null, progress);
    }

    /** Same, with the game's mod ports ({@link ModPort}, from its profile): a mod one of them is for is installed as that port lays it out. game: the
     *  game's own files, which a port's text rows edit (null: their texts stay the game's) */
    public static Result importFrom(File staging, File modsRoot, String titleId, String displayName, Map<String, String> gameBuilds, List<ModPort> ports,
                                    ModPort.GameFiles game, Progress progress) {
        return importFrom(staging, modsRoot, titleId, displayName, gameBuilds, ports, game, progress, true);
    }

    /** Same safe import path with an explicit initial switch state; remote downloads use false and are never enabled as a side effect. */
    public static Result importFrom(File staging, File modsRoot, String titleId, String displayName, Map<String, String> gameBuilds, List<ModPort> ports,
                                    ModPort.GameFiles game, Progress progress, boolean enableAfterImport) {
        if (progress == null) progress = NONE;
        File dest = null;   // the mod's folder once it is being written: taken away again when the install does not end well
        try {
            Layout layout = detect(staging, titleId);
            if (layout == null) return Result.fail("No romfs, exefs or cheats folder found. Point to the mod's own folder (with romfs/exefs inside), "
                    + "an Atmosphère-layout folder (atmosphere/contents/<title ID>/...), a Ryujinx-layout folder with one mod (mods/contents/<title ID>/<mod>/...), or its zip.");
            if (layout.mismatchedTitleId != null) return Result.fail("This mod is for title ID " + layout.mismatchedTitleId + ", not this game ("
                    + titleId.toUpperCase(Locale.ROOT) + "). Not imported.");
            // A pick named after one of the game's add-ons (atmosphere/contents/<add-on ID>/ picked on its own) holds that add-on's files, which went over the
            // game's own RomFS instead (#2569)
            int pickAddOn = layout.root == staging && layout.addOns.isEmpty() && layout.romfs.isDirectory()
                    ? addOnIndex(displayName != null && !displayName.isBlank() ? displayName : staging.getName(), titleId) : 0;
            if (pickAddOn > 0) { layout.addOns.put(pickAddOn, layout.romfs); layout.romfs = null; }
            // Folders for the SD card alone are read only by a mod's code (Cobalt's mods for Fire Emblem Engage). Without a plugin of their own or such a mod for
            // the game, nothing ever reads them: a game mod in a layout this does not know went in there and stayed at "Next start" (#2602)
            if (layout.root == null && layout.exefsPatches == null && layout.addOns.isEmpty() && !layout.sdcard.isEmpty() && !hasNro(staging)
                    && ModStore.list(modsRoot, titleId).stream().noneMatch(m -> m.hasCode() || m.hasNros())) {
                List<String> names = new ArrayList<>();
                for (File d : layout.sdcard) names.add(d.getName());
                return Result.fail("No romfs, exefs or cheats folder for the game is in it. Its folders (" + String.join(", ", names) + ") would be SD card files, which only a mod "
                        + "with code reads, and this game has no such mod. If they are the game's own files, put them in a folder named romfs and add that folder. Not installed.");
            }
            String npdmId = layout.exefs == null ? null : npdmTitleId(new File(layout.exefs, "main.npdm"));
            if (npdmId != null && !npdmId.equalsIgnoreCase(titleId)) return Result.fail("此模组适用于其他游戏：其 exefs/main.npdm 的 Title ID 为 "
                    + npdmId + "，与当前游戏（" + titleId.toUpperCase(Locale.ROOT) + "）不符，未安装。");
            ModPort port = ModPort.find(ports, layout.root);
            // a port's install picked as it lies, with its record (another build folder's, a copy): taken with the record, so its mod kit updates it (PortInstall.carried)
            PortInstall.Receipt carried = port == null ? PortInstall.carried(layout.root, titleId) : null;
            if (port == null && layout.exefs != null && npdm32(new File(layout.exefs, "main.npdm")))
                return Result.fail("此模组代码面向游戏的 32 位版本（exefs/main.npdm 中标明），而本应用仅运行游戏的 64 位版本，因此无法使用。未安装。");
            String wrongBuild = port != null ? null : buildIdProblem(layout, gameBuilds);
            if (wrongBuild != null) return Result.fail(wrongBuild);
            // The Yuzu/Eden "load" layout's wrapper folder name is the mod's real name (that is how those tools organize mods); it wins over whatever
            // the picked zip/folder was called. The Atmosphère and bare layouts carry no such embedded name, so the player's own name (from the
            // picked document, usually the zip's own filename) is all there is
            String preferred = port != null ? port.name : layout.suggestedName != null && !layout.suggestedName.isBlank() ? layout.suggestedName
                    : displayName != null && !displayName.isBlank() ? displayName : staging.getName();
            String name = ModStore.freeName(modsRoot, titleId, preferred);
            File made = new File(ModStore.gameDir(modsRoot, titleId), name);
            if (!made.mkdirs()) throw new IOException("无法创建模组目录：" + made);
            dest = made;
            // Marked until it is complete: a process that ends in the middle of the copy (GBs, minutes) leaves a folder no list shows (it has no mod.json yet),
            // and ModStore.sweepDeleted knows it by this file
            Files.write(new File(dest, ModStore.INSTALLING).toPath(), new byte[0]);
            boolean anyCode = false;
            if (port != null) {
                // the port's files only: the mod's code and the files the port leaves out never reach the mods folder
                Map<String, File> plan = port.plan(layout.root);
                copyPlan(plan, dest, progress);
                java.util.Set<String> wrote = port.gamefiles(game, dest);
                for (Map.Entry<String, byte[]> e : port.edits(layout.root, game).entrySet()) {
                    File t = new File(dest, e.getKey());
                    Files.createDirectories(t.getParentFile().toPath());
                    Files.write(t.toPath(), e.getValue());
                    wrote.add(e.getKey());
                }
                PortInstall.installed(dest, titleId.toUpperCase(Locale.ROOT), port, layout.root, port.plan(ModPort.files(layout.root).keySet()), wrote);   // what a later version of the kit changes it with
            } else {
                if (layout.romfs != null && layout.romfs.isDirectory()) copyTree(layout.romfs, new File(dest, "romfs"), progress);
                if (layout.exefs != null && layout.exefs.isDirectory() && hasFiles(layout.exefs)) { copyTree(layout.exefs, new File(dest, "exefs"), progress); anyCode = true; }
                if (layout.exefsPatches != null && layout.exefsPatches.isDirectory() && hasIps(layout.exefsPatches)) {
                    copyTree(layout.exefsPatches, new File(dest, "exefs_patches"), progress); anyCode = true;
                }
                if (layout.cheats != null && layout.cheats.isDirectory() && hasFiles(layout.cheats)) copyTree(layout.cheats, new File(dest, "cheats"), progress);
                for (Map.Entry<Integer, File> e : layout.addOns.entrySet()) copyTree(e.getValue(), new File(dest, "aoc/" + e.getKey() + "/romfs"), progress);   // ModStore.Mod.addOnRomfs
                for (File sd : layout.sdcard) copyTree(sd, new File(new File(dest, "sdcard"), sd.getName()), progress);   // PEANUTS: SD card files (ModStore.Mod.sdcard)
                if (carried != null) PortInstall.carry(layout.root, dest);
            }
            if (!new File(dest, "romfs").isDirectory() && !new File(dest, "exefs").isDirectory() && !new File(dest, "exefs_patches").isDirectory()
                    && !new File(dest, "cheats").isDirectory() && !new File(dest, "aoc").isDirectory() && !new File(dest, "sdcard").isDirectory()) {
                deleteTree(dest);
                return Result.fail("模组文件夹中没有可导入的内容，未安装任何文件。");
            }
            ModStore.Mod m = new ModStore.Mod(dest);
            if (m.hasNros()) anyCode = true;   // PEANUTS: plugins its code loads at run time: they need the build with mods (ModStore.Mod.nros)
            m.name = name;
            m.version = port != null ? port.version : carried != null ? carried.version : "";   // the mod kit's
            m.enabled = enableAfterImport;   // the caller explicitly chooses whether this import starts enabled
            List<ModStore.Mod> before = ModStore.list(modsRoot, titleId);
            ModStore.saveOrder(before);
            m.order = before.size();   // last
            m.kind = anyCode ? ModStore.KIND_CODE : ModStore.KIND_FILES;
            m.addedAt = Math.max(0, System.currentTimeMillis());   // recorded only after the payload has passed validation and finished copying
            Files.deleteIfExists(new File(dest, ModStore.INSTALLING).toPath());   // complete: the manifest below makes it a mod
            ModStore.save(m);
            return Result.ok(name, m.kind);
        } catch (IOException | RuntimeException | OutOfMemoryError e) {   // a damaged archive in a port (Sarc, Msbt, Bntx) ends the install, not the app
            // RuntimeException too: a file name the file system does not take (InvalidPathException) or a walk that fails (UncheckedIOException) ended the
            // import's thread without a result, and the section showed "Installing a mod" until the app was closed. What was copied goes: a failed copy
            // (the storage is full, most often) left GBs in a folder without a manifest, which no list shows and no delete reaches
            if (dest != null) deleteTree(dest);
            return Result.fail("导入模组失败。请检查文件是否完整、存储空间是否充足，以及应用是否有访问权限后重试。");
        }
    }

    /** The folder in a pick that holds the mod's romfs/ and exefs/, as the install finds it; null: none (patches only, another game's, no mod) */
    public static File root(File staging, String titleId) {
        Layout l = detect(staging, titleId);
        return l == null || l.mismatchedTitleId != null ? null : l.root;
    }

    private static final class Layout {
        File romfs, exefs, exefsPatches, cheats;
        File root;   // the folder that holds romfs/ and exefs/, which a ModPort's paths are relative to (null: patches only)
        String suggestedName;
        String mismatchedTitleId;   // set only for the Atmosphère case when contents/<TID> doesn't match the game
        final java.util.TreeMap<Integer, File> addOns = new java.util.TreeMap<>();   // add-on index → the romfs folder made for that add-on (#633)
        List<File> sdcard = new ArrayList<>();   // PEANUTS: the folders of an SD card's root beside atmosphere/ (Cobalt's engage/): the mod's SD card files
    }

    /** PEANUTS: an SD card's root folders other than atmosphere/ (and a zip's own __MACOSX or dotfolders), each with something in it: what a mod's code reads from
     *  the card, which a console's player extracts to the card's root with the rest (Cobalt for Fire Emblem Engage: its mods in engage/mods/) */
    private static List<File> sdcardFolders(File root) {
        List<File> out = new ArrayList<>();
        File[] kids = root.listFiles(File::isDirectory);
        if (kids != null) for (File k : kids) {
            String n = k.getName();
            if (!n.equalsIgnoreCase("atmosphere") && !n.startsWith(".") && !n.equalsIgnoreCase("__MACOSX") && hasFiles(k)) out.add(k);
        }
        out.sort(null);
        return out;
    }

    static int addOnIndex(String name, String titleId) { return ModStore.addOnIndex(name, titleId); }

    /** The add-on folders among dirs, each with a romfs/ in it, into l.addOns */
    /** PEANUTS: whether dir has a folder named as a title ID (16 hex digits): Atmosphère's contents/ */
    private static boolean hasTitleFolder(File dir) {
        File[] d = dir.listFiles(File::isDirectory);
        if (d != null) for (File f : d) if (f.getName().matches("[0-9A-Fa-f]{16}")) return true;
        return false;
    }

    private static void addOnFolders(File[] dirs, String titleId, Layout l) {
        if (dirs != null) for (File d : dirs) {
            int i = addOnIndex(d.getName(), titleId);
            if (i > 0 && new File(d, "romfs").isDirectory()) l.addOns.put(i, new File(d, "romfs"));
        }
    }

    private static Layout detect(File staging, String titleId) {
        Layout l = detectHere(staging, titleId);
        if (l != null && (l.root != null || l.exefsPatches != null || !l.addOns.isEmpty() || l.mismatchedTitleId != null)) return l;
        // PEANUTS: a download unpacked into a folder of its own once more (<name>/<name>/atmosphere/..., even beside a README or __MACOSX): the one real folder
        // inside is the mod. Without this its atmosphere/ went in as SD card files, where no mod kit knows them and no check of its code reaches (CTGP Deluxe 1.1.1)
        File[] dirs = staging.listFiles(File::isDirectory);
        File only = null;
        int nDirs = 0;
        if (dirs != null) for (File d : dirs) {
            String n = d.getName();
            if (n.startsWith(".") || n.equalsIgnoreCase("__MACOSX")) continue;
            only = d; nDirs++;
        }
        if (nDirs == 1) {
            Layout in = detect(only, titleId);
            if (in != null && (in.root != null || in.exefsPatches != null || !in.addOns.isEmpty() || in.mismatchedTitleId != null)) return in;
        }
        return l;
    }

    private static Layout detectHere(File staging, String titleId) {
        File atmosphere = new File(staging, "atmosphere");
        // PEANUTS: the atmosphere folder itself picked (or a download unpacked without it): contents/<title ID>/ at the top is Atmosphère's, not SD card files
        boolean inside = !new File(atmosphere, "contents").isDirectory() && hasTitleFolder(new File(staging, "contents"));
        if (inside) atmosphere = staging;
        File contents = new File(atmosphere, "contents");
        if (contents.isDirectory()) {
            File[] tids = contents.listFiles(File::isDirectory);
            if (tids != null && tids.length > 0) {
                File match = null, firstOther = null;
                for (File t : tids) {
                    if (t.getName().equalsIgnoreCase(titleId)) match = t;
                    else if (firstOther == null) firstOther = t;
                }
                Layout l = new Layout();
                addOnFolders(tids, titleId, l);   // contents/<an add-on's title ID>/romfs: files for that add-on, beside or without the game's own
                if (match != null || !l.addOns.isEmpty()) {
                    if (match != null) {
                        l.root = match;
                        l.romfs = new File(match, "romfs");
                        l.exefs = new File(match, "exefs");
                        l.cheats = new File(match, "cheats");
                    }
                    l.exefsPatches = new File(atmosphere, "exefs_patches");
                    l.sdcard = inside ? new ArrayList<>() : sdcardFolders(staging);   // PEANUTS: an SD card's root: its other folders are the mod's SD card files
                    return l;   // no suggestedName: the Atmosphère layout has no embedded mod name, only a title ID folder
                }
                if (firstOther != null) { l.mismatchedTitleId = firstOther.getName().toUpperCase(Locale.ROOT); return l; }
            }
        }
        // Atmosphère with patches only (atmosphere/exefs_patches/<set>/<build id>.ips and no contents/: the usual shape of a frame rate or resolution patch).
        // No title ID folder names its game: the patches' build IDs do (buildIdProblem)
        File atmospherePatches = new File(atmosphere, "exefs_patches");
        if (hasIps(atmospherePatches)) {
            Layout l = new Layout();
            l.exefsPatches = atmospherePatches;
            l.sdcard = sdcardFolders(staging);   // PEANUTS
            return l;
        }
        // Ryujinx layout: mods/contents/<title ID>/<mod name>/{romfs,exefs,cheats}, the shape most emulator builds of .pchtxt mods come in. One mod folder
        // under the game's ID is the mod (named after it); several are a pack of mods, which is left to the player to pick one of
        File ryujinx = new File(new File(staging, "mods"), "contents");
        File[] ryuTids = ryujinx.listFiles(File::isDirectory);
        if (ryuTids != null && ryuTids.length > 0) {
            File match = null; String other = null;
            Layout ad = new Layout();   // mods/contents/<an add-on's title ID>/<mod>/romfs: that mod's files for the add-on, as in the Atmosphère layout (#633)
            for (File t : ryuTids) {
                int ai = addOnIndex(t.getName(), titleId);
                if (ai > 0) {
                    File[] mods = t.listFiles(File::isDirectory);
                    if (mods != null && mods.length == 1 && new File(mods[0], "romfs").isDirectory()) { ad.addOns.put(ai, new File(mods[0], "romfs")); ad.suggestedName = mods[0].getName(); }
                }
                else if (t.getName().equalsIgnoreCase(titleId)) match = t;
                else if (other == null && t.getName().matches("[0-9A-Fa-f]{16}")) other = t.getName().toUpperCase(Locale.ROOT);
            }
            File[] named = match == null ? null : match.listFiles(File::isDirectory);
            if (named != null && named.length == 1) {
                Layout l = new Layout();
                File m = named[0];
                l.root = m;
                l.romfs = new File(m, "romfs"); l.exefs = new File(m, "exefs"); l.cheats = new File(m, "cheats"); l.exefsPatches = new File(m, "exefs_patches");
                l.suggestedName = m.getName();
                l.addOns.putAll(ad.addOns);
                return l;
            }
            if (match == null && !ad.addOns.isEmpty()) return ad;   // add-on files alone
            if (match == null && other != null) { Layout l = new Layout(); l.mismatchedTitleId = other; return l; }
        }
        // Bare: romfs/ and/or exefs/ directly at the staging root (or exefs_patches/ alone, as above)
        File romfs = new File(staging, "romfs"), exefs = new File(staging, "exefs"), cheats = new File(staging, "cheats");
        if (romfs.isDirectory() || (exefs.isDirectory() && hasFiles(exefs)) || (cheats.isDirectory() && hasFiles(cheats)) || hasIps(new File(staging, "exefs_patches"))) {
            Layout l = new Layout();
            l.root = staging;
            l.romfs = romfs; l.exefs = exefs; l.cheats = cheats;
            l.exefsPatches = new File(staging, "exefs_patches");
            return l;   // no suggestedName: bare layout has no name of its own either, only the picked folder/zip's own name
        }
        // Yuzu/Eden "load" layout: exactly one real subfolder (not atmosphere, not a dotfile/__MACOSX) that itself has romfs/ or exefs/
        File[] kids = staging.listFiles(File::isDirectory);
        if (kids != null) {
            File candidate = null;
            int nCandidates = 0;
            Layout l = new Layout();
            addOnFolders(kids, titleId, l);   // a folder named after one of the game's add-ons: its files, never the game's (#633)
            for (File k : kids) {
                String n = k.getName();
                if (n.equalsIgnoreCase("atmosphere") || n.startsWith(".") || n.equalsIgnoreCase("__MACOSX") || (addOnIndex(n, titleId) > 0 && new File(k, "romfs").isDirectory())) continue;
                File r = new File(k, "romfs"), e = new File(k, "exefs"), ch = new File(k, "cheats");
                if (r.isDirectory() || (e.isDirectory() && hasFiles(e)) || (ch.isDirectory() && hasFiles(ch)) || hasIps(new File(k, "exefs_patches"))) { candidate = k; nCandidates++; }
            }
            if (nCandidates == 1) {
                l.root = candidate;
                l.romfs = new File(candidate, "romfs");
                l.exefs = new File(candidate, "exefs");
                l.cheats = new File(candidate, "cheats");
                l.exefsPatches = new File(candidate, "exefs_patches");
                l.suggestedName = candidate.getName();
                return l;
            }
            if (nCandidates == 0 && !l.addOns.isEmpty()) return l;   // add-on files alone: named after the picked zip or folder, not a title ID
            // PEANUTS: no game folder at all, only an SD card's root: a mod for a mod with code, which a console's player extracts to the card (Cobalt's mods: engage/mods/<name>/)
            if (nCandidates == 0 && !(l.sdcard = sdcardFolders(staging)).isEmpty()) return l;
        }
        return null;
    }

    /**
     * The game a mod's exefs/main.npdm is for: the program ID in its ACI0 (the META header's u32 at 0x70 is where the ACI0 starts, its u64 at +0x10 the ID,
     * both little endian), 16 hex digits in upper case. A console's loader refuses an npdm of another program, so a mod that ships one names its game with
     * it, also in the bare and "load" layouts, which have no title ID folder. null: no such file, or not an npdm (then there is nothing to tell from it).
     */
    private static String npdmTitleId(File npdm) {
        if (!npdm.isFile() || npdm.length() > (1 << 20)) return null;
        try {
            byte[] b = Files.readAllBytes(npdm.toPath());
            if (b.length < 0x80 || b[0] != 'M' || b[1] != 'E' || b[2] != 'T' || b[3] != 'A') return null;
            long aci = le(b, 0x70, 4);
            if (aci < 0x80 || aci + 0x18 > b.length || b[(int) aci] != 'A' || b[(int) aci + 1] != 'C' || b[(int) aci + 2] != 'I' || b[(int) aci + 3] != '0') return null;
            return String.format(Locale.ROOT, "%016X", le(b, (int) aci + 0x10, 8));
        } catch (IOException e) { return null; }
    }

    /** Whether a mod's exefs/main.npdm is a 32-bit program's: its META flags byte (+0xC) has bit 0, "64-bit instructions", clear. false: no such file, or not an npdm */
    private static boolean npdm32(File npdm) {
        if (!npdm.isFile() || npdm.length() < 0x80 || npdm.length() > (1 << 20)) return false;
        try {
            byte[] b = Files.readAllBytes(npdm.toPath());
            return b[0] == 'M' && b[1] == 'E' && b[2] == 'T' && b[3] == 'A' && (b[0xC] & 1) == 0;
        } catch (IOException e) { return false; }
    }

    private static long le(byte[] b, int at, int n) {
        long v = 0;
        for (int i = n - 1; i >= 0; i--) v = v << 8 | (b[at + i] & 0xff);
        return v;
    }

    /**
     * An IPS patch is named after the build ID of the module it patches ({@code <build id>.ips}, in {@code exefs_patches/<set>/} or in {@code exefs/}), so
     * the names say which game build the mod was made for. A bare or "load"-layout mod carries no title ID at all: without this check a mod for another
     * game was imported and attached without a word (its patches then never apply, or the build with mods stops). Refused only when it can be told: the
     * mod has patches named by a build ID and none of them is for a module of this game's build (the first 32 hex digits, any case; a name cut short is
     * padded with zeros, as the tools that write them drop trailing zeros). A mod that ships several versions' patches passes when one of them fits. A
     * whole replacement module (exefs/main) says nothing about the build it replaces, so it is not judged here. null: no problem, or nothing to compare.
     */
    private static String buildIdProblem(Layout l, Map<String, String> gameBuilds) {
        if (gameBuilds == null || gameBuilds.isEmpty()) return null;
        List<String> named = new ArrayList<>();
        addIpsBuilds(l.exefs, named);
        if (l.exefsPatches != null) {
            addIpsBuilds(l.exefsPatches, named);
            File[] sets = l.exefsPatches.listFiles(File::isDirectory);
            if (sets != null) for (File s : sets) addIpsBuilds(s, named);
        }
        if (named.isEmpty()) return null;
        for (String id : gameBuilds.values()) {
            String game = build32(id);
            // a name of exactly 16 digits is the ID's first 8 bytes whatever follows them (dm/tools/patch_ips.py stem_matches takes it so; padded with zeros
            // it fitted no game whose ID goes on, and a mod the build would have applied was refused here)
            for (String n : named) if (n.length() == 16 ? game.startsWith(n) : build32(n).equals(game)) return null;
        }
        String main = gameBuilds.containsKey("main") ? gameBuilds.get("main") : gameBuilds.values().iterator().next();
        return "此模组适用于其他游戏或当前游戏的其他版本：补丁对应的构建 ID 为 " + build32(named.get(0)).substring(0, 16)
                + "，当前游戏的构建 ID 为 " + build32(main).substring(0, 16) + "。未安装。请使用适用于当前游戏与版本的模组。";
    }

    private static void addIpsBuilds(File dir, List<String> out) {
        String[] names = dir == null ? null : dir.list();
        if (names == null) return;
        for (String n : names) {
            if (!isIps(n)) continue;
            String stem = n.toLowerCase(Locale.ROOT).endsWith(".pchtxt") ? pchtxtBuildId(new File(dir, n)) : n.substring(0, n.lastIndexOf('.'));
            if (stem.matches("[0-9A-Fa-f]{8,}")) out.add(stem.toUpperCase(Locale.ROOT));   // any other name is not a build ID: nothing to tell from it
        }
    }

    /** A patch file's name: .ips or .ips32 (Atmosphère's own format for a module past 16 MiB, which most games' main is), in either letter case, or an
     *  emulator .pchtxt; as dev.peanuts.build.ModBuild.isIpsName and dm/tools/patch_ips.py find_patches. With .ips alone a mod of .ips32 files lost its patches at the install */
    private static boolean isIps(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".ips") || n.endsWith(".ips32") || n.endsWith(".pchtxt");
    }

    /** The build ID a .pchtxt names on its "@nsobid-" line (its file name is often the game version, dm/tools/ips.py pchtxt_build_id), "" when it has none */
    private static String pchtxtBuildId(File f) {
        if (f.length() > (1 << 20)) return "";   // a text patch is a few KB
        try {
            for (String line : Files.readAllLines(f.toPath(), java.nio.charset.StandardCharsets.ISO_8859_1)) {
                line = line.replace("\u00EF\u00BB\u00BF", "").trim();   // a UTF-8 byte order mark, read as Latin-1 (Notepad writes one)
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) continue;
                int slash = line.indexOf("//"), hash = line.indexOf('#');
                int cut = slash >= 0 && hash >= 0 ? Math.min(slash, hash) : Math.max(slash, hash);
                if (cut >= 0) line = line.substring(0, cut).trim();
                if (line.startsWith("@nsobid-")) return line.substring(8).trim();
                if (line.startsWith("@stop")) break;
            }
        } catch (IOException e) { /* unreadable: nothing to tell from it */ }
        return "";
    }

    /** A build ID's first 32 hex digits in upper case, padded with zeros when shorter */
    private static String build32(String id) {
        StringBuilder b = new StringBuilder(id.trim().toUpperCase(Locale.ROOT));
        while (b.length() < 32) b.append('0');
        return b.substring(0, 32);
    }

    private static boolean hasFiles(File dir) {
        File[] kids = dir.listFiles();
        return kids != null && kids.length > 0;
    }

    /** Whether a .nro (a plugin a mod's code loads, ModStore.Mod.nros) is anywhere in dir */
    private static boolean hasNro(File dir) {
        File[] kids = dir.listFiles();
        if (kids != null) for (File k : kids) if (k.isDirectory() ? hasNro(k) : k.getName().toLowerCase(Locale.ROOT).endsWith(".nro")) return true;
        return false;
    }

    private static boolean hasIps(File exefsPatches) {
        File[] top = exefsPatches.listFiles((d, n) -> isIps(n));
        if (top != null && top.length > 0) return true;
        File[] subs = exefsPatches.listFiles(File::isDirectory);
        if (subs == null) return false;
        for (File s : subs) {
            File[] kids = s.listFiles((d, n) -> isIps(n));
            if (kids != null && kids.length > 0) return true;
        }
        return false;
    }

    /** A plain recursive copy (the source is the player's own staging copy, already off any content-provider weirdness) with byte-count progress;
     *  symbolic links are followed as files (a zip import never has any; a picked folder's own device-side links are rare and copying their target's
     *  bytes is the safe default for a RomFS mod) */
    private static void copyTree(File src, File dst, Progress progress) throws IOException {
        long total = estimateSize(src);
        long[] done = {0};
        Path srcPath = src.toPath(), dstPath = dst.toPath();
        Files.walkFileTree(srcPath, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Files.createDirectories(dstPath.resolve(srcPath.relativize(dir)));
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Path target = dstPath.resolve(srcPath.relativize(file));
                Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
                done[0] += attrs.size();
                progress.onProgress(done[0], total, file.getFileName().toString());
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /** {@link #copyTree} for a port's plan: each of its files to its own path under dst */
    private static void copyPlan(Map<String, File> plan, File dst, Progress progress) throws IOException {
        long total = 0, done = 0;
        for (File f : plan.values()) total += f.length();
        for (Map.Entry<String, File> e : plan.entrySet()) {
            File target = new File(dst, e.getKey());
            Files.createDirectories(target.getParentFile().toPath());
            Files.copy(e.getValue().toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
            done += e.getValue().length();
            progress.onProgress(done, total, target.getName());
        }
    }

    private static long estimateSize(File f) {
        if (!f.exists()) return 0;
        if (f.isFile()) return f.length();
        long total = 0;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) total += estimateSize(k);
        return total;
    }

    static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }

    /** Free-space check before a big copy (DESIGN-MODS.md, this task's "check free space first"): the staging source's own size against the mods
     *  volume's usable space, with a flat 10% margin for filesystem overhead/rounding. Returns null when there is enough room, else a short message
     *  for the UI to show instead of starting the copy */
    public static String freeSpaceProblem(File staging, File modsRoot) {
        long need = (long) (estimateSize(staging) * 1.10);
        File probe = modsRoot;
        while (probe != null && !probe.exists()) probe = probe.getParentFile();
        long free = probe == null ? Long.MAX_VALUE : probe.getUsableSpace();
        if (free >= need) return null;
        return "可用存储空间不足：预计需要约 " + words(need) + "，当前仅剩 " + words(free) + "。";
    }

    private static String words(long bytes) {
        double gb = bytes / 1e9;
        return gb >= 0.95 ? String.format(Locale.ROOT, "%.1f GB", gb) : String.format(Locale.ROOT, "%.0f MB", bytes / 1e6);
    }

    /** An archive's own name, stripped of a trailing ".zip" or ".tkcl" (case-insensitive), as the initial mod name suggestion. */
    public static String nameFromPickedDisplayName(String displayName) {
        if (displayName == null) return "模组";
        String s = displayName;
        String lower = s.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".zip")) s = s.substring(0, s.length() - 4);
        else if (lower.endsWith(".tkcl")) s = s.substring(0, s.length() - 5);
        return s.isBlank() ? "模组" : s;
    }

    /** Maximum resources accepted from any local or downloaded ZIP/TKCL payload. Generous for game mods, but finite against archive bombs. */
    static final int MAX_ARCHIVE_ENTRIES = 100_000;
    static final long MAX_ARCHIVE_ENTRY_BYTES = 8L * 1024 * 1024 * 1024;
    static final long MAX_ARCHIVE_TOTAL_BYTES = 32L * 1024 * 1024 * 1024;
    private static final long ARCHIVE_DISK_RESERVE_BYTES = 8L * 1024 * 1024;

    /** A null destination means a valid entry is intentionally omitted (used for unselected TKCL options). */
    interface ArchiveEntryMapper { String destination(String normalizedName, boolean directory) throws IOException; }

    /** Extract a conventional ZIP to staging, with the same bounds and path checks used by the TKCL payload reader. */
    public static void extractZip(java.io.InputStream in, File staging, long totalBytesHint, Progress progress) throws IOException {
        extractZip(in, staging, totalBytesHint, progress, MAX_ARCHIVE_ENTRIES, MAX_ARCHIVE_ENTRY_BYTES,
                MAX_ARCHIVE_TOTAL_BYTES, (name, directory) -> name);
    }

    /**
     * Bounded ZIP extraction, also used for the ZIP body embedded after TKCL metadata. Unsafe paths are rejected even when a mapper would omit the
     * entry. Every entry (including directories and unselected options) is fully drained and charged against the resource limits, so skipping an option
     * cannot hide a decompression bomb. Files are written only below the app-owned staging directory; archive links remain inert regular files.
     */
    static void extractZip(java.io.InputStream in, File staging, long totalBytesHint, Progress progress,
                           int maxEntries, long maxEntryBytes, long maxTotalBytes, ArchiveEntryMapper mapper) throws IOException {
        if (in == null || staging == null || mapper == null) throw new IOException("ZIP 输入或暂存目录无效");
        if (maxEntries < 1 || maxEntryBytes < 0 || maxTotalBytes < 0) throw new IllegalArgumentException("invalid ZIP limits");
        if (progress == null) progress = NONE;
        if (staging.exists() && !staging.isDirectory()) throw new IOException("ZIP 暂存路径不是文件夹");
        if (!staging.isDirectory() && !staging.mkdirs()) throw new IOException("无法创建 ZIP 暂存文件夹");
        long usable = staging.getUsableSpace();
        long diskBudget = usable > ARCHIVE_DISK_RESERVE_BYTES ? usable - ARCHIVE_DISK_RESERVE_BYTES : 0;
        maxTotalBytes = Math.min(maxTotalBytes, diskBudget);
        final String root = staging.getCanonicalPath() + File.separator;
        long totalDone = 0;
        int entryCount = 0;
        java.util.Map<String, Boolean> sourcePaths = new java.util.HashMap<>();
        java.util.Map<String, Boolean> outputPaths = new java.util.HashMap<>();
        byte[] buffer = new byte[1 << 16];
        try (java.util.zip.ZipInputStream zin = new java.util.zip.ZipInputStream(in)) {
            java.util.zip.ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                if (++entryCount > maxEntries) throw new IOException("ZIP 条目数量超过安全限制");
                String raw = entry.getName();
                boolean directory = entry.isDirectory() || raw.endsWith("/") || raw.endsWith("\\");
                String name = normalizeArchivePath(raw, directory);
                if (!name.isEmpty()) registerArchivePath(sourcePaths, name, directory, raw);
                long declared = entry.getSize();
                if (declared > maxEntryBytes) throw new IOException("ZIP 单个文件超过安全大小限制：" + name);
                String mapped = name.isEmpty() ? null : mapper.destination(name, directory);
                if (mapped != null && mapped.isEmpty()) {
                    if (directory) mapped = null;
                    else throw new IOException("ZIP 映射后的文件路径为空：" + raw);
                }
                File out = null;
                java.io.OutputStream output = null;
                if (mapped != null) {
                    String safeMapped = normalizeArchivePath(mapped, directory);
                    if (safeMapped.isEmpty()) {
                        if (!directory) throw new IOException("ZIP 映射后的文件路径为空：" + raw);
                        mapped = null;
                    }
                    if (mapped == null) {
                        // A root-directory marker such as ./ carries no files and needs no destination.
                    } else {
                        registerArchivePath(outputPaths, safeMapped, directory, raw);
                        out = new File(staging, safeMapped);
                        String canonical = out.getCanonicalPath();
                        if (!canonical.startsWith(root)) throw new IOException("ZIP 中包含不安全的文件路径：" + raw);
                        if (directory) {
                            if (!out.isDirectory() && !out.mkdirs()) throw new IOException("无法创建 ZIP 文件夹：" + safeMapped);
                        } else {
                            File parent = out.getParentFile();
                            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("无法创建 ZIP 文件夹：" + safeMapped);
                            if (out.isDirectory()) throw new IOException("ZIP 文件与文件夹路径冲突：" + safeMapped);
                            output = Files.newOutputStream(out.toPath());
                        }
                    }
                }
                long entryDone = 0;
                try {
                    int n;
                    while ((n = zin.read(buffer)) != -1) {
                        if (n == 0) continue;
                        if (directory) throw new IOException("ZIP 文件夹条目包含数据：" + raw);
                        if (n > maxEntryBytes - entryDone || n > maxTotalBytes - totalDone)
                            throw new IOException("ZIP 解压后的资源超过安全大小限制：" + name);
                        entryDone += n;
                        totalDone += n;
                        if (output != null) output.write(buffer, 0, n);
                        progress.onProgress(totalDone, totalBytesHint, name);
                    }
                } finally {
                    if (output != null) output.close();
                }
                zin.closeEntry();
            }
        }
    }

    private static void registerArchivePath(java.util.Map<String, Boolean> paths, String name, boolean directory, String raw) throws IOException {
        Boolean previous = paths.get(name);
        if (previous != null && !(directory && previous)) throw new IOException("ZIP 中存在重复或冲突的文件路径：" + raw);
        if (previous == null) paths.put(name, directory);
        String[] parts = name.split("/");
        String parent = "";
        for (int i = 0; i + 1 < parts.length; i++) {
            parent = parent.isEmpty() ? parts[i] : parent + "/" + parts[i];
            if (Boolean.FALSE.equals(paths.get(parent))) throw new IOException("ZIP 中存在文件与文件夹路径冲突：" + raw);
        }
    }

    /** Normalizes harmless dot components, but rejects absolute paths, parent traversal, empty components and unwriteable names. */
    private static String normalizeArchivePath(String raw, boolean directory) throws IOException {
        if (raw == null || raw.isEmpty() || raw.indexOf('\0') >= 0) throw new IOException("ZIP 中包含空白或无效的文件路径");
        String name = raw.replace('\\', '/');
        if (name.startsWith("/") || name.startsWith("//") || (name.length() >= 2 && Character.isLetter(name.charAt(0)) && name.charAt(1) == ':'))
            throw new IOException("ZIP 中包含绝对文件路径：" + raw);
        if (name.length() > 4096) throw new IOException("ZIP 文件路径超过安全长度限制");
        if (directory && name.endsWith("/")) name = name.substring(0, name.length() - 1);
        StringBuilder clean = new StringBuilder(name.length());
        for (String part : name.split("/", -1)) {
            if (part.isEmpty() || part.equals(".")) {
                if (part.isEmpty() && clean.length() > 0) throw new IOException("ZIP 中包含无效的文件路径：" + raw);
                continue;
            }
            if (part.equals("..")) throw new IOException("ZIP 中包含不安全的文件路径：" + raw);
            if (part.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 255)
                throw new IOException("ZIP 文件名部分超过安全长度限制：" + raw);
            for (int i = 0; i < part.length(); i++) if (part.charAt(i) < 0x20 || part.charAt(i) == 0x7f)
                throw new IOException("ZIP 文件路径包含控制字符");
            if (clean.length() > 0) clean.append('/');
            clean.append(part);
        }
        if (clean.length() == 0) {
            if (directory) return "";   // harmless root markers such as ./ are common in ZIPs created on desktop systems
            throw new IOException("ZIP 中包含空白或无效的文件路径");
        }
        return clean.toString();
    }

}
