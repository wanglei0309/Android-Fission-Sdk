// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: CdcvmUnlockSession.kt remembers whether THIS phone explicitly unlocked payments on the
 * wearable during the current Bluetooth connection.
 */
package com.infineon.secora.wallet.cdcvm

import android.os.SystemClock
import com.infineon.secora.wearable.cdcvm.PaWindowTracker

/**
 * Tracks the explicit "Unlock payments" done on this phone, so the UI never reports payments as unlocked
 * just because the wearable's unlock (PA) window is open.
 *
 * The wearable's PA window belongs to the wearable, not to a phone: if another phone unlocked it a moment
 * ago, the status bit is high here too. The app follows the rule - after a Bluetooth (re)connect,
 * stay locked until the user completes Unlock on this phone. A new connection is recognised by its
 * link token, so a reconnect is covered even while no screen is polling.
 *
 * State is kept in memory only: an app restart drops the Bluetooth connection, so the next connection
 * needs a fresh unlock anyway. Not thread-safe by design; it is used from the main thread only.
 */
object CdcvmUnlockSession {

    /** Marker for "this phone has not unlocked in this connection". */
    private const val NOT_UNLOCKED = -1L

    /**
     * A low status bit seen this soon after an unlock does not clear it: the wearable raises the bit a
     * moment after VERIFY succeeds.
     */
    private const val BIT_RISE_GRACE_MS = 10_000L

    private var linkSeId: String? = null
    private var linkToken: Int = 0
    private var unlockedAtMs: Long = NOT_UNLOCKED

    /**
     * Tells the session which Bluetooth link is active. A different wearable or a different link (a
     * reconnect creates a new protocol object) starts a new session in the locked state.
     *
     * @param seId Secure element id of the connected wearable.
     * @param token Identity of the current Bluetooth link, 0 when unknown.
     */
    fun onLink(seId: String, token: Int) {
        if (seId == linkSeId && token == linkToken) return
        linkSeId = seId
        linkToken = token
        unlockedAtMs = NOT_UNLOCKED
    }

    /** Records an explicit, successful Unlock (UC-02 verify) on this phone for [seId]. */
    fun markUnlocked(seId: String, nowMs: Long = SystemClock.elapsedRealtime()) {
        if (seId != linkSeId) {
            linkSeId = seId
            linkToken = 0
        }
        unlockedAtMs = nowMs
    }

    /** Forgets the unlock, for example after the window ended, a passcode change or a reset. */
    fun clear(seId: String) {
        if (seId == linkSeId) unlockedAtMs = NOT_UNLOCKED
    }

    /**
     * Forgets the unlock for [seId] unless it was recorded within [BIT_RISE_GRACE_MS], used when the status
     * bit is seen low.
     */
    fun clearUnlessJustUnlocked(seId: String, nowMs: Long) {
        if (seId != linkSeId || unlockedAtMs == NOT_UNLOCKED) return
        if (nowMs - unlockedAtMs > BIT_RISE_GRACE_MS) unlockedAtMs = NOT_UNLOCKED
    }

    /** `true` when this phone unlocked [seId] in this connection and the 172 s window has not passed. */
    fun isUnlocked(seId: String, nowMs: Long = SystemClock.elapsedRealtime()): Boolean =
        seId == linkSeId && unlockedAtMs != NOT_UNLOCKED && nowMs - unlockedAtMs <= PaWindowTracker.PA_WINDOW_MS

    /** Drops everything, used when the wearable disconnects. */
    fun reset() {
        linkSeId = null
        linkToken = 0
        unlockedAtMs = NOT_UNLOCKED
    }
}
