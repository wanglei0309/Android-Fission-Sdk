package com.infineon.secora.wallet.domain.wearable.ble

import java.util.Locale

/**
 * Kit naming helpers for SECORA wearables (serial suffix in GAP / stored device name).
 * Replaces [com.infineon.secora.ble.exclusive.WearableExclusiveClaim.kitHexSuffix] on the
 * Fission shared-BLE host path where Infineon BLE SDK is not linked.
 */
object SecoraKitIdentity {

    /**
     * Last 6 hex digits of the trailing kit token in [displayName], e.g.
     * `SECORA Connect X Kit 360CFA` → `360cfa`.
     */
    fun kitHexSuffix(displayName: String?): String? {
        if (displayName == null) return null
        val parts = displayName.trim().lowercase(Locale.ROOT).split(Regex("[ _]+"))
        for (i in parts.size - 1 downTo 0) {
            val token = parts[i]
            if (token.length >= 6 && isHex(token)) {
                return token.substring(token.length - 6)
            }
        }
        return null
    }

    private fun isHex(value: String): Boolean =
        value.all { it in '0'..'9' || it in 'a'..'f' }
}