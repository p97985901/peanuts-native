package dev.peanuts.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.widget.LinearLayout;

import java.io.IOException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.function.Consumer;

import dev.peanuts.build.BuildLogBundle;
import dev.peanuts.build.Kits;
import dev.peanuts.build.KitsAhead;
import dev.peanuts.build.ModKits;
import dev.peanuts.mods.ModPort;

/**
 * The mod kit of a mod that is being added or converted (peanuts/docs/BUILD-KITS.md, "Mod kits"): the newest one this app can run, from the releases when the player
 * allowed downloads, else from this device. Called by the worker that installs the mod, which waits here for the player's answer when there is something to ask:
 * whether to download (a kit is 64 KB), or what to do when that failed. Nothing is fetched before the yes.
 */
public final class ModKitGet {
    private ModKitGet() {}

    /** No kit, and why, in player words: nothing was installed or changed */
    public static final class NoKit extends IOException { NoKit(String why) { super(why); } }

    private enum Answer { ALLOW, HERE, FILE, AGAIN, CANCEL }

    private static boolean offered;   // in this run of the app, the player kept to the kit that is here: not asked again at the next mod

    /** User-facing explanation for a kit download error; the underlying English exception remains in the log for debugging. */
    private static String downloadFailure(IOException error) {
        String message = error.getMessage();
        if (message == null || message.isEmpty()) return "无法连接网络，请检查网络后重试。";
        if (message.toLowerCase(java.util.Locale.ROOT).contains("checksum")) return "下载文件校验失败。";
        if (message.contains("newer app")) return "模组套件需要更新版本的应用。";
        if (message.contains("not a mod kit") || message.contains("not a zip this app reads")) return "下载的模组套件文件格式无效。";
        int http = message.indexOf("HTTP ");
        if (http >= 0) {
            String status = message.substring(http);
            int end = status.indexOf(')');
            if (end >= 0) status = status.substring(0, end);
            return "服务器返回错误（" + status + "）。请稍后重试。";
        }
        return "无法下载或校验模组套件。请检查网络后重试。";
    }

    /** Off the UI thread. say: what goes on, for the row or the dialog that shows the install */
    public static ModPort port(Activity a, ModKits.Mod mod, Consumer<String> say) throws NoKit {
        Context app = a.getApplicationContext();
        Kits.Log log = s -> android.util.Log.i("peanuts", s);
        boolean picked = false;   // the player gave a kit file: that is the kit then
        while (true) {
            String failed = null;
            boolean may = ModKits.fetches() && Kits.allowed(app);
            if (may) {
                say.accept("正在获取模组套件…");
                ModKits.refresh(app, log);
                ModKits.Kit k = ModKits.newest(app, mod.titleId, mod.port, false);
                if (k != null && !ModKits.here(app, k)) {
                    try { ModKits.download(app, k); } catch (IOException e) { failed = downloadFailure(e); log.line("mod kit " + k + ": " + e); }
                }
            }
            ModKits.Kit newest = ModKits.newest(app, mod.titleId, mod.port, false);
            if (newest == null) throw new NoKit(mod.name + " 所需的模组套件需要更新版本的 " + a.getString(dev.nxnative.android.R.string.app_name) + "，未做任何修改。");
            ModPort here = ModKits.here(app, mod.titleId, mod.port, log);
            boolean ask = here == null || !may && ModKits.fetches() && !offered && !picked;
            if (!ask) { say.accept("模组套件 " + here.version + "。"); return here; }
            switch (ask(a, mod, newest, here, may, failed)) {
                case ALLOW: Kits.allow(app, true); KitsAhead.schedule(app); break;
                case HERE: offered = true; break;
                case FILE: file(a); picked = true; break;
                case AGAIN: break;
                default: throw new NoKit(mod.name + " 原先适配游戏的其他版本，需通过其模组套件转换后方可运行。未提供套件，已取消修改。");
            }
        }
    }

    /** The question, on the UI thread, and the player's answer; a page that goes away under it is a Cancel */
    private static Answer ask(Activity a, ModKits.Mod mod, ModKits.Kit k, ModPort here, boolean may, String failed) {
        BlockingQueue<Answer> answer = new ArrayBlockingQueue<>(1);
        a.runOnUiThread(() -> {
            if (a.isFinishing() || a.isDestroyed()) { answer.offer(Answer.CANCEL); return; }
            LinearLayout box = new LinearLayout(a);
            box.setOrientation(LinearLayout.VERTICAL);
            String size = BuildLogBundle.size(k.size);
            PUi.add(box, PUi.body(a, here != null ? mod.name + " 安装时需要对应模组套件。设备本地已有版本 " + here.version + "；允许下载后可使用最新版本。"
                    : !ModKits.fetches() ? mod.name + " 适配游戏的其他版本，需要模组套件进行转换，但当前应用已禁止下载。请手动选取本地套件文件。"
                    : !may ? mod.name + " 原先适配游戏的其他版本，需要下载模组套件（约 " + size + "，只需下载一次）将其转换适配当前版本。"
                    : "未能下载 " + mod.name + " 所需的模组套件版本 " + k.version + (failed == null ? "。" : "（" + failed + "）。")), 0);
            PUi.add(box, PUi.small(a, "套件文件来自 GitHub 上的 " + a.getString(dev.nxnative.android.R.string.app_name) + " 发布页，可在设置中随时关闭下载。应用绝不会下载模组本体。"), 6);
            AlertDialog.Builder d = PUi.sheet(a, here != null ? mod.name + " 的模组套件" : may ? "模组套件下载失败" : mod.name + " 需要模组套件", box);
            if (ModKits.fetches()) d.setPositiveButton(may ? "重试" : "允许下载", Feel.confirm((x, w) -> answer.offer(may ? Answer.AGAIN : Answer.ALLOW)));
            if (here != null) d.setNegativeButton("使用 " + here.version, (x, w) -> answer.offer(Answer.HERE));
            else {
                d.setNeutralButton("使用本地套件文件…", (x, w) -> answer.offer(Answer.FILE));
                d.setNegativeButton("取消", (x, w) -> answer.offer(Answer.CANCEL));
            }
            d.setOnDismissListener(x -> answer.offer(here != null ? Answer.HERE : Answer.CANCEL));   // after a button's own answer, which is the first
            d.show();
        });
        try { return answer.take(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return Answer.CANCEL; }
    }

    /** Use a kit file…, and its end: the loop above looks whether the kit is here now */
    private static void file(Activity a) {
        BlockingQueue<Boolean> end = new ArrayBlockingQueue<>(1);
        a.runOnUiThread(() -> KitImportUi.pick(a, null, () -> end.offer(true)));
        try { end.take(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
