"""ModAuthor's metadata editor and ZIP project packager use the actual installed mod folders; source files remain untouched."""
import json
import shutil
import subprocess
import tempfile
import unittest
import zipfile
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
MODS = REPO / 'android/app/src/main/java/dev/peanuts/mods'
SOURCES = [MODS / 'ModStore.java', MODS / 'ModAuthor.java']
RUNNER = r'''package dev.peanuts.mods;
import java.io.File;
import java.nio.file.Files;
public final class ModAuthorJvmTest {
    public static void main(String[] a) throws Exception {
        File mods = new File(a[0]); String title = "0100F2C0115B6000"; String folder = "TestMod";
        File dir = new File(mods, folder);
        switch (a[1]) {
            case "make": {
                File rom = new File(dir, "romfs/UI/Message.txt"); rom.getParentFile().mkdirs(); Files.write(rom.toPath(), "original source".getBytes("UTF-8"));
                File exe = new File(dir, "exefs/main"); exe.getParentFile().mkdirs(); Files.write(exe.toPath(), new byte[]{1,2,3});
                ModStore.Mod m = new ModStore.Mod(dir); m.name = "Friendly Name"; m.version = "1.0"; m.kind = ModStore.KIND_CODE; m.enabled = false; m.order = 7; ModStore.save(m); break;
            }
            case "edit": {
                ModStore.Mod m = ModStore.read(dir); ModAuthor.updateMetadata(m, a[2], a[3]);
                System.out.print(m.name + "|" + m.version + "|" + m.enabled + "|" + m.order); break;
            }
            case "export": {
                ModStore.Mod m = ModStore.read(dir); File out = ModAuthor.exportProject(m, new File(a[2]), title, null);
                System.out.print(out.getAbsolutePath()); break;
            }
            default: throw new IllegalArgumentException(a[1]);
        }
    }
}
'''


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'no JDK')
class ModAuthorTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory(prefix='mod_author_')
        cls.root = Path(cls.tmp.name)
        cls.classes = cls.root / 'classes'
        cls.classes.mkdir()
        runner = cls.root / 'ModAuthorJvmTest.java'
        runner.write_text(RUNNER)
        subprocess.run(['javac', '-d', str(cls.classes), *map(str, SOURCES), str(runner)], check=True, capture_output=True, text=True)

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def setUp(self):
        self.mods = Path(tempfile.mkdtemp(dir=self.root, prefix='mods_'))
        self.output = Path(tempfile.mkdtemp(dir=self.root, prefix='export_'))
        self.mod = self.mods / 'TestMod'
        self.run_cmd('make')

    def run_cmd(self, *args):
        r = subprocess.run(['java', '-cp', str(self.classes), 'dev.peanuts.mods.ModAuthorJvmTest',
                            str(self.mods), *args], check=True, capture_output=True, text=True)
        return r.stdout.strip()

    def test_metadata_edit_preserves_enabled_order_and_content(self):
        self.assertEqual(self.run_cmd('edit', 'New Name', '2.1'), 'New Name|2.1|false|7')
        self.assertEqual((self.mod / 'romfs/UI/Message.txt').read_text(), 'original source')
        manifest = json.loads((self.mod / 'mod.json').read_text())
        self.assertEqual(manifest['name'], 'New Name')
        self.assertFalse(manifest['enabled'])
        self.assertEqual(manifest['order'], 7)

    def test_export_contains_recognized_trees_and_metadata_not_runtime_profile(self):
        archive = Path(self.run_cmd('export', str(self.output)))
        self.assertTrue(archive.is_file())
        with zipfile.ZipFile(archive) as z:
            names = set(z.namelist())
            self.assertIn('romfs/UI/Message.txt', names)
            self.assertIn('exefs/main', names)
            self.assertIn('mod-project.json', names)
            self.assertNotIn('mod.json', names)
            self.assertEqual(z.read('romfs/UI/Message.txt'), b'original source')
            meta = json.loads(z.read('mod-project.json'))
            self.assertEqual(meta['format'], 'peanuts-mod-project-v1')
            self.assertEqual(meta['titleId'], '0100F2C0115B6000')
            self.assertEqual(meta['name'], 'Friendly Name')
        self.assertEqual((self.mod / 'romfs/UI/Message.txt').read_text(), 'original source')

    def test_export_refuses_symlinks(self):
        outside = self.root / 'outside.txt'
        outside.write_text('secret')
        link = self.mod / 'romfs/UI/link'
        try:
            link.symlink_to(outside)
        except (OSError, NotImplementedError):
            self.skipTest('symlinks unavailable')
        result = subprocess.run(['java', '-cp', str(self.classes), 'dev.peanuts.mods.ModAuthorJvmTest',
                                 str(self.mods), 'export', str(self.output)], capture_output=True, text=True)
        # The runner must be passed the standard export command; the Java method refuses before writing any output.
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(list(self.output.iterdir()), [])


if __name__ == '__main__':
    unittest.main()
