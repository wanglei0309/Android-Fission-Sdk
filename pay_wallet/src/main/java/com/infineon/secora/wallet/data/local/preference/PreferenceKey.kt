// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: PreferenceKey.kt is the key mapping used to store and fetch data in SharedPreference
 */
package com.infineon.secora.wallet.data.local.preference

import com.infineon.secora.wallet.utils.constants.Constants.DEFAULT_CARD_TOKEN_REF

object PreferenceKey {

    ////////////////////////// Static keys //////////////////////////
    const val JWT_TOKEN = "JWT_TOKEN"
    const val FCM_TOKEN = "FCM_TOKEN"
    const val IS_COGNITO_TOKEN_FETCHED = "IS_COGNITO_TOKEN_FETCHED"
    const val REFRESH_TOKEN = "REFRESH_TOKEN"
    const val EMAIL_ID = "EMAIL_ID"
    const val USER_ID = "USER_ID"
    const val WALLET_ID = "WALLET_ID"
    const val WALLET_PIN = "WALLET_PIN"
    const val WALLET_PIN_FAILED_ATTEMPTS = "WALLET_PIN_FAILED_ATTEMPTS"
    const val WALLET_PIN_LOCKED_UNTIL = "WALLET_PIN_LOCKED_UNTIL"
    const val PNO_TYPE = "PNO_TYPE"
    const val USER_NAME = "USER_NAME"
    const val PAN_UNIQUE_REFERENCE = "PAN_UNIQUE_REFERENCE"
    const val PROFILE_IMAGE = "PROFILE_IMAGE"
    const val IS_GOOGLE_LOG_IN = "IS_GOOGLE_LOG_IN"
    const val SPSD_APPLET_INSTANCE_AID = "SPSD_APPLET_INSTANCE_AID"
    const val CARD_AID = "CARD_AID"
    const val AID_CARD_TYPE = "AID_CARD_TYPE"
    const val TRANSACTION_NOTIFICATION_STATE = "TRANSACTION_NOTIFICATION_STATE"
    const val WEARABLE_MODEL_ID = "WEARABLE_MODEL_ID"
    const val CPLC_OEM_ID = "CPLC_OEM_ID"
    const val CPLC_LAST_FETCHED_OEM_ID = "CPLC_LAST_FETCHED_OEM_ID"
    const val CPLC_SE_TYPE_GROUP = "CPLC_SE_TYPE_GROUP"
    const val DIGI_REFERENCE_NUMBER_CANCEL = "DIGI_REFERENCE_NUMBER_CANCEL"
    const val CARD_DECISION = "CARD_DECISION"
    const val PAYMENT_APP_INSTANCE_ID = "PAYMENT_APP_INSTANCE_ID"
    const val DEVICE_SE_ID = "DEVICE_SE_ID"
    const val DEVICE_NAME = "DEVICE_NAME"
    const val DEVICE_IMAGE = "DEVICE_IMAGE"
    const val SELECTED_DEVICE_ADDRESS = "SELECTED_DEVICE_ADDRESS"
    const val INSTALL_SCRIPT = "INSTALL_SCRIPT"
    const val PAIRED_SE_IDS = "PAIRED_SE_IDS"
    const val DIGITIZATION_REFERENCE_NUMBER = "DIGITIZATION_REFERENCE_NUMBER"
    const val TERMS_DATA = "TERMS_DATA"
    const val DEFAULT_CARD_ID = "DEFAULT_CARD_ID"
    const val OTP_EXPIRE_TIME = "OTP_EXPIRE_TIME"
    const val LOGIN_DATE = "LOGIN_DATE"
    const val BACK_PRESSED_FLAG = "BACK_PRESSED_FLAG"
    const val HAS_REQUESTED_NEARBY_DEVICES_PERMISSION = "HAS_REQUESTED_NEARBY_DEVICES_PERMISSION"
    const val THREE_DES_AUTH_TIME = "THREE_DES_AUTH_TIME"

    ////////////////////////// Dynamic keys //////////////////////////

    /**
     * Builds the preference key that stores the BLE address of the wearable with the given SE ID.
     *
     * @param seId SE ID of the wearable.
     * @return The preference key.
     */
    fun bleAddressKey(seId: String) = "BLE_ADDRESS_$seId"

    /**
     * Sticky per-device flag: `true` once UC-01 Setup has succeeded for the wearable with this SE
     * ID. Used by [com.infineon.secora.wallet.cdcvm.WearableStatusMonitor] to short-circuit the
     * periodic GET CVM STATE — once the passcode is known-set, body / payment states come only
     * from the BLE body-status frame, and readCvmState is only re-issued if the flag is missing
     * (fresh install / after UC-09 Reset).
     */
    fun passcodeSetKey(seId: String) = "CDCVM_PASSCODE_SET_$seId"
    /**
     * Builds the preference key that stores the CDCVM locked flag of the wearable with the given SE ID.
     *
     * @param seId SE ID of the wearable.
     * @return The preference key.
     */
    fun deviceBlockedSetKey(seId: String) = "CDCVM_DEVICE_LOCKED_$seId"

