# SECORA Payment Wearable — Customer App Integration Guide (Custom UI · Public SDK APIs)

> **Existing Fission app (upgrade + payment module):** use **[CUSTOMER_PAYMENT_MODULE_INTEGRATION_EN.md](./CUSTOMER_PAYMENT_MODULE_INTEGRATION_EN.md)** as the primary guide. Below retains API detail for reference.

> **SDK version:** 2.4.7  
> **Audience:** OEMs and integrators who build **all screens in their own app** and enable payments only through the **public APIs** of the **Linwear Fission SDK** and **Infineon Secora Wallet / Wearable SDK**.  
> **Authoritative API definitions** (method signatures, parameters, response fields): *SECORA Wallet - SDK Integration & API Guide for Android v2.4.7* (referred to below as the **IFX Integration Guide**).  
> **This document does not describe** Linwear’s **proprietary application-layer protocol** between the phone and watch firmware. Phone–watch coordination is handled **inside the Fission payment extension**. Customers must **not** implement related commands or payloads themselves.

**Simplified Chinese:** [CUSTOMER_APP_INTEGRATION_GUIDE_ZH.md](./CUSTOMER_APP_INTEGRATION_GUIDE_ZH.md)

---

## 1. Scope

| In scope | Out of scope |
| --- | --- |
| Delivered AARs, Gradle, runtime requirements | Proprietary AT / bulk-data opcodes and codecs |
| `FissionSdkBleManage` (main BLE; existing Fission customers) | Obligation to ship Demo internal bridge code (e.g. `PayCardProtocol`) |
| `FissionPayManage` (device SE + CDCVM) | Requirement to embed Infineon Demo UI |
| `SecoraWalletSDK` capabilities and Demo wrapper mapping | Watch firmware protocol documentation for customers |

All customer UI is custom. Call chain: **UI → public SDK APIs → cloud / secure element**.

---

## 2. Deliverables and architecture

### 2.1 Bundle layout (this demo repo: `sdk/payment-sdk-2.4.7/`)

Internal builds may use `exports/payment-sdk-2.4.7/`; customers should use the **`sdk/`** tree or AARs shipped with the release. See [sdk/README.md](../sdk/README.md).

| Artifact | Purpose |
| --- | --- |
| `fission/fissionsdk_v2-release-v2.4.7-monolithic.aar` | **Recommended:** Fission + iWearable + Wearable + payment extension |
| `fission/fissionsdk_v2-release-v2.4.7.aar` | Fission payment façade only; combine with `layered/` yourself |
| `layered/secora-wallet-sdk2.4.7.aar` | Cloud provisioning, card management, transaction history |
| `layered/iwearable-2.4.7.jar` + `secora-wearable-sdk2.4.7.aar` | Layered stack with Wallet SDK |

Dependencies and packaging: [PAYMENT_SDK_LAYERED_INTEGRATION_EN.md](./PAYMENT_SDK_LAYERED_INTEGRATION_EN.md).

### 2.2 Logical layers

```text
Customer App UI
    │
    ├─► FissionSdkBleManage        … scan, pair, main BLE link (health/sports share it)
    │
    ├─► FissionPayManage           … payment SE channel, scripts, PPSE, CDCVM (recommended entry)
    │
    └─► SecoraWalletSDK            … HTTPS: login, device registration, digitization, cards, transactions
            ▲
            │  SE access via session from FissionPayManage.connectOverFissionBle()
            └── SecoraWearableSDK (embedded; usually used via FissionPayManage; see IFX §4 for advanced use)
```

---

## 3. Environment and prerequisites

| Item | Notes |
| --- | --- |
| **minSdk** | Delivered AAR **23**; behavior matches legacy Fission if payment APIs are not called |
| **Payment runtime** | **Android 13 (API 33)+**; hide payment entry when `FissionPayManage.isSupported()` is `false` |
| **Permissions** | `BLUETOOTH_CONNECT` (runtime on API 31+) |
| **Backend** | UAT/PERF/PROD from Portal; `OEM_ID`, Cognito, and `BASE_URL_*` must match one environment |
| **Third-party libs** | BouncyCastle, Jackson, commons-codec, security-crypto (Section 4) |

---

## 4. Gradle and dependencies

