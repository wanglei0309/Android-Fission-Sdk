// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: CdcvmApi.kt is the app-module entry point for CDCVM. Its suspend functions run setup, verify, change,
 * reset and state-read operations on the wearable and return a CdcvmOutcome instead of throwing.
 **/
package com.infineon.secora.wallet.cdcvm

import android.content.Context
import android.util.Log
import com.infineon.secora.wallet.client.util.AppDispatchers
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import com.infineon.secora.wallet.attestation.AttestationManager
import com.infineon.secora.wallet.domain.wearable.ble.BluetoothStateManager
import com.infineon.secora.wallet.domain.walletsdk.WalletRepository
import com.infineon.secora.wearable.SecoraWearableSDK
import com.infineon.secora.wearable.cdcvm.CdcvmException
import com.infineon.secora.wearable.cdcvm.CvmBleStatus
import com.infineon.secora.wearable.cdcvm.CvmState
import com.infineon.secora.wearable.cdcvm.VerifyPasscodeResult
import com.infineon.secora.iwearable.IWearable
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import kotlin.coroutines.resume

/**
 * App-module entry point for CDCVM.
 *
 * Every call is a `suspend` function returning a [CdcvmOutcome], so callers never have to handle a
 * raw [CompletableFuture] or map status words themselves. Failures arrive as outcome values rather
 * than exceptions, because a wrong passcode is an ordinary result here, not an error.
 *
 * The wearable is identified by its SE ID. It is read from preferences by default, so screens do not
 * have to thread it through; pass [deviceName] explicitly when acting on a device other than the
 * currently selected one. The SE ID also keys the persisted passcode challenge, so it must be the
 * same value at setup and at verify time.
 *
 * Calls that talk to the wearable run one at a time: each opens its own secure channel, the applet
 * serves one channel at a time, and they all share one BLE link. A call that arrives while another
 * is running waits for it (up to [LOCK_WAIT_TIMEOUT_MS]); background reads pass `waitIfBusy = false`
 * and skip instead. A call that could not get its turn answers [CdcvmOutcome.Failed] with
 * [BUSY_MESSAGE]; see [isBusyOutcome].
 *
 * ```
 * lifecycleScope.launch {
 *     when (val outcome = CdcvmApi.verifyPasscode(requireContext(), "1937")) {
 *         is CdcvmOutcome.Success -> unlockPayments()
 *         is CdcvmOutcome.WrongPasscode -> showRetries(outcome.remainingRetries)
 *         CdcvmOutcome.Blocked -> navigateToRecovery()
 *         else -> showError(outcome.describe())
 *     }
 * }
 * ```
 */
object CdcvmApi {

    /** Logcat tag for body-status diagnostics; matches the SDK's `wearable-sdk` tag for one filter. */
    private const val BODY_LOG_TAG = "wearable-sdk"

    /** Logcat tag for the reset diagnostics; same tag as [BODY_LOG_TAG] so one filter shows both. */
    private const val LOG_TAG = BODY_LOG_TAG

    /** Overall cap on UC-09 Reset including retries. */
    private const val RESET_TOTAL_TIMEOUT_MS = 120_000L

    /** Total number of reset attempts: the first try plus two silent retries. */
    private const val RESET_MAX_ATTEMPTS = 3

    /** Pause before a silent reset retry, so a dropping BLE link gets a moment to settle. */
    private const val RESET_RETRY_DELAY_MS = 1_500L

    /** Upper bound on the backend call that clears the stored CDCVM challenge. */
    private const val BACKEND_CLEAR_TIMEOUT_MS = 30_000L

    /**
     * [CdcvmOutcome.Failed] message that tells a failed backend clear apart from a failed reset on
     * the wearable; see [isBackendClearFailure].
     */
    const val BACKEND_CLEAR_FAILED_MESSAGE = "backend CDCVM clear failed"

    /** Upper bound on a single body-status read, so a silent transport never stalls the poll loop. */
    private const val BODY_STATUS_TIMEOUT_MS = 3_000L

    /** Upper bound for one CDCVM operation (setup, verify, change, state read); see [run]. */
    private const val CALL_TIMEOUT_MS = 45_000L

    /** Outcome reason when no BLE name is stored for the wearable. */
    private const val NO_KIT_NAME = "no BLE name is stored for the wearable"

