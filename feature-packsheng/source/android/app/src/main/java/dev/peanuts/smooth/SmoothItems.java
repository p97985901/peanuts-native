package dev.peanuts.smooth;

import java.util.Collections;
import java.util.List;

/**
 * 纯净体验（设置 › 应用 › 更多体验）：让游戏像在实机上一样流畅启动和游玩。总开关默认关闭；开启后，其下方会显示各分项开关（默认全开）：
 * 隐藏启动日志（改用花生图标与游戏封面代替）及游戏画面上方的图形编译提示。关闭总开关则维持原样。隐藏的提示仍会写入日志（Native.note），
 * 以便排查问题。崩溃、含“分享日志”的故障卡片、存档相关提示及玩家主动操作后的反馈始终正常显示。性能浮窗拥有独立开关（设置 › 图形 › 性能监控浮窗）；
 * 测试提示与菜单工程术语由开发者视图（DevView）控制。
 * 纯 Java 实现，无 Android 依赖：peanuts/tests/test_smooth_experience.py 通过 SmoothJvmTest 进行校验。
 */
public final class SmoothItems {
    private SmoothItems() {}

    /** 设置项名称，供 Smooth 各组件共用（SettingsSections、SettingsHelp 与 LibrarySettings 均使用同一名称） */
    public static final String NAME = "纯净体验";

    // 各分项键名（PeanutsPrefs: "smooth_<key>"）
    public static final String START_LOG = "start_log", WARM = "warm", SKIP = "skip";

    /** 纯净体验下的单个子开关：键名、行标题与说明文案 */
    public static final class Item {
        public final String key, title, line;
        Item(String key, String title, String line) { this.key = key; this.title = title; this.line = line; }
    }

    public static final List<Item> ALL = Collections.unmodifiableList(java.util.Arrays.asList(
            new Item(START_LOG, "启动画面", "在游戏画面出现前显示游戏封面与花生图标，替代日志滚动信息。"),
            new Item(WARM, "着色器准备提示", "游戏在后台编译图形管线时不显示提示。首次运行时部分画面可能短暂缺失。"),
            new Item(SKIP, "显卡驱动提示", "当显卡驱动跳过部分绘制时不显示警告提示。")));

    public static Item of(String key) {
        for (Item it : ALL) if (it.key.equals(key)) return it;
        return null;
    }

    /** 设置行摘要说明：关闭，或开启及当前已勾选的子项数量 */
    public static String rowLine(boolean on, int picked) {
        if (!on) return "已关闭。开启后可隐藏启动日志与画面提示，获得纯净的游玩体验。";
        if (picked == ALL.size()) return "已开启。安静启动且游戏内无多余提示，可在下方单独调整分项。";
        if (picked == 0) return "已开启，但下方尚未勾选任何分项。";
        return "已开启。已选择下方 " + picked + " / " + ALL.size() + " 个分项。";
    }
}
