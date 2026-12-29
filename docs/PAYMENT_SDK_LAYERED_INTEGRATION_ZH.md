# Payment Watch SDK 分层接入指引（新增支付能力）

> **版本：** 2.4.7（与英飞凌 *Payment Watch SDK Architecture Overview* 分层一致）  
> **产物目录：** 本 Demo 仓库 [`sdk/payment-sdk-2.4.7/`](../sdk/payment-sdk-2.4.7/)（仅二进制，无 SDK 源码）  
> **架构说明：** [PAYMENT_WATCH_SDK_ARCHITECTURE.md](./PAYMENT_WATCH_SDK_ARCHITECTURE.md)  
> **应用层协议（手表 UI）：** **不在本仓库**；联调时向 Linwear 索取《支付卡片应用层协议》最新版（如 LA66Pro V1.4）

本文只说明**在已集成 Fission SDK 的宿主 App 上新增支付能力**所需步骤。未接入支付的代码路径、API 签名与 `minSdk 23` **保持不变**。

---

## 1. 分层架构与 AAR 对应关系

```
┌─────────────────────────────────────────────────────────────┐
│ 宿主 App（Titan / 客户）                                     │
│  · 扫描配对连接（FissionSdkBleManage）                        │
│  · 可选：英飞凌 Wallet UI 模块（:pay_wallet，不随 SDK 强交付） │
└─────────────────────────────────────────────────────────────┘
         │                    │                    │
         ▼                    ▼                    ▼
┌──────────────┐    ┌──────────────────┐   ┌─────────────────────┐
│ Wallet SDK   │    │ Wearable SDK     │   │ Fission SDK（支付门面）│
│ 发卡后端/UI  │    │ SE / APDU / CDCVM│   │ connectOverFissionBle│
└──────────────┘    └────────┬─────────┘   │ AT+PIN / 0701 桥接   │
                             │              └──────────┬──────────┘
                             ▼                         │
                    ┌─────────────────┐               │
                    │ iWearable API   │◄──────────────┘
                    │ transceive 契约  │   IOdmSharedLink
                    └────────┬────────┘
                             │
              ┌──────────────┴──────────────┐
              ▼                             ▼
     ┌─────────────────┐         ┌─────────────────┐
     │ BLE SDK（可选）  │         │ Fission 主 GATT │
     │ 独立 connect()  │         │ 共享 GATT（推荐） │
     └─────────────────┘         └─────────────────┘
```

| 层级 | 职责 | 交付 AAR / JAR（`layered/`） |
| --- | --- | --- |
| **iWearable** | `connect` / `disconnect` / `transceive`；ODM 扩展 `IOdmSharedLink` | `iwearable-2.4.7.jar` |
| **Wearable SDK** | 组 APDU、脚本、CDCVM、PPSE；**不**直连 GATT | `secora-wearable-sdk2.4.7.aar`（依赖 jar） |
| **BLE SDK** | 英飞凌独立 GATT 参考实现；**Titan 支付路径不使用** | `secora-ble-sdk2.4.7.aar` |
| **Wallet SDK** | 云端发卡中间件（二进制）；完整开卡 demo 需要 | `secora-wallet-sdk2.4.7.aar` |
| **NFC SDK** | 可选 NFC 联调 | `secora-nfc-sdk2.4.7.aar` |
| **Fission 支付扩展** | `FissionPayManage`、共享链路、主 BLE 上的 `070x` | 见下文「两种集成形态」 |

**两种集成形态**

| 形态 | 适用客户 | 依赖 |
| --- | --- | --- |
| **本演示项目（Titan）** | Fission 主 BLE + 共享 GATT | `fission/fissionsdk_v2-release-v2.4.7-host.aar` + `layered/secora-wearable-sdk2.4.7.aar` + `secora-wallet-sdk2.4.7.aar`。**不**依赖 `secora-ble-sdk`；iWearable 由宿主 Fission 包提供。 |
| **A. 单体包（旧版）** | 已用 `bundle_core` 的客户，一次替换 aar | `fission/fissionsdk_v2-release-v2.4.7-monolithic.aar`（内嵌 `iwearable` + `secora_wearable` + 原 Fission 模块） |
| **B. 分层组合** | 需与英飞凌组件版本独立升级 | `layered/*` + `fission/fissionsdk_v2-release-v2.4.7.aar` |

---

## 2. 与存量版本的兼容性（必读）

