package dev.peanuts.ui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 游戏详情页的功能区域定义与设置行分配表（纯 Java：GameAreasJvmTest 在 JVM 上运行测试）。
 * 请勿在本文件字符串中出现中点或破折号字面量。
 */
public final class GameAreas {
    private GameAreas() {}

    public static final String GRAPHICS = "graphics", MODS = "mods", SAVES = "saves", OPTIONS = "options", CONTROLS = "controls", COMPANION = "companion",
            BUILD = "build", FILES = "files", HELP = "help", ADVANCED = "advanced", AMIIBO = "amiibo";
    public static final String MORE = "更多";

    public static final class Area {
        public final String key, label, icon, line;
        Area(String key, String label, String icon, String line) { this.key = key; this.label = label; this.icon = icon; this.line = line; }
    }

    public static final List<Area> ALL = Collections.unmodifiableList(Arrays.asList(
            new Area(GRAPHICS, "图形", "picture", "调整画面绘制与帧率上限。未单独配置的项沿用全局设置。"),
            new Area(MODS, "模组与金手指", "mods", "管理本机添加的金手指与模组。金手指可实时生效，模组将在下次启动时生效。"),
            new Area(SAVES, "存档", "saves", "管理游戏存档：备份、还原、导入或复制到其他用户。"),
            new Area(OPTIONS, "游戏选项", "game", "游戏专属开关与语言设置。大多数更改将在下次启动时生效。"),
            new Area(CONTROLS, "控制", "controller", "设置本游戏的震动、按键映射、虚拟按键与体感灵敏度。未设置项沿用全局设置。"),
            new Area(AMIIBO, "amiibo", "amiibo", "查看你添加的 amiibo 以及本游戏读取过的数据或导入新文件。"),
            new Area(COMPANION, "副屏伴侣", "companion", "专为本游戏打造的副屏交互界面，以及游戏期间副屏显示内容。"),
            new Area(BUILD, "构建", "build", "根据游戏文件构建运行包：本体、更新、DLC、保存路径与耗时。"),
            new Area(FILES, "文件", "storage", "查看游戏内容组成、数据包导出导入、目录位置与桌面快捷方式。"),
            new Area(HELP, "帮助", "info", "查看游玩时长、分享最新运行或构建日志，以及查看包体详情。"),
            new Area(ADVANCED, "高级", "settings", "供测试与故障排查使用。各开关默认处于自动状态。")));

    public static Area area(String key) {
        for (Area a : ALL) if (a.key.equals(key)) return a;
        return null;
    }

    public static String step(List<String> shown, String key, int delta) {
        if (shown.isEmpty()) return key;
        int i = shown.indexOf(key);
        if (i < 0) return shown.get(0);
        return shown.get(Math.floorMod(i + delta, shown.size()));
    }

    public static final class Place {
        public final String area, group, icon;
        public final int order;
        Place(String area, String group, String icon, int order) { this.area = area; this.group = group; this.icon = icon; this.order = order; }
        @Override public String toString() { return area + "/" + group + "/" + icon; }
    }

    private static final Map<String, Place> ROWS = new HashMap<>();
    private static final List<String> GROUP_ORDER = new ArrayList<>();

    private static void group(String area, String group, String... titlesAndIcons) {
        GROUP_ORDER.add(area + "/" + group);
        for (int i = 0; i < titlesAndIcons.length; i += 2) ROWS.put(titlesAndIcons[i], new Place(area, group, titlesAndIcons[i + 1], i / 2));
    }

    static {
        group(GRAPHICS, "驱动", "GPU 驱动", "driver");
        group(GRAPHICS, "画面", "分辨率", "resolution", "窗口", "window", "3D 场景", "scene", "缩放画质", "pie", "画面质量", "quality",
                "主机模式", "docked", "分辨率缩放", "scale", "超分缩放", "upscale", "动态清晰度", "clarity", "锐度", "contrast",
                "时域锐度", "contrast", "FSR 锐度", "contrast", "CRT 滤镜", "crt", "显示方式", "display", "画面比例", "aspect");
        group(GRAPHICS, "速度", "帧率上限", "gauge", "锁定 60 帧", "lock", "全速运行", "fast-forward", "动态分辨率", "dynamic", "帧生成", "frame-gen");
        group(OPTIONS, "游戏选项", "Switch 2 版", "cartridge", "完整植被", "leaf", "关闭隐藏图层", "layers", "金手指", "mods",
                "金手指文件", "folder", "联机游玩", "link", "游戏语言", "language", "主机时间", "sun", "amiibo", "amiibo");
        group(CONTROLS, "控制", "震动", "rumble", "按键映射", "buttons", "屏幕虚拟按键", "touch-controls", "体感灵敏度", "aim");
        group(COMPANION, "副屏伴侣", "双屏伴侣", "companion", "从文件安装", "pack-in", "副屏显示", "screens-cover");
        group(SAVES, "存档", "备份存档", "save-up", "还原存档", "history", "导入存档", "save-down", "复制到其他用户", "users",
                "删除存档", "trash");
        group(BUILD, "准备", "重新准备", "prism", "正在准备", "hourglass");
        group(FILES, "数据包", "导出数据包…", "pack-out", "导入数据包…", "pack-in");
        group(FILES, "本机", "文件目录", "folder", "添加到主屏幕", "shortcut");
        group(HELP, "帮助", "已游玩", "clock", "分享日志…", "share", "分享日志", "share", "分享构建日志", "log-build");
        group(ADVANCED, "高级", "GPU 计时", "timing", "实例化绘制", "copies", "经典渲染通道", "passes", "后台管线编译", "pipeline",
                "内存节省模式", "memory", "使用大核", "cores", "切回时暂停", "pause", "高级开关", "search", "额外环境变量", "terminal");
    }

