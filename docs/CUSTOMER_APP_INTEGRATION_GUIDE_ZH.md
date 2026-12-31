# SECORA 支付手表 — 客户 App 集成指南（自研 UI · 公开 SDK API）

> **存量 Fission 客户（升级 + 新增支付）：** 请以 **[CUSTOMER_PAYMENT_MODULE_INTEGRATION_ZH.md](./CUSTOMER_PAYMENT_MODULE_INTEGRATION_ZH.md)** 为主文档。下文保留 API 细表供查阅。

> **SDK 版本：** 2.4.7  
> **读者：** 在自有 App 中实现**全部界面**，仅通过 **Linwear Fission SDK** 与 **英飞凌 Secora Wallet / Wearable SDK** 的**公开 API** 完成支付能力。  
> **英飞凌权威定义（方法签名、参数、响应字段）：** *SECORA Wallet - SDK Integration & API Guide for Android v2.4.7*（下文简称 **IFX 集成指南**）。  
> **本文不描述** Linwear 与手表固件之间的**私有应用层协议**；手机与手表的业务协同由 **Fission 支付扩展在 SDK 内部完成**，客户**无需**也**不应**自行实现相关命令或报文。

**English:** [CUSTOMER_APP_INTEGRATION_GUIDE_EN.md](./CUSTOMER_APP_INTEGRATION_GUIDE_EN.md)

---

## 1. 文档范围

| 包含 | 不包含 |
| --- | --- |
| 交付 AAR、Gradle、运行环境 | 私有 AT/大数据命令字及编解码 |
| `FissionSdkBleManage`（主 BLE，存量客户已有） | `PayCardProtocol` 等 Demo 内部桥接源码的交付义务 |
| `FissionPayManage`（设备 SE + CDCVM） | 要求客户集成英飞凌 Demo 自带 UI |
| `SecoraWalletSDK` 业务能力与 Demo 封装对照 | 手表固件联调协议文档 |

客户 UI 全部自研；调用关系：**UI → SDK 公开 API → 云端 / 安全单元**。

---

## 2. 交付物与架构

### 2.1 打包目录（本 Demo 仓库 `sdk/payment-sdk-2.4.7/`）

内部工程打包路径可能为 `exports/payment-sdk-2.4.7/`；客户以交付包内 **`sdk/`** 或随 release 附带的 AAR 目录为准。详见 [sdk/README.md](../sdk/README.md)。

| 产物 | 用途 |
| --- | --- |
| `fission/fissionsdk_v2-release-v2.4.7-monolithic.aar` | **推荐**：Fission + iWearable + Wearable + 支付扩展 |
| `fission/fissionsdk_v2-release-v2.4.7.aar` | 仅 Fission 支付门面，需自行组合 `layered/` |
| `layered/secora-wallet-sdk2.4.7.aar` | 云端发卡、卡管理、交易查询 |
| `layered/iwearable-2.4.7.jar` + `secora-wearable-sdk2.4.7.aar` | 分层集成时与 Wallet 配合 |

依赖与打包见 [PAYMENT_SDK_LAYERED_INTEGRATION_ZH.md](./PAYMENT_SDK_LAYERED_INTEGRATION_ZH.md)。

### 2.2 逻辑分层

```text
客户 App UI
    │
    ├─► FissionSdkBleManage        … 扫描、配对、主 BLE 连接（运动/健康同链路）
    │
    ├─► FissionPayManage           … 支付 SE 通道、脚本、PPSE、CDCVM（推荐入口）
    │
    └─► SecoraWalletSDK            … HTTPS：登录、设备注册、开卡、卡管理、交易历史
            ▲
            │  通过 FissionPayManage.connectOverFissionBle() 得到的会话访问 SE
            └── SecoraWearableSDK（内嵌，一般由 FissionPayManage 调用，高级场景可读 IFX §4）
```

---

## 3. 环境与集成前置

