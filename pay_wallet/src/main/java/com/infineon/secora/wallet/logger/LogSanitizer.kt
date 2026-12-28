// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: LogSanitizer.kt removes secrets and cardholder data from a log message before it is written: passwords,
 * tokens (JWT/JWE strings and bearer headers), keys, e-mail addresses, encrypted card payloads, card numbers of 13 to 19
 * digits, the CVV and the card expiry date.
 **/
package com.infineon.secora.wallet.logger

/**
 * Redacts sensitive values in log messages. Every rule keeps the key or the shape of the value so that the log still
 * shows that the value was there.
 */
object LogSanitizer {

    private const val KEY_REDACTED = "$1: [REDACTED]"
    private const val VALUE_REDACTED = "\"[REDACTED]\""
    private const val CARD_NUMBER_REDACTED = "[CARD_NUMBER_REDACTED]"
    private const val MIN_PAN_DIGITS = 13
    private const val MAX_PAN_DIGITS = 19

    private val PASSWORD = Regex("(?i)(password|pwd|pass)\\s*[:=]\\s*[^\\s]+")
    private val TOKEN = Regex("(?i)(token|jwt|auth)\\s*[:=]\\s*[^\\s]+")
    private val SECRET = Regex("(?i)(key|secret)\\s*[:=]\\s*[^\\s]+")

    /**
     * Characters that join a digit run to a longer identifier. A card number is never glued to a letter, a digit, a
     * dash or an underscore, so a run touching one of them is part of an ID (for example a UUID) and stays readable.
     */
    private const val ID_CHAR = "[A-Za-z0-9_-]"

    /** Card number written as four groups of four digits (kept from the first version of the sanitizer). */
    private val GROUPED_PAN = Regex("(?<!$ID_CHAR)\\d{4}[\\s-]?\\d{4}[\\s-]?\\d{4}[\\s-]?\\d{4}(?!$ID_CHAR)")

    /** A run of 13 to 19 digits, with single spaces or dashes between the digits. */
    private val PAN_CANDIDATE = Regex("(?<!$ID_CHAR)\\d(?:[ -]?\\d){12,18}(?!$ID_CHAR)")

    /** A JWT, JWS or JWE in compact form (`eyJ...` parts separated by dots). */
    private val COMPACT_TOKEN = Regex("\\beyJ[A-Za-z0-9_-]{5,}(?:\\.[A-Za-z0-9_-]*){2,4}")

    /** The value of an `Authorization: Bearer ...` header. */
    private val BEARER = Regex("(?i)(bearer\\s+)[a-z0-9._~+/=-]+")

    /** An e-mail address. */
    private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")

    /** The start of a `key=value` or `"key":value` pair: the key (with optional quotes) and the separator. */
    private val KEY_START = Regex("(?<![a-z])\"?([a-z][a-z0-9_]*)\"?\\s*[:=]\\s*", RegexOption.IGNORE_CASE)

    /**
     * Keys, in lower case, whose value is removed from a log line: secrets, key material, encrypted card payloads,
     * personal data, the CVV and the card expiry date.
     */
    private val REDACTED_KEYS: Set<String> = setOf(
        // tokens, secrets and keys
        "idtoken", "accesstoken", "refreshtoken", "jwttoken", "jwt", "password", "passcode", "pin", "otp", "secret",
        "rgk", "privatekey", "encryptedoceprivatekey", "securekeywrapper", "protectedkeydata", "authenticationcode",
        "challenge", "cdcvmchallenge",
        // encrypted card payloads and secure element scripts
        "encrypteddata", "encryptedkey", "encdata", "encriskdatainfo", "sdscript", "generatescpkeyssdscript",
        "tlva6", "tag85", "tag86",
        // personal data
        "clientwalletaccountemailaddress", "emailaddress", "email",
        // the CVV
        "cvv", "cvv2", "cvc", "cvc2", "cardsecuritycode", "securitycode",
        // the card expiry date
        "expirationdate", "expirydate", "expiry", "expdate", "cardexp", "expirymonth", "expiryyear"
    )

