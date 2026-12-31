# 存量 Fission 客户 — 支付模块集成指南（自研 UI）

> **SDK 版本：** 2.4.7  
> **适用场景：** 客户 **已有自有 App**，且 **已集成 Linwear Fission SDK**（扫描、配对、主 BLE 等）；现需 **升级 Fission SDK**，并 **新增英飞凌 SECORA 支付能力**（云端发卡 + 手表 SE）。  
> **界面：** 支付相关 **全部由客户自研**；**不**依赖 Linwear / 英飞凌提供的 App UI 模块（本仓库 `pay_wallet` **不交付**）。  
> **示例代码：** 本仓库 Demo（`app` 等）仅作 **Fission / Wallet API 用法参考**，客户按需摘录调用顺序，**无需**拷贝整个 Demo 工程。  
> **英飞凌 API 权威：** *SECORA Wallet - SDK Integration & API Guide for Android v2.4.7*（**IFX 集成指南**）。

**English:** [CUSTOMER_PAYMENT_MODULE_INTEGRATION_EN.md](./CUSTOMER_PAYMENT_MODULE_INTEGRATION_EN.md)

---

## 1. 您需要做什么 / 不需要做什么

| 需要 | 不需要 |
| --- | --- |
| 将原有 `fissionsdk_v2` **替换**为带支付扩展的 2.4.7 AAR（见 §3） | 集成本仓库 `:pay_wallet` 或英飞凌 Demo Activity |
| **新增**英飞凌 `secora-wallet-sdk`、`secora-wearable-sdk`、`iwearable`（见 §3） | 依赖 **`secora-ble-sdk`**（第二条 GATT；见 §4） |
| 在自研 UI 中调用 **`FissionSdkBleManage`**（既有）+ **`FissionPayManage`** + **`SecoraWalletSDK`** | 自行实现手机↔手表私有应用层协议（070x 等；由 Fission 支付扩展与固件处理） |
| 配置 `assets`、门户 OEM、Cognito、FCM（§6） | 把 `sendPayCardInfo` 当作「写 SE」接口（§8.3） |

---

## 2. 集成架构（自研 UI）

```text
客户 App（自有 UI）
    │
    ├─► FissionSdkBleManage     … 既有：扫描、连接、运动/健康（无需改签名）
    │
    ├─► FissionPayManage        … 新增：connectOverFissionBle、SE 脚本、CDCVM、PPSE
    │
    └─► SecoraWalletSDK         … 新增：登录、开卡、卡管理、交易（HTTPS）
            │
            └── 云端下发的脚本 → FissionPayManage.executeScript(...)
```

**BLE：** 支付 SE 走 **与主业务同一条 Fission GATT**（`connectOverFissionBle`）。客户 **不要** 再 `implementation secora-ble-sdk` 并对同一手表 `connectGatt`。

---

## 3. 依赖清单（Gradle）

产物目录：`sdk/payment-sdk-2.4.7/`（`fission/` + `layered/`）。说明：[README.txt](../sdk/payment-sdk-2.4.7/README.txt)。

### 3.1 必须依赖

| 组件 | 文件 | 说明 |
| --- | --- | --- |
| **Linwear Fission（升级版）** | `fissionsdk_v2-release-v2.4.7-*.aar` | 见 §3.2 三选一，**替换**原 Fission AAR |
| **英飞凌 iWearable** | `iwearable-2.4.7.jar` | 传输契约（monolithic 已内嵌则可不再单独引） |
| **英飞凌 Wearable** | `secora-wearable-sdk2.4.7.aar` | SE / APDU / CDCVM |
| **英飞凌 Wallet** | `secora-wallet-sdk2.4.7.aar` | 云端发卡与卡管理（需要支付发卡时） |

### 3.2 Fission AAR 三选一（在「已集成 Fission」基础上替换）

| 形态 | 文件 | 适合 |
| --- | --- | --- |
| **A. 单体** | `fissionsdk_v2-release-v2.4.7-monolithic.aar` | 希望 **一次替换**、最少 Gradle 变更 |
| **B. Host + 分层** | `fissionsdk_v2-release-v2.4.7-host.aar` + layered Wearable/jar | 希望 **英飞凌 AAR 单独升级** |
| **C. 瘦门面 + 分层** | `fissionsdk_v2-release-v2.4.7.aar`（~2.2MB）+ layered 全套 | 与英飞凌门户版本 **严格对齐** |

### 3.3 明确不依赖

| 组件 | 原因 |
| --- | --- |
| **`secora-ble-sdk2.4.7.aar`** | 英飞凌独立 BLE 参考栈；Fission 宿主使用 **`connectOverFissionBle`** 即可 |
| **本仓库 `pay_wallet` 模块** | 英飞凌 Wallet **界面** Demo，非 SDK 交付物 |

### 3.4 Gradle 示例

**仓库：**

```gradle
repositories {
    flatDir {
        dirs 'libs/payment-sdk-2.4.7/fission', 'libs/payment-sdk-2.4.7/layered'
    }
}
```

