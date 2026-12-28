// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet.watch

/**
 * 协议 V1.4 §4.5：手表/App 侧弱 PIN（与固件规则对齐的最低集）。
 */
object WatchPinWeakCheck {

  private val fourDigits = Regex("^\\d{4}$")

  @JvmStatic
  fun isWeak(pin: String): Boolean {
        if (!pin.matches(fourDigits)) {
            return true
        }
        if (pin.all { it == pin[0] }) {
            return true
        }
        val digits = pin.map { it.digitToInt() }
        val ascending = (0..2).all { digits[it + 1] - digits[it] == 1 }
        val descending = (0..2).all { digits[it] - digits[it + 1] == 1 }
        return ascending || descending
    }
}