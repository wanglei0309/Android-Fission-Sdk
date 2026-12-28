// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
// SPDX-License-Identifier: MIT
package com.infineon.secora.wallet.domain.wearable.ble

import android.app.Activity
import com.infineon.secora.iwearable.IWearable
import com.infineon.secora.wearable.nfc.ScriptExecutionCallback

object WearableSession {
    fun disconnectBle(wearable: IWearable) = wearable.disconnect()

    fun executeNfcOperation(
        activity: Activity,
        operationType: String,
        script: ByteArray?,
        appletInstanceAid: String?,
        cardType: String?,
        callback: ScriptExecutionCallback,
        deleteTargetSeId: String? = null
    ) {
        callback.onError(BluetoothStateManager.hostFissionBleRequiredMessage())
    }
}
