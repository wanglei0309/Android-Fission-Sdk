// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: ValidationExtensions.kt contains extension functions that check whether wallet SDK response bodies
 * are invalid or successful.
 **/
package com.infineon.secora.wallet.domain.walletsdk

import com.infineon.secora.wallet.client.data.models.FetchPendingTasksResponse
import com.infineon.secora.wallet.client.data.models.common.FetchAssetResponse
import com.infineon.secora.wallet.client.data.models.common.FetchPaymentDevicesResponse
import com.infineon.secora.wallet.client.data.models.common.FetchProvisionedCardsResponse
import com.infineon.secora.wallet.client.data.models.common.EnableTransactionNotificationResponse
import com.infineon.secora.wallet.client.data.models.common.FetchTransactionHistoryResponse
import com.infineon.secora.wallet.client.data.models.devices.FetchSetupScriptsResponse
import com.infineon.secora.wallet.client.data.models.devices.FetchWearableModelsResponse
import com.infineon.secora.wallet.client.data.models.devices.PerformFactoryResetCleanupResponse
import com.infineon.secora.wallet.utils.CommonResponse
import com.infineon.secora.wallet.utils.constants.Constants.SUCCESS_VALUE

/**
 * Validates the payment device response structure to ensure required fields are not empty.
 *
 * @return True if the response is invalid; false otherwise.
 */
fun FetchPaymentDevicesResponse.isInvalid(): Boolean {
    return statusMessage.isNullOrEmpty() || (paymentDeviceLists.isNotEmpty() && paymentDeviceLists.any {
        it.seId.isNullOrEmpty() || it.deviceModel.isNullOrEmpty() || it.wearableAppInstanceId.isNullOrEmpty() || it.deviceName.isNullOrEmpty()
    })
}

/**
 * Checks if the response from fetchAsset is invalid or incomplete.
 *
 * @return True if the response is invalid, false otherwise.
 */
fun FetchAssetResponse.isInvalid(): Boolean {
    return statusMessage.isNullOrEmpty() || mediaContents.isEmpty() || mediaContents.firstOrNull()?.data.isNullOrEmpty()
}

/**
 * Checks whether the response is invalid based on status message or delete script list.
 *
 * A response is considered invalid if the [statusMessage] is null or empty,
 * or if the [deleteScriptList] is empty.
 *
 * @return `true` if the status message is null/empty or delete script list is empty,
 *         otherwise `false`.
 */
fun FetchPendingTasksResponse.isInvalidStatusMessageOrEmptyScript(): Boolean {
    return statusMessage.isNullOrEmpty() || deleteScriptList.isEmpty()
}

/**
 * Validates whether the SDK response is non-null and successful.
 *
 * @param response The SDK transaction history response.
 * @return True if valid; False otherwise.
 */
fun FetchTransactionHistoryResponse.isValidResponse(): Boolean {
    return !statusMessage.isNullOrEmpty() && statusMessage == CommonResponse.SUCCESS.response
}
/**
 * Validates whether the SDK response is non-null and successful.
 *
 * @return True if valid; False otherwise.
 */
fun EnableTransactionNotificationResponse.isValidResponse(): Boolean {
    return !statusMessage.isNullOrEmpty() && statusMessage == CommonResponse.SUCCESS.response
}

/**
 * Validates whether the SDK setup scripts response is successful. An empty script list is valid.
 *
 * @return True if valid; False otherwise.
 */
fun FetchSetupScriptsResponse.isValidResponse(): Boolean {
    return !statusMessage.isNullOrEmpty() && statusMessage == CommonResponse.SUCCESS.response
}

/**
 * Validates whether the SDK wearable models response is non-null and successful.
 *
 * @return True if valid; False otherwise.
 */
fun FetchWearableModelsResponse.isValidResponse(): Boolean {
    return !statusMessage.isNullOrEmpty() && statusMessage == CommonResponse.SUCCESS.response
}

/**
 * Validates whether the SDK response is non-null and successful.
 *
 * @return True if valid; False otherwise.
 */
fun PerformFactoryResetCleanupResponse.isValidResponse(): Boolean {
    return statusCode == SUCCESS_VALUE
}

/**
 * Tells whether a provisioned cards response comes from a successful call, so that its card list reflects the cards
 * on the server. A timeout, a network or a backend error comes back with an empty card list and must not replace the
 * local cards.
 *
 * @return True when the status message is `SUCCESS` (any case) or the status code is `0`.
 */
fun FetchProvisionedCardsResponse.isSuccessfulSync(): Boolean {
    return statusMessage.equals(CommonResponse.SUCCESS.response, ignoreCase = true) ||
        statusCode?.trim() == SUCCESS_VALUE
}
