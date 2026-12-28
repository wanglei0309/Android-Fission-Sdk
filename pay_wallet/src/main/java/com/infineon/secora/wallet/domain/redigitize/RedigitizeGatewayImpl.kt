// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: RedigitizeGatewayImpl.kt does the work of the redigitization flow on Android: the SDK calls through
 * [WalletRepository], the scripts through [ScriptHandler] (Bluetooth), the CASD read and the card database.
 **/
package com.infineon.secora.wallet.domain.redigitize

import android.content.Context
import com.infineon.secora.wallet.client.data.models.provision.ApduResponsesItem
import com.infineon.secora.wallet.client.data.models.redigitization.PrepareRedigitizeCardResponse
import com.infineon.secora.wallet.client.operations.middleware.interfaces.ProvisionStatus
import com.infineon.secora.wallet.client.operations.middleware.interfaces.RedigitizeCardParams
import com.infineon.secora.wallet.client.operations.middleware.interfaces.RedigitizeErrorCode
import com.infineon.secora.wallet.client.util.AppDispatchers
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import com.infineon.secora.wallet.domain.walletsdk.WalletRepository
import com.infineon.secora.wallet.domain.walletsdk.toSdkPnoType
import com.infineon.secora.wallet.domain.wearable.ble.script.ScriptErrorParser
import com.infineon.secora.wallet.domain.wearable.ble.script.ScriptExecutionResult
import com.infineon.secora.wallet.domain.wearable.ble.script.ScriptHandler
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import com.infineon.secora.wallet.utils.PnoType
import com.infineon.secora.wallet.utils.Utils
import com.infineon.secora.wallet.utils.helper.CasdCertificateHelper
import com.infineon.secora.wallet.utils.helper.ScriptDataParser
import com.infineon.secora.wallet.utils.helper.SecureElementScriptCoordinator
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * [RedigitizeGateway] of the app. Scripts run over Bluetooth through [ScriptHandler], which connects to the selected
 * wearable itself; a wearable that refuses a command (error response) keeps its Bluetooth link.
 *
 * @param context Application context.
 */
class RedigitizeGatewayImpl(private val context: Context) : RedigitizeGateway {

    private val logger = getApplicationLogger(RedigitizeGatewayImpl::class.java.simpleName)

    private val scriptHandler: ScriptHandler
        get() = ScriptHandler(
            context,
            object : ScriptHandler.Callbacks {
                override fun showLoading(show: Boolean, msg: String) {
                    // The loader belongs to the screen that shows the redigitization progress.
                }

                override fun showToast(message: String) {
                    logger.debug("ScriptHandler toast: $message")
                }

                override fun updateLogs(message: String) {
                    logger.debug("ScriptHandler: $message")
                }
            }
        )

    /**
     * Builds the [RedigitizeCard] for a digitization reference from the local card list, falling back to the
     * current wearable id and the status-API card for the payment network.
     *
     * @param ref Digitization reference number of the card.
     * @return The card to redigitize, or `null` when no wearable id or payment network (PNO type) is known.
     */
    override suspend fun resolveCard(ref: String): RedigitizeCard? {
        val currentWearableId = StorageRepository.readString(PreferenceKey.PAYMENT_APP_INSTANCE_ID)
        val details = StorageRepository.getUiCardListFromLocalDb(context, currentWearableId)
            .firstOrNull { it.digitizationReferenceNumber.equals(ref, ignoreCase = true) }
        val wearableId = details?.paymentAppInstanceId?.takeIf { it.isNotBlank() } ?: currentWearableId
        if (wearableId.isBlank()) {
            logger.info("Redigitize: no wearable app instance id for card $ref")
            return null
        }
        val pnoType = details?.pnoType?.takeIf { it.isNotBlank() }
            ?: StorageRepository.getLocalCardListForStatusApi(context, ref, wearableId)?.pnoType
        if (pnoType.isNullOrBlank()) {
            // Without the payment network the scheme request cannot be built; never guess one.
            logger.info("Redigitize: card $ref is not provisioned on this phone or has no payment network")
            return null
        }
        return RedigitizeCard(ref, wearableId, pnoType.uppercase())
    }