| 项 | 说明 |
| --- | --- |
| **minSdk** | 交付 AAR **23**；未调用支付 API 时与旧版 Fission 行为一致 |
| **支付能力** | **Android 13（API 33）+**；`FissionPayManage.isSupported()` 为 `false` 时应隐藏支付入口 |
| **权限** | `BLUETOOTH_CONNECT`（API 31+ 运行时申请） |
| **后端环境** | Portal 提供的 UAT/PERF/PROD；`OEM_ID`、Cognito、`BASE_URL_*` 必须同一环境 |
| **第三方库** | BouncyCastle、Jackson、commons-codec、security-crypto（见第 4 节） |

---

## 4. Gradle 与依赖

```gradle
repositories {
    // 将 sdk/payment-sdk-2.4.7 下 AAR 拷入 app/libs（或指向 sdk 子目录），与本 Demo app/build.gradle 一致
    flatDir { dirs 'libs', '../pay_wallet/libs' }
}

dependencies {
    // 单体：fissionsdk_v2-release-v2.4.7-monolithic（见 sdk/payment-sdk-2.4.7/fission/）
    // 本 Demo 使用：fissionsdk_v2-release-v2.4.7（app/libs）+ pay_wallet/libs 内 Wallet AAR
    implementation(name: 'fissionsdk_v2-release-v2.4.7', ext: 'aar')
    implementation(name: 'secora-wallet-sdk2.4.7', ext: 'aar')

    implementation 'org.bouncycastle:bcprov-jdk18on:1.83'
    implementation 'org.bouncycastle:bcpkix-jdk18on:1.83'
    implementation 'com.fasterxml.jackson.core:jackson-databind:2.20.1'
    implementation 'commons-codec:commons-codec:1.20.0'
    implementation 'androidx.security:security-crypto:1.0.0'
}
```

`gradle.properties`（按需）：

```properties
android.jetifier.ignorelist=bcprov-jdk18on,bcpkix-jdk18on
```

---

## 5. 配置（`assets` / 认证）

复制 Demo 中 `pay_wallet/src/main/assets/` 到客户 **app 模块**，按 Portal 修改：

| 文件 | 键（示例） | 说明 |
| --- | --- | --- |
| `config.properties` | `BASE_URL_TOKEN_SERVICE`、`BASE_URL_USER_SERVICE_*`、`OEM_ID`、`OEM_NAME`、`PLAY_INTEGRITY_CLOUD_PROJECT_NUMBER` | IFX §1「SDK URL Configuration」 |
| `bleParameterConfig.properties` | `BLE_SERVICE_UUID`、`BLE_REQUEST_UUID`、`BLE_RESPONSE_UUID` 等 | Wallet 独立 BLE 或校验用 |
| `cdcvmParameters.properties` | `CDCVM_ENVIRONMENT`、`ALL_PK_CA_*` / `PROD_*` | Wearable SDK / CDCVM |
| `res/raw/amplifyconfiguration.json` | Cognito | 使用英飞凌参考登录时必填 |
| `google-services.json` | FCM | 交易推送、MDES `registerTDS`（IFX §12） |

**任意 Wallet API 之前**必须执行（IFX §3.2.1）：

```kotlin
PropertiesLoader.loadProperties(applicationContext)
```

Amplify / Firebase 初始化方式见 Demo `MyApplication.initialize()`；客户可并入自有 `Application`，但**不可跳过** Properties 加载。

---

## 6. 初始化与连接顺序

```text
1. Application.onCreate
      FissionSdkBleManage.getInstance().initFissionSdk(context)
      PropertiesLoader.loadProperties(context)   // 若用 Wallet SDK
      // Firebase、Amplify 等（见 IFX §8–§12）

2. 用户操作：扫描 / 连接手表（既有 Fission 流程）
      FissionSdkBleManage 已连接 == true

3. 进入支付相关功能前
      FissionPayManage.getInstance().connectOverFissionBle(context, callback)
      → 得到 FissionPaySession（内含 IWearable，勿用于私有协议，仅配合下方 API）

4. 退出支付页（可选）
      FissionPayManage.getInstance().disconnect(session)
      // 不要断开 Fission 主 BLE，除非用户解绑
```