    /**
     * Upper bound on waiting for another CDCVM operation to finish. Longer than [CALL_TIMEOUT_MS], so
     * a call queued behind one hung operation still gets its turn once that operation times out.
     */
    private const val LOCK_WAIT_TIMEOUT_MS = 60_000L

    /**
     * [CdcvmOutcome.Failed] message for a call that did not run because another CDCVM operation was
     * using the wearable; see [isBusyOutcome].
     */
    const val BUSY_MESSAGE = "another CDCVM operation is running"

    /** Lets only one CDCVM operation talk to the wearable at a time; see [exclusive]. */
    private val operationLock = Mutex()

    /**
     * Reads the CVM state. Backs the chip refresh, the add-card gate and the Payment Authorisation
     * poll.
     *
     * A device with no CVM provisioned is reported as [CdcvmOutcome.Success] carrying an
     * uninitialised [CvmState], not as a failure — the caller's next step is to offer setup.
     *
     * @param deviceName Identifier of the wearable (its SE ID); when null or blank the active
     *   device's stored SE ID is used.
     * @param waitIfBusy When `false` the read is skipped, answering [BUSY_MESSAGE], if another CDCVM
     *   operation is running; background polls pass `false`.
     * @return [CdcvmOutcome.Success] with [CdcvmOutcome.Success.state] populated.
     */
    suspend fun readState(
        context: Context,
        deviceName: String? = null,
        waitIfBusy: Boolean = true
    ): CdcvmOutcome =
        run(context, deviceName, waitIfBusy) { ctx, adapter, resolvedDeviceName ->
            manager().getCvmState(ctx, adapter, resolvedDeviceName)
        }

    /**
     * Runs the VerifyDevice and ClaimDevice onboarding steps: validates CERT.SD.ECKA, presents the
     * host credentials and writes the recovery PUK.
     *
     * Safe to call repeatedly — it is skipped once the device is marked onboarded. That marker is
     * cleared by [resetWearable], which is therefore how onboarding gets re-tested.
     *
     * @param deviceName Identifier of the wearable (its SE ID); when null or blank the active
     *   device's stored SE ID is used.
     * @param waitIfBusy When `false` onboarding is skipped, answering [BUSY_MESSAGE], if another CDCVM
     *   operation is running; background polls pass `false`.
     */
    suspend fun onboard(
        context: Context,
        deviceName: String? = null,
        waitIfBusy: Boolean = true
    ): CdcvmOutcome =
        run(context, deviceName, waitIfBusy) { ctx, adapter, resolvedDeviceName ->
            manager().ensureDeviceOnboarded(ctx, adapter, resolvedDeviceName)
        }

    /**
     * UC-01 Setup. Provisions a device passcode and persists the challenge the applet stored.
     *
     * The passcode is checked against the policy before any command is sent, so a weak value comes
     * back as [CdcvmOutcome.PolicyRejected] without touching the secure element.
     *
     * @param deviceName Identifier of the wearable (its SE ID); when null or blank the active
     *   device's stored SE ID is used.
     */
    suspend fun setupPasscode(
        context: Context,
        passcode: String,
        deviceName: String? = null
    ): CdcvmOutcome = withContext(AppDispatchers.IO) {
        try {
            AttestationManager.ensureAttested(context.applicationContext)
        } catch (e: IllegalStateException) {
            return@withContext CdcvmOutcome.Failed(e.message ?: "OCE key not provisioned")
        }

        // UC-01 Setup: Mutual Authenticate (SCP11a) -> INITIALIZE CVM -> SET CHALLENGE (host-derived
        // from the wearable's BLE name) -> SET PASSCODE.
        val resolvedDeviceName = deviceName?.trim()?.takeIf { it.isNotEmpty() }
            ?: activeDeviceId()
            ?: return@withContext CdcvmOutcome.NotConnected("no SE ID is stored for a wearable")

        val kitName = storedKitName()
            ?: return@withContext CdcvmOutcome.NotConnected(NO_KIT_NAME)

        // Through run(): waits for any other CDCVM operation (for example a reset still running
        // after pairing) and is capped at CALL_TIMEOUT_MS like the other operations.
        var setupAdapter: IWearable? = null
        val outcome = run(context, resolvedDeviceName) { ctx, adapter, id ->
            setupAdapter = adapter
            manager().setupPasscode(ctx, adapter, id, passcode, kitName)
        }

        val adapter = setupAdapter
        if (outcome.isSuccess && adapter != null) {
            StorageRepository.saveBoolean(PreferenceKey.passcodeSetKey(resolvedDeviceName), true)
            // Fire-and-forget: sync the challenge SET on the SE to the backend so a second phone
            // the same user logs in on can fetch it from the device list and verify without ever
            // running local UC-01 Setup. Never awaited, never allowed to affect this outcome.
            syncCodeChallenge(context, adapter, resolvedDeviceName)
        }
        outcome
    }

