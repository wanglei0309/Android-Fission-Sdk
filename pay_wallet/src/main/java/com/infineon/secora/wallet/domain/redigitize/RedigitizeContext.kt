// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: RedigitizeContext.kt holds what a Redigitize call needs after the initiate step.
 **/
package com.infineon.secora.wallet.domain.redigitize

import com.infineon.secora.wallet.client.data.models.redigitization.PrepareRedigitizeCardResponse

/**
 * What a Redigitize call needs after the initiate step, kept per card until Redigitize succeeds.
 *
 * @property initiate The response of Initiate Redigitize (scripts, applet AIDs, TLV A6).
 * @property tag85 TLV of tag 85 from the INSTALL script's Personalize response (MDES), once the script ran.
 * @property tag86 TLV of tag 86 from the INSTALL script's Personalize response (MDES), once the script ran.
 * @property sdScript sdScript of the INSTALL script run (VTS), once the script ran.
 * @property installDone True once the INSTALL script ran: the next step is Redigitize, so a tap after an interruption
 *   does not call initiate (and run the scripts) again.
 */
data class RedigitizeContext(
    val initiate: PrepareRedigitizeCardResponse,
    val tag85: String? = null,
    val tag86: String? = null,
    val sdScript: String? = null,
    val installDone: Boolean = false
)