主机模式若临时嵌入英飞凌 Demo Activity 联调，见 IFX 与 Demo `PayWalletHostBridge`；**量产自研 UI 只需第 1–4 步**。

---

## 7. `FissionPayManage` API 使用说明

**包名：** `com.fission.wear.sdk.v2.pay`  
**回调：** `FissionPayCallback<T>`，`onSuccess` / `onFailure(int code, String message)` 均在**主线程**。  
**会话：** 除连接类 API 外，均需有效的 `FissionPaySession`（来自 `connect` / `connectOverFissionBle`）。

### 7.1 能力与版本

| API | 说明 |
| --- | --- |
| `getInstance()` | 单例 |
| `isSupported()` | API 33+ 且包内含支付模块 |
| `getPaySdkVersion()` | 内嵌 Wearable SDK 版本；不支持时 `""` |
| `setConfig(FissionPayConfig)` | 固件 GATT UUID 与默认不一致时覆盖 |

默认 GATT（`FissionPayConfig.getDefault()`）：

| 字段 | UUID |
| --- | --- |
| Service | `78133E8A-4157-4929-9F7E-2E7C7C0A8F2E` |
| Request | `78133E8A-4157-4929-9F7E-2E7C7C0A8F2F` |
| Response | `78133E8A-4157-4929-9F7E-2E7C7C0A8F30` |
| CCCD | `00002902-0000-1000-8000-00805f9b34fb` |

### 7.2 连接与配对

| API | 何时调用 | 要点 |
| --- | --- | --- |
| `connectOverFissionBle(context, callback)` | **推荐**；主 BLE 已连接 | 不第二次 `connectGatt`；`disconnect` 不断主链路 |
| `connect(context, device, callback)` | 非 Fission 宿主或对比测试 | 若主 BLE 已连，内部会转 `connectOverFissionBle` |
| `disconnect(session)` | 离开支付功能 | 共享通道时 `releaseSharedTransport()` |
| `waitForBond(context, device, timeoutMs, onReady, onFailure)` | 配对弹窗后等待 |
| `removeBond(device)` | 解绑手表 |

### 7.3 安全单元信息与脚本

| API | 何时调用 | 成功结果 |
| --- | --- | --- |
| `fetchCplcData(context, session, callback)` | 注册支付设备前读 SEID | `CPLCData` |
| `fetchCasdCertificates(context, session, callback)` | 开卡前提交后端 | `CasdCertificates`（MDES/VTS 叶证书） |
| `executeScript(session, jsonBytes, isDeleteScript, clearDefaultCard, callback)` | 后端下发 Install/Delete 等 JSON APDU 脚本 | `List<ApduExecutionResult>` |
| `setDefaultCard(context, session, appletAid, cardType, otherAids, callback)` | 设置默认支付卡（PPSE） | `Boolean` |
| `transceive(session, apdu, callback)` | 高级：单条 APDU | `byte[]` 响应 |

### 7.4 CDCVM（设备支付密码，SE 侧）

| API | 何时调用 |
| --- | --- |
| `readCvmState(context, session, deviceId, callback)` | 展示「是否已设密 / 是否锁定」 |
| `onboardDevice(...)` | 首次纳管 VerifyDevice / ClaimDevice |
| `setupDevicePasscode(..., passcode, callback)` | 首次设密 |
| `verifyDevicePasscode(..., passcode, callback)` | 支付前解锁；错密走 `VerifyPasscodeResult`，非 `onFailure` |
| `changeDevicePasscode(..., current, new, callback)` | 改密 |
| `resetDeviceCvm(...)` | 重置 CVM（通常需先删净卡） |

### 7.5 错误码

