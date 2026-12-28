// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: FcmMessagingService.kt
 *
 * This service extends [com.google.firebase.messaging.FirebaseMessagingService] to handle
 * **Firebase Cloud Messaging (FCM)** events.
 *
 * Responsibilities include:
 * - Receiving and persisting FCM registration tokens
 * - Handling incoming FCM messages containing notification and data payloads
 * - Processing message data
 * - Displaying local notifications to the user
 */

package com.infineon.secora.wallet.firebase

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.infineon.secora.wallet.R
import com.infineon.secora.wallet.client.operations.common.logger.Logger
import com.infineon.secora.wallet.client.util.AppDispatchers
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import com.infineon.secora.wallet.domain.walletsdk.WalletRepository
import com.infineon.secora.wallet.utils.Utils
import com.infineon.secora.wallet.utils.constants.BundleKey
import com.infineon.secora.wallet.utils.constants.Constants
import com.infineon.secora.wallet.utils.constants.Constants.DEVICE_RESUME_UPDATE
import com.infineon.secora.wallet.utils.constants.Constants.DEVICE_SUSPEND_UPDATE
import com.infineon.secora.wallet.utils.constants.Constants.ACTION_FORCE_LOGOUT
import com.infineon.secora.wallet.utils.constants.Constants.ACTION_FORCE_REFRESH_TXN
import com.infineon.secora.wallet.utils.constants.Constants.DEVICE_LOGOUT
import com.infineon.secora.wallet.domain.redigitize.RedigitizeCoordinator
import com.infineon.secora.wallet.domain.redigitize.RedigitizeManager
import com.infineon.secora.wallet.utils.helper.CardRedigitizeHelper
import com.infineon.secora.wallet.utils.helper.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class FirebaseMessageService : FirebaseMessagingService() {
    private val logger = Logger.getNewLogger(FirebaseMessageService::class.java.name.toString())
    private val titleKey = "title"

    /**
     * Called whenever a new Firebase Cloud Messaging (FCM) registration token is generated.
     *
     * This method stores the updated token in shared preferences so it can be
     * accessed later for push notification registration or backend synchronization.
     *
     * @param token The newly generated FCM token for this device.
     */
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        logger.debug(" :: fcm :: onNewToken : ${token.takeLast(6)}")
        StorageRepository.saveString(PreferenceKey.FCM_TOKEN, token)
    }

    /** Receives an FCM message and passes it to the wallet notification handling. */
    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        handleSecoraWalletNotifications(remoteMessage)
    }

    /**
     * Checks if the received message type corresponds to a redigitization notification.
     *
     * @param msgType The message type string received in the notification payload.
     * @return `true` if the message indicates a redigitization event, `false` otherwise.
     */
    private fun checkIsRedigitizeMsg(msgType: String): Boolean {
        return Constants.REDIGITIZE_TYPES.any { it.equals(msgType, ignoreCase = true) }
    }

    /**
     * Hands a redigitization message to the redigitization flow. No notification is shown for it:
     * - `RE_DIGITIZE_TOKEN` (advice): the card is shown in the Redigitize state, nothing else runs.
     * - `RE_DIGITIZE_PROVISION`: the provisioning APDUs are ready; the flow continues (or runs them when the card list
     *   is open, or at the next tap).
     * The card is no longer marked completed here: the flow marks it when the provisioning APDUs ran and the
     * provision status was reported.
     *
     * @param isRedigitizeMsg Flag indicating whether the message is a redigitization message.
     * @param msgType The message type received in the notification payload.
     * @param entityId The entity ID or digitization reference number from the notification payload.
     */
    private fun handleRedigitizeMessage(
        isRedigitizeMsg: Boolean,
        msgType: String,
        entityId: String
    ) {
        if (!isRedigitizeMsg) return
        val targetEntityId = entityId.ifBlank {
            StorageRepository.readString(PreferenceKey.DIGITIZATION_REFERENCE_NUMBER)
        }
        logger.debug("FCM RE_DIGITIZE received for entityId=$targetEntityId, msgType=$msgType")
        if (targetEntityId.isBlank()) return
        val push = RedigitizeManager.pushOf(msgType) ?: return
        if (push == RedigitizeCoordinator.Push.ADVICE) {
            // A new advice: an earlier completion mark of the card no longer counts.
            CardRedigitizeHelper.clearCompletion(targetEntityId, entityId)
        }
        CoroutineScope(AppDispatchers.IO).launch {
            RedigitizeManager.coordinator.handlePush(push, targetEntityId)
        }
    }

    /**
     * Handles detach device notification by persisting device information and notifying navigation listeners.
     *
     * @param notificationTitle The title of the incoming notification.
     * @param rawData The raw key-value data map from the FCM message payload.
     */
    private fun handleDetachDeviceNotification(notificationTitle: String, rawData: Map<String, String>) {
        val isDetach = notificationTitle == getString(R.string.notification_detach_device) ||
                notificationTitle == getString(R.string.notification_detach_device_with_underscore)
        if (!isDetach) return

        val data = mutableMapOf<String, String?>()
        rawData[BundleKey.PAYMENT_APP_INSTANCE_ID]?.let {
            data[BundleKey.PAYMENT_APP_INSTANCE_ID] = it
        }
        val fcmSeId = rawData[BundleKey.DEVICE_SE_ID] ?: rawData[Constants.FCM_KEY_DEVICE_SE_ID]
        val fcmDeviceName = rawData[BundleKey.DEVICE_NAME]
        if (!fcmSeId.isNullOrBlank() && !fcmDeviceName.isNullOrBlank()) {
            StorageRepository.saveString(PreferenceKey.DEVICE_SE_ID, fcmSeId)
            StorageRepository.saveString(PreferenceKey.DEVICE_NAME, fcmDeviceName)
        }
        rawData[BundleKey.DEVICE_SE_ID]?.let { data[BundleKey.DEVICE_SE_ID] = it }
        EventBus.post(Constants.ACTION_NAVIGATE_LISTENER, data)
    }

    /**
     * Processes registration code from add-card notification and registers with TDS in background.
     *
     * @param notificationTitle The title of the incoming notification.
     * @param rawData The raw key-value data map from the FCM message payload.
     * @return `true` if this was an add-card notification with registration code processed, `false` otherwise.
     */
    private fun handleAddCardRegistrationCode(notificationTitle: String, rawData: Map<String, String>): Boolean {
        if (notificationTitle == getString(R.string.add_card_notification)) {
            rawData[Constants.REGISTRATION_CODE2]?.let { code ->
                rawData[Constants.TOKEN_UNIQUE_REFERENCE_NO]?.let { ref ->
                    CoroutineScope(AppDispatchers.IO).launch {
                        WalletRepository.registerTDS(
                            registrationCode = code,
                            digitizationReferenceNumber = ref
                        )
                    }
                    return true
                }
            }
        }
        return false
    }

    /**
     * Handles an FCM message of the wallet. It forces a logout for a device logout message, ignores the message
     * (and deletes the FCM token) if the user is not logged in, handles a redigitization message, stores the SE ID and
     * device name and posts a navigation event for a device detach message, registers a card for an add card message,
     * posts the refresh, toggle and card events to the screens, and shows a local notification unless the message is
     * an add card, provision update, or redigitization message.
     *
     * @param remoteMessage The received FCM message.
     */
    private fun handleSecoraWalletNotifications(remoteMessage: RemoteMessage) {
        val rawData = remoteMessage.data
        val msgType = rawData[BundleKey.MSG_TYPE] ?: ""
        val notificationTitle = rawData[titleKey]
            ?: rawData[Constants.FCM_KEY_NOTIFICATION_TITLE]
            ?: remoteMessage.notification?.title
            ?: msgType
        logger.debug("Firebase Notification keys: ${rawData.keys.sorted()}")
        logger.debug(" :: fcm :: notificationTitle : $notificationTitle")

        if (msgType.equals(DEVICE_LOGOUT, ignoreCase = true)) {
            FirebaseManager.deleteToken(StorageRepository.readString(PreferenceKey.FCM_TOKEN).isNotEmpty())
            EventBus.post(ACTION_FORCE_LOGOUT)
        }

        if (Utils.isUserNotLoggedIn()) {
            logger.debug(" :: User not logged in")
            FirebaseManager.deleteToken(StorageRepository.readString(PreferenceKey.FCM_TOKEN).isNotEmpty())
            return
        }

        val entityId = rawData[BundleKey.ENTITY_ID] ?: ""
        val isRedigitizeMsg = checkIsRedigitizeMsg(msgType)
        handleRedigitizeMessage(isRedigitizeMsg, msgType, entityId)

        val isTransactionNotification = notificationTitle.equals(getString(R.string.txn_notification_title), true)
        handleDetachDeviceNotification(notificationTitle, rawData)
        val notificationNotRequired = handleAddCardRegistrationCode(notificationTitle, rawData)

        EventBus.post(ACTION_FORCE_REFRESH_TXN)
        val dataPayload = mapOf(
            BundleKey.MSG_TYPE to msgType,
            BundleKey.ENTITY_ID to entityId,
            BundleKey.DEVICE_NAME to (rawData[BundleKey.DEVICE_NAME] ?: ""),
        )

        checkActiveSuspendState(dataPayload)
        // No host-maintained routing state: each screen subscribes via repeatOnLifecycle, so only the
        // visible Fragment handles its action. Mirrors former exclusive when-branch behavior without
        // requiring the integrator to call SDK APIs from UI code.
        if (!isTransactionNotification) {
            EventBus.post(Constants.ACTION_LISTENER)
        }
        EventBus.post(Constants.ACTION_TOGGLE, dataPayload)
        EventBus.post(Constants.ACTION_CARD, dataPayload)
        // A redigitization message only updates the card (the events above refresh the card list): no notification.
        if (isRedigitizeMsg) {
            logger.debug("Skipping notification for redigitization message")
            return
        }
        logger.debug(":: isTransactionNotification : $isTransactionNotification")
        // No notification for add card or provision update messages.
        if (notificationNotRequired ||
            notificationTitle.equals(getString(R.string.add_card_notification), ignoreCase = true) ||
            notificationTitle.equals(getString(R.string.card_provision_update), ignoreCase = true)
        ) {
            logger.debug("Skipping notification")
            return
        }
        val pendingIntent = if (isTransactionNotification) getPendingIntent(remoteMessage) else null
        sendNotification(notificationTitle, null, pendingIntent)
    }

    /**
     * Reads FCM device status to check if it is in suspended or active state and posts the event to the UI.
     *
     * @param payload The data payload containing message type and device information.
     */
    private fun checkActiveSuspendState(payload: Map<String, String>) {
        val msgType = payload[BundleKey.MSG_TYPE]
        logger.debug("deviceStatus :: msgType " + msgType);
        if (msgType.equals(DEVICE_RESUME_UPDATE) || msgType.equals(DEVICE_SUSPEND_UPDATE)){
            EventBus.post(Constants.ACTION_DEVICE_STATUS_UPDATE, payload)
        }
    }

    /**
     * Builds pending intent which is required for navigation on notification click.
     *
     * @param remoteMessage The incoming Firebase remote message containing the notification payload.
     * @return [PendingIntent] configured for launching the application to the relevant screen.
     */
    private fun getPendingIntent(remoteMessage: RemoteMessage) : PendingIntent {
        val digitizationReferenceNumber = remoteMessage.data[BundleKey.ENTITY_ID]
            ?: remoteMessage.data[BundleKey.DIGITIZATION_REFERENCE_NUMBER]
            ?: remoteMessage.data[Constants.FCM_KEY_ENTITY_ID_SNAKE]
            ?: ""
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            // Pass fragment info to host app
            putExtra(BundleKey.ENTITY_ID, digitizationReferenceNumber)

            // Ensure only one instance of launcher activity
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return pendingIntent
    }

    /**
     * Builds and displays a local notification with the provided title and optional message.
     *
     * Also creates a notification channel if required (Android 8.0+).
     *
     * @param title The title of the notification.
     * @param message The body message of the notification, or null to show the title only.
     * @param intent pending intent which is required for navigation on notification click.
     */
    private fun sendNotification(title: String, message: String?, intent: PendingIntent?) {
        val channelId = "my_channel_id"
        val notificationId = System.currentTimeMillis().toInt()

        val displayTitle = if (title.isBlank() || title == "null") getString(R.string.notification_default_title) else title

        val notificationBuilder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_launcher_background)
            .setContentTitle(displayTitle)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(intent)
        if (message != null) {
            val displayMsg = if (message.isBlank() || message == "null") getString(R.string.card_update_received_tap_to_view) else message
            notificationBuilder.setContentText(displayMsg)
        }

        val notificationManager =
            getSystemService(NOTIFICATION_SERVICE) as NotificationManager

        NotificationHelper.ensureChannel(this, channelId, "My Notification Channel", NotificationManager.IMPORTANCE_HIGH)

        notificationManager.notify(notificationId, notificationBuilder.build())
    }
}
