package dev.peanuts.smooth;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;

import java.util.List;

/**
 * 开发者视图（设置 › 开发者）：开启时显示测试提示（无效环境变量提示、无效开关、被忽略的 adb 命令）以及游戏内菜单的技术说明；
 * 关闭时这些提示仅写入日志，游戏内菜单改用通俗的玩家说明（PlayerWords）。所有玩家必需的提示（金手指、帧率上限、字体与着色器更新）
 * 在任何状态下都会正常显示。老版本升级上来的应用默认开启，全新安装的应用默认关闭，首次判断后持久化保存。
 */
public final class DevView {
    private DevView() {}

    /** 设置项名称，与 SettingsSections、SettingsHelp 和 LibrarySettings 保持一致 */
    public static final String NAME = "开发者视图";

    private static final String FILE = "peanuts_devview", KEY = "on";

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(FILE, Context.MODE_PRIVATE); }

    /** 是否显示测试提示与菜单中的开发者术语；仅在当前版本首次调用时自动判定默认值 */
    public static boolean on(Context c) {
        if (c == null) return true;
        SharedPreferences p = prefs(c);
        if (p.contains(KEY)) return p.getBoolean(KEY, true);
        boolean was = installedBefore(c);
        p.edit().putBoolean(KEY, was).commit();
        return was;
    }

    public static void on(Context c, boolean on) { prefs(c).edit().putBoolean(KEY, on).commit(); }

    /** 开发者视图已关闭：测试类弹窗仅记录至日志，游戏内菜单使用通俗语言 */
    public static boolean plain(Context c) { return c != null && !on(c); }

    /** 判断是否由旧版本更新而来（Android 覆盖安装过） */
    static boolean installedBefore(Context c) {
        try {
            PackageInfo i = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return i.lastUpdateTime > i.firstInstallTime;
        } catch (Exception e) {
            return true;
        }
    }

    /** 游戏启动提示筛选：开发者视图开启时取第一条；关闭时仅返回玩家关心的提示 */
    public static String startToast(Context c, List<String> notes) {
        boolean plain = plain(c);
        for (String n : notes) if (!plain || !PlayerWords.forTesters(n)) return n;
        return null;
    }

    /** 游戏内菜单说明文案：开发者视图关闭时转换为通俗描述 */
    public static String panel(Context c, String s) { return plain(c) ? PlayerWords.panel(s) : s; }

    /** 帧生成当前状态文案：开发者视图关闭时转换为通俗描述 */
    public static String frameGen(Context c, String status, String line) {
        if (!plain(c)) return line;
        String w = PlayerWords.frameGen(status);
        return w != null ? w : line;
    }
}
