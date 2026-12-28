// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: ProvisionRollbackStore.kt Persists a failed add-card attempt until the backend has
 * accepted the DELETED status, so a partially installed applet is cleaned up even if the app is
 * closed before the rollback finishes.
 **/
package com.infineon.secora.wallet.utils.helper

import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import org.json.JSONObject

/**
 * Stores at most one pending add-card rollback.
 *
 * Only needed until updateCardStatus(DELETED) succeeds: after that the backend keeps any
 * unacknowledged delete scripts and returns them through getPendingTask.
 */
object ProvisionRollbackStore {

    data class PendingRollback(
        val seId: String,
        val paymentAppInstanceId: String,
        val digitizationReferenceNumber: String,
        val pnoType: String
    )

    private const val KEY_SE_ID = "seId"
    private const val KEY_PAYMENT_APP_INSTANCE_ID = "paymentAppInstanceId"
    private const val KEY_DIGITIZATION_REF = "digitizationReferenceNumber"
    private const val KEY_PNO_TYPE = "pnoType"

    @Volatile
    private var runningDigitizationRef: String? = null

    fun save(rollback: PendingRollback) {
        if (rollback.digitizationReferenceNumber.isBlank() || rollback.seId.isBlank()) return
        val json = JSONObject()
            .put(KEY_SE_ID, rollback.seId)
            .put(KEY_PAYMENT_APP_INSTANCE_ID, rollback.paymentAppInstanceId)
            .put(KEY_DIGITIZATION_REF, rollback.digitizationReferenceNumber)
            .put(KEY_PNO_TYPE, rollback.pnoType)
        StorageRepository.saveString(PreferenceKey.PENDING_PROVISION_ROLLBACK, json.toString())
    }

    fun load(): PendingRollback? {
        val raw = StorageRepository.readString(PreferenceKey.PENDING_PROVISION_ROLLBACK)
        if (raw.isBlank()) return null
        return try {
            val json = JSONObject(raw)
            PendingRollback(
                seId = json.optString(KEY_SE_ID),
                paymentAppInstanceId = json.optString(KEY_PAYMENT_APP_INSTANCE_ID),
                digitizationReferenceNumber = json.optString(KEY_DIGITIZATION_REF),
                pnoType = json.optString(KEY_PNO_TYPE)
            ).takeIf { it.digitizationReferenceNumber.isNotBlank() && it.seId.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    /** Clears the stored rollback when it refers to [digitizationReferenceNumber]. */
    fun clearIfMatches(digitizationReferenceNumber: String) {
        val current = load() ?: return
        if (current.digitizationReferenceNumber == digitizationReferenceNumber.trim()) {
            StorageRepository.clearString(PreferenceKey.PENDING_PROVISION_ROLLBACK)
        }
        if (runningDigitizationRef == digitizationReferenceNumber.trim()) {
            runningDigitizationRef = null
        }
    }

    /** Returns false when a rollback for [digitizationReferenceNumber] is already in flight. */
    fun tryMarkRunning(digitizationReferenceNumber: String): Boolean {
        val ref = digitizationReferenceNumber.trim()
        synchronized(this) {
            if (runningDigitizationRef == ref) return false
            runningDigitizationRef = ref
            return true
        }
    }

    fun markFinished(digitizationReferenceNumber: String) {
        if (runningDigitizationRef == digitizationReferenceNumber.trim()) {
            runningDigitizationRef = null
        }
    }
}
