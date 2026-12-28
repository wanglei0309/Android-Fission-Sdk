// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: ScriptRunResult.kt holds what the redigitization flow needs from a script run on the wearable.
 **/
package com.infineon.secora.wallet.domain.redigitize

/**
 * Result of running one script of the initiate response on the wearable.
 *
 * @property tag85 TLV of tag 85 of the script's responses, when present.
 * @property tag86 TLV of tag 86 of the script's responses, when present.
 * @property sdScript sdScript of the script run, when present.
 */
data class ScriptRunResult(
    val tag85: String? = null,
    val tag86: String? = null,
    val sdScript: String? = null
)
