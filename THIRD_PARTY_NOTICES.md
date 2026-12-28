# Third-Party Notices & Compliance Boundaries

## 1. Upstream Open-Source Software Included or Derived

| Project | Repository | License | Usage in MuseBridge |
| :--- | :--- | :--- | :--- |
| **MuseDive for Android** | `notef-neighbor/musedive-android` | Apache-2.0 | Android `:core` Muse protocol, Noise transport, accessibility command engine, and pairing record JSON compatibility |
| **Muse Gadget SDK** | `facebookincubator/muse-gadget-sdk` | Apache-2.0 | Community Pairing v5 protocol specification (`DEVICE.md`) and BLE GATT UUID / chunk framing definitions |

## 2. Runtime & Build Dependencies

### Windows Companion (`desktop/`)
- **.NET 9 / Windows SDK (WinRT)**: MIT / Microsoft Windows SDK License
- **Microsoft Edge WebView2 SDK**: Microsoft WebView2 SDK License
- **React / Vite / Tailwind CSS / Lucide Icons / qrcode**: MIT / ISC

### Android Client (`android/`)
- **Kotlin / Coroutines / Serialization**: Apache-2.0
- **Jetpack Compose / AndroidX / CameraX**: Apache-2.0
- **OkHttp**: Apache-2.0
- **BouncyCastle (`bcprov-jdk18on`)**: MIT-style Bouncy Castle License
- **ZXing (`core`)** *(offline QR decoding without GMS dependency)*: Apache-2.0

## 3. Clean-Room UI Policy

Visual inspiration for clean light/dark Bento workbench layouts was taken at the level of general design principles only. **Zero source code, stylesheets, SVG assets, or copy** from AGPL-licensed third-party projects (such as `kuku-remote`) are included in this repository. All UI code, CSS design tokens, Compose themes, and icons in `desktop/` and `android/` are written from scratch under Apache-2.0.
