# 安全筛选与排除清单

`MANIFEST.json` 是逐路径裁决。以下是类别汇总；原始差异 681 路径，默认包含 519（含额外空 schema），排除/保留 162，可选 CI 1。

## 不复制的敏感/本地数据

| 路径/类别 | 原因与处理 |
|---|---|
| `证书/saierda.keystore`、`证书/saierda证书说明.txt` | 签名 keystore 与说明不复制；Gradle 默认本地路径/别名/密码移除，保留环境变量。清单不保存敏感文件的 Git blob ID。 |
| `peanuts/server/sed_2026-12-10_13-58-20_mysql_data_EH5M3.sql` | 真实管理员/账号/设备、密码哈希、token 哈希与注册口令转储；不复制。包用 `schema.sql` 空表重建。 |
| `.bananative-env` | 本地工具路径；不复制。 |
| `.idea/*` | IDE 工作区状态；不复制。 |
| `peanuts/server/notice.json` | 运行时公告数据；原文件与示例相同，但包只提供默认关闭的 `notice.example.json`。 |
| `peanuts/prewarm-sha256.tsv` 中的 26 个私有 seed | 清单本身是基线已有，不是新增；私有种子文件本来不在 HEAD，包不含。与 26 个基线公开删除 title 无交集。 |

`peanuts/server/public/api.php` 中的固定 bcrypt 字符串是用户名不存在时的 timing-parity 虚拟哈希，不是生产账号密码哈希；保留源码行为。`android/app/src/main/java/dev/nxnative/android/Auth.java` 的公开服务域名与群号不是凭据；保留源码快照并在配置说明中要求接手方替换。

## 不复制的生成物

- `dmsh_vk.lib`：13,717,719 字节，根目录 TOTK 专用生成着色器库；运行时读取每游戏 pack 内 `shaders/v-<DMSH_VK_CHAIN>/dmsh_vk.lib`，不依赖根产物。包保留生成工具与运行时代码，不复制该二进制。
- `scripts/__pycache__/pack_dump.cpython-314.pyc`：Python 字节码缓存；不复制。
- 必要二进制例外：`android/app/src/peanuts/assets/totk/totk_icons.bin` 5,962,375 字节，含 2,180+ WebP 图标；`totk_data.tsv` 4,119 行。它们是 TOTK 编辑器运行时必需，已在镜像与补丁中。

## 保留官方基线的非功能差异

- `.gitattributes`：HEAD 全局 `* text=auto` 不纳入；保留官方 `* -text`，避免 shader/许可证字节漂移。22 个纯 CRLF/LF 变化同样保留官方字节（21 个游戏 TSV + GSR2 许可证）。
- 102 个纯可执行位变化保留官方模式，包括 `android/app/gradlew`、大量工具 DLL/脚本。`dm/tools/log_digest.py` 与 `scripts/pack_android.py` 有真实内容变化，保留官方 755 模式并纳入内容。
- `CLAUDE.md`、`peanuts/docs/CLAUDE.md`：HEAD 由 symlink 改为普通文件但内容相同；保留官方 symlink。
- `.github/CODEOWNERS`、讨论/问题/PR 模板、requirements、上游工作流：HEAD 删除不属于运行时，保留官方基线。历史 `build-apk.yml` 单独可选，不删除这些文件。
- `.gitignore`：HEAD 删除；包恢复官方内容并新增 `peanuts/server/config.php`、`notice.json`、SQL 转储、keystore/JKS/P12/PFX、`.seed` 保护。它是安全重建，不是原样复制 HEAD 删除。

## 删除与改名

- 原始差异无重命名。26 个 `dm/games/<title>/vk_prewarm.bin` 删除保留为默认补丁操作；补丁只含 `literal 0` 前向删除，不嵌入种子字节，且不能用 `git apply -R` 还原。撤销请从官方基线 `git restore`。
- 两个 `CLAUDE.md` 类型变化不属于功能，保留官方 symlink；上游 `.github` 删除不属于功能，保留官方文件。其余删除均为上述公开预热文件。

## 安全重建/脱敏

- `android/app/build.gradle`：仅环境变量签名，不含默认密码/本地 keystore 路径/别名；证书指纹由构建时 keystore 计算。
- `peanuts/server/config.example.php`：数据库名/用户改为通用示例，密码与库密钥为占位。
- `peanuts/server/DEPLOY.md`：移除现网数据导入、真实域名部署路径和管理员假设，改为空 schema 与接手方配置。
- `peanuts/server/notice.example.json`：默认关闭，更新/维护关闭，使用 `example.invalid`；不复制运行时公告。
- `peanuts/server/public/admin.php`：仅注释中的公开域名改为 `YOUR_HOST`；运行时逻辑不变。
- `peanuts/tests/test_login_protection.py`：旧工作流/证书断言改为环境变量与可选工作流检查；不要求私有 keystore 或固定证书指纹。原测试还错误要求基线未改动的 `RuntimeShaders.java` 直接调用 provider；包测试改为核对 `ShaderCapture` 实际启动已加门禁的 `GameActivity`，不修改运行时代码。
- `peanuts/server/schema.sql`：额外空表结构；不含 `INSERT`、账号、设备、管理员、注册口令或 token。

## 可选历史工作流

`optional/.github/workflows/build-apk.yml` 与 `patches/ci-build-apk.patch` 只在显式选择时应用。它不含真实密钥、密码或私有 seeds；不进入默认运行时补丁，也不删除上游工作流。
