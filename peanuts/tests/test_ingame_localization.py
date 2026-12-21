"""Player-facing copy in the in-game menus, performance overlay and session report."""
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
JAVA = ROOT / 'android/app/src/main/java'


class InGameLocalization(unittest.TestCase):
    def test_game_menu_items_stay_source_keyed_and_intact(self):
        panel = (JAVA / 'dev/nxnative/android/InGamePanel.java').read_text(encoding='utf-8')
        rows = re.findall(r'new GameMenu\.Item\("([\w-]+)", "([^"]+)"', panel)
        self.assertEqual([title for _, title in rows], [
            'Back to the game', 'Pause the game', 'Companion', 'Arrange screens',
            'Quick menu', 'Back up the save', 'Controllers', 'Share log', 'Stop the game',
        ])
        menu = (JAVA / 'dev/peanuts/ingame/GameMenu.java').read_text(encoding='utf-8')
        self.assertIn('UiZh.text(it.title)', menu)
        self.assertIn('UiZh.text(played())', menu)
        self.assertIn('UiZh.text(it.title())', (JAVA / 'dev/peanuts/ingame/GameRows.java').read_text(encoding='utf-8'))

    def test_overlay_routing_uses_stable_item_keys(self):
        overlay = (JAVA / 'dev/nxnative/android/Overlay.java').read_text(encoding='utf-8')
        settings = (JAVA / 'dev/peanuts/overlay/HudSettings.java').read_text(encoding='utf-8')
        self.assertIn('b.setTag(R.id.overlay_item_key, it[0]);', overlay)
        self.assertIn('"throttle".equals(key)', settings)
        self.assertIn('"tag".equals(v.getTag(dev.nxnative.android.R.id.overlay_item_key))', settings)
        self.assertIn('name="overlay_item_key"', (ROOT / 'android/app/src/main/res/values/ids.xml').read_text(encoding='utf-8'))
        labels = re.findall(r'\{"(fps|throttle|gpu|cpu|battery|soc|graph|driver|tag|memory|power)", "([^"]+)"\}', overlay)
        self.assertEqual([key for key, _ in labels[:11]], [
            'fps', 'throttle', 'gpu', 'cpu', 'battery', 'soc', 'graph', 'driver', 'tag', 'memory', 'power'
        ])

    def test_requested_launcher_copy_and_game_display_names(self):
        words = (JAVA / 'dev/peanuts/ui/UiZh.java').read_text(encoding='utf-8')
        for source in ('Share a log of ', 'Newest game run', 'Newest build', 'Crashed ', 'Finished ',
                       'Off for this game', 'Play without them', 'Translating mod shaders', 'own buttons'):
            self.assertIn(f'add("{source}"', words, source)
        page_port = (JAVA / 'dev/nxnative/android/GamePagePort.java').read_text(encoding='utf-8')
        self.assertIn('f.name = dev.peanuts.GameNames.display(g.titleId, g.name);', page_port)
        names = (JAVA / 'dev/peanuts/GameNames.java').read_text(encoding='utf-8')
        self.assertIn('{"0100F2C0115B6000", "塞尔达传说 王国之泪", "The Legend of Zelda: Tears of the Kingdom"}', names)
        self.assertIn('GameNames.matches', (JAVA / 'dev/peanuts/ui/Library.java').read_text(encoding='utf-8'))
        mods = (JAVA / 'dev/peanuts/mods/ModShaders.java').read_text(encoding='utf-8')
        self.assertIn('大型模组可能需要等待一两分钟。', mods)
        self.assertNotIn('This takes a minute or two', mods)
        diagnose = (JAVA / 'dev/peanuts/settings/ModsSection.java').read_text(encoding='utf-8')
        self.assertIn('管线缓存', diagnose)
        self.assertIn('打开存储清理', diagnose)
        self.assertIn('StorageUi.dialog', diagnose)

    def test_requested_advanced_and_display_copy_is_in_dictionary(self):
        words = (JAVA / 'dev/peanuts/ui/UiZh.java').read_text(encoding='utf-8')
        required = {
            'GPU timing': 'GPU 计时', 'Instanced draws': '实例化绘制',
            'Classic render passes': '经典渲染通道', 'RAM saver': '内存节省',
            'Use fast cores': '使用快速核心', 'Mesh prepass': '网格预处理通道',
            'Memory pressure guard': '内存压力保护', 'Mesh prepass workaround': '网格预处理通道兼容方案',
            'Docked': '底座模式', 'Handheld': '掌机模式',
            'CRT (scanlines, mask, vignette)': 'CRT（扫描线、遮罩、暗角）',
            'Curved CRT (as CRT, with a curved screen)': '曲面 CRT（含扫描线、遮罩、暗角与曲面效果）',
            'Developer view': '开发者视图', 'Tester settings': '测试人员设置',
        }
        for source, translated in required.items():
            self.assertIn(f'add("{source}", "{translated}")', words, source)
        crt = (JAVA / 'dev/nxnative/android/CrtFilter.java').read_text(encoding='utf-8')
        self.assertIn('b.setText(dev.peanuts.ui.UiZh.text(MODES[i]))', crt)
        self.assertIn('add("Dot matrix (a handheld LCD\'s dots)"', words)
        self.assertIn('add("LCD3x (an LCD\'s RGB subpixels)"', words)
        for description in (
            "What the game's GPU timestamps measure: per segment lets its dynamic resolution see the real GPU time",
            'Repeated meshes drawn as one', 'Less CPU a pass on Qualcomm\'s driver',
            'Texture data in a file: needs GBs free', 'Busy threads off the small cores',
        ):
            self.assertIn(f'add("{description}"', words, description)

    def test_developer_and_companion_copy_is_localized(self):
        words = (JAVA / 'dev/peanuts/ui/UiZh.java').read_text(encoding='utf-8')
        required = (
            "Shows the rows made for testing in a game's settings: advanced resolution, Upscaler and Dynamic resolution.",
            "Shows the messages only testers need, such as an unknown switch or an ignored adb command, and the in-game menu's tool words. Off, those messages go to the log only and the in-game menu says it in plain words. On for an app installed before this version, off for a new one.",
            "Dual-screen companions are pages made for one game that show while you play, like its map, items or stats: on a second screen, beside the game or from the in-game menu. Install, update or remove them here, also from a .dsmod.zip file without the internet.",
            "On a device with one screen, while a controller is connected, the game and its companion share the screen: the game at the left or on top, the companion beside it. Arrange screens in the in-game menu moves and resizes them. Without a controller the touch controls need the whole screen, so the game keeps it.",
            "While you play on this device, a TV or monitor connected by cable or wireless shows the game's companion. With Play on the TV the game goes to the TV, and its companion stays on this device.",
        )
        for source in required:
            self.assertIn(f'add("{source}"', words, source[:48])
        comp = (JAVA / 'dev/peanuts/settings/CompanionSection.java').read_text(encoding='utf-8')
        for source in ('Installed: version ', 'Available: version ', 'Catalog not loaded. Check the connection.',
                       'Installed version ', 'Not installed: ', 'Removing the companion…'):
            self.assertIn(source, comp)
            self.assertIn(f'add("{source}"', words)

    def test_player_copy_has_translations_and_dynamic_entry_points(self):
        words = (JAVA / 'dev/peanuts/ui/UiZh.java').read_text(encoding='utf-8')
        for source, translated in (
            ('Playing for ', '已游玩 '), ('Battery target', '电池续航目标'), ('SESSION REPORT', '本次游玩报告'),
            ('Console mode', '主机模式'), ('Frame rate cap', '帧率上限'), ('1% low', '1% 低帧率'),
            ('CPU clock', 'CPU 频率'), ('Hide', '隐藏'), ('Centre', '居中'),
            ('Two menus', '双菜单'), ('One menu at the right', '右侧单菜单'),
            ('Peanuts session report', 'Peanuts 游玩报告'),
        ):
            self.assertIn(f'add("{source}", "{translated}")', words, source)
        for path, needle in (
            ('dev/peanuts/ingame/PeanutsTab.java', 'UiZh.text(Power.line(a))'),
            ('dev/nxnative/android/SidePanel.java', 'fpsNow.setText(UiZh.text(dev.peanuts.smooth.DevView.panel(act, s)))'),
            ('dev/peanuts/overlay/Hud.java', 'UiZh.text(label).toString()'),
            ('dev/peanuts/ingame/Session.java', 'return dev.peanuts.ui.UiZh.text(s).toString();'),
        ):
            self.assertIn(needle, (JAVA / path).read_text(encoding='utf-8'), path)


if __name__ == '__main__':
    unittest.main()
