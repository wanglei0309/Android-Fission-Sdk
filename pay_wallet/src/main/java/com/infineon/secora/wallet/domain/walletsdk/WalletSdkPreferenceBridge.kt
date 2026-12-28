// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Syncs login-related values into the Wallet SDK's internal preference store.
 *
 * OkHttp in the SDK reads [KEY_JWT], [KEY_USER_ID], and [KEY_WALLET_ID] from
 * `SECORA_WALLET_SDK_ENCRYPTED_PREFS` (class `jt.ee`), not from the app module's
 * [com.infineon.secora.wallet.data.local.StorageRepository].
 */
package com.infineon.secora.wallet.domain.walletsdk

import android.content.Context
import com.infineon.secora.wallet.client.operations.common.logger.Logger

object WalletSdkPreferenceBridge {

    private val logger = Logger.getNewLogger(WalletSdkPreferenceBridge::class.java.name)

    const val KEY_JWT = "JWT_TOKEN"
    const val KEY_USER_ID = "USER_ID"
    const val KEY_WALLET_ID = "WALLET_ID"
    const val KEY_REFRESH = "REFRESH_TOKEN"

    /**
     * Clears stale wallet-backend session keys and stages the fresh OIDC ID token for
     * attested login (challenge + v3/user/login).
     */
    fun prepareForWalletLogin(context: Context, oidcIdToken: String) {
        runCatching {
            initSdkPreferences(context)
            setSdkPreference(KEY_USER_ID, "")
            setSdkPreference(KEY_WALLET_ID, "")
            setSdkPreference(KEY_REFRESH, "")
            setSdkPreference(KEY_JWT, oidcIdToken)
        }.onFailure { e ->
            logger.debug("prepareForWalletLogin failed: ${e.message}")
        }
    }

    /**
     * Clears stale wallet session headers before an unauthenticated attestation
     * challenge fetch (for example before Google sign-in).
     */
    fun clearStaleWalletSessionInSdk(context: Context) {
        runCatching {
            initSdkPreferences(context)
            setSdkPreference(KEY_USER_ID, "")
            setSdkPreference(KEY_WALLET_ID, "")
            setSdkPreference(KEY_REFRESH, "")
            setSdkPreference(KEY_JWT, "")
        }.onFailure { e ->
            logger.debug("clearStaleWalletSessionInSdk failed: ${e.message}")
        }
    }

    private fun initSdkPreferences(context: Context) {
        val initClass = Class.forName("jt.tfg")
        val initMethod = initClass.getDeclaredMethod("sdgasd", Context::class.java)
        initMethod.invoke(null, context.applicationContext)
    }

    private fun setSdkPreference(key: String, value: String) {
        val storageClass = Class.forName("jt.ee")
        val setMethod = storageClass.getDeclaredMethod(
            "sdgasd",
            String::class.java,
            String::class.java
        )
        setMethod.invoke(null, key, value)
    }
}