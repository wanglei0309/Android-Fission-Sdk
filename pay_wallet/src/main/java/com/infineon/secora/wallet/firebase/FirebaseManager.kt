// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: FirebaseManager.kt
 *
 * This object manages fetching the FCM registration token.
 *
 * This manager acts as the single entry point for all Firebase-related operations
 * within the application.
 */
package com.infineon.secora.wallet.firebase

import com.google.firebase.messaging.FirebaseMessaging
import com.infineon.secora.wallet.client.operations.common.logger.Logger
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.data.local.preference.PreferenceKey

object FirebaseManager {

    private val logger: Logger = Logger.getNewLogger(FirebaseManager::class.java.name)

    /**
     * Fetches the Firebase Cloud Messaging (FCM) registration token.
     * @param onSuccess callback to handle success case
     * @param onFailure callback to handle error case
     */
    fun fetchToken(onSuccess: (String) -> Unit,onFailure: (String?) -> Unit) {
        FirebaseMessaging.getInstance().token
            .addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    val token = task.result ?: ""
                    logger.debug("fcm :: fetchToken, Success : ${token.takeLast(6)}")
                    onSuccess(token)
                } else {
                    logger.debug("fcm :: fetchToken, Failed : ${task.exception}")
                    onFailure(task.exception?.message)
                }
            }.addOnFailureListener {
                logger.debug("fetchToken, Failed : $it")
                onFailure(it.message)
            }
    }

    /**
     * If token still present delete the Firebase Cloud Messaging (FCM) registration token.
     * @param shouldDelete to call api only when needed
     */
    fun deleteToken(shouldDelete: Boolean) {
        if (shouldDelete) {
            FirebaseMessaging.getInstance().deleteToken()
                .addOnCompleteListener { task ->
                    if (task.isSuccessful) {
                        logger.debug("fcm :: token deleted")
                        StorageRepository.clearString(PreferenceKey.FCM_TOKEN)
                    } else {
                        logger.debug("fcm :: token delete failed")
                    }
                }.addOnFailureListener {
                    logger.debug("fcm :: token delete failed onFail")
                }
        }
    }

}