```gradle
repositories {
    // Copy AARs from sdk/payment-sdk-2.4.7 into app/libs (or point flatDir at sdk); matches this demo app/build.gradle
    flatDir { dirs 'libs', '../pay_wallet/libs' }
}

dependencies {
    // Monolithic: fissionsdk_v2-release-v2.4.7-monolithic (under sdk/payment-sdk-2.4.7/fission/)
    // This demo: fissionsdk_v2-release-v2.4.7 in app/libs + Wallet AAR in pay_wallet/libs
    implementation(name: 'fissionsdk_v2-release-v2.4.7', ext: 'aar')
    implementation(name: 'secora-wallet-sdk2.4.7', ext: 'aar')

    implementation 'org.bouncycastle:bcprov-jdk18on:1.83'
    implementation 'org.bouncycastle:bcpkix-jdk18on:1.83'
    implementation 'com.fasterxml.jackson.core:jackson-databind:2.20.1'
    implementation 'commons-codec:commons-codec:1.20.0'
    implementation 'androidx.security:security-crypto:1.0.0'
}
```

`gradle.properties` (if needed):

```properties
android.jetifier.ignorelist=bcprov-jdk18on,bcpkix-jdk18on
```

---

## 5. Configuration (`assets` / auth)

Copy `pay_wallet/src/main/assets/` from the reference Demo into the customer **app module** and adjust per Portal:

| File | Keys (examples) | Notes |
| --- | --- | --- |
| `config.properties` | `BASE_URL_TOKEN_SERVICE`, `BASE_URL_USER_SERVICE_*`, `OEM_ID`, `OEM_NAME`, `PLAY_INTEGRITY_CLOUD_PROJECT_NUMBER` | IFX §1 SDK URL Configuration |
| `bleParameterConfig.properties` | `BLE_SERVICE_UUID`, `BLE_REQUEST_UUID`, `BLE_RESPONSE_UUID`, etc. | Wallet standalone BLE or validation |
| `cdcvmParameters.properties` | `CDCVM_ENVIRONMENT`, `ALL_PK_CA_*` / `PROD_*` | Wearable SDK / CDCVM |
| `res/raw/amplifyconfiguration.json` | Cognito | Required for Infineon reference login |
| `google-services.json` | FCM | Transaction push, MDES `registerTDS` (IFX §12) |

**Before any Wallet API** (IFX §3.2.1):

```kotlin
PropertiesLoader.loadProperties(applicationContext)
```

For Amplify / Firebase initialization, see Demo `MyApplication.initialize()`. You may merge this into your own `Application`, but **do not skip** properties loading.

---

## 6. Initialization and connection order

```text
1. Application.onCreate
      FissionSdkBleManage.getInstance().initFissionSdk(context)
      PropertiesLoader.loadProperties(context)   // when using Wallet SDK
      // Firebase, Amplify, etc. (IFX §8–§12)

2. User flow: scan / connect watch (existing Fission flow)
      FissionSdkBleManage is connected == true

3. Before payment features
      FissionPayManage.getInstance().connectOverFissionBle(context, callback)
      → FissionPaySession (contains IWearable for SDK use only — not for proprietary protocols)

4. Leaving payment (optional)
      FissionPayManage.getInstance().disconnect(session)
      // Do not disconnect main Fission BLE unless the user unbinds the watch
```

For temporary embedding of Infineon Demo Activities during bring-up, see the IFX guide and Demo `PayWalletHostBridge`. **Production custom UI needs only steps 1–4.**

---

## 7. `FissionPayManage` API usage

**Package:** `com.fission.wear.sdk.v2.pay`  
**Callbacks:** `FissionPayCallback<T>` — `onSuccess` / `onFailure(int code, String message)` run on the **main thread**.  
**Session:** All APIs except connection helpers require a valid `FissionPaySession` from `connect` / `connectOverFissionBle`.

### 7.1 Capability and version

| API | Description |
| --- | --- |
| `getInstance()` | Singleton |
| `isSupported()` | API 33+ and payment module present in the APK |
| `getPaySdkVersion()` | Embedded Wearable SDK version; `""` if unsupported |
| `setConfig(FissionPayConfig)` | Override GATT UUIDs when firmware differs from defaults |

Default GATT (`FissionPayConfig.getDefault()`):

| Field | UUID |
| --- | --- |
| Service | `78133E8A-4157-4929-9F7E-2E7C7C0A8F2E` |
| Request | `78133E8A-4157-4929-9F7E-2E7C7C0A8F2F` |
| Response | `78133E8A-4157-4929-9F7E-2E7C7C0A8F30` |
| CCCD | `00002902-0000-1000-8000-00805f9b34fb` |

