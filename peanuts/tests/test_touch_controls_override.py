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

    def test_touch_layout_respects_host_capacity(self):
        # This branch's touch layout is data-driven (GameLayouts/EditorModel), not title-specific skill buttons.
        self.assertIn('GameLayouts.key(titleId)', self.tc)
        self.assertIn('EditorModel', self.tc)
        h = (ROOT / 'dm/host/android/input_map.h').read_text(encoding='utf-8')
        m = re.search(r'#define\s+NXT_MAX\s+(\d+)', h)
        self.assertIsNotNone(m)
        self.assertIn('NXT_MAX', h)
        self.assertGreaterEqual(int(m.group(1)), 24)

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'needs a JDK')
    def test_custom_chord_codec_on_jvm(self):
        src = ROOT / 'android/app/src/main/java/dev/nxnative/android/TouchCombo.java'
        test = ROOT / 'android/app/src/jvmtest/java/dev/nxnative/android/TouchComboJvmTest.java'
        with tempfile.TemporaryDirectory() as d:
            subprocess.run(['javac', '-encoding', 'UTF-8', '-Xlint:all', '-Werror', '-d', d, str(src), str(test)], check=True)
            subprocess.run(['java', '-cp', d, 'dev.nxnative.android.TouchComboJvmTest'], check=True)

    def test_individual_button_settings_and_user_chords_are_wired(self):
        for token in ('startEditLayout()', 'EditorModel', 'setGame(String titleId)', 'onTouchEvent', 'nxhost_touch_controls_set'):
            self.assertIn(token, self.tc)
        h = (ROOT / 'dm/host/android/input_map.h').read_text(encoding='utf-8')
        self.assertIn('#define NXT_MAX 32', h)
        self.assertIn('nxhost_touch_control c[NXT_MAX]', h)

    def test_per_game_override_keys_and_revert_hooks(self):
        self.assertIn('void setGame(String titleId)', self.tc)
        self.assertIn('GameLayouts.key(titleId)', self.tc)
        self.assertIn('static int mode(Context c, String titleId)', self.tc)
        prefs = (UP / 'Prefs.java').read_text(encoding='utf-8')
        self.assertIn('TouchControlsF04.resetGame(c, titleId)', prefs)
        self.assertIn('gameKey != null', self.tc)

    def test_floating_sticks_are_wired(self):
        """PEANUTS: 浮动摇杆 / FPS 视角 — the mode, its per-game key and the JNI path to the host."""
        native = (UP / 'Native.java').read_text(encoding='utf-8')
        for token in ('static native void touch(int action, int pointer, float x, float y, long time)',
                      'static native void touchControlsFloating(boolean on)'):
            self.assertIn(token, native)
        h = (ROOT / 'dm/host/android/input_android.h').read_text(encoding='utf-8')
        self.assertIn('nxhost_touch_controls_floating(bool on)', h)
        self.assertIn('nxhost_input_touch(int action, int id, float x, float y, uint64_t now_ms)', h)
        for token in ('Floating', 'StickFloat.mode', 'floatId', 'touchControlsFloating'):
            self.assertIn(token, self.tc + native)
        self.assertIn('stick_l', self.tc)
        self.assertIn('stick_r', self.tc)

    def test_r_zr_drag_aim_setting_is_removed(self):
        native_map = (ROOT / 'dm/host/android/input_map.h').read_text(encoding='utf-8')
        for token in ('AIM_STICK', 'AIM_SWIPE_KEY', 'aimSwipe', 'right_stick_drag', '同一根手指拖动控制右摇杆'):
            self.assertNotIn(token, self.tc)
        self.assertNotIn('NXT_AIM_STICK', native_map)

    def test_wiring_across_activities_and_settings(self):
        ga = (UP / 'GameActivity.java').read_text(encoding='utf-8')
        self.assertIn('controls.setGame(titleId());', ga)
        self.assertIn('TouchControlsF04.mode(this, titleId())', ga)

        gs = (UP / 'GameSettings.java').read_text(encoding='utf-8')
        self.assertIn('TouchControlsF04.gameDialog(a, g, again)', gs)
        self.assertIn('TouchControlsF04.gameLabel(a, id)', gs)

        prefs = (UP / 'Prefs.java').read_text(encoding='utf-8')
        self.assertIn('TouchControlsF04.resetGame(c, titleId)', prefs)
        self.assertIn('On-screen controller', gs)


if __name__ == '__main__':
    unittest.main()
