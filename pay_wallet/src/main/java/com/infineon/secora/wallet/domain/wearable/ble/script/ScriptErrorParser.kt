// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: ScriptErrorParser.kt reads from the error of a script run which command failed and, when the wearable
 * answered, its status word.
 **/
package com.infineon.secora.wallet.domain.wearable.ble.script

/**
 * Reads the failing command of a script run from its error, looking through the causes.
 */
object ScriptErrorParser {

    private val FAILED_APDU_PATTERN = Regex("'apdu_seq_num' (\\d+) returned status word 0x([0-9A-Fa-f]+)")

    // The messages of the script loader: "execute failed for seq N: ...", "executeDelete failed for seq N: ..." and the
    // indication-error and null-response variants ("execute failed: APDU Response indication error - seq N: ...").
    private val EXECUTE_FAILED_PATTERN = Regex(
        "execute(?:Delete)? failed(?: for seq |: APDU Response (?:indication error|is null) - seq )(\\d+)"
    )

    /**
     * Reads the failing command and its status word from the error of a script run
     * ("... 'apdu_seq_num' N returned status word 0xSSSS"), looking through the causes.
     *
     * @param throwable Error of the script run.
     * @return The number of the failing command (the first is 1) and its status word (4 hex digits), or null when the
     *   error names none (lost link, timeout, refusal of the wearable).
     */
    fun failedStatus(throwable: Throwable?): Pair<Int, String>? {
        var t = throwable
        var depth = 0
        while (t != null && depth < MAX_CAUSE_DEPTH) {
            val match = t.message?.let { FAILED_APDU_PATTERN.find(it) }
            if (match != null) {
                val sequence = match.groupValues[1].toIntOrNull()
                if (sequence != null) return sequence to match.groupValues[2].uppercase().padStart(4, '0')
            }
            t = t.cause
            depth++
        }
        return null
    }

    /**
     * Reads which command of a script failed, whatever the kind of failure: an error status word ("'apdu_seq_num' N
     * returned status word 0x...") or an error of the wearable or the link on that command ("execute failed for seq
     * N: ...", also "executeDelete failed ..."), looking through the causes.
     *
     * @param throwable Error of the script run.
     * @return The number of the failing command (the first is 1), or null when the error does not say (a timeout).
     */
    fun failedSequence(throwable: Throwable?): Int? {
        failedStatus(throwable)?.let { return it.first }
        var t = throwable
        var depth = 0
        while (t != null && depth < MAX_CAUSE_DEPTH) {
            val match = t.message?.let { EXECUTE_FAILED_PATTERN.find(it) }
            if (match != null) return match.groupValues[1].toIntOrNull()
            t = t.cause
            depth++
        }
        return null
    }

    private const val MAX_CAUSE_DEPTH = 8
}
