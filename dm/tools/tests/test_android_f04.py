"""F04 virtual controls: combinations, per-button overrides, floating FPS look, gestures and game-specific shortcuts."""
import re
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
UP = ROOT / 'android/app/src/main/java/dev/nxnative/android'


class F04Wiring(unittest.TestCase):
    def test_touch_features_and_native_bridge_are_connected(self):
        tc = (UP / 'TouchControlsF04.java').read_text(encoding='utf-8')
        for token in ('MAX_CUSTOM_COMBOS = TouchCombo.MAX', 'controlSettingsDialog(', 'controlVisible',
                      'controlOpacity', 'controlScale', 'editCombos(', 'TouchCombo.parse(', 'TouchCombo.encode(',
                      'SPARKING_ZERO_ID = "010035F022078000"', 'STANDARD_GROUPS = 6, SKILL_GROUPS = 4',
                      'floating', 'touchControlsFloating', 'touchControlsLookSens', 'touchControlsGestures'):
            self.assertIn(token, tc)
        self.assertIn('TouchControlsF04.globalDialog(this', (UP / 'MainActivity.java').read_text(encoding='utf-8'))
        self.assertIn('TouchControlsF04.gameDialog(a, g, again)', (UP / 'GameSettings.java').read_text(encoding='utf-8'))
        self.assertIn('new TouchControlsF04(this, Native.hasInput())', (UP / 'GameActivity.java').read_text(encoding='utf-8'))
        self.assertIn('android.graphics.Rect pictureRect()', tc)
        native = (UP / 'Native.java').read_text(encoding='utf-8')
        for token in ('touch(int action, int pointer, float x, float y, long time)',
                      'touchControlsFloating(boolean on)', 'touchControlsLookSens(float sensitivity)',
                      'touchControlsGestures(long[] keys)'):
            self.assertIn(token, native)
        h = (ROOT / 'dm/host/android/input_map.h').read_text(encoding='utf-8')
        self.assertIn('#define NXT_MAX 32', h)
        self.assertIn('nxin_touch_event(nxin_touch *t, int action, int id, float x, float y, uint64_t now_ms)', h)
        api = (ROOT / 'dm/host/android/input_android.h').read_text(encoding='utf-8')
        for token in ('nxhost_touch_controls_floating(bool on)', 'nxhost_touch_controls_look_sens(float sensitivity)',
                      'nxhost_touch_controls_gestures(const uint64_t keys[16])', 'nxhost_touch_controls_set(const nxhost_touch_control *c, int n)',
                      'nxhost_input_touch(int action, int id, float x, float y, uint64_t now_ms)'):
            self.assertIn(token, api)
        host = (ROOT / 'dm/host/android/input_android.c').read_text(encoding='utf-8')
        for token in ('void nxhost_touch_controls_floating(', 'void nxhost_touch_controls_look_sens(',
                      'void nxhost_touch_controls_gestures(', 'void nxhost_touch_controls_enable(',
                      'void nxhost_touch_layout(', 'int nxhost_touch_controls_set('):
            self.assertIn(token, host)
        jni = (ROOT / 'dm/host/android/jni_android.c').read_text(encoding='utf-8')
        for token in ('{"touchControlsFloating", "(Z)V"', '{"touchControlsLookSens", "(F)V"',
                      '{"touchControlsGestures", "([J)V"'):
            self.assertIn(token, jni)

    def test_combo_codec_and_game_name_map(self):
        javac, java = shutil.which('javac'), shutil.which('java')
        if javac and java:
            with tempfile.TemporaryDirectory(prefix='touch-combo-') as d:
                subprocess.run([javac, '-encoding', 'UTF-8', '-Xlint:all', '-Werror', '-d', d,
                                str(UP / 'TouchCombo.java'),
                                str(ROOT / 'android/app/src/jvmtest/java/dev/nxnative/android/TouchComboJvmTest.java')], check=True)
                subprocess.run([java, '-cp', d, 'dev.nxnative.android.TouchComboJvmTest'], check=True)
            with tempfile.TemporaryDirectory(prefix='game-names-') as d:
                subprocess.run([javac, '-encoding', 'UTF-8', '-Xlint:all', '-Werror', '-d', d,
                                str(ROOT / 'android/app/src/main/java/dev/peanuts/GameNames.java'),
                                str(ROOT / 'android/app/src/jvmtest/java/dev/peanuts/GameNamesJvmTest.java')], check=True)
                subprocess.run([java, '-cp', d, 'dev.peanuts.GameNamesJvmTest'], check=True)
        names_src = ROOT / 'android/app/src/main/java/dev/peanuts/GameNames.java'
        names = names_src.read_text(encoding='utf-8')
        self.assertIn('马力欧卡丁车8 豪华版', names)
        self.assertIn('Mario Kart 8 Deluxe', names)
        self.assertIn('public static boolean matches(', names)
        catalog = (ROOT / 'android/app/src/main/java/dev/peanuts/ui/GameCatalog.java').read_text(encoding='utf-8')
        self.assertIn('g.optString("name_zh"', catalog)
        self.assertIn('searchAliases.add(0, x.english)', catalog)
        rows = [line for line in (ROOT / 'peanuts/games.tsv').read_text(encoding='utf-8').splitlines()
                if line.strip() and not line.startswith('#')]
        mapped = [line for line in rows if len(line.split('\t')) >= 7 and line.split('\t')[6]]
        self.assertEqual(len(mapped), 153)
        self.assertIn('星战花生', (ROOT / 'android/app/build.gradle').read_text(encoding='utf-8'))


if __name__ == '__main__':
    unittest.main()
