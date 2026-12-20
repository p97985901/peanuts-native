// PEANUTS: SettingsHelp on the JVM (peanuts/tests/test_settings_explain.py); prints "ok <n>" or throws
package dev.peanuts.ui;

import java.util.Set;
import java.util.TreeSet;

public final class SettingsHelpJvmTest {
    private static int n;

    private static void eq(Object want, Object got) {
        n++;
        if (!String.valueOf(want).equals(String.valueOf(got))) throw new AssertionError("\nwant: " + want + "\n got: " + got);
    }

    private static void yes(boolean b, String what) { n++; if (!b) throw new AssertionError(what); }

    public static void main(String[] a) {
        Set<String> rows = new TreeSet<>();
        for (SettingsSections.Section s : SettingsSections.ALL)
            for (SettingsSections.Group g : s.groups)
                for (SettingsSections.Row r : g.rows) rows.add(r.title);
        eq(rows, new TreeSet<>(SettingsHelp.titles()));

        for (String t : rows) {
            SettingsHelp.Help h = SettingsHelp.of(t);
            yes(h != null && h.text.length() > 15, t + " says what it does");
            yes(h.text.endsWith("。"), t + ": a whole sentence");
            for (String bad : new String[] {"·", "•", " - ", "–", "—", "!", "DM_", "env"})
                yes(!h.text.contains(bad) && (h.deflt == null || !h.deflt.contains(bad)), t + ": no " + bad);
            yes(h.deflt == null || !h.deflt.isEmpty(), t + ": a default has words");
        }

        eq("SGSR 1", SettingsHelp.of("超分缩放").deflt);
        eq("60 fps", SettingsHelp.of("帧率上限").deflt);
        eq("系统驱动", SettingsHelp.of("GPU 驱动").deflt);
        eq("已开启", SettingsHelp.of("副屏显示").deflt);
        eq("已关闭", SettingsHelp.of("交换主副屏").deflt);
        eq("性能统计", SettingsHelp.of("无伴侣游戏副屏显示").deflt);
        eq("null", SettingsHelp.of("重新扫描").deflt);
        eq("null", SettingsHelp.of("分享日志").deflt);
        eq("null", SettingsHelp.of("A row nobody wrote"));
        eq("null", SettingsHelp.of(null));

        eq("图形，适用于所有游戏", SettingsHelp.place(SettingsSections.section("graphics")));
        eq("控制，适用于所有游戏", SettingsHelp.place(SettingsSections.section("controls")));
        eq("屏幕", SettingsHelp.place(SettingsSections.section("screens")));
        eq("", SettingsHelp.place(null));

        System.out.println("ok " + n);
    }
}
