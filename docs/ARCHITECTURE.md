# MuseBridge 技术架构与协议设计

## 1. 总体架构

MuseBridge 由两个相互解耦但无缝衔接的应用组成，通过**一次性内存二维码**（或可选的 `muse-pairing.json` 文件）完成首次配对凭证交接，彻底省去 Mac、外接 USB 蓝牙棒、WSL2、驱动替换以及 USB 调试 / ADB：

```mermaid
flowchart LR
    PhoneMuse["官方 Muse App\n(Android 实测 21.0.0.28.138 / iOS)"]
    WinApp["MuseBridge Windows 工作台\n(.NET 9 + WinRT BLE + WebView2)"]
    MuseCloud["Meta Muse 云端\napi.muse.ai / hatch.metaaivm.com"]
    AndroidApp["MuseBridge Android 客户端\n(Kotlin + Compose + Accessibility)"]

    PhoneMuse -- "1. 原生 BLE GATT\nCommunity Pairing v5 (6步)" --> WinApp
    WinApp -- "2. POST /fetch_vms 验真" --> MuseCloud
    WinApp -. "3. 屏幕二维码 (纯内存)\n或导出 JSON" .-> AndroidApp
    AndroidApp -- "4. WSS Noise 加密隧道\n+ link.register 上线" --> MuseCloud
    MuseCloud -- "5. phone.* 指令 & 语音" --> AndroidApp
```

### 为什么拆分“Windows 配对端”与“Android 运行端”？
- 官方 Muse App 无法在同一台 Android 手机上既当扫描端又当被扫的 BLE 外设；
- 首次 BLE 配对拿到的 `MusePairingRecord`（含 `node_id`、`access_token`、`refresh_token`、`api_url_v2`、`noise_host`、`preferred_vm_id`）绑定的是用户的 Muse 账号，而非配对时的电脑硬件；
- 配对完成后，Windows 端不再需要运行，也不再依赖蓝牙，由 Android 客户端直接走 IP 网络（`wss://hatch.metaaivm.com/v1/noise`）长连接上线。

---

## 2. Windows 伴侣工作台架构（`desktop/`）

### 2.1 技术选型
- **宿主与原生能力层**：`.NET 9`（`net9.0-windows10.0.22621.0`，WinForms + WebView2 轻量桌面壳），单进程运行，免装 Python/Node 运行时，直接调用 Windows 原生 WinRT BLE API。
- **界面层**：React 19 + TypeScript + Vite + Tailwind CSS，构建为静态资源嵌入应用目录（通过 WebView2 虚拟主机名 `https://app.musebridge.local/` 加载，不暴露本地开放端口）。
- **前后端通信**：WebView2 `PostWebMessageAsJson` 双向事件通道，所有命令与事件带显式类型与请求 ID，避免打开本机 HTTP 端口带来的跨站风险。

### 2.2 核心模块划分（`desktop/MuseBridge.Desktop/`）

| 模块 | 职责 |
| :--- | :--- |
| `Ble/MusePairingV5.cs` | 协议核心：P-256 ECDH、HKDF-SHA256、AES-256-GCM、`0xFE` BLE 分片编解码与重组、规范排序 JSON、服务器域名白名单校验（迁移自已实测 6/6 通关的 `ble-probe`） |
| `Ble/WindowsBlePairingService.cs` | WinRT `GattServiceProvider` 生命周期管理、串行 `rxGate` 防并发竞态、实时状态机事件推送、`/fetch_vms` 云端验真、加密 `auth_ok` 回包 |
| `System/EnvironmentInspector.cs` | 体检 Windows 版本、默认蓝牙适配器、`IsPeripheralRoleSupported`、无线电开关状态、当前主机名及是否已备份原主机名 |
| `System/HostNameManager.cs` | 在 `%LOCALAPPDATA%\MuseBridge\hostname-backup.json` 持久化原始主机名；通过按需提权（仅在用户点击改名/恢复按钮时触发 UAC `Rename-Computer`）在原名与 `MG-WIN` 之间安全切换，并提供重启提示 |
| `Bridge/WebViewBridge.cs` | 封装前端 RPC 请求（`env.inspect`、`pairing.start`、`pairing.stop`、`pairing.exportJson`、`pairing.clearSecret`、`host.renameToMgWin`、`host.restoreOriginal`）与后端推送事件（`pairing.state`、`pairing.log`、`pairing.completed`） |