    /**
     * Calls prepare-redigitize on the backend for the card and returns its response (scripts and context).
     *
     * @param card Card being redigitized.
     * @return The backend's [PrepareRedigitizeCardResponse].
     * @throws RedigitizeFailure When the call fails; the card is kept for no clear answer, velocity or status
     *   mismatch errors and removed otherwise.
     */
    override suspend fun initiate(card: RedigitizeCard): PrepareRedigitizeCardResponse {
        val result = WalletRepository.prepareRedigitizeCard(
            context = context,
            digitizationReferenceNumber = card.digitizationReferenceNumber,
            wearableAppInstanceId = card.wearableAppInstanceId
        )
        val response = result.response
        if (!result.isSuccess || response == null) {
            val reason = "initiate: ${result.errorMessage}"
            throw when (result.errorNumber) {
                // Nothing reached the backend, or it gave no status: nothing was changed, the card is kept.
                RedigitizeErrorCode.NO_CLEAR_ANSWER -> RedigitizeFailure(reason, removeCard = false)
                RedigitizeErrorCode.VELOCITY_EXCEEDED ->
                    RedigitizeFailure(reason, removeCard = false, kind = RedigitizeFailure.Kind.VELOCITY_EXCEEDED)
                RedigitizeErrorCode.STATUS_MISMATCH ->
                    RedigitizeFailure(reason, removeCard = false, kind = RedigitizeFailure.Kind.STATUS_MISMATCH)
                else -> RedigitizeFailure(reason)
            }
        }
        return response
    }

    /**
     * Decodes and executes a DELETE or INSTALL script on the wearable once the secure element is idle, and
     * returns the tag 85/86 values and SD script produced by the run.
     *
     * @param card Card being redigitized.
     * @param purpose Script purpose, e.g. DELETE or INSTALL (used for logging and failure handling).
     * @param scriptData Encoded script data from the initiate response.
     * @return [ScriptRunResult] with tag 85, tag 86 and the optional SD script.
     * @throws RedigitizeFailure When the script cannot be decoded or fails; a DELETE that failed on its first
     *   command keeps the card.
     */
    override suspend fun runScript(card: RedigitizeCard, purpose: String, scriptData: String): ScriptRunResult {
        val jsonBytes = ScriptDataParser.decodeToJsonBytes(scriptData)
            ?: throw RedigitizeFailure("$purpose script cannot be decoded")
        logger.debug("Redigitize: executing $purpose script")
        SecureElementScriptCoordinator.awaitIdle()
        val result: ScriptExecutionResult = try {
            withContext(AppDispatchers.IO) { scriptHandler.executeScript(jsonBytes, keepLinkOnWearableError = true).get() }
        } catch (e: Exception) {
            // The first command of the DELETE script failed: nothing was deleted yet, so the card is still as it was
            // and is kept; a new tap runs the script again.
            val deleteNeverStarted = purpose.equals(RedigitizeCoordinator.PURPOSE_DELETE, ignoreCase = true) &&
                ScriptErrorParser.failedSequence(e) == FIRST_COMMAND
            throw RedigitizeFailure(
                "$purpose script failed: ${e.cause?.message ?: e.message}",
                removeCard = !deleteNeverStarted
            )
        }
        if (!result.success) throw RedigitizeFailure("$purpose script failed")
        val (tag85, tag86) = Utils.generateTag85And86(result)
        return ScriptRunResult(tag85 = tag85, tag86 = tag86, sdScript = result.sdScript?.takeIf { it.isNotBlank() })
    }

    /**
     * Reads the CASD certificate for the card's payment network after the secure element is idle and a short gate
     * delay.
     *
     * @param card Card being redigitized.
     * @return The CASD certificate.
     * @throws RedigitizeFailure When no certificate is returned (the card is kept).
     */
    override suspend fun readCasdCertificate(card: RedigitizeCard): String {
        // Same gate as add card: keep other secure element traffic off between the INSTALL script and the CASD read.
        SecureElementScriptCoordinator.awaitIdle()
        delay(CASD_GATE_DELAY_MS)
        val certificate = CasdCertificateHelper.fetchCasdCertificate(context, card.pnoType)
        // The scripts ran already and the INSTALL results are kept: a tap continues with Redigitize, so keep the card.
        if (certificate.isNullOrBlank()) {
            throw RedigitizeFailure("CASD read: no certificate for ${card.pnoType}", removeCard = false)
        }
        return certificate
    }