    /**
     * Posts the persisted passcode challenge to `wearable-device/code-challenge`, fire-and-forget.
     *
     * "submitWearableCodeChallengeForUnlock": called
     * without being awaited, and its outcome must never block or affect the CDCVM flow that
     * triggered it (UC-01 Setup or a UC-02 Verify submission).
     */
    private fun syncCodeChallenge(context: Context, adapter: IWearable, deviceName: String) {
        val wearableAppInstanceId = StorageRepository.readString(PreferenceKey.PAYMENT_APP_INSTANCE_ID)
            .trim().takeIf { it.isNotEmpty() } ?: return
        val challenge = manager().getStoredChallengeHex(context.applicationContext, adapter, deviceName)
            ?: return
        WalletRepository.saveChallenge(context.applicationContext, wearableAppInstanceId, challenge)
    }

    /**
     * UC-02 Verify. Unlocks payments when the passcode matches.
     *
     * A wrong passcode returns [CdcvmOutcome.WrongPasscode] with the remaining attempt count; once
     * they are exhausted the result becomes [CdcvmOutcome.Blocked].
     *
     * Before verifying, pre-seeds the local passcode challenge from a backend-cached
     * `codeChallenge` (device list companion PIN sync) if this phone has no local challenge yet
     * — for example a second phone the same user logs in on, which never ran local UC-01 Setup
     * for this device. Also fires a fire-and-forget code-challenge sync (see [syncCodeChallenge])
     * so a companion phone stays in sync. Neither ever blocks or affects the VERIFY result below.
     *
     * Also passes the wearable's advertised BLE name (required by the SDK), so that, if no challenge
     * is available locally or from the backend sync, the SDK derives the same per-kit challenge
     * [setupPasscode] uses. Without a stored BLE name the call answers [CdcvmOutcome.NotConnected].
     *
     * Unless [skipBodyOnCheck] is set, the SDK first checks that the wearable is on the wrist and
     * answers [CdcvmOutcome.OffBody] otherwise. An unreadable body status does not
     * block the attempt.
     *
     * @param deviceName Identifier of the wearable (its SE ID); when null or blank the active
     *   device's stored SE ID is used.
     */
    suspend fun verifyPasscode(
        context: Context,
        passcode: String,
        deviceName: String? = null,
        skipBodyOnCheck: Boolean = false
    ): CdcvmOutcome = withContext(AppDispatchers.IO) {
        val kitName = storedKitName() ?: return@withContext CdcvmOutcome.NotConnected(NO_KIT_NAME)
        run(context, deviceName) { ctx, adapter, resolvedDeviceName ->
            val cachedCodeChallenge = StorageRepository.readString(PreferenceKey.codeChallengeKey(resolvedDeviceName))
                .trim().takeIf { it.isNotEmpty() }
            manager().fetchChallenge(ctx, adapter, resolvedDeviceName, cachedCodeChallenge)
            syncCodeChallenge(ctx, adapter, resolvedDeviceName)
            manager().verifyPasscode(ctx, adapter, resolvedDeviceName, passcode, kitName, skipBodyOnCheck)
        }
    }

    /**
     * UC-07 Change. Replaces the device passcode in a single command that also checks the old one.
     *
     * A wrong [currentPasscode] returns [CdcvmOutcome.WrongPasscode].
     *
     * @param deviceName Identifier of the wearable (its SE ID); when null or blank the active
     *   device's stored SE ID is used.
     */
    suspend fun changePasscode(
        context: Context,
        currentPasscode: String,
        newPasscode: String,
        deviceName: String? = null
    ): CdcvmOutcome = withContext(AppDispatchers.IO) {
        val kitName = storedKitName() ?: return@withContext CdcvmOutcome.NotConnected(NO_KIT_NAME)
        run(context, deviceName) { ctx, adapter, resolvedDeviceName ->
            manager().changePasscode(ctx, adapter, resolvedDeviceName, currentPasscode, newPasscode, kitName)
        }
    }.also { outcome ->
        // The status bit left by verifying the old passcode inside CHANGE is not an unlock:
        // payments stay locked until the user unlocks again.
        if (outcome.isSuccess) {
            (deviceName?.trim()?.takeIf { it.isNotEmpty() } ?: activeDeviceId())?.let { CdcvmUnlockSession.clear(it) }
        }
    }

