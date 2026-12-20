# AI 完整集成说明

## 1. 先固定基线，不要覆盖当前分支

- 官方基线 `v0.1.11-1` = `663e598b3c9381410eae6ba66be1afe7dbf587ce`；当前快照 `db813c2416d022a6b90364a740a11b42812af3be`，版本 `0.1.26`。两者在本仓库历史中没有共同祖先；不能用当前分支历史或官方 0.2 判断新增。包用两个 Git tree 的直接差异生成。
- 默认补丁包含 519 个路径：74 新增、419 修改、26 删除。681 个原始差异中 162 个排除/保留基线，1 个历史工作流可选；额外 `peanuts/server/schema.sql` 是包新增的空结构。原始差异没有重命名；两个 `CLAUDE.md` 是 symlink→普通文件的类型变化，保留官方 symlink。
- `source/` 是变更后完整文件镜像（493 个非删除文件），不是整个仓库。未改动依赖由官方基线提供；不要把镜像直接覆盖当前分支。对每个 `MANIFEST.json` 条目，`decision=included` 才进入默认补丁；`status=D` 无镜像文件。

## 2. 一次性补丁与验证

```bash
# 在包所在仓库执行；目标必须是干净、独立的官方基线 checkout
bash feature-pack-v0.1.11-to-0.1.26/tools/apply.sh --check /tmp/official-baseline
bash feature-pack-v0.1.11-to-0.1.26/tools/apply.sh /tmp/official-baseline
bash feature-pack-v0.1.11-to-0.1.26/tools/verify.sh --target /tmp/official-baseline

# 自动临时 checkout、应用、比较整个 Git tree、运行可用测试
bash feature-pack-v0.1.11-to-0.1.26/tools/verify.sh --baseline --tests
```

- `apply.sh` 强制 `HEAD` 等于固定官方 commit，拒绝脏工作区，先 `git apply --check --index` 再 `git apply --index`。它不会修改当前分支；只有明确传入目标才会应用。
- `verify.sh` 默认校验 `MANIFEST.json`、镜像 SHA-256/大小/模式、补丁路径集合、配置占位与排除策略。`--baseline` 额外创建临时 checkout、应用补丁、比较 `git write-tree` 与清单中的 `sanitized_tree`，再逐文件比较。`--optional` 单独验证历史 CI；`--keep /tmp` 保留临时 checkout。
- `--tests` 运行精选 Python/静态/JVM、运行时 profile schema、TOTK 资源完整性、PHP 语法（若安装）、RESTBL native（若有 C 编译器）。JVM 测试在无 `javac/java` 时跳过；Python 可选 IPS/packer 测试在缺 `lz4`/`capstone` 时跳过。没有 Android SDK/NDK 或设备时，不声称 APK/设备验证。
- 若目标不是固定基线（例如官方 0.2），不能直接用 wrapper。先另建分支/临时 checkout，人工评审冲突；尤其 `MainActivity`、`TouchControls`、`ModsSection`、`GameSettings`、`Gradle`、`Manifest`、`Native`、`peanuts/games.tsv`。不要把当前 153 游戏表覆盖官方 0.2 的 197。

## 3. 必须一起接入的共享文件

