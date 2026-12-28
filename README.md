# MuseBridge

**简体中文** | [English](README_EN.md)

面向普通 Windows + Android 用户的 **Meta Muse** 无线首次配对工作台与重构版 Android 客户端。

免 Mac、免外接 USB 蓝牙适配器、免 WSL2、免替换电脑原装蓝牙驱动、免 USB 调试与 ADB 驱动——直接在 Windows 11 上完成首次蓝牙配对，手机离线扫码即可接入 Muse 云端并通过无障碍服务操控手机。

---

## 快速安装（直接下载发行版）

前往 [GitHub Releases](https://github.com/Xiasts/MuseBridge/releases) 下载对应安装包：
- **Windows 伴侣端**：`MuseBridge-Windows-v0.1.0-win-x64.zip` — 解压后直接双击 `MuseBridge.Desktop.exe`（已内置运行时，无需单独安装 .NET）。
- **Android 客户端**：`MuseBridge-Android-v0.1.0-release.apk` — 直接安装到 Android 8.0+ 手机（独立包名 `com.musebridge.android`，可与原版 MuseDive 共存）。

---

## 核心特性

### 1. Windows 伴侣工作台（`desktop/`）
- **纯原生 Windows 11 无线蓝牙配对**：基于 .NET 9 WinRT `GattServiceProvider` 与 Community Pairing v5（P-256 ECDH + HKDF-SHA256 + AES-256-GCM + `0xFE` 分片重组），不修改系统原装蓝牙驱动。
- **主机名安全向导**：自动检测当前主机名；首次配对前安全备份原电脑名、一键切换为 `MG-WIN` 供 Muse App 发现，配对完成后一键恢复原名（改回原名不影响后续手机联网使用）。
- **高清矢量扫码 & 兼容导出**：云端 `/fetch_vms` 验真通过后，自动精简冗余字段并生成高清 SVG 二维码（支持一键弹窗放大，兼容 MuseBridge 与原版 MuseDive），可选导出 `muse-pairing.json`；关闭窗口即清空内存敏感凭据。
- **双主题 + 即时中英文切换**：浅/深双主题 Bento 工作台，顶栏一键切换中/英文，内置环境体检、实时 6 步进度、协议日志与蓝牙硬件诊断。

### 2. 新版 Android 客户端（`android/`）
- **纯离线 1080p 高清扫码**：基于 **CameraX + ZXing** 本地解码，零 Google Play Services 依赖，支持点击对焦与扫码页防截屏（`FLAG_SECURE`），国内机型秒开秒扫；同时支持导入 `.json` 文件与双机蓝牙配对。
- **完整 Muse 协议与无障碍操控**：基于 Apache-2.0 协议的 `musedive-android` `:core` 引擎重构，支持 Noise XX 加密长连接、`link.register` 自动注册上线、语音对话与无障碍操控其他 App。
- **可开关的四色悬浮麦克风按钮**：复用无障碍浮层（无需额外悬浮窗权限），支持拖动贴边、长按隐藏、主页与设置页一键显隐；蓝（待机）/ 红（录音）/ 黄（思考）/ 绿（播报）四色一目了然，并修复了上游把中文汉字误判为日语 TTS 导致无法播报的问题。
- **直白的权限体检与敏感页保护**：无障碍服务、后台保活（忽略电池优化）、通知与麦克风逐项直达开关；进入支付宝、微信支付、云闪付、银行 App、PayPay 时自动暂停远程操控。
- **双主题 + 即时中英文切换**：原生 Jetpack Compose Material 3 重绘，顶栏与设置页均可一键切换中/英文与浅/深主题。

---

## 运行前提与真机实测基线

| 端 | 最低要求 | 实测通过环境 |
| :--- | :--- | :--- |
| **Windows 伴侣端** | Windows 10 2004+ / Windows 11（蓝牙支持 BLE Peripheral 外设模式） | Windows 11 23H2 + Intel AX211 原装驱动 `22.250.0.2` |
| **官方 Muse App** | **Android Muse App ≥ `21.0.0.28.138`**（已修复 Android 14+ 514 字节写入超限问题）或 iOS / Android ≤ 13 | 一加 Ace 3（Android 14+）+ Muse App `21.0.0.28.138`（11 秒 6/6 步一次通过） |
| **MuseBridge Android 端** | Android 8.0（API 26）及以上 | 一加 Ace 3（ColorOS / Android 14+，扫码、上线、操控、中文语音播报全通） |

> **为什么需要把电脑临时改名为 `MG-WIN`？**  
> Windows WinRT `GattServiceProvider` 强制使用电脑主机名作为 BLE 广播名，而当前官方 Muse App 扫描设备时会按名称前缀过滤（`MG-` / `MuseGadget`）。首次配对临时改名为 `MG-WIN` 重启一次，手机扫码上线后即可改回原名，后续日常使用不再依赖蓝牙。详见 [docs/WINDOWS_PAIRING_GUIDE.md](docs/WINDOWS_PAIRING_GUIDE.md)。

---

## 目录结构

```text
muse/
├── README.md                       # 中文总览与快速开始
├── README_EN.md                    # English README
├── LICENSE                         # Apache License 2.0
├── NOTICE                          # 上游开源版权与归属声明
├── THIRD_PARTY_NOTICES.md          # 第三方依赖与设计合规边界
├── docs/
│   ├── ARCHITECTURE.md             # 双端技术架构、协议流程与安全设计
│   ├── UI_DESIGN_SPEC.md           # 原创双主题 Bento UI 设计规范
│   ├── WINDOWS_PAIRING_GUIDE.md    # Windows 11 原生 BLE 配对、主机名向导与排障手册
│   ├── PROJECT_HANDOFF.md          # 完整前置调研、竞品对比与真机实验记录
│   └── ISSUE_387_COMMENT.md        # 提交至上游 muse-gadget-sdk#387 的实测报告原文
├── desktop/                        # Windows 伴侣工作台（.NET 9 + WebView2 + React/Tailwind）
├── android/                        # 新版 Android 客户端（Kotlin + Jetpack Compose）
├── ble-probe/                      # 前期真机验证用命令行探针
└── bumble-probe/                   # 前期外接 USB 蓝牙棒验证原型（归档参考）
```

---

## 本地从源码构建

### Windows 伴侣工作台（`desktop/`）
需要 `.NET 9 SDK`、Node.js 20+ 与 WebView2 Runtime：
```powershell
cd desktop/web
npm install
npm run build

cd ../MuseBridge.Desktop
dotnet build -c Release
# 运行协议自测（无需蓝牙硬件）
.\bin\Release\net9.0-windows10.0.22621.0\MuseBridge.Desktop.exe --selftest
```

### Android 客户端（`android/`）
需要 JDK 21 与 Android SDK（`platforms;android-36`、`build-tools;36.0.0`）：
```powershell
cd android
# 运行全部 174 项核心协议与指令单元测试
.\gradlew.bat :core:test
# 编译调试版 APK
.\gradlew.bat :app:assembleDebug
```
构建正式签名包时，先设置环境变量 `MUSEBRIDGE_STORE_FILE`、`MUSEBRIDGE_STORE_PASSWORD`、`MUSEBRIDGE_KEY_ALIAS`、`MUSEBRIDGE_KEY_PASSWORD`，再运行 `.\gradlew.bat :app:assembleRelease`。

---

## 文档导航

- 架构与协议设计：[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)
- 双端界面视觉与交互规范：[docs/UI_DESIGN_SPEC.md](docs/UI_DESIGN_SPEC.md)
- Windows 配对机制与排障指南：[docs/WINDOWS_PAIRING_GUIDE.md](docs/WINDOWS_PAIRING_GUIDE.md)
- 调研历史与真机实测矩阵：[docs/PROJECT_HANDOFF.md](docs/PROJECT_HANDOFF.md)

---

## 开源许可与致谢

本项目采用 **Apache License 2.0** 开源，详见 [LICENSE](LICENSE)、[NOTICE](NOTICE) 与 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

- 协议与 Android 核心能力参考并衍生自 [notef-neighbor/musedive-android](https://github.com/notef-neighbor/musedive-android)（Apache-2.0）与 [facebookincubator/muse-gadget-sdk](https://github.com/facebookincubator/muse-gadget-sdk)（Apache-2.0）。
- 界面布局语言受现代桌面工作台设计理念启发，全部前端与 Android UI 源码、样式、双语词典、离线扫码与矢量图标均为原创实现。