| code | 常量 | 含义 |
| --- | --- | --- |
| 4001 | `ERR_UNSUPPORTED` | 系统 &lt; API 33 或无支付模块 |
| 4002 | `ERR_SESSION_INVALID` | 未 `connect` / 主 BLE 未连 |
| 4003 | `ERR_EXECUTE_FAILED` | 底层异常，`message` 为原因 |

### 7.6 代码示例（连接 + 读 CPLC）

```java
if (!FissionPayManage.isSupported()) return;

FissionPayManage pay = FissionPayManage.getInstance();
pay.connectOverFissionBle(context, new FissionPayCallback<FissionPaySession>() {
    @Override
    public void onSuccess(FissionPaySession session) {
        pay.fetchCplcData(context, session, new FissionPayCallback<CPLCData>() {
            @Override public void onSuccess(CPLCData cplc) { /* 用于 registerPaymentDevice */ }
            @Override public void onFailure(int code, String message) { }
        });
    }
    @Override public void onFailure(int code, String message) { }
});
```

更完整的设备侧说明见 [PAYMENT_INTEGRATION.md](../PAYMENT_INTEGRATION.md)。

---

## 8. `SecoraWalletSDK` API 使用说明

**入口类：** `com.infineon.secora.wallet.client.operations.middleware.service.SecoraWalletSDK`  
**调用风格：** 异步 `UiCallback`（IFX 全文）；Demo 提供 Kotlin **`WalletRepository`**（`suspend` + `WalletSdkResult`）便于在 ViewModel 中使用——**客户可照搬 Repository 方法签名与调用顺序，无需使用 Demo UI**。

**通用约定：**

- 先 `PropertiesLoader.loadProperties`，再 `SecoraWalletSDK.getInstance()` 的各 API（IFX §3.2）。  
- 登录后 SDK 持久化 JWT；敏感操作需有效会话。  
- `pnoType`：`MDES` / `VTS` / `RUPAY`（与卡组织一致）。  
- 成功响应常见 `statusMessage == "SUCCESS"`；具体以 IFX 各 API 响应表为准。

### 8.1 认证与配置（IFX §3.3）

| 业务 | SecoraWalletSDK / WalletRepository | 说明 |
| --- | --- | --- |
| 登录 | `userLogin(context, idToken, fcmToken, challenge?, email, callback)` / `WalletRepository.userLogin` | Cognito/Google 等 `idToken`；`challenge` 来自 `fetchAttestationChallenge` |
| 登出 | `userLogout` / `WalletRepository.userLogout` |
|  attestation | `fetchAttestationChallenge` / `WalletRepository.fetchAttestationChallenge` |
| OEM | `saveOEMDetails` / `WalletRepository.saveOEMDetails` |
| Hosted UI 主题 | `setScreenConfiguration` / `WalletRepository.setScreenConfiguration` |

### 8.2 设备管理（IFX §3.4）

| 业务 | WalletRepository（Demo） | 主要参数 |
| --- | --- | --- |
| 注册手表 | `registerPaymentDevice` | `seId`（来自 CPLC）、`deviceName`、`wearableDeviceModelId` |
| 设备列表 | `fetchPaymentDevices` | — |
| 移除设备 | `removePaymentDevice` | `wearableAppInstanceId` |
| 型号列表 | `fetchWearableModels` | — |
| 出厂脚本 | `fetchSetupScripts` | 工厂/准备阶段 |
| 重置 | `resetWearableDevice` | 按门户流程 |
| 出厂清理 | `performFactoryResetCleanup` | 恢复出厂后 |

持久化 **`wearableAppInstanceId`**（`paymentAppInstanceId`）供后续开卡、查卡、交易使用。

### 8.3 开卡 / 数字化（IFX §3.6–§3.7）

推荐顺序（客户 UI 分步呈现即可）：

