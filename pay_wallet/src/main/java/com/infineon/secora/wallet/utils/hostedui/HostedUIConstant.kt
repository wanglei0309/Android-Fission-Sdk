// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT
package com.infineon.secora.wallet.utils.hostedui

/**
 * Description: HostedUIConstant.kt declares the constants used while creating the hosted UI ScreenConfiguration:
 * the colors used by HostedUIColorFactory and the title of the error prompt.
 **/
enum class HostedUIConstant(val value: String) {
    ERROR_PROMPT_TITLE("SECORA™ Wallet"),
    WHITE_COLOR_CODE("#FFFFFF"),
    BASE_BLACK_HEX("#1D1D1D"),
    ENGINEERING_100_HEX("#F7F7F7"),
    ENGINEERING_400_HEX("#8D8786"),
    OCEAN_500_HEX("#0A8276"),
    RED_500_HEX("#CD002F")
}
