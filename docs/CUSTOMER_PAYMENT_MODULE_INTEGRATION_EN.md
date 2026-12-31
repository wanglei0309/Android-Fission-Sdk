# Existing Fission Customers — Payment Module Integration (Custom UI)

> **SDK version:** 2.4.7  
> **Scenario:** You already have your **own app** with the **Linwear Fission SDK** integrated (scan, pair, primary BLE, etc.). You now need to **upgrade the Fission SDK** and **add Infineon SECORA payment** (cloud issuance + watch SE).  
> **UI:** All payment screens are **built by you**. You do **not** use Linwear or Infineon app UI modules (the `pay_wallet` module in this repo is **not** part of the delivery).  
> **Sample code:** The demo app (`app`, etc.) in this repository is **reference only** for Fission / Wallet API usage. Copy call sequences as needed; you do **not** need to fork the whole demo project.  
> **Infineon API authority:** *SECORA Wallet - SDK Integration & API Guide for Android v2.4.7* (**IFX Integration Guide**).

**简体中文:** [CUSTOMER_PAYMENT_MODULE_INTEGRATION_ZH.md](./CUSTOMER_PAYMENT_MODULE_INTEGRATION_ZH.md)

---

## 1. What you need vs what you do not

| Required | Not required |
| --- | --- |
| **Replace** your existing `fissionsdk_v2` with a payment-enabled **2.4.7** AAR (§3) | Integrate this repo’s `:pay_wallet` or Infineon demo Activities |
| **Add** Infineon `secora-wallet-sdk`, `secora-wearable-sdk`, and `iwearable` (§3) | Depend on **`secora-ble-sdk`** (second GATT; §4) |
| Call **`FissionSdkBleManage`** (existing) + **`FissionPayManage`** + **`SecoraWalletSDK`** from your UI | Implement proprietary phone↔watch app-layer protocol (070x, etc.; handled by Fission payment extension + firmware) |
| Configure `assets`, portal OEM, Cognito, FCM (§6) | Use `sendPayCardInfo` as the “write to SE” API (§8.3) |

---

## 2. Architecture (custom UI)

```text
Your app (your UI)
    │
    ├─► FissionSdkBleManage     … existing: scan, connect, sports/health (same APIs)
    │
    ├─► FissionPayManage        … new: connectOverFissionBle, SE scripts, CDCVM, PPSE
    │
    └─► SecoraWalletSDK         … new: login, issuance, card management, transactions (HTTPS)
            │
            └── scripts from cloud → FissionPayManage.executeScript(...)
```

**BLE:** Payment SE traffic uses the **same Fission GATT** as your main link (`connectOverFissionBle`). Do **not** add `implementation secora-ble-sdk` and `connectGatt` on the same watch.

---

## 3. Dependencies (Gradle)

Bundle root: `sdk/payment-sdk-2.4.7/` (`fission/` + `layered/`). See [README.txt](../sdk/payment-sdk-2.4.7/README.txt).

### 3.1 Required

| Component | Artifact | Notes |
| --- | --- | --- |
| **Linwear Fission (upgraded)** | `fissionsdk_v2-release-v2.4.7-*.aar` | Pick one of §3.2; **replaces** your current Fission AAR |
| **Infineon iWearable** | `iwearable-2.4.7.jar` | Transport contract (skip if monolithic embeds it) |
| **Infineon Wearable** | `secora-wearable-sdk2.4.7.aar` | SE / APDU / CDCVM |
| **Infineon Wallet** | `secora-wallet-sdk2.4.7.aar` | Cloud issuance and card management (when you need payments) |

### 3.2 Choose one Fission AAR (replace in place)

| Option | Artifacts | Best for |
| --- | --- | --- |
| **A. Monolithic** | `fissionsdk_v2-release-v2.4.7-monolithic.aar` | **Single swap**, minimal Gradle churn |
| **B. Host + layered** | `fissionsdk_v2-release-v2.4.7-host.aar` + Wearable + jar | **Upgrade Infineon AARs independently** |
| **C. Slim façade + layered** | `fissionsdk_v2-release-v2.4.7.aar` (~2.2 MB) + full `layered/` | Stay **aligned with Infineon portal** versions |

### 3.3 Explicitly excluded

| Component | Reason |
| --- | --- |
| **`secora-ble-sdk2.4.7.aar`** | Infineon standalone BLE reference; Fission hosts use **`connectOverFissionBle`** |
| **`pay_wallet` in this repo** | Infineon Wallet **UI** demo, not an SDK deliverable |

### 3.4 Gradle samples

**Repositories:**

```gradle
repositories {
    flatDir {
        dirs 'libs/payment-sdk-2.4.7/fission', 'libs/payment-sdk-2.4.7/layered'
    }
}
```