### 7.2 Connection and pairing

| API | When to use | Notes |
| --- | --- | --- |
| `connectOverFissionBle(context, callback)` | **Recommended**; main BLE already up | No second `connectGatt`; `disconnect` does not tear down main link |
| `connect(context, device, callback)` | Non-Fission host or A/B testing | If main BLE is up, delegates to `connectOverFissionBle` |
| `disconnect(session)` | Exit payment features | Shared channel: `releaseSharedTransport()` |
| `waitForBond(context, device, timeoutMs, onReady, onFailure)` | After system pairing dialog |
| `removeBond(device)` | Unbind watch |

### 7.3 Secure element info and scripts

| API | When to use | Success payload |
| --- | --- | --- |
| `fetchCplcData(context, session, callback)` | Before `registerPaymentDevice` (SEID) | `CPLCData` |
| `fetchCasdCertificates(context, session, callback)` | Before digitization (backend input) | `CasdCertificates` (MDES/VTS leaf certs) |
| `executeScript(session, jsonBytes, isDeleteScript, clearDefaultCard, callback)` | Backend JSON APDU scripts (install/delete) | `List<ApduExecutionResult>` |
| `setDefaultCard(context, session, appletAid, cardType, otherAids, callback)` | Default payment card (PPSE) | `Boolean` |
| `transceive(session, apdu, callback)` | Advanced: single APDU | `byte[]` response |

### 7.4 CDCVM (device passcode on SE)

| API | When to use |
| --- | --- |
| `readCvmState(context, session, deviceId, callback)` | Show whether passcode is set / locked |
| `onboardDevice(...)` | First-time VerifyDevice / ClaimDevice |
| `setupDevicePasscode(..., passcode, callback)` | First-time set passcode |
| `verifyDevicePasscode(..., passcode, callback)` | Unlock before payment; wrong PIN returns `VerifyPasscodeResult`, not `onFailure` |
| `changeDevicePasscode(..., current, new, callback)` | Change passcode |
| `resetDeviceCvm(...)` | Reset CVM (usually after all cards removed) |

### 7.5 Error codes

| code | Constant | Meaning |
| --- | --- | --- |
| 4001 | `ERR_UNSUPPORTED` | OS below API 33 or no payment module |
| 4002 | `ERR_SESSION_INVALID` | Not connected / main BLE down |
| 4003 | `ERR_EXECUTE_FAILED` | Underlying failure; see `message` |

### 7.6 Example (connect + read CPLC)

```java
if (!FissionPayManage.isSupported()) return;

FissionPayManage pay = FissionPayManage.getInstance();
pay.connectOverFissionBle(context, new FissionPayCallback<FissionPaySession>() {
    @Override
    public void onSuccess(FissionPaySession session) {
        pay.fetchCplcData(context, session, new FissionPayCallback<CPLCData>() {
            @Override public void onSuccess(CPLCData cplc) { /* feed registerPaymentDevice */ }
            @Override public void onFailure(int code, String message) { }
        });
    }
    @Override public void onFailure(int code, String message) { }
});
```

More device-side detail: [PAYMENT_INTEGRATION_EN.md](../PAYMENT_INTEGRATION_EN.md).

---

## 8. `SecoraWalletSDK` API usage

**Entry class:** `com.infineon.secora.wallet.client.operations.middleware.service.SecoraWalletSDK`  
**Style:** Async `UiCallback` (full IFX guide). The reference Demo provides Kotlin **`WalletRepository`** (`suspend` + `WalletSdkResult`) for ViewModels — **reuse method names and call order without using Demo UI**.

**General rules:**

- Call `PropertiesLoader.loadProperties` before any `SecoraWalletSDK.getInstance()` API (IFX §3.2).  
- After login, the SDK stores JWT; sensitive calls need a valid session.  
- `pnoType`: `MDES` / `VTS` / `RUPAY` (must match the card network).  
- Success often uses `statusMessage == "SUCCESS"`; see each API table in the IFX guide.

### 8.1 Authentication and configuration (IFX §3.3)