```text
captureCardDetails          … SDK Hosted 采卡 UI（客户不自己做 PAN 输入）
    → prepareSecureElement
    → checkEligibility
    → fetchPrepSeScripts      … 返回脚本 → 用 FissionPayManage.executeScript 在 SE 执行
    → fetchAsset              … 条款/卡面
    → digitizeCard
    → fetchProvisionedData
    → notifyProvisionStatus
```

| WalletRepository 方法 | 与设备侧衔接 |
| --- | --- |
| `fetchPrepSeScripts` / `digitizeCard` 等 | 脚本字节交给 `FissionPayManage.executeScript` |
| `notifyProvisionStatus` | 云端状态闭环后再刷新 `fetchProvisionedCards` |

激活码流程（若门户要求）：`generateAuthenticationCode` → `verifyAuthenticationCode`（IFX §3.6）。

### 8.4 卡管理（IFX §3.8）

| WalletRepository | 用途 |
| --- | --- |
| `fetchProvisionedCards` | 卡列表数据源 |
| `updateCardStatus` | ACTIVE / SUSPENDED / DELETED（可能返回删卡脚本 → `executeScript`） |
| `setCardAsDefault` | 门户默认卡 |
| `prepareRedigitizeCard` + `redigitizeCard` | 重新数字化 |
| `fetchPendingTasks` + `acknowledgePendingTask` | 推送触发的待办（删卡脚本等） |

### 8.5 交易（IFX §3.9）

| WalletRepository | 用途 |
| --- | --- |
| `fetchTransactionHistory` | 参数：`wearableAppInstanceId`、`digitizationReferenceNumber`、`pnoType`；MDES 内部走 TDS/MTF |
| `registerTDS(registrationCode, digitizationReferenceNumber)` | FCM 静默码第二段；须在查 MDES 历史前完成 |
| `enableTransactionNotification` | 是否接收交易推送 |

**客户自研交易列表 UI：** 仅依赖 `fetchTransactionHistory` 的响应体（`tokenTransactions` / `transactionDetails`），与手表展示无关的集成**只做到手机 App 即可**。

```kotlin
val result = WalletRepository.fetchTransactionHistory(
    context = appContext,
    wearableAppInstanceId = paymentAppInstanceId,
    digitizationReferenceNumber = drn,
    pnoType = "MDES", // 或 VTS / RUPAY
)
if (result.isSuccess) {
    val rows = result.response?.tokenTransactions // MDES；VTS 用 transactionDetails
} else {
    val msg = result.errorMessage // 如 No transactions found
}
```

### 8.6 直接调用 `SecoraWalletSDK`（Java / 不用 Repository 时）

与 IFX 示例一致：

```kotlin
SecoraWalletSDK.getInstance()?.fetchTransactionHistory(
    context = context,
    wearableAppInstanceId = wearableAppInstanceId,
    digitizationReferenceNumber = digitizationReferenceNumber,
    pnoType = PnoType.MDES,
    callback = object : UiCallback {
        override fun <T> onSuccess(response: T) {
            if (response is FetchTransactionHistoryResponse) { /* 刷新 UI */ }
        }
        override fun onError(errorNbr: Int, errorMsg: String) { /* 提示用户 */ }
    },
)
```

其余 API 签名以 **IFX 集成指南 §3** 为准；`WalletRepository` 与 SDK 方法一一对应，可作为参数名与顺序的参考实现。

### 8.7 FCM（IFX §10–§12）

客户需集成 Firebase Messaging，在 `FirebaseMessagingService` 中按 IFX §12 处理：

- 卡状态 / 待办刷新 → `fetchProvisionedCards` / `fetchPendingTasks`  
- **Transaction Registration Code** → `registerTDS`  
- **Transaction Performed** → 通知用户并 `fetchTransactionHistory`  

Demo 参考：`pay_wallet/.../firebase/FirebaseMessageService.kt`（逻辑可移植，**不必**引入 Demo Activity）。

---

## 9. 端到端业务流程（仅 API 顺序）

