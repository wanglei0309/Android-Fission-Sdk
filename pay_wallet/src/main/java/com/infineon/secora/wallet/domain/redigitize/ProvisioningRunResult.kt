// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: ProvisioningRunResult.kt holds the result of running the provisioning APDUs on the wearable.
 **/
package com.infineon.secora.wallet.domain.redigitize

import com.infineon.secora.wallet.client.data.models.provision.ApduResponsesItem

/**
 * Result of running the provisioning APDUs on the wearable.
 *
 * @property succeeded True when every command ran with 9000 / 6200.
 * @property responses Responses of the commands that ran, the failing one last, as the backend expects them.
 */
data class ProvisioningRunResult(
    val succeeded: Boolean,
    val responses: List<ApduResponsesItem>
)
