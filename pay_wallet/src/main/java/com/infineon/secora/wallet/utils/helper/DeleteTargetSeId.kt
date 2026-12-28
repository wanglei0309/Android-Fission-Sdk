// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: DeleteTargetSeId.kt compares the SEID that delete scripts are for with the SEID read from the
 * connected wearable. Delete scripts change the secure element, so they run only on the wearable they are for.
 **/
package com.infineon.secora.wallet.utils.helper

/**
 * Check of the wearable a delete script is about to run on.
 */
object DeleteTargetSeId {

    /** Error reported when the connected wearable is not the one the delete scripts are for, or its SEID is unknown. */
    const val SE_ID_MISMATCH_MESSAGE = "Connected wearable is not the target secure element"

    /** Time to read the SEID of the connected wearable before the delete. */
    const val SE_ID_READ_TIMEOUT_SECONDS = 20L

    /**
     * Tells whether the SEID read from the connected wearable is the target SEID. Spaces, dashes and letter case are
     * ignored.
     *
     * @param targetSeId SEID the delete scripts are for.
     * @param connectedSeId SEID read from the connected wearable, or null when it could not be read.
     * @return True only when both are present and equal.
     */
    fun matches(targetSeId: String?, connectedSeId: String?): Boolean {
        val target = normalize(targetSeId) ?: return false
        val connected = normalize(connectedSeId) ?: return false
        return target == connected
    }

    /**
     * Removes dashes and spaces from an SEID and upper-cases it so SEIDs from different sources can be compared.
     *
     * @param seId SEID to normalize, or `null`.
     * @return The normalized SEID, or `null` when it is missing or empty.
     */
    private fun normalize(seId: String?): String? =
        seId?.replace("-", "")?.replace(" ", "")?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
}
