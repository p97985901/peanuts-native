package dev.peanuts.mods;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.util.Map;

/**
 * "Install mod…" (DESIGN-MODS.md, this task's step 1; dev.peanuts.settings.ModsSection): the system pickers (folder or zip), resolved to a real path exactly as
 * {@code dev.peanuts.ui.LibrarySettings}' own pickers do (a cloud-provider document with no real path is refused with the same wording), then handed
 * to {@link ModImporter} off the UI thread with a progress callback. Request codes and the {@code onActivityResult} hookup live in
 * {@code LibrarySettings} (which already owns that range); this class only does the picking UI and the import work once a path is in hand, so it has
 * no dependency on {@code dev.peanuts.ui} beyond the one small path-resolution call every other picker in this app already makes the same way.
 */
public final class ModImportUi {
    private ModImportUi() {}

    private static final Handler UI = new Handler(Looper.getMainLooper());

    public interface Callback {
        void onDone(boolean ok, String message);
        /** The mod's folder once it is installed, right before onDone (ModCatalogUi writes where it came from beside it) */
        default void installed(File mod) {}
    }

    /** "Install mod…": folder or zip, same two-choice shape as Settings › Library's "Firmware" picker */
    public static void pick(Activity a, String titleId, Runnable onFolder, Runnable onZip) {
        dev.peanuts.ui.Sheet.Body box = new dev.peanuts.ui.Sheet.Body(a);
        android.app.AlertDialog[] d = new android.app.AlertDialog[1];
        box.addView(dev.peanuts.ui.PUi.body(a, "请选择模组文件夹（包含 romfs/exefs，或采用 Atmosphère 目录结构）、ZIP 压缩包或 TKCL 模组包。"
                + "ZIP 内的 TKCL 会被检测；多份 TKCL 或包内选项需要你明确选择。暂不支持 7z、RAR 等格式，也不会调用外部解压工具。"
                + "这里只添加设备上已有的文件，不会下载模组或查询在线目录。"));
        box.addView(row(a, "📁", "文件夹", v -> { d[0].dismiss(); onFolder.run(); }));
        box.addView(row(a, "🗜️", "ZIP / TKCL 压缩包", v -> { d[0].dismiss(); onZip.run(); }));
        d[0] = sheet(a, "安装模组", box);
        d[0].show();
    }

    public static void pickFolder(Activity a, int request) {
        Toast.makeText(a, "请选择模组文件夹", Toast.LENGTH_LONG).show();
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.putExtra(DocumentsContract.EXTRA_INITIAL_URI, Uri.parse("content://com.android.externalstorage.documents/document/primary%3A"));
        a.startActivityForResult(i, request);
    }

    public static void pickZip(Activity a, int request) {
        Toast.makeText(a, "请选择模组 ZIP 或 TKCL 文件", Toast.LENGTH_LONG).show();
        // TKCL is a binary metadata header followed by a ZIP payload and has no standard Android MIME type.
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
        i.putExtra(DocumentsContract.EXTRA_INITIAL_URI, Uri.parse("content://com.android.externalstorage.documents/document/primary%3A"));
        a.startActivityForResult(i, request);
    }

    /** A picked folder's tree result (ACTION_OPEN_DOCUMENT_TREE): resolved to a real path (as every other folder picker in this app does), then
     *  imported directly from there — no separate staging copy for the folder case, since the source is already real files on the device's own
     *  storage and {@link ModImporter} never writes into it. {@code progress} and {@code done} are called on the main thread. */
    public static void importFolder(Activity a, Uri tree, File modsRoot, String titleId, String displayName, Map<String, String> gameBuilds, ModPort.GameFiles gameFiles, ProgressUi progress, Callback done) {
        String path = treeToPath(tree);
        if (path == null) { done.onDone(false, path("refused", tree)); return; }
        File staging = new File(path);
        progress.onProgress(0, 0, "正在检查可用空间…");
        ModImportHold.hold(a);   // the process stays while the page goes (ModImportHold)
        // The free-space check walks the whole source tree (ModImporter.freeSpaceProblem → estimateSize), which for a multi-GB romfs mod is real
        // disk I/O: off the UI thread, same as the copy that follows it, never a synchronous stat walk on the main thread
        new Thread(() -> {
            try {
                String problem;
                try { problem = ModImporter.freeSpaceProblem(staging, modsRoot); } catch (RuntimeException e) { problem = "Could not read that folder: " + e; }   // always an end: the section waits for done
                final String fproblem = problem;
                if (fproblem != null) { UI.post(() -> done.onDone(false, fproblem)); return; }
                try { doImport(a, staging, null, modsRoot, titleId, displayName, gameBuilds, gameFiles, false, true, progress, done); }
                catch (RuntimeException e) { UI.post(() -> done.onDone(false, "Could not install the mod: " + (e.getMessage() == null ? e.toString() : e.getMessage()))); }   // always an end, as for a zip
            } finally {
                UI.post(() -> ModImportHold.release(a));
            }
        }, "peanuts-mod-import").start();
    }