### 9.1 首次绑定手表

```text
FissionSdkBleManage 连接
→ FissionPayManage.connectOverFissionBle
→ fetchCplcData
→ WalletRepository.registerPaymentDevice
→（按需）fetchSetupScripts + executeScript
```

### 9.2 添加支付卡

```text
userLogin（若未登录）
→ connectOverFissionBle + fetchCasdCertificates
→ captureCardDetails → … → digitizeCard（§8.3 全序列）
→ executeScript（各阶段脚本）
→ fetchProvisionedCards 刷新 UI
→ enableTransactionNotification(true)（建议）
```

### 9.3 查看交易（仅手机 App）

```text
fetchProvisionedCards 取得 digitizationReferenceNumber
→ fetchTransactionHistory
→ 渲染客户自有列表
```

### 9.4 删卡

```text
updateCardStatus(DELETED) 或待办脚本
→ executeScript(isDeleteScript=true)
→ fetchProvisionedCards
```

---

## 10. Demo 参考（无 UI 依赖）

| 用途 | 路径 |
| --- | --- |
| Wallet 云 API 封装 | `pay_wallet/.../domain/walletsdk/WalletRepository.kt` |
| 全局初始化 | `pay_wallet/.../MyApplication.kt` |
| 设备 SE 调用示例 | `PAYMENT_INTEGRATION.md` |
| FCM | `pay_wallet/.../firebase/FirebaseMessageService.kt` |
| 脚本执行 | `pay_wallet/.../domain/wearable/ble/script/ScriptRunner.kt` |

**不要**将 Demo 中仅用于 Linwear 内部手表协同的模块作为客户交付物；客户集成边界到 **第 7、8 节 API** 为止。

---

## 11. 联调验收与常见问题

| 检查项 | 预期 |
| --- | --- |
| `isSupported()` | 真机 API 33+ 为 true |
| `connectOverFissionBle` | 主 BLE 已连时成功 |
| `registerPaymentDevice` | 返回 `wearableAppInstanceId` |
| `fetchProvisionedCards` | 开卡后能看到卡 |
| `fetchTransactionHistory` | MDES 需 FCM+`registerTDS`；否则可能空或 `No transactions found` |

| 现象 | 处理 |
| --- | --- |
| `Wallet SDK not ready` | 未执行 `PropertiesLoader.loadProperties` |
| `ERR_SESSION_INVALID` | 先连 Fission BLE 再 `connectOverFissionBle` |
| 登录成功但发卡失败 | 检查 `OEM_ID` 与 Cognito 环境是否与 `BASE_URL_*` 一致 |
| MTF `transactions[0]` | 服务端/TDS 无数据，联系英飞凌查 DRN 与时间窗 |

**日志过滤：**

```bash
adb logcat -s -wallet- FissionPayManage TransactionFragment | tee wallet-sdk.log
```

---

## 12. 相关文档

| 文档 | 说明 |
| --- | --- |
| **IFX v2.4.7 集成指南 PDF** | API 签名与响应字段权威来源 |
| [PAYMENT_INTEGRATION.md](../PAYMENT_INTEGRATION.md) | `FissionPayManage` 补充说明 |
| [PAYMENT_SDK_LAYERED_INTEGRATION_ZH.md](./PAYMENT_SDK_LAYERED_INTEGRATION_ZH.md) | 分层 AAR |
| [PAYMENT_WATCH_SDK_ARCHITECTURE.md](./PAYMENT_WATCH_SDK_ARCHITECTURE.md) | 模块职责（不涉及私有协议） |

---

## 13. 修订记录

| 日期 | 版本 | 说明 |
| --- | --- | --- |
| 2025-12-31 | 1.1 | 移除私有协议与桥接交付要求；补充 FissionPayManage / Wallet API 使用说明 |
| 2025-12-31 | 1.0 | 初版 |

---

**Linwear 技术支持：**（请 OEM 填写对外联系方式）