    /**
     * `true` when [outcome] is the failure [resetWearable] reports for a failed backend clear, i.e. the
     * wearable itself was reset but the server could not be updated.
     */
    fun isBackendClearFailure(outcome: CdcvmOutcome): Boolean =
        outcome is CdcvmOutcome.Failed && outcome.message == BACKEND_CLEAR_FAILED_MESSAGE

    /**
     * UC-09 Reset. Removes the CVM and clears the stored challenge and passcode markers.
     *
     * Payment cards are not touched — remove them beforehand if needed; deleting the CVM first
     * would leave cards on a device that can no longer verify a cardholder.
     *
     * Modelled on the reset: a wearable with no CVM instance to delete (`6A82` / `6A88`) counts
     * as success, transient failures ([CdcvmOutcome.NotConnected], [CdcvmOutcome.Failed]) are retried
     * silently up to [RESET_MAX_ATTEMPTS] attempts in total, and the whole call is capped at
     * [RESET_TOTAL_TIMEOUT_MS], after which it answers [CdcvmOutcome.Failed]. A blocked CVM or a
     * credential mismatch is never retried. The local markers are cleared whenever the result is a
     * success.
     *
     * With [clearBackend] the CDCVM challenge the backend stored for this wearable is deleted once
     * the reset on the wearable succeeded, and before any local marker is cleared. If that call
     * fails the result is [CdcvmOutcome.Failed] with [BACKEND_CLEAR_FAILED_MESSAGE] and the local
     * markers are left as they were, so the user can run the clear again (a wearable that no
     * longer holds a CVM counts as reset, so the retry reaches the backend call).
     *
     * @param deviceName Identifier of the wearable (its SE ID); when null or blank the active
     *   device's stored SE ID is used.
     * @param clearBackend When `true`, also clears the backend CDCVM; only the clear-wearable-wallet
     *   flows pass it.
     */
    suspend fun resetWearable(
        context: Context,
        deviceName: String? = null,
        clearBackend: Boolean = false
    ): CdcvmOutcome {
        var outcome = withTimeoutOrNull(RESET_TOTAL_TIMEOUT_MS) {
            resetWithRetries(context, deviceName)
        } ?: CdcvmOutcome.Failed("reset did not finish within ${RESET_TOTAL_TIMEOUT_MS / 1000} s")
            .also { Log.w(LOG_TAG, "[CDCVM] Reset gave up: ${it.describe()}") }

        if (outcome.isSuccess && clearBackend && !clearBackendCdcvm(context)) {
            outcome = CdcvmOutcome.Failed(BACKEND_CLEAR_FAILED_MESSAGE)
        }

        // UC-09 removes the CVM — clear the sticky "passcode set" marker so the next poll
        // resumes reading the real GET CVM STATE until UC-01 Setup runs again.
        if (outcome.isSuccess) {
            val resolvedDeviceName = deviceName?.trim()?.takeIf { it.isNotEmpty() } ?: activeDeviceId()
            if (!resolvedDeviceName.isNullOrEmpty()) {
                StorageRepository.saveBoolean(PreferenceKey.passcodeSetKey(resolvedDeviceName), false)
                StorageRepository.saveBoolean(PreferenceKey.deviceBlockedSetKey(resolvedDeviceName), false)
                CdcvmUnlockSession.clear(resolvedDeviceName)
                // The applet no longer holds a matching challenge (CdcvmUseCases.resetWearable already
                // cleared its own store) — also drop the cached backend codeChallenge so a stale
                // pre-Reset value can never be re-seeded into the local store on a later Verify.
                StorageRepository.clearString(PreferenceKey.codeChallengeKey(resolvedDeviceName))
            }
        }
        return outcome
    }

