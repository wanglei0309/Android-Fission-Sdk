// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: WearableStatusMonitor.kt is a shared poller that reads the Bluetooth connection, body status and CVM
 * state of the wearable and delivers a WearableStatus snapshot to the screens that show the CDCVM status chips and
 * hand icon.
 **/
package com.infineon.secora.wallet.cdcvm

import android.app.NotificationManager
import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.infineon.secora.wallet.R
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import com.infineon.secora.wallet.domain.wearable.ble.BluetoothStateManager
import com.infineon.secora.wallet.domain.wearable.ble.BluetoothUiStateManager
import com.infineon.secora.wallet.logger.ApplicationLogger
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import com.infineon.secora.wallet.ui.fragment.WearableSettingFragment.Companion.isCardDeletionInProgress
import com.infineon.secora.wallet.utils.constants.Constants
import com.infineon.secora.wallet.utils.helper.NotificationHelper
import com.infineon.secora.wallet.utils.helper.SecureElementScriptCoordinator
import com.infineon.secora.wearable.cdcvm.CvmBleStatus
import com.infineon.secora.wearable.cdcvm.CvmState
import com.infineon.secora.wearable.cdcvm.PaWindowTracker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Shared wearable-status poller used by every screen that shows the CDCVM status (the card list,
 * device detail and wearable settings chips, and the device-list hand icon).
 *
 * While its owner is started it polls every [intervalMs]: the Bluetooth connection state, the
 * Skyfall on-body / off-body status, and — when connected — GET CVM STATE for the verified flag. It
 * also re-polls immediately when the Bluetooth connection state changes. Each snapshot is delivered
 * to [onUpdate] on the main thread as a [WearableStatus].
 *
 * A poll is skipped while [canPoll] is false (default: a secure-element script is running) or another
 * CDCVM operation is running ([CdcvmApi.isBusy]), so the periodic GET CVM STATE never interleaves
 * with a register / delink / install / add-card exchange or with a setup, verify or reset.
 * Screens that run their own BLE flows can pass a stricter predicate.
 *
 * @property onUpdate Called on the main thread with each resolved [WearableStatus].
 * @property canPoll Guard evaluated before every read; `false` skips the tick and keeps the last state.
 * @property attemptOnboard When `true`, a device reporting no passcode is onboarded before the state
 *   is reported (matches the card list's behaviour); most screens leave this `false`.
 * @property intervalMs Foreground poll cadence in milliseconds. Explicit refreshes can run sooner.
 *
 * The verified flag needs two things: the wearable's Payment Authorisation (PA) status bit is high, AND this
 * phone explicitly unlocked payments in the current Bluetooth connection (see [CdcvmUnlockSession]) within
 * [PaWindowTracker.PA_WINDOW_MS]. The PA window belongs to the wearable, so a window another phone opened,
 * or one left over from before a reconnect, is not reported as unlocked here.
 */
class WearableStatusMonitor(
    private val onUpdate: (WearableStatus) -> Unit,
    private val canPoll: () -> Boolean = { !SecureElementScriptCoordinator.isScriptRunning() },
    private val attemptOnboard: Boolean = false,
    private val intervalMs: Long = DEFAULT_INTERVAL_MS
) {

    private var polling = false
    private var attachedOwner: LifecycleOwner? = null
    private var appContext: Context? = null
    private var initialEmittedForDevice = false

    /**
     * Starts polling tied to [owner]'s STARTED state; stops and restarts automatically with the
     * lifecycle. Call once (e.g. from `onViewCreated`) with the view lifecycle owner.
     */
    fun attach(owner: LifecycleOwner, context: Context) {
        val appContext = context.applicationContext
        this.attachedOwner = owner
        this.appContext = appContext
        val currentlyConnected = isWearableConnected(appContext)
        val currentNfc = isNfc()
        val currentSeId = CdcvmApi.activeDeviceId()

        val sameDeviceStatus = sharedLastStatus?.takeIf { sharedTrackedSeId == currentSeId }
        val freshStatus = sameDeviceStatus?.takeIf {
            SystemClock.elapsedRealtime() - sharedLastStatusAtMs <= CACHE_MAX_AGE_MS
        }

        val statusToEmit = when {
            freshStatus != null &&
                    freshStatus.connected == currentlyConnected &&
                    freshStatus.isNfc == currentNfc -> freshStatus
            currentlyConnected -> {
                val trackedPresence = sharedBodyTracker.presence.takeIf { sharedTrackedSeId == currentSeId }
                val initialPresence = trackedPresence?.takeIf { it != BodyPresenceTracker.Presence.UNKNOWN }
                    ?: sameDeviceStatus?.presence?.takeIf { it != BodyPresenceTracker.Presence.UNKNOWN }
                    ?: WearableHandState.handFor(currentSeId).let { hand ->
                        when (hand) {
                            WearableHandState.Hand.ON_BODY, WearableHandState.Hand.VERIFIED -> BodyPresenceTracker.Presence.ON_BODY
                            WearableHandState.Hand.OFF_BODY -> BodyPresenceTracker.Presence.OFF_BODY
                            else -> BodyPresenceTracker.Presence.UNKNOWN
                        }
                    }.takeIf { it != BodyPresenceTracker.Presence.UNKNOWN }
                    ?: BodyPresenceTracker.Presence.ON_BODY

                WearableStatus(
                    connected = true,
                    isNfc = currentNfc,
                    presence = initialPresence,
                    verified = freshStatus?.verified ?: false,
                    cvm = sameDeviceStatus?.cvm ?: buildCvmSummary(currentSeId ?: "", null)
                )
            }
            else -> {
                WearableStatus(
                    connected = false,
                    isNfc = currentNfc,
                    presence = BodyPresenceTracker.Presence.OFF_BODY,
                    verified = false,
                    cvm = null
                )
            }
        }
        onUpdate(statusToEmit)
        val listener: () -> Unit = { owner.lifecycleScope.launch { pollOnce(appContext) } }
        owner.lifecycleScope.launch {
            owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                BluetoothUiStateManager.register(appContext, listener)
                try {
                    while (true) {
                        // When canPoll is false (a BLE flow / SE script owns the transport at the
                        // moment we tried), pollOnce returns false without emitting. Retry on a
                        // short cadence instead of the full intervalMs so the chips update as soon
                        // as the transport frees up, rather than staying stale for one full poll
                        // window (the "~10 s to update on navigation" symptom).
                        val delivered = pollOnce(appContext)
                        delay(if (delivered) intervalMs else SKIPPED_RETRY_MS)
                    }
                } finally {
                    BluetoothUiStateManager.unregister(listener)
                }
            }
        }
    }

    /**
     * Requests an immediate one-shot poll off the periodic cadence (e.g. after a connect or a device
     * clear). No-op until [attach] has been called.
     */
    fun requestPoll() {
        val owner = attachedOwner ?: return
        val context = appContext ?: return
        owner.lifecycleScope.launch { pollOnce(context) }
    }

    /**
     * Reads one snapshot and reports it; overlapping calls (loop + Bluetooth edge) are coalesced.
     *
     * @return `true` when a [WearableStatus] was emitted this tick; `false` when the tick was
     *     skipped (another poll in flight, deletion in progress, or [canPoll] said no). The caller
     *     uses that to back off less aggressively when the transport is busy so the chips update
     *     as soon as it frees up.
     */
    private suspend fun pollOnce(context: Context): Boolean {
        if (polling || isCardDeletionInProgress) return false
        polling = true
        try {
            val nfc = isNfc()
            val connected = isWearableConnected(context)

            val seId = CdcvmApi.activeDeviceId()

            if (nfc || !connected || seId == null) {
                resetAndEmitDisconnectedState(nfc, connected)
                return true
            }

            // Busy: keep the last reported state rather than contending with an in-flight exchange,
            // whether that is an SE script or another CDCVM operation (setup, verify, reset...).
            if (!canPoll() || CdcvmApi.isBusy()) return false

            resetTrackerIfDeviceChanged(seId)
            val bodyStatus = CdcvmApi.readBodyStatus(context)
            val presence = sharedBodyTracker.update(bodyStatus)
            checkAndTriggerOffBodyNotification(context, bodyStatus, presence)
            val unlockWindowOpen = trackUnlockWindow(seId, bodyStatus)

            if (!initialEmittedForDevice) {
                initialEmittedForDevice = true
                // Emit initial connected state with actual body presence so Bluetooth & chips update immediately.
                val initialCvm = buildCvmSummary(seId, null)
                emit(
                    WearableStatus(
                        connected = true,
                        isNfc = false,
                        presence = presence,
                        verified = unlockWindowOpen && initialCvm?.needsPasscodeSetup == false,
                        cvm = initialCvm
                    )
                )
            }

            // Once we know the passcode is set for this wearable, we no longer need to poll GET
            // CVM STATE — body / payment states come from the BLE body-status frame we already
            // read above, and the app publishes WearableCvmSummary.PROVISIONED. The persisted
            // marker is written when UC-01 Setup succeeds and cleared when UC-09 Reset succeeds,
            // so a real GET CVM STATE only runs when we haven't yet observed the passcode-set
            // condition for this SE ID.
            val state = readCvmStateIfRequired(context, seId)

            saveBlockedStateIfRequired(seId, state)

            // Build the app-side summary the UI actually consumes. When we skipped GET CVM STATE
            // because the passcode is known-set, publish PROVISIONED — blocked / retries default
            // to their "no obstacle" values and any real blocked condition surfaces on the next
            // verify attempt. Otherwise map the real CvmState we read.
            val cvm = buildCvmSummary(seId, state)

            emit(
                WearableStatus(
                    connected = true,
                    isNfc = false,
                    presence = presence,
                    verified = unlockWindowOpen && cvm?.needsPasscodeSetup == false,
                    cvm = cvm
                )
            )

            return true
        } finally {
            polling = false
        }
    }

    /**
     *  isWearableConnected(): method is used to check whether the wearable is connected or not
     *
     * @param context
     * @return true if the wearable is connected, false otherwise
     */
    private fun isWearableConnected(context: Context): Boolean {
        val selectedSeId = StorageRepository.readString(
            PreferenceKey.DEVICE_SE_ID
        )

        return BluetoothStateManager.isBluetoothTurnedOn(context) &&
                BluetoothStateManager.isDeviceConnected(selectedSeId, context)
    }

    /**
     *  resetAndEmitDisconnectedState(): method is used to reset the body tracker and the tracked SE ID
     *
     * @param nfc
     * @param connected
     */
    private fun resetAndEmitDisconnectedState(
        nfc: Boolean,
        connected: Boolean
    ) {
        sharedBodyTracker.reset()
        sharedTrackedSeId = null
        sharedLastStatus = null
        initialEmittedForDevice = false
        synchronized(offBodyStateLock) {
            wasConfirmedOnBody = false
        }
        appContext?.let { cancelOffBodyNotification(it) }
        // A reconnect needs a fresh unlock on this phone.
        CdcvmUnlockSession.reset()
        paWindow.reset()
        paWindowSeId = null

        emit(
            WearableStatus(
                connected = connected && !nfc,
                isNfc = nfc,
                presence = BodyPresenceTracker.Presence.OFF_BODY,
                verified = false,
                cvm = null
            )
        )
    }

    /**
     * Feeds the PA bit into the shared [paWindow] and tells whether the unlock window is open.
     *
     * An unavailable status is not fed: a failed read says nothing about the bit and must not end
     * the window. The window is dropped when another wearable is selected.
     *
     * @return `true` when the PA bit is set and the window started by its last rise is still within
     *     [PaWindowTracker.PA_WINDOW_MS]; `false` for a stale bit that outlived the window.
     */
    private fun trackUnlockWindow(seId: String, bodyStatus: CvmBleStatus): Boolean {
        if (seId != paWindowSeId) {
            paWindow.reset()
            paWindowSeId = seId
            initialEmittedForDevice = false
        }
        val nowMs = SystemClock.elapsedRealtime()
        // A new Bluetooth link (a reconnect) starts locked until the user unlocks on this phone.
        CdcvmUnlockSession.onLink(seId, BluetoothStateManager.activeProtocol?.let { System.identityHashCode(it) } ?: 0)
        if (bodyStatus.isAvailable) {
            when (paWindow.onSample(bodyStatus.isPaTimerActive, nowMs)) {
                PaWindowTracker.Transition.ARMED -> Log.i(LOG_TAG, "[CDCVM] PA window armed")
                PaWindowTracker.Transition.EXPIRED -> {
                    Log.i(LOG_TAG, "[CDCVM] PA window ended (lock)")
                    CdcvmUnlockSession.clear(seId)
                }
                PaWindowTracker.Transition.UNCHANGED -> Unit
            }
            if (!bodyStatus.isPaTimerActive) CdcvmUnlockSession.clearUnlessJustUnlocked(seId, nowMs)
        }
        // The wearable's window being open is not enough: this phone must have unlocked it.
        return bodyStatus.isPaTimerActive && CdcvmUnlockSession.isUnlocked(seId, nowMs)
    }

    /**
     *  resetTrackerIfDeviceChanged(): method is used to reset the body tracker and the tracked SE ID
     *
     * @param seId
     */
    private fun resetTrackerIfDeviceChanged(seId: String) {
        if (seId == sharedTrackedSeId) return

        sharedBodyTracker.reset()
        sharedLastCvmReadAtMs = 0L
        sharedLastCvmState = null
        sharedLastStatus = null
        sharedTrackedSeId = seId
        synchronized(offBodyStateLock) {
            wasConfirmedOnBody = false
        }
    }

    /** Notification actions evaluated during body presence transitions. */
    internal enum class NotificationAction {
        NONE,
        NOTIFY,
        CANCEL
    }

    /**
     * Evaluates what notification action should be taken based on sensor read and debounced presence.
     * Thread-safe and isolated from Android system services for robust unit testing.
     */
    internal fun evaluateOffBodyNotificationAction(
        bodyStatus: CvmBleStatus,
        presence: BodyPresenceTracker.Presence,
        currentTimeMs: Long = SystemClock.elapsedRealtime()
    ): NotificationAction {
        synchronized(offBodyStateLock) {
            return when {
                bodyStatus.isAvailable && bodyStatus.isOnBody -> {
                    if (!wasConfirmedOnBody) {
                        wasConfirmedOnBody = true
                        NotificationAction.CANCEL
                    } else {
                        NotificationAction.NONE
                    }
                }
                wasConfirmedOnBody && presence == BodyPresenceTracker.Presence.OFF_BODY -> {
                    wasConfirmedOnBody = false
                    if (lastOffBodyNotificationMs == 0L || currentTimeMs - lastOffBodyNotificationMs > OFF_BODY_NOTIFICATION_DEBOUNCE_MS) {
                        lastOffBodyNotificationMs = currentTimeMs
                        NotificationAction.NOTIFY
                    } else {
                        NotificationAction.NONE
                    }
                }
                else -> NotificationAction.NONE
            }
        }
    }

    /**
     * Synchronizes and evaluates whether an off-body transition should fire a local notification,
     * and cancels the notification when the wearable returns on-body.
     */
    internal fun checkAndTriggerOffBodyNotification(
        context: Context,
        bodyStatus: CvmBleStatus,
        presence: BodyPresenceTracker.Presence
    ) {
        when (evaluateOffBodyNotificationAction(bodyStatus, presence)) {
            NotificationAction.CANCEL -> cancelOffBodyNotification(context)
            NotificationAction.NOTIFY -> triggerOffBodyNotification(context)
            NotificationAction.NONE -> Unit
        }
    }

    /**
     * Cancels any active off-body notification when the wearable returns on-body or disconnects.
     *
     * @param context Context used to reach the notification manager.
     */
    internal fun cancelOffBodyNotification(context: Context) {
        try {
            NotificationHelper.cancel(context, OFF_BODY_NOTIFICATION_ID)
        } catch (e: Exception) {
            notificationLogger.error("Error cancelling off-body notification: ${e.javaClass.simpleName}")
        }
    }

    /**
     * Posts a local notification alerting the user that the wearable is off-body.
     *
     * The channel decides sound, vibration and importance (API 26+), so the builder does not repeat them. The lock
     * screen shows a generic public version, not the message.
     *
     * @param context Context used to build and post the notification.
     */
    internal fun triggerOffBodyNotification(context: Context) {
        try {
            if (!NotificationHelper.canPostNotifications(context)) {
                notificationLogger.debug("Cannot trigger off-body notification: notifications are disabled")
                return
            }
            val notificationManager = NotificationHelper.ensureChannel(
                context,
                WEARABLE_STATUS_CHANNEL_ID,
                context.getString(R.string.wearable_status_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            )
            val title = context.getString(R.string.wearable_off_body_notification_title)
            val message = context.getString(R.string.wearable_off_body_notification_message)

            val publicVersion = NotificationCompat.Builder(context, WEARABLE_STATUS_CHANNEL_ID)
                .setSmallIcon(R.drawable.secora_wallet_icon)
                .setContentTitle(title)
                .build()
            val notificationBuilder = NotificationCompat.Builder(context, WEARABLE_STATUS_CHANNEL_ID)
                .setSmallIcon(R.drawable.secora_wallet_icon)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
                .setAutoCancel(true)
            NotificationHelper.launchAppPendingIntent(context, OFF_BODY_NOTIFICATION_REQUEST_CODE)?.let {
                notificationBuilder.setContentIntent(it)
            }
            notificationManager.notify(OFF_BODY_NOTIFICATION_ID, notificationBuilder.build())
        } catch (e: Exception) {
            notificationLogger.error("Error posting off-body notification: ${e.javaClass.simpleName}")
        }
    }

    /**
     *  readCvmStateIfRequired(): method is used to read the CVM state if required
     *
     * @param context
     * @param seId
     * @return CvmState
     */
    private suspend fun readCvmStateIfRequired(
        context: Context,
        seId: String
    ): CvmState? {
        val passcodeKnownSet = StorageRepository.readBoolean(
            PreferenceKey.passcodeSetKey(seId)
        )

        if (passcodeKnownSet || !attemptOnboard) {
            return null
        }

        // The tick is now short, but onboarding plus GET CVM STATE are real APDU exchanges: keep
        // them at the previous 8 s pace and hand back the last result in between so the UI does
        // not flicker to "unknown".
        val now = SystemClock.elapsedRealtime()
        if (now - sharedLastCvmReadAtMs < CVM_STATE_READ_INTERVAL_MS) {
            return sharedLastCvmState
        }
        sharedLastCvmReadAtMs = now

        // Background reads never queue behind a user's CDCVM operation: when one is running the read
        // is skipped, the last state is kept and the next tick tries again.
        val onboarding = CdcvmApi.onboard(context, waitIfBusy = false)
        if (CdcvmApi.isBusyOutcome(onboarding)) {
            sharedLastCvmReadAtMs = 0L
            return sharedLastCvmState
        }
        if (!onboarding.isSuccess) {
            sharedLastCvmState = null
            return null
        }

        val stateRead = CdcvmApi.readState(context, waitIfBusy = false)
        if (CdcvmApi.isBusyOutcome(stateRead)) {
            sharedLastCvmReadAtMs = 0L
            return sharedLastCvmState
        }
        return (stateRead as? CdcvmOutcome.Success)?.state?.also { state ->
            sharedLastCvmState = state
            if (state.isPasscodeSet) {
                StorageRepository.saveBoolean(
                    PreferenceKey.passcodeSetKey(seId),
                    true
                )
            }
        }
    }

    /**
     *  saveBlockedStateIfRequired(): method is used to save the blocked state if required
     *
     * @param seId
     * @param state
     */
    private fun saveBlockedStateIfRequired(
        seId: String,
        state: CvmState?
    ) {
        if (state?.isBlocked != true) return

        StorageRepository.saveBoolean(
            PreferenceKey.deviceBlockedSetKey(seId),
            true
        )
    }

    /**
     *  buildCvmSummary(): method is used to build the CVM summary
     *
     * @param seId
     * @param state
     * @return WearableCvmSummary
     */
    private fun buildCvmSummary(
        seId: String,
        state: CvmState?
    ): WearableCvmSummary? {
        val passcodeKnownSet = StorageRepository.readBoolean(
            PreferenceKey.passcodeSetKey(seId)
        )

        if (passcodeKnownSet) {
            val isDeviceBlocked = StorageRepository.readBoolean(
                PreferenceKey.deviceBlockedSetKey(seId)
            )

            return WearableCvmSummary(
                needsPasscodeSetup = false,
                isBlocked = isDeviceBlocked
            )
        }

        return state?.let {
            WearableCvmSummary(
                needsPasscodeSetup = it.needsPasscodeSetup(),
                isBlocked = it.isBlocked
            )
        }
    }

    /** Delivers [status] to the caller. */
    private fun emit(status: WearableStatus) {
        sharedLastStatus = status
        sharedLastStatusAtMs = SystemClock.elapsedRealtime()
        onUpdate(status)
    }

    /**
     * Checks whether the stored device name contains the NFC device model.
     *
     * @return `true` if the selected device is an NFC device, `false` otherwise or when the device name cannot be
     *   read.
     */
    private fun isNfc(): Boolean =
        runCatching {
            StorageRepository.readString(PreferenceKey.DEVICE_NAME).contains(Constants.NFC_DEVICE_MODEL)
        }.getOrDefault(false)

    internal companion object {
        /** Foreground poll cadence; one tick reads only the body-status frame. */
        const val DEFAULT_INTERVAL_MS = 30_000L

        /** Minimum gap between onboard + GET CVM STATE reads while the passcode is not yet known. */
        const val CVM_STATE_READ_INTERVAL_MS = 8_000L

        /** Logcat tag shared with the SDK so one filter shows both sides. */
        const val LOG_TAG = "wearable-sdk"

        /**
         * PA window state shared by every monitor instance, so a screen that starts polling while
         * a window is already running does not mistake it for a fresh one. Touched on the main
         * thread only.
         */
        val paWindow = PaWindowTracker()

        /** SE ID that [paWindow] belongs to, or `null` when nothing is tracked. */
        var paWindowSeId: String? = null

        /**
         * Wearable status state shared across monitor instances for the active device,
         * so navigating between screens (e.g. Available Devices, Card List / Passcode)
         * immediately renders the known presence without flickering to unknown/uninitialized state.
         * Touched on the main thread only.
         */
        private val sharedBodyTracker = BodyPresenceTracker(offBodyThreshold = OFF_BODY_CONFIRM_SAMPLES)
        private var sharedTrackedSeId: String? = null
        private var sharedLastStatus: WearableStatus? = null

        /** [SystemClock.elapsedRealtime] at which [sharedLastStatus] was emitted. */
        private var sharedLastStatusAtMs = 0L

        /** Keep the existing four-second freshness limit when the poll cadence changes. */
        private const val CACHE_MAX_AGE_MS = 4_000L
        private var sharedLastCvmReadAtMs = 0L
        private var sharedLastCvmState: CvmState? = null

        /**
         * Consecutive off-body readings needed before the wearable counts as off the body. Two instead of one keeps a
         * single noisy sensor read from flipping the shown status or firing the off-body notification.
         */
        private const val OFF_BODY_CONFIRM_SAMPLES = 2

        /** Pending-intent request code of the off-body notification. */
        private const val OFF_BODY_NOTIFICATION_REQUEST_CODE = 1001

        /** Logger of the off-body notification code. */
        private val notificationLogger: ApplicationLogger = getApplicationLogger(WearableStatusMonitor::class.java.simpleName)

        /** Channel ID for wearable status notifications. */
        internal const val WEARABLE_STATUS_CHANNEL_ID = "wearable_status_channel"

        /** Fixed notification ID for off-body notification so new updates replace previous ones. */
        internal const val OFF_BODY_NOTIFICATION_ID = 1001

        /** Lock for off-body notification state synchronization. */
        private val offBodyStateLock = Any()

        /** Tracks whether the wearable was confirmed on-body by a real sensor read. */
        @Volatile
        private var wasConfirmedOnBody = false

        /** Timestamp of the last off-body notification to prevent spam. */
        @Volatile
        private var lastOffBodyNotificationMs = 0L

        /** Debounce duration to prevent notification spam if the wearable sensor flaps. */
        internal const val OFF_BODY_NOTIFICATION_DEBOUNCE_MS = 10_000L

        /** Clears the off-body notification state and the shared presence tracker. Tests only. */
        @VisibleForTesting
        internal fun resetOffBodyState() {
            synchronized(offBodyStateLock) {
                wasConfirmedOnBody = false
                lastOffBodyNotificationMs = 0L
                sharedBodyTracker.reset()
            }
        }

        /** Whether the wearable was last confirmed on the body. Tests only. */
        @VisibleForTesting
        internal fun isConfirmedOnBody(): Boolean = synchronized(offBodyStateLock) { wasConfirmedOnBody }

        /** Time of the last off-body notification, or 0 when none was posted. Tests only. */
        @VisibleForTesting
        internal fun getLastOffBodyNotificationMs(): Long = synchronized(offBodyStateLock) { lastOffBodyNotificationMs }

        /**
         * Retry delay used when a poll was skipped (transport busy, deletion in progress). Long
         * enough not to spin while a genuinely long-running flow holds the transport, but distinct
         * from the normal cadence so a skipped tick isn't punished with a full [DEFAULT_INTERVAL_MS]
         * wait before the chips can refresh.
         */
        private const val SKIPPED_RETRY_MS = 10_000L
    }
}
