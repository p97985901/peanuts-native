// PEANUTS: GameHelp on the JVM (peanuts/tests/test_game_page.py); prints "ok <n>" or throws
package dev.peanuts.ui;

public final class GameHelpJvmTest {
    private static int n;

    private static void yes(boolean b, String what) { n++; if (!b) throw new AssertionError(what); }

    public static void main(String[] a) {
        for (String t : GameAreas.titles()) {
            String h = GameHelp.of(t);
            if (t.equals("金手指") || t.equals("金手指文件")) continue;
            yes(h != null, t + " is explained");
            yes(h.endsWith("。"), t + ": a sentence");
            yes(!h.contains("·") && !h.contains("—") && !h.contains("–") && !h.contains("!"), t + ": no separator glyph, dash or exclamation");
            yes(h.length() <= 170, t + ": short enough for the second screen");
        }
        for (String t : GameHelp.titles()) yes(GameAreas.titles().contains(t), t + " is a row the areas know");
        yes(GameHelp.of("nope") == null, "an unknown row has no help");
        yes(GameHelp.of(null) == null, "null has no help");
        yes(GameHelp.of(" 超分缩放 ") != null, "the title is trimmed");
        yes(GameHelp.action("备份存档") && GameHelp.action("重新准备") && GameHelp.action("分享日志…"), "actions");
        yes(!GameHelp.action("超分缩放") && !GameHelp.action("已游玩") && !GameHelp.action(null), "settings and facts are not actions");
        for (String t : new String[] {"备份存档", "还原存档", "导入存档", "复制到其他用户", "删除存档", "重新准备",
                "正在准备", "导出数据包…", "导入数据包…", "文件目录", "添加到主屏幕", "分享日志…", "分享日志", "分享构建日志"})
            yes(GameAreas.titles().contains(t) && GameHelp.action(t), t + " is an action the areas know");
        System.out.println("ok " + n);
    }
}