    /**
     * Caches the backend `codeChallenge` from the device list GET response per SE ID, so
     * [com.infineon.secora.wallet.cdcvm.CdcvmApi] can pre-seed the local passcode challenge store
     * on a phone that never ran local UC-01 Setup for this device (companion PIN sync).
     */
    fun codeChallengeKey(seId: String) = "CDCVM_CODE_CHALLENGE_$seId"

    /**
     * Builds the preference key that stores the SE ID linked to a payment app instance.
     *
     * @param paymentAppInstanceId Payment app instance ID.
     * @return The preference key.
     */
    fun paymentAppSeIdKey(paymentAppInstanceId: String) = "SE_ID_FOR_PAYMENT_APP_$paymentAppInstanceId"

    /**
     * Builds the per-payment-app-instance preference key from the default card token reference prefix.
     *
     * @param paymentAppInstanceId Payment app instance ID.
     * @return The preference key.
     */
    fun deviceKey(paymentAppInstanceId: String) = "${DEFAULT_CARD_TOKEN_REF}_$paymentAppInstanceId"

    /**
     * Builds the preference key that stores the SPSD applet instance AID of a card.
     *
     * @param digitizationReferenceNumber Digitization reference number of the card.
     * @return The preference key.
     */
    fun spsdAppletInstanceAidKey(digitizationReferenceNumber: String) =
        "${digitizationReferenceNumber}_${SPSD_APPLET_INSTANCE_AID}"

    /**
     * Builds the preference key that stores the card AID of a card.
     *
     * @param digitizationReferenceNumber Digitization reference number of the card.
     * @return The preference key.
     */
    fun cardAidKey(digitizationReferenceNumber: String) =
        "${digitizationReferenceNumber}_$CARD_AID"

    /**
     * Builds the preference key that stores the AID card type of a card.
     *
     * @param digitizationReferenceNumber Digitization reference number of the card.
     * @return The preference key.
     */
    fun aidCardTypeKey(digitizationReferenceNumber: String) = "${digitizationReferenceNumber}_${AID_CARD_TYPE}"
    /**
     * Builds the preference key that stores the transaction notification state of a card.
     *
     * @param digitizationReferenceNumber Digitization reference number of the card.
     * @return The preference key.
     */
    fun enableTransactionNotificationKey(digitizationReferenceNumber: String) = "${digitizationReferenceNumber}_${TRANSACTION_NOTIFICATION_STATE}"

    /**
     * Builds the preference key that stores the redigitization state of a card.
     *
     * @param digitizationReferenceNumber Digitization reference number of the card.
     * @return The preference key.
     */
    fun redigitizeStatusKey(digitizationReferenceNumber: String) = "REDIGITIZE_STATUS_$digitizationReferenceNumber"

    /**
     * Builds the preference key that stores when a Redigitize call without a clear answer started.
     *
     * @param digitizationReferenceNumber Digitization reference number of the card.
     * @return The preference key.
     */
    fun redigitizeUnclearStartedAtKey(digitizationReferenceNumber: String) =
        "REDIGITIZE_UNCLEAR_STARTED_AT_$digitizationReferenceNumber"

    /**
     * Builds the preference key that stores what a repeated Redigitize call of a card needs.
     *
     * @param digitizationReferenceNumber Digitization reference number of the card.
     * @return The preference key.
     */
    fun redigitizeContextKey(digitizationReferenceNumber: String) = "REDIGITIZE_CONTEXT_$digitizationReferenceNumber"

    /**
     * Builds the preference key that marks a card for removal after a failed redigitization.
     *
     * @param digitizationReferenceNumber Digitization reference number of the card.
     * @return The preference key.
     */
    fun redigitizeRemovalKey(digitizationReferenceNumber: String) = "REDIGITIZE_REMOVE_$digitizationReferenceNumber"
    const val PENDING_PROVISION_ROLLBACK = "PENDING_PROVISION_ROLLBACK"
    const val HOST_LAUNCH_ACTIVE = "HOST_LAUNCH_ACTIVE"
    const val WATCH_CARD_DISPLAY_DIRTY = "WATCH_CARD_DISPLAY_DIRTY"
    const val WATCH_CARD_DISPLAY_ACK_FP = "WATCH_CARD_DISPLAY_ACK_FP"
}
