"""Build kits (peanuts-docs/development/BUILD-KITS.md): a remote APK downloads each game's tables when it builds the game.

The pure part runs on the JVM (android/app/src/jvmtest/java/dev/peanuts/build/KitsJvmTest.java, with stand-ins for Context and BuildConfig): the manifest,
a kit file, the cache, placing a kit and the pairs kept in the pack. The source checks say that build.gradle, the build, the packer and the build card keep to
the design; skipped parts need a JDK."""
import re
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
APP = REPO / 'android/app'
BUILD = APP / 'src/main/java/dev/peanuts/build'

STUBS = {
    'android/content/Context.java': '''package android.content;
import java.io.*;
public class Context {
    public static byte[] baked, bakedHistory, bakedTables;
    public static java.util.Map<String, byte[]> bakedKits = new java.util.HashMap<>();
    public File files;
    public File getFilesDir() { return files; }
    public Context getAssets() { return this; }
    public Context getApplicationContext() { return this; }
    public InputStream open(String path) throws IOException {
        if (path.equals("kits/manifest.tsv") && baked != null) return new ByteArrayInputStream(baked);
        if (path.equals("kits/history.tsv") && bakedHistory != null) return new ByteArrayInputStream(bakedHistory);
        if (path.equals("kits/patches-sha256.tsv") && bakedTables != null) return new ByteArrayInputStream(bakedTables);
        if (path.startsWith("kits/files/") && bakedKits.containsKey(path.substring("kits/files/".length()))) return new ByteArrayInputStream(bakedKits.get(path.substring("kits/files/".length())));
        throw new FileNotFoundException(path);
    }
}''',
    'dev/nxnative/android/BuildConfig.java': '''package dev.nxnative.android;
public final class BuildConfig { public static final String NX_KITS = "remote", VERSION_NAME = "0.1.10", NX_KITS_KEY = "", NX_PROFILES = "", NX_DMSH_VK_CHAIN = "0123456789ab"; public static final boolean NX_MOD_KITS = true; }''',
}


def read(p):
    return Path(p).read_text(encoding='utf-8')


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'no JDK')
class KitsJvm(unittest.TestCase):
    def test_kits(self):
        with tempfile.TemporaryDirectory() as d:
            d = Path(d)
            for name, code in STUBS.items():
                (d / 'src' / name).parent.mkdir(parents=True, exist_ok=True)
                (d / 'src' / name).write_text(code)
            src = [d / 'src' / n for n in STUBS] + [BUILD / n for n in ('Kits.java', 'ModKits.java', 'KitNotes.java', 'BuildListener.java', 'BuildLogBundle.java', 'BuildLog.java', 'ProfilePairs.java')]
            src += [BUILD.parent / 'mods' / n for n in ('ModPort.java', 'PortInstall.java', 'ModStore.java', 'Bflan.java', 'Bflyt.java', 'Bntx.java', 'Msbt.java', 'Sarc.java')]
            src.append(APP / 'src/jvmtest/java/dev/peanuts/build/KitsJvmTest.java')
            c = subprocess.run(['javac', '-encoding', 'UTF-8', '-d', str(d / 'classes')] + [str(s) for s in src], capture_output=True, text=True)
            self.assertEqual(c.returncode, 0, c.stderr)
            r = subprocess.run(['java', '-cp', str(d / 'classes'), 'dev.peanuts.build.KitsJvmTest'], capture_output=True, text=True, timeout=120, cwd=d)
            self.assertEqual(r.returncode, 0, r.stderr)
            self.assertEqual(r.stdout.strip(), 'ok')


