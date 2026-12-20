package dev.peanuts.mods;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import dev.nxnative.android.CheatsBridge;
import dev.nxnative.android.R;
import dev.peanuts.ui.Feel;
import dev.peanuts.ui.Icons;
import dev.peanuts.ui.PUi;

/**
 * Mods &amp; Cheats › Add (SPEC-mod-menu.md, Package B 2): a file (.zip or .txt) or a folder from this device, read off the UI thread
 * (CheatImport), then one dialog in the app's AlertDialog look: the cheats for the game's version ("Add cheats"), or why not (another version, another game, no
 * build named, nothing found). A pick with romfs or exefs folders is a mod: it goes to the mod import (ModsSection) on the page's Mods tab. Nothing is downloaded.
 * The pickers' results come back through MainActivity.onActivityResult → dev.peanuts.ui.LibrarySettings.result → {@link #result}.
 */
public final class CheatImportUi {
    private CheatImportUi() {}

    public static final int REQ_FILE = CheatsBridge.REQ_FILE, REQ_FOLDER = CheatsBridge.REQ_FOLDER;   // the cheat rows' codes: this page replaces those rows
    private static final int REQ_SAVE = 93;
    private static boolean waiting;   // a pick of this page is open (the rows' sheet uses the same codes)
    private static String saving;     // the source whose zip the open picker is for

