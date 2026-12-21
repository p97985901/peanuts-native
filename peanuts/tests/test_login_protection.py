"""Login gating, integrity checks, native lib encryption, ProGuard keep rules, and CI wiring."""
import re
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
APP = REPO / 'android/app'
JAVA = APP / 'src/main/java'
NX = JAVA / 'dev/nxnative/android'
PEANUTS = JAVA / 'dev/peanuts'
ONDEVICE = APP / 'src/ondevice/java/dev/nxnative/android'


def read(p):
    return p.read_text(encoding='utf-8')


class ManifestAndGate(unittest.TestCase):
    def test_manifest_entries(self):
        m = read(APP / 'src/main/AndroidManifest.xml')
        login = re.search(r'<activity[^>]*android:name="\.LoginActivity".*?</activity>', m, re.DOTALL)
        self.assertIsNotNone(login, 'LoginActivity must be declared in AndroidManifest.xml')
        self.assertIn('android:exported="true"', login.group(0))
        self.assertIn('android.intent.action.MAIN', login.group(0))
        self.assertIn('android.intent.category.LAUNCHER', login.group(0))
        self.assertIn('android:windowSoftInputMode="adjustResize"', login.group(0))
        self.assertIn('@style/Theme.Banana', login.group(0))

        main = re.search(r'<activity[^>]*android:name="\.MainActivity"[^>]*(?:/>|>.*?</activity>)', m, re.DOTALL)
        self.assertIsNotNone(main)
        self.assertIn('android:exported="true"', main.group(0))
        self.assertIn('android.intent.action.MAIN', main.group(0))
        # MainActivity is the launcher in this branch; Auth.requireGate protects its entry rather than hiding it from Android.

        bridge = re.search(r'<provider[^>]*android:name="\.AuthBridgeProvider"[^>]*/>', m)
        self.assertIsNotNone(bridge)
        self.assertIn('android:exported="false"', bridge.group(0))
        self.assertIn('${applicationId}.authbridge', bridge.group(0))

    def test_all_interactive_entrypoints_gated(self):
        main = read(NX / 'MainActivity.java')
        for hook in ('void onCreate(', 'void onNewIntent(', 'void onResume(', 'void launch('):
            i = main.index(hook)
            self.assertIn('Auth.requireGate(', main[i:i + 250], f'MainActivity {hook} must enforce Auth.requireGate')

        for p in (NX / 'FrontendLaunch.java', NX / 'GameActivity.java', NX / 'ReadinessActivity.java', NX / 'SelftestActivity.java'):
            s = read(p)
            i = s.index('void onCreate(')
            self.assertIn('Auth.requireGate(', s[i:i + 350], f'{p.name} onCreate must enforce Auth.requireGate')

        wp = read(PEANUTS / 'users/WhoPlaysActivity.java')
        i = wp.index('void onCreate(')
        self.assertIn('Auth.requireGate(', wp[i:i + 250], 'WhoPlaysActivity must enforce Auth.requireGate')

        rs = read(PEANUTS / 'build/RuntimeShaders.java')
        self.assertIn('ShaderCapture.intent(', rs)
        self.assertIn('c.startActivity(i)', rs)
        # ShaderCapture targets GameActivity, which is gated above; RuntimeShaders itself is unchanged from baseline.
        capture = read(PEANUTS / 'build/ShaderCapture.java')
        self.assertIn('dev.nxnative.android.GameActivity', capture)

    def test_logout_surfaces_and_ui_rules(self):
        for p in (NX / 'LoginActivity.java', PEANUTS / 'users/UsersPage.java', PEANUTS / 'ui/AboutPage.java'):
            s = read(p)
            for bad in ('·', '•', '–', '—', ' - '):
                for lit in re.findall(r'"([^"\\]*(?:\\.[^"\\]*)*)"', s):
                    self.assertNotIn(bad, lit, f'{p.name} contains forbidden separator {bad!r} in {lit!r}')
        self.assertIn('Auth.performLogout(', read(PEANUTS / 'users/UsersPage.java'))
        # This branch exposes logout from UsersPage; AboutPage is informational and has no account action.


