// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: RedigitizeCoordinator.kt runs the scheme-advised redigitization (IFX-4451).
 *
 * 1. `RE_DIGITIZE_TOKEN` push: the card is shown in the Redigitize state. Nothing else runs.
 * 2. The user taps the card: Initiate Redigitize, DELETE script, INSTALL script, CASD read, Redigitize.
 * 3. `RE_DIGITIZE_PROVISION` push: fetch the provisioning data, run the personalization APDUs, notify the provision
 *    status (`ERROR` with the responses when a command failed).
 * 4. When the redigitized card is the default card, set the PPSE entry again: DELETE and INSTALL removed it.
 *
 * `redigitizationStatus` of the card list keeps the state in sync and decides where a tap continues when a push was
 * missed. The MDES RGK is built from the INSTALL script's responses (tags 85/86), after that script ran.
 *
 * A failure for good ([RedigitizeFailure.removeCard]) marks the card for removal and ends with
 * [RedigitizeOutcome.FAILED_CARD_REMOVED], and the screen removes the card like a failed add card. Failures that say
 * nothing about the card (no answer, monthly limit, status mismatch, a step a tap can repeat) keep it.
 **/
package com.infineon.secora.wallet.domain.redigitize

import com.infineon.secora.wallet.client.data.models.prepse.ScriptItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs the redigitization of cards. One step runs at a time; [inProgress] drives the shared loader.
 *
 * @param store Per-card state.
 * @param gateway Backend, wearable and database access.
 * @param scope Scope in which the steps run (the main scope of the app).
 * @param ui Where progress and the end of a step are reported; may return null when no screen is attached.
 * @param canAutoStart Whether a `RE_DIGITIZE_PROVISION` push may start the provisioning on its own (a screen is
 *   attached to show the loader). Without it the state is kept and the next tap provisions.
 * @param onCompleted Called with the reference number of a card whose redigitization finished.
 * @param completedRecently Whether the card was redigitized a moment ago (the backend status may still be the old one).
 * @param nowMillis Clock, changed by tests.
 * @param sleep Pause, changed by tests.
 * @param provisionPushTimeoutMs How long to wait for `RE_DIGITIZE_PROVISION` after Redigitize was accepted.
 * @param retryIntervalMs A Redigitize call without a clear answer may be repeated this long after it started.
 * @param log Log line sink.
 */
