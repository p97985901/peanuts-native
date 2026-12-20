// PEANUTS: SettingsSections on the JVM (peanuts/tests/test_settings_sections.py); prints "ok <n>" or throws
package dev.peanuts.ui;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class SettingsSectionsJvmTest {
    private static int n;

    private static void eq(Object want, Object got) {
        n++;
        if (!String.valueOf(want).equals(String.valueOf(got))) throw new AssertionError("\nwant: " + want + "\n got: " + got);
    }

    private static void yes(boolean b, String what) { n++; if (!b) throw new AssertionError(what); }

    public static void main(String[] a) {
        List<String> labels = new ArrayList<>();
        for (SettingsSections.Section s : SettingsSections.ALL) {
            labels.add(s.label);
            yes(s.icon != null && !s.icon.isEmpty(), s.key + " has an icon");
            yes(s.line != null && !s.line.isEmpty(), s.key + " has a line under its title");
            yes(!SettingsSections.summary(s, DeviceScreens.Kind.TWO_SCREENS).equals(s.line), s.key + " has a summary");
            for (DeviceScreens.Kind k : DeviceScreens.Kind.values())
                eq(s.key.equals("screens") ? k.icon : s.icon, SettingsSections.icon(s, k));
            eq(s.icon, SettingsSections.icon(s, DeviceScreens.Kind.TWO_SCREENS));
        }
        eq("[游戏库, 主机, 图形, 控制, 屏幕, 用户, 应用, 帮助, 开发者, 关于]", labels);
        eq(labels, SettingsSections.names());

        eq("library/文件夹", SettingsSections.place("游戏文件夹", "游戏库"));
        eq("library/文件夹", SettingsSections.place("更新与 DLC 文件夹", "游戏库"));
        eq("library/文件夹", SettingsSections.place("构建文件夹", "游戏库"));
        eq("library/文件夹", SettingsSections.place("添加文件夹", "游戏库"));
        SettingsSections.Section lib = SettingsSections.section("library");
        String[] folderOrder = {"游戏文件夹", "更新与 DLC 文件夹", "构建文件夹", "添加文件夹", "文件目录", "重新扫描"};
        for (int i = 1; i < folderOrder.length; i++)
            yes(SettingsSections.order(lib, "文件夹", folderOrder[i - 1]) < SettingsSections.order(lib, "文件夹", folderOrder[i]), folderOrder[i - 1] + " before " + folderOrder[i]);
        eq("addons", SettingsSections.place("更新与 DLC 文件夹", "游戏库").icon);
        eq("add", SettingsSections.place("添加文件夹", "游戏库").icon);
        eq("library/存储空间", SettingsSections.place("存储清理", "系统"));
        eq("console/密钥与固件", SettingsSections.place("密钥", "游戏库"));
        eq("console/密钥与固件", SettingsSections.place("固件", "游戏库"));
        eq("console/时钟", SettingsSections.place("主机时间", "系统"));
        eq("graphics/驱动", SettingsSections.place("GPU 驱动", "系统"));
        eq("graphics/画面", SettingsSections.place("超分缩放", "性能与画面"));
        eq("graphics/性能", SettingsSections.place("性能监控浮窗", "显示"));
        eq("screens/副屏", SettingsSections.place("交换主副屏", "游戏库"));
        eq("screens/显示设置", SettingsSections.place("准备游戏时保持屏幕常亮", "系统"));
        eq("users/用户档案", SettingsSections.place("用户档案", "系统"));
        eq("users/Mii 形象", SettingsSections.place("Mii 形象", "游戏库"));
        eq("app/触感与音效", SettingsSections.place("触觉反馈", "游戏库"));
        eq("app/游戏内面板", SettingsSections.place("模组标签页", "游戏库"));
        eq("app/更新", SettingsSections.place("检查更新", "更新"));
        eq("app/更多体验", SettingsSections.place("纯净体验", "游戏库"));
        eq("app/更多体验", SettingsSections.place("启动画面", "游戏库"));
        eq("app/更多体验", SettingsSections.place("允许与其他应用同时发声", "游戏库"));
        eq("audio", SettingsSections.place("允许与其他应用同时发声", null).icon);
        eq("developer/调试选项", SettingsSections.place("开发者视图", "游戏库"));
        eq("help/问题与日志", SettingsSections.place("常见问题", "更新"));
        eq("help/问题与日志", SettingsSections.place("分享日志", "帮助"));
        eq("developer/调试选项", SettingsSections.place("高级开关", "系统"));
        eq("developer/调试选项", SettingsSections.place("ADB 调试控制", "帮助"));
        eq("graphics", SettingsSections.place("超分缩放", null).section.key);
        eq("upscale", SettingsSections.place("超分缩放", null).icon);

        eq("screens/更多", SettingsSections.place("A new display row", "Display"));
        eq("graphics/更多", SettingsSections.place("A new picture row", "performance and picture"));
        eq("app/更多", SettingsSections.place("A row under a new heading", "Somewhere new"));
        eq("app/更多", SettingsSections.place("A row with no heading", null));
        eq("null", SettingsSections.place("A row with no heading", null).icon);

        Set<String> seen = new HashSet<>();
        for (SettingsSections.Section s : SettingsSections.ALL) {
            List<String> order = SettingsSections.groupOrder(s);
            eq(SettingsSections.MORE, order.get(order.size() - 1));
            for (SettingsSections.Group g : s.groups) {
                yes(!g.rows.isEmpty(), s.key + "/" + g.label + " has rows");
                for (SettingsSections.Row r : g.rows) {
                    yes(seen.add(r.title), r.title + " is in one place only");
                    yes(r.icon != null && !r.icon.isEmpty(), r.title + " has an icon");
                    eq(g.rows.indexOf(r), SettingsSections.order(s, g.label, r.title));
                }
            }
        }
        eq(Integer.MAX_VALUE, SettingsSections.order(SettingsSections.section("graphics"), "画面", "Not in the table"));

        eq("graphics/null", SettingsSections.find("图形"));
        eq("graphics/null", SettingsSections.find("  graphics "));
        eq("graphics/画面", SettingsSections.find("画面"));
        eq("graphics/null", SettingsSections.find("Performance and picture"));
        eq("console/null", SettingsSections.find("System"));
        eq("app/更新", SettingsSections.find("更新"));
        eq("screens/显示设置", SettingsSections.find("显示设置"));
        eq("null", SettingsSections.find("Nowhere"));
        eq("null", SettingsSections.find(null));

        SettingsSections.Place screens = SettingsSections.place("副屏显示", null);
        eq("companion", SettingsSections.icon(screens, "副屏显示", "已开启：副屏显示当前选中的游戏及操作面板", null));
        eq("screens-android", SettingsSections.icon(screens, "副屏显示", "已关闭：浏览主页时副屏保留 Android 系统桌面", null));
        eq("swap-on", SettingsSections.icon(screens, "交换主副屏", "已开启：游戏在另一屏幕启动", null));
        eq("swap-off", SettingsSections.icon(screens, "交换主副屏", "已关闭：游戏在本屏启动", null));
        eq("swap-off", SettingsSections.icon(SettingsSections.place("交换主副屏", null), "交换主副屏", "已开启未知选项", null));
        eq("screens-cover", SettingsSections.icon(screens, "无伴侣游戏副屏显示", "游戏封面：游玩时副屏展示当前游戏封面", null));
        eq("screens-android", SettingsSections.icon(screens, "无伴侣游戏副屏显示", "需先开启：请先打开“副屏显示”。", null));
        eq("screen-rotate", SettingsSections.icon(screens, "屏幕旋转", "自动：画面随手机旋转", null));
        eq("screen-landscape", SettingsSections.icon(screens, "屏幕旋转", "横屏：游戏窗口在手机上始终保持横向", null));
        eq("awake", SettingsSections.icon(screens, "准备游戏时保持屏幕常亮", "主页显示游戏正在准备期间防止熄屏", true));
        eq("sleep", SettingsSections.icon(screens, "准备游戏时保持屏幕常亮", "主页显示游戏正在准备期间防止熄屏", false));
        SettingsSections.Place mode = SettingsSections.place("主机模式", null);
        eq("docked", SettingsSections.icon(mode, "主机模式", "底座模式", null));
        eq("console", SettingsSections.icon(mode, "主机模式", "掌机模式", null));
        SettingsSections.Place eye = SettingsSections.place("显示/隐藏按钮", null);
        eq("eye", SettingsSections.icon(eye, "显示/隐藏按钮", null, true));
        eq("eye-off", SettingsSections.icon(eye, "显示/隐藏按钮", null, false));
        eq("docked", SettingsSections.icon(mode, "主机模式", "各游戏默认（多数为底座模式）", null));
        eq("upscale", SettingsSections.icon(SettingsSections.place("超分缩放", null), "超分缩放", "FSR", null));
        eq("null", String.valueOf(SettingsSections.icon(SettingsSections.place("Not in the table", null), "Not in the table", "On", null)));
        yes(SettingsSections.followsValue("交换主副屏") && !SettingsSections.followsValue("超分缩放"), "followsValue");
        yes(!SettingsSections.summary(SettingsSections.section("screens"), DeviceScreens.Kind.PHONE).contains("双屏"), "one screen summary");
        eq("[副屏, 副屏伴侣, 电视与显示器, 显示设置, 更多]", SettingsSections.groupOrder(SettingsSections.section("screens")));
        eq("screens/副屏伴侣", SettingsSections.place("伴侣同屏并排显示", null));
        eq("screens/副屏伴侣", SettingsSections.place("电视上显示伴侣", null));
        eq("screens/副屏伴侣", SettingsSections.place("双屏伴侣", null));
        eq("screens/电视与显示器", SettingsSections.place("电视与显示器", null));
        eq("beside", SettingsSections.icon(SettingsSections.place("伴侣同屏并排显示", null), "伴侣同屏并排显示", "已开启", true));
        eq("screen-landscape", SettingsSections.icon(SettingsSections.place("伴侣同屏并排显示", null), "伴侣同屏并排显示", "已关闭", false));
        eq("tv-companion", SettingsSections.icon(SettingsSections.place("电视上显示伴侣", null), "电视上显示伴侣", "已开启", true));
        eq("tv", SettingsSections.icon(SettingsSections.place("电视上显示伴侣", null), "电视上显示伴侣", "已关闭", false));

        System.out.println("ok " + n);
    }
}
