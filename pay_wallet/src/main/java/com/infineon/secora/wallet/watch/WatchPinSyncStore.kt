// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet.watch

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger

/**
 * 加密保存用于下发 `AT+PIN:1,p` 的 4 位口令（仅手表展示 flash 同步，非 SE 挑战存储）。
 * 清除钱包 / UC-09 时需 [clear]。
 */
object WatchPinSyncStore {

    private val logger = getApplicationLogger("WatchPinSyncStore")
    private const val PREFS = "com.infineon.secora.watch.pin.sync"
    private const val KEY_PIN = "watch_pin_sync_v1"

    @Synchronized
    fun save(context: Context, pin: String) {
        if (!pin.matches(Regex("\\d{4}"))) {
            return
        }
        try {
            prefs(context).edit().putString(KEY_PIN, pin).apply()
        } catch (e: Exception) {
            logger.debug("save failed: ${e.message}")
        }
    }

    @Synchronized
    fun read(context: Context): String? {
        return try {
            prefs(context).getString(KEY_PIN, null)?.takeIf { it.matches(Regex("\\d{4}")) }
        } catch (e: Exception) {
            logger.debug("read failed: ${e.message}")
            null
        }
    }

    @Synchronized
    fun clear(context: Context) {
        try {
            prefs(context).edit().remove(KEY_PIN).apply()
        } catch (e: Exception) {
            logger.debug("clear failed: ${e.message}")
        }
    }

    private fun prefs(context: Context) =
        EncryptedSharedPreferences.create(
            PREFS,
            MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
            context.applicationContext,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
}