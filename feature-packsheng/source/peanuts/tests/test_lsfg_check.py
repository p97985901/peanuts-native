"""Lossless.dll PE RCDATA SPIR-V pre-validation (dev.peanuts.LsfgCheck) and launcher / per-game / in-game frame generation import UX."""
import re
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
APP = REPO / 'android/app/src'
MAIN = APP / 'main/java/dev/nxnative/android'
PEANUTS = APP / 'main/java/dev/peanuts'
LSFG_H = REPO / 'dm/gfx/vk_android/lsfg/lsfg.h'


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'no JDK')
class Jvm(unittest.TestCase):
    def test_pe_rcdata_validator(self):
        with tempfile.TemporaryDirectory(prefix='lsfgcheck_') as t:
            subprocess.run(
                ['javac', '-encoding', 'UTF-8', '-Xlint:all', '-Werror', '-d', t,
                 str(PEANUTS / 'LsfgCheck.java'), str(APP / 'jvmtest/java/dev/peanuts/LsfgCheckJvmTest.java')],
                check=True,
            )
            r = subprocess.run(['java', '-Dstdout.encoding=UTF-8', '-cp', t, 'dev.peanuts.LsfgCheckJvmTest'], capture_output=True, text=True, encoding='utf-8')
            self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
            self.assertRegex(r.stdout, r'^ok \d+')


class Wiring(unittest.TestCase):
    def test_constants_match_native_header(self):
        h = LSFG_H.read_text(encoding='utf-8')
        chk = (PEANUTS / 'LsfgCheck.java').read_text(encoding='utf-8')
        for sym, val in (('LSFG_NATIVE_FP16_OFFSET', '49'), ('LSFG_SH_MIPMAPS', '255'), ('LSFG_SH_GENERATE', '256'), ('LSFG_NMODULES', '25')):
            self.assertRegex(h, rf'\b{sym}\s*=\s*{val}\b')
        for sym, val in (('NATIVE_FP16_OFFSET', '49'), ('SH_MIPMAPS', '255'), ('SH_GENERATE', '256'), ('MODULE_FIRST', '280'), ('MODULE_LAST', '302')):
            self.assertRegex(chk, rf'\b{sym}\s*=\s*{val}\b')

    def test_lsfg_validates_before_committing_and_keeps_push_last(self):
        src = (MAIN / 'Lsfg.java').read_text(encoding='utf-8')
        self.assertIn('dev.peanuts.LsfgCheck.validate(staged)', src)
        self.assertIn('dev.peanuts.LsfgCheck.validate(f)', src)
        self.assertIn('lsfg_manual', src)
        self.assertLess(src.index('static String summary('), src.index('    static void push(Context c) {'))
        self.assertNotIn('\n    static ', src[src.index('    static void push(Context c) {'):])

    def test_launcher_and_per_game_entry(self):
        ma = (MAIN / 'MainActivity.java').read_text(encoding='utf-8')
        self.assertIn('lsfgRow.value(Lsfg.summary(this));', ma)
        self.assertIn('void frameGen()', ma)
        self.assertIn('reopenFrameGen', ma)
        self.assertLess(ma.index('if (request == PICK_DLL)'), ma.index('if (result != RESULT_OK || data == null || data.getData() == null) return;'))

        gs = (MAIN / 'GameSettings.java').read_text(encoding='utf-8')
        self.assertIn('"帧生成", v -> a.frameGen()', gs)
        self.assertIn('Lsfg.summary(a)', gs)
        self.assertIn('"帧生成", "frame-gen"', (PEANUTS / 'ui/GameAreas.java').read_text(encoding='utf-8'))
        self.assertIn('m.put("帧生成", ', (PEANUTS / 'ui/GameHelp.java').read_text(encoding='utf-8'))

    def test_ingame_panel_import(self):
        sp = (MAIN / 'SidePanel.java').read_text(encoding='utf-8')
        self.assertIn('ID_LSFG_DLL', sp)
        self.assertIn('ga.pickLosslessDll()', sp)
        self.assertIn('void refreshLsfgDll()', sp)

        ip = (MAIN / 'InGamePanel.java').read_text(encoding='utf-8')
        self.assertIn('static void lsfgDllUpdated()', ip)

        ga = (MAIN / 'GameActivity.java').read_text(encoding='utf-8')
        self.assertIn('void pickLosslessDll()', ga)
        self.assertIn('onActivityResult(int request, int result, Intent data)', ga)
        self.assertIn('InGamePanel.lsfgDllUpdated();', ga)


if __name__ == '__main__':
    unittest.main()
