"""TKCL v0x20 metadata, option selection, payload safety and disabled installation through the plain-Java importer."""
import json
import shutil
import struct
import subprocess
import tempfile
import unittest
import zipfile
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
JAVA = REPO / 'android/app/src/main/java/dev/peanuts'
SRCS = [
    JAVA / 'mods/ModStore.java', JAVA / 'mods/ModImporter.java', JAVA / 'mods/TkclReader.java',
    JAVA / 'mods/ModPort.java', JAVA / 'mods/PortInstall.java', JAVA / 'mods/Sarc.java',
    JAVA / 'mods/Msbt.java', JAVA / 'mods/Bntx.java', JAVA / 'mods/Bflan.java', JAVA / 'mods/Bflyt.java',
]
TITLE = '0100F2C0115B6000'
ALPHABET = '0123456789ABCDEFGHJKMNPQRSTVWXYZ'

RUNNER = r'''package dev.peanuts.mods;
import java.io.File;
import java.io.FileInputStream;
import java.util.HashSet;
import java.util.Set;
public final class TkclTestRunner {
    public static void main(String[] a) throws Exception {
        try {
            switch (a[0]) {
                case "metadata": {
                    TkclReader.PackageInfo p = TkclReader.read(new File(a[1]));
                    System.out.println("ok:" + p.name + ":" + p.optionGroups.size() + ":" + p.defaultSelection().size() + ":" + p.gameVersion);
                    break;
                }
                case "extract":
                case "install": {
                    File file = new File(a[1]), stage = new File(a[2]);
                    TkclReader.PackageInfo p = TkclReader.read(file);
                    Set<String> selected = new HashSet<>();
                    if (a.length > 5 && a[5].equals("@defaults")) selected.addAll(p.defaultSelection());
                    else for (int i = 5; i < a.length; i++) selected.add(a[i]);
                    TkclReader.extract(file, p, selected, stage, null);
                    if (a[0].equals("extract")) System.out.println("ok");
                    else {
                        ModImporter.Result r = ModImporter.importFrom(stage, new File(a[3]), a[4], p.name,
                                java.util.Collections.emptyMap(), null, null, null, false);
                        System.out.println(r.ok ? "ok:" + r.modName + ":" + r.kind : "error:" + r.error);
                    }
                    break;
                }
                case "limit": {
                    try (FileInputStream in = new FileInputStream(a[1])) {
                        ModImporter.extractZip(in, new File(a[2]), 0, null, Integer.parseInt(a[3]),
                                Long.parseLong(a[4]), Long.parseLong(a[5]), (name, directory) -> name);
                    }
                    System.out.println("ok");
                    break;
                }
                default: throw new IllegalArgumentException(a[0]);
            }
        } catch (Exception e) {
            System.out.println("error:" + e.getMessage());
        }
    }
}
'''


def i32(n):
    return struct.pack('<i', n)


def u32(n):
    return struct.pack('<I', n)


def string(value):
    if value is None:
        return i32(-1)
    raw = value.encode('utf-8')
    return i32(len(raw)) + raw


def ulid(raw):
    value = int.from_bytes(raw, 'big')
    chars = []
    for _ in range(26):
        chars.append(ALPHABET[value & 31])
        value >>= 5
    assert value == 0
    return ''.join(reversed(chars))


def changelog():
    # TkChangelogWriter: magic, builder/game version, then each bounded collection in v0x20 order.
    return (u32(0x4C434B54) + i32(200) + i32(100) + i32(0) + i32(0) + i32(0) + i32(0)
            + i32(0) + i32(0) + i32(0) + i32(0))


