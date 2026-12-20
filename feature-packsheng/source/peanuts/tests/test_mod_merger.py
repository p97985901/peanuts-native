"""The opt-in INI merge is restricted, profile-aware, first-priority-per-key, and writes a separate generated override only after explicit install."""
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
MODS = REPO / 'android/app/src/main/java/dev/peanuts/mods'
SOURCES = [MODS / name for name in ('ModStore.java', 'ModProfiles.java', 'ModConflicts.java', 'ModMerger.java')]
RUNNER = r'''package dev.peanuts.mods;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
public final class ModMergerJvmTest {
    static final String TITLE = "0100F2C0115B6000";
    static File root(String[] a) { return new File(a[0]); }
    static void make(File root, String name, int order, boolean enabled, String ini) throws Exception {
        File dir = new File(root, name), file = new File(dir, "romfs/Config/options.ini");
        file.getParentFile().mkdirs(); Files.write(file.toPath(), ini.getBytes("UTF-8"));
        ModStore.Mod m = new ModStore.Mod(dir); m.name = name; m.version = "1"; m.enabled = enabled; m.order = order; m.kind = ModStore.KIND_FILES; ModStore.save(m);
    }
    static List<ModStore.Mod> active(File root) { return ModProfiles.apply(root, TITLE, ModStore.list(root, TITLE)); }
    static ModMerger.Preview preview(File root) { List<ModStore.Mod> mods = active(root); return ModMerger.preview(mods, ModConflicts.scan(mods)); }
    public static void main(String[] a) throws Exception {
        File root = root(a);
        switch (a[1]) {
            case "make": make(root, a[2], Integer.parseInt(a[3]), Boolean.parseBoolean(a[4]), a[5]); break;
            case "preview": {
                ModMerger.Preview p = preview(root);
                System.out.print("supported=" + p.supported.size() + ";refused=" + p.refused.size());
                for (String r : p.refused) System.out.print("\nREFUSED=" + r);
                if (!p.supported.isEmpty()) System.out.print("\nMERGED=" + p.supported.get(0).mergedText + "\nLOG=" + p.supported.get(0).log);
                break;
            }
            case "previewOther": {
                List<ModStore.Mod> mods = active(root);
                ModMerger.Preview p = ModMerger.preview("0100000000010000", mods, ModConflicts.scan(mods));
                System.out.print("supported=" + p.supported.size() + ";refused=" + p.refused.size());
                for (String r : p.refused) System.out.print("\nREFUSED=" + r);
                break;
            }
            case "install": {
                ModMerger.Preview p = preview(root);
                System.out.print(ModMerger.install(root, TITLE, p.supported.get(0)));
                break;
            }
            case "stale": {
                ModMerger.Preview p = preview(root);
                Files.write(new File(root, "High/romfs/Config/options.ini").toPath(), "[Graphics]\nShared = changed\n".getBytes("UTF-8"));
                ModMerger.install(root, TITLE, p.supported.get(0));
                break;
            }
            case "symlink": {
                List<ModStore.Mod> mods = active(root);
                File outside = new File(a[2]);
                File high = new File(root, "High/romfs/Config");
                Files.deleteIfExists(new File(high, "options.ini").toPath());
                Files.deleteIfExists(high.toPath());
                Files.createSymbolicLink(high.toPath(), outside.toPath());
                List<ModConflicts.Participant> participants = new ArrayList<>();
                for (ModStore.Mod m : mods) if (m.enabled) participants.add(new ModConflicts.Participant(m));
                ModConflicts.Collision collision = new ModConflicts.Collision("RomFS", "romfs/Config/options.ini", participants, false);
                ModConflicts.Report report = new ModConflicts.Report(java.util.Collections.singletonList(collision), 2, 0, 0, false);
                ModMerger.Preview p = ModMerger.preview(TITLE, mods, report);
                System.out.print("supported=" + p.supported.size() + ";refused=" + p.refused.size() + "\n" + p.refused.get(0));
                break;
            }
            case "rows": {
                for (ModStore.Mod m : active(root)) System.out.println(m.dir.getName() + "|" + m.enabled + "|" + m.order);
                break;
            }
            default: throw new IllegalArgumentException(a[1]);
        }
    }
}
'''


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'no JDK')
class ModMergerTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory(prefix='mod_merge_')
        cls.root = Path(cls.tmp.name)
        cls.classes = cls.root / 'classes'
        cls.classes.mkdir()
        runner = cls.root / 'ModMergerJvmTest.java'
        runner.write_text(RUNNER)
        subprocess.run(['javac', '-d', str(cls.classes), *map(str, SOURCES), str(runner)], check=True, capture_output=True, text=True)

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def setUp(self):
        self.mods = Path(tempfile.mkdtemp(dir=self.root, prefix='mods_'))

    def run_cmd(self, *args):
        r = subprocess.run(['java', '-cp', str(self.classes), 'dev.peanuts.mods.ModMergerJvmTest',
                            str(self.mods), *args], check=True, capture_output=True, text=True)
        return r.stdout

    def test_merge_nonconflicting_keys_and_first_priority_conflicts_without_changing_sources(self):
        high = '; high source\n[Graphics]\nMode = Quality\nShared = high\n'
        low = '[Graphics]\nShared = low\nExtra = yes\n'
        self.run_cmd('make', 'High', '0', 'true', high)
        self.run_cmd('make', 'Low', '1', 'true', low)
        preview = self.run_cmd('preview')
        self.assertIn('supported=1;refused=0', preview)
        self.assertIn('Shared = high', preview)
        self.assertIn('Extra = yes', preview)
        self.assertIn('ignore lower-priority Low', preview)
        merged = self.run_cmd('install').strip()
        rows = self.run_cmd('rows')
        self.assertIn(merged + '|true|0', rows)
        self.assertEqual((self.mods / 'High/romfs/Config/options.ini').read_text(), high)
        self.assertEqual((self.mods / 'Low/romfs/Config/options.ini').read_text(), low)
        self.assertTrue((self.mods / merged / 'merge.log').is_file())

    def test_unknown_ini_syntax_is_refused_without_installing(self):
        self.run_cmd('make', 'High', '0', 'true', '[Config]\nKey=1\n')
        self.run_cmd('make', 'Low', '1', 'true', 'this is not supported INI\n')
        preview = self.run_cmd('preview')
        self.assertIn('supported=0;refused=1', preview)
        self.assertIn('未知 INI 语法', preview)
        installed = [p for p in self.mods.iterdir() if (p / 'mod.json').is_file()]
        self.assertEqual(len(installed), 2)

    def test_quoted_values_are_refused(self):
        self.run_cmd('make', 'High', '0', 'true', '[Config]\nKey="a string"\n')
        self.run_cmd('make', 'Low', '1', 'true', '[Config]\nKey=low # inline comment\n')
        preview = self.run_cmd('preview')
        self.assertIn('supported=0;refused=1', preview)
        self.assertIn('值包含不受支持的语法', preview)

    def test_inline_comments_are_refused(self):
        self.run_cmd('make', 'High', '0', 'true', '[Config]\nKey=high\n')
        self.run_cmd('make', 'Low', '1', 'true', '[Config]\nKey=low # inline comment\n')
        preview = self.run_cmd('preview')
        self.assertIn('supported=0;refused=1', preview)
        self.assertIn('值包含不受支持的语法', preview)

    def test_duplicate_key_inside_one_source_is_refused(self):
        self.run_cmd('make', 'High', '0', 'true', '[Config]\nKey=1\nKey=2\n')
        self.run_cmd('make', 'Low', '1', 'true', '[Config]\nKey=3\n')
        preview = self.run_cmd('preview')
        self.assertIn('supported=0;refused=1', preview)
        self.assertIn('重复键', preview)

    def test_disabled_mod_does_not_participate_in_conflicts_or_merge(self):
        self.run_cmd('make', 'Enabled', '0', 'true', '[Config]\nKey=1\n')
        self.run_cmd('make', 'Disabled', '1', 'false', '[Config]\nKey=2\n')
        self.assertIn('supported=0;refused=0', self.run_cmd('preview'))

    def test_merge_is_not_offered_for_other_games(self):
        self.run_cmd('make', 'High', '0', 'true', '[Config]\nKey=1\n')
        self.run_cmd('make', 'Low', '1', 'true', '[Config]\nKey=2\n')
        result = self.run_cmd('previewOther')
        self.assertIn('supported=0;refused=1', result)
        self.assertIn('仅支持《王国之泪》', result)

    def test_confirmed_preview_is_rejected_if_a_source_changes(self):
        self.run_cmd('make', 'High', '0', 'true', '[Config]\nKey=1\n')
        self.run_cmd('make', 'Low', '1', 'true', '[Config]\nKey=2\n')
        r = subprocess.run(['java', '-cp', str(self.classes), 'dev.peanuts.mods.ModMergerJvmTest',
                            str(self.mods), 'stale'], capture_output=True, text=True)
        self.assertNotEqual(r.returncode, 0)
        self.assertIn('已变化', r.stderr)
        self.assertEqual(len([p for p in self.mods.iterdir() if (p / 'mod.json').is_file()]), 2)

    def test_source_symlink_is_refused_even_if_a_collision_was_cached(self):
        self.run_cmd('make', 'High', '0', 'true', '[Config]\nKey=1\n')
        self.run_cmd('make', 'Low', '1', 'true', '[Config]\nKey=2\n')
        outside = self.root / 'outside'
        outside.mkdir()
        (outside / 'options.ini').write_text('[Config]\nKey=outside\n')
        try:
            result = self.run_cmd('symlink', str(outside))
        except subprocess.CalledProcessError as e:
            if 'symlink' in str(e).lower(): self.skipTest('symlinks unavailable')
            raise
        self.assertIn('supported=0;refused=1', result)
        self.assertIn('符号链接', result)


if __name__ == '__main__':
    unittest.main()
