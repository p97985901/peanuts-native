"""TotkOptimizer is plain Java: test its allowlisted INI patcher, profile isolation, validation and exact one-step rollback."""
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
MODS = REPO / 'android/app/src/main/java/dev/peanuts/mods'
SOURCES = [MODS / name for name in ('ModStore.java', 'ModProfiles.java', 'TotkOptimizer.java')]

RUNNER = r'''package dev.peanuts.mods;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;
public final class TotkOptimizerJvmTest {
    public static void main(String[] a) throws Exception {
        File mods = new File(a[0]), sd = new File(a[1]); String title = "0100F2C0115B6000";
        switch (a[2]) {
            case "apply": {
                Map<String, String> values = TotkOptimizer.profileValues(mods, title);
                if (a.length > 3) values.put("maxfps", a[3]);
                TotkOptimizer.apply(mods, title, sd, values);
                System.out.print("ok"); break;
            }
            case "rollback": TotkOptimizer.rollback(sd); System.out.print("ok"); break;
            case "canRollback": System.out.print(TotkOptimizer.canRollback(sd)); break;
            case "option": System.out.print(TotkOptimizer.profileValues(mods, title).get("maxfps")); break;
            case "patch": {
                Map<String, Map<String, String>> u = new LinkedHashMap<>();
                Map<String, String> values = new LinkedHashMap<>(); values.put("MaxFPS", "90"); values.put("DynamicFPS", "Off");
                u.put("FPS", values);
                System.out.print(TotkOptimizer.patchIni(a[3], u)); break;
            }
            default: throw new IllegalArgumentException(a[2]);
        }
    }
}
'''


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'no JDK')
class TotkOptimizerTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory(prefix='totk_optimizer_')
        cls.root = Path(cls.tmp.name)
        cls.classes = cls.root / 'classes'
        cls.classes.mkdir()
        runner = cls.root / 'TotkOptimizerJvmTest.java'
        runner.write_text(RUNNER)
        subprocess.run(['javac', '-d', str(cls.classes), *map(str, SOURCES), str(runner)], check=True, capture_output=True, text=True)

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def setUp(self):
        self.mods = Path(tempfile.mkdtemp(dir=self.root, prefix='mods_'))
        self.sd = Path(tempfile.mkdtemp(dir=self.root, prefix='sd_'))
        self.config = self.sd / 'UltraCam/TOTK/Config'
        self.config.mkdir(parents=True)
        self.title = '0100F2C0115B6000'

    def run_cmd(self, *args):
        r = subprocess.run(['java', '-cp', str(self.classes), 'dev.peanuts.mods.TotkOptimizerJvmTest',
                            str(self.mods), str(self.sd), *args], check=True, capture_output=True, text=True)
        return r.stdout

    def test_patch_preserves_unknown_sections_comments_and_unrelated_keys(self):
        original = '[FPS]\nMaxFPS = 30 # user comment\nOther = Keep\n\n[External]\nKey = untouched\n'
        patched = self.run_cmd('patch', original)
        self.assertIn('MaxFPS = 90 # user comment', patched)
        self.assertIn('DynamicFPS = Off', patched)
        self.assertIn('Other = Keep', patched)
        self.assertIn('[External]\nKey = untouched', patched)

    def test_apply_writes_allowlisted_values_and_rollback_restores_exact_original(self):
        original = b'; original bytes\r\n[FPS]\r\nMaxFPS=30\r\n[ThirdParty]\r\nKeep=1\r\n'
        target = self.config / 'Main.ini'
        target.write_bytes(original)
        self.assertEqual(self.run_cmd('apply', '90'), 'ok')
        content = target.read_text()
        self.assertIn('[FPS]', content)
        self.assertIn('MaxFPS = 90', content)
        self.assertIn('[ThirdParty]\nKeep=1', content)
        self.assertEqual(self.run_cmd('option'), '90')
        self.assertEqual(self.run_cmd('canRollback'), 'true')
        self.assertEqual(self.run_cmd('rollback'), 'ok')
        self.assertEqual(target.read_bytes(), original)
        self.assertEqual(self.run_cmd('canRollback'), 'false')

    def test_rollback_removes_ini_created_by_optimizer(self):
        target = self.config / 'Main.ini'
        self.assertFalse(target.exists())
        self.run_cmd('apply', '60')
        self.assertTrue(target.exists())
        self.run_cmd('rollback')
        self.assertFalse(target.exists())

    def test_invalid_values_are_rejected_before_any_config_write(self):
        target = self.config / 'Main.ini'
        target.write_text('[Other]\nSafe=1\n')
        result = subprocess.run(['java', '-cp', str(self.classes), 'dev.peanuts.mods.TotkOptimizerJvmTest',
                                 str(self.mods), str(self.sd), 'apply', '999'], capture_output=True, text=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('[Other]\nSafe=1', target.read_text())

    def test_invalid_utf8_main_ini_is_rejected_without_saving_options(self):
        target = self.config / 'Main.ini'
        original = b'\xff\xfe not utf-8'
        target.write_bytes(original)
        result = subprocess.run(['java', '-cp', str(self.classes), 'dev.peanuts.mods.TotkOptimizerJvmTest',
                                 str(self.mods), str(self.sd), 'apply', '90'], capture_output=True, text=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(target.read_bytes(), original)
        self.assertEqual(self.run_cmd('option'), '60')

    def test_rollback_refuses_symlinked_snapshot(self):
        import os
        (self.config / 'Main.ini').write_text('[Base]\nKeep=1\n')
        self.run_cmd('apply', '90')
        rollback = self.config / '.peanuts-optimizer-rollback/Main.ini'
        outside = self.root / 'outside.ini'
        outside.write_text('[Outside]\nKeep=1\n')
        rollback.unlink()
        try:
            os.symlink(outside, rollback)
        except (OSError, NotImplementedError):
            self.skipTest('symlinks unavailable')
        result = subprocess.run(['java', '-cp', str(self.classes), 'dev.peanuts.mods.TotkOptimizerJvmTest',
                                 str(self.mods), str(self.sd), 'rollback'], capture_output=True, text=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(outside.read_text(), '[Outside]\nKeep=1\n')

    def test_symlinked_config_path_outside_sd_is_rejected(self):
        import os
        outside = Path(tempfile.mkdtemp(dir=self.root, prefix='outside_'))
        shutil.rmtree(self.sd / 'UltraCam')
        try:
            os.symlink(outside, self.sd / 'UltraCam')
        except (OSError, NotImplementedError):
            self.skipTest('symlinks unavailable')
        result = subprocess.run(['java', '-cp', str(self.classes), 'dev.peanuts.mods.TotkOptimizerJvmTest',
                                 str(self.mods), str(self.sd), 'apply', '60'], capture_output=True, text=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(list(outside.iterdir()), [])


if __name__ == '__main__':
    unittest.main()
