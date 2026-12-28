// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: RedigitizeUiRelay.kt hands the progress and the result of the redigitization flow to the screen that is
 * attached, and keeps a result that ended while no screen was attached (the user switched to another app during the
 * wait for the provisioning push) until a screen attaches again.
 **/
package com.infineon.secora.wallet.domain.redigitize

import java.util.concurrent.atomic.AtomicReference

/**
 * Relay between the flow and the screen that shows its loader and result.
 */
class RedigitizeUiRelay : RedigitizeUi {

    private val attached = AtomicReference<RedigitizeUi?>(null)
    private val pendingOutcome = AtomicReference<Pair<RedigitizeOutcome, RedigitizeCard?>?>(null)

    /** True while a screen is attached. */
    val hasScreen: Boolean get() = attached.get() != null

    /**
     * Attaches a screen. A result that ended meanwhile is delivered first, then the current state of the flow, so the
     * screen can hide a loader that it still shows for a step that has ended.
     *
     * @param ui The screen.
     * @param inProgress Whether a step is running now.
     */
    fun attach(ui: RedigitizeUi, inProgress: Boolean) {
        attached.set(ui)
        pendingOutcome.getAndSet(null)?.let { (outcome, card) -> ui.onFinished(outcome, card) }
        ui.onProgress(inProgress, null)
    }

    /**
     * Detaches the screen, unless another screen attached itself in the meantime.
     *
     * @param ui The screen.
     */
    fun detach(ui: RedigitizeUi) {
        attached.compareAndSet(ui, null)
    }

    /** Forwards a progress change to the attached screen; it is dropped when no screen is attached. */
    override fun onProgress(inProgress: Boolean, card: RedigitizeCard?) {
        attached.get()?.onProgress(inProgress, card)
    }

    /** Forwards the outcome to the attached screen, or keeps it as pending until a screen attaches. */
    override fun onFinished(outcome: RedigitizeOutcome, card: RedigitizeCard?) {
        val ui = attached.get()
        if (ui != null) ui.onFinished(outcome, card) else pendingOutcome.set(outcome to card)
    }
}
