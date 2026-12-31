# 文档说明（客户 Demo 工程）

**Android-Fission-Doc** 仅用于演示如何在宿主 App 中**引用 SDK 二进制（AAR）**完成接入，**不包含**：

- 支付/Wearable SDK **源码**（在内部工程维护）  
- 《支付卡片应用层协议》等 **协议全文**（由项目/SE 联调时**另行交付**）

本目录下文档均为**对外接入指引**（分层依赖、Gradle、`FissionPayManage`、公开 SDK API）。  

| 文档 | 说明 |
| --- | --- |
| [CUSTOMER_APP_INTEGRATION_GUIDE_ZH.md](./CUSTOMER_APP_INTEGRATION_GUIDE_ZH.md) | **客户完整集成（中文）** — 自研 UI、`FissionPayManage` + `SecoraWalletSDK` |
| [CUSTOMER_APP_INTEGRATION_GUIDE_EN.md](./CUSTOMER_APP_INTEGRATION_GUIDE_EN.md) | **Customer integration (English)** — same scope |
| [PAYMENT_SDK_LAYERED_INTEGRATION_ZH.md](./PAYMENT_SDK_LAYERED_INTEGRATION_ZH.md) | 分层 AAR 与 Gradle |
| [PAYMENT_SDK_LAYERED_INTEGRATION_EN.md](./PAYMENT_SDK_LAYERED_INTEGRATION_EN.md) | Layered stack (EN) |
| [PAYMENT_WATCH_SDK_ARCHITECTURE.md](./PAYMENT_WATCH_SDK_ARCHITECTURE.md) | 模块架构概览 |

SDK 产物见 [`../sdk/`](../sdk/README.md)。