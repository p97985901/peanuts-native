package dev.peanuts.ui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 设置页的十个分区及各行分组与图标映射（纯 Java，SettingsSectionsJvmTest 在 JVM 上运行测试）。
 * 请勿在本文件字符串中添加 ·、•、 - 、–、—、! 或 emoji。
 */
public final class SettingsSections {
    private SettingsSections() {}

    /** 设置行定义：行标题与图标名（pi_* 资源名） */
    public static final class Row {
        public final String title, icon;
        Row(String title, String icon) { this.title = title; this.icon = icon; }
    }

    /** 卡片分组：组标题及所包含的行 */
    public static final class Group {
        public final String label;
        public final List<Row> rows;
        Group(String label, Row... rows) { this.label = label; this.rows = Collections.unmodifiableList(java.util.Arrays.asList(rows)); }
    }

    /** 左侧栏或抽屉中的单个分区 */
    public static final class Section {
        public final String key, label, icon, line;
        public final List<Group> groups;
        Section(String key, String label, String icon, String line, Group... groups) {
            this.key = key; this.label = label; this.icon = icon; this.line = line;
            this.groups = Collections.unmodifiableList(java.util.Arrays.asList(groups));
        }
    }

    /** 设置行归属位置：所属分区、分组标题及图标（未收录行使用“更多”且 icon 为 null） */
    public static final class Place {
        public final Section section;
        public final String group;
        public final String icon;
        Place(Section s, String group, String icon) { section = s; this.group = group; this.icon = icon; }
        @Override public String toString() { return section.key + "/" + group; }
    }

    public static final String MORE = "更多";
    private static final String DEFAULTS = "适用于所有游戏，单个游戏自身设置优先。";

    private static Row r(String title, String icon) { return new Row(title, icon); }

