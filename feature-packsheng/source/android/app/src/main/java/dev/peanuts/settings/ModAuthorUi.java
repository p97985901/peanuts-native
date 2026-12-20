package dev.peanuts.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import dev.peanuts.mods.ModAuthor;
import dev.peanuts.mods.ModStore;
import dev.peanuts.ui.PUi;

/** Small author-facing editor/export actions for a mod installed in the current game. */
public final class ModAuthorUi {
    private ModAuthorUi() {}

    public static void open(Activity a, String titleId, File gameHome, List<ModStore.Mod> mods) {
        if (mods == null || mods.isEmpty()) {
            Toast.makeText(a, "请先安装一个模组项目。", Toast.LENGTH_LONG).show();
            return;
        }
        List<ModStore.Mod> snapshot = new ArrayList<>(mods);
        String[] names = new String[snapshot.size()];
        for (int i = 0; i < names.length; i++) names[i] = snapshot.get(i).name + " · " + snapshot.get(i).kind;
        new AlertDialog.Builder(a).setTitle("模组作者工具 · " + titleId.toUpperCase())
                .setItems(names, (d, which) -> {
                    if (which >= 0 && which < snapshot.size()) actions(a, titleId, gameHome, snapshot.get(which));
                }).setNegativeButton("关闭", null).show();
    }

    private static void actions(Activity a, String titleId, File home, ModStore.Mod mod) {
        String[] choices = {"编辑项目名称／版本", "导出可移植 ZIP 项目"};
        new AlertDialog.Builder(a).setTitle(mod.name).setItems(choices, (d, which) -> {
            if (which == 0) edit(a, mod);
            else if (which == 1) export(a, titleId, home, mod);
        }).setNegativeButton("返回", null).show();
    }

    private static void edit(Activity a, ModStore.Mod mod) {
        LinearLayout fields = new LinearLayout(a);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(a, 20), dp(a, 8), dp(a, 20), dp(a, 8));
        EditText name = new EditText(a); name.setSingleLine(true); name.setHint("项目名称"); name.setText(mod.name);
        EditText version = new EditText(a); version.setSingleLine(true); version.setHint("版本（可留空）"); version.setText(mod.version == null ? "" : mod.version);
        fields.addView(name); fields.addView(version);
        new AlertDialog.Builder(a).setTitle("编辑项目元数据").setMessage("只更新 mod.json 的名称和版本；模组文件夹、启用状态、优先级及配置不会移动。")
                .setView(fields).setPositiveButton("保存", (d, w) -> {
                    String newName = name.getText().toString(), newVersion = version.getText().toString();
                    new Thread(() -> {
                        String error = null;
                        try { ModAuthor.updateMetadata(mod, newName, newVersion); }
                        catch (IOException | RuntimeException e) { error = e.getMessage() == null ? e.toString() : e.getMessage(); }
                        String result = error;
                        new Handler(Looper.getMainLooper()).post(() -> {
                            if (result != null) Toast.makeText(a, "保存项目失败：" + result, Toast.LENGTH_LONG).show();
                            else { Toast.makeText(a, "项目元数据已保存", Toast.LENGTH_SHORT).show(); ModsSection.refreshVisible(); }
                        });
                    }, "peanuts-mod-author-edit").start();
                }).setNegativeButton("取消", null).show();
    }

    private static void export(Activity a, String titleId, File home, ModStore.Mod mod) {
        File out = new File(home, "mod-project-exports");
        ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        TextView line = text(a, "正在扫描项目文件…\n输出目录：" + out.getAbsolutePath());
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(a, 20), dp(a, 10), dp(a, 20), dp(a, 10));
        box.addView(line);
        box.addView(bar, new LinearLayout.LayoutParams(-1, dp(a, 8)));
        AlertDialog progress = new AlertDialog.Builder(a).setTitle("打包模组项目")
                .setView(box).setNegativeButton("后台继续", null).create();
        progress.setCancelable(false);
        progress.show();
        Handler main = new Handler(Looper.getMainLooper());
        long[] last = {0};
        new Thread(() -> {
            File archive = null; String error = null;
            try {
                archive = ModAuthor.exportProject(mod, out, titleId, (done, total, bytes, totalBytes) -> {
                    long now = System.currentTimeMillis();
                    if (now - last[0] < 200 && done < total) return;
                    last[0] = now;
                    main.post(() -> {
                        if (progress.isShowing()) {
                            bar.setIndeterminate(false); bar.setMax((int) Math.min(Integer.MAX_VALUE, total)); bar.setProgress((int) Math.min(done, Integer.MAX_VALUE));
                            line.setText("正在打包：" + done + " / " + total + " 个文件\n" + bytes + " / " + totalBytes + " 字节\n输出目录：" + out.getAbsolutePath());
                        }
                    });
                });
            } catch (IOException | RuntimeException e) { error = e.getMessage() == null ? e.toString() : e.getMessage(); }
            File resultFile = archive; String resultError = error;
            main.post(() -> {
                if (progress.isShowing()) progress.dismiss();
                if (a.isFinishing() || a.isDestroyed()) return;
                if (resultError != null) {
                    new AlertDialog.Builder(a).setTitle("项目打包失败").setMessage(resultError).setPositiveButton("确定", null).show();
                } else {
                    new AlertDialog.Builder(a).setTitle("项目 ZIP 已导出")
                            .setMessage(resultFile.getAbsolutePath() + "\n\n" + resultFile.length() + " 字节。ZIP 包含识别到的 RomFS、ExeFS、补丁、金手指、DLC 和 SD 卡目录，以及 mod-project.json；不包含个人方案状态。")
                            .setPositiveButton("确定", null).show();
                }
            });
        }, "peanuts-mod-author-export").start();
    }

    private static TextView text(Activity a, String s) {
        TextView t = new TextView(a); t.setText(s); t.setTextSize(14); t.setGravity(Gravity.CENTER_VERTICAL); return t;
    }
    private static int dp(Activity a, float n) { return PUi.dp(a, n); }
}
