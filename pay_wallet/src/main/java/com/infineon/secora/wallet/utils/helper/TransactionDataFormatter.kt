// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: TransactionFormatter.kt is a helper object used to format transaction related data
 **/
package com.infineon.secora.wallet.utils.helper

import com.infineon.secora.wallet.MyApplication
import com.infineon.secora.wallet.R
import com.infineon.secora.wallet.utils.constants.Constants.DEVICE_TIME_PATTERN_24H
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Currency
import java.util.Locale

object TransactionDataFormatter {

    /**
     * ISO-8601 local date-time with an optional offset: `Z`, `+05:30` or, as RuPay sends it, `+0000` (no colon).
     */
    private val TIMESTAMP_FORMATTER: DateTimeFormatter = DateTimeFormatterBuilder()
        .append(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
        .optionalStart().appendOffset("+HH:MM:ss", "Z").optionalEnd()
        .optionalStart().appendOffset("+HHmm", "Z").optionalEnd()
        .toFormatter(Locale.ROOT)

    /** Locale used for currency symbols, so a currency shows the same symbol on every device. */
    private val CURRENCY_SYMBOL_LOCALE: Locale = Locale.US

    /** ISO 4217 codes that are not real currencies: XXX (no currency) and XTS (testing). */
    private val NON_CURRENCY_CODES = setOf("XXX", "XTS")

    /** ISO 4217 currencies by numeric code (for example 356 for INR). */
    private val CURRENCIES_BY_NUMERIC_CODE: Map<Int, Currency> by lazy {
        Currency.getAvailableCurrencies()
            .filterNot { it.currencyCode in NON_CURRENCY_CODES }
            .associateBy { it.numericCode }
    }

    /**
     * Finds the ISO 4217 currency for a numeric code (`"356"`, `"0840"`) or an alphabetic code (`"INR"`, `"usd"`).
     *
     * @param currencyCode Numeric or alphabetic ISO 4217 currency code.
     * @return The currency, or null when the code is blank or not an ISO 4217 code.
     */
    private fun findCurrency(currencyCode: String): Currency? {
        val trimmed = currencyCode.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.all { it in '0'..'9' }) {
            return trimmed.toIntOrNull()?.let { CURRENCIES_BY_NUMERIC_CODE[it] }
        }
        return runCatching { Currency.getInstance(trimmed.uppercase(Locale.ROOT)) }.getOrNull()
            ?.takeUnless { it.currencyCode in NON_CURRENCY_CODES }
    }

    /**
     * Resolves the currency symbol for the given ISO currency code.
     *
     * @param currencyCode Numeric or alphabetic ISO 4217 currency code.
     * @return The currency symbol, or null when the code is unknown or the currency has no symbol of its own.
     */
    private fun findCurrencySymbol(currencyCode: String): String? {
        val currency = findCurrency(currencyCode) ?: return null
        val symbol = currency.getSymbol(CURRENCY_SYMBOL_LOCALE)
        return symbol.takeUnless { it.isBlank() || it == currency.currencyCode }
    }

    /**
     * Returns the symbol for the given ISO currency code.
     *
     * @param currencyCode Numeric or alphabetic ISO 4217 currency code.
     * @return The corresponding currency symbol, or the original code if unsupported.
     */
    fun getCurrencySymbol(currencyCode: String): String {
        return findCurrencySymbol(currencyCode) ?: currencyCode
    }

