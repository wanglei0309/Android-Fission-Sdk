// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet.watch

import android.content.Context
import com.infineon.secora.wallet.client.data.models.DeleteScriptBase
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.data.local.hostdb.HostCardCache
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import com.infineon.secora.wallet.domain.walletsdk.WalletRepository
import com.infineon.secora.wallet.domain.wearable.ble.BluetoothStateManager
import com.infineon.secora.wallet.domain.wearable.ble.script.ScriptHandler
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import com.infineon.secora.wallet.PayHostFssSync
import com.infineon.secora.wallet.ui.fragment.BaseFragment
import com.infineon.secora.wallet.utils.CommonResponse
import com.infineon.secora.wallet.utils.constants.Constants.DELETED_STATUS
import com.infineon.secora.wallet.utils.constants.Constants.NO_PENDING_TASK
import com.infineon.secora.wallet.utils.constants.Constants.TOKEN_IS_ALREADY_IN_DELETED_STATE
import com.infineon.secora.wallet.utils.helper.PendingDeleteTaskResponseHelper
import com.infineon.secora.wallet.utils.helper.ScriptDataParser
import com.infineon.secora.wallet.utils.helper.SecureElementScriptCoordinator
import com.infineon.secora.wallet.utils.helper.SequenceCounterHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Э�� ��11.2���ֱ� AT+FSS:67 ����֧��ģ����� SE ɾ�����ɹ�ʱ�� [PayCardProtocol] �� FSS:71 �� 0701 op=2��
 */
object WatchDeleteCardFlow {

    private val logger = getApplicationLogger("WatchDeleteCardFlow")

    suspend fun run(
        context: Context,
        watchSlot: Int,
        catalogMaskedPan: String?,
    ): String? = withContext(Dispatchers.IO) {
        PayHostFssSync.awaitHostBleTransportIdle()
        if (!BluetoothStateManager.isConnected) {
            logger.debug("run: BLE δ����")
            return@withContext null
        }
        val paymentAppId = StorageRepository.readString(PreferenceKey.PAYMENT_APP_INSTANCE_ID).trim()
        if (paymentAppId.isEmpty()) {
            logger.debug("run: �� paymentAppInstanceId")
            return@withContext null
        }
        val seId = StorageRepository.readString(PreferenceKey.DEVICE_SE_ID).trim()
        if (seId.isEmpty()) {
            logger.debug("run: �� DEVICE_SE_ID")
            return@withContext null
        }

        val refresh = WalletRepository.fetchProvisionedCards(context, paymentAppId)
        if (refresh.isSuccess) {
            StorageRepository.saveProvisionedCardsToLocalDb(context, paymentAppId, refresh.response)
        } else {
            logger.debug("run: �ƶ��б�ˢ��ʧ�ܣ������ñ��ؿ�: ${refresh.errorMessage}")
        }

        val resolved = resolveCardAtWatchSlot(context, paymentAppId, watchSlot, catalogMaskedPan)
            ?: return@withContext null
        val (tokenRef, pnoType, maskedPan) = resolved
        logger.debug("run: slot=$watchSlot tokenRef=$tokenRef pan=$maskedPan")

        val deletedOnSe = deleteOnSecureElement(context, paymentAppId, seId, tokenRef, pnoType)
        if (!deletedOnSe) {
            logger.debug("run: SE ɾ��ʧ�� tokenRef=$tokenRef")
            return@withContext null
        }
        cleanupAfterDelete(context, paymentAppId, tokenRef, maskedPan)
        tokenRef
    }

