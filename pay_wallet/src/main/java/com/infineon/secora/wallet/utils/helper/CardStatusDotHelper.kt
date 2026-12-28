// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: CardStatusDotHelper.kt picks and applies the color of the card status dot shown next to the card
 * status in the card list: orange while the card waits for redigitization or is pending, red when it is suspended and
 * teal green when it is active or has any other status.
 **/
package com.infineon.secora.wallet.utils.helper

import android.content.res.ColorStateList
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.core.content.ContextCompat
import androidx.core.widget.TextViewCompat
import com.infineon.secora.wallet.R
import com.infineon.secora.wallet.utils.constants.Constants

object CardStatusDotHelper {

    /**
     * Whether [status] is the suspended card status ([Constants.SUSPEND_STATUS]), in any letter case.
     *
     * @param status The card status, or `null`.
     * @return `true` if the card is suspended.
     */
    fun isSuspendedStatus(status: String?): Boolean =
        status.equals(Constants.SUSPEND_STATUS, ignoreCase = true)

    /**
     * Whether [status] is the pending card status ([Constants.PENDING_STATUS]), in any letter case.
     *
     * @param status The card status, or `null`.
     * @return `true` if the card is pending.
     */
    fun isPendingStatus(status: String?): Boolean =
        status.equals(Constants.PENDING_STATUS, ignoreCase = true)

    /**
     * Returns the color of the card status dot. Waiting for redigitization wins over the card status.
     *
     * @param needsRedigitize Whether the card is waiting for redigitization.
     * @param status The card status (e.g. "ACTIVE", "PENDING", "SUSPENDED"), or `null` when it is not known.
     * @return Orange for a card waiting for redigitization or pending, red for a suspended card, teal green for an
     *     active card and any other status.
     */
    @ColorRes
    fun statusDotColorRes(needsRedigitize: Boolean, status: String?): Int =
        when {
            needsRedigitize || isPendingStatus(status) -> R.color.orange
            isSuspendedStatus(status) -> R.color.cardStatusSuspended
            else -> R.color.tealGreen
        }

    /**
     * Tints the status dot (the start compound drawable) of a card status view.
     *
     * @param statusView The card status text view.
     * @param needsRedigitize Whether the card is waiting for redigitization.
     * @param status The card status (e.g. "ACTIVE", "PENDING", "SUSPENDED"), or `null` when it is not known.
     */
    fun applyStatusDotColor(statusView: TextView, needsRedigitize: Boolean, status: String?) {
        val color = ContextCompat.getColor(statusView.context, statusDotColorRes(needsRedigitize, status))
        TextViewCompat.setCompoundDrawableTintList(statusView, ColorStateList.valueOf(color))
    }
}
