"""The backend notice's rules (NoticeFlow.java with android/app/src/jvmtest's NoticeFlowJvmTest): the version compare,
the frequencies (every open / N a day / once by id), the min_version gate and the priority (maintenance > update >
announcement), and the wiring (Notice fetches action=notice after login, MainActivity starts and delivers it, Auth
lives on hs.xzbbk.cn, the build tag and the HUD labels are Chinese). The JVM part is skipped without a JDK."""
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[3]
NX = REPO / 'android/app/src/main/java/dev/nxnative/android'
PEA = REPO / 'android/app/src/main/java/dev/peanuts/overlay'
SRC = NX / 'NoticeFlow.java'
TEST = REPO / 'android/app/src/jvmtest/java/dev/nxnative/android/NoticeFlowJvmTest.java'


class Wiring(unittest.TestCase):
    def test_sources(self):
        flow = SRC.read_text(encoding='utf-8')
        self.assertNotIn('import android', flow, 'NoticeFlow stays pure JDK (jvmtest compiles it alone)')
        self.assertNotIn('org.json', flow)
        notice = (NX / 'Notice.java').read_text(encoding='utf-8')
        self.assertIn('Auth.call("notice"', notice)
        self.assertIn('runOnUiThread', notice, 'the dialog comes up when the fetch lands, not on the next resume')
        self.assertIn('tok.equals(fetched)', notice, 'one fetch per session: a re-login pulls again')
        self.assertIn('optBoolean("enabled", false)', notice)
        auth = (NX / 'Auth.java').read_text(encoding='utf-8')
        self.assertIn('https://hs.xzbbk.cn/api.php?action=', auth)
        self.assertNotIn('ly.xzcqgzs.cn', auth)
        main = (NX / 'MainActivity.java').read_text(encoding='utf-8')
        self.assertIn('Notice.start(this)', main)
        self.assertGreaterEqual(main.count('Notice.start(this)'), 2, 'onCreate and every onResume: a re-login fetches')
        self.assertIn('Notice.deliver(this)', main)
        self.assertIn('static final String WIKI_URL = "https://hs.xzbbk.cn/"', main)
        prefs = (NX / 'Prefs.java').read_text(encoding='utf-8')
        self.assertIn('"星战花生 " + (id.startsWith("peanuts-native-")', prefs)
        stats = (PEA / 'FrameStats.java').read_text(encoding='utf-8')
        self.assertIn('public static String displayName(String key)', stats)
        disp = stats.split('public static String displayName(String key)', 1)[1].split('public static int batteryLevel', 1)[0]
        self.assertNotIn('case "FPS"', disp, 'FPS stays English')
        self.assertNotIn('case "GPU"', disp, 'GPU stays English')
        self.assertNotIn('case "CPU"', disp, 'CPU stays English')
        self.assertIn('case "DRV": return "驱动";', disp)
        self.assertIn('case "1%L": return "1%低帧";', disp)
        hud = (PEA / 'Hud.java').read_text(encoding='utf-8')
        self.assertIn('FrameStats.displayName(r.label)', hud)
        self.assertIn('padTo(label, lw)', hud)
        dialog = (NX / 'NoticeDialog.java').read_text(encoding='utf-8')
        self.assertIn('setJavaScriptEnabled(false)', dialog)
        self.assertIn('finishAffinity', dialog)
        self.assertIn('PadFocus.Builder', dialog, 'the dialog wears the app theme like every other alert (0.1.26)')
        self.assertIn('maintBlock', dialog, 'the block flag: back and B exit the app instead of closing')
        self.assertNotIn('0xFF0B1115', dialog, 'no hand-picked colours: the theme resources only')


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'no JDK')
class NoticeFlow(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = Path(tempfile.mkdtemp(prefix='noticeflow_'))
        subprocess.run(['javac', '-Xlint:all', '-Werror', '-encoding', 'UTF-8', '-d', str(cls.tmp / 'classes'),
                        str(SRC), str(TEST)], check=True, capture_output=True, text=True)

    @classmethod
    def tearDownClass(cls):
        shutil.rmtree(cls.tmp, ignore_errors=True)

    def test_flow(self):
        r = subprocess.run(['java', '-cp', str(self.tmp / 'classes'), 'dev.nxnative.android.NoticeFlowJvmTest'],
                           capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)


if __name__ == '__main__':
    unittest.main()
