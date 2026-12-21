"""Focused F11/F12 integration smoke checks for build resources and diagnostics/regression wiring."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]


class FeatureF11F12(unittest.TestCase):
    def test_build_resource_and_version_entrypoints(self):
        self.assertTrue((ROOT / "android/app/proguard-rules.pro").is_file())
        self.assertEqual((ROOT / "peanuts/VERSION").read_text().strip(), "0.2.3.2")
        self.assertIn("0.2.3.2-zh-CN", (ROOT / ".github/workflows/android-apk.yml").read_text())
        self.assertIn("F01-F12", (ROOT / ".github/workflows/android-apk.yml").read_text())

    def test_diagnostics_and_policy_regression_are_in_ci(self):
        workflow = (ROOT / ".github/workflows/android-apk.yml").read_text()
        self.assertIn("test_adaptive_performance.py", workflow)
        self.assertIn("test_feature_f11_f12.py", workflow)
        policy_test = (ROOT / "android/app/src/jvmtest/java/dev/nxnative/android/LsfgPolicyJvmTest.java").read_text()
        self.assertIn("red caps at 2x", policy_test)
        self.assertIn("cannot reduce the adaptive multiplier below 2x", policy_test)


if __name__ == "__main__":
    unittest.main()
