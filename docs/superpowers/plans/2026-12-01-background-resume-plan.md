# Moonlight 后台/锁屏断连自动恢复（方案 A）实施计划

> **For agentic workers:** REQUIRED SUBKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 串流中切后台或锁屏后，一旦回到前台（解锁后 Game 窗口就在前台）就**立即**自动恢复串流：零导航延迟、零人为等待，游戏不重启、进度不丢。只做方案 A，不做保活宽限期。

**Architecture:** 移除 Game 的 `noHistory`，活动留在任务栈，解锁/切回直接落在串流窗口；`onStart` 检测到「后台终止」后当场重建 `decoderRenderer` + `NvConnection` 走协议原生 `resume`（`launch?verb=resume`）续会话。会话意图以持久化的 `PendingResumeStore` 为单一事实源（覆盖进程死亡兜底）。恢复语义为 **restore-only（同一应用）**：恢复目标恒为上次串流的同一应用（上次是桌面 → 恢复桌面；上次是 Steam → 恢复 Steam）——宿主会话还在就 `resume` 续会，会话没了就重启**同一个**应用；绝不切换到别的应用、绝不 quit 他人/其他设备的会话。

**Tech Stack:** Android Java（`com.limelight` Game/nvstream 栈）、JUnit 4 纯逻辑测试、moonlight-common-c 既有连接语义（无 native 改动）。

**调查依据:** `docs/investigations/2026-11-30-moonlight-background-lock-auto-resume.md`（含 §12 连接层深挖）
**实验依据:** `docs/verification/2026-12-01-background-resume-experiments.md`（真机实测 E1–E10，本计划的重试参数/时序约束已按其修订）


> **实施状态（2026-12-01）**：Task 1–6 已实施完成，单测全绿（新增 14 个）。
> 客户端侧验证记录：`docs/verification/2026-12-01-background-resume-verification.md`。
> Task 7 已完成：真机端到端验收通过（验证文档 §4，含用户实际使用与日志实证）。

## Global Constraints

- **立即执行**：回到前台的 `onStart` 直接发起恢复，不等待网络探测、不加人为延迟；失败退避只发生在失败之后。
- **主动退出永不自动恢复**：返回键、`KEYCODE_Q`、错误对话框确认、`connectionTerminated` 优雅终止（`Game.java:2681`）等一切 `isFinishing()` 路径清掉恢复意图。
- **restore-only（同一应用）**：自动恢复的目标恒为上次串流的同一应用（appId 以 store 记录为准）。宿主 `getCurrentGame == 本 appId` → `resume` 续会；`getCurrentGame == 0` → 重启**同一**应用（`launchNotRunningApp`，`NvConnection.java:369`）；`getCurrentGame == 其他 appId` → **中止并提示**，绝不 `quitAndLaunch`（`NvConnection.java:347`）动别人的会话。用户从应用列表手动点选不受此限。
- **互斥**：恢复流程与切网自动重连（`Game.java:1257`）不得同时进行、不得双弹窗。
- **不误触发**：PiP/分屏不断连，不产生恢复意图；`onStop` 时会话未建立（连 spinner 都没过）不产生恢复意图。
- 不改协议 schema、`bridge/`、`keyswap/`、native 层；`MoonBridge` 信号量（`connectionAllowed`）语义不动。
- 每个纯逻辑提取为可测类（参照 `DashboardStateReducer` 风格），TDD，任务级独立提交。

---

### Task 1: 终止原因判定 + `PendingResumeStore`

**Files:**
- Create: `app/src/main/java/com/limelight/utils/PendingResumeStore.java`
- Create: `app/src/test/java/com/limelight/utils/PendingResumeStoreTest.java`
- Create: `app/src/main/java/com/limelight/workbuddy/bridge/domain/ResumeDecision.java`（或 `com.limelight.utils`）纯函数决策
- Create: `app/src/test/java/.../ResumeDecisionTest.java`
- Modify: `app/src/main/AndroidManifest.xml`（删 `android:noHistory="true"`）

**Interfaces:**
- `ResumeDecision.shouldPersistResume(boolean isFinishing, boolean attemptedConnection, boolean connectedOrConnecting)` —— 仅「非主动退出 且 会话已尝试建立」为 true。
- `PendingResumeStore.save(Context, Intent launchIntent)` / `peek(Context): Intent?` / `clear(Context)`；存 `createStartIntent` 写入的全部 extras（host/port/httpsPort/**appId/appName**/uniqueId/pcUuid/pcName/serverCert）+ 时间戳。**appId/appName 是恢复目标的身份依据**（桌面 vs Steam vs 游戏），必须完整往返。

