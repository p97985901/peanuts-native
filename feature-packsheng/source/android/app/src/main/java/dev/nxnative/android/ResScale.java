package dev.nxnative.android;
// PEANUTS: 分辨率缩放（DM_RES_SCALE）：按倍数缩放游戏内部渲染目标的分辨率。

import android.content.Context;

import java.util.List;

final class ResScale {
    private ResScale() {}

    static final String KEY = "res_scale";   // int：以 1/4 为步进的倍率（2 = 0.5x … 8 = 2x）
    static final int ONE = 4;
    private static final int[] QUARTERS = {2, 3, 4, 5, 6, 8};
    private static final String[] NAMES = {"0.5x", "0.75x", "1x（游戏原生）", "1.25x", "1.5x", "2x"};
    private static final String[] SHORT = {"0.5x", "0.75x", "1x", "1.25x", "1.5x", "2x"};
    private static final String[] VALUE = {"0.5", "0.75", "1", "1.25", "1.5", "2"};   // DM_RES_SCALE 参数值
    static final String NOTE = "调整游戏画面的渲染倍率。高于 1x 画面更清晰但 GPU 负载更高，低于 1x 更省性能。将在下次启动时生效。";

    private static int index(int quarters) {
        for (int i = 0; i < QUARTERS.length; i++) if (QUARTERS[i] == quarters) return i;
        return 2;   // 其他未识别值均按 1x 处理
    }

    /** 拥有 render_cfg 行的游戏（已有独立分辨率/缩放画质选项）不显示此行 */
    static boolean hidden(String id) { Profile p = Profile.of(id); return p != null && p.renderCfg(); }

    /** 全局默认倍率（1/4 步进，默认为 1x） */
    static int global(Context c) { return QUARTERS[index(Prefs.of(c).getInt(KEY, ONE))]; }

    static void global(Context c, int quarters) {
        if (quarters == ONE) Prefs.of(c).edit().remove(KEY).commit();
        else Prefs.of(c).edit().putInt(KEY, quarters).commit();
    }

    static boolean own(Context c, String id) { return Prefs.of(c).contains(Prefs.gameKey(KEY, id)); }

    /** 游戏启动实际使用的倍率 */
    static int quarters(Context c, String id) { return QUARTERS[index(Prefs.of(c).getInt(Prefs.gameKey(KEY, id), global(c)))]; }

    static void set(Context c, String id, Integer quarters) {
        if (quarters == null) Prefs.of(c).edit().remove(Prefs.gameKey(KEY, id)).commit();
        else Prefs.of(c).edit().putInt(Prefs.gameKey(KEY, id), quarters).commit();
    }

    /** 传递至宿主的环境变量：1x 或隐藏此项的游戏不输出 */
    static void env(Context c, String id, List<String> env) {
        if (hidden(id)) return;
        int q = quarters(c, id);
        if (q != ONE) env.add("DM_RES_SCALE=" + VALUE[index(q)]);
    }

    /** 游戏页面中的“分辨率缩放”行 */
    static Ui.Setting row(MainActivity a, Game g, Runnable done) {
        String id = g.titleId;
        if (hidden(id)) return null;
        Ui.Setting s = new Ui.Setting(a, "🔍", "分辨率缩放", v -> {
            String[] labels = new String[NAMES.length + 1];
            labels[0] = "默认（全局设置：" + SHORT[index(global(a))] + "）";
            System.arraycopy(NAMES, 0, labels, 1, NAMES.length);
            new PadFocus.Builder(a).setTitle("分辨率缩放 · " + g.name).setSingleChoiceItems(labels, own(a, id) ? index(quarters(a, id)) + 1 : 0, (x, w) -> {
                set(a, id, w == 0 ? null : QUARTERS[w - 1]);
                x.dismiss();
                done.run();
            }).setNegativeButton("取消", null).show();
        }).value(SHORT[index(quarters(a, id))] + (own(a, id) ? "" : "（默认）")).chevron(a);
        return s.note(NOTE);
    }

    /** 设置 › 图形 › 画面 中的默认设置行 */
    static Ui.Setting defaultRow(MainActivity a) {
        Ui.Setting[] s = new Ui.Setting[1];
        s[0] = new Ui.Setting(a, "🔍", "分辨率缩放", v -> new PadFocus.Builder(a).setTitle("分辨率缩放")
                .setSingleChoiceItems(NAMES, index(global(a)), (d, w) -> {
                    global(a, QUARTERS[w]);
                    s[0].value(NAMES[index(global(a))]);
                    d.dismiss();
                }).setNegativeButton("取消", null).show()).chevron(a);
        return s[0].value(NAMES[index(global(a))]).note(NOTE);
    }
}
