// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet.watch

import android.content.Context
import com.infineon.secora.wallet.PayCardProtocol
import com.infineon.secora.wallet.PayHostFssSync
import com.infineon.secora.wallet.client.data.models.card.common.CardDetails
import com.infineon.secora.wallet.client.data.models.common.CardList
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.data.local.hostdb.HostCardCache
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import com.infineon.secora.wallet.domain.walletsdk.WalletRepository
import com.infineon.secora.wallet.domain.wearable.ble.BluetoothStateManager
import com.infineon.secora.wallet.domain.wearable.ble.script.ScriptHandler
import com.infineon.secora.wallet.firebase.EventBus
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import com.infineon.secora.wallet.utils.CommonResponse
import com.infineon.secora.wallet.utils.constants.Constants.DEFAULT_CARD_CHANGE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * 协议 §5：手表 `AT+SDC:p` 后，走与 App 内相同的 PPSE + setCardAsDefault，并生成 `0701H op=3` 条目。
 */
object WatchSetDefaultCardFlow {

    private val logger = getApplicationLogger("WatchSetDefaultCardFlow")
    private const val PPSE_TIMEOUT_SECONDS = 120L

    suspend fun run(
        context: Context,
        watchMaskedPan: String,
    ): Pair<Boolean, List<PayCardProtocol.Card>> = withContext(Dispatchers.IO) {
        PayHostFssSync.awaitHostBleTransportIdle()
        val paymentAppInstanceId = StorageRepository.readString(PreferenceKey.PAYMENT_APP_INSTANCE_ID)
        if (paymentAppInstanceId.isBlank()) {
            logger.debug("无 paymentAppInstanceId")
            return@withContext false to emptyList()
        }
        if (!BluetoothStateManager.isConnected) {
            logger.debug("BLE 未连接，无法 PPSE")
            return@withContext false to emptyList()
        }

        val localCards = HostCardCache.readForPaymentApp(context, paymentAppInstanceId)
        val target = localCards.firstOrNull { matchesWatchMaskedPan(it, watchMaskedPan) }
        if (target == null) {
            logger.debug("未找到卡号: $watchMaskedPan")
            return@withContext false to emptyList()
        }
        val targetTokenRef = target.digitizationReferenceNumber?.trim().orEmpty()
        if (targetTokenRef.isEmpty()) {
            return@withContext false to emptyList()
        }

        val deviceKey = PreferenceKey.deviceKey(paymentAppInstanceId)
        val previousDefaultRef = StorageRepository.readString(deviceKey).takeIf { it.isNotBlank() }
        if (previousDefaultRef == targetTokenRef) {
            logger.debug("已是默认卡: $targetTokenRef")
            val unchanged = buildWatchDefaultUpdates(
                context,
                paymentAppInstanceId,
                previousDefaultRef,
                targetTokenRef,
            )
            return@withContext true to unchanged
        }

        val provisionResult = WalletRepository.fetchProvisionedCards(context, paymentAppInstanceId)
        if (!provisionResult.isSuccess) {
            logger.debug("fetchProvisionedCards 失败: ${provisionResult.errorMessage}")
            return@withContext false to emptyList()
        }
        val provision = provisionResult.response ?: return@withContext false to emptyList()

        val aid = StorageRepository.readString(PreferenceKey.cardAidKey(targetTokenRef))
            .takeIf { it.isNotBlank() }
            ?: StorageRepository.readString(PreferenceKey.spsdAppletInstanceAidKey(targetTokenRef))
        val cardType = StorageRepository.readString(PreferenceKey.aidCardTypeKey(targetTokenRef))
        if (aid.isNullOrBlank() || cardType.isBlank()) {
            logger.debug("缺少 aid/cardType: ref=$targetTokenRef")
            return@withContext false to emptyList()
        }

        val otherAids = resolveOtherCardAppletInstanceAids(provision.cardList, targetTokenRef)
        val scriptHandler = ScriptHandler(context, silentScriptCallbacks())
        val ppseOk = try {
            scriptHandler.executePPSEScript(aid, cardType, otherAids)
                .get(PPSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (e: Exception) {
            logger.debug("PPSE 失败: ${e.message}")
            false
        }
        if (!ppseOk) {
            return@withContext false to emptyList()
        }

        val defaultResult = WalletRepository.setCardAsDefault(context, targetTokenRef)
        if (!defaultResult.isSuccess) {
            logger.debug("setCardAsDefault 失败: ${defaultResult.errorMessage}")
            return@withContext false to emptyList()
        }
        val status = defaultResult.response?.statusMessage
        if (status != CommonResponse.SUCCESS.response) {
            logger.debug("setCardAsDefault 非 SUCCESS: $status")
            return@withContext false to emptyList()
        }

        StorageRepository.saveString(deviceKey, targetTokenRef)
        EventBus.post(DEFAULT_CARD_CHANGE)
        val refresh = WalletRepository.fetchProvisionedCards(context, paymentAppInstanceId)
        if (refresh.isSuccess && refresh.response != null) {
            StorageRepository.saveProvisionedCardsToLocalDb(
                context,
                paymentAppInstanceId,
                refresh.response!!,
            )
        }

        val changed = buildWatchDefaultUpdates(
            context,
            paymentAppInstanceId,
            previousDefaultRef,
            targetTokenRef,
        )
        logger.debug("设默认成功 ref=$targetTokenRef 0701条数=${changed.size}")
        true to changed
    }

    private fun silentScriptCallbacks() = object : ScriptHandler.Callbacks {
        override fun showLoading(show: Boolean, msg: String) = Unit
        override fun showToast(message: String) = Unit
        override fun updateLogs(message: String) {
            logger.debug("ScriptHandler: $message")
        }
    }

    private fun resolveOtherCardAppletInstanceAids(
        cardList: List<CardList>?,
        currentTokenRef: String,
    ): List<String> = cardList.orEmpty()
        .asSequence()
        .filter { it.digitizationReferenceNumber?.toString() != currentTokenRef }
        .mapNotNull { it.appletInstanceAids?.firstOrNull()?.takeIf { aid -> aid.isNotBlank() } }
        .distinct()
        .toList()

    private suspend fun buildWatchDefaultUpdates(
        context: Context,
        paymentAppInstanceId: String,
        previousDefaultRef: String?,
        newDefaultRef: String,
    ): List<PayCardProtocol.Card> {
        val localCards = HostCardCache.readForPaymentApp(context, paymentAppInstanceId)
        val ordered = PayCardWatchSync.buildWatchCardsFromLocalList(
            context,
            paymentAppInstanceId,
            localCards,
        )
        val refsTouched = setOfNotNull(previousDefaultRef?.trim()?.takeIf { it.isNotEmpty() }, newDefaultRef)
        return ordered.mapNotNull { card ->
            val ref = localCards.firstOrNull {
                PayCardWatchSync.formatMaskedPan(it.dpanSuffix) == card.maskedPan
            }?.digitizationReferenceNumber?.trim().orEmpty()
            if (ref !in refsTouched) {
                return@mapNotNull null
            }
            card.copy(isDefault = ref == newDefaultRef)
        }
    }

    private fun matchesWatchMaskedPan(card: CardDetails, watchPan: String): Boolean {
        val normalized = watchPan.trim()
        val suffix = card.dpanSuffix?.trim().orEmpty()
        if (suffix.isNotEmpty()) {
            if (normalized.equals("****$suffix", ignoreCase = true)) {
                return true
            }
            if (normalized.endsWith(suffix)) {
                return true
            }
            val watchDigits = normalized.replace("*", "")
            if (watchDigits == suffix) {
                return true
            }
        }
        return false
    }
}
