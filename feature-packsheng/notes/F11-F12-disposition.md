# F11/F12 disposition on Peanuts Native 0.2.3.2

Scope is the 197 manifest rows tagged F11/F12 in `MANIFEST.json` (34 F11 + 163 F12), not a byte-for-byte tree transplant. The feature definitions follow `FEATURES.md`: **F11 = 构建、资源与共享入口（增强/接线）**; **F12 = 测试与文档（新增/增强）**.

## Manifest class totals and handling

| Manifest feature/category | Count | Disposition |
|---|---:|---|
| F11 — binary deletions (`dm/games/*/vk_prewarm.bin`) | 26 | Preserve the manifest's forward-only deletions; these are sanitized/public seed removals, not runtime payload to restore. No binary copied. |
| F11 — build | 6 | Keep the current branch's build scripts/configuration and increment only release-version inputs; add the absent ProGuard rules as a focused new file. |
| F11 — sanitized build file | 1 | Keep current `android/app/build.gradle` behavior; update only the version default, preserving current signing/host logic. |
| F11 — restored sanitized `.gitignore` | 1 | Keep the current root ignore rules; no wholesale replacement. |
| F12 — tests | 162 | Retain current-tree tests where present; four absent test paths are now present. Adapted login protection, LSFG-check, and touch-control tests to this checkout's actual API names rather than the older mirror's assertions. `test_android_game_names.py` is retained as the package test. |
| F12 — sanitized login test | 1 | Retain the package's environment-configured test, adapted to current release signing and gate entry points; no private signing material is asserted. |
| **Total** | **197** | **34 F11 + 163 F12** |

No F11/F12 manifest rows are Java/C production-feature source files, standalone runtime resources, documentation files, or generated files. The one F11 ProGuard file is build configuration. The one version row is `peanuts/VERSION`; workflow/Gradle release values are synchronized separately as required by `RELEASING.md`.

## Mirror comparison and normalization counts

For included, non-deletion paths, byte comparison against `feature-packsheng/source/` yields:

| Feature | Included paths | Identical bytes | Line-ending-only | Different content (semantic/version/config/test delta; not treated as missing functionality by itself) |
|---|---:|---:|---:|---:|
| F11 | 8 | 1 | 0 | 7 |
| F12 | 163 | 9 | 15 | 139 |

The 26 F11 deletion rows are outside this byte comparison. These counts are diagnostics, not a merge rule: byte differences do not trigger file replacement. Current F11 build and shared-entry evidence is the existing `nxVersion`/`nxVersionCode` and signing block in `android/app/build.gradle`, `nxhost` targets in `android/host/CMakeLists.txt`, and `games_catalog.py`/`pack_android.py` current entry points. F12 current API evidence is exercised by `peanuts/tests/test_login_protection.py`, `peanuts/tests/test_lsfg_check.py`, `peanuts/tests/test_touch_controls_override.py`, and existing `peanuts/tests/test_adaptive_performance.py`; tests now target current `Auth.requireGate`, `Lsfg.install`/`LsfgCheck.validate`, `TouchControlsF04`, and the current `TouchControls`/JNI signatures.

## Version-specific normalization

The release-only numeric/string changes are synchronized to `0.2.3.2` and `0.2.3.2-zh-CN` in `peanuts/VERSION`, Gradle default, `android-apk.yml`, generated catalog copies/readmes, and issue forms. CRLF-only differences are retained as current-tree line endings. No generated catalog or form is copied from the older mirror; both are regenerated from current source data.

## Added paths

- `android/app/proguard-rules.pro` — previously absent F11 build resource/configuration.
- `dm/tools/tests/test_android_game_names.py` — previously absent F12 test.
- `peanuts/tests/test_login_protection.py`, `test_lsfg_check.py`, `test_touch_controls_override.py` — absent F12 regression tests, adapted to current interfaces and run from `android-apk.yml`.
- `peanuts/tests/test_feature_f11_f12.py` — focused build/version/workflow regression smoke checks.
