package dev.peanuts.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.view.Gravity;
import android.view.View;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import dev.peanuts.mods.ModRuntime;
import dev.peanuts.mods.TotkOptimizer;
import dev.peanuts.ui.PUi;

/** UI for the intentionally limited TotK/UltraCam options writer. */
public final class TotkOptimizerUi {
    private TotkOptimizerUi() {}

    public static void open(Activity a, File gameHome, String titleId) {
        if (!TotkOptimizer.TITLE_ID.equalsIgnoreCase(titleId)) {
            Toast.makeText(a, "此优化器仅适用于《王国之泪》。", Toast.LENGTH_LONG).show();
            return;
        }
        if (gameHome == null) {
            Toast.makeText(a, "请先构建游戏并确认游戏目录可用。", Toast.LENGTH_LONG).show();
            return;
        }
        new Screen(a, gameHome, titleId).show();
    }

    private static final class Screen {
        private final Activity a;
        private final File modsRoot, sdcard;
        private final String titleId;
        private final Handler main = new Handler(Looper.getMainLooper());
        private final Map<String, String> values = new LinkedHashMap<>();
        private TextView status;
        private AlertDialog dialog;

        Screen(Activity a, File home, String titleId) {
            this.a = a; this.titleId = titleId;
            modsRoot = ModRuntime.modsRoot(home);
            sdcard = new File(home, "sdcard");
            values.putAll(TotkOptimizer.profileValues(modsRoot, titleId));
        }

