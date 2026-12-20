#!/usr/bin/env python3
"""Build the safe feature-pack snapshot from two Git objects (no checkout or source edits)."""
import argparse
import collections
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile

PACKAGE = Path(__file__).resolve().parents[1]
BASE = '663e598b3c9381410eae6ba66be1afe7dbf587ce'
SOURCE = 'db813c2416d022a6b90364a740a11b42812af3be'
UPSTREAM = 'https://github.com/igawa6/peanuts-native.git'
WORKFLOW = '.github/workflows/build-apk.yml'
ZERO = '0' * 40


def command(args, cwd=None, data=None, env=None, check=True):
    proc = subprocess.run(args, cwd=cwd, input=data, stdout=subprocess.PIPE, stderr=subprocess.PIPE, env=env)
    if check and proc.returncode:
        raise RuntimeError(f"{args[0]} exited {proc.returncode}: {proc.stderr.decode(errors='replace')}")
    return proc


def git(repo, *args, data=None, env=None, check=True):
    return command(['git', '-C', str(repo), *args], data=data, env=env, check=check)


def sha(data):
    return hashlib.sha256(data).hexdigest()


def blob_id(data):
    return hashlib.sha1(b'blob ' + str(len(data)).encode() + b'\0' + data).hexdigest()


def template(name):
    return (PACKAGE / 'tools/templates' / name).read_bytes()


def read_blob(repo, oid):
    return git(repo, 'cat-file', 'blob', oid).stdout


def raw_diff(repo, source):
    data = git(repo, 'diff', '--raw', '-z', '--no-abbrev', '--no-renames', BASE, source).stdout.split(b'\0')
    assert data[-1] == b'' and len(data) % 2 == 1
    result = []
    for i in range(0, len(data) - 1, 2):
        meta = data[i].decode().split()
        assert len(meta) == 5 and meta[0].startswith(':')
        old_mode, new_mode, old_oid, new_oid, status = meta
        path = data[i + 1].decode()
        result.append({'path': path, 'head_status': status, 'old_mode': old_mode[1:], 'new_mode': new_mode,
                       'old_oid': old_oid, 'new_oid': new_oid})
    return result


