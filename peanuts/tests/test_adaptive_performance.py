"""Adaptive LSFG policy and TOTK one-shot migration JVM tests plus wiring regressions."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
APP = ROOT / 'android/app/src/main'
JVM = ROOT / 'android/app/src/jvmtest/java/dev/nxnative/android'

class AdaptivePerformance(unittest.TestCase):
    def test_f09_dll_resource_validator(self):
        if not shutil.which('javac') or not shutil.which('java'):
            self.skipTest('no JDK')
        source = ROOT / 'feature-packsheng/source/android/app/src/jvmtest/java/dev/peanuts/LsfgCheckJvmTest.java'
        checker = APP / 'java/dev/peanuts/LsfgCheck.java'
        header = (ROOT / 'dm/gfx/vk_android/lsfg/lsfg.h').read_text()
        code = checker.read_text()
        for name, value in (('LSFG_SH_MIPMAPS', '255'), ('LSFG_SH_GENERATE', '256'), ('LSFG_NATIVE_FP16_OFFSET', '49'), ('LSFG_NMODULES', '25')):
            self.assertIn(name + ' = ' + value, header)
        for name, value in (('SH_MIPMAPS', '255'), ('SH_GENERATE', '256'), ('NATIVE_FP16_OFFSET', '49'), ('MODULE_LAST = 302', '')):
            if value: self.assertIn(name + ' = ' + value, code)
            else: self.assertIn(name, code)
        with tempfile.TemporaryDirectory() as tmp:
            subprocess.run(['javac', '-encoding', 'UTF-8', '-Xlint:all', '-Werror', '-d', tmp, str(checker), str(source)], check=True)
            subprocess.run(['java', '-cp', tmp, 'dev.peanuts.LsfgCheckJvmTest'], check=True, timeout=30)

    def test_policy_and_migration_wiring(self):
        activity = (APP / 'java/dev/nxnative/android/GameActivity.java').read_text()
        lsfg = (APP / 'java/dev/nxnative/android/Lsfg.java').read_text()
        self.assertIn('adaptiveGraphicsTick();', activity)
        self.assertIn('Native.performanceSample(perf)', activity)
        perf_c = (ROOT / 'dm/gfx/vk_android/vka_ctl.c').read_text()
        self.assertIn('draws >= 1000', perf_c)
        self.assertIn('2000000000ull', perf_c)
        self.assertIn('GPU busy p50', perf_c)
        self.assertIn('DM_PRESENT_INTERVAL=game', activity)
        self.assertIn('totk_perf_migration', lsfg)
        self.assertIn('marker, 2', lsfg)
        self.assertIn('Native.frameGenSet(', activity)
        self.assertIn('getCurrentThermalStatus()', activity)
        self.assertIn('migrateTotk(c)', lsfg)
        self.assertIn('totk_perf_migration', lsfg)
        self.assertIn('TotkPerfMigration.shouldMigrate(sp.getInt(marker, 0))', lsfg)
        self.assertIn('static boolean shouldMigrate(int version) { return version < 2; }', (APP / 'java/dev/nxnative/android/TotkPerfMigration.java').read_text())
        self.assertIn('"0100F2C0115B6000"', lsfg)
        self.assertIn('fps_target\t60', (ROOT / 'dm/games/0100F2C0115B6000/game.tsv').read_text())
        self.assertIn('fps_limit_max\t60', (ROOT / 'dm/games/0100F2C0115B6000/game.tsv').read_text())
        if not shutil.which('javac') or not shutil.which('java'):
            self.skipTest('no JDK')
        with tempfile.TemporaryDirectory() as tmp:
            files = [APP / 'java/dev/nxnative/android/LsfgPolicy.java', JVM / 'LsfgPolicyJvmTest.java',
                     APP / 'java/dev/nxnative/android/TotkPerfMigration.java', JVM / 'TotkPerfMigrationJvmTest.java']
            subprocess.run(['javac', '-encoding', 'UTF-8', '-Xlint:all', '-Werror', '-d', tmp, *map(str, files)], check=True)
            for cls in ('LsfgPolicyJvmTest', 'TotkPerfMigrationJvmTest'):
                subprocess.run(['java', '-cp', tmp, 'dev.nxnative.android.' + cls], check=True, timeout=30)

if __name__ == '__main__':
    unittest.main()