    /**
     * Redacts sensitive values in [message].
     *
     * @param message The log message.
     * @return The message with secrets, card numbers, CVV and expiry dates replaced by `[REDACTED]` markers.
     */
    fun sanitize(message: String): String {
        return redactKeyedValues(
            message
                .replace(PASSWORD, KEY_REDACTED)
                .replace(TOKEN, KEY_REDACTED)
                .replace(SECRET, KEY_REDACTED)
                .replace(COMPACT_TOKEN, "[TOKEN_REDACTED]")
                .replace(BEARER, "$1[REDACTED]")
        )
            .replace(EMAIL, "[EMAIL_REDACTED]")
            .replace(GROUPED_PAN, CARD_NUMBER_REDACTED)
            .replace(PAN_CANDIDATE) { match ->
                if (isCardNumber(match.value)) CARD_NUMBER_REDACTED else match.value
            }
    }

    /**
     * Replaces the value of every `key=value` or `"key":value` pair whose key is in [REDACTED_KEYS] with
     * `"[REDACTED]"`. The value is a JSON string, object or array, or a word. Pairs inside a value that is kept are
     * still looked at.
     */
    private fun redactKeyedValues(message: String): String {
        val result = StringBuilder(message.length)
        var position = 0
        while (position < message.length) {
            val start = KEY_START.find(message, position)
            if (start == null) {
                result.append(message, position, message.length)
                break
            }
            result.append(message, position, start.range.last + 1)
            position = start.range.last + 1
            if (isRedactedKey(start.groupValues[1])) {
                result.append(VALUE_REDACTED)
                position = valueEnd(message, position)
            }
        }
        return result.toString()
    }

    /** A key is redacted when it, or its last part after an underscore (`SPSD_RGK`), is in [REDACTED_KEYS]. */
    private fun isRedactedKey(key: String): Boolean {
        val lower = key.lowercase()
        return lower in REDACTED_KEYS || lower.substringAfterLast('_') in REDACTED_KEYS
    }

    /**
     * Finds where the value that starts at [from] ends: after the closing quote, bracket or brace of a JSON string,
     * array or object, or at the next separator of a plain word.
     *
     * @return The index just after the value.
     */
    private fun valueEnd(message: String, from: Int): Int {
        if (from >= message.length) return from
        return when (val first = message[from]) {
            '"' -> message.indexOf('"', from + 1).let { if (it < 0) message.length else it + 1 }
            '{', '[' -> closingIndex(message, from, first)
            else -> {
                var end = from
                while (end < message.length && message[end] !in WORD_END) end++
                end
            }
        }
    }

    /** Finds the bracket or brace that closes the one at [from], or the end of the message when it is not closed. */
    private fun closingIndex(message: String, from: Int, open: Char): Int {
        val close = if (open == '{') '}' else ']'
        var depth = 0
        for (i in from until message.length) {
            when (message[i]) {
                open -> depth++
                close -> if (--depth == 0) return i + 1
            }
        }
        return message.length
    }

    /** Characters that end a plain (unquoted) value. */
    private val WORD_END = charArrayOf(' ', '\t', '\r', '\n', ',', '}', ']')

    /**
     * Tells whether a run of digits looks like a card number: 13 to 19 digits that pass the Luhn check. The check keeps
     * timestamps, counters and identifiers of the same length readable in the log.
     */
    private fun isCardNumber(candidate: String): Boolean {
        val digits = candidate.filter { it.isDigit() }
        if (digits.length !in MIN_PAN_DIGITS..MAX_PAN_DIGITS) return false
        var sum = 0
        var doubleIt = false
        for (i in digits.indices.reversed()) {
            var d = digits[i] - '0'
            if (doubleIt) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
            doubleIt = !doubleIt
        }
        return sum % 10 == 0
    }
}
