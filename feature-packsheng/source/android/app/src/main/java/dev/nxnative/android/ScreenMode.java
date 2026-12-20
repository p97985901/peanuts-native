package dev.nxnative.android;
// PEANUTS: 主机模式（底座模式 / 掌机模式），适用于 Switch 1 游戏及未由分辨率直接设定运行模式的游戏。

import android.content.Context;
import android.view.InputDevice;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class ScreenMode {
    private ScreenMode() {}

    static final String KEY = "console_mode";   // int: 0 底座模式, 1 掌机模式; 未设置则沿用默认
    static final String[] NAMES = {"底座模式：电视输出画面，最高 1080p", "掌机模式：最高 720p，对 GPU 负载更轻"};
    static final String[] SHORT = {"底座模式", "掌机模式"};
    /** Profile 声明为 handheld 的游戏 Title ID */
    private static final Set<String> HANDHELD = new HashSet<>(Arrays.asList(BuildConfig.NX_PEANUTS_HANDHELD.split(" ")));
    /** 仅因速度考虑在 Profile 中设为掌机模式、仍允许玩家自由切换的游戏（风花雪月） */
    private static final Set<String> FREE = Set.of("010055D009F78000");
    /** 特定游戏模式下对应行下方显示的说明 */
    private static final Map<String, String> NOTES = Map.of(
            "0100000000010000", "掌机模式会关闭本游戏的体感动作。",
            "010055D009F78000", "底座模式为 1080p，部分设备上运行帧率可能低于 60 fps。",
            "01006BB00C6F0000", "底座模式为 1080p，部分设备上运行可能掉至 60 fps 以下。");

    /** 虽 Profile 为底座但默认建议走掌机模式的游戏（织梦岛在 1080p 下负载高、掌机可稳 60） */
    private static final Set<String> PREFER_HANDHELD = Set.of("01006BB00C6F0000");

    /** 无内置手柄且内存不超过 12 GB 的手机上默认使用掌机模式的游戏（霍格沃茨之遗） */
    private static final Set<String> PREFER_HANDHELD_LOW_RAM = Set.of("0100F7E00C70E000");
    private static int ownMode(Context c, String id) { return own(id) == 1 || PREFER_HANDHELD_LOW_RAM.contains(id) && Prefs.lowRam(c) && !builtInPad() ? 1 : 0; }
    /** 是否存在设备内置手柄（非外接）：如掌机 AYN Thor */
    static boolean builtInPad() {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d != null && !d.isExternal() && (d.getSources() & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD) return true;
        }
        return false;
    }

    /** 宿主默认起始模式（Profile 的 op_mode） */
    static int profile(String id) { return HANDHELD.contains(id) ? 1 : 0; }

    /** 未作单独设置时游戏的推荐模式 */
    static int own(String id) { return HANDHELD.contains(id) || PREFER_HANDHELD.contains(id) ? 1 : 0; }

    /** null：玩家可自由选择；""：不显示此项（由分辨率直接控制模式）；非空：固定不可改模式的说明 */
    static String fixed(String id) {
        Profile p = Profile.of(id);
        if (p != null && (p.resolution.startsWith("scale:") || p.renderCfg())) return "";
        if (HANDHELD.contains(id) && !FREE.contains(id)) return "掌机模式：本游戏需使用掌机模式（触屏或指针操作）";
        return null;
    }

    /** 全局默认：0 底座模式、1 掌机模式、-1 各游戏自行决定 */
    static int global(Context c) { int v = Prefs.of(c).getInt(KEY, -1); return v == 0 || v == 1 ? v : -1; }

    static void global(Context c, int v) {
        if (v < 0) Prefs.of(c).edit().remove(KEY).commit();
        else Prefs.of(c).edit().putInt(KEY, v).commit();
    }

    static boolean own(Context c, String id) { return Prefs.of(c).contains(Prefs.gameKey(KEY, id)); }

    static int mode(Context c, String id) {
        int g = global(c);
        return Prefs.of(c).getInt(Prefs.gameKey(KEY, id), g < 0 ? ownMode(c, id) : g) == 1 ? 1 : 0;
    }

    static void set(Context c, String id, Integer v) {
        if (v == null) Prefs.of(c).edit().remove(Prefs.gameKey(KEY, id)).commit();
        else Prefs.of(c).edit().putInt(Prefs.gameKey(KEY, id), v).commit();
    }

    /** 传递至宿主的环境变量（DM_OPMODE：1 底座，0 掌机） */
    static void env(Context c, String id, List<String> env) {
        if (fixed(id) != null) return;
        int m = mode(c, id);
        if (m != profile(id)) env.add("DM_OPMODE=" + (1 - m));
    }

    static String globalLabel(Context c) { int g = global(c); return g < 0 ? "各游戏默认（多数为底座模式）" : SHORT[g]; }

    /** 游戏“画面”区域中的主机模式设置行 */
    static Ui.Setting row(MainActivity a, Game g, Runnable done) {
        String id = g.titleId, fx = fixed(id);
        if (fx != null && fx.isEmpty()) return null;
        if (fx != null) return new Ui.Setting(a, "📺", "主机模式", null).value(fx);
        Ui.Setting s = new Ui.Setting(a, "📺", "主机模式", v -> {
            String[] labels = {"默认（" + (global(a) < 0 ? "本游戏默认：" + SHORT[ownMode(a, id)] : "全局设置：" + SHORT[global(a)]) + "）", NAMES[0], NAMES[1]};
            new PadFocus.Builder(a).setTitle("主机模式 · " + g.name).setSingleChoiceItems(labels, own(a, id) ? mode(a, id) + 1 : 0, (x, w) -> {
                set(a, id, w == 0 ? null : w - 1);
                x.dismiss();
                done.run();
            }).setNegativeButton("取消", null).show();
        }).value(SHORT[mode(a, id)] + (own(a, id) ? "" : "（默认）")).chevron(a);
        String n = NOTES.get(id);
        return s.note((n != null ? n + " " : "游戏绘制画面时所模拟的 Switch 运行模式。掌机模式同时会启用游戏的触屏交互。") + "将在下次启动时生效；游戏运行中也可通过游戏内面板实时切换。");
    }

    /** 设置 › 图形 › 画面 中的主机模式默认设置行 */
    static Ui.Setting defaultRow(MainActivity a) {
        Ui.Setting[] s = new Ui.Setting[1];
        s[0] = new Ui.Setting(a, "📺", "主机模式", v -> new PadFocus.Builder(a).setTitle("主机模式")
                .setSingleChoiceItems(new String[] {"各游戏默认", NAMES[0], NAMES[1]}, global(a) + 1, (d, w) -> {
                    global(a, w - 1);
                    s[0].value(globalLabel(a));
                    d.dismiss();
                }).setNegativeButton("取消", null).show()).chevron(a);
        return s[0].value(globalLabel(a));
    }
}