    /** A picked ZIP/TKCL result (ACTION_OPEN_DOCUMENT): local files are read in place; content providers are copied once to bounded cache storage. */
    public static void importZip(Activity a, Uri doc, File modsRoot, String titleId, String displayNameHint, Map<String, String> gameBuilds,
                                 ModPort.GameFiles gameFiles, ProgressUi progress, Callback done) {
        String local = documentToPath(doc);
        String displayName = displayNameHint != null ? ModImporter.nameFromPickedDisplayName(displayNameHint)
                : local != null ? ModImporter.nameFromPickedDisplayName(new File(local).getName()) : null;
        boolean tkclHint = isTkclName(displayNameHint) || isTkclName(local);
        if (local != null && new File(local).isFile()) {
            extractAndImport(a, new File(local), null, modsRoot, titleId, displayName, gameBuilds, gameFiles, true, tkclHint, progress, done);
            return;
        }
        progress.onProgress(0, 0, "正在复制 ZIP / TKCL 文件…");
        ModImportHold.hold(a);
        new Thread(() -> {
            try {
                File tmp = new File(a.getCacheDir(), "mod_import_" + System.nanoTime() + ".archive");
                try (InputStream in = a.getContentResolver().openInputStream(doc); OutputStream out = new java.io.FileOutputStream(tmp)) {
                    if (in == null) throw new IOException("未能读取所选文件");
                    byte[] buf = new byte[1 << 20];
                    int n;
                    long total = 0;
                    while ((n = in.read(buf)) != -1) {
                        if (n == 0) continue;
                        if (n > (16L * 1024 * 1024 * 1024) - total) throw new IOException("归档文件超过 16 GiB 大小限制");
                        out.write(buf, 0, n);
                        total += n;
                    }
                } catch (IOException | RuntimeException e) {
                    android.util.Log.w("peanuts", "mods: copying the picked archive failed", e);
                    tmp.delete();
                    UI.post(() -> done.onDone(false, "复制所选 ZIP / TKCL 文件失败。请检查文件是否可读取，以及设备剩余空间是否充足。"));
                    return;
                }
                boolean detectedTkcl = tkclHint || TkclReader.hasMagic(tmp);
                UI.post(() -> extractAndImport(a, tmp, tmp, modsRoot, titleId, displayName, gameBuilds, gameFiles,
                        true, detectedTkcl, progress, done));
            } finally {
                UI.post(() -> ModImportHold.release(a));
            }
        }, "peanuts-mod-copy").start();
    }

    /** Import an archive already on disk; shared ZIPs stay in place and app-owned staging files are removed afterward. */
    public static void importZipFile(Activity a, File zip, boolean own, File modsRoot, String titleId, String displayNameHint,
                                     Map<String, String> gameBuilds, ModPort.GameFiles gameFiles, ProgressUi progress, Callback done) {
        String displayName = displayNameHint == null ? null : ModImporter.nameFromPickedDisplayName(displayNameHint);
        boolean tkcl = isTkclName(displayNameHint) || TkclReader.hasMagic(zip);
        extractAndImport(a, zip, own ? zip : null, modsRoot, titleId, displayName, gameBuilds, gameFiles, true, tkcl, progress, done);
    }

    /** Installs a verified GameBanana archive via the same hardened importer; its manifest starts disabled. */
    public static void importDownloadedArchive(Activity a, File archive, File modsRoot, String titleId, String displayName,
                                               Map<String, String> gameBuilds, ModPort.GameFiles gameFiles,
                                               ProgressUi progress, Callback done) {
        if (archive == null || !archive.isFile()) { done.onDone(false, "GameBanana 暂存文件不存在；请重新下载。"); return; }
        String lower = archive.getName().toLowerCase(java.util.Locale.ROOT);
        boolean tkcl = isTkclName(lower) || TkclReader.hasMagic(archive);
        if (!tkcl && !lower.endsWith(".zip")) { done.onDone(false, "只支持 ZIP 或 TKCL；文件仍保留在暂存区。"); return; }
        android.util.Log.i("peanuts", "GameBanana: importing verified staged archive " + archive.getName());
        extractAndImport(a, archive, null, modsRoot, titleId, ModImporter.nameFromPickedDisplayName(displayName),
                gameBuilds, gameFiles, false, tkcl, progress, new Callback() {
                    @Override public void installed(File mod) { done.installed(mod); }
                    @Override public void onDone(boolean ok, String message) {
                        if (!ok) android.util.Log.w("peanuts", "GameBanana archive install failed: " + message);
                        done.onDone(ok, message);
                    }
                });
    }

