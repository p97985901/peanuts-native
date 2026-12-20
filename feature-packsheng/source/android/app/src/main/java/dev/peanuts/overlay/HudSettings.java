package dev.peanuts.overlay;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * PEANUTS：性能浮窗面板中附加的预设与样式设置项（与 Overlay.ITEMS 一一对应），按页面结构绘制为分段选择器和滑块；
 * 选中预设会自动勾选上方对应监控项复选框，使上游监听器同步写入偏好并立即生效。
 */
public final class HudSettings {
    private HudSettings() {}

    /** 与 Overlay.ITEMS 保持一致（键名、中文标签） */
    static final String[][] LABELS = {
            {"fps", "帧率与帧生成时间"},
            {"throttle", "温控降频指示灯（绿 / 黄 / 红）"},
            {"gpu", "单帧 GPU 耗时"},
            {"cpu", "CPU 频率上限"},
            {"battery", "电池温度与电量"},
            {"soc", "SoC 温度（最热 CPU / GPU 核心）"},
            {"graph", "帧生成时间曲线与 1% Low"},
            {"driver", "GPU 驱动"},
            {"tag", "版本标签"},
            {"memory", "内存占用（游戏与系统总计）"},
    };
    private static final String MASTER = "在游戏中显示性能浮窗";

    static final String DEFAULT_PRESET = "full";
    static final String[] MINIMAL = {"fps", "graph"};
    static final String[] NORMAL = {"fps", "graph", "throttle", "soc", "battery", "driver", "tag"};

    /** 胶囊样式在各预设下显示的监控项（单行精简展示，GPU、CPU、驱动和游戏内存保留在表格模式）。 */
    static final String[] PILL_MINIMAL = {"fps"};
    static final String[] PILL_NORMAL = {"fps", "soc"};
    static final String[] PILL_FULL = {"fps", "graph", "low", "soc", "battery", "memory"};

    static Set<String> pillItems(String preset) {
        switch (preset) {
            case "minimal": return new HashSet<>(Arrays.asList(PILL_MINIMAL));
            case "normal": return new HashSet<>(Arrays.asList(PILL_NORMAL));
            case "full": return new HashSet<>(Arrays.asList(PILL_FULL));
            default: return null;
        }
    }

    static Set<String> items(String preset) {
        switch (preset) {
            case "minimal": return new HashSet<>(Arrays.asList(MINIMAL));
            case "normal": return new HashSet<>(Arrays.asList(NORMAL));
            case "full": { Set<String> all = new HashSet<>(); for (String[] l : LABELS) all.add(l[0]); return all; }
            default: return null;
        }
    }

