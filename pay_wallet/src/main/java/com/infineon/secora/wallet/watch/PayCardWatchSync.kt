// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet.watch

import android.content.Context
import com.infineon.secora.wallet.PayCardProtocol
import com.infineon.secora.wallet.PayHostFssSync
import com.infineon.secora.wallet.client.data.models.card.common.CardDetails
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.data.local.hostdb.HostCardCache
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import com.infineon.secora.wallet.domain.walletsdk.WalletRepository
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import com.infineon.secora.wallet.utils.constants.Constants.PNO_MDES
import com.infineon.secora.wallet.utils.constants.Constants.SUSPEND_STATUS

/**
 * 以 App 侧卡片列表为准，按列表顺序分配 slot 1..n，对账后下发 0701，使手表展示与 App 一致。
 */
object PayCardWatchSync {

    private val logger = getApplicationLogger("PayCardWatchSync")

    /**
     * Pushes the current local DB card list to the watch (0701/0702). Does not call the cloud.
     * Use after [StorageRepository.saveProvisionedCardsToLocalDb] or when reconciling UI with watch display.
     */
    suspend fun syncToWatchFromLocalDb(
        context: Context,
        paymentAppInstanceId: String,
        nicknameByDigitizationRef: Map<String, String> = emptyMap(),
    ): Boolean {
        return WatchCardListSyncCoordinator.reconcile(
            context,
            paymentAppInstanceId,
            nicknameByDigitizationRef,
        )
    }

    /**
     * 拉取云端列表写入本地库，再按完整列表同步到手表。
     *
     * @param nicknameByDigitizationRef 昵称覆盖（如刚设置的昵称），key 为 digitizationRef。
     */
    suspend fun refreshProvisionAndSyncToWatch(
        context: Context,
        paymentAppInstanceId: String,
        nicknameByDigitizationRef: Map<String, String> = emptyMap(),
    ): Boolean {
        val refresh = WalletRepository.fetchProvisionedCards(context, paymentAppInstanceId)
        if (!refresh.isSuccess) {
            logger.debug("refreshProvisionAndSyncToWatch: fetch failed ${refresh.errorMessage}")
            return false
        }
        StorageRepository.saveProvisionedCardsToLocalDb(
            context,
            paymentAppInstanceId,
            refresh.response,
        )
        WatchCardListSyncCoordinator.onLocalCardListChanged("refreshProvisionAndSyncToWatch")
        val ok = WatchCardListSyncCoordinator.reconcile(
            context,
            paymentAppInstanceId,
            nicknameByDigitizationRef,
        )
        logger.debug("refreshProvisionAndSyncToWatch: reconcile ok=$ok")
        return ok
    }

    /** 列表第 i 张卡对应 slot=i+1（与协议「手机分配槽位」一致，但不猜空槽）。 */
    @JvmStatic
    fun buildWatchCardsFromLocalList(
        context: Context,
        paymentAppInstanceId: String,
        localCards: List<CardDetails>,
        nicknameByDigitizationRef: Map<String, String> = emptyMap(),
    ): List<PayCardProtocol.Card> {
        if (localCards.isEmpty()) {
            return emptyList()
        }
        val defaultRef = StorageRepository.readString(PreferenceKey.deviceKey(paymentAppInstanceId))
            .trim()
        val ordered = orderCardsLikeAppUi(localCards, defaultRef)
        val result = ArrayList<PayCardProtocol.Card>(ordered.size)
        ordered.forEachIndexed { index, details ->
            val ref = details.digitizationReferenceNumber?.trim().orEmpty()
            val nickname = nicknameByDigitizationRef[ref]
                ?: details.cardNickname?.trim().orEmpty()
            val isDefault = ref.isNotEmpty() && ref == defaultRef
            toWatchCard(index + 1, details, nickname, isDefault)?.let { result.add(it) }
        }
        return result
    }

    private fun orderCardsLikeAppUi(
        localCards: List<CardDetails>,
        defaultRef: String,
    ): List<CardDetails> {
        if (defaultRef.isBlank()) {
            return localCards
        }
        return localCards.sortedWith(
            compareByDescending<CardDetails> {
                it.digitizationReferenceNumber?.trim() == defaultRef
            },
        )
    }

    @JvmStatic
    fun toWatchCard(
        slot: Int,
        details: CardDetails,
        nickname: String,
        isDefault: Boolean,
    ): PayCardProtocol.Card? {
        val maskedPan = formatMaskedPan(details.dpanSuffix) ?: return null
        val (month, year) = parseWatchExpiry(details.cardExpiry)
        val bankType = if (details.pnoType.equals(PNO_MDES, ignoreCase = true)) {
            PayCardProtocol.BANK_MASTERCARD
        } else {
            PayCardProtocol.BANK_VISA
        }
        val frozen = details.cardStatus?.equals(SUSPEND_STATUS, ignoreCase = true) == true
        return PayCardProtocol.Card(
            slot = slot,
            maskedPan = maskedPan,
            nickname = nickname,
            bankType = bankType,
            expiryMonth = month,
            expiryYear = year,
            isDefault = isDefault,
            frozen = frozen,
        )
    }

    @JvmStatic
    fun formatMaskedPan(dpanSuffix: String?): String? {
        val suffix = dpanSuffix?.trim().orEmpty()
        if (suffix.isEmpty()) {
            return null
        }
        return "****$suffix"
    }

    @JvmStatic
    fun parseWatchExpiry(expiry: String?): Pair<Int, Int> {
        if (expiry.isNullOrBlank()) {
            return 12 to 30
        }
        val digits = expiry.filter { it.isDigit() }
        if (digits.length < 4) {
            return 12 to 30
        }
        val month = digits.take(2).toIntOrNull()?.coerceIn(1, 12) ?: 12
        val year = digits.takeLast(2).toIntOrNull() ?: 30
        return month to year
    }
}
