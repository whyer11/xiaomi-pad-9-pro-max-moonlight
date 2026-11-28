# 三仓合一：AltTabBridge × MoonlightWorkBuddy × KeySwap 单仓化设计

日期：2026-11-28
状态：提案（待评审）
关联：`2026-11-28-shizuku-free-bridge-design.md`（改造顺序见 §8）

## 1. 背景与目标

当前产品能力分散在三个仓库：

| 仓库 | 内容 | 技术栈 | 版本 | 现状 |
| --- | --- | --- | --- | --- |
| `AltTabBridge` | Pad 桥接 App（`local.workbuddy.alttab`，31 个 Java 文件）、native 桥接（C）、协议 schema、Windows Host（历史实现）、文档 | Java + C + C(Win) | 产品 0.9.3 | 功能核心，与 KeySwap 以协议 V2 对接 |
| `MoonlightWorkBuddy` | moonlight-android 的 fork（upstream 同步），已集成小米触控板归一化、两指滚动惯性、WorkBuddy 按钮、断网重连 UI | Java + JNI(C) | 12.2-workbuddy.1 | 与桥接 App 仅一处字符串耦合 |
| `KeySwap` | Windows 键盘工具（Alt/Ctrl 互换 + 统一键盘桥接 + UDP 状态服务） | C# WinForms | 1.1.0 | README 已声明后续 Windows 开发集中于此 |

**目标**

1. 三仓合并为一个仓库，日常只迭代一处；
2. 一次 Release 同时发布 Pad 端、Moonlight、KeySwap；
3. 将桥接 App 合并进 Moonlight App（如 §5 评估：可行），Pad 上只装一个 APK。

**非目标**

- 不改按键规则、协议 V2、三指拖动算法；
- 不在本改造中做「去 Shizuku 化」（独立提案，按 §8 顺序在合并后落地）；
- 不改变 KeySwap 的对外行为。

## 2. 合并可行性结论

### 2.1 App 合并（桥接 App 并入 Moonlight）：可行

- 两 App 间**没有 IPC**。唯一耦合是
  `ExternalPointerNormalizer.java` 里的设备名字符串
  `WORKBUDDY_MOUSE = "WorkBuddy Virtual Mouse"`（Moonlight 识别桥接创建的
  虚拟鼠标做指针归一化），设备名保持不变即可无缝衔接；
- 桥接 App 自身职责单纯：部署/守护 `alttab_evdev_bridge`、状态页 UI、
  UDP 状态探测。全部代码可平移进 Moonlight 模块；
- Shizuku 以 `ShizukuProvider` + 用户服务方式集成，是库级依赖，
  挂到哪个 App 都一样；唯一变化是授权按应用授予，迁移时需在 Shizuku 里
  给 Moonlight 重新点一次授权；
- native 二进制是 assets 部署（`/data/local/tmp/`），与包名无关。

### 2.2 仓库合并：可行，需要保历史导入

- `MoonlightWorkBuddy` 是 upstream（`moonlight-stream/moonlight-android`）
  的 fork，**必须保留与 upstream 的可合并性**；
- `AltTabBridge`、`KeySwap` 以 `git filter-repo` / subtree 方式保历史并入。

## 3. Monorepo 骨架

**已定：以 Moonlight 仓库为骨架**（保留 `upstream` remote 与合并基线），
另两仓保历史并入为顶层目录。理由：upstream 同步只需普通
`git merge upstream/master`，冲突面与今天完全一致（集中在我们改过的
文件）；若把 moonlight 挪进子目录，此后每次 upstream 同步都要 subtree 变换，
摩擦永久增加。

仓库名（已定）：**`xiaomi-pad-9-pro-max-moonlight`**——定位是专为小米平板
9 Pro Max 提供深度优化的 Moonlight 发行版（触控板/键盘桥接/三指拖动/
断网重连等）。