**形态 A（单体，改动最小）：**

```gradle
dependencies {
    // 在原 fissionsdk_v2 依赖处替换为：
    implementation(name: 'fissionsdk_v2-release-v2.4.7-monolithic', ext: 'aar')

    implementation(name: 'secora-wallet-sdk2.4.7', ext: 'aar')

    implementation 'org.bouncycastle:bcprov-jdk18on:1.83'
    implementation 'org.bouncycastle:bcpkix-jdk18on:1.83'
    implementation 'com.fasterxml.jackson.core:jackson-databind:2.20.1'
    implementation 'commons-codec:commons-codec:1.20.0'
    implementation 'androidx.security:security-crypto:1.0.0'
}
```

**形态 B（Host + 英飞凌可独立升版）：**

```gradle
dependencies {
    implementation(name: 'fissionsdk_v2-release-v2.4.7-host', ext: 'aar')
    implementation(name: 'iwearable-2.4.7', ext: 'jar')
    implementation(name: 'secora-wearable-sdk2.4.7', ext: 'aar')
    implementation(name: 'secora-wallet-sdk2.4.7', ext: 'aar')
    // 同上 BouncyCastle / Jackson …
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
# gradle.properties（按需）
android.jetifier.ignorelist=bcprov-jdk18on,bcpkix-jdk18on
```

---

## 4. 升级 Fission 时的兼容性

| 项目 | 说明 |
| --- | --- |
| **原有 `FissionSdkBleManage` 等 API** | 无破坏性变更；**不调用** `com.fission.wear.sdk.v2.pay.*` 时行为与升级前一致 |
| **aar `minSdk`** | 仍为 **23** |
| **支付功能** | 仅 **API 33+** 设备可用；入口用 `FissionPayManage.isSupported()` 控制 |
| **若曾用英飞凌旧包名** | `com.infineon.secora.wearable.protocolapi.IAsyncProtocol` → `com.infineon.secora.iwearable.IWearable` |
| **会话** | 使用 `FissionPaySession.getWearable()`；`getProtocol()` 已弃用 |

**升级检查表：**

1. 替换 Fission AAR + 增加 §3.1 英飞凌与第三方库。  
2. 合并/新增 `assets` 与 Firebase（§6）。  
3. 支付入口增加 `isSupported()`。  
4. 在自研流程中接入 `connectOverFissionBle` 与 Wallet API（§7–§9）。  
5. 全量回归：原 Fission 连接/运动健康 + 支付发路径。

---

## 5. 英飞凌组件单独升级（可选策略）

客户若采用 **形态 B/C**，可在门户允许范围内 **单独替换** `secora-wallet-sdk` 或 `secora-wearable` + `iwearable`，并做云端或 SE 回归。

**需向 Linwear 索取新 Fission 包** 当：发行说明标明 `iwearable` / 共享 GATT / 固件支付协议变更，且当前 Fission 版本不兼容新版 Wearable。

**采用 monolithic（形态 A）** 时，Wearable 副本随 Fission 包走，英飞凌独立升版不便，适合希望 **最少维护组合** 的客户。

---

## 6. 配置（`assets` / 认证）

从本仓库 **示例** 复制到客户 **app 模块** 后按 Portal 修改（路径参考 `pay_wallet/src/main/assets/`，**不必**依赖 `pay_wallet` 模块）：

| 文件 | 说明 |
| --- | --- |
| `config.properties` | `BASE_URL_*`、`OEM_ID`、`OEM_NAME` 等 |
| `cdcvmParameters.properties` | CDCVM |
| `bleParameterConfig.properties` | 辅助配置；**共享 GATT 以 `FissionPayConfig` 为准** |
| `res/raw/amplifyconfiguration.json` | Cognito（若使用英飞凌登录流） |
| `google-services.json` | FCM、`registerTDS` |

**任意 Wallet API 之前：**

```kotlin
PropertiesLoader.loadProperties(applicationContext)
```

Amplify / Firebase 初始化可参考 Demo `MyApplication.initialize()` 的逻辑，合并进客户 `Application`。

---

## 7. 运行顺序（与既有 Fission 衔接）

```text
Application.onCreate
    → FissionSdkBleManage.getInstance().initFissionSdk(context)   // 既有
    → PropertiesLoader.loadProperties(context)                      // 新增：用 Wallet 时

用户操作（客户自有 UI）
    → 扫描 / 连接手表（既有 Fission 流程）
    → FissionSdkBleManage 已连接

进入支付能力（客户自有 UI）
    → FissionPayManage.connectOverFissionBle(context, callback)
    → 使用 FissionPaySession 调用 SE / 脚本 API

离开支付模块
    → FissionPayManage.disconnect(session)
    → 勿因此断开主 BLE（除非用户解绑）
```

**默认支付 GATT**（`FissionPayConfig.getDefault()`）：Service `78133E8A-4157-4929-9F7E-2E7C7C0A8F2E`；固件不同则 `setConfig(...)`。

---

## 8. API 分工与常见误区