| 项目 | 说明 |
| --- | --- |
| **原有 Fission API** | 无破坏性签名变更；不调用支付相关类则行为与旧版一致 |
| **aar `minSdk`** | 仍为 **23** |
| **支付运行期** | **Android 13（API 33）及以上**；`FissionPayManage.isSupported()` 为 `false` 时隐藏入口即可 |
| **传输 API 迁移（2.3.x 起）** | `com.infineon.secora.wearable.protocolapi.IAsyncProtocol` → `com.infineon.secora.iwearable.IWearable` / `IAsyncProtocol` |
| **Session** | `FissionPaySession.getProtocol()` 仍可用但已弃用，请用 **`getWearable()`** |
| **CDCVM** | 对外方法名保持兼容门面；内部对齐 `getCvmState` / `setupPasscode` / `verifyPasscode` / `changePasscode` / `resetWearable` |

---

## 3. Gradle 依赖（分层形态 B）

```gradle
repositories {
    flatDir { dirs 'libs/payment-sdk-2.4.7/layered', 'libs/payment-sdk-2.4.7/fission' }
}

dependencies {
    // 英飞凌栈（顺序：jar → wearable → 可选 ble / wallet）
    implementation(name: 'iwearable-2.4.7', ext: 'jar')
    implementation(name: 'secora-wearable-sdk2.4.7', ext: 'aar')
  // implementation(name: 'secora-ble-sdk2.4.7', ext: 'aar')  // 仅 connect() 独立 GATT 时需要
  // implementation(name: 'secora-wallet-sdk2.4.7', ext: 'aar') // 自建 UI 时可不要；用 demo 钱包时需要

    // Linwear：在原有 fissionsdk_v2 位置换成带支付扩展的 aar
    implementation(name: 'fissionsdk_v2-release-v2.4.7', ext: 'aar')

    // 支付栈运行期依赖（交付 aar 不内嵌，避免与宿主冲突）
    implementation 'org.bouncycastle:bcprov-jdk18on:1.83'
    implementation 'org.bouncycastle:bcpkix-jdk18on:1.83'
    implementation 'com.fasterxml.jackson.core:jackson-databind:2.20.1'
    implementation 'commons-codec:commons-codec:1.20.0'
    implementation 'androidx.security:security-crypto:1.0.0'
}

android {
    packaging {
        resources { excludes += 'META-INF/versions/9/OSGI-INF/MANIFEST.MF' }
    }
}
```

**单体形态 A：** 仅 `implementation(name: 'fissionsdk_v2-release-v2.4.7-monolithic', ext: 'aar')` + 上表第三方库；**无需**再单独引用 `iwearable` / `secora-wearable`（已 embed）。

**权限：** `BLUETOOTH_CONNECT`（API 31+ 运行时申请）。支付 aar 清单已声明。

---

## 4. 新增能力一：设备侧 SECORA（iWearable 路径）

### 4.1 连接（推荐共享 GATT）

```java
if (!FissionPayManage.isSupported()) return;

FissionPayManage pay = FissionPayManage.getInstance();
// 前提：FissionSdkBleManage 已连接手表
pay.connectOverFissionBle(context, new FissionPayCallback<FissionPaySession>() {
    @Override public void onSuccess(FissionPaySession session) {
        IWearable wearable = session.getWearable();
        // 将 wearable 交给自建开卡逻辑或 Wallet SDK 适配层
    }
    @Override public void onFailure(int code, String message) { }
});
```

| API | 说明 |
| --- | --- |
| `connectOverFissionBle()` | **推荐** — 与运动/健康共用 Fission RxBLE，无第二次 GATT |
| `connect(device)` | 使用 `secora-ble-sdk` 独立连接（非 Fission 宿主或对比调试） |
| `disconnect(session)` | 仅释放 SECORA 监听；**不断**主 BLE |
| `IOdmSharedLink.releaseSharedTransport()` | 退出支付页时释放共享传输；主链路保持 |

### 4.2 设备侧开卡 / 管卡（摘要）

| API | 用途 |
| --- | --- |
| `fetchCplcData` / `fetchCasdCertificates` | 开卡入参 |
| `executeScript` | 后端 JSON APDU 脚本 |
| `setDefaultCard` | PPSE 默认卡（含 Titan SE `6700` 回退） |
| `readCvmState` / `setupDevicePasscode` / `verifyDevicePasscode` / `changeDevicePasscode` / `resetDeviceCvm` | CDCVM |