    /**
     * Deletes the CDCVM challenge the backend stored for the registered wearable app instance.
     *
     * @return `true` when the backend confirmed it, or when there is no wearable app instance id
     *   (nothing was registered, so the backend cannot hold a challenge); `false` on any failure
     *   or when the call did not finish within [BACKEND_CLEAR_TIMEOUT_MS].
     */
    private suspend fun clearBackendCdcvm(context: Context): Boolean {
        val wearableAppInstanceId = StorageRepository.readString(PreferenceKey.PAYMENT_APP_INSTANCE_ID).trim()
        if (wearableAppInstanceId.isEmpty()) {
            Log.w(LOG_TAG, "[CDCVM] Backend clear skipped: no wearable app instance id")
            return true
        }
        val result = withTimeoutOrNull(BACKEND_CLEAR_TIMEOUT_MS) {
            WalletRepository.resetWearableDevice(context.applicationContext, wearableAppInstanceId)
        }
        val cleared = result?.isSuccess == true
        Log.i(LOG_TAG, "[CDCVM] Backend clear ${if (cleared) "succeeded" else "failed: ${result?.errorMessage ?: "timed out"}"}")
        return cleared
    }

    /**
     * Runs the reset up to [RESET_MAX_ATTEMPTS] times, logging every attempt.
     *
     * [CdcvmOutcome.NotProvisioned] is mapped to success: the wearable holds no CVM, which is what a
     * reset is meant to achieve. Only [CdcvmOutcome.NotConnected] and [CdcvmOutcome.Failed] are
     * retried; everything else is final.
     */
    private suspend fun resetWithRetries(context: Context, deviceName: String?): CdcvmOutcome {
        var attempt = 1
        while (true) {
            val raw = run(context, deviceName) { ctx, adapter, resolvedDeviceName ->
                manager().resetWearable(ctx, adapter, resolvedDeviceName)
            }
            val outcome = if (raw === CdcvmOutcome.NotProvisioned) CdcvmOutcome.Success() else raw
            Log.i(LOG_TAG, "[CDCVM] Reset attempt $attempt/$RESET_MAX_ATTEMPTS: ${outcome.describe()}")

            val retryable = outcome is CdcvmOutcome.NotConnected || outcome is CdcvmOutcome.Failed
            if (outcome.isSuccess || !retryable || attempt >= RESET_MAX_ATTEMPTS) return outcome

            attempt++
            delay(RESET_RETRY_DELAY_MS)
        }
    }

    /**
     * Reads the Skyfall on-body / off-body status. Backs the body chip and the off-body gate on the
     * card list.
     *
     * This is a device-level BLE status frame, not a CDCVM APDU, so it neither selects the applet
     * nor opens a secure channel. When no wearable is connected, or the device does not surface the
     * status feed, the result is [CvmBleStatus.unavailable]; callers treat that as "unknown",
     * not "off-body". It is also unavailable while another CDCVM operation is running: the read
     * shares the BLE link, so it is skipped rather than sent in the middle of that exchange.
     */
    suspend fun readBodyStatus(context: Context): CvmBleStatus =
        withContext(AppDispatchers.IO) {
            exclusive(waitIfBusy = false) { readBodyStatusNow() } ?: CvmBleStatus.unavailable()
        }

    /** Body-status read behind [readBodyStatus]; the caller holds [operationLock]. */
    private suspend fun readBodyStatusNow(): CvmBleStatus {
        val adapter = BluetoothStateManager.activeProtocol
            ?: run {
                Log.i(BODY_LOG_TAG, "[CDCVM] Body status skipped: no active BLE protocol")
                return CvmBleStatus.unavailable()
            }

        // Routed through CDCVMManager so the SDK owns the body-status frame parsing and the
        // "transport can't answer" fallback; only the poll-loop safety timeout stays here.
        val status = withTimeoutOrNull(BODY_STATUS_TIMEOUT_MS) {
            manager().queryCvmBleStatus(adapter).awaitOutcome()
        } ?: run {
            Log.i(BODY_LOG_TAG, "[CDCVM] Body status timed out after ${BODY_STATUS_TIMEOUT_MS}ms")
            return CvmBleStatus.unavailable()
        }
        return status.also {
            Log.i(BODY_LOG_TAG, "[CDCVM] Body status = $it")
        }
    }

    /**
     * `true` while a CDCVM operation is talking to the wearable. Background polls check it to skip a
     * tick instead of queuing behind that operation.
     */
    fun isBusy(): Boolean = operationLock.isLocked

