// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: NotificationHelper.kt holds the shared pieces of posting a local notification: creating a
 * notification channel once, checking that the app may post notifications, building the "open the app"
 * pending intent and cancelling a notification. Every place that posts a notification uses it instead of
 * repeating the channel and intent code.
 **/
package com.infineon.secora.wallet.utils.helper

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat

/**
 * Shared helpers for local notifications.
 */
object NotificationHelper {

    /**
     * Creates the notification channel when it does not exist yet. Creating an existing channel is a no-op, so this
     * is safe to call before every notification.
     *
     * @param context Any context.
     * @param channelId Id of the channel.
     * @param channelName User-visible name of the channel.
     * @param importance One of the `NotificationManager.IMPORTANCE_*` values.
     * @return The [NotificationManager] used, so the caller can post with it.
     */
    fun ensureChannel(context: Context, channelId: String, channelName: String, importance: Int): NotificationManager {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (notificationManager.getNotificationChannel(channelId) == null) {
            notificationManager.createNotificationChannel(NotificationChannel(channelId, channelName, importance))
        }
        return notificationManager
    }

    /**
     * Whether the app may post notifications right now (notifications are not switched off for the app).
     *
     * @param context Any context.
     * @return `true` when notifications are enabled.
     */
    fun canPostNotifications(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled()

    /**
     * Builds the pending intent that brings the app's launcher activity to the front when a notification is tapped.
     *
     * @param context Any context.
     * @param requestCode Request code of the pending intent; use a different one per notification kind.
     * @return The pending intent, or `null` when the app has no launcher activity.
     */
    fun launchAppPendingIntent(context: Context, requestCode: Int): PendingIntent? {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        } ?: return null
        return PendingIntent.getActivity(
            context,
            requestCode,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /**
     * Cancels a notification that this app posted.
     *
     * @param context Any context.
     * @param notificationId Id the notification was posted with.
     */
    fun cancel(context: Context, notificationId: Int) {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(notificationId)
    }
}
