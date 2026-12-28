// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet.utils.helper

import java.util.concurrent.atomic.AtomicInteger

/**
 * Marks an in-flight add-card provisioning window so FCM "card deleted" handling does not run
 * SE delete scripts on the same BLE link (for example after a failed INSTALL rollback).
 */
object AddCardProvisioningGate {

    private val depth = AtomicInteger(0)

    @Volatile
    var digitizationReference: String? = null
        private set

    fun enter() {
        depth.incrementAndGet()
    }

    fun exit() {
        if (depth.decrementAndGet() <= 0) {
            depth.set(0)
            digitizationReference = null
        }
    }

    fun isActive(): Boolean = depth.get() > 0

    fun bindDigitizationReference(reference: String?) {
        val ref = reference?.trim().orEmpty()
        digitizationReference = ref.takeIf { it.isNotEmpty() }
    }

    /**
     * When true, [com.infineon.secora.wallet.domain.devicedetach.FcmDeletedCardHandler] should not
     * open a competing secure-element flow for [entityId].
     */
    fun shouldDeferFcmCardDelete(entityId: String): Boolean {
        if (SecureElementScriptCoordinator.isScriptRunning()) return true
        if (!isActive()) return false
        val bound = digitizationReference?.trim().orEmpty()
        if (bound.isEmpty()) return true
        return bound.equals(entityId.trim(), ignoreCase = true)
    }
}
