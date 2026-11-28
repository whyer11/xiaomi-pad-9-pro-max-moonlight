# Moonlight 切网后启动失败：源码级调查报告与解决方案

日期：2026-09-15  
仓库：`MoonlightWorkBuddy`（基于 Moonlight Android）  
关联实测：`AltTabBridge/docs/investigations/2026-09-15-moonlight-network-switch-47984.md`

---

## 1. 问题定义

切网（家 Wi‑Fi → 手机热点）后，不杀 Moonlight 进程时启动串流失败，对话框为：

```text
启动失败 ... (error 0)
请检查您的防火墙和端口转发规则中的端口
  tcp 47984
  tcp 47989
```

强制停止应用再打开后可成功。  
Pad/PC 双端监控已证明：失败窗口内 **Sunshine 在听、防火墙放行、Tailscale 探测可恢复**。

---

## 2. 结论（先看这个）

| # | 结论 |
|---|------|
| 1 | UI 上的 `error 0` + 固定点名 47984/47989，**不是真实端口探测结果**，而是客户端在 HTTP 启动阶段抓到 `IOException` 时的**硬编码上报**。 |
| 2 | 真正失败点在 `NvConnection.startApp()`：`NvHTTP.getServerInfo` / `launchApp` 在 47989/47984 上的 HTTPS/HTTP 请求抛 `IOException`。 |
| 3 | `ComputerManagerService` 虽有默认网络回调，但只把 PC 状态标成 `UNKNOWN/OFFLINE`，**不清理 `activeAddress`，也不影响已经进入的 `Game` 会话**。 |
| 4 | `Game` 从 Intent 冻结了 `EXTRA_HOST`，进程内**没有**网络切换后的重建逻辑；杀进程后列表重新选址/轮询才会换新路径。 |
| 5 | 修复应放在：**网络变化时终止/重试启动** + **错误信息如实化** + **切网后强制重选 activeAddress**。 |

---

## 3. 用户可见错误从哪里来

### 3.1 对话框拼装

`Game.stageFailed`：

```2376:2403:app/src/main/java/com/limelight/Game.java
    public void stageFailed(final String stage, final int portFlags, final int errorCode) {
        final int portTestResult = MoonBridge.testClientConnectivity(..., portFlags);
        ...
        String dialogText = getResources().getString(R.string.conn_error_msg) + " " + stage +" (error "+errorCode+")";
        if (portFlags != 0) {
            dialogText += "\n\n" + getResources().getString(R.string.check_ports_msg) + "\n" +
                    MoonBridge.stringifyPortFlags(portFlags, "\n");
        }
```

即：`error 0` 来自 `errorCode`，端口列表来自 `portFlags`。

### 3.2 谁传了 `portFlags = 47984|47989, errorCode = 0`

`NvConnection.start` 的启动线程：

```393:408:app/src/main/java/com/limelight/nvstream/NvConnection.java
                try {
                    if (!startApp()) {
                        context.connListener.stageFailed(appName, 0, 0);
                        return;
                    }
                    context.connListener.stageComplete(appName);
                } catch (HostHttpResponseException e) {
                    ...
                    context.connListener.stageFailed(appName, 0, e.getErrorCode());
                    return;
                } catch (XmlPullParserException | IOException e) {
                    e.printStackTrace();
                    context.connListener.displayMessage(e.getMessage());
                    context.connListener.stageFailed(appName,
                        MoonBridge.ML_PORT_FLAG_TCP_47984 | MoonBridge.ML_PORT_FLAG_TCP_47989, 0);
                    return;
                }
```

**关键点：**

- 任何 `IOException`（超时、网络不可达、DNS 失败、TLS 失败、连接被拒…）都会被报成 **error 0 + 47984 + 47989**。
- 真正原因只在 `e.getMessage()` 的 transient toast / logcat 里，对话框不展示。
- 因此 **“请检查防火墙和端口转发”是误导性文案**，不能据此判断 PC 配置错误。

