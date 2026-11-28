# Sunshine 显示设备配置建议（断流后物理屏恢复）

## 问题

串流时 `dd_configuration_option = ensure_only_display` 会**关掉物理屏**，只留虚拟屏。
断流后 revert 不稳定（机器上还有 GameViewer + VDD 两套虚拟显示），物理屏常以「拓展」姿态挂回来，
主内容还在虚拟屏上，物理显示器看起来就像“只有拓展画面”。

当前配置（有问题）：
```
output_name = {5eb52002-659f-5729-bdd8-9cdc4efd1bf5}
dd_configuration_option = ensure_only_display
dd_config_revert_on_disconnect = enabled
dd_config_revert_delay = 1000
```

## 推荐改动（Web UI: https://localhost:47990 → 配置 → 显示设备）

1. **设备配置** 改为 `ensure_primary`（串流时虚拟屏成为主屏，但不强制踢掉物理屏）  
   若游戏仍跑到物理屏，再改回 `ensure_only_display`，并配合下面第 3 条。
2. **断开时还原配置** 保持开启。
3. **还原延迟** 从 `1000` 改为 `2500`，给 VDD 驱动时间稳定。
4. 若不需要 GameViewer 虚拟显示，在设备管理器里禁用 **GameViewer Virtual Display Adapter**，只留 VDD。

## 断流后手动恢复（立刻能用）

1. `Win + P` → 选 **仅电脑屏幕** 或 **复制**  
2. 或：设置 → 系统 → 显示 → 把 **Mi Monitor** 设为主显示器，再断开另一台  
3. 或运行仓库脚本（管理员 PowerShell）：
   ```powershell
   .\scripts\restore-physical-display.ps1
   ```

## 原理

- 串流分辨率 3408x2272 来自虚拟屏 VDD（output_name 指向它）
- 物理屏是 Mi Monitor（约 3200x1800 / 日志里曾出现 1920x1080 缩放态）
- `ensure_only_display` 串流期间只保留虚拟屏；Windows 在双虚拟适配器下恢复拓扑容易失败
