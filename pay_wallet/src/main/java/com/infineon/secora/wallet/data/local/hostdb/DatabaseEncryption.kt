// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet.data.local.hostdb

import android.content.Context
import android.content.SharedPreferences
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.infineon.secora.wallet.data.local.preference.TinkEncryptedPreferences
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File
import java.io.FileInputStream
import java.security.SecureRandom

/**
 * Description: DatabaseEncryption.kt encrypts the Room database with SQLCipher (AES-256) and converts a database that
 * an earlier release stored unencrypted.
 *
 * - Each database has its own random 256-bit key, kept in encrypted preferences that are protected by the Android
 *   Keystore. The key is used as a raw key, so opening the database needs no key derivation.
 * - An unencrypted database from an earlier release is copied into an encrypted file (`sqlcipher_export`) and then
 *   replaces it, so its data is kept. A copy that was interrupted is finished or started again on the next open.
 * - When the key is gone but an encrypted file is still there, the file cannot be read by anyone, so it is removed
 *   and a new database is created.
 * - When the key store or SQLCipher cannot be used and the database is not encrypted yet, the database is opened
 *   unencrypted for this run and converted on a later one. An encrypted database is never opened without its key.
 */
internal object DatabaseEncryption {

    private const val KEY_PREFERENCES_FILE = "SECORA_WALLET_APP_DB_KEYS"
    private const val KEY_PREFIX = "db_key_"
    private const val KEY_BYTES = 32
    private const val TEMP_SUFFIX = "-encrypting"
    private const val SQLCIPHER_LIBRARY = "sqlcipher"
    private val SQLITE_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
    private val DATABASE_SIDE_FILES = listOf("-wal", "-shm", "-journal")

    private val logger = getApplicationLogger(DatabaseEncryption::class.java.simpleName)

    /** Opens the preferences that hold the database keys; replaced in unit tests. */
    @Volatile
    internal var keyStore: (Context) -> SharedPreferences = { TinkEncryptedPreferences.create(it, KEY_PREFERENCES_FILE) }

    /** Loads the SQLCipher native library; replaced in unit tests. */
    @Volatile
    internal var loadNativeLibrary: () -> Unit = { System.loadLibrary(SQLCIPHER_LIBRARY) }

    /** Copies an unencrypted database into an encrypted file; replaced in unit tests. */
    @Volatile
    internal var exporter: (plain: File, encrypted: File, key: ByteArray) -> Unit = ::exportEncrypted

    /** Builds the Room open helper factory for a key; replaced in unit tests. */
    @Volatile
    internal var factoryFor: (ByteArray) -> SupportSQLiteOpenHelper.Factory = { SupportOpenHelperFactory(it) }

    /**
     * Prepares a database for opening and returns the factory Room uses to open it encrypted.
     *
     * @param context Any context.
     * @param databaseName File name of the database.
     * @return The factory, or null to open the database unencrypted for this run (it is not encrypted yet and the
     *   key store or SQLCipher is not available).
     * @throws IllegalStateException When the database is encrypted but its key cannot be read now.
     */
    @Synchronized
    fun openHelperFactory(context: Context, databaseName: String): SupportSQLiteOpenHelper.Factory? {
        val databaseFile = context.getDatabasePath(databaseName)
        finishInterruptedExport(databaseFile)
        val key = try {
            loadNativeLibrary()
            keyFor(keyStore(context.applicationContext), databaseName, databaseFile)
        } catch (e: Exception) {
            return unencryptedOrFail(databaseFile, databaseName, e)
        } catch (e: LinkageError) {
            return unencryptedOrFail(databaseFile, databaseName, e)
        }
        if (databaseFile.exists() && isPlaintext(databaseFile)) {
            try {
                encryptInPlace(databaseFile, key)
                logger.debug("Database $databaseName encrypted")
            } catch (e: Exception) {
                deleteDatabaseFiles(tempFileOf(databaseFile))
                logger.error("Database $databaseName could not be encrypted, kept as it is: ${e.message}")
                return null
            }
        }
        return factoryFor(key)
    }

