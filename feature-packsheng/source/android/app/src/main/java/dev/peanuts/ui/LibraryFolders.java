package dev.peanuts.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import dev.nxnative.android.R;
import dev.peanuts.folders.FolderKind;
import dev.peanuts.folders.FolderKinds;
import dev.peanuts.folders.FolderList;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 设置 › 游戏库 › 文件夹管理（LibraryFolders）。
 */
final class LibraryFolders {
    private LibraryFolders() {}

    private static final class Added {
        final FolderKind kind; final String path;
        Added(FolderKind kind, String path) { this.kind = kind; this.path = path; }
    }

    private static final List<Added> added = new ArrayList<>();
    private static boolean sheetOpen;
    private static FolderKind lastKind;
    private static String replacing;
    private static Activity rowsOf;
    private static View addRow;
    private static final List<View> folderRows = new ArrayList<>();

    static void rows(Activity a, LinearLayout card) {
        rowsOf = a;
        folderRows.clear();
        for (View r : folderRows(a)) { card.addView(r); folderRows.add(r); }
        addRow = new PUi.Setting(a, "", "添加文件夹", Haptics.on(Haptics.Word.TICK, v -> addSheet(a))).value(addLine(a)).view;
        card.addView(addRow);
        for (FolderKind k : FolderKinds.ALL) k.hooks.rows(a, () -> refresh(a));
    }

    static void resumed(Activity a) { for (FolderKind k : FolderKinds.ALL) k.hooks.resumed(a); }

    private static List<View> folderRows(Activity a) {
        List<View> out = new ArrayList<>();
        for (FolderKind k : FolderKinds.ALL) {
            List<String> dirs = k.list(a);
            for (int i = 0; i < dirs.size(); i++) {
                String p = dirs.get(i);
                CharSequence state = k.hooks.state(a, p);
                CharSequence line = k.firstIsDefault && i == 0 ? PUi.joined("默认", p) : p;
                out.add(new PUi.Setting(a, "", k.title, Haptics.on(Haptics.Word.TICK, v -> folderSheet(a, k, p))).value(state == null ? line : PUi.joined(line, state)).view);
            }
        }
        return out;
    }

    private static CharSequence addLine(Activity a) {
        List<String> kinds = new ArrayList<>();
        boolean any = false;
        for (FolderKind k : FolderKinds.ALL) {
            if (!k.list(a).isEmpty()) any = true;
            if (!k.full(a)) kinds.add(k.label);
        }
        String what = or(kinds);
        return any ? what + "，支持添加任意数量。" : "添加包含" + what + "的文件夹";
    }

