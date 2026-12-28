// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: RedigitizeCard.kt holds the card of a redigitization and the wearable that holds it.
 **/
package com.infineon.secora.wallet.domain.redigitize

/**
 * The card of a redigitization and the wearable that holds it.
 *
 * @property digitizationReferenceNumber Digitization reference number of the card.
 * @property wearableAppInstanceId Wearable app instance id that holds the token.
 * @property pnoType Payment network of the card: MDES, VTS (or RUPAY).
 */
data class RedigitizeCard(
    val digitizationReferenceNumber: String,
    val wearableAppInstanceId: String,
    val pnoType: String
)
