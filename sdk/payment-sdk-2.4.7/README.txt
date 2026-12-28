Payment Watch SDK bundle (2.4.7)
================================

layered/  — Infineon-aligned stack (compose dependencies yourself)
fission/  — Linwear Fission SDK + payment façade
  * fissionsdk_v2-release-v2.4.7.aar          — payment APIs only (requires layered Wearable + iWearable)
  * fissionsdk_v2-release-v2.4.7-host.aar — Fission host bundle; add the vendor Wearable and BLE AARs from layered/
  * fissionsdk_v2-release-v2.4.7-monolithic.aar — Titan bundle (embeds fissionsdk_v2 + iwearable + secora_wearable + legacy modules)

Docs: docs/PAYMENT_SDK_LAYERED_INTEGRATION_ZH.md
      docs/PAYMENT_SDK_LAYERED_INTEGRATION_EN.md
