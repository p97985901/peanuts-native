"""F02 account notice delivery: endpoint wiring, Chinese dialog actions, safe sample defaults and pure-Java flow priority/frequency rules."""
import json
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[3]
NX = REPO / 'android/app/src/main/java/dev/nxnative/android'
FLOW = NX / 'NoticeFlow.java'
JVM = REPO / 'android/app/src/jvmtest/java/dev/nxnative/android/NoticeFlowJvmTest.java'


class Wiring(unittest.TestCase):
    def test_authenticated_fetch_and_main_activity_delivery(self):
        notice = (NX / 'Notice.java').read_text(encoding='utf-8')
        self.assertIn('Auth.call("notice"', notice)
        self.assertIn('"device_id"', notice)
        self.assertIn('"token"', notice)
        self.assertIn('optBoolean("enabled", false)', notice)
        self.assertIn('runOnUiThread', notice)
        self.assertIn('tok.equals(fetched)', notice)
        self.assertIn('pendingOpen', notice, 'open frequency gets one opportunity per app entry, not per resume')
        auth = (NX / 'Auth.java').read_text(encoding='utf-8')
        self.assertIn('https://hs.xzbbk.cn/api.php?action=', auth)
        main = (NX / 'MainActivity.java').read_text(encoding='utf-8')
        self.assertGreaterEqual(main.count('Notice.start(this)'), 2)
        self.assertIn('Notice.opened(this)', main)
        self.assertIn('Notice.deliver(this)', main)

    def test_notice_dialog_is_chinese_safe_and_enforces_blocks(self):
        dialog = (NX / 'NoticeDialog.java').read_text(encoding='utf-8')
        for text in ('停止维护', '发现新版本', '公告', '稍后', '去更新', '知道了', '我已知悉，退出应用'):
            self.assertIn(text, dialog)
        self.assertIn('setJavaScriptEnabled(false)', dialog)
        self.assertIn('maintBlock', dialog)
        self.assertIn('finishAffinity', dialog)
        self.assertIn('new dev.peanuts.ui.Sheet(a)', dialog)
        self.assertIn('PadFocus.watch(d.getWindow())', dialog)

    def test_example_config_is_disabled_and_runtime_data_is_not_checked_in(self):
        sample = json.loads((REPO / 'peanuts/server/notice.example.json').read_text(encoding='utf-8'))
        cfg = sample['notice']
        self.assertFalse(cfg['enabled'])
        self.assertFalse(cfg['update']['enabled'])
        self.assertFalse(cfg['maintenance']['enabled'])
        self.assertFalse((REPO / 'peanuts/server/notice.json').exists())


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'no JDK')
class NoticeFlow(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = Path(tempfile.mkdtemp(prefix='noticeflow_'))
        subprocess.run(['javac', '-Xlint:all', '-Werror', '-encoding', 'UTF-8', '-d', str(cls.tmp / 'classes'),
                        str(FLOW), str(JVM)], check=True, capture_output=True, text=True)

    @classmethod
    def tearDownClass(cls):
        shutil.rmtree(cls.tmp, ignore_errors=True)

    def test_flow_priority_frequency_minimum_version_and_update(self):
        r = subprocess.run(['java', '-cp', str(self.tmp / 'classes'), 'dev.nxnative.android.NoticeFlowJvmTest'],
                           capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)


if __name__ == '__main__':
    unittest.main()
