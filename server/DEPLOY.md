# Peanuts WebSocket relay 部署（宝塔由用户自行操作）

## 现状与文件

本目录包含可运行的 WebSocket 房间/消息中继服务，但**尚未接入 Android 游戏客户端，因此不是本轮完整联机交付，也不要公开给真实玩家使用**。当前实现：创建/加入/离开、成员列表广播、心跳、状态/数据转发、断线成员清理和空房清理。约束：最多 8 人/房间、默认最多 2000 个房间、每连接每秒 30 条消息、单帧 64 KiB。

| 文件 | 用途 |
|---|---|
| `relay.py` | asyncio WebSocket 服务；仅本机监听，WebSocket `/ws`，HTTP `GET /healthz` |
| `requirements.txt` | Python WebSocket 依赖 |
| `test_relay.py` | 房间码/容量和真实本机 WS 创建、加入、转发、断开冒烟测试 |
| `DEPLOY.md` | 本部署说明 |

## 本地运行和测试

要求 Python 3.11+。在仓库 `server/` 下执行：

```sh
python3 -m venv .venv
. .venv/bin/activate
pip install -r requirements.txt
python -m unittest -v
PEANUTS_LISTEN=127.0.0.1 PEANUTS_PORT=8765 .venv/bin/python relay.py
```

默认只监听 `127.0.0.1:8765`。配置完成后，健康检查为 `https://hs.xzbbk.cn/healthz`，预期 `200` 与 `{"status":"ok"}`；WebSocket 地址固定为 `wss://hs.xzbbk.cn/ws`。可用 `curl -i https://hs.xzbbk.cn/healthz` 与支持 WebSocket 的客户端检查。服务日志输出 stdout/stderr，由宝塔守护进程或 systemd 收集。心跳读超时可配置 `PEANUTS_HEARTBEAT_TIMEOUT`（默认 35 秒），房间进程上限 `PEANUTS_MAX_ROOMS`（默认 2000）。

## 宝塔配置步骤

1. **建站/DNS**：宝塔“网站”→添加站点，域名 `hs.xzbbk.cn`；DNS A/AAAA 指到 VPS。上传 `server/` 到例如 `/opt/peanuts-relay/server`，勿把 Python 源码放在公开网站根目录。
2. **SSL**：网站→SSL，申请并启用证书；开启强制 HTTPS。外部服务仅开放 TCP 443（SSH 管理端口按需限制来源）；云安全组和系统防火墙均不要放行 8765。
3. **Nginx 反代**：将 `location /ws` 代理到 `http://127.0.0.1:8765/ws`，并使用 HTTP/1.1、保留 Host、设置 `Upgrade $http_upgrade` 与 `Connection "upgrade"`、关闭代理缓冲，读/发送超时建议 3600 秒。`location = /healthz` 也代理至 `http://127.0.0.1:8765/healthz`（普通 HTTP，无 Upgrade）。若使用宝塔反向代理界面，请确认 `/ws` 路径保留、WebSocket 支持开启，不要把 `/healthz` 重写到 `/ws`。
4. **运行环境**：服务器安装 Python 3.11+；进入 `/opt/peanuts-relay/server` 建 venv 并安装：`python3 -m venv .venv && .venv/bin/pip install -r requirements.txt`。部署后执行 `.venv/bin/python -m unittest -v`。
5. **进程守护**：宝塔 Python 项目或 systemd 设置工作目录 `/opt/peanuts-relay/server`，启动命令 `/opt/peanuts-relay/server/.venv/bin/python /opt/peanuts-relay/server/relay.py`，环境变量 `PEANUTS_LISTEN=127.0.0.1`、`PEANUTS_PORT=8765`、`PEANUTS_HEARTBEAT_TIMEOUT=35`、`PEANUTS_MAX_ROOMS=2000`。开启开机启动、异常重启；日志落盘并轮转。
6. **防火墙和监听核验**：`ss -ltnp` 应只显示 `127.0.0.1:8765`，不能是 `0.0.0.0:8765`。外部检查 TCP 443 可达且 8765 不可达；不要为方便调试而开放 8765。
7. **健康/故障排查**：`curl -i https://hs.xzbbk.cn/healthz` 应为 200；WebSocket 客户端连 `wss://hs.xzbbk.cn/ws` 后发送 `{"type":"ping"}` 应收到 `{"type":"pong"}`。502 检查守护进程和 127.0.0.1:8765；握手失败检查 TLS、`/ws` 转发路径及 Upgrade/Connection；掉线检查 Nginx 超时与进程日志。查看宝塔 Python 项目日志、Nginx 站点访问/错误日志和 systemd 日志。

## 原型协议（需客户端适配）

每条消息是 UTF-8 JSON。客户端命令 `create{name}`、`join{room,name}`、`leave`、`ping`、`state{payload}`、`data{payload}`；服务端回应 `created`、`joined`、`members`、`pong`、`error`，并将 state/data 转发给房间其他成员。房间码形如 `ABCD-EFGH`。Payload 目前是无模式 opaque JSON；没有身份验证、持久化、客户端版本协商、玩家状态校验或端到端加密。接入正式客户端前必须完善协议安全和兼容性审查。
