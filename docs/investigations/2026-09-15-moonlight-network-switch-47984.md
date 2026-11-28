# Moonlight 网络切换后 47984/47989 启动失败调查

日期：2026-09-15  
状态：已用 Pad + PC 双端监控复现；结论有日志证据。

## 1. 现象

在 Pad 上先连家里 Wi‑Fi，再切到手机热点（当作“外网”）后，Moonlight 启动串流失败：

```text
启动失败 error0
请检查您的防火墙和端口转发规则中的端口
  tcp 47984
  tcp 47989
```

用户观察：**不杀 Moonlight 则一直失败；强制停止并重新打开后可正常连接。**

## 2. 结论摘要

1. **PC 端 Sunshine 监听与防火墙正常**，不是“端口没开”。
2. 切网后 **Pad 上的 Tailscale 路径本身可以恢复**（`ping 100.81.73.56`、`nc 47989/47984` 均可 OK）。
3. **失败集中在 Moonlight 客户端进程未在新网络上重建连接**；杀进程重开后成功，与“陈旧 socket / 未 rebind”一致。
4. 本次所谓“5G”实测为 **Wi‑Fi → 手机热点**（`wlan0` 从 `192.168.0.126` 变为 `10.192.99.78`，全程 `cell=0`）。

## 3. 环境

| 项目 | 值 |
| --- | --- |
| Pad | Xiaomi Pad 9 Pro Max（`M367FC`），Android 17 |
| PC | Windows，Sunshine 监听 `0.0.0.0:47984/47989/47990/48010` |
| PC Tailscale | `100.81.73.56` |
| Pad Tailscale | `100.74.136.33`（`tun1`） |
| PC 以太网 | `192.168.0.117/24` |
| 监控窗口 | 2026-09-15 21:02:21 – 21:07:16（Pad），21:02:34–21:06:00（PC） |

## 4. 监控方法

### 4.1 Pad 侧（每秒）

脚本：`AltTabBridge/scripts/pad-5g-monitor.sh`  
日志：`/sdcard/wb-stream-monitor.log`（已拉取到 `wb-stream-monitor/pad-5g-monitor.log`）

每行记录：

- `wlan` / `cell` / `ts` 接口是否有 IPv4
- `ping_ts`：`ping -c 1 100.81.73.56`
- `ping_lan`：`ping -c 1 192.168.0.117`
- `tcp89` / `tcp84`：`nc -z -w 2 100.81.73.56 47989|47984`
- `ip route get 100.81.73.56` 与当前 IPv4 列表

### 4.2 PC 侧（约 500 ms）

脚本：`AltTabBridge/scripts/monitor-5g-stream.ps1`  
日志：`%TEMP%\wb-stream-monitor\monitor-*.csv`

采样：Tailscale status、ping Pad、Sunshine 日志增量、与 Pad Tailscale IP 的 TCP 连接状态。

## 5. Pad 时间线证据

| 时间 | 网络状态 | ping_ts | ping_lan | tcp89 | tcp84 |
| --- | --- | --- | --- | --- | --- |
| 21:02:21–21:04:26 | `wlan0=192.168.0.126`（家 Wi‑Fi） | OK | OK | OK | OK |
| 21:04:27 | `wlan=0` 瞬断，无 wlan0 地址 | **FAIL** | OK | **FAIL** | OK |
| 21:04:32–21:04:37 | 家 Wi‑Fi 恢复 | OK | OK | OK | OK |
| 21:04:38 | 切到热点 `wlan0=10.192.99.78` | **FAIL** | **FAIL** | **FAIL** | OK |
| 21:04:45–21:07:13 | 热点稳定 | 多数 OK | **FAIL**（预期） | 多数 OK | 多数 OK |

摘录：

```text
21:04:26 wlan=1 ... wlan0=192.168.0.126/24 tun1=100.74.136.33/32 | ping_ts=OK tcp89=OK tcp84=OK
21:04:27 wlan=0 ... tun1=100.74.136.33/32 | ping_ts=FAIL tcp89=FAIL tcp84=OK
21:04:38 wlan=1 ... wlan0=10.192.99.78/24 tun1=100.74.136.33/32 | ping_ts=FAIL ping_lan=FAIL tcp89=FAIL
21:04:45 wlan=1 ... wlan0=10.192.99.78/24 tun1=100.74.136.33/32 | ping_ts=OK ping_lan=FAIL tcp89=OK tcp84=OK
```

要点：

- 全程 `cell=0`，未走蜂窝；是 **另一张 Wi‑Fi（热点）**。
- `100.81.73.56` 的路由始终为 `dev tun1`。
- 切网瞬间 Tailscale 探测会失败，数秒后可恢复。

## 6. PC 侧证据

### 6.1 静态检查（切网前）

- `netstat`：`0.0.0.0:47984/47989/47990/48010` 均为 `LISTENING`（PID 14284 sunshine）。
- 防火墙：`Sunshine` Inbound Allow TCP/UDP Any，Profile Any。
- `Test-NetConnection 100.81.73.56:47984` → `TcpTestSucceeded=True`。

### 6.2 会话日志（与 Pad 切网后对应）

```text
21:05:36–21:05:37  大量 Warning: WSASendMsg() failed: 10022
21:05:37.957       Info: CLIENT CONNECTED
21:05:54.355       Error: Couldn't receive data from udp socket: ...无法连接
21:05:54.372       Info: CLIENT DISCONNECTED
21:05:59.389       Info: CLIENT CONNECTED   （用户杀 Moonlight 后重开）
```

Tailscale 在 21:05 仍为：

```text
xiaomi-pad-9-pro-max  active; direct [2408:8440:...]:54796
```

PC 上与 `100.74.136.33` 的 TCP 大量处于 `TimeWait` / 少量 `SynReceived`，说明旧连接在关闭、新连接在重试。

## 7. 根因分析

| 假设 | 证据 | 判定 |
| --- | --- | --- |
| Sunshine 未监听 / 防火墙未放行 | netstat + 防火墙规则正常；切网后 nc 可通 | **排除** |
| Tailscale 完全不可用 | 切网稳定后 ping_ts=OK；status 为 active direct | **排除“一直不通”** |
| Moonlight 未处理网络切换 | 切网后底层探测已 OK，但 App 仍报 47984/47989；杀进程后立即成功 | **主因** |
| 切网瞬间路径抖动 | 21:04:27、21:04:38 有短时 FAIL | **触发条件** |

解释：

1. 切网前 Moonlight 已在旧 Wi‑Fi 上建立/缓存到 Sunshine 的连接状态。  
2. 系统默认网络变为热点后，旧 TCP 对端不可达；Moonlight 未按新网络重建控制通道。  
3. 用户再次“启动串流”仍复用坏连接或未刷新的路径，表现为 **error0 + 点名 47984/47989**。  
4. `force-stop` 后新进程重新 `connect`，路径已是热点 + Tailscale，故成功。

`WSASendMsg 10022` 与 UDP 接收失败是 **会话层副作用**（多网卡 / 对端地址失效），会加重不稳定，但不是“永远连不上”的根因。

## 8. 使用与修复建议

### 8.1 用户操作（立即可用）

1. 切换网络（家 Wi‑Fi ↔ 热点 / 蜂窝）后，**强制停止 Moonlight 再打开**。  
2. Moonlight 主机固定使用 **`100.81.73.56`**，不要用 `192.168.0.117`。  
3. 热点串流时避免 Clash TUN 与 Tailscale 抢默认路由（本机 Meta 网卡曾持有 `0.0.0.0/0` metric 0）。

### 8.2 产品侧（WorkBuddy fork 可选）

在 `Game` / 连接层监听 `ConnectivityManager` 默认网络变化：

- 网络切换时主动断开当前会话并清理 socket；  
- 自动用同一主机地址重连，或明确提示“网络已切换，请重新连接”。

### 8.3 服务端（Sunshine）

- 保持现有监听与防火墙即可。  
- `WSASendMsg 10022` 可单独跟踪，但与本 issue 的客户端重启可恢复现象分离。

## 9. 产物路径

| 文件 | 说明 |
| --- | --- |
| `scripts/pad-5g-monitor.sh` | Pad 端监控脚本 |
| `scripts/monitor-5g-stream.ps1` | PC 端监控脚本 |
| `%TEMP%\wb-stream-monitor\pad-5g-monitor.log` | Pad 原始日志 |
| `%TEMP%\wb-stream-monitor\monitor-20260915-210234.csv` | PC 采样日志（覆盖切网窗口） |

## 10. 结论

**在 Sunshine 与 Tailscale 路径正常的前提下，切网后 Moonlight 不杀进程无法恢复 47984/47989 控制连接；强制重启客户端后可连接。**  
应按客户端网络切换处理缺陷修复，而不是继续改端口转发或 PC 防火墙。
