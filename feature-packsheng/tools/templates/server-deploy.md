# 账号与公告服务部署（安全迁移版）

这份文件是迁移包提供的部署说明，不是线上服务已部署的证明。它不含生产数据、管理员、注册口令、密钥或设备。`schema.sql` 只建空表；不要导入任何生产数据转储。客户端源码保留原公开服务地址；接手方应在部署前按下文替换，不能假定原服务属于接手方。

## 1. 环境与入口

- PHP 8.0+，启用 `pdo_mysql`；MySQL 8.0，字符集 `utf8mb4`。
- 使用自己的 HTTPS 域名，例如 `https://example.invalid`（保留域名，不能实际访问）。只把 `peanuts/server/public/` 设为 Web 根；`src/`、`config.php`、`notice.json` 必须位于 Web 根之外。
- 入口为 `/api.php?action=…` 和 `/admin.php`。`config.php`、`src/common.php`、`notice.json` 不应被 Web 访问（应返回 404 或等效拒绝）。

## 2. 建库与配置

1. 在自己的 MySQL 中创建空库及最小权限数据库用户，选择数据库后导入本目录的 `schema.sql`。不要导入生产数据；没有管理员、账号、设备、注册口令或 token 数据。
2. 复制 `config.example.php` 为 `config.php`，保留首行 `<?php` 和末尾 `return [...]`。填入自己的 `db.host`、`db.name`、`db.user`、`db.pass`；数据库密码来自接手方安全配置，不写入 Git。
3. 生成自己的 64 位十六进制 `lib_key`；服务端值必须与客户端构建时的 `ANDROID_LIB_KEY` 完全相同。未配置时，若 APK 包含加密核心，登录后 `libkey` 返回 503，游戏不能启动。没有加密核心的普通构建不需要此密钥。
4. `max_devices` 默认 2；`token_days` 默认 30。客户端仍在每次启动校验会话。
5. 更新客户端 `android/app/src/main/java/dev/nxnative/android/Auth.java` 的 `SERVER` 常量为自己的 `https://YOUR_HOST/api.php?action=`；`MainActivity.java` 的 `WIKI_URL` 是 FAQ 网站入口，按需替换。公告更新下载地址由管理员设置，不在客户端硬编码。

## 3. 管理员与注册

- 空库第一次打开 `admin.php` 时，首位访问者可设置管理员。先限制访问或立即完成设置；该初始化流程没有额外口令保护。
- 登录后台后添加注册口令（8–64 字符，可多个）。没有启用口令时注册关闭。口令在后台明文显示；不要把它们放进源码、日志或迁移包。
- 后台可禁用/启用账号、清空设备绑定、编辑公告。密码与 token 在数据库中为哈希；注册口令按源码设计存为明文，必须限制数据库/后台访问。

## 4. 公告

- `notice.example.json` 仅是安全模板，默认关闭，更新与维护也关闭。需要公告时，管理员从后台保存，或将模板复制为 Web 根之外的 `notice.json` 并自行改写；不要覆盖线上运行数据。
- 维护（拦截）> 强制更新 > 更新提示 > 普通公告。普通公告频率为 `open`（每次）、`once`（同 ID 一次）和 `daily`（每日 N 次）；更换 ID 可重新计数。`min_version` 是客户端版本门槛。
- 公告拉取失败静默；不要把公告故障当成账号登录故障。后台的富文本编辑器从 jsDelivr 加载，CDN 不可用时退回源码编辑。

## 5. 接口

所有接口使用 `POST` 和 JSON 请求体。端点为 `api.php?action=<动作>`。

| action | 必要字段 | 返回/说明 |
|---|---|---|
| `register` | `username`, `password`, `passphrase` | `{"ok":true}`；注册关闭 503、口令错 401、重名 409 |
| `login` | `username`, `password`, `device_id` | `{"ok":true,"token":"…","username":"…"}`；设备数满/禁用 403 |
| `check` | `device_id`, `token` | 启动校验；401 过期/不存在，403 被禁用 |
| `logout` | `device_id`, `token` | 清除该设备 token |
| `libkey` | `device_id`, `token` | `{"ok":true,"key":"…"}`；未配置 503 |
| `notice` | `device_id`, `token` | `{"ok":true,"notice":{…}}`；文件缺失返回关闭状态 |

用户名 3–20 位（字母、数字、下划线），密码 6–72 字节，设备 ID 16–64 位（字母、数字、`_`、`-`）。登录失败有延迟，但不是完整限流；如需公网服务，另行部署限流和监控。

## 6. 安全检查

- 不要提交 `config.php`、`notice.json`、数据库导出、签名 keystore 或私有 seeds。迁移补丁恢复并扩展了基线 `.gitignore`，但部署系统仍应单独保护这些文件。
- 先在隔离测试环境验证注册、登录、同设备重新登录、第三台设备限制、禁用账号、注销、公告和 `libkey`；随后删除测试账号。不要向原服务发送测试凭据。
- 后台使用 Cookie（HttpOnly、Secure、SameSite=Strict）与 CSRF 令牌。客户端加固不能替代服务端鉴权；公开客户端可被逆向，服务端也不能保证防止抓包/改代码绕过。