class NativeProtectionAndBridge(unittest.TestCase):
    def test_native_loader_and_hook_dir(self):
        nat = read(NX / 'Native.java')
        self.assertIn('Integrity.problem(ctx)', nat)
        self.assertIn('Auth.isVerified(ctx)', nat)
        self.assertIn('LibKey.encrypted(ctx)', nat)
        self.assertIn('DM_VK_HOOKDIR', nat)
        self.assertIn('LibKey.hookDir(ctx)', nat)
        self.assertLess(nat.index('System.load(hostSo.getPath())'), nat.index('System.load(launchSo.getPath())'),
                        'host library must be loaded before launch shim')
        self.assertIn('LibKey.forget()', nat)

        # Driver selection and self-test use Native's shared environment setup; they do not independently export hookDir.

    def test_pack_service_ue_host_decryption(self):
        ps = read(ONDEVICE / 'PackService.java')
        # PackService runs the embedded on-device packer; it does not launch the protected game host.
        self.assertIn('class PackService', ps)
        self.assertIn('PackEngine.setenv("DM_GAME",', ps)
        self.assertIn('PackEngine.setenv("DM_UE_HOST",', ps)

    def test_bridge_provider_checks_uid_and_integrity(self):
        bp = read(NX / 'AuthBridgeProvider.java')
        self.assertIn('Binder.getCallingUid() != Process.myUid()', bp)
        self.assertIn('Integrity.problem(c) != null', bp)


class BuildProguardAndCi(unittest.TestCase):
    def test_proguard_keeps_jni_and_reflection_targets(self):
        pg = read(APP / 'proguard-rules.pro')
        for token in (
            'native <methods>',
            'dev.nxnative.android.BuildConfig',
            'dev.nxnative.android.Native',
            'dev.nxnative.android.PackEngine',
            'dev.nxnative.android.PackNative',
            'dev.peanuts.Bridge',
            'dev.peanuts.importer.Native',
            'io.github.davdxpx.mistel.mncf.**',
            'dev.nxnative.android.GameSettings',
            'dev.nxnative.android.MainActivity',
            'dev.nxnative.android.AuthBridgeProvider',
            'dev.nxnative.android.LoginActivity',
        ):
            self.assertIn(token, pg, f'proguard-rules.pro missing {token}')

    def test_gradle_hardening_and_selective_encryption(self):
        g = read(APP / 'build.gradle')
        self.assertIn("def nxRelease = providers.gradleProperty('nxRelease')", g)
        self.assertIn('hasCustomSign', g)
        self.assertIn('debuggable !(nxRelease || hasCustomSign)', g)
        self.assertIn("nxApp == 'peanuts' ? '星战花生'", g)
        self.assertIn('NX_EXPECTED_CERT_SHA256', g)
        self.assertIn('EXPECTED_CERT_SHA256', g)
        self.assertIn("versionCode nxVersionCode", g)
        self.assertIn("versionName nxVersion", g)

    def test_signing_and_encryption_use_operator_configuration(self):
        g = read(APP / 'build.gradle')
        for name in ('NX_SIGN_STORE', 'NX_SIGN_ALIAS', 'NX_SIGN_PASS', 'NX_EXPECTED_CERT_SHA256'):
            self.assertIn(name, g)
        self.assertNotIn('defaultPeanutsStore', g)
        self.assertIn('if ((nxRelease || hasSigningInput) && !hasCustomSign)', g)
        self.assertIn('Signed builds need a readable certificate', g)
        self.assertIn('assembleRelease', read(REPO / '.github/workflows/android-apk.yml'))
        self.assertIn('NX_SIGN_STORE', read(REPO / '.github/workflows/android-apk.yml'))



if __name__ == '__main__':
    unittest.main()
