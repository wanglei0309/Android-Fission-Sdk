// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: RedigitizeManager.kt holds the one [RedigitizeCoordinator] of the app and connects it to the push
 * service, the card list screen (which shows the loader and the result) and the card state helper.
 **/
package com.infineon.secora.wallet.domain.redigitize

import com.infineon.secora.wallet.MyApplication
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import com.infineon.secora.wallet.utils.constants.Constants
import com.infineon.secora.wallet.utils.helper.CardRedigitizeHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Access point of the redigitization flow.
 */
object RedigitizeManager {

    private val logger = getApplicationLogger(RedigitizeManager::class.java.simpleName)
    private val relay = RedigitizeUiRelay()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** The per-card state of the redigitization flow. */
    val store: RedigitizeStore by lazy { RedigitizeStore() }

    /** The coordinator of the app. */
    val coordinator: RedigitizeCoordinator by lazy {
        RedigitizeCoordinator(
            store = store,
            gateway = RedigitizeGatewayImpl(MyApplication.appContext),
            scope = scope,
            ui = { relay },
            // A screen must be attached to show the loader; without one the next tap provisions.
            canAutoStart = { relay.hasScreen },
            onCompleted = ::onCompleted,
            completedRecently = { CardRedigitizeHelper.completedRecently(it) },
            log = { logger.debug(it) }
        )
    }

    /**
     * Attaches the screen that shows the progress and the result of the flow. A result that ended while no screen was
     * attached is shown now, and the screen is told whether a step is running.
     *
     * @param ui The screen.
     */
    fun attach(ui: RedigitizeUi) = relay.attach(ui, coordinator.inProgress.value)

    /**
     * Detaches the screen, unless another screen attached itself in the meantime.
     *
     * @param ui The screen.
     */
    fun detach(ui: RedigitizeUi) = relay.detach(ui)

    /**
     * Maps a message type of a push to the push of the redigitization flow.
     *
     * @param msgType Message type of the FCM payload.
     * @return The push, or null when the type is not one that the flow acts on.
     */
    fun pushOf(msgType: String): RedigitizeCoordinator.Push? = when {
        Constants.REDIGITIZE_PROVISION_TYPES.any { it.equals(msgType, ignoreCase = true) } ->
            RedigitizeCoordinator.Push.PROVISION
        Constants.REDIGITIZE_ADVICE_TYPES.any { it.equals(msgType, ignoreCase = true) } ->
            RedigitizeCoordinator.Push.ADVICE
        else -> null
    }

    /**
     * Called when a card's redigitization completed: marks it as completed and sets its local status back to active.
     *
     * @param ref Digitization reference number of the card.
     */
    private fun onCompleted(ref: String) {
        CardRedigitizeHelper.markCompleted(ref)
        scope.launch {
            StorageRepository.updateLocalCardStatus(MyApplication.appContext, ref, Constants.ACTIVE_STATUS)
        }
    }
}
