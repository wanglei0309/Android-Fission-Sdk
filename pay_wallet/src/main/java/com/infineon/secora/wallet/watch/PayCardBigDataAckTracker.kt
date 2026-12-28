// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet.watch

import com.infineon.secora.wallet.PayCardProtocol
import com.infineon.secora.wallet.PayCardWatchDiag
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 等待手表对 0701/0702 的 8701/8702（或 3701/3702 失败）应答。
 * 用于「确认手表展示已落盘」后再更新 catalog / 清除 dirty。
 */
object PayCardBigDataAckTracker {

    private val logger = getApplicationLogger("PayCardBigDataAckTracker")

    private val pending = AtomicReference<CompletableDeferred<Boolean>?>(null)

    private fun transport() = PayCardProtocol.transport

    suspend fun sendCardInfoAndAwait(body: ByteArray, timeoutMs: Long = 15_000L): Boolean {
        val waiter = CompletableDeferred<Boolean>()
        if (!pending.compareAndSet(null, waiter)) {
            logger.debug("sendCardInfoAndAwait: another pay-card big-data op in flight")
            return false
        }
        try {
            val t = transport()
            if (t == null) {
                logger.debug("sendCardInfoAndAwait: no transport")
                return false
            }
            t.sendCardInfo(body)
            return withTimeoutOrNull(timeoutMs) { waiter.await() } == true
        } finally {
            pending.compareAndSet(waiter, null)
        }
    }

    suspend fun sendTxnAndAwait(body: ByteArray, timeoutMs: Long = 20_000L): Boolean {
        val waiter = CompletableDeferred<Boolean>()
        if (!pending.compareAndSet(null, waiter)) {
            logger.debug("sendTxnAndAwait: another pay-card big-data op in flight")
            return false
        }
        try {
            val t = transport()
            if (t == null) {
                logger.debug("sendTxnAndAwait: no transport")
                return false
            }
            t.sendTxn(body)
            return withTimeoutOrNull(timeoutMs) { waiter.await() } == true
        } finally {
            pending.compareAndSet(waiter, null)
        }
    }

    suspend fun sendClearAllAndAwait(timeoutMs: Long = 15_000L): Boolean {
        val waiter = CompletableDeferred<Boolean>()
        if (!pending.compareAndSet(null, waiter)) {
            logger.debug("sendClearAllAndAwait: another pay-card big-data op in flight")
            return false
        }
        try {
            val t = transport()
            if (t == null) {
                logger.debug("sendClearAllAndAwait: no transport")
                return false
            }
            t.sendClearAll()
            return withTimeoutOrNull(timeoutMs) { waiter.await() } == true
        } finally {
            pending.compareAndSet(waiter, null)
        }
    }

    /**
     * 解析 `PAY_CARD_NACK|0702|0x1|...`。
     * 协议 §10：`3702` 错误码 `0x01` 表示手表侧当前无卡 —— 视作清空幂等成功（LA66Pro 实测）。
     */
    @JvmStatic
    fun onPayCardNackFromError(errorMsg: String?) {
        if (errorMsg.isNullOrBlank()) {
            return
        }
        val idx = errorMsg.indexOf(PayCardWatchDiag.NACK_PREFIX)
        if (idx < 0) {
            return
        }
        val parts = errorMsg.substring(idx).split("|")
        if (parts.size < 3) {
            return
        }
        val reqCmd = parts[1].trim()
        val code = parts[2].trim().removePrefix("0x").removePrefix("0X").toIntOrNull(16) ?: return
        val success = isIdempotentNackSuccess(reqCmd, code)
        if (success) {
            logger.debug(
                "onPayCardNackFromError: treat $reqCmd err=0x${code.toString(16)} as success (idempotent)"
            )
        }
        onPayCardBleResult(reqCmd, success)
        if (!success) {
            WatchCardListSyncCoordinator.markDirty("ble_nack_$reqCmd")
        }
    }

    private fun isIdempotentNackSuccess(reqCmd: String, errorCode: Int): Boolean =
        when (reqCmd) {
            "0702" -> errorCode == 0x01
            else -> false
        }

    /** 由 [PayCardWatchDiag] / PayHostFssBridge 在 BLE 回调线程调用。 */
    @JvmStatic
    fun onPayCardBleResult(cmdId: String?, success: Boolean) {
        val id = cmdId?.trim().orEmpty()
        if (id != "0701" && id != "0702" && id != "0703") {
            return
        }
        val waiter = pending.getAndSet(null)
        if (waiter == null) {
            logger.debug("onPayCardBleResult: no waiter cmdId=$id success=$success")
            return
        }
        if (waiter.complete(success)) {
            logger.debug("onPayCardBleResult: cmdId=$id success=$success")
        }
    }
}