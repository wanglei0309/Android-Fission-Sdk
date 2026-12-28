// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet.watch

import android.content.Context
import com.infineon.secora.wallet.PayCardProtocol
import com.infineon.secora.wallet.PayHostFssSync
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.data.local.hostdb.HostCardCache
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import com.infineon.secora.wallet.domain.wearable.ble.BluetoothStateManager
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * App 本地卡列表 ? 手表展示（0701/0702）同步协调器。
 *
 * - **真相源**：SE/云端 + 本地 DB 的卡列表。
 * - **手表**：仅展示；SE 开卡成功但 0701 失败时仍为 dirty，直到 8701 成功或重连对账成功。
 * - **触发**：标脏、BLE 连上、列表刷新、开卡命名后、0701/0702 NACK/超时。
 */
object WatchCardListSyncCoordinator {

    private val logger = getApplicationLogger("WatchCardListSync")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val reconcileMutex = Mutex()

    @JvmStatic
    fun markDirty(reason: String) {
        StorageRepository.saveString(PreferenceKey.WATCH_CARD_DISPLAY_DIRTY, "1")
        logger.debug("markDirty: $reason")
    }

    @JvmStatic
    fun isDirty(): Boolean =
        StorageRepository.readString(PreferenceKey.WATCH_CARD_DISPLAY_DIRTY).trim() == "1"

    private fun markInSync(fingerprint: String) {
        StorageRepository.saveString(PreferenceKey.WATCH_CARD_DISPLAY_DIRTY, "")
        StorageRepository.saveString(PreferenceKey.WATCH_CARD_DISPLAY_ACK_FP, fingerprint)
        logger.debug("markInSync: fp=$fingerprint")
    }

    private fun lastAckedFingerprint(): String =
        StorageRepository.readString(PreferenceKey.WATCH_CARD_DISPLAY_ACK_FP).trim()

    fun fingerprint(cards: List<PayCardProtocol.Card>): String =
        cards.sortedBy { it.slot }.joinToString("|") { c ->
            "${c.slot}:${c.maskedPan}:${c.nickname}:${c.isDefault}"
        }

    /**
     * 在后台排队一次对账（带去重；并发调用会串行执行）。
     */
    @JvmStatic
    fun scheduleReconcile(context: Context, paymentAppInstanceId: String, reason: String) {
        logger.debug("scheduleReconcile: reason=$reason pid=${paymentAppInstanceId.take(8)}…")
        scope.launch {
            reconcile(context.applicationContext, paymentAppInstanceId, emptyMap())
        }
    }

    /**
     * 以本地 DB 为准整表对账到手表，并等待每包 0701/0702 的 BLE ACK。
     *
     * @return true 表示本次认为手表展示已与本地列表一致（含「无需发送」）。
     */
    /** Host Fission GATT or Secora BLE link is up and [PayCardProtocol.transport] is registered. */
    @JvmStatic
    fun canPushToWatch(context: Context): Boolean {
        if (PayCardProtocol.transport == null) {
            return false
        }
        if (BluetoothStateManager.isConnected) {
            return true
        }
        val seId = StorageRepository.readString(PreferenceKey.DEVICE_SE_ID)
        return BluetoothStateManager.isDeviceConnected(seId, context.applicationContext)
    }

    suspend fun reconcile(
        context: Context,
        paymentAppInstanceId: String,
        nicknameByDigitizationRef: Map<String, String> = emptyMap(),
    ): Boolean = withContext(Dispatchers.IO) {
        if (!canPushToWatch(context)) {
            logger.debug("reconcile: watch card transport not ready")
            return@withContext false
        }
        if (paymentAppInstanceId.isBlank()) {
            return@withContext false
        }
        reconcileMutex.withLock {
            PayHostFssSync.awaitHostBleTransportIdle()
            val localCards = HostCardCache.readForPaymentApp(context, paymentAppInstanceId)
            val desired = PayCardWatchSync.buildWatchCardsFromLocalList(
                context,
                paymentAppInstanceId,
                localCards,
                nicknameByDigitizationRef,
            )
            val fp = fingerprint(desired)
            val needsSend =
                if (desired.isEmpty()) {
                    // App list is authoritative: push 0702 until ACK matches empty fingerprint.
                    isDirty() ||
                        fp != lastAckedFingerprint() ||
                        lastAckedFingerprint().isNotBlank()
                } else {
                    isDirty() ||
                        fp != lastAckedFingerprint() ||
                        PayCardProtocol.isCloudWatchListConflict(desired)
                }
            if (!needsSend) {
                logger.debug("reconcile: already in sync (${desired.size} cards)")
                return@withLock true
            }
            if (desired.isEmpty()) {
                logger.debug("reconcile: app card list empty — clearing watch display (0702)")
            }
            logger.debug(
                "reconcile: pushing ${desired.size} cards dirty=${isDirty()} " +
                    "conflict=${PayCardProtocol.isCloudWatchListConflict(desired)}"
            )
            val ok = PayCardProtocol.syncCloudListToWatchAwaitAck(desired)
            if (ok) {
                if (desired.isEmpty()) {
                    markInSync("")
                } else {
                    markInSync(fp)
                }
            } else {
                markDirty("reconcile_ack_failed")
            }
            ok
        }
    }

    /** 本地列表变更后调用（例如落库、开卡 notify 成功）。 */
    @JvmStatic
    fun onLocalCardListChanged(reason: String) {
        markDirty(reason)
    }

    @JvmStatic
    fun onBlePayCardAck(success: Boolean, cmdId: String?) {
        PayCardBigDataAckTracker.onPayCardBleResult(cmdId, success)
        if (!success) {
            markDirty("ble_nack_${cmdId.orEmpty()}")
        }
    }
}