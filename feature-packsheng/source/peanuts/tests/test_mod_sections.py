"""The Mods section keeps enabled mods visible, folds disabled mods by default, and leaves their global priority controls intact."""
from pathlib import Path
import unittest

REPO = Path(__file__).resolve().parents[2]
SOURCE = REPO / 'android/app/src/main/java/dev/peanuts/settings/ModsSection.java'


class ModsSectionWiring(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = SOURCE.read_text(encoding='utf-8')

    def test_disabled_mods_are_partitioned_and_folded_by_default(self):
        self.assertIn('private boolean showDisabledMods;', self.source)
        self.assertIn('for (ModStore.Mod m : mods) (m.enabled ? enabledMods : disabledMods).add(m)', self.source)
        self.assertIn('modGroupHeader("未启用", disabledMods.size(), false', self.source)
        self.assertIn('m.enabled ? "✓ 已启用" : "○ 未启用"', self.source)
        self.assertIn('readiness = "⚒ 启用后需构建"', self.source)
        self.assertIn('readiness = "◷ 启用后生效"', self.source)
        self.assertIn('if (showDisabledMods) appendModRows(disabledMods', self.source)
        self.assertIn('showDisabledMods = !showDisabledMods;', self.source)

    def test_switches_and_global_priority_management_remain_available(self):
        self.assertIn('Switch toggle = new Switch(a);', self.source)
        self.assertIn('setOnCheckedChangeListener((button, on)', self.source)
        self.assertIn('setEnabled(m, on, button)', self.source)
        self.assertIn('private void modActions(ModStore.Mod m, View anchor)', self.source)
        self.assertIn('ui.button("调整优先级"', self.source)
        self.assertIn('private void orderSheet()', self.source)
        self.assertIn('ModProfiles.setOrder(ModRuntime.modsRoot(home), titleId, folders)', self.source)

    def test_names_and_install_dates_are_display_only(self):
        self.assertIn('GameBananaTranslator.translate(a, original', self.source)
        self.assertIn('"原名：" + original', self.source)
        self.assertIn('ModAddedTime.label(m.addedAt)', self.source)
        self.assertIn('"添加时间未知"', self.source)
        self.assertIn('文件夹和配置不会改写', self.source)
        self.assertNotIn('m.name = result.text', self.source)


if __name__ == '__main__':
    unittest.main()