class Wiring(unittest.TestCase):
    def test_gradle(self):
        g = read(APP / 'build.gradle')
        self.assertIn("def nxKits = providers.gradleProperty('nxKits').getOrElse('bundled')", g, 'every build bundles the tables unless it asks for remote: no APK ships before its kits are published')
        self.assertIn('''nxGames.each { include nxKits == 'remote' ? "dm/games/$it/game.tsv" : "dm/games/$it/**" }''', g, 'a remote tools.zip keeps game.tsv for PackCheck')
        self.assertIn("include 'dm/games/*/patches.py'", g, 'and every patches.py: patch_nso.py loads them all')
        self.assertIn("if (nxKits != 'remote') include 'dm/games/*/patches.tsv'", g, 'a game\'s patch tables ride in its kit: a remote tools.zip has no copy that could differ')
        self.assertNotIn("            include 'dm/games/*/patches.tsv'", g)
        self.assertIn("new File(baked, 'patches-sha256.tsv')", g, 'a remote APK knows its patch tables by SHA-256 (a kit file no manifest names must have them)')
        self.assertIn('BAKED_TABLES = "kits/patches-sha256.tsv"', read(BUILD / 'Kits.java'))
        self.assertIn('RewriteKey.placed(t, gd, kit)', read(APP / 'src/main/java/dev/nxnative/android/PackCheck.java'), 'the launcher\'s key reads the kit the build placed')
        self.assertIn("tasks.register('nxKits')", g)
        self.assertIn("new File(baked, 'manifest.tsv').text = manifest", g, 'the manifest the remote APK carries')
        self.assertIn("buildConfigField 'String', 'NX_KITS_KEY'", g, "a remote APK carries the releases' public key")
        self.assertIn("-PnxKits=remote needs the releases' signing key", g, 'and is not built without it')
        self.assertIn("|| rel.endsWith('.py') }", g, 'no code in a kit')

    def test_build_kit_prefetch_is_disabled(self):
        k = read(BUILD / 'Kits.java')
        ahead = k[k.index('static void ahead(Context c, java.util.Collection<String> titleIds, Log log, Tally t)'):k.index('/** How many of these games')]
        self.assertIn('prefetch network work is intentionally disabled', ahead)
        self.assertNotIn('download(', ahead)
        ka = read(BUILD / 'KitsAhead.java')
        self.assertIn('no build-kit download job', ka)
        self.assertIn('all kits are baked into this APK', ka)

    def test_a_pending_fix_waits_for_its_kit(self):
        """The cover and the check at the start ask KitsAhead.judged, which brings the newer kit of a pending fix when a check may download, and asks as before
        (FIX_BUILD) when the app brings no kit by itself (Only when I build); KitsJvmTest covers Kits.fix's own part"""
        a = read(BUILD / 'KitsAhead.java')
        self.assertIn('String fix = judged(c, e.getKey(), e.getValue(), log);', a)
        self.assertIn('if (PeanutsPrefs.kitsAhead(c).equals("build")) return Kits.FIX_BUILD;', a)
        self.assertLess(a.index('if (!mayDownload(c)) return fix;'), a.index('Kits.bring(c, titleId, log)'))
        self.assertIn('dev.peanuts.build.KitsAhead.judged(a, e.getKey(), e.getValue()', read(APP / 'src/main/java/dev/peanuts/ui/Library.java'))

    def test_build_gets_the_kit_first(self):
        s = read(BUILD / 'BuildService.java')
        self.assertLess(s.index('stepKit(r);'), s.index('File dump = stepImport(r);'), 'the kit before the import: a missing one stops in seconds')
        self.assertIn('Kits.keep(this, r.titleId, pack)', s)
        p = read(APP / 'src/ondevice/java/dev/nxnative/android/PackService.java')
        self.assertIn('dev.peanuts.build.Kits.place(this, PackNative.repo(), j.titleId());', p)
        self.assertIn('if (dev.peanuts.build.Kits.remote()) {', p)
        # program n of a multi-program game: its own kit, fetched with the game's (stepKit) and again before its job if it is not on the phone
        self.assertIn('for (String id : Kits.programs(this, r.titleId))', s)
        self.assertLess(p.index('dev.peanuts.build.Kits.fetch(this, j.titleId()'), p.index('dev.peanuts.build.Kits.place(this, PackNative.repo(), j.titleId());'))
        self.assertIn('catch (dev.peanuts.build.BuildListener.Failure e)', p)
        for f in ('Prepare.java', 'RuntimeShaders.java'):
            self.assertNotIn('getAssets().open("pack/tools.zip")', read(BUILD / f), f + ' reads the tables through Kits.tables')

    def test_assets_kits_are_complete_and_build_offline(self):
        g = read(APP / 'build.gradle')
        self.assertIn("android.sourceSets.main.assets.srcDir(kitsAssets)", g)
        self.assertIn("tasks.named('preBuild') { dependsOn kits }", g)
        self.assertIn("new File(baked, 'manifest.tsv').text = manifest", g)
        self.assertIn("new File(filesDir, z.name).bytes = z.bytes", g)
        self.assertIn("android.androidResources.noCompress.add('zip')", g)
        k = read(BUILD / 'Kits.java')
        fetch = k[k.index('public static File fetch('):k.index('/** Games whose last fetch')]
        self.assertIn('c.getAssets().open("kits/files/" + k.file)', fetch)
        self.assertIn('matches(tmp, k.sha256)', fetch)
        self.assertIn('SHA-256 校验失败', fetch)
        self.assertNotIn('URL', fetch)
        self.assertNotIn('download(', fetch)
        self.assertNotIn('refresh(', fetch)
        self.assertIn('APK 内置构建套件缺失或无法读取', fetch)
        self.assertIn('Kits.fetch(this, r.titleId', read(BUILD / 'BuildService.java'))
        self.assertIn('Kits.place(this, PackNative.repo(), j.titleId());', read(APP / 'src/ondevice/java/dev/nxnative/android/PackService.java'))
        self.assertIn('Embedded build-kit assets and offline build path', read(REPO / '.github/workflows/android-apk.yml'))
        self.assertIn('test_baked_kits.py', read(REPO / '.github/workflows/android-apk.yml'))

    def test_no_build_kit_download_prompt(self):
        lib = read(APP / 'src/main/java/dev/peanuts/ui/Library.java')
        self.assertNotIn('Allow build kit downloads', lib)
        self.assertNotIn('Allow build kit downloads', lib)
        settings = read(APP / 'src/main/java/dev/peanuts/ui/LibrarySettings.java')
        self.assertNotIn('KitsUi.row(a)', settings)

    def test_unsigned_kits_wiring(self):
        """D4 (iii): Allow unsigned build kits lives in Settings › App › Build kits with its warning; Use a kit file… asks per kit, naming the file, version,
        source and game; the mark shows on the card, the game page, the sheet, the build and run logs and a shared build log; the launcher's game table never
        loses the signed index for an unsigned row (the KitsJvmTest cases prove the rules)"""
        ui = APP / 'src/main/java/dev/peanuts/ui'
        k = read(ui / 'KitsUi.java')
        self.assertIn('"Allow unsigned build kits"', k)
        for words in ('The project has not checked it', 'It can make that game build or play wrongly', 'It cannot bring code or code patches',
                      "where the app's own hooks sit in that game's code", 'for that game only'):
            self.assertIn(words, k, 'the warning says what it means')
        self.assertIn('Kits.allowUnsigned(a, true)', k[k.index('"Allow unsigned build kits?"'):], 'on asks once more')
        imp = read(ui / 'KitImportUi.java')
        for words in ('"File: "', '"Version: "', '"Source: "', '"Game: "', 'u.titleId', 'Kits.acceptUnsigned(app, u.sha256)', 'Kits.declineUnsigned(app, u.sha256)'):
            self.assertIn(words, imp)
        lib = read(ui / 'Library.java')
        self.assertIn('Kits.mark(', lib)
        sig = lib[lib.index('private String signature('):]
        self.assertIn('Kits.unsignedState(a)', sig[:sig.index('for (Row r : show)')], 'Home draws the covers again when the switch or an unsigned kit changes')
        self.assertNotIn('Kits.mark(a, r.id(), r.title != null ? r.title.packDir : null)', lib, 'the cover reads the pack upstream\'s entry names, as the page and status do')
        self.assertIn('Kits.mark(a, r.id(), markPack(r))', lib)
        self.assertIn('Library.kitsChanged()', k, 'the switch draws Home again')
        self.assertIn('Library.kitsChanged()', imp, 'a yes draws Home again')
        self.assertIn('dev.peanuts.build.Kits.mark(c, f.titleId', read(ui / 'GamePage.java'))
        self.assertIn('Kits.mark(a, titleId, pack)', k, 'the game sheet\'s Build kit row')
        self.assertIn('Kits.shareLine(c, t, pack(c, t))', read(BUILD / 'BuildLogShare.java'))
        self.assertIn('Kits.UNSIGNED_LOG', read(BUILD / 'BuildService.java'), 'the build log\'s start lines')
        self.assertIn('dev.peanuts.build.Kits.runNote(this, id, packDir)', read(APP / 'src/main/java/dev/nxnative/android/GameActivity.java'), 'the run log\'s start lines')
        prof = read(APP / 'src/main/java/dev/nxnative/android/Profile.java')
        self.assertIn('getMethod("index", String.class, boolean.class).invoke(null, table, false)', prof, 'a row of an unsigned kit never costs the signed index')
        self.assertIn('Allow unsigned build kits', k)

    def test_offline_missing_asset_has_actionable_chinese_error(self):
        k = read(BUILD / 'Kits.java')
        fetch = k[k.index('public static File fetch('):k.index('/** Games whose last fetch')]
        self.assertIn('APK 内置构建套件缺失或无法读取', fetch)
        self.assertIn('SHA-256 校验失败', fetch)
        self.assertNotIn('https://', fetch)
        self.assertNotIn('download(', fetch)

    def test_build_path_has_no_network_or_download(self):
        k = read(BUILD / 'Kits.java')
        fetch = k[k.index('public static File fetch('):k.index('/** Games whose last fetch')]
        for forbidden in ('https://', 'new URL(', 'download(', 'refresh('):
            self.assertNotIn(forbidden, fetch)
        self.assertIn('c.getAssets().open("kits/files/" + k.file)', fetch)
        self.assertIn('matches(tmp, k.sha256)', fetch)
        self.assertNotIn('KitsUi.row(a)', read(APP / 'src/main/java/dev/peanuts/ui/LibrarySettings.java'))

    def test_player_words(self):
        """UI-RULES: no separator glyphs, no dashes, no emoji in what the kits code shows"""
        for f in (BUILD / 'Kits.java', APP / 'src/main/java/dev/peanuts/ui/KitsUi.java', APP / 'src/main/java/dev/peanuts/ui/KitImportUi.java'):
            for text in re.findall(r'"([^"\\]*(?:\\.[^"\\]*)*)"', read(f)):
                self.assertNotRegex(text, '[·•–—]', f.name + ': ' + text)


if __name__ == '__main__':
    unittest.main()
