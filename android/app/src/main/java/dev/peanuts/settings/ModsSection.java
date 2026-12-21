package dev.peanuts.settings;

import dev.peanuts.ui.UiZh;
import android.app.Activity;
import android.app.AlertDialog;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import dev.peanuts.build.BuildListener;
import dev.peanuts.build.ModBuild;
import dev.peanuts.build.ModBuildPipeline;
import dev.peanuts.build.ModBuildRequest;
import dev.peanuts.build.ModdedBuild;
import dev.peanuts.mods.ModAddedTime;
import dev.peanuts.mods.GameBananaTranslator;
import dev.peanuts.mods.ModImportUi;
import dev.peanuts.mods.ModRuntime;
import dev.peanuts.mods.ModStore;
import dev.peanuts.mods.ModProfiles;
import dev.peanuts.mods.ModConflicts;
import dev.peanuts.mods.ModMerger;
import dev.peanuts.ui.LibrarySettings;
import dev.peanuts.ui.PUi;

/**
 * The Mods section of a game's settings page (GameSettings.build, the Game tab, above Companion; HOOKS.md): one responsive card per installed mod with its
 * source name, explicit enabled/readiness labels, a switch and an overflow menu for deletion. Enabled mods remain visible,
 * disabled mods are grouped and folded by default. "Change order" below two or more, then "Install mod…" (a folder or a zip: dev.peanuts.mods.ModImportUi).
 * A game that is not built has one row that says so: a mod is checked against the pack's build IDs when it is installed, and a
 * code mod is built from the pack. Local files only, never a catalog and never a download (DESIGN-MODS.md: a mod is someone else's edit of the game).
 * <p>
 * Files and cheats apply on the normal build (dev.peanuts.mods.ModRuntime, at the game's start). Code (exefs, IPS patches) needs a build of its own, a variant
 * pack beside the normal one (ModStore.variantId: one per set of enabled code mods). A mod is on when it is installed, and that build starts by itself when a set of code mods
 * that is on has none ({@link #autoBuild}); the section's "Build with mods" is for a failed one and for a rebuild. The normal build is never
 * changed. Every start of the game (the page's Play, Home, a shortcut, a frontend: all go through MainActivity.launch) asks {@link #packToPlay} for the pack:
 * the variant's while code mods are on and their build is ready, the normal one when no code mod is on. While code mods are on and their build is not ready,
 * no start takes the normal pack: Play says when the build is ready and offers Play without mods only after a warning (issue #514: the game without its code
 * mods wrote over the modded game's save at its start). So a mod that is on plays, and one that is off or deleted does not.
 * <p>
 * The page is built again after a choice of another row, and a pick, an import or a build outlives that: what is in progress is kept per process (PICK, IMPORT,
 * BUILD, FAILED), and whichever section shows now ({@link #current}) is the one told to render again.
 */
public final class ModsSection {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** The section on the page now: the one an import's or a build's news is rendered into (null: none shows) */
    private static ModsSection current;
    /** The section "Install mod…" was tapped in, for the picker's result (LibrarySettings.result): the game the pick was for, whatever the page shows by then */
    private static ModsSection pickFor;
    /** The import or the build with mods in progress: the game's title ID and its line; null: none */
    private static String importTitle, buildTitle, buildText;
    private static CharSequence importText;
    private static String buildVariant;   // the variant buildTitle is being built as: another set of the same game's code mods waits for it as another game's does
    private static long buildSince;       // when that build started (SystemClock.elapsedRealtime) and how far it is, -1: no percent yet: Play's question says when it is ready (waitText)
    private static int buildPct = -1;
    /** The one build with mods that waits to start by itself ({@link #autoBuild}): its game's section and its variant; null: none. Not kept over a restart of the app */
    private static ModsSection waiting;
    private static String waitingVariant;
    private static String deleteTitle, deleteName, deleteText;   // a mod being deleted (one at a time, as an import): its game, its name and how far it is
    private static int deletePct = -1;
    /** Variant ID → why its build failed, until it is started again */
    private static final Map<String, String> FAILED = new HashMap<>();

    private final Activity a;
    private final SectionUi ui;
    private final String titleId, gameName;
    private final File game, pack, home;   // the dump folder or .nup, its pack (null: not built), and the game's folder the mods are in (ModRuntime.home, as GameActivity finds it)
    private final LinearLayout body;
    private boolean showDisabledMods;
    private final Map<String, String> translatedModNames = new HashMap<>();
    private final Set<String> requestedModTranslations = new HashSet<>();
    /** Run when a mod was installed or deleted (Mods & Cheats builds its page again: its Mods count); null: nothing to tell */
    public static Runnable listChanged;
    private boolean ownInstall = true;   // its own "Install mod…" button: off on Mods & Cheats, whose Add installs a mod (dev.peanuts.mods.CheatImportUi)

    /**
     * The section. gameDir and packDir are the game's entry in upstream's list (Game.gameDir, Game.packDir).
     */
    public static View view(Activity a, String titleId, String gameName, String gameDir, String packDir) { return view(a, titleId, gameName, gameDir, packDir, true); }

