# Infineon Payment SDK 2.3.2 Upgrade (Fission Integration)

Status: **in progress** (core transport + Wearable SDK synced; pay_wallet demo alignment ongoing).

## Layered architecture (per Payment Watch SDK Architecture Overview)

```
Host App (Titan / Demo)
  ├── Wallet SDK (secora-wallet-sdk 2.3.2 AAR) — backend, digitization, UI helpers
  ├── Wearable SDK (secora_wearable module, 2.3.2 sources) — SE / APDU / CDCVM
  ├── iWearable API (iwearable module / secora-wearable-api 2.3.2) — transport contract
  └── Fission SDK (ODM transport)
        └── IOdmSharedLink / RxBleSecoraProtocol — shared GATT on Fission main BLE
```

Infineon BLE (`secora-ble-sdk` AAR) is used only for **standalone** `FissionPayManage.connect()`; the recommended Titan path is **`connectOverFissionBle()`**.

## Repository mapping

| Infineon 2.3.2 deliverable | This repo |
| --- | --- |
| `iWearable` / `secora-wearable-api2.3.2.jar` | `:iwearable` (+ `IOdmSharedLink` extension) |
| `SecoraWearableSDK` sources | `:secora_wearable` (replaced with 2.3.2 tree) |
| `secora-ble-sdk2.3.2_PERF.aar` | `fissionsdk_v2/libs`, `pay_wallet/libs` (compileOnly / standalone connect) |
| `secora-wallet-sdk2.3.2_PERF.aar` | `pay_wallet/libs` |
| Fission transport | `fissionsdk_v2.pay.RxBleSecoraProtocol` implements `IOdmSharedLink` |
| Demo wallet UI | `:pay_wallet` (Linwear FSS/PIN/070x bridges retained) |

## Version

- Fission bundle / app `versionName`: **2.3.2** (`config.gradle`)
- Embedded Wearable SDK `BuildConfig.SDK_VERSION`: **2.3.2**

## Breaking API notes (Wearable 2.3.x)

- `IAsyncProtocol` / `IWearable` live in `com.infineon.secora.iwearable.*` (not `wearable.protocolapi`).
- `SecoraWearableSDK` no longer owns BLE; use `SecoraBleSDK` or Fission `IOdmSharedLink`.
- CDCVM: `readCvmState` → `getCvmState`, `onboardDevice` → `ensureDeviceOnboarded`, `setupDevicePasscode` → `setupPasscode(..., kitName)`, `verifyDevicePasscode` → `verifyPasscode(..., kitName, skipBodyOnCheck)`, `resetDeviceCvm` → `resetWearable` (no `CdcvmCardDeletionHandler`).

## Build (verified)

```bash
gradlew :iwearable:jar :secora_wearable:compileDebugJavaWithJavac :fissionsdk_v2:compileDebugJavaWithJavac
```

Full `:pay_wallet` / `:app` may require finishing port of Infineon 2.3.2 wallet demo deltas (watch flows, attestation, `ScriptHandler` / `AvailableDeviceFragment`).

## Docs

- Chinese: [PAYMENT_INTEGRATION.md](../PAYMENT_INTEGRATION.md)
- English: [PAYMENT_INTEGRATION_EN.md](../PAYMENT_INTEGRATION_EN.md)