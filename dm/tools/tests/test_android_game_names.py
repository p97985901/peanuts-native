"""The generated title-ID display map used throughout the Android app: Chinese display labels, English/source Find aliases and Title IDs.
The Java helper is plain Java so its matching and display formatting can be exercised without an Android device. Skipped without a JDK."""
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[3]
SRC = REPO / 'android/app/src/main/java/dev/peanuts/GameNames.java'
TEST = REPO / 'android/app/src/jvmtest/java/dev/peanuts/GameNamesJvmTest.java'


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'no JDK')
class GameNamesJvm(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = Path(tempfile.mkdtemp(prefix='game_names_'))
        r = subprocess.run(['javac', '-Xlint:all', '-Werror', '-d', str(cls.tmp / 'classes'), str(SRC), str(TEST)],
                           capture_output=True, text=True)
        if r.returncode != 0:
            raise AssertionError(r.stdout + r.stderr)

    @classmethod
    def tearDownClass(cls):
        shutil.rmtree(cls.tmp, ignore_errors=True)

    def test_mapping_and_aliases(self):
        r = subprocess.run(['java', '-cp', str(self.tmp / 'classes'), 'dev.peanuts.GameNamesJvmTest'], capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(r.stdout.strip(), 'ok')


if __name__ == '__main__':
    unittest.main()
