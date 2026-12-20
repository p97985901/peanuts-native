# 功能索引（固定对比官方 `v0.1.11-1`）

状态含义：**新增** = 基线没有；**增强** = 基线已有，当前增加能力或修改行为；**基线已有** = 不归本次新增；**官方 0.2 未合入** = 只在官方 `v0.2.0-1`，本包不含。所有条目是源码能力；不代表服务已部署、游戏设备已实测或外部 API 可用。

## F01｜账号、登录门禁与核心加固 — 新增

- `android/app/src/main/java/dev/nxnative/android/Auth.java`：注册/登录、账号禁用、每账号默认最多 2 台设备、每次启动联网校验、退出登录；`AuthBridgeProvider.java` 跨 `:main`/`:game`/`:pack` 进程验证；`LoginActivity.java` 为启动入口。
- `MainActivity.java`、`FrontendLaunch.java`、`GameActivity.java`、`ReadinessActivity.java`、`SelftestActivity.java`、`dev/peanuts/users/WhoPlaysActivity.java` 接入门禁；`android/app/src/ondevice/java/dev/nxnative/android/PackService.java` 做后台验证。基线 `dev/peanuts/build/RuntimeShaders.java` 自身未改动，它通过 `ShaderCapture` 启动已加门禁的 `GameActivity`，不是直接调用 provider。`AndroidManifest.xml` 声明 `LoginActivity` 为导出 LAUNCHER，`MainActivity` 不再导出，`AuthBridgeProvider` 不导出且 authority 随 applicationId。
- `Integrity.java`：加固构建检测 debuggable、调试器、TracerPid、签名指纹；`LibKey.java`：配置 `ANDROID_LIB_KEY` 时仅加密 host/launch，AES-256-GCM，格式 `TLB1 + 12-byte IV + ciphertext/tag`；登录后从服务端取密钥，只驻留内存，退出清缓存。`Native.java`、`nxlaunch.c`、`android/app/build.gradle`、`proguard-rules.pro` 是共享依赖。
- `peanuts/server/`：PHP 8 + MySQL 8，注册口令、账号、设备、公告、管理员；包提供 `schema.sql` 空表，不提供真实数据。服务端配置用占位，客户端公开地址保留但需接手方替换。见 [configuration.md](notes/configuration.md)。
- 测试：`peanuts/tests/test_login_protection.py`（包已脱敏旧 CI/证书断言）、`android/app/src/jvmtest/...` 及 `Native` 静态接线。

## F02｜后台公告、更新与维护 — 新增

- `Notice.java`、`NoticeFlow.java`、`NoticeDialog.java`：登录后拉取 `api.php?action=notice`；每 token 拉取一次，失败静默；公告可关闭、每次/仅一次/每日次数、最低版本、强制更新、维护与拦截。优先级：维护 > 强制更新 > 更新提示 > 普通公告。
- `MainActivity.java` 在 `onCreate/onResume` 启动并在前台投递；`NoticeDialog` 禁用 JavaScript、使用主题，维护拦截时返回/B 退出应用。服务端 `public/api.php` 读取 Web 根之外的 `notice.json`，`public/admin.php` 保存公告与 CSRF 保护。
- `peanuts/server/notice.example.json` 在包中默认关闭、使用 `example.invalid`；不复制运行时 `notice.json`。测试：`dm/tools/tests/test_android_noticeflow.py`、`android/app/src/jvmtest/java/dev/nxnative/android/NoticeFlowJvmTest.java`。

## F03｜中文游戏名、界面、HUD 与品牌 — 新增/增强

- `dev/peanuts/GameNames.java` 由 `peanuts/scripts/games_catalog.py` 从 `peanuts/games.tsv` 第七列生成；153 个中文显示名，英文仍是目录/搜索别名。`peanuts/games.json`、`android/app/src/peanuts/res/raw/peanuts_games.json`、`README.md` 与大量 Java/资源同步。
- 大量界面、提示、错误、设置、帮助、日志、HUD、构建标签汉化；品牌为“星战花生”。`FrameStats.java`/`Hud.java` 中文双列对齐，FPS/GPU/CPU 等缩写保持英文；`dm/tools/{errors.tsv,log_rules.tsv,advanced_fix.tsv}`、`docs/{advanced_settings.tsv,env_switches.tsv}`、`wiki/*` 与 Java 共享文案。
- 当前 `peanuts/release-titles.txt` 与官方基线相同，153 项；不是新增 153 游戏。`GameNamesJvmTest.java` 和 `dm/tools/tests/test_android_game_names.py` 验证映射/别名。

