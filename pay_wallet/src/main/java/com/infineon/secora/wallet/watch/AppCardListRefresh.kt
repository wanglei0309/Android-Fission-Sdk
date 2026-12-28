// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet.watch

import com.infineon.secora.wallet.firebase.EventBus
import com.infineon.secora.wallet.ui.fragment.CardListFragment
import com.infineon.secora.wallet.ui.home.MainActivity
import com.infineon.secora.wallet.utils.constants.Constants.DEFAULT_CARD_CHANGE

/**
 * 云端/手表删卡成功后，驱动 App 卡列表从服务端重新拉取并刷新 UI。
 */
object AppCardListRefresh {

    fun notifyAfterCardDeleted(
        mainActivity: MainActivity?,
        digitizationReferenceNumber: String,
    ) {
        CardListFragment.shouldForceApiRefresh = true
        EventBus.post(DEFAULT_CARD_CHANGE)
        mainActivity?.signalCardListRefreshAfterFcmDeleted()
        if (digitizationReferenceNumber.isNotBlank()) {
            mainActivity?.navigateToCardListAfterFcmCardDeletedIfOnDetailForCard(
                digitizationReferenceNumber,
            )
        }
    }
}
