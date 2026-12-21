import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
JAVA = ROOT / 'android/app/src/main/java/dev/peanuts/online/CoopClient.java'
MENU = ROOT / 'android/app/src/main/java/dev/peanuts/ingame/CoopMenu.java'
TAB = ROOT / 'android/app/src/main/java/dev/peanuts/ingame/PlayersTab.java'

class CoopClientContract(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.client, cls.menu, cls.tab = JAVA.read_text(), MENU.read_text(), TAB.read_text()
    def test_server_and_message_vocabulary(self):
        self.assertIn('wss://hs.xzbbk.cn/ws', self.client)
        for token in ['create','join','leave','ping','state','created','joined','members','pong','error']:
            self.assertIn(token, self.client)
    def test_mailbox_contract_and_atomic_file(self):
        for field in ['coop_state.json','probe_enabled','"local"','"remotes"','"timestamp"','"yaw"','"anim"','renameTo(mailbox)']:
            self.assertIn(field, self.client)
    def test_menu_is_reachable_and_has_no_lan_controls(self):
        self.assertIn('CoopMenu.show(c)', self.tab)
        for text in ['创建房间','加入','成员','断开连接','傀儡探针','错误提示']:
            self.assertIn(text, self.menu)
        self.assertNotRegex(self.menu, r'(?i)wi-?fi|wlan|lan discovery|附近房间|本地直连')
    def test_legacy_lan_entries_are_disabled(self):
        local = (ROOT / 'android/app/src/main/java/dev/peanuts/local/PlayTogether.java').read_text()
        start = (ROOT / 'android/app/src/main/java/dev/peanuts/local/LocalStart.java').read_text()
        browse = (ROOT / 'android/app/src/main/java/dev/peanuts/ui/CardRooms.java').read_text()
        self.assertRegex(local, r'Boolean offered\([^)]*\)\s*\{\s*// Server-only co-op[^\n]*\s*return false;')
        self.assertRegex(start, r'boolean arm\([^)]*\)\s*\{\s*// Server-only co-op[^\n]*\s*return false;')
        self.assertIn('Nearby LAN room discovery is intentionally disabled', browse)
        self.assertNotIn('browser.start()', browse)
        cmake = (ROOT / 'android/host/CMakeLists.txt').read_text()
        self.assertIn('option(NX_ENABLE_LAN_COOP', cmake)
        self.assertIn('NX_ENABLE_LAN_COOP AND EXISTS', cmake)

if __name__ == '__main__': unittest.main()