    /** Add: a file or a folder */
    public static void add(Activity a, String titleId) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        AlertDialog[] d = new AlertDialog[1];
        PUi.add(box, PUi.body(a, "从本设备为此游戏添加金手指或模组。应用绝不会从网络下载。"), 0);
        PUi.Setting file = new PUi.Setting(a, "", "选择文件", Feel.row(v -> { d[0].dismiss(); pick(a, false); })).value(".zip 压缩包或 .txt 文本文件").chevron(a);
        Icons.tile((TextView) file.view.getChildAt(0), "list");
        PUi.add(box, file.view, 12);
        PUi.Setting folder = new PUi.Setting(a, "", "选择文件夹", Feel.row(v -> { d[0].dismiss(); pick(a, true); })).value("包含 Atmosphère、Eden、Ryujinx 或模组目录").chevron(a);
        Icons.tile((TextView) folder.view.getChildAt(0), "folder");
        PUi.add(box, folder.view, 4);
        d[0] = PUi.sheet(a, "添加金手指或模组", box).setNegativeButton("取消", null).create();
        Feel.dialog(d[0]);
        d[0].show();
    }

    private static void pick(Activity a, boolean folder) {
        Intent i = folder ? new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE) : new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"application/zip", "application/x-zip-compressed", "text/plain", "application/octet-stream"});
        i.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, Uri.parse("content://com.android.externalstorage.documents/document/primary%3A"));
        try { waiting = true; a.startActivityForResult(i, folder ? REQ_FOLDER : REQ_FILE); }
        catch (android.content.ActivityNotFoundException e) { Toast.makeText(a, "当前设备没有可用的文件选择器。", Toast.LENGTH_LONG).show(); }
    }

    /** A source's sheet › Save as a ZIP: the system's file picker makes the file, named as the source so an import names it the same ({@link #save}) */
    static void saveZip(Activity a, CheatSources.Source s) {
        saving = s.id;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip")
                .putExtra(Intent.EXTRA_TITLE, s.name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "-") + ".zip");
        try { a.startActivityForResult(i, REQ_SAVE); }
        catch (android.content.ActivityNotFoundException e) { Toast.makeText(a, "当前设备没有可用的文件选择器。", Toast.LENGTH_LONG).show(); }
    }

    /** The zip is made whole before the picked file is opened, so a source that cannot be read leaves no half zip */
    private static void save(Activity a, Uri to) {
        CheatsPage.Game g = CheatsPage.shown();
        CheatSources.Source s = g == null || saving == null ? null : CheatSources.find(CheatsBridge.folder(a, g.titleId), saving);
        saving = null;
        if (s == null) { Toast.makeText(a, "未能保存，请重新打开游戏的“模组与金手指”后再试。", Toast.LENGTH_LONG).show(); return; }
        android.content.Context app = a.getApplicationContext();
        new Thread(() -> {
            String msg;
            ByteArrayOutputStream zip = new ByteArrayOutputStream();
            try {
                int n = CheatSources.exportSource(zip, g.titleId, s);
                try (OutputStream os = app.getContentResolver().openOutputStream(to, "wt")) {
                    if (os == null) throw new IOException("无法写入所选位置");
                    zip.writeTo(os);
                }
                msg = "已保存 " + s.name + "（共 " + n + " 个文件）。";
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("peanuts", "cheats: save a source: " + e);
                msg = "未能保存：无法写入该文件，" + s.name + " 保持原样。";
            }
            String fm = msg;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> Toast.makeText(app, fm, Toast.LENGTH_LONG).show());
        }, "peanuts-cheats-save").start();
    }

    /** LibrarySettings.result (PEANUTS: Mods & Cheats' pickers, asked before CheatsBridge's): true when the request was Add's or Save's, the ones this page started */
    public static boolean result(Activity a, int request, int result, Intent data) {
        if (request == REQ_SAVE) {
            if (result == Activity.RESULT_OK && data != null && data.getData() != null) save(a, data.getData());
            return true;
        }
        if (request != REQ_FILE && request != REQ_FOLDER || !waiting) return false;
        waiting = false;
        if (result != Activity.RESULT_OK || data == null || data.getData() == null) return true;
        CheatsPage.Game g = CheatsPage.shown();
        if (g == null) { Toast.makeText(a, "请重新打开游戏的“模组与金手指”页面以完成添加。", Toast.LENGTH_LONG).show(); return true; }
        Uri u = data.getData();
        boolean folder = request == REQ_FOLDER;
        CheatPick.read(a, u, folder, g.titleId, CheatsBridge.builds(g.titleId, g.packDir), "添加金手指或模组", r -> {
            if (r.error != null) { Feel.refused(a); message(a, "未能添加", r.error); return; }
            decide(a, g, r.found, r.name == null ? "所选文件" : r.name, r.from, u, r.display, folder);
        });
        return true;
    }

    /** One dialog for what the pick holds */
    static void decide(Activity a, CheatsPage.Game g, CheatImport.Found f, String what, String from, Uri u, String display, boolean folder) {
        String build = CheatsBridge.builds(g.titleId, g.packDir).stream().findFirst().orElse(null);
        String version = build == null ? null : CheatsBridge.version(g.titleId, build);
        String yours = version != null ? version : "当前版本";
        String kind = folder ? "文件夹" : CheatSources.FROM_ZIP.equals(from) ? "压缩包" : "文件";
        if (f.mod) {   // romfs or exefs: the mod import, which takes a mod's cheats along
            if (!CheatsPage.showMods() || !dev.peanuts.settings.ModsSection.installPicked(a, u, display, folder)) Toast.makeText(a, "请重新打开游戏的“模组与金手指”页面以安装模组。", Toast.LENGTH_LONG).show();
            return;
        }
        if (build == null) { message(a, "请先构建游戏", "金手指必须匹配游戏的特定构建版本，此游戏的构建版本尚未确定。请先完成游戏构建后再添加。"); return; }
        File folderOf = CheatsBridge.folder(a, g.titleId);
        if (!f.forGame.isEmpty()) {
            for (CheatImport.Hit h : f.forGame) {
                CheatSources.Source same = CheatSources.sameAs(folderOf, h.bid, h.text);
                if (same != null && f.forGame.size() == 1) { message(a, "已经添加过了", same.name + " 已包含相同的金手指，无需重复添加。"); return; }
            }
            int n = f.cheats();
            List<String[]> lines = new ArrayList<>();
            lines.add(new String[] {"check", "适配当前版本的 " + n + " 项金手指",
                    "匹配构建 " + CheatsPage.shortBuild(build) + "。" + (f.groups() > 0 ? "共 " + f.groups() + " 个分组。" : "")});
            if (f.unsupported() > 0) lines.add(new String[] {"info", "另有 " + f.unsupported() + " 项暂不支持",
                    "使用了 " + a.getString(R.string.app_name) + " 暂不支持的金手指格式，这些条目将会列出但保持关闭状态。"});
            if (f.restores()) lines.add(new String[] {"info", "已自动跳过“恢复原代码”（Restore Code）", "关闭金手指时，应用会自动恢复游戏的原始代码。"});
            if (!f.otherVersion.isEmpty()) lines.add(new String[] {"info", "另有 " + f.otherVersion.size() + " 个其他版本的文件",
                    "将会一并保留，当游戏切换到对应版本时自动生效。"});
            if (!folder && CheatSources.FROM_ZIP.equals(from)) lines.add(new String[] {"info", "压缩包内不含模组文件", "模组同样在此添加（选择包含 romfs 或 exefs 的压缩包即可）。"});
            dialog(a, "添加金手指", "来自《" + what + "》，用于《" + g.name + "》" + (version != null ? "（" + version + "）" : "") + "。", lines,
                    "取消", null, "添加 " + n + " 项金手指", () -> take(a, f, from, n));
            return;
        }
        if (!f.otherVersion.isEmpty()) {
            List<String> theirs = new ArrayList<>();
            int n = 0;
            for (CheatImport.Hit h : f.otherVersion) { if (!theirs.contains(CheatsPage.shortBuild(h.bid))) theirs.add(CheatsPage.shortBuild(h.bid)); n += h.cheats(); }
            List<String[]> lines = new ArrayList<>();
            lines.add(new String[] {"warning", kind + "中的金手指对应构建：" + String.join("、", theirs),
                    "你的游戏版本：" + yours + "（构建 " + CheatsPage.shortBuild(build) + "）。其中 " + n + " 项金手指的内存位置与当前版本不匹配。"});
            lines.add(new String[] {"info", "请查找适配 " + yours + " 的金手指", "金手指文件需命名为 " + build + ".txt，或以该构建 ID 开头。"});
            dialog(a, "这些金手指适用于其他版本", "金手指仅在与其完全匹配的构建版本下生效。", lines,
                    "仍要保留", () -> take(a, f, from, 0), "确定", null);
            return;
        }
        if (!f.otherGame.isEmpty()) {
            message(a, "这些金手指属于其他游戏", "该" + kind + "中的金手指对应 Title ID " + f.otherGame.get(0).tid + "，与当前游戏不匹配。未添加任何内容。");
            return;
        }
        if (!f.noBuild.isEmpty()) {
            List<String[]> lines = new ArrayList<>();
            lines.add(new String[] {"info", "请将其命名为 " + build + ".txt", "或者如果是为 " + yours + " 制作的，也可在开头加入 build " + build + " 行。"});
            dialog(a, "未指定适用的游戏版本", "金手指文件必须标明适用的构建 ID，未添加任何内容。", lines, null, null, "确定", null);
            return;
        }
        message(a, "未找到金手指", "该" + kind + "中没有可用的金手指文件。金手指应为 Atmosphère、Eden 或 Ryujinx 目录中的文本文件；若为模组，应包含 romfs 或 exefs 目录。");
    }

    /** The pick's sources added (one per Eden or Ryujinx set, else one), on; n: the game's cheats, for the line after */
    private static void take(Activity a, CheatImport.Found f, String from, int n) {
        CheatsPage.Game g = CheatsPage.shown();
        if (g == null) return;
        File folder = CheatsBridge.folder(a, g.titleId);
        List<String> added = new ArrayList<>();
        try {
            long now = System.currentTimeMillis();
            for (Map.Entry<String, Map<String, String>> e : f.sources().entrySet()) added.add(CheatSources.add(folder, e.getKey(), from, e.getValue(), now++).name);
        } catch (IOException | RuntimeException e) {
            Feel.refused(a);
            android.util.Log.w("peanuts", "cheats: adding a source: " + e);
            message(a, "未能添加", "无法将金手指保存到应用存储空间" + (added.isEmpty() ? "" : "（" + String.join("、", added) + " 已保存）") + "。请清理存储空间后再试。");
            CheatsPage.rebuild();
            return;
        }
        Feel.accepted(a);
        Toast.makeText(a, n > 0 ? "已添加 " + n + " 项金手指，请开启你需要的项目。" : "已为其他版本保留此文件。", Toast.LENGTH_LONG).show();
        CheatsPage.rebuild();
    }

    // ---- The dialogs, in the app's AlertDialog look ----

    private static void message(Activity a, String title, String text) {
        AlertDialog d = new AlertDialog.Builder(a).setTitle(title).setMessage(text).setPositiveButton("确定", null).create();
        Feel.dialog(d);
        d.show();
    }

    /** A dialog with a lead and lines of an icon, a heading and a line under it (icon: check, info, warning) */
    private static void dialog(Activity a, String title, String lead, List<String[]> lines, String negative, Runnable onNegative, String positive, Runnable onPositive) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView l = PUi.body(a, lead);
        l.setLineSpacing(0, 1.15f);
        box.addView(l);
        for (String[] line : lines) {
            LinearLayout r = PUi.row(a);
            r.setGravity(android.view.Gravity.TOP);
            TextView tile = PUi.text(a, "", 12, R.color.bn_text, 400);
            tile.setBackground(PUi.round(PUi.col(a, R.color.bn_tint), PUi.dp(a, 10), 0, 0));
            r.addView(tile, new LinearLayout.LayoutParams(PUi.dp(a, 32), PUi.dp(a, 32)));
            Icons.tile(tile, line[0]);
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(PUi.dp(a, 12), PUi.dp(a, 1), 0, 0);
            col.addView(PUi.text(a, line[1], 15, R.color.bn_text, 600));
            TextView sub = PUi.small(a, line[2]);
            sub.setLineSpacing(0, 1.1f);
            col.addView(sub);
            r.addView(col, PUi.weight());
            PUi.add(box, r, 14);
        }
        AlertDialog.Builder b = PUi.sheet(a, title, box);
        if (positive != null) b.setPositiveButton(positive, onPositive == null ? null : Feel.confirm((x, w) -> onPositive.run()));
        if (negative != null) b.setNegativeButton(negative, onNegative == null ? null : (x, w) -> onNegative.run());
        AlertDialog d = b.create();
        Feel.dialog(d);
        d.show();
    }

}