    public static String localPath(android.content.Context c, Uri doc) {
        String p = documentToPath(doc);
        if (p != null || !"content".equals(doc.getScheme()) || !android.provider.MediaStore.AUTHORITY.equals(doc.getAuthority())) return p;   // another app's provider could name any path, the app's own files too
        // a media item (Downloads, Files: content://media/...) names its file in _data, which this app may read with its storage access: a 4 GB zip is not copied
        try (android.database.Cursor q = c.getContentResolver().query(doc, new String[] {android.provider.MediaStore.MediaColumns.DATA}, null, null, null)) {
            return q != null && q.moveToFirst() && !q.isNull(0) && q.getString(0).startsWith("/") ? q.getString(0) : null;
        } catch (RuntimeException e) { return null; }   // a provider without _data
    }

    private static final String TOTK_TITLE_ID = "0100F2C0115B6000";
    private static final long MAX_PICKED_ARCHIVE_BYTES = 16L * 1024 * 1024 * 1024;
    private static final int MAX_NESTED_TKCL_FILES = 64;

    private static boolean isTkclName(String name) {
        return name != null && name.toLowerCase(java.util.Locale.ROOT).endsWith(".tkcl");
    }

    private static void extractAndImport(Activity a, File archive, File deleteAfter, File modsRoot, String titleId, String displayName,
                                         Map<String, String> gameBuilds, ModPort.GameFiles gameFiles, boolean enableAfterInstall,
                                         boolean tkclHint, ProgressUi progress, Callback done) {
        if (archive == null || !archive.isFile() || archive.length() > MAX_PICKED_ARCHIVE_BYTES) {
            if (deleteAfter != null) deleteAfter.delete();
            done.onDone(false, "归档文件不存在，或超过 16 GiB 大小限制。");
            return;
        }
        if (tkclHint || TkclReader.hasMagic(archive)) {
            importTkcl(a, archive, null, deleteAfter, modsRoot, titleId, gameBuilds, gameFiles, progress, done, false);
            return;
        }
        String problem = sizeProblem(archive, modsRoot);
        if (problem != null) { if (deleteAfter != null) deleteAfter.delete(); done.onDone(false, problem); return; }
        ModImportHold.hold(a);
        new Thread(() -> {
            File staging = new File(a.getCacheDir(), "mod_stage_" + System.nanoTime());
            boolean handedOff = false;
            try {
                if (!staging.mkdirs()) throw new IOException("无法创建 ZIP 暂存文件夹");
                // A mod kit, when this is an ordinary mod ZIP, is resolved before large files are extracted.
                dev.peanuts.build.ModKits.Mod kitMod = dev.peanuts.build.ModKits.of(a, titleId, names(archive));
                ModPort port = kitMod == null ? null : dev.peanuts.ui.ModKitGet.port(a, kitMod, s -> UI.post(() -> progress.onProgress(0, 0, s)));
                long[] read = {0};
                try (InputStream in = new java.io.FilterInputStream(new FileInputStream(archive)) {
                    @Override public int read() throws IOException { int b = super.read(); if (b >= 0) read[0]++; return b; }
                    @Override public int read(byte[] b, int off, int len) throws IOException {
                        int n = super.read(b, off, len);
                        if (n > 0) read[0] += n;
                        return n;
                    }
                }) {
                    ModImporter.Progress p = throttled(progress);
                    ModImporter.extractZip(in, staging, archive.length(), (done2, total, name) ->
                            p.onProgress(Math.min(read[0], total), total, name));
                }
                java.util.List<File> tkcls = findTkclFiles(staging);
                if (!tkcls.isEmpty()) {
                    handedOff = true;
                    UI.post(() -> chooseTkclFile(a, staging, tkcls, selected -> {
                        if (selected == null) {
                            cleanupLater(staging, deleteAfter);
                            done.onDone(false, "已取消 TKCL 导入；原始文件保持不变。");
                        } else {
                            importTkcl(a, selected, staging, deleteAfter, modsRoot, titleId, gameBuilds, gameFiles, progress, done, true);
                        }
                    }));
                    return;
                }
                doImport(a, staging, port, modsRoot, titleId, displayName, gameBuilds, gameFiles,
                        true, enableAfterInstall, progress, done);
            } catch (dev.peanuts.ui.ModKitGet.NoKit e) {
                UI.post(() -> done.onDone(false, e.getMessage()));
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("peanuts", "mods: extracting the picked ZIP failed", e);
                UI.post(() -> done.onDone(false, "解压 ZIP 压缩包失败。请确认文件完整、路径安全且资源规模未超过限制。"));
            } finally {
                if (!handedOff) {
                    ModImporter.deleteTree(staging);
                    if (deleteAfter != null) deleteAfter.delete();
                }
            }
        }, "peanuts-mod-extract").start();
    }

