package dev.peanuts.smooth;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 开发者视图关闭时（DevView，设置 › 开发者）：提供通俗的玩家菜单说明，并过滤仅面向测试人员的启动日志提示。
 * 未匹配到特定规则时原样返回原文本，避免断句出错。纯 Java（SmoothJvmTest）。
 */
public final class PlayerWords {
    private PlayerWords() {}

    // ---- 启动日志过滤 ----

    /** 仅测试人员需要关注的启动说明：当前版本不存在的开关、仅测试版支持的 DM_TEST_CRASH */
    public static boolean forTesters(String note) {
        return note != null && (note.contains(" is not a switch of this build: nothing reads it") || note.contains("DM_TEST_CRASH not taken"));
    }

    // ---- 游戏内菜单通俗文案 ----

    private static final Map<String, String> PANEL = new HashMap<>();
    static {
        PANEL.put("下次启动时生效（本次运行不接受实时修改：DM_CTL 已关闭）。", "下次启动时生效。");   // SidePanel
        PANEL.put("当前构建不包含帧率上限功能。", "当前应用版本不支持帧率上限功能。");                 // SidePanel.refresh
        PANEL.put("当前构建未启用（构建时设置了 -PnxLsfg=false）。", "当前应用版本不支持该功能。");   // Lsfg.rows
        PANEL.put("模式：性能模式（Eden LSFG 唯一使用的着色器集）", "模式：性能模式。");              // Lsfg.rows
    }

    /** 将游戏内菜单的技术说明转换为玩家易懂的描述；无对应条目时原样返回 */
    public static String panel(String s) {
        String p = s == null ? null : PANEL.get(s);
        return p != null ? p : s;
    }

    private static final Pattern HZ = Pattern.compile("^on, the display runs at (\\d+) Hz");

    /**
     * 将原生层返回的帧生成状态（Native.frameGenStatus: "<state> <reason>", vka_framegen.c）转为玩家说明。
     * 未知原因返回 null（保留原状态文本）。
     */
    public static String frameGen(String status) {
        if (status == null) return null;
        int sp = status.indexOf(' ');
        String code = sp > 0 ? status.substring(0, sp) : status, why = sp > 0 ? status.substring(sp + 1).trim() : "";
        if (why.equals("generating")) return "当前：正在生成插帧。";
        if (why.equals("on, waiting for a steady frame rate")) return "当前：等待帧率稳定。";
        Matcher hz = HZ.matcher(why);
        if (hz.find()) return "当前：已暂停。屏幕刷新率为 " + hz.group(1) + " Hz，无多余余量可用于插帧。";
        if (why.equals("off")) return "当前：已关闭。";
        if (why.startsWith("no Lossless.dll")) return "当前：需要 Lossless.dll。请在“设置 › 图形 › 帧生成”中选择该文件。";
        if (why.startsWith("the GPU lacks")) return "当前：此设备的 GPU 不支持该功能。";
        if (why.startsWith("the frame generation chain could not be made")) return "当前：无法启动。可通过“分享日志”查看详情。";
        if (code.equals("-2") || why.startsWith("not in this build") || why.startsWith("not in this host")) return "当前：当前应用版本不支持此功能。";
        if (code.equals("-1") && why.contains("Lossless.dll")) return "当前：无法读取你的 Lossless.dll，请在设置中重新选择。";
        if (code.equals("0") && why.isEmpty()) return "当前：尚未运行。";
        return null;
    }
}
