// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: CardRedigitizeHelper.kt provides a centralized helper to check whether a card needs redigitization.
 * The card status dot is colored by [CardStatusDotHelper].
 **/
package com.infineon.secora.wallet.utils.helper

import com.infineon.secora.wallet.client.data.models.card.common.CardDetails
import com.infineon.secora.wallet.client.data.models.common.CardList
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.domain.redigitize.RedigitizeManager
import com.infineon.secora.wallet.utils.constants.Constants

object CardRedigitizeHelper {

    /**
     * Determines whether a card requires redigitization.
     *
     * A card needs it while the redigitization flow holds a state for it (the push advised it, a step is running or
     * failed) or when the card list reports a redigitization status. A redigitization that was completed less than
     * [Constants.REDIGITIZE_COMPLETION_GRACE_MILLIS] ago wins over both, because the backend status may still be the
     * old one; after that the status counts again, so a card that needs redigitization a second time is shown again
     * even without a new advice.
     *
     * @param digitizationReferenceNumber Digitization reference number of the card.
     * @param redigitizationStatus The redigitization status string received from the backend.
     * @param nowMillis The current time; only changed by tests.
     * @return `true` if the card requires redigitization, `false` otherwise.
     */
    fun needsRedigitize(
        digitizationReferenceNumber: String?,
        redigitizationStatus: String?,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val completed = completionMark(digitizationReferenceNumber)
        val flowState = digitizationReferenceNumber
            ?.takeIf { it.isNotBlank() }
            ?.let { RedigitizeManager.store.status(it)?.value }
            .orEmpty()
        return decide(completed, flowState, redigitizationStatus, nowMillis)
    }

    /**
     * Returns the stored completion mark of a card.
     *
     * @param digitizationReferenceNumber Digitization reference number of the card.
     * @return The time (millis) the redigitization was completed, as text, or blank.
     */
    private fun completionMark(digitizationReferenceNumber: String?): String =
        StorageRepository.readString(Constants.PREF_REDIGITIZE_COMPLETED_PREFIX + digitizationReferenceNumber)

    /**
     * Whether the card was redigitized a moment ago, so a still old backend status must not show it as Redigitize again.
     *
     * @param digitizationReferenceNumber Digitization reference number of the card.
     * @param nowMillis The current time; only changed by tests.
     */
    fun completedRecently(digitizationReferenceNumber: String?, nowMillis: Long = System.currentTimeMillis()): Boolean =
        markIsRecent(completionMark(digitizationReferenceNumber), nowMillis)

    /**
     * The decision of [needsRedigitize] for already read values.
     *
     * @param completed Stored completion mark (time in millis), blank when none.
     * @param localMarker State the redigitization flow holds for the card (a status value), blank when none.
     * @param redigitizationStatus Status from the card list, or null.
     * @param nowMillis The current time.
     * @return `true` if the card requires redigitization.
     */
    internal fun decide(completed: String, localMarker: String, redigitizationStatus: String?, nowMillis: Long): Boolean {
        if (markIsRecent(completed, nowMillis)) return false
        return localMarker.isNotBlank() || isRedigitizeStatus(redigitizationStatus)
    }

    /**
     * Records that the redigitization of the cards is done and that they are no longer in a redigitization.
     *
     * @param digitizationReferenceNumbers Reference numbers of the card; blank and repeated values are ignored.
     */
    fun markCompleted(vararg digitizationReferenceNumbers: String?) {
        val completedAt = System.currentTimeMillis().toString()
        val store = RedigitizeManager.store
        for (ref in distinctRefs(digitizationReferenceNumbers)) {
            store.clearAll(ref)
            StorageRepository.saveString(Constants.PREF_REDIGITIZE_COMPLETED_PREFIX + ref, completedAt)
        }
    }

    /**
     * Forgets the completion mark of the cards, because a new redigitization was advised.
     *
     * @param digitizationReferenceNumbers Reference numbers of the card; blank and repeated values are ignored.
     */
    fun clearCompletion(vararg digitizationReferenceNumbers: String?) {
        for (ref in distinctRefs(digitizationReferenceNumbers)) {
            StorageRepository.clearString(Constants.PREF_REDIGITIZE_COMPLETED_PREFIX + ref)
        }
    }

    /**
     * Returns the non-blank, distinct reference numbers.
     *
     * @param refs Reference numbers, possibly null, blank or repeated.
     * @return The usable reference numbers.
     */
    private fun distinctRefs(refs: Array<out String?>): List<String> =
        refs.filterNotNull().filter { it.isNotBlank() }.distinct()

    /**
     * Whether a stored completion mark still counts.
     *
     * @param completed Stored completion mark (time in millis), blank when none.
     * @param nowMillis The current time.
     * @return `true` when the redigitization was completed less than the grace time ago, or the mark is not a time.
     */
    private fun markIsRecent(completed: String, nowMillis: Long): Boolean {
        if (completed.isBlank()) return false
        // A value that is not a time (an older marker) counts as completed, as before.
        val completedAt = completed.toLongOrNull() ?: return true
        return nowMillis - completedAt < Constants.REDIGITIZE_COMPLETION_GRACE_MILLIS
    }

    /**
     * Whether the card list status asks for redigitization.
     *
     * @param status Redigitization status of the card list, or null.
     * @return `true` for the advice-received, required and redigitize statuses.
     */
    private fun isRedigitizeStatus(status: String?): Boolean =
        status.equals(Constants.REDIGITIZE_STATUS_ADVICE_RECEIVED, ignoreCase = true) ||
            status.equals(Constants.REDIGITIZE_STATUS_REQUIRED, ignoreCase = true) ||
            status.equals(Constants.REDIGITIZE_STATUS_REDIGITIZE, ignoreCase = true)

    /**
     * Checks if a [CardList] item requires redigitization.
     *
     * @param card The [CardList] entry to check.
     * @return `true` if the card requires redigitization, `false` otherwise.
     */
    fun needsRedigitize(card: CardList): Boolean =
        needsRedigitize(card.digitizationReferenceNumber, card.redigitizationStatus)

    /**
     * Checks if a [CardDetails] object requires redigitization.
     *
     * @param card The [CardDetails] entry to check.
     * @return `true` if the card requires redigitization, `false` otherwise.
     */
    fun needsRedigitize(card: CardDetails): Boolean =
        needsRedigitize(card.digitizationReferenceNumber, card.redigitizationStatus)
}
