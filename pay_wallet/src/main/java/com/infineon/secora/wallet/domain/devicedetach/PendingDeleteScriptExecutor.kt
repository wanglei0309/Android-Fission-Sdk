// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: PendingDeleteScriptExecutor.kt fetches pending delete scripts from the wallet SDK,
 * runs them sequentially over BLE, and acknowledges each script for device-detach and card-deleted flows.
 **/
package com.infineon.secora.wallet.domain.devicedetach

import android.app.Activity
import com.infineon.secora.wallet.client.data.models.DeleteScriptResponse
import com.infineon.secora.wallet.client.util.AppDispatchers
import com.infineon.secora.wallet.domain.walletsdk.WalletRepository
import com.infineon.secora.wallet.domain.wearable.ble.BluetoothStateManager
import com.infineon.secora.wallet.domain.wearable.ble.script.ScriptHandler
import com.infineon.secora.wallet.logger.ApplicationLogger
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import com.infineon.secora.wallet.ui.home.MainActivity
import com.infineon.secora.wallet.utils.CommonResponse
import com.infineon.secora.wallet.utils.helper.DeleteTargetSeId
import com.infineon.secora.wallet.utils.helper.PendingDeleteScriptExecutionGate
import com.infineon.secora.wallet.utils.helper.PendingDeleteTaskResponseHelper
import com.infineon.secora.wallet.utils.helper.ScriptDataParser
import com.infineon.secora.wallet.utils.helper.SecureElementScriptCoordinator
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

object PendingDeleteScriptExecutor {

    /** Longest wait for the SEID of the connected wearable before delete scripts. */
    private const val SE_ID_READ_TIMEOUT_SECONDS = DeleteTargetSeId.SE_ID_READ_TIMEOUT_SECONDS

    /** Reason given when the connected wearable is not the one the delete scripts are for. */
    internal const val SE_ID_MISMATCH_MESSAGE = DeleteTargetSeId.SE_ID_MISMATCH_MESSAGE

    private val logger: ApplicationLogger =
        getApplicationLogger(PendingDeleteScriptExecutor::class.java.simpleName)

    /** Outcome of a pending delete script run. */
    sealed class Result {
        data object NoScripts : Result()
        data class ScriptsExecuted(val scriptCount: Int) : Result()
        data class Failed(val message: String) : Result()
    }

    /** Outcome of a fetchPending fetch without script execution. */
    sealed class FetchResult {
        data object NoScripts : FetchResult()
        data class HasScripts(val scripts: List<DeleteScriptResponse>) : FetchResult()
        data class Failed(val message: String) : FetchResult()
    }

    /**
     * Fetches pending delete tasks and executes delete scripts on the secure element.
     * Requires BLE to be connected before calling fetchPending (device-detach flow).
     * Shows loading via [onLoading] unless the caller owns the loader for the full flow.
     *
     * @param activity                     Host activity for SDK and script execution.
     * @param seId                         Secure element ID of the target device.
     * @param digitizationReferenceNumber  Optional card reference to scope the pending task.
     * @param onLoading                    Called with true/false around the pending-task fetch and script run.
     * @return [Result.NoScripts], [Result.ScriptsExecuted], or [Result.Failed].
     */
    suspend fun run(
        activity: MainActivity,
        seId: String,
        digitizationReferenceNumber: String? = null,
        onLoading: (Boolean) -> Unit = { activity.showLoading(it, "") }
    ): Result {
        if (!BluetoothStateManager.isDeviceConnected(seId, activity)) {
            logger.debug(
                "Pending delete: target BLE not connected, skipping fetchPending and scripts seId=$seId"
            )
            return Result.NoScripts
        }

        onLoading(true)
        return try {
            when (val fetchResult = fetchPendingDeleteScripts(
                activity = activity,
                seId = seId,
                digitizationReferenceNumber = digitizationReferenceNumber
            )) {
                is FetchResult.NoScripts -> Result.NoScripts
                is FetchResult.Failed -> Result.Failed(fetchResult.message)
                is FetchResult.HasScripts -> {
                    if (!BluetoothStateManager.isDeviceConnected(seId, activity)) {
                        logger.debug(
                            "Pending delete: BLE disconnected after fetchPending, skipping script execution seId=$seId"
                        )
                        Result.NoScripts
                    } else {
                        executeScripts(
                            activity = activity,
                            seId = seId,
                            scripts = fetchResult.scripts,
                            onLoading = { /* loader owned by run() */ }
                        )
                    }
                }
            }
        } finally {
            onLoading(false)
        }
    }

