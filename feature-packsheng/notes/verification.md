# 验证记录

## 实际执行

在仓库当前分支未应用补丁；验证使用从本地已获取的官方对象创建的独立临时 checkout，官方 HEAD 为 `663e598b3c9381410eae6ba66be1afe7dbf587ce`。

```bash
bash feature-pack-v0.1.11-to-0.1.26/tools/verify.sh
PYTHONPATH=/tmp/feature-pack-deps PYTHONDONTWRITEBYTECODE=1 \
  bash feature-pack-v0.1.11-to-0.1.26/tools/verify.sh --baseline --tests --optional --keep /tmp/feature-pack-checkouts
```

`/tmp/feature-pack-deps` 仅为本次验证安装的 Python 可选依赖（`lz4`、`capstone`），不在仓库内。

## 结果

| 检查 | 结果 |
|---|---|
| 包结构/镜像/补丁 SHA-256 与路径 | 通过：519 个运行时路径，1 个可选 CI 路径，493 个非删除镜像文件 |
| 官方基线 `git apply --check --index` / `git apply --index` | 通过；未应用到当前仓库 |
| 应用后整个 Git tree | `5baa0cd9cea9b0c09d6894cc828b70ae6f7ed834`，与 `MANIFEST.json` 一致 |
| 默认补丁 SHA-256 | `914d73051cbd7b4bf96fdf03fc344ceb6a0aa57b77e2243cfa16014ee717fac9` |
| 可选 CI 补丁 | 通过；保留上游 `.github/workflows/tests.yml`，不进入默认补丁 |
| Python/静态/JVM 测试集合 | 124 个，79 个通过，45 个 JVM 测试跳过（环境没有 `javac`） |
| 运行时 profile | 218 profiles，所有宏已知，schema `0x7fa6219a`，layout 12248 bytes |
| TOTK 资源 | 19 tags，4118 数据行，2180 WebP 图标，5.69 MiB；TSV 实际 4119 行（含注释/表头） |
| RESTBL native | GCC 编译并运行，75 checks passed |
| PHP 语法 | 跳过：环境没有 `php` |
| Android APK/设备 | 本轮未构建/未实测；历史 CI 构建是独立的可选工作流，不是本包验证 |

## 已知测试差异

- 原始 `peanuts/tests/test_login_protection.py` 要求基线未改动的 `RuntimeShaders.java` 直接调用 `AuthBridgeProvider.ensureBackgroundSession`，但源码实际由 `ShaderCapture` 启动已加门禁的 `GameActivity`。包仅调整该测试断言以匹配实际入口，并移除旧 CI/私有证书断言；不修改原仓库运行时代码。详见 [exclusions.md](exclusions.md)。
- 45 个 JVM 测试在安装 JDK 17 后可由同一 `--tests` 命令自动运行；PHP 语法检查在安装 PHP 后自动运行。包不声称这些环境已具备。
- `git diff --check` 会报告 TOTK TSV 中的尾部制表符（空字段是数据格式的一部分），不是补丁应用失败。包保留原资产字节；验证使用 `git apply --check --index`、完整 tree hash 和资源解析，不以去掉数据字段的方式消除警告。
