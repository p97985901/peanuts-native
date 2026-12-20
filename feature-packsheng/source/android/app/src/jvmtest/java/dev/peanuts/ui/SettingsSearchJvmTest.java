// PEANUTS: SettingsSearch on the JVM (peanuts/tests/test_settings_search.py); prints "ok <n>" or throws
package dev.peanuts.ui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class SettingsSearchJvmTest {
    private static int n;

    private static void eq(Object want, Object got) {
        n++;
        if (!String.valueOf(want).equals(String.valueOf(got))) throw new AssertionError("\nwant: " + want + "\n got: " + got);
    }

    private static void yes(boolean b, String what) { n++; if (!b) throw new AssertionError(what); }

    private static final List<String> TITLES = new ArrayList<>(), TEXTS = new ArrayList<>();

    private static void table() {
        for (SettingsSections.Section s : SettingsSections.ALL)
            for (SettingsSections.Group g : s.groups)
                for (SettingsSections.Row r : g.rows) {
                    SettingsHelp.Help h = SettingsHelp.of(r.title);
                    TITLES.add(r.title);
                    TEXTS.add(SettingsSearch.text(r.title, s.label, g.label, h == null ? null : h.deflt));
                }
    }

    private static List<String> find(String q) {
        List<String> out = new ArrayList<>();
        for (int i : SettingsSearch.find(TITLES, TEXTS, q)) out.add(TITLES.get(i));
        return out;
    }

    public static void main(String[] a) {
        eq("[]", Arrays.toString(SettingsSearch.words("   ")));
        eq("[fsr, sharp]", Arrays.toString(SettingsSearch.words("  FSR   Sharp ")));
        eq(true, SettingsSearch.matches("FSR 锐度调整", SettingsSearch.words("锐度 fsr")));
        eq(false, SettingsSearch.matches("FSR 锐度", SettingsSearch.words("fsr 模糊")));
        eq(true, SettingsSearch.matches(null, new String[0]));

        table();
        eq("[]", find(""));
        eq("[]", find("  "));
        eq("[超分缩放, 测试人员设置]", find("超分缩放"));
        yes(find("帧率").get(0).equals("帧率上限") && find("帧率").contains("动态分辨率"), "frame rate");
        eq("[密钥]", find("prod.keys"));
        yes(find("驱动").contains("GPU 驱动") && find("驱动").contains("显卡驱动提示"), "driver");
        yes(find("空间").contains("释放空间"), "space");
        yes(find("mii").contains("Mii 形象") && find("mii").contains("固件"), "mii");
        eq("[超分缩放]", find("sgsr"));
        eq("[]", find("nothing like this"));
        eq("[震动]", find("震动 手柄"));

        System.out.println("ok " + n);
    }
}
