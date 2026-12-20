package dev.peanuts.ui;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;

import dev.nxnative.android.R;

import java.io.File;

/**
 * Android's Clear storage for this app (the manifest's manageSpaceActivity: Settings › Apps › Peanuts Native › Storage shows Manage space in its place).
 * Clearing the app's data takes the saves, their backups and the builds in the app's storage with it (AppStorage.root), which players did after an update
 * to get past a setup that did not go on, and lost their saves. This page says what goes, with the sizes, before anything is deleted; Delete all is
 * Android's own clear (ActivityManager.clearApplicationUserData), Cancel the default.
 */
public final class ClearDataPage extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        File ext = getExternalFilesDir(null), root = ext != null ? ext : getFilesDir();   // AppStorage.root
        AlertDialog counting = counting();
        new Thread(() -> {
            long saves = size(new File(root, "saves")) + size(new File(getFilesDir(), "save"));   // the first versions' private saves (GameActivity.saveDir)
            long backups = size(new File(root, "save-backups"));
            long builds = size(new File(root, "packs"));
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;   // Cancel or Back while it counted, or a page made anew that counts again
                counting.dismiss();
                ask(saves, backups, builds);
            });
        }, "peanuts-clear-size").start();
    }

    /** Many saves or builds take seconds to count: the page says so, with Cancel, rather than staying empty */
    private AlertDialog counting() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        PUi.add(box, PUi.body(this, "正在统计应用所占数据。"), 0);
        ProgressBar bar = Strip.card(this);
        bar.setIndeterminate(true);
        PUi.add(box, bar, 14);
        AlertDialog d = PUi.sheet(this, "删除应用数据？", box).setNegativeButton("取消", (x, w) -> finish()).create();
        d.setOnCancelListener(x -> finish());
        d.show();
        return d;
    }

    /** 清空前列出将会移除的明细；点击“全部删除”后清空，否则原样保留 */
    private void ask(long saves, long backups, long builds) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        PUi.add(box, PUi.body(this, "此操作将永久删除仅存放在应用私有目录中的内容，且无法恢复。"), 0);
        PUi.add(box, PUi.body(this, "游戏存档：" + size(saves) + "。"), 10);
        PUi.add(box, PUi.body(this, "存档备份：" + size(backups) + "。"), 4);
        PUi.add(box, PUi.body(this, "内部存储中的游戏构建包：" + size(builds) + "，之后每款游戏需重新构建。"), 4);
        PUi.add(box, PUi.body(this, "你的密钥、固件、GPU 驱动与设置。"), 4);
        PUi.add(box, PUi.small(this, "你的原始游戏文件和已添加到库中的自选文件夹仍会完好保留。若在更新应用后卡在引导流程，请安装下一个修复版本，切勿清空数据。"), 12);
        AlertDialog d = PUi.sheet(this, "删除应用数据？", box)
                .setPositiveButton("全部删除", (x, w) -> clear())
                .setNegativeButton("取消", null).create();
        d.setOnDismissListener(x -> { if (!isChangingConfigurations()) finish(); });
        d.setOnShowListener(x -> {
            Button yes = d.getButton(AlertDialog.BUTTON_POSITIVE);
            if (yes != null) yes.setTextColor(PUi.col(this, R.color.bn_danger));
            Button no = d.getButton(AlertDialog.BUTTON_NEGATIVE);
            if (no != null) no.requestFocus();
        });
        d.show();
    }

    private void clear() {
        ActivityManager am = getSystemService(ActivityManager.class);
        if (am == null || !am.clearApplicationUserData()) finish();
    }

    static String size(long bytes) {
        return bytes <= 0 ? "无" : dev.peanuts.build.Reimport.size(bytes);
    }

    /** A folder's bytes, every file in it */
    static long size(File f) {
        if (f.isFile()) return f.length();
        File[] kids = f.listFiles();
        long n = 0;
        if (kids != null) for (File k : kids) n += size(k);
        return n;
    }
}
