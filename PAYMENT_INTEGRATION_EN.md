# Payment Integration (Device + Fission Host) — EN

> **SDK stack:** Infineon **2.4.7** with **Fission SDK 2.4.7** ODM transport  
> **Customer integration (custom UI, public APIs):** [EN](./docs/CUSTOMER_APP_INTEGRATION_GUIDE_EN.md) · [ZH](./docs/CUSTOMER_APP_INTEGRATION_GUIDE_ZH.md)  
> **Layered integration (payment add-on):** [docs/PAYMENT_SDK_LAYERED_INTEGRATION_EN.md](./docs/PAYMENT_SDK_LAYERED_INTEGRATION_EN.md) · [ZH](./docs/PAYMENT_SDK_LAYERED_INTEGRATION_ZH.md)  
> **Architecture:** [PAYMENT_WATCH_SDK_ARCHITECTURE.md](docs/PAYMENT_WATCH_SDK_ARCHITECTURE.md)

---

## 1. Who owns what

| Layer | Owner | In this project |
| --- | --- | --- |
| **Wallet SDK** | Infineon | `pay_wallet/libs/secora-wallet-sdk2.3.2_PERF.aar` (demo / backend) |
| **Wearable SDK** | Infineon (SE, scripts, CDCVM) | `:secora_wearable` sources v2.3.2 |
| **iWearable API** | Infineon (transport contract) | `:iwearable` JAR module + `IOdmSharedLink` for Fission |
| **BLE SDK** | Infineon (optional) | `secora-ble-sdk2.3.2_PERF.aar` — standalone connect only |
| **Fission SDK** | Linwear | Scan/pair/health BLE + **`connectOverFissionBle()`** |
| **Watch UI sync** | Linwear protocol | `AT+FSS` / `AT+PIN` / `AT+ICP` / `0701–0703` (spec not in this demo repo; ask Linwear) |

---

## 2. Compatibility

| Item | Value |
| --- | --- |
| Delivered aar `minSdk` | **23** (payment gated at runtime on API 33+) |
| Payment channel | **Android 13 (API 33)+** — `FissionPayManage.isSupported()` |
| Recommended link | **`connectOverFissionBle()`** — one GATT with health + SECORA |

---

## 3. Gradle (host)

```gradle
dependencies {
    implementation(name: 'fissionsdk_v2-release-v2.3.2', ext: 'aar')
    implementation 'org.bouncycastle:bcprov-jdk18on:1.83'
    implementation 'org.bouncycastle:bcpkix-jdk18on:1.83'
    implementation 'com.fasterxml.jackson.core:jackson-databind:2.20.1'
    implementation 'commons-codec:commons-codec:1.20.0'
    implementation 'androidx.security:security-crypto:1.0.0'
}
```

Build monolithic aar: `gradlew :bundle_core:assembleRelease`

---

## 4. Integration flow (Fission host)

```
1. FissionSdkBleManage.initFissionSdk → scan/connect watch (main BLE)
2. FissionPayManage.isSupported()
3. FissionPayManage.connectOverFissionBle() → FissionPaySession (IOdmSharedLink)
4. Optional: AT+ICP:1 then fetchCplcData / wallet pairing
5. Pass session.getWearable() to Wearable SDK / Wallet demo (BluetoothStateManager.registerHostProtocol)
6. On exit wallet: IOdmSharedLink.releaseSharedTransport() — do NOT disconnect main BLE
```

**ODM entry classes**

- `com.fission.wear.sdk.v2.pay.FissionPayManage`
- `com.fission.wear.sdk.v2.pay.RxBleSecoraProtocol` (`IOdmSharedLink`)
- Demo bridge: `PayWalletHostBridge` → `pay_wallet` `BluetoothStateManager`

---

## 5. `FissionPayManage` API (summary)

| Area | Methods |
| --- | --- |
| Link | `connectOverFissionBle`, `connect` (SecoraBleSDK), `disconnect`, `waitForBond`, `removeBond` |
| SE | `fetchCplcData`, `fetchCasdCertificates`, `executeScript`, `setDefaultCard`, `transceive` |
| CDCVM 2.3.x | `readCvmState` → internally `getCvmState`; `setupDevicePasscode` → `setupPasscode`; `resetDeviceCvm` → `resetWearable` (delete cards in host first) |

Session type: `FissionPaySession.getWearable()` returns `IWearable`.

---

## 6. Errors

| Code | Meaning |
| --- | --- |
| 4001 | Unsupported OS / pay module missing |
| 4002 | Invalid session / main BLE down |
| 4003 | Wearable SDK execution failed |

---

## 7. Demo module `:pay_wallet`

Full Infineon wallet UI + UAT backend; requires API 33+, OAuth/Firebase as in original demo.

Linwear-specific: `PayHostFssBridge`, `PayCardProtocol`, `PayWalletHostBridge`.

---

## 8. Upgrade from 2.1.x

See `docs/INFINEON_SDK_2_3_2_UPGRADE.md` and `SDK_CHANGELOG.md`.

Replace aar; update imports `com.infineon.secora.iwearable.*`; replace `IHostSharedBleProtocol` with `IOdmSharedLink`.