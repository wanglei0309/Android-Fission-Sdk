// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet.watch

import android.content.Context
import com.infineon.secora.wallet.PayCardProtocol
import com.infineon.secora.wallet.client.data.models.common.TokenTransactionResponse
import com.infineon.secora.wallet.client.data.models.common.TransactionDetails
import com.infineon.secora.wallet.client.data.models.common.FetchTransactionHistoryResponse
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.data.local.hostdb.HostCardCache
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import com.infineon.secora.wallet.domain.walletsdk.WalletRepository
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import com.infineon.secora.wallet.utils.constants.Constants.PNO_VTS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Э�� ��12.5���ֱ� FSS:75 �����ƶ˽�����ʷ��ͨ�� 0703 �·��� */
object WatchTransactionSyncFlow {

    private val logger = getApplicationLogger("WatchTransactionSyncFlow")

    suspend fun run(
        context: Context,
        watchSlot: Int,
        catalogCard: PayCardProtocol.Card?,
    ): Boolean = withContext(Dispatchers.IO) {
        val paymentAppId = StorageRepository.readString(PreferenceKey.PAYMENT_APP_INSTANCE_ID).trim()
        if (paymentAppId.isEmpty()) {
            logger.debug("run: �� paymentAppInstanceId")
            return@withContext false
        }
        val maskedPan = catalogCard?.maskedPan?.trim().orEmpty()
        val resolved = resolveCardAtWatchSlot(context, paymentAppId, watchSlot, maskedPan)
            ?: return@withContext false
        val (digitizationRef, pnoType, pan) = resolved

        val nickname = catalogCard?.nickname?.takeIf { it.isNotEmpty() }
            ?: atSlotNickname(context, paymentAppId, watchSlot, pan)
        val cardForBody = (catalogCard ?: PayCardProtocol.Card(
                slot = watchSlot,
                maskedPan = pan,
                nickname = nickname,
                bankType = PayCardProtocol.BANK_UNKNOWN,
                expiryMonth = 1,
                expiryYear = 0,
                isDefault = false,
            )).copy(maskedPan = pan, nickname = nickname)

        val sdkResult = WalletRepository.fetchTransactionHistory(
            context = context,
            wearableAppInstanceId = paymentAppId,
            digitizationReferenceNumber = digitizationRef,
            pnoType = pnoType,
        )
        if (!sdkResult.isSuccess) {
            logger.debug("run: fetchTransactionHistory ʧ�� ${sdkResult.errorMessage}")
            return@withContext false
        }
        val response = sdkResult.response ?: return@withContext false
        val rows = extractRecentRows(response, digitizationRef, pnoType)
            .filter { it.merchantName.isNotBlank() && it.amount.isNotBlank() }
        val body = PayCardTransactionEncoder.encode(cardForBody, rows)
            ?: PayCardTransactionEncoder.encode(cardForBody, emptyList())
        if (body == null) {
            logger.debug("run: 0703 ���ʧ�� slot=$watchSlot rows=${rows.size}")
            return@withContext false
        }
        val ack = PayCardBigDataAckTracker.sendTxnAndAwait(body)
        logger.debug("run: slot=$watchSlot txns=${rows.size} ack=$ack")
        ack
    }

    private fun extractRecentRows(
        response: FetchTransactionHistoryResponse,
        digitizationRef: String,
        pnoType: String,
    ): List<PayCardTransactionEncoder.TxnRow> {
        val raw = if (pnoType == PNO_VTS) {
            response.transactionDetails
                .filter { it.digitizationReferenceNumber == digitizationRef }
                .map { detailsToRow(it) }
        } else {
            response.tokenTransactions
                .filter { it.digitizationReferenceNumber == digitizationRef }
                .map { tokenToRow(it) }
        }
        return raw
            .sortedByDescending { parseSortKey(it.timestamp) }
            .take(PayCardTransactionEncoder.MAX_TXN)
    }

    private fun detailsToRow(d: TransactionDetails) = PayCardTransactionEncoder.TxnRow(
        merchantName = d.merchantName?.toString().orEmpty(),
        amount = d.amount?.toString().orEmpty(),
        currencyCode = d.currencyCode?.toString().orEmpty(),
        timestamp = d.transactionDate?.toString(),
    )

    private fun tokenToRow(t: TokenTransactionResponse) = PayCardTransactionEncoder.TxnRow(
        merchantName = t.merchantName?.toString().orEmpty(),
        amount = t.amount?.toString().orEmpty(),
        currencyCode = t.currencyCode?.toString().orEmpty(),
        timestamp = t.transactionTimeStamp?.toString(),
    )

    private fun parseSortKey(timestamp: String?): Long {
        if (timestamp.isNullOrBlank()) {
            return 0L
        }
        return timestamp.toLongOrNull()
            ?: runCatching { java.time.OffsetDateTime.parse(timestamp).toEpochSecond() }
                .getOrElse { 0L }
    }

    private fun resolveCardAtWatchSlot(
        context: Context,
        paymentAppId: String,
        watchSlot: Int,
        catalogMaskedPan: String?,
    ): Triple<String, String, String>? {
        val localCards = HostCardCache.readForPaymentApp(context, paymentAppId)
        val watchCards = PayCardWatchSync.buildWatchCardsFromLocalList(context, paymentAppId, localCards)
        val atSlot = watchCards.find { it.slot == watchSlot }
        val maskedPan = catalogMaskedPan?.trim()?.takeIf { it.isNotEmpty() }
            ?: atSlot?.maskedPan?.trim()?.takeIf { it.isNotEmpty() }
        if (maskedPan.isNullOrBlank()) {
            logger.debug("resolveCardAtWatchSlot: �޷����� slot=$watchSlot")
            return null
        }
        val details = localCards.firstOrNull {
            PayCardWatchSync.formatMaskedPan(it.dpanSuffix) == maskedPan
        } ?: localCards.getOrNull(watchSlot - 1)
        if (details == null) {
            return null
        }
        val tokenRef = details.digitizationReferenceNumber?.trim().orEmpty()
        val pno = details.pnoType?.trim().orEmpty()
        if (tokenRef.isEmpty() || pno.isEmpty()) {
            return null
        }
        return Triple(tokenRef, pno, maskedPan)
    }

    private fun atSlotNickname(
        context: Context,
        paymentAppId: String,
        watchSlot: Int,
        maskedPan: String,
    ): String {
        val localCards = HostCardCache.readForPaymentApp(context, paymentAppId)
        val watchCards = PayCardWatchSync.buildWatchCardsFromLocalList(context, paymentAppId, localCards)
        return watchCards.find { it.slot == watchSlot }?.nickname
            ?: watchCards.find { it.maskedPan == maskedPan }?.nickname
            ?: ""
    }
}