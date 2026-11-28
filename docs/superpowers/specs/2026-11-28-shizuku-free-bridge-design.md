# 去 Shizuku 化：自托管 shell 权限服务设计

日期：2026-11-28
状态：**已封存（2026-11-28 决定保持 Shizuku 依赖，不做此改造）**
前置：`2026-09-13-v2-architecture-refactor-design.md`

## 1. 背景与问题

2026-11-28 的实际故障：Pad 上 Shizuku 被卸载（原因不明），`BridgeUserService`
随之无法运行，`alttab_evdev_bridge` 停止，表现为：

- HyperOS 在 Moonlight 之前截获 `Alt+Tab` / `Command`，KeySwap 的
  Alt/Ctrl 互换 + 保留 Alt+Tab 全部失效；
- 三指拖动虚拟鼠标消失；
- 状态页显示桥接异常。

排查确认 Windows 端（KeySwap 1.1.0、UDP 57420 状态服务、防火墙）完全正常，
断点集中在 Pad 侧的权限通道。恢复只需重装 Shizuku 并启动——但这暴露了单点依赖：
**整个产品的输入链路依赖一个可以被卸载的第三方 App**。

## 2. 目标与非目标

**目标**

1. 不安装 Shizuku App 也能以 shell 身份运行 `BridgeUserService`；
2. 首次配置只依赖 Pad 本机操作（无线调试 + 配对码），全程不需要电脑；
3. 重启后自动恢复，无需手动干预；
4. 现有用户（Shizuku 已装可用）无感迁移；
5. native-bridge、协议 V2、Windows 端、KeySwap 零改动。

**非目标**

- 不追求无特权运行（evdev 独占 + uinput 注入是硬边界，见 §3）；
- 不改动按键映射规则与三指拖动算法；
- 不做 Root 模式以外的新特权获取方式（预装、系统签名不现实）。

## 3. 依赖的本质：shell 权限，不是 Shizuku

底层桥接必须做两件普通 App 权限碰不到的事：

| 能力 | 设备节点 | 权限要求 | 为什么绕不开 |
| --- | --- | --- | --- |
| 在 HyperOS 之前读实体键盘 | `/dev/input/event*`（EVIOCGRAB 独占） | root 或 shell（input 组） | HyperOS 的快捷键截获在系统输入层，App 的 `onKeyDown` 收不到；只有 evdev 层能抢先 |
| 注入虚拟鼠标（三指拖动） | `/dev/uinput` | root 或 shell | 需要「左键按住 + 相对位移」的鼠标语义；无障碍手势是屏幕级绝对路径，Moonlight 转发不了 |

Shizuku 的作用仅是：**免 Root 获得 shell（ADB）身份**，并把该身份下运行的
`BridgeUserService` 以 Binder 回连给 App。因此「去 Shizuku」的正确含义是
**用自有的 shell 身份通道替代 Shizuku App**，而不是取消特权。

### 耦合面盘点（当前代码）

特权侧（需 shell 身份，可原样迁移）：

- `BridgeUserService`：部署 `alttab_evdev_bridge`、清理旧进程、
  `NativeBridgeSupervisor` 守护；
- `BridgeBinderProtocolV2`：仅 3 个事务（status / set_active / set_gesture_config）。

App 侧（需替换）：

- `BridgeController`：`Shizuku.bindUserService` / 权限请求 / Binder 监听；
- 依赖：`dev.rikka.shizuku:api:13.1.5`、`dev.rikka.shizuku:provider:13.1.5`。

结论：特权逻辑本身已隔离良好，IPC 面极小，改造范围可控。

## 4. 方案选型

| 方案 | 去 Shizuku | 需要电脑 | 需要 Root | 评价 |
| --- | --- | --- | --- | --- |
| A. 内置无线调试启动器（自连本机 adbd，`app_process` 拉起服务） | ✅ | 否（配对后全自动） | 否 | **推荐**。机制与 Shizuku 相同，去掉第三方 App 依赖 |
| B. Root 模式（`su` 直接跑） | ✅ | 否 | 是 | 可作为 A 的可选回退，不能作主路径 |
| C. 保留 Shizuku + 加固（卸载检测、自动重装、守护） | ❌ | — | — | 降低复发率但单点仍在，列为过渡方案 |
| D. 无障碍 / 隐藏 API / 修改 Moonlight | — | — | — | 不可行：触不到 evdev 层 |

