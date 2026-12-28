// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: PasswordVisibilityHelper.kt shows or hides the text of a password field and switches the eye icon
 * next to it. The login, registration and reset-password screens all use it, so the icons and the behaviour are the
 * same on every screen.
 **/
package com.infineon.secora.wallet.utils.helper

import android.text.method.HideReturnsTransformationMethod
import android.text.method.PasswordTransformationMethod
import android.widget.EditText
import android.widget.ImageView
import com.infineon.secora.wallet.R

/**
 * Helper for the show/hide-password eye icon.
 */
object PasswordVisibilityHelper {

    /**
     * Flips a password field between hidden and visible text, sets the matching icon (`eye_open` while the text is
     * hidden, `eye_slash` while it is shown) and keeps the cursor at the end of the text.
     *
     * The current state is read from the field itself, so two fields on one screen never share a flag.
     *
     * @param editText The password field.
     * @param icon The eye icon next to the field.
     * @return `true` when the text is visible after the toggle.
     */
    fun toggle(editText: EditText, icon: ImageView): Boolean {
        val show = editText.transformationMethod is PasswordTransformationMethod
        editText.transformationMethod =
            if (show) HideReturnsTransformationMethod.getInstance() else PasswordTransformationMethod.getInstance()
        icon.setImageResource(if (show) R.drawable.eye_slash else R.drawable.eye_open)
        editText.setSelection(editText.text?.length ?: 0)
        return show
    }
}
