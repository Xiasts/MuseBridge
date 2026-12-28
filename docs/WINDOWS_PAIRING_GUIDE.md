# Windows 11 原生 BLE 配对机制与排障指南

本文档汇总我们在真实硬件上验证通过的 Windows 11 无线配对机制、临时改名安全策略及常见问题排查方法。

---

## 1. 为什么这套方案能做到“零硬件、零驱动、零数据线”？

此前 Windows 用户无法原生完成 Muse 首次配对，受限于两个叠加障碍：
1. **广播名过滤**：Windows WinRT `GattServiceProvider` 强制使用系统主机名（通常为 `DESKTOP-XXXX`）作为 BLE `LocalName`，而官方 Muse App 在扫描时会过滤设备名称前缀（需以 `MG-` 或 `MuseGadget` 开头）。
2. **Android 14+ 514 字节写入超限（上游已修复）**：Android 14+ 强制初始协商 `MTU = 517`，Windows 11 默认同意 `517`；早期版本 Android Muse App 按 `517 - 3 = 514` 字节分片，超出蓝牙单次特征值 `512` 字节规范上限，导致第 6 步 `provision_v2` 被手机蓝牙栈本地拒发。Meta 已在 [muse-gadget-sdk#51](https://github.com/meta/muse-gadget-sdk/issues/51)（2026 年 10 月 4 日）确认并关闭修复。

**实测结果**：
- 在新版官方 Android Muse App（我们实测版本为 **`21.0.0.28.138`**）上，写入分片已封顶在 `512` 字节（实测 `provision_v2` 分为 `512B + 512B + 504B` 三片）；
- 只要把 Windows 主机名临时改为 **`MG-WIN`** 并重启，使用系统原装蓝牙驱动 + WinRT `GattServiceProvider` 即可在约 11 秒内走完全部 6 步配对并通过 `/fetch_vms` 验真。

---

## 2. 主机名安全切换与还原策略

为了让普通用户操作无心理负担，MuseBridge Windows 端严格遵循以下安全设计：

1. **改名前自动备份**：首次切换为 `MG-WIN` 前，先将当前计算机名记录到 `%LOCALAPPDATA%\MuseBridge\hostname-backup.json`（若已有备份则不覆盖，防止反复点击冲掉真正的原名）。
2. **显式确认与按需提权**：日常打开软件与执行蓝牙配对**不需要管理员权限**；仅当用户主动点击「改为 `MG-WIN`」或「恢复原电脑名」时，才弹出一次 Windows UAC 授权执行 `Rename-Computer`。
3. **配对完成后立刻可还原**：BLE 仅在首次配对时使用。手机扫码导入并上线后，点击「恢复原电脑名」并重启，电脑即可完全恢复如初，不影响 Muse 后续使用。
4. **未来自动免改名**：一旦 Meta 在上游 [muse-gadget-sdk#387](https://github.com/facebookincubator/muse-gadget-sdk/issues/387) 放开按 Setup Service UUID 发现设备，Windows 端只需去掉名称前缀警告，无需再改主机名。

---

## 3. 常见问题排查

| 现象 | 常见原因 | 解决办法 |
| :--- | :--- | :--- |
| 体检提示「不支持 BLE 外设模式」 | 极少数老旧蓝牙 4.0 网卡不支持 Peripheral Role | 更换支持 BLE 5.0+ 的常见内置/外接蓝牙网卡（Intel AX200/AX201/AX210/AX211、常见 Realtek/MediaTek 笔记本网卡均支持） |
| 手机 Muse App 扫不到电脑 | 1. 电脑名未改为 `MG-WIN` 或改完未重启<br>2. 手机 Muse App 未开启开发者模式 / 允许社区设备<br>3. 手机未给 Muse App 蓝牙/附近设备权限 | 按工作台左侧向导改名并重启；在 Muse App 设置中开启开发者模式并允许社区设备 |
| 走到 Wi-Fi 页点 `Use current connection` 报「无法连接」且电脑日志停在 `wifi_scan` | Android 14+ 手机上的 Muse App 停留在早期旧版（未包含 #51 修复） | 将手机上的 Muse App（`com.facebook.aura`）更新到较新版本（实测 `21.0.0.28.138` 可用；若 Google Play 提示不兼容，可通过 APKMirror 覆盖安装官方原签名包） |
| 启动广播提示 `Aborted` 或权限被拒 | 蓝牙开关未开，或上一进程刚退出尚未释放 GATT 槽位 | 打开 Windows 系统蓝牙开关，等待 1-2 秒后重试 |
| 扫码成功但在官方 Muse App 设备列表里看不到设备 | 客户端尚未连上云端 `Noise` 并发送 `link.register` | 在 MuseBridge Android 端主页点击「连接」，状态变为「已连接」后刷新 Muse App 设备列表即可看到 |
