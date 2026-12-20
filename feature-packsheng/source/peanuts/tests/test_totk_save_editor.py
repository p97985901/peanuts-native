"""Built-in Zelda: Tears of the Kingdom save editor (0100F2C0115B6000) assets, pure-Java engine, safety bridge, and launcher wiring."""
import os
import shutil
import struct
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
ASSETS = REPO / 'android/app/src/peanuts/assets/totk'
TOTK_JAVA = REPO / 'android/app/src/main/java/dev/peanuts/saveedit/totk'
BRIDGE = REPO / 'android/app/src/main/java/dev/nxnative/android/TotkSaveBridge.java'
TEST = REPO / 'android/app/src/jvmtest/java/dev/peanuts/saveedit/totk/TotkSaveJvmTest.java'


def read(p):
    return p.read_text(encoding='utf-8')


class TotkAssets(unittest.TestCase):
    def test_tsv_format_and_simplified_chinese(self):
        tsv = ASSETS / 'totk_data.tsv'
        self.assertTrue(tsv.is_file())
        lines = tsv.read_text(encoding='utf-8').splitlines()
        self.assertGreater(len(lines), 4000)
        names = {}
        tags = set()
        for line in lines:
            if not line or line.startswith('#'):
                continue
            parts = line.split('\t')
            tags.add(parts[0])
            if parts[0] == 'T':
                self.assertGreaterEqual(len(parts), 3, line)
                self.assertNotIn(parts[1], names, f'duplicate T key {parts[1]}')
                names[parts[1]] = parts[2]
        self.assertEqual(names.get('Weapon_Sword_070'), '大师之剑')
        self.assertEqual(names.get('Item_Fruit_A'), '苹果')
        # Ensure comment-trap item did not leak
        self.assertNotIn('Obj_Battery_Get_Capacity[03-48]', names)
        for req in ('C', 'T', 'E', 'W', 'B', 'S', 'A', 'M', 'F', 'Z', 'K', 'WD', 'Q', 'D', 'R', 'MOD', 'FX', 'DYE', 'VELX'):
            self.assertIn(req, tags)

    def test_icons_tkpk_webp_archive(self):
        pkg = ASSETS / 'totk_icons.bin'
        self.assertTrue(pkg.is_file())
        blob = pkg.read_bytes()
        self.assertEqual(blob[:4], b'TKPK')
        count, = struct.unpack_from('<I', blob, 4)
        self.assertGreaterEqual(count, 2180)
        pos = 8
        entries = {}
        for _ in range(count):
            klen, = struct.unpack_from('<H', blob, pos)
            pos += 2
            key = blob[pos:pos + klen].decode('utf-8')
            pos += klen
            off, length = struct.unpack_from('<II', blob, pos)
            pos += 8
            entries[key] = (off, length)
        self.assertIn('unknown', entries)
        self.assertIn('weapons/Weapon_Sword_070', entries)
        self.assertIn('materials/Item_Fruit_A', entries)
        for key, (off, length) in list(entries.items())[:25]:
            payload = blob[off:off + length]
            self.assertEqual(payload[:4], b'RIFF', key)
            self.assertEqual(payload[8:12], b'WEBP', key)


class TotkWiringAndSafety(unittest.TestCase):
    def test_only_totk_is_attached_above_backup_row(self):
        main = read(REPO / 'android/app/src/main/java/dev/nxnative/android/MainActivity.java')
        tab = main[main.index('void gameTab(LinearLayout content, Game g, boolean savesTab)'):]
        tab = tab[:tab.index('            return;\n        }')]
        self.assertLess(tab.index('UserSaves.picker(this, content, g);'), tab.index('TotkSaveBridge.attach(this, content, g);'))
        self.assertLess(tab.index('TotkSaveBridge.attach(this, content, g);'), tab.index('"备份存档"'))
        bridge = read(BRIDGE)
        self.assertIn('0100F2C0115B6000', bridge)

    def test_save_uses_lock_and_pre_edit_backup(self):
        bridge = read(BRIDGE)
        self.assertIn('SaveUi.ready(ma, g, "edit")', bridge)
        self.assertIn('UserSaves.locked(ma, g, saveDir', bridge)
        self.assertIn('SaveStore.backup(saveDir, backupRoot, stamp + SaveStore.BEFORE_EDIT)', bridge)
        self.assertIn('SaveStore.lock(saveDir)', bridge)
        self.assertIn('SaveStore.writeSynced(tmp, newBytes)', bridge)

    def test_build_gradle_proguard_notice(self):
        gradle = read(REPO / 'android/app/build.gradle')
        self.assertIn("assets.srcDirs += 'src/peanuts/assets'", gradle)
        self.assertIn("androidResources.noCompress.add('bin')", gradle)
        pro = read(REPO / 'android/app/proguard-rules.pro')
        self.assertIn('dev.nxnative.android.TotkSaveBridge', pro)
        self.assertIn('dev.peanuts.saveedit.totk.**', pro)
        notice = read(REPO / 'android/NOTICE.md')
        self.assertIn('marcrobledo/savegame-editors', notice)


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'no JDK')
class TotkJvmTests(unittest.TestCase):
    def test_jvm(self):
        with tempfile.TemporaryDirectory() as d:
            srcs = [
                TOTK_JAVA / 'TotkMurmur3.java',
                TOTK_JAVA / 'TotkCatalog.java',
                TOTK_JAVA / 'TotkCaption.java',
                TOTK_JAVA / 'TotkSave.java',
                TEST,
            ]
            r = subprocess.run(['javac', '-Xlint:all,-try', '-Werror', '-encoding', 'UTF-8', '-d', d, *map(str, srcs)], capture_output=True, text=True)
            self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
            r = subprocess.run(['java', '-cp', d, 'dev.peanuts.saveedit.totk.TotkSaveJvmTest', str(REPO)], capture_output=True, text=True)
            self.assertEqual(r.returncode, 0, r.stdout[-3000:] + r.stderr[-3000:])
            self.assertIn('PASS', r.stdout)


if __name__ == '__main__':
    unittest.main()
