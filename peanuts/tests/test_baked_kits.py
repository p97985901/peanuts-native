#!/usr/bin/env python3
"""Validate every build-kit asset in the assembled release APK and report measured sizes."""
import hashlib
import sys
import zipfile
from pathlib import Path

BASELINE_APK_BYTES = 37_341_053


def main(apk_path: str) -> None:
    apk = Path(apk_path)
    with zipfile.ZipFile(apk) as z:
        names = set(z.namelist())
        manifest_name = 'assets/kits/manifest.tsv'
        assert manifest_name in names, 'APK is missing baked kit manifest'
        manifest = z.read(manifest_name).decode('utf-8')
        rows = [line.split('\t') for line in manifest.splitlines() if line and not line.startswith('#')]
        assert rows, 'baked kit manifest has no game rows'
        unique_files = set()
        raw_bytes = 0
        zip_asset_bytes = 0
        for row in rows:
            assert len(row) >= 7, f'malformed manifest row: {row!r}'
            title_id, version, filename, declared_size, expected_sha = row[:5]
            assert filename not in unique_files, f'duplicate kit file in manifest: {filename}'
            unique_files.add(filename)
            asset = f'assets/kits/files/{filename}'
            assert asset in names, f'{title_id}: missing APK asset {asset}'
            info = z.getinfo(asset)
            assert info.compress_type == zipfile.ZIP_STORED, f'{asset} unexpectedly recompressed in APK'
            data = z.read(asset)
            assert len(data) == int(declared_size), f'{title_id}: manifest size mismatch'
            assert hashlib.sha256(data).hexdigest() == expected_sha, f'{title_id}: kit SHA-256 mismatch'
            zip_asset_bytes += len(data)
            with zipfile.ZipFile(__import__('io').BytesIO(data)) as kit:
                files = [i for i in kit.infolist() if not i.is_dir() and i.filename != 'kit.tsv']
                assert any(i.filename == f'dm/games/{title_id}/game.tsv' for i in files), f'{title_id}: kit lacks game.tsv'
                assert all(not i.filename.endswith('.py') for i in files), f'{title_id}: kit contains code'
                raw_bytes += sum(i.file_size for i in files)
        assert len(unique_files) == len(rows)
    apk_bytes = apk.stat().st_size
    print(f'Baked kits: {len(rows)} games; raw payload {raw_bytes} bytes; kit ZIP assets {zip_asset_bytes} bytes')
    print(f'APK: {apk_bytes} bytes; delta vs previous artifact {apk_bytes - BASELINE_APK_BYTES} bytes; previous {BASELINE_APK_BYTES} bytes')


if __name__ == '__main__':
    if len(sys.argv) != 2:
        raise SystemExit('usage: test_baked_kits.py RELEASE.apk')
    main(sys.argv[1])
