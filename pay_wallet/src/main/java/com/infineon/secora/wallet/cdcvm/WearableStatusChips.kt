// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: WearableStatusChips.kt renders the shared on-body and payment status chips from a WearableStatus on
 * the card list, device detail and wearable settings screens.
 **/
package com.infineon.secora.wallet.cdcvm

import android.content.res.ColorStateList
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import com.infineon.secora.wallet.R
import com.infineon.secora.wallet.databinding.ViewWearableStatusChipsBinding

/**
 * Renders the shared on-body and payment status tabs from a [WearableStatus].
 *
 * Wrap the include's binding once (`WearableStatusChips(binding.statusChips)`) and call [render] for
 * every [WearableStatus] the monitor produces.
 * - Body: "On body" (when connected & on body) / "Off body" (when disconnected / BLE off / off body).
 * - Payment: "Payment unlocked" (when connected & verified) / "Payment locked" (when locked / not verified).
 */
class WearableStatusChips(private val binding: ViewWearableStatusChipsBinding) {

    /** Applies [status] to the status chips. */
    fun render(status: WearableStatus) {
        val onBody = status.connected && status.presence == BodyPresenceTracker.Presence.ON_BODY
        setTab(
            chipLayout = binding.layoutChipBody,
            iconView = binding.imgChipBody,
            textView = binding.tvChipBody,
            active = onBody,
            labelRes = if (onBody) R.string.wearable_chip_body_on else R.string.wearable_chip_body_off,
            iconRes = R.drawable.ic_wearable_chip,
            activeColorRes = R.color.light_black
        )

        val unlocked = status.connected && status.verified
        setTab(
            chipLayout = binding.layoutChipPayment,
            iconView = binding.imgChipPayment,
            textView = binding.tvChipPayment,
            active = unlocked,
            labelRes = if (unlocked) {
                R.string.wearable_chip_payment_unlocked
            } else {
                R.string.wearable_chip_payment_locked
            },
            iconRes = if (unlocked) R.drawable.ic_wearable_lock_open else R.drawable.ic_wearable_lock_closed,
            activeColorRes = R.color.light_black
        )
    }

    /** Shows or hides the whole pill row (e.g. hidden for NFC devices). */
    fun setVisible(visible: Boolean) {
        binding.root.isVisible = visible
    }

    /** The status row root. */
    val root: View get() = binding.root

    /**
     * Styles one status chip: label, icon and colour for the active or inactive state.
     *
     * @param chipLayout Chip container (background is cleared).
     * @param iconView ImageView showing the chip icon.
     * @param textView TextView showing the chip label.
     * @param active Whether the chip is in its active state.
     * @param labelRes String resource for the label.
     * @param iconRes Drawable resource for the icon.
     * @param activeColorRes Colour used for text and icon when [active] is true.
     */
    private fun setTab(
        chipLayout: View,
        iconView: ImageView,
        textView: TextView,
        active: Boolean,
        labelRes: Int,
        iconRes: Int,
        activeColorRes: Int = R.color.light_black
    ) {
        chipLayout.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        textView.setText(labelRes)
        val color = ContextCompat.getColor(
            textView.context,
            if (active) activeColorRes else R.color.statusChipInactiveLight
        )
        textView.setTextColor(color)
        iconView.setImageResource(iconRes)
        ImageViewCompat.setImageTintList(iconView, ColorStateList.valueOf(color))
    }
}