    /**
     * `true` when [outcome] is the failure a call reports because another CDCVM operation was using
     * the wearable, so nothing was sent; see [BUSY_MESSAGE].
     */
    fun isBusyOutcome(outcome: CdcvmOutcome): Boolean =
        outcome is CdcvmOutcome.Failed && outcome.message == BUSY_MESSAGE

    /**
     * Resolves the SE ID of the device a CDCVM call would act on, or `null` when none is known.
     *
     * Useful for deciding whether to show a CDCVM affordance at all.
     */
    fun activeDeviceId(): String? =
        StorageRepository.readString(PreferenceKey.DEVICE_SE_ID).trim().takeIf { it.isNotEmpty() }

    /**
     * `true` when a wearable is connected and its SE ID is known, so a CDCVM call can proceed.
     */
    fun isReady(): Boolean =
        activeDeviceId() != null &&
            BluetoothStateManager.isConnected &&
            BluetoothStateManager.activeProtocol != null

    /**
     * Returns the CDCVM manager from the wearable SDK instance.
     *
     * @return The CDCVM manager of the wearable SDK.
     */
    private fun manager() = SecoraWearableSDK.getInstance().cdcvmManager

    /**
     * The wearable's advertised BLE name saved when it was selected, or `null` when none is stored.
     * The SDK derives the passcode challenge from it, so setup, verify and change need it.
     */
    private fun storedKitName(): String? =
        StorageRepository.readString(PreferenceKey.DEVICE_NAME).trim().takeIf { it.isNotEmpty() }

    /**
     * Runs [action] while holding [operationLock], so no other CDCVM operation talks to the wearable
     * at the same time.
     *
     * With [waitIfBusy] the call waits up to [LOCK_WAIT_TIMEOUT_MS] for a running operation to finish;
     * without it the call gives up straight away. The lock is not reentrant: [action] must not call
     * another function that takes it.
     *
     * @return The result of [action], or `null` when the lock could not be taken.
     */
    internal suspend fun <T : Any> exclusive(waitIfBusy: Boolean, action: suspend () -> T): T? {
        val acquired = when {
            operationLock.tryLock() -> true
            !waitIfBusy -> false
            else -> {
                Log.i(LOG_TAG, "[CDCVM] Waiting for the running CDCVM operation to finish")
                withTimeoutOrNull(LOCK_WAIT_TIMEOUT_MS) { operationLock.lock() } != null
            }
        }
        if (!acquired) {
            Log.i(LOG_TAG, "[CDCVM] Skipped: $BUSY_MESSAGE")
            return null
        }
        return try {
            action()
        } finally {
            operationLock.unlock()
        }
    }

    /**
     * Resolves the transport and device id, runs [block], and maps the result onto a [CdcvmOutcome].
     *
     * [block] runs inside [exclusive], so only one CDCVM operation uses the wearable at a time. The
     * transport is resolved after the lock is taken, so a call that waited uses the connection as it
     * is then (a timed-out operation before it drops BLE).
     *
     * The future's value type is left open: the use cases return a `CvmState`, a
     * `VerifyPasscodeResult` or nothing at all, and [toOutcome] tells them apart. Using a wildcard
     * rather than a type parameter also keeps Java's `Void` out of this file.
     *
     * @param waitIfBusy When `false` the call answers [BUSY_MESSAGE] at once if another CDCVM
     *   operation is running.
     */
    private suspend fun run(
        context: Context,
        deviceName: String?,
        waitIfBusy: Boolean = true,
        block: (Context, IWearable, String) -> CompletableFuture<out Any?>
    ): CdcvmOutcome = withContext(AppDispatchers.IO) {
        // Everything here must stay off the main thread. Resolving the device id reads
        // preferences, and building the operation opens the encrypted challenge store, which
        // generates or unwraps an Android Keystore key on first use - seconds of blocking work.
        // Callers typically launch on the main dispatcher, and a suspend function runs on the
        // caller's thread until it actually suspends, so the dispatcher has to be forced here.
        val id = deviceName?.trim()?.takeIf { it.isNotEmpty() }
            ?: activeDeviceId()
            ?: return@withContext CdcvmOutcome.NotConnected("no SE ID is stored for a wearable")

        exclusive(waitIfBusy) { exchange(context, id, block) } ?: CdcvmOutcome.Failed(BUSY_MESSAGE)
    }

