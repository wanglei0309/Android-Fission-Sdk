// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: RedigitizeStatus.kt lists the redigitization states of a card, the `redigitizationStatus` values of the
 * backend (IFX-4451 "Status values").
 **/
package com.infineon.secora.wallet.domain.redigitize

/**
 * Redigitization state of a card. A card with a state is shown as "Redigitize" and a tap continues from the step that
 * the state calls for.
 *
 * @property value The status string of the backend.
 */
enum class RedigitizeStatus(val value: String) {
    /** The scheme advised the redigitization (`RE_DIGITIZE_TOKEN` push). Nothing else runs until the user taps. */
    ADVICE_RECEIVED("REDIGITIZE_ADVICE_RECEIVED"),

    /** Initiate Redigitize was called; the DELETE and INSTALL scripts are (being) run. */
    INITIATED("REDIGITIZE_INITIATED"),

    /** Redigitize is with the scheme; the `RE_DIGITIZE_PROVISION` push is awaited. */
    PROCESSING("REDIGITIZE_PROCESSING"),

    /** The `RE_DIGITIZE_PROVISION` push arrived; the provisioning APDUs are ready. */
    RECEIVED("REDIGITIZE_RECEIVED"),

    /** The backend reports the redigitization as completed. */
    COMPLETED("REDIGITIZE_COMPLETED"),

    /** Redigitize or the provisioning failed; a tap repeats it. */
    FAILED("REDIGITIZE_FAILED");

    companion object {
        /**
         * Returns the state for a backend status string, ignoring case and blanks.
         *
         * @param raw Status string, possibly null or blank.
         * @return The state, or null when [raw] is not a redigitization state.
         */
        fun from(raw: String?): RedigitizeStatus? {
            val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return entries.firstOrNull { it.value.equals(trimmed, ignoreCase = true) }
        }
    }
}
