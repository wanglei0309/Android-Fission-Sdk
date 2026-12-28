// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: ForgotPasswordFragment.kt manages user to  new password  creation/validation along with verification code validation.
 *
 **/
package com.infineon.secora.wallet.ui.fragment

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.navigation.fragment.findNavController
import com.infineon.secora.wallet.R
import com.infineon.secora.wallet.databinding.FragmentConfirmResetPasswordBinding
import com.infineon.secora.wallet.oidc.CognitoSignInFlowCoordinator
import com.infineon.secora.wallet.oidc.OIDCFLowHelper.validateInput
import com.infineon.secora.wallet.ui.home.MainActivity
import com.infineon.secora.wallet.utils.constants.BundleKey
import com.infineon.secora.wallet.utils.helper.PasswordVisibilityHelper

class ConfirmPasswordFragment : BaseFragment() {
    private lateinit var binding: FragmentConfirmResetPasswordBinding
    private lateinit var activity: MainActivity
    private lateinit var userName: String
    private lateinit var verificationCode: String

    /**
     * onCreateView method is used to inflate the layout for this fragment
     *
     * @param inflater
     * @param container
     * @param savedInstanceState
     * @return
     */
    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        // Inflate the layout for this fragment
        binding = FragmentConfirmResetPasswordBinding.inflate(inflater, container, false)
        activity = (requireActivity() as MainActivity)

        activity.binding.toolbar.profileIcon.visibility = View.GONE
        activity.supportActionBar?.setDisplayHomeAsUpEnabled(true)
        userName = arguments?.getString(BundleKey.USERNAME).toString()
        verificationCode = arguments?.getString(BundleKey.VERIFICATION_CODE).toString()

        dismissKeyboardOnTap(requireActivity(), binding.root)
        initListeners()
        return binding.root
    }

    /**
     *  onViewCreated method is used to initialize the views for this fragment
     *
     * @param view
     * @param savedInstanceState
     */
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        activity.binding.toolbar.profileIcon.visibility = View.GONE
    }

    /**
     * Sets up the click listeners of the screen. The eye icons toggle password visibility, and the confirm button
     * validates the two passwords and starts the password reset.
     */
    private fun initListeners() {

        binding.ivResetToggleEye.setOnClickListener {
            handleResetPasswordVisibilityToggle()
        }
        binding.ivRepeatResetToggleEye.setOnClickListener {
            handleRepeatResetPasswordVisibilityToggle()
        }

        binding.btnConfirmReset.setOnClickListener {

            val password = binding.etNewPassword.text.toString()
            val repeatPassword = binding.etRepeatNewPassword.text.toString()
            if (!validateInput(
                    requireContext(),
                    password,
                    repeatPassword,
                    binding.etNewPassword,
                    binding.etRepeatNewPassword
                )
            ) {
                return@setOnClickListener
            }

            resetPasswordConfirmationFlow()
        }
    }

    /**
     * Toggles visibility of the reset password field and updates
     * the visibility icon while preserving the cursor position.
     */
    private fun handleResetPasswordVisibilityToggle() {
        PasswordVisibilityHelper.toggle(binding.etNewPassword, binding.ivResetToggleEye)
    }

    /**
     * Toggles visibility of the reset password field and updates
     * the visibility icon while preserving the cursor position.
     */
    private fun handleRepeatResetPasswordVisibilityToggle() {
        PasswordVisibilityHelper.toggle(binding.etRepeatNewPassword, binding.ivRepeatResetToggleEye)
    }

    /**
     * Completes the password reset operation using the verification
     * code and newly supplied password.
     */
    private fun resetPasswordConfirmationFlow() {
        activity.showLoading(true, getString(R.string.text_please_wait))
        val newPassword = binding.etNewPassword.text.toString()
        CognitoSignInFlowCoordinator.confirmResetPassword(requireContext(),
            userName, newPassword, verificationCode, {
                activity.runOnUiThread {

                    activity.showLoading(false, "")
                    statusDialog(requireActivity(), getString(R.string.password_reset_success_popup_text))
                    findNavController().navigate(
                        R.id.loginFragment
                    )
                }
            },
            { errorMessage ->
                activity.runOnUiThread {
                    activity.showLoading(false, "")
                    statusDialog(requireActivity(), errorMessage)
                }
            })
    }

}