```
xiaomi-pad-9-pro-max-moonlight/  # 由 moonlight-android fork 改名而来
├── app/                         # Moonlight App（含桥接，§5）
├── gradle/ LuaScripts/ fastlane/ …   # moonlight 原有内容不动
├── bridge/                      # 原 AltTabBridge/native-bridge（C 源码）
├── protocol/                    # 原 AltTabBridge/protocol（bridge-schema.json）
├── keyswap/                     # 原 KeySwap（C# 工具 + 测试 + 安装脚本）
├── windows-host/                # 原 AltTabBridge/windows-host（历史实现，保留）
├── docs/                        # 两处 docs 合并（含 superpowers 规格/计划）
├── scripts/                     # 构建/运维脚本合并
└── .github/workflows/           # 统一 CI / Release（§7）
```

历史导入方式（P1 执行细节）：

1. `AltTabBridge`、`KeySwap` 各自 `git filter-repo --to-subdirectory-filter <dir>`
   后以 unrelated-histories merge 并入，或 `git subtree add --prefix`；
2. 原仓库在 GitHub 上转 Archive（只读），README 顶部指向新家；
3. 本地三份 clone 合并为一份，保留 `origin`（workbuddy）与
   `upstream`（moonlight-stream）。

## 4. 版本与 Release 方案

**推荐：套件 tag 统一 + 组件版本各自保留**（moonlight 必须保留 upstream
基线号，否则日后同步 upstream 无法对位）：

- Git tag：`v<X.Y.Z>`（套件版本，如 `v1.0.0`），一次 tag 触发一次全量发布；
- 组件版本文件不动：moonlight `versionName "12.2-workbuddy.N"`、
  `protocol/bridge-schema.json` 的 `productVersion`、`keyswap/VERSION`；
- Release 产物（一个 Release 全含）：
  - `WorkBuddy-Moonlight-<versionName>.apk`（含桥接，签名同现在的 release Environment）
  - `KeySwap-<version>.zip`
  - `SHA256SUMS.txt`
- Release 说明列出各组件版本与变更摘要。

备选（更简单但丢 upstream 对位信息）：全线统一版本号
`versionName = <套件版本>`。若你更在意「一个数字」可以选这个，P1 时定。

发布顺序约定沿用现有规则：改动合入 → CI 绿 → 打 tag；已有 tag/Release 不覆盖。

## 5. App 合并设计（桥接 → Moonlight）

### 5.1 代码落位

- 31 个 Java 文件整体平移为 `com.limelight.workbuddy.bridge`（或保留原包名
  `local.workbuddy.alttab` 以减小 diff——推荐前者，长期干净）；
- `app/build.gradle` 增加 `dev.rikka.shizuku:api/provider:13.1.5`；
- native 二进制构建接入：CI 先跑 `bridge` 的 NDK 交叉编译脚本产出
  `alttab_evdev_bridge`（arm64），放入 `app/src/main/assets/`，再 Gradle 构建；
  本地开发提供 `scripts/` 一键脚本；
- Manifest 合并项：`RECEIVE_BOOT_COMPLETED`、
  `moe.shizuku.manager.permission.API_V23`、`BootReceiver`、
  `ShizukuProvider`（authority 改为 `com.limelight.workbuddy.shizuku`）、
  桥接设置 Activity；
- UI 入口：Moonlight 已有 WorkBuddy 按钮（`cb81f70f`），将其指向桥接设置页
  （现 `ProbeActivity`），设置项（手势参数、暂停拦截、电脑地址）全部保留；
- minSdk 从 21 提到 **26**（桥接侧现状；本 fork 面向小米平板，
  Android 8+ 覆盖无忧）——决策点 D4。

### 5.2 行为保持

- `/data/local/tmp/alttab_evdev_bridge` 部署路径、`.new/.previous` 回滚、
  `--describe` 能力校验全部不变；
- 虚拟鼠标设备名 `WorkBuddy Virtual Mouse` 不变（Moonlight 归一化继续命中）；
- UDP 57420 / `WB_STATUS_V2` / KeySwap 互操作不变；Windows 端零改动。

### 5.3 迁移（已部署用户）

