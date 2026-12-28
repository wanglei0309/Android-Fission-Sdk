// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: RedigitizeGateway.kt is the boundary of the redigitization flow: everything the flow needs from the
 * backend, the wearable and the card database. [RedigitizeCoordinator] holds the flow, [RedigitizeGatewayImpl] does
 * the work, and tests replace it.
 **/
package com.infineon.secora.wallet.domain.redigitize

import com.infineon.secora.wallet.client.data.models.redigitization.PrepareRedigitizeCardResponse

/**
 * Everything the redigitization flow needs from the outside. Every method may throw [RedigitizeFailure].
 */
interface RedigitizeGateway {

    /**
     * Returns the card and its wearable, or null when the card is not provisioned on this phone.
     *
     * @param ref Digitization reference number.
     */
    suspend fun resolveCard(ref: String): RedigitizeCard?

    /**
     * Calls Initiate Redigitize.
     *
     * @param card The card.
     * @return The scripts and data for the redigitization.
     */
    suspend fun initiate(card: RedigitizeCard): PrepareRedigitizeCardResponse

    /**
     * Runs a script of the initiate response on the wearable.
     *
     * @param card The card.
     * @param purpose `DELETE` or `INSTALL`.
     * @param scriptData The script, as the backend sends it (base64).
     * @return What the flow needs from the run (tags 85/86 and the sdScript of the INSTALL script).
     */
    suspend fun runScript(card: RedigitizeCard, purpose: String, scriptData: String): ScriptRunResult

    /**
     * Reads the CASD certificate from the wearable (after the INSTALL script).
     *
     * @param card The card.
     * @return The certificate as the backend expects it for the payment network of the card.
     */
    suspend fun readCasdCertificate(card: RedigitizeCard): String

    /**
     * Calls Redigitize.
     *
     * @param card The card.
     * @param redigitizeContext What the call needs: initiate response and INSTALL results.
     * @param casdCertificate The CASD certificate read from the wearable.
     */
    suspend fun redigitize(
        card: RedigitizeCard,
        redigitizeContext: RedigitizeContext,
        casdCertificate: String
    ): RedigitizeCallResult

    /**
     * Fetches the provisioning APDUs after the `RE_DIGITIZE_PROVISION` push and runs them on the wearable.
     *
     * @param card The card.
     * @return Whether they all succeeded and the responses to report.
     */
    suspend fun fetchAndRunProvisioningApdus(card: RedigitizeCard): ProvisioningRunResult

    /**
     * Reports the provisioning result to the backend (`SUCCESS`, or `ERROR` with the responses up to the failure).
     *
     * @param card The card.
     * @param result The result of [fetchAndRunProvisioningApdus].
     */
    suspend fun notifyProvisionStatus(card: RedigitizeCard, result: ProvisioningRunResult)

    /**
     * Sets the PPSE entry again when the redigitized card is the default card. The DELETE and INSTALL scripts replaced
     * the applet, which removed its PPSE entry, so contactless fails until this runs. Never throws: a failure is
     * logged and does not fail the redigitization.
     *
     * @param card The card.
     */
    suspend fun reapplyDefaultCardIfNeeded(card: RedigitizeCard)
}