| 层 | 关键路径 | 原因 |
|---|---|---|
| 入口/权限 | `android/app/src/main/AndroidManifest.xml` | 登录入口、MainActivity 非导出、AuthBridge provider、网络/备份权限与活动声明 |
| 构建 | `android/app/build.gradle`、`android/app/gradle.properties`、`android/app/proguard-rules.pro` | AndroidX、ML Kit、签名/指纹、核心加密、TOTK assets、R8 keep |
| 入口 UI | `android/app/src/main/java/dev/nxnative/android/{MainActivity,GameActivity,GameSettings,FrontendLaunch,ReadinessActivity,SelftestActivity,Shortcuts,Prefs}.java` | 登录 gate、公告、游戏设置、触屏、LSFG、TOTK 存档入口、中文名 |
| 账号与 JNI | `android/app/src/main/java/dev/nxnative/android/{Auth,AuthBridgeProvider,Integrity,LibKey,LoginActivity,Native}.java`、`android/app/src/main/cpp/nxlaunch.c`、`dm/host/android/jni_android.c` | 跨进程验证、核心加载/解密、触屏/存档桥接 |
| 触屏 | `TouchControls.java`、`TouchCombo.java`、`dm/host/android/{input_android.c,input_android.h,input_map.c,input_map.h}` | 组合键/浮动摇杆、宿主数组容量和 JNI 路径 |
| 模组 | `dev/peanuts/mods/*`、`dev/peanuts/settings/{ModsSection,GameBananaUi,ModAuthorUi,TotkOptimizerUi}.java`、`scripts/pack_android.py` | 方案、冲突、合并、作者、TKCL、GameBanana、优化器、打包指纹 |
| 存档 | `dev/peanuts/saveedit/totk/*`、`TotkSaveBridge.java`、`UserSaves.java`、`SaveStore.java`、`SaveUi.java` | 编辑器、锁、备份、原子写入、运行中阻止编辑 |
| 资源 | `android/app/src/peanuts/assets/totk/{totk_data.tsv,totk_icons.bin}`、`android/NOTICE.md`、`peanuts/scripts/totk_assets.py` | 必需二进制/数据与 MIT 归属 |
| 中文目录 | `peanuts/{games.tsv,games.json}`、`peanuts/scripts/games_catalog.py`、`dev/peanuts/GameNames.java`、`android/app/src/peanuts/res/raw/peanuts_games.json` | 153 中文名、英文搜索别名、版本与资源同步 |
| Native | `android/host/CMakeLists.txt`、`dm/peanuts/peanuts_restbl.{c,h}`、`dm/host/hle_fs.c`、`dm/gfx/vk_android/*`、`dm/peanuts/coop/*` | RESTBL、着色器、联机、崩溃/文件日志 |
| 服务端 | `peanuts/server/{schema.sql,config.example.php,DEPLOY.md,notice.example.json,public/api.php,public/admin.php,src/common.php}` | 空表、占位配置、账号/公告 API 与后台 |

未改动但必需的基线依赖示例：`dm/third_party/zstd`、`dm/peanuts/peanuts.c`、`dm/peanuts/coop` 其余文件、`android/app/src/peanuts/res/drawable/pi_touch_controls.xml`、基础 `ModStore`/`SaveStore`/`TouchControls` 逻辑所在的基线文件（本包镜像只保留有差异的文件）。不要从镜像里寻找未改动文件；它们应在官方基线 checkout 中。

## 4. 删除、改名与保留策略

- 26 个 `dm/games/<title>/vk_prewarm.bin` 是基线公开种子文件的删除，默认补丁含操作，但不嵌入原始字节。它们与 `peanuts/prewarm-sha256.tsv` 的 26 个私有 release seed title 无交集。默认补丁仅前向；撤销用 `git restore --source=663e598b3c9381410eae6ba66be1afe7dbf587ce -- <path>`，不要用 `git apply -R`。
- 上游 `.github` 模板/工作流删除不属于运行时，保留官方基线。历史 APK 工作流单独可选，使用 `tools/apply.sh --optional` 或 `patches/ci-build-apk.patch`；它不删除上游工作流。
- HEAD 删除 `.gitignore`；包恢复基线内容并新增服务端配置/公告、SQL 转储、签名文件、`.seed` 忽略规则。HEAD 的 `.gitattributes` 全局 `* text=auto` 不纳入，保留官方 `* -text`，避免 shader/许可证字节漂移。
- 102 个纯权限变化保留官方模式；两个内容+权限变化的工具 `dm/tools/log_digest.py`、`scripts/pack_android.py` 保留基线可执行位并纳入内容。两个 `CLAUDE.md` 保留官方 symlink。22 个纯 CRLF/LF 变化保留官方字节。
- 根 `dmsh_vk.lib` 是 TOTK 专用生成着色器库，不是默认运行时资源；真正的运行时路径是每游戏 pack 的 `shaders/v-<DMSH_VK_CHAIN>/dmsh_vk.lib`。包不复制该根产物。

## 5. 安全与配置

- 不复制真实密码、token、签名密钥、私有 seeds、生产 SQL、IDE 或本地路径。`android/app/build.gradle` 已去掉默认签名密码/本地路径，保留 `NX_SIGN_*`/`ANDROID_RELEASE_*` 环境变量。
- 服务端 `config.example.php`、`notice.example.json`、`DEPLOY.md` 使用占位；`schema.sql` 不含数据。客户端 `Auth.SERVER` 与 `MainActivity.WIKI_URL` 的公开域名保留为源码快照，接手方必须替换/部署；不要向原服务发送测试凭据。
- 详见 [configuration.md](configuration.md) 与 [exclusions.md](exclusions.md)。
