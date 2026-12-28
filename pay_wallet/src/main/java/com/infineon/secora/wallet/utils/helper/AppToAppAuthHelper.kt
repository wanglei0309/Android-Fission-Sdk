// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: AppToAppAuthHelper.kt resolves the App-to-App (A2A) authentication method
 * configuration, builds the intent that launches the issuer application and validates
 * the authentication code it returns.
 **/
package com.infineon.secora.wallet.utils.helper

import android.content.Intent
import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.infineon.secora.wallet.models.AuthenticationValue
import com.infineon.secora.wallet.utils.constants.Constants

object AppToAppAuthHelper {

    private val PACKAGE_NAME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

    /**
     * What the wallet does for an A2A authentication method.
     */
    sealed class LaunchTarget {

        /** Launch the issuer application with the given request payload. */
        data class IssuerApp(val packageName: String, val requestPayload: String) : LaunchTarget()

        /** The method value is only a package name: open its Play Store page. */
        data class PlayStore(val packageName: String) : LaunchTarget()

        /** The method value cannot be used for A2A authentication. */
        data object Invalid : LaunchTarget()
    }

    /**
     * Resolves the authentication method value into an app-to-app launch target.
     *
     * Validates the Android platform, issuer package name, and request payload
     * before returning an issuer app launch target.
     *
     * @param value Value of the authentication method containing the issuer
     *              configuration as a JSON string.
     * @return The resolved issuer app launch target, or Invalid if the
     *         configuration is missing or invalid.
     */
    fun resolveLaunchTarget(value: String?): LaunchTarget {
        val config = getConfig(value) ?: return LaunchTarget.Invalid
        val packageName = config.source?.trim()
        val requestPayload = config.requestPayload?.trim()
        return if (
            config.platformType.equals(Constants.A2A_PLATFORM_TYPE_ANDROID, ignoreCase = true) &&
            !packageName.isNullOrEmpty() &&
            !requestPayload.isNullOrEmpty()
        ) {
            LaunchTarget.IssuerApp(packageName, requestPayload)
        } else {
            LaunchTarget.Invalid
        }
    }

    /**
     * Parses the authentication method value into an app-to-app configuration.
     *
     * Rejects null, empty, or blank values and plain package names before
     * attempting to parse the JSON configuration.
     *
     * @param value Value of the authentication method.
     * @return Parsed authentication configuration, or null if the value
     *         is invalid or cannot be parsed.
     */
    fun getConfig(value: String?): AuthenticationValue? {
        val trimmed = value?.trim()
        if (trimmed.isNullOrEmpty()) return null
        if (PACKAGE_NAME_REGEX.matches(trimmed)) return null

        return parseConfig(trimmed)
    }

    /**
     * Parses the A2A configuration JSON.
     *
     * @param value JSON configuration.
     * @return The configuration, or null when the value is not a JSON object.
     */
    fun parseConfig(value: String?): AuthenticationValue? {
        if (value.isNullOrBlank()) return null
        return try {
            Gson().fromJson(value, AuthenticationValue::class.java)
        } catch (_: JsonParseException) {
            null
        }
    }

    /**
     * Builds the intent that launches the issuer application for A2A authentication.
     *
     * @param packageName Package name of the issuer application.
     * @param requestPayload Base64-encoded authentication request payload.
     * @return Intent restricted to the issuer application package.
     */
    fun buildIssuerAppIntent(packageName: String, requestPayload: String): Intent =
        Intent(Constants.A2A_ACTION_AUTHENTICATE).apply {
            setPackage(packageName)
            putExtra(Constants.A2A_EXTRA_REQUEST_PAYLOAD, requestPayload)
            putExtra(Constants.A2A_EXTRA_ISSUER_SCHEME, packageName)
            putExtra(Constants.A2A_EXTRA_WALLET_CALLBACK, Constants.A2A_WALLET_CALLBACK_URI)
        }

    /**
     * Returns the Play Store URI of an application.
     *
     * @param packageName Package name of the application.
     */
    fun playStoreUri(packageName: String): String = "market://details?id=$packageName"

    /**
     * Checks that the issuer application returned a six-digit authentication code.
     *
     * @param code Authentication code returned by the issuer application.
     */
    fun isValidAuthenticationCode(code: String?): Boolean =
        code != null &&
            code.length == Constants.A2A_AUTHENTICATION_CODE_LENGTH &&
            code.all { it in '0'..'9' }
}