### 2.3 BLE Community Pairing v5 六步状态机
1. **广播就绪**：`GattServiceProvider` 广播 Setup Service UUID `7fdd3d1c-38ea-46cf-8b46-314ecf5f240c`（RX `4d593029-...`、TX `d75dc4ca-...`），主机名需以 `MG-` 开头（如 `MG-WIN`）。
2. **`get_device_info`**：返回 `pairing_protocol = 5`、`node_id`、`mac` 与支持能力。
3. **`pairing_client_hello`**：完成 P-256 ECDH 密钥协商与 HKDF-SHA256 会话密钥派生，返回 `pairing_ready`。
4. **`pairing_client_finished`**：解密校验后返回加密的 `pairing_confirmed`（附带用户输入的 `sdk_token`）。
5. **`wifi_scan`**：返回虚拟扫描结果，引导手机界面出现 **`Use current connection`**。
6. **`provision_v2` → `/fetch_vms` 验真**：接收手机分片写入（实测新版 Android Muse App `21.0.0.28.138` 为 `512B + 512B + 504B` 共 3 片），解密得到凭证并实时向 `api_url_v2/fetch_vms` 验真，成功后回传加密 `auth_ok`。

---

## 3. 新版 Android 客户端架构（`android/`）

### 3.1 模块结构
遵循 `musedive-android` 的高内聚分层，将纯协议层与 Android 宿主层分离：

- **`:core`（纯 JVM Kotlin 库，零 Android 依赖）**
  - `muse/`：P-256 / Noise XX 握手与加密帧、`MuseApi`（`/fetch_vms`、Token 刷新、`link.register` 载荷）、`MusePairingRecord`、`MuseServerHosts` 白名单。
  - `pairing/`：`PairingFile` 校验、`PairingCheck` 云端验真、`PairingResponder`（保留双机 BLE 配对能力）。
  - `link/`：`GadgetSession`、心跳保活、指数退避重连、大消息分片与语音回合状态机。
  - `command/` 与 `plan/`：`phone.*` 操控指令分发、屏幕节点索引、滚动选取与动作编排。
- **`:app`（Android Jetpack Compose 应用，`minSdk 26` / `compileSdk 36`）**
  - `link/`：`MuseLinkService`（前台常驻服务）、`OkHttpLink`、`PairingStore`（基于 Android Keystore 加密存储凭证，绝不写入明文 SharedPreferences）。
  - `a11y/`：`PilotAccessibilityService`（屏幕读取、点击、滑动、输入、截图、启动应用、悬浮光标与 `PaymentStop` 支付/密码页自动暂停机制）。
  - `talk/`：语音采集、快捷开关磁贴、回复播报。
  - `pairing/`：**本地离线扫码（CameraX + ZXing）**、JSON 文件导入、本地 BLE 外设配对（支持 Scan Response `0xFFFF`）。
  - `ui/`：**100% 原创重写的 Bento 双主题界面**（浅色/深色自动与手动切换，简体中文优先 + 英文完整支持）。

### 3.2 为什么改用本地离线扫码（CameraX + ZXing）？
原版 `musedive-android` 依赖 `play-services-code-scanner`（GMS 在线下载 `barcode_ui` 模块），在国内手机或侧载环境下极易卡在模块下载超时。MuseBridge Android 端改用 **CameraX + ZXing 离线解码**，APK 内自带全部解码能力，无需联网、无需 Google Play 服务，打开即扫。

---

## 4. 配对二维码与文件数据格式

Windows 工作台与 Android 客户端采用与 `musedive-android` `PairingFile` **完全兼容的紧凑 JSON 载荷**：

```json
{
  "node_id": "gadget-xxxxxx",
  "access_token": "...",
  "refresh_token": "...",
  "username": "...",
  "api_url": "https://api.muse.ai",
  "api_url_v2": "https://api.muse.ai",
  "noise_host": "hatch.metaaivm.com",
  "preferred_vm_id": "..."
}
```

### 安全边界
1. **默认不落盘**：Windows 端配对成功后凭证仅存于内存用于渲染二维码，不自动写硬盘；仅当用户主动点击「导出 JSON 备份」时，才经系统保存框写入用户指定位置。关闭窗口或点击「清除凭证」立即销毁内存引用。
2. **不包含非必要敏感项**：展示二维码的载荷默认不强制附带 `sdk_token`，仅传递设备上线所需的最小字段集合（或按协议兼容要求处理），并严格校验 `api_url` / `api_url_v2` / `noise_host` 在官方白名单内（`api.muse.ai`、`hatch-api.meta.ai`、`hatch.metaaivm.com`）。
3. **Android 端防截屏与加密存储**：导入页面设置 `FLAG_SECURE`，导入成功经 `/fetch_vms` 验真后写入 Android Keystore 加密存储；如通过文件导入，引导用户一键删除源文件。
4. **日志脱敏**：两端界面日志与控制台输出严禁打印 `sdk_token`、`access_token`、`refresh_token` 原文。