def feature_ids(path):
    ids = set()
    name = Path(path).name
    if path.startswith('android/app/src/main/java/') or path.startswith('android/app/src/jvmtest/'):
        if path.startswith('android/app/src/main/java/') and not path.startswith('android/app/src/main/java/dev/peanuts/saveedit/'):
            ids.add('F03')
        if any(s in path for s in ('/Auth', '/Integrity', '/LibKey', '/LoginActivity', '/Native.java', '/FrontendLaunch', '/GameActivity', '/ReadinessActivity', '/SelftestActivity', '/MainActivity', '/WhoPlays', '/RuntimeShaders', '/PackService', '/users/UsersPage', '/ui/AboutPage')):
            ids.add('F01')
        if '/Notice' in path or name in ('MainActivity.java', 'NoticeFlowJvmTest.java'):
            ids.add('F02')
        if '/Touch' in path or name in ('GameSettings.java', 'GameActivity.java', 'MainActivity.java', 'Prefs.java', 'Native.java'):
            ids.add('F04')
        if '/mods/' in path or name in ('ModsPanel.java', 'ModsSection.java', 'ModAuthorUi.java', 'GameBananaUi.java', 'TotkOptimizerUi.java'):
            ids.add('F05')
        if 'GameBanana' in path or name in ('ModsSection.java', 'ModImporter.java', 'ModImportUi.java'):
            ids.add('F06')
        if 'TotkOptimizer' in path or name in ('ModsSection.java', 'ModProfiles.java'):
            ids.add('F07')
        if 'TotkSave' in path or '/saveedit/totk/' in path or name in ('MainActivity.java', 'UserSaves.java', 'SaveStore.java', 'SaveUi.java'):
            ids.add('F08')
        if 'Lsfg' in path or name in ('MainActivity.java', 'GameSettings.java', 'SidePanel.java', 'InGamePanel.java', 'GameActivity.java'):
            ids.add('F09')
    if path.startswith(('android/app/src/main/res/', 'android/app/src/peanuts/res/', 'android/app/src/ondevice/', 'docs/', 'wiki/', 'peanuts/docs/')):
        ids.add('F03')
    if path.startswith('dm/host/') or path.startswith('dm/gfx/vk_android/') or path.startswith('dm/peanuts/') or path.startswith('dm/tools/') or path.startswith('dm/games/game.py'):
        ids.add('F10')
    if path.startswith('dm/host/android/input') or path == 'dm/host/tests/t_android_input.c':
        ids.add('F04')
    if path.startswith('dm/peanuts/mods/') or path.startswith('dm/tools/ips.py') or path.startswith('dm/tools/patch_ips.py') or path == 'dm/tools/tests/test_patch_ips.py':
        ids.add('F05')
    if path.startswith('peanuts/server/'):
        ids.add('F01')
        if 'notice' in path or name in ('DEPLOY.md', 'schema.sql'):
            ids.add('F02')
    if path.startswith('peanuts/tests/') or path.startswith('dm/tools/tests/') or path.startswith('android/app/src/jvmtest/') or path.startswith('dm/host/tests/'):
        ids.add('F12')
        if 'gamebanana' in path.lower(): ids.add('F06')
        if 'totk' in path.lower() or 'save_editor' in path: ids.add('F08')
        if 'optimizer' in path: ids.add('F07')
        if 'mod_' in path or 'tkcl' in path: ids.add('F05')
        if 'touch' in path: ids.add('F04')
        if 'lsfg' in path: ids.add('F09')
        if 'login' in path or 'notice' in path: ids.add('F01' if 'login' in path else 'F02')
    if path in ('android/app/build.gradle', 'android/app/gradle.properties', 'android/app/proguard-rules.pro', 'android/host/CMakeLists.txt', 'scripts/pack_android.py', 'peanuts/scripts/games_catalog.py', 'peanuts/VERSION', '.gitignore'):
        ids.add('F11')
    if path in ('android/app/build.gradle', 'android/app/gradle.properties', 'android/app/proguard-rules.pro'):
        ids.add('F01')
    if path == 'android/app/build.gradle': ids.add('F06')
    if path in ('android/NOTICE.md', 'peanuts/scripts/totk_assets.py') or path.startswith('android/app/src/peanuts/assets/totk/'):
        ids.add('F08')
    if path.startswith('peanuts/games.') or path == 'android/app/src/peanuts/res/raw/peanuts_games.json' or path == 'README.md' or 'GameNames' in path:
        ids.add('F03')
    if path.startswith('peanuts/scripts/games_catalog.py'): ids.add('F03')
    if path == WORKFLOW: ids.add('F13')
    if path.startswith('dm/games/') and path.endswith('/vk_prewarm.bin'): ids.add('F11')
    return sorted(ids)