def make_tkcl(path, entries, groups=None, version=0x20, bad_default=None, name='Drone Paraglider'):
    package_id = bytes(range(16))
    metadata = bytearray(u32(0x504D4B54) + u32(version) + package_id)
    metadata += string(name) + string('A test package') + b'\x00' + changelog()
    metadata += string('1.2.3') + string('Test Author') + i32(0)  # version, author, contributors
    groups = groups or []
    metadata += i32(len(groups))
    for group in groups:
        metadata += string(group['name']) + string(group.get('description', '')) + b'\x00'
        metadata += i32(group.get('type', 3)) + string(None) + i32(-1)
        options = group['options']
        metadata += i32(len(options))
        for option in options:
            metadata += option['raw_id'] + string(option['name']) + string(option.get('description', '')) + b'\x00'
            metadata += changelog() + i32(-1)
        defaults = group.get('defaults', [])
        if bad_default is not None and group is groups[0]:
            defaults = [bad_default]
        metadata += i32(len(defaults)) + b''.join(i32(index) for index in defaults)
        metadata += i32(0)  # group dependencies
    metadata += i32(0)  # mod dependencies
    with zipfile.ZipFile(path, 'w', compression=zipfile.ZIP_DEFLATED) as archive:
        for entry, body in entries.items():
            archive.writestr(entry, body)
    return bytes(metadata) + path.read_bytes(), package_id


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'no JDK')
class TkclReaderTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory(prefix='tkcl_reader_')
        cls.root = Path(cls.tmp.name)
        cls.classes = cls.root / 'classes'
        cls.classes.mkdir()
        runner = cls.root / 'TkclTestRunner.java'
        runner.write_text(RUNNER)
        subprocess.run(['javac', '-d', str(cls.classes)] + [str(s) for s in SRCS] + [str(runner)],
                       check=True, capture_output=True, text=True)

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def run_java(self, *args):
        result = subprocess.run(['java', '-cp', str(self.classes), 'dev.peanuts.mods.TkclTestRunner',
                                 *map(str, args)], check=True, capture_output=True, text=True)
        return result.stdout.strip()

    def make_package(self, entries, groups=None, version=0x20, bad_default=None):
        temp_zip = self.root / ('payload_%s.zip' % next(tempfile._get_candidate_names()))
        temp_zip.touch()
        data, package_id = make_tkcl(temp_zip, entries, groups, version, bad_default)
        path = self.root / ('fixture_%s.tkcl' % next(tempfile._get_candidate_names()))
        path.write_bytes(data)
        return path, package_id

    def test_valid_tkcl_imports_via_shared_importer_and_starts_disabled(self):
        archive, _ = self.make_package({'romfs/Model/drone.bin': b'drone-model'})
        stage, mods = self.root / 'stage_valid', self.root / 'mods_valid'
        out = self.run_java('install', archive, stage, mods, TITLE)
        self.assertEqual(out, 'ok:Drone Paraglider:files')
        installed = mods / 'Drone Paraglider'
        self.assertTrue((installed / 'romfs/Model/drone.bin').is_file())
        self.assertFalse(json.loads((installed / 'mod.json').read_text())['enabled'])

    def test_option_group_requires_an_explicit_selected_variant_and_only_extracts_it(self):
        first, second = bytes(range(16, 32)), bytes(range(32, 48))
        options = [
            {'raw_id': first, 'name': 'Red glider'},
            {'raw_id': second, 'name': 'Blue glider'},
        ]
        group = {'name': 'Glider style', 'type': 3, 'options': options, 'defaults': [1]}
        entries = {
            'romfs/common.dat': b'common',
            ulid(first) + '/romfs/style.dat': b'red',
            ulid(second) + '/romfs/style.dat': b'blue',
        }
        archive, _ = self.make_package(entries, [group])
        metadata = self.run_java('metadata', archive)
        self.assertEqual(metadata, 'ok:Drone Paraglider:1:1:100')

        unselected = self.root / 'stage_required_unselected'
        out = self.run_java('extract', archive, unselected, self.root / 'unused', TITLE)
        self.assertIn('error:必须为选项组选择至少一个选项', out)
        self.assertFalse(unselected.exists())

        stage, mods = self.root / 'stage_option', self.root / 'mods_option'
        out = self.run_java('install', archive, stage, mods, TITLE, ulid(first))
        self.assertEqual(out, 'ok:Drone Paraglider:files')
        installed = mods / 'Drone Paraglider'
        self.assertEqual((installed / 'romfs/style.dat').read_bytes(), b'red')
        self.assertEqual((installed / 'romfs/common.dat').read_bytes(), b'common')
        self.assertFalse((installed / 'romfs/blue.dat').exists())
        self.assertFalse((installed / 'romfs/style.dat').read_bytes() == b'blue')
        self.assertFalse(json.loads((installed / 'mod.json').read_text())['enabled'])

    def test_default_option_selection_is_used_only_when_requested(self):
        first, second = bytes(range(48, 64)), bytes(range(64, 80))
        group = {'name': 'Required variant', 'type': 3,
                 'options': [{'raw_id': first, 'name': 'First'}, {'raw_id': second, 'name': 'Second'}], 'defaults': [1]}
        archive, _ = self.make_package({ulid(first) + '/romfs/a.bin': b'a', ulid(second) + '/romfs/b.bin': b'b'}, [group])
        out = self.run_java('extract', archive, self.root / 'stage_default', self.root / 'unused', TITLE, '@defaults')
        self.assertEqual(out, 'ok')
        stage = self.root / 'stage_default'
        self.assertFalse((stage / 'romfs/a.bin').exists())
        self.assertEqual((stage / 'romfs/b.bin').read_bytes(), b'b')

    def test_unknown_format_version_is_rejected(self):
        archive, _ = self.make_package({}, version=0x21)
        self.assertIn('不支持此 TKCL 版本', self.run_java('metadata', archive))

    def test_truncated_or_oversized_metadata_is_rejected_before_allocation(self):
        truncated = self.root / 'truncated.tkcl'
        truncated.write_bytes(u32(0x504D4B54) + u32(0x20) + bytes(16) + i32(0x7fffffff))
        out = self.run_java('metadata', truncated)
        self.assertTrue(out.startswith('error:TKCL'), out)

    def test_bad_option_index_is_rejected(self):
        option_id = bytes(range(80, 96))
        group = {'name': 'Broken', 'type': 3, 'options': [{'raw_id': option_id, 'name': 'Only'}], 'defaults': [0]}
        archive, _ = self.make_package({ulid(option_id) + '/romfs/a': b'x'}, [group], bad_default=4)
        self.assertIn('TKCL 默认选项索引无效', self.run_java('metadata', archive))

    def test_option_id_cannot_conflict_with_package_id(self):
        package_id = bytes(range(16))
        group = {'name': 'Broken identity', 'type': 3,
                 'options': [{'raw_id': package_id, 'name': 'Conflicting option'}], 'defaults': [0]}
        archive, _ = self.make_package({ulid(package_id) + '/romfs/a': b'x'}, [group])
        self.assertIn('重复或冲突的选项 ID', self.run_java('metadata', archive))

    def test_malicious_tkcl_archive_paths_are_rejected_before_writing(self):
        archive, _ = self.make_package({'romfs/../outside.bin': b'bad'})
        stage = self.root / 'stage_malicious'
        out = self.run_java('extract', archive, stage, self.root / 'unused', TITLE)
        self.assertIn('error:', out)
        self.assertFalse((self.root / 'outside.bin').exists())
        self.assertEqual(list(stage.rglob('*')), [])

    def test_absolute_and_windows_drive_paths_are_rejected(self):
        for index, name in enumerate(('/tmp/out.bin', 'C:\\Windows\\out.bin')):
            archive, _ = self.make_package({name: b'bad'})
            out = self.run_java('extract', archive, self.root / ('stage_absolute_%d' % index), self.root / 'unused', TITLE)
            self.assertIn('error:', out)

    def test_zip_resource_size_and_entry_count_limits_are_enforced(self):
        archive = self.root / 'large_entry.zip'
        with zipfile.ZipFile(archive, 'w', compression=zipfile.ZIP_DEFLATED) as z:
            z.writestr('romfs/a.bin', b'123456')
        out = self.run_java('limit', archive, self.root / 'stage_limit_entry', 20, 5, 100)
        self.assertIn('error:', out)

        archive2 = self.root / 'many_entries.zip'
        with zipfile.ZipFile(archive2, 'w', compression=zipfile.ZIP_DEFLATED) as z:
            z.writestr('a.bin', b'a')
            z.writestr('b.bin', b'b')
        out = self.run_java('limit', archive2, self.root / 'stage_limit_count', 1, 10, 100)
        self.assertIn('条目数量超过安全限制', out)

        out = self.run_java('limit', archive2, self.root / 'stage_limit_total', 20, 10, 1)
        self.assertIn('安全大小限制', out)

    def test_invalid_payload_signature_is_rejected(self):
        path, _ = self.make_package({'romfs/a.bin': b'x'})
        data = path.read_bytes()
        zip_offset = data.find(b'PK\x03\x04')
        self.assertGreater(zip_offset, 0)
        path.write_bytes(data[:zip_offset] + b'BAD!')
        self.assertIn('没有有效的 ZIP 资源区', self.run_java('metadata', path))


if __name__ == '__main__':
    unittest.main()
