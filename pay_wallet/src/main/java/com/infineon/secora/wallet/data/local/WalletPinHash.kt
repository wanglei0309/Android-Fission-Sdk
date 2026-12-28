// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: WalletPinHash.kt keeps the wallet PIN as an HMAC made with an Android Keystore key instead of the PIN
 * itself, and converts a PIN stored by an earlier release.
 **/
package com.infineon.secora.wallet.data.local

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

/**
 * Wallet PIN stored as `HMAC-SHA256(Keystore key, PIN)`.
 *
 * - The HMAC key stays in the Android Keystore and needs no user authentication, so enrolling a biometric does not
 *   invalidate it. Without that key the stored value says nothing about the PIN, also not by trying all PINs.
 * - Earlier releases stored the PIN itself. [migrate] replaces such a value with its HMAC at app start, and a correct
 *   PIN does the same, so users keep their PIN and notice nothing.
 * - Stored values carry [HASH_PREFIX], which tells them apart from an earlier plain PIN.
 * - If the Keystore cannot make the HMAC when a PIN is saved, the PIN is saved as before (the preferences are
 *   encrypted) and converted on a later start.
 */
object WalletPinHash {

    /** Marks a stored value as an HMAC. */
    internal const val HASH_PREFIX = "hmac1:"

    /** HMAC over the PIN; the Keystore, replaced in unit tests. */
    interface PinMac {
        /** Tells whether the HMAC key exists. */
        fun hasKey(): Boolean

        /** Returns the HMAC of [data], creating the key when there is none. */
        fun sign(data: ByteArray): ByteArray
    }

    private object KeystorePinMac : PinMac {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "secora_wallet_pin_hmac"
        private const val ALGORITHM = "HmacSHA256"

        /** Checks whether the HMAC key alias exists in the Android Keystore. */
        override fun hasKey(): Boolean = keyStore().containsAlias(KEY_ALIAS)

        /** Computes the HMAC-SHA256 of [data] with the Keystore key, creating the key when there is none. */
        override fun sign(data: ByteArray): ByteArray =
            Mac.getInstance(ALGORITHM).apply { init(getOrCreateKey()) }.doFinal(data)

        /**
         * @return The loaded Android Keystore.
         */
        private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

        /**
         * Returns the HMAC-SHA256 signing key from the Android Keystore, generating it (without user authentication)
         * when it does not exist yet.
         *
         * @return The Keystore secret key.
         */
        private fun getOrCreateKey(): SecretKey {
            (keyStore().getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
            val spec = KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN).build()
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, ANDROID_KEYSTORE)
                .apply { init(spec) }
                .generateKey()
        }
    }

    /** Makes the HMAC. */
    @Volatile
    internal var mac: PinMac = KeystorePinMac

    /**
     * Saves a new wallet PIN as its HMAC.
     *
     * @param pin The PIN the user chose.
     * @param store Where the PIN is kept; the app preferences.
     */
    fun save(pin: String, store: WalletPinAttempts.Store = WalletPinAttempts.store) {
        store.save(PreferenceKey.WALLET_PIN, encode(pin) ?: pin)
    }

    /**
     * Tells whether an entered PIN is the stored wallet PIN. Accepts a stored HMAC and a PIN stored by an earlier
     * release; both are compared in constant time.
     *
     * @param entered The PIN the user entered.
     * @param stored The stored value; an empty one never matches.
     * @return True when the PIN is correct.
     */
    fun matches(entered: String, stored: String): Boolean {
        if (stored.isEmpty()) return false
        val candidate = if (isHashed(stored)) encode(entered) ?: return false else entered
        return MessageDigest.isEqual(candidate.toByteArray(), stored.toByteArray())
    }

    /**
     * Tells whether the stored value is an HMAC whose key is gone, so that no PIN can match any more. A Keystore that
     * cannot be read counts as having the key, so a passing failure is not taken for a lost key.
     *
     * @param stored The stored value.
     * @return True when the user can only log in again and choose a new PIN.
     */
    fun isKeyLost(stored: String): Boolean {
        if (!isHashed(stored)) return false
        return try {
            !mac.hasKey()
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Replaces a PIN stored by an earlier release with its HMAC. Does nothing when there is no PIN, when it already is
     * an HMAC, or when the Keystore fails (then it is tried again on the next start).
     *
     * @param store Where the PIN is kept; the app preferences.
     * @return True when a PIN was converted.
     */
    @Synchronized
    fun migrate(store: WalletPinAttempts.Store = WalletPinAttempts.store): Boolean {
        val stored = store.read(PreferenceKey.WALLET_PIN)
        if (stored.isEmpty() || isHashed(stored)) return false
        val hashed = encode(stored) ?: return false
        store.save(PreferenceKey.WALLET_PIN, hashed)
        return true
    }

    /**
     * @return `true` when [stored] carries [HASH_PREFIX], i.e. it is an HMAC rather than a PIN from an earlier release.
     */
    internal fun isHashed(stored: String): Boolean = stored.startsWith(HASH_PREFIX)

    /**
     * Builds the stored form of a PIN: [HASH_PREFIX] followed by the Base64 HMAC of its UTF-8 bytes.
     *
     * @param pin PIN to encode.
     * @return The prefixed HMAC, or `null` when the Keystore cannot compute it.
     */
    private fun encode(pin: String): String? = try {
        HASH_PREFIX + Base64.getEncoder().encodeToString(mac.sign(pin.toByteArray(Charsets.UTF_8)))
    } catch (_: Exception) {
        null
    }
}