**Option A (monolithic, smallest change):**

```gradle
dependencies {
    // Replace your existing fissionsdk_v2 dependency with:
    implementation(name: 'fissionsdk_v2-release-v2.4.7-monolithic', ext: 'aar')

    implementation(name: 'secora-wallet-sdk2.4.7', ext: 'aar')

    implementation 'org.bouncycastle:bcprov-jdk18on:1.83'
    implementation 'org.bouncycastle:bcpkix-jdk18on:1.83'
    implementation 'com.fasterxml.jackson.core:jackson-databind:2.20.1'
    implementation 'commons-codec:commons-codec:1.20.0'
    implementation 'androidx.security:security-crypto:1.0.0'
}
```

**Option B (host + independently versioned Infineon stack):**

```gradle
dependencies {
    implementation(name: 'fissionsdk_v2-release-v2.4.7-host', ext: 'aar')
    implementation(name: 'iwearable-2.4.7', ext: 'jar')
    implementation(name: 'secora-wearable-sdk2.4.7', ext: 'aar')
    implementation(name: 'secora-wallet-sdk2.4.7', ext: 'aar')
    // Same BouncyCastle / Jackson as above …
}
```

```gradle
android {
    packaging {
        resources { excludes += 'META-INF/versions/9/OSGI-INF/MANIFEST.MF' }
    }
}
```

```properties
# gradle.properties (optional)
android.jetifier.ignorelist=bcprov-jdk18on,bcpkix-jdk18on
```

---

## 4. Compatibility when upgrading Fission

| Topic | Detail |
| --- | --- |
| **Existing `FissionSdkBleManage` APIs** | No breaking changes; if you do **not** call `com.fission.wear.sdk.v2.pay.*`, behavior matches pre-upgrade |
| **aar `minSdk`** | Still **23** |
| **Payment at runtime** | **API 33+** only; gate entry with `FissionPayManage.isSupported()` |
| **Legacy Infineon packages** | `com.infineon.secora.wearable.protocolapi.IAsyncProtocol` → `com.infineon.secora.iwearable.IWearable` |
| **Session** | Use `FissionPaySession.getWearable()`; `getProtocol()` is deprecated |

**Upgrade checklist:**

1. Replace Fission AAR and add Infineon + third-party libs (§3.1).  
2. Merge or add `assets` and Firebase (§6).  
3. Gate payment entry with `isSupported()`.  
4. Wire `connectOverFissionBle` and Wallet APIs into your flows (§7–§9).  
5. Regression: existing Fission connect + health/sports + payment paths.

---

## 5. Upgrading Infineon artifacts separately (optional)

With **options B or C**, you may **replace** `secora-wallet-sdk` or `secora-wearable` + `iwearable` within portal release notes, then regression-test cloud or SE flows.

**Request a matching Fission build from Linwear** when release notes require a new `iwearable`, shared GATT, or firmware payment protocol that your current Fission build does not support.

With **monolithic (option A)**, Wearable is bundled inside Fission; independent Infineon bumps are harder—best for **lowest maintenance** of the combination.

---

## 6. Configuration (`assets` / auth)

Copy **samples** from this repo into your **app** module and edit per portal (paths under `pay_wallet/src/main/assets/`; you do **not** need the `pay_wallet` module):

| File | Purpose |
| --- | --- |
| `config.properties` | `BASE_URL_*`, `OEM_ID`, `OEM_NAME`, etc. |
| `cdcvmParameters.properties` | CDCVM |
| `bleParameterConfig.properties` | Auxiliary; **shared GATT uses `FissionPayConfig`** |
| `res/raw/amplifyconfiguration.json` | Cognito (if using Infineon login flow) |
| `google-services.json` | FCM, `registerTDS` |

**Before any Wallet API:**

```kotlin
PropertiesLoader.loadProperties(applicationContext)
```

You may merge Amplify / Firebase setup from demo `MyApplication.initialize()` into your `Application`.

---

## 7. Runtime order (with existing Fission)

```text
Application.onCreate
    → FissionSdkBleManage.getInstance().initFissionSdk(context)   // existing
    → PropertiesLoader.loadProperties(context)                      // new when using Wallet

User flow (your UI)
    → scan / connect watch (existing Fission)
    → FissionSdkBleManage connected

Enter payment (your UI)
    → FissionPayManage.connectOverFissionBle(context, callback)
    → use FissionPaySession for SE / script APIs

Leave payment
    → FissionPayManage.disconnect(session)
    → do not tear down primary BLE unless the user unbinds
```

**Default payment GATT** (`FissionPayConfig.getDefault()`): Service `78133E8A-4157-4929-9F7E-2E7C7C0A8F2E`; use `setConfig(...)` if firmware differs.

