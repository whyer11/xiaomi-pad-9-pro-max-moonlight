# Moonlight 锁屏/切后台断连与自动恢复调查报告

日期：2026-11-30
状态：源码级调查完成，尚未实施；含待实测项（§9）。
关联：
- `docs/investigations/2026-09-15-moonlight-network-switch-source-analysis.md`（切网自动重连，已实现，可复用）
- `docs/investigations/2026-09-15-moonlight-network-switch-47984.md`（双端监控实测）

## 1. 现象与目标

**现象**：串流过程中按 Home 切后台、或 Pad 锁屏/息屏后，Moonlight 会话立即断开；
返回 App（解锁后再进入 / 从多任务切回）后落在应用列表页，需要手动重新点进串流。

**目标**：锁屏再进入、切后台再进入时**自动断链并恢复**——
允许后台时干净断开（断链），但回到前台后自动重连回原来的串流会话（恢复），
体感接近「无缝续串」，游戏不重启、不回到列表手动点。

## 2. 结论摘要

| # | 结论 |
|---|------|
| 1 | 断连**不是 bug，是显式设计**：`Game` 的 `surfaceDestroyed` 与 `onStop` 都会调用 `stopConnection()`，`onStop` 末尾还直接 `finish()`，且 manifest 中 Game 声明了 `noHistory="true"`（离开即销毁）。上游 Moonlight 就是「离开即结束会话」。 |
| 2 | **协议层已支持会话恢复**：`NvConnection.startApp()` 在宿主 `getCurrentGame != 0` 且 appId 相同时走 `launchApp(..., "resume", ...)`，同一客户端（同 uniqueId）重连即**续接正在运行的游戏**，不重新 launch。 |
| 3 | `conn.stop()` 只停止串流（`LiStopConnection`），**不会 quit 宿主应用**（`quitApp` 是另一条 HTTP 调用）。所以后台断连后 PC 上游戏继续运行，为自动恢复提供了前提。 |
| 4 | 恢复动作可直接复用切网自动重连的成熟路径：`relaunchGameForReconnect()`（finish + 用原 Intent 重开 `Game`，全新 `NvConnection`）。 |
| 5 | 推荐方案：**A. 干净断连 + 记录「后台终止」+ 回前台自动 resume-only 重连**。不推荐后台保活（surface 必然销毁、进程会被冻结、宿主会因无流量判死，见 §7）。 |
| 6 | 主要工程难点不在重连本身，而在：**区分「用户主动退出」与「系统后台化」**（`noHistory` 让 `isFinishing()` 不可靠）、**resume-only 语义**（宿主会话已没时不能自动开新局）、与切网自动重连**互斥**。 |

## 3. 当前行为的代码链路

### 3.1 会话启动（一次性）

```
ServerHelper.createStartIntent()          // 冻结 host/port/app/uniqueId 进 Intent
  → Game.onCreate()                       // 解析 Intent，建 NvConnection（Game.java:198）
  → surfaceChanged() 首次回调              // Game.java:2820
      attemptedConnection = true           // 全生命周期只连一次（Game.java:139）
      decoderRenderer.setRenderTarget()
      conn.start(...)                      // → NvConnection.start() 新线程 → startApp() + MoonBridge.startConnection
```

### 3.2 断连（双保险，任一触发即结束会话）

| 触发点 | 位置 | 动作 |
|--------|------|------|
| `surfaceDestroyed` | `Game.java:2879-2891` | `decoderRenderer.prepareForStop()`；若 `connected` → `stopConnection()` |
| `onStop` | `Game.java:1105-1176` | `displayedFailureDialog = true`；`stopConnection()`；延迟 toast；**`finish()`**（:1173） |
| `connectionTerminated` | `Game.java:2606-2695` | 底层已断（错误/优雅终止）→ 弹错误对话框或 `finish()` |
| `stopConnection` | `Game.java:2542-2562` | 置 `connecting=connected=false`，后台线程 `conn.stop()`（网络 IO） |

### 3.3 Manifest 关键声明（`AndroidManifest.xml:151-175`）

```xml
<activity android:name=".Game"
    android:noHistory="true"            <!-- 离开（Home/锁屏）即被系统 finish -->
    android:launchMode="singleTask"
    android:excludeFromRecents="true"
    android:supportsPictureInPicture="true"
    ... />
```

