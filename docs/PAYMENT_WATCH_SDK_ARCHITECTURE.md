# Payment Watch SDK 架构概览（Linwear / Titan 对齐）

依据 Infineon *Payment Watch SDK Architecture Overview*（2026-12）与仓库实现整理。

## 角色与模块

| 组件 | 提供方 | 职责 |
| --- | --- | --- |
| **Titan 宿主 App** | 客户 | 扫描/配对/连接手表（**Fission SDK**）；集成 Wallet SDK + Wearable SDK；把 Fission 实现的 `IWearable` 注入 Wearable SDK |
| **Wallet SDK** (`pay_wallet`) | Infineon | 云端发卡、卡片 UI、MDES/VTS/RuPay 等业务 |
| **Wearable SDK** (`secora_wearable`) | Infineon | 构建 SE APDU、CDCVM、解码状态字；**不**直连 BLE |
| **iWearable** (`iwearable`) | Infineon | 共享连接与 APDU 收发抽象：`connect` / `disconnect` / `transceive` / `remove` / `isConnected` |
| **Fission SDK** (`fissionsdk_v2`) | Linwear | 实现 `IOdmSharedLink`（`RxBleSecoraProtocol`）：在已有 Fission GATT 上传输 SECORA 帧 |
| **BLE SDK** (`secora_ble`) | Infineon（源码模块） | 独立 GATT 参考实现；**Titan 支付路径不使用**（仅纯 Wallet 单机联调） |

## 数据路径（SE 收发）

```
Wearable SDK 组 APDU
    → IWearable.transceive (Fission: RxBleSecoraProtocol)
    → 手表固件 → 安全元件
    → 响应字节回 Wearable SDK（含 SW）
```

超时或断链由传输层上报；命令序列与 SW 解释由 Wearable SDK 决定。

## 应用层协议（与 iWearable 分离）

手表展示、FSS 开关、`AT+ICP` / `AT+PIN`、大数据 `0701`/`0702` 等走 **Fission 主 BLE 命令通道**，由 `PayCardProtocol` + `PayHostFssSync` + 宿主 `PayHostFssBridge` 对接。详见：

- `docs/LA66Pro_Pay_App_Handoff.md`
- 协议增补 V1.2（微信交付包中的《支付卡片应用层协议》）

## 推荐集成（LA66 / Titan）

1. `FissionSdkBleManage` 连接手表  
2. `FissionPayManage.connectOverFissionBle()` → `RxBleSecoraProtocol`  
3. `BluetoothStateManager.registerHostProtocol(wearable, mac, seId)`（demo：`PayWalletHostBridge`）  
4. `PayHostFssBridge.register()` 注册 FSS / 0701 传输  
5. 进入 `pay_wallet` UI 时带 `PayExternalLaunch` extras；宿主模式下 `BluetoothStateManager.connectBleDevice` **禁止** `SecoraBleSDK` 二次 GATT，仅复用已注册的 `IOdmSharedLink`  
6. 退出支付页：`releaseSharedTransport()`，主 BLE 保持  

更细的 API 与 Gradle 模块说明见 `docs/PAYMENT_SDK_LAYERED_INTEGRATION_ZH.md`、`PAYMENT_INTEGRATION.md`、`docs/INFINEON_SDK_2_3_2_UPGRADE.md`。  
分层 AAR 打包：`scripts/package-payment-sdk.ps1` → `exports/payment-sdk-2.4.7/`。

## 仓库模块映射

```
app (Titan demo)
 ├── fissionsdk_v2   … IWearable / 支付 SE API
 ├── pay_wallet      … Wallet UI + BluetoothStateManager
 ├── iwearable       … 接口
 ├── secora_wearable … Wearable SDK
 └── secora_ble      … 可选独立 BLE（宿主模式不走路径）
```

## 开卡与手表展示顺序（LA66Pro）

1. SE 脚本 + 云端 `notify-provision` 成功  
2. 用户命名后下发 **0701**（含昵称），等待 **8701**  
3. 再发 **AT+FSS:63,1** 关闭手表添卡等待页  

用户取消添卡发 **62,0**（与 **64,1** 失败区分）。