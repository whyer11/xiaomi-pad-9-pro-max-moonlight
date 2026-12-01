# 后台/锁屏自动恢复：真机实验记录（设计前置验证）

日期：2026-12-01
目的：为 `docs/superpowers/plans/2026-12-01-background-resume-plan.md` 的每条设计假设寻找客观事实依据。
方法：有线 adb 驱动真机 + WSL 直连 Sunshine 双端观测（Pad logcat / dumpsys / uiautomator / screencap × 宿主 sunshine.log / serverinfo 轮询）。
原始证据：`docs/verification/evidence/2026-12-01-background-resume/`（过滤后的 logcat、serverinfo 轮询日志）。

## 0. 环境

| 项目 | 值 |
| --- | --- |
| Pad | Xiaomi Pad 9 Pro Max（`M367FC`），Android 17 / SDK 37 |
| App | `com.limelight.workbuddy.debug` 12.2-workbuddy.3（nonRoot debug） |
| 宿主 | Stream-PC（Sunshine，appversion 7.1.431），LAN `192.168.0.115` |
| 客户端 uniqueId | `f7d7efd9681cd5b5`（已配对） |
| 观测 | Pad logcat（`com.limelight.LimeLog` / `moonlight-common-c` tag）、`dumpsys activity activities`、uiautomator；宿主 `sunshine.log` + `serverinfo` 每 5s 轮询 |

## 1. 实验与结论

### E1 应用身份映射（restore 目标的客观依据）

applist 实测（logcat 08:34:35，HTTP 200）：

```text
<App><AppTitle>Desktop</AppTitle><ID>881448767</ID></App>
<App><AppTitle>Steam Big Picture</AppTitle><ID>1093255277</ID></App>
```

**结论**：桌面/Steam 身份 = appId（Desktop=881448767，Steam Big Picture=1093255277）。
`PendingResumeStore` 只要完整往返 `EXTRA_APP_ID/EXTRA_APP_NAME`，restore 目标即确定。→ 计划 Task 1/4。

### E2 resume 协议路径：可用、快速、可重复

4 次恢复全部命中 resume 分支（完整证据在 logcat-limelight.txt）：

| 时间 | 动作 | 协议证据 | 首帧 |
| --- | --- | --- | --- |
| 08:30:25 | 桌面会话（今晨遗留）恢复 | `/resume?appid=881448767` → `<resume>1</resume>` + `sessionUrl0=rtspenc://192.168.0.115:48010` → "Resumed existing game session" | +300ms |
| 08:31:19 | 断开 37s 后恢复桌面 | 同上 | +300ms |
| 08:32:11 | 快速切走切回恢复桌面 | 同上 | +300ms |
| 08:34:24 | **恢复 Steam**（身份保持） | `/resume?appid=1093255277` → "Resumed existing game session" | +300ms |

**结论**：从 resume HTTP 发出到首个视频包 **0.5s 内**；从用户点按到画面 ≈ 2.5s（含 Game onCreate + 解码器选择 ~2s）。
自动恢复把「点按」替换为 `onStart` 直发，体感延迟 ≈ 协议层 0.5s + 启动开销。→ 计划 Task 3、验收 #3。

### E3 恢复目标身份保持（用户需求直接验证）

Steam 会话切后台（HOME）→ 重新进入 → 恢复 → `/resume?appid=1093255277`（**Steam，不是桌面**）。
**结论**：「串流 steam 恢复的就是 steam」语义由 appId 驱动天然成立；实现时把 appId 存准即可。→ 计划 Task 4 行为表、验收 #6。

### E4 现状生命周期（noHistory）：用户痛点完整复现

| 场景 | Pad 侧 | 宿主侧 | 返回落点 |
| --- | --- | --- | --- |
| HOME 08:30:41（串流中） | 08:30:42.5-42.6 停止序列（input→audio→video→control→cleanup，**1.5s**）；dumpsys：Game 记录 `t-1 f`（finishing、移出任务） | 08:30:42.2 `CLIENT DISCONNECTED` | AppView（手动重进） |
| 锁屏 SLEEP 08:32:39（串流中） | 08:32:40.0-40.2 停止序列（**1.2s**） | 08:32:39.8 `CLIENT DISCONNECTED` | AppView（手动重进） |

**结论**：锁屏与 HOME 同路径（surfaceDestroyed/onStop → stopConnection → finish）；
`t-1 f` 证明 noHistory 的 finishing 行为，**移除后 isFinishing() 判定方案成立**（对照实验：PcView 无 noHistory，HOME 后保留且 `isFinishing=false`）。→ 计划 Task 1/2。

### E5 宿主会话保留窗口 >> 返回间隔

serverinfo 轮询全程：客户端断开后 `currentgame` **持续保持**（例：今晨 08:18:42 最后断开，
08:28 仍 `currentgame=881448767 BUSY`，>13 分钟，直到被新会话替换）。
**结论**：resume 可行窗口以「分钟」计，覆盖锁屏/切后台的一切正常使用间隔。→ 计划 Task 4。

### E6 碰撞实验：强杀 + 立即恢复无碰撞（§9.2 风险排除）

```text
08:32:21  am force-stop（非优雅断开，模拟冻结/杀进程）
08:32:26.633  /resume?appid=881448767 → <resume>1</resume> → "Resumed existing game session"
08:32:26.987  first video packet after 200 ms
sunshine.log: 08:32:26.421 CLIENT DISCONNECTED（旧会话被新 resume 顶替后才记断开）
```

**结论**：Sunshine 对「自己设备的过期会话」接受 resume 并顶替旧连接，**不报 470、不需要退避等待旧会话清理**。
调查报告 §9.2 的碰撞担忧在本宿主配置下不成立；退避重试的必要性转移到 E9/E10 的「宿主无响应」场景。