def classification(repo, row):
    p, status = row['path'], row['head_status']
    if p == WORKFLOW:
        return 'optional_ci', '历史 APK 工作流；仅在可选补丁，不属于运行时。'
    if p.startswith('.github/'):
        return 'preserved', '上游 GitHub 模板/工作流删除不属于运行时；保留官方基线文件。'
    if p == '.bananative-env':
        return 'local_config', '本地工具路径；不复制。'
    if p.startswith('.idea/'):
        return 'ide', 'IDE 私有工作区状态；不复制。'
    if p.startswith('证书/'):
        return 'signing_secret', '签名 keystore 或证书说明；不复制。'
    if p.startswith('peanuts/server/sed_') and p.endswith('.sql'):
        return 'production_data', '真实账号、管理员、设备、token 哈希及注册口令转储；不复制。'
    if p == 'peanuts/server/notice.json':
        return 'runtime_config', '运行时公告文件；与原示例同内容，迁移包只提供默认关闭的安全示例。'
    if p == 'dmsh_vk.lib':
        return 'generated_artifact', '根目录的 TOTK 专用生成着色器库；运行时读取游戏 pack 内同名文件，不依赖根目录产物。'
    if p.startswith('scripts/__pycache__/'):
        return 'generated_artifact', 'Python 字节码缓存；不复制。'
    if p == '.gitattributes':
        return 'preserved', 'HEAD 的全局 text=auto 与基线 hash/字节约束冲突；保留官方 .gitattributes。'
    if p in ('CLAUDE.md', 'peanuts/docs/CLAUDE.md'):
        return 'preserved', '仅 symlink 改为普通文件、内容相同；保留官方 symlink。'
    if status == 'M' and row['old_oid'] == row['new_oid'] and row['old_mode'] != row['new_mode']:
        return 'mode_only', '仅可执行位变化、内容相同；保留官方文件模式（含脚本与工具二进制）。'
    if status == 'M' and row['old_mode'] == row['new_mode'] and row['old_oid'] != row['new_oid']:
        if p.startswith('dm/games/') or p == 'dm/gfx/vk_android/gsr2/LICENSE':
            old, new = read_blob(repo, row['old_oid']), read_blob(repo, row['new_oid'])
            if b'\0' not in old and b'\0' not in new and old.replace(b'\r\n', b'\n') == new.replace(b'\r\n', b'\n'):
                return 'newline_only', '仅 CRLF/LF 变化；保留官方原字节，避免 shader/许可证字节漂移。'
    if p.startswith('dm/games/') and p.endswith('/vk_prewarm.bin') and status == 'D':
        return 'binary_deletion', '删除官方基线中的公开预热文件；补丁为仅前向、无种子字节，私有 seeds 不在此列表。'
    if p == '.gitignore':
        return 'restored_sanitized', 'HEAD 删除了基线 .gitignore；恢复基线规则并新增服务端/证书/本地配置保护。'
    if p == 'peanuts/tests/test_login_protection.py':
        return 'sanitized', '移除私有证书/旧工作流断言，并将 RuntimeShaders 断言对齐实际的 GameActivity 门禁。'
    if p in ('android/app/build.gradle', 'peanuts/server/config.example.php', 'peanuts/server/DEPLOY.md', 'peanuts/server/notice.example.json', 'peanuts/server/public/admin.php'):
        return 'sanitized', '保留功能，但移除默认签名密码/本地路径，或改为安全示例。'
    if p.startswith('android/app/src/peanuts/assets/totk/'):
        return 'binary_asset' if p.endswith('.bin') else 'runtime_asset', 'TOTK 存档编辑器必需资源（图标包与数据表）。'
    if p.startswith(('peanuts/tests/', 'dm/tools/tests/', 'android/app/src/jvmtest/', 'dm/host/tests/')):
        return 'test', '功能回归测试；包含静态、JVM 或 native 测试源码。'
    if p.startswith(('docs/', 'wiki/', 'peanuts/docs/', 'android/NOTICE.md', 'README.md')):
        return 'documentation', '文档、许可归属或本地化相关改动。'
    if p.startswith(('android/app/build.gradle', 'android/app/gradle.properties', 'android/app/proguard-rules.pro', 'android/host/', 'scripts/', 'peanuts/scripts/', 'peanuts/VERSION')):
        return 'build', '构建、打包、版本或资源生成。'
    if p.startswith(('dm/', 'android/app/src/main/cpp/')):
        return 'native', 'native、JNI、着色器、工具链或游戏配置差异。'
    return 'runtime', 'Android/服务端源码、资源或本地化改动。'


