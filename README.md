# MuseBridge

**简体中文** | [English](README_EN.md)

面向 Windows 11 和 Android 用户的 Meta Muse 无线配对工具与安卓客户端。免 Mac、免外接蓝牙棒、免 WSL2、免换系统驱动、免数据线，在 Windows 上配对完直接扫码把手机连上 Muse。

---

## 下载安装

前往 [GitHub Releases](https://github.com/Xiasts/MuseBridge/releases) 下载：

- **Windows**：`MuseBridge-Windows-v0.1.0-win-x64.zip`，解压后双击 `MuseBridge.Desktop.exe` 运行。
- **Android**：`MuseBridge-Android-v0.1.0-release.apk`，支持 Android 8.0 及以上。

---

## 使用说明

### 配对前准备
1. 将手机上的官方 **Muse from Meta** 更新至较新版本（实测 `21.0.0.28.138` 可用），并在其设置中开启开发者模式和允许社区设备。
2. 登录 [gadgets.muse.ai/settings/sdk-tokens](https://gadgets.muse.ai/settings/sdk-tokens) 生成一条 `mgst_` 开头的 SDK Token。
3. 打开电脑和手机的蓝牙。

### 第一步：Windows 临时改名
1. 打开 `MuseBridge.Desktop.exe`，确认顶部状态栏显示蓝牙已开启且支持 BLE 外设广播。
2. 如果当前电脑名不是 `MG-` 开头，点击左侧 **一键改为 MG-WIN**，同意管理员权限后重启一次电脑。原电脑名会自动备份。

### 第二步：蓝牙配对生成二维码
1. 重启后打开 `MuseBridge.Desktop.exe`，粘贴 `mgst_` Token，点击 **开始无线蓝牙配对**。
2. 打开手机官方 **Muse App → Devices → 添加设备**，选中 **`MG-WIN`**。
3. 出现 Wi-Fi 页面时点击 **`Use current connection`**。
4. 约 10 秒后电脑端完成云端校验并显示二维码，需要时可点击 **放大二维码** 或 **导出 JSON 备份**。

### 第三步：手机扫码上线
1. 打开手机上的 **MuseBridge**，点击 **扫一扫配对二维码** 对准电脑屏幕，对焦慢时轻点画面即可。
2. 验真通过后会自动连上 Muse 云端。主页显示 **已连接 Muse** 后，回官方 Muse App 刷新设备列表即可看到手机在线。

### 第四步：开启权限与日常使用
1. 进入底部 **权限** 页，按提示开启：
   - **无障碍屏幕操控**：让 Muse 查看屏幕并执行点击、滑动、输入、截屏。
   - **后台保活**：忽略电池优化，避免锁屏断连。
   - **通知与麦克风**：用于通知栏快捷控制和语音对话。
   - **敏感页面保护**：默认开启，打开支付宝、微信支付、云闪付、银行 App 或 PayPay 时自动暂停远程操控，退出后回主页一键恢复。
2. **悬浮麦克风按钮**：开启无障碍后出现在屏幕边缘，拖动可贴边，长按半秒隐藏，也可以在主页或设置里随时开关。四个颜色分别对应：
   - **蓝色**：空闲待机，点击开始说话
   - **红色**：正在录音，说完等自动停或再点一次立即发送
   - **琥珀黄**：已发送，等待 Muse 回复
   - **绿色**：正在语音播报回复，点击可打断并开启下一轮
3. **恢复原电脑名**：手机上线后，回 Windows 端左侧点击恢复原电脑名并重启。以后日常使用只走手机网络，不再需要电脑和蓝牙。

### 常见问题
- **官方 Muse App 扫不到电脑**：确认已重启且电脑名已变为 `MG-WIN`、电脑蓝牙开启、官方 Muse App 已开启允许社区设备。
- **二维码扫不出来**：在电脑端点 **放大二维码**，手机轻点扫码画面对焦；或者在电脑端导出 JSON 文件传到手机，通过 **导入配对文件** 加载。
- **绿色播报没有声音**：检查手机媒体音量，并在系统 **设置 → 无障碍 → 文字转语音输出** 中确认已选好可用的中文或英文引擎。
- **切换语言和主题**：Windows 端与 Android 端右上角都有一键 **中 / EN** 切换和浅色/深色主题按钮。

---

## 工作原理

整个过程分为「首次借电脑蓝牙领凭证」和「手机独立联网运行」两步：

1. **Windows 端代领凭证**：官方 Muse App 要求新设备通过蓝牙完成首次配对，且无法自己扫自己。Windows 端通过系统原生 BLE 接口，将电脑临时命名为 `MG-WIN` 伪装成一台 Muse 设备，与手机上的官方 Muse App 完成加密握手并向云端验真，拿到登录凭证后在内存中生成二维码。
2. **Android 端扫码接管**：手机离线扫描二维码，将凭证加密存入 Android Keystore。扫码完成后电脑和蓝牙即可退出，电脑名可随时恢复，日常使用完全只走手机网络。
3. **无障碍操控与安全保护**：手机直接与 Muse 云端建立 Noise 加密长连接。收到指令后，通过系统无障碍服务在本地读取屏幕、点击、滑动、输入、截屏或打开应用，并用本地 TTS 播报文字回复；切到支付宝、微信支付、云闪付或银行等敏感页面时自动暂停远程操控。

---

## 主要功能

- **Windows 伴侣端**（`desktop/`）：原生 WinRT 蓝牙配对、主机名一键备份与还原、高清矢量二维码、实时协议日志与硬件诊断、关闭即清空内存凭证。
- **Android 客户端**（`android/`）：CameraX + ZXing 离线高清扫码、Noise 加密长连接与无障碍手机操控、可开关的四色悬浮麦克风、中文/英文/日文自动匹配 TTS 播报、浅/深双主题与中英文界面。

---

## 实测基线

| 端 | 最低要求 | 实测环境 |
| :--- | :--- | :--- |
| Windows 伴侣端 | Windows 10 2004+ / Windows 11 且支持 BLE 外设模式 | Windows 11 23H2 + Intel AX211 原装驱动 `22.250.0.2` |
| 官方 Muse App | 较新版本 Android Muse App（实测 `21.0.0.28.138`），或 iOS / Android ≤ 13 | 一加 Ace 3 + Muse App `21.0.0.28.138` |
| MuseBridge Android | Android 8.0 及以上 | 一加 Ace 3 / ColorOS Android 14+ |

> Windows 原生蓝牙广播名绑定系统电脑名，而官方 Muse App 目前按名称前缀 `MG-` 或 `MuseGadget` 过滤扫描结果，因此首次配对需要临时改名 `MG-WIN`。详见 [docs/WINDOWS_PAIRING_GUIDE.md](docs/WINDOWS_PAIRING_GUIDE.md)。

---

## 从源码构建

### Windows 伴侣端
需要 .NET 9 SDK、Node.js 20+ 与 WebView2 Runtime：

```powershell
cd desktop/web
npm install
npm run build

cd ../MuseBridge.Desktop
dotnet build -c Release
.\bin\Release\net9.0-windows10.0.22621.0\MuseBridge.Desktop.exe --selftest
```

### Android 客户端
需要 JDK 21 与 Android SDK（`platforms;android-36`、`build-tools;36.0.0`）：

```powershell
cd android
.\gradlew.bat :core:test
.\gradlew.bat :app:assembleDebug
```

构建正式签名包前，设置环境变量 `MUSEBRIDGE_STORE_FILE`、`MUSEBRIDGE_STORE_PASSWORD`、`MUSEBRIDGE_KEY_ALIAS`、`MUSEBRIDGE_KEY_PASSWORD`，再运行 `.\gradlew.bat :app:assembleRelease`。

---

## 目录与文档

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — 双端架构与协议说明
- [docs/UI_DESIGN_SPEC.md](docs/UI_DESIGN_SPEC.md) — 界面与交互规范
- [docs/WINDOWS_PAIRING_GUIDE.md](docs/WINDOWS_PAIRING_GUIDE.md) — Windows 蓝牙配对机制与排障
- [docs/PROJECT_HANDOFF.md](docs/PROJECT_HANDOFF.md) — 前期调研与真机实验记录

```text
muse/
├── desktop/        Windows 伴侣端（.NET 9 + WebView2 + React）
├── android/        Android 客户端（Kotlin + Jetpack Compose）
├── docs/           架构、UI 与配对排障文档
├── ble-probe/      前期蓝牙验证探针
└── bumble-probe/   前期外接蓝牙棒原型归档
```

---

## 社区

欢迎在 [LINUX DO](https://linux.do) 社区交流讨论与反馈建议。

---

## 开源协议

基于 **Apache License 2.0** 开源，详见 [LICENSE](LICENSE)、[NOTICE](NOTICE) 与 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。协议核心与无障碍执行引擎衍生自 [notef-neighbor/musedive-android](https://github.com/notef-neighbor/musedive-android) 和 [facebookincubator/muse-gadget-sdk](https://github.com/facebookincubator/muse-gadget-sdk)，双端界面、离线扫码与图标均为原创实现。