    private interface TkclFileCallback { void onSelected(File file); }

    private static java.util.List<File> findTkclFiles(File root) throws IOException {
        java.util.List<File> out = new java.util.ArrayList<>();
        collectTkclFiles(root, out, 0);
        out.sort((left, right) -> left.getAbsolutePath().compareToIgnoreCase(right.getAbsolutePath()));
        return out;
    }

    private static void collectTkclFiles(File dir, java.util.List<File> out, int depth) throws IOException {
        if (depth > 64) throw new IOException("ZIP 文件夹层级超过安全限制");
        File[] children = dir.listFiles();
        if (children == null) throw new IOException("无法读取 ZIP 暂存目录");
        java.util.Arrays.sort(children, (left, right) -> String.CASE_INSENSITIVE_ORDER.compare(left.getName(), right.getName()));
        for (File child : children) {
            if (child.isDirectory()) collectTkclFiles(child, out, depth + 1);
            else if (child.isFile() && isTkclName(child.getName())) {
                if (out.size() >= MAX_NESTED_TKCL_FILES) throw new IOException("ZIP 内 TKCL 文件数量超过安全限制");
                out.add(child);
            }
        }
    }

    private static void chooseTkclFile(Activity a, File root, java.util.List<File> candidates, TkclFileCallback callback) {
        if (candidates.size() == 1) { callback.onSelected(candidates.get(0)); return; }
        if (a.isFinishing() || a.isDestroyed()) { callback.onSelected(null); return; }
        String prefix = root.getAbsolutePath() + File.separator;
        String[] labels = new String[candidates.size()];
        for (int i = 0; i < labels.length; i++) {
            String path = candidates.get(i).getAbsolutePath();
            labels[i] = path.startsWith(prefix) ? path.substring(prefix.length()) : candidates.get(i).getName();
        }
        final boolean[] decided = {false};
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(a).setTitle("ZIP 内有多个 TKCL")
                .setMessage("请选择要导入的一份 TKCL。不会把多个包或 ZIP 中的其他文件混装；原始下载会保留。")
                .setItems(labels, (d, which) -> { decided[0] = true; callback.onSelected(candidates.get(which)); })
                .setNegativeButton("取消", (d, which) -> { decided[0] = true; callback.onSelected(null); }).create();
        dialog.setOnCancelListener(d -> { if (!decided[0]) { decided[0] = true; callback.onSelected(null); } });
        dialog.show();
    }

    private static void importTkcl(Activity a, File tkcl, File wrapperStaging, File deleteAfter, File modsRoot, String titleId,
                                   Map<String, String> gameBuilds, ModPort.GameFiles gameFiles, ProgressUi progress,
                                   Callback done, boolean fromZip) {
        if (!TOTK_TITLE_ID.equalsIgnoreCase(titleId)) {
            cleanupLater(wrapperStaging, deleteAfter);
            done.onDone(false, "TKCL 是《塞尔达传说 王国之泪》模组格式，仅适用于 Title ID " + TOTK_TITLE_ID + "；当前游戏不匹配，未导入。原下载已保留。");
            return;
        }
        String problem = sizeProblem(tkcl, modsRoot);
        if (problem != null) {
            cleanupLater(wrapperStaging, deleteAfter);
            done.onDone(false, problem);
            return;
        }
        progress.onProgress(0, 0, "正在校验 TKCL 元数据…");
        new Thread(() -> {
            try {
                TkclReader.PackageInfo pack = TkclReader.read(tkcl);
                UI.post(() -> confirmTkcl(a, tkcl, wrapperStaging, deleteAfter, modsRoot, titleId, gameBuilds, gameFiles,
                        progress, done, fromZip, pack));
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("peanuts", "mods: reading TKCL metadata failed", e);
                cleanupLater(wrapperStaging, deleteAfter);
                UI.post(() -> done.onDone(false, "TKCL 文件无效、损坏或包含不受支持的版本/资源。未安装任何内容。"));
            }
        }, "peanuts-tkcl-read").start();
    }