1. 安装合并版 Moonlight APK，卸载旧 `local.workbuddy.alttab`；
2. Shizuku 中对 Moonlight 重新授权（一次性弹窗）；
3. 设置页重新保存电脑端 Tailscale 地址（app 私有配置不跨包迁移）；
4. KeySwap、防火墙、native 二进制无需任何操作。

## 6. 统一 CI

- `ci.yml`：矩阵化三段——① native 桥接编译 + C 测试；② Moonlight APK
  （lint + 单测，Java 侧桥接单测随迁）；③ KeySwap `dotnet build` +
  PowerShell 测试脚本（Windows runner）；
- PR 任一段红则红；路径过滤（docs-only 变更跳过重活）可后补。

## 7. 统一 Release

- 触发：push `v*` tag（沿用两仓现有习惯）；
- 一个 workflow 三个 job：APK 签名构建（合并两仓的 release Environment
  与签名 secrets，名字统一）、KeySwap 打包、汇总 `SHA256SUMS.txt` 发布；
- 签名密钥沿用 GitHub `release` Environment 既有条目，合并 secrets 清单。

## 8. 实施顺序（与去 Shizuku 化的关系）

**先做仓库/单仓合并，后做「去 Shizuku 化」**：合并是文件级搬迁、风险低；
去 Shizuku 是行为级改造，应落在最终代码位置上做一次，避免返工。

| 阶段 | 内容 | 验收 | 预估 |
| --- | --- | --- | --- |
| P0 | 拍板 §9 决策点；备份三仓（本地 bundle + GitHub 归档确认） | 决策记录在案 | 0.5 天 |
| P1 | 历史导入、目录布局、remotes、旧仓归档 | 单仓可构建，git log 完整，upstream merge 演练一次 | 1–2 天 |
| P2 | App 合并（代码平移、manifest、依赖、UI 入口、assets/NDK 接线、minSdk） | 单 APK 安装后：Alt+Tab 桥接、方向键、三指拖动、状态页全绿 | 2–3 天 |
| P3 | 统一 ci.yml / release.yml，签名合并，试发布一个预发 tag | Release 页含 APK + KeySwap zip + SHA256SUMS | 1 天 |
| P4 | 真机回归（KeySwap 互换矩阵、暂停/恢复、手势热更新、断网重连）、README/迁移说明合并 | 验收清单通过 | 1 天 |
| 后续 | 在新 monorepo 落地去 Shizuku 化（见关联文档） | — | 独立排期 |

回归重点：Alt+Tab 连按、Command+E/Win+D、右 Alt、KeySwap 互换开/关两态、
三指拖动三参数、两指滚动惯性、Moonlight 断网重连、状态页四条规则徽章。

## 9. 决策点（待拍板）

| # | 决策 | 推荐 |
| --- | --- | --- |
| D1 | 骨架仓库 | Moonlight 仓库为骨架（保 upstream 同步）；GitHub 仓库可改名 `workbuddy` |
| D2 | 产物形态 | 合并后只发一个 Moonlight APK（含桥接）+ KeySwap；不再发独立桥接 APK |
| D3 | 版本方案 | 套件 tag 统一（vX.Y.Z）+ 组件版本各自保留 |
| D4 | minSdk | 提到 26 |
| D5 | 桥接代码包名 | 迁入 `com.limelight.workbuddy.bridge`（一次性改干净） |
| D6 | 旧仓库处置 | GitHub Archive + README 指引；本地删除或留只读副本 |

## 10. 风险

| 风险 | 缓解 |
| --- | --- |
| 历史导入操作不可逆 | P0 先做 `git bundle` 全量备份；导入在临时目录演练通过再落位 |
| upstream 合并回归（布局变化） | P1 做一次真实 `git merge upstream/master` 演练；冲突面应与今天相同 |
| Shizuku 重授权导致用户困惑 | 迁移说明置顶；设置页检测「未授权」时直接弹授权引导（现有代码已有） |
| 双 APK → 单 APK 迁移遗漏 | 迁移文档 + App 首次启动检测旧包并提示卸载 |
| 签名/secrets 合并出错 | P3 用预发 tag（如 `v0.0.0-rc1`）完整演练，不覆盖正式版本 |
