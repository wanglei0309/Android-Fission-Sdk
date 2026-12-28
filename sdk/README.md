# Fission / Payment SDK 交付目录

## payment-sdk-2.4.7

由 `Android-Fission` 仓库 `scripts/package-payment-sdk.ps1` 生成后同步至此。

| 路径 | 说明 |
| --- | --- |
| `payment-sdk-2.4.7/layered/` | 英飞凌分层 AAR（iWearable / Wearable / BLE / Wallet / NFC） |
| `payment-sdk-2.4.7/fission/` | `fissionsdk_v2-release-v2.4.7.aar`（分层组合）与 `-monolithic.aar`（单体） |
| `../app/libs/fissionsdk_v2-release-v2.4.7.aar` | 本 Demo 使用的**单体**包（与 `-monolithic` 同内容） |

接入说明：

- 中文：[docs/PAYMENT_SDK_LAYERED_INTEGRATION_ZH.md](../docs/PAYMENT_SDK_LAYERED_INTEGRATION_ZH.md)
- English：[docs/PAYMENT_SDK_LAYERED_INTEGRATION_EN.md](../docs/PAYMENT_SDK_LAYERED_INTEGRATION_EN.md)
- 详细 API：[PAYMENT_INTEGRATION.md](../PAYMENT_INTEGRATION.md)