    /** The section; install: with its own "Install mod…" (Mods & Cheats has Add instead) */
    public static View view(Activity a, String titleId, String gameName, String gameDir, String packDir, boolean install) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        SectionUi ui = new SectionUi(a);
        box.addView(ui.section("模组"), SectionUi.lp(0, 12));
        ModsSection s = new ModsSection(a, ui, titleId, gameName, gameDir, packDir);
        s.ownInstall = install;
        box.addView(s.body, SectionUi.lp(0, 0));
        current = s;
        // the page left, or built again: this section's views are gone, so nothing more is rendered into them (a newer section has taken current by then)
        box.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) { if (current == s) current = null; }
        });
        s.checkKits();
        s.autoBuild();   // renders; and a build with mods that is due (the game was built again, the app started again while one waited) starts
        s.offerConvert();
        return box;
    }

    private ModsSection(Activity a, SectionUi ui, String titleId, String gameName, String gameDir, String packDir) {
        this.a = a; this.ui = ui; this.titleId = titleId; this.gameName = gameName;
        game = gameDir == null || gameDir.isEmpty() ? null : new File(gameDir);
        File listed = packDir == null || packDir.isEmpty() ? null : new File(packDir), p = normalPack(a, titleId, listed);
        if (p != null && !p.equals(listed)) repairEntry(a.getApplicationContext(), titleId, gameName, gameDir, p);
        pack = p != null && new File(p, "pack.tsv").isFile() ? p : null;
        home = pack == null ? null : ModRuntime.home(a, titleId, game, p.getParentFile());
        body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
    }

    /**
     * The game page's Mods & Cheats row (dev.peanuts.mods.CheatsPage.entry), where this section was: a build with mods that is due starts as when the section
     * showed there ({@link #autoBuild}); nothing is rendered
     */
    public static void due(Activity a, String titleId, String gameName, String gameDir, String packDir) {
        ModsSection s = new ModsSection(a, new SectionUi(a), titleId, gameName, gameDir, packDir);
        if (current == null || !current.titleId.equals(titleId)) s.autoBuild();
    }

    /** Mods & Cheats' Add, for a pick that is a mod (romfs, exefs folders): installed as Install mod… installs, into the section on screen; false when none shows */
    public static boolean installPicked(Activity a, Uri u, String displayName, boolean folder) {
        if (current == null || current.home == null || importTitle != null) return false;
        pickFor = current;
        if (folder) pickedFolder(a, u); else pickedZip(a, u, displayName);
        return true;
    }

    /**
     * The pack a start of this game uses (MainActivity.launch's PEANUTS hook): the variant's when code mods are on and their build is ready, else packDir as it
     * is. With code mods on and no build of them that can be played, notBuilt (may be null) is run: the launcher then does not start the game's own pack but
     * asks ({@link #waitText}; issue #514: the game without its code mods wrote over the modded game's save at its start). Anything unreadable: packDir
     */
    public static String packToPlay(android.content.Context c, String titleId, String gameDir, String packDir, Runnable notBuilt) {
        try {
            File p = normalPack(c, titleId, packDir == null || packDir.isEmpty() ? null : new File(packDir));
            if (p == null || !new File(p, "pack.tsv").isFile()) return packDir;
            packDir = p.getPath();   // the game's own pack, also when the list's entry named a variant's (normalPack)
            File game = gameDir == null || gameDir.isEmpty() ? null : new File(gameDir);
            File home = ModRuntime.home(c, titleId, game, p.getParentFile());
            List<ModStore.Mod> codeMods = ModStore.enabledCodeMods(ModRuntime.mods(home, titleId));
            if (codeMods.isEmpty()) return packDir;
            String variantId = ModStore.variantId(titleId, codeMods);
            if (variantId == null) return packDir;
            File variantPack = dev.nxnative.android.AppStorage.pack(c, variantId);
            // a build of this very variant that is still running (its last module key is written before its shaders, game.tsv and mark): not ready, so Play
            // waits for it instead of starting a pack that is still being written (#514, found on the Thor)
            boolean running = variantId.equals(buildVariant);
            if (!running && variantProblem(c, titleId, p, variantPack) == null) return variantPack.getPath();
            if (notBuilt != null) notBuilt.run();
        } catch (RuntimeException e) {
            android.util.Log.w("peanuts", "mods: the pack to play: " + e);
        }
        return packDir;
    }

    /**
     * Whether a start of this game runs with code mods on (issue #514, owner 2026-11-26: only such games get the backup before the first start of a new build,
     * SaveStore.beforeNewBuild): the pack is a build with mods, or code mods are enabled for the game (Play without mods starts its own pack). Unreadable: false
     */
    public static boolean codeModsOn(android.content.Context c, String titleId, File gameDir, File packDir) {
        try {
            if (packDir != null && ModdedBuild.isVariantPack(packDir)) return true;
            File p = normalPack(c, titleId, packDir);
            if (p == null) return false;
            return !ModStore.enabledCodeMods(ModRuntime.mods(ModRuntime.home(c, titleId, gameDir, p.getParentFile()), titleId)).isEmpty();
        } catch (RuntimeException e) {
            android.util.Log.w("peanuts", "mods: code mods on: " + e);
            return false;
        }
    }

    /**
     * Play's question while this game's code mods are on and their build with mods cannot be played (issue #514; ModdedBuild.waitText): how far the build is
     * and when it should be ready, that it waits, or why it failed. stale: there is a build, of another version of the app or the game. Called after {@link #due},
     * which starts the build when it is due, so a Play right after an app update starts the build that the game's page would have started
     */
    public static String waitText(String titleId, String name, boolean stale) {
        String prefix = titleId.toUpperCase(java.util.Locale.ROOT) + "-mod-", failed = null;
        for (Map.Entry<String, String> e : FAILED.entrySet()) if (e.getKey().startsWith(prefix)) failed = e.getValue();
        boolean mine = titleId.equals(buildTitle), waits = waiting != null && titleId.equals(waiting.titleId);
        return ModdedBuild.waitText(name, stale, mine ? Math.max(0, buildPct) : -1, mine ? android.os.SystemClock.elapsedRealtime() - buildSince : 0, waits, failed);
    }

    /**
     * Whether a stale variant pack already exists on disk (pack.tsv present even though {@link #variantProblem} rejected it), so Play's wait dialog
     * says it was built for another app or game version.
     */
    public static boolean variantBuilt(android.content.Context c, String titleId, String gameDir, String packDir) {
        try {
            File p = normalPack(c, titleId, packDir == null || packDir.isEmpty() ? null : new File(packDir));
            if (p == null || !new File(p, "pack.tsv").isFile()) return false;
            File game = gameDir == null || gameDir.isEmpty() ? null : new File(gameDir);
            File home = ModRuntime.home(c, titleId, game, p.getParentFile());
            String variantId = ModStore.variantId(titleId, ModStore.enabledCodeMods(ModRuntime.mods(home, titleId)));
            return variantId != null && new File(dev.nxnative.android.AppStorage.pack(c, variantId), "pack.tsv").isFile();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Why a start cannot take the variant's pack, null when it can: there is none, its build did not finish (ModdedBuild.variantProblem), its own profile
     * is of another version of the app ({@link #staleProfile}), or its rewriter/mod-patcher tools or game build are out of date. Play then waits for the build
     * with mods (waitText); "Build with mods" says why
     */
    private static String variantProblem(android.content.Context c, String titleId, File normalPack, File variantPack) {
        String why = ModdedBuild.variantProblem(variantPack);
        if (why == null && staleProfile(c, titleId, variantPack)) why = "其由其他版本应用构建";
        String stale = why == null ? dev.nxnative.android.GameFilesBridge.variantStale(c, titleId, normalPack, variantPack) : null;
        if (stale != null) why = stale;
        // The shader library this app's host loads (Pack.libraryOf): the game's own pack has it and the variant, which copies the game's at its build, has not.
        // The launcher then starts its shader update for the pack it is about to play, a job of the game itself on the variant's folder
        String lib = "shaders/v-" + dev.nxnative.android.BuildConfig.NX_DMSH_VK_CHAIN + "/dmsh_vk.lib";
        if (why == null && normalPack != null && new File(normalPack, lib).isFile() && !new File(variantPack, lib).isFile()) why = "其着色器来自其他版本应用";
        return why;
    }

    /**
     * The game's own pack for the pack folder the launcher's list has for it. That is the same folder, except when the list's entry names a build with mods
     * (ModdedBuild.isVariantPack): the launcher's panel once put a finished variant's pack into the list as the game's (Ondevice.Panel.onMessage, which no
     * longer does), and this section then planned from the variant's pack.tsv and, once the mod was deleted and the variant with it, read "Cannot build with
     * mods: no module list" with the game's own pack in its place all along. Then: the pack beside the variant (ModdedBuild.normalPackBeside), else where the
     * app keeps the game's (AppStorage.pack); null when neither is a pack (the game is to be built first)
     */
    private static File normalPack(android.content.Context c, String titleId, File listed) {
        if (listed == null || !ModdedBuild.isVariantPack(listed)) return listed;
        for (File f : new File[] {ModdedBuild.normalPackBeside(listed), dev.nxnative.android.AppStorage.pack(c, titleId)})
            if (f != null && new File(f, "pack.tsv").isFile() && !ModdedBuild.isVariantPack(f)) {
                android.util.Log.w("peanuts", "mods: " + titleId + ": the game list names a build with mods as the game's pack (" + listed + "); the game's own is " + f);
                return f;
            }
        android.util.Log.w("peanuts", "mods: " + titleId + ": the game list names a build with mods as the game's pack (" + listed + "), and the game's own pack was not found");
        return null;
    }

    /** Puts the game's own pack back into the launcher's list (upstream's Game.put, which replaces the game's entry and keeps its place; not public: reflection,
     *  as dev.peanuts.ui.Upstream.addToList). Off the main thread: it reads the dumps' build keys. Quiet: the section works from the right pack either way */
    private static void repairEntry(android.content.Context c, String titleId, String name, String gameDir, File pack) {
        if (gameDir == null || gameDir.isEmpty()) return;
        new Thread(() -> {
            try {
                Class<?> k = Class.forName("dev.nxnative.android.Game");
                java.lang.reflect.Constructor<?> ctor = k.getDeclaredConstructor(String.class, String.class, String.class, String.class);
                ctor.setAccessible(true);
                java.lang.reflect.Method put = k.getDeclaredMethod("put", android.content.Context.class, k);
                put.setAccessible(true);
                put.invoke(null, c, ctor.newInstance(titleId, name, gameDir, pack.getPath()));
                android.util.Log.i("peanuts", "mods: " + titleId + ": the game list has the game's own pack again (" + pack + ")");
            } catch (ReflectiveOperationException | RuntimeException e) {
                android.util.Log.w("peanuts", "mods: " + titleId + ": the game list could not be put right: " + e);
            }
        }, "peanuts-mod-list").start();
    }

    /**
     * Whether the variant's own profile (profile.bin beside its pack: scripts/pack_android.py writes one for a build that adds a module or has its own memory
     * numbers, and the host reads it in place of the app's, dev.peanuts.build.GenericProfile) is of another schema than this app's profile of the game: their
     * first eight bytes, the magic and the schema version. An update of the app that changes the schema left the variant with a profile the host refuses at
     * the game's start ("schema version does not match"), until its mods were built again. Without a profile of its own, or without the app's to compare: no
     */
    private static boolean staleProfile(android.content.Context c, String titleId, File variantPack) {
        File own = new File(variantPack, "profile.bin");
        if (!own.isFile()) return false;
        byte[] a = new byte[8], b = new byte[8];
        try (java.io.DataInputStream x = new java.io.DataInputStream(new java.io.FileInputStream(own));
             java.io.DataInputStream y = new java.io.DataInputStream(c.getAssets().open("profiles/" + titleId + ".profile.bin"))) {
            x.readFully(a);
            y.readFully(b);
            return !java.util.Arrays.equals(a, b);
        } catch (IOException e) {
            return false;
        }
    }

    private static void renderCurrent() { if (current != null) current.render(); }
    public static void refreshVisible() { renderCurrent(); }

    // ---- A code mod's build starts by itself: a mod that needs a build gets it when it is installed or switched, without a tap on the button ----

    /** What a build with mods must wait for: another one, a normal build of any game (one packer serves them all), or an install or a delete, whose files it reads */
    private static boolean busy() {
        return buildTitle != null || importTitle != null || deleteTitle != null || ModBuildPipeline.running() != 0 || dev.peanuts.build.BuildPipeline.busy();   // busy(): a game builds or waits in the build queue (issue #348): they share one packer
    }

    /** Whether the app shows now: Android refuses a foreground service (the build) started by an app in the background */
    private static boolean onScreen() {
        android.app.ActivityManager.RunningAppProcessInfo i = new android.app.ActivityManager.RunningAppProcessInfo();
        android.app.ActivityManager.getMyMemoryState(i);
        return i.importance <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE;
    }

    /**
     * Starts the build with mods of the code mods that are on when it is due (ModdedBuild.autoBuild: buildable, not ready, not failed, not being built), as a tap
     * on the button would, or notes it as waiting when something else must end first; then renders the section on screen. Called where the answer can change:
     * the page opens ({@link #view}), a mod was installed, a code mod's switch was flipped, the code mods' order changed, a code mod was deleted, and for the waiting one when a build with
     * mods, an install or a delete ends and every five seconds while it waits ({@link #poll}: a normal build's end is not told to this class). One build waits at
     * a time: a second game's takes the place, and the first is started when its page is opened again. Main thread; reads the mods' manifests, as render does
     */
    private void autoBuild() {
        if (home == null) { renderCurrent(); return; }
        if (waiting != null && waiting.titleId.equals(titleId)) { waiting = null; waitingVariant = null; }   // decided again below
        List<ModStore.Mod> mods = ModRuntime.mods(home, titleId);
        Variant v = ModStore.needsBuild(mods) ? variant(mods) : null;
        boolean buildable = v != null && v.stopTitle == null;
        String due = ModdedBuild.autoBuild(buildable, buildable && v.problem == null, buildable && FAILED.containsKey(v.id),
                buildable && titleId.equals(buildTitle) && v.id.equals(buildVariant), busy() || !onScreen());
        if (due.equals(ModdedBuild.AUTO_START)) { startBuild(v.id, v.pack, v.plan); return; }
        if (due.equals(ModdedBuild.AUTO_WAIT)) {
            waiting = this; waitingVariant = v.id;
            MAIN.removeCallbacks(POLL);
            MAIN.postDelayed(POLL, 5000);
        }
        renderCurrent();
    }

    private static final Runnable POLL = ModsSection::poll;

    /** The waiting build's next try: at once when nothing is in its way, else in five seconds */
    private static void poll() {
        MAIN.removeCallbacks(POLL);
        ModsSection w = waiting;
        if (w == null) return;
        if (busy() || !onScreen()) MAIN.postDelayed(POLL, 5000);
        else w.autoBuild();
    }

    /** A game's failed builds with mods are forgotten when its code mods change (installed, switched, reordered, deleted): the next build is of other mods, or a new try */
    private static void forget(String titleId) {
        String prefix = titleId.toUpperCase(java.util.Locale.ROOT) + "-mod-";
        FAILED.keySet().removeIf(id -> id.startsWith(prefix));
    }

    /** Builds the rows again from what is on disk (the mods' folders and manifests are small: read here, as the Companion row reads its package) */
    private void render() {
        body.removeAllViews();
        if (home == null) {
            View row = icon(ui.setting("", "模组", "请先构建游戏", null), "mods");
            row.setEnabled(false);
            row.setAlpha(0.5f);
            body.addView(row, SectionUi.lp(0, 0));
            return;
        }
        List<ModStore.Mod> mods = ModRuntime.mods(home, titleId);
        boolean deleting = titleId.equals(deleteTitle), importing = titleId.equals(importTitle) || deleting;   // either: list interactions and the overflow menu wait
        profileControls(importing);
        // what an install or a delete left when the app ended in the middle of it: once per run, and never while one goes on (its folders are what a sweep looks for)
        if (deleteTitle == null && importTitle == null && SWEPT.add(home.getPath())) {
            android.content.Context app = a.getApplicationContext();
            File root = ModRuntime.modsRoot(home);
            new Thread(() -> { ModStore.sweepDeleted(root, titleId); if (mergeCopies(app, root, titleId)) MAIN.post(() -> { renderCurrent(); if (listChanged != null) listChanged.run(); }); }, "peanuts-mod-sweep").start();
        }
        if (importTitle == null && SWEPT.add("the app's cache")) ModImportUi.sweepStaging(a);
        if (mods.isEmpty() && !importing) body.addView(icon(ui.setting("", "尚未安装模组", "可从本设备安装文件、金手指或代码模组", null), "mods"), SectionUi.lp(0, 0));
        boolean built = false;   // whether the currently enabled code mods have a playable build
        if (ModStore.needsBuild(mods)) { try { Variant v = variant(mods); built = v.stopTitle == null && v.problem == null; } catch (RuntimeException e) { built = false; } }
        List<ModStore.Mod> enabledMods = new ArrayList<>(), disabledMods = new ArrayList<>();
        for (ModStore.Mod m : mods) (m.enabled ? enabledMods : disabledMods).add(m);   // stable subsequences preserve the existing global priority order
        if (!enabledMods.isEmpty()) {
            body.addView(modGroupHeader("已启用", enabledMods.size(), true, null), SectionUi.lp(0, 8));
            appendModRows(enabledMods, !importing, built);
        } else if (!disabledMods.isEmpty()) {
            body.addView(icon(ui.setting("", "暂无已启用模组", "展开下方“未启用”分组即可选择模组", null), "mods"), SectionUi.lp(0, 0));
        }
        if (!disabledMods.isEmpty()) {
            body.addView(modGroupHeader("未启用", disabledMods.size(), false, v -> {
                showDisabledMods = !showDisabledMods;
                renderCurrent();
            }), SectionUi.lp(0, 8));
            if (showDisabledMods) appendModRows(disabledMods, !importing, built);
        }
        View get = dev.peanuts.ui.ModCatalogUi.row(a, (value, tap) -> icon(ui.setting("", "Get mods", value, tap), "download"), titleId, gameName, game == null ? null : game.getPath(),
                pack.getPath(), ModStore.gameDir(ModRuntime.modsRoot(home), titleId), importTitle == null && deleteTitle == null);   // keep the existing catalog entry
        if (get != null) body.addView(get, SectionUi.lp(0, 0));
        if (titleId.equals(importTitle)) body.addView(changeName == null ? ui.setting("📥", "正在安装模组", importText, null)
                : icon(ui.setting("", changeName, importText, null), "kit"), SectionUi.lp(0, 0));
        if (deleting) body.addView(ui.setting("🗑", "正在删除 " + deleteName, deleteText + " 安装、开关切换和“含模组构建”将在删除完成后可用。", null), SectionUi.lp(0, 0));
        if (!mods.isEmpty()) {
            LinearLayout tools = SectionUi.buttons(a);
            if (mods.size() > 1) SectionUi.add(tools, ui.button("调整优先级", SectionUi.QUIET, v -> orderSheet()), importTitle == null && deleteTitle == null);
            SectionUi.add(tools, ui.button("检查冲突", SectionUi.QUIET, v -> showConflicts(mods)), importTitle == null && deleteTitle == null);
            body.addView(tools, SectionUi.lp(0, 0));
            LinearLayout author = SectionUi.buttons(a);
            SectionUi.add(author, ui.button("模组作者工具", SectionUi.QUIET, v -> ModAuthorUi.open(a, titleId, home, mods)), importTitle == null && deleteTitle == null);
            body.addView(author, SectionUi.lp(0, 0));
        }
        if (ModStore.needsBuild(mods)) buildRows(mods);
        if (!ownInstall) return;
        LinearLayout buttons = SectionUi.buttons(a);
        SectionUi.add(buttons, ui.button("安装模组…", SectionUi.PRIMARY, v -> install()), importTitle == null && deleteTitle == null);   // one import or delete at a time: its line is one field
        body.addView(buttons, SectionUi.lp(0, 4));
    }

    /** A clearly labeled count row; disabled mods are a muted, explicitly named group rather than a gray switch alone. */
    private View modGroupHeader(String label, int count, boolean enabledGroup, View.OnClickListener click) {
        int surface = enabledGroup ? dev.nxnative.android.R.color.bn_mod_enabled_tint : dev.nxnative.android.R.color.bn_mod_disabled_tint;
        int ink = enabledGroup ? dev.nxnative.android.R.color.bn_leaf : dev.nxnative.android.R.color.bn_text_2;
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int horizontal = dev.peanuts.ui.PUi.dp(a, 12), vertical = dev.peanuts.ui.PUi.dp(a, 9);
        row.setPadding(horizontal, vertical, horizontal, vertical);
        row.setMinimumHeight(dev.peanuts.ui.PUi.dp(a, 44));
        row.setBackground(dev.peanuts.ui.PUi.ripple(a, dev.peanuts.ui.PUi.round(
                dev.peanuts.ui.PUi.col(a, surface), dev.peanuts.ui.PUi.dp(a, 14), 0, 0)));
        TextView marker = dev.peanuts.ui.PUi.text(a, enabledGroup ? "✓" : "○", 15, ink, 800);
        marker.setGravity(Gravity.CENTER);
        marker.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(marker, new LinearLayout.LayoutParams(dev.peanuts.ui.PUi.dp(a, 24), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView title = dev.peanuts.ui.PUi.text(a, label, 15, dev.nxnative.android.R.color.bn_text, 700);
        title.setAccessibilityHeading(true);
        row.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView number = dev.peanuts.ui.PUi.small(a, String.valueOf(count));
        number.setGravity(Gravity.CENTER);
        number.setMinWidth(dev.peanuts.ui.PUi.dp(a, 28));
        number.setPadding(dev.peanuts.ui.PUi.dp(a, 8), dev.peanuts.ui.PUi.dp(a, 3), dev.peanuts.ui.PUi.dp(a, 8), dev.peanuts.ui.PUi.dp(a, 3));
        number.setBackground(dev.peanuts.ui.PUi.round(dev.peanuts.ui.PUi.col(a, dev.nxnative.android.R.color.bn_card), dev.peanuts.ui.PUi.dp(a, 999), 0, 0));
        LinearLayout.LayoutParams numberParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        numberParams.leftMargin = dev.peanuts.ui.PUi.dp(a, 4);
        row.addView(number, numberParams);
        if (click != null) {
            TextView action = dev.peanuts.ui.PUi.small(a, showDisabledMods ? "收起⌃" : "展开⌄");
            action.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
            action.setPadding(dev.peanuts.ui.PUi.dp(a, 8), 0, 0, 0);
            row.addView(action, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            row.setContentDescription(label + "模组，共 " + count + " 个，" + (showDisabledMods ? "已展开，点按收起" : "已折叠，点按展开"));
            row.setOnClickListener(dev.peanuts.ui.Feel.row(click));
            row.setClickable(true);
            row.setFocusable(true);
        } else {
            row.setContentDescription(label + "模组，共 " + count + " 个");
        }
        return row;
    }

    /** A short, always textual status label; color is an additional cue, never the only cue. */
    private TextView modBadge(String label, int surface, int ink) {
        TextView badge = dev.peanuts.ui.PUi.text(a, label, 12, ink, 700);
        badge.setIncludeFontPadding(false);
        badge.setSingleLine(true);
        badge.setEllipsize(TextUtils.TruncateAt.END);
        badge.setGravity(Gravity.CENTER_VERTICAL);
        int h = dev.peanuts.ui.PUi.dp(a, 9), v = dev.peanuts.ui.PUi.dp(a, 5);
        badge.setPadding(h, v, h, v);
        badge.setMinHeight(dev.peanuts.ui.PUi.dp(a, 28));
        badge.setBackground(dev.peanuts.ui.PUi.round(dev.peanuts.ui.PUi.col(a, surface), dev.peanuts.ui.PUi.dp(a, 999), 0, 0));
        badge.setContentDescription(label);
        return badge;
    }

    /** Renders one stable subsequence of the mods without changing their persisted priority values. */
    private void appendModRows(List<ModStore.Mod> mods, boolean interactive, boolean built) {
        for (ModStore.Mod m : mods) {
            boolean raw = dev.peanuts.ui.ModKitUi.convertible(a, titleId, m) != null;   // added as it is, made for another version of the game
            body.addView(modRow(m, localizedName(m), interactive, raw, built), SectionUi.lp(8, 0));
            View kit = dev.peanuts.ui.ModKitUi.row(a, (value, tap) -> icon(ui.setting("", "模组套件", value, tap), "kit"), titleId, m, interactive, new dev.peanuts.ui.ModKitUi.Actions() {   // its mod kit, and What's new
                @Override public void change(dev.peanuts.build.ModKits.Kit k) { changeKit(m, k); }
                @Override public void convert(dev.peanuts.build.ModKits.Mod of) { askConvert(m, of, null); }
                @Override public void again(dev.peanuts.build.ModKits.Mod of) { askAgain(of); }
            });
            if (kit != null) body.addView(kit, SectionUi.lp(0, 0));
        }
    }

    /** Current profile and small management controls; all state lives beside the mod manifests, not in copies of the mod trees. */
    private String localizedName(ModStore.Mod mod) {
        String original = mod.name == null ? mod.dir.getName() : mod.name;
        String key = mod.dir.getName() + "\n" + original;
        String cached = translatedModNames.get(key);
        if (cached != null) return cached;
        if (requestedModTranslations.add(key)) GameBananaTranslator.translate(a, original, result -> {
            if (!result.translated || result.text == null || result.text.trim().isEmpty()) {
                android.util.Log.w("peanuts", "On-device mod-name translation unavailable; original retained");
                if (current == this && !a.isFinishing() && !a.isDestroyed())
                    Toast.makeText(a, "设备端翻译暂不可用，模组名称保留原文。", Toast.LENGTH_LONG).show();
                return;
            }
            translatedModNames.put(key, result.text);
            if (current == this && !a.isFinishing() && !a.isDestroyed()) renderCurrent();
        });
        return original;
    }

    private void profileControls(boolean locked) {
        try {
            ModProfiles.State state = ModProfiles.state(ModRuntime.modsRoot(home), titleId);
            ModProfiles.Profile active = state.active();
            String value = active == null ? "方案不可用" : active.name + " · " + state.profiles.size() + " 个方案 · " + active.modCount() + " 个记忆条目";
            View row = icon(ui.setting("📑", "模组方案", value, locked ? null : v -> profileSheet()), "mods");
            body.addView(row, SectionUi.lp(0, 0));
            LinearLayout buttons = SectionUi.buttons(a);
            SectionUi.add(buttons, ui.button("管理方案", SectionUi.QUIET, v -> profileSheet()), !locked);
            SectionUi.add(buttons, ui.button("新建方案", SectionUi.QUIET, v -> promptProfileName(null)), !locked);
            body.addView(buttons, SectionUi.lp(0, 0));
            if ("0100F2C0115B6000".equalsIgnoreCase(titleId)) {
                if ("0100F2C0115B6000".equalsIgnoreCase(titleId)) {
                    View online = ui.button("浏览 GameBanana", SectionUi.QUIET, v -> GameBananaUi.open(a, titleId, gameName));
                    online.setEnabled(!locked);
                    body.addView(online, SectionUi.lp(0, 0));
                }
                View optimizer = ui.button("TotK 优化器", SectionUi.QUIET, v -> dev.peanuts.settings.TotkOptimizerUi.open(a, home, titleId));
                optimizer.setEnabled(!locked);
                body.addView(optimizer, SectionUi.lp(0, 0));
                View troubleshoot = ui.button("TOTK 启动崩溃排查", SectionUi.QUIET, v -> totkTroubleshoot());
                troubleshoot.setEnabled(!locked);
                body.addView(troubleshoot, SectionUi.lp(0, 0));
            }

        } catch (IOException e) {
            body.addView(ui.setting("📑", "模组方案不可用", e.getMessage(), null), SectionUi.lp(0, 0));
        }
    }

    private void totkTroubleshoot() {
        String message = "这次崩溃发生在游戏启动阶段的模组代码路径；现有日志不足以证明是构建套件、翻译着色器还是 UltraCam 配置导致。\n\n"
                + "1. 先在本页关闭所有代码模组，再启动游戏。关闭代码模组会回到普通资源包，不会删除存档；不要在不同模组方案之间共用正在写入的存档。\n"
                + "2. 若仍崩溃，点下方打开存储清理，勾选“游戏临时文件”中的《王国之泪》项目并确认删除。它包含该游戏的临时数据/管线缓存，不会删除存档或资源包；首次重启可能重新编译着色器。\n"
                + "3. 之后在游戏页“构建”中重新构建普通资源包。若之前手动应用过 UltraCam 优化器，请打开优化器并使用“回退上次修改”；优化器不会在未点击“应用并保存”时自动改写 Main.ini。\n\n"
                + "如果关闭代码模组后普通资源包能启动，而模组包不能，请暂时停用导致问题的代码模组并重建模组包。清除缓存不能修复模组本身的代码缺陷。";
        new AlertDialog.Builder(a).setTitle("《塞尔达传说 王国之泪》启动排查")
                .setMessage(UiZh.text(message))
                .setPositiveButton("打开存储清理…", (d, w) -> {
                    if (a instanceof dev.nxnative.android.MainActivity)
                        dev.nxnative.android.StorageUi.dialog((dev.nxnative.android.MainActivity) a);
                    else Toast.makeText(a, "请从设置 › 存储中打开清理页面。", Toast.LENGTH_LONG).show();
                })
                .setNegativeButton("关闭", null).show();
    }

    private void profileSheet() {
        try {
            ModProfiles.State state = ModProfiles.state(ModRuntime.modsRoot(home), titleId);
            String[] labels = new String[state.profiles.size()];
            for (int i = 0; i < labels.length; i++) {
                ModProfiles.Profile p = state.profiles.get(i);
                labels[i] = (p.id.equals(state.activeId) ? "✓  " : "　") + p.name + "  ·  " + p.modCount() + " 个记忆条目";
            }
            AlertDialog dialog = new AlertDialog.Builder(a).setTitle("模组方案 · " + gameName).setItems(labels, (d, which) -> {
                if (which >= 0 && which < state.profiles.size()) profileActions(state.profiles.get(which).id);
            }).setPositiveButton("新建", null).setNegativeButton("关闭", null).create();
            dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                dialog.dismiss(); promptProfileName(null);
            }));
            dialog.show();
        } catch (IOException e) { profileError("读取方案失败", e); }
    }

    private void profileActions(String id) {
        try {
            ModProfiles.State state = ModProfiles.state(ModRuntime.modsRoot(home), titleId);
            ModProfiles.Profile selected = null;
            for (ModProfiles.Profile p : state.profiles) if (p.id.equals(id)) selected = p;
            if (selected == null) { profileError("方案不存在", new IOException("已被移除")); return; }
            boolean active = id.equals(state.activeId);
            List<String> actions = new ArrayList<>();
            if (!active) actions.add("切换到此方案");
            actions.add("重命名");
            if (state.profiles.size() > 1) actions.add("删除方案");
            String[] items = actions.toArray(new String[0]);
            String name = selected.name;
            new AlertDialog.Builder(a).setTitle((active ? "当前方案：" : "方案：") + name).setItems(items, (d, which) -> {
                if (which < 0 || which >= actions.size()) return;
                String action = actions.get(which);
                if (action.equals("切换到此方案")) activateProfile(id);
                else if (action.equals("重命名")) promptProfileName(id);
                else if (action.equals("删除方案")) confirmDeleteProfile(id, name);
            }).setNegativeButton("返回", (d, w) -> profileSheet()).show();
        } catch (IOException e) { profileError("读取方案失败", e); }
    }

    private void promptProfileName(String renameId) {
        android.widget.EditText input = new android.widget.EditText(a);
        input.setSingleLine(true);
        input.setHint(renameId == null ? "例如：低温省电" : "新的方案名称");
        input.setTextSize(16);
        if (renameId != null) {
            try {
                for (ModProfiles.Profile p : ModProfiles.state(ModRuntime.modsRoot(home), titleId).profiles)
                    if (p.id.equals(renameId)) input.setText(p.name);
            } catch (IOException ignored) {}
        }
        new AlertDialog.Builder(a).setTitle(renameId == null ? "新建模组方案" : "重命名方案").setView(input)
                .setPositiveButton(renameId == null ? "复制当前并创建" : "保存名称", dev.peanuts.ui.Feel.confirm((d, w) -> {
                    String value = input.getText().toString();
                    profileMutation("peanuts-profile-name", false, () -> {
                        if (renameId == null) ModProfiles.create(ModRuntime.modsRoot(home), titleId, value);
                        else ModProfiles.rename(ModRuntime.modsRoot(home), titleId, renameId, value);
                    });
                })).setNegativeButton("取消", null).show();
    }

    private void confirmDeleteProfile(String id, String name) {
        new AlertDialog.Builder(a).setTitle("删除方案？")
                .setMessage("将删除“" + name + "”的启用状态、顺序和选项记录。已安装模组及其大文件不会被删除。")
                .setPositiveButton("删除方案", dev.peanuts.ui.Feel.confirm((d, w) -> profileMutation("peanuts-profile-delete", true,
                        () -> ModProfiles.delete(ModRuntime.modsRoot(home), titleId, id))))
                .setNegativeButton("取消", null).show();
    }

    private void activateProfile(String id) {
        profileMutation("peanuts-profile-activate", true, () -> ModProfiles.activate(ModRuntime.modsRoot(home), titleId, id));
    }

    private interface ProfileWrite { void run() throws IOException; }

    /** Serialize the tiny sidecar update off the UI thread; when active can change, recalculate code-mod requirements and builds. */
    private void profileMutation(String threadName, boolean activeMayChange, ProfileWrite write) {
        String oldVariant = activeMayChange ? codeVariant() : null;
        new Thread(() -> {
            String error = null;
            try { write.run(); } catch (IOException | RuntimeException e) { error = e.getMessage() == null ? e.toString() : e.getMessage(); }
            final String ferror = error;
            final String nextVariant = activeMayChange && ferror == null ? codeVariant() : null;
            MAIN.post(() -> {
                if (ferror != null) { profileError("保存方案失败", new IOException(ferror)); return; }
                if (activeMayChange && !Objects.equals(oldVariant, nextVariant)) { forget(titleId); autoBuild(); }
                else renderCurrent();
            });
        }, threadName).start();
    }

    private String codeVariant() {
        try { return ModStore.variantId(titleId, ModStore.enabledCodeMods(ModRuntime.mods(home, titleId))); }
        catch (RuntimeException e) { return null; }
    }

    private void profileError(String title, IOException e) {
        Toast.makeText(a, title + "：" + e.getMessage(), Toast.LENGTH_LONG).show();
        renderCurrent();
    }

    private void showConflicts(List<ModStore.Mod> mods) {
        List<ModStore.Mod> snapshot = new ArrayList<>(mods);
        Toast.makeText(a, "正在检查已启用模组的文件路径…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            ModConflicts.Report report = ModConflicts.scan(snapshot);
            ModMerger.Preview preview = ModMerger.preview(titleId, snapshot, report);
            StringBuilder text = new StringBuilder(report.summary(80));
            if (!preview.refused.isEmpty()) {
                text.append("\n\nINI 合并拒绝项（格式不明、非 UTF-8、过大或语法不受支持）：");
                for (int i = 0; i < Math.min(8, preview.refused.size()); i++) text.append("\n• ").append(preview.refused.get(i));
                if (preview.refused.size() > 8) text.append("\n另有 ").append(preview.refused.size() - 8).append(" 项拒绝。");
            }
            if ("0100F2C0115B6000".equalsIgnoreCase(titleId))
                text.append("\n\n合并范围仅限 RomFS .ini；其他 RomFS、ExeFS、DLC、SD 卡、金手指及补丁冲突只报告，不自动合并。");
            else
                text.append("\n\n此游戏仅进行通用冲突报告；受限 INI 合并和 TK 优化器目前仅支持《王国之泪》，不会套用到其他游戏。");
            String message = text.toString();
            MAIN.post(() -> {
                if (a.isFinishing() || a.isDestroyed()) return;
                AlertDialog.Builder builder = new AlertDialog.Builder(a).setTitle("模组路径冲突").setMessage(message).setPositiveButton("确定", null);
                if (!preview.supported.isEmpty()) builder.setNeutralButton("受限 INI 合并…", null);
                AlertDialog dialog = builder.create();
                if (!preview.supported.isEmpty()) dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                    dialog.dismiss(); showMergeCandidates(preview.supported);
                }));
                dialog.show();
            });
        }, "peanuts-mod-conflicts").start();
    }

    private void showMergeCandidates(List<ModMerger.Candidate> candidates) {
        String[] items = new String[candidates.size()];
        for (int i = 0; i < items.length; i++) {
            ModMerger.Candidate c = candidates.get(i);
            items[i] = c.virtualPath + " · " + c.sourceNames.size() + " 个来源 · " + c.conflictingKeys + " 个重复键";
        }
        new AlertDialog.Builder(a).setTitle("可安全合并的 INI 文件").setItems(items, (d, which) -> {
            if (which >= 0 && which < candidates.size()) confirmIniMerge(candidates.get(which));
        }).setNegativeButton("取消", null).show();
    }

    private void confirmIniMerge(ModMerger.Candidate candidate) {
        StringBuilder detail = new StringBuilder(candidate.virtualPath).append("\n来源（当前优先级从高到低）：");
        for (int i = 0; i < candidate.sourceNames.size(); i++) detail.append("\n").append(i + 1).append(". ").append(candidate.sourceNames.get(i));
        detail.append("\n\n只合并严格 UTF-8 INI 的 section/key=value；同键由较高优先级来源胜出。未知语法和二进制格式不作合并。\n\n将创建一个置于最高优先级并启用的独立生成模组；源模组文件不修改。要撤销，可在模组列表停用或删除该生成模组；完整来源与决策写入 merge.log。");
        new AlertDialog.Builder(a).setTitle("确认生成合并模组？").setMessage(detail.toString())
                .setPositiveButton("创建并启用", dev.peanuts.ui.Feel.confirm((d, w) -> {
                    new Thread(() -> {
                        String made = null, error = null;
                        try { made = ModMerger.install(ModRuntime.modsRoot(home), titleId, candidate); }
                        catch (IOException | RuntimeException e) { error = e.getMessage() == null ? e.toString() : e.getMessage(); }
                        String name = made, failure = error;
                        MAIN.post(() -> {
                            if (failure != null) Toast.makeText(a, "合并未完成：" + failure, Toast.LENGTH_LONG).show();
                            else {
                                Toast.makeText(a, "已创建并启用“" + name + "”；原模组未改动。", Toast.LENGTH_LONG).show();
                                if (listChanged != null) listChanged.run();
                            }
                            renderCurrent();
                        });
                    }, "peanuts-mod-merge").start();
                })).setNegativeButton("取消", null).show();
    }

    /** A mod card gives its name the full first line; state, readiness, metadata and controls live below it. */
    private View modRow(ModStore.Mod m, String displayName, boolean interactive, boolean raw, boolean built) {
        String original = m.name == null || m.name.trim().isEmpty() ? m.dir.getName() : m.name;
        boolean translated = !Objects.equals(displayName, original);
        int pad = dev.peanuts.ui.PUi.dp(a, 12);
        int radius = dev.peanuts.ui.PUi.dp(a, 16);
        int surface = m.enabled ? dev.nxnative.android.R.color.bn_card : dev.nxnative.android.R.color.bn_mod_disabled_tint;

        LinearLayout item = new LinearLayout(a);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setPadding(pad, dev.peanuts.ui.PUi.dp(a, 10), pad, dev.peanuts.ui.PUi.dp(a, 10));
        item.setBackground(dev.peanuts.ui.PUi.ripple(a, dev.peanuts.ui.PUi.round(
                dev.peanuts.ui.PUi.col(a, surface), radius,
                dev.peanuts.ui.PUi.col(a, dev.nxnative.android.R.color.bn_card_stroke), dev.peanuts.ui.PUi.dp(a, 1))));
        item.setClickable(true);
        item.setFocusable(true);

        LinearLayout heading = new LinearLayout(a);
        heading.setOrientation(LinearLayout.HORIZONTAL);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView tile = dev.peanuts.ui.PUi.text(a, m.hasCode() ? "⚙️" : "🧩", 18, dev.nxnative.android.R.color.bn_text, 400);
        tile.setGravity(Gravity.CENTER);
        tile.setIncludeFontPadding(false);
        tile.setBackground(dev.peanuts.ui.PUi.round(dev.peanuts.ui.PUi.col(a, dev.nxnative.android.R.color.bn_tint), dev.peanuts.ui.PUi.dp(a, 12), 0, 0));
        LinearLayout.LayoutParams tileParams = new LinearLayout.LayoutParams(dev.peanuts.ui.PUi.dp(a, 40), dev.peanuts.ui.PUi.dp(a, 40));
        heading.addView(tile, tileParams);
        dev.peanuts.ui.Icons.tile(tile, m.hasCode() ? "build" : "mods");

        LinearLayout names = new LinearLayout(a);
        names.setOrientation(LinearLayout.VERTICAL);
        names.setPadding(dev.peanuts.ui.PUi.dp(a, 10), 0, dev.peanuts.ui.PUi.dp(a, 4), 0);
        LinearLayout.LayoutParams namesParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        heading.addView(names, namesParams);
        TextView title = dev.peanuts.ui.PUi.text(a, displayName, 16, dev.nxnative.android.R.color.bn_text, 700);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setContentDescription(displayName);
        names.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (translated) {
            TextView source = dev.peanuts.ui.PUi.small(a, "原名：" + original);
            source.setSingleLine(true);
            source.setEllipsize(TextUtils.TruncateAt.END);
            source.setContentDescription("原名：" + original);
            LinearLayout.LayoutParams sourceParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sourceParams.topMargin = dev.peanuts.ui.PUi.dp(a, 2);
            names.addView(source, sourceParams);
        }
        View more = dev.peanuts.ui.PUi.more(a, "更多操作：" + original,
                dev.peanuts.ui.Feel.row(v -> modActions(m, v)));
        heading.addView(more);   // retain PUi.more's 44 dp touch target
        item.addView(heading, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int stateSurface = m.enabled ? dev.nxnative.android.R.color.bn_mod_enabled_tint : dev.nxnative.android.R.color.bn_mod_disabled_tint;
        int stateInk = m.enabled ? dev.nxnative.android.R.color.bn_leaf : dev.nxnative.android.R.color.bn_text_2;
        TextView state = modBadge(m.enabled ? "✓ 已启用" : "○ 未启用", stateSurface, stateInk);
        String readiness;
        int readinessSurface;
        int readinessInk;
        if (m.misplaced()) {
            readiness = "! 文件位置异常";
            readinessSurface = dev.nxnative.android.R.color.bn_warn_tint;
            readinessInk = dev.nxnative.android.R.color.bn_text;
        } else if (raw) {
            readiness = "! 未适配当前版本";
            readinessSurface = dev.nxnative.android.R.color.bn_warn_tint;
            readinessInk = dev.nxnative.android.R.color.bn_text;
        } else if (m.hasCode()) {
            if (m.enabled && built) {
                readiness = "✓ 已构建";
                readinessSurface = dev.nxnative.android.R.color.bn_mod_enabled_tint;
                readinessInk = dev.nxnative.android.R.color.bn_leaf;
            } else if (m.enabled) {
                readiness = "⚒ 需要构建";
                readinessSurface = dev.nxnative.android.R.color.bn_warn_tint;
                readinessInk = dev.nxnative.android.R.color.bn_text;
            } else {
                readiness = "⚒ 启用后需构建";
                readinessSurface = dev.nxnative.android.R.color.bn_warn_tint;
                readinessInk = dev.nxnative.android.R.color.bn_text;
            }
        } else if (m.enabled) {
            readiness = "◷ 下次启动生效";
            readinessSurface = dev.nxnative.android.R.color.bn_tint;
            readinessInk = dev.nxnative.android.R.color.bn_text_2;
        } else {
            readiness = "◷ 启用后生效";
            readinessSurface = dev.nxnative.android.R.color.bn_tint;
            readinessInk = dev.nxnative.android.R.color.bn_text_2;
        }
        TextView ready = modBadge(readiness, readinessSurface, readinessInk);
        LinearLayout badges = new LinearLayout(a);
        badges.setOrientation(LinearLayout.HORIZONTAL);
        badges.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        badgeParams.topMargin = dev.peanuts.ui.PUi.dp(a, 8);
        badges.addView(state, badgeParams);
        LinearLayout.LayoutParams readyParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        readyParams.leftMargin = dev.peanuts.ui.PUi.dp(a, 6);
        badges.addView(ready, readyParams);
        item.addView(badges, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        String added = ModAddedTime.label(m.addedAt);
        if ("历史时间未记录".equals(added)) added = "添加时间未知";
        TextView metadata = dev.peanuts.ui.PUi.small(a, dev.peanuts.ui.PUi.joined(what(m, false), added));
        metadata.setMaxLines(2);
        metadata.setEllipsize(TextUtils.TruncateAt.END);
        metadata.setContentDescription(what(m, false) + "；" + added);
        LinearLayout.LayoutParams metadataParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        LinearLayout footer = new LinearLayout(a);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        metadataParams.topMargin = dev.peanuts.ui.PUi.dp(a, 6);
        footer.addView(metadata, metadataParams);
        TextView enableLabel = dev.peanuts.ui.PUi.small(a, "启用");
        LinearLayout.LayoutParams enableLabelParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        enableLabelParams.leftMargin = dev.peanuts.ui.PUi.dp(a, 8);
        footer.addView(enableLabel, enableLabelParams);
        Switch toggle = new Switch(a);
        toggle.setChecked(m.enabled);
        toggle.setContentDescription((m.enabled ? "停用 " : "启用 ") + original);
        toggle.setOnCheckedChangeListener((button, on) -> {
            dev.peanuts.ui.Feel.toggled(button, on);
            setEnabled(m, on, button);
        });
        LinearLayout.LayoutParams toggleParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        toggleParams.leftMargin = dev.peanuts.ui.PUi.dp(a, 3);
        footer.addView(toggle, toggleParams);
        item.addView(footer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        item.setContentDescription(displayName + (translated ? "，原名：" + original : "") + "，" + (m.enabled ? "已启用" : "未启用") + "，" + readiness);
        item.setOnClickListener(v -> { if (toggle.isEnabled()) toggle.toggle(); });
        if (!interactive) setEnabledDeep(item, false);
        return item;
    }

    private void modActions(ModStore.Mod m, View anchor) {
        PopupMenu menu = new PopupMenu(a, anchor);
        menu.getMenu().add("删除");
        menu.setOnMenuItemClickListener(item -> { confirmDelete(m); return true; });
        menu.show();
    }

    /** A row's emoji tile with the Peanuts icon instead (Icons.tile; the emoji stays where the build has no icons) */
    private static View icon(View row, String name) {
        if (row instanceof LinearLayout && ((LinearLayout) row).getChildAt(0) instanceof TextView) dev.peanuts.ui.Icons.tile((TextView) ((LinearLayout) row).getChildAt(0), name);
        return row;
    }

    private static void setEnabledDeep(View v, boolean on) {
        v.setEnabled(on);
        if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) setEnabledDeep(((android.view.ViewGroup) v).getChildAt(i), on);
    }

    /** What a mod carries; the list gets a compact type label, while the priority sheet retains the build explanation. */
    private static CharSequence what(ModStore.Mod m) { return what(m, true); }

    private static CharSequence what(ModStore.Mod m, boolean explainCodeBuild) {
        if (m.misplaced()) return explainCodeBuild ? "文件位置异常：游戏无法读取" : "文件位置异常";
        List<String> parts = new ArrayList<>();
        if (m.hasRomfs()) parts.add("文件");
        for (int i : m.addOns()) parts.add("DLC " + i + " 文件");   // #633: they change that add-on's files, not the game's
        if (m.hasSdcard()) parts.add("SD 卡文件");   // read by the mod's code from the SD card (Cobalt's engage/mods)
        if (m.hasCheats()) parts.add("金手指");
        if (m.hasCode()) parts.add(explainCodeBuild ? "代码：需要含模组构建" : "代码模组");
        return parts.isEmpty() ? "空" : dev.peanuts.ui.PUi.joined(parts.toArray(new CharSequence[0]));
    }

    private void setEnabled(ModStore.Mod m, boolean on, android.widget.CompoundButton b) {
        b.setEnabled(false);   // until this write lands: a quick second flip wrote beside it, and whichever landed last won, maybe not the last flip
        new Thread(() -> {
            String err = null;
            try { ModProfiles.setEnabled(ModRuntime.modsRoot(home), titleId, m.dir.getName(), on); } catch (IOException e) { err = e.getMessage(); }
            final String ferr = err;
            MAIN.post(() -> {
                b.setEnabled(true);
                if (ferr != null) dev.peanuts.ui.Feel.refused(a);
                if (ferr != null) Toast.makeText(a, "无法" + (on ? "启用 " : "停用 ") + m.name + "：" + ferr, Toast.LENGTH_LONG).show();
                else if (!m.hasCode()) Toast.makeText(a, m.name + (on ? " 已启用" : " 已停用") + "，下次启动游戏时生效。", Toast.LENGTH_SHORT).show();   // a code mod: the Build with mods row says what comes next
                if (ferr == null && m.hasCode()) { forget(titleId); autoBuild(); }   // another set of code mods: its build starts by itself when it has none (renders)
                else renderCurrent();   // from disk: the switch shows what was saved
            });
        }, "peanuts-mod-toggle").start();
    }

    /** Change order: the mods with an up and a down button each. Saved when the sheet's Save is tapped, so several moves start one build with mods at most */
    private void orderSheet() {
        List<ModStore.Mod> mods = ModRuntime.mods(home, titleId);
        List<String> was = folders(mods);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        PUi.add(box, PUi.body(a, "当多个已启用的模组修改同一文件时，列表中排在越靠前的模组越优先生效。"), 0);
        LinearLayout card = PUi.add(box, PUi.listCard(a), 10);
        orderRows(card, mods, -1, 0);
        PUi.sheet(a, "模组优先级顺序", box).setNegativeButton("取消", null)
                .setPositiveButton("保存", dev.peanuts.ui.Feel.confirm((d, w) -> { if (!folders(mods).equals(was)) setOrder(folders(mods)); })).show();
    }

    private static List<String> folders(List<ModStore.Mod> mods) {
        List<String> out = new ArrayList<>();
        for (ModStore.Mod m : mods) out.add(m.dir.getName());
        return out;
    }

    /** The sheet's rows; moved: where the mod just moved by dir (-1 up, 1 down) is now, whose button a controller stays on (-1: none) */
    private void orderRows(LinearLayout card, List<ModStore.Mod> mods, int moved, int dir) {
        card.removeAllViews();
        View focus = null;
        for (int i = 0; i < mods.size(); i++) {
            ModStore.Mod m = mods.get(i);
            PUi.Setting s = new PUi.Setting(a, m.hasCode() ? "⚙️" : "🧩", m.name, null).value(m.enabled ? what(m) : "已关闭");
            dev.peanuts.ui.Icons.tile((TextView) s.view.getChildAt(0), m.hasCode() ? "build" : "mods");
            s.view.setClickable(false);
            s.view.setFocusable(false);
            for (int by = -1; by <= 1; by += 2) {
                int from = i, to = i + by, step = by;
                View b = PUi.iconButton(a, dev.nxnative.android.R.drawable.ic_chevron, (by < 0 ? "上移 " : "下移 ") + m.name, PUi.Kind.QUIET,
                        dev.peanuts.ui.Feel.button(v -> { Collections.swap(mods, from, to); orderRows(card, mods, to, step); }));
                b.setRotation(90 * by);   // the chevron points right
                boolean can = to >= 0 && to < mods.size();
                b.setEnabled(can);
                b.setAlpha(can ? 1f : 0.4f);
                s.view.addView(b);
                if (i == moved && can && (focus == null || by == dir)) focus = b;   // at an end of the list: the other direction's
            }
            card.addView(s.view);
        }
        if (focus != null && !card.isInTouchMode()) focus.requestFocus();
    }

    private void setOrder(List<String> folders) {
        new Thread(() -> {
            String err = null, was = ModStore.variantId(titleId, ModStore.enabledCodeMods(ModRuntime.mods(home, titleId)));
            try { ModProfiles.setOrder(ModRuntime.modsRoot(home), titleId, folders); } catch (IOException e) { err = e.getMessage(); }
            boolean code = !Objects.equals(was, ModStore.variantId(titleId, ModStore.enabledCodeMods(ModRuntime.mods(home, titleId))));
            final String ferr = err;
            MAIN.post(() -> {
                if (ferr != null) dev.peanuts.ui.Feel.refused(a);
                if (ferr != null) Toast.makeText(a, "无法保存排序：" + ferr, Toast.LENGTH_LONG).show();
                else if (!code) Toast.makeText(a, "新排序将在下次启动游戏时生效。", Toast.LENGTH_SHORT).show();   // code mods: the Build with mods row says what comes next
                if (code) { forget(titleId); autoBuild(); }   // the code mods in another order are another variant: its build starts by itself when it has none (renders)
                else renderCurrent();   // from disk: the list shows what was saved
            });
        }, "peanuts-mod-order").start();
    }

    private void confirmDelete(ModStore.Mod m) {
        new AlertDialog.Builder(a).setTitle("删除此模组？").setMessage("将从设备彻底删除 " + m.name + " 及其文件" + (m.hasCode() ? "，以及使用它生成的含模组构建包" : "")
                        + "。游戏本体和存档不会被修改。")
                .setPositiveButton("删除", dev.peanuts.ui.Feel.confirm((d, w) -> startDelete(m))).setNegativeButton("取消", null).show();
    }

    /**
     * Deletes off the UI thread with its own row and percentage: a mod's files can be GBs on a memory card and take minutes (Luminescent: 1.7 GB, 3,464 files).
     * The mod leaves the list and the game at once (ModStore.remove renames its folder first); while the files go, install, the switches, the bins and Build
     * with mods are off. The end is shown in the row's place when this section is on screen, and not as a message over whatever is on screen by then
     * (a toast came up in another game).
     */
    private void startDelete(ModStore.Mod m) {
        if (deleteTitle != null || importTitle != null) return;
        boolean code = m.hasCode();
        // the build reads the mod's files, and the delete below takes the builds made with it away
        if (code && titleId.equals(buildTitle)) { message("删除模组", gameName + " 正在进行含模组构建，请等待构建结束后再删除 " + m.name + "。"); return; }
        deleteTitle = titleId; deleteName = m.name; deleteText = "正在统计文件数量…"; deletePct = -1;
        renderCurrent();
        File root = ModRuntime.modsRoot(home), gameHome = home;
        String id = titleId, folder = m.dir.getName(), name = m.name;
        android.content.Context app = a.getApplicationContext();
        ModsSection self = this;
        new Thread(() -> {
            String err = null;
            try {
                ModStore.remove(root, id, folder, (done, total) -> {
                    int pct = total > 0 ? (int) (done * 100 / total) : -1;
                    if (pct == deletePct) return;
                    MAIN.post(() -> { deletePct = pct; deleteText = pct < 0 ? "正在统计文件数量…" : pct + " %。"; renderCurrent(); });
                });
                boolean stillInstalled = false;
                for (ModStore.Mod left : ModStore.list(root, id)) if (left.dir.getName().equals(folder)) stillInstalled = true;
                if (!stillInstalled) ModProfiles.forgetMod(root, id, folder);
            } catch (IOException e) { err = e.getMessage(); }
            if (code) sweepVariants(app, id, gameHome);   // the mod is out of the list by now, also when not all of its files went
            final String ferr = err;
            MAIN.post(() -> {
                deleteTitle = null; deleteName = null; deleteText = null; deletePct = -1;
                if (ferr != null) SWEPT.remove(gameHome.getPath());   // so that the page's next opening looks for what is left, as the message below says
                if (ferr != null) android.util.Log.w("peanuts", "mods: delete of " + name + ": " + ferr);
                if (current != null && ferr != null) dev.peanuts.ui.Feel.refused(current.a);
                if (current != null && ferr != null) current.message("删除失败", name + "：" + ferr + "\n\n残留文件将在下次打开此页面时自动清理。");
                if (code) forget(id);
                if (code) self.autoBuild(); else renderCurrent();   // the code mods that are left on: their build starts by itself when they have none (renders)
                if (ferr == null && listChanged != null) listChanged.run();
                poll();   // and a build that waited for this delete
            });
        }, "peanuts-mod-delete").start();
    }
    private static final java.util.Set<String> SWEPT = java.util.Collections.synchronizedSet(new java.util.HashSet<>());   // game folders whose interrupted deletes were looked for in this run

    /**
     * After a code mod is deleted: the builds with mods no choice of the switches gives any more go with it (ModStore.reachableVariantIds from the mods that
     * are left, ModdedBuild.sweepVariants). Each is a pack of its own, the modules and a copy of the shader library, which nothing else in the app removes; and
     * a mod installed again under the same name had the deleted one's build as "Ready". On the delete's thread. Nothing goes when the mods cannot be listed
     */
    private static void sweepVariants(android.content.Context c, String titleId, File home) {
        try {
            if (!ModRuntime.modsRoot(home).isDirectory()) return;
            java.util.Set<String> keep = ModStore.reachableVariantIds(titleId, ModRuntime.mods(home, titleId));
            File files = c.getExternalFilesDir(null);   // the app's packs/<id>, as dev.nxnative.android.AppStorage.pack (its root and packs are not public)
            int n = ModdedBuild.sweepVariants(titleId, keep, new File(files != null ? files : c.getFilesDir(), "packs"), dev.peanuts.PeanutsPrefs.buildGameDir(c, titleId), home);
            if (n > 0) android.util.Log.i("peanuts", "mods: " + titleId + ": " + n + " build(s) with mods of a deleted mod removed");
        } catch (RuntimeException e) {
            android.util.Log.w("peanuts", "mods: removing the builds of a deleted mod: " + e);
        }
    }

    // ---- Install mod…: the pickers' results come back through MainActivity.onActivityResult → dev.peanuts.ui.LibrarySettings.result ----

    private void install() {
        pickFor = this;
        ModImportUi.pick(a, titleId, () -> ModImportUi.pickFolder(a, LibrarySettings.REQ_MOD_FOLDER), () -> ModImportUi.pickZip(a, LibrarySettings.REQ_MOD_ZIP));
    }

    /**
     * The game's own RomFS files for a mod port's texts (dev.peanuts.mods.ModPort): the built game's; null before it is built. A game played from its NSP or
     * XCI files is read by the importer with the player's keys, loaded in this process before the first read (ImporterPort.ensureKeys, #1552)
     */
    private dev.peanuts.mods.ModPort.GameFiles gameFiles() {
        File g = game, p = pack;
        android.content.Context app = a.getApplicationContext();
        return g == null || p == null ? null : path -> dev.nxnative.android.GameFilesBridge.romfsFile(g, p, path, () -> dev.peanuts.ui.ImporterPort.ensureKeys(app));
    }

    /** The folder picker's result. a: the activity that got it (the one the pick was started in may have been made again meanwhile) */
    public static void pickedFolder(Activity a, Uri tree) {
        ModsSection s = startImport();
        if (s != null) ModImportUi.importFolder(a, tree, ModRuntime.modsRoot(s.home), s.titleId, null, ModdedBuild.buildIds(s.pack), s.gameFiles(), ModsSection::importProgress, (ok, message) -> importDone(a, s, ok, message));
    }

    /** The zip picker's result; displayName: the picked file's name, the mod's name when its layout has none */
    public static void pickedZip(Activity a, Uri doc, String displayName) {
        ModsSection s = startImport();
        if (s != null) ModImportUi.importZip(a, doc, ModRuntime.modsRoot(s.home), s.titleId, displayName, ModdedBuild.buildIds(s.pack), s.gameFiles(), ModsSection::importProgress, (ok, message) -> importDone(a, s, ok, message));
    }

    /**
     * Add mod (dev.peanuts.mods.ModShareActivity): a zip another app handed over, installed for the game as Install mod… installs a picked one, with
     * the same import state (a Mods section that shows says it is installing, and a second import waits), the same kit question, build with mods and end.
     * zip is deleted after when own (a copy in the cache). Why it cannot start, or null: then done is called on the main thread, however it ends
     */
    public static boolean installGameBanana(Activity a, String titleId, File archive, String displayName) {
        ModsSection s = current;
        if (!"0100F2C0115B6000".equalsIgnoreCase(titleId) || s == null || s.home == null || !s.titleId.equalsIgnoreCase(titleId) || whyNotAdd() != null) return false;
        pickFor = s;
        s = startImport();
        if (s == null) return false;
        final ModsSection importing = s;
        ModImportUi.importDownloadedArchive(a, archive, ModRuntime.modsRoot(importing.home), importing.titleId, displayName,
                ModdedBuild.buildIds(importing.pack), importing.gameFiles(), ModsSection::importProgress,
                (ok, message) -> importDone(a, importing, ok, message));
        return true;
    }

    public static String installShared(Activity a, String titleId, String gameName, String gameDir, String packDir, File zip, boolean own, String displayName,
                                       ModImportUi.ProgressUi progress, ModImportUi.Callback done, java.util.function.Consumer<File> installed) {
        ModsSection s = new ModsSection(a, new SectionUi(a), titleId, gameName, gameDir, packDir);
        if (s.home == null) return gameName + " has no build yet. Build it once, then add the mod again. Nothing was added.";
        String busy = whyNotAdd();
        if (busy != null) return busy + " Nothing was added.";
        importTitle = titleId; importText = "Starting…";
        renderCurrent();
        ModImportUi.importZipFile(a, zip, own, ModRuntime.modsRoot(s.home), titleId, displayName, ModdedBuild.buildIds(s.pack), s.gameFiles(),
                (d, t, n) -> { importProgress(d, t, n); progress.onProgress(d, t, n); }, new ModImportUi.Callback() {
                    @Override public void installed(File mod) { if (installed != null) installed.accept(mod); }
                    @Override public void onDone(boolean ok, String message) {
                        importTitle = null; importText = null;
                        if (ok) { forget(titleId); s.autoBuild(); } else renderCurrent();
                        poll();
                        if (ok && listChanged != null) listChanged.run();
                        done.onDone(ok, message);
                    }
                });
        return null;
    }

    /** Why a mod cannot be added now (one import or delete at a time, as Install mod… waits for them), or null */
    public static String whyNotAdd() {
        return importTitle != null ? "Another mod is being installed. Add this one when it is done."
                : deleteTitle != null ? "A mod is being deleted. Add this one when that is done." : null;
    }

    /** After installShared's OK: the mod's shaders translated, as after Install mod… (then runs when they are, or at once when none is needed). Main thread */
    public static void sharedShaders(Activity a, String titleId, String gameName, String gameDir, String packDir, Runnable then) {
        ModsSection s = new ModsSection(a, new SectionUi(a), titleId, gameName, gameDir, packDir);
        if (dev.peanuts.build.ModShadersUi.running() || !dev.peanuts.build.ModShadersUi.before(a, titleId, s.pack, s.home, false, then, s.game)) then.run();   // one that runs: the next start catches up
    }

    /** The section the pick was for, with its import marked as started; null when there is none (the app was started again while the picker showed) or another import runs */
    private static ModsSection startImport() {
        ModsSection s = pickFor;
        pickFor = null;
        if (s == null || s.home == null || importTitle != null) return null;
        importTitle = s.titleId; importText = "正在开始…";
        renderCurrent();
        return s;
    }

    private static void importProgress(long done, long total, String name) {
        importText = total > 0 ? dev.peanuts.ui.PUi.joined((done * 100 / total) + " %", name) : name;
        renderCurrent();
    }

    /** The end of an import: its sentence (installed, or why not: a dialog, since a refusal such as a mod for another game is longer than a toast holds).
     *  s: the section the install was started in. The mod is on (ModImporter), and a code mod's build starts here by itself, whatever page shows by now */
    private static void importDone(Activity a, ModsSection s, boolean ok, String message) {
        importTitle = null; importText = null;
        if (ok && s != null && s.home != null) {
            try { ModProfiles.registerInstalled(ModRuntime.modsRoot(s.home), s.titleId); }
            catch (IOException e) { message += "\n\n已安装，但无法保存到当前方案：" + e.getMessage() + "。请重试或先切换方案。"; }
        }
        if (ok) dev.peanuts.ui.Feel.accepted(a); else dev.peanuts.ui.Feel.refused(a);   // installed, or refused (a mod for another game)
        // after OK, the shaders the mod's files bring are translated (dev.peanuts.build.ModShadersUi; a start catches up on any it did not finish)
        if (!a.isFinishing() && !a.isDestroyed()) new dev.peanuts.ui.Sheet(a).setTitle(UiZh.text("Install mod")).setMessage(message)
                .setPositiveButton("OK", ok ? (d, w) -> dev.peanuts.build.ModShadersUi.before(a, s.titleId, s.pack, s.home, false, null, s.game) : null).show();
        if (ok) { forget(s.titleId); s.autoBuild(); } else renderCurrent();
        poll();   // a build that waited for this install
        if (ok && listChanged != null) listChanged.run();
    }

    // ---- Mod kits: a converted mod's other versions (dev.peanuts.build.ModKits, dev.peanuts.ui.ModKitUi) ----

    private static String changeName;       // what goes on with a mod's kit (importTitle's game; importText says how far); null: an install
    private static boolean kitsChecked;     // newer mod kits were looked for in this run of the app

    /** Newer mod kits, once in a run of the app: when a mod here has one and the player allowed downloads */
    private void checkKits() {
        if (kitsChecked || home == null || !dev.peanuts.build.Kits.allowed(a) || !dev.peanuts.build.KitsAhead.mayDownload(a)) return;
        boolean any = false;
        for (ModStore.Mod m : ModRuntime.mods(home, titleId)) any |= dev.peanuts.mods.PortInstall.receipt(m.dir) != null || dev.peanuts.ui.ModKitUi.convertible(a, titleId, m) != null;
        if (!any) return;
        kitsChecked = true;
        android.content.Context app = a.getApplicationContext();
        new Thread(() -> {
            if (dev.peanuts.build.ModKits.refresh(app, s -> android.util.Log.i("peanuts", s))) MAIN.post(ModsSection::renderCurrent);
        }, "peanuts-mod-kits").start();
    }

    /** What's new's Update and Go back: the mod changes to kit k */
    private void changeKit(ModStore.Mod m, dev.peanuts.build.ModKits.Kit k) {
        android.content.Context app = a.getApplicationContext();
        dev.peanuts.mods.ModPort.GameFiles files = gameFiles();
        work(m, "正在切换 " + m.name, "目标版本：" + k.version + "。完成前将保持原状。", false, say -> {
            dev.peanuts.build.ModKits.apply(app, m.dir, k, files, () -> dev.peanuts.build.ReuseCheck.gameRunning(app), s -> android.util.Log.w("peanuts", s));
            return m.name + " 已切换至模组套件 " + k.version + "，将从下次启动游戏时生效。";
        });
    }

    private static final java.util.Set<String> OFFERED = new java.util.HashSet<>();   // mods whose conversion was offered in this run of the app, by folder

    /** A mod that is on and was added as it is (by an app without mod kits, most often): its conversion is offered once when this page opens; its row offers it after */
    private void offerConvert() {
        if (home == null || importTitle != null || deleteTitle != null) return;
        for (ModStore.Mod m : ModRuntime.mods(home, titleId)) {
            dev.peanuts.build.ModKits.Mod of = m.enabled ? dev.peanuts.ui.ModKitUi.convertible(a, titleId, m) : null;
            if (of != null && OFFERED.add(m.dir.getPath())) { askConvert(m, of, null); return; }
        }
    }

    /** Play with such a mod on (MainActivity.modsNotReady): the question whether to convert it, in place of the one for a build that cannot be made; false: no such mod */
    public static boolean convertAsk(Activity a, String titleId, String gameName, String gameDir, String packDir, Runnable withoutMods) {
        ModsSection s = new ModsSection(a, new SectionUi(a), titleId, gameName, gameDir, packDir);
        if (s.home == null) return false;
        for (ModStore.Mod m : ModStore.enabledCodeMods(ModRuntime.mods(s.home, titleId))) {
            dev.peanuts.build.ModKits.Mod of = dev.peanuts.ui.ModKitUi.convertible(a, titleId, m);
            if (of != null) { s.askConvert(m, of, withoutMods); return true; }
        }
        return false;
    }

    private void askConvert(ModStore.Mod m, dev.peanuts.build.ModKits.Mod of, Runnable withoutMods) {
        AlertDialog.Builder d = new AlertDialog.Builder(a).setTitle("转换 " + of.name)
                .setMessage(of.name + " 原先适配《" + gameName + "》的其他版本，无法直接运行。使用对应的模组套件在本机转换约需 1 分钟，无需重新下载或添加。"
                        + "你的所有文件均保留在设备本地，原模组中不适配当前版本的代码将自动调整或移除。")
                .setPositiveButton("转换", dev.peanuts.ui.Feel.confirm((x, w) -> convert(m, of))).setNegativeButton("暂不", null);
        if (withoutMods != null) d.setNeutralButton("不加载模组游玩", (x, w) -> withoutMods.run());
        d.show();
    }

    /** The mod is converted where it lies, with its mod kit (dev.peanuts.ui.ModKitGet gets it and asks what there is to ask); behind a wait, which Play's question has no page for */
    private void convert(ModStore.Mod m, dev.peanuts.build.ModKits.Mod of) {
        android.content.Context app = a.getApplicationContext();
        dev.peanuts.mods.ModPort.GameFiles files = gameFiles();
        work(m, "正在转换 " + of.name, "完成前将保持模组原状。", true, say -> {
            dev.peanuts.mods.ModPort p = dev.peanuts.ui.ModKitGet.port(a, of, say);
            say.accept("正在使用模组套件 " + p.version + " 进行转换，完成前将保持模组原状。");
            dev.peanuts.mods.PortInstall.convert(m.dir, titleId.toUpperCase(java.util.Locale.ROOT), p, files, () -> dev.peanuts.build.ReuseCheck.gameRunning(app));
            sweepVariants(app, titleId, home);   // builds with mods that were tried for it
            return of.name + " 已使用模组套件 " + p.version + " 转换完成" + (m.enabled ? "，将从下次启动游戏时生效。" : "。开启开关后即可游玩。");
        });
    }

    /** Copies of one mod that has a mod kit (an Add again that put the new one beside the old one, or an install from before mod kits beside a new one): the one with
     *  the newest record stays, with the first copy's switch and place (PortInstall.merge). Off the UI thread, once a run with the sweep. Whether something changed */
    private static boolean mergeCopies(android.content.Context c, File root, String titleId) {
        boolean any = false;
        for (dev.peanuts.build.ModKits.Mod k : dev.peanuts.build.ModKits.mods(c, titleId)) {
            try {
                dev.peanuts.mods.PortInstall.Merged m = dev.peanuts.mods.PortInstall.merge(root, titleId, k.port, k.name, k::is, null, new dev.peanuts.mods.PortInstall.Merged());
                if (!m.gone.isEmpty()) { any = true; android.util.Log.i("peanuts", "mods: " + k.name + ": " + m.gone + " merged into " + m.keep); }
            } catch (IOException | RuntimeException e) { any = true; android.util.Log.w("peanuts", "mods: " + k.name + ": copies not merged: " + e); }
        }
        return any;
    }

    /** A mod a port added before mod kits: its download is needed once more, and the new one takes its place (ModImportUi) */
    private void askAgain(dev.peanuts.build.ModKits.Mod of) {
        new AlertDialog.Builder(a).setTitle("重新添加 " + of.name)
                .setMessage(of.name + " 是由旧版应用转换，或未保留记录而被直接复制过来的，因此模组套件无法为其更新。请从模组发布页重新添加原始下载文件（zip 压缩包或解压后的文件夹，而非转换后的副本），新添加的模组将取代旧版本并保留原有的开关状态与排序。")
                .setPositiveButton("重新添加", dev.peanuts.ui.Feel.confirm((x, w) -> {
                    if (ownInstall) install(); else dev.peanuts.mods.CheatImportUi.add(a, titleId);
                })).setNegativeButton("暂不", null).show();
    }

    /** What changes a mod's version; say: how far it is. Its sentence when it ended well */
    private interface Change { String run(java.util.function.Consumer<String> say) throws IOException; }

    /** With a row of its own (wait: and a wait over the page). The list's switches and bins wait as for an install; a running game stops it */
    private void work(ModStore.Mod m, String title, String text, boolean wait, Change change) {
        if (importTitle != null || deleteTitle != null) { message("请稍候", "当前正在安装、转换或删除其他模组，请等待完成后再试。"); return; }
        android.content.Context app = a.getApplicationContext();
        if (dev.peanuts.build.ReuseCheck.gameRunning(app)) { dev.peanuts.ui.Feel.refused(a); message("请先关闭游戏", "游戏正在运行中，请关闭游戏后再修改模组。"); return; }
        if (m.hasCode() && titleId.equals(buildTitle)) { message("请等待构建完成", gameName + " 正在进行含模组构建，请等待完成后再修改模组。"); return; }
        importTitle = titleId; changeName = title; importText = text;
        TextView line = PUi.body(a, text);
        AlertDialog[] shown = {null};
        if (wait) {
            dev.peanuts.ui.Sheet.Body box = new dev.peanuts.ui.Sheet.Body(a);
            box.group(line);
            android.widget.ProgressBar bar = PUi.progress(a);
            bar.setIndeterminate(true);
            box.group(bar);
            shown[0] = PUi.sheet(a, title, box).setCancelable(false).show();
        }
        renderCurrent();
        new Thread(() -> {
            String err = null, ok = null;
            try { ok = change.run(s -> MAIN.post(() -> { importText = s; line.setText(UiZh.text(s)); renderCurrent(); })); }
            catch (dev.peanuts.ui.ModKitGet.NoKit e) { err = e.getMessage(); }
            catch (IOException | RuntimeException | OutOfMemoryError e) {
                android.util.Log.w("peanuts", "mods: " + title, e);
                err = e instanceof IOException && e.getMessage() != null ? e.getMessage() : "未能生成此版本所需的文件。";
                if (!err.endsWith(".") && !err.endsWith("。")) err += "。";
                // decided already: the rest is done the next time the mods are read
                err += dev.peanuts.mods.PortInstall.pending(m.dir) ? " 下次打开此页面时将继续完成剩余操作。" : " 模组保持原状。";
            }
            String ferr = err, fok = ok;
            MAIN.post(() -> {
                importTitle = null; importText = null; changeName = null;
                try { if (shown[0] != null) shown[0].dismiss(); } catch (RuntimeException e) { /* its page is gone */ }
                Activity on = current != null ? current.a : wait ? a : null;
                if (on != null) { if (ferr == null) dev.peanuts.ui.Feel.done(on); else dev.peanuts.ui.Feel.refused(on); }
                if (on != null && !on.isFinishing() && !on.isDestroyed()) new dev.peanuts.ui.Sheet(on).setTitle(UiZh.text(ferr == null ? m.name : "Not changed")).setMessage(ferr == null ? fok : ferr)
                        .setPositiveButton("OK", ferr == null ? (d, w) -> dev.peanuts.build.ModShadersUi.before(on, titleId, pack, home, false, null, game) : null).show();   // files it did not have installed before
                if (ferr == null && m.hasCode()) { forget(titleId); autoBuild(); } else renderCurrent();   // other code mods: their build may start now (renders)
                if (ferr == null && listChanged != null) listChanged.run();
                poll();   // a build that waited for this
            });
        }, "peanuts-mod-kit").start();
    }

    // ---- Code mods: the build with mods (dev.peanuts.build.ModBuild / ModdedBuild / ModBuildPipeline) and its Play ----

    /** The build with mods of the code mods that are on, as the rows show it and as {@link #autoBuild} decides on it */
    private static final class Variant {
        String stopTitle, stopText;   // why nothing can be built (a row of its own); null: it can
        ModBuild.Plan plan;
        String id, problem;           // its variant id, and why its pack cannot be played (variantProblem); null: ready
        File pack;
    }

    private Variant variant(List<ModStore.Mod> mods) {
        Variant v = new Variant();
        List<String> profileModules = ModdedBuild.normalModules(pack);
        if (profileModules == null) { v.stopTitle = "无法执行含模组构建"; v.stopText = "无法读取游戏构建包：" + new File(pack, "pack.tsv") + " 缺失或缺少 modules 行。请退出并重新打开此页面；若仍提示此问题，请重新构建游戏本体（模组也将随之自动构建）。"; return v; }
        List<ModStore.Mod> codeMods = ModStore.enabledCodeMods(mods);
        for (ModStore.Mod m : codeMods) if (dev.peanuts.ui.ModKitUi.convertible(a, titleId, m) != null) {
            v.stopTitle = "";   // nothing to build, and its Mod kit row says why
            return v;
        }
        v.plan = ModBuild.compose(profileModules, codeMods, dev.nxnative.android.BuildConfig.NX_GENERIC_HOST);
        if (v.plan.refusal != null) { v.stopTitle = "无法使用所选模组构建"; v.stopText = v.plan.refusal; return v; }
        v.id = ModStore.variantId(titleId, codeMods);
        // No module and no patch file in them (an exefs/ with a main.npdm alone): the build's extra arguments would be empty, and a job without
        // them is a build of the game itself, into the variant's folder and remembered as the game's own job (PackService)
        if (v.id == null || v.plan.source.isEmpty() && v.plan.patchSets.isEmpty() && v.plan.nros.isEmpty()) {   // PEANUTS: nros, a mod's plugins
            v.stopTitle = "没有可构建的代码内容";
            v.stopText = "当前启用的代码模组中不包含可执行模块（main、subsdk…）或补丁文件（.ips、.ips32、.pchtxt）。请关闭这些模组或重新安装。";
            return v;
        }
        v.pack = dev.nxnative.android.AppStorage.pack(a, v.id);
        v.problem = variantProblem(a, titleId, pack, v.pack);   // as packToPlay asks: the row says what Play does
        return v;
    }

    /** The rows under the list while a code mod is on: what stops a build, or its state (building, waiting, failed and why, ready) with Build with mods.
     *  The build starts by itself ({@link #autoBuild}); the button is for a failed one, one that waits for a build this class does not see, and a rebuild */
    private void buildRows(List<ModStore.Mod> mods) {
        Variant v = variant(mods);
        if (v.stopTitle != null) { if (!v.stopTitle.isEmpty()) explain("⚠️", v.stopTitle, v.stopText); return; }
        String variantId = v.id;
        boolean ready = v.problem == null, built = !ModdedBuild.NOT_BUILT.equals(v.problem), building = buildTitle != null, mine = titleId.equals(buildTitle) && variantId.equals(buildVariant);
        boolean waits = waiting != null && titleId.equals(waiting.titleId) && variantId.equals(waitingVariant);
        String failed = FAILED.get(variantId);
        String value = mine ? "正在构建：" + buildText
                : waits ? "等待中：将在当前" + (importTitle != null ? "模组安装" : deleteTitle != null ? "模组删除" : "构建任务") + "完成后自动开始。"
                : building ? "其他游戏正在进行含模组构建，请等待完成。"
                : failed != null ? "失败：" + failed
                : ready ? "已就绪。点击“开始游玩”将连同代码模组启动游戏。"
                : built ? "需要重新构建含模组版本：" + v.problem + "。在此之前点击“开始游玩”会提示等待。"
                : "代码模组需要生成专属运行包：完成前点击“开始游玩”会提示等待。游戏原有的普通构建包不会受到影响。";
        body.addView(ui.setting("🔨", "含模组构建", value, failed == null || mine || waits ? null : x -> message("含模组构建失败", failed)), SectionUi.lp(0, 0));
        if (mine) return;
        LinearLayout buttons = SectionUi.buttons(a);
        SectionUi.add(buttons, ui.button(built ? "重新含模组构建" : "开始含模组构建", ready ? SectionUi.QUIET : SectionUi.PRIMARY, dev.peanuts.ui.Feel.heavy(x -> startBuild(variantId, v.pack, v.plan))), !building && deleteTitle == null);
        body.addView(buttons, SectionUi.lp(0, 0));
    }

    /** A row whose sentence may be longer than its three lines: a tap shows all of it */
    private void explain(String emoji, String title, String text) {
        body.addView(ui.setting(emoji, title, text, v -> message(title, text)), SectionUi.lp(0, 0));
    }

    private void message(String title, String text) { new dev.peanuts.ui.Sheet(a).setTitle(title).setMessage(text).setPositiveButton("OK", null).show(); }

    /** The build, from the button or by itself (autoBuild, which has no haptic of a tap): the same rows, the same end. Renders the section on screen */
    private void startBuild(String variantId, File variantPack, ModBuild.Plan plan) {
        if (waiting != null && waiting.titleId.equals(titleId)) { waiting = null; waitingVariant = null; }   // this is its start, or the user's own
        ModBuildRequest r = new ModBuildRequest();
        r.titleId = titleId; r.name = gameName; r.dump = game; r.normalPack = pack; r.variantId = variantId;
        r.workDir = ModdedBuild.workDir(home, variantId);
        r.packDir = variantPack;
        r.modArgs = ModdedBuild.rewriteArgvJoined(plan);
        FAILED.remove(variantId);
        buildTitle = titleId; buildVariant = variantId; buildText = "正在开始…";
        buildSince = android.os.SystemClock.elapsedRealtime(); buildPct = 0;
        String name = gameName, id = titleId;
        File normal = pack;
        Activity act = a;
        ModBuildPipeline.start(a, r, new BuildListener() {   // a request that cannot be built comes back through done() too, with why
            @Override public void progress(String step, int percent, String detail) { buildText = detail + " (" + percent + " %)"; buildPct = percent; renderCurrent(); }
            @Override public void done(boolean ok, String message, String code) {
                buildTitle = null; buildVariant = null; buildText = null; buildPct = -1;
                if (!ok) FAILED.put(variantId, message);   // also what keeps a failed or stopped build from starting again by itself (autoBuild)
                String still = ok ? variantProblem(act, id, normal, variantPack) : null;   // ended well and cannot be played: said, and not built again and again
                if (still != null) FAILED.put(variantId, "构建已结束，但" + still + "。");
                if (ok) dev.peanuts.ui.Feel.done(act); else if (!BuildListener.CANCELLED.equals(code)) dev.peanuts.ui.Feel.refused(act);   // felt only while the app shows; a stop the user asked for is quiet
                Toast.makeText(act.getApplicationContext(), ok ? name + " 含模组版本已就绪。" : "含模组构建失败：" + message, Toast.LENGTH_LONG).show();
                renderCurrent();
                poll();   // a build that waited for this one (another game's, or this game's other set of code mods)
            }
        });
        renderCurrent();
    }
}
