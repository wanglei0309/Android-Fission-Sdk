# SDK 二进制交付（客户 Demo）

本仓库**只提交 AAR/JAR**，不提交 Infineon / Fission SDK 源码。

## payment-sdk-2.4.7

| 路径 | 说明 |
| --- | --- |
| `payment-sdk-2.4.7/layered/` | 分层组件（iWearable、Wearable、BLE、Wallet、NFC） |
| `payment-sdk-2.4.7/fission/` | Fission 支付扩展、宿主包和旧单体包 |
| `payment-sdk-2.4.7/fission/fissionsdk_v2-release-v2.4.7-host.aar` | 本 Demo 使用的宿主包，含 Fission 与 iWearable。pay_wallet 引入厂商 Wearable、BLE 和 Wallet AAR。 |

## 接入文档

- [docs/PAYMENT_SDK_LAYERED_INTEGRATION_ZH.md](../docs/PAYMENT_SDK_LAYERED_INTEGRATION_ZH.md)
- [docs/PAYMENT_SDK_LAYERED_INTEGRATION_EN.md](../docs/PAYMENT_SDK_LAYERED_INTEGRATION_EN.md)
- [PAYMENT_INTEGRATION.md](../PAYMENT_INTEGRATION.md)（API 补充说明）

**应用层协议**（`AT+PIN` / `0701` 等）不在本仓库；联调时向 Linwear 索取最新版协议文档。