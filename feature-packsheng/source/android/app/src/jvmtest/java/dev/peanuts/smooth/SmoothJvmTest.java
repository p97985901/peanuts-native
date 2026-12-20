// PEANUTS: Smooth Experience's items and Developer view's words on the JVM (peanuts/tests/test_smooth_experience.py); prints "ok <n>" or throws
package dev.peanuts.smooth;

public final class SmoothJvmTest {
    private static int n;

    private static void eq(Object want, Object got) {
        n++;
        if (!String.valueOf(want).equals(String.valueOf(got))) throw new AssertionError("\nwant: " + want + "\n got: " + got);
    }

    private static void yes(boolean b, String what) { n++; if (!b) throw new AssertionError(what); }

    public static void main(String[] a) {
        // ---- Smooth Experience's items ----
        eq("纯净体验", SmoothItems.NAME);
        eq(3, SmoothItems.ALL.size());
        String keys = "";
        for (SmoothItems.Item it : SmoothItems.ALL) {
            keys += it.key + " ";
            yes(!it.title.isEmpty() && !it.line.isEmpty(), it.key + " has a title and a line");
            yes(it.line.endsWith("。"), it.key + "'s line is a sentence");
            yes(SmoothItems.of(it.key) == it, it.key + " found by its key");
        }
        eq("start_log warm skip ", keys);
        yes(SmoothItems.of("nope") == null, "an unknown key");
        yes(SmoothItems.rowLine(false, 3).startsWith("已关闭。"), "off says so");
        yes(SmoothItems.rowLine(true, 3).startsWith("已开启。安静启动"), "all picked");
        eq("已开启。已选择下方 2 / 3 个分项。", SmoothItems.rowLine(true, 2));
        yes(SmoothItems.rowLine(true, 0).contains("尚未勾选任何分项"), "none picked");
        eq("启动画面", SmoothItems.of(SmoothItems.START_LOG).title);
        eq("着色器准备提示", SmoothItems.of(SmoothItems.WARM).title);
        eq("显卡驱动提示", SmoothItems.of(SmoothItems.SKIP).title);

        // ---- The start's notes: a switch nothing reads is for testers, a player's own setting is not ----
        yes(PlayerWords.forTesters("[RED] DM_VK_PACE_LOGG (env.txt) is not a switch of this build: nothing reads it; did you mean DM_VK_PACE_LOG? (docs/env_switches.tsv lists the switches)"), "an unknown switch");
        yes(PlayerWords.forTesters("[nxlaunch] DM_TEST_CRASH not taken: the test app only"), "DM_TEST_CRASH");
        yes(!PlayerWords.forTesters("[nxlaunch] Cheats: no cheat file for build 0123 and none imported"), "a cheat note is the player's");
        yes(!PlayerWords.forTesters("[nxlaunch] frame rate: the build has no complete 60 variant (pack.tsv variant row and 60/main.patched.bin): started Game owned"), "the cap they picked");
        yes(!PlayerWords.forTesters("[nxlaunch] the button-icon font is not placed (no space): button icons in game text draw as '?'"), "a font");
        yes(!PlayerWords.forTesters(null), "no note");

        // ---- The in-game menu ----
        eq("下次启动时生效。", PlayerWords.panel("下次启动时生效（本次运行不接受实时修改：DM_CTL 已关闭）。"));
        eq("当前应用版本不支持帧率上限功能。", PlayerWords.panel("当前构建不包含帧率上限功能。"));
        eq("当前应用版本不支持该功能。", PlayerWords.panel("当前构建未启用（构建时设置了 -PnxLsfg=false）。"));
        eq("模式：性能模式。", PlayerWords.panel("模式：性能模式（Eden LSFG 唯一使用的着色器集）"));
        eq("当前 60 fps，上限 60。", PlayerWords.panel("当前 60 fps，上限 60。"));
        eq(null, PlayerWords.panel(null));

        // frame generation's state (Native.frameGenStatus: "<state> <reason>", vka_framegen.c)
        eq("当前：正在生成插帧。", PlayerWords.frameGen("1 generating"));
        eq("当前：等待帧率稳定。", PlayerWords.frameGen("2 on, waiting for a steady frame rate"));
        eq("当前：已暂停。屏幕刷新率为 60 Hz，无多余余量可用于插帧。", PlayerWords.frameGen("2 on, the display runs at 60 Hz: no refresh left for a generated frame"));
        eq("当前：已关闭。", PlayerWords.frameGen("0 off"));
        eq("当前：尚未运行。", PlayerWords.frameGen("0 "));
        eq("当前：需要 Lossless.dll。请在“设置 › 图形 › 帧生成”中选择该文件。",
                PlayerWords.frameGen("-1 no Lossless.dll (the launcher looks in Documents/Emulation/bios, Switch2 and the app's files; or pick it in the launcher)"));
        eq("当前：此设备的 GPU 不支持该功能。", PlayerWords.frameGen("-1 the GPU lacks shaderFloat16"));
        eq("当前：无法读取你的 Lossless.dll，请在设置中重新选择。", PlayerWords.frameGen("-1 /storage/emulated/0/Lossless.dll: bad header"));
        eq("当前：无法启动。可通过“分享日志”查看详情。", PlayerWords.frameGen("-1 the frame generation chain could not be made (see the [RED] lines)"));
        eq("当前：当前应用版本不支持此功能。", PlayerWords.frameGen("-1 not in this build (built without NX_LSFG)"));
        eq("当前：当前应用版本不支持此功能。", PlayerWords.frameGen("-2 not in this host"));
        eq(null, PlayerWords.frameGen("3 something new"));
        eq(null, PlayerWords.frameGen(null));

        System.out.println("ok " + n);
    }
}
