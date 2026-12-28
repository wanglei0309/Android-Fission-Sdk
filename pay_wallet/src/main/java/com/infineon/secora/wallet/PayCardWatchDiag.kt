// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet

import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger

/**
 * 0701/8701/3701 手表同步维测：把 BLE 应答与本地 catalog、FSS 63 时间关联，便于定位根因。
 */
object PayCardWatchDiag {

    private val logger = getApplicationLogger("PayCardWatchDiag")

    /** 与 [BigDataParseManage.parsePayCardNack] 约定一致。 */
    const val NACK_PREFIX = "PAY_CARD_NACK"

    @Volatile
    var last0701BodyHex: String? = null
        private set

    @Volatile
    var last0701Catalog: String? = null
        private set

    @JvmStatic
    fun on0701Outbound(body: ByteArray, catalogSummary: String, msSinceFss63: Long) {
        val hex = body.joinToString("") { "%02x".format(it) }
        last0701BodyHex = hex
        last0701Catalog = catalogSummary
        logger.debug(
            "0701 send: bodyLen=${body.size} hex=$hex catalog=[$catalogSummary] msSinceFss63=$msSinceFss63"
        )
        logDecoded0701(body)
    }

    @JvmStatic
    fun onBlePayCardSuccess(cmdId: String) {
        logger.debug(
            "payCard BLE OK cmdId=$cmdId last0701Hex=$last0701BodyHex catalog=[$last0701Catalog]"
        )
    }

    @JvmStatic
    fun onBlePayCardError(errorMsg: String?) {
        if (errorMsg.isNullOrBlank()) {
            return
        }
        val core = errorMsg.substringAfter(": ", errorMsg).trim()
        if (!core.contains(NACK_PREFIX) && !core.contains("0701") && !core.contains("0702")) {
            return
        }
        if (core.startsWith(NACK_PREFIX)) {
            val parts = core.split("|")
            val req = parts.getOrNull(1).orEmpty()
            val codeHex = parts.getOrNull(2).orEmpty()
            val bodyHex = parts.getOrNull(3).orEmpty()
            val code = codeHex.removePrefix("0x").removePrefix("0X").toIntOrNull(16) ?: -1
            logger.error(
                "payCard BLE NACK req=$req code=$codeHex (${errorCodeName(code)}) body=$bodyHex " +
                    "last0701Hex=$last0701BodyHex catalog=[$last0701Catalog]"
            )
            return
        }
        logger.debug("payCard BLE error: $errorMsg last0701Hex=$last0701BodyHex")
    }

    @JvmStatic
    fun errorCodeName(code: Int): String = when (code) {
        0x01 -> "0x01_no_card_or_empty"
        0x02 -> "0x02_busy"
        0x03 -> "0x03_storage_full"
        0x04 -> "0x04_field_or_state_illegal"
        0x05 -> "0x05_slot_occupied"
        else -> "unknown"
    }

    private fun logDecoded0701(body: ByteArray) {
        if (body.size < 2) {
            return
        }
        val n = body[1].toInt() and 0xff
        var off = 2
        val sb = StringBuilder()
        repeat(n) { i ->
            if (off >= body.size) {
                sb.append("rec$i=truncated; ")
                return@repeat
            }
            val recLen = body[off].toInt() and 0xff
            if (off + recLen > body.size) {
                sb.append("rec$i=len_overflow; ")
                return@repeat
            }
            val op = body[off + 1].toInt() and 0xff
            when (op) {
                PayCardProtocol.OP_DELETE -> {
                    val panLen = if (off + 2 < body.size) body[off + 2].toInt() and 0xff else 0
                    val pan = if (panLen > 0 && off + 3 + panLen <= body.size) {
                        String(body, off + 3, panLen, Charsets.UTF_8)
                    } else {
                        "?"
                    }
                    sb.append("rec$i op=DEL pan=$pan; ")
                }
                PayCardProtocol.OP_ADD, PayCardProtocol.OP_UPDATE -> {
                    if (off + 9 < body.size) {
                        val slot = body[off + 2].toInt() and 0xff
                        val bank = body[off + 3].toInt() and 0xff
                        val def = body[off + 4].toInt() and 0xff
                        val freeze = body[off + 5].toInt() and 0xff
                        val mm = body[off + 6].toInt() and 0xff
                        val yy = body[off + 7].toInt() and 0xff
                        val panLen = body[off + 8].toInt() and 0xff
                        val pan = if (panLen > 0 && off + 9 + panLen <= body.size) {
                            String(body, off + 9, panLen, Charsets.UTF_8)
                        } else {
                            "?"
                        }
                        sb.append(
                            "rec$i op=$op slot=$slot bank=$bank def=$def freeze=$freeze exp=$mm/$yy pan=$pan; "
                        )
                    }
                }
                else -> sb.append("rec$i op=$op; ")
            }
            off += 1 + recLen
        }
        logger.debug("0701 decoded: $sb")
    }
}
