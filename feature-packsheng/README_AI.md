# AI 迁移包：官方 `v0.1.11-1` → `0.1.26`

> 这是独立迁移包，不是应用到当前仓库的代码改动。当前分支原功能代码不修改。包内 `source/` 是相对官方基线的完整安全筛选差异镜像；`patches/all-features.patch` 是一次性可应用补丁。后端源码存在不代表已部署；测试通过不代表 Android 设备实测。

## 先读顺序（给接手 AI）

1. [FEATURES.md](FEATURES.md)：新增、增强、基线已有、官方 0.2 未合入；功能边界、入口与依赖。
2. [MANIFEST.json](MANIFEST.json)：每个原始差异路径的决定、状态、功能 ID、镜像路径、SHA-256、大小、模式；不是只看文件名。
3. [notes/integration.md](notes/integration.md)：完整接入顺序、共享文件、删除/改名、冲突和验证。
4. [notes/configuration.md](notes/configuration.md)：服务端/客户端配置、签名、加密、公告、私有 seeds 和可选 CI。
5. [notes/exclusions.md](notes/exclusions.md)：敏感数据、生成物、无功能差异和安全重建的理由。
6. [notes/verification.md](notes/verification.md)：官方临时副本与实际测试结果/跳过项。

## 固定快照

| 项目 | 值 |
|---|---|
| 官方基线 | [`v0.1.11-1`](https://github.com/igawa6/peanuts-native/releases/tag/v0.1.11-1)，`663e598b3c9381410eae6ba66be1afe7dbf587ce` |
| 当前源码快照 | `db813c2416d022a6b90364a740a11b42812af3be`，应用 `0.1.26` |
| 原始 Git 差异 | 681 个路径；默认补丁含 519 个路径（74 新增、419 修改、26 删除；含包新增的安全 schema） |
| 排除/保留基线 | 162 个原始路径；另 1 个历史 APK 工作流单独可选 |
| 游戏数 | 当前与官方基线均为 153；本次是中文名/界面增强，不是新增 153 个游戏 |
| 官方 0.2.0 | 官方宣称 197；本包不合入官方 0.2 功能，详见功能索引 |

## 一次性应用（推荐）

在**独立的官方基线临时副本**执行，不要把补丁应用到已经包含这些功能的当前仓库。工具强制检查 `HEAD` 等于上表固定 commit，并拒绝脏工作区。

```bash
# 在当前仓库中，使用本地已获取的官方对象创建临时 checkout
TMP=$(mktemp -d)
git init -q "$TMP"
git -C "$TMP" fetch -q --no-tags --depth=1 /path/to/sw1 663e598b3c9381410eae6ba66be1afe7dbf587ce
git -C "$TMP" checkout -q --detach FETCH_HEAD

# 只检查，不改文件
bash feature-pack-v0.1.11-to-0.1.26/tools/apply.sh --check "$TMP"
# 一次性应用（含 index，便于检查 Git tree）
bash feature-pack-v0.1.11-to-0.1.26/tools/apply.sh "$TMP"
```

若没有本地对象，可在临时 checkout 中用 `https://github.com/igawa6/peanuts-native.git` 替换 `/path/to/sw1`。工具也可自动完成临时 checkout、应用和验证：

```bash
# 只校验包、镜像、补丁路径与 SHA-256
bash feature-pack-v0.1.11-to-0.1.26/tools/verify.sh
# 官方基线临时副本：应用、比较整个 Git tree、核对镜像、运行可用测试
bash feature-pack-v0.1.11-to-0.1.26/tools/verify.sh --baseline --tests
# 可选：同时验证历史 APK 工作流（不进入默认运行时补丁）
bash feature-pack-v0.1.11-to-0.1.26/tools/verify.sh --baseline --optional
```

`--source-repo /path/to/repo` 可指定本地对象源；`--keep /tmp` 可保留临时副本。`--target /path/to/checkout` 可校验已应用的目标。脚本依赖 Git、Python 3；JVM 测试在有 `javac/java` 时运行，C 测试在有 `clang/gcc` 时运行，PHP 语法检查在有 `php` 时运行。Python 可选测试需要 `lz4` 和 `capstone>=5,<6`。没有 Android SDK/NDK 或设备时，不声称 APK/设备验证。

## 包布局

```text
feature-pack-v0.1.11-to-0.1.26/
  README_AI.md                 本入口
  FEATURES.md                  功能索引与范围
  MANIFEST.json                完整筛选清单、hash、状态、依赖 ID
  source/                      变更后完整文件，按原仓库路径镜像
  patches/all-features.patch   默认运行时/源码/测试/文档补丁
  patches/ci-build-apk.patch   可选历史 APK 工作流；不默认应用
  optional/.github/workflows/  可选工作流镜像
  tools/apply.sh               安全应用（强制官方基线与干净 checkout）
  tools/verify.sh              包校验、临时基线校验、可选测试
  tools/package.py             上述脚本实现
  tools/build_package.py       可复现生成器（固定 Git 对象）
  tools/templates/             安全部署文档、空 schema、公告示例、测试替换
  notes/integration.md         AI 接入顺序与共享文件
  notes/configuration.md       运维、签名、服务端、可选 CI
  notes/exclusions.md         排除原因、删除/改名与安全边界
  notes/verification.md       官方临时副本与测试的实际结果
```

## 重要边界

- `source/` 不含未改动的官方基线文件；它不是可直接替换整个仓库的复制品。未改动依赖由官方基线提供；不要把 `source/` 直接覆盖当前分支。
- 26 个基线公开 `vk_prewarm.bin` 删除保留在默认补丁中，但补丁**不嵌入任何种子字节**，是仅前向删除；不能用 `git apply -R` 还原这些二进制删除，需从官方基线 `git restore`。私有 release seeds 是另外 26 个 title，包不含且与删除列表无交集。
- `android/app/build.gradle` 已移除本地 keystore 默认路径/别名/密码，保留环境变量。`peanuts/server/schema.sql` 是包额外重建的空表结构；真实 SQL 转储不在包内。
- `peanuts/server/notice.example.json` 默认关闭且使用 `example.invalid`；`notice.json` 是运行时数据，不随包创建。客户端公开服务地址仍保留为源码快照，接手方必须自行替换并部署，不能假定原服务可用。
- `dmsh_vk.lib` 根目录产物、`.idea`、本地 `.bananative-env`、签名材料、Python 缓存、纯权限/换行变化及上游 GitHub 删除均不进入默认补丁。基线 `.gitignore` 被恢复并扩展；`.gitattributes` 和两个 `CLAUDE.md` symlink 保留官方基线。
- 历史 APK 工作流可单独应用 `patches/ci-build-apk.patch`；它不删除官方工作流，也不包含签名密钥、真实密码或私有 seeds。