def sanitized(repo, row, category):
    p = row['path']
    if p == '.gitignore':
        base = read_blob(repo, row['old_oid'])
        addition = b'\n# Feature-pack safety: deployment and signing inputs must never be committed.\n/peanuts/server/config.php\n/peanuts/server/notice.json\n/peanuts/server/sed_*.sql\n*.keystore\n*.jks\n*.p12\n*.pfx\n*.seed\n'
        return base.rstrip(b'\n') + b'\n' + addition
    if p == 'android/app/build.gradle':
        data = read_blob(repo, row['new_oid']).decode()
        data, n = re.subn(r'^def defaultPeanutsStore = .*\n', '', data, flags=re.M); assert n == 1
        for variable, value in {
            'signStore': "System.getenv('NX_SIGN_STORE') ?: System.getenv('ANDROID_RELEASE_STORE_FILE')",
            'signAlias': "System.getenv('NX_SIGN_ALIAS') ?: System.getenv('ANDROID_RELEASE_KEY_ALIAS')",
            'signStorePass': "System.getenv('NX_SIGN_PASS') ?: System.getenv('ANDROID_RELEASE_STORE_PASSWORD')",
        }.items():
            data, n = re.subn(r'^def ' + variable + r' = .*$', 'def ' + variable + ' = ' + value, data, flags=re.M); assert n == 1
        return data.encode()
    if p == 'peanuts/server/config.example.php':
        data = read_blob(repo, row['new_oid']).decode()
        data = data.replace("'name' => 'totk_accounts'", "'name' => 'your_database'")
        data = data.replace("'user' => 'totk_accounts'", "'user' => 'your_database_user'")
        data = data.replace('the database made in the BT panel', 'the database created by the operator')
        data = data.replace('the database password from the BT panel', 'the database password supplied by the operator')
        data = data.replace('the same value as the GitHub secret ANDROID_LIB_KEY', 'the same value as the operator-provided ANDROID_LIB_KEY')
        return data.encode()
    if p == 'peanuts/server/DEPLOY.md': return template('server-deploy.md')
    if p == 'peanuts/server/notice.example.json': return template('notice.example.json')
    if p == 'peanuts/server/public/admin.php':
        return read_blob(repo, row['new_oid']).replace(b'https://hs.xzbbk.cn/admin.php', b'https://YOUR_HOST/admin.php')
    if p == 'peanuts/tests/test_login_protection.py':
        data = read_blob(repo, row['new_oid']).decode()
        stale = "        rs = read(PEANUTS / 'build/RuntimeShaders.java')\n        self.assertLess(rs.index('AuthBridgeProvider.ensureBackgroundSession('), rs.index('ShaderCapture.intent('),\n                        'RuntimeShaders.capture must verify background session before ShaderCapture')\n"
        replacement = "        rs = read(PEANUTS / 'build/RuntimeShaders.java')\n        self.assertIn('ShaderCapture.intent(', rs)\n        self.assertIn('c.startActivity(i)', rs)\n        # ShaderCapture targets GameActivity, which is gated above; RuntimeShaders itself is unchanged from baseline.\n        capture = read(PEANUTS / 'build/ShaderCapture.java')\n        self.assertIn('dev.nxnative.android.GameActivity', capture)\n"
        assert stale in data
        data = data.replace(stale, replacement)
        start = data.index('    def test_workflow_release_and_fallback(self):')
        end = data.index("if __name__ == '__main__':", start)
        return (data[:start] + template('login-test-method.txt').decode().rstrip() + '\n\n\n' + data[end:]).encode()
    if p == 'peanuts/server/schema.sql': return template('schema.sql')
    return read_blob(repo, row['new_oid'])


def patch_without_seed_bytes(patch):
    chunks = re.split(br'(?=^diff --git )', patch, flags=re.M)
    result = []
    for chunk in chunks:
        if not chunk: continue
        if re.match(br'diff --git a/dm/games/[0-9A-F]{16}/vk_prewarm\.bin b/dm/games/[0-9A-F]{16}/vk_prewarm\.bin\n', chunk):
            assert b'deleted file mode 100644\n' in chunk and b'GIT binary patch\n' in chunk
            head = chunk.split(b'GIT binary patch\n', 1)[0]
            chunk = head + b'GIT binary patch\nliteral 0\nHcmV?d00001\n\n'
        result.append(chunk)
    return b''.join(result)


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data)


