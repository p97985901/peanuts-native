"""ModProfiles and ModConflicts are plain-Java runtime components; exercise migration, switching, missing folders, options and first-wins reports with javac/java."""
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
MODS = REPO / 'android/app/src/main/java/dev/peanuts/mods'
SOURCES = [MODS / name for name in ('ModStore.java', 'ModProfiles.java', 'ModConflicts.java')]

RUNNER = r'''package dev.peanuts.mods;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
public final class ModProfilesJvmTest {
    static File root(String[] a) { return new File(a[0]); }
    static String title(String[] a) { return a[1]; }
    static ModProfiles.Profile byName(ModProfiles.State s, String name) {
        for (ModProfiles.Profile p : s.profiles) if (p.name.equals(name)) return p;
        throw new IllegalArgumentException("no profile " + name);
    }
    static void make(File root, String title, String folder, boolean enabled, int order, String payload) throws Exception {
        File dir = new File(ModStore.gameDir(root, title), folder);
        File romfs = new File(dir, "romfs"); romfs.mkdirs();
        if (payload != null) Files.write(new File(romfs, "shared.bin").toPath(), payload.getBytes("UTF-8"));
        ModStore.Mod m = new ModStore.Mod(dir);
        m.name = folder; m.version = "1"; m.enabled = enabled; m.order = order; m.kind = ModStore.KIND_FILES;
        ModStore.save(m);
    }
    static String rows(File root, String title) {
        List<ModStore.Mod> mods = ModProfiles.apply(root, title, ModStore.list(root, title));
        StringBuilder b = new StringBuilder();
        for (ModStore.Mod m : mods) { if (b.length() > 0) b.append(','); b.append(m.dir.getName()).append(':').append(m.enabled).append(':').append(m.order); }
        return b.toString();
    }
    public static void main(String[] a) throws Exception {
        File root = root(a); String title = title(a);
        switch (a[2]) {
            case "make": make(root, title, a[3], Boolean.parseBoolean(a[4]), Integer.parseInt(a[5]), a.length > 6 ? a[6] : null); break;
            case "state": {
                ModProfiles.State s = ModProfiles.state(root, title);
                System.out.print(s.activeId + "|" + s.active().name + "|" + s.active().modCount()); break;
            }
            case "rows": System.out.print(rows(root, title)); break;
            case "create": System.out.print(ModProfiles.create(root, title, a[3]).id); break;
            case "activate": ModProfiles.activate(root, title, byName(ModProfiles.state(root, title), a[3]).id); break;
            case "rename": ModProfiles.rename(root, title, byName(ModProfiles.state(root, title), a[3]).id, a[4]); break;
            case "delete": ModProfiles.delete(root, title, byName(ModProfiles.state(root, title), a[3]).id); break;
            case "enable": ModProfiles.setEnabled(root, title, a[3], Boolean.parseBoolean(a[4])); break;
            case "order": ModProfiles.setOrder(root, title, Arrays.asList(a[3].split(","))); break;
            case "register": ModProfiles.registerInstalled(root, title); break;
            case "forget": ModProfiles.forgetMod(root, title, a[3]); break;
            case "setOption": ModProfiles.setOption(root, title, a[3], a[4], a[5]); break;
            case "option": System.out.print(ModProfiles.option(root, title, a[3], a[4], "fallback")); break;
            case "collision": {
                ModConflicts.Report r = ModConflicts.scan(ModProfiles.apply(root, title, ModStore.list(root, title)));
                System.out.print("count=" + r.collisions.size() + ";files=" + r.filesScanned + ";symlinks=" + r.skippedSymlinks + "\n");
                for (ModConflicts.Collision c : r.collisions) {
                    System.out.print(c.category + "|" + c.path + "|" + (c.winner == null ? "none" : c.winner.name) + "|" + c.sequentialPatches + "|");
                    for (int i = 0; i < c.mods.size(); i++) { if (i > 0) System.out.print(","); System.out.print(c.mods.get(i).name); }
                    System.out.print("\n");
                }
                break;
            }
            default: throw new IllegalArgumentException(a[2]);
        }
    }
}
'''


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'no JDK')
class ModProfilesTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory(prefix='mod_profiles_')
        cls.root = Path(cls.tmp.name)
        cls.classes = cls.root / 'classes'
        cls.classes.mkdir()
        runner = cls.root / 'ModProfilesJvmTest.java'
        runner.write_text(RUNNER)
        subprocess.run(['javac', '-d', str(cls.classes), *map(str, SOURCES), str(runner)], check=True, capture_output=True, text=True)

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def setUp(self):
        self.mods = Path(tempfile.mkdtemp(dir=self.root, prefix='game_'))
        self.title = '0100F2C0115B6000'

    def run_cmd(self, *args):
        result = subprocess.run(['java', '-cp', str(self.classes), 'dev.peanuts.mods.ModProfilesJvmTest',
                                 str(self.mods), self.title, *args], check=True, capture_output=True, text=True)
        return result.stdout.strip()

    def test_symlinked_profile_sidecar_is_rejected_without_following_it(self):
        import os
        sidecar = self.mods / '.peanuts-mod-profiles.tsv'
        outside = self.root / 'outside-profile.tsv'
        outside.write_text('do not overwrite')
        try:
            os.symlink(outside, sidecar)
        except (OSError, NotImplementedError):
            self.skipTest('symlinks unavailable')
        result = subprocess.run(['java', '-cp', str(self.classes), 'dev.peanuts.mods.ModProfilesJvmTest',
                                 str(self.mods), self.title, 'enable', 'Missing', 'true'], capture_output=True, text=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('符号链接', result.stderr)
        self.assertEqual(outside.read_text(), 'do not overwrite')

    def test_legacy_mod_json_enabled_and_order_migrate_without_touching_manifests(self):
        self.run_cmd('make', 'Beta', 'true', '1')
        self.run_cmd('make', 'Alpha', 'false', '0')
        beta_manifest = (self.mods / 'Beta' / 'mod.json').read_bytes()
        self.assertEqual(self.run_cmd('state').split('|')[1:], ['默认', '2'])
        self.assertEqual(self.run_cmd('rows'), 'Alpha:false:0,Beta:true:1')
        self.assertEqual((self.mods / 'Beta' / 'mod.json').read_bytes(), beta_manifest)
        self.assertTrue((self.mods / '.peanuts-mod-profiles.tsv').is_file())

    def test_create_copy_switch_rename_and_delete_are_isolated_and_keep_mod_files(self):
        self.run_cmd('make', 'A', 'true', '0', 'source-A')
        self.run_cmd('make', 'B', 'false', '1', 'source-B')
        profile_id = self.run_cmd('create', 'Raid')
        self.assertEqual(len(profile_id), 36)
        self.run_cmd('enable', 'B', 'true')
        self.assertEqual(self.run_cmd('rows'), 'A:true:0,B:true:1')
        self.run_cmd('activate', '默认')
        self.assertEqual(self.run_cmd('rows'), 'A:true:0,B:false:1')
        self.run_cmd('activate', 'Raid')
        self.assertEqual(self.run_cmd('rows'), 'A:true:0,B:true:1')
        self.run_cmd('rename', 'Raid', 'Co-op')
        self.assertIn('|Co-op|', self.run_cmd('state'))
        self.run_cmd('delete', 'Co-op')
        self.assertEqual(self.run_cmd('rows'), 'A:true:0,B:false:1')
        self.assertTrue((self.mods / 'A' / 'romfs' / 'shared.bin').exists())

    def test_priority_order_is_per_profile_and_missing_mods_are_ignored(self):
        self.run_cmd('make', 'A', 'true', '0')
        self.run_cmd('make', 'B', 'true', '1')
        self.run_cmd('create', 'Reverse')
        self.run_cmd('order', 'B,A')
        self.assertEqual(self.run_cmd('rows'), 'B:true:0,A:true:1')
        self.run_cmd('activate', '默认')
        self.assertEqual(self.run_cmd('rows'), 'A:true:0,B:true:1')
        (self.mods / 'B').rename(self.mods / '.deleted-B')
        self.assertEqual(self.run_cmd('rows'), 'A:true:0')
        self.assertIn('2', self.run_cmd('state'))  # missing folder remains a harmless remembered entry until explicitly forgotten
        self.run_cmd('forget', 'B')
        self.assertIn('1', self.run_cmd('state'))

    def test_installed_mod_is_added_to_active_profile_but_not_other_profiles(self):
        self.run_cmd('make', 'A', 'true', '0')
        self.run_cmd('state')
        self.run_cmd('create', 'Second')
        self.run_cmd('make', 'New', 'true', '1')
        self.run_cmd('register')
        self.assertEqual(self.run_cmd('rows'), 'A:true:0,New:true:1')
        self.run_cmd('activate', '默认')
        self.assertEqual(self.run_cmd('rows'), 'A:true:0,New:false:1')

    def test_options_follow_profiles_and_survive_reload(self):
        self.run_cmd('make', 'A', 'true', '0')
        self.run_cmd('setOption', 'A', 'quality', 'high')
        self.run_cmd('create', 'Low')
        self.run_cmd('setOption', 'A', 'quality', 'low')
        self.assertEqual(self.run_cmd('option', 'A', 'quality'), 'low')
        self.run_cmd('activate', '默认')
        self.assertEqual(self.run_cmd('option', 'A', 'quality'), 'high')

    def test_collision_report_shows_first_priority_winner_and_ignores_disabled_mod(self):
        self.run_cmd('make', 'First', 'true', '0', 'first')
        self.run_cmd('make', 'Second', 'true', '1', 'second')
        self.run_cmd('make', 'Disabled', 'false', '2', 'disabled')
        report = self.run_cmd('collision')
        self.assertIn('count=1;', report)
        self.assertIn('RomFS|romfs/shared.bin|First|false|First,Second', report)
        self.assertNotIn('Disabled', report)

    def test_patch_collision_reports_no_single_winner_and_symlinks_are_not_followed(self):
        self.run_cmd('make', 'P1', 'true', '0')
        self.run_cmd('make', 'P2', 'true', '1')
        for folder in ('P1', 'P2'):
            patch = self.mods / folder / 'exefs_patches' / 'set'
            patch.mkdir(parents=True)
            (patch / 'main.ips').write_bytes(b'patch')
            # Mark these manifests as code mods so the patch tree participates in runtime analysis.
            manifest = self.mods / folder / 'mod.json'
            text = manifest.read_text().replace('"kind": "files"', '"kind": "code"')
            manifest.write_text(text)
        outside = self.mods / 'outside.bin'
        outside.write_bytes(b'not scanned')
        link = self.mods / 'P1' / 'romfs' / 'escape'
        try:
            link.symlink_to(outside)
        except (OSError, NotImplementedError):
            pass
        report = self.run_cmd('collision')
        self.assertIn('ExeFS patches|exefs_patches/set/main.ips|none|true|P1,P2', report)
        if link.is_symlink():
            self.assertIn('symlinks=1', report)
        self.assertNotIn('outside.bin', report)


if __name__ == '__main__':
    unittest.main()