这与实测完全一致：PC 端端口在听、防火墙 OK，客户端仍显示同一条错误。

---

## 4. 失败发生在哪一段代码

### 4.1 `startApp()` 第一步就是 HTTP

```222:226:app/src/main/java/com/limelight/nvstream/NvConnection.java
    private boolean startApp() throws XmlPullParserException, IOException
    {
        NvHTTP h = new NvHTTP(context.serverAddress, context.httpsPort, uniqueId, ...);
        String serverInfo = h.getServerInfo(true);
```

`startApp()` 会：

1. 构造 `NvHTTP`（默认 HTTPS **47984**，HTTP **47989**）  
2. `getServerInfo()`  
3. 配对状态检查  
4. `launchApp` / `resume`  

任一步网络 IO 失败 → 上一节的 `IOException` 分支。

### 4.2 `NvHTTP` 使用 OkHttp，连接池基本不复用

```175:182:app/src/main/java/com/limelight/nvstream/http/NvHTTP.java
        httpClientLongConnectTimeout = new OkHttpClient.Builder()
                .connectionPool(new ConnectionPool(0, 1, TimeUnit.MILLISECONDS))
                ...
                .connectTimeout(LONG_CONNECTION_TIMEOUT, TimeUnit.MILLISECONDS)
                .proxy(Proxy.NO_PROXY)
                .fastFallback(false)
                .build();
```

- `ConnectionPool(0, 1ms)`：**不是**典型的“池里残留旧 Wi‑Fi 连接”问题。  
- 每次 `new NvHTTP(...)` 会新建 client（按调用点），更接近 **当前默认网络/路由/DNS 上新建连接失败**。

### 4.3 主机地址在进入 Game 时被冻结

启动 Game 的 Intent：

```57:60:app/src/main/java/com/limelight/utils/ServerHelper.java
        intent.putExtra(Game.EXTRA_HOST, computer.activeAddress.address);
        intent.putExtra(Game.EXTRA_PORT, computer.activeAddress.port);
        intent.putExtra(Game.EXTRA_HTTPS_PORT, computer.httpsPort);
```

`Game.onCreate` 读出后构造 `NvConnection`，**之后不再根据网络变化重新选 `localAddress` / `manualAddress` / `activeAddress`**。

### 4.4 网络回调只影响“主机列表”，不影响“进行中的 Game”

`ComputerManagerService`：

```743:772:app/src/main/java/com/limelight/computers/ComputerManagerService.java
            networkCallback = new ConnectivityManager.NetworkCallback() {
                public void onAvailable(Network network) {
                    // 只把 pollingTuples 里的 computer.state 置为 UNKNOWN
                }
                public void onLost(Network network) {
                    // 置为 OFFLINE
                }
            };
            connMgr.registerDefaultNetworkCallback(networkCallback);
```

缺口：

| 能力 | 现状 |
|------|------|
| 刷新主机 ONLINE/OFFLINE | 有（UNKNOWN/OFFLINE） |
| 清空 `activeAddress` | **无** |
| 通知 UI 重新选地址 | 仅 `notifyComputerUpdated` |
| 中断/重连进行中的 `Game` | **无** |
| 绑定 socket 到新 Network | **无** |

因此：列表层“可能”已知网络变了，**Game 层仍用旧地址/旧路径硬连**。

### 4.5 与“杀进程就好了”的对应关系

| 操作 | 进程内状态 |
|------|------------|
| 切网后不杀 Moonlight | 旧 `activeAddress`、旧连接语义、无网络回调驱动的重试 → `startApp` IOException → error0/47984/47989 |
| force-stop 后重开 | 新进程；ComputerManager 重新轮询；用户从列表再进 Game → `EXTRA_HOST` 为当前可达地址 → 成功 |

这解释了 Pad 日志：热点稳定后 `nc 47989/47984` 已 OK，但 App 仍失败。

