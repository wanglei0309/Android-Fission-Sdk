# Payment Watch SDK — Layered Integration (Payment Add-On)

> **Release:** 2.4.7 (aligned with Infineon *Payment Watch SDK Architecture Overview*)  
> **Artifacts:** [`sdk/payment-sdk-2.4.7/`](../sdk/payment-sdk-2.4.7/) in this demo repo (binaries only)  
> **Architecture:** [PAYMENT_WATCH_SDK_ARCHITECTURE.md](./PAYMENT_WATCH_SDK_ARCHITECTURE.md)  
> **Watch app-layer protocol:** **Not shipped in this repo**; request the latest spec from Linwear for integration tests

This guide covers **adding payment** to an app that already uses **Fission SDK**. Existing non-payment APIs and **`minSdk 23`** stay unchanged.

---

## 1. Layer model and artifacts

| Layer | Responsibility | File (`layered/`) |
| --- | --- | --- |
| **iWearable** | Transport contract: `transceive`; ODM: `IOdmSharedLink` | `iwearable-2.4.7.jar` |
| **Wearable SDK** | SE scripts, CDCVM, PPSE; **no** direct GATT | `secora-wearable-sdk2.4.7.aar` |
| **BLE SDK** | Standalone GATT (optional); **not** used on Titan host path | `secora-ble-sdk2.4.7.aar` |
| **Wallet SDK** | Issuer backend middleware (binary); needed for Infineon wallet demo | `secora-wallet-sdk2.4.7.aar` |
| **NFC SDK** | Optional NFC | `secora-nfc-sdk2.4.7.aar` |
| **Fission payment** | `FissionPayManage`, shared GATT, `070x` on main BLE | `fission/*.aar` |

**Delivery options**

| Option | Use case | Artifact |
| --- | --- | --- |
| **This demo** | Matches the source demo payment stack | Use `fission/fissionsdk_v2-release-v2.4.7-host.aar` with the vendor Wearable, BLE and Wallet AARs in `layered/`. The host includes iWearable. Retain the SECORA build configuration and chip assets. |
| **A. Monolithic (Titan)** | Replace one aar | `fissionsdk_v2-release-v2.4.7-monolithic.aar` (embeds iWearable + Wearable + legacy Fission modules) |
| **B. Layered** | Match Infineon component versions independently | `layered/*` + `fissionsdk_v2-release-v2.4.7.aar` |

Data path for SE:

`Wearable SDK → IWearable.transceive (Fission: RxBleSecoraProtocol / IOdmSharedLink) → watch firmware → SE`

Watch UI / PIN / card list use **Fission AT + big-data**, not iWearable.

---

## 2. Backward compatibility

| Topic | Behavior |
| --- | --- |
| Legacy Fission APIs | **No breaking signature changes**; ignore payment if unused |
| `minSdk` in aar | **23** |
| Payment runtime | **API 33+**; gate with `FissionPayManage.isSupported()` |
| Protocol types | Prefer `com.infineon.secora.iwearable.IWearable` over old `wearable.protocolapi.IAsyncProtocol` |
| Session | Use **`FissionPaySession.getWearable()`** (`getProtocol()` deprecated) |
| CDCVM | Facade names unchanged; implementation follows Infineon 2.3.x+ use cases |

---

## 3. Gradle (layered option B)

```gradle
repositories {
    flatDir { dirs 'libs/payment-sdk-2.4.7/layered', 'libs/payment-sdk-2.4.7/fission' }
}

dependencies {
    implementation(name: 'iwearable-2.4.7', ext: 'jar')
    implementation(name: 'secora-wearable-sdk2.4.7', ext: 'aar')
    implementation(name: 'fissionsdk_v2-release-v2.4.7', ext: 'aar')

    implementation 'org.bouncycastle:bcprov-jdk18on:1.83'
    implementation 'org.bouncycastle:bcpkix-jdk18on:1.83'
    implementation 'com.fasterxml.jackson.core:jackson-databind:2.20.1'
    implementation 'commons-codec:commons-codec:1.20.0'
    implementation 'androidx.security:security-crypto:1.0.0'
}
```

**Option A:** only `fissionsdk_v2-release-v2.4.7-monolithic.aar` + libraries above (no separate Wearable jar/aar).

Add `BLUETOOTH_CONNECT` at runtime on API 31+.

---

## 4. New: device-side SECORA

```java
if (!FissionPayManage.isSupported()) return;

FissionPayManage.getInstance().connectOverFissionBle(context,
    new FissionPayCallback<FissionPaySession>() {
        @Override public void onSuccess(FissionPaySession session) {
            IWearable wearable = session.getWearable();
        }
        @Override public void onFailure(int code, String message) { }
    });
```

| Method | Notes |
| --- | --- |
| `connectOverFissionBle()` | **Recommended** — single GATT with Fission health/sport BLE |
| `connect()` | Uses `secora-ble-sdk` (separate GATT) |
| `disconnect(session)` | Releases SECORA only; **keeps** main BLE |
| `releaseSharedTransport()` | Call when leaving payment UI |

SE / CDCVM: `fetchCplcData`, `fetchCasdCertificates`, `executeScript`, `setDefaultCard`, CVM helpers — see [PAYMENT_INTEGRATION.md](../PAYMENT_INTEGRATION.md).

---

## 5. New: watch app-layer sync (main BLE)

Implement on existing listeners (defaults are no-op — **old apps keep compiling**):

| Callback | Purpose |
| --- | --- |
| `FissionAtCmdResultListener.onPayPin(fields)` | `AT+PIN` → host CDCVM |
| `FissionAtCmdResultListener.onPaySetDefault(fields)` | Default card on watch |
| `FissionAtCmdResultListener.resetDevice()` | Factory reset: clear PIN sync |
| `FissionBigDataCmdResultListener.onPayCardResult(cmdId, data)` | `8701`/`8702`/`8703` ACK |

Send APIs on `FissionSdkBleManage`:

- `sendPayCardInfo` — `0701` card list  
- `sendPayCardTxn` — `0703` transactions  
- `sendPayCardClear()` — clear watch catalog  

Host app implements encoding; this demo shows sample bridging in `PayHostFssBridge` under `app/` (not SDK source).

**V1.4 add-ons (LA66Pro):** `AT+PIN:4`, weak PIN rules, `0701.freeze`, no `PIN:1` after factory reset. Details in the Chinese protocol doc (V1.4).

---

## 6. New: Host + Infineon wallet UI (optional)

1. After main BLE connect: `registerHostProtocol(IWearable, …)`.  
2. Launch wallet with host extras — no second GATT inside wallet.  
3. On exit: `releaseSharedTransport()`; do **not** disconnect Fission BLE in host `onDestroy`.

`:pay_wallet` is **demo-only**, not required for `FissionPayManage`-only integrations.

---

## 7. Artifact layout

See `sdk/payment-sdk-2.4.7/README.txt` in this demo project.

Verify payment in aar: `FissionPayManage.class`, `com/infineon/secora/wearable`, `assets/PPSE-01.json` inside `classes.jar`.

---

## 8. Upgrade checklist

1. Replace aar(s); add BouncyCastle / Jackson / security-crypto.  
2. Migrate imports to `com.infineon.secora.iwearable.*`.  
3. Gate UI with `isSupported()`.  
4. For watch card UI: wire AT/big-data callbacks (section 5).  
5. LA66Pro: implement V1.4 PIN/freeze/factory-reset rules if targeting that firmware.

Changelog: [SDK_CHANGELOG.md](../SDK_CHANGELOG.md).