### 8.1 Linwear：`FissionPayManage`（`com.fission.wear.sdk.v2.pay`）

| 分类 | 代表 API |
| --- | --- |
| 探测 | `isSupported()`、`getPaySdkVersion()`、`setConfig` |
| 连接 | **`connectOverFissionBle`**（推荐）、`disconnect` |
| SE / 开卡脚本 | `fetchCplcData`、`fetchCasdCertificates`、**`executeScript`**、`setDefaultCard`、`transceive` |
| CDCVM | `readCvmState`、`setupDevicePasscode`、`verifyDevicePasscode`、`changeDevicePasscode`、`resetDeviceCvm` |

错误码：`4001` 不支持 / `4002` 会话无效 / `4003` 执行失败。

```java
FissionPayManage pay = FissionPayManage.getInstance();
pay.connectOverFissionBle(context, new FissionPayCallback<FissionPaySession>() {
    @Override public void onSuccess(FissionPaySession session) {
        pay.fetchCplcData(context, session, /* CPLC → seId for Wallet */);
    }
    @Override public void onFailure(int code, String message) { }
});
```

### 8.2 英飞凌：`SecoraWalletSDK`

云端发卡、卡状态、交易历史等 — 方法签名见 **IFX §3**。客户自研 UI 直接调 `SecoraWalletSDK`；**调用顺序**可参考本仓库 `pay_wallet/.../WalletRepository.kt`（**仅参考**，非 UI 依赖）。

**设备注册：**

```text
connectOverFissionBle → fetchCplcData → registerPaymentDevice(seId, …)
```

**开卡（逻辑顺序，界面自研）：**

```text
userLogin → connectOverFissionBle → fetchCasdCertificates（按需）
→ prepareSecureElement → checkEligibility
→ fetchPrepSeScripts → FissionPayManage.executeScript（各阶段）
→ digitizeCard → notifyProvisionStatus → fetchProvisionedCards
```

采卡：按门户要求使用 IFX / SDK 提供的 **`captureCardDetails`**（SDK 内采卡组件），或 IFX 允许的方案；**PAN 勿自行明文处理**。

### 8.3 误区：`sendPayCardInfo` 不是写 SE

`FissionSdkBleManage.sendPayCardInfo(byte[])` 用于 **0701 手表应用层**（同步手表侧卡列表展示），**不是**向 Secure Element Provisioning 卡数据。

**写 SE：** 使用 Wallet 返回的脚本 + **`FissionPayManage.executeScript(session, …)`**。

---

## 9. 端到端流程（客户 UI 自行分步）

| 流程 | API 链 |
| --- | --- |
| 首次绑定支付 | 主 BLE 连接 → `connectOverFissionBle` → `fetchCplcData` → `registerPaymentDevice` |
| 添加支付卡 | 登录 → `connectOverFissionBle` → 开卡云端序列（§8.2）→ `executeScript` |
| 卡列表 / 删卡 | `fetchProvisionedCards` / `updateCardStatus` + 删卡脚本 `executeScript` |
| 交易列表（仅手机） | `fetchTransactionHistory`；MDES 需 FCM + `registerTDS` |

FCM 处理逻辑可参考：`pay_wallet/.../firebase/FirebaseMessageService.kt`（**参考代码**）。

---

## 10. 验收与日志

| 检查项 | 预期 |
| --- | --- |
| 升级后原 Fission 功能 | 与升级前一致 |
| `isSupported()` | API 33+ 为 true |
| `connectOverFissionBle` | 主 BLE 已连时成功 |
| `registerPaymentDevice` | 返回 `wearableAppInstanceId` |
| 开卡后 `fetchProvisionedCards` | 门户可见卡 |

```bash
adb logcat -s FissionPayManage FissionSdkBleManage -wallet-
```

---

## 11. 本仓库参考代码（非交付）

| 参考内容 | 路径 |
| --- | --- |
| Wallet API 调用顺序 | `pay_wallet/.../domain/walletsdk/WalletRepository.kt` |
| 脚本执行 | `pay_wallet/.../domain/wearable/ble/script/ScriptRunner.kt` |
| `assets` / 全局初始化 | `pay_wallet/.../MyApplication.kt`、`src/main/assets/` |
| Fission 宿主侧示例（含内嵌 Wallet 联调，**量产自研 UI 可忽略**） | `app/.../pay/PayWalletHostBridge.java`、`PayHostFssBridge.java` |

架构说明：[PAYMENT_WATCH_SDK_ARCHITECTURE.md](./PAYMENT_WATCH_SDK_ARCHITECTURE.md)  
`FissionPayManage` 补充：[PAYMENT_INTEGRATION.md](../PAYMENT_INTEGRATION.md)

---

## 12. 修订记录

| 日期 | 版本 | 说明 |
| --- | --- | --- |
| 2025-12-31 | 1.0 | 存量 Fission 客户：升级 + 英飞凌支付模块；自研 UI；不依赖 secora-ble / pay_wallet |

---

**Linwear 技术支持：**（请 OEM 填写对外联系方式）