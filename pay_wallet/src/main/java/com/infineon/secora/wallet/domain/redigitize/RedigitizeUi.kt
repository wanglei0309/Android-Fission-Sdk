// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: RedigitizeUi.kt is what the redigitization flow reports to the user interface.
 **/
package com.infineon.secora.wallet.domain.redigitize

/**
 * What the flow reports to the user interface.
 */
interface RedigitizeUi {
    /**
     * A step started or ended: the shared loader follows this.
     *
     * @param inProgress True while a step runs.
     * @param card Card of the step.
     */
    fun onProgress(inProgress: Boolean, card: RedigitizeCard?)

    /**
     * A step ended with [outcome].
     *
     * @param outcome What to tell the user.
     * @param card The card of the step, or null when it could not be resolved. After
     *   [RedigitizeOutcome.FAILED_CARD_REMOVED] the screen removes this card.
     */
    fun onFinished(outcome: RedigitizeOutcome, card: RedigitizeCard?)
}