`noHistory="true"` 意味着**即使删掉 `onStop` 里的 `finish()`，活动在切后台时也会被系统销毁**。
要保留活动实例必须改 manifest；不改 manifest 的话，恢复只能走「重开 Game」路线。

### 3.4 各场景当前行为矩阵

| 场景 | surface | 生命周期 | 当前结果 |
|------|---------|----------|----------|
| Home 键切后台 | 销毁 | `onUserLeaveHint` → `onStop` → finish | 断连；再进落在列表页，手动重连 |
| 锁屏 / 息屏 | 销毁 | `onPause`/`onStop`（无 `onUserLeaveHint`）→ finish | 断连；解锁后需手动重连 |
| 返回键 / 主动退出 | 销毁 | `finish()` → `onStop` | 断连（**有意退出**，不应自动恢复） |
| 分屏 / 自由窗口 | 保留 | 不走 `onStop` | **串流继续**（`onMultiWindowModeChanged` 只切渲染前台/后台） |
| PiP 小窗（`enablePip`） | 保留 | 只 `onPause` | **串流继续**（`updatePipAutoEnter`，Game.java:679） |
| 串流中网络切换 | — | `handleDefaultNetworkSwitch`（Game.java:1257） | **已自动恢复**：stop → 等网络 validated → `relaunchGameForReconnect()`（:1355） |

结论：分屏和 PiP 下会话本来就能活；「全后台 + 锁屏」才是断连场景。PiP 是上游给
「短暂切走」的官方答案，但锁屏不进 PiP，覆盖不了本需求。

## 4. 协议层已有的恢复能力：resume

`NvConnection.startApp()`（`NvConnection.java:222-345`）的核心分支：

```java
// If there's a game running, resume it          (NvConnection.java:310)
if (h.getCurrentGame(serverInfo) != 0) {
    if (h.getCurrentGame(serverInfo) == app.getAppId()) {
        h.launchApp(context, "resume", app.getAppId(), ...);   // → "Resumed existing game session"
    } else {
        return quitAndLaunch(h, context);                      // 别的游戏在跑：quit 后 launch 新局
    }
} else {
    return launchNotRunningApp(h, context);                    // 宿主没会话：launch 新局
}
```

要点：

1. **resume 路径不重启游戏**——RTSP 重握手后直接续串正在运行的游戏。这正是
   「锁屏/切后台恢复」想要的语义。
2. `conn.stop()` ≠ `quitApp()`：前者只是停止串流（`NvConnection.stop()` →
   `MoonBridge.stopConnection()`），宿主 `currentGame` 保持；后者是
   `NvHTTP.quitApp()`（`NvHTTP.java:804`），只在用户主动退游戏/换游戏时调用。
   因此后台断连后，PC 端游戏继续运行，重连即 resume。
3. 特殊错误码（`NvConnection.java:321-337`）：
   - `470`：会话不是本设备的（被别的客户端占着），不能 resume；
   - `525`：宿主应用被最小化，需在 PC 上手动恢复或退掉会话。
4. **自动恢复必须做 resume-only**：若宿主 `getCurrentGame == 0`（会话已清理/游戏已关），
   默认分支会 `launch` **开新局**。后台恢复场景下自动开新局多半违背用户意图
   （比如游戏已经退出，不该自动再拉起来），应当中止自动恢复、回落到列表页。

## 5. 现有可复用机制

| 机制 | 位置 | 复用点 |
|------|------|--------|
| 切网自动重连 | `Game.java:1201-1382` | `registerDefaultNetworkWatcher` → `handleDefaultNetworkSwitch` → `conn.stop()` + 等 `NET_CAPABILITY_VALIDATED` + `relaunchGameForReconnect()`。**「stop 旧会话 → 重开 Game」的骨架完全可复用**；注意它复用旧 Intent（冻结地址），本场景网络没变，可接受 |
| 重连状态提示 | `showNetworkReconnectStatus()` + `strings.xml` 的 `conn_network_changed` / `conn_network_reconnect_failed` | 恢复中的 UI（spinner/overlay）与文案模式 |
| 渲染前后台切换 | `decoderRenderer.notifyVideoBackground()/notifyVideoForeground()`（`onMultiWindowModeChanged`，Game.java:1038） | 为方案 B（保活宽限期）提供暂停渲染的基础 |
| PiP 自动进入 | `updatePipAutoEnter()`（Game.java:679） | 短暂切走的现有替代方案，可与自动恢复共存/互斥 |