    private static void confirmTkcl(Activity a, File tkcl, File wrapperStaging, File deleteAfter, File modsRoot, String titleId,
                                    Map<String, String> gameBuilds, ModPort.GameFiles gameFiles, ProgressUi progress,
                                    Callback done, boolean fromZip, TkclReader.PackageInfo pack) {
        if (a.isFinishing() || a.isDestroyed()) {
            cleanupLater(wrapperStaging, deleteAfter);
            done.onDone(false, "当前页面已关闭，TKCL 尚未安装；原下载仍保留在暂存区。");
            return;
        }
        StringBuilder message = new StringBuilder("模组：").append(shortText(pack.name, 160));
        if (!pack.version.isEmpty()) message.append("\n版本：").append(pack.version);
        if (!pack.author.isEmpty()) message.append("\n作者：").append(pack.author);
        message.append("\nTKCL 游戏版本：").append(pack.gameVersion);
        if (fromZip) message.append("\n\n此 ZIP 内检测到 TKCL；只会导入你选中的 TKCL，不会混装 ZIP 中的其他文件。");
        if (pack.hasOptions()) message.append("\n\n包内有选项/变体，接下来会逐组要求你选择。");
        if (!pack.dependencies.isEmpty()) {
            java.util.List<String> shown = pack.dependencies.subList(0, Math.min(6, pack.dependencies.size()));
            message.append("\n\n包内声明了依赖（").append(String.join("、", shown.stream().map(x -> shortText(x, 80)).collect(java.util.stream.Collectors.toList())));
            if (pack.dependencies.size() > shown.size()) message.append("等 ").append(pack.dependencies.size()).append(" 项");
            message.append("）。Peanuts 不会自动下载依赖，请确认已具备所需模组。");
        }
        message.append("\n\n安装后默认关闭；源文件不会被删除。Title ID 和现有构建/补丁检查仍会执行。");
        final boolean[] decided = {false};
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(a).setTitle("确认导入 TKCL")
                .setMessage(message.toString())
                .setPositiveButton("继续", (d, which) -> {
                    decided[0] = true;
                    chooseTkclOptions(a, pack, new java.util.HashSet<>(pack.defaultSelection()), 0, selected -> {
                        if (selected == null) {
                            cleanupLater(wrapperStaging, deleteAfter);
                            done.onDone(false, "已取消 TKCL 导入；源文件仍保留。");
                        } else {
                            extractAndInstallTkcl(a, tkcl, pack, selected, wrapperStaging, deleteAfter, modsRoot, titleId,
                                    gameBuilds, gameFiles, progress, done);
                        }
                    });
                })
                .setNegativeButton("取消", (d, which) -> { decided[0] = true; cleanupLater(wrapperStaging, deleteAfter); done.onDone(false, "已取消 TKCL 导入；源文件仍保留。"); })
                .create();
        dialog.setOnCancelListener(d -> { if (!decided[0]) { decided[0] = true; cleanupLater(wrapperStaging, deleteAfter); done.onDone(false, "已取消 TKCL 导入；源文件仍保留。"); } });
        dialog.show();
    }

    private interface TkclSelectionCallback { void onSelection(java.util.Set<String> selected); }

