// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet.watch

import android.content.Context
import com.infineon.secora.wallet.PayCardProtocol
import com.infineon.secora.wallet.PayHostFssSync
import com.infineon.secora.wallet.cdcvm.CdcvmApi
import com.infineon.secora.wallet.cdcvm.CdcvmOutcome
import com.infineon.secora.wallet.domain.wearable.ble.BluetoothStateManager
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** BLE 连上后按需下发 `AT+PIN:1`（协议 4.1 LA66Pro）。 */
object WatchPinBleSync {

    private val logger = getApplicationLogger("WatchPinBleSync")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @JvmStatic
    fun scheduleSyncAfterConnect(context: Context) {
        scope.launch { syncIfNeeded(context.applicationContext) }
    }

    suspend fun syncIfNeeded(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (!BluetoothStateManager.isConnected) {
            return@withContext false
        }
        when (val state = CdcvmApi.readState(context)) {
            is CdcvmOutcome.Success -> {
                if (state.state?.needsPasscodeSetup() == true) {
                    return@withContext false
                }
            }
            else -> return@withContext false
        }
        val pin = WatchPinSyncStore.read(context) ?: return@withContext false
        PayHostFssSync.awaitHostBleTransportIdle()
        logger.debug("syncIfNeeded: AT+PIN:1")
        PayCardProtocol.onAppPinSet(pin)
        return@withContext true
    }
}