## 6. 根因

> 串流会话的生命周期被绑定在 `Game` 活动的可见性上：surface 销毁与 `onStop`
> 双保险调用 `stopConnection()`，`onStop` 直接 `finish()`，且 manifest
> `noHistory="true"` 使活动在任何离开场景（Home/锁屏/多任务）都被销毁。
> 这是上游「离开即结束」的产品决策；Fork 想要「离开即暂停、回来即续串」，
> 缺的是**终止原因标记 + 回前台自动重连**这一层，协议（resume）与会话骨架都已具备。

## 7. 方案对比

| 方案 | 内容 | 效果 | 风险/成本 | 结论 |
|------|------|------|-----------|------|
| **A. 干净断连 + 回前台自动 resume** | 后台化时照旧 `stopConnection`，但记录「后台终止」；回前台自动重开 `Game`（resume-only） | 满足需求；锁屏/冻结下最稳健；游戏不重启 | 需区分主动退出/后台化；需 resume-only；重连有 1~3s 握手 | **推荐** |
| B. 短时保活宽限期 | 后台后保留连接 N 秒（暂停渲染/音频），快速切回则零重连；超时落回 A | 秒切秒回体验最好 | surface 销毁要改成「暂停而非断连」、解码器 surface 重绑、进程冻结后 UDP 停滞宿主判死、音频焦点、耗电；锁屏仍需 A 兜底 | 第二阶段可选 |
| C. 后台不断连 | 一直保持串流 | — | surface 必然销毁无处渲染；锁屏后进程被 cached-freeze，100ms 控制流心跳停止，宿主 ENet 超时（约 5~30s，见 §12.3）判死清会话；耗电/发热；后台音频外放 | **否决** |
| D. 仅提示手动重连 | 断连后 toast「点此重连」 | 改动最小 | 不满足「自动恢复」目标 | 过渡方案 |

## 8. 方案 A 详细设计（实施时的落点）

### 8.1 终止原因状态机

`noHistory` 导致离开时 `isFinishing()` 恒为 true，**不能用它区分主动退出**。改为显式打标：

```
intentionalExit = true 的路径：
  · 返回键/OSC 退出（finish 前）
  · connectionTerminated 优雅终止或错误对话框确认（Game.java:2606）
  · stageFailed 失败对话框（Game.java:2565）
  · 用户点了「退出游戏」（quitApp 流程）

backgrounded（未打 intentionalExit，且 attemptedConnection 为 true）的路径：
  · onUserLeaveHint（Home/多任务）
  · 锁屏/息屏（无 onUserLeaveHint，直接 onStop）
  · 系统回收前的 onStop
```

### 8.2 PendingResumeStore

- 轻量存储（`SharedPreferences` 即可）：完整启动参数（host/port/httpsPort/appId/
  appName/uniqueId/pcName/serverCert，即 `ServerHelper.createStartIntent` 写入的
  全部 extras）+ 终止时间戳。
- 写入点：`onStop`（或 `surfaceDestroyed` 统一断连处）判定 `backgrounded` 时写入；
  清除点：恢复成功、恢复失败放弃、用户主动退出、用户手动启动了别的串流。
- 进程被杀也不丢（SharedPreferences 持久化），锁屏冻结场景安全。

### 8.3 回前台自动恢复入口

两个候选（推荐 ①）：

1. **列表层触发**：`PcView`/`AppView` `onResume`（或 `Application` 级
   `ActivityLifecycleCallbacks`）检查 Store → 若有待恢复会话 → 立即
   `startActivity(ServerHelper.createStartIntent(...))`。
   缺点：解锁/切回后先闪一下列表页再进串流。
2. **不 finish Game**：去掉 `onStop` 的 `finish()` 并移除 `noHistory`，活动留在栈内，
   `onStart` 时原地重建 `NvConnection` 重连。体感最顺（直接落在串流画面），
   但改动上游生命周期假设（多任务缩略图、返回栈、recents），回归面大。

### 8.4 Game 侧 resume-only

Intent 增加 `EXTRA_RESUME_ONLY`：`startApp()` 中若 `getCurrentGame == 0`
（或 != 本 appId）则**不 launch**，回调失败并回列表页；只有 resume 成功才进串流。
避免「游戏已经退出却被自动拉起 / 自动开新局」。

