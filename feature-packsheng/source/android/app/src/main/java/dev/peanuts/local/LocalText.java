package dev.peanuts.local;

/**
 * Peanuts Local's texts (CONTRACT C8, DESIGN 6, the canvas boards P1 to P10, T3 and T4), in one place for the Play together sheet, its pages, the rooms list and
 * the in-game Players tab. Where the shown words differ from the reach sentence's, the shown ones are used. Plain Java: LocalTextJvmTest.
 */
public final class LocalText {
    private LocalText() {}

    public static final String PLAY_TOGETHER = "一起游玩";
    /** The game page's tile (GamePage), after the game's areas, and what the bottom screen says about it */
    public static final String TILE = "Peanuts 本地联机", TILE_LINE = "在同一 Wi-Fi 下一起游玩",
            TILE_TEXT = "与同一 Wi-Fi 下的玩家联机游玩此游戏：可以创建房间，或加入附近的房间。每台设备各自运行自己的游戏副本与存档。";
    public static final String HOST = "创建房间", HOST_LINE = "同一 Wi-Fi 下的其他玩家可加入你";
    public static final String JOIN = "加入房间";
    public static final String START = "启动游戏";
    public static final String IN_GAME = "请在游戏内打开本地联机功能，其他玩家将在各自设备上的 Peanuts 中加入。";
    public static final String NO_ROOMS = "当前 Wi-Fi 下暂无房间";
    public static final String HOTSPOT = "部分 Wi-Fi 网络会隔离设备（访客网络和公共网络常见此问题）。此时可使用手机热点：一名玩家开启热点，其他玩家连接该热点即可。";
    public static final String REACH = "双方设备需要连接到同一个 Wi-Fi。部分 Wi-Fi 网络会隔离设备（访客网络常见），使用手机热点通常可以正常联机。";
    public static final String UNREACHABLE = "无法连接到房间。" + REACH;
    public static final String FULL = "房间已满（8 名玩家）。";
    public static final String REMOVED = "已被房主移除。";

    /** A room of the list that cannot be reached */
    public static String unreachable(String hostName) { return "无法连接到" + room(hostName); }

    /** "Lena 的房间" */
    public static String room(String hostName) { return hostName + " 的房间"; }

    // ---- P1: the sheet ----

    /** Under the sheet's title */
    public static String where(String game) { return game + "，当前 Wi-Fi"; }

    public static final String READY_NOTE = "每台设备都需要准备好游戏和各自的存档。联网联机功能将在后续推出。";
    public static final String LINK_PLAY = "从此处启动游戏时，“联机游玩”设置将保持关闭。";
    public static final String CLOSE = "关闭", BACK = "返回", TRY_AGAIN = "重试";

    /** The Join row's line: this title's rooms on the network (RoomBrowser.nearby), null for none */
    public static String nearby(int rooms) { return rooms <= 0 ? null : "附近有 " + rooms + " 个房间"; }

    // ---- P2 and T4: Host a room ----

    public static final String ROOM_CODE = "房间码";
    public static final String CODE_LINE = "其他玩家可在“加入房间”中选择你的房间，或输入此房间码，仅限同一 Wi-Fi。";
    public static final String CODE_LINE_WIDE = "其他玩家可在“加入房间”中选择你的房间，或输入此房间码。";
    public static final String YOUR_NAME = "你的名称", CHANGE = "更改", RENAME = "重命名";
    public static final String GAME_VERSION = "游戏版本", MODS = "Mod", PLAYERS = "玩家人数", UP_TO = "最多 8 人";
    public static final String SAME_NEEDED = "其他玩家需要相同的游戏版本与相同的 Mod。";
    public static final String READY_TO_HOST = "准备创建房间";
    public static final String KEEP_ON = "其他人游玩期间请保持屏幕常亮。此游戏停止时，所有玩家的房间都会关闭。";

    /** "地址 " and the host's LAN address (small, under the code) */
    public static String address(String host) { return "地址 " + host; }

    /** The mods and cheats on for a start */
    public static String modsOn(int n) { return n <= 0 ? "未开启" : "已开启 " + n + " 项"; }

    /**
     * How a game names its local play, for the steps: {its short name, the mode, where the player's name shows}, e.g. {"Mario Kart", "Wireless Play",
     * "race"} (LdnGames.play); null: the general words
     */
    private static String mode(String[] play) { return play == null ? "本地联机功能" : play[1]; }

    /** P2: what the host does after Start game */
    public static String hostSteps(String[] play) {
        return "游戏启动后，请打开本地联机功能。" + (play == null ? "" : "在 " + play[0] + " 中选择：" + play[1] + "。")
                + "游戏运行期间房间会一直保持开启。如果此屏幕熄灭，所有玩家都将退出房间。";
    }

    /** T4: the same beside the code on a wide screen */
    public static String hostNow(String[] play) {
        return "游戏启动后，请打开" + mode(play) + "并创建房间。游戏开始运行后，其他玩家即可在 Peanuts 中看到房间。";
    }

    // ---- P3, P4 and T3: Join a room ----

    public static final String JOIN_SUB = "同一 Wi-Fi 下的房间";
    public static final String OTHER_GAMES = "其他游戏";
    public static final String LOOKING = "正在搜索更多房间";
    public static final String CODE_FIELD = "房间码或地址";
    public static final String CODE_HINT = "房主可在“创建房间”页面及游戏内侧边栏查看房间码。";
    public static final String JOIN_BUTTON = "加入", CODE_BUTTON = "通过房间码或地址加入", CODE_SHORT = "房间码";
    public static final String NOT_OPEN = "房间尚未开启";