    private static void chooseTkclOptions(Activity a, TkclReader.PackageInfo pack, java.util.Set<String> selected,
                                          int groupIndex, TkclSelectionCallback callback) {
        if (groupIndex >= pack.optionGroups.size()) { callback.onSelection(selected); return; }
        if (a.isFinishing() || a.isDestroyed()) { callback.onSelection(null); return; }
        TkclReader.OptionGroup group = pack.optionGroups.get(groupIndex);
        if (group.options.isEmpty()) { chooseTkclOptions(a, pack, selected, groupIndex + 1, callback); return; }
        String[] labels = new String[group.options.size() + (group.isMulti() || group.isRequired() ? 0 : 1)];
        boolean[] checked = new boolean[group.options.size()];
        int checkedIndex = -1;
        for (int i = 0; i < group.options.size(); i++) {
            TkclReader.Option option = group.options.get(i);
            labels[i] = shortText(option.name, 160) + (option.description.isEmpty() ? "" : " — " + shortText(option.description, 120));
            checked[i] = containsIgnoreCase(selected, option.id);
            if (checked[i]) checkedIndex = i;
        }
        if (!group.isMulti() && !group.isRequired()) {
            labels[labels.length - 1] = "不选择此组";
            if (checkedIndex < 0) checkedIndex = labels.length - 1;
        }
        String title = "选项 " + (groupIndex + 1) + "/" + pack.optionGroups.size() + " · " + shortText(group.name, 120);
        String instruction = (group.isMulti() ? (group.isRequired() ? "至少选择一项。" : "可多选，也可以都不选。")
                : (group.isRequired() ? "请选择一项。" : "请选择一项，或选择不使用此组。"));
        if (!group.description.isEmpty()) instruction += "\n\n" + shortText(group.description, 700);
        final boolean[] decided = {false};
        final int[] single = {checkedIndex};
        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(a).setTitle(title).setMessage(instruction);
        if (group.isMulti()) {
            builder.setMultiChoiceItems(labels, checked, (d, which, isChecked) -> checked[which] = isChecked);
        } else {
            builder.setSingleChoiceItems(labels, checkedIndex, (d, which) -> single[0] = which);
        }
        android.app.AlertDialog dialog = builder
                .setPositiveButton(groupIndex + 1 == pack.optionGroups.size() ? "确认选择" : "下一组选项", null)
                .setNegativeButton("取消导入", (d, which) -> { decided[0] = true; callback.onSelection(null); })
                .create();
        dialog.setOnCancelListener(d -> { if (!decided[0]) { decided[0] = true; callback.onSelection(null); } });
        dialog.setOnShowListener(d -> dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int chosen = 0;
            if (group.isMulti()) {
                for (boolean value : checked) if (value) chosen++;
            } else if (single[0] >= 0 && single[0] < group.options.size()) {
                chosen = 1;
            }
            if (group.isRequired() && chosen == 0) {
                android.widget.Toast.makeText(a, "此组选项为必选，请至少选择一项。", android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            for (TkclReader.Option option : group.options) selected.remove(option.id);
            if (group.isMulti()) {
                for (int i = 0; i < checked.length; i++) if (checked[i]) selected.add(group.options.get(i).id);
            } else if (single[0] >= 0 && single[0] < group.options.size()) {
                selected.add(group.options.get(single[0]).id);
            }
            decided[0] = true;
            dialog.dismiss();
            chooseTkclOptions(a, pack, selected, groupIndex + 1, callback);
        }));
        dialog.show();
    }

    private static boolean containsIgnoreCase(java.util.Set<String> values, String value) {
        for (String item : values) if (item.equalsIgnoreCase(value)) return true;
        return false;
    }

    private static String shortText(String text, int limit) {
        if (text == null) return "";
        String clean = text.replace('\n', ' ').replace('\r', ' ').trim();
        return clean.length() <= limit ? clean : clean.substring(0, limit) + "…";
    }

    private static void extractAndInstallTkcl(Activity a, File tkcl, TkclReader.PackageInfo pack, java.util.Set<String> selected,
                                              File wrapperStaging, File deleteAfter, File modsRoot, String titleId,
                                              Map<String, String> gameBuilds, ModPort.GameFiles gameFiles,
                                              ProgressUi progress, Callback done) {
        new Thread(() -> {
            File staging = new File(a.getCacheDir(), "mod_stage_tkcl_" + System.nanoTime());
            try {
                if (!staging.mkdirs()) throw new IOException("无法创建 TKCL 暂存目录");
                TkclReader.extract(tkcl, pack, selected, staging, throttled(progress));
                doImport(a, staging, null, modsRoot, titleId, pack.name, gameBuilds, gameFiles,
                        true, false, progress, (ok, message) -> done.onDone(ok, message));
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("peanuts", "mods: extracting TKCL payload failed", e);
                ModImporter.deleteTree(staging);
                UI.post(() -> done.onDone(false, "TKCL 资源解包失败。请确认包未损坏、路径安全且存储空间充足；未安装任何内容。"));
            } finally {
                cleanupLater(wrapperStaging, deleteAfter);
            }
        }, "peanuts-tkcl-extract").start();
    }

    private static void cleanupLater(File wrapperStaging, File deleteAfter) {
        if (wrapperStaging == null && deleteAfter == null) return;
        new Thread(() -> {
            if (wrapperStaging != null) ModImporter.deleteTree(wrapperStaging);
            if (deleteAfter != null) deleteAfter.delete();
        }, "peanuts-tkcl-cleanup").start();
    }

    /** A rough disk-space pre-check; actual ZIP/TKCL expansion is independently capped while streaming. */
    private static String sizeProblem(File archive, File modsRoot) {
        long compressed = archive.length();
        long need = compressed > Long.MAX_VALUE / 3 ? Long.MAX_VALUE : compressed * 3;
        File probe = modsRoot;
        while (probe != null && !probe.exists()) probe = probe.getParentFile();
        long free = probe == null ? Long.MAX_VALUE : probe.getUsableSpace();
        if (free >= need) return null;
        return "设备可用空间可能不足以解压此归档。请释放存储空间，或改为导入较小的模组。";
    }

