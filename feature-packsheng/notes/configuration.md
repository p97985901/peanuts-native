# 配置、依赖与外部输入

## Android 构建与签名

- `android/app/build.gradle`：默认本地 keystore 路径/别名/密码已移除；只读取环境变量。`NX_SIGN_STORE` 或 `ANDROID_RELEASE_STORE_FILE` 指向接手方 keystore；`NX_SIGN_ALIAS` 或 `ANDROID_RELEASE_KEY_ALIAS` 指定别名；`NX_SIGN_PASS` 或 `ANDROID_RELEASE_STORE_PASSWORD` 指定 store 密码；`ANDROID_RELEASE_KEY_PASSWORD` 可单独指定 key 密码，默认等于 store 密码。
- `-PnxRelease=true` 需要自定义签名；没有时 Gradle 报错。标准 `-PnxApp=peanuts -PnxVersion=0.1.26 apk` 可使用 Android debug 签名回退（不是正式签名）；历史 CI 成功不等于正式发布签名。`peanutsHardened` 对 `nxApp=peanuts` 且 `nxAppId=peanuts` 或正式构建开启，`Integrity.java` 校验构建时计算的 `EXPECTED_CERT_SHA256`。
- `ANDROID_LIB_KEY`（或 Gradle `-PnxLibKey`）为 64 位十六进制。设置后只加密 `libnxhost*.so`、`libnxlaunch*.so` 为 `assets/nxlibs/<soname>.bin`，格式 `TLB1 + IV + AES-256-GCM ciphertext/tag`；不加密 import/adreno/hook。服务端 `lib_key` 必须完全相同，客户端登录后取密钥，退出清缓存。未设置时核心不加密；不要把密钥写入仓库或命令历史。
- `android/app/gradle.properties` 启用 AndroidX。`android/app/build.gradle` 依赖 ML Kit `language-id:17.0.6`、`translate:17.0.3`；`proguard-rules.pro` 保留 JNI、账号、TOTK、Mistel 等入口。Android 资源二进制 `.bin` 不压缩。
- 构建环境：Android Gradle Plugin 8.13.2、Java 17、Android SDK 36、NDK 28.2.13676358、CMake 3.22.1；完整 APK 另需 Python 3.14、.NET 10、zsh、on-device packer stage。包不包含这些外部工具或 APK。

## 服务端与客户端地址

- `peanuts/server/config.example.php`：复制为服务端私有 `config.php`；填自己的 `db.host/name/user/pass`、`max_devices`、`token_days`、`lib_key`。数据库名/用户示例为 `your_database`/`your_database_user`；密码与库密钥为 `CHANGE_ME`/`CHANGE_ME_64_HEX` 占位，不可直接部署。
- `peanuts/server/schema.sql`：安全重建的空表结构，含 `admins/devices/passphrases/settings/users`、唯一键与外键；无账号、管理员、设备、密码、token 或注册口令数据。生产 SQL 不在包内。
- `peanuts/server/DEPLOY.md`：PHP 8.0+、`pdo_mysql`、MySQL 8.0、HTTPS；只公开 `public/`，`config.php`、`src/`、`notice.json` 必须在 Web 根之外。空库首次访问 `admin.php` 可设置管理员，部署后立即完成或限制访问；注册口令由后台创建，未启用时注册关闭。
- 客户端 `Auth.java` 的 `SERVER` 保留公开快照地址 `https://hs.xzbbk.cn/api.php?action=`；`MainActivity.java` 的 `WIKI_URL` 保留 `https://hs.xzbbk.cn/`。接手方必须替换为自己的 HTTPS 地址；这不是凭据，也不表示原服务已部署/可用。`Auth.GROUP` 是公开社区 ID，按需替换。
- `notice.example.json` 默认关闭，更新/维护关闭，URL 为 `https://example.invalid/...`。运行时 `notice.json` 由管理员生成/保存；不要提交。公告拉取失败静默，维护拦截优先。

## GameBanana、翻译与 TOTK 资源

- GameBanana 使用公开 v11 API `https://gamebanana.com/apiv11/`，仅 TOTK；不需要在源码中放 API key。预览仅 HTTPS 且限制 host/重定向/大小；下载校验 MD5/SHA-256（若提供）。
- ML Kit 设备翻译需联网下载语言模型，失败回退原文；缓存本地。外部服务可用性不是包验证结果。
- TOTK 数据与图标已内置：`android/app/src/peanuts/assets/totk/totk_data.tsv`、`totk_icons.bin`。`python3 peanuts/scripts/totk_assets.py --check` 可离线检查；重建需接手方提供 `marcrobledo/savegame-editors/zelda-totk` 本地源，MIT 归属见 `android/NOTICE.md`。

## 私有 seeds 与生成物

- `peanuts/prewarm-sha256.tsv` 是基线已有的 26 个私有 release seed 校验清单；本包不含这些种子。`PN_PREWARM_SEEDS` 指向接手方私有目录，文件名 `<title>.seed`；`-PnxRelease=true` 或显式设置该变量时缺失会失败。标准非正式构建可在缺失时回退/空种子，不等于正式构建完整。
- 默认补丁删除的 26 个基线公开 `dm/games/<title>/vk_prewarm.bin` 与上述私有清单无交集；补丁不嵌入任何种子字节。根 `dmsh_vk.lib` 是 TOTK 专用生成物，不纳入；运行时读取游戏 pack 内 `shaders/v-<DMSH_VK_CHAIN>/dmsh_vk.lib`。

## 可选历史 APK 工作流

- 默认不应用。单独使用 `patches/ci-build-apk.patch` 或 `tools/apply.sh --optional`。它保留上游 `.github` 文件，不含签名密钥/密码/私有 seeds；触发 `arena/**` push 或手动，使用 runner Android SDK、Python 3.14、.NET 10、zsh 和 on-device stage。
- 历史云端构建曾成功并校验签名/ZIP，但它是标准 native 非正式构建，26 私有 seeds 全缺；不能把它当作本迁移包的设备验证或正式发布。
