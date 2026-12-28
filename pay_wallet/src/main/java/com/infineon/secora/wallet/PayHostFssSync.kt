// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet

import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger

/**
 * Host（Fission App）与手表之间的功能开关 FSS 同步桥接。
 *
 * 英飞凌支付添卡流程：
 * - 用户点击「+」添卡时：AT+FSS:62,1（LA66Pro：手表已在等待页时可重复下发）
 * - 用户退出添卡：AT+FSS:62,0（与 64 失败区分）
 * - 添卡完成：AT+FSS:63,1（LA66Pro：在 0701 收到 8701 之后）
 * - 添卡失败：AT+FSS:64,1
 *
 * 具体 AT 发送由宿主通过 [Delegate] 实现（通常为 [FissionSdkBleManage]）。
 */
object PayHostFssSync {

    private val logger = getApplicationLogger("PayHostFssSync")

    @Volatile
    private var addCardSessionActive = false

    /** FSS:63 发出时刻，供 0701 维测对比间隔。 */
    @Volatile
    @JvmField
    var lastFss63AtMs: Long = 0L

    fun interface PaymentIcPowerCallback {
        fun onResult(powered: Boolean)
    }

    interface Delegate {
        fun notifyInfineonPayAddCardStarting()
        fun notifyInfineonPayAddCardCancelled()
        fun notifyInfineonPayAddCardSuccess()
        fun notifyInfineonPayAddCardFailed()

        /** 发送 AT+ICP:1。结果由 [onPaymentIcPowerResult] 交回。 */
        fun sendPaymentIcPowerOn()

        /**
         * 等待宿主 Fission BLE 指令队列清空，避免与 Secora APDU 抢链路（0xFF）。
         */
        fun awaitHostBleTransportIdle(timeoutMs: Long): Boolean
    }

    @Volatile
    var delegate: Delegate? = null

    private val icpLock = Any()
    private var pendingIcp: PaymentIcPowerCallback? = null

    /** 在用户点击「+」或响应手表 65 时调用（发送 AT+FSS:62,1，LA66Pro 幂等）。 */
    @JvmStatic
    fun onAddCardStarting() {
        val host = delegate
        if (host == null) {
            logger.debug("onAddCardStarting: no host delegate registered")
            addCardSessionActive = true
            return
        }
        val idempotent = addCardSessionActive
        addCardSessionActive = true
        logger.debug("onAddCardStarting: FSS f=62,1 idempotent=$idempotent")
        host.notifyInfineonPayAddCardStarting()
    }

    /**
     * LA66Pro：在 **0701 收到 8701** 之后调用，发送 AT+FSS:63,1 关闭手表添卡等待页。
     * 调用方须先完成 [com.infineon.secora.wallet.watch.PayCardWatchSync.refreshProvisionAndSyncToWatch]
     * 或 [com.infineon.secora.wallet.watch.WatchCardListSyncCoordinator.reconcile]。
     */
    @JvmStatic
    fun onAddCardSuccess() {
        if (!addCardSessionActive) {
            return
        }
        addCardSessionActive = false
        val host = delegate
        if (host == null) {
            logger.debug("onAddCardSuccess: no host delegate registered")
            return
        }
        lastFss63AtMs = System.currentTimeMillis()
        logger.debug("onAddCardSuccess: FSS f=63 atMs=$lastFss63AtMs")
        host.notifyInfineonPayAddCardSuccess()
    }

    /** 用户主动退出添卡（返回/取消），关手表等待页。 */
    @JvmStatic
    fun onAddCardUserCancelled() {
        if (!addCardSessionActive) {
            return
        }
        addCardSessionActive = false
        val host = delegate
        if (host == null) {
            logger.debug("onAddCardUserCancelled: no host delegate registered")
            return
        }
        logger.debug("onAddCardUserCancelled: FSS f=62,s=0")
        host.notifyInfineonPayAddCardCancelled()
    }

    /** 添卡流程失败结束时调用。 */
    @JvmStatic
    fun onAddCardFailed() {
        if (!addCardSessionActive) {
            return
        }
        addCardSessionActive = false
        val host = delegate
        if (host == null) {
            logger.debug("onAddCardFailed: no host delegate registered")
            return
        }
        logger.debug("onAddCardFailed: FSS f=64")
        host.notifyInfineonPayAddCardFailed()
    }

    /**
     * 等宿主 BLE 发完 AT/FSS 再跑支付脚本。无 [Delegate] 时视为已空闲。
     */
    @JvmStatic
    fun awaitHostBleTransportIdle(timeoutMs: Long = 8_000L): Boolean =
        delegate?.awaitHostBleTransportIdle(timeoutMs) ?: true

    /** 添加设备前通知手表给支付 IC 上电。收到 AT+ICP:1,1 时 powered 为 true。 */
    @JvmStatic
    fun requestPaymentIcPower(callback: PaymentIcPowerCallback) {
        val host = delegate
        if (host == null) {
            logger.debug("requestPaymentIcPower: no host delegate registered")
            callback.onResult(false)
            return
        }
        val previous = synchronized(icpLock) {
            val old = pendingIcp
            pendingIcp = callback
            old
        }
        previous?.onResult(false)
        logger.debug("requestPaymentIcPower: AT+ICP:1")
        host.sendPaymentIcPowerOn()
    }

    /** 手表对 AT+ICP 的最终结果。powered 为 true 仅表示 AT+ICP:1,1。 */
    @JvmStatic
    fun onPaymentIcPowerResult(powered: Boolean) {
        val callback = synchronized(icpLock) {
            val current = pendingIcp
            pendingIcp = null
            current
        }
        if (callback == null) {
            logger.debug("onPaymentIcPowerResult: no waiter, powered=$powered")
            return
        }
        logger.debug("onPaymentIcPowerResult: powered=$powered")
        callback.onResult(powered)
    }

    /** 放弃当前添卡会话且不发送结果 FSS（未发送 f=62 时）。 */
    @JvmStatic
    fun resetAddCardSession() {
        addCardSessionActive = false
    }
}