    /**
     * Parses a transaction timestamp and converts it to the device time zone.
     *
     * Date and time share this one parse so both are always shown for the same day.
     * Supported formats, tried in this order:
     * - ISO-8601 with an offset or `Z`, with or without a colon in the offset (for example `2026-10-28T18:30:00Z`,
     *   `...+05:30`, and the RuPay format `2026-10-28T18:30:00.142+0000`)
     * - ISO-8601 without an offset (for example `2026-10-28T18:30:00`), treated as UTC
     * - epoch time in milliseconds
     *
     * The device zone is read on every call, so a time zone change is picked up automatically.
     *
     * @param timestamp The trimmed transaction timestamp.
     * @return The moment in the device time zone, or null when no format matches.
     */
    private fun toDeviceZoned(timestamp: String): ZonedDateTime? {
        val deviceZone = ZoneId.systemDefault()
        return runCatching {
            when (val parsed = TIMESTAMP_FORMATTER.parseBest(timestamp, OffsetDateTime::from, LocalDateTime::from)) {
                is OffsetDateTime -> parsed.atZoneSameInstant(deviceZone)
                else -> (parsed as LocalDateTime).atZone(ZoneOffset.UTC).withZoneSameInstant(deviceZone)
            }
        }
            .recoverCatching { Instant.ofEpochMilli(timestamp.toLong()).atZone(deviceZone) }
            .getOrNull()
    }

    /**
     * Converts a transaction timestamp (UTC ISO string or epoch millis)
     * to device local time in 24-hour format (HH:mm).
     *
     * - Reflects device timezone changes automatically
     * - No AM/PM shown
     * - Returns an empty string if the timestamp is null, blank, a date without a time, or cannot be parsed
     *
     * @param timestamp The transaction timestamp to convert.
     * @return The time in the device's local time zone, or an empty string if invalid.
     */
    fun convertTxnTimeToDevice(timestamp: String?): String {
        if (timestamp.isNullOrBlank() || timestamp == "null") return ""

        val trimmed = timestamp.trim()
        val zoned = toDeviceZoned(trimmed)
        if (zoned != null) {
            return DateTimeFormatter.ofPattern(DEVICE_TIME_PATTERN_24H, Locale.getDefault()).format(zoned)
        }

        return runCatching {
            val timeFormatter = DateTimeFormatter.ofPattern(DEVICE_TIME_PATTERN_24H, Locale.getDefault())
            val parsedTime = java.time.LocalTime.parse(trimmed)
            timeFormatter.format(parsedTime)
        }.getOrDefault("")
    }

    /**
     * Converts a transaction timestamp to the device's local date format (dd/MM/yy).
     *
     * Supports ISO-8601 timestamps with or without an offset (without an offset it is UTC), epoch
     * timestamps in milliseconds, and a plain date such as `2026-10-28`. A plain date has no time,
     * so it is shown as it is. Returns an empty string if the timestamp is null, blank, invalid,
     * or cannot be parsed.
     *
     * @param timestamp The transaction timestamp to convert.
     * @return The formatted transaction date in the device's local time zone, or an empty string if invalid.
     */
    fun convertTxnDateToDevice(timestamp: String?): String {
        if (timestamp.isNullOrBlank() || timestamp == "null") return ""

        val trimmed = timestamp.trim()
        val dateFormatter = DateTimeFormatter.ofPattern("dd/MM/yy", Locale.ENGLISH)

        toDeviceZoned(trimmed)?.let { return dateFormatter.format(it) }
        return runCatching { LocalDate.parse(trimmed).format(dateFormatter) }.getOrDefault("")
    }


    /**
     * Formats an amount with its corresponding currency symbol.
     *
     * If a currency symbol is resolved, it is placed directly before the amount (e.g. "$100.00").
     * If no symbol was found for the currency code, a space is added between the code and amount
     * (e.g. "999 100.00"). If the currency code is blank, only the amount is returned.
     *
     * @param amount The transaction amount.
     * @param currencyCode Numeric or alphabetic ISO 4217 currency code used to resolve the currency symbol.
     * @return Formatted amount string with currency symbol or code.
     */
    fun formatAmountWithCurrency(amount: String, currencyCode: String): String {
        val symbol = findCurrencySymbol(currencyCode)
        return when {
            symbol != null -> MyApplication.appContext.getString(
                R.string.formatted_currency_symbol_amount,
                symbol,
                amount
            )
            currencyCode.isBlank() -> amount
            else -> MyApplication.appContext.getString(
                R.string.formatted_currency_code_amount,
                currencyCode.trim(),
                amount
            )
        }
    }
}