class RedigitizeCoordinator(
    private val store: RedigitizeStore,
    private val gateway: RedigitizeGateway,
    private val scope: CoroutineScope,
    private val ui: () -> RedigitizeUi?,
    private val canAutoStart: () -> Boolean,
    private val onCompleted: (String) -> Unit,
    private val completedRecently: (String) -> Boolean = { false },
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val provisionPushTimeoutMs: Long = PROVISION_PUSH_TIMEOUT_MS,
    private val retryIntervalMs: Long = REDIGITIZE_RETRY_INTERVAL_MS,
    private val log: (String) -> Unit = {}
) {

    private val lock = Any()
    private val _inProgress = MutableStateFlow(false)

    /** True while a step runs; the loader follows it. */
    val inProgress: StateFlow<Boolean> = _inProgress

    private var activeRef: String? = null

    /** Whether a step runs. */
    val isRunning: Boolean get() = _inProgress.value

    /** Digitization reference number of the card whose step runs, or null. */
    val runningRef: String? get() = synchronized(lock) { activeRef }

    private var waiterRef: String? = null
    private var waiter: CompletableDeferred<Unit>? = null

    /** The pushes of the redigitization. */
    enum class Push {
        /** `RE_DIGITIZE_TOKEN`: the scheme advises the redigitization. */
        ADVICE,

        /** `RE_DIGITIZE_PROVISION`: the provisioning APDUs are ready. */
        PROVISION
    }

    // ------------------------------------------------------------------ card state

    /**
     * Whether the card is in a redigitization (shown as Redigitize).
     *
     * @param ref Digitization reference number.
     */
    fun isRedigitizePending(ref: String?): Boolean = !ref.isNullOrBlank() && store.status(ref) != null

    /**
     * Applies the `redigitizationStatus` of the card list (app start and card list refresh). A card without the
     * field has no redigitization in progress, or its last one finished with SUCCESS.
     *
     * @param cards Reference number and `redigitizationStatus` of each card.
     */
    fun syncStatuses(cards: List<Pair<String?, String?>>) {
        for ((rawRef, rawStatus) in cards) {
            val ref = rawRef?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val serverStatus = rawStatus?.trim()?.takeIf { it.isNotEmpty() }
            val status = RedigitizeStatus.from(serverStatus)
            // A card marked for removal keeps its state until the removal ran, whatever the card list says.
            if (store.isRemovalPending(ref)) continue
            when {
                status != null -> {
                    // Right after our own completion the backend may still report the old status.
                    if (!completedRecently(ref) && store.status(ref) != status && ref != activeRef) {
                        store.setStatus(ref, status)
                    }
                }
                serverStatus == null && store.status(ref) != null && ref != activeRef -> store.clearAll(ref)
            }
        }
    }

    // ------------------------------------------------------------------ pushes

    /**
     * Handles a redigitization push.
     *
     * @param push Kind of the push.
     * @param ref Digitization reference number of the card (the push's entity id).
     */
    suspend fun handlePush(push: Push, ref: String) {
        if (gateway.resolveCard(ref) == null) {
            log("Redigitize: $push ignored, card $ref is not provisioned on this phone")
            return
        }
        when (push) {
            Push.ADVICE -> {
                log("Redigitize: advice received for $ref, card marked for redigitize")
                if (store.status(ref) == null) store.setStatus(ref, RedigitizeStatus.ADVICE_RECEIVED)
            }
            Push.PROVISION -> handleProvisionPush(ref)
        }
    }

    /**
     * Handles a RE_DIGITIZE_PROVISION push: marks the card RECEIVED, resumes a waiting redigitize flow if one is
     * registered for it, and otherwise starts provisioning when no other step is running and a screen can show
     * progress.
     *
     * @param ref Digitization reference number from the push.
     */
    private suspend fun handleProvisionPush(ref: String) {
        // A tap on the notification re-posts the push after the card finished; ignore it then.
        if (store.status(ref) == null) {
            log("Redigitize: RE_DIGITIZE_PROVISION ignored, card $ref is not in the Redigitize state")
            return
        }
        store.setStatus(ref, RedigitizeStatus.RECEIVED)
        val resumed = synchronized(lock) {
            val waiting = waiter?.takeIf { waiterRef == ref }
            waiting?.complete(Unit)
            waiting != null
        }
        if (resumed) {
            log("Redigitize: RE_DIGITIZE_PROVISION received, continuing with the provisioning data")
            return
        }
        if (_inProgress.value) {
            log("Redigitize: RE_DIGITIZE_PROVISION for $ref kept, another redigitize step is running")
            return
        }
        if (!canAutoStart()) {
            log("Redigitize: RE_DIGITIZE_PROVISION for $ref kept, the next tap provisions (no screen to show progress)")
            return
        }
        val card = gateway.resolveCard(ref) ?: return
        log("Redigitize: RE_DIGITIZE_PROVISION received, fetching provisioning data")
        runStep(card) { provision(card) }
    }

    // ------------------------------------------------------------------ card tap

    /**
     * A card in the Redigitize state was tapped: continue from the step its state calls for.
     *
     * @param ref Digitization reference number.
     */
    suspend fun handleCardTap(ref: String) {
        if (_inProgress.value) {
            log("Redigitize: card tap ignored, a redigitize step is already running")
            return
        }
        val card = gateway.resolveCard(ref)
        if (card == null) {
            ui()?.onFinished(RedigitizeOutcome.FAILED, null)
            return
        }
        // A new run decides again whether the card has to go; a mark of an earlier failure does not stay behind.
        store.clearRemoval(ref)
        val status = store.status(ref) ?: RedigitizeStatus.ADVICE_RECEIVED
        val redigitizeContext = store.context(ref)
        val hasContext = redigitizeContext != null
        log("Redigitize: card $ref tapped (status=${status.value}, hasContext=$hasContext)")

        runStep(card) {
            when (status) {
                RedigitizeStatus.ADVICE_RECEIVED -> {
                    initiateAndRedigitize(card)
                    waitForProvisionPushAndProvision(card)
                }
                RedigitizeStatus.INITIATED -> {
                    // The INSTALL script ran already (an interruption before Redigitize): only Redigitize is left. Else
                    // initiate again, which returns the same scripts while the card is REDIGITIZE_INITIATED.
                    if (redigitizeContext?.installDone == true) submitRedigitize(card) else initiateAndRedigitize(card)
                    waitForProvisionPushAndProvision(card)
                }
                RedigitizeStatus.FAILED -> {
                    // No new scripts are needed after REDIGITIZE_FAILED when the data of the first run is still there.
                    if (hasContext) submitRedigitize(card) else initiateAndRedigitize(card)
                    waitForProvisionPushAndProvision(card)
                }
                RedigitizeStatus.PROCESSING -> {
                    if (hasContext && store.unclearStartedAt(ref) != null) submitRedigitize(card)
                    waitForProvisionPushAndProvision(card)
                }
                RedigitizeStatus.RECEIVED, RedigitizeStatus.COMPLETED -> provision(card)
            }
        }
    }

    // ------------------------------------------------------------------ step runner

    /**
     * Marks a redigitize step as in progress and launches [body] in the coordinator scope, mapping its result or
     * failure to a [RedigitizeOutcome] (clearing stored state on success) before calling [finish].
     *
     * @param card Card the step works on.
     * @param body Suspending step to run.
     */
    private fun runStep(card: RedigitizeCard, body: suspend () -> Unit) {
        val ref = card.digitizationReferenceNumber
        synchronized(lock) {
            _inProgress.value = true
            activeRef = ref
        }
        ui()?.onProgress(true, card)
        scope.launch {
            val outcome = try {
                body()
                store.clearAll(ref)
                onCompleted(ref)
                RedigitizeOutcome.SUCCESS
            } catch (_: RedigitizeStillProcessing) {
                log("Redigitize: $ref still with the scheme, card stays in the Redigitize state")
                RedigitizeOutcome.PENDING
            } catch (failure: RedigitizeFailure) {
                log("Redigitize failed for $ref: ${failure.reason} (kind=${failure.kind}, removeCard=${failure.removeCard})")
                // The mark stays on the phone: a removal that cannot be finished now (no network, app closed) is
                // finished on a later card list load.
                if (failure.removeCard) store.markRemoval(ref)
                when {
                    failure.kind == RedigitizeFailure.Kind.VELOCITY_EXCEEDED -> RedigitizeOutcome.LIMIT_REACHED
                    failure.kind == RedigitizeFailure.Kind.STATUS_MISMATCH -> RedigitizeOutcome.NOT_READY
                    failure.removeCard -> RedigitizeOutcome.FAILED_CARD_REMOVED
                    else -> RedigitizeOutcome.FAILED
                }
            } catch (cancelled: CancellationException) {
                finish(card, null)
                throw cancelled
            } catch (e: Exception) {
                // An unexpected error says nothing about the card: it is kept.
                log("Redigitize failed for $ref: ${e.message}")
                RedigitizeOutcome.FAILED
            }
            finish(card, outcome)
        }
    }

    /**
     * Clears the in-progress state and the push waiter, then notifies the UI of the outcome (if any) before ending its
     * progress.
     *
     * @param card Card the step worked on.
     * @param outcome Result of the step, or `null` to only end the progress.
     */
    private fun finish(card: RedigitizeCard, outcome: RedigitizeOutcome?) {
        synchronized(lock) {
            waiter = null
            waiterRef = null
            activeRef = null
            _inProgress.value = false
        }
        // The result first, then the end of the progress: the screen decides what happens to its loader with the result
        // (a success hands it on to the card list reload), and the end of the progress only hides what is left.
        ui()?.let {
            if (outcome != null) it.onFinished(outcome, card)
            it.onProgress(false, card)
        }
    }

    // ------------------------------------------------------------------ initiate, scripts, Redigitize

    /**
     * Runs the first part of a redigitize: calls initiate, executes the DELETE and INSTALL scripts, stores the
     * resulting context (tags 85/86, SD script) for repeated calls, and submits the redigitize request.
     *
     * @param card Card to redigitize.
     * @throws RedigitizeFailure When a step fails.
     */
    private suspend fun initiateAndRedigitize(card: RedigitizeCard) {
        val ref = card.digitizationReferenceNumber
        val initiate = gateway.initiate(card)
        store.saveContext(ref, RedigitizeContext(initiate))
        store.setStatus(ref, RedigitizeStatus.INITIATED)

        val deleteScript = scriptOf(initiate.script, PURPOSE_DELETE)
        gateway.runScript(card, PURPOSE_DELETE, deleteScript)
        val installScript = scriptOf(initiate.script, PURPOSE_INSTALL)
        val install = gateway.runScript(card, PURPOSE_INSTALL, installScript)
        // The RGK (MDES) and the sdScript (VTS) come from the INSTALL run: keep them for a repeated call.
        store.saveContext(
            ref,
            RedigitizeContext(
                initiate,
                tag85 = install.tag85,
                tag86 = install.tag86,
                sdScript = install.sdScript,
                installDone = true
            )
        )
        submitRedigitize(card)
    }

    /**
     * Returns the script data for [purpose] from the initiate response scripts.
     *
     * @param scripts Scripts returned by initiate.
     * @param purpose Script purpose to look up (case-insensitive).
     * @return The script data.
     * @throws RedigitizeFailure When no non-blank script exists for the purpose.
     */
    private fun scriptOf(
        scripts: List<ScriptItem>?,
        purpose: String
    ): String {
        val data = scripts?.firstOrNull { it.purpose.equals(purpose, ignoreCase = true) }?.scriptData
        if (data.isNullOrBlank()) throw RedigitizeFailure("$purpose script missing from initiate response")
        return data
    }

    /**
     * Reads the CASD certificate and calls Redigitize. A call with no clear answer is repeated once, 65 seconds after
     * it started; if that is unclear too, the card stays in REDIGITIZE_PROCESSING.
     */
    private suspend fun submitRedigitize(card: RedigitizeCard) {
        val ref = card.digitizationReferenceNumber
        store.unclearStartedAt(ref)?.let { waitUntilRetryAllowed(it) }
        val redigitizeContext = store.context(ref)
            ?: throw RedigitizeFailure("Initiate redigitization has not been called for this card")
        val casd = gateway.readCasdCertificate(card)

        for (attempt in 1..2) {
            val startedAt = nowMillis()
            // A status mismatch on a repeat of an unclear call means that the first call was accepted.
            val isRepeat = store.unclearStartedAt(ref) != null
            store.setStatus(ref, RedigitizeStatus.PROCESSING)
            when (val result = gateway.redigitize(card, redigitizeContext, casd)) {
                RedigitizeCallResult.Accepted -> {
                    store.setUnclearStartedAt(ref, null)
                    store.clearContext(ref)
                    return
                }
                is RedigitizeCallResult.Rejected -> {
                    store.setStatus(ref, RedigitizeStatus.FAILED)
                    throw RedigitizeFailure("redigitize: ${result.reason}", removeCard = result.removeCard)
                }
                RedigitizeCallResult.LimitReached -> {
                    store.setStatus(ref, RedigitizeStatus.FAILED)
                    throw RedigitizeFailure("redigitize: monthly limit reached", false, RedigitizeFailure.Kind.VELOCITY_EXCEEDED)
                }
                RedigitizeCallResult.StatusMismatch -> {
                    if (isRepeat) {
                        store.setUnclearStartedAt(ref, null)
                        store.clearContext(ref)
                        return
                    }
                    // The card is in another state than the phone thinks; the card list tells the real one.
                    store.setStatus(ref, null)
                    throw RedigitizeFailure("redigitize: status mismatch", false, RedigitizeFailure.Kind.STATUS_MISMATCH)
                }
                RedigitizeCallResult.NoClearAnswer -> {
                    store.setUnclearStartedAt(ref, startedAt)
                    if (attempt == 2) break
                    log("Redigitize: no clear answer, repeating ${retryIntervalMs / 1000}s after the call started")
                    waitUntilRetryAllowed(startedAt)
                }
            }
        }
        throw RedigitizeStillProcessing()
    }

    /**
     * Suspends for the remainder of the retry interval measured from [startedAtMillis], if any remains.
     *
     * @param startedAtMillis Time in milliseconds when the previous attempt started.
     */
    private suspend fun waitUntilRetryAllowed(startedAtMillis: Long) {
        val remaining = retryIntervalMs - (nowMillis() - startedAtMillis)
        if (remaining > 0) sleep(remaining)
    }

    // ------------------------------------------------------------------ RE_DIGITIZE_PROVISION, APDUs, notify

    /**
     * Waits up to the push timeout for RE_DIGITIZE_PROVISION (unless already RECEIVED) and then provisions the card.
     *
     * @param card Card being redigitized.
     * @throws RedigitizeStillProcessing When the push does not arrive in time; the card stays in the redigitize state.
     */
    private suspend fun waitForProvisionPushAndProvision(card: RedigitizeCard) {
        val ref = card.digitizationReferenceNumber
        if (store.status(ref) != RedigitizeStatus.RECEIVED) {
            log("Redigitize: waiting for RE_DIGITIZE_PROVISION (max ${provisionPushTimeoutMs / 1000}s)")
            val deferred = CompletableDeferred<Unit>()
            synchronized(lock) {
                waiter = deferred
                waiterRef = ref
            }
            // The push may have arrived between the check and the registration.
            if (store.status(ref) == RedigitizeStatus.RECEIVED) deferred.complete(Unit)
            val arrived = withTimeoutOrNull(provisionPushTimeoutMs) { deferred.await() }
            synchronized(lock) {
                waiter = null
                waiterRef = null
            }
            if (arrived == null) throw RedigitizeStillProcessing()
        }
        provision(card)
    }

    /**
     * Fetches and runs the provisioning APDUs, reports the status to the backend and, on success, re-applies the
     * default card PPSE entry after a settle delay.
     *
     * @param card Card being provisioned.
     * @throws RedigitizeFailure When the APDUs fail (status is set to FAILED after reporting ERROR).
     */
    private suspend fun provision(card: RedigitizeCard) {
        val ref = card.digitizationReferenceNumber
        val result = gateway.fetchAndRunProvisioningApdus(card)
        if (result.succeeded) sleep(NOTIFY_PROVISION_DELAY_MS)
        // SUCCESS or ERROR, from the responses of the commands.
        gateway.notifyProvisionStatus(card, result)
        if (!result.succeeded) {
            // ERROR reported: the backend marks REDIGITIZE_FAILED and a tap calls Redigitize again.
            store.setStatus(ref, RedigitizeStatus.FAILED)
            throw RedigitizeFailure("personalization APDUs failed (ERROR reported)")
        }
        // DELETE and INSTALL replaced the applet: set the PPSE entry again or contactless stays broken.
        sleep(DEFAULT_CARD_SETTLE_MS)
        gateway.reapplyDefaultCardIfNeeded(card)
    }

    companion object {
        /** Script purpose of the redigitization DELETE script. */
        const val PURPOSE_DELETE = "DELETE"

        /** Script purpose of the redigitization INSTALL script. */
        const val PURPOSE_INSTALL = "INSTALL"

        /** How long the loader waits for `RE_DIGITIZE_PROVISION` after Redigitize was accepted. */
        const val PROVISION_PUSH_TIMEOUT_MS = 120_000L

        /** A Redigitize call with no clear answer may be repeated this long after it started. */
        const val REDIGITIZE_RETRY_INTERVAL_MS = 65_000L

        /** Pause after the personalization before the status is notified. */
        const val NOTIFY_PROVISION_DELAY_MS = 2_000L

        /** Pause before the PPSE entry is set again (same settle as add card). */
        const val DEFAULT_CARD_SETTLE_MS = 2_000L
    }
}
