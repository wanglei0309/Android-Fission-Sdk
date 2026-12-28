// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: SetupPasscodeCardState.kt lists the looks of the setup passcode card on the wearable settings screen,
 * so the fragment applies one state instead of setting the icon, the text and the margin one by one.
 **/
package com.infineon.secora.wallet.ui.fragment

import androidx.annotation.DimenRes
import androidx.annotation.StringRes
import com.infineon.secora.wallet.R

/**
 * Look of the setup passcode card of the wearable settings screen.
 *
 * @property showIcon `true` when the arrow icon is shown.
 * @property textRes Text of the card.
 * @property marginStartRes Start margin of the text, which is smaller when the icon is hidden.
 */
enum class SetupPasscodeCardState(
    val showIcon: Boolean,
    @StringRes val textRes: Int,
    @DimenRes val marginStartRes: Int
) {
    /** No passcode is set up: the card invites the user to set one up. */
    SETUP(true, R.string.wearable_passcode_setup_cta, R.dimen.dp40),

    /** The wearable was just reset: the card only says that no passcode is set. */
    RESET_SUCCESS(false, R.string.wearable_no_passcode_set, R.dimen.dp20);

    companion object {
        /**
         * Picks the look of the card.
         *
         * @param isResetSuccessAlertShown `true` while the reset success alert is on screen.
         */
        fun of(isResetSuccessAlertShown: Boolean): SetupPasscodeCardState =
            if (isResetSuccessAlertShown) RESET_SUCCESS else SETUP
    }
}
