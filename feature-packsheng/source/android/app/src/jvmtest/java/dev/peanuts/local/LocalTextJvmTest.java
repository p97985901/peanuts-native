// PEANUTS: a test of the fork's own classes (Peanuts Local: the words of the Play together sheet and its pages)
package dev.peanuts.local;

/** LocalText on the JVM (no argument; prints "ok" or throws): the canvas boards' words, and which explanation each room's state gets */
public final class LocalTextJvmTest {
    private static void eq(Object got, Object want, String what) {
        if (got == null ? want != null : !got.equals(want)) throw new AssertionError(what + ": got " + got + ", want " + want);
    }

    private static final String MK8D = "0100152000022000";

    public static void main(String[] args) {
        LdnGames.profile = id -> MK8D.equals(id) ? "tested Mario Kart|Wireless Play|race" : "";   // its game.tsv local_play row (test_local_ldn_games.py checks it)
        String[] mk = LdnGames.play(MK8D);

        // P1: the sheet
        eq(LocalText.where("Mario Kart 8 Deluxe"), "Mario Kart 8 Deluxe，当前 Wi-Fi", "under the title");
        eq(LocalText.HOST_LINE, "同一 Wi-Fi 下的其他玩家可加入你", "the Host row's line (P1)");
        eq(LocalText.nearby(0), null, "no room: no line");
        eq(LocalText.nearby(1), "附近有 1 个房间", "one room");
        eq(LocalText.nearby(3), "附近有 3 个房间", "rooms");
        eq(LocalText.READY_NOTE, "每台设备都需要准备好游戏和各自的存档。联网联机功能将在后续推出。", "P1's sentence");

        // P2 and T4: Host a room
        eq(LocalText.modsOn(0), "未开启", "no mods");
        eq(LocalText.modsOn(2), "已开启 2 项", "two on");
        eq(LocalText.hostSteps(mk), "游戏启动后，请打开本地联机功能。在 Mario Kart 中选择：Wireless Play。游戏运行期间房间会一直保持开启。如果此屏幕熄灭，所有玩家都将退出房间。", "P2's steps, Mario Kart");
        eq(LocalText.hostSteps(null), "游戏启动后，请打开本地联机功能。游戏运行期间房间会一直保持开启。如果此屏幕熄灭，所有玩家都将退出房间。", "P2's steps, any other game");
        eq(LocalText.hostNow(mk), "游戏启动后，请打开Wireless Play并创建房间。游戏开始运行后，其他玩家即可在 Peanuts 中看到房间。", "T4");
        eq(LocalText.hostNow(null), "游戏启动后，请打开本地联机功能并创建房间。游戏开始运行后，其他玩家即可在 Peanuts 中看到房间。", "T4, other");
        eq(LocalText.address("a.b"), "地址 a.b", "the address line");

        // P3, P4 and T3: Join a room
        eq(LocalText.players(2, 8), "2 / 8 名玩家", "players");
        eq(LocalText.players(0, 0), "房间尚未开启", "a room the game has not opened");
        eq(LocalText.otherVersion("4.0.0", "4.0.1"), "版本不同：4.0.0，你的版本：4.0.1", "P3 with both versions");
        eq(LocalText.otherVersion(null, "4.0.1"), "版本不同", "the host's version not known");
        eq(LocalText.otherVersion("4.0.0", null), "版本不同", "ours not known");
        eq(LocalText.otherVersion("4.0.1", "4.0.1"), "版本不同", "the same version with another build: no numbers");
        eq(LocalText.empty("Mario Kart 8 Deluxe"), "当同一 Wi-Fi 下有人创建《Mario Kart 8 Deluxe》的房间时，房间会显示在这里。", "P4's empty state");

        // P6: why a room cannot be joined
        LocalText.Why w = LocalText.why(RoomCompat.OTHER_VERSION, "Lena", "Mario Kart 8 Deluxe", true, true, "4.0.0", "4.0.1", 2, 8, false);
        eq(w.title, "Lena 的房间游玩的是 4.0.0 版本", "other version");
        eq(w.text, "你的版本为 4.0.1。房间中的每位玩家都需要相同版本的游戏。请在两台设备上导入相同的更新后重新构建。", "P6");
        eq(w.again, false, "no Try again");
        w = LocalText.why(RoomCompat.OTHER_VERSION, "Lena", null, true, true, null, "4.0.1", 2, 8, false);
        eq(w.title, "Lena 的房间游玩的是不同版本", "other version without d");
        eq(w.text.startsWith("房间中的每位玩家都需要相同版本的游戏"), true, "no numbers without d");
        w = LocalText.why(RoomCompat.OK, "Lena", null, true, true, null, null, 8, 8, false);
        eq(w.title, "Lena 的房间已满", "full");
        eq(w.text, "8 / 8 名玩家。当有玩家离开时，房间会重新开放加入。", "P6 full");
        eq(LocalText.why(RoomCompat.OK, "Lena", null, true, true, null, null, 2, 8, false), null, "a room that can be joined");
        eq(LocalText.why(RoomCompat.OK, "Lena", null, true, true, null, null, 0, 0, false), null, "a room not open yet can be joined");
        eq(LocalText.why(RoomCompat.OTHER_MODS, "Kai", null, true, true, null, null, 3, 8, false).title, "Kai 的房间开启了不同的 Mod", "other mods");
        w = LocalText.why(RoomCompat.OTHER_GAME, "Mia", "Some Game", true, false, null, null, 1, 4, false);
        eq(w.title, "请先构建 Some Game", "another game in the library, not built");
        eq(w.text, "Mia 的房间正在游玩 Some Game。请先在其游戏页面完成构建后再加入。", "build first");
        eq(LocalText.why(RoomCompat.OTHER_GAME, "Mia", "Some Game", true, true, null, null, 1, 4, false).title, "Mia 的房间正在游玩 Some Game", "another game, built");
        eq(LocalText.why(RoomCompat.OTHER_GAME, "Tim", "Some Game", false, false, null, null, 1, 4, false).title, "你的游戏库中暂无 Some Game", "not in your games");
        eq(LocalText.why(RoomCompat.OTHER_GAME, "Tim", null, false, false, null, null, 1, 4, false).title, "Tim 的房间正在游玩你没有的游戏", "unknown game");
        eq(LocalText.why(RoomCompat.NOT_BUILT, "Lena", "Mario Kart 8 Deluxe", true, false, null, null, 1, 8, false).title, "请先构建 Mario Kart 8 Deluxe",
                "this game not built");
        eq(LocalText.why(RoomCompat.OTHER_PROTOCOL, "Kai", null, false, false, null, null, 0, 0, true).title, "Kai 的房间需要更新的 Peanuts 版本", "newer protocol");
        eq(LocalText.why(RoomCompat.OTHER_PROTOCOL, "Kai", null, false, false, null, null, 0, 0, false).title, "Kai 的房间运行着较旧的 Peanuts 版本", "older protocol");
        w = LocalText.unreached("Lena");
        eq(w.title, "无法连接到Lena 的房间", "join failed");
        eq(w.text, "双方设备需要连接到同一个 Wi-Fi。部分 Wi-Fi 网络会隔离设备（访客网络常见），使用手机热点通常可以正常联机。", "P6 reach");
        eq(w.again, true, "Try again");
        eq(LocalText.unreached(null).title, "无法连接到房间", "a room by its code");
        eq(LocalText.UNREACHABLE, "无法连接到房间。" + LocalText.REACH, "the reach sentence with the shown words");

        // P7 and T3: a room
        String[] s = LocalText.joinSteps(mk, "Lena", "Mia");
        eq(s.length, 3, "three steps");
        eq(s[0], "在此处启动游戏。", "step 1");
        eq(s[1], "在 Mario Kart 中打开 Wireless Play并搜索房间。", "step 2, Mario Kart");
        eq(s[2], "选择Lena 的会话。你在race中的名称为 Mia。", "step 3, Mario Kart");
        s = LocalText.joinSteps(null, null, "Mia");
        eq(s[1], "在游戏内打开本地联机功能并搜索房间。", "step 2, any game");
        eq(s[2], "选择房主 的会话。你在游戏中的名称为 Mia。", "step 3, a room by its code");
        eq(LocalText.joinNow(mk, "Lena"), "游戏启动后，打开Wireless Play并选择Lena 的会话。", "T3");
        eq(LocalText.codeRoom("C008M"), "房间 C008M", "a room by its code");

        // P10
        eq(LocalText.NO_WIFI_STEPS.length, 3, "three steps");
        for (String[] st : LocalText.NO_WIFI_STEPS) eq(st.length, 2, "a title and a sentence");
        System.out.println("ok");
    }
}
