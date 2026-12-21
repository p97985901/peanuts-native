from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]


class CoopProbeObservability(unittest.TestCase):
    def test_enabled_config_has_entry_and_failure_logs(self):
        host = (ROOT / "dm/peanuts/peanuts.c").read_text()
        rt = (ROOT / "dm/peanuts/rt/peanuts_rt.cpp").read_text()
        self.assertIn("rt_probe_enabled_from_mailbox(data_dir)", host)
        self.assertIn("[coop-probe] config enabled=%d", host)
        self.assertIn("code=MAIN_MODULE_MISSING", host)
        self.assertIn("code=PACKAGE_NOT_FOUND", host)
        self.assertIn("code=COMPANION_DISABLED", host)
        self.assertIn("[coop-probe] runtime_entry enabled=1", rt)
        self.assertIn("[coop-probe] install_failed code={}", rt)
        self.assertIn("[coop-probe] state_read_failed code=STATE_MISSING_OR_INVALID", rt)
        self.assertIn("[coop-probe] first_trigger frame={}", rt)
        self.assertIn("[coop-probe] spawn actor=", rt)
        self.assertIn("[coop-probe] error code={}", rt)

    def test_version_036_and_code_are_consistent(self):
        self.assertEqual((ROOT / "peanuts/VERSION").read_text().strip(), "0.2.3.6")
        workflow = (ROOT / ".github/workflows/android-apk.yml").read_text()
        self.assertIn("0.2.3.6-zh-CN", workflow)
        self.assertIn("versionCode='200306'", workflow)
        self.assertIn("${{ inputs.nxVersion || '0.2.3.6-zh-CN' }}-signed-APK", workflow)
        regression = (ROOT / "peanuts/tests/test_feature_f11_f12.py").read_text()
        self.assertIn("0.2.3.6", regression)


if __name__ == "__main__":
    unittest.main()
