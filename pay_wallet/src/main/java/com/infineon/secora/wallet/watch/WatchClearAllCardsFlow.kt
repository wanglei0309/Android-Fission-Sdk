// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet.watch

import android.content.Context
import com.infineon.secora.wallet.PayCardProtocol
import com.infineon.secora.wallet.PayHostFssSync
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.data.local.hostdb.HostCardCache
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import com.infineon.secora.wallet.domain.walletsdk.WalletRepository
import com.infineon.secora.wallet.domain.wearable.ble.BluetoothStateManager
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 协议 11.3：手表 AT+FSS:68 后按 App 列表逐张删卡，成功则 FSS 73 + 0702。 */
object WatchClearAllCardsFlow {

    private val logger = getApplicationLogger("WatchClearAllCardsFlow")

    suspend fun run(context: Context): Boolean = withContext(Dispatchers.IO) {
        PayHostFssSync.awaitHostBleTransportIdle()
        if (!BluetoothStateManager.isConnected) {
            logger.debug("run: BLE 未连接")
            return@withContext false
        }
        val paymentAppId = StorageRepository.readString(PreferenceKey.PAYMENT_APP_INSTANCE_ID).trim()
        if (paymentAppId.isEmpty()) {
            logger.debug("run: 无 paymentAppInstanceId")
            return@withContext false
        }
        val refresh = WalletRepository.fetchProvisionedCards(context, paymentAppId)
        if (refresh.isSuccess) {
            StorageRepository.saveProvisionedCardsToLocalDb(context, paymentAppId, refresh.response)
        }
        val localCards = HostCardCache.readForPaymentApp(context, paymentAppId)
        if (localCards.isEmpty()) {
            logger.debug("run: 云端/本地无卡，仅同步手表清空展示")
            PayCardProtocol.onAppClearFinished(true)
            return@withContext true
        }
        val watchCards = PayCardWatchSync.buildWatchCardsFromLocalList(context, paymentAppId, localCards)
        var allOk = true
        for (wc in watchCards) {
            val deletedRef = WatchDeleteCardFlow.run(context, wc.slot, wc.maskedPan)
            if (deletedRef == null) {
                logger.debug("run: slot=${wc.slot} pan=${wc.maskedPan} 删卡失败")
                allOk = false
            }
        }
        PayCardProtocol.onAppClearFinished(allOk)
        return@withContext allOk
    }
}