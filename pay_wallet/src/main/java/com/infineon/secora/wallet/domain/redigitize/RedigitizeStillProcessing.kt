// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: RedigitizeStillProcessing.kt says that the Redigitize call is still with the scheme.
 **/
package com.infineon.secora.wallet.domain.redigitize

/**
 * The Redigitize call is still with the scheme: the card stays in the Redigitize state and the user is told that it is
 * pending (no failure).
 */
class RedigitizeStillProcessing : Exception("Redigitize is still with the scheme")
