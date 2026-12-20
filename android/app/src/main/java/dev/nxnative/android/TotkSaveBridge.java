package dev.nxnative.android;

import android.app.Activity;
import android.widget.LinearLayout;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * Peanuts-owned bridge in dev.nxnative.android so TOTK save editor UI (dev.peanuts.saveedit.totk)
 * obeys Peanuts's multi-user save paths (UserSaves), running-game exclusion (SaveUi.ready),
 * POSIX locking (SaveStore.lock), and automatic pre-edit backup (SaveStore.backup).
 */
public final class TotkSaveBridge {
    private TotkSaveBridge() {}

    public static final String TOTK_TITLE_ID = "0100F2C0115B6000";

    private static WeakReference<Runnable> activeRefresh;
    private static String activeTitleId;

    public interface SaveCallback {
        void onDone(String backupPath, String error);
    }

    public static boolean isTotk(String titleId) {
        return TOTK_TITLE_ID.equalsIgnoreCase(titleId);
    }

    public static void attach(MainActivity a, LinearLayout content, Game g) {
        if (g == null || !isTotk(g.titleId)) return;
        activeTitleId = g.titleId;
        Runnable refresh = dev.peanuts.saveedit.totk.TotkSaveEditorUi.attach(a, content, g);
        activeRefresh = new WeakReference<>(refresh);
        UserSaves.onTabChanged(g, refresh);
    }

    /** Called by SaveUi after backup/restore/import/delete/copy completes so single-user mode also refreshes. */
    static void notifySaveChanged(String titleId) {
        if (!isTotk(titleId) || !titleId.equalsIgnoreCase(activeTitleId)) return;
        WeakReference<Runnable> ref = activeRefresh;
        Runnable r = ref == null ? null : ref.get();
        if (r != null) r.run();
    }

    public static File activeSaveDir(Activity a, Object gameObj) {
        if (!(gameObj instanceof Game)) return null;
        return UserSaves.save(a, (Game) gameObj);
    }

    public static String activeUserDesc(Activity a, Object gameObj) {
        if (!(gameObj instanceof Game)) return null;
        Game g = (Game) gameObj;
        if (!UserSaves.several(a, g)) return null;
        return UserSaves.saveOf(a, g, "存档");
    }

    public static boolean isRemovedUser(Activity a, Object gameObj) {
        return gameObj instanceof Game && UserSaves.removed(a, (Game) gameObj);
    }

    public static void saveProgress(Activity a, Object gameObj, File slotDir, byte[] newBytes, SaveCallback cb) {
        if (!(a instanceof MainActivity) || !(gameObj instanceof Game)) {
            if (cb != null) cb.onDone(null, "无效的页面上下文");
            return;
        }
        MainActivity ma = (MainActivity) a;
        Game g = (Game) gameObj;
        if (!SaveUi.ready(ma, g, "edit")) return;
        File saveDir = UserSaves.save(ma, g);
        if (saveDir == null || !saveDir.isDirectory() || slotDir == null || !slotDir.isDirectory()) {
            ma.error(UserSaves.noSave(ma, g) + "，请先进入游戏创建存档。");
            return;
        }

        String stamp = SaveUi.stamp();
        File backupRoot = SaveUi.target(ma, g);
        SaveUi.run(ma, g, "正在自动备份并保存存档修改…", () -> UserSaves.locked(ma, g, saveDir, () -> {
            // 1. Always take a full verified backup of the current save before mutating progress.sav
            SaveStore.Backup bk = SaveStore.backup(saveDir, backupRoot, stamp + SaveStore.BEFORE_EDIT);
            // 2. Acquire exclusive save lock and atomically replace progress.sav
            try (SaveStore.Lock lock = SaveStore.lock(saveDir)) {
                File dst = new File(slotDir, "progress.sav");
                File tmp = new File(slotDir, "progress.sav.tmp");
                try (FileOutputStream out = new FileOutputStream(tmp)) {
                    out.write(newBytes);
                    out.getFD().sync();
                }
                if (tmp.length() != newBytes.length) {
                    tmp.delete();
                    throw new IOException("写入临时存档长度校验失败");
                }
                if (!tmp.renameTo(dst)) {
                    Files.move(tmp.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
            }
            return bk;
        }), (res, err) -> {
            if (err != null) {
                Ui.explain(ma, "保存存档修改失败", "原存档未受破坏；如已创建备份，可在下方“还原存档”查看。", err + "\n槽位：" + slotDir)
                        .setPositiveButton("确定", null).show();
                if (cb != null) cb.onDone(null, err);
                return;
            }
            SaveStore.Backup bk = (SaveStore.Backup) res;
            if (cb != null) cb.onDone(bk != null ? bk.dir.getPath() : "", null);
        });
    }
}
