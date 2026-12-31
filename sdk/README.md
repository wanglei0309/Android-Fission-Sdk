# SDK 二进制交付（客户 Demo）

本仓库**只提交 AAR/JAR**，不提交 Infineon / Fission SDK 源码。

## payment-sdk-2.4.7

| 路径 | 说明 |
| --- | --- |
| `payment-sdk-2.4.7/layered/` | 分层组件（iWearable、Wearable、BLE、Wallet、NFC） |
| `payment-sdk-2.4.7/fission/` | Fission 支付扩展（分层 aar + 单体 monolithic） |
| `../app/libs/fissionsdk_v2-release-v2.4.7.aar` | 本 Demo 引用的**单体**包 |

## 接入文档

- [docs/CUSTOMER_APP_INTEGRATION_GUIDE_ZH.md](../docs/CUSTOMER_APP_INTEGRATION_GUIDE_ZH.md) · [EN](../docs/CUSTOMER_APP_INTEGRATION_GUIDE_EN.md) — **客户完整集成（推荐）**
- [docs/PAYMENT_SDK_LAYERED_INTEGRATION_ZH.md](../docs/PAYMENT_SDK_LAYERED_INTEGRATION_ZH.md)
- [docs/PAYMENT_SDK_LAYERED_INTEGRATION_EN.md](../docs/PAYMENT_SDK_LAYERED_INTEGRATION_EN.md)
- [PAYMENT_INTEGRATION.md](../PAYMENT_INTEGRATION.md)（`FissionPayManage` API 补充说明）

**应用层协议**（`AT+PIN` / `0701` 等）不在本仓库；联调时向 Linwear 索取最新版协议文档。