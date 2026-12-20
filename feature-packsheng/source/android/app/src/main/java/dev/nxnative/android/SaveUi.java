package dev.nxnative.android;

import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * A game's Back up saves / Restore saves… / Import save… (its Manage sheet), over SaveStore. The save folder is the one the game's next start uses (Folders.save:
 * the app's saves/&lt;id&gt;, the old default beside the game until it is copied in, or the picked one). Each refuses while a game runs (the :game process is
 * alive): the host may be writing the save. While one works, Play waits for it (busy). Nothing here deletes a backup.
 * <ul>
 * <li><b>Back up</b>: to &lt;Switch2&gt;/save-backups/&lt;id&gt;/ on shared storage when the app may write there (All files access), so backups outlive an uninstall.
 *     Otherwise, or when that folder is in app storage (a game copied into the app, a .nup used where it is), the verified backup is made in the app's own
 *     save-backups/&lt;id&gt; and exported as one .zip to a place the user picks (ACTION_CREATE_DOCUMENT), read back and checked (SaveZip).</li>
 * <li><b>Restore</b> lists the backups the app can see: the shared folder's (with All files access) and the app's own; Import save… is offered there too.</li>
 * <li><b>Import</b> takes a .zip (from Back up saves, or a zip of a save folder) or a folder, both through the provider (ContentResolver streams, no /storage path),
 *     unpacked or copied into a staging folder in app storage (zip slip refused), then restored from as a backup is (SaveStore.restore: its manifest checked when
 *     it has one, the current save backed up first, the swap); the staging folder is removed afterwards.</li>
 * </ul>
 */
final class SaveUi {
    static final int PICK_IMPORT_ZIP = 30, PICK_IMPORT_DIR = 31, CREATE_EXPORT = 32;
    private static final Set<String> busy = new HashSet<>();
    private static Game pendingFor;

    private SaveUi() {}

    /** Whether a save operation of this game is running (MainActivity.launch waits) */
    static synchronized boolean busy(String titleId) { return busy.contains(titleId); }

    private static synchronized boolean take(String titleId) { return busy.add(titleId); }

    private static synchronized void give(String titleId) { busy.remove(titleId); }

    /**
     * Whether the game of this save runs now: its process holds the save's lock (GameActivity takes &lt;save&gt;.lock before the save is used and keeps it while the
     * process lives, and the kernel lets it go when the process ends, also after a crash). A :game process left idle, or another game's, does not count
     */
    static boolean gameRunning(Context c, Game g) { return SaveStore.inUse(Folders.save(c, g)); }

