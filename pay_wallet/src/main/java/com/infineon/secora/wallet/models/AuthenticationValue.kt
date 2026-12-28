// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: AuthenticationValue.kt is a data model class used to represent
 * authentication value configuration received from the authentication method API.
 **/
package com.infineon.secora.wallet.models

import com.google.gson.annotations.SerializedName

/**
 * Represents the authentication value configuration received
 * from the authentication method API response.
 *
 * @property source Package name of the issuer application.
 * @property requestPayload Base64-encoded authentication request payload.
 * @property platformType Platform supported by the authentication method.
 */
data class AuthenticationValue(
    @SerializedName("source")
    val source: String? = null,

    @SerializedName("requestPayload")
    val requestPayload: String? = null,

    @SerializedName("platformType")
    val platformType: String? = null
)