    /** Already off the UI thread (called from {@code importFolder}'s or {@code extractAndImport}'s own worker thread): the import itself, plus the
     *  staging cleanup and the result callback, so every import path reports consistent Chinese success and failure wording */
    private static void doImport(Activity a, File staging, ModPort kit, File modsRoot, String titleId, String displayName, Map<String, String> gameBuilds, ModPort.GameFiles gameFiles, boolean deleteStagingAfter, boolean enableAfterInstall, ProgressUi progress, Callback done) {
        ModPort port = kit;   // a zip's, got before it was extracted
        ModImporter.Result r = null;
        String replaced = null;
        try {
            File root = port == null ? ModImporter.root(staging, titleId) : null;
            dev.peanuts.build.ModKits.Mod kitMod = root == null ? null : dev.peanuts.build.ModKits.of(a, titleId, root);
            if (kitMod != null) port = dev.peanuts.ui.ModKitGet.port(a, kitMod, s -> UI.post(() -> progress.onProgress(0, 0, s)));
            else if (root != null) r = converted(a, titleId, root);
        } catch (dev.peanuts.ui.ModKitGet.NoKit e) { r = ModImporter.Result.fail(e.getMessage()); }
        if (r == null) r = ModImporter.importFrom(staging, modsRoot, titleId, displayName, gameBuilds,
                port == null ? null : java.util.Collections.singletonList(port), gameFiles, throttled(progress), enableAfterInstall);
        if (deleteStagingAfter) ModImporter.deleteTree(staging);
        String name = r.modName;
        // installed with a record (its kit's, or the one of a port's install it was picked as): the same mod added before (before mod kits, as it is, or once
        // more) gives way to this one, which takes its place (PortInstall.merge)
        PortInstall.Receipt rc = r.ok ? PortInstall.receipt(new File(ModStore.gameDir(modsRoot, titleId), r.modName)) : null;
        dev.peanuts.build.ModKits.Mod km = null;
        if (rc != null) for (dev.peanuts.build.ModKits.Mod k : dev.peanuts.build.ModKits.mods(a, titleId)) if (k.port.equals(rc.port)) km = k;
        if (km != null) {
            dev.peanuts.build.ModKits.Mod k = km;
            PortInstall.Merged merged = new PortInstall.Merged();
            try { PortInstall.merge(modsRoot, titleId, k.port, k.name, k::is, r.modName, merged); }
            catch (IOException | RuntimeException e) {
                // the new one is installed either way: say what was done before the stop (the old one gone, the new one's folder renamed)
                android.util.Log.w("peanuts", "mods: " + k.name + ": the one added before not replaced: " + e);
                File game = ModStore.gameDir(modsRoot, titleId), renamed = new File(game, ModStore.sanitizeName(k.name));
                if (merged.keep != null && !new File(game, merged.keep).isDirectory() && renamed.isDirectory()) merged.keep = renamed.getName();
            }
            if (merged.keep != null) name = merged.keep;
            if (!merged.gone.isEmpty()) replaced = merged.gone.get(merged.gone.size() - 1);
        }
        ModImporter.Result end = r;
        String installed = name, took = replaced;
        ModStore.Mod now = end.ok ? ModStore.read(new File(ModStore.gameDir(modsRoot, titleId), name)) : null;
        boolean off = now != null && !now.enabled;   // as the one it took the place of was
        String with = rc == null || rc.version.isEmpty() ? "" : "（模组套件版本 " + rc.version + "）";
        // installed on (ModImporter); a code mod's build is started by the section that asked for the install, which shows it
        if (end.ok) { File dir = new File(ModStore.gameDir(modsRoot, titleId), installed); UI.post(() -> done.installed(dir)); }
        UI.post(() -> done.onDone(end.ok, end.ok ? "已安装“" + installed + "”" + with + (off ? "。当前保持关闭状态，与替换前的模组状态一致。" : "。从下次启动游戏时生效。")
                + (took != null ? (took.equals(installed) ? "已替换之前安装的同名模组。" : "已替换之前安装的模组“" + took + "”。") : "")
                + (ModStore.KIND_CODE.equals(end.kind) ? "代码模组需要生成含模组构建包，已自动开始；可在模组页面查看进度。" : "") : end.error));
    }

