// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: PasscodeFlowStore.kt keeps the wearable passcodes entered on one screen of the setup or change flow
 * for the next screen of that flow, in memory only and never in Fragment arguments or saved state.
 **/
package com.infineon.secora.wallet.ui.fragment

/**
 * In-memory holder of the passcodes of a running wearable passcode flow.
 *
 * The digits are kept as character arrays and overwritten by [clear], which runs when a flow starts, ends or is left.
 * Nothing is written to Fragment arguments, the saved instance state or a file, so after the app process is
 * restarted the holder is empty and the flow starts again.
 */
internal object PasscodeFlowStore {

    private val lock = Any()
    private var pending: CharArray? = null
    private var current: CharArray? = null

    /** The new passcode chosen on the previous screen, for a confirm step; null when there is none. */
    val pendingPasscode: String?
        get() = synchronized(lock) { pending?.let { String(it) } }

    /** The existing passcode entered first in the change flow; null when there is none. */
    val currentPasscode: String?
        get() = synchronized(lock) { current?.let { String(it) } }

    /**
     * Keeps the new passcode for the confirm step, replacing an earlier one.
     *
     * @param passcode The passcode entered.
     */
    fun setPendingPasscode(passcode: String) {
        synchronized(lock) {
            pending?.fill('\u0000')
            pending = passcode.toCharArray()
        }
    }

    /**
     * Keeps the existing passcode of the change flow, replacing an earlier one.
     *
     * @param passcode The passcode entered.
     */
    fun setCurrentPasscode(passcode: String) {
        synchronized(lock) {
            current?.fill('\u0000')
            current = passcode.toCharArray()
        }
    }

    /** Overwrites and drops both passcodes. Safe to call when there is none. */
    fun clear() {
        synchronized(lock) {
            pending?.fill('\u0000')
            current?.fill('\u0000')
            pending = null
            current = null
        }
    }
}