    /**
     * Calls fetchPending without requiring BLE (FCM card-deleted flow).
     * The caller decides when to prompt for reconnect before [executeScripts].
     *
     * @param activity                     Host activity for SDK calls.
     * @param seId                         Secure element ID of the target device.
     * @param digitizationReferenceNumber  Optional card reference to scope the pending task.
     * @param onLoading                    Called with true/false around the fetchPending API call.
     */
    suspend fun fetchPendingScripts(
        activity: MainActivity,
        seId: String,
        digitizationReferenceNumber: String? = null,
        onLoading: (Boolean) -> Unit = { activity.showLoading(it, "") }
    ): FetchResult {
        onLoading(true)
        return try {
            fetchPendingDeleteScripts(
                activity = activity,
                seId = seId,
                digitizationReferenceNumber = digitizationReferenceNumber
            )
        } finally {
            onLoading(false)
        }
    }

    /**
     * Runs pre-fetched delete scripts over BLE and acknowledges each script.
     * Requires the target wearable to be connected before calling.
     *
     * @param activity   Host activity for SDK and script execution.
     * @param seId       Secure element ID of the target device.
     * @param scripts    Delete scripts returned from [fetchPendingScripts].
     * @param onLoading  Called with true/false around script execution.
     */
    suspend fun executeScripts(
        activity: MainActivity,
        seId: String,
        scripts: List<DeleteScriptResponse>,
        onLoading: (Boolean) -> Unit = { activity.showLoading(it, "") }
    ): Result {
        if (scripts.isEmpty()) return Result.NoScripts
        if (!BluetoothStateManager.isDeviceConnected(seId, activity)) {
            logger.debug(
                "Pending delete: target BLE not connected, skipping script execution seId=$seId"
            )
            return Result.NoScripts
        }

        onLoading(true)
        return try {
            SecureElementScriptCoordinator.awaitIdle()
            if (PendingDeleteScriptExecutionGate.isInProgress(seId)) {
                logger.debug("Pending delete skipped; already running for seId=$seId")
                return Result.NoScripts
            }
            if (!PendingDeleteScriptExecutionGate.tryBegin(seId)) {
                return Result.NoScripts
            }
            try {
                // Delete scripts change the secure element: run them only on the wearable whose SEID they are for.
                // The target SEID can come from a fallback (stored default device or the connected one), so the
                // connected wearable is checked first.
                val connectedSeId = readConnectedSeId(activity)
                if (!seIdsMatch(seId, connectedSeId)) {
                    logger.debug(
                        "Pending delete: connected wearable is not the target (target=$seId " +
                            "connected=${connectedSeId ?: "unknown"}), not running delete scripts"
                    )
                    return Result.Failed(SE_ID_MISMATCH_MESSAGE)
                }
                executeDeleteScripts(activity, seId, scripts)
            } finally {
                PendingDeleteScriptExecutionGate.end(seId)
            }
        } finally {
            onLoading(false)
        }
    }

    /**
     * Resolves pending delete scripts from the wallet SDK without executing them.
     */
    private suspend fun fetchPendingDeleteScripts(
        activity: MainActivity,
        seId: String,
        digitizationReferenceNumber: String?
    ): FetchResult {
        logger.debug("Pending delete fetch: seId=$seId")

        val pendingResult = WalletRepository.fetchPendingTasks(
            context = activity,
            seId = seId,
            digitizationReferenceNumber = digitizationReferenceNumber
        )

        if (!pendingResult.isSuccess) {
            return FetchResult.Failed(pendingResult.errorMessage)
        }

        val response = pendingResult.response
        if (response == null || response.statusMessage.isNullOrBlank()) {
            return FetchResult.Failed(
                pendingResult.errorMessage.ifBlank { "Empty pending task response" }
            )
        }

        if (response.statusMessage != CommonResponse.SUCCESS.response) {
            if (digitizationReferenceNumber != null &&
                PendingDeleteTaskResponseHelper.isNoPendingDeleteTask(response)
            ) {
                logger.debug("Pending delete: no task for ref (already deleted on SE)")
                return FetchResult.NoScripts
            }
            return FetchResult.Failed(response.statusMessage.orEmpty())
        }

        if (response.deleteScriptList.isEmpty()) {
            logger.debug("Pending delete: deleteScriptList empty")
            return FetchResult.NoScripts
        }

        return FetchResult.HasScripts(response.deleteScriptList)
    }