- [x] **Step 1:** 写 `ResumeDecision` 失败测试：`isFinishing=true` 任意组合均 false；`attemptedConnection=false` 均 false；「非 finishing + attempted」为 true。
- [x] **Step 2:** 实现 `ResumeDecision` 至绿。
- [x] **Step 3:** 写 `PendingResumeStore` 失败测试：save → peek 还原等值 Intent（**断言 appId/appName 往返一致**：存桌面还原桌面、存 Steam 还原 Steam）；clear 后 peek 为 null；覆盖写。
- [x] **Step 4:** 实现 `PendingResumeStore`（SharedPreferences）至绿。
- [x] **Step 5:** 移除 manifest 中 Game 的 `noHistory`（保留 `singleTask`/`excludeFromRecents`/PiP 声明）。

### Task 2: `Game` 断连/恢复状态机改造

**Files:**
- Modify: `app/src/main/java/com/limelight/Game.java`
- Modify: `app/src/main/res/values/strings.xml`、`values-zh-rCN/strings.xml`

**Interfaces:**
- `onStop()`：`isFinishing()` 走既有终止清理（延迟 toast、tombstone 清理、`finish()` 保持）；否则（后台化）`stopConnection()` + `PendingResumeStore.save(getIntent())`。删除现状无条件 `finish()`（`Game.java:1173`）。**硬时序（E7/E4 实测）**：`conn.stop()` 必须在 `onStop` 内同步发起并在进程冻结前完成——实测优雅断开 1.2~1.5s，HyperOS 退后台 ~2-3s 即 `freezeUid`，不要把停止排进 idle handler。
- `onStart()`：store 非空（或内存 `resumePending`）→ 立即进入恢复流程（Task 3），把 spinner 文案换为 `conn_resuming`（「正在恢复串流…」）。
- 新增 `startConnectionAttempt()`：从 `surfaceChanged`（`Game.java:2820`）抽出的共享启动入口，供首连与恢复共用；`surfaceCreated` 已就绪时由 `onStart` 直接调用，否则等 `surfaceChanged` 自然触发。

- [x] **Step 1:** 抽出 `startConnectionAttempt()`，`surfaceChanged` 改调它（行为等价回归：正常串流照旧）。
- [x] **Step 2:** 改造 `onStop` 双分支；`connectionTerminated`/`stageFailed` 中确保会清 store（主动终止不残留）。
- [x] **Step 3:** 添加 `conn_resuming` 文案（zh/en）；恢复期 spinner 显示之。
- [x] **Step 4:** 手动回归矩阵：Home 切走切回、锁屏解锁、返回键退出、Q 键退出、串流中来电/分屏（不应产生恢复意图）。

### Task 3: Game 内恢复执行（零延迟核心）

**Files:**
- Modify: `app/src/main/java/com/limelight/Game.java`

**Interfaces:**
- `performResume()`：重建 `decoderRenderer = new MediaCodecDecoderRenderer(...)`（既有构造参数均为字段，`Game.java:394`）→ 重建 `conn = new NvConnection(...)`（沿用 Intent 冻结参数）→ `startConnectionAttempt()`。全程同步调用，**不做任何网络等待**。
- `connectionStarted()` 成功 → `PendingResumeStore.clear()`。
- 失败退避（**按 E9/E10 实测修订**）：恢复首发立即执行；失败后 **1s / 3s / 5s / 10s / 15s 重试（总窗 ~35s）**，全程静默 spinner（「正在恢复串流…」），**不弹错误框**；重试耗尽才 toast「无法恢复串流」+ 清 store + `finish()` 回列表。依据：宿主单次请求可拖 7s+（TLS 读超时实测），极端时 HTTPS 卡死分钟级——短促重试会误判「恢复失败」。退避计时器在 `onDestroy` 取消。

- [x] **Step 1:** 实现 `performResume()` 与成功清 store。
- [x] **Step 2:** 实现恢复模式的失败退避（防重入：重试期间忽略重复 `stageFailed`）。
- [x] **Step 3:** 回归：切走 5s/30s/10min 后回来；快速切走立刻切回（旧 `conn.stop()` 尚在收尾时新 start 等信号量——上限 2s linger，通常 <100ms，见 §12.2；如仍有感，后台停止前先 `MoonBridge.interruptConnection()` 提速）。E6 已实测强杀后 5s 恢复无碰撞（resume 顶替旧会话），回归时确认一次即可。

### Task 4: restore-only 语义（恢复恒为同一应用）

**Files:**
- Modify: `app/src/main/java/com/limelight/Game.java`
- Modify: `app/src/main/java/com/limelight/nvstream/NvConnection.java`、`nvstream/ConnectionContext.java`
- Create: `app/src/test/java/com/limelight/nvstream/RestoreModeDecisionTest.java`（纯逻辑部分）

**Interfaces:**
- Intent extra `Game.EXTRA_AUTO_RESTORE` + `ConnectionContext.autoRestore`；`startApp()` 在 autoRestore 下的行为表：