### 8.5 重试与退避

解锁后立刻重连可能撞上宿主还在清理旧会话（见 §9.1），恢复流程应带退避重试：
建议 3 次（0s / 1s / 3s），仍失败则 toast 后回列表，不无限重试。

### 8.6 与切网自动重连互斥

后台期间网络切换（如锁屏时 Wi-Fi 掉线重连）会让两个机制同时想重开 Game。
收敛为一个「重连协调器」（或共享 flag + 单一 handler），切网路径与恢复路径
互斥进入，且恢复前先等网络 validated（复用 `waitForValidatedNetworkAndRelaunch` 的等待逻辑）。

### 8.7 设置项

`PreferenceConfiguration` 新增开关（如 `autoResumeAfterBackground`，默认开），
设置页放在串流设置常规区；文案建议「后台/锁屏后自动恢复串流」。

### 8.8 可选增强（不在本期）

- 解锁后弹全屏意图通知「点击恢复串流」（Android 后台启动 Activity 受 BAL 限制，
  不能保证解锁即自动拉起 App，通知是合规路径）。
- 方案 B 宽限期：切后台 10~30s 内保持连接（`notifyVideoBackground` 暂停渲染、
  静音），秒切回零重连；超时落回 A。作为二期体验优化。

## 9. 风险与需实测项

| # | 项目 | 说明 |
|---|------|------|
| 1 | **宿主会话保留窗口** | 断连后 Sunshine 多久内还能 resume？锁屏几分钟后重连是 resume 还是 `getCurrentGame == 0`？决定重试策略与 Store 有效期 |
| 2 | **快速重连撞旧会话** | 解锁后 1~2s 内重连，宿主可能还认为旧会话在（优雅 stop 因进程冻结没发出去），resume 可能失败一次——验证退避重试是否足够；观察是否出现 470 |
| 3 | **冻结进程内 `conn.stop()` 是否完成** | `stopConnection` 的网络 IO 在子线程，锁屏冻结可能中断；宿主靠超时清理。无碍方案 A，但影响 §9.2 的重试节奏 |
| 4 | **resume 耗时体感** | serverinfo + RTSP 重握手的端到端时间（目标 <3s）；期间 UI 用 spinner/overlay 兜住 |
| 5 | **错误 525** | 宿主窗口被最小化时 resume 报 525；自动恢复应把它当作「不可恢复」直接回列表 + 提示，不算失败重试 |
| 6 | **`noHistory`/`singleTask`/`excludeFromRecents` 与自动 startActivity 的交互** | `relaunchGameForReconnect` 已在切网场景验证过同类跳转（`CLEAR_TOP|NEW_TASK` + `ACTION_MAIN` 强制新建实例），恢复流程照抄；仍需回归多任务/横竖屏 |
| 7 | **PiP 共存** | `enablePip` 开启时 Home 键进 PiP 而非断连（`onUserLeaveHint`，Game.java:731），此时不应触发自动恢复；锁屏仍然走恢复。两条路径互斥条件要写清 |
| 8 | **恢复期间的 toast/dialog** | `onStop` 的延迟 toast、`displayedFailureDialog` 与恢复 spinner 的互斥（网络切换单测已覆盖类似状态机，可复用 reducer 思路） |

**2026-12-01 实测更新**（详见 `docs/verification/2026-12-01-background-resume-experiments.md`）：
#1 会话保留窗口实测 >13 分钟（E5）；#2 碰撞已排除——resume 顶替自己的过期会话，不报 470（E6）；
#3 停止 1.2~1.5s vs 冻结 2~3s，余量薄（E7/E4）；#4 resume→首帧实测 0.5s（E2）；
新增 #10 宿主雷区：退出 Steam 会话的 undo 命令会卡死 Sunshine HTTPS（E10）。

## 10. 验收标准

1. 串流中锁屏 → 解锁 → 回到 Moonlight：**自动**进入恢复流程，3s 内回到串流画面，
   游戏不重启、进度不丢；全程无需手动点列表。