错误码：`ERR_UNSUPPORTED(4001)` / `ERR_SESSION_INVALID(4002)` / `ERR_EXECUTE_FAILED(4003)`。

---

## 5. 新增能力二：手表应用层同步（主 BLE 通道）

与 iWearable **分离**：卡包展示、添卡等待页、PIN、交易同步走 Fission **AT / 大数据**，不由 `transceive` 承载。

### 5.1 宿主需实现的监听

```java
FissionSdkBleManage.getInstance().addCmdResultListener(new FissionAtCmdResultListener() {
    @Override public void onPayPin(String fields) { /* 转 PayCardProtocol.onWatchPin */ }
    @Override public void onPaySetDefault(String fields) { /* 转 PayCardProtocol */ }
    @Override public void resetDevice() { /* AT+RES：清 PIN 同步，勿回推旧 PIN:1 */ }
    // … 原有 sendSuccess / fssSuccess 等保持不变
});

FissionSdkBleManage.getInstance().addCmdResultListener(new FissionBigDataCmdResultListener() {
    @Override public void onPayCardResult(String cmdId, Object data) { /* 8701/8702/8703 ACK */ }
});
```

### 5.2 宿主下发接口（`FissionSdkBleManage`）

| 方法 | 协议 |
| --- | --- |
| `sendPayCardInfo(byte[] body)` | `0701` 卡列表 |
| `sendPayCardTxn(byte[] body)` | `0703` 交易 |
| `sendPayCardClear()` | 清卡表大数据 |
| 已有 `sendFss(...)` / ICP | `AT+FSS`、`AT+ICP` |

应用层编解码与 SE 联动由宿主实现；本 Demo 在 `app` 模块提供 **`PayHostFssBridge`** 等**示例桥接**（非协议/SDK 源码交付物）。

### 5.3 LA66Pro / V1.4 增量（相对 V1.2）

| 能力 | 要点 |
| --- | --- |
| `AT+PIN:4,old,new` | 手表改密 → App `changePasscode` → `AT+PIN:4,new,r` |
| 弱 PIN | `1111` / `1234` / `4321` 等；下发 `PIN:1` 前拦截 |
| `0701` **`freeze`** | 门户 Suspended → `freeze=1`；须 V1.4 固件 |
| 恢复出厂 | `resetDevice()` 回调里清除手表 PIN 同步，**不得**再 `PIN:1` 推旧口令 |
| 开卡顺序 | SE 成功 → `0701`（含昵称）→ 等 `8701` → `AT+FSS:63,1` 关等待页 |

---

## 6. 新增能力三：与英飞凌 Wallet UI 共存（Host 模式）

仅供参考集成方式；**不要求**所有客户集成 `:pay_wallet`。

1. 主 BLE 连接成功后：`BluetoothStateManager.registerHostProtocol(wearable, mac, seId)`（demo：`PayWalletHostBridge.prepareSharedSecoraChannel()`）。  
2. 启动钱包时带 `PayExternalLaunch` extras，**跳过**钱包内二次 GATT。  
3. 退出钱包：`releaseSharedTransport()`；宿主 `onDestroy` **不要** `disconnectBle()`。

---

## 7. 产物校验

本 Demo 已附带 `sdk/payment-sdk-2.4.7/`。清单见其中 `README.txt`。

**校验单体 aar 含支付模块：** 解压 `classes.jar`，应存在 `com/fission/wear/sdk/v2/pay/FissionPayManage` 与 `com/infineon/secora/wearable`，以及 `assets/PPSE-01.json`。

---

## 8. 升级检查表（自无支付 / v2.1.45 升级）

1. 替换 aar（单体或分层），补第三节第三方依赖。  
2. 全局搜索 `IAsyncProtocol` 包名，改为 `com.infineon.secora.iwearable`。  
3. 支付入口增加 `isSupported()` 判断。  
4. 若做手表卡包 UI：实现第五节 AT/大数据监听并对接 `PayCardProtocol`（或自研等价逻辑）。  
5. LA66Pro 统一 PIN：按 V1.4 实现 `PIN:4` / `freeze` / 恢复出厂清 PIN。  

更细的 API 表与 FAQ 见 [PAYMENT_INTEGRATION.md](../PAYMENT_INTEGRATION.md)、[SDK_CHANGELOG.md](../SDK_CHANGELOG.md)。