| Feature | SecoraWalletSDK / WalletRepository | Notes |
| --- | --- | --- |
| Login | `userLogin(context, idToken, fcmToken, challenge?, email, callback)` / `WalletRepository.userLogin` | Cognito/Google `idToken`; `challenge` from `fetchAttestationChallenge` |
| Logout | `userLogout` / `WalletRepository.userLogout` |
| Attestation | `fetchAttestationChallenge` / `WalletRepository.fetchAttestationChallenge` |
| OEM | `saveOEMDetails` / `WalletRepository.saveOEMDetails` |
| Hosted UI theming | `setScreenConfiguration` / `WalletRepository.setScreenConfiguration` |

### 8.2 Device management (IFX §3.4)

| Feature | WalletRepository (Demo) | Main parameters |
| --- | --- | --- |
| Register watch | `registerPaymentDevice` | `seId` (from CPLC), `deviceName`, `wearableDeviceModelId` |
| List devices | `fetchPaymentDevices` | — |
| Remove device | `removePaymentDevice` | `wearableAppInstanceId` |
| Model list | `fetchWearableModels` | — |
| Factory scripts | `fetchSetupScripts` | Factory / preparation |
| Reset | `resetWearableDevice` | Per Portal workflow |
| Factory reset cleanup | `performFactoryResetCleanup` | After factory reset |

Persist **`wearableAppInstanceId`** (`paymentAppInstanceId`) for digitization, card list, and transactions.

### 8.3 Digitization (IFX §3.6–§3.7)

Recommended order (split across your UI as needed):

```text
captureCardDetails          … SDK-hosted capture (do not collect PAN in your own UI)
    → prepareSecureElement
    → checkEligibility
    → fetchPrepSeScripts      … scripts returned → run on SE via FissionPayManage.executeScript
    → fetchAsset              … terms / card art
    → digitizeCard
    → fetchProvisionedData
    → notifyProvisionStatus
```

| WalletRepository | Device bridge |
| --- | --- |
| `fetchPrepSeScripts`, `digitizeCard`, etc. | Script bytes → `FissionPayManage.executeScript` |
| `notifyProvisionStatus` | Then refresh with `fetchProvisionedCards` |

If Portal requires it: `generateAuthenticationCode` → `verifyAuthenticationCode` (IFX §3.6).

### 8.4 Card management (IFX §3.8)

| WalletRepository | Purpose |
| --- | --- |
| `fetchProvisionedCards` | Card list data source |
| `updateCardStatus` | ACTIVE / SUSPENDED / DELETED (may return delete scripts → `executeScript`) |
| `setCardAsDefault` | Portal default card |
| `prepareRedigitizeCard` + `redigitizeCard` | Re-digitization |
| `fetchPendingTasks` + `acknowledgePendingTask` | Push-driven tasks (e.g. delete scripts) |

### 8.5 Transactions (IFX §3.9)

| WalletRepository | Purpose |
| --- | --- |
| `fetchTransactionHistory` | Args: `wearableAppInstanceId`, `digitizationReferenceNumber`, `pnoType`; MDES uses TDS/MTF internally |
| `registerTDS(registrationCode, digitizationReferenceNumber)` | Second segment from silent FCM; required before reliable MDES history |
| `enableTransactionNotification` | Toggle transaction push |

**Custom transaction UI on the phone only:** Bind to `fetchTransactionHistory` (`tokenTransactions` / `transactionDetails`). A phone-only integration stops here.

```kotlin
val result = WalletRepository.fetchTransactionHistory(
    context = appContext,
    wearableAppInstanceId = paymentAppInstanceId,
    digitizationReferenceNumber = drn,
    pnoType = "MDES", // or VTS / RUPAY
)
if (result.isSuccess) {
    val rows = result.response?.tokenTransactions // MDES; VTS uses transactionDetails
} else {
    val msg = result.errorMessage // e.g. No transactions found
}
```

### 8.6 Calling `SecoraWalletSDK` directly (no Repository)

Matches IFX samples:

```kotlin
SecoraWalletSDK.getInstance()?.fetchTransactionHistory(
    context = context,
    wearableAppInstanceId = wearableAppInstanceId,
    digitizationReferenceNumber = digitizationReferenceNumber,
    pnoType = PnoType.MDES,
    callback = object : UiCallback {
        override fun <T> onSuccess(response: T) {
            if (response is FetchTransactionHistoryResponse) { /* update UI */ }
        }
        override fun onError(errorNbr: Int, errorMsg: String) { /* show error */ }
    },
)
```

