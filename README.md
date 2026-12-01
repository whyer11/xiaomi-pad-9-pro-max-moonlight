# xiaomi-pad-9-pro-max-moonlight

专为**小米平板 9 Pro Max**深度优化的 Moonlight 串流套件。在原版 Moonlight 之上集成本地输入桥接与小米硬件调校，开箱解决 HyperOS 抢按键、触控板手感、断网重连等实际串流痛点，并配套 Windows 端键盘工具 KeySwap。

> **上游与前身项目**
> - Moonlight 上游项目：[moonlight-stream/moonlight-android](https://github.com/moonlight-stream/moonlight-android)（本仓库基于其 12.2 版本分叉）
> - 前身 · 键盘桥接：[whyer11/workbuddy-moonlight-alt-tab-bridge](https://github.com/whyer11/workbuddy-moonlight-alt-tab-bridge)（已并入本仓库 `bridge/`，Pad 端并入本 App）
> - 前身 · Windows 端：[whyer11/KeySwap](https://github.com/whyer11/KeySwap)（已并入本仓库 `keyswap/`）
>
> 以上前身仓库仅作历史存档，**新的变更只发生在本仓库**。

## 功能特性

### 串流体验（小米硬件调校）

- **小米触控板指针速度**：25%–300% 可调（默认 150%），解决串流指针偏慢
- **小米触控板双指滚动**：速度缩放 + macOS 式惯性续滑，可分别开关
- **断网自动重连**：切换 Wi-Fi / 热点后自动恢复串流，附重连 UI
- **后台/锁屏自动恢复**：切后台、锁屏后回到前台立即自动续上原会话（桌面回桌面、Steam 回 Steam），无需手动重进
- **虚拟鼠标归一化**：三指拖动的 `WorkBuddy Virtual Mouse` 与触控板物理移动不打架

### 键盘桥接（让实体键盘在 Moonlight 里「正常」工作）

HyperOS 会在 Moonlight 之前截获 `Alt+Tab`、`Command` 并把方向键识别成手柄输入。本项目在 Pad 底层（evdev）拦截并改写，全程本地完成，不改 Moonlight/Sunshine：

| 规则 | Pad 端 | Windows 端 |
| --- | --- | --- |
| `Alt+Tab` 窗口切换 | `Alt+Tab` → `Alt+F12` | 还原为 Windows `Alt+Tab` |
| `Command` 作为 Windows 键 | `Command/Left Meta` → `Scroll Lock` | 还原为左 `Win` 键（支持 `Win+E/R/D` 等） |
| 方向键兼容修复 | 上/下/左/右原键值直通 | 无需处理 |
| 三指拖动 | 三指移动 → 虚拟鼠标左键拖动 | 无需处理 |

- 三指拖动支持**速度、续拖时间、落下容错**（0–500 ms）在线调节
- 与 KeySwap 的 **Alt/Ctrl 互换**共存：互换开启时依然保留原生 `Alt+Tab`（含按住 Alt 连按）

### Windows 端 KeySwap

- Alt/Ctrl 互换（运行时、保留原生 Alt+Tab）
- 统一键盘桥接状态机：解析 `Alt+F12` / `Scroll Lock` 并还原
- 只读 UDP 状态接口（57420，协议 V2，仅 Tailscale 网段）

## 工作原理

```
小米键盘 / 触控板 (Xiaomi Keyboard / Xiaomi Touch)
        │  evdev 独占读取（Shizuku shell 权限）
        ▼
alttab_evdev_bridge（本仓库 bridge/，C）
   · Alt+Tab → Alt+F12，Command → Scroll Lock，方向键直通
   · 三指拖动 → uinput 虚拟鼠标（WorkBuddy Virtual Mouse）
        │  Moonlight 串流（网络，无需 adb）
        ▼
Windows：KeySwap（本仓库 keyswap/）
   · Alt+F12 → Alt+Tab，Scroll Lock → 左 Win 键
   · 互换模式状态机 + UDP 状态服务
```

权限说明：底层桥接需要 shell 权限（读 evdev / 写 uinput），经 **Shizuku** 提供。无线调试仅用于首次启动 Shizuku；日常串流与桥接不依赖 adb。

## 安装

### Pad 端

1. 从 [Releases](https://github.com/whyer11/xiaomi-pad-9-pro-max-moonlight/releases) 下载 `Moonlight-WorkBuddy-<版本>.apk` 并安装；
2. 安装并启动 [Shizuku](https://github.com/RikkaApps/Shizuku)（13.6.0+，ADB 模式），授予 WorkBuddy 永久权限；
   - Shizuku 已授予 `WRITE_SECURE_SETTINGS` 时支持开机自启（需连接受信任 WLAN）；
3. 打开 Moonlight → **设置 → 输入设置 → Moonlight 键盘桥接**，点「授权并启动底层桥接」；
4. 在「电脑端实时状态」填入电脑的 Tailscale IPv4 或 MagicDNS 名称并保存；
5. HyperOS 的「切换应用 Alt Tab」快捷键保持**关闭**。

### Windows 端（KeySwap）

1. 从 Releases 下载 `KeySwap-<版本>.zip`，解压运行 `KeySwap.exe`；
2. 勾选「小米 Pad 键盘桥接」；需要 Alt/Ctrl 互换时再开互换选项；
3. 状态接口需要 Tailscale 入站放行（管理员 PowerShell）：

```powershell
New-NetFirewallRule -DisplayName "WorkBuddy Bridge Status (Tailscale)" `
  -Direction Inbound -Protocol UDP -LocalPort 57420 -RemoteAddress 100.64.0.0/10 -Action Allow
```

首次使用 / 迁移细节见 [`keyswap/README.md`](keyswap/README.md)。不要与旧独立 `WorkBuddyAltTabHost.exe` 同时运行。

## 使用

- **桥接状态页**（设置 → 输入设置 → Moonlight 键盘桥接）：四条规则的「已配置 / Pad 端运行中 / 电脑端运行中」实时徽章、暂停/恢复键盘拦截、触控板手势参数（改动即时持久化，下次串流生效）；
- **触控板调校**（设置 → 输入设置）：指针速度、滚动速度、滚动惯性；
- 正常使用无需手动操作：Pad 重启后连上常用 Wi-Fi，直接开 Moonlight 串流。

## 发布

推送与 `app/build.gradle` 中 `versionName` 完全一致的 `v*` 标签，Release 工作流自动构建并发布：

- `Moonlight-WorkBuddy-<versionName>.apk`（正式签名）
- `KeySwap-<版本>.exe` / `KeySwap-<版本>.zip`（版本取自 `keyswap/VERSION`）
- `SHA256SUMS.txt`

同一 tag 同时发布全部产物；已存在的 tag/Release 不允许覆盖。CI 会在每次提交上跑 Android 单测 + KeySwap 回归套件。

## 仓库结构

```
app/          Moonlight App（含键盘桥接设置页与手势调校）
bridge/       Pad 底层桥接 C 源码（evdev 拦截、uinput 虚拟键鼠、三指拖动）
keyswap/      Windows 端 KeySwap（C#，互换 + 桥接状态机 + UDP 状态）
protocol/     三端统一协议 schema（版本、规则、手势参数的唯一来源）
windows-host/ 历史实现（独立 Windows Host，已被 KeySwap 取代）
docs/         设计文档、验证记录、调研报告
scripts/      构建与运维脚本
legacy-ci/    前身仓库的 CI 工作流（存档）
```

## 开发与构建

- Android：JDK 17 + Android SDK（platform 37、build-tools 37、NDK 29），
  `./gradlew :app:testNonRootDebugUnitTest :app:assembleNonRootDebug`；
- 原生桥接：`scripts/ci/build-native-android.sh`（需 `ANDROID_NDK_ROOT`），产物同步到
  `app/src/main/assets/alttab_evdev_bridge`——**注意 schema 升版本后必须重编并更新资产**，
  底层程序的 `version=` 与 `GeneratedBridgeSchema.PRODUCT_VERSION` 精确匹配；
- 协议变更：改 `protocol/bridge-schema.json` 后运行 `protocol/generate-schema.ps1` 同步三端；
- KeySwap：`keyswap/build.ps1`（.NET Framework csc），测试 `keyswap/test.ps1`。

## 故障排查

1. 状态页显示「Shizuku 未运行」→ 打开 Shizuku 确认在运行，并已授予本 App 权限；
2. 「Pad 端离线/状态未知」→ 桥接未启动或底层程序版本与 App 不匹配（重装 App 会自动重新部署）；
3. 「电脑端离线」→ 检查 Tailscale 互通、状态页保存的电脑地址、以及 57420 防火墙规则；
4. 快捷键无效但状态全绿 → 确认 KeySwap 在运行且勾选了「小米 Pad 键盘桥接」；
5. 重启 Pad 后失效 → 检查 Shizuku 开机自启（`WRITE_SECURE_SETTINGS` + 受信任 WLAN）与电池白名单。

## 回滚与卸载

- Pad 底层程序上一版本在 `/data/local/tmp/alttab_evdev_bridge.previous`；
- Windows：KeySwap 目录直接删除；清理状态接口可删除防火墙规则
  `WorkBuddy Bridge Status (Tailscale)`；
- 卸载本 App 不改动 Moonlight/Sunshine/Tailscale/串流显示配置；KeySwap 互换由其自带设置关闭。