2. 串流中 Home 切后台 → 多任务切回：同上。
3. 快速切走切回（<10s）：恢复成功，无错误弹窗。
4. 后台停留 5/10/30 分钟后回来：分别验证 resume / 回落列表 + 提示的行为符合 §9.1 实测结论。
5. 串流中按返回键退出 → 再进 App：**不**自动恢复，停在列表页（主动退出语义）。
6. 恢复瞬间网络恰好切换：只发生一次重连（互斥生效），最终连上，无双弹窗。
7. 宿主游戏已退出时回来：不自动 launch 新局，toast 提示后回列表（resume-only）。
8. PiP 开启时 Home 进小窗：串流不断，不触发恢复逻辑；锁屏后恢复逻辑正常。
9. 回归：切网自动重连、正常串流进出、错误对话框路径行为不劣化。

## 11. 涉及文件

| 文件 | 角色 |
|------|------|
| `app/src/main/java/com/limelight/Game.java` | 终止原因打标（`onStop`/`surfaceDestroyed`/`connectionTerminated`/退出路径）、写 `PendingResumeStore`、`EXTRA_RESUME_ONLY` 处理、与切网重连互斥 |
| `app/src/main/java/com/limelight/nvstream/NvConnection.java` | `startApp()` resume-only 约束（不自动 launch） |
| `app/src/main/java/com/limelight/utils/ServerHelper.java` | `createStartIntent` 复用（恢复入口直接调用） |
| `app/src/main/java/com/limelight/PcView.java` / `AppView.java` | 回前台检测 + 自动拉起 Game（方案 A①） |
| 新增 `PendingResumeStore`（建议放 `com.limelight.utils` 或 `workbuddy`） | 会话快照的持久化与清除 |
| `app/src/main/java/com/limelight/preferences/PreferenceConfiguration.java` + 设置页 | `autoResumeAfterBackground` 开关 |
| `AndroidManifest.xml` | 仅当选方案 A②（保 Game 活动）才动 `noHistory` |
| `app/src/test/` | 终止原因状态机、resume-only、互斥逻辑单测（参照 `DashboardStateReducer` 的纯函数测试风格） |

## 12. 连接层深挖（补充调查，2026-11-30）

对 native 层（`app/src/main/jni/moonlight-core/`，含 submodule
`moonlight-common-c` @ `874ac954`）与渲染层的核查，把 §9 的"需实测"尽量落成代码事实。

### 12.1 连接生命周期（moonlight-common-c）

`Connection.c:41-54` 的阶段机（`LiStartConnection` 逐级建立、`LiStopConnection` 逆序撤销）：

```
platform init → name resolution → audio init → RTSP handshake
→ control init → video init → input init
→ control / video / audio / input establishment
```

**库层没有任何 suspend/pause 概念**——只有完整的 start/stop。所谓"恢复"必然是一次
全新的 `LiStartConnection`（Java 侧就是新 `NvConnection`），这一点决定了方案 A 的形态。

### 12.2 断连语义：干净断开会立即告诉宿主

`LiStopConnection`（`Connection.c:69`）先置 `alreadyTerminated = true`（此后不会再回调
`connectionTerminated`），然后逆序拆流。其中 `stopControlStream`（`ControlStream.c:1643`）
在拆 ENet 控制通道时做**优雅断开并 linger 2 秒**：

```c
// Gracefully disconnect to ensure the remote host receives all of our final
// outbound traffic, including any key up events that might be sent.
gracefullyDisconnectEnetPeer(client, peer, CONTROL_STREAM_LINGER_TIMEOUT_SEC * 1000);  // 2000ms
```

要点：

- 停止串流**不发 RTSP TEARDOWN**（`RtspConnection.c` 无此报文），会话关闭的信号就是
  ENet 控制通道的优雅断开。
- 因此 `conn.stop()` 成功完成时，宿主**立即**知道客户端走了（`Game.java:2558` 把
  这步放在子线程，注释所说"几百毫秒网络 IO"即 2s linger 的来源）。
- 但**锁屏冻结可能让这 2s 停在半路**（进程 cached-freeze），宿主就只能靠超时判死（§12.3）。

### 12.3 存活信号与超时数字（决定"恢复窗口"和重试节奏）

