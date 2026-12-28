// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT
package com.infineon.secora.wallet.utils.hostedui

import androidx.core.graphics.toColorInt
import com.infineon.secora.wallet.client.data.models.capturecard.ColorConfig

/**
 * Description: HostedUIColorFactory.kt builds the hosted UI (Add Card screen) [ColorConfig] that the app sends with
 * setScreenConfiguration.
 * The colors are the same for every language; only the texts depend on [HostedUILanguage].
 **/
object HostedUIColorFactory {

    /**
     * Builds the [ColorConfig] sent when the Add Card screen is configured.
     *
     * Each value is one `hostedUI…` color of [ColorConfig]; change one to restyle that part of the screen.
     */
    fun colorConfig(): ColorConfig {
        val ocean = HostedUIConstant.OCEAN_500_HEX.value.toColorInt()
        val white = HostedUIConstant.WHITE_COLOR_CODE.value.toColorInt()
        val background = HostedUIConstant.ENGINEERING_100_HEX.value.toColorInt()
        val gray = HostedUIConstant.ENGINEERING_400_HEX.value.toColorInt()

        return ColorConfig(
            hostedUITextfieldBorderColor = gray,
            hostedUITextfieldPlaceholderColor = gray,
            hostedUIInputfieldLabelColor = HostedUIConstant.BASE_BLACK_HEX.value.toColorInt(),
            hostedUIErrorColor = HostedUIConstant.RED_500_HEX.value.toColorInt(),
            hostedUIBackgroundColor = background,
            hostedUIPrimaryBtnColor = ocean,
            hostedUIPrimaryBtnFontColor = white,
            hostedUIPrimaryBtnBorderColor = ocean,
            hostedUISecondaryBtnColor = white,
            hostedUISecondaryBtnFontColor = ocean,
            hostedUISecondaryBtnBorderColor = ocean
        )
    }
}