### E7 进程冻结时间（方案 B 死刑确认 + Task 2 时间预算）

```text
08:31:40.028  SmartPower: background->idle(3003ms)
08:31:42.233  PolicyMaker: reason=freeze_able
08:31:42.242  ActionExecute: freezeUid SUCCESS: uid=10246 ... reason=tobg
```

**结论**：HyperOS 在退后台 **~2-3s** 内冻结进程。优雅断开实测 1.2-1.5s 完成——**必须在冻结前跑完**（余量薄，停止必须在 `onStop` 同步发起，不要排到 idle handler）；
任何「后台保活」（方案 B）在冻结下无意义。→ 计划 Task 2、维持方案 B 不做。

### E8 quitAndLaunch 语义（restore-only 必须封死的路径）

Steam 磁贴在 `currentGame=桌面` 时菜单为「**退出当前游戏并开始这个游戏**」→ 点击弹确认框
「您确定要退出当前游戏？所有未保存的数据将丢失」→ 确认后 `/cancel` + `/launch?appid=1093255277` → "Launched new game session"。
**结论**：上游 UI 对切换应用都要用户确认；自动恢复**绝不能**走 `quitAndLaunch`（毁别人会话）。
→ 计划 Task 4 行为表第三行、验收 #7。

### E9 restore 回退（会话没了 → launch 同一应用）+ 重试必要性

`currentgame=0` 后触发启动 → 走 `launchNotRunningApp`（样本：08:33:36 `/launch?appid=1093255277` →
"Launched new game session"，即「重启同一应用」语义）。但同场景两次撞上宿主无响应窗口：

```text
08:35:58.480  System.err: java.net.SocketTimeoutException: Read timed out（TLS 握手）
08:35:58.496  "Steam Big Picture failed: 0" → 弹「启动失败 Steam Big Picture (error 0)」
08:36:49.353  同样失败一次
```

**结论**：①「error 0」弹窗的实证成因 = OkHttp TLS 读超时（与 2026-09-15 调查的硬编码文案互相印证）；
②自动恢复的重试必须**更有耐心且静默**——宿主单次请求可拖 7s+，原计划 0.5/1/2s×3 不够。→ 计划 Task 3/5 重试参数修正。

### E10 宿主雷区（新发现，影响 Steam 场景可靠性）：undo 命令卡死 Sunshine HTTPS

```text
08:35:22.601  Successfully requested the app to exit. Waiting up to 5 seconds for it to close.
08:35:27.602  App did not fully exit within the timeout. Terminating the app's remaining processes.
08:35:27.603  Executing Undo Cmd: [steam://close/bigpicture]
08:35:28.628  steam://close/bigpicture running with PID 27976   ← steam.exe 拉起全新客户端且永不退出
08:38:22.815  Warning: Return code [-1]                        ← 杀掉 steam.exe 才返回
（期间及之后）HTTPS 47984：TLS 握手挂死 → 变为立即拒绝，HTTP 47989 全程正常，需重启 SunshineService
```

**结论**：Steam 应用配置的 undo 命令（`steam://close/bigpicture`）在「会话清理已杀掉 Steam 客户端」后
会拉起一个新的完整客户端并永不退出，阻塞 Sunshine 的命令等待，**废掉 HTTPS（47984）直到服务重启**。
该路径只在显式「退出串流」（cancel）时触发；单纯切后台断开不触发（E2/E3 证明 Steam 会话断开后照常 resume）。
→ 两件事：(a) 自动恢复设计不涉及 cancel，避开雷区（但 Task 4 的「不 quit 别人会话」仍是硬约束）；
(b) **宿主侧建议整改**：undo 改为立即返回的写法（或移除），否则用户手动「退出 Steam 串流」就会瘫掉 HTTPS。

## 2. 对计划的修订（相对 2026-12-01 初版）

| 计划位置 | 修订 | 依据 |
| --- | --- | --- |
| Task 3 失败退避 | 0.5/1/2s×3 → **立即首发 + 1/3/5/10/15s 重试（总窗 ~35s）**，全程静默 spinner，仅耗尽后 toast | E9/E10：宿主单请求 7s+、HTTPS 可卡死分钟级 |
| Task 2 停止时序 | 明确硬要求：`conn.stop()` 必须于 `onStop` 同步发起并在冻结前完成；实测 1.2-1.5s vs 冻结 2-3s | E7/E4 |
| Task 4 行为表 | 「他 app」行为维持中止；补充实证：上游对切换都要确认框，自动恢复走 quitAndLaunch 会毁会话 | E8 |
| Task 5 兜底 | 兜底启动同样套用 Task 3 的耐心重试（宿主无响应与进程死亡无关） | E9 |
| §9.2 碰撞风险 | **关闭**（Sunshine resume 顶替自己的过期会话）；重试理由改为「宿主暂时无响应」 | E6 |
| 新增宿主整改项 | Sunshine 的 Steam undo 命令改写/移除（见 E10），记入故障排查 | E10 |

## 3. 遗留事项

1. **SunshineService 需要重启**（实验副作用）：HTTPS 47984 目前 TLS 失效（TCP 监听仍在），
   HTTP 正常。请在管理员 PowerShell 执行 `Restart-Service SunshineService` 后即可恢复串流。
2. 宿主 undo 命令整改（E10）建议尽早做，否则手动退出 Steam 串流会复发。
3. 实现阶段的验收（验收 #1/#2 的「零导航延迟」体验）需改 manifest 后真机复测；
   本实验已证明其协议层（E2/E3）与生命周期前提（E4/E7）。
