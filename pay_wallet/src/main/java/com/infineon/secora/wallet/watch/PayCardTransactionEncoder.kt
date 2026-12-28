// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet.watch

import com.infineon.secora.wallet.PayCardProtocol
import java.nio.charset.StandardCharsets
import java.time.OffsetDateTime
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Э�� ��10����װ 0703H �����塣 */
object PayCardTransactionEncoder {

    const val MAX_TXN = 20
    private const val VERSION: Int = 1
    private const val MAX_MERCHANT_LEN = 32
    private const val MAX_AMOUNT_LEN = 12

    data class TxnRow(
        val merchantName: String,
        val amount: String,
        val currencyCode: String,
        val timestamp: String?,
    )

    fun encode(
        card: PayCardProtocol.Card,
        rows: List<TxnRow>,
    ): ByteArray? {
        val pan = card.maskedPan.toByteArray(StandardCharsets.UTF_8)
        val nickname = card.nickname.toByteArray(StandardCharsets.UTF_8)
        if (card.slot !in 1..6 || pan.isEmpty() || pan.size > 19 || nickname.size > 20) {
            return null
        }
        val n = rows.size.coerceAtMost(MAX_TXN)
        val out = ArrayList<Byte>()
        out.add(VERSION.toByte())
        out.add(card.slot.toByte())
        out.add(pan.size.toByte())
        pan.forEach { out.add(it) }
        out.add(nickname.size.toByte())
        nickname.forEach { out.add(it) }
        out.add(n.toByte())
        for (i in 0 until n) {
            appendRecord(out, rows[i]) ?: return null
        }
        return out.toByteArray()
    }

    private fun appendRecord(out: MutableList<Byte>, row: TxnRow): Boolean? {
        val merchant = row.merchantName.trim().take(MAX_MERCHANT_LEN)
            .toByteArray(StandardCharsets.UTF_8)
        val amount = row.amount.trim().take(MAX_AMOUNT_LEN)
            .toByteArray(StandardCharsets.UTF_8)
        if (merchant.isEmpty() || amount.isEmpty()) {
            return null
        }
        val currency = parseCurrencyCode(row.currencyCode) ?: return null
        val unix = parseUnixSeconds(row.timestamp) ?: return null
        val recLen = 1 + merchant.size + 2 + 1 + amount.size + 4
        if (recLen > 255) {
            return null
        }
        out.add(recLen.toByte())
        out.add(merchant.size.toByte())
        merchant.forEach { out.add(it) }
        out.add((currency shr 8 and 0xff).toByte())
        out.add((currency and 0xff).toByte())
        out.add(amount.size.toByte())
        amount.forEach { out.add(it) }
        out.add((unix shr 24 and 0xff).toByte())
        out.add((unix shr 16 and 0xff).toByte())
        out.add((unix shr 8 and 0xff).toByte())
        out.add((unix and 0xff).toByte())
        return true
    }

    private fun parseCurrencyCode(raw: String): Int? {
        val digits = raw.trim().filter { it.isDigit() }
        if (digits.isEmpty()) {
            return null
        }
        val value = digits.trimStart('0').ifEmpty { "0" }.toIntOrNull() ?: return null
        return if (value in 0..65535) value else null
    }

    private fun parseUnixSeconds(timestamp: String?): Long? {
        if (timestamp.isNullOrBlank()) {
            return null
        }
        return try {
            OffsetDateTime.parse(timestamp).toEpochSecond()
        } catch (_: Exception) {
            try {
                val utc = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.getDefault())
                utc.timeZone = TimeZone.getTimeZone("UTC")
                val d = utc.parse(timestamp) ?: return null
                d.time / 1000L
            } catch (_: Exception) {
                timestamp.toLongOrNull()
            }
        }?.takeIf { it >= 0L }
    }
}