All other signatures: **IFX Integration Guide §3**. `WalletRepository` maps one-to-one to SDK methods for parameter names and ordering.

### 8.7 FCM (IFX §10–§12)

Integrate Firebase Messaging. In `FirebaseMessagingService`, per IFX §12:

- Card / task refresh → `fetchProvisionedCards` / `fetchPendingTasks`  
- **Transaction Registration Code** → `registerTDS`  
- **Transaction Performed** → notify user and `fetchTransactionHistory`  

Reference: `pay_wallet/.../firebase/FirebaseMessageService.kt` (port logic only; **no** Demo Activities required).

---

## 9. End-to-end flows (API order only)

### 9.1 First-time watch binding

```text
FissionSdkBleManage connect
→ FissionPayManage.connectOverFissionBle
→ fetchCplcData
→ WalletRepository.registerPaymentDevice
→ (optional) fetchSetupScripts + executeScript
```

### 9.2 Add payment card

```text
userLogin (if needed)
→ connectOverFissionBle + fetchCasdCertificates
→ captureCardDetails → … → digitizeCard (full §8.3 sequence)
→ executeScript (per-stage scripts)
→ fetchProvisionedCards (refresh UI)
→ enableTransactionNotification(true) (recommended)
```

### 9.3 View transactions (phone app only)

```text
fetchProvisionedCards → digitizationReferenceNumber
→ fetchTransactionHistory
→ render your list UI
```

### 9.4 Delete card

```text
updateCardStatus(DELETED) or pending task script
→ executeScript(isDeleteScript=true)
→ fetchProvisionedCards
```

---

## 10. Demo reference (no UI dependency)

| Topic | Path |
| --- | --- |
| Wallet cloud API wrapper | `pay_wallet/.../domain/walletsdk/WalletRepository.kt` |
| Global init | `pay_wallet/.../MyApplication.kt` |
| Device SE examples | [PAYMENT_INTEGRATION_EN.md](../PAYMENT_INTEGRATION_EN.md) |
| FCM | `pay_wallet/.../firebase/FirebaseMessageService.kt` |
| Script execution | `pay_wallet/.../domain/wearable/ble/script/ScriptRunner.kt` |

Do **not** ship Demo modules used only for Linwear-internal watch coordination. Customer integration boundary ends at **Sections 7 and 8**.

---

## 11. Acceptance and troubleshooting

| Check | Expected |
| --- | --- |
| `isSupported()` | `true` on API 33+ device |
| `connectOverFissionBle` | Success when main BLE is connected |
| `registerPaymentDevice` | Returns `wearableAppInstanceId` |
| `fetchProvisionedCards` | Cards visible after digitization |
| `fetchTransactionHistory` | MDES needs FCM + `registerTDS`; else empty or `No transactions found` |

| Symptom | Action |
| --- | --- |
| `Wallet SDK not ready` | `PropertiesLoader.loadProperties` not called |
| `ERR_SESSION_INVALID` | Connect Fission BLE before `connectOverFissionBle` |
| Login OK but digitization fails | Align `OEM_ID` and Cognito with `BASE_URL_*` environment |
| MTF `transactions[0]` | No server/TDS data; contact Infineon with DRN and timestamp |

**Log filter:**

```bash
adb logcat -s -wallet- FissionPayManage TransactionFragment | tee wallet-sdk.log
```

---

## 12. Related documents

| Document | Description |
| --- | --- |
| **IFX Integration Guide v2.4.7 (PDF)** | Authoritative signatures and response fields |
| [PAYMENT_INTEGRATION_EN.md](../PAYMENT_INTEGRATION_EN.md) | `FissionPayManage` supplement |
| [PAYMENT_SDK_LAYERED_INTEGRATION_EN.md](./PAYMENT_SDK_LAYERED_INTEGRATION_EN.md) | Layered AARs |
| [PAYMENT_WATCH_SDK_ARCHITECTURE.md](./PAYMENT_WATCH_SDK_ARCHITECTURE.md) | Module roles (no proprietary protocol) |

---

## 13. Revision history

| Date | Version | Notes |
| --- | --- | --- |
| 2025-12-31 | 1.1 EN | English release; mirrors ZH 1.1 (public SDK APIs only) |
| 2025-12-31 | 1.1 ZH | Removed proprietary protocol; expanded API usage |
| 2025-12-31 | 1.0 | Initial ZH draft |

---

**Linwear support:** (OEM: add your external contact details)