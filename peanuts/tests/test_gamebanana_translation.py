"""GameBanana metadata translation stays on-device and never rewrites the downloaded mod archive."""
from pathlib import Path
import unittest

REPO = Path(__file__).resolve().parents[2]
APP = REPO / 'android/app/src/main/java/dev/peanuts'
TRANSLATOR = APP / 'mods/GameBananaTranslator.java'
UI = APP / 'settings/GameBananaUi.java'
CLIENT = APP / 'mods/GameBananaClient.java'
IMPORTER = APP / 'mods/ModImporter.java'
IMPORT_UI = APP / 'mods/ModImportUi.java'
MODS_SECTION = APP / 'settings/ModsSection.java'
MOD_KIT_GET = APP / 'ui/ModKitGet.java'
GRADLE = REPO / 'android/app/build.gradle'


class GameBananaTranslationWiring(unittest.TestCase):
    def test_uses_on_device_mlkit_and_a_bounded_local_cache(self):
        gradle = GRADLE.read_text(encoding='utf-8')
        source = TRANSLATOR.read_text(encoding='utf-8')
        self.assertIn("com.google.mlkit:language-id:17.0.6", gradle)
        self.assertIn("com.google.mlkit:translate:17.0.3", gradle)
        self.assertIn('LanguageIdentification.getClient()', source)
        self.assertIn('Translation.getClient(options)', source)
        self.assertIn('downloadModelIfNeeded', source)
        self.assertIn('translator.translate(original)', source)
        self.assertIn('TranslateLanguage.CHINESE', source)
        self.assertIn('TranslateLanguage.ENGLISH', source)
        self.assertIn('translateToEnglish', source)
        self.assertIn('getSharedPreferences(PREFERENCES', source)
        self.assertIn('MAX_CACHE_ENTRIES = 500', source)
        self.assertIn('new Result(original, false, false)', source)

    def test_feed_and_details_translate_only_display_metadata(self):
        ui = UI.read_text(encoding='utf-8')
        client = CLIENT.read_text(encoding='utf-8')
        self.assertIn('GameBananaTranslator.translate(a, record.name', ui)
        self.assertIn('GameBananaTranslator.translate(a, submission.name', ui)
        self.assertIn('GameBananaTranslator.translate(a, field.original', ui)
        self.assertIn('显示中文译文', ui)
        self.assertIn('显示原文', ui)
        self.assertIn('originalName.setText("原文：" + record.name)', ui)
        self.assertIn('GameBananaClient.download(staging, file', ui)
        self.assertIn('safeFileName(file.name)', client)
        self.assertIn('file.description', ui)

    def test_mod_install_prompts_are_chinese_and_gamebanana_uses_shared_importer(self):
        importer = IMPORTER.read_text(encoding='utf-8')
        import_ui = IMPORT_UI.read_text(encoding='utf-8')
        mods = MODS_SECTION.read_text(encoding='utf-8')
        mod_kit_get = MOD_KIT_GET.read_text(encoding='utf-8')
        self.assertIn('未找到 romfs、exefs 或 cheats 模组文件夹', importer)
        self.assertIn('此模组适用于其他游戏', importer)
        self.assertIn('正在检查可用空间', import_ui)
        self.assertIn('已安装“', import_ui)
        self.assertIn('无法下载或校验模组套件', mod_kit_get)
        self.assertNotIn('No romfs, exefs or cheats folder found', importer)
        self.assertNotIn('Installed " + installed', import_ui)
        self.assertIn('GameBananaTranslator.translate(a, original', mods)
        self.assertIn('installGameBanana', mods)
        self.assertIn('importDownloadedArchive', import_ui)
        self.assertIn('GameBanana: importing verified staged archive', import_ui)


if __name__ == '__main__':
    unittest.main()
