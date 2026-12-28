// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet

import com.infineon.secora.iwearable.IOdmSharedLink
import com.infineon.secora.iwearable.IWearable
import com.infineon.secora.wallet.domain.wearable.ble.BluetoothStateManager
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.Consumer

/**
 * Titan / Fission 宿主在 pay_wallet 进程内重建共享 SECORA（[IOdmSharedLink]）的钩子。
 *
 * 实现方：[com.szfission.wear.demo.pay.PayWalletHostBridge]（`connectOverFissionBle` + `registerHostProtocol`）。
 */
object PaySharedSecoraBridge {

    private val logger = getApplicationLogger("PaySharedSecoraBridge")

    fun interface Host {
        fun ensureSharedSecoraChannel(
            onReady: Runnable,
            onFailure: Consumer<String>,
        )
    }

    @Volatile
    var host: Host? = null

    private val ensureInFlight = AtomicBoolean(false)

    /** Shared SECORA exists but GATT / indication path is no longer usable. */
    fun sharedSecoraNeedsRecovery(): Boolean {
        if (!PayExternalLaunch.usesFissionSharedBleTransport()) return false
        val protocol = BluetoothStateManager.activeProtocol ?: return true
        if (protocol !is IOdmSharedLink) return true
        return !protocol.isConnected
    }

    /**
     * Ensures [BluetoothStateManager.activeProtocol] is a live [IOdmSharedLink] on the Fission GATT.
     * No-op when already healthy; otherwise delegates to [host] (full re-setup).
     */
    @JvmStatic
    fun ensureReady(
        onReady: Runnable,
        onFailure: Consumer<String>,
    ) {
        ensureReady({ onReady.run() }, { onFailure.accept(it) })
    }

    fun ensureReady(
        onReady: () -> Unit,
        onFailure: (String) -> Unit,
    ) {
        if (!PayExternalLaunch.usesFissionSharedBleTransport()) {
            onReady()
            return
        }
        val protocol = BluetoothStateManager.activeProtocol
        if (protocol is IOdmSharedLink && protocol.isConnected) {
            onReady()
            return
        }
        val hostImpl = host
        if (hostImpl == null) {
            logger.error("ensureReady: no Fission host registered for SECORA rebuild")
            onFailure("SECORA host bridge not registered")
            return
        }
        if (!ensureInFlight.compareAndSet(false, true)) {
            logger.debug("ensureReady: rebuild already in flight")
            onFailure("SECORA rebuild in progress")
            return
        }
        logger.info("ensureReady: rebuilding shared SECORA on Fission BLE")
        hostImpl.ensureSharedSecoraChannel(
            Runnable {
                ensureInFlight.set(false)
                onReady()
            },
            Consumer { message ->
                ensureInFlight.set(false)
                onFailure(message)
            },
        )
    }

    @JvmStatic
    fun invalidateSharedLinkIfStale() {
        val protocol = BluetoothStateManager.activeProtocol as? IOdmSharedLink ?: return
        if (protocol.isConnected) return
        logger.debug("invalidateSharedLinkIfStale: releasing dead IOdmSharedLink")
        protocol.releaseSharedTransport()
        BluetoothStateManager.setActiveProtocol(null)
    }
}