"""Per-game virtual controls, per-button options, custom simultaneous chords, and Sparking! ZERO shortcuts."""
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
JAVA = ROOT / 'android/app/src/main/java'
UP = JAVA / 'dev/nxnative/android'
UI = JAVA / 'dev/peanuts/ui'


class TouchControlsOverrideTests(unittest.TestCase):
    def setUp(self):
        self.tc = (UP / 'TouchControls.java').read_text(encoding='utf-8')

    def test_sparking_zero_four_independent_skill_buttons(self):
        self.assertIn('SPARKING_ZERO_ID = "010035F022078000"', self.tc)
        self.assertIn('STANDARD_GROUPS = 6, SKILL_GROUPS = 4', self.tc)
        self.assertIn('GROUPS = STANDARD_GROUPS + SKILL_GROUPS + MAX_CUSTOM_COMBOS', self.tc)
        self.assertIn('MAX_CUSTOM_COMBOS = TouchCombo.MAX', self.tc)
        for idx, mask, label in (
            (6, 'UP | B', '技能2'),
            (7, 'ZL | X', '必杀1'),
            (8, 'ZL | UP | X', '必杀2'),
            (9, 'ZL | DOWN | X', '终极技'),
        ):
            self.assertIn(f'add(BUTTON, {mask}, 0, SHAPE_ROUND, {idx},', self.tc)
            self.assertIn(f'"{label}"', self.tc)
        # 15 standard controls + 4 game-specific skills + up to 8 custom chords = 27, within the host's fixed arrays.
        h = (ROOT / 'dm/host/android/input_map.h').read_text(encoding='utf-8')
        m = re.search(r'#define\s+NXT_MAX\s+(\d+)', h)
        self.assertIsNotNone(m)
        nxt_max = int(m.group(1))
        self.assertIn(f'MAX = {nxt_max}', self.tc)
        self.assertLessEqual(27, nxt_max)

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'needs a JDK')
    def test_custom_chord_codec_on_jvm(self):
        src = ROOT / 'android/app/src/main/java/dev/nxnative/android/TouchCombo.java'
        test = ROOT / 'android/app/src/jvmtest/java/dev/nxnative/android/TouchComboJvmTest.java'
        with tempfile.TemporaryDirectory() as d:
            subprocess.run(['javac', '-encoding', 'UTF-8', '-Xlint:all', '-Werror', '-d', d, str(src), str(test)], check=True)
            subprocess.run(['java', '-cp', d, 'dev.nxnative.android.TouchComboJvmTest'], check=True)

    def test_individual_button_settings_and_user_chords_are_wired(self):
        for token in ('singleButtonMode', 'controlSettingsDialog(', 'controlVisible', 'controlOpacity', 'controlScale',
                      'editCombos(', 'TouchCombo.parse(', 'TouchCombo.encode(', 'ZL | X', 'onTouchEvent'):
            self.assertIn(token, self.tc)
        h = (ROOT / 'dm/host/android/input_map.h').read_text(encoding='utf-8')
        self.assertIn('#define NXT_MAX 32', h)
        native = (UP / 'MainActivity.java').read_text(encoding='utf-8')
        self.assertIn('TouchControls.editCombos(this, null', native)

    def test_per_game_override_keys_and_revert_hooks(self):
        for token in (
            'void setGame(String id)',
            'static boolean isCustom(Context c, String titleId)',
            'static void revertToGlobal(Context c, String titleId)',
            'static void resetGame(Context c, String titleId)',
            'static void resetGlobalLayout(Context c)',
            'static int mode(Context c, String titleId)',
            'static boolean toggleButton(Context c, String titleId)',
            'static String gameLabel(Context c, String titleId)',
            'static void gameDialog(Activity a, Game g, Runnable again)',
        ):
            self.assertIn(token, self.tc)

    def test_floating_sticks_are_wired(self):
        """PEANUTS: 浮动摇杆 / FPS 视角 — the mode, its per-game key and the JNI path to the host."""
        native = (UP / 'Native.java').read_text(encoding='utf-8')
        for token in ('static native void touch(int action, int pointer, float x, float y, long time)',
                      'static native void touchControlsFloating(boolean on)'):
            self.assertIn(token, native)
        h = (ROOT / 'dm/host/android/input_android.h').read_text(encoding='utf-8')
        self.assertIn('nxhost_touch_controls_floating(bool on)', h)
        self.assertIn('nxhost_input_touch(int action, int id, float x, float y, uint64_t now)', h)
        for token in ('floating', 'touchControlsFloating', 'float[8]', 'heartbeat'):
            self.assertIn(token, self.tc)
        # off by default, on only when the per-game or global key says so
        self.assertIn('"floating", false', self.tc)

    def test_r_zr_drag_aim_setting_is_removed(self):
        native_map = (ROOT / 'dm/host/android/input_map.h').read_text(encoding='utf-8')
        for token in ('AIM_STICK', 'AIM_SWIPE_KEY', 'aimSwipe', 'right_stick_drag', '同一根手指拖动控制右摇杆'):
            self.assertNotIn(token, self.tc)
        self.assertNotIn('NXT_AIM_STICK', native_map)

    def test_wiring_across_activities_and_settings(self):
        ga = (UP / 'GameActivity.java').read_text(encoding='utf-8')
        self.assertIn('controls.setGame(id);', ga)
        self.assertIn('controls.setMode(TouchControls.mode(this, id));', ga)

        gs = (UP / 'GameSettings.java').read_text(encoding='utf-8')
        self.assertIn('TouchControls.gameDialog(a, g, again)', gs)
        self.assertIn('TouchControls.gameLabel(a, id)', gs)

        prefs = (UP / 'Prefs.java').read_text(encoding='utf-8')
        self.assertIn('TouchControls.resetGame(c, titleId);', prefs)

        areas = (UI / 'GameAreas.java').read_text(encoding='utf-8')
        help_src = (UI / 'GameHelp.java').read_text(encoding='utf-8')
        self.assertIn('"屏幕虚拟按键", "touch-controls"', areas)
        self.assertIn('m.put("屏幕虚拟按键",', help_src)
        self.assertTrue((ROOT / 'android/app/src/peanuts/res/drawable/pi_touch_controls.xml').is_file())


if __name__ == '__main__':
    unittest.main()
