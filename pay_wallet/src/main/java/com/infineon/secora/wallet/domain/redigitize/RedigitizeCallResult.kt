// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: RedigitizeCallResult.kt lists the answers of the Redigitize call.
 **/
package com.infineon.secora.wallet.domain.redigitize

/**
 * Answer of the Redigitize call.
 */
sealed interface RedigitizeCallResult {
    /** The scheme accepted the call. */
    data object Accepted : RedigitizeCallResult

    /** HTTP 5xx, timeout or no response: the card stays in processing, the call may be repeated 65 s after it started. */
    data object NoClearAnswer : RedigitizeCallResult

    /**
     * The scheme or backend refused the call, or it could not be built.
     *
     * @property reason What was refused.
     * @property removeCard False when the card is not to blame (data of the phone is missing), so the card stays.
     */
    data class Rejected(val reason: String, val removeCard: Boolean = true) : RedigitizeCallResult

    /** The backend refused because the redigitizations of the month are used up. */
    data object LimitReached : RedigitizeCallResult

    /** The card is not in a state that accepts the call (status mismatch). */
    data object StatusMismatch : RedigitizeCallResult
}
