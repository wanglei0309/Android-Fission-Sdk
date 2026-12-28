// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet.watch

import android.content.Context
import com.infineon.secora.wallet.PayCardProtocol
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger

/**
 * 协议 V1.4 §4.6：手表恢复出厂后 App 清除 PIN 同步状态，避免 `PIN:1` 回推旧口令。
 */
object WatchPayFactoryReset {

    private val logger = getApplicationLogger("WatchPayFactoryReset")

    @JvmStatic
    fun onDeviceFactoryReset(context: Context) {
        val app = context.applicationContext
        logger.debug("onDeviceFactoryReset: clear watch PIN sync and catalog")
        WatchPinSyncStore.clear(app)
        PayCardProtocol.onFactoryResetFromWatch()
        WatchCardListSyncCoordinator.markDirty("factory_reset")
    }
}