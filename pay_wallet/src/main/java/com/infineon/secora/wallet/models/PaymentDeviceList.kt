// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: PaymentDeviceList.kt is the data model for one payment device (wearable) entry in the device list,
 * holding its SE ID, names, model, status and image.
 **/
package com.infineon.secora.wallet.models

import android.graphics.Bitmap

data class PaymentDeviceList(
    var seId: String? = null,
    var wearableAppInstanceId: String? = null,
    var deviceModel: String? = null,
    var walletAppInstanceId: String? = null,
    var deviceName: String? = null,
    var status: String? = null,
    var wearableDeviceModelId: String? = null,
    var data: Bitmap? = null,
    var isDeviceAccessible: Boolean = true,
    var codeChallenge: String? = null
)
