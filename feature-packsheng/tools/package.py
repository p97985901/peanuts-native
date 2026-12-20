#!/usr/bin/env python3
"""Verify or apply the feature-pack snapshot; never modifies the current checkout implicitly."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import stat
import subprocess
import sys
import tempfile

PACKAGE = Path(__file__).resolve().parents[1]
MANIFEST = PACKAGE / 'MANIFEST.json'
BASE_TESTS = [
    'peanuts.tests.test_login_protection', 'peanuts.tests.test_touch_controls_override',
    'peanuts.tests.test_gamebanana_feed', 'peanuts.tests.test_gamebanana_previews', 'peanuts.tests.test_gamebanana_translation',
    'peanuts.tests.test_mod_profiles', 'peanuts.tests.test_mod_merger', 'peanuts.tests.test_mod_author', 'peanuts.tests.test_mod_sections',
    'peanuts.tests.test_tkcl', 'peanuts.tests.test_totk_optimizer', 'peanuts.tests.test_totk_save_editor', 'peanuts.tests.test_lsfg_check',
    'dm.tools.tests.test_android_noticeflow', 'dm.tools.tests.test_android_game_names',
]
OPTIONAL_TESTS = ['dm.tools.tests.test_patch_ips', 'dm.tools.tests.test_pack_android_mods']


def run(args, cwd=None, data=None, check=True, capture=True):
    proc = subprocess.run([str(a) for a in args], cwd=cwd, input=data, stdout=subprocess.PIPE if capture else None,
                          stderr=subprocess.PIPE if capture else None)
    if check and proc.returncode:
        out = (proc.stdout or b'').decode(errors='replace')
        err = (proc.stderr or b'').decode(errors='replace')
        raise RuntimeError(f"command failed ({proc.returncode}): {' '.join(map(str, args))}\n{out}{err}")
    return proc


def git(target, *args, check=True):
    return run(['git', '-C', target, *args], check=check)


def sha(path):
    h = hashlib.sha256()
    with path.open('rb') as f:
        for block in iter(lambda: f.read(1024 * 1024), b''): h.update(block)
    return h.hexdigest()


def load():
    data = json.loads(MANIFEST.read_text(encoding='utf-8'))
    assert data['schema_version'] == 1
    return data


def included(data):
    return [r for r in data['files'] if r['decision'] == 'included']


def optional(data):
    return [r for r in data['files'] if r['decision'] == 'optional']


def safe_rel(path):
    p = Path(path)
    if p.is_absolute() or '..' in p.parts or not p.parts:
        raise RuntimeError(f'unsafe manifest path: {path}')
    return p


def patch_paths(patch):
    out = run(['git', 'apply', '--numstat', '-z', patch], cwd=tempfile.gettempdir()).stdout
    records = out.split(b'\0')
    assert records[-1] == b''
    paths = set()
    for record in records[:-1]:
        fields = record.split(b'\t', 2)
        if len(fields) != 3: raise RuntimeError(f'invalid git numstat row: {record!r}')
        paths.add(fields[2].decode())
    return paths


def structure(data):
    for key, value in data['patches'].items():
        p = PACKAGE / value['path']
        if not p.is_file() or sha(p) != value['sha256'] or p.stat().st_size != value['size']:
            raise RuntimeError(f'patch checksum/size mismatch: {p}')
    expected = {r['path'] for r in included(data)}
    actual = patch_paths(PACKAGE / data['patches']['runtime']['path'])
    if actual != expected: raise RuntimeError(f'patch path mismatch: missing={expected-actual}, extra={actual-expected}')
    actual_optional = patch_paths(PACKAGE / data['patches']['optional_ci']['path'])
    if actual_optional != {r['path'] for r in optional(data)}: raise RuntimeError('optional patch paths do not match manifest')
    runtime_patch = (PACKAGE / data['patches']['runtime']['path']).read_bytes()
    deletions = [chunk for chunk in re.split(br'(?=^diff --git )', runtime_patch, flags=re.M)
                 if re.match(br'diff --git a/dm/games/[0-9A-F]{16}/vk_prewarm\.bin b/', chunk)]
    if len(deletions) != data['counts']['public_baseline_seed_deletions']:
        raise RuntimeError('binary deletion patch count mismatch')
    for chunk in deletions:
        if chunk.count(b'literal ') != 1 or b'literal 0\nHcmV?d00001\n' not in chunk:
            raise RuntimeError('binary deletion patch embeds seed data or is not forward-only')
    mirrored = set()
    for row in included(data) + optional(data):
        if row['status'] == 'D': continue
        rel = safe_rel(row['mirror'])
        p = PACKAGE / rel
        if not p.is_file() or sha(p) != row['sha256'] or p.stat().st_size != row['size']:
            raise RuntimeError(f'mirror checksum/size mismatch: {row["path"]}')
        if stat.S_IMODE(p.stat().st_mode) != (int(row['mode'], 8) & 0o777):
            raise RuntimeError(f'mirror mode mismatch: {row["path"]}')
        mirrored.add(str(rel))
    actual_mirror = {str(p.relative_to(PACKAGE)) for p in (PACKAGE / 'source').rglob('*') if p.is_file()}
    actual_mirror |= {str(p.relative_to(PACKAGE)) for p in (PACKAGE / 'optional').rglob('*') if p.is_file()}
    if actual_mirror != mirrored: raise RuntimeError(f'mirror file set mismatch: missing={mirrored-actual_mirror}, extra={actual_mirror-mirrored}')
    for row in data['files']:
        if row['decision'] == 'excluded' and row['status'] == 'excluded':
            if (PACKAGE / 'source' / safe_rel(row['path'])).exists(): raise RuntimeError(f'excluded path in source mirror: {row["path"]}')
    gradle = (PACKAGE / 'source/android/app/build.gradle').read_text(encoding='utf-8')
    if 'defaultPeanutsStore' in gradle: raise RuntimeError('local signing fallback leaked into source')
    line = re.search(r'^def signStorePass = (.+)$', gradle, re.M)
    if not line or line.group(1) != "System.getenv('NX_SIGN_PASS') ?: System.getenv('ANDROID_RELEASE_STORE_PASSWORD')":
        raise RuntimeError('signing password is not environment-only')
    config = (PACKAGE / 'source/peanuts/server/config.example.php').read_text(encoding='utf-8')
    if 'CHANGE_ME' not in config or 'CHANGE_ME_64_HEX' not in config: raise RuntimeError('server config lacks placeholders')
    schema = (PACKAGE / 'source/peanuts/server/schema.sql').read_text(encoding='utf-8')
    if re.search(r'\b(?:INSERT\s+INTO|COPY\s+\w+\s+FROM)\b|\$2[aby]\$', schema, re.I): raise RuntimeError('schema contains data')
    notice = json.loads((PACKAGE / 'source/peanuts/server/notice.example.json').read_text(encoding='utf-8'))['notice']
    if notice['enabled'] or notice['update']['enabled'] or notice['maintenance']['enabled'] or 'example.invalid' not in notice['update']['url']:
        raise RuntimeError('notice example is not disabled/placeholder-only')
    for p in (PACKAGE / 'source').rglob('*'):
        if p.is_file() and (p.suffix.lower() in ('.keystore', '.jks', '.p12', '.pfx', '.seed', '.pyc') or '.idea' in p.parts or '__pycache__' in p.parts):
            raise RuntimeError(f'forbidden generated/secret artifact in source: {p}')
    tsv = (PACKAGE / 'source/peanuts/games.tsv').read_text(encoding='utf-8')
    rows = [line.split('\t') for line in tsv.splitlines() if line and not line.startswith('#')]
    if len(rows) != 153 or any(len(row) < 7 or not row[6] for row in rows): raise RuntimeError('game catalog is not 153 Chinese names')
    names = (PACKAGE / 'source/android/app/src/main/java/dev/peanuts/GameNames.java').read_text(encoding='utf-8')
    mapped = re.findall(r'\{"([0-9A-F]{16})", "([^"\n]+)",', names)
    if len(mapped) != 153 or {row[0] for row in rows} != {item[0] for item in mapped}: raise RuntimeError('GameNames IDs do not match catalog')
    icons = (PACKAGE / 'source/android/app/src/peanuts/assets/totk/totk_icons.bin').read_bytes()
    if icons[:4] != b'TKPK' or int.from_bytes(icons[4:8], 'little') < 2180: raise RuntimeError('TOTK icon archive is invalid')
    print(f'package OK: {len(included(data))} runtime paths, {len(optional(data))} optional path, mirror and patch checksums match')


def baseline_guard(target, data, clean=True):
    if not target.is_dir(): raise RuntimeError(f'target does not exist: {target}')
    proc = git(target, 'rev-parse', '--show-toplevel', check=False)
    if proc.returncode or Path(proc.stdout.decode().strip()).resolve() != target.resolve():
        raise RuntimeError('target must be the root of a Git checkout')
    head = git(target, 'rev-parse', 'HEAD').stdout.decode().strip()
    if head != data['baseline']['commit']: raise RuntimeError(f'target HEAD is {head}; expected official {data["baseline"]["commit"]}')
    if clean and git(target, 'status', '--porcelain', '--untracked-files=normal').stdout.strip():
        raise RuntimeError('target is not clean; use a fresh official baseline checkout')


def apply(target, data, check=False, opt=False):
    baseline_guard(target, data)
    runtime = PACKAGE / data['patches']['runtime']['path']
    git(target, 'apply', '--check', '--index', '--whitespace=nowarn', runtime)
    if opt: git(target, 'apply', '--check', '--index', '--whitespace=nowarn', PACKAGE / data['patches']['optional_ci']['path'])
    if not check:
        git(target, 'apply', '--index', '--whitespace=nowarn', runtime)
        if opt: git(target, 'apply', '--index', '--whitespace=nowarn', PACKAGE / data['patches']['optional_ci']['path'])
    print(('dry-run ' if check else '') + f'patch OK: {target}' + (' (optional CI included)' if opt else ''))


def target_files(target, data, opt=False):
    for row in included(data) + (optional(data) if opt else []):
        p = target / safe_rel(row['path'])
        if row['status'] == 'D':
            if p.exists() or p.is_symlink(): raise RuntimeError(f'deletion still exists: {row["path"]}')
            continue
        if not p.is_file() or sha(p) != row['sha256'] or p.stat().st_size != row['size']:
            raise RuntimeError(f'target file checksum/size mismatch: {row["path"]}')
        if stat.S_IMODE(p.stat().st_mode) != (int(row['mode'], 8) & 0o777): raise RuntimeError(f'target mode mismatch: {row["path"]}')
    print(f'target OK: {len(included(data))} runtime paths match the mirror' + (' plus optional CI' if opt else ''))


def source_repo(data, explicit):
    if explicit: return str(explicit)
    parent = PACKAGE.parent
    if git(parent, 'rev-parse', '--is-inside-work-tree', check=False).returncode == 0:
        if git(parent, 'cat-file', '-e', data['baseline']['commit'] + '^{commit}', check=False).returncode == 0:
            return str(parent)
    return data['baseline']['repository']


def baseline_checkout(data, target, repo):
    git(target, 'init', '-q')
    git(target, 'config', 'core.autocrlf', 'false')
    ref = 'refs/tags/' + data['baseline']['tag'] if str(repo).startswith(('https://', 'http://', 'ssh://', 'git@')) else data['baseline']['commit']
    git(target, 'fetch', '-q', '--no-tags', '--depth=1', repo, ref)
    git(target, 'checkout', '-q', '--detach', 'FETCH_HEAD')
    baseline_guard(target, data)


def dependency(name):
    return run([sys.executable, '-B', '-c', f'import {name}'], check=False).returncode == 0


def tests(target, data):
    print('running Python/static/JVM tests (JVM tests skip if javac/java are unavailable)')
    modules = BASE_TESTS.copy()
    if dependency('lz4') and dependency('capstone'): modules += OPTIONAL_TESTS
    else: print('optional Python tests skipped: install lz4 and capstone>=5,<6')
    run([sys.executable, '-B', '-m', 'unittest', '-v', *modules], cwd=target, capture=False)
    run([sys.executable, '-B', 'dm/peanuts/profile/gen_runtime_profile.py', 'check-all'], cwd=target, capture=False)
    run([sys.executable, '-B', 'peanuts/scripts/totk_assets.py', '--check'], cwd=target, capture=False)
    php = shutil.which('php')
    if php:
        for p in ('peanuts/server/config.example.php', 'peanuts/server/src/common.php', 'peanuts/server/public/api.php', 'peanuts/server/public/admin.php'):
            run([php, '-l', p], cwd=target, capture=False)
    else: print('PHP syntax skipped: php is not installed')
    cc = shutil.which('clang') or shutil.which('gcc')
    if cc:
        with tempfile.TemporaryDirectory(prefix='feature-pack-native-') as tmp:
            exe = Path(tmp) / 't_restbl'
            run([cc, '-std=gnu11', '-O1', '-g', '-Wall', '-Wextra', '-Werror', '-DDM_NUP_ZSTD=1', '-I', 'dm/peanuts', '-o', exe,
                 'dm/host/tests/t_restbl.c', 'dm/peanuts/peanuts_restbl.c', 'dm/third_party/zstd/zstddeclib.c'], cwd=target, capture=False)
            run([exe], cwd=target, capture=False)
    else: print('native RESTBL test skipped: no C compiler')


def baseline_verify(data, repo, opt=False, run_tests=False, keep=None):
    if keep:
        keep = Path(keep).resolve(); keep.mkdir(parents=True, exist_ok=True)
        target = Path(tempfile.mkdtemp(prefix='feature-pack-verify-', dir=keep))
        print(f'temporary checkout retained: {target}')
    else:
        temp = tempfile.TemporaryDirectory(prefix='feature-pack-verify-')
        target = Path(temp.name)
    try:
        baseline_checkout(data, target, repo)
        runtime = PACKAGE / data['patches']['runtime']['path']
        git(target, 'apply', '--check', '--index', '--whitespace=nowarn', runtime)
        git(target, 'apply', '--index', '--whitespace=nowarn', runtime)
        tree = git(target, 'write-tree').stdout.decode().strip()
        if tree != data['sanitized_tree']: raise RuntimeError(f'applied tree mismatch: {tree} != {data["sanitized_tree"]}')
        target_files(target, data)
        if opt:
            patch = PACKAGE / data['patches']['optional_ci']['path']
            git(target, 'apply', '--check', '--index', '--whitespace=nowarn', patch)
            git(target, 'apply', '--index', '--whitespace=nowarn', patch)
            target_files(target, data, True)
            if not (target / '.github/workflows/tests.yml').is_file(): raise RuntimeError('optional CI removed upstream workflow')
        print(f'official baseline apply OK: {data["baseline"]["commit"]}; sanitized tree={tree}')
        if run_tests: tests(target, data)
    finally:
        if not keep: temp.cleanup()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest='command', required=True)
    verify = sub.add_parser('verify', help='verify package, optional baseline checkout, and/or an existing target')
    verify.add_argument('--target', type=Path, help='verify a checkout after applying the runtime patch')
    verify.add_argument('--baseline', action='store_true', help='create a fresh official baseline checkout and apply/compare the patch')
    verify.add_argument('--source-repo', help='local Git repo or URL containing the fixed baseline object; otherwise official URL')
    verify.add_argument('--optional', action='store_true', help='also verify/apply the historical CI patch')
    verify.add_argument('--tests', action='store_true', help='run curated tests in the baseline/target checkout')
    verify.add_argument('--keep', type=Path, help='retain temporary checkout under this directory')
    apply_parser = sub.add_parser('apply', help='apply runtime patch to an explicit, clean official baseline checkout')
    apply_parser.add_argument('target', type=Path)
    apply_parser.add_argument('--check', action='store_true', help='dry-run only')
    apply_parser.add_argument('--optional', action='store_true', help='also apply historical CI workflow separately')
    args = parser.parse_args()
    data = load()
    structure(data)
    if args.command == 'apply':
        apply(args.target.resolve(), data, args.check, args.optional)
    else:
        if args.target:
            target = args.target.resolve(); target_files(target, data, args.optional)
            if args.tests: tests(target, data)
        if args.baseline:
            baseline_verify(data, source_repo(data, args.source_repo), args.optional, args.tests, args.keep)
        if args.keep and not args.baseline: raise RuntimeError('--keep requires --baseline')


if __name__ == '__main__':
    try: main()
    except (RuntimeError, AssertionError, OSError, ValueError) as e:
        print(f'ERROR: {e}', file=sys.stderr)
        sys.exit(1)
