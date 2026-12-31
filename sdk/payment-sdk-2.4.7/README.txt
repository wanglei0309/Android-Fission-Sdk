Payment Watch SDK bundle (2.4.7)
================================

layered/  — Infineon-aligned stack (compose dependencies yourself)
fission/  — Linwear Fission SDK + payment façade
  * fissionsdk_v2-release-v2.4.7.aar          — payment APIs only (requires layered Wearable + iWearable)
  * fissionsdk_v2-release-v2.4.7-host.aar — Fission host bundle; add secora-wearable + iwearable from layered/ (not secora-ble)
  * fissionsdk_v2-release-v2.4.7-monolithic.aar — Titan bundle (embeds fissionsdk_v2 + iwearable + secora_wearable + legacy modules)

Docs: docs/CUSTOMER_PAYMENT_MODULE_INTEGRATION_EN.md  (existing Fission app + payment module, custom UI)
      docs/CUSTOMER_PAYMENT_MODULE_INTEGRATION_ZH.md
      docs/CUSTOMER_APP_INTEGRATION_GUIDE_EN.md  (customer app, custom UI)
      docs/CUSTOMER_APP_INTEGRATION_GUIDE_ZH.md
      docs/PAYMENT_SDK_LAYERED_INTEGRATION_EN.md
      docs/PAYMENT_SDK_LAYERED_INTEGRATION_ZH.md
