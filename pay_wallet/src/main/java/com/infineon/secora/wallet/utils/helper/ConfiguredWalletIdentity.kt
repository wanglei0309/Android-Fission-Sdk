// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet.utils.helper

import android.content.Context
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import com.infineon.secora.wallet.utils.helper.PropertiesManager.PropertyKey
import com.infineon.secora.wallet.utils.helper.PropertiesManager.getPropertyFromAssets

/**
 * Portal-facing OEM / wearable identity from `assets/config.properties` (2.1.0 Titan PERF).
 * CPLC may report different chip IDs; registration APIs use these configured values.
 */
object ConfiguredWalletIdentity {

    fun oemId(context: Context): String =
        getPropertyFromAssets(context, PropertyKey.OEM_ID)

    fun wearableId(context: Context): String =
        getPropertyFromAssets(context, PropertyKey.WEARABLE_ID)

    fun configuredSeTypeGroup(context: Context): String =
        getPropertyFromAssets(context, PropertyKey.SE_TYPE_GROUP)

    /** Seeds [PreferenceKey.CPLC_OEM_ID] and [PreferenceKey.WEARABLE_MODEL_ID] from config. */
    fun seedHardcodedIdentity(context: Context) {
        val appCtx = context.applicationContext
        val oem = oemId(appCtx)
        val wearable = wearableId(appCtx)
        if (oem.isNotBlank()) {
            StorageRepository.saveString(PreferenceKey.CPLC_OEM_ID, oem)
        }
        if (wearable.isNotBlank()) {
            StorageRepository.saveString(PreferenceKey.WEARABLE_MODEL_ID, wearable)
        }
    }

    /**
     * Applies portal OEM/wearable ids and persists SE type group for SDK OEM details + register.
     */
    fun persistForRegistration(
        context: Context,
        fetchedIcTypeHex: String = "",
        fetchedSeGroupIdHex: String = ""
    ) {
        val appCtx = context.applicationContext
        seedHardcodedIdentity(appCtx)
        val group = registrationSeTypeGroup(appCtx, fetchedIcTypeHex, fetchedSeGroupIdHex)
        if (group.isNotBlank()) {
            StorageRepository.saveString(PreferenceKey.CPLC_SE_TYPE_GROUP, group)
        }
    }

    fun registrationSeTypeGroup(
        context: Context,
        fetchedIcTypeHex: String,
        fetchedSeGroupIdHex: String
    ): String {
        val fromConfig = configuredSeTypeGroup(context)
        if (fromConfig.isNotBlank()) return fromConfig
        if (fetchedIcTypeHex.isNotBlank() && fetchedSeGroupIdHex.isNotBlank()) {
            return "$fetchedIcTypeHex-$fetchedSeGroupIdHex"
        }
        return StorageRepository.readString(PreferenceKey.CPLC_SE_TYPE_GROUP)
    }

    fun readPersistedSeTypeGroup(context: Context): String {
        val persisted = StorageRepository.readString(PreferenceKey.CPLC_SE_TYPE_GROUP)
        if (persisted.isNotBlank()) return persisted
        return configuredSeTypeGroup(context)
    }
}