    /**
     * Runs each delete script over BLE and acknowledges successful executions.
     *
     * @param activity  Host activity for SDK acknowledge calls.
     * @param seId      Secure element ID of the target device.
     * @param scripts   Pending delete scripts from fetchPending.
     * @return [Result.ScriptsExecuted] with the number of scripts that ran successfully.
     */
    private suspend fun executeDeleteScripts(
        activity: MainActivity,
        seId: String,
        scripts: List<DeleteScriptResponse>
    ): Result {
        val scriptHandler = ScriptHandler(activity.applicationContext, createSilentCallbacks())
        var executedCount = 0

        for ((index, script) in scripts.withIndex()) {
            val scriptData = script.scriptData
            if (scriptData.isNullOrBlank()) {
                logger.debug("Device detach script ${index + 1}: empty scriptData, skipping execution")
                acknowledgeIfPossible(activity, seId, script)
                continue
            }

            val jsonBytes = ScriptDataParser.decodeToJsonBytes(scriptData)
            if (jsonBytes == null) {
                logger.debug("Device detach script ${index + 1}: could not decode scriptData")
                acknowledgeIfPossible(activity, seId, script)
                continue
            }

            val success = runDeleteScript(scriptHandler, jsonBytes)
            logger.debug("Device detach script ${index + 1}/${scripts.size} success=$success")
            if (success) {
                executedCount++
                acknowledgeIfPossible(activity, seId, script)
            }
        }

        return Result.ScriptsExecuted(executedCount)
    }

    /**
     * Executes a single delete script via [ScriptHandler].
     *
     * @param scriptHandler  Handler bound to the host activity context.
     * @param jsonBytes      Decoded script payload.
     * @return `true` when deleteScript completes without error.
     */
    private suspend fun runDeleteScript(
        scriptHandler: ScriptHandler,
        jsonBytes: ByteArray
    ): Boolean = suspendCancellableCoroutine { continuation ->
        scriptHandler.deleteScript(jsonBytes).whenComplete { success, throwable ->
            if (continuation.isActive) {
                continuation.resume(success == true && throwable == null)
            }
        }
    }

    /**
     * Reads the SEID of the connected wearable from its CPLC data.
     *
     * @param activity Host activity for the script handler.
     * @return The SEID, or null when it cannot be read within [SE_ID_READ_TIMEOUT_SECONDS].
     */
    private suspend fun readConnectedSeId(activity: MainActivity): String? = withContext(AppDispatchers.IO) {
        try {
            // The time limit is set on a copy, so the tracked SEID read itself is not ended by it.
            ScriptHandler(activity.applicationContext, createSilentCallbacks())
                .fetchSEId()
                .copy()
                .orTimeout(SE_ID_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .join()
        } catch (e: Exception) {
            logger.debug("Pending delete: SEID of the connected wearable not read: ${e.javaClass.simpleName}")
            null
        }
    }

    /**
     * Tells whether the SEID read from the connected wearable is the target SEID. Spaces, dashes and letter case are
     * ignored.
     *
     * @param targetSeId SEID the delete scripts are for.
     * @param connectedSeId SEID read from the connected wearable, or null when it could not be read.
     * @return True only when both are present and equal.
     */
    internal fun seIdsMatch(targetSeId: String?, connectedSeId: String?): Boolean =
        DeleteTargetSeId.matches(targetSeId, connectedSeId)

    /**
     * Acknowledges a pending delete task when script id and digitization ref are present.
     *
     * @param activity  Context for the acknowledge API call.
     * @param seId      Secure element ID of the target device.
     * @param script    Executed or skipped script entry from fetchPending.
     */
    private suspend fun acknowledgeIfPossible(
        activity: Activity,
        seId: String,
        script: DeleteScriptResponse
    ) {
        val scriptId = script.scriptId ?: return
        val digitizeRef = script.digitizationReferenceNumber?.takeIf { it.isNotBlank() } ?: return
        val result = WalletRepository.acknowledgePendingTask(
            context = activity,
            seId = seId,
            scriptId = scriptId.toLong(),
            digitizationReferenceNumber = digitizeRef
        )
        if (!result.isSuccess) {
            logger.debug("Device detach acknowledge failed: ${result.errorMessage}")
        }
    }

    /**
     * Script handler callbacks that log only, so FCM flows own loading and toasts.
     */
    private fun createSilentCallbacks() = object : ScriptHandler.Callbacks {
        override fun showLoading(show: Boolean, msg: String) = Unit
        override fun showToast(message: String) = Unit
        override fun updateLogs(message: String) {
            logger.debug("PendingDeleteScriptExecutor: $message")
        }
    }
}