    private fun resolveCardAtWatchSlot(
        context: Context,
        paymentAppId: String,
        watchSlot: Int,
        catalogMaskedPan: String?,
    ): Triple<String, String, String>? {
        val localCards = HostCardCache.readForPaymentApp(context, paymentAppId)
        val watchCards = PayCardWatchSync.buildWatchCardsFromLocalList(context, paymentAppId, localCards)
        val atSlot = watchCards.find { it.slot == watchSlot }
        val maskedPan = catalogMaskedPan?.trim()?.takeIf { it.isNotEmpty() }
            ?: atSlot?.maskedPan?.trim()?.takeIf { it.isNotEmpty() }
        if (maskedPan.isNullOrBlank()) {
            logger.debug("resolveCardAtWatchSlot: �޷����� slot=$watchSlot �Ŀ��� (local=${localCards.size})")
            return null
        }
        val details = localCards.firstOrNull {
            PayCardWatchSync.formatMaskedPan(it.dpanSuffix) == maskedPan
        } ?: localCards.firstOrNull { card ->
            card.dpanSuffix?.let { PayCardWatchSync.formatMaskedPan(it) } == maskedPan
        } ?: atSlot?.let { wc ->
            localCards.firstOrNull {
                PayCardWatchSync.formatMaskedPan(it.dpanSuffix) == wc.maskedPan
            }
        } ?: localCards.getOrNull(watchSlot - 1)
        if (details == null) {
            logger.debug("resolveCardAtWatchSlot: �����޿� pan=$maskedPan slot=$watchSlot")
            return null
        }
        val tokenRef = details.digitizationReferenceNumber?.trim().orEmpty()
        if (tokenRef.isEmpty()) {
            logger.debug("resolveCardAtWatchSlot: �� digitizationRef pan=$maskedPan")
            return null
        }
        val pno = details.pnoType?.trim().orEmpty()
        if (pno.isEmpty()) {
            logger.debug("resolveCardAtWatchSlot: �� pnoType")
            return null
        }
        return Triple(tokenRef, pno, maskedPan)
    }

    private suspend fun deleteOnSecureElement(
        context: Context,
        paymentAppId: String,
        seId: String,
        tokenRef: String,
        pnoType: String,
    ): Boolean {
        val cardList = StorageRepository.getLocalCardListForStatusApi(
            context,
            tokenRef,
            paymentAppId,
        )
        val deviceDetails = BaseFragment.DeviceDetails(
            connected = BluetoothStateManager.isConnected,
        )
        val update = WalletRepository.updateCardStatus(
            context = context,
            status = DELETED_STATUS,
            cardList = cardList,
            wearableAppInstanceId = paymentAppId,
            digitizationReferenceNumber = tokenRef,
            pnoType = pnoType,
            deviceDetails = deviceDetails,
        )
        if (!update.isSuccess) {
            logger.debug("updateCardStatus ʧ��: ${update.errorMessage}")
            return runPendingDeleteScripts(context, seId, tokenRef)
        }
        val body = update.response ?: return false
        val status = body.statusMessage.orEmpty()
        return when {
            status == CommonResponse.SUCCESS.response -> {
                val scripts = body.deleteScriptList.orEmpty()
                if (scripts.isEmpty()) {
                    logger.debug("updateCardStatus SUCCESS �޽ű����� getPending")
                    runPendingDeleteScripts(context, seId, tokenRef)
                } else {
                    runDeleteScripts(context, seId, tokenRef, scripts, paymentAppId)
                }
            }
            status.contains(TOKEN_IS_ALREADY_IN_DELETED_STATE, ignoreCase = true) -> {
                logger.debug("�ƶ����� Deleted����Ϊ SE ��ɾ")
                true
            }
            status.contains(NO_PENDING_TASK, ignoreCase = true) -> {
                logger.debug("�� pending���� getPending ȷ��")
                runPendingDeleteScripts(context, seId, tokenRef)
            }
            else -> {
                logger.debug("updateCardStatus �ǳ���״̬: $status")
                false
            }
        }
    }

    private suspend fun runPendingDeleteScripts(
        context: Context,
        seId: String,
        tokenRef: String,
    ): Boolean {
        val pending = WalletRepository.fetchPendingTasks(
            context = context,
            seId = seId,
            digitizationReferenceNumber = tokenRef,
        )
        if (!pending.isSuccess) {
            logger.debug("getPendingTask ʧ��: ${pending.errorMessage}")
            return false
        }
        val response = pending.response
        if (response == null || PendingDeleteTaskResponseHelper.isNoPendingDeleteTask(response)) {
            logger.debug("getPending: �޴�ִ��ɾ���ű�����Ϊ�����")
            return true
        }
        if (response.statusMessage != CommonResponse.SUCCESS.response) {
            logger.debug("getPending ״̬: ${response.statusMessage}")
            return response.statusMessage?.contains(TOKEN_IS_ALREADY_IN_DELETED_STATE, ignoreCase = true) == true
        }
        val scripts = response.deleteScriptList.orEmpty()
        if (scripts.isEmpty()) {
            return true
        }
        return runDeleteScripts(context, seId, tokenRef, scripts, null)
    }