---

## 8. API split and common mistakes

### 8.1 Linwear: `FissionPayManage` (`com.fission.wear.sdk.v2.pay`)

| Category | APIs |
| --- | --- |
| Probe | `isSupported()`, `getPaySdkVersion()`, `setConfig` |
| Connect | **`connectOverFissionBle`** (recommended), `disconnect` |
| SE / issuance scripts | `fetchCplcData`, `fetchCasdCertificates`, **`executeScript`**, `setDefaultCard`, `transceive` |
| CDCVM | `readCvmState`, `setupDevicePasscode`, `verifyDevicePasscode`, `changeDevicePasscode`, `resetDeviceCvm` |

Error codes: `4001` unsupported / `4002` invalid session / `4003` execution failed.

```java
FissionPayManage pay = FissionPayManage.getInstance();
pay.connectOverFissionBle(context, new FissionPayCallback<FissionPaySession>() {
    @Override public void onSuccess(FissionPaySession session) {
        pay.fetchCplcData(context, session, /* CPLC → seId for Wallet */);
    }
    @Override public void onFailure(int code, String message) { }
});
```

### 8.2 Infineon: `SecoraWalletSDK`

Cloud issuance, card state, transaction history, etc.—signatures in **IFX §3**. Call `SecoraWalletSDK` directly from your UI. For **call order**, see `pay_wallet/.../WalletRepository.kt` in this repo (**reference only**, not a UI dependency).

**Device registration:**

```text
connectOverFissionBle → fetchCplcData → registerPaymentDevice(seId, …)
```

**Add card (logical order; your screens):**

```text
userLogin → connectOverFissionBle → fetchCasdCertificates (as needed)
→ prepareSecureElement → checkEligibility
→ fetchPrepSeScripts → FissionPayManage.executeScript (each stage)
→ digitizeCard → notifyProvisionStatus → fetchProvisionedCards
```

Card capture: use **`captureCardDetails`** per portal / IFX (SDK-hosted capture), or an IFX-approved path. **Do not handle PAN in plaintext in your own UI.**

### 8.3 Mistake: `sendPayCardInfo` is not SE provisioning

`FissionSdkBleManage.sendPayCardInfo(byte[])` sends **0701 watch app-layer** data (sync card **list display on the watch**). It does **not** provision card data into the Secure Element.

**Provision SE:** scripts from Wallet + **`FissionPayManage.executeScript(session, …)`**.

---

## 9. End-to-end flows (your UI steps)

| Flow | API chain |
| --- | --- |
| First-time payment bind | Primary BLE connected → `connectOverFissionBle` → `fetchCplcData` → `registerPaymentDevice` |
| Add payment card | Login → `connectOverFissionBle` → cloud issuance sequence (§8.2) → `executeScript` |
| Card list / delete | `fetchProvisionedCards` / `updateCardStatus` + delete scripts via `executeScript` |
| Transactions (phone only) | `fetchTransactionHistory`; MDES needs FCM + `registerTDS` |

FCM handling reference: `pay_wallet/.../firebase/FirebaseMessageService.kt` (**sample only**).

---

## 10. Acceptance and logging

| Check | Expected |
| --- | --- |
| Fission features after upgrade | Same as before upgrade |
| `isSupported()` | `true` on API 33+ devices |
| `connectOverFissionBle` | Succeeds when primary BLE is connected |
| `registerPaymentDevice` | Returns `wearableAppInstanceId` |
| `fetchProvisionedCards` after issuance | Card visible in portal |

```bash
adb logcat -s FissionPayManage FissionSdkBleManage -wallet-
```

---

## 11. Sample code in this repo (not delivered)

| Topic | Path |
| --- | --- |
| Wallet API call order | `pay_wallet/.../domain/walletsdk/WalletRepository.kt` |
| Script execution | `pay_wallet/.../domain/wearable/ble/script/ScriptRunner.kt` |
| `assets` / global init | `pay_wallet/.../MyApplication.kt`, `src/main/assets/` |
| Fission host samples (embedded Wallet demo; **ignore for custom UI production**) | `app/.../pay/PayWalletHostBridge.java`, `PayHostFssBridge.java` |

Architecture: [PAYMENT_WATCH_SDK_ARCHITECTURE.md](./PAYMENT_WATCH_SDK_ARCHITECTURE.md)  
`FissionPayManage` notes: [PAYMENT_INTEGRATION.md](../PAYMENT_INTEGRATION.md)

---

## 12. Revision history

| Date | Version | Notes |
| --- | --- | --- |
| 2025-12-31 | 1.0 | Existing Fission customers: upgrade + Infineon payment module; custom UI; no secora-ble / pay_wallet |

---

**Linwear support:** (OEM: add external contact details)