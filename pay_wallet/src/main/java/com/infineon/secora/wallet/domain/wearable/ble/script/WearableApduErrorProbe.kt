package com.infineon.secora.wallet.domain.wearable.ble.script

/**
 * Detects Infineon wearable APDU error responses without a compile-time dependency on
 * [com.infineon.secora.ble.WearableErrorResponseException] (Infineon standalone BLE SDK).
 * On the Fission [IWearable] path, errors may still appear in the cause chain when present.
 */
internal object WearableApduErrorProbe {

    private const val LEGACY_WEARABLE_ERROR_FQCN =
        "com.infineon.secora.ble.WearableErrorResponseException"

    fun findWearableErrorResponse(throwable: Throwable?): Throwable? {
        var t = throwable
        var depth = 0
        while (t != null && depth < 8) {
            if (t.javaClass.name == LEGACY_WEARABLE_ERROR_FQCN) return t
            t = t.cause
            depth++
        }
        return null
    }

    fun errorDataHex(throwable: Throwable): String {
        return runCatching {
            throwable.javaClass.getMethod("getErrorDataHex").invoke(throwable) as String
        }.getOrElse { "" }
    }
}