    static String or(List<String> l) {
        if (l.isEmpty()) return "";
        if (l.size() == 1) return l.get(0);
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < l.size(); i++) {
            if (i > 0) s.append(i == l.size() - 1 ? "或" : "、");
            s.append(l.get(i));
        }
        return s.toString();
    }

    static void refresh(Activity a) {
        if (rowsOf != a || addRow == null) return;
        ((TextView) ((LinearLayout) ((LinearLayout) addRow).getChildAt(1)).getChildAt(1)).setText(addLine(a));
        ViewGroup parent = (ViewGroup) addRow.getParent();
        boolean focused = false;
        for (View r : folderRows) {
            focused |= r.hasFocus();
            SettingsPage.drop(r);
            if (r.getParent() instanceof ViewGroup) ((ViewGroup) r.getParent()).removeView(r);
        }
        folderRows.clear();
        if (parent == null) return;
        int at = parent.indexOfChild(addRow);
        for (View r : folderRows(a)) {
            parent.addView(r, at++);
            folderRows.add(r);
            SettingsPage.adopt(r, titleOf(r));
        }
        if (focused) addRow.requestFocus();
    }

    private static String titleOf(View row) {
        return String.valueOf(((TextView) ((LinearLayout) ((LinearLayout) row).getChildAt(1)).getChildAt(0)).getText());
    }

    static void addSheet(Activity a) {
        if (!sheetOpen) added.clear();
        sheetOpen = false;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        AlertDialog[] d = new AlertDialog[1];
        List<FolderKind> open = new ArrayList<>();
        for (FolderKind k : FolderKinds.ALL) if (!k.full(a)) open.add(k);
        View focus = null;
        if (added.isEmpty()) {
            PUi.add(box, PUi.body(a, "这个文件夹里存放着什么？"), 0);
            LinearLayout card = PUi.add(box, PUi.listCard(a), 10);
            for (FolderKind k : open) {
                PUi.Setting s = new PUi.Setting(a, "", k.label, Haptics.on(Haptics.Word.TICK, v -> { d[0].dismiss(); pick(a, k, true); })).value(k.line).chevron(a);
                Icons.tile((TextView) s.view.getChildAt(0), k.icon);
                card.addView(s.view);
                if (focus == null || k == lastKind) focus = s.view;
            }
        } else {
            PUi.add(box, PUi.section(a, "已添加"), 0);
            LinearLayout card = PUi.add(box, PUi.listCard(a), 6);
            for (Added x : added) {
                PUi.Setting s = new PUi.Setting(a, "", x.path, null).value(x.kind.label);
                Icons.tile((TextView) s.view.getChildAt(0), x.kind.icon);
                ((TextView) ((LinearLayout) s.view.getChildAt(1)).getChildAt(0)).setSingleLine(false);
                s.view.setClickable(false);
                s.view.setFocusable(false);
                ImageView ok = new ImageView(a);
                ok.setImageDrawable(Icons.get(a, "check", Icons.Ink.NORMAL));
                ok.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                s.view.addView(ok, new LinearLayout.LayoutParams(PUi.dp(a, 22), PUi.dp(a, 22)));
                card.addView(s.view);
            }
            if (!open.isEmpty()) {
                PUi.add(box, PUi.section(a, "继续添加其他"), 14);
                boolean narrow = a.getResources().getConfiguration().screenWidthDp < 480;
                LinearLayout row = new LinearLayout(a);
                row.setOrientation(narrow ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
                for (FolderKind k : open) {
                    View b = PUi.button(a, k.label, PUi.Kind.TONAL, Haptics.on(Haptics.Word.TICK, v -> { d[0].dismiss(); pick(a, k, true); }));
                    LinearLayout.LayoutParams lp = narrow ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) : PUi.wrap();
                    if (row.getChildCount() > 0) { if (narrow) lp.topMargin = PUi.dp(a, 8); else lp.leftMargin = PUi.dp(a, 8); }
                    row.addView(b, lp);
                    if (focus == null || k == lastKind) focus = b;
                }
                PUi.add(box, row, 8);
            }
        }
        if (!Environment.isExternalStorageManager()) {
            LinearLayout card = PUi.add(box, PUi.listCard(a), 12);
            PUi.Setting s = new PUi.Setting(a, "", "授予文件访问权限", Haptics.on(Haptics.Word.TICK, v -> { d[0].dismiss(); LibrarySettings.openAccessSettings(a); }))
                    .value("应用需要“所有文件访问权限”才能读取这些文件夹中的游戏").chevron(a);
            Icons.tile((TextView) s.view.getChildAt(0), "lock");
            card.addView(s.view);
        }
        AlertDialog.Builder b = PUi.sheet(a, "添加文件夹", box);
        if (added.isEmpty()) b.setNegativeButton("取消", null); else b.setPositiveButton("完成", null);
        d[0] = b.show();
        View f = focus;
        if (f != null && !box.isInTouchMode()) box.post(f::requestFocus);
    }

    static void pick(Activity a, FolderKind k, boolean sheet) {
        sheetOpen = sheet;
        lastKind = k;
        Toast.makeText(a, k.pick, Toast.LENGTH_LONG).show();
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.putExtra(DocumentsContract.EXTRA_INITIAL_URI, Uri.parse("content://com.android.externalstorage.documents/document/primary%3A"));
        a.startActivityForResult(i, k.request);
    }

    static void picked(Activity a, FolderKind k, String path, boolean cancelled) {
        boolean sheet = sheetOpen;
        sheetOpen = false;
        if (cancelled) { if (sheet) reopen(a); return; }
        if (path == null) {
            LibrarySettings.error(a, "该文件夹不在本机存储中（可能是云端目录）。请选择手机内置存储或 SD 卡中的文件夹。");
            sheetOpen = sheet;
            return;
        }
        List<String> now = k.list(a), next = new ArrayList<>();
        String old = replacing;
        replacing = null;
        if (old != null) now = FolderList.remove(now, old);
        FolderList.Added r = FolderList.add(now, path, k.max, next);
        if (r == FolderList.Added.ALREADY) {
            Haptics.play(a.getWindow().getDecorView(), Haptics.Word.REJECT);
            Toast.makeText(a, FolderList.clean(path) + " 已在列表中", Toast.LENGTH_LONG).show();
            if (sheet) reopen(a);
            return;
        }
        if (r != FolderList.Added.ADDED) { if (sheet) reopen(a); return; }
        k.save(a, next);
        if (sheet) added.add(new Added(k, FolderList.clean(path)));
        k.hooks.added(a, FolderList.clean(path), () -> {
            changed(a);
            if (sheet) reopen(a);
            else if (!Environment.isExternalStorageManager()) LibrarySettings.askAccess(a, k.hooks.accessNeed(FolderList.clean(path)).toString());
        });
    }

    private static void reopen(Activity a) {
        sheetOpen = true;
        if (!a.isFinishing() && !a.isDestroyed()) addSheet(a);
    }

    private static void changed(Activity a) {
        refresh(a);
        LibrarySettings.refreshRows();
        Library.changed(a);
        Library.rescan(a);
    }

    static void folderSheet(Activity a, FolderKind k, String path) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout card = PUi.add(box, PUi.card(a), 0);
        card.setPadding(PUi.dp(a, 14), PUi.dp(a, 12), PUi.dp(a, 14), PUi.dp(a, 12));
        TextView p = PUi.text(a, path, 16, R.color.bn_text, 600);
        p.setTextIsSelectable(true);
        card.addView(p);
        CharSequence line = k.hooks.sheetLine(a, path);
        if (line == null) {
            String held = holds(k, path);
            line = held == null ? k.about : held + "。" + k.about;
        }
        PUi.add(card, PUi.small(a, line), 4);
        if (!new File(path).isDirectory() && Environment.isExternalStorageManager())
            PUi.add(box, PUi.small(a, "当前找不到此文件夹（例如 SD 卡未插入）。目录恢复可用后，其中的游戏会自动回来。"), 12);
        CharSequence note = k.hooks.removeNote();
        if (note != null) PUi.add(box, PUi.small(a, note), 12);
        List<String> dirs = k.list(a);
        AlertDialog.Builder b = PUi.sheet(a, k.title, box).setPositiveButton("关闭", null)
                .setNeutralButton(k.hooks.removeLabel(), (x, w) -> k.hooks.removing(a, path, () -> {
                    k.save(a, FolderList.remove(k.list(a), path));
                    Haptics.play(a.getWindow().getDecorView(), Haptics.Word.CLICK);
                    changed(a);
                }));
        if (k.firstIsDefault && dirs.size() > 1 && !FolderList.same(dirs.get(0), path))
            b.setNegativeButton("设为默认", (x, w) -> { k.save(a, FolderList.first(k.list(a), path)); changed(a); });
        else if (k.max == 1)
            b.setNegativeButton("重新选择", (x, w) -> { replacing = path; pick(a, k, false); });
        b.show();
    }

    private static String holds(FolderKind k, String path) {
        List<LibraryScanner.Title> titles = Library.titlesNow();
        if (titles == null || titles.isEmpty() || !Library.scannedOnce()) return null;
        List<String> one = java.util.Collections.singletonList(path);
        int games = 0, updates = 0, dlc = 0;
        for (LibraryScanner.Title t : titles) {
            boolean game = t.base != null && FolderList.holding(one, t.base.file.getPath()) != null;
            for (LibraryScanner.Source s : t.originals) game |= FolderList.holding(one, s.file.getPath()) != null;
            if (game) games++;
            for (LibraryScanner.Source s : t.updates) if (FolderList.holding(one, s.file.getPath()) != null) updates++;
            for (LibraryScanner.Source s : t.dlcs) if (FolderList.holding(one, s.file.getPath()) != null) dlc++;
        }
        if (k == FolderKinds.BUILDS) return games == 0 ? null : "包含 " + games + " 款游戏的构建";
        if (k == FolderKinds.ADDONS) {
            if (updates == 0 && dlc == 0) return games == 0 ? null : games + " 款游戏";
            return updates == 0 ? dlc + " 个 DLC" : dlc == 0 ? updates + " 个更新" : updates + " 个更新和 " + dlc + " 个 DLC";
        }
        return games == 0 ? null : games + " 款游戏";
    }
}
