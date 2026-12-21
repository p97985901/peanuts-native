"""GameBanana's TotK catalog must use the live v11 listing/search routes, not silently return an empty filtered page."""
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
APP = REPO / 'android/app/src'
MODS = APP / 'main/java/dev/peanuts/mods'
CLIENT = MODS / 'GameBananaClient.java'
URLS = MODS / 'GameBananaFeedUrl.java'
QUERY = MODS / 'GameBananaSearchQuery.java'
TEST = APP / 'jvmtest/java/dev/peanuts/mods/GameBananaFeedJvmTest.java'
QUERY_TEST = APP / 'jvmtest/java/dev/peanuts/mods/GameBananaSearchQueryJvmTest.java'


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'no JDK')
class GameBananaFeedJvm(unittest.TestCase):
    def test_routes_and_encoding(self):
        with tempfile.TemporaryDirectory(prefix='gamebanana_feed_') as t:
            subprocess.run(['javac', '-encoding', 'UTF-8', '-Xlint:all', '-Werror', '-d', t,
                            str(URLS), str(QUERY), str(TEST), str(QUERY_TEST)],
                           check=True, capture_output=True, text=True)
            result = subprocess.run(['java', '-cp', t, 'dev.peanuts.mods.GameBananaFeedJvmTest'],
                                    check=True, capture_output=True, text=True)
            self.assertEqual(result.stdout.strip(), 'ok')
            query = subprocess.run(['java', '-cp', t, 'dev.peanuts.mods.GameBananaSearchQueryJvmTest'],
                                   check=True, capture_output=True, text=True)
            self.assertEqual(query.stdout.strip(), 'ok')


class GameBananaFeedWiring(unittest.TestCase):
    def test_client_uses_the_regression_tested_routes(self):
        source = CLIENT.read_text(encoding='utf-8')
        self.assertIn('https://gamebanana.com/apiv11/', source)
        self.assertIn('GameBananaFeedUrl.path(TOTK_GAME_ID, q, page)', source)
        self.assertIn('if (records == null) throw new IOException(', source)
        self.assertNotIn('Generic_ContentRatings', source)
        self.assertNotIn('Generic_Featured', source)
        self.assertNotIn('Generic_Name', source)

    def test_ui_describes_latest_feed_and_validates_short_searches(self):
        ui = (APP / 'main/java/dev/peanuts/settings/GameBananaUi.java').read_text(encoding='utf-8')
        self.assertIn('button("最新模组"', ui)
        self.assertIn('搜索词至少需要 2 个字符。', ui)
        self.assertIn('feed.totalRecords', ui)
        self.assertIn('GameBananaSearchQuery.needsEnglishTranslation(originalQuery)', ui)
        self.assertIn('GameBananaTranslator.translateToEnglish(a, originalQuery', ui)
        self.assertIn('实际查询', ui)
        self.assertIn('按原始关键词搜索', ui)

    def test_ui_supports_a_bounded_manual_page_jump(self):
        ui = (APP / 'main/java/dev/peanuts/settings/GameBananaUi.java').read_text(encoding='utf-8')
        self.assertIn('pageLabel.setOnClickListener(v -> choosePage())', ui)
        self.assertIn('input.setInputType(InputType.TYPE_CLASS_NUMBER)', ui)
        self.assertIn('private static final int MAX_PAGE_NUMBER = 1001', ui)
        self.assertIn('targetPage < 1 || targetPage > maximum', ui)
        self.assertIn('page = targetPage - 1', ui)
        self.assertIn('点按输入页码', ui)


if __name__ == '__main__':
    unittest.main()
