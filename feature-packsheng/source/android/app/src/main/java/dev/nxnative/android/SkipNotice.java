package dev.nxnative.android;

/**
 * 游戏内跳过绘制的提示（纯 Java：dm/tools/tests/test_android_skipnotice.py 在 JVM 上测试）。
 * 当 Vulkan 回放由于 GPU 或驱动原因（如管线编译失败、缺乏网格着色器等）跳过的绘制达到较大比例时，Native.skipStatus() 返回
 * "<percent> <causes>"。GameActivity 会定期轮询并向玩家显示精简且可点击关闭的提示。
 */
final class SkipNotice {
    private SkipNotice() {}

    /** 跳过绘制的百分比（1..100），异常或无警告时返回 0 */
    static int percent(String status) {
        if (status == null) return 0;
        String s = status.trim();
        int sp = s.indexOf(' ');
        try {
            int p = Integer.parseInt(sp < 0 ? s : s.substring(0, sp));
            return p >= 1 && p <= 100 ? p : 0;
        } catch (NumberFormatException e) { return 0; }
    }

    /** 宿主报告的主要原因（供日志记录）；无原因时返回空字符串 */
    static String causes(String status) {
        if (status == null) return "";
        String s = status.trim();
        int sp = s.indexOf(' ');
        return sp < 0 ? "" : s.substring(sp + 1).trim();
    }

    /** 最大跳过原因是否为设备不支持网格着色器：更换驱动通常也无法改善 */
    static boolean noMesh(String status) { return causes(status).startsWith("mesh draws without VK_EXT_mesh_shader"); }

    /** 设备不支持网格着色器时的提示语 */
    static String textNoMesh(int percent) {
        return "当前 GPU 不支持网格着色器（Mesh Shader），部分模型可能无法显示（已跳过 " + percent + "% 的绘制）。更换其他 GPU 驱动可能也无法改善此问题。";
    }

    /** 通用跳过绘制提示（driver 为空表示系统驱动） */
    static String text(int percent, String driver) {
        String d = driver == null || driver.isEmpty() ? "系统驱动" : driver;
        return "当前 GPU 驱动无法正常绘制部分画面（已跳过 " + percent + "% 的绘制）。可在“设置 › GPU 驱动”或本游戏的“游戏设置”中尝试切换其他驱动。当前驱动：" + d + "。";
    }
}
