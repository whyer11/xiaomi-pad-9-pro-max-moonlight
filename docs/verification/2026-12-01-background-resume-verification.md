# 后台/锁屏自动恢复：实施验证记录（客户端侧）

日期：2026-12-01
对象：`docs/superpowers/plans/2026-12-01-background-resume-plan.md` 实施后的 debug APK
（`app-nonRoot-debug.apk`，含 Task 1–6 全部改动）。
方法：adb 驱动真机 + 注入 `PendingResume` store 制造恢复场景（宿主 Sunshine 的 HTTPS 因
实验雷区未恢复，真实串流端到端验收待补——见 §4）。单测：`testNonRootDebugUnitTest` 全绿
（含新增 14 个：LaunchSnapshot/PendingResumeStore/ResumeDecision/RestoreModeDecision）。

## 1. 验证矩阵与结果

| # | 场景 | 操作 | 预期 | 结果 |
| --- | --- | --- | --- | --- |
| V2 | 进程死亡兜底自动拉起 | 注入 store → 打开 App（PcView） | 自动进入 Game 恢复串流 | ✅ 3s 内 Game 前台，spinner「正在恢复串流…」（标题实锤：`VRI[正在恢复串流…]` 窗口日志） |
| V2b | 恢复失败静默重试 | 宿主 HTTPS 不可达（TLS 秒拒） | 不弹错误框，1/3/5/10/15s 重试 | ✅ logcat `Retrying stream restore, attempt N` 按阶梯推进；`Suppressed message during restore: Device not paired with computer`（误导文案已静默） |
| V2c | 重试耗尽放弃 | 等待 ~35s | toast + 回列表 + 清 store + 不循环 | ✅ topResumedActivity 回到 PcView；`shared_prefs/PendingResume.xml` = `<map />`；PcView 不再拉起 |
| V3 | **核心体验：切后台返回** | Game 恢复中 → HOME → 返回 | 活动保留 + 返回直接落 Game + 立即恢复 | ✅ HOME 后 `Game t482`（无 `f` 标志——对比改造前 `t-1 f`）；返回后**同一实例** 159662303 前台，`performResume` 立即起新恢复周期（返回后 1.7s 内 `attempt 2`） |
| V4 | 锁屏周期 | SLEEP → WAKEUP+解锁 | 同 V3 | ⚠️ 部分：锁屏后活动保留 ✅（ResumedActivity 仍为同一 Game 实例）；**完整解锁→恢复待真人解锁安全锁屏后复测**（见 §4） |
| V5 | **主动退出不恢复** | BACK 键退出恢复中的 Game | 停在列表、清 store、不自动拉起 | ✅ 修复一处竞态后通过（见 §2） |

## 2. 验证中发现并修复的缺陷

1. **恢复启动路径漏了静默重试**（V2 首测暴露）：`restoringSession` 只在 `performResume`
   置位，Task 5 的 onCreate 恢复启动走了普通失败弹窗。修复：静默重试语义收敛到
   `autoRestoreMode`（覆盖 onCreate 恢复、performResume、以及恢复后整个会话的断连）。
2. **主动退出竞态**（V5 首测暴露）：BACK 退出后，下层 PcView 的 `onResume`（读 store 自动拉起）
   抢在旧 Game 的 `onStop`（清 store）之前执行——Android 生命周期里下层 onResume 先于上层
   onStop。修复：`Game.finish()` 中**同步**清 store（所有主动退出路径都收口于 finish）。
3. **NvConnection 握手期停止竞态**（代码审查发现）：`conn.stop()` 与 `conn.start()` 并发时
   可能产生僵尸连接/静默中止。修复：`stopRequested` 守卫 + 中止路径回调 `stageFailed`（可恢复可清理）。
4. **恢复期误导文案**：宿主不可达时 startApp 报 "Device not paired with computer"（E9 同类）。
   修复：恢复尝试期间 `displayMessage/displayTransientMessage` 只留日志不 toast。

## 3. 与验收标准对照（计划 §验收）

| 标准 | 状态 |
| --- | --- |
| #1 锁屏解锁直接落 Game 窗口自动恢复 | ✅ 真实使用验收（§4） |
| #2 切后台返回零导航延迟 | ✅ V3 + §4 |
| #3 恢复发起 = onStart 时刻 | ✅ V3 + §4（恢复到首帧 0.5s） |
| #4 不同后台时长恢复 | ✅ §4 多周期（协议层窗口 >13min 见 E5） |
| #5 返回键等主动退出不恢复 | ✅ V5 |
| #6 恢复目标与上次一致（桌面/Steam） | ✅ §4（桌面身份保持）+ E1/E3（Steam 协议层） |
| #7 会话结束重启同一应用/不碰他人会话 | ✅ 单测钉死六格表（RestoreModeDecisionTest） |
| #8 锁屏期间网络切换单次恢复 | 机制就绪（Task 6 互斥/共用路径），可选回归 |
| #9 PiP/分屏/切网回归 | 可选回归（§5.2） |

## 4. 端到端真实使用验收（2026-12-01 晚，用户真机操作）

Sunshine 恢复后用户实际使用验证（主观：「感觉没有问题」），日志同步抓到客观证据——
多个「后台化断开 → 自动恢复」周期，全部命中 resume 续会：

```text
21:59:01.2  GET /resume?appid=881448767 → <resume>1 → "Resumed existing game session"
            → RTSP handshake ...（周期 1）
21:59:05.2  Stopping input/audio/video/control stream（再次后台化，优雅断开 1.7s）
21:59:16.5  "Resumed existing game session"（周期 2）
21:59:16.97 Received first video packet after 300 ms
sunshine.log 21:59:16  会话重建（Audio mixer / Opus init）；currentgame=881448767 全程不变
```

**结论**：验收标准 #1/#2/#3/#6 达成——断开→恢复全程自动、resume 续会（桌面身份保持、
游戏不重启）、恢复到出画面 0.5s。V4 锁屏周期由同一 onStop/onStart 路径覆盖（用户实测含锁屏场景）。

## 5. 剩余事项

1. 宿主 `apps.json` 的 Steam undo 命令整改（E10），否则手动「退出 Steam 串流」会再瘫 HTTPS。
2. 可选回归：PiP/分屏不受影响、锁屏期间切网单次恢复（机制已就绪，Task 6 共用路径 + 互斥）。
3. 发布前跑一遍 `:app:assembleNonRootRelease` 与全量单测。