    /**
     * Submits the redigitize request with the initiate context, script results and CASD certificate, and maps
     * the SDK result to a [RedigitizeCallResult]. A payment network the SDK does not support is rejected
     * without a call, keeping the card.
     *
     * @param card Card being redigitized.
     * @param redigitizeContext Saved context from the initiate and INSTALL steps.
     * @param casdCertificate CASD certificate read from the wearable.
     * @return Accepted, NoClearAnswer, LimitReached, StatusMismatch or Rejected (keeping the card for phone-data
     *   errors).
     */
    override suspend fun redigitize(
        card: RedigitizeCard,
        redigitizeContext: RedigitizeContext,
        casdCertificate: String
    ): RedigitizeCallResult {
        // Same outcome as the SDK used to give for a network it does not support.
        val network = PnoType.fromValue(card.pnoType)?.toSdkPnoType()
            ?: return RedigitizeCallResult.Rejected("redigitize: unsupported payment network ${card.pnoType}", removeCard = false)
        val result = WalletRepository.redigitizeCard(
            context = context,
            params = RedigitizeCardParams(
                digitizationReferenceNumber = card.digitizationReferenceNumber,
                wearableAppInstanceId = card.wearableAppInstanceId,
                pnoType = network,
                initResponse = redigitizeContext.initiate,
                casdCert = casdCertificate,
                sdScript = redigitizeContext.sdScript,
                tag85 = redigitizeContext.tag85,
                tag86 = redigitizeContext.tag86,
                truncatedHashPan = truncatedHashPanOf(card)
            )
        )
        return when {
            result.isSuccess -> RedigitizeCallResult.Accepted
            result.errorNumber == RedigitizeErrorCode.NO_CLEAR_ANSWER -> RedigitizeCallResult.NoClearAnswer
            result.errorNumber == RedigitizeErrorCode.VELOCITY_EXCEEDED -> RedigitizeCallResult.LimitReached
            result.errorNumber == RedigitizeErrorCode.STATUS_MISMATCH -> RedigitizeCallResult.StatusMismatch
            // Data of the phone is missing: the card is not to blame, keep it.
            result.errorNumber in PHONE_DATA_ERRORS -> RedigitizeCallResult.Rejected(result.errorMessage, removeCard = false)
            else -> RedigitizeCallResult.Rejected(result.errorMessage)
        }
    }

    /**
     * The truncated PAN hash that the add-card flow stored with the card (not the one of the card added last).
     */
    private suspend fun truncatedHashPanOf(card: RedigitizeCard): String? =
        StorageRepository.getUiCardListFromLocalDb(context, card.wearableAppInstanceId)
            .firstOrNull { it.digitizationReferenceNumber.equals(card.digitizationReferenceNumber, ignoreCase = true) }
            ?.truncateHashPan
            ?.takeIf { it.isNotBlank() }

    /**
     * Fetches the provisioning APDUs for the card and runs each applet group as a script on the wearable,
     * collecting the APDU responses for the provision status report.
     *
     * @param card Card being redigitized.
     * @return [ProvisioningRunResult] that fails at the first failing script or non-success status word.
     * @throws RedigitizeFailure When the data cannot be fetched or contains no APDUs (the card is kept).
     */
    override suspend fun fetchAndRunProvisioningApdus(card: RedigitizeCard): ProvisioningRunResult {
        // RE_DIGITIZE_PROVISION already says the APDUs are ready: fetch at once, no wait for CARD_PROVISION.
        val fetched = WalletRepository.fetchProvisionedData(
            context = context,
            wearableAppInstanceId = card.wearableAppInstanceId,
            digitizationReferenceNumber = card.digitizationReferenceNumber
        )
        // Not fetched: a tap fetches again (the state stays RECEIVED), so the card is kept.
        if (!fetched.isSuccess) {
            throw RedigitizeFailure("fetchProvisionedData: ${fetched.errorMessage}", removeCard = false)
        }
        val groups = ProvisionScripts.nonEmptyGroups(fetched.response?.apduCommands)
        if (groups.isEmpty()) {
            throw RedigitizeFailure(
                "fetchProvisionedData: no provisioning APDUs (${fetched.response?.statusCode} ${fetched.response?.statusMessage})",
                removeCard = false
            )
        }

        // A settle after the connection reduces timeouts and 6982/6985 on long scripts.
        SecureElementScriptCoordinator.awaitIdle()
        delay(PROVISION_SETTLE_MS)

        val responses = mutableListOf<ApduResponsesItem>()
        for ((index, group) in groups.withIndex()) {
            val script = ProvisionScripts.toScript(group)
            logger.debug("Redigitize: provisioning script ${index + 1}/${groups.size} aid=${group.appletInstanceAID}")
            val outcome = try {
                withContext(AppDispatchers.IO) { scriptHandler.executeScript(script, keepLinkOnWearableError = true).get() }
            } catch (e: Exception) {
                logger.error("Redigitize: provisioning script ${index + 1} failed: ${e.cause?.message ?: e.message}")
                // Every command up to the failing one, the failing one last, as the backend expects the ERROR report.
                responses += ProvisionScripts.failureResponses(group, e)
                return ProvisioningRunResult(succeeded = false, responses = responses)
            }
            responses += outcome.apduResults.map {
                ApduResponsesItem(apduCommandId = it.apduCommandId, apduCommandResponse = it.apduCommandResponse)
            }
            if (!outcome.success || outcome.apduResults.any { !ProvisionScripts.isSuccessStatusWord(it.apduCommandResponse) }) {
                return ProvisioningRunResult(succeeded = false, responses = responses)
            }
        }
        return ProvisioningRunResult(succeeded = true, responses = responses)
    }