## F04｜触屏按键、组合、浮动摇杆与游戏专属快捷 — 增强

- `TouchControls.java` + `TouchCombo.java`：最多 8 个自定义同时组合键，至少两键，名称最多 6 字符；全局/单游戏继承与恢复；ZL/ZR/L/R 各上下左右绑定；逐键显示/隐藏、透明度 10–100%、大小 50–200%、位置、双指缩放。
- 浮动摇杆/FPS 视角：左半屏移动、右半屏速度式视角，默认灵敏度 300%，范围 50–10000%，默认关闭。`Native.java`、`dm/host/android/{input_android.c,input_android.h,input_map.c,input_map.h}`、`dm/host/tests/t_android_input.c` 是 JNI/宿主依赖。
- Sparking! ZERO `010035F022078000` 专属四技能快捷，默认开启可关闭。基础触屏、六组布局、全局设置为基线已有，不能标成新增。入口：`MainActivity` 全局设置、`GameSettings` 单游戏设置、`GameActivity` 实时应用。
- 测试：`peanuts/tests/test_touch_controls_override.py`、`android/app/src/jvmtest/java/dev/nxnative/android/TouchComboJvmTest.java`。

## F05｜模组方案、冲突、合并、作者与 TKCL — 新增/增强

- `ModProfiles.java`：每游戏 24 个方案，复制/切换/重命名/删除；状态、优先级、选项随方案切换；旧 `mod.json` 迁移；新安装默认状态由导入器控制。
- `ModConflicts.java`：只读扫描 RomFS/DLC/SD/Cheats/ExeFS/IPS，首优先级胜出；`ModMerger.java`：仅 TOTK、仅受限 RomFS INI、最高优先级独立覆盖、显式安装、拒绝不支持/冲突路径。
- `ModAuthor.java`、`ModAuthorUi.java`：作者元数据编辑、导出 ZIP 项目；`ModAddedTime.java`、`ModsSection.java`：启用分组、默认折叠未启用、安装时间、优先级、已安装名称翻译显示。
- `TkclReader.java` + `ModImporter.java`：TKCL/TKMM 元数据、选项/变体、源保留、默认关闭、依赖仅提示；ZIP 路径/大小/条目安全检查。`dm/tools/{ips.py,patch_ips.py}`、`scripts/pack_android.py`、`dm/peanuts/mods/mod_shaders.py` 支持 IPS/PCHTXT 与模组着色器。
- 测试：`peanuts/tests/test_mod_{profiles,merger,author,sections,hardening,importer,store,shaders}.py`、`test_tkcl.py`、`dm/tools/tests/test_patch_ips.py`、`test_pack_android_mods.py`。基础模组入口/安装/启停是基线已有；本包增强的是上述能力。

## F06｜GameBanana（仅 TOTK）与设备翻译 — 新增

- `GameBananaClient.java`、`GameBananaFeedUrl.java`、`GameBananaSearchQuery.java`、`GameBananaImages.java`、`GameBananaImagePolicy.java`、`GameBananaTranslator.java`、`GameBananaUi.java`。
- 最新、双语搜索、分页/跳页、详情、作者/点赞/下载、预览、原文/译文；ML Kit 语言识别与设备翻译，联网下载模型、缓存、失败回退；暂存下载/进度/MD5 或 SHA-256（若提供）、显式安装默认关闭。已安装模组名可翻译，保留原名。
- `android/app/build.gradle` 依赖 `com.google.mlkit:language-id:17.0.6`、`com.google.mlkit:translate:17.0.3`；`android/app/gradle.properties` 启用 AndroidX；Manifest 网络权限。仅 `0100F2C0115B6000`（TOTK）。
- 测试：`peanuts/tests/test_gamebanana_{feed,previews,translation}.py`、对应 JVM 测试。外部 API/翻译模型下载未在包内实测。