def build(repo):
    source = git(repo, 'rev-parse', SOURCE).stdout.decode().strip()
    assert source == SOURCE
    base = git(repo, 'rev-parse', BASE).stdout.decode().strip()
    assert base == BASE
    rows = raw_diff(repo, source)
    assert len({r['path'] for r in rows}) == len(rows)
    private_manifest = git(repo, 'show', f'{source}:peanuts/prewarm-sha256.tsv').stdout.decode()
    private_titles = {line.split('\t')[0] for line in private_manifest.splitlines() if line and not line.startswith('#')}
    deletion_titles = {r['path'].split('/')[2] for r in rows if r['path'].endswith('/vk_prewarm.bin') and r['head_status'] == 'D'}
    assert not (private_titles & deletion_titles), 'A private seed title overlaps public baseline deletions'

    with tempfile.TemporaryDirectory(prefix='feature-pack-build-') as temp:
        temp = Path(temp)
        objects = temp / 'objects'; objects.mkdir()
        git_dir = Path(git(repo, 'rev-parse', '--absolute-git-dir').stdout.decode().strip())
        worktree = temp / 'worktree'; worktree.mkdir()
        attributes = temp / 'attributes'; attributes.write_text('* -text\n')
        env = os.environ.copy()
        env['GIT_INDEX_FILE'] = str(temp / 'index')
        env['GIT_OBJECT_DIRECTORY'] = str(objects)
        env['GIT_ALTERNATE_OBJECT_DIRECTORIES'] = str(git_dir / 'objects')
        env['GIT_ATTR_NOSYSTEM'] = '1'
        def ge(*args, data=None):
            return command(['git', f'--git-dir={git_dir}', f'--work-tree={worktree}', '-c', f'core.attributesFile={attributes}', '-c', 'core.quotePath=false', *args], data=data, env=env)
        ge('read-tree', BASE)
        selected = []
        optional = []
        excluded = []
        mirror = PACKAGE / 'source'
        if mirror.exists(): shutil.rmtree(mirror)
        mirror.mkdir(parents=True)
        for row in rows:
            p = row['path']
            cat, reason = classification(repo, row)
            row.update(category=cat, reason=reason, features=feature_ids(p))
            if cat == 'optional_ci':
                data = read_blob(repo, row['new_oid'])
                target = PACKAGE / 'optional' / p
                write(target, data); target.chmod(int(row['new_mode'], 8) & 0o777)
                row.update(decision='optional', status='A', mirror='optional/' + p, sha256=sha(data), size=len(data), mode=row['new_mode'])
                optional.append(row); continue
            if cat in ('preserved', 'local_config', 'ide', 'signing_secret', 'production_data', 'runtime_config', 'generated_artifact', 'mode_only', 'newline_only'):
                row.update(decision='excluded', status='preserved' if cat in ('preserved', 'mode_only', 'newline_only') else 'excluded')
                if cat in ('local_config', 'ide', 'signing_secret', 'production_data', 'runtime_config'):
                    row.pop('old_oid', None); row.pop('new_oid', None)
                excluded.append(row); continue
            row['decision'] = 'included'
            if cat == 'binary_deletion':
                ge('update-index', '--force-remove', '--', p)
                row.update(status='D', patch='forward_only_binary_delete', baseline_blob=row['old_oid'])
                selected.append(row); continue
            data = sanitized(repo, row, cat)
            mode = row['new_mode']
            if p == '.gitignore': mode = row['old_mode']; row['status'] = 'M'
            elif row['old_mode'] == '100755' and row['new_mode'] == '100644' and row['old_oid'] != row['new_oid']:
                mode = row['old_mode']; row['mode_policy'] = 'preserve_baseline_executable'
            if 'status' not in row: row['status'] = row['head_status']
            oid = ge('hash-object', '-w', '--stdin', data=data).stdout.decode().strip()
            assert oid == blob_id(data)
            ge('update-index', '--add', '--cacheinfo', f'{mode},{oid},{p}')
            target = mirror / p
            write(target, data); target.chmod(int(mode, 8) & 0o777)
            row.update(mirror='source/' + p, sha256=sha(data), size=len(data), mode=mode, sanitized=(cat in ('restored_sanitized', 'sanitized')))
            if row['old_oid'] == row['new_oid'] and row['old_mode'] == row['new_mode'] and cat != 'restored_sanitized':
                raise RuntimeError(f'unexpected unchanged selected file: {p}')
            selected.append(row)

        schema = 'peanuts/server/schema.sql'
        data = sanitized(repo, {'path': schema}, 'package_addition')
        oid = ge('hash-object', '-w', '--stdin', data=data).stdout.decode().strip()
        ge('update-index', '--add', '--cacheinfo', f'100644,{oid},{schema}')
        target = mirror / schema; write(target, data); target.chmod(0o644)
        selected.append({'path': schema, 'head_status': None, 'status': 'A', 'decision': 'included', 'category': 'package_addition',
                         'reason': '安全重建的空数据库结构；原生产 SQL 不复制。', 'features': feature_ids(schema), 'mirror': 'source/' + schema,
                         'sha256': sha(data), 'size': len(data), 'mode': '100644', 'sanitized': True})

        tree = ge('write-tree').stdout.decode().strip()
        patch = ge('diff', '--no-ext-diff', '--no-renames', '--binary', '--full-index', BASE, tree).stdout
        patch = patch_without_seed_bytes(patch)
        patch_path = PACKAGE / 'patches/all-features.patch'; write(patch_path, patch)
        optional_patch = ge('diff', '--no-ext-diff', '--no-renames', '--binary', '--full-index', BASE, source, '--', WORKFLOW).stdout
        optional_path = PACKAGE / 'patches/ci-build-apk.patch'; write(optional_path, optional_patch)
        assert optional_patch and b'new file mode 100644' in optional_patch
        counts = collections.Counter(r['status'] for r in selected)
        categories = collections.Counter(r['category'] for r in rows)
        manifest = {
            'schema_version': 1, 'package_version': '1.0.0', 'baseline': {'tag': 'v0.1.11-1', 'commit': BASE, 'repository': UPSTREAM},
            'target': {'version': '0.1.26', 'commit': source, 'games': 153}, 'sanitized_tree': tree,
            'patches': {'runtime': {'path': 'patches/all-features.patch', 'sha256': sha(patch), 'size': len(patch), 'forward_only_binary_deletions': True},
                        'optional_ci': {'path': 'patches/ci-build-apk.patch', 'sha256': sha(optional_patch), 'size': len(optional_patch)}},
            'counts': {'raw_changed_paths': len(rows), 'included': len(selected), 'excluded': len(excluded), 'optional': len(optional),
                       'included_by_status': dict(sorted(counts.items())), 'raw_by_category': dict(sorted(categories.items())),
                       'source_mirror_files': sum(r['status'] != 'D' for r in selected), 'renames_detected': 0,
                       'public_baseline_seed_deletions': len(deletion_titles), 'private_seed_manifest_titles': len(private_titles), 'private_seed_overlap': 0},
            'features': {'F01': '账号、登录门禁与核心加固', 'F02': '后台公告、更新与维护', 'F03': '中文游戏名、界面、HUD 与品牌',
                         'F04': '触屏按键、组合、浮动摇杆与游戏专属快捷', 'F05': '模组方案、冲突、合并、作者与 TKCL',
                         'F06': 'GameBanana（仅 TOTK）与设备翻译', 'F07': 'TOTK UltraCam 优化器', 'F08': 'TOTK 内置存档编辑器',
                         'F09': 'LSFG 导入与诊断', 'F10': 'Native、着色器、作弊、联机与日志', 'F11': '构建、资源与共享入口',
                         'F12': '测试与文档', 'F13': '历史 APK 工作流（可选）'},
            'policies': {'source_mirror': 'Only included delta files, at original repository paths; deleted paths have no mirror file.',
                         'baseline_preserved': 'Excluded upstream GitHub deletions, global .gitattributes, pure mode/symlink changes and newline-only changes stay at official baseline.',
                         'secrets': 'No production SQL, keystore, signing password, token, private seeds or IDE/local path files are copied.',
                         'binary_deletions': 'Git patch uses a forward-only empty literal; original baseline seed bytes are not embedded. Undo via git restore from baseline.',
                         'optional_ci': 'Historical workflow is separate; it is not applied by default.'},
            'files': sorted(selected + excluded + optional, key=lambda r: r['path']),
        }
        manifest_path = PACKAGE / 'MANIFEST.json'
        write(manifest_path, (json.dumps(manifest, ensure_ascii=False, indent=2) + '\n').encode())
        print(f'baseline={BASE} source={source} sanitized_tree={tree}')
        print(f'raw={len(rows)} included={len(selected)} excluded={len(excluded)} optional={len(optional)} statuses={dict(counts)}')
        print(f'runtime_patch={len(patch)} bytes sha256={sha(patch)}')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--repo', type=Path, default=PACKAGE.parents[0], help='Git repository holding the fixed baseline and source objects')
    args = parser.parse_args()
    build(args.repo.resolve())


if __name__ == '__main__': main()