    /**
     * Reports SUCCESS or ERROR for the provisioning run to the backend, including the collected APDU responses.
     *
     * @param card Card being redigitized.
     * @param result Outcome and APDU responses of the provisioning run.
     * @throws RedigitizeFailure When the report fails (the card is kept so a tap can retry).
     */
    override suspend fun notifyProvisionStatus(card: RedigitizeCard, result: ProvisioningRunResult) {
        val status = if (result.succeeded) ProvisionStatus.SUCCESS else ProvisionStatus.ERROR
        val notified = WalletRepository.notifyProvisionStatus(
            context = context,
            wearableAppInstanceId = card.wearableAppInstanceId,
            digitizationReferenceNumber = card.digitizationReferenceNumber,
            apduResponses = result.responses.takeIf { it.isNotEmpty() },
            status = status
        )
        // Not reported: a tap provisions and reports again (the state stays RECEIVED), so the card is kept.
        if (!notified.isSuccess) {
            throw RedigitizeFailure("notifyProvisionStatus: ${notified.errorMessage}", removeCard = false)
        }
    }

    /**
     * Re-applies the PPSE entry for the card when it is the default card, since DELETE/INSTALL replaced its applet.
     * Failures are only logged; the user can set the default card again from the toggle.
     *
     * @param card Card that was redigitized.
     */
    override suspend fun reapplyDefaultCardIfNeeded(card: RedigitizeCard) {
        val ref = card.digitizationReferenceNumber
        try {
            val local = StorageRepository.getLocalCardListForStatusApi(context, ref, card.wearableAppInstanceId)
            val isDefault = StorageRepository.readString(PreferenceKey.deviceKey(card.wearableAppInstanceId))
                .equals(ref, ignoreCase = true) || local?.cardAsDefault.equals("true", ignoreCase = true)
            if (!isDefault) {
                logger.info("Redigitize: skipping PPSE re-apply, card $ref is not the default")
                return
            }
            val aid = StorageRepository.readString(PreferenceKey.cardAidKey(ref)).takeIf { it.isNotBlank() }
                ?: StorageRepository.readString(PreferenceKey.spsdAppletInstanceAidKey(ref))
            val cardType = StorageRepository.readString(PreferenceKey.aidCardTypeKey(ref))
            if (aid.isBlank()) {
                logger.info("Redigitize: cannot re-apply PPSE, no applet AID for $ref")
                return
            }
            val others = StorageRepository.getUiCardListFromLocalDb(context, card.wearableAppInstanceId)
                .mapNotNull { it.digitizationReferenceNumber }
                .filter { !it.equals(ref, ignoreCase = true) }
                .mapNotNull { other ->
                    StorageRepository.readString(PreferenceKey.cardAidKey(other)).takeIf { it.isNotBlank() }
                        ?: StorageRepository.readString(PreferenceKey.spsdAppletInstanceAidKey(other)).takeIf { it.isNotBlank() }
                }
                .distinct()
            logger.info("Redigitize: re-applying PPSE for $ref")
            SecureElementScriptCoordinator.awaitIdle()
            val ok = withContext(AppDispatchers.IO) {
                scriptHandler.executePPSEScript(aid, cardType, others).get()
            }
            logger.info("Redigitize: PPSE re-applied for $ref (success=$ok)")
        } catch (e: Exception) {
            // The card is redigitized; a failed PPSE is logged and can be set again with the default card toggle.
            logger.error("Redigitize: PPSE re-apply failed for $ref: ${e.cause?.message ?: e.message}")
        }
    }

    private companion object {
        const val FIRST_COMMAND = 1
        val PHONE_DATA_ERRORS = setOf(
            RedigitizeErrorCode.TRUNCATED_HASH_PAN_MISSING,
            RedigitizeErrorCode.INITIATE_RESPONSE_MISSING
        )
        const val CASD_GATE_DELAY_MS = 300L
        const val PROVISION_SETTLE_MS = 400L
    }
}
