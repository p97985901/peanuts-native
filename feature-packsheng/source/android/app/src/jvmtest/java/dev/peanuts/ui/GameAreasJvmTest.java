// PEANUTS: GameAreas on the JVM (peanuts/tests/test_game_page.py); prints "ok <n>" or throws
package dev.peanuts.ui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class GameAreasJvmTest {
    private static int n;

    private static void eq(Object want, Object got) {
        n++;
        if (!String.valueOf(want).equals(String.valueOf(got))) throw new AssertionError("\nwant: " + want + "\n got: " + got);
    }

    private static void yes(boolean b, String what) { n++; if (!b) throw new AssertionError(what); }

    public static void main(String[] a) {
        List<String> labels = new ArrayList<>();
        Set<String> icons = new HashSet<>();
        for (GameAreas.Area ar : GameAreas.ALL) {
            labels.add(ar.label);
            yes(ar.icon != null && !ar.icon.isEmpty(), ar.key + " has an icon");
            yes(icons.add(ar.icon), ar.key + "'s icon is its own");
            yes(ar.line != null && ar.line.endsWith("。"), ar.key + " has a line");
            yes(!ar.line.contains("·") && !ar.line.contains("—") && !ar.line.contains("–"), ar.key + "'s line has no separator glyph or dash");
            eq(ar, GameAreas.area(ar.key));
        }
        eq("[图形, 模组与金手指, 存档, 游戏选项, 控制, amiibo, 副屏伴侣, 构建, 文件, 帮助, 高级]", labels);
        eq(null, GameAreas.area("nope"));

        List<String> shown = Arrays.asList(GameAreas.GRAPHICS, GameAreas.MODS, GameAreas.SAVES, GameAreas.FILES);
        eq(GameAreas.MODS, GameAreas.step(shown, GameAreas.GRAPHICS, 1));
        eq(GameAreas.FILES, GameAreas.step(shown, GameAreas.GRAPHICS, -1));
        eq(GameAreas.GRAPHICS, GameAreas.step(shown, GameAreas.FILES, 1));
        eq(GameAreas.GRAPHICS, GameAreas.step(shown, GameAreas.HELP, 1));
        eq("x", GameAreas.step(new ArrayList<>(), "x", 1));

        eq("graphics/驱动/driver", GameAreas.place("GPU 驱动", "速度", "🎮"));
        eq("graphics/画面/upscale", GameAreas.place("超分缩放", "画面", "🔍"));
        eq("graphics/画面/scale", GameAreas.place("分辨率缩放", "画面", "🔍"));
        eq("graphics/画面/docked", GameAreas.place("主机模式", null, "📺"));
        eq("graphics/画面/display", GameAreas.place("显示方式", "画面", "📺"));
        eq("graphics/画面/crt", GameAreas.place("CRT 滤镜", "画面", "📼"));
        eq("graphics/速度/lock", GameAreas.place("锁定 60 帧", "速度", "🎯"));
        eq("controls/控制/aim", GameAreas.place("体感灵敏度", "控制", "🎯"));
        eq("options/游戏选项/cartridge", GameAreas.place("Switch 2 版", null, "🎮"));
        eq("options/游戏选项/language", GameAreas.place("游戏语言", "游戏选项", "🌐"));
        eq("options/游戏选项/sun", GameAreas.place("主机时间", "游戏选项", "🕒"));
        eq("saves/存档/save-up", GameAreas.place("备份存档", null, "💾"));
        eq("saves/存档/users", GameAreas.place("复制到其他用户", null, ""));
        eq("build/准备/prism", GameAreas.place("重新准备", "数据包", "🔁"));
        eq("build/准备/hourglass", GameAreas.place("正在准备", "数据包", "⏳"));
        eq("files/数据包/pack-out", GameAreas.place("导出数据包…", "数据包", "📦"));
        eq("files/本机/shortcut", GameAreas.place("添加到主屏幕", "更多", "🏠"));
        eq("help/帮助/clock", GameAreas.place("已游玩", "更多", "⏱️"));
        eq("help/帮助/share", GameAreas.place("分享日志…", "更多", "📨"));
        eq("advanced/高级/search", GameAreas.place("高级开关", "高级", "🛠️"));
        eq("advanced/高级/memory", GameAreas.place("内存节省模式", "高级", "💾"));
        eq("companion/副屏伴侣/companion", GameAreas.place("双屏伴侣", null, "🖥️"));
        eq("companion/副屏伴侣/pack-in", GameAreas.place("从文件安装", null, "📦"));
        eq("companion/副屏伴侣/screens-cover", GameAreas.place("副屏显示", null, "📱"));

        eq("options/游戏选项/resolution", GameAreas.place("某游戏专属开关", "游戏选项", "🔭"));
        eq("options/游戏选项/memory", GameAreas.place("扩大内存池", "游戏选项", "🧠"));
        eq("graphics/更多/null", GameAreas.place("新画面设置项", "画面", "🖼️"));
        eq("advanced/更多/null", GameAreas.place("新测试设置项", "高级", "🧪"));
        eq("files/更多/null", GameAreas.place("新数据包设置项", "数据包", "📦"));
        eq("help/更多/null", GameAreas.place("新设置项", "更多", "x"));
        eq("options/更多/null", GameAreas.place("无标题分类项", null, null));

        for (String t : GameAreas.titles()) yes(GameAreas.place(t, null, null).icon != null, t + " has an icon");

        eq("[驱动, 画面, 速度, 更多]", GameAreas.groups(GameAreas.GRAPHICS));
        eq("[数据包, 本机, 更多]", GameAreas.groups(GameAreas.FILES));
        eq("[准备, 更多]", GameAreas.groups(GameAreas.BUILD));
        eq("[更多]", GameAreas.groups(GameAreas.MODS));

        GameAreas.Place cm = GameAreas.place("主机模式", null, null);
        eq("docked", GameAreas.icon(cm, "主机模式", "底座模式（默认）", null));
        eq("console", GameAreas.icon(cm, "主机模式", "掌机模式", null));
        eq("docked", GameAreas.icon(cm, "主机模式", "其他状态", null));
        GameAreas.Place ss = GameAreas.place("副屏显示", null, null);
        eq("screens-android", GameAreas.icon(ss, "副屏显示", "已关闭：未检测到第二块屏幕", null));
        eq("screens-cover", GameAreas.icon(ss, "副屏显示", "已开启：副屏将显示伴侣", null));
        eq(null, GameAreas.icon(null, "x", null, null));

        eq("适应屏幕", GameAreas.shortValue("适应屏幕（保持比例）"));
        eq("沿用全局设置", GameAreas.shortValue("沿用全局设置：自定义（4 个按键）"));
        eq("未加载目录", GameAreas.shortValue("未加载目录。请检查网络连接。"));
        eq("不主动降至 30 fps", GameAreas.shortValue("不主动降至 30 fps；低于 60 fps 时帧间隔会较不均匀"));
        eq("手机语言", GameAreas.shortValue("手机语言 · 中文"));
        eq(null, GameAreas.shortValue("  "));
        eq(null, GameAreas.shortValue(null));
        yes(GameAreas.shortValue("这是一段非常长以至于绝对无法完整显示在磁贴上的设置说明内容").length() <= 28, "a long value is cut");
        eq("推荐，SGSR 1，30 fps", GameAreas.line("推荐", null, "SGSR 1", "", "30 fps"));
        eq("德语", GameAreas.line("德语", "德语"));
        eq("", GameAreas.line());

        System.out.println("ok " + n);
    }
}