    @SuppressWarnings("deprecation")
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(Hud.PREFS, Context.MODE_MULTI_PROCESS); }

    public static void rows(Context c, LinearLayout box) {
        SharedPreferences p = prefs(c);
        final Runnable[] sync = new Runnable[1];
        // 将 Overlay.rows 在总开关之后放入的各监控项复选框挪到“预设”下方，仅在选中“自定义”时展开
        java.util.List<View> itemBoxes = new java.util.ArrayList<>();
        for (int i = 0; i < box.getChildCount(); i++) {
            View v = box.getChildAt(i);
            if (v instanceof CheckBox && !String.valueOf(((CheckBox) v).getText()).startsWith(MASTER)) itemBoxes.add(v);
        }
        for (View v : itemBoxes) box.removeView(v);
        // 样式在预设之前：不同样式下预设对应的默认监控项不同
        choice(c, box, "样式", new String[] {"胶囊", "表格", "经典"}, new String[] {"pill", "table", "classic"}, () -> Hud.style(p),
                v -> { p.edit().putString(Hud.STYLE, v).apply(); syncTag(c, p, box); sync[0].run(); }, ID + 10);
        choice(c, box, "预设", new String[] {"精简", "标准", "完整", "自定义"}, new String[] {"minimal", "normal", "full", "custom"}, () -> Hud.preset(p),
                v -> { p.edit().putString(Hud.PRESET, v).apply(); apply(p, box, v, "pill".equals(Hud.style(p))); sync[0].run(); }, ID);
        // 自定义：显示“显示项目  9 / 10”行，点击展开或收起各单项开关
        TextView[] count = new TextView[1];
        boolean[] open = {false};
        View itemsRow = itemsRow(c, box, count, () -> { open[0] = !open[0]; sync[0].run(); });
        for (View v : itemBoxes) { box.addView(v); v.setOnClickListener(x -> sync[0].run()); }
        // 位置：角落代码拆分为上下行（t/b）与左中右列（l/c/r）两排分段选项
        choice(c, box, "位置", new String[] {"顶部", "底部"}, new String[] {"t", "b"}, () -> Hud.corner(p).substring(0, 1),
                v -> p.edit().putString(Hud.CORNER, v + Hud.corner(p).charAt(1)).apply(), ID + 20);
        choice(c, box, null, new String[] {"靠左", "居中", "靠右"}, new String[] {"l", "c", "r"}, () -> Hud.corner(p).substring(1),
                v -> p.edit().putString(Hud.CORNER, Hud.corner(p).charAt(0) + v).apply(), ID + 30);
        size(c, box, p);
        choice(c, box, "副屏显示统计时", new String[] {"隐藏", "显示"}, new String[] {"hide", "show"}, () -> p.getBoolean(Hud.HIDE_FOR_STATS, true) ? "hide" : "show",
                v -> p.edit().putBoolean(Hud.HIDE_FOR_STATS, v.equals("hide")).apply(), ID + 40);
        sync[0] = () -> {
            boolean custom = "custom".equals(Hud.preset(p)), pill = "pill".equals(Hud.style(p));
            int on = 0, shown = 0;
            for (View v : itemBoxes) {
                boolean dot = pill && LABELS[1][1].equals(String.valueOf(((CheckBox) v).getText()));
                v.setVisibility(custom && open[0] && !dot ? View.VISIBLE : View.GONE);
                if (!dot) { shown++; if (((CheckBox) v).isChecked()) on++; }
            }
            itemsRow.setVisibility(custom ? View.VISIBLE : View.GONE);
            count[0].setText(on + " / " + shown + (open[0] ? " \u25BE" : " \u25B8"));
        };
        sync[0].run();
        syncTag(c, p, box);
    }

    /** 浮窗缩放比例滑块：标签格式为“大小 125 %”，由 PanelPolish.valued 拆分为左右名称与数值 */
    static final int[] SIZES = {75, 100, 125, 150, 200};

    private static void size(Context c, LinearLayout box, SharedPreferences p) {
        TextView label = new TextView(c);
        SeekBar bar = new SeekBar(c);
        bar.setMax(SIZES.length - 1);
        int cur = p.getInt(Hud.SCALE, 100), at = 1;
        for (int i = 0; i < SIZES.length; i++) if (SIZES[i] == cur) at = i;
        bar.setProgress(at);
        label.setText("大小 " + SIZES[at] + " %");
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) { label.setText("大小 " + SIZES[v] + " %"); p.edit().putInt(Hud.SCALE, SIZES[v]).apply(); }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        box.addView(label);
        box.addView(bar);
    }

    /** 构建标签复选框同步显示实际生效状态（胶囊默认隐藏，除非显式设置） */
    private static void syncTag(Context c, SharedPreferences p, LinearLayout box) {
        for (int i = 0; i < box.getChildCount(); i++) {
            View v = box.getChildAt(i);
            if (v instanceof CheckBox && "版本标签".equals(String.valueOf(((CheckBox) v).getText()))) tagBox(p, (CheckBox) v, Hud.tagOn(c), "pill".equals(Hud.style(p)));
        }
    }

    private static void tagBox(SharedPreferences p, CheckBox b, boolean on, boolean pill) {
        if (b.isChecked() != on) b.setChecked(on);
        if (pill && !on) p.edit().remove("overlay_tag").commit();
    }

    private interface Pick { void on(String value); }
    private interface Cur { String get(); }

    /** “自定义”模式下的显示项目折叠行：左侧为项目标题，右侧以主题高亮色显示已启用计数（如 9 / 10） */
    private static View itemsRow(Context c, LinearLayout box, TextView[] count, Runnable tap) {
        float dp = c.getResources().getDisplayMetrics().density;
        int textColor = 0xFFFFFFFF;
        float textPx = 14 * dp;
        for (int i = 0; i < box.getChildCount(); i++) {
            View v = box.getChildAt(i);
            if (v instanceof CheckBox && String.valueOf(((CheckBox) v).getText()).startsWith(MASTER)) { textColor = ((CheckBox) v).getCurrentTextColor(); textPx = ((CheckBox) v).getTextSize(); break; }
        }
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setClickable(true);
        row.setFocusable(true);
        int pv = Math.round(10 * dp), ph = Math.round(24 * dp);
        row.setPadding(ph, pv, 0, pv);   // 与下方子复选框保持相同缩进
        TextView name = new TextView(c), val = new TextView(c);
        for (TextView t : new TextView[] {name, val}) { t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, textPx); t.setSingleLine(true); }
        name.setTextColor(textColor);
        name.setText("显示项目");
        val.setTextColor(0xFFFFD54F);   // 面板焦点强调色（SidePanel.FOCUS）
        row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(val, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setOnClickListener(v -> tap.run());
        count[0] = val;
        box.addView(row, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    /** 单选按钮固定起始 ID：与 TouchControls.positionRows 保持一致（面板每次打开都会重建，避免自增 ID 越界冲突） */
    private static final int ID = 7600;

    /** 添加分段选项组（最多 4 项时由 PanelPolish.segmented 自动渲染为横向分段条） */
    private static void choice(Context c, LinearLayout box, String title, String[] names, String[] values, Cur cur, Pick pick, int id) {
        if (title != null) {
            TextView t = new TextView(c);
            t.setText(title);
            box.addView(t);
        }
        RadioGroup g = new RadioGroup(c);
        g.setOrientation(RadioGroup.HORIZONTAL);
        int at = Math.max(0, Arrays.asList(values).indexOf(cur.get()));
        for (int i = 0; i < names.length; i++) {
            RadioButton b = new RadioButton(c);
            b.setId(id + i);
            b.setText(names[i]);
            g.addView(b);
        }
        g.check(id + at);
        g.setOnCheckedChangeListener((gr, checked) -> { int i = checked - id; if (i >= 0 && i < values.length) pick.on(values[i]); });
        box.addView(g);
    }

    private static void apply(SharedPreferences p, LinearLayout box, String preset, boolean pill) {
        Set<String> on = items(preset);
        if (on == null) return;
        for (int i = 0; i < box.getChildCount(); i++) {
            View v = box.getChildAt(i);
            if (!(v instanceof CheckBox)) continue;
            CheckBox b = (CheckBox) v;
            String text = String.valueOf(b.getText());
            if (text.startsWith(MASTER)) { b.setChecked(true); continue; }
            for (String[] l : LABELS) if (l[1].equals(text)) {
                boolean want = on.contains(l[0]) && !(pill && "tag".equals(l[0]) && !"full".equals(preset));
                if ("tag".equals(l[0])) tagBox(p, b, want, pill); else b.setChecked(want);
            }
        }
    }
}