    /** Under "No rooms on this Wi-Fi yet" */
    public static String empty(String game) { return "当同一 Wi-Fi 下有人创建《" + game + "》的房间时，房间会显示在这里。"; }

    /** A room's players */
    public static String players(int count, int max) { return max <= 0 ? NOT_OPEN : count + " / " + max + " 名玩家"; }

    /** The list's state for another version */
    public static String otherVersion(String theirs, String ours) {
        return theirs != null && ours != null && !theirs.equals(ours) ? "版本不同：" + theirs + "，你的版本：" + ours : "版本不同";
    }

    /** Why a room of the list cannot be joined, for its tap (P6): what stands in the way, and what to do */
    public static final class Why {
        public final String title, text;
        public final boolean again;   // a failed reach: Try again
        Why(String title, String text, boolean again) { this.title = title; this.text = text; this.again = again; }
    }

    /**
     * The explanation of a room's state.
     */
    public static Why why(RoomCompat compat, String host, String game, boolean inLibrary, boolean built, String theirs, String ours, int count, int max,
                          boolean newer) {
        String room = room(host), what = game != null ? game : "此游戏";
        switch (compat) {
            case OTHER_PROTOCOL:
                return newer ? new Why(room + "需要更新的 Peanuts 版本", "请在此设备上更新 Peanuts 后再加入。", false)
                        : new Why(room + "运行着较旧的 Peanuts 版本", "房主需要先更新 Peanuts。", false);
            case OTHER_GAME:
                if (!inLibrary) return new Why(game != null ? "你的游戏库中暂无 " + game : room + "正在游玩你没有的游戏",
                        "房间中的每位玩家都需要拥有该游戏。请将其添加到你的游戏库并构建后再加入。", false);
                if (!built) return notBuilt(room, what);
                return new Why(room + "正在游玩 " + what, "请打开《" + what + "》的“一起游玩”页面以加入此房间。", false);
            case NOT_BUILT:
                return notBuilt(room, what);
            case OTHER_VERSION: {
                boolean both = theirs != null && ours != null && !theirs.equals(ours);
                return new Why(both ? room + "游玩的是 " + theirs + " 版本" : room + "游玩的是不同版本",
                        (both ? "你的版本为 " + ours + "。" : "") + "房间中的每位玩家都需要相同版本的游戏。请在两台设备上导入相同的更新后重新构建。", false);
            }
            case OTHER_MODS:
                return new Why(room + "开启了不同的 Mod", "房间中的每位玩家都需要开启相同的 Mod 和金手指。请开启与房主相同的项，或在两台设备上全部关闭。", false);
            default:
                return max > 0 && count >= max ? new Why(room + "已满", count + " / " + max + " 名玩家。当有玩家离开时，房间会重新开放加入。",
                        false) : null;
        }
    }

    private static Why notBuilt(String room, String game) {
        return new Why("请先构建 " + game, room + "正在游玩 " + game + "。请先在其游戏页面完成构建后再加入。", false);
    }

    /** A room the probe could not reach (P6's join failed): Try again */
    public static Why unreached(String host) { return new Why(host == null ? "无法连接到房间" : unreachable(host), REACH, true); }

    // ---- P7 and T3: a room ----

    public static final String SAME_GAME = "游戏相同", READY = "已就绪", SAME_VERSION = "版本相同", SAME_MODS = "Mod 相同";
    public static final String REACHED = "已连接房间", JUST_NOW = "刚刚";
    public static final String START_AND_JOIN = "启动游戏并加入";
    public static final String CHECKED_AT_JOIN = "加入时游戏会校验版本和 Mod。";
    public static final String HERE = "在此处启动游戏。";

    /** A room joined by its code, before the list knows it */
    public static String codeRoom(String code) { return "房间 " + code; }

    /** P7's second and third steps; host: the host's name (null: a room joined by its code); me: the player's name */
    public static String[] joinSteps(String[] play, String host, String me) {
        String where = play == null ? "游戏" : play[2];
        return new String[] {
            HERE,
            (play == null ? "在游戏内打开本地联机功能" : "在 " + play[0] + " 中打开 " + play[1]) + "并搜索房间。",
            "选择" + (host == null ? "房主" : host) + " 的会话。你在" + where + "中的名称为 " + me + "。"};
    }

    /** T3: the same in one sentence beside the list */
    public static String joinNow(String[] play, String host) {
        return "游戏启动后，打开" + mode(play) + "并选择" + (host == null ? "房主" : host) + " 的会话。";
    }

    // ---- P10: Play without Wi-Fi ----

    public static final String NO_WIFI_TITLE = "无 Wi-Fi 时游玩";
    public static final String NO_WIFI_INTRO = "在列车上或朋友家聚会时：由一部手机开启个人热点，其他设备连接该热点即可。全程不消耗互联网流量。";
    public static final String[][] NO_WIFI_STEPS = {
        {"一名玩家开启个人热点", "前往系统设置，进入网络设置，打开热点。可以关闭移动数据。"},
        {"其余玩家连接该热点", "像连接普通 Wi-Fi 一样，输入热点名称与密码即可。"},
        {"任意一人创建房间", "开启热点的手机或其他设备均可。若列表未显示房间，输入房间码即可加入。"}};
    public static final String NO_WIFI_NOTE = "开启热点会增加耗电。如果房主手机同时作为热点，建议在长时间游玩时接通电源。";
}
