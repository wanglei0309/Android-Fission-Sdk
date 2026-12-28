// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: PnoType.kt is the app's enum of the payment networks (payment network operators) a card can belong to.
 **/
package com.infineon.secora.wallet.utils

import com.infineon.secora.wallet.utils.constants.Constants

/**
 * Payment network of a card, as used by the app.
 *
 * @property value The value stored for the card and used by the backend.
 */
enum class PnoType(val value: String) {
    /** Visa Token Service. */
    VTS(Constants.PNO_VTS),

    /** Mastercard Digital Enablement Service. */
    MDES(Constants.PNO_MDES),

    /** RuPay. */
    RUPAY(Constants.PNO_RUPAY);

    companion object {
        /**
         * Returns the network for a stored value such as `"MDES"` (case and surrounding spaces ignored).
         *
         * @param value The stored value, or null.
         * @return The network, or null when [value] is not a supported network.
         */
        fun fromValue(value: String?): PnoType? {
            val trimmed = value?.trim() ?: return null
            return entries.firstOrNull { it.value.equals(trimmed, ignoreCase = true) }
        }
    }
}