---

## 5. 与双端监控证据的对应

| 证据 | 源码含义 |
|------|----------|
| 切网瞬间 Pad `tcp89=FAIL` | `startApp` 若在此刻发起 HTTP 必然 IOException |
| 热点稳定后 `ping_ts=OK, tcp89=OK` | 底层可达；失败不能用“端口没开”解释 |
| 不杀 App 仍失败 | 缺少 Game 层网络切换处理 |
| 杀 App 后 `CLIENT CONNECTED` | 新进程新 socket 成功 |
| PC 大量 `WSASendMsg 10022` | 会话/多网卡副作用；非本 error 文案的直接来源 |
| UI 恒为 error0 + 47984/47989 | `NvConnection` catch 块硬编码 |

---

## 6. 根因表述（可写进 issue）

> **根因：** Moonlight 在 `NvConnection.start` 阶段用 HTTP(S) 47989/47984 完成 `serverinfo`/`launch`；任一 `IOException` 都被硬编码成 `stageFailed(..., TCP_47984|TCP_47989, 0)`。网络从家 Wi‑Fi 切到热点后，`Game` 仍使用进入时冻结的主机地址与未绑定新 `Network` 的连接栈；`ComputerManagerService` 的网络回调不会重置 `activeAddress`，也不会驱动进行中的串流重连。底层 Tailscale 恢复后，客户端进程内状态仍不可用，直至 force-stop 重建进程。

---

## 7. 解决方案

### 7.1 方案对比

| 方案 | 内容 | 效果 | 风险/成本 |
|------|------|------|-----------|
| **A. Game 网络回调 + 中止/提示（推荐首做）** | `Game` 注册 `registerDefaultNetworkCallback`；`onAvailable`/`onLost` 且默认网络变化时：若尚未 `connectionStarted`，则 `conn.stop()` 并提示“网络已切换，请重新连接”；可选自动重试一次 | 立刻消除“假防火墙”误导；用户可一键重连 | 需区分“同一网络短暂抖动”与“真正换网” |
| **B. 切网后强制重选地址** | `onAvailable` 时 `activeAddress=null`、state=UNKNOWN，并触发 poll；App 列表再进 Game 时用新地址 | 修列表层陈旧地址 | 对已打开的 Game 无效 |
| **C. 自动重试 startApp** | IOException 后等待默认网络 validated，重建 `NvHTTP` 再试 1–2 次 | 体验最好 | 要防重入；与半开会话冲突时需先 `quit` |
| **D. 错误如实化** | 对话框显示 `e.getMessage()`；portFlags 仅在真正测端口失败时使用 | 排障不被误导 | 纯文案/诊断改动 |
| **E. bindProcessToNetwork / 指定 Network 的 SocketFactory** | 连接绑定到当前 validated Network | 减少跨网卡脏路径 | 改动深，和 VPN/Tailscale 交互要仔细测 |

**推荐组合：A + D 先做，再视手感加 C；B 作为列表层加固。**

### 7.2 方案 A + D：具体落地设计

#### 7.2.1 新增 `NetworkChangeWatcher`（或内嵌 Game）

```text
- Context.getSystemService(ConnectivityManager)
- registerDefaultNetworkCallback
- 记录 networkHandle / netId
- onAvailable(newNet): if lastNet != 0 && newNet != lastNet → fire onChanged()
- onLost: fire onLost()（可与 available 成对）
- Game 在 onDestroy 反注册
```

#### 7.2.2 `Game` 行为

| 会话阶段 | 切网时 |
|----------|--------|
| spinner 等待 `connectionStarted` 前 | `conn.stop()`；toast：**网络已切换，请重新连接**；关闭 spinner/失败对话框一次 |
| 已 `connectionStarted` 串流中 | 同样 `conn.stop()`（避免脏 UDP）；提示后返回 App 列表 |
| 可选“自动重连一次” | 短暂 delay 后用**当前** `ComputerManager` 的 `activeAddress` 重新 `doStart`（不要复用旧 Intent host） |