    static String stamp() { return new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date()); }

    /** The shared backups folder: &lt;Switch2 root&gt;/save-backups/&lt;id&gt; (Prefs.backupsDir) */
    static File backups(Game g) { return Prefs.backupsDir(new File(g.gameDir), g.titleId); }

    /** The app's own backups folder (SaveZip.appBackups) */
    static File appBackups(Context c, Game g) { return SaveZip.appBackups(AppStorage.root(c), g.titleId); }

    /** Whether Back up saves exports a zip (SaveZip.export: no shared folder the app may write, or it is inside app storage) */
    static boolean exports(Context c, Game g) {
        File s = backups(g);
        return SaveZip.export(s, AppStorage.root(c), Environment.isExternalStorageManager() && SaveZip.writable(s));
    }

    /** Where backups go and where a restore's automatic backup goes: the shared folder, or the app's own when the backup is exported */
    static File target(Context c, Game g) { return exports(c, g) ? appBackups(c, g) : backups(g); }

    /** The Manage sheet's line under Back up saves */
    static String backupLine(Context c, Game g) { return exports(c, g) ? "打包为 .zip 压缩包并保存到所选位置" : "备份到 " + backups(g); }

    static boolean ready(MainActivity a, Game g, String what) {   // PEANUTS: not private (UserSaves.copy)
        File save = UserSaves.save(a, g);   // PEANUTS: the picked user's save (UserSaves), the game's own save folder for the first user
        if (!UserSaves.ready(a, g, what)) return false;   // PEANUTS: a removed user's save is not restored or imported into
        if (save != null && !CopyPlan.inApp(AppStorage.root(a), save.getPath()) && a.needAccess()) return false;   // a save folder on shared storage (picked in Folders)
        if (busy(g.titleId)) { a.error(g.name + " 正在进行存档备份或还原，请稍候。"); return false; }
        if (gameRunning(a, g)) {
            String act = what.equals("restore") ? "还原" : what.equals("import") ? "导入" : what.equals("back up") ? "备份" : what.equals("delete the save") ? "删除存档" : what.equals("copy the save") ? "复制存档" : what.equals("edit") ? "修改存档" : what;
            a.error(g.name + " 正在运行中（正占用存档目录）。请先停止游戏（游戏内面板 › 停止游戏），然后再" + act + "，避免存档写入冲突。");
            return false;
        }
        return true;
    }

    /** Runs work off the main thread with a wait dialog; done gets null or the error */
    static void run(MainActivity a, Game g, String wait, Work work, Done done) {   // PEANUTS: not private (UserSaves.copy)
        if (!take(g.titleId)) return;
        AlertDialog w = new PadFocus.Builder(a).setMessage(wait).setCancelable(false).show();
        new Thread(() -> {
            String err = null;
            Object r = null;
            try { r = work.run(); } catch (IOException | RuntimeException e) { err = e.getMessage(); }
            String fe = err;
            Object fr = r;
            a.runOnUiThread(() -> {
                give(g.titleId);
                w.dismiss();
                done.done(fr, fe);
                UserSaves.changed(a, g);   // PEANUTS: the Saves tab's user cards again (their sizes)
                TotkSaveBridge.notifySaveChanged(g.titleId);
            });
        }, "nx-save").start();
    }

    interface Work { Object run() throws IOException; }
    interface Done { void done(Object result, String error); }

    private static boolean hasSave(File save) {
        for (File p : SaveStore.parts(save).values()) { String[] l = p.list(); if (l != null && l.length > 0) return true; }
        return false;
    }

    static void backup(MainActivity a, Game g) {
        if (!ready(a, g, "back up")) return;
        File save = UserSaves.save(a, g);   // PEANUTS: the picked user's save
        if (!hasSave(save)) { a.error(UserSaves.noSave(a, g) + "，暂无内容可备份。"); return; }   // PEANUTS: UserSaves.noSave (upstream: g.name + " has no save")
        if (exports(a, g)) {   // the picker first: the backup is made when the user has said where its zip goes
            pendingFor = g;
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip")
                    .putExtra(Intent.EXTRA_TITLE, UserSaves.zipName(a, g, stamp()));   // PEANUTS: the user's name in it (upstream: SaveZip.zipName(g.titleId, stamp()))
            Toast.makeText(a, "请选择备份 .zip 压缩包的保存位置", Toast.LENGTH_LONG).show();
            a.startActivityForResult(i, CREATE_EXPORT);
            return;
        }
        File to = backups(g);
        run(a, g, "正在备份" + UserSaves.saveOf(a, g, "存档") + "…", () -> UserSaves.locked(a, g, save, () -> SaveStore.backup(save, to, stamp())), (r, err) -> {   // PEANUTS: whose; the game's lock for another user's
            if (err != null) { Ui.explain(a, "未能创建备份", "无法备份存档。原存档仅被读取，未做任何修改。", err + "\n存档：" + save).setPositiveButton("确定", null).show(); return; }
            SaveStore.Backup b = (SaveStore.Backup) r;
            Ui.explain(a, "存档已备份", "共 " + b.files + " 个文件，" + SaveStore.size(b.bytes) + (b.device ? "（含设备存档）" : "") + "，已逐个文件校验。应用不会自动删除任何备份。",
                    b.dir.getPath()).setPositiveButton("确定", null).show();
        });
    }

    // PEANUTS begin: Delete save data (the game page's Saves tab). The save is backed up first, checked, where Back up saves puts its copies (or in app
    // storage when backups go out as a .zip), so Restore saves can bring it back; then every file of the save's parts is deleted and the game starts as new.
    // With users it is the picked user's save (UserSaves, #422); the device save, every user's, stays then
    static void delete(MainActivity a, Game g) {
        if (!ready(a, g, "delete the save")) return;
        File save = UserSaves.save(a, g);   // the picked user's save (UserSaves)
        boolean keepDevice = save != null && UserSaves.several(a, g) && SaveStore.hasFiles(SaveStore.device(save));   // with users the device save is every user's: it stays
        if (save == null || !(keepDevice ? SaveStore.hasFiles(save) : hasSave(save))) { a.error(UserSaves.noSave(a, g) + "，没有可删除的内容。"); return; }
        String st = stamp();
        File to = target(a, g);
        String whom = UserSaves.forWhom(a, g);   // taken now: a removed user's save, once deleted, is no longer on the tab
        Ui.confirmDanger(a, "删除" + UserSaves.saveOf(a, g, "存档数据") + "？", (UserSaves.removed(a, g) ? "" : "删除后游戏" + whom + "将从头开始。") + "删除前会先完整备份并校验，可随时通过“还原存档”恢复，任何既有备份均不会被删除。" + UserSaves.deleteNote(a, g)
                + (keepDevice ? " 所有用户共用的设备存档部分将保持不变。" : "")
                + "\n\n存档路径：" + save + "\n备份将保存至：" + new File(to, st),
                "删除", () -> {
                    if (!ready(a, g, "delete the save")) return;
                    run(a, g, "正在备份并删除" + UserSaves.saveOf(a, g, "存档") + "…", () -> UserSaves.locked(a, g, save, () -> {
                        SaveStore.Backup b = SaveStore.backup(save, to, st);
                        try (SaveStore.Lock l = SaveStore.lock(save)) {   // the save's lock again for the delete (a game started since the backup holds it: nothing is deleted then)
                            for (java.util.Map.Entry<String, File> part : SaveStore.parts(save).entrySet()) {
                                if (keepDevice && part.getKey().equals(SaveStore.DEVICE)) continue;
                                File[] kids = part.getValue().listFiles(); if (kids != null) for (File k : kids) wipe(k);
                            }
                        }
                        return b;
                    }), (r, err) -> {
                        if (err != null) {
                            Ui.explain(a, "存档未能删除", r == null && !hasSave(save) ? "存档文件已被清除，但收尾步骤出现异常。" : "操作发生异常，剩余存档内容保持原样；若已创建备份，可在“还原存档”中查看。", err + "\n存档：" + save).setPositiveButton("确定", null).show();
                            return;
                        }
                        SaveStore.Backup b = (SaveStore.Backup) r;
                        Ui.explain(a, "存档数据已删除", g.name + whom + " 将从头开始。删除前的原存档（" + b.files + " 个文件，" + SaveStore.size(b.bytes)
                                + "）已备份至“还原存档”。", b.dir.getPath()).setPositiveButton("确定", null).show();
                    });
                });
    }

    private static void wipe(File f) throws IOException {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) wipe(k);
        if (!f.delete() && f.exists()) throw new IOException("could not delete " + f);
    }
    // PEANUTS end

    /** The backup made in app storage, then written as a zip to the picked document, read back and checked */
    private static void exportTo(MainActivity a, Game g, Uri doc) {
        if (!ready(a, g, "back up")) return;
        File save = UserSaves.save(a, g);   // PEANUTS: the picked user's save
        ContentResolver cr = a.getContentResolver();
        run(a, g, "正在备份" + UserSaves.saveOf(a, g, "存档") + "…", () -> {   // PEANUTS: whose
            SaveStore.Backup b = (SaveStore.Backup) UserSaves.locked(a, g, save, () -> SaveStore.backup(save, appBackups(a, g), stamp()));   // PEANUTS: the game's lock for another user's
            try (OutputStream o = cr.openOutputStream(doc, "wt")) {
                if (o == null) throw new IOException("无法写入所选位置");
                SaveZip.write(b.dir, o);
            }
            String bad;
            try (InputStream in = cr.openInputStream(doc)) {
                if (in == null) throw new IOException("无法回读刚生成的 zip 压缩包");
                bad = SaveZip.check(in, b.dir);
            }
            if (bad != null) throw new IOException("zip 压缩包校验与备份不一致（" + bad + "）");
            return b;
        }, (r, err) -> {
            if (err != null) {
                Ui.explain(a, "备份导出失败", "zip 压缩包写入或校验未通过。原存档仅被读取，未做任何修改。", err + "\n压缩包：" + doc)
                        .setPositiveButton("确定", null).show();
                return;
            }
            SaveStore.Backup b = (SaveStore.Backup) r;
            Ui.explain(a, "存档已备份", "共 " + b.files + " 个文件，" + SaveStore.size(b.bytes) + (b.device ? "（含设备存档）" : "")
                    + "，已逐个文件校验并写入你选择的 zip 压缩包。可通过“导入存档…”恢复，同时应用内保留了一份副本（见“还原存档”）。", "压缩包：" + doc + "\n应用内副本：" + b.dir)
                    .setPositiveButton("确定", null).show();
        });
    }

    /** Restore saves…: the backups the app can see (the shared folder's with All files access, the app's own), newest first, and Import save… */
    static void restoreList(MainActivity a, Game g) {
        if (!ready(a, g, "restore")) return;
        List<SaveStore.Backup> l = new ArrayList<>();
        if (Environment.isExternalStorageManager()) l.addAll(SaveStore.list(backups(g)));
        if (!SaveStore.same(appBackups(a, g), backups(g))) l.addAll(SaveStore.list(appBackups(a, g)));
        l.sort(UserSaves.order(a, g));   // PEANUTS: the picked user's backups first, each part newest first (upstream: newest first)
        String[] labels = new String[l.size() + 1];
        for (int i = 0; i < l.size(); i++) {
            SaveStore.Backup b = l.get(i);
            String from = b.source.isEmpty() ? "" : "\n来自 " + new File(b.source).getParentFile().getName() + "/" + new File(b.source).getName();
            labels[i] = UserSaves.label(a, g, b) + SaveStore.when(b.name) + "\n" + b.files + " 个文件，" + SaveStore.size(b.bytes) + (b.device ? "（含设备存档）" : "") + from;   // PEANUTS: whose save it is (UserSaves.label)
        }
        labels[l.size()] = "导入存档…（.zip 压缩包或存档文件夹）";
        new PadFocus.Builder(a).setTitle(l.isEmpty() ? g.name + " 暂无可用备份" : "从以下备份还原" + UserSaves.saveOf(a, g, "存档"))   // PEANUTS: whose
                .setItems(labels, (d, w) -> {
                    if (w == l.size()) importPick(a, g);
                    else confirm(a, g, l.get(w).dir, SaveStore.when(l.get(w).name), null);
                })
                .setNegativeButton("取消", null).show();
    }

    /** Import save…: a .zip or a folder, through the system picker */
    static void importPick(MainActivity a, Game g) {
        if (!ready(a, g, "import")) return;
        new PadFocus.Builder(a).setTitle("选择要导入到" + UserSaves.saveOf(a, g, "存档") + "的来源")   // PEANUTS: whose
                .setItems(new String[] {".zip 压缩包（通过“备份存档”生成或手动打包）", "存档文件夹"}, (d, w) -> {
                    pendingFor = g;
                    if (w == 0) {
                        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                        a.startActivityForResult(i, PICK_IMPORT_ZIP);
                    } else {
                        Toast.makeText(a, "请选择包含存档文件的文件夹", Toast.LENGTH_LONG).show();
                        a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK_IMPORT_DIR);
                    }
                })
                .setNegativeButton("取消", null).show();
    }

    /** MainActivity.onActivityResult: the documents of Back up saves (export) and Import save… */
    static boolean documentResult(MainActivity a, int request, Uri doc) {
        if (request != PICK_IMPORT_ZIP && request != PICK_IMPORT_DIR && request != CREATE_EXPORT) return false;
        Game g = pendingFor;
        pendingFor = null;
        if (g == null) return true;
        if (request == CREATE_EXPORT) exportTo(a, g, doc);
        else stage(a, g, doc, request == PICK_IMPORT_DIR);
        return true;
    }

    /** The picked zip unpacked (or folder copied) into a staging folder in app storage, then restored from (confirm); the staging folder goes afterwards */
    private static void stage(MainActivity a, Game g, Uri doc, boolean tree) {
        if (!ready(a, g, "import")) return;
        ContentResolver cr = a.getContentResolver();
        File base = new File(AppStorage.root(a), "save-import"), st = new File(base, stamp());
        run(a, g, "正在读取存档…", () -> {
            SaveStore.deleteTree(base);   // an import left there when its question was cancelled
            if (tree) copyTree(cr, doc, new File(st, name(cr, DocumentsContract.buildDocumentUriUsingTree(doc, DocumentsContract.getTreeDocumentId(doc)), "save")));
            else try (InputStream in = cr.openInputStream(doc)) {
                if (in == null) throw new IOException("无法打开 zip 压缩包");
                SaveZip.unpack(in, st);
            }
            return SaveZip.importRoot(st);
        }, (r, err) -> {
            if (err != null) {
                SaveStore.deleteTree(st);
                Ui.explain(a, "未能导入", "无法将该" + (tree ? "文件夹" : "压缩包") + "识别为有效的游戏存档，未做任何修改。", err + "\n" + doc).setPositiveButton("确定", null).show();
                return;
            }
            confirm(a, g, (File) r, tree ? "所选文件夹" : "所选压缩包", () -> SaveStore.deleteTree(st));
        });
    }

    private static String name(ContentResolver cr, Uri u, String or) {
        try (Cursor c = cr.query(u, new String[] {DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            String n = c != null && c.moveToFirst() ? CopyPlan.safeName(c.getString(0)) : null;
            return n != null ? n : or;
        } catch (RuntimeException e) {
            return or;
        }
    }

    /** A picked folder's files copied through the provider into to (names checked: a name with a path separator is refused); at most SaveZip's limits */
    private static void copyTree(ContentResolver cr, Uri tree, File to) throws IOException {
        long[] left = {SaveZip.MAX_FILES, SaveZip.MAX_BYTES};
        copyTree(cr, tree, DocumentsContract.getTreeDocumentId(tree), to, left);
    }

    private static void copyTree(ContentResolver cr, Uri tree, String doc, File to, long[] left) throws IOException {
        if (!to.isDirectory() && !to.mkdirs()) throw new IOException("cannot make " + to);
        String[] cols = {DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE};
        try (Cursor c = cr.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, doc), cols, null, null, null)) {
            if (c == null) throw new IOException("cannot list " + to.getName());
            byte[] buf = new byte[1 << 16];
            while (c.moveToNext()) {
                String n = CopyPlan.safeName(c.getString(1));
                if (n == null) throw new IOException("a file in " + to.getName() + " has a name the app cannot use: " + c.getString(1));
                File f = new File(to, n);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(2))) { copyTree(cr, tree, c.getString(0), f, left); continue; }
                if (--left[0] < 0) throw new IOException("the folder has more than " + SaveZip.MAX_FILES + " files: it is not a save");
                try (InputStream in = cr.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))); OutputStream o = new FileOutputStream(f)) {
                    if (in == null) throw new IOException("cannot open " + n);
                    for (int k; (k = in.read(buf)) > 0; ) {
                        if ((left[1] -= k) < 0) throw new IOException("the folder holds more than " + (SaveZip.MAX_BYTES >> 30) + " GiB: it is not a save");
                        o.write(buf, 0, k);
                    }
                }
            }
        }
    }

    private static void confirm(MainActivity a, Game g, File from, String what, Runnable after) {
        File save = UserSaves.save(a, g);   // PEANUTS: the picked user's save
        String why = SaveStore.refuseSource(from, save);
        if (why != null) { if (after != null) after.run(); a.error("未能还原：" + why + "。"); return; }
        String st = stamp();
        File to = target(a, g);
        Ui.confirmDanger(a, "还原" + UserSaves.saveOf(a, g, "存档") + "？", UserSaves.yours(a, g) + "将被替换为" + what + "。替换前会先完整校验并备份当前存档，可随时通过“还原存档…”撤销，任何既有备份均不会被删除。" + UserSaves.restoreNote(a, g, from) + "\n\n当前存档路径：" + save + "\n替换前备份至：" + new File(to, st + SaveStore.BEFORE_RESTORE),   // PEANUTS: restoreNote
                "还原", () -> {
                    if (!ready(a, g, "restore")) { if (after != null) after.run(); return; }
                    run(a, g, "正在还原" + UserSaves.saveOf(a, g, "存档") + "…", () -> UserSaves.locked(a, g, save, () -> SaveStore.restore(from, save, to, st)), (r, err) -> {   // PEANUTS: whose; the game's lock for another user's
                        if (after != null) after.run();
                        if (err != null) {
                            Ui.explain(a, "未能还原", "原存档保持不变" + (SaveStore.pending(save) ? "，但有未完成的交换操作将在下次备份、还原或启动游戏时自动完成" : "")
                                    + "。", err + "\n存档：" + save).setPositiveButton("确定", null).show();
                            return;
                        }
                        SaveStore.Restored x = (SaveStore.Restored) r;
                        Toast.makeText(a, "已还原 " + x.now.files + " 个文件（" + SaveStore.size(x.now.bytes) + (x.parts.contains(SaveStore.DEVICE) ? "，含设备存档" : "") + "）"
                                + (x.before != null ? "；原有存档已备份至 " + x.before.dir : ""),
                                Toast.LENGTH_LONG).show();
                    });
                });
    }
}