    private suspend fun runDeleteScripts(
        context: Context,
        seId: String,
        tokenRef: String,
        scripts: List<DeleteScriptBase>,
        paymentAppId: String?,
    ): Boolean {
        SecureElementScriptCoordinator.awaitIdle()
        val clearDefault = paymentAppId?.let { shouldClearDefaultOnDelete(it, tokenRef) } ?: false
        val handler = ScriptHandler(context.applicationContext, silentScriptCallbacks())
        for ((index, script) in scripts.withIndex()) {
            val jsonBytes = ScriptDataParser.decodeToJsonBytes(script.scriptData)
            if (jsonBytes == null) {
                logger.debug("ɾ���ű� ${index + 1}: scriptData ��Ч")
                return false
            }
            var success = executeDeleteScript(handler, jsonBytes, clearDefault)
            if (!success) {
                logger.debug("ɾ���ű� ${index + 1}: ����һ��")
                success = executeDeleteScript(handler, jsonBytes, clearDefault)
            }
            if (!success) {
                logger.debug("ɾ���ű� ${index + 1}/${scripts.size} ʧ��")
                return false
            }
            acknowledgeScript(context, seId, script, tokenRef)
            logger.debug("ɾ���ű� ${index + 1}/${scripts.size} �ɹ�")
        }
        return true
    }

    private suspend fun executeDeleteScript(
        handler: ScriptHandler,
        jsonBytes: ByteArray,
        clearDefaultCard: Boolean,
    ): Boolean = suspendCancellableCoroutine { cont ->
        handler.deleteScript(jsonBytes, clearDefaultCard = clearDefaultCard)
            .whenComplete { success, throwable ->
                if (cont.isActive) {
                    cont.resume(success == true && throwable == null)
                }
            }
    }

    private suspend fun acknowledgeScript(
        context: Context,
        seId: String,
        script: DeleteScriptBase,
        tokenRef: String,
    ) {
        val scriptId = script.scriptId ?: return
        val digitizeRef = script.digitizationReferenceNumber
            ?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            ?: tokenRef
        val ack = WalletRepository.acknowledgePendingTask(
            context = context,
            seId = seId,
            scriptId = scriptId.toLong(),
            digitizationReferenceNumber = digitizeRef,
        )
        if (!ack.isSuccess) {
            logger.debug("acknowledgePendingTask ʧ��: ${ack.errorMessage}")
        }
    }

    private fun shouldClearDefaultOnDelete(paymentAppId: String, tokenRef: String): Boolean {
        val defaultRef = StorageRepository.readString(PreferenceKey.deviceKey(paymentAppId)).trim()
        return tokenRef.isNotBlank() && defaultRef.isNotEmpty() &&
            tokenRef.equals(defaultRef, ignoreCase = true)
    }

    private suspend fun cleanupAfterDelete(
        context: Context,
        paymentAppId: String,
        tokenRef: String,
        maskedPan: String,
    ) {
        clearDefaultIfDeleted(paymentAppId, tokenRef)
        val suffix = maskedPan.removePrefix("****").trim()
        if (suffix.isNotEmpty()) {
            StorageRepository.removeNicknameForCard(context, paymentAppId, suffix)
        }
        StorageRepository.deleteLocalCardByDigitizeRef(context, tokenRef)
        val refresh = WalletRepository.fetchProvisionedCards(context, paymentAppId)
        if (refresh.isSuccess) {
            StorageRepository.saveProvisionedCardsToLocalDb(context, paymentAppId, refresh.response)
        }
        PayCardWatchSync.syncToWatchFromLocalDb(context, paymentAppId)
        logger.debug("cleanupAfterDelete: �����Ѹ��²��Ѷ����ֱ� tokenRef=$tokenRef")
    }

    private fun clearDefaultIfDeleted(paymentAppId: String, tokenRef: String) {
        val key = PreferenceKey.deviceKey(paymentAppId)
        val current = StorageRepository.readString(key).trim()
        if (current.equals(tokenRef.trim(), ignoreCase = true)) {
            StorageRepository.saveString(key, "")
        }
    }

    private fun silentScriptCallbacks() = object : ScriptHandler.Callbacks {
        override fun showLoading(show: Boolean, msg: String) = Unit
        override fun showToast(message: String) = Unit
        override fun updateLogs(message: String) {
            logger.debug("ScriptHandler: $message")
        }
    }
}