        void show() {
            LinearLayout content = new LinearLayout(a);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPadding(dp(14), dp(8), dp(14), dp(8));
            TextView intro = text("仅限《王国之泪》 Title ID 0100F2C0115B6000。此工具只写入 UltraCam 的 Main.ini 白名单设置，不修改游戏本体、RomFS 或 ExeFS。\n\n需要已安装兼容的 UltraCam 配置/模组才能生效。选项保存在当前模组方案；点击应用后写入游戏 SD 卡目录，并保留一次精确回退。未移植的作弊、其他 INI 文件和未知配置不会被写入。", true);
            content.addView(intro);
            status = text("当前方案中的值已载入；修改后点底部“应用并保存”。", false);
            content.addView(status);
            for (TotkOptimizer.Option option : TotkOptimizer.options()) addOption(content, option);
            ScrollView scroll = new ScrollView(a);
            scroll.addView(content);
            boolean rollback = TotkOptimizer.canRollback(sdcard);
            dialog = new AlertDialog.Builder(a).setTitle("TotK · UltraCam 优化器")
                    .setView(scroll).setPositiveButton("应用并保存到当前方案", null)
                    .setNeutralButton(rollback ? "回退上次修改" : "无回退点", null)
                    .setNegativeButton("关闭", null).create();
            dialog.setOnShowListener(d -> {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> apply());
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(rollback);
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> confirmRollback());
            });
            dialog.show();
        }

        private void addOption(LinearLayout content, TotkOptimizer.Option option) {
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, dp(10), 0, dp(8));
            TextView label = text(option.label, true);
            row.addView(label);
            TextView description = text(option.description, false);
            row.addView(description);
            String current = TotkOptimizer.safeValue(option, values.get(option.id));
            if (option.isBoolean()) {
                LinearLayout control = new LinearLayout(a);
                control.setGravity(Gravity.CENTER_VERTICAL);
                TextView value = text(Boolean.parseBoolean(current) ? "开启" : "关闭", false);
                control.addView(value, new LinearLayout.LayoutParams(0, -2, 1));
                Switch sw = new Switch(a);
                sw.setChecked(Boolean.parseBoolean(current));
                sw.setOnCheckedChangeListener((button, checked) -> {
                    values.put(option.id, Boolean.toString(checked));
                    value.setText(checked ? "开启" : "关闭");
                });
                control.addView(sw);
                row.addView(control);
            } else if (option.isChoice()) {
                TextView chosen = text(choiceLabel(option, current), false);
                row.addView(chosen);
                View select = new View(a);
                select.setMinimumHeight(dp(8));
                row.addView(select);
                row.setFocusable(true);
                row.setOnClickListener(v -> choose(option, chosen));
            } else {
                TextView number = text(displayNumber(current), false);
                row.addView(number);
                SeekBar seek = new SeekBar(a);
                int steps = (int) Math.round((option.max - option.min) / option.step);
                seek.setMax(Math.max(1, steps));
                double parsed;
                try { parsed = Double.parseDouble(current); } catch (NumberFormatException e) { parsed = option.min; }
                int initial = (int) Math.round((parsed - option.min) / option.step);
                seek.setProgress(Math.max(0, Math.min(seek.getMax(), initial)));
                seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                    @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                        double n = option.min + progress * option.step;
                        String formatted = formatNumber(n);
                        values.put(option.id, formatted);
                        number.setText(formatted);
                    }
                    @Override public void onStartTrackingTouch(SeekBar bar) {}
                    @Override public void onStopTrackingTouch(SeekBar bar) {}
                });
                row.addView(seek);
            }
            content.addView(row);
            View divider = new View(a);
            divider.setBackgroundColor(0x22333333);
            content.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
        }

        private void choose(TotkOptimizer.Option option, TextView chosen) {
            String[] labels = new String[option.choices.size()];
            int selected = 0;
            for (int i = 0; i < labels.length; i++) {
                labels[i] = choiceLabel(option, option.choices.get(i));
                if (option.choices.get(i).equals(values.get(option.id))) selected = i;
            }
            new AlertDialog.Builder(a).setTitle(option.label).setSingleChoiceItems(labels, selected, (d, which) -> {
                if (which >= 0 && which < option.choices.size()) {
                    String value = option.choices.get(which);
                    values.put(option.id, value);
                    chosen.setText(choiceLabel(option, value));
                }
                d.dismiss();
            }).setNegativeButton("取消", null).show();
        }

        private void apply() {
            status.setText("正在保存方案选项并安全写入 Main.ini…");
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            new Thread(() -> {
                String error = null;
                try { TotkOptimizer.apply(modsRoot, titleId, sdcard, new LinkedHashMap<>(values)); }
                catch (IOException | RuntimeException e) { error = e.getMessage() == null ? e.toString() : e.getMessage(); }
                String result = error;
                main.post(() -> {
                    if (dialog == null || !dialog.isShowing()) return;
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                    if (result == null) {
                        status.setText("已应用到当前模组方案。配置：sdcard/UltraCam/TOTK/Config/Main.ini；回退点已更新，日志为 optimizer-log.txt。");
                        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setText("回退上次修改");
                        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(true);
                        Toast.makeText(a, "TotK UltraCam 配置已写入", Toast.LENGTH_LONG).show();
                    } else {
                        status.setText("写入失败：" + result);
                        Toast.makeText(a, "优化器未能完整应用：" + result, Toast.LENGTH_LONG).show();
                    }
                });
            }, "peanuts-totk-optimizer").start();
        }

        private void confirmRollback() {
            new AlertDialog.Builder(a).setTitle("回退优化器修改？")
                    .setMessage("将恢复最近一次应用前的 Main.ini 原始字节；若该文件原先不存在，则删除本工具生成的文件。其他 INI、模组和游戏文件不变。")
                    .setPositiveButton("回退", (d, w) -> rollback()).setNegativeButton("取消", null).show();
        }

        private void rollback() {
            status.setText("正在恢复 Main.ini…");
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(false);
            new Thread(() -> {
                String error = null;
                try { TotkOptimizer.rollback(sdcard); }
                catch (IOException | RuntimeException e) { error = e.getMessage() == null ? e.toString() : e.getMessage(); }
                String result = error;
                main.post(() -> {
                    if (dialog == null || !dialog.isShowing()) return;
                    if (result == null) status.setText("已回退上次优化器写入；当前方案保存的选项仍保留，可再次应用。");
                    else { status.setText("回退失败：" + result); dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(true); }
                    Toast.makeText(a, result == null ? "Main.ini 已回退" : "回退失败：" + result, Toast.LENGTH_LONG).show();
                });
            }, "peanuts-totk-optimizer-rollback").start();
        }

        private String choiceLabel(TotkOptimizer.Option option, String value) {
            if (option.id.equals("aspectratio")) {
                String[] labels = {"16:9", "16:10", "21:9", "21.5:9", "32:9", "4:3", "1:1", "9:16"};
                int i = option.choices.indexOf(value);
                return i >= 0 ? labels[i] : value;
            }
            if (option.id.contains("resolution")) return value.replace("{", "").replace("}", "").replace(".00", "").replace(",", " ×");
            if (option.id.equals("shadows")) return value + " px";
            return value;
        }

        private String displayNumber(String value) { return value; }
        private String formatNumber(double n) { return n == Math.rint(n) ? Long.toString((long) n) : String.format(Locale.US, "%.2f", n).replaceAll("0+$", "").replaceAll("\\.$", ""); }
        private int dp(float n) { return PUi.dp(a, n); }
        private TextView text(String s, boolean bold) {
            TextView t = new TextView(a);
            t.setText(s); t.setTextSize(bold ? 15 : 13); t.setPadding(dp(4), dp(3), dp(4), dp(3));
            if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
            return t;
        }
    }
}