实现注意：

- 回调在 binder/非 UI 线程 → `runOnUiThread`。  
- 防抖：同一 network 上 1–2 秒内多次 available 只处理一次。  
- 与 `displayedFailureDialog` 状态机互斥，避免双弹窗。

#### 7.2.3 `NvConnection` 错误如实化

```java
} catch (XmlPullParserException | IOException e) {
    e.printStackTrace();
    String detail = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
    context.connListener.displayMessage(detail);
    // 不再无条件塞 47984|47989
    context.connListener.stageFailed(appName, 0, 0);
}
```

若要保留端口提示，可仅在 `ConnectException`/`SocketTimeoutException` 且目标为默认端口时附带，并在文案中写明“客户端未能完成 HTTPS 启动请求”，而不是“请配置防火墙”。

#### 7.2.4 `ComputerManagerService` 加固（方案 B）

`onAvailable` 中除 `state=UNKNOWN` 外：

```java
tuple.computer.activeAddress = null;
tuple.computer.state = ComputerDetails.State.UNKNOWN;
// 触发一轮 poll（已有 polling 机制）
```

### 7.3 方案 C：自动重试（第二阶段）

在 `startApp` 失败且异常为瞬时网络类时：

1. `ConnectivityManager.getActiveNetwork()` 为 null 或未 `NET_CAPABILITY_VALIDATED` → 等待最长 N 秒。  
2. 重新 `resolve` / 使用 ComputerManager 最新 `activeAddress`。  
3. 新建 `NvHTTP` 再 `getServerInfo` 一次。  
4. 仍失败再 `stageFailed`，并带上真实异常信息。

### 7.4 不建议的做法

- 在未换网的情况下盲目 `bindProcessToNetwork` 全局进程。  
- 只改文案却不处理切网（用户仍要手动杀进程）。  
- 把问题归因为 PC 防火墙/端口转发（与监控矛盾）。

---

## 8. 验收标准

1. **复现路径：** 家 Wi‑Fi 启动列表正常 → 切热点 → 不杀 App 立刻点串流。  
   - **修复前：** error0 + 47984/47989。  
   - **修复后：** 自动停止等待并提示网络已切换；或自动用 Tailscale 地址重连成功。  
2. 切回 Wi‑Fi 重复上述步骤，行为一致。  
3. 串流中切网：会话结束提示清晰，不出现长时间假“防火墙”文案。  
4. 对话框 `error` 与 logcat `IOException` 信息一致。  
5. 正常同网串流回归：无额外断连、无重复弹窗。

---

## 9. 建议实施顺序

1. **P0 — D** 错误如实化（小改动，立刻排障不误导）  
2. **P0 — A** Game 网络切换检测与中止/提示（解决杀进程才恢复）  
3. **P1 — B** ComputerManager 清空 activeAddress  
4. **P2 — C** 启动阶段自动重试一次  

---

## 10. 涉及文件

| 文件 | 角色 |
|------|------|
| `nvstream/NvConnection.java` | `startApp` / IOException → stageFailed 硬编码端口 |
| `nvstream/http/NvHTTP.java` | 47984/47989 OkHttp |
| `Game.java` | Intent 主机冻结、stageFailed 对话框、无网络回调 |
| `computers/ComputerManagerService.java` | 默认网络回调但不清理地址 |
| `utils/ServerHelper.java` | `createStartIntent` 写入 activeAddress |

---

## 11. 总结

这不是 Sunshine 没开端口，而是 **客户端在网络切换后用陈旧路径做 HTTP 启动，且把一切 IO 失败显示成 error0 + 47984/47989**。  
杀进程之所以有效，是因为强制丢弃了进程内连接/地址状态。  
在 WorkBuddy fork 中按 **A+D** 实现后，可在不依赖用户 force-stop 的情况下恢复可预期行为。