    /**
     * Opens the database unencrypted for this run when it is not encrypted yet; an encrypted database is never opened
     * without its key.
     */
    private fun unencryptedOrFail(databaseFile: File, databaseName: String, cause: Throwable): Nothing? {
        if (databaseFile.exists() && !isPlaintext(databaseFile)) {
            throw IllegalStateException("The key of database $databaseName is not available", cause)
        }
        logger.error("Database $databaseName stays unencrypted for now: ${cause.message}")
        return null
    }

    /** Returns the key of a database, creating it when there is none. */
    private fun keyFor(preferences: SharedPreferences, databaseName: String, databaseFile: File): ByteArray {
        val preferenceKey = KEY_PREFIX + databaseName
        preferences.getString(preferenceKey, null)?.let { return rawKey(it) }
        if (databaseFile.exists() && !isPlaintext(databaseFile)) {
            logger.error("Database $databaseName is encrypted with a lost key; it is created again")
            deleteDatabaseFiles(databaseFile)
        }
        val hex = ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }
        check(preferences.edit().putString(preferenceKey, hex).commit()) { "The database key could not be saved" }
        return rawKey(hex)
    }

    /** SQLCipher raw key literal, so no key derivation runs when the database is opened. */
    private fun rawKey(hex: String): ByteArray = "x'$hex'".toByteArray(Charsets.US_ASCII)

    /** Finishes or drops an encrypted copy left by a run that ended during [encryptInPlace]. */
    private fun finishInterruptedExport(databaseFile: File) {
        val temp = tempFileOf(databaseFile)
        if (!temp.exists()) return
        if (databaseFile.exists()) {
            deleteDatabaseFiles(temp)
        } else if (!temp.renameTo(databaseFile)) {
            deleteDatabaseFiles(temp)
        }
    }

    /** Replaces an unencrypted database with an encrypted copy of it. */
    private fun encryptInPlace(databaseFile: File, key: ByteArray) {
        val temp = tempFileOf(databaseFile)
        deleteDatabaseFiles(temp)
        exporter(databaseFile, temp, key)
        DATABASE_SIDE_FILES.forEach { deleteFile(File(databaseFile.path + it)) }
        check(databaseFile.delete()) { "The unencrypted database could not be removed" }
        check(temp.renameTo(databaseFile)) { "The encrypted database could not be moved in place" }
    }

    /**
     * Copies all tables, indexes and the schema version of an unencrypted database into a new encrypted file.
     */
    private fun exportEncrypted(plain: File, encrypted: File, key: ByteArray) {
        // ATTACH opens the new file with the flags of this connection, so it must be allowed to create files.
        val flags = SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY
        val database = SQLiteDatabase.openDatabase(plain.path, "", null, flags, null)
        try {
            database.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", emptyArray<String>()).use { it.moveToFirst() }
            val version = database.version
            val path = encrypted.path.replace("'", "''")
            database.execSQL("ATTACH DATABASE '$path' AS encrypted KEY \"${String(key, Charsets.US_ASCII)}\"")
            database.rawQuery("SELECT sqlcipher_export('encrypted')", emptyArray<String>()).use { it.moveToFirst() }
            database.execSQL("PRAGMA encrypted.user_version = $version")
            database.execSQL("DETACH DATABASE encrypted")
        } finally {
            database.close()
        }
    }

    /** Tells whether a file starts with the header of an unencrypted SQLite database. */
    internal fun isPlaintext(file: File): Boolean {
        if (file.length() < SQLITE_HEADER.size) return false
        val header = ByteArray(SQLITE_HEADER.size)
        FileInputStream(file).use { input ->
            if (input.read(header) != header.size) return false
        }
        return header.contentEquals(SQLITE_HEADER)
    }

    /**
     * @return The temporary file next to [databaseFile] that an encrypted copy is written to before it replaces the
     *     original.
     */
    private fun tempFileOf(databaseFile: File) = File(databaseFile.path + TEMP_SUFFIX)

    /**
     * Deletes a database file together with its WAL, SHM and journal side files.
     *
     * @param databaseFile Main database file.
     */
    private fun deleteDatabaseFiles(databaseFile: File) {
        deleteFile(databaseFile)
        DATABASE_SIDE_FILES.forEach { deleteFile(File(databaseFile.path + it)) }
    }

    /** Deletes [file] if it exists; a file that stays is only logged, as the next open tries again. */
    internal fun deleteFile(file: File) {
        if (!file.delete() && file.exists()) {
            logger.error("Could not delete ${file.name}")
        }
    }
}
