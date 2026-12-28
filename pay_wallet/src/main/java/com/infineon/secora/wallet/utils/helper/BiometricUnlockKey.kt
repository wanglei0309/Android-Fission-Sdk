// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: BiometricUnlockKey.kt holds the Keystore key that the biometric wallet unlock is bound to: the key can
 * only be used right after a strong biometric or the device credential, so the unlock depends on the Keystore and not
 * only on the prompt callback.
 **/
package com.infineon.secora.wallet.utils.helper

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Keystore key behind the biometric wallet unlock (`BiometricPrompt.CryptoObject`).
 *
 * The AES key needs user authentication for every use (strong biometric or device credential) and is invalidated when
 * a new biometric is enrolled; then [createCipher] removes it and returns null, and the user unlocks with the wallet
 * PIN. After the prompt, [isUnlocked] uses the cipher: that only works when the Keystore saw the authentication.
 */
object BiometricUnlockKey {

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "secora_wallet_biometric_unlock"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private val PROBE = "wallet-unlock".toByteArray()

    /**
     * Returns a cipher ready for the biometric prompt, creating the key when there is none.
     *
     * @return The cipher, or null when the key was invalidated (new biometric enrolled) or the Keystore failed; the
     *   caller then unlocks with the wallet PIN.
     */
    fun createCipher(): Cipher? {
        return try {
            Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, getOrCreateKey()) }
        } catch (_: KeyPermanentlyInvalidatedException) {
            delete()
            null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Tells whether the authenticated cipher works, which proves that the Keystore saw a strong biometric or the
     * device credential.
     *
     * @param cipher The cipher returned in the authentication result, or null.
     * @return True when the cipher encrypts.
     */
    fun isUnlocked(cipher: Cipher?): Boolean {
        if (cipher == null) return false
        return try {
            cipher.doFinal(PROBE).isNotEmpty()
        } catch (_: Exception) {
            false
        }
    }

    /** Removes the key, for example after it was invalidated. It is created again on the next unlock. */
    fun delete() {
        try {
            KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }.deleteEntry(KEY_ALIAS)
        } catch (_: Exception) {
            // Nothing to remove.
        }
    }

    /**
     * Returns the AES-GCM unlock key from the Android Keystore, creating it when missing. The key requires strong
     * biometric or device-credential authentication for each use and is invalidated when a new biometric is enrolled.
     *
     * @return The Keystore secret key.
     */
    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
            .setInvalidatedByBiometricEnrollment(true)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            .apply { init(spec) }
            .generateKey()
    }
}
