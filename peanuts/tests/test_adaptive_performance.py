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
        source = ROOT / 'android/app/src/jvmtest/java/dev/peanuts/LsfgCheckJvmTest.java'
        importer = APP / 'java/dev/peanuts/LsfgImport.java'
        checker = APP / 'java/dev/peanuts/LsfgCheck.java'
        header = (ROOT / 'dm/gfx/vk_android/lsfg/lsfg.h').read_text()
        code = checker.read_text()
        for name, value in (('LSFG_SH_MIPMAPS', '255'), ('LSFG_SH_GENERATE', '256'), ('LSFG_NATIVE_FP16_OFFSET', '49'), ('LSFG_NMODULES', '25')):
            self.assertIn(name + ' = ' + value, header)
        for name, value in (('SH_MIPMAPS', '255'), ('SH_GENERATE', '256'), ('NATIVE_FP16_OFFSET', '49'), ('MODULE_LAST = 302', '')):
            if value: self.assertIn(name + ' = ' + value, code)
            else: self.assertIn(name, code)
        with tempfile.TemporaryDirectory() as tmp:
            subprocess.run(['javac', '-encoding', 'UTF-8', '-Xlint:all', '-Werror', '-d', tmp, str(checker), str(importer), str(source)], check=True)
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
        self.assertIn('status >= android.os.PowerManager.THERMAL_STATUS_MODERATE ? 2', activity)
        self.assertIn('boolean yellow = band == 1, red = band == 2;', activity)
        self.assertIn('migrateTotk(c)', lsfg)
        self.assertIn('totk_perf_migration', lsfg)
        self.assertIn('TotkPerfMigration.shouldMigrate(sp.getInt(marker, 0))', lsfg)
        self.assertIn('static boolean shouldMigrate(int version) { return version < 2; }', (APP / 'java/dev/nxnative/android/TotkPerfMigration.java').read_text())
        self.assertIn('"0100F2C0115B6000"', lsfg)
        self.assertIn('dev.peanuts.LsfgImport.install(in, privateCopy(c))', lsfg)
        main = (APP / 'java/dev/nxnative/android/MainActivity.java').read_text()
        self.assertIn('setType("*/*")', main)
        self.assertIn('startActivityForResult(i, PICK_DLL)', main)
        self.assertIn('Lossless.dll not installed:', main)
        self.assertIn('putBoolean("lsfg_manual", true)', lsfg)
        self.assertIn('if (highCount == 0) return;', activity)
        self.assertIn('[LSFG] switch ', lsfg)
        self.assertIn('DM_LSFG_DLL_VERSION=', lsfg)
        native_fg = (ROOT / 'dm/gfx/vk_android/vka_framegen.c').read_text()
        self.assertIn('frame generation chain: ready;', native_fg)
        self.assertIn('chain=%ux%u flow=%ux%u', native_fg)
        self.assertIn('vka_present_picture_extent()', native_fg)
        self.assertIn('int adapted = LsfgPolicy.sample(', activity)
        self.assertIn('Math.max(2, adapted)', activity)
        self.assertIn('chain=%ux%u flow=%ux%u', native_fg)
        self.assertIn('version/fingerprint=%s', native_fg)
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
