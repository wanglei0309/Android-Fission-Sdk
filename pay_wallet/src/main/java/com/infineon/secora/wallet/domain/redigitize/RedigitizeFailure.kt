// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: RedigitizeFailure.kt is the failure of a step of the redigitization flow.
 **/
package com.infineon.secora.wallet.domain.redigitize

/**
 * A step of the flow failed. The reason goes to the log; the user sees a message for the [kind].
 *
 * @property reason What failed.
 * @property removeCard Whether the card is removed after this failure, like a failed add card: the backend status is
 *   set to DELETED and the applet is deleted on the wearable. It is `false` for a failure that says nothing about the
 *   card (no answer from the backend, monthly limit reached, card not in the expected state) and for one that left the
 *   card as it was (the first command of the DELETE script failed, nothing was deleted yet) or that a tap can simply
 *   repeat (the CASD certificate or the provisioning data could not be read or fetched).
 * @property kind What kind of failure it is, for the message to the user.
 */
class RedigitizeFailure(
    val reason: String,
    val removeCard: Boolean = true,
    val kind: Kind = Kind.GENERIC
) : Exception(reason) {

    /** Kinds of failure that the user is told apart. */
    enum class Kind {
        /** Any other failure. */
        GENERIC,

        /** The redigitizations of the month are used up. */
        VELOCITY_EXCEEDED,

        /** The card is not in a state that accepts the call; the card list tells the real state. */
        STATUS_MISMATCH
    }
}
