// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet.data.local.preference

import android.content.Context
import android.content.SharedPreferences
import android.content.SharedPreferences.OnSharedPreferenceChangeListener
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.google.crypto.tink.Aead
import com.google.crypto.tink.DeterministicAead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.daead.DeterministicAeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import com.google.crypto.tink.subtle.Base64
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.KeyGenerator

/**
 * Description: Encrypted [SharedPreferences] built directly on Tink.
 *
 * Replaces `androidx.security:security-crypto`, which is deprecated. The storage format is the
 * same as the one that library wrote, so files created by earlier releases are read and updated
 * in place: the same file name, the same Android Keystore master key, the same keyset entries,
 * key and value encryption and value encoding. Nothing has to be copied and no data is lost on
 * upgrade.
 *
 * Keys are encrypted with AES256-SIV (deterministic, so they can be looked up) and values with
 * AES256-GCM. The two Tink keysets are stored in the same file, wrapped by the Keystore master key.
 */
internal class TinkEncryptedPreferences internal constructor(
    private val fileName: String,
    private val sharedPreferences: SharedPreferences,
    private val valueAead: Aead,
    private val keyDeterministicAead: DeterministicAead
) : SharedPreferences {

    private val listeners = CopyOnWriteArrayList<OnSharedPreferenceChangeListener>()

    companion object {
        /** Keystore alias of the master key that wraps both keysets. */
        internal const val MASTER_KEY_ALIAS = "_androidx_security_master_key_"

        /** Entry holding the key encryption keyset. */
        internal const val KEY_KEYSET_ALIAS = "__androidx_security_crypto_encrypted_prefs_key_keyset__"

        /** Entry holding the value encryption keyset. */
        internal const val VALUE_KEYSET_ALIAS = "__androidx_security_crypto_encrypted_prefs_value_keyset__"

        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_URI_PREFIX = "android-keystore://"
        private const val MASTER_KEY_SIZE_BITS = 256
        private const val NULL_VALUE = "__NULL__"

        private const val TYPE_STRING = 0
        private const val TYPE_STRING_SET = 1
        private const val TYPE_INT = 2
        private const val TYPE_LONG = 3
        private const val TYPE_FLOAT = 4
        private const val TYPE_BOOLEAN = 5

        /**
         * Opens the encrypted preferences file, creating the master key and keysets on first use.
         *
         * @param context Context used to reach the preferences file.
         * @param fileName Name of the preferences file.
         * @return Encrypted preferences backed by [fileName].
         * @throws GeneralSecurityException If the keys cannot be created or unwrapped.
         */
        @JvmStatic
        @Throws(GeneralSecurityException::class, java.io.IOException::class)
        fun create(context: Context, fileName: String): SharedPreferences {
            DeterministicAeadConfig.register()
            AeadConfig.register()
            ensureMasterKey()
            val masterKeyUri = KEYSTORE_URI_PREFIX + MASTER_KEY_ALIAS
            val keyDeterministicAead = AndroidKeysetManager.Builder()
                .withKeyTemplate(KeyTemplates.get("AES256_SIV"))
                .withSharedPref(context, KEY_KEYSET_ALIAS, fileName)
                .withMasterKeyUri(masterKeyUri)
                .build()
                .keysetHandle
                .getPrimitive(DeterministicAead::class.java)
            val valueAead = AndroidKeysetManager.Builder()
                .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
                .withSharedPref(context, VALUE_KEYSET_ALIAS, fileName)
                .withMasterKeyUri(masterKeyUri)
                .build()
                .keysetHandle
                .getPrimitive(Aead::class.java)
            return TinkEncryptedPreferences(
                fileName,
                context.getSharedPreferences(fileName, Context.MODE_PRIVATE),
                valueAead,
                keyDeterministicAead
            )
        }

        /**
         * Creates the Keystore master key if it does not exist yet. Failing here is deliberate:
         * it stops the keysets from being written without Keystore protection.
         */
        private fun ensureMasterKey() {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(MASTER_KEY_ALIAS)) {
                return
            }
            val spec = KeyGenParameterSpec.Builder(
                MASTER_KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(MASTER_KEY_SIZE_BITS)
                .build()
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).run {
                init(spec)
                generateKey()
            }
        }
    }

    /**
     * Decrypts every stored entry except the two keyset entries and returns them keyed by their plain key.
     *
     * @return All preferences as plain key/value pairs.
     * @throws SecurityException If a key or value cannot be decrypted.
     */
    override fun getAll(): Map<String, *> {
        val entries = HashMap<String?, Any?>()
        for (encryptedKey in sharedPreferences.all.keys) {
            if (!isReservedKey(encryptedKey)) {
                val key = decryptKey(encryptedKey)
                entries[key] = getDecryptedObject(key)
            }
        }
        @Suppress("UNCHECKED_CAST")
        return entries as Map<String, *>
    }

    /** Returns the decrypted string for [key], or [defValue] when it is missing or not a string. */
    override fun getString(key: String?, defValue: String?): String? =
        getDecryptedObject(key) as? String ?: defValue

    /** Returns the decrypted string set for [key], or [defValues] when it is missing, empty or not a set. */
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? {
        @Suppress("UNCHECKED_CAST")
        val values = getDecryptedObject(key) as? MutableSet<String>
        return if (values.isNullOrEmpty()) defValues else values
    }

    /** Returns the decrypted int for [key], or [defValue] when it is missing or not an int. */
    override fun getInt(key: String?, defValue: Int): Int = getDecryptedObject(key) as? Int ?: defValue

    /** Returns the decrypted long for [key], or [defValue] when it is missing or not a long. */
    override fun getLong(key: String?, defValue: Long): Long = getDecryptedObject(key) as? Long ?: defValue

    /** Returns the decrypted float for [key], or [defValue] when it is missing or not a float. */
    override fun getFloat(key: String?, defValue: Float): Float = getDecryptedObject(key) as? Float ?: defValue

    /** Returns the decrypted boolean for [key], or [defValue] when it is missing or not a boolean. */
    override fun getBoolean(key: String?, defValue: Boolean): Boolean =
        getDecryptedObject(key) as? Boolean ?: defValue

    /**
     * Checks whether an entry exists for [key] by looking up its deterministically encrypted form.
     *
     * @throws SecurityException If [key] is one of the reserved keyset entries.
     */
    override fun contains(key: String?): Boolean {
        checkNotReserved(key)
        return sharedPreferences.contains(encryptKey(key))
    }

    /** Returns a [SharedPreferences.Editor] that encrypts keys and values before writing them to the file. */
    override fun edit(): SharedPreferences.Editor = Editor(sharedPreferences.edit())

    /** Adds [listener] to be notified with the plain key of each entry changed through this class's editor. */
    override fun registerOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener) {
        listeners.add(listener)
    }

    /** Removes a listener added with [registerOnSharedPreferenceChangeListener]. */
    override fun unregisterOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener) {
        listeners.remove(listener)
    }

    /**
     * @return `true` when [key] names one of the two keyset entries stored in the same file.
     */
    private fun isReservedKey(key: String?): Boolean = key == KEY_KEYSET_ALIAS || key == VALUE_KEYSET_ALIAS

    /**
     * Guards against reading or writing the keyset entries through the preferences API.
     *
     * @throws SecurityException If [key] is a reserved keyset entry.
     */
    private fun checkNotReserved(key: String?) {
        if (isReservedKey(key)) {
            throw SecurityException("$key is a reserved key for the encryption keyset.")
        }
    }

    /**
     * Encrypts [key] with AES256-SIV, using the file name as associated data, so the same key always maps to the
     * same stored entry; a `null` key is stored as a placeholder value.
     *
     * @return The Base64-encoded encrypted key.
     * @throws SecurityException If encryption fails.
     */
    internal fun encryptKey(key: String?): String {
        try {
            val encrypted = keyDeterministicAead.encryptDeterministically(
                (key ?: NULL_VALUE).toByteArray(Charsets.UTF_8),
                fileName.toByteArray()
            )
            return Base64.encode(encrypted)
        } catch (e: GeneralSecurityException) {
            throw SecurityException("Could not encrypt key. ${e.message}", e)
        }
    }

    /**
     * Decrypts a stored entry name back to its plain key.
     *
     * @param encryptedKey Base64-encoded encrypted key as stored in the file.
     * @return The plain key, or `null` when it was stored for a `null` key.
     * @throws SecurityException If decryption fails.
     */
    private fun decryptKey(encryptedKey: String): String? {
        try {
            val clear = keyDeterministicAead.decryptDeterministically(
                Base64.decode(encryptedKey, Base64.DEFAULT),
                fileName.toByteArray()
            )
            val key = String(clear, Charsets.UTF_8)
            return if (key == NULL_VALUE) null else key
        } catch (e: GeneralSecurityException) {
            throw SecurityException("Could not decrypt key. ${e.message}", e)
        }
    }

    /**
     * Looks up the entry for [key], decrypts its value with AES256-GCM (bound to the encrypted key) and decodes it.
     *
     * @return The decoded value, or `null` when no entry exists.
     * @throws SecurityException If [key] is reserved or the value cannot be decrypted.
     */
    private fun getDecryptedObject(key: String?): Any? {
        checkNotReserved(key)
        try {
            val encryptedKey = encryptKey(key ?: NULL_VALUE)
            val encryptedValue = sharedPreferences.getString(encryptedKey, null) ?: return null
            val plain = valueAead.decrypt(
                Base64.decode(encryptedValue, Base64.DEFAULT),
                encryptedKey.toByteArray(Charsets.UTF_8)
            )
            return decodeValue(ByteBuffer.wrap(plain))
        } catch (e: GeneralSecurityException) {
            throw SecurityException("Could not decrypt value. ${e.message}", e)
        }
    }

    /**
     * Decodes a plain value from its type tag followed by the type-specific payload (string, string set, int, long,
     * float or boolean); null placeholders decode to `null`.
     *
     * @param buffer Decrypted value bytes.
     * @return The decoded value, or `null` for a null placeholder or unknown type.
     */
    private fun decodeValue(buffer: ByteBuffer): Any? = when (buffer.int) {
        TYPE_STRING -> {
            val length = buffer.int
            val value = readUtf8(buffer, length)
            if (value == NULL_VALUE) null else value
        }
        TYPE_STRING_SET -> {
            val values = LinkedHashSet<String>()
            while (buffer.hasRemaining()) {
                values.add(readUtf8(buffer, buffer.int))
            }
            if (values.size == 1 && values.first() == NULL_VALUE) null else values
        }
        TYPE_INT -> buffer.int
        TYPE_LONG -> buffer.long
        TYPE_FLOAT -> buffer.float
        TYPE_BOOLEAN -> buffer.get() != 0.toByte()
        else -> null
    }

    /** Reads [length] UTF-8 bytes at the position of [buffer] (always array-backed here) and moves past them. */
    private fun readUtf8(buffer: ByteBuffer, length: Int): String {
        val bytes = ByteArray(length)
        System.arraycopy(buffer.array(), buffer.arrayOffset() + buffer.position(), bytes, 0, length)
        buffer.position(buffer.position() + length)
        return String(bytes, Charsets.UTF_8)
    }

    private inner class Editor(private val editor: SharedPreferences.Editor) : SharedPreferences.Editor {
        private val keysChanged = CopyOnWriteArrayList<String?>()
        private val clearRequested = AtomicBoolean(false)

        /** Encodes [value] as a typed string entry and stages it encrypted; `null` is stored as a placeholder. */
        override fun putString(key: String?, value: String?): SharedPreferences.Editor {
            val bytes = (value ?: NULL_VALUE).toByteArray(Charsets.UTF_8)
            val buffer = ByteBuffer.allocate(Integer.BYTES + Integer.BYTES + bytes.size)
            buffer.putInt(TYPE_STRING).putInt(bytes.size).put(bytes)
            putEncryptedObject(key, buffer.array())
            return this
        }

        /**
         * Encodes [values] as a typed string-set entry and stages it encrypted; `null` is stored as a placeholder set.
         */
        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor {
            val encoded = (values ?: setOf(NULL_VALUE)).map { it.toByteArray(Charsets.UTF_8) }
            val buffer = ByteBuffer.allocate(Integer.BYTES + encoded.sumOf { Integer.BYTES + it.size })
            buffer.putInt(TYPE_STRING_SET)
            encoded.forEach { buffer.putInt(it.size).put(it) }
            putEncryptedObject(key, buffer.array())
            return this
        }

        /** Encodes [value] as a typed int entry and stages it encrypted. */
        override fun putInt(key: String?, value: Int): SharedPreferences.Editor {
            putEncryptedObject(key, ByteBuffer.allocate(Integer.BYTES * 2).putInt(TYPE_INT).putInt(value).array())
            return this
        }

        /** Encodes [value] as a typed long entry and stages it encrypted. */
        override fun putLong(key: String?, value: Long): SharedPreferences.Editor {
            putEncryptedObject(
                key,
                ByteBuffer.allocate(Integer.BYTES + java.lang.Long.BYTES).putInt(TYPE_LONG).putLong(value).array()
            )
            return this
        }

        /** Encodes [value] as a typed float entry and stages it encrypted. */
        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor {
            putEncryptedObject(
                key,
                ByteBuffer.allocate(Integer.BYTES + java.lang.Float.BYTES).putInt(TYPE_FLOAT).putFloat(value).array()
            )
            return this
        }

        /** Encodes [value] as a typed boolean entry and stages it encrypted. */
        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor {
            putEncryptedObject(
                key,
                ByteBuffer.allocate(Integer.BYTES + 1).putInt(TYPE_BOOLEAN).put(if (value) 1 else 0).array()
            )
            return this
        }

        /**
         * Stages removal of the encrypted entry for [key] and drops it from the keys reported to listeners.
         *
         * @throws SecurityException If [key] is a reserved keyset entry.
         */
        override fun remove(key: String?): SharedPreferences.Editor {
            checkNotReserved(key)
            editor.remove(encryptKey(key))
            keysChanged.remove(key)
            return this
        }

        /** Applied first on commit; the keyset entries are kept so the file stays readable. */
        override fun clear(): SharedPreferences.Editor {
            clearRequested.set(true)
            return this
        }

        /**
         * Applies a pending clear, writes the staged changes synchronously and then notifies listeners of the changed
         * keys.
         *
         * @return `true` when the write succeeded.
         */
        override fun commit(): Boolean {
            clearKeysIfNeeded()
            try {
                return editor.commit()
            } finally {
                notifyListeners()
                keysChanged.clear()
            }
        }

        /**
         * Applies a pending clear, writes the staged changes asynchronously and notifies listeners of the changed keys.
         */
        override fun apply() {
            clearKeysIfNeeded()
            editor.apply()
            notifyListeners()
            keysChanged.clear()
        }

        /**
         * When [clear] was requested, stages removal of every existing entry except the keyset entries and the keys
         * written in this edit.
         */
        private fun clearKeysIfNeeded() {
            if (clearRequested.getAndSet(false)) {
                for (key in this@TinkEncryptedPreferences.all.keys) {
                    if (!keysChanged.contains(key) && !isReservedKey(key)) {
                        editor.remove(encryptKey(key))
                    }
                }
            }
        }

        /**
         * Encrypts [value] with AES256-GCM, bound to the encrypted key, and stages it under that key.
         *
         * @param key Plain key of the entry.
         * @param value Encoded value bytes.
         * @throws SecurityException If [key] is reserved or encryption fails.
         */
        private fun putEncryptedObject(key: String?, value: ByteArray) {
            checkNotReserved(key)
            keysChanged.add(key)
            try {
                val encryptedKey = encryptKey(key ?: NULL_VALUE)
                val cipherText = valueAead.encrypt(value, encryptedKey.toByteArray(Charsets.UTF_8))
                editor.putString(encryptedKey, Base64.encode(cipherText))
            } catch (e: GeneralSecurityException) {
                throw SecurityException("Could not encrypt data: ${e.message}", e)
            }
        }

        /**
         * Notifies every registered listener once for each key changed in this edit.
         */
        private fun notifyListeners() {
            for (listener in listeners) {
                for (key in keysChanged) {
                    listener.onSharedPreferenceChanged(this@TinkEncryptedPreferences, key)
                }
            }
        }
    }
}
