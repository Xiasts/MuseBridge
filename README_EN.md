# MuseBridge

[简体中文](README.md) | **English**

An open-source **Windows 11 wireless pairing workbench** and redesigned **Android client** for **Meta Muse**.

No Mac, no extra USB Bluetooth dongle, no WSL2, no replacing your built-in Windows Bluetooth driver, and no USB debugging / ADB drivers required — pair natively over Windows 11 Bluetooth, scan the generated QR code offline on Android, and let Muse operate your phone via Accessibility Service.

---

## Key Features

### 1. Windows Companion Workbench (`desktop/`)
- **Native Windows 11 Wireless BLE Pairing**: Built on .NET 9 WinRT `GattServiceProvider` implementing Meta Community Pairing v5 (P-256 ECDH + HKDF-SHA256 + AES-256-GCM + `0xFE` chunk reassembly) with your stock Bluetooth driver intact.
- **Safe Hostname Wizard**: Checks PC hostname compatibility, safely backs up your original PC name, switches to `MG-WIN` with one click for initial BLE discovery, and restores your original name anytime after pairing (restoring does not affect ongoing phone operation).
- **Crisp Vector QR & Optional Export**: Verifies credentials via `/fetch_vms`, strips redundant defaults for a clean sparse SVG QR code (with one-click enlarged modal), and wipes in-memory secrets automatically when closed. Compatible with both MuseBridge Android and upstream MuseDive.
- **Modern Bilingual Workbench**: Light/Dark Bento UI with instant **CN / EN** language toggle, live 6-step progress, protocol logs, and Bluetooth hardware diagnostics.

### 2. Redesigned Android Client (`android/`)
- **100% Offline High-Res QR Scanner**: Built on **CameraX (1080p) + ZXing** with zero Google Play Services dependency, tap-to-focus, and `FLAG_SECURE` screen protection. Also supports `.json` file import and fallback phone-to-phone BLE pairing.
- **Full Meta Muse Protocol & Phone Control**: Built on the Apache-2.0 `:core` engine derived from `notef-neighbor/musedive-android` — Noise XX transport, `link.register`, voice turns, and Accessibility phone automation.
- **Draggable 4-Color Floating Microphone Button**: Clean circular mic overlay (uses `TYPE_ACCESSIBILITY_OVERLAY`, no extra draw-over-apps permission needed) with an instant show/hide switch on Home & Settings, edge snapping, long-press to hide, and clear status colors (**Blue** Idle / **Red** Listening / **Amber** Thinking / **Green** Speaking) with smart Chinese/English/Japanese TTS playback.
- **Permissions Checklist & Payment Guard**: Clear status cards for Accessibility, Battery Optimization exemption, Notifications & Microphone, plus auto-pause protection on sensitive payment/banking apps (Alipay, WeChat Pay, UnionPay, banking apps, PayPay).
- **Light/Dark Theme & Instant CN / EN Toggle**: Native Jetpack Compose Material 3 UI with distinct package ID (`com.musebridge.android`) that coexists safely with upstream MuseDive.

---

## Quick Start (Prebuilt Releases)

Download the latest release assets from [GitHub Releases](https://github.com/Xiasts/MuseBridge/releases):
- **Windows**: `MuseBridge-Windows-v0.1.0-win-x64.zip` — unzip and double-click `MuseBridge.Desktop.exe` (self-contained, no `.NET` install needed; requires Windows 11 WebView2 Runtime, built into Win11).
- **Android**: `MuseBridge-Android-v0.1.0-release.apk` — install on Android 8.0+ (API 26+).

### Verified Real-Device Baseline
| Platform | Requirement | Verified Hardware |
| :--- | :--- | :--- |
| **Windows Companion** | Windows 10 2004+ / Windows 11 with BLE Peripheral support | Windows 11 23H2 + Intel AX211 stock driver `22.250.0.2` |
| **Official Muse App** | **Android Muse App ≥ `21.0.0.28.138`** (fixes Android 14+ 514-byte write chunk bug) or iOS / Android ≤ 13 | OnePlus Ace 3 (Android 14+) + Muse App `21.0.0.28.138` (6/6 steps in 11s) |
| **MuseBridge Android** | Android 8.0+ (`minSdk 26`, `compileSdk 36`) | OnePlus Ace 3 (ColorOS / Android 14+) |

> **Why temporarily rename the PC to `MG-WIN`?**  
> Windows WinRT `GattServiceProvider` uses the PC hostname as the BLE advertised name, while the official Muse App filters scanned gadgets by name prefix (`MG-` / `MuseGadget`). Rename once for first-time pairing, scan the QR code on Android, then restore your original PC name anytime. See [docs/WINDOWS_PAIRING_GUIDE.md](docs/WINDOWS_PAIRING_GUIDE.md).

---

## Build from Source

### Windows Companion (`desktop/`)
Requires `.NET 9 SDK`, Node.js 20+, and WebView2 Runtime:
```powershell
cd desktop/web
npm install
npm run build

cd ../MuseBridge.Desktop
dotnet build -c Release
# Run protocol & chunk-reassembly self-test (no Bluetooth hardware needed)
.\bin\Release\net9.0-windows10.0.22621.0\MuseBridge.Desktop.exe --selftest
```

### Android Client (`android/`)
Requires JDK 21 and Android SDK (`platforms;android-36`, `build-tools;36.0.0`):
```powershell
cd android
# Run all 174 core protocol & command unit tests
.\gradlew.bat :core:test
# Build Debug APK
.\gradlew.bat :app:assembleDebug
```
For signed Release APKs, set `MUSEBRIDGE_STORE_FILE`, `MUSEBRIDGE_STORE_PASSWORD`, `MUSEBRIDGE_KEY_ALIAS`, and `MUSEBRIDGE_KEY_PASSWORD` before running `.\gradlew.bat :app:assembleRelease`.

---

## License & Attribution

Licensed under the **Apache License 2.0** — see [LICENSE](LICENSE), [NOTICE](NOTICE), and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

- Protocol core and accessibility execution engine are derived from [notef-neighbor/musedive-android](https://github.com/notef-neighbor/musedive-android) (Apache-2.0) and [facebookincubator/muse-gadget-sdk](https://github.com/facebookincubator/muse-gadget-sdk) (Apache-2.0).
- All desktop & mobile UI code, icons, bilingual strings, and offline CameraX+ZXing scanner are original clean-room implementations.
