# MuseBridge

[简体中文](README.md) | **English**

Wireless Meta Muse pairing workbench for Windows 11 and a redesigned Android client. No Mac, no extra USB Bluetooth dongle, no WSL2, no driver swap, and no USB cable required.

---

## Download

Get the latest binaries from [GitHub Releases](https://github.com/Xiasts/MuseBridge/releases):

- **Windows**: `MuseBridge-Windows-v0.1.0-win-x64.zip` — unzip and run `MuseBridge.Desktop.exe`.
- **Android**: `MuseBridge-Android-v0.1.0-release.apk` — requires Android 8.0 or newer.

---

## How to Use

### Before You Start
1. Update the official **Muse from Meta** app to a recent build (verified on `21.0.0.28.138`) on Android 14+, and enable Developer Mode and Community Gadgets in its settings.
2. Create an SDK token starting with `mgst_` at [gadgets.muse.ai/settings/sdk-tokens](https://gadgets.muse.ai/settings/sdk-tokens).
3. Turn on Bluetooth on both your PC and phone.

### Step 1: Temporarily Rename PC to `MG-WIN`
1. Open `MuseBridge.Desktop.exe` and confirm the top status bar shows Bluetooth On and BLE Peripheral Ready.
2. If your PC name does not start with `MG-`, click **Switch to MG-WIN**, approve the UAC prompt, and reboot once. Your original PC name is backed up automatically.

### Step 2: Pair Over Bluetooth & Generate QR
1. Reopen `MuseBridge.Desktop.exe`, paste your `mgst_` token, and click **Start Wireless Pairing**.
2. In the official **Muse App → Devices → Add Device**, pick **`MG-WIN`**.
3. On the Wi-Fi screen, tap **`Use current connection`**.
4. In about 10 seconds, Windows verifies the credentials and displays a QR code. Click **Enlarge QR** for a bigger modal, or **Export JSON** if you prefer file transfer.

### Step 3: Scan on Android
1. Open **MuseBridge** on Android, tap **Scan Pairing QR**, and point at the PC screen. Tap the preview to lock focus if needed.
2. Once verified, the app connects to Muse Cloud automatically. When Home shows **Connected to Muse**, refresh the Devices list in the official Muse App.

### Step 4: Permissions & Daily Use
1. Open the **Permissions** tab and enable:
   - **Accessibility Control**: lets Muse inspect the screen and tap, swipe, type, or capture screenshots.
   - **Background Keep-Alive**: ignores battery optimizations so the link stays alive when locked.
   - **Notifications & Microphone**: enables quick controls and voice turns.
   - **Sensitive Screen Auto-Pause**: enabled by default; pauses remote control on Alipay, WeChat Pay, UnionPay, banking apps, and PayPay.
2. **Floating Microphone Button**: appears on the screen edge once Accessibility is enabled. Drag to snap to either edge, long-press to hide, or toggle it anytime in Home or Settings:
   - **Blue**: Idle — tap to speak
   - **Red**: Listening — pause or tap again to send
   - **Amber**: Thinking — waiting for Muse's reply
   - **Green**: Speaking — reading Muse's reply aloud via TTS; tap to interrupt
3. **Restore Your PC Name**: once online, click **Restore Original Name** in the Windows app and reboot. Daily use runs purely over your phone's network with no PC or Bluetooth required.

### Troubleshooting
- **`MG-WIN` not found in Muse App**: confirm you rebooted after renaming, Bluetooth is on, and Community Gadgets is enabled.
- **QR hard to scan**: click **Enlarge QR** on Windows and tap the Android camera preview to focus, or use **Export JSON** and **Import Pairing File**.
- **No audio during green state**: check media volume and verify an active TTS engine is selected in Android **Settings → Accessibility → Text-to-speech output**.
- **Language & Theme**: use the top-right **中 / EN** and **Light / Dark** buttons on both Windows and Android.

---

## How It Works

The workflow is split into a one-time Bluetooth handoff on Windows and standalone daily use on Android:

1. **Windows issues the credentials**: The official Muse App requires Bluetooth for first-time device pairing and cannot pair with itself on the same phone. The Windows app uses WinRT BLE to temporarily advertise as `MG-WIN`, completes the encrypted pairing handshake and `/fetch_vms` check, and renders the credentials as an in-memory QR code.
2. **Android takes over**: The Android client scans the QR code offline and stores the credentials in Android Keystore. After that, the PC and Bluetooth are no longer needed and your PC name can be restored immediately.
3. **Accessibility execution and safety**: The phone maintains an encrypted Noise connection directly to Muse Cloud. Commands such as reading the screen, tapping, swiping, typing, taking screenshots, or opening apps run locally via Android's Accessibility Service, and replies are spoken via local TTS. Remote control pauses automatically on sensitive payment and banking screens.

---

## Highlights

- **Windows Companion** (`desktop/`): native WinRT BLE pairing, one-click hostname backup and restore, crisp SVG QR code, live protocol logs and diagnostics, memory-only credential handling.
- **Android Client** (`android/`): offline 1080p CameraX + ZXing QR scanner, Noise encrypted link and Accessibility phone control, toggleable 4-color floating mic, smart Chinese/English/Japanese TTS selection, Light/Dark themes, instant CN/EN toggle.

---

## Verified Baseline

| Component | Requirement | Tested On |
| :--- | :--- | :--- |
| Windows Companion | Windows 10 2004+ / Windows 11 with BLE Peripheral support | Windows 11 23H2 + Intel AX211 stock driver `22.250.0.2` |
| Official Muse App | Recent Android build (verified on `21.0.0.28.138`), or iOS / Android ≤ 13 | OnePlus Ace 3 + Muse App `21.0.0.28.138` |
| MuseBridge Android | Android 8.0+ | OnePlus Ace 3 / ColorOS Android 14+ |

> Windows native BLE advertises your PC hostname, and the official Muse App currently filters by `MG-` or `MuseGadget`, which is why first-time pairing temporarily renames the PC to `MG-WIN`. See [docs/WINDOWS_PAIRING_GUIDE.md](docs/WINDOWS_PAIRING_GUIDE.md).

---

## Build from Source

### Windows Companion
Requires .NET 9 SDK, Node.js 20+, and WebView2 Runtime:

```powershell
cd desktop/web
npm install
npm run build

cd ../MuseBridge.Desktop
dotnet build -c Release
.\bin\Release\net9.0-windows10.0.22621.0\MuseBridge.Desktop.exe --selftest
```

### Android Client
Requires JDK 21 and Android SDK (`platforms;android-36`, `build-tools;36.0.0`):

```powershell
cd android
.\gradlew.bat :core:test
.\gradlew.bat :app:assembleDebug
```

For signed Release builds, set `MUSEBRIDGE_STORE_FILE`, `MUSEBRIDGE_STORE_PASSWORD`, `MUSEBRIDGE_KEY_ALIAS`, and `MUSEBRIDGE_KEY_PASSWORD`, then run `.\gradlew.bat :app:assembleRelease`.

---

## Community

Discussion and feedback are welcome on the [LINUX DO](https://linux.do) community.

---

## License

Licensed under **Apache License 2.0** — see [LICENSE](LICENSE), [NOTICE](NOTICE), and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Protocol core and accessibility engine are derived from [notef-neighbor/musedive-android](https://github.com/notef-neighbor/musedive-android) and [facebookincubator/muse-gadget-sdk](https://github.com/facebookincubator/muse-gadget-sdk); all UI, offline QR scanning, and icons are original implementations.