    private static final Map<String, String> HEADINGS = new HashMap<>();
    static {
        for (String h : new String[] {"画面", "速度", "picture", "speed"}) HEADINGS.put(h, GRAPHICS);
        for (String h : new String[] {"游戏选项", "模组与金手指", "模组", "game options", "mods & cheats", "mods"}) HEADINGS.put(h, OPTIONS);
        HEADINGS.put("控制", CONTROLS);
        HEADINGS.put("controls", CONTROLS);
        HEADINGS.put("副屏伴侣", COMPANION);
        HEADINGS.put("companion", COMPANION);
        HEADINGS.put("高级", ADVANCED);
        HEADINGS.put("advanced", ADVANCED);
        HEADINGS.put("所属用户", SAVES);
        HEADINGS.put("whose save", SAVES);
        HEADINGS.put("存档", SAVES);
        HEADINGS.put("saves", SAVES);
        for (String h : new String[] {"游戏文件", "数据包", "game files", "pack"}) HEADINGS.put(h, FILES);
        HEADINGS.put("更多", HELP);
        HEADINGS.put("more", HELP);
    }

    private static final Map<String, String> OPTION_EMOJI = new HashMap<>();
    static {
        OPTION_EMOJI.put("🔭", "resolution");
        OPTION_EMOJI.put("🧠", "memory");
        OPTION_EMOJI.put("⏩", "fast-forward");
        OPTION_EMOJI.put("🎚️", "settings");
    }

    public static Place place(String title, String heading, String emoji) {
        Place p = title == null ? null : ROWS.get(title.trim());
        if (p != null) return p;
        String area = heading == null ? null : HEADINGS.get(heading.trim().toLowerCase(Locale.ROOT));
        if (area == null) area = OPTIONS;
        String icon = emoji == null ? null : OPTION_EMOJI.get(emoji.trim());
        if (area.equals(OPTIONS) && icon != null) return new Place(OPTIONS, "游戏选项", icon, 2);
        return new Place(area, MORE, null, 1000);
    }

    public static List<String> groups(String area) {
        List<String> out = new ArrayList<>();
        for (String g : GROUP_ORDER) if (g.startsWith(area + "/")) out.add(g.substring(area.length() + 1));
        out.add(MORE);
        return out;
    }

    static final String[][] BY_VALUE = {
            {"主机模式", "底座模式", "docked", "掌机模式", "console"},
            {"副屏显示", "已开启", "screens-cover", "已关闭", "screens-android"}};

    public static String icon(Place p, String title, CharSequence value, Boolean on) {
        if (p == null) return null;
        for (String[] r : BY_VALUE) {
            if (!r[0].equals(title)) continue;
            String v = on != null ? (on ? "on" : "off") : value == null ? "" : value.toString().trim();
            for (int i = 1; i + 1 < r.length; i += 2) if (v.regionMatches(true, 0, r[i], 0, r[i].length())) return r[i + 1];
        }
        return p.icon;
    }

    public static String shortValue(CharSequence v) {
        if (v == null) return null;
        String s = v.toString().trim();
        int cut = s.length();
        for (String c : new String[] {" (", "（", "：", ": ", "；", "; ", "。", ". ", " " + (char) 0xB7 + " "}) { int i = s.indexOf(c); if (i > 0 && i < cut) cut = i; }
        s = s.substring(0, cut).trim();
        if (s.length() > 28) s = s.substring(0, 27).trim() + "…";
        return s.isEmpty() ? null : s;
    }

    public static String line(String... values) {
        List<String> out = new ArrayList<>();
        for (String v : values) if (v != null && !v.trim().isEmpty() && !out.contains(v.trim())) out.add(v.trim());
        return String.join("，", out);
    }

    static java.util.Set<String> titles() { return ROWS.keySet(); }
}
