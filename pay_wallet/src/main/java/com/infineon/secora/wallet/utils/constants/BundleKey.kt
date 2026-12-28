// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: BundleKey.kt is the mapped key constants used to pass or communicate between app components
 */
package com.infineon.secora.wallet.utils.constants

object BundleKey {
    const val OLD_PIN: String = "OLD_PIN"
    const val PIN_VALUE: String = "pinValue"
    const val TOKEN_REFERENCE_NUMBER = "TOKEN_REFERENCE_NUMBER"
    const val CREATE_OTP: String = "createOtp"
    const val DEVICE_NAME = "deviceName"
    const val PNO_TYPE = "PNO_TYPE"
    const val CARD_STATUS = "CARD_STATUS"
    const val PAN_SUFFIX = "PAN_SUFFIX"
    const val CARD_NICK_NAME = "CARD_NICK_NAME"
    const val CUSTOM_URL = "CUSTOM_URL"
    const val BANK_NAME = "BANK_NAME"
    const val CONTACT_NUMBER = "CONTACT_NUMBER"
    const val PRIVACY_POLICY_URL = "PRIVACY_POLICY_URL"
    const val CONTACT_WEBSITE = "CONTACT_WEBSITE"
    const val TERMS_AND_CONDITIONS_URL = "TERMS_AND_CONDITIONS_URL"
    const val CONTACT_EMAIL = "CONTACT_EMAIL"
    const val ASSET_ID = "ASSET_ID"
    const val EXP_DATE_PRINTED_IND = "EXP_DATE_PRINTED_IND"
    const val CARD_EXP_DATE = "CARD_EXP_DATE"
    const val DEFAULT_TAB_INDEX = "defaultTabIndex"
    const val PAYMENT_APP_INSTANCE_ID: String = "paymentAppInstanceId"
    const val DIGITIZATION_REFERENCE_NUMBER: String = "digitizationReferenceNumber"
    const val D_PAN_SUFFIX = "D_PAN_SUFFIX"
    const val PENDING_STATUS = "PENDING"
    const val CAPTURED_CARD_DETAIL = "capturedCardDetail"
    const val WEARABLE_MODEL_ID = "WEARABLE_MODEL_ID"
    const val NAVIGATION_FROM_NOTIFICATION = "navigationFromNotification"
    const val NICK_NAME = "NICK_NAME"
    const val ENTITY_ID = "entityId"
    const val NAVIGATED_AFTER_ADDCARD_FLOW = "navigated_after_addcard_flow"
    const val MSG_TYPE = "msgType"
    const val DEVICE_SE_ID = "seId"
    const val DEVICE_BLE_ADDRESS = "deviceBleAddress"
    const val USERNAME = "userName"
    const val NAVIGATE_TO_WEARABLE_SETTINGS = "navigateToWearableSettings"
    const val VERIFICATION_CODE = "verificationCode"
    const val SD_SCRIPT = "SD_SCRIPT"
    const val OPERATION_TYPE = "operationType"
    const val SELECTED_TAB = "SELECTED_TAB"
    const val NAVIGATED_FROM_AVAILABLE_DEVICE = "navigatedFromAvailableDevice"

    /** Set on the wallet PIN screen when it locks the wallet again after the app was in the background. */
    const val WALLET_RELOCK = "walletRelock"
}