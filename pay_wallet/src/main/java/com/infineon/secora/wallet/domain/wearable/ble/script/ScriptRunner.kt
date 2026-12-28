// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: ScriptRunner.kt acts as a wrapper around the SecoraWearableSDK, handling secure element script operations
 * such as execution, deletion, SEID fetching, and PPSE processing. It provides asynchronous methods using
 * CompletableFuture to ensure smooth, non-blocking execution of BLE-based secure element tasks.
 **/
package com.infineon.secora.wallet.domain.wearable.ble.script

import android.content.Context
import com.infineon.secora.wallet.logger.ApplicationLogger
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import com.infineon.secora.wearable.SecoraWearableSDK
import com.infineon.secora.wearable.util.CPLCData
import com.infineon.secora.wearable.util.CasdCertificates
import com.infineon.secora.iwearable.IWearable
import com.infineon.secora.wearable.scriptloader.JsonScriptLoader
import java.util.concurrent.CompletableFuture

/**
 * ScriptRunner executes a JSON script for the card operations.
 */
class ScriptRunner {
    private val logger: ApplicationLogger = getApplicationLogger(this::class.java.simpleName)

    /**
     * Fetches SEID from device using CPLC script.
     * This method calls the SecoraWearableSDK to handle the entire CPLC flow.
     *
     * @param context  The application context for asset access
     * @param adapter The async protocol adapter instance
     * @return CompletableFuture that completes with SEID string
     */
    fun fetchCPLCData(
        context: Context,
        adapter: IWearable
    ): CompletableFuture<CPLCData> {
        logger.debug("Starting fetchCPLCData")
        return SecoraWearableSDK.getInstance().getInterface().fetchCPLCData(context, adapter)
    }

    /**
     * Reads MDES and VTS CASD certificates from the secure element.
     *
     * @param context The application context for asset access.
     * @param adapter The async protocol adapter instance connected to the wearable.
     * @return CompletableFuture that completes with parsed [CasdCertificates].
     */
    fun fetchCasdCertificates(
        context: Context,
        adapter: IWearable
    ): CompletableFuture<CasdCertificates> {
        logger.debug("Starting fetchCasdCertificates")
        return SecoraWearableSDK.getInstance().getInterface().fetchCasdCertificates(context, adapter)
    }

    /**
     * Executes PPSE script for MCM operations.
     * This method calls the SecoraWearableSDK to handle the entire PPSE flow.
     *
     * @param context      The application context for asset access
     * @param adapter     The async protocol adapter instance
     * @param aid          The AID of the applet
     * @param cardType     The type of card
     * @param otherCardAppletInstanceAids Other card applet instance AIDs
     * @return CompletableFuture that completes with execution success boolean
     */
    fun executePPSEScript(
        context: Context,
        adapter: IWearable,
        aid: String,
        cardType: String,
        otherCardAppletInstanceAids: List<String> = emptyList()
    ): CompletableFuture<Boolean> {
        logger.debug("Starting executePPSEScript for:")
        return SecoraWearableSDK.getInstance().getInterface()
            .executePPSEScript(context, adapter, aid, cardType, otherCardAppletInstanceAids)
    }

    /**
     * Executes script for card operations and returns detailed results with apduCommandId and apduCommandResponse.
     * This method calls the SecoraWearableSDK to handle the entire script execution flow
     * and returns detailed results for each APDU command executed.
     *
     * @param isDeleteScriptExecution  The flag confirms if this is a delete script execution
     * @param adapter  The async protocol adapter instance
     * @param jsonBytes The JSON script bytes to execute
     * @return CompletableFuture that completes with list of ApduExecutionResult containing apduCommandId and apduCommandResponse
     */
    fun executeScript(
        isDeleteScriptExecution: Boolean,
        adapter: IWearable,
        jsonBytes: ByteArray
    ): CompletableFuture<List<JsonScriptLoader.ApduExecutionResult>> {
        return executeScript(
            isDeleteScriptExecution = isDeleteScriptExecution,
            clearDefaultCard = false,
            adapter = adapter,
            jsonBytes = jsonBytes
        )
    }

    /**
     * Executes script for card operations, optionally clearing the default card after delete.
     *
     * @param isDeleteScriptExecution Whether this is a delete script execution
     * @param clearDefaultCard When true with delete, run clear-default APDU after delete
     * @param adapter The async protocol adapter instance
     * @param jsonBytes The JSON script bytes to execute
     */
    fun executeScript(
        isDeleteScriptExecution: Boolean,
        clearDefaultCard: Boolean,
        adapter: IWearable,
        jsonBytes: ByteArray
    ): CompletableFuture<List<JsonScriptLoader.ApduExecutionResult>> {
        logger.debug(
            "Starting executeScript, isDeleteScriptExecution : $isDeleteScriptExecution, " +
                "clearDefaultCard : $clearDefaultCard"
        )
        return SecoraWearableSDK.getInstance().getInterface()
            .executeScript(isDeleteScriptExecution, clearDefaultCard, adapter, jsonBytes)
    }
}
