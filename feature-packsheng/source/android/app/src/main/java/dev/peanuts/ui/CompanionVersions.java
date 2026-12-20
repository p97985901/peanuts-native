package dev.peanuts.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The companion's version history (the same GitHub Releases catalog as today, every release kept instead of
 * only the newest). A Banana sheet (PUi.sheet) of every release Catalog knows for the game's title, newest first: date, release notes, size, whether it is
 * verified (dev.peanuts.Installer's sha256 check against the release's digest or a "&lt;asset&gt;.sha256" sibling - a release with neither is refused outright,
 * never installed as "unverified"), and which one is installed. Install / Switch to / Roll back per row - a version already on this device
 * (Installer.localVersions) switches instantly with no re-download, matching Eden Duo's companion manager. Entry point: {@link #open}, called with just the
 * title ID (GameSheet's "Versions" row); the game's name and companion root are found the same way {@link Library} does (a library scan, briefly cached - see
 * {@link #load}), off a worker thread - nothing here touches disk or the network on the main thread (found in review).
 */
public final class CompanionVersions {
    private final Activity act;
    private final String titleId;
    private final Runnable onClose;
    private final Handler main = new Handler(Looper.getMainLooper());
    private AlertDialog dialog;
    private LinearLayout box;

    // Loaded off the main thread by load(); read only from render() on the main thread after a main.post
    private boolean loading = true;
    private String loadError;
    private String gameName;
    private File root;
    private String packageName;
    private String knownBuildId;   // PN_BUILD_ID for this title, when the game's env has set one; null when not known
    private List<CompanionPort.Item> versions = new ArrayList<>();
    private List<String> localVersions = new ArrayList<>();
    private String activeVersion;
    private boolean activeVerified;

    private boolean busy;
    private String busyText = "";
    private long lastProgressRenderAt;   // throttles a download/verify's progress re-renders to ~4 Hz (found in review)

    private CompanionVersions(Activity act, String titleId, Runnable onClose) { this.act = act; this.titleId = titleId; this.onClose = onClose; }

    /** Opens the sheet for a title (GameSheet's "Versions" row: dev.peanuts.ui.CompanionVersions.open(act, titleId)) */
    public static void open(Activity act, String titleId) { open(act, titleId, null); }

    /** As above, plus onClose: called when the sheet is dismissed, so a caller with its own installed-state cache (CompanionSection's installedKnown,
     * CatalogActivity's render()) can invalidate it and redraw - a switch made in here otherwise leaves that caller showing a stale version until something
     * else happens to refresh it (found in review). */
    public static void open(Activity act, String titleId, Runnable onClose) {
        CompanionVersions s = new CompanionVersions(act, titleId, onClose);
        s.show();
    }

    private void show() {
        box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        render();
        dialog = PUi.sheet(act, "版本历史", box).setNegativeButton("关闭", null).create();
        dialog.setOnDismissListener(d -> { if (onClose != null) onClose.run(); });
        dialog.show();
        load();
    }

    // ---- A short-lived cache of the last library scan, so reopening this sheet (or opening it for a second title right after) doesn't always re-walk the
    // whole game folder just to find one companionRoot (found in review; a real fix needs Library's own cache, which is outside this
    // file) ----
    private static List<LibraryScanner.Title> titleCache;
    private static long titleCacheAt;
    private static final long TITLE_CACHE_TTL = 15_000;

    private void load() {
        new Thread(() -> {
            String name = titleId; File r = null; String pkg = null; String buildId = null;
            List<CompanionPort.Item> v = new ArrayList<>();
            List<String> lv = new ArrayList<>();
            String active = null; boolean verified = false; String err = null;
            try {
                List<LibraryScanner.Title> titles;
                synchronized (CompanionVersions.class) {
                    if (titleCache != null && System.currentTimeMillis() - titleCacheAt < TITLE_CACHE_TTL) titles = titleCache;
                    else { titles = new LibraryScanner(act).scan(); titleCache = titles; titleCacheAt = System.currentTimeMillis(); }
                }
                for (LibraryScanner.Title t : titles) {
                    if (t.titleId.equalsIgnoreCase(titleId)) { name = t.name.isEmpty() ? titleId : t.name; r = t.companionRoot(); break; }
                }
                buildId = runningBuildId(titleId);
                String[] errOut = new String[1];
                Map<String, List<CompanionPort.Item>> all = CompanionPort.fetchVersions(errOut);
                err = errOut[0];   // Found in review: surfaced, not swallowed into a misleading empty "No companion" state
                v = CompanionPort.forTitle(all, titleId);
                if (!v.isEmpty()) {
                    pkg = v.get(0).packageName;
                    // Should-fix: a release under a different package name for the same title (e.g. the legacy <TITLEID>.dsmod.zip naming) would otherwise
                    // create a second active folder and the host would load one of the two at random; keep only the current package name's releases.
                    String fpkg = pkg;
                    List<CompanionPort.Item> filtered = new ArrayList<>();
                    for (CompanionPort.Item it : v) if (it.packageName.equals(fpkg)) filtered.add(it);
                    v = filtered;
                }
                if (pkg != null && r != null) {
                    CompanionPort.repair(r, pkg, act);   // self-heal a half-done swap before reading any state, not only before the next install/switch; ctx = act so this skips while the game is running (the lock alone does not cover that; found in review)
                    lv = CompanionPort.localVersions(r, pkg);
                    active = CompanionPort.installedVersion(r, pkg);
                    if ("?".equals(active)) active = null;   // a package.json with no installed.json: not a version this sheet can act on
                    verified = active != null && CompanionPort.installedVerified(r, pkg);
                }
            } catch (RuntimeException e) { if (err == null) err = e.getMessage() == null ? e.toString() : e.getMessage(); }
            final String fname = name; final File fr = r; final String fpkg2 = pkg; final String fbuild = buildId; final List<CompanionPort.Item> fv = v; final List<String> flv = lv;
            final String factive = active; final boolean fverified = verified; final String ferr = err;
            main.post(() -> {
                gameName = fname; root = fr; packageName = fpkg2; knownBuildId = fbuild; versions = fv; localVersions = flv; activeVersion = factive; activeVerified = fverified; loadError = ferr;
                loading = false;
                if (dialog != null) dialog.setTitle(PUi.joined("版本历史", gameName));
                render();
            });
        }, "peanuts-companion-versions").start();
    }

    /** PN_BUILD_ID set for this title (dev.peanuts.build.GameEnv.ensureBuildId writes it into the game's env; dev.nxnative.android.Prefs.gameEnv holds the
     * text), or null when none is set yet (the game has never been built, or the line was never written). Read the same way dev.peanuts.build.Upstream does,
     * by its own small reflective call - that bridge is package-private to dev.peanuts.build, not reachable from here. */
    private String runningBuildId(String titleId) {
        try {
            Class<?> prefs = Class.forName("dev.nxnative.android.Prefs");
            java.lang.reflect.Method m = prefs.getDeclaredMethod("gameEnv", android.content.Context.class, String.class);
            m.setAccessible(true);
            Object env = m.invoke(null, act, titleId);
            if (env == null) return null;
            for (String line : env.toString().split("\n")) {
                String l = line.trim();
                if (l.startsWith("PN_BUILD_ID=")) { String id = l.substring("PN_BUILD_ID=".length()).trim(); return id.isEmpty() ? null : id; }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /** Re-reads only the installed/local state after an install/switch/forget finishes - never on a progress tick (the same fix as the settings section's cache) */
    private void refreshLocalState() {
        if (packageName == null || root == null) return;
        localVersions = CompanionPort.localVersions(root, packageName);
        activeVersion = CompanionPort.installedVersion(root, packageName);
        if ("?".equals(activeVersion)) activeVersion = null;
        activeVerified = activeVersion != null && CompanionPort.installedVerified(root, packageName);
    }

    private void render() {
        box.removeAllViews();
        if (loading) {   // 网络目录加载时使用应用内滑动进度条，避免文字刷屏
            android.widget.ProgressBar bar = Strip.card(act);
            bar.setIndeterminate(true);
            PUi.add(box, bar, 8);
            return;
        }
        if (loadError != null && versions.isEmpty()) { PUi.add(box, PUi.body(act, "无法加载目录。请检查网络连接后重新打开。"), 0); return; }
        if (root == null) { PUi.add(box, PUi.body(act, "请先构建游戏，双屏插件将安装到构建目录旁。"), 0); return; }
        if (versions.isEmpty()) { PUi.add(box, PUi.body(act, "此游戏暂无双屏插件。"), 0); return; }
        PUi.add(box, PUi.small(act, busy ? busyText : PUi.joined("共 " + versions.size() + " 个版本", "最新在前")), 0);
        if (activeVersion != null) {
            LinearLayout actions = PUi.row(act);
            android.widget.Button removeBtn = PUi.button(act, "移除双屏插件", PUi.Kind.QUIET, v -> removeCompanion());
            removeBtn.setEnabled(!busy);
            actions.addView(removeBtn, PUi.wrap());
            PUi.add(box, actions, 8);
        }
        LinearLayout card = PUi.add(box, PUi.listCard(act), 14);
        for (CompanionPort.Item item : versions) card.addView(row(item));
    }

    private LinearLayout row(CompanionPort.Item item) {
        boolean isActive = item.version.equals(activeVersion);
        boolean isLocal = localVersions.contains(item.version);
        boolean installable = isLocal || (item.sha256 != null || item.sha256Url != null);   // Found in review: a digest-less release is refused by Installer anyway; grey it out here too rather than let the user hit the error
        String state = isActive ? (activeVerified ? "已安装并已校验。" : "已安装，未校验。")
                : !installable ? "无校验码，无法安装。" : isLocal ? "已保存在本机。" : "";
        String line = state + (item.date.isEmpty() ? "" : day(item.date, "yyyy年M月d日") + "，") + size(item.size) + "。";
        String summary = CompanionNotes.summary(item.notes);
        PUi.Setting s = new PUi.Setting(act, "", item.version, v -> showVersion(item));
        Icons.tile((android.widget.TextView) s.view.getChildAt(0), "companion");
        s.value(summary.isEmpty() ? line : line + "\n" + summary);
        if (!isActive) {
            PUi.Kind kind = !isLocal ? PUi.Kind.PRIMARY : PUi.Kind.TONAL;
            android.widget.Button b = PUi.button(act, label(item), kind, v -> install(item, isLocal));
            b.setEnabled(!busy && installable);
            s.view.addView(b);
            if (isLocal) {
                android.widget.Button forget = PUi.button(act, "清除本地缓存", PUi.Kind.QUIET, v -> forget(item));
                forget.setEnabled(!busy);
                s.view.addView(forget);
            }
        }
        return s.view;
    }

    /** A version's button: Install with none installed, else Roll back to an older one or Switch to a newer one */
    private String label(CompanionPort.Item item) { return activeVersion == null ? "安装" : isOlderThanActive(item.version) ? "回退" : "切换"; }

    /** True when version is older than the installed one (Roll back's label), false when newer or equal (Switch to's) */
    private boolean isOlderThanActive(String version) { return activeVersion != null && CompanionPort.compareVersions(version, activeVersion) < 0; }

    private static String size(long bytes) { return bytes >= 1 << 20 ? String.format(Locale.US, "%.1f MB", bytes / 1048576.0) : String.format(Locale.US, "%.0f KB", bytes / 1024.0); }

    /** A release's date ("2026-10-29T05:11:33Z") as words in the pattern ("2026年10月29日"); the date as given when it is not one */
    private static String day(String date, String pattern) {
        try { return java.time.LocalDate.parse(date.substring(0, 10)).format(java.time.format.DateTimeFormatter.ofPattern(pattern, Locale.SIMPLIFIED_CHINESE)); }
        catch (RuntimeException e) { return date; }
    }

    /** A version's page: what it is for and where it stands, what it changes (its notes, as text), and its button */
    private void showVersion(CompanionPort.Item item) {
        boolean isActive = item.version.equals(activeVersion);
        boolean isLocal = localVersions.contains(item.version);
        boolean installable = isLocal || (item.sha256 != null || item.sha256Url != null);
        LinearLayout page = new LinearLayout(act);
        page.setOrientation(LinearLayout.VERTICAL);
        LinearLayout notes = PUi.add(page, PUi.card(act), 0);   // what is new first; the details stay small below it
        String body = CompanionNotes.body(item.notes);
        if (body.isEmpty()) notes.addView(PUi.small(act, "此版本没有发布说明。"));
        else {
            notes.setPadding(PUi.dp(act, 8), PUi.dp(act, 8), PUi.dp(act, 8), PUi.dp(act, 8));   // the text's own focus ring sits inside
            notes.addView(GitHubTextStyle.view(act, body));
        }
        LinearLayout facts = PUi.add(page, new LinearLayout(act), 14);
        facts.setOrientation(LinearLayout.VERTICAL);
        facts.setPadding(PUi.dp(act, 4), 0, PUi.dp(act, 4), 0);
        String game = CompanionNotes.gameVersion(item.notes);
        if (!game.isEmpty()) fact(facts, "适用游戏版本", game);
        if (!item.date.isEmpty()) fact(facts, "发布日期", day(item.date, "yyyy年M月d日"));
        fact(facts, "文件大小", size(item.size));
        fact(facts, "校验码", isActive ? (activeVerified ? "已验证" : "未验证（由旧版应用安装）")
                : installable ? "安装前自动校验" : "未提供校验码，无法安装");
        AlertDialog.Builder b = PUi.sheet(act, "版本 " + item.version, page).setNegativeButton("关闭", null);
        if (!isActive && installable && !busy) b.setPositiveButton(label(item), (d, w) -> install(item, isLocal));
        b.show();
    }

    /** A detail under the notes: its name, and the detail beside it, both small */
    private void fact(LinearLayout box, String name, String value) {
        LinearLayout r = PUi.row(act);
        r.setGravity(android.view.Gravity.TOP);
        r.addView(PUi.small(act, name), new LinearLayout.LayoutParams(PUi.dp(act, 120), LinearLayout.LayoutParams.WRAP_CONTENT));
        android.widget.TextView v = PUi.small(act, value);
        v.setTextColor(PUi.col(act, dev.nxnative.android.R.color.bn_text));
        r.addView(v, PUi.weight());
        PUi.add(box, r, box.getChildCount() == 0 ? 0 : 4);
    }

    private void install(CompanionPort.Item item, boolean isLocal) {
        if (busy) return;
        busy = true; busyText = isLocal ? "正在切换至 " + item.version + "…" : "正在下载 " + item.version + "…";
        lastProgressRenderAt = 0;
        render();
        new Thread(() -> {
            String err = null; String warning = null;
            try {
                // ctx = act (found in review): refuses with "close the game first" if this app's own ":game" process is alive -
                // swapping the active folder out from under a host that has it open breaks anything it loads lazily by path afterwards.
                if (isLocal) warning = CompanionPort.activateLocalVersion(root, packageName, item.version, knownBuildId, act);
                else warning = CompanionPort.install(item, root, act.getCacheDir(), (what, done, total) -> {
                    long now = System.currentTimeMillis();
                    boolean last = total > 0 && done >= total;
                    if (!last && now - lastProgressRenderAt < 250) return;   // Found in review: throttle to ~4 Hz, not every single chunk
                    lastProgressRenderAt = now;
                    main.post(() -> { busyText = (what.equals("download") ? "正在下载 " : what.equals("verify") ? "正在校验 " : "正在安装 ") + item.version + (total > 0 ? " " + (done * 100 / total) + "%" : "") + "…"; render(); });
                }, knownBuildId, act);
            } catch (IOException | RuntimeException e) { err = e.getMessage() == null ? e.toString() : e.getMessage(); }
            final String ferr = err; final String fwarning = warning;
            main.post(() -> {
                if (act.isFinishing() || act.isDestroyed()) { busy = false; return; }   // the screen closed during the work: no dialog on a gone window
                busy = false;
                refreshLocalState();
                Haptics.play(act.getWindow().getDecorView(), ferr != null ? Haptics.Word.REJECT : Haptics.Word.CLICK);   // the install or switch ended: refused, or done
                if (ferr != null) Toast.makeText(act, "失败：" + ferr, Toast.LENGTH_LONG).show();
                else if (fwarning != null) new AlertDialog.Builder(act).setTitle("已启用 " + item.version).setMessage(fwarning).setPositiveButton("确定", null).show();
                else Toast.makeText(act, "已启用 " + item.version + "，将在下次启动游戏时生效。", Toast.LENGTH_LONG).show();
                render();
            });
        }, "peanuts-companion-switch").start();
    }

    private void forget(CompanionPort.Item item) {
        PUi.confirmDanger(act, "删除本地缓存 " + item.version + "？", "将从本机删除其缓存文件，如有需要可随时从目录重新下载。", "删除", () -> {
            busy = true; busyText = "正在删除 " + item.version + "…";
            render();
            new Thread(() -> {   // Found in review: a recursive delete, off the main thread like every other disk operation here
                String err = null;
                try { CompanionPort.forgetLocalVersion(root, packageName, item.version); } catch (IOException e) { err = e.getMessage() == null ? e.toString() : e.getMessage(); }
                final String ferr = err;
                main.post(() -> {
                    busy = false;
                    if (ferr != null) Toast.makeText(act, "无法删除：" + ferr, Toast.LENGTH_LONG).show();
                    refreshLocalState();
                    render();
                });
            }, "peanuts-companion-forget").start();
        });
    }

    private void removeCompanion() {
        PUi.confirmDanger(act, "移除双屏插件？", "将删除本机上 " + gameName + " 的双屏插件（含所有本地缓存版本），您可随时从目录重新安装。游戏本体与存档不受影响。", "移除", () -> {
            busy = true; busyText = "正在移除双屏插件…";
            render();
            new Thread(() -> {   // Found in review: off the main thread
                String err = null;
                try { CompanionPort.remove(root, packageName, act); } catch (IOException e) { err = e.getMessage() == null ? e.toString() : e.getMessage(); }   // ctx = act: refuses while the game is running (found in review)
                final String ferr = err;
                main.post(() -> {
                    busy = false;
                    if (ferr != null) Toast.makeText(act, "失败：" + ferr, Toast.LENGTH_LONG).show();
                    refreshLocalState();
                    render();
                });
            }, "peanuts-companion-remove").start();
        });
    }
}
