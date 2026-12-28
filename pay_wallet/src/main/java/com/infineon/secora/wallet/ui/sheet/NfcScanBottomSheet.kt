// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: NfcScanBottomSheet is bottom sheet ui, which used during NFC processing.
 **/
package com.infineon.secora.wallet.ui.sheet

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.google.android.material.R
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.infineon.secora.wallet.databinding.SheetDevicesNfcScanBinding
import com.infineon.secora.wallet.utils.helper.ScreenCaptureProtection

class NfcScanBottomSheet : BottomSheetDialogFragment() {

    private var _binding: SheetDevicesNfcScanBinding? = null
    private val binding get() = _binding!!

    var isProgrammaticDismiss = false
    var onCancelClick: (() -> Unit)? = null

    /**
     * Inflates the NFC scan bottom sheet layout and keeps its view binding.
     *
     * @param inflater The layout inflater used to inflate views in this fragment.
     * @param container The parent view that the fragment's UI should attach to.
     * @param savedInstanceState The saved instance state, if available.
     * @return The root view of the sheet.
     */
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = SheetDevicesNfcScanBinding.inflate(inflater, container, false)
        return binding.root
    }

    /** Wires the cancel button to invoke [onCancelClick] and dismiss the sheet. */
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {

        binding.btnCancel.setOnClickListener {
            onCancelClick?.invoke()
            dismiss()
        }
    }

    /** Clears the view binding to avoid leaking the destroyed view. */
    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    /**
     * Applies screen-capture protection to the sheet window and styles the bottom sheet with side margins
     * and a transparent background.
     */
    override fun onStart() {
        super.onStart()
        dialog?.window?.let { ScreenCaptureProtection.applyToWindow(it) }

        val bottomSheet =
            dialog?.findViewById<View>(
                R.id.design_bottom_sheet
            )

        bottomSheet?.post {
            val layoutParams =
                bottomSheet.layoutParams as ViewGroup.MarginLayoutParams

            layoutParams.marginStart = 32
            layoutParams.marginEnd = 32
            layoutParams.bottomMargin = 0

            bottomSheet.layoutParams = layoutParams
            bottomSheet.setBackgroundResource(android.R.color.transparent)
        }
    }
}