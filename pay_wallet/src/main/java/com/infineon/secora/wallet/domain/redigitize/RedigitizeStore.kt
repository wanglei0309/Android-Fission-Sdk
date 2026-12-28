// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: RedigitizeStore.kt keeps, per card, the redigitization state, the start time of a Redigitize call that
 * got no clear answer, and what a repeated Redigitize call needs (the initiate response and the results of the
 * INSTALL script), so a tap after an interruption continues without new scripts.
 **/
package com.infineon.secora.wallet.domain.redigitize

import com.google.gson.Gson
import com.infineon.secora.wallet.data.local.preference.PreferenceKey

/**
 * Per-card redigitization state.
 *
 * @param storage The key-value storage.
 */
class RedigitizeStore(private val storage: RedigitizeStorage = PreferenceRedigitizeStorage) {

    private val gson = Gson()

    /**
     * Returns the redigitization state of a card.
     *
     * @param ref Digitization reference number.
     * @return The state, or null when the card is not in a redigitization.
     */
    fun status(ref: String): RedigitizeStatus? = RedigitizeStatus.from(storage.read(PreferenceKey.redigitizeStatusKey(ref)))

    /**
     * Sets or (with null) clears the redigitization state of a card.
     *
     * @param ref Digitization reference number.
     * @param status The new state, or null.
     */
    fun setStatus(ref: String, status: RedigitizeStatus?) {
        if (status == null) storage.clear(PreferenceKey.redigitizeStatusKey(ref)) else storage.save(PreferenceKey.redigitizeStatusKey(ref), status.value)
    }

    /**
     * Returns when a Redigitize call without a clear answer started.
     *
     * @param ref Digitization reference number.
     * @return Start time in milliseconds, or null.
     */
    fun unclearStartedAt(ref: String): Long? = storage.read(PreferenceKey.redigitizeUnclearStartedAtKey(ref)).toLongOrNull()

    /**
     * Sets or (with null) clears the start time of a Redigitize call without a clear answer.
     *
     * @param ref Digitization reference number.
     * @param millis Start time in milliseconds, or null.
     */
    fun setUnclearStartedAt(ref: String, millis: Long?) {
        if (millis == null) storage.clear(PreferenceKey.redigitizeUnclearStartedAtKey(ref)) else storage.save(PreferenceKey.redigitizeUnclearStartedAtKey(ref), millis.toString())
    }

    /**
     * Returns what a Redigitize call needs for the card.
     *
     * @param ref Digitization reference number.
     * @return The stored context, or null when Initiate Redigitize has not run for the card (or it is done).
     */
    fun context(ref: String): RedigitizeContext? {
        val json = storage.read(PreferenceKey.redigitizeContextKey(ref)).takeIf { it.isNotBlank() } ?: return null
        return runCatching { gson.fromJson(json, RedigitizeContext::class.java) }.getOrNull()
    }

    /**
     * Stores what a Redigitize call needs for the card.
     *
     * @param ref Digitization reference number.
     * @param redigitizeContext The context to keep.
     */
    fun saveContext(ref: String, redigitizeContext: RedigitizeContext) {
        storage.save(PreferenceKey.redigitizeContextKey(ref), gson.toJson(redigitizeContext))
    }

    /**
     * Removes the stored context of the card.
     *
     * @param ref Digitization reference number.
     */
    fun clearContext(ref: String) = storage.clear(PreferenceKey.redigitizeContextKey(ref))

    /**
     * Marks a card for removal after a failed redigitization. The mark stays on the phone, so a removal that could not
     * be finished now (no network, app closed) is finished on a later card list load.
     *
     * @param ref Digitization reference number.
     */
    fun markRemoval(ref: String) {
        if (ref.isNotBlank()) storage.save(PreferenceKey.redigitizeRemovalKey(ref), REMOVAL_MARK)
    }

    /**
     * Whether the card is marked for removal.
     *
     * @param ref Digitization reference number.
     */
    fun isRemovalPending(ref: String): Boolean = ref.isNotBlank() && storage.read(PreferenceKey.redigitizeRemovalKey(ref)) == REMOVAL_MARK

    /**
     * Removes the removal mark of a card.
     *
     * @param ref Digitization reference number.
     */
    fun clearRemoval(ref: String) {
        if (ref.isNotBlank()) storage.clear(PreferenceKey.redigitizeRemovalKey(ref))
    }

    /**
     * Removes everything stored for a finished redigitization (or a card that was removed).
     *
     * @param ref Digitization reference number.
     */
    fun clearAll(ref: String) {
        setStatus(ref, null)
        setUnclearStartedAt(ref, null)
        clearContext(ref)
        clearRemoval(ref)
    }

    private companion object {
        const val REMOVAL_MARK = "1"
    }
}
