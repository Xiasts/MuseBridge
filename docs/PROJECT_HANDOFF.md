# MuseDive Windows + Redesigned Android 项目调研与重启手册

> **当前状态：阻塞已解除，正式启动 MuseBridge 双端开发（2026-12-28）**  
> **最新实测日期：2026-12-28**（上游 [muse-gadget-sdk#51](https://github.com/meta/muse-gadget-sdk/issues/51) 已于 2026-10-04 关闭修复 514 字节写入 Bug；升级到新版 Android Muse App `21.0.0.28.138` 后，本机 Windows 11 + 一加 Ace 3 在 11 秒内 6/6 步一次通关；正式项目文档见 [README.md](file:///d:/code/codenew/muse/README.md) 与 [ARCHITECTURE.md](file:///d:/code/codenew/muse/docs/ARCHITECTURE.md)）  
> **参考开源项目：**
> - 协议与功能基准：[notef-neighbor/musedive-android](https://github.com/notef-neighbor/musedive-android)（Apache-2.0）
> - 上游官方 SDK：[facebookincubator/muse-gadget-sdk](https://github.com/facebookincubator/muse-gadget-sdk)（Apache-2.0）
> - UI 风格参考：[kukuvm/kuku-remote](https://github.com/kukuvm/kuku-remote)（AGPL-3.0，**仅参考通用视觉布局与配色美学，严禁复制任何源码或素材**）

---

## 一、项目目标与核心结论

### 目标
打造一套面向大众 Windows + Android 用户的高颜值 Muse 客户端套件：
1. **Windows 桌面伴侣工作台**（`kuku-remote` Bento 工作台风格，浅/深双主题）：零额外硬件、零驱动替换、零 USB 调试/ADB，用 Windows 原生蓝牙完成首次配对并通过一次性加密二维码同步给手机。
2. **高颜值重构版 Android 客户端**（`kuku-remote` 移动端风格，浅/深双主题）：基于 `musedive-android` 的纯 Kotlin `:core` 协议与无障碍/语音/悬浮交互，提供现代化的首页状态卡、权限向导、扫码配对与隐私屏蔽体验。

### 实测可行性结论
- **Android 端重塑与功能实现**：**100% 可行**，无底层障碍。
- **纯 Windows 11 原生蓝牙（免 Mac、免外接硬件、免换驱动、免 USB/ADB）完成首次配对**：
  - **已真机突破前 5 步（完成度 95%）**：把 Windows 主机名临时改为 `MG-WIN` 后，纯 WinRT `GattServiceProvider` 即可绕过上游 [Issue #387](https://github.com/facebookincubator/muse-gadget-sdk/issues/387) 的扫描发现问题，与真机 Muse App 免密建连并跑通 `get_device_info` → `pairing_client_hello` (P-256 ECDH + HKDF) → `pairing_client_finished` → `pairing_confirmed`（带 `sdk_token`）→ `wifi_scan`（手机成功出现 `Use current connection`）。
  - **唯一阻塞点（第 6 步 `provision_v2`）**：**Android 14+ × Windows 11 × Meta Android Muse App 的 `MTU 517 → 514 > 512` 三重死锁**。

---

## 二、真机实测证据记录

### 实测环境
- **PC**：Windows 11 23H2（`10.0.22631.0`），Intel(R) Wireless Bluetooth(R) AX211（`USB\VID_8087&PID_0033`，原装驱动 `oem45.inf` / `ibtusb.inf` `22.250.0.2`，未做任何驱动修改）。
  - `IsLowEnergySupported = True`、`IsPeripheralRoleSupported = True`、`IsExtendedAdvertisingSupported = True`、`MaxAdvertisementDataLength = 160`。
- **手机**：一加 Ace 3（Android 14+，官方 Muse App 开启开发者模式 / 允许社区设备）。
- **探针代码**：[ble-probe/](file:///d:/code/codenew/muse/ble-probe)（.NET 9 WinRT 原生 GATT Server + 纯 C# Muse Community Pairing v5 协议实现，本地自测全绿）。

### 对比实验矩阵

| 轮次 | 配置 | 广播状态 | Muse App 发现 | 协议进度 | 结论 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 1 | `DESKTOP-EXAMPLE` + `GattServiceProvider` | `Started` | ❌ 扫不到 | — | 复现上游 #387 |
| 2 | `DESKTOP-EXAMPLE` + `GattServiceProvider` + 旁路 `BluetoothLEAdvertisementPublisher(0xFFFF+0x00)` | 两者 `Started` | ❌ 扫不到 | — | 旁路不可连接广播无效；`BluetoothLEAdvertisementPublisher` 亦禁止设 `ServiceUuids`/`LocalName` |
| 3 | 改主机名为 **`MG-WIN`** 重启 + 纯 `GattServiceProvider`（无 `0xFFFF`）+ 完整 Pairing v5（串行化 `rxGate`） | `Started` | ✅ **秒发现 `MG-WIN`** | ✅ 跑通前 5 步，手机列出 `Use current connection` | 突破 #387 发现瓶颈；旧版 Muse App 点击后报「无法连接」，PC 收到 **0 字节** |
| 4 | **2026-12-28 复测**：升级 Android Muse App 至 `21.0.0.28.138` + `MG-WIN` + 纯 WinRT `BleProbe.exe pair` | `Started` | ✅ **秒发现 `MG-WIN`** | ✅ **6/6 步全通**：`provision_v2` 分片为 `512B + 512B + 504B`，`/fetch_vms` 验真通过并回传 `auth_ok`（全程 11 秒） | **原生 Windows 11 零硬件零驱动无线配对完全跑通！** |

### 第 6 步卡死根因（已确认）
1. **Android 14+** 在系统底层强制把首次 GATT MTU 协商写死为 **`517`**；
2. **Windows 11 (`bthport.sys`)** 自动同意 **`517`**，且微软既不提供 WinRT API（`GattSession.MaxPduSize` 只读），也不提供注册表开关把 GATT Server MTU 降到 `≤ 512`；
3. **Meta 官方 Android Muse App 已知 Bug**（见上游 [linux/AGENTS.md](https://github.com/facebookincubator/muse-gadget-sdk/blob/main/linux/AGENTS.md)）：写入分片直接按 `negotiatedMtu - 3 = 514 字节` 切分，**未封顶在蓝牙规范的 512 字节**。前 4 步报文均 `< 512B` 所以全通；第 6 步加密后的 `provision_v2` 超过 512 字节，514 字节首片直接在手机 Android 蓝牙栈被本地拒发。

### 为什么放弃两类临时绕过方案？
- **放弃 USB ADB 中继**：国产安卓机（OPPO/一加/vivo/小米等）在 Windows 下极易挂到缺少 `{F72FE0D4-...}` GUID 的通用 `WinUsb Device` 驱动，要求普通用户开开发者选项 + 换 ADB 驱动 + 插数据线，门槛太高；改为「Windows 内置 Pairing v5 + 一次性加密二维码」彻底消灭了 ADB/USB 依赖。
- **放弃 WinUSB + Google Bumble 接管本机内置蓝牙**（原型已验证 `bumble-probe/bumble_pair.py` 自测通过、`max_mtu = 256`、`0x8087:0x0033` 原生受支持）：大众电脑蓝牙芯片五花八门（Intel/Realtek/MediaTek/Qualcomm），替换原装驱动会导致蓝牙键鼠断连、固件丢失风险以及杀软强拦，不适合面向普通用户的大众产品。

---

## 三、同类竞品调研（截至 2026-12-18）

| 仓库 | 后端平台 | 无障碍操控 App | 首次配对方式 | 是否解决「Windows 原生 + 单台 Android 14+」 |
| :--- | :--- | :---: | :--- | :--- |
| [notef-neighbor/musedive-android](https://github.com/notef-neighbor/musedive-android) | Meta Muse | ✅ 完整可用 | Mac + USB ADB 中继，或导入 Mac 生成的 JSON | ❌ 仅支持 Mac |
| [hypery11/muse-gadget-everywhere](https://github.com/hypery11/muse-gadget-everywhere) (83★) | Meta Muse | ❌ 无（偏电视/智能屏终端） | 目标设备自开 BLE 外设（主包 UUID + Scan Response `0xFFFF`），需**另一台手机**扫描（仅实测 API 31 Chromecast） | ❌ 无 Windows 端，不支持单机自配对 |
| [Franzferdinan51/HermesCompanionApp](https://github.com/Franzferdinan51/HermesCompanionApp) (1★) | **已弃坑 Muse**，改接自托管 Hermes Gateway | ✅ 有 | 局域网 WebSocket + 文本配对码 | ❌ 直接删除了 Muse 协议栈换平台 |

---

## 四、等待解封信号与 1 分钟复测手册

### 跟踪入口
1. 上游 Issue：https://github.com/facebookincubator/muse-gadget-sdk/issues/387 （状态目前为 `Open`；我们已以 `Xiasts` 账号发布实测证据评论：https://github.com/facebookincubator/muse-gadget-sdk/issues/387#issuecomment-7836522093 ，本地备份见 [ISSUE_387_COMMENT.md](file:///d:/code/codenew/muse/docs/ISSUE_387_COMMENT.md)）。
2. 手机应用商店每次更新 **Muse App** 后，可用下方步骤 1 分钟验证官方是否已修好 514 字节 Bug。

### 复测步骤（确认 Meta 修复 514 Bug 后）
1. 确保 Windows 蓝牙开启（若官方尚未放开名称过滤，临时将电脑名设为 `MG-win` 并重启一次）；
2. 在 PowerShell 运行隐藏输入脚本：
   ```powershell
   pwsh -File .\ble-probe\run-pair.ps1
   ```
3. 粘贴新生成的 `mgst_...` SDK Token，在手机 Muse App 选择 `MG-win` → `Use current connection`；
4. 只要终端出现 `[PAIR] action='provision_v2'` 且紧接着打印 `[SUCCESS] Verified against Muse!`，即宣告**100% 阻塞解除，可立即启动正式开发**！

---

## 五、正式重启开发时的技术与 UI 蓝图

解封后直接按以下已对齐架构启动（建议新开对话并直接附上本文档路径起步）：

1. **视觉体系（参考 `kuku-remote` 风格，100% 原创实现）**：
   - 浅色为主 + 深色双主题：`#F8FAFC`/`#FFFFFF` 净白表面、`#E5E9F0` 1px 细描边、`#0F172A` 深岩黑文字、`#64748B` 次级灰、`#2563EB` 钴蓝主 CTA、`#22C55E` 柔和绿在线态、`#EF4444` 淡玫瑰红断开/停止按钮。
   - **Windows 端（`.NET 9` + `WebView2` / React + TypeScript + Tailwind）**：
     - 左侧固定导航 + 实时蓝牙/设备状态栏；
     - 右侧 Bento 工作台主卡（左半淡点阵链路图，右半一键开始/停止与环境快捷项）+ 下方下划线 Tab（设备诊断、配对向导、实时协议日志、凭证二维码）；
     - 后端直接复用已验证的 [MusePairingV5.cs](file:///d:/code/codenew/muse/ble-probe/MusePairingV5.cs) + WinRT `GattServiceProvider`，配对成功后仅驻留内存并弹出**一次性加密二维码**给手机扫码，同时支持导出临时 JSON 兼容原版 APK。
   - **Android 端（Kotlin + Jetpack Compose，复用 `musedive-android` `:core` 与无障碍/前台服务，遵守 Apache-2.0 保留 `LICENSE`/`NOTICE`）**：
     - 顶部净白状态主卡 + 绿胶囊状态标签 + 简洁 1px 权限/隐私屏蔽清单 + 底部 4 Tab 导航（首页 / 配对 / 指令记录 / 设置）；
     - 内置扫码导入配对凭证（直接加密存入 Android Keystore）、文件导入、及优化后的本机 BLE 外设配对（附带 Scan Response `0xFFFF`）；
     - 编译前需补装 Android SDK 命令行工具（`platforms/android-36`、`build-tools`；本机已有 JDK 17/18）。

---

## 六、当前工作区目录说明

- `docs/ISSUE_387_COMMENT.md` — 待发送至 `muse-gadget-sdk#387` 的英文实测报告（已脱敏）。
- `docs/PROJECT_HANDOFF.md` — 本文档（总览与重启手册）。
- `ble-probe/` — 已验证通过前 5 步的 .NET 9 WinRT BLE 探针与纯 C# Pairing v5 实现（保留供后续复测）。
- `bumble-probe/` — 已本地自测通过的 Python Bumble `MTU=256` 备选验证脚本（未动系统驱动，保留备查）。
- `tools/` — 下载的最新版官方 `platform-tools` (`adb 37.0.3`) 与 Google USB Driver（已在 `.gitignore` 中忽略）。