    /**
     * A folder that is a port's install as an app before mod kits left it (a mod's own folder: mod.json beside its romfs, named as a mod kit's mod, no record, no
     * code), picked in place of the mod's download: no kit can convert it, and added it would be one more copy that never updates. Its refusal; null when the
     * folder is not such a one
     */
    private static ModImporter.Result converted(Activity a, String titleId, File root) {
        ModStore.Mod m = new File(root, "mod.json").isFile() && PortInstall.receipt(root) == null ? ModStore.read(root) : null;
        if (m == null || m.hasCode()) return null;
        for (dev.peanuts.build.ModKits.Mod k : dev.peanuts.build.ModKits.mods(a, titleId))
            if (PortInstall.named(m.name, k.name)) return ModImporter.Result.fail("此文件夹是旧版应用转换后的“" + k.name + "”模组副本，并非原始下载文件，因此无法通过模组套件更新。请从模组发布页重新获取原始 ZIP 或其解压文件夹。未安装任何内容。");
        return null;
    }

    /** The names of a zip's entries, from its directory alone; none when it cannot be read that way (the mod is then known once it is extracted) */
    private static java.util.Collection<String> names(File zip) {
        java.util.List<String> out = new java.util.ArrayList<>();
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(zip)) { for (java.util.Enumeration<? extends java.util.zip.ZipEntry> e = z.entries(); e.hasMoreElements(); ) out.add(e.nextElement().getName()); }
        catch (IOException | RuntimeException e) { out.clear(); }
        return out;
    }

    public interface ProgressUi { void onProgress(long bytesDone, long total, String currentFile); }

    /**
     * progress on the main thread, at most five times a second. The importer reports every 64 KiB of a zip and every file of a copy: 26,000 messages for a
     * 1.7 GB mod, each of which made the section read the mods' folders and build its rows again on the main thread. Called from the one worker thread of an import
     */
    private static ModImporter.Progress throttled(ProgressUi progress) {
        long[] last = {0};
        return (bytesDone, total, name) -> {
            long now = android.os.SystemClock.uptimeMillis();
            if (now - last[0] < 200) return;
            last[0] = now;
            UI.post(() -> progress.onProgress(bytesDone, total, name));
        };
    }

    /**
     * Takes away what an import that did not end left in the app's cache: a copied zip (mod_import_*.zip) and an extracted one (mod_stage_*), GBs each for a
     * large mod, which nothing else removes when the process ended in the middle. Lists on the caller's thread and deletes on its own; only to be called while
     * no import runs (dev.peanuts.settings.ModsSection: once per process, before its first import can start)
     */
    public static void sweepStaging(android.content.Context c) {
        long dayAgo = System.currentTimeMillis() - 24 * 3600_000L;
        // a shared zip's copy may be in use by Add mod's question on another page: it goes when a day old
        File[] left = c.getCacheDir().listFiles((d, n) -> n.startsWith("mod_stage_") || n.startsWith("mod_import_") || n.startsWith("mod_share_") && new File(d, n).lastModified() < dayAgo);
        if (left == null || left.length == 0) return;
        new Thread(() -> { for (File f : left) ModImporter.deleteTree(f); }, "peanuts-mod-sweep").start();
    }

    // ---- the one path-resolution call every picker in this app makes (dev.nxnative.android.PathUtil, package-private upstream), reached the same
    // way dev.peanuts.ui.Upstream does, so this package needs no cross-package access to dev.peanuts.ui.Upstream for just these two calls ----

    private static String treeToPath(Uri u) { return path("treeToPath", u); }
    private static String documentToPath(Uri u) { return path("documentToPath", u); }

    private static String path(String method, Uri u) {
        try {
            Method m = Class.forName("dev.nxnative.android.PathUtil").getDeclaredMethod(method, Uri.class);
            m.setAccessible(true);
            return (String) m.invoke(null, u);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    // ---- tiny dialog bits (PUi lives in dev.peanuts.ui and this package deliberately does not depend on it) ----

    private static android.widget.LinearLayout row(Activity a, String emoji, String label, android.view.View.OnClickListener l) {
        android.widget.LinearLayout r = new android.widget.LinearLayout(a);
        r.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        r.setPadding(0, 24, 0, 8);
        r.setClickable(true);
        r.setOnClickListener(l);
        android.widget.TextView t = new android.widget.TextView(a);
        t.setText(emoji + "  " + label);
        t.setTextSize(16);
        r.addView(t);
        return r;
    }

    private static android.app.AlertDialog sheet(Activity a, String title, android.view.View content) {
        return new dev.peanuts.ui.Sheet(a).setTitle(title).setView(content).setNegativeButton("Cancel", null).create();
    }
}