## F07｜TOTK UltraCam 优化器 — 新增

- `TotkOptimizer.java`、`TotkOptimizerUi.java`、`ModsSection.java`：仅修改 `UltraCam/TOTK/Config/Main.ini` 白名单；游戏/菜单帧率、动态帧率、120+、锁帧、DeltaTime、FOV、FXAA/FSR/动态分辨率/画面比例/底座及掌机分辨率/强制底座、阴影、镜头光晕/景深。
- 默认游戏 60、菜单 30、FOV 50、动态开、底座 1080p/掌机 720p/阴影 1024；方案隔离、回退与日志。仅 TOTK。测试：`peanuts/tests/test_totk_optimizer.py`。

## F08｜TOTK 内置存档编辑器 — 新增

- 仅 `0100F2C0115B6000`。`dev/peanuts/saveedit/totk/{TotkSave,TotkCatalog,TotkCaption,TotkIcons,TotkMurmur3,TotkSaveEditorUi}.java`、`TotkSaveBridge.java`、`MainActivity.java`、`UserSaves.java`、`SaveStore.java`、`SaveUi.java`。
- 用户/槽位 `slot_00..05`、自动/手动、版本/缩略图；卢比/心/精力/箭/电池/马驿积分/装备袋；武器/弓/盾及耐久/词条/余料融合/解除腐蚀；服装升星/染色；材料/装置/料理/关键物品及批量操作。
- 编辑前备份、存档锁、同步与原子替换，运行时不可编辑。必要二进制 `android/app/src/peanuts/assets/totk/totk_icons.bin`（5,962,375 字节）与 `totk_data.tsv`（4,119 行）；`peanuts/scripts/totk_assets.py` 可检查/重建。MIT 归属在 `android/NOTICE.md`，源数据来自 `marcrobledo/savegame-editors/zelda-totk`。
- 测试：`peanuts/tests/test_totk_save_editor.py`、`android/app/src/jvmtest/java/dev/peanuts/saveedit/totk/TotkSaveJvmTest.java`。普通存档/备份是基线已有，TOTK 编辑器是新增。

## F09｜LSFG 导入与诊断 — 增强

- 基线已有 LSFG；新增 `dev/peanuts/LsfgCheck.java`：PE/RCDATA 25 个 SPIR-V 预检、256 MB 上限、手动副本优先、状态与游戏快捷入口。`Lsfg.java`、`MainActivity.java`、`GameSettings.java`、`SidePanel.java`、`InGamePanel.java`、`GameActivity.java` 接线。
- 测试：`peanuts/tests/test_lsfg_check.py`、`android/app/src/jvmtest/java/dev/peanuts/LsfgCheckJvmTest.java`。不是新增 LSFG 本身。

## F10｜Native、着色器、作弊、联机与日志 — 增强

- RESTBL：`dm/peanuts/peanuts_restbl.{c,h}`、`dm/host/hle_fs.c`、`android/host/CMakeLists.txt`、`dm/host/tests/{Makefile,t_restbl.c}`；解析/合并、zstd/RomFS、资源大小增长；`dm/peanuts/mods/mod_shaders.py` 支持 zstd 字典与基础 RomFS。
- `dm/gfx/vk_android/{vka_shader.c,vka_spvpatch.c,vka_spvpatch.h,vka_tex.c,vka_texcontent.h}`：SPIR-V 骨骼蒙皮优化默认开、缺失着色器去重、纹理/补丁相关修复；`dm/peanuts/peanuts_cheats.inc`：作弊分批原子性、失败回滚、拒绝无效跳转。`dm/tools/{ips.py,patch_ips.py,patch_nso.py}`：IPS/PCHTXT 安全分支与兼容。
- `dm/peanuts/coop/{coop.h,coop_int.h,coop_ldn.c,coop_mpnet.c}`、`dm/host/{hle_coop.h,hle_offline.c}`：节点信息/accept filter/控制器限制。`dm/host/{hle_fs.c,crash.c,dm.h}`：崩溃记录最近 32 文件操作、SIGILL/TRAP；`dev/peanuts/{StartupLog,DownloadLogMirror}.java`：启动/崩溃日志镜像。
- `dm/games/game.py` 两处 f-string 兼容性修复也纳入；`scripts/pack_android.py` 模组工具指纹与打包变更纳入。测试：对应 `dm/host/tests`、`dm/tools/tests`、`peanuts/tests`。

