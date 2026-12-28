// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: ScreenCaptureProtection.kt applies or clears screen-capture protection on app
 * activity and dialog windows. It sets [WindowManager.LayoutParams.FLAG_SECURE] when
 * [BuildConfig.SCREEN_RECORDING] is disabled to block screenshots and screen recording,
 * and enables tapjacking protection on the window decor view.
 **/
package com.infineon.secora.wallet.utils.helper

import android.app.Activity
import android.app.Dialog
import android.view.Window
import android.view.WindowManager
import com.infineon.secora.wallet.BuildConfig

/**
 * ScreenCaptureProtection: Helper that applies or clears [WindowManager.LayoutParams.FLAG_SECURE]
 * based on [BuildConfig.SCREEN_RECORDING] and enables overlay (tapjacking) filtering.
 */
object ScreenCaptureProtection {

    /**
     * Applies or clears screen-capture protection on the host activity window.
     *
     * @param activity Host activity whose window is protected unless [BuildConfig.SCREEN_RECORDING] is enabled.
     */
    fun apply(activity: Activity) {
        val window = activity.window
        window.decorView.setFilterTouchesWhenObscured(true)
        if (!BuildConfig.SCREEN_RECORDING) {
            activity.getWindow().setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        } else {
            activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    /**
     * Applies or clears screen-capture protection on a dialog window before it is shown.
     *
     * @param dialog Dialog whose window receives [WindowManager.LayoutParams.FLAG_SECURE] unless screen recording is enabled.
     * @param keepWindowBackground When true the window keeps its own background. Use it for dialogs that have no panel
     * of their own (plain alerts, list dialogs, the nickname dialog); the default makes the window transparent for
     * dialogs that draw their own card.
     */
    fun applyToDialog(dialog: Dialog, keepWindowBackground: Boolean = false) {
        applyToWindow(dialog.window, transparentBackground = !keepWindowBackground)
    }

    /**
     * Sets or clears [WindowManager.LayoutParams.FLAG_SECURE] on [window] based on [BuildConfig.SCREEN_RECORDING],
     * and always filters touches when the window is obscured by another window (tapjacking defense).
     *
     * @param window Target window; no-op when `null`.
     * @param transparentBackground Whether the window background is made transparent.
     */
    fun applyToWindow(window: Window?, transparentBackground: Boolean = true) {
        if (window == null) return
        // Keep the explicit method call form so static analyzers can detect tapjacking protection.
        window.decorView.setFilterTouchesWhenObscured(true)
        if (transparentBackground) {
            window.setBackgroundDrawableResource(android.R.color.transparent)
        }
        if (!BuildConfig.SCREEN_RECORDING) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}

/**
 * Shows this dialog with [WindowManager.LayoutParams.FLAG_SECURE] applied when screen capture prevention is enabled.
 *
 * @param keepWindowBackground Pass true for dialogs without a panel of their own, so the window keeps its background.
 */
fun Dialog.showSecure(keepWindowBackground: Boolean = false) {
    ScreenCaptureProtection.applyToDialog(this, keepWindowBackground)
    show()
}
