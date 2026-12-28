// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: TransactionItem.kt is a data model class used to display UI in DeviceDetailTransactionAdapter.
 **/
package com.infineon.secora.wallet.models

import com.infineon.secora.wallet.utils.constants.Constants.PNO_MDES
import com.infineon.secora.wallet.utils.constants.Constants.PNO_RUPAY
import com.infineon.secora.wallet.utils.constants.Constants.PNO_VTS
import com.infineon.secora.wallet.utils.constants.Constants.TXN_STATUS_MDES_AUTHORIZED
import com.infineon.secora.wallet.utils.constants.Constants.TXN_STATUS_RUPAY_APPROVED
import com.infineon.secora.wallet.utils.constants.Constants.TXN_STATUS_VTS_SUCCESS
import com.infineon.secora.wallet.utils.helper.TransactionDataFormatter

data class TransactionItem(
    val merchantName: String,
    val timeStamp: String,
    val amount: String,
    private val currencyCode: String,
    val transactionType: String = "",
    val transactionStatus: String? = null,
    val pnoType: String = ""
) {
    val formattedDate: String
        get() = TransactionDataFormatter.convertTxnDateToDevice(timeStamp)

    val formattedTimeStamp: String
        get() = TransactionDataFormatter.convertTxnTimeToDevice(timeStamp)

    val formattedAmount: String
        get() = TransactionDataFormatter.formatAmountWithCurrency(
            amount = amount,
            currencyCode = currencyCode
        )

    /**
     * Determines whether a transaction has failed based on the PNO type and transaction status.
     *
     * - Mastercard (MDES): Transaction has failed when status is not "AUTHORIZED".
     * - Visa (VTS): Transaction has failed when status is not "1".
     * - RuPay: Transaction has failed when status is not "APPROVED".
     *
     * Any other non-empty status (for example "DECLINED", "REVERSED" or "PENDING") counts as failed. The success
     * values are the constants `TXN_STATUS_*` in [com.infineon.secora.wallet.utils.constants.Constants].
     *
     * Returns false when the transaction status is null or empty,
     * or when the PNO type is unsupported.
     */
    val isTransactionFailed: Boolean
        get() {
            val status = transactionStatus?.trim()?.uppercase()
            if (status.isNullOrEmpty()) {
                return false
            }

            val pno = pnoType.trim().uppercase()
            return when (pno) {
                PNO_MDES -> status != TXN_STATUS_MDES_AUTHORIZED
                PNO_VTS -> status != TXN_STATUS_VTS_SUCCESS
                PNO_RUPAY -> status != TXN_STATUS_RUPAY_APPROVED
                else -> false
            }
        }
}
