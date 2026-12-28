// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: WalletLock.kt notes when the app goes to the background and tells, when it comes back, whether the
 * wallet has to be unlocked again with the wallet PIN or biometrics.
 **/
package com.infineon.secora.wallet.utils.helper

import android.os.SystemClock
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner

/**
 * Background re-lock of the wallet.
 *
 * It watches the whole app process (not single screens), so opening the SDK card capture screen or another screen of
 * the app does not count as the background. When the app comes back after [RELOCK_AFTER_MS] or more in the
 * background (for example with the screen off), [consumeRelockNeeded] returns true once.
 */
object WalletLock : DefaultLifecycleObserver {

    /** Time in the background after which the wallet is locked again. */
    const val RELOCK_AFTER_MS = 60_000L

    /** Source of the time, replaced in unit tests. Elapsed time since boot, which the user cannot change. */
    @Volatile
    internal var clock: () -> Long = { SystemClock.elapsedRealtime() }

    @Volatile
    private var backgroundSinceMs: Long? = null

    /** Starts watching the app process. Call once from the Application. */
    fun install() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
    }

    /** The whole app went to the background. */
    override fun onStop(owner: LifecycleOwner) {
        onAppBackground()
    }

    /** Records the moment the app went to the background. */
    internal fun onAppBackground() {
        backgroundSinceMs = clock()
    }

    /**
     * Tells whether the wallet has to be unlocked again, and forgets the background time so that it is answered once.
     *
     * @return True when the app was in the background for [RELOCK_AFTER_MS] or more since it was last checked.
     */
    @Synchronized
    fun consumeRelockNeeded(): Boolean {
        val since = backgroundSinceMs ?: return false
        backgroundSinceMs = null
        return clock() - since >= RELOCK_AFTER_MS
    }
}
