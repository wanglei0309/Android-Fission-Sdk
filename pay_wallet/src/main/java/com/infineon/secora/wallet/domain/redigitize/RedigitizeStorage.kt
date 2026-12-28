// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: RedigitizeStorage.kt is the key-value storage behind [RedigitizeStore].
 **/
package com.infineon.secora.wallet.domain.redigitize

/**
 * Key-value storage behind [RedigitizeStore]; a blank value means "nothing stored".
 */
interface RedigitizeStorage {
    /** Returns the value of [key], or "" when none is stored. */
    fun read(key: String): String

    /** Stores [value] under [key]. */
    fun save(key: String, value: String)

    /** Removes the value of [key]. */
    fun clear(key: String)
}
