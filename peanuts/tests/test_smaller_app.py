"""Build-kit migration UI remains absent now that every APK carries the complete kit set."""
import unittest
from pathlib import Path

APP = Path(__file__).resolve().parents[2] / 'android/app'


def read(p): return p.read_text(encoding='utf-8')


class SmallerApp(unittest.TestCase):
    def test_no_first_run_download_prompt_or_network_action(self):
        ui = read(APP / 'src/main/java/dev/peanuts/ui/SmallerApp.java')
        self.assertIn('no download prompt', ui)
        self.assertNotIn('Kits.allow(', ui)
        self.assertNotIn('KitsUi.download(', ui)
        self.assertNotIn('https://', ui)

    def test_assets_fetch_is_the_only_build_kit_path(self):
        k = read(APP / 'src/main/java/dev/peanuts/build/Kits.java')
        fetch = k[k.index('public static File fetch('):k.index('/** Games whose last fetch')]
        self.assertIn('getAssets().open("kits/files/"', fetch)
        self.assertIn('matches(tmp, k.sha256)', fetch)
        self.assertNotIn('download(', fetch)
        self.assertIn('SmallerApp.offer(a, ids, packs);', read(APP / 'src/main/java/dev/peanuts/ui/Library.java'))


if __name__ == '__main__':
    unittest.main()
