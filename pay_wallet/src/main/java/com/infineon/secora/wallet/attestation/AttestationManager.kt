// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: AttestationManager.kt checks that the OCE key provisioned by the v3 attested login is present on the
 * phone, in AndroidKeyStore or kept in software, before CDCVM operations that use the secure channel run.
 **/
package com.infineon.secora.wallet.attestation

import android.content.Context
import androidx.annotation.VisibleForTesting
import java.security.KeyStore

/**
 * Guards CDCVM operations that require the OCE key to have been provisioned by the v3 attested
 * login flow. Call [ensureAttested] before a command that opens the SCP11a secure channel (today
 * passcode setup); it throws if the OCE key is absent so the caller can surface a meaningful
 * error rather than failing deep in the secure-channel setup.
 *
 * This is a presence check only: it does not open the key or match it to the login certificate.
 * The wearable SDK does that when it builds the secure channel (`OceKeyManager`), and fails the
 * operation if no key matches.
 *
 * The login keeps the OCE key in one of two places, and both count:
 * - AndroidKeyStore under [OCE_KEY_ALIAS], when the hardware can import the key wrapper;
 * - sealed in the private preferences [SOFTWARE_KEY_PREFS] / [SOFTWARE_KEY_PREF], when it cannot
 *   (Keymaster hardware, and KeyMint hardware that rejects the wrapper, for example some MediaTek phones).
 *   The wearable SDK reads the key from there for the secure channel.
 */
internal object AttestationManager {

    private const val OCE_KEY_ALIAS = "secora_oce_ecka"

    /**
     * Preferences file of the OCE key kept in software; shared contract of the wallet and wearable SDKs.
     * Keep it equal to `SoftwareOceKey.PREFS_NAME` (Wallet SDK) and `SoftwareOceKeyStore.PREFS_NAME` (Wearable SDK).
     */
    private const val SOFTWARE_KEY_PREFS = "secora_oce_software_key"

    /**
     * Preference holding the sealed software OCE key. Keep it equal to `SoftwareOceKey.PREF_SEALED_KEY` (Wallet SDK)
     * and `SoftwareOceKeyStore.PREF_SEALED_KEY` (Wearable SDK).
     */
    private const val SOFTWARE_KEY_PREF = "sealed_pkcs8"

    /**
     * Checks that the device has completed the v3 attested login and that its OCE key is on the
     * phone, either in AndroidKeyStore or kept in software.
     *
     * @throws IllegalStateException if neither copy of the OCE key is present.
     */
    suspend fun ensureAttested(context: Context) {
        val ks = KeyStore.getInstance("AndroidKeyStore").also { it.load(null) }
        val softwareKey = context.getSharedPreferences(SOFTWARE_KEY_PREFS, Context.MODE_PRIVATE)
            .getString(SOFTWARE_KEY_PREF, null)
        check(isOceKeyProvisioned(ks.containsAlias(OCE_KEY_ALIAS), softwareKey)) {
            "OCE key not provisioned — complete v3 attested login before setting up CDCVM passcode"
        }
    }

    /**
     * `true` when the OCE key is in AndroidKeyStore or a sealed software copy is stored.
     *
     * @param inKeystore Whether AndroidKeyStore holds [OCE_KEY_ALIAS].
     * @param sealedSoftwareKey The stored sealed software key, or `null` when there is none.
     */
    @VisibleForTesting
    internal fun isOceKeyProvisioned(inKeystore: Boolean, sealedSoftwareKey: String?): Boolean =
        inKeystore || !sealedSoftwareKey.isNullOrBlank()
}