推荐 **A 为主、B 为可选回退、C 作为自动探测的第一顺位**（已装 Shizuku 的老用户
零配置继续用，新用户走 A）。

## 5. 方案 A 详细设计

### 5.1 原理

Android 11+ 的「无线调试」（adbd over TLS）允许设备以 ADB 客户端身份连接
**本机自己的 adbd**——这正是 Shizuku 13.x 免 Root 启动的原理，LADB 类工具同理。
连接建立后执行 `app_process`（和 Magisk/Shizuku 同款手法）即可拉起一个
**shell uid** 的 Java 进程托管 `BridgeUserService`。

关键事实（已在本设备验证）：

- 无线调试配对后，TLS 连接可复用（客户端密钥存于 `/data/misc/adb/adb_keys`）；
- 连接端口由 mDNS 广播（`_adb-tls-connect._tcp`），重启会变，可自动发现；
- shell 身份可用 `pm grant` 自授 `WRITE_SECURE_SETTINGS`（无需电脑），
  这是实现开机自启的钥匙（与 Shizuku 非 Root 自启条件一致）。

### 5.2 架构

```
当前：
  App ── Shizuku API/Binder ── shizuku_server(shell uid) ── BridgeUserService
                                        ▲
                          Shizuku App（第三方，可被卸载）

目标：
  App ── LocalSocket(token) ── BridgeServiceHost(shell uid) ── BridgeUserService
   │                               ▲
   └── AdbClient(TLS, 自连本机 adbd，app_process 拉起) ──┘
        ▲ 配对密钥/连接参数存 App 私有目录；mDNS 自动发现端口
```

### 5.3 新增模块（android-bridge）

**a. `priv/ShellServiceHost`（shell uid 进程，替代 Shizuku 服务端）**
- 由 `app_process` 启动，CLASSPATH 指向随 APK 分发的 `bridge-service.dex`；
- 承载现有 `BridgeUserService` 逻辑（部署二进制、`NativeBridgeSupervisor`）；
- 监听 LocalSocket（`/data/local/tmp/wb-bridge.sock`），逐连接校验 token；
- token 由 App 在启动命令行里下发（只经 TLS adb 通道 + argv，不落盘）；
- 退出前释放 evdev grab、杀掉桥接子进程（对齐现有 `destroy()` 语义）。

**b. `adb/`（App 进程内的无线调试客户端）**
- `AdbPairingClient`：SPAKE2 配对（`_adb-tls-pairing._tcp`），一次配对长期有效；
- `AdbConnection`：TLS 连接（`_adb-tls-connect._tcp`）、执行 `shell:` 服务；
- `MdnsServiceDiscovery`：基于 Android NSD 自动发现两个端口；
- 实现来源：移植 Shizuku starter 的配对/连接实现（Apache 2.0，需保留版权头）
  或等价开源实现；**Phase 0 先做可行性验证**（见 §8）。

**c. `BridgeController` 后端抽象**
- `PrivilegedBackend` 接口：`status()` / `setActive()` / `setGestureConfig()` /
  `connect()` / `disconnect()`；
- 三个实现：`SelfHostedBackend`（方案 A）、`ShizukuBackend`（现状，代码原样保留）、
  `RootBackend`（可选，`su` 拉起同一 Host）；
- 自动探测顺序：SelfHosted（已配对）→ Shizuku（已装且已授权）→ Root（已 root）；
  都不可用时进入设置引导页。

**d. 设置与状态 UI**
- 新增「桥接服务」设置卡：显示当前后端（自托管 / Shizuku / Root）、连接状态；
- 配对向导：开启无线调试 → 显示配对码输入框 → 一键配对 + 自授
  `WRITE_SECURE_SETTINGS`；
- 状态页故障语义细化（本次事故的直接教训）：区分「未安装 Shizuku /
  Shizuku 未运行 / 未授权 / 服务未连接 / 桥接进程退出 / 设备 grab 失败」，
  每种给出可操作的修复入口。

### 5.4 开机自启与守护

1. 配对成功后自动执行 `pm grant local.workbuddy.alttab
   android.permission.WRITE_SECURE_SETTINGS`（经自有的 adb 连接执行）；
2. `BootReceiver` 收到开机广播后：确保无线调试开启 → mDNS 发现 →
  重连 → 重新拉起 `ShellServiceHost`；
3. App 内 watchdog（现有 `DashboardCoordinator` 的刷新循环扩展）：发现
  socket 断开即按退避策略重建；桥接进程崩溃由 `NativeBridgeSupervisor`
  现有背压重启逻辑兜底；
4. 电池优化白名单引导（HyperOS 杀后台是独立风险，沿用 README 的约定）。

### 5.5 安全与隐私（与现状持平）

- 状态与控制仅走本地 socket + 随机 token；不新增任何网络监听；
- 配对密钥、token 仅存 App 私有目录 / 内存；
- 桥接输出仍只有启动、停止、映射事件，不记录普通键内容；
- 不引入任何远程控制能力（协议 V2 / UDP 57420 语义不变）。

## 6. 兼容与迁移

- **老用户**：检测到 Shizuku 在跑则继续走 `ShizukuBackend`，行为零变化；
  可在设置里手动切换到自托管（享受去依赖收益）；
- **新用户 / Shizuku 被卸载**：走配对向导，一次配置；
- **版本要求**：无线调试需 Android 11+（API 30）。`minSdk` 保持 26，
  API 26–29 设备回退 Shizuku 或 Root 模式，设置页明示；
- **协议**：`WB_NATIVE_V2` / `WB_STATUS_V2` / `bridge-schema.json` 均不动；
  本仓库 Windows Host 与 KeySwap 无需更新。

## 7. 风险与开放决策

| 风险 | 影响 | 缓解 |
| --- | --- | --- |
| adb TLS 配对客户端实现复杂度 | 最大的工期变量 | 移植 Shizuku starter（已验证可行的实现）；Phase 0 先行 |
| HyperOS 对无线调试重启后的端口/开关行为 | 自启失败 | mDNS 自动发现 + `WRITE_SECURE_SETTINGS` 保持开关；失败时状态页给出重新开启入口 |
| 首次连接的「允许调试」授权弹窗 UX | 用户困惑 | 向导文案明确指引；仅首次出现 |
| API 26–29 无无线调试 | 老设备 | Shizuku / Root 回退，明示能力边界 |

**待拍板的决策点**（见 §9 讨论）：

1. 后端策略：保留三后端自动回退（推荐），还是硬切自托管、彻底移除
   Shizuku 依赖？
2. RootBackend 是否纳入本期（约 +1～2 天，收益是已 root 用户的零配置）？
3. Shizuku 依赖是否在本改造完成后从 `build.gradle` 移除，还是保留为可选编译？

## 8. 分阶段实施

| 阶段 | 内容 | 验收 | 预估 |
| --- | --- | --- | --- |
| P0 可行性验证 | 在本设备完成：本机 adbd TLS 配对+连接 → `app_process` 拉起 shell 进程 → 打开 `/dev/input/event*` 与 `/dev/uinput` | 手动实验脚本跑通，记录 HyperOS 行为差异 | 1–2 天 |
| P1 自托管主链路 | `ShellServiceHost` + LocalSocket IPC + `AdbClient` 配对向导 + `SelfHostedBackend` | 不装 Shizuku 完成 Alt+Tab 桥接与三指拖动；拔掉 Shizuku 全功能不受影响 | 约 1 周 |
| P2 自启与守护 | `WRITE_SECURE_SETTINGS` 自授、BootReceiver、watchdog、状态页故障语义 | 重启 Pad 后 2 分钟内自动恢复；故障时状态页指明原因 | 2–3 天 |
| P3 收尾 | ShizukuBackend 兼容保留、RootBackend（若拍板）、文档与安装包说明、回归测试 | 三后端矩阵回归；README 更新 | 1–2 天 |

回归测试重点：Alt+Tab 连按、Command+E/Win+D、右 Alt、暂停/恢复拦截、
手势三参数热更新、状态页四条规则徽章、KeySwap 互换模式下全链路。

## 9. 验收标准

1. 卸载 Shizuku 的设备：配对一次后，Alt+Tab 桥接、Windows 键、方向键、
   三指拖动全部正常；重启自动恢复；
2. 已装 Shizuku 的设备：行为与 0.9.3 一致，无新增操作；
3. 状态页能在「Shizuku 不可用 / 服务未连接 / grab 失败」等场景给出明确原因；
4. Windows 端与 KeySwap 零改动即兼容；
5. 全程无新增网络暴露面，无按键内容日志。