    /**
     * Runs one CDCVM exchange for [run], capped at [CALL_TIMEOUT_MS]; the caller holds
     * [operationLock].
     */
    private suspend fun exchange(
        context: Context,
        id: String,
        block: (Context, IWearable, String) -> CompletableFuture<out Any?>
    ): CdcvmOutcome {
        val adapter = BluetoothStateManager.activeProtocol
            ?: return CdcvmOutcome.NotConnected("no BLE device is connected")

        return try {
            // The CDCVM exchange has no timeout of its own: if the wearable never answers an APDU, the future
            // never completes, the loader stays up and the BLE queue stays blocked behind that request. Cap
            // the whole call and drop the connection on a timeout so the next attempt reconnects cleanly.
            // A use case may legitimately finish with a null value, so the result is wrapped to tell that apart
            // from a timeout.
            val completed = withTimeoutOrNull(CALL_TIMEOUT_MS) {
                CallResult(block(context.applicationContext, adapter, id).awaitOutcome())
            }
            if (completed == null) {
                Log.w(LOG_TAG, "[CDCVM] No answer from the wearable within ${CALL_TIMEOUT_MS / 1000} s, dropping BLE")
                BluetoothStateManager.disconnectActiveProtocol()
                return CdcvmOutcome.Failed("the wearable did not answer in time")
            }
            toOutcome(completed.value)
        } catch (throwable: Throwable) {
            classify(throwable)
        }
    }

    /**
     * Maps whatever a use case produced onto an outcome.
     *
     * A [VerifyPasscodeResult] carries its own rejection, so it must not be reported as a success
     * just because the future completed normally.
     */
    private fun toOutcome(result: Any?): CdcvmOutcome = when (result) {
        is CvmState -> CdcvmOutcome.Success(result)
        is VerifyPasscodeResult -> when {
            result.isSuccess -> CdcvmOutcome.Success()
            result.isBlocked -> CdcvmOutcome.Blocked
            else -> CdcvmOutcome.WrongPasscode(result.remainingRetries)
        }
        else -> CdcvmOutcome.Success()
    }

    /**
     * Awaits a future without blocking the calling thread, unwrapping the completion wrapper so
     * [classify] sees the original [CdcvmException].
     */
    private suspend fun <T> CompletableFuture<T>.awaitOutcome(): T? =
        suspendCancellableCoroutine { continuation ->
            whenComplete { value, throwable ->
                if (!continuation.isActive) return@whenComplete
                if (throwable != null) {
                    continuation.resumeWith(Result.failure(throwable.unwrap()))
                } else {
                    continuation.resume(value)
                }
            }
            continuation.invokeOnCancellation { cancel(true) }
        }

    /**
     * Strips the [CompletionException] that a future chain adds.
     */
    private fun Throwable.unwrap(): Throwable =
        if (this is CompletionException && cause != null) cause!! else this

    /**
     * Maps a failure onto the outcome the UI can act on.
     */
    private fun classify(throwable: Throwable): CdcvmOutcome {
        val error = throwable.unwrap()

        if (error is IllegalArgumentException) {
            // Policy and encoding rejections are raised before anything reaches the applet.
            return CdcvmOutcome.PolicyRejected(error.message ?: "invalid passcode")
        }

        if (error is IllegalStateException && error.message?.contains("connect", true) == true) {
            return CdcvmOutcome.NotConnected(error.message ?: "not connected")
        }

        if (error is CdcvmException) {
            return when {
                error.isOffBody -> CdcvmOutcome.OffBody
                error.isWrongPasscode -> CdcvmOutcome.WrongPasscode(error.remainingRetries)
                error.isBlocked -> CdcvmOutcome.Blocked
                error.isCredentialMismatch -> CdcvmOutcome.CredentialMismatch
                error.isUninitialized -> CdcvmOutcome.NotProvisioned
                error.message?.contains("No passcode", true) == true -> CdcvmOutcome.NotProvisioned
                error.message?.contains("challenge stored", true) == true -> CdcvmOutcome.NotProvisioned
                else -> CdcvmOutcome.Failed(
                    error.message ?: "CDCVM operation failed",
                    error.statusWord,
                    error
                )
            }
        }

        return CdcvmOutcome.Failed(error.message ?: error.javaClass.simpleName, null, error)
    }
}

/** Result of a CDCVM use case; wraps the value so a null result is not mistaken for a timeout. */
private class CallResult(val value: Any?)
