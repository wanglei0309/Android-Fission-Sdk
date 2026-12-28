// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: RedigitizeOutcome.kt lists how a step of the redigitization flow ended, for the message to the user.
 **/
package com.infineon.secora.wallet.domain.redigitize

/**
 * How a step of the flow ended, for the message to the user.
 */
enum class RedigitizeOutcome {
    /** The card is redigitized. */
    SUCCESS,

    /** Redigitize is still with the scheme; the card stays in the Redigitize state. */
    PENDING,

    /** The redigitization failed; a tap repeats it. */
    FAILED,

    /** The redigitization failed for good: the card is removed (status DELETED and delete scripts on the wearable). */
    FAILED_CARD_REMOVED,

    /** The redigitizations of the month are used up. */
    LIMIT_REACHED,

    /** The card is not in a state that accepts redigitization; refresh the card list. */
    NOT_READY
}