| `getCurrentGame` | 普通启动（列表手动点） | 自动恢复（autoRestore） |
|---|---|---|
| == 本 appId | `resume` 续会 | `resume` 续会（桌面→桌面，Steam→Steam） |
| == 0（无会话） | `launchNotRunningApp` | `launchNotRunningApp` **重启同一应用**（appId 来自 store） |
| == 其他 appId | `quitAndLaunch` | **中止**，提示「电脑上正在运行其他串流」，不动别人的会话 |

- 恢复目标的身份完全由 store 里的 appId/appName 决定，恢复流程不写死任何应用。

- [x] **Step 1:** 决策逻辑测试：{手动, 自动恢复} × {currentGame=0, currentGame=他app, currentGame=本app} 六格行为表（重点：自动恢复×他app 不得 quit；自动恢复×0 必须重启同一 appId 而非其他）。
- [x] **Step 2:** 实现 `ConnectionContext.autoRestore` 与 `startApp()` 分支至绿。
- [x] **Step 3:** 恢复路径接线 + 「电脑上正在运行其他串流」文案（zh/en）。

### Task 5: 进程死亡兜底（列表层直启）

**Files:**
- Modify: `app/src/main/java/com/limelight/PcView.java`、`AppView.java`
- Modify: `app/src/main/java/com/limelight/Game.java`（`onCreate` 检查 store）

**Interfaces:**
- `PcView/AppView.onResume()`：store 非空 → `startActivity(createStartIntent(...)+EXTRA_AUTO_RESTORE)` 立即拉起 Game（用户落在列表页的场景只在进程死亡后出现，闪一下列表不可避免，但仍全自动）。
- `Game.onCreate()`：store 非空且 Intent 非 auto-restore 时补置 auto-restore（系统重建任务时直接落在 Game 的场景）。
- 恢复成功/失败/用户手动开新串流均清 store，防串台。
- 兜底启动同样套用 Task 3 的耐心重试（宿主暂时无响应与进程死亡无关，E9 实测同一失败模式）。

- [x] **Step 1:** 列表层接线 + 手动杀进程验证两条兜底路径。
- [x] **Step 2:** 验证 store 残留清理：手动开新串流、配对新电脑、退出 App 后无误自动拉起。

### Task 6: 与切网自动重连统一

**Files:**
- Modify: `app/src/main/java/com/limelight/Game.java`

**Interfaces:**
- `handleDefaultNetworkSwitch()` 改为：`conn.stop()` + 等网络 validated（保留）后走 Task 3 的 `performResume()`（替代 `relaunchGameForReconnect()` 的 finish+startActivity 舞步），与后台恢复共用一条路径与一个重入锁。
- 前台切网照旧「立即恢复」体验；后台期间切网则在 `onStart` 一次性处理（网络等待只属于「网络真的变了」，不给普通恢复加延迟）。

- [x] **Step 1:** 重构接线，切网场景回归（参照 `docs/verification/2026-09-13-v2-refactor.md` 的验证习惯）。
- [x] **Step 2:** 双条件叠加场景：锁屏期间 Wi-Fi 切换 → 解锁 → 只发生一次恢复尝试（先等 validated 再恢复，无双弹窗）。

### Task 7: 验证与文档

- [x] 跑 `./gradlew :app:testNonRootDebugUnitTest :app:assembleNonRootDebug` 全绿。
- [x] 真机按验收标准过一遍并记录 `docs/verification/2026-12-01-background-resume.md`。
- [x] README「功能特性」补一行「后台/锁屏自动恢复串流」；调查报告 §8 标注已实施差异。

## 验收标准

1. 串流中锁屏 → 解锁：**屏幕亮起即见 Game 窗口内「正在恢复串流…」**，无列表页、无人为延迟；恢复即续会话（游戏不重启）。
2. Home 切走 → 多任务/图标切回：同上，零导航延迟。
3. 恢复发起时刻 = `onStart` 时刻（代码级：`onStart` 内同步走到 `conn.start` 入口，仅网络 IO 本身耗时）。
4. 快速切走切回（<5s）恢复成功；后台 5s/30s/10min 行为符合 Task 3 实测记录。
5. 返回键/Q 键/错误对话框退出后再进 App：停在列表，不自动恢复。
6. **恢复目标与上次一致**：串流桌面 → 恢复回桌面；串流 Steam → 恢复回 Steam（含宿主会话已结束时的重启，也是重启同一应用，不落错目标）。
7. 宿主会话已结束（游戏已退出/长时间断开）时回来：自动**重启同一应用**；若宿主上正跑着其他应用的串流（含他人设备）：不自动 quit，提示「电脑上正在运行其他串流」后回列表。
8. 锁屏期间网络切换：解锁后单次恢复尝试成功，无双弹窗。
9. PiP/分屏使用不受影响；正常串流、切网自动重连回归无劣化。
