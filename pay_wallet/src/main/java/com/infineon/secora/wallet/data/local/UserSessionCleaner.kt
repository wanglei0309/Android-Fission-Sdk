// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: UserSessionCleaner.kt removes the data of the logged-in user that the app keeps on the device when the
 * user logs out or the session ends: tokens and user details in the preferences, the local card cache and the log
 * files.
 **/
package com.infineon.secora.wallet.data.local

import android.content.Context
import com.infineon.secora.wallet.cdcvm.CdcvmUnlockSession
import com.infineon.secora.wallet.client.util.AppDispatchers
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import com.infineon.secora.wallet.logger.ApplicationLogger
import com.infineon.secora.wallet.utils.helper.BiometricUnlockKey
import kotlinx.coroutines.withContext

/**
 * Wipes the app data of the user session.
 *
 * Data of the paired wearable (payment app instance, SE IDs, CPLC values, BLE address, passcode markers) is kept, so
 * that the wearable keeps working after the next login. The Wallet SDK wipes its own session data in `userLogout`.
 */
object UserSessionCleaner {

    /** Preference keys that hold the tokens, the identity of the user and data of an add card flow. */
    val USER_SESSION_KEYS: List<String> = listOf(
        PreferenceKey.JWT_TOKEN,
        PreferenceKey.REFRESH_TOKEN,
        PreferenceKey.EMAIL_ID,
        PreferenceKey.USER_ID,
        PreferenceKey.WALLET_ID,
        PreferenceKey.WALLET_PIN,
        PreferenceKey.WALLET_PIN_FAILED_ATTEMPTS,
        PreferenceKey.WALLET_PIN_LOCKED_UNTIL,
        PreferenceKey.USER_NAME,
        PreferenceKey.PROFILE_IMAGE,
        PreferenceKey.PNO_TYPE,
        PreferenceKey.PAN_UNIQUE_REFERENCE,
        PreferenceKey.TERMS_DATA,
        PreferenceKey.OTP_EXPIRE_TIME,
        PreferenceKey.THREE_DES_AUTH_TIME,
        PreferenceKey.DIGITIZATION_REFERENCE_NUMBER,
        PreferenceKey.DIGI_REFERENCE_NUMBER_CANCEL,
        PreferenceKey.CARD_DECISION
    )

    /**
     * Removes the tokens and user details from the preferences and ends any wearable unlock. Fast enough for the
     * main thread, so that the app treats the user as logged out at once.
     */
    fun clearPreferences() {
        USER_SESSION_KEYS.forEach { StorageRepository.clearString(it) }
        CdcvmUnlockSession.reset()
    }

    /**
     * Removes the local card cache (cards, card images, nicknames) and the log files. Never throws.
     *
     * @param context Any context.
     */
    suspend fun clearStoredData(context: Context) = withContext(AppDispatchers.IO) {
        try {
            StorageRepository.clearAllLocalCardData(context.applicationContext, clearUserNicknames = true)
        } catch (_: Exception) {
            // Best effort: the next login replaces the cached cards.
        }
        ApplicationLogger.clearLogs(context)
        BiometricUnlockKey.delete()
    }
}
