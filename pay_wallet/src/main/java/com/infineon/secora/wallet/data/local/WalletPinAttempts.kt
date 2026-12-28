// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: WalletPinAttempts.kt checks an entered wallet PIN and limits wrong attempts: after a few wrong PINs
 * the PIN screen is locked for a growing time, and too many wrong PINs end the session.
 **/
package com.infineon.secora.wallet.data.local

import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import kotlin.math.max
import kotlin.math.min

/**
 * Wallet PIN check with an attempt limit.
 *
 * - The first [FREE_ATTEMPTS] - 1 wrong PINs only show how many attempts are left.
 * - From the [FREE_ATTEMPTS]th wrong PIN on, the PIN screen is locked for [FIRST_LOCK_MS], doubled for every further
 *   wrong PIN up to [MAX_LOCK_MS]. A PIN entered while locked is not checked.
 * - The [MAX_ATTEMPTS]th wrong PIN ends the session: the caller logs the user out.
 *
 * The counters are kept in the encrypted app preferences, so an app restart does not reset them, and a correct PIN
 * or a logout does. The PIN is compared through [WalletPinHash].
 */
object WalletPinAttempts {

    /** Wrong PINs before the first lock. */
    const val FREE_ATTEMPTS = 3

    /** Wrong PINs that end the session. */
    const val MAX_ATTEMPTS = 10

    /** Length of the first lock. */
    const val FIRST_LOCK_MS = 30_000L

    /** Longest lock. */
    const val MAX_LOCK_MS = 15 * 60_000L

    /** Result of [check]. */
    sealed interface Result {
        /** The PIN is correct; the counters are reset. */
        data object Correct : Result

        /** The PIN is wrong; [attemptsLeft] more wrong PINs end the session. */
        data class Wrong(val attemptsLeft: Int) : Result

        /** The PIN screen is locked for [waitMs] more milliseconds; [attemptsLeft] more wrong PINs end the session. */
        data class Locked(val waitMs: Long, val attemptsLeft: Int) : Result

        /** Too many wrong PINs: the session must end. The counters are reset. */
        data object Exceeded : Result
    }

    /** Storage of the counters; the app preferences, replaced in unit tests. */
    interface Store {
        /** Reads a value, or an empty string when there is none. */
        fun read(key: String): String

        /** Saves a value. */
        fun save(key: String, value: String)

        /** Removes a value. */
        fun clear(key: String)
    }

    private object PreferenceStore : Store {
        /** Reads the value for [key] from the app preferences, or an empty string when none is stored. */
        override fun read(key: String): String = StorageRepository.readString(key)

        /** Writes [value] for [key] to the app preferences. */
        override fun save(key: String, value: String) = StorageRepository.saveString(key, value)

        /** Clears the value for [key] by storing an empty string in the app preferences. */
        override fun clear(key: String) = StorageRepository.clearString(key)
    }

    /** Where the counters are kept. */
    @Volatile
    internal var store: Store = PreferenceStore

    /** Source of the current time, replaced in unit tests. */
    @Volatile
    internal var clock: () -> Long = { System.currentTimeMillis() }

    private val failedAttempts: Int
        get() = store.read(PreferenceKey.WALLET_PIN_FAILED_ATTEMPTS).toIntOrNull() ?: 0

    private val lockedUntilMs: Long
        get() = store.read(PreferenceKey.WALLET_PIN_LOCKED_UNTIL).toLongOrNull() ?: 0L

    /**
     * Time left of the current lock.
     *
     * @return Milliseconds until a PIN may be entered again, or 0 when the PIN screen is not locked.
     */
    @Synchronized
    fun lockRemainingMs(): Long = max(0L, lockedUntilMs - clock())

    /**
     * Checks an entered PIN against the wallet PIN and counts a wrong one.
     *
     * @param entered The PIN the user entered.
     * @param walletPin The stored wallet PIN ([WalletPinHash]); an empty one never matches.
     * @return The result; while the PIN screen is locked the PIN is not checked and [Result.Locked] is returned.
     *   [Result.Exceeded] also when the Keystore key of the stored PIN is gone, because no PIN can match any more.
     */
    @Synchronized
    fun check(entered: String, walletPin: String): Result {
        if (WalletPinHash.isKeyLost(walletPin)) {
            reset()
            return Result.Exceeded
        }
        val remainingLock = lockRemainingMs()
        if (remainingLock > 0) return Result.Locked(remainingLock, MAX_ATTEMPTS - failedAttempts)

        if (WalletPinHash.matches(entered, walletPin)) {
            reset()
            if (!WalletPinHash.isHashed(walletPin)) WalletPinHash.migrate(store)
            return Result.Correct
        }

        val attempts = failedAttempts + 1
        if (attempts >= MAX_ATTEMPTS) {
            reset()
            return Result.Exceeded
        }
        store.save(PreferenceKey.WALLET_PIN_FAILED_ATTEMPTS, attempts.toString())
        if (attempts < FREE_ATTEMPTS) return Result.Wrong(MAX_ATTEMPTS - attempts)

        val lockMs = min(FIRST_LOCK_MS shl min(attempts - FREE_ATTEMPTS, 20), MAX_LOCK_MS)
        store.save(PreferenceKey.WALLET_PIN_LOCKED_UNTIL, (clock() + lockMs).toString())
        return Result.Locked(lockMs, MAX_ATTEMPTS - attempts)
    }

    /** Clears the counters. */
    @Synchronized
    fun reset() {
        store.clear(PreferenceKey.WALLET_PIN_FAILED_ATTEMPTS)
        store.clear(PreferenceKey.WALLET_PIN_LOCKED_UNTIL)
    }
}
