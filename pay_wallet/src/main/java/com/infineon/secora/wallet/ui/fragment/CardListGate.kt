// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: CardListGate.kt lists the states that hide the card list and the add-card control of the card list
 * screen, and decides which one applies. It keeps the decision out of CardListFragment so every place that shows or
 * hides the card list uses the same rule.
 **/
package com.infineon.secora.wallet.ui.fragment

import androidx.annotation.StringRes
import com.infineon.secora.wallet.R

/**
 * Why the card list screen hides the card list, the empty state and the add-card control.
 *
 * The states are listed in priority order: when more than one applies, the first one wins.
 *
 * @property messageRes Message shown in the setup message view, or `null` when that view stays hidden.
 */
enum class CardListGate(@StringRes val messageRes: Int?) {
    /** The wearable is not connected over Bluetooth. */
    BLE_DISCONNECTED(R.string.card_list_ble_disconnected_message),

    /** No wearable passcode is set up yet. */
    PASSCODE_SETUP(R.string.card_list_setup_passcode_message),

    /** The wearable is locked. It shows its own message view. */
    DEVICE_LOCKED(null),

    /** Nothing hides the card list. */
    NONE(null);

    /** `true` when the card list has to stay hidden. */
    val isGated: Boolean
        get() = this != NONE

    companion object {
        /**
         * Picks the state that applies.
         *
         * @param bleDisconnected `true` when the wearable is not connected over Bluetooth. Always `false` over NFC.
         * @param passcodeSetupRequired `true` while no wearable passcode is set up.
         * @param deviceLocked `true` while the wearable is locked.
         * @return The first state in priority order that applies, or [NONE].
         */
        fun resolve(bleDisconnected: Boolean, passcodeSetupRequired: Boolean, deviceLocked: Boolean): CardListGate =
            when {
                bleDisconnected -> BLE_DISCONNECTED
                passcodeSetupRequired -> PASSCODE_SETUP
                deviceLocked -> DEVICE_LOCKED
                else -> NONE
            }

        /**
         * Tells whether the cards themselves have to stay hidden. A missing Bluetooth connection does not hide
         * them: the cards are stored on the phone, so they stay visible without a connection and only the add-card
         * control and the connect message depend on it.
         *
         * @param passcodeSetupRequired `true` while no wearable passcode is set up.
         * @param deviceLocked `true` while the wearable is locked.
         */
        fun hidesCards(passcodeSetupRequired: Boolean, deviceLocked: Boolean): Boolean =
            passcodeSetupRequired || deviceLocked

        /**
         * Tells whether the passcode button has to stay hidden: a wearable that is off the wrist and has no cards
         * has nothing to unlock.
         *
         * @param isCardListEmpty `true` when there are no cards, neither fetched nor stored locally.
         * @param isOffBody `true` when the wearable reports that it is off the wrist.
         */
        fun hidesPasscodeCta(isCardListEmpty: Boolean, isOffBody: Boolean): Boolean = isCardListEmpty && isOffBody
    }
}
