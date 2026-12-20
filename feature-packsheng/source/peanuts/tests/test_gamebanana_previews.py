"""GameBanana previews render inline through a bounded HTTPS-only image loader."""
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / 'android/app/src'
MODS = APP / 'main/java/dev/peanuts/mods'
POLICY = MODS / 'GameBananaImagePolicy.java'
IMAGES = MODS / 'GameBananaImages.java'
UI = APP / 'main/java/dev/peanuts/settings/GameBananaUi.java'
JVM_TEST = APP / 'jvmtest/java/dev/peanuts/mods/GameBananaImagePolicyJvmTest.java'


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'no JDK')
class GameBananaPreviewPolicyJvm(unittest.TestCase):
    def test_host_allow_list_and_redirects(self):
        with tempfile.TemporaryDirectory(prefix='gamebanana_preview_') as directory:
            subprocess.run(['javac', '-encoding', 'UTF-8', '-Xlint:all', '-Werror', '-d', directory,
                            str(POLICY), str(JVM_TEST)], check=True, capture_output=True, text=True)
            result = subprocess.run(['java', '-cp', directory, 'dev.peanuts.mods.GameBananaImagePolicyJvmTest'],
                                    check=True, capture_output=True, text=True)
            self.assertEqual(result.stdout.strip(), 'ok')


class GameBananaPreviewWiring(unittest.TestCase):
    def test_detail_uses_inline_images_instead_of_printing_urls(self):
        ui = UI.read_text(encoding='utf-8')
        self.assertIn('GameBananaImages.load(a, slot.url', ui)
        self.assertIn('ImageView.ScaleType.FIT_CENTER', ui)
        self.assertIn('showPreviewImage(slot.url, picture)', ui)
        self.assertIn('openPreviewOriginal(slot.url)', ui)
        self.assertNotIn('previews.append(submission.previews.get(i))', ui)

    def test_loader_bounds_download_decode_and_cache(self):
        images = IMAGES.read_text(encoding='utf-8')
        policy = POLICY.read_text(encoding='utf-8')
        self.assertIn('MAX_BYTES = 8 * 1024 * 1024', images)
        self.assertIn('MAX_PIXELS = 48_000_000L', images)
        self.assertIn('MAX_REDIRECTS = 4', images)
        self.assertIn('setInstanceFollowRedirects(false)', images)
        self.assertIn('GameBananaImagePolicy.allows(current)', images)
        self.assertIn('MAX_DISK_BYTES = 32L * 1024 * 1024', images)
        self.assertIn('url.getUserInfo() != null', policy)
        self.assertIn('host.endsWith(".gamebanana.com")', policy)


if __name__ == '__main__':
    unittest.main()