| 信号/超时 | 数值 | 位置 | 含义 |
|-----------|------|------|------|
| 控制流心跳 | **100ms** 一次（服务端 ≥ 7.1.415） | `ControlStream.c:298` `PERIODIC_PING_INTERVAL_MS` | 客户端活着的主要凭证；冻结即停止发送 |
| ENet 对端超时 | limit 32 次重传，**下限 5s / 上限 30s** | `enet.h:229-232` | 客户端无优雅断开消失时，宿主判死旧会话的量级（Sunshine 自身逻辑叠加，仍需实测） |
| 控制流断开善后 | 收到 disconnect 后等重传 100ms，再等 **1s** | `ControlStream.c:1157-1181` | 客户端侧处理服务端"断开事件"的窗口，超时报 `connectionTerminated(-1)` |
| 启动期看门狗 | **10s** 无视频 UDP → `-100 NO_VIDEO_TRAFFIC`；10s 无完整帧 → `-101 NO_VIDEO_FRAME` | `VideoStream.c:4,150-173` | **仅启动阶段**（`receivedDataFromPeer`/`receivedFullFrame` 之前）；**串流中途视频静默不会自断**（无中期看门狗） |

**重要修正**（相对 §7 初稿）：`ML_ERROR_NO_VIDEO_TRAFFIC` 是**客户端启动期**看门狗，
不是宿主的中期强杀。串流中途客户端的存活判断只依赖 ENet 控制通道。
两个直接推论：

1. **方案 C 的否决理由更精确**：不是"10s 判死"，而是冻结后心跳停止 → 宿主约 5~30s
   清会话；且 surface 已销毁，客户端本地也无处渲染。
2. **方案 B（宽限期）可行性上调**：只要进程没被冻结（快速切走切回），100ms 心跳照发，
   协议层会话安然无恙，中期也不会触发任何看门狗——唯一的硬障碍是 surface。

### 12.4 resume 的实际成本（一次恢复要做完的事）

`NvHTTP.launchApp`（`NvHTTP.java:757`）的 `resume` 就是对同一 HTTPS `launch` 端点的
一次调用（verb=resume），带**全新的 rikey/rikeyid**（每次 `new NvConnection` 都重新生成，
`NvConnection.java:65`），响应校验 `<resume>` 非 0 后取 `sessionUrl0` 作为 RTSP 地址。
随后 `LiStartConnection` 走完 §12.1 全部阶段。

即一次恢复 = HTTP serverinfo + launch?resume + RTSP 握手 + 4 条流建立 + 首帧。
启动期 10s 看门狗（§12.3）给出了首帧的最坏预算；正常局域网/Tailscale 下应为 1~3s 量级
（§9.4 仍建议实测记录）。

特殊错误码沿用 §4.3：470（会话非本设备）、525（宿主窗口最小化）、599（quit 非本设备）。

### 12.5 渲染层 surface 的事实（影响方案 B 的改造点）

- `MediaCodecDecoderRenderer.setRenderTarget()`（:272）只存引用，surface 仅在
  `videoDecoder.configure(format, renderTarget.getSurface(), ...)`（:519）**绑定一次**；
  surface 销毁后渲染必然失效——这是上游"离开即断"的真正硬约束。
- `notifyVideoBackground()/notifyVideoForeground()`（:433-438）**只翻转一个
  `foreground` 标志，目前没有任何消费者**——分屏/PiP 下串流照常全速解码渲染。
- 若做方案 B：Android `MediaCodec.setSurface()`（API 23+）支持不解码器重建换
  surface，配合 `Game.surfaceChanged` 重绑即可；改造点集中在
  `surfaceDestroyed`（改为"宽限期内暂停"而非 `stopConnection`）与渲染恢复。

### 12.6 对 §8/§9 的落地修正

| 项 | 修正后结论 |
|----|-----------|
| §9.2 快速重连撞旧会话 | 有代码依据：干净断开 2s 内宿主可知；冻结断开则宿主 5~30s 后才清。解锁即重连**很可能**撞上未清理的旧会话，resume 失败一次属预期，退避重试（0/1/3s）覆盖 ENet 下限 5s 内的窗口 |
| §9.3 冻结进程内 `conn.stop()` | 优雅断开需 ≤2s 网络 IO；冻结中断则落入 §9.2 的超时路径，宿主自会清理，客户端无需补偿 |
| §9.4 resume 耗时预算 | 首帧最坏 10s（启动看门狗边界）；正常应 1~3s，超时即走 `-100/-101` 失败路径回列表 |
| §7 方案 B | 可行性上调（协议层无障碍，仅 surface 重绑），维持"二期可选"定位不变 |
| §8.4 resume-only | 维持：`startApp` 的 `launchNotRunningApp` 分支会自动开新局，必须由 `EXTRA_RESUME_ONLY` 拦截 |
