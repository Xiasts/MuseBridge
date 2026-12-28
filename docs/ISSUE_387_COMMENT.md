<!-- Ready-to-post comment for https://github.com/facebookincubator/muse-gadget-sdk/issues/387 -->

Sharing a follow-up field report on native Windows 11 WinRT BLE pairing (no WSL2, no USB dongle, no WinUSB/driver swap) — **we got past discovery and completed 5 of the 6 Community Pairing v5 steps natively on Windows**, and isolated the exact final blocker on Android 14+.

### Environment

- **OS:** Windows 11 23H2 (`10.0.22631.0`)
- **Bluetooth adapter:** Intel(R) Wireless Bluetooth(R) AX211 (`USB\VID_8087&PID_0033`, driver `ibtusb.inf` `22.250.0.2`)
  - `IsLowEnergySupported = True`, `IsPeripheralRoleSupported = True`, `IsExtendedAdvertisingSupported = True`, `MaxAdvertisementDataLength = 160`
- **Phone:** OnePlus Ace 3 (Android 14+, Muse app with Developer mode / Allow community devices enabled)
- **Host implementation:** Native .NET 9 WinRT `GattServiceProvider` (`7fdd3d1c-38ea-46cf-8b46-314ecf5f240c`, RX `4d593029-...`, TX `d75dc4ca-...`) with an in-process Community Pairing v5 responder (P-256 ECDH + HKDF-SHA256 + AES-256-GCM + `0xFE` chunk framing)

### Measured Results

1. **Baseline (`DESKTOP-…` hostname, reproduces OP):**
   - `GattServiceProvider.StartAdvertising(IsConnectable = true, IsDiscoverable = true)` reached `Started`, but the Muse app never listed the PC.
   - Running a parallel `BluetoothLEAdvertisementPublisher` with Manufacturer Data (`0xFFFF`, `0x00`) also reached `Started`, and the Muse app still did not discover the PC.

2. **Discovery Breakthrough — Renaming the Windows PC to `MG-WIN` (6 bytes, `MG-` prefix) + reboot:**
   - Using `GattServiceProvider` **alone** (still **no** `0xFFFF` Manufacturer Data), the Muse app **immediately discovered `MG-WIN`** in *Add Device*!
   - This confirms that the `MG-` short local name + 128-bit setup Service UUID is sufficient for discovery on native Windows without Manufacturer Data (matching macOS `MG-mac`).

3. **5 of 6 Pairing Steps Succeeded Natively Over WinRT GATT:**
   The Muse app connected without bonding, negotiated `MaxPduSize = 517`, subscribed to TX notifications, and completed the full encrypted handshake and Wi-Fi scan:
   ```text
   [17:03:59.385][BLE] Muse App subscribed (MaxPduSize=517).
   [17:03:59.446][RX] 28B opt=WriteWithResponse off=0 -> action='get_device_info'
   [17:03:59.448][TX] Notify #11 (160B) OK
   [17:03:59.463][TX] Notify #12 (135B) OK
   [17:04:00.306][RX] 241B opt=WriteWithResponse off=0 -> action='pairing_client_hello'
   [17:04:00.313..370][TX] Notify #13..16 (160B, 160B, 160B, 32B) OK
   [17:04:00.410][RX] 177B opt=WriteWithResponse off=0 -> action='pairing_client_finished'
   [17:04:00.414..431][TX] Notify #17..18 (160B, 119B) OK  (encrypted pairing_confirmed + sdk_token)
   [17:04:01.532][RX] 159B opt=WriteWithResponse off=0 -> action='wifi_scan'
   [17:04:01.536..551][TX] Notify #19..20 (160B, 107B) OK
   ```
   The Muse app transitioned cleanly to the Wi-Fi picker screen and displayed **`Use current connection`**.

4. **The Only Remaining Blocker — `provision_v2` Fails on Android 14+ (`MTU 517 -> 514 > 512`):**
   - Tapping `Use current connection` immediately shows *"Couldn't connect"* ("无法连接") on the phone, and **0 bytes** arrive at Windows `GattLocalCharacteristic.WriteRequested`.
   - Every earlier RX write was `< 512` bytes (`28B`, `241B`, `177B`, `159B`), whereas encrypted `provision_v2` exceeds 512 bytes.
   - As documented in `linux/AGENTS.md` (where BlueZ requires `[GATT] ExchangeMTU = 256`), Android 14+ forces an initial GATT MTU request of `517`, Windows 11 `bthport.sys` automatically accepts `517` (and exposes no WinRT API or registry setting to cap server ATT MTU below `517`), and the Android Muse app appears to chunk writes to `negotiatedMtu - 3 = 514` bytes — which Android's Bluetooth stack rejects locally because single GATT attribute writes cannot exceed `512` bytes.

### Small Ask for Maintainers

Native Windows 11 BLE pairing (zero WSL2, zero USB dongle, zero driver swap) is literally **one line away from working end-to-end**:

1. **In the Android Muse app:** cap BLE GATT write chunk size to `min(negotiatedMtu - 3, 512)` (or `<= 160` bytes to match `MuseBleFraming.MAX_PACKET_BYTES`) so Android 14+ does not fail locally when talking to a `517`-MTU server like Windows 11.
2. **(Bonus for Windows UX):** in Developer Mode (*Allow community devices*), allowing discovery by the 128-bit setup Service UUID (`7fdd3d1c-38ea-46cf-8b46-314ecf5f240c`) even when the advertised local name is `DESKTOP-…` would let Windows users pair without temporarily renaming their PC and rebooting.
