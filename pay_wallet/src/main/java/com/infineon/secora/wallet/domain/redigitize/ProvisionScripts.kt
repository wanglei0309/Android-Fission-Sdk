// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: ProvisionScripts.kt turns the provisioning APDUs of the backend into scripts for the wearable and
 * decides whether their responses mean SUCCESS or ERROR (every command must answer 9000 or 6200).
 **/
package com.infineon.secora.wallet.domain.redigitize

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.infineon.secora.wallet.client.data.models.common.ApduCommands
import com.infineon.secora.wallet.client.data.models.provision.ApduResponsesItem
import com.infineon.secora.wallet.domain.wearable.ble.script.ScriptErrorParser

/**
 * Helpers for the provisioning APDUs of a redigitization.
 */
object ProvisionScripts {

    /**
     * Returns the command groups that contain at least one APDU, in the order of the backend.
     *
     * @param groups Command groups of the fetch-provisioned-data response, possibly null.
     */
    fun nonEmptyGroups(groups: List<ApduCommands>?): List<ApduCommands> =
        groups.orEmpty().filter { !it.apduLines.isNullOrEmpty() }

    /**
     * Builds the script (JSON, UTF-8) for one command group; the commands are numbered from 1.
     *
     * @param group One applet's APDU commands.
     * @return The script, or an empty array when the group has no command.
     */
    fun toScript(group: ApduCommands?): ByteArray {
        val lines = group?.apduLines.orEmpty()
        if (lines.isEmpty()) return ByteArray(0)
        val list = JsonArray()
        lines.forEachIndexed { index, line ->
            list.add(
                JsonObject().apply {
                    addProperty("apdu_seq_num", index + 1)
                    addProperty("apdu", line.apdu.orEmpty())
                    addProperty("command_description", "")
                }
            )
        }
        return JsonObject().apply { add("apdu_list", list) }.toString().toByteArray(Charsets.UTF_8)
    }

    /**
     * Whether a status word counts as success for a provisioning command (9000, or 6200 which the SDK reports as 9000).
     *
     * @param statusWord Response status word, possibly with a prefix of data.
     */
    fun isSuccessStatusWord(statusWord: String?): Boolean {
        val sw = statusWord?.trim()?.uppercase().orEmpty()
        return sw.endsWith("9000") || sw.endsWith("6200")
    }

    /**
     * Builds the responses that the ERROR report of a provisioning carries when a command of [group] failed: every
     * command up to the failing one, the ones before it with 9000 (they ran), the failing one last with its status
     * word, and each with the id the backend gave the command.
     *
     * @param group The command group that was running.
     * @param error The error of the script run.
     * @return The responses, or an empty list when the error does not name the failing command and its status word.
     */
    fun failureResponses(group: ApduCommands, error: Throwable): List<ApduResponsesItem> {
        val (sequence, statusWord) = ScriptErrorParser.failedStatus(error) ?: return emptyList()
        val lines = group.apduLines.orEmpty()
        if (sequence < 1 || sequence > lines.size) return emptyList()
        return (1..sequence).map { number ->
            ApduResponsesItem(
                apduCommandId = lines[number - 1].apduID ?: number.toString(),
                apduCommandResponse = if (number == sequence) statusWord else GOOD_STATUS_WORD
            )
        }
    }

    private const val GOOD_STATUS_WORD = "9000"
}