## F11｜构建、资源与共享入口 — 增强/接线

- `android/app/build.gradle`、`gradle.properties`、`proguard-rules.pro`、`AndroidManifest.xml`、`android/host/CMakeLists.txt`、`android/app/src/main/cpp/nxlaunch.c`、`dm/host/android/jni_android.c`、`peanuts/VERSION`、`scripts/pack_android.py`、`peanuts/scripts/games_catalog.py`。
- `MainActivity.java`、`GameActivity.java`、`GameSettings.java`、`Native.java`、`Prefs.java`、`ModsSection.java`、`ModImporter.java`、`ModStore.java`、`UserSaves.java`、`SaveStore.java`、`SaveUi.java` 是多功能共享文件，必须一起应用。不能只复制新增 Java 类。
- 包恢复官方 `.gitignore` 并扩展服务端/签名保护；保留官方 `.gitattributes` 与脚本可执行位。见 [integration.md](notes/integration.md)。

## F12｜测试与文档 — 新增/增强

- 包含原始差异中的 Android JVM、Python、native 测试及翻译后的文档；`peanuts/tests/test_login_protection.py` 的旧 CI/证书断言已改为环境变量与可选工作流检查，不依赖私有证书；其对 `RuntimeShaders` 的错误直接 provider 断言改为核对实际的 `GameActivity` 门禁。
- `tools/verify.sh` 提供镜像 hash、补丁路径、官方临时 checkout、整个 Git tree、目标文件与可用测试验证。见 [verification.md](notes/verification.md)。

## F13｜历史 APK 工作流 — 可选，不是运行时功能

- `optional/.github/workflows/build-apk.yml` 与 `patches/ci-build-apk.patch`；不进入默认补丁。工作流保留历史构建行为：`arena/**` push / 手动、Android SDK/NDK、Python 3.14、.NET 10、打包 stage、APK 签名/ZIP 校验、artifact。它不含真实密钥或私有 seeds，也不删除官方工作流。

## 基线已有（不能标为新增）

- 作弊入口/基础作弊功能、基础触屏与六组布局、模组基础、LSFG 基础、普通存档/备份、全局设置、基础联机与 Peanuts UI。
- `Prefs.java` / `DevView.java` / `PeanutsPrefs.java` 的纯净体验默认关闭；官方 0.2 默认开启不能归本仓库。

## 官方 `0.2.0-1` 未合入（不要混入本包）

- 官方 commit `24f42e1b109dde7fd6c86c4fa5b66fec12379739`。官方宣称新增 44、共 197；原始 `peanuts/release-titles.txt` 有 198 个非空 ID，含 `0100000000010000` 占位/伪 ID（当前表也将其列为 Super Mario Odyssey，已在 153 中，不能算 0.2 新增），并含 Sonic 两 ID `01005EA01C0FC000` 与 `01005EA01C0FC001`，官方合算一款；相对当前 153，净新增 44。当前仍为 153。
- 官方列实物手柄图/实时按键测试、Glass/Lens、通用图形规则、增量着色器、Smooth 默认开启、独立触屏编辑/实时预览/布局分享、游戏详情、Peanuts Local 快捷、PC link、快捷菜单 Peanuts 页。当前缺 `ControllersActivity`、`ControllersBridge`、`PcLink`、`Glass`、`PeanutsTab`、`TouchColors`、`OverlayImport`、`ReportProvider`；当前 `Themes`/`LinkPlay`/`GameMenu` 不等于官方同名新能力。
- 官方还列浏览器直接添加模组 ZIP、同一游戏多程序合一卡、首次运行前帧率上限可用性、存档导入自动定位等；不能无条件归本仓库。若目标是官方 0.2，需另行冲突评审，不能用本包直接覆盖。
