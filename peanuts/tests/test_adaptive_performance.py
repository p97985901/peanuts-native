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
    def test_policy_and_migration_wiring(self):
        activity = (APP / 'java/dev/nxnative/android/GameActivity.java').read_text()
        lsfg = (APP / 'java/dev/nxnative/android/Lsfg.java').read_text()
        self.assertIn('adaptiveGraphicsTick();', activity)
        self.assertIn('Native.fps(frame)', activity)
        self.assertIn('Native.frameGenSet(', activity)
        self.assertIn('getCurrentThermalStatus()', activity)
        self.assertIn('migrateTotk(c)', lsfg)
        self.assertIn('totk_perf_migration', lsfg)
        self.assertIn('if (sp.getInt(marker, 0) >= 1) return;', lsfg)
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