    public static final List<Section> ALL = Collections.unmodifiableList(java.util.Arrays.asList(
            new Section("library", "游戏库", "library", "应用查找游戏的位置、所占空间与游玩时间。",
                    new Group("文件夹", r("游戏文件夹", "folder-games"), r("更新与 DLC 文件夹", "addons"), r("构建文件夹", "folder-build"), r("前端图片文件夹", "picture"), r("前端导出文件夹", "external"), r("添加文件夹", "add"),
                            r("文件目录", "folder"), r("重新扫描", "search")),
                    new Group("构建", r("仅在充电时构建", "battery"), r("夜间自动构建", "sleep")),
                    new Group("存储空间", r("直接加载 NSP / XCI", "storage"), r("释放空间", "trash"), r("存储清理", "storage")),
                    new Group("游玩时间", r("累计游玩", "clock"))),
            new Section("console", "主机", "console", "模拟主机运行所需配置：密钥、固件与时钟。",
                    new Group("密钥与固件", r("密钥", "key"), r("固件", "firmware")),
                    new Group("时钟", r("主机时间", "clock"))),
            new Section("graphics", "图形", "driver", DEFAULTS,
                    new Group("驱动", r("GPU 驱动", "driver")),
                    new Group("画面", r("主机模式", "docked"), r("分辨率", "resolution"), r("分辨率缩放", "scale"), r("超分缩放", "upscale"),
                            r("FSR 锐度", "contrast"), r("CRT 滤镜", "crt"), r("副屏应用 CRT 滤镜", "crt"), r("动态分辨率", "dynamic")),
                    new Group("性能", r("帧率上限", "gauge"), r("帧生成", "frame-gen"), r("使用大核", "cores"), r("性能监控浮窗", "list"))),
            new Section("controls", "控制", "controller", DEFAULTS,
                    new Group("按键", r("按键映射", "buttons")),
                    new Group("触控", r("屏幕虚拟按键", "touch-controls"), r("显示/隐藏按钮", "eye")),
                    new Group("手柄", r("手柄呼出游戏内面板", "controller"), r("快捷菜单按键", "menu"), r("震动", "rumble"))),
            new Section("screens", "屏幕", "companion", "各屏幕显示内容、副屏伴侣位置及屏幕常亮设置。",
                    new Group("副屏", r("副屏显示", "companion"), r("无伴侣游戏副屏显示", "screens-cover"), r("交换主副屏", "swap-off")),
                    new Group("副屏伴侣", r("伴侣同屏并排显示", "beside"), r("电视上显示伴侣", "tv-companion"), r("双屏伴侣", "companion")),
                    new Group("电视与显示器", r("电视与显示器", "tv")),
                    new Group("显示设置", r("屏幕旋转", "screen-landscape"), r("准备游戏时保持屏幕常亮", "awake"))),
            new Section("users", "用户", "user", "玩家档案以及游戏可使用的 Mii 与 amiibo。",
                    new Group("用户档案", r("用户档案", "user")),
                    new Group("Mii 形象", r("Mii 形象", "mii")),
                    new Group("amiibo", r("amiibo", "amiibo"), r("amiibo 图像", "amiibo"))),
            new Section("app", "应用", "settings", "应用外观、交互反馈、弹窗、游戏内面板与更新设置。",
                    new Group("外观", r("主页视图", "library"), r("主题", "contrast")),
                    new Group("触感与音效", r("触觉反馈", "haptics"), r("动画效果", "motion"), r("界面音效", "sound")),
                    new Group("弹窗通知", r("弹窗通知", "info"), r("弹窗位置", "aim"), r("弹窗停留时间", "clock"), r("弹窗大小", "scale"),
                            r("同时显示数量", "layers"), r("弹窗音效", "sound")),
                    new Group("游戏内面板", r("模组标签页", "mods")),
                    new Group("更新", r("应用更新", "download"), r("检查更新", "update"), r("更新日志", "log"), r("测试版更新", "update"), r("构建套件", "kit"), r("模组套件", "kit")),
                    new Group("更多体验", r("纯净体验", "peanut"), r("启动画面", "play"), r("着色器准备提示", "hourglass"),
                            r("显卡驱动提示", "driver"), r("允许与其他应用同时发声", "audio"))),
            new Section("help", "帮助", "info", "设备兼容性检测、日志分享与常见问题解答。",
                    new Group("设备检测", r("兼容性检查", "check"), r("图形自检", "self-test")),
                    new Group("问题与日志", r("常见问题", "question"), r("分享日志", "share"))),
            new Section("developer", "开发者", "developer", "供测试与 adb 调试使用。除非有排查需求，建议保持默认。",
                    new Group("调试选项", r("高级开关", "settings"), r("测试人员设置", "flask"), r("ADB 调试控制", "usb"), r("开发者视图", "terminal"))),
            new Section("about", "关于", "peanut", "应用版本信息、内置兼容游戏列表与致谢信息。")));

    /** 平板磁贴视图使用的各分区简介 */
    private static final String[][] SUMMARY = {
            {"library", "游戏、更新与 DLC 文件夹、构建队列、存储空间与游玩时间"}, {"console", "密钥、固件与主机时钟"},
            {"graphics", "GPU 驱动、画面设置与性能参数"}, {"controls", "按键映射、触控操作与手柄选项"},
            {"screens", "双屏控制、副屏伴侣、外接电视、屏幕旋转与常亮设置"}, {"users", "用户档案、Mii 形象与 amiibo"},
            {"app", "主页视图、主题、震动、动画、音效、弹窗、游戏内面板、更新、纯净体验与混音"},
            {"help", "兼容性检查、图形自检、分享日志与常见问题"}, {"developer", "高级开关、测试人员设置、ADB 控制与开发者视图"},
            {"about", "应用信息、兼容游戏、鸣谢、许可与已剥开的花生数"}};

    public static String summary(Section s, DeviceScreens.Kind kind) {
        if (s.key.equals("screens") && kind != DeviceScreens.Kind.TWO_SCREENS) return "副屏伴侣同屏并排、外接电视、屏幕旋转与常亮设置";
        for (String[] x : SUMMARY) if (x[0].equals(s.key)) return x[1];
        return s.line;
    }

    public static String icon(Section s, DeviceScreens.Kind kind) {
        return s.key.equals("screens") ? kind.icon : s.icon;
    }

