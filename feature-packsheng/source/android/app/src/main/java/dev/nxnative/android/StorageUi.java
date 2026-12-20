package dev.nxnative.android;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Context;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Settings › Storage: lists what the app wrote that can go (StorageScan), grouped by kind with each item's size and the total, and removes only what the player ticks
 * and confirms. A game's pack and shaders go only through its "Remove game data…", which names every folder first. Saves are never listed or removed (StorageScan's
 * guard; the save folders of every game, picked or default, are added to it here). Refused while a game, Prepare, a copy, a save backup or a pack export runs.
 */
final class StorageUi {
    private StorageUi() {}

    /** Why nothing may be scanned now, or null */
    private static String busy(Context c, List<Game> games) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> l = am == null ? null : am.getRunningAppProcesses();
        if (l != null) for (ActivityManager.RunningAppProcessInfo p : l) {
            if (p.processName == null) continue;
            if (p.processName.endsWith(":game")) return "游戏正在运行：请先停止游戏（点击游戏内悬浮面板 › 停止游戏）。";
            if (p.processName.endsWith(":pack")) return "正在执行准备构建：请先等待其完成或暂停，并关闭应用内的准备页面。";
        }
        if (GameCopy.running()) return "正在将游戏复制到应用内：请等待完成。";
        for (Game g : games) if (SaveUi.busy(g.titleId) || PackUi.busy(g.titleId)) return "“" + g.name + "”正在备份存档或导出构建包：请等待完成。";
        return null;
    }

    /** The app's folders, with every save folder the app knows of protected */
    static StorageScan.Roots roots(Context c, List<Game> games) {
        StorageScan.Roots r = new StorageScan.Roots(AppStorage.root(c), c.getFilesDir(), c.getCacheDir(), c.getNoBackupFilesDir());
        Set<String> ids = new LinkedHashSet<>();
        for (Profile p : Profile.all()) ids.add(p.titleId);
        for (Game g : games) {
            ids.add(g.titleId);
            r.save(Folders.save(c, g));
            r.save(Prefs.oldSaveDefault(new File(g.gameDir), g.titleId));
        }
        for (String id : ids) {
            String picked = Prefs.folder(c, "save_" + id);
            if (picked != null) r.save(new File(picked));
            r.save(AppStorage.save(c, id));
        }
        return r;
    }

    static List<StorageScan.Listed> listed(List<Game> games) {
        List<StorageScan.Listed> l = new ArrayList<>();
        for (Game g : games) l.add(new StorageScan.Listed(g.titleId, g.gameDir, g.packDir));
        return l;
    }

    static void dialog(MainActivity a) {
        List<Game> games = Game.load(a);
        String why = busy(a, games);
        if (why != null) { a.error(why); return; }
        AlertDialog wait = new PadFocus.Builder(a).setMessage("正在扫描应用存储空间…").setCancelable(false).show();
        Context app = a.getApplicationContext();
        new Thread(() -> {
            StorageScan.Roots r = roots(app, games);
            List<StorageScan.Item> items = StorageScan.scan(r, listed(games), BuildConfig.NX_DMSH_VK_CHAIN, Updater.pending());
            a.runOnUiThread(() -> {
                wait.dismiss();
                if (!gone(a)) show(a, r, games, items);
            });
        }, "nxstorage-scan").start();
    }

    private static boolean gone(Activity a) { return a.isFinishing() || a.isDestroyed(); }

    private static void show(MainActivity a, StorageScan.Roots r, List<Game> games, List<StorageScan.Item> items) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView total = Ui.body(a, "");
        box.addView(total);
        List<CheckBox> boxes = new ArrayList<>();
        List<StorageScan.Item> order = new ArrayList<>();
        Runnable sum = () -> {
            long n = 0;
            for (int i = 0; i < boxes.size(); i++) if (boxes.get(i).isChecked()) n += order.get(i).bytes;
            total.setText("已找到可清理项共 " + StorageScan.bytes(StorageScan.total(items)) + "；已勾选 " + StorageScan.bytes(n) + "。存档绝不会被列出或删除。");
        };
        if (items.isEmpty()) Ui.add(box, Ui.small(a, "暂无需要清理的项目。"), 8);
        for (Map.Entry<StorageScan.Kind, List<StorageScan.Item>> e : StorageScan.byKind(items).entrySet()) {
            StorageScan.Kind k = e.getKey();
            Ui.add(box, Ui.section(a, k.title + " · " + StorageScan.bytes(StorageScan.total(e.getValue()))), 16);
            Ui.add(box, Ui.small(a, k.about), 2);
            for (StorageScan.Item it : e.getValue()) {
                CheckBox cb = new CheckBox(a);
                cb.setText(it.label + " · " + StorageScan.bytes(it.bytes));
                cb.setChecked(k.preselected);
                cb.setOnCheckedChangeListener((b, on) -> sum.run());
                Ui.add(box, cb, 2);
                boxes.add(cb);
                order.add(it);
            }
        }
        sum.run();
        if (!games.isEmpty()) {
            Ui.add(box, Ui.section(a, "单个游戏数据"), 16);
            Ui.add(box, Ui.small(a, "游戏留在列表中时，其构建包与着色器会保留。“移除游戏数据…”会在确认前先列出具体包含的内容。"), 2);
        }
        AlertDialog[] d = {null};
        for (Game g : games) Ui.add(box, Ui.button(a, "移除“" + g.name + "”数据…", Ui.Kind.TONAL, v -> { d[0].dismiss(); gameData(a, r, games, g); }), 6);
        AlertDialog.Builder b = Ui.sheet(a, "存储空间", box).setNegativeButton("关闭", null);
        if (!items.isEmpty()) b.setPositiveButton("清理已勾选项", (x, w) -> {
            List<StorageScan.Item> pick = new ArrayList<>();
            for (int i = 0; i < boxes.size(); i++) if (boxes.get(i).isChecked()) pick.add(order.get(i));
            if (pick.isEmpty()) return;
            confirm(a, r, "确定删除这 " + pick.size() + " 项？", pick, null);
        });
        d[0] = b.show();
    }

    private static void gameData(MainActivity a, StorageScan.Roots r, List<Game> games, Game g) {
        List<StorageScan.Item> l = StorageScan.gameData(r, listed(List.of(g)).get(0), listed(games));
        if (l.isEmpty()) { a.error("“" + g.name + "”在应用存储中没有可清理的数据（构建包位于其他目录或尚未构建）。存档绝不会被删除。"); return; }
        confirm(a, r, "确定移除“" + g.name + "”的数据？", l, "游戏仍会保留在列表中；下次启动需重新执行“构建”（或“导入构建包…”）。您的存档会完整保留。");
    }

    /** Names exactly what goes, then removes it off the UI thread (each item checked by the guard again) */
    private static void confirm(MainActivity a, StorageScan.Roots r, String title, List<StorageScan.Item> pick, String note) {
        List<StorageScan.Item> l = StorageScan.distinct(pick);
        StringBuilder m = new StringBuilder();
        for (StorageScan.Item it : l) m.append("· ").append(it.label).append(" (").append(StorageScan.bytes(it.bytes)).append(")\n");
        m.append("\n总计 ").append(StorageScan.bytes(StorageScan.total(l))).append("，此操作不可撤销。");
        if (note != null) m.append(" ").append(note);
        else m.append(" 存档绝不会被删除。");
        Ui.confirmDanger(a, title, m, "删除", () -> {
            String why = busy(a, Game.load(a));   // something may have started while the list showed
            if (why != null) { a.error(why); return; }
            AlertDialog wait = new PadFocus.Builder(a).setMessage("正在清理…").setCancelable(false).show();
            new Thread(() -> {
                StorageScan.Result res = StorageScan.delete(r, l);
                a.runOnUiThread(() -> {
                    wait.dismiss();
                    if (gone(a)) return;
                    a.refresh();
                    String done = "已释放 " + StorageScan.bytes(res.freed) + " 空间。";
                    if (res.problems.isEmpty()) new PadFocus.Builder(a).setMessage(done).setPositiveButton("确定", null).show();
                    else Ui.explain(a, "部分项目未能删除", done, String.join("\n", res.problems)).setPositiveButton("确定", null).show();
                });
            }, "nxstorage-remove").start();
        });
    }
}
