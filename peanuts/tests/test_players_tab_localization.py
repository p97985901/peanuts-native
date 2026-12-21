"""User-visible copy contract for Peanuts Local's in-game Players tab."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
JAVA = ROOT / "android/app/src/main/java"

# Source copy -> required Simplified Chinese copy. Dynamic templates are tested below with their runtime pattern.
COPY = {
    "Ready for local play": "本地游玩已就绪",
    "Create or join a room in the game's local play.": "请在游戏内的本地联机功能中创建或加入房间。",
    "Connect to a Wi-Fi network or turn on a phone's hotspot first. Others join you there.": "请先连接 Wi-Fi 或开启手机热点，其他玩家可连接到该网络。",
    "Rooms nearby": "附近的房间",
    "No rooms on this Wi-Fi yet": "此 Wi-Fi 网络中还没有房间",
    "Everyone needs the same Wi-Fi. If a room does not show up, a phone's hotspot works.": "所有人需要连接同一 Wi-Fi。如果房间没有显示，可以使用手机热点。",
    "For a room the list does not show": "用于列表中未显示的房间",
    "Join with code or address": "使用房间码或地址加入",
    "Room code or address": "房间码或地址",
    "Type the room code or the address the host sees.": "请输入房主看到的房间码或地址。",
    "Join": "加入",
    "Cancel": "取消",
    "Playing with you": "正在与你同玩",
    "No name": "未命名",
    "Host": "房主",
    "This device": "本设备",
    "Remove": "移除",
    "You left the room.": "你已离开房间。",
    "The connection to the room ended.": "与房间的连接已断开。",
    "You closed the room.": "你已关闭房间。",
    "The host closed the room.": "房主已关闭房间。",
    "The room closed.": "房间已关闭。",
    "Removed by the host.": "已被房主移出房间。",
    "Lost the connection to the room. Is the host's screen on and on the same Wi-Fi?": "与房间的连接已断开。房主的屏幕是否亮着，并且连接了同一 Wi-Fi？",
    "Local play ended.": "本地联机已结束。",
    "In your room": "在你的房间中",
    "In the room": "在房间中",
    "Removing someone takes them out of the game's session, as if their connection dropped. They can join again.": "移除玩家会使其退出游戏会话，就像连接中断一样。对方仍可重新加入。",
    "To leave, use the game's own menu. If the host's game stops, the room closes for everyone.": "如需离开，请使用游戏内菜单。若房主停止游戏，房间将对所有人关闭。",
    "Your room code. Others type it under Join a room.": "你的房间码。其他玩家可在“加入房间”中输入。",
    "That address is not complete. It looks like 192.168.x.y.": "地址不完整，格式应类似 192.168.x.y。",
    "That code has a letter codes don't use. Check it with the host.": "房间码含有无效字母，请向房主确认。",
    "That's an online room code. Online play comes later.": "这是网络联机房间码；在线游玩功能尚未开放。",
    "Room codes have 5 to 12 characters.": "房间码长度应为 5 至 12 个字符。",
    "That isn't a room code. Check it with the host.": "这不是有效的房间码，请向房主确认。",
}


def test_players_copy_inventory_has_chinese_and_all_render_paths_use_ui_zh():
    ui = (JAVA / "dev/peanuts/ui/UiZh.java").read_text()
    tab = (JAVA / "dev/peanuts/ingame/PlayersTab.java").read_text()
    players = (JAVA / "dev/peanuts/ingame/PlayersList.java").read_text()
    local = (JAVA / "dev/peanuts/local/LocalText.java").read_text()
    code = (JAVA / "dev/peanuts/local/RoomCode.java").read_text()
    for en, zh in COPY.items():
        assert f'add("{en}", "{zh}")' in ui, f"missing translation: {en}"

    # The ready title is declared by LocalText, selected for the ready card, translated by text(),
    # and the card's accessibility description goes through the same translator.
    assert 'READY_TITLE = "Ready for local play"' in local
    assert 'why != null ? why : LocalText.READY_TITLE' in tab
    assert 'add("Ready for local play", "本地游玩已就绪")' in ui
    assert 'card.addView(text(c, title' in tab and 'UiZh.text(title + ". " + line)' in tab

    # Audit the display boundary, including room returned text, notes, dialogs and TalkBack descriptions.
    assert 't.setText(UiZh.text(s))' in tab
    assert 'UiZh.text(PlayersList.note(r))' in tab
    assert 'text(c, PlayersList.ask(w)' in tab
    for rendered in ('UiZh.text(LocalText.CODE_FIELD)', 'UiZh.text(LocalText.CODE_BUTTON)',
                     'UiZh.text(LocalText.JOIN_BUTTON)', 'UiZh.text("Cancel")',
                     'UiZh.text(title + ". " + line)', 'UiZh.text(desc)',
                     'UiZh.text(spelled + ". " + LocalText.CODE_FOR)'):
        assert rendered in tab
    assert 'text(c, state, 15' in tab
    assert 'PlayersList.heading(r)' in tab and 'PlayersList.joined(r, w, now)' in tab
    assert 'public static String state(RoomState r)' in players and 'public static String note(RoomState r)' in players
    assert 'RoomCode.joinError(text)' in tab and 'codeLine, 13' in tab
    # Player names and the room code are user-provided values/identifiers, not untranslated interface copy.
    assert 'row.setContentDescription(met.get(i))' in tab
    assert 'entry(c, initial(name), w.name()' in tab
    assert 'LocalText.codeAdded(RoomCode.encode(at.ip, at.port))' in tab
    assert 'setContentText(dev.peanuts.ui.UiZh.text(hosting))' in (JAVA / "dev/peanuts/GameHold.java").read_text()
    assert 'UiZh.text(hosting + "\\n" + PlayersList.KEEP_ON)' in (JAVA / "dev/peanuts/GameHold.java").read_text()

    # Variables are retained and arranged as Chinese phrases, not left as English concatenations.
    for template in (
        'Joined ([0-9]+) min ago', 'Joined ([0-9]+) hours ago',
        '([0-9]+) of ([0-9]+) players', "(.+)'s room",
        'Remove (.+) from the room', '(.+) was removed from the room',
        '(.+) already left the room', "Couldn't remove (.+)",
        'Room (.+) added',
    ):
        assert template in ui, f"missing dynamic translation template: {template}"
    assert '分钟前加入' in ui and '小时前加入' in ui and '位玩家' in ui


def test_english_ready_copy_is_never_passed_directly_to_a_view():
    local = (JAVA / "dev/peanuts/local/LocalText.java").read_text()
    tab = (JAVA / "dev/peanuts/ingame/PlayersTab.java").read_text()
    ui = (JAVA / "dev/peanuts/ui/UiZh.java").read_text()
    assert 'READY_TITLE = "Ready for local play"' in local
    assert 'add("Ready for local play", "本地游玩已就绪")' in ui
    assert 'LocalText.READY_TITLE' in tab
    assert 'text(c, title, 17' in tab
    assert 't.setText(UiZh.text(s))' in tab
