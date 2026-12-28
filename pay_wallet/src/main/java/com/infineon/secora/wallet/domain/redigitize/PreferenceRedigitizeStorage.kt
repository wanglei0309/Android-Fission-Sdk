// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: PreferenceRedigitizeStorage.kt stores the redigitization state in the encrypted preferences of the
 * app.
 **/
package com.infineon.secora.wallet.domain.redigitize

import com.infineon.secora.wallet.data.local.StorageRepository

/**
 * [RedigitizeStorage] in the encrypted preferences of the app; the context holds scripts, so it must not be plain.
 */
object PreferenceRedigitizeStorage : RedigitizeStorage {
    /** Reads the value for [key] from the app preferences, or an empty string when none is stored. */
    override fun read(key: String): String = StorageRepository.readString(key)

    /** Writes [value] for [key] to the app preferences. */
    override fun save(key: String, value: String) = StorageRepository.saveString(key, value)

    /** Clears the value for [key] by storing an empty string in the app preferences. */
    override fun clear(key: String) = StorageRepository.clearString(key)
}