    /**
     * 图标随当前设置值变化的行：首项为行标题，其后为（值前缀, 图标名）对（带开关的行使用 "on" 和 "off"）。
     */
    static final String[][] BY_VALUE = {
            {"副屏显示", "已开启", "companion", "已关闭", "screens-android"},
            {"无伴侣游戏副屏显示", "游戏封面", "screens-cover", "性能统计", "gauge", "Android", "screens-android", "需先开启", "screens-android"},
            {"交换主副屏", "已开启", "swap-on", "已关闭", "swap-off"},
            {"伴侣同屏并排显示", "on", "beside", "off", "screen-landscape"},
            {"电视上显示伴侣", "on", "tv-companion", "off", "tv"},
            {"屏幕旋转", "自动", "screen-rotate", "横屏", "screen-landscape"},
            {"准备游戏时保持屏幕常亮", "on", "awake", "off", "sleep"},
            {"主机模式", "底座模式", "docked", "掌机模式", "console"},
            {"显示/隐藏按钮", "on", "eye", "off", "eye-off"}};

    public static boolean followsValue(String title) {
        for (String[] r : BY_VALUE) if (r[0].equals(title)) return true;
        return false;
    }

    public static String icon(Place p, String title, CharSequence value, Boolean on) {
        for (String[] r : BY_VALUE) {
            if (!r[0].equals(title)) continue;
            String now = on != null ? (on ? "on" : "off") : value == null ? "" : value.toString();
            for (int i = 1; i + 1 < r.length; i += 2) if (startsWord(now, r[i])) return r[i + 1];
        }
        return p == null ? null : p.icon;
    }

    private static boolean startsWord(String s, String start) {
        return s.startsWith(start) && (s.length() == start.length() || !Character.isLetter(s.charAt(start.length())));
    }

    /** 上游原单长页及旧版本中英文标题到各分区的映射（供未收录行及 ctl 命令使用） */
    private static final String[][] HEADINGS = {
            {"游戏库", "library"}, {"Library", "library"},
            {"更新", "app"}, {"Updates", "app"},
            {"显示", "screens"}, {"Display", "screens"},
            {"控制", "controls"}, {"Controls", "controls"},
            {"性能与画面", "graphics"}, {"Performance and picture", "graphics"},
            {"游戏默认设置", "graphics"}, {"Game defaults", "graphics"},
            {"系统", "console"}, {"System", "console"},
            {"帮助", "help"}, {"Help", "help"},
            {"关于", "about"}, {"About", "about"}};

    public static Section section(String key) {
        for (Section s : ALL) if (s.key.equals(key)) return s;
        return null;
    }

    public static Place place(String title, String heading) {
        for (Section s : ALL) for (Group g : s.groups) for (Row r : g.rows) if (r.title.equals(title)) return new Place(s, g.label, r.icon);
        return new Place(ofHeading(heading), MORE, null);
    }

    static Section ofHeading(String heading) {
        if (heading != null) for (String[] h : HEADINGS) if (h[0].equalsIgnoreCase(heading.trim())) return section(h[1]);
        return section("app");
    }

    public static Place find(String name) {
        if (name == null) return null;
        String n = name.trim();
        for (Section s : ALL) if (s.label.equalsIgnoreCase(n) || s.key.equalsIgnoreCase(n)) return new Place(s, null, s.icon);
        for (Section s : ALL) for (Group g : s.groups) if (g.label.equalsIgnoreCase(n)) return new Place(s, g.label, s.icon);
        for (String[] h : HEADINGS) if (h[0].equalsIgnoreCase(n)) return new Place(section(h[1]), null, null);
        return null;
    }

    public static List<String> names() {
        List<String> out = new ArrayList<>();
        for (Section s : ALL) out.add(s.label);
        return out;
    }

    public static List<String> groupOrder(Section s) {
        List<String> out = new ArrayList<>();
        for (Group g : s.groups) out.add(g.label);
        out.add(MORE);
        return out;
    }

    public static int order(Section s, String group, String title) {
        for (Group g : s.groups) if (g.label.equals(group)) for (int i = 0; i < g.rows.size(); i++) if (g.rows.get(i).title.equals(title)) return i;
        return Integer.MAX_VALUE;
    }
}
