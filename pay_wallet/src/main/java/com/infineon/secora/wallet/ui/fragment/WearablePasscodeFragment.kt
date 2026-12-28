// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: WearablePasscodeFragment.kt is the screen for every step of the wearable payment passcode flows
 * (setup, verify and change). It renders the same layout for all steps, reads the step from its arguments and either
 * moves on to the next step or sends the command to the secure element through CdcvmApi.
 **/
package com.infineon.secora.wallet.ui.fragment

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.infineon.secora.wallet.R
import com.infineon.secora.wallet.PayCardProtocol
import com.infineon.secora.wallet.cdcvm.CdcvmApi
import com.infineon.secora.wallet.watch.WatchPinBleSync
import com.infineon.secora.wallet.watch.WatchPinSyncStore
import com.infineon.secora.wallet.cdcvm.CdcvmOutcome
import com.infineon.secora.wallet.cdcvm.CdcvmUnlockSession
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import com.infineon.secora.wallet.databinding.DialogCommonMessageBinding
import com.infineon.secora.wallet.databinding.FragmentWearablePasscodeBinding
import com.infineon.secora.wallet.logger.ApplicationLogger
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import com.infineon.secora.wallet.ui.home.MainActivity
import com.infineon.secora.wallet.ui.widget.AsteriskPasswordTransformationMethod
import com.infineon.secora.wallet.utils.helper.UIHelper
import com.infineon.secora.wallet.utils.helper.showSecure
import com.infineon.secora.wearable.cdcvm.PasscodePolicy
import kotlinx.coroutines.launch

/**
 * Every step of the wearable payment passcode flows: UC-01 setup, UC-02 verify and UC-07 change.
 *
 * The step is passed in [ARG_STEP]. All six steps render the same screen, so one fragment drives
 * them and [WearablePasscodeStep] supplies the copy and decides what submitting does. Steps that
 * only gather input keep what has been entered in [PasscodeFlowStore] (memory only, never in the
 * arguments or saved state) and navigate to the next step; steps that talk to the secure element
 * call [CdcvmApi] and translate the [CdcvmOutcome].
 *
 * Navigate to it with [argsFor]:
 * ```
 * findNavController().navigate(
 *     R.id.wearablePasscodeFragment,
 *     WearablePasscodeFragment.argsFor(WearablePasscodeStep.VERIFY)
 * )
 * ```
 */
class WearablePasscodeFragment : BaseFragment() {

    companion object {
        /** Which [WearablePasscodeStep] to render. */
        const val ARG_STEP: String = "wearablePasscodeStep"

        const val ARG_NAVIGATE_TO_SETTINGS: String = "wearableNavigationToSettings"

        /**
         * Builds the arguments for a step. Passcodes never go into the arguments; the flow keeps them in
         * [PasscodeFlowStore].
         *
         * @param step Step to render.
         * @param navigateToSettings True to open the wearable settings when the flow ends.
         */
        fun argsFor(
            step: WearablePasscodeStep,
            navigateToSettings: Boolean = false,
        ): Bundle = Bundle().apply {
            putString(ARG_STEP, step.name)
            putBoolean(ARG_NAVIGATE_TO_SETTINGS, navigateToSettings)
        }

        /** Steps that start a flow: entering one drops any passcode left from an earlier flow. */
        private val FIRST_STEPS = setOf(
            WearablePasscodeStep.SETUP,
            WearablePasscodeStep.VERIFY,
            WearablePasscodeStep.CHANGE_CURRENT
        )
    }

    private val logger: ApplicationLogger = getApplicationLogger(this::class.java.simpleName)
    private lateinit var binding: FragmentWearablePasscodeBinding
    private lateinit var activity: MainActivity

    private val step: WearablePasscodeStep by lazy {
        arguments?.getString(ARG_STEP)
            ?.let { runCatching { WearablePasscodeStep.valueOf(it) }.getOrNull() }
            ?: WearablePasscodeStep.VERIFY
    }

    private val pendingPasscode: String? get() = PasscodeFlowStore.pendingPasscode
    private val currentPasscode: String? get() = PasscodeFlowStore.currentPasscode
    private val navigateToSettings: Boolean? by lazy { arguments?.getBoolean(ARG_NAVIGATE_TO_SETTINGS) }

    /** Guards against a second submit while an APDU exchange is still running. */
    private var submitting = false

    /**
     * Starts a new flow with no passcode left from an earlier one when this is the first step.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && step in FIRST_STEPS) {
            PasscodeFlowStore.clear()
        }
    }

    /**
     * Drops the passcodes of the flow when its first step is left, for example with the back button.
     */
    override fun onDestroy() {
        if (isRemoving && step in FIRST_STEPS) {
            PasscodeFlowStore.clear()
        }
        super.onDestroy()
    }

    /**
     * Tells whether a later step has the passcodes entered on the earlier screens. They are kept in memory only, so
     * they are gone after the app process was restarted.
     */
    private fun hasEarlierPasscodes(): Boolean = when (step) {
        WearablePasscodeStep.CONFIRM_SETUP -> pendingPasscode != null
        WearablePasscodeStep.CHANGE_NEW -> currentPasscode != null
        WearablePasscodeStep.CHANGE_CONFIRM -> pendingPasscode != null && currentPasscode != null
        else -> true
    }

    /**
     * Inflates the passcode screen, sets the title, message and button text for the current step, and configures
     * the masked, paste-disabled digit boxes and the submit action.
     *
     * @param inflater The layout inflater used to inflate views in this fragment.
     * @param container The parent view that the fragment's UI should attach to.
     * @param savedInstanceState The saved instance state, if available.
     * @return The root view of the inflated layout.
     */
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = FragmentWearablePasscodeBinding.inflate(inflater, container, false)
        activity = requireActivity() as MainActivity

        binding.tvTitle.text = getString(step.titleRes)
        binding.tvMessage.text = getString(step.messageRes)
        binding.btnPasscode.text = getString(step.actionRes)

        maskDigits()
        UIHelper.setupOtpBoxes(digitBoxes())
        UIHelper.disablePasteOnInputs(requireContext(), *digitBoxes().toTypedArray())
        binding.btnPasscode.setOnClickListener { onSubmit() }
        dismissKeyboardOnTap(requireActivity(), binding.root)
        return binding.root
    }

    /**
     * Pads the screen by the system bars and by the on-screen keyboard, so the keyboard pushes the content and the
     * button up instead of covering them. This replaces the `adjustResize` soft input mode, which is deprecated.
     */
    private fun applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { rootView, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val keyboard = insets.getInsets(WindowInsetsCompat.Type.ime())
            rootView.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, keyboard.bottom))
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.requestApplyInsets(binding.root)
    }

    /**
     * Initializes the passcode screen and configures back navigation for steps
     * that require clearing the passcode when navigating to the previous screen.
     */
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        applyWindowInsets()
        clearDigits()

        if (!hasEarlierPasscodes()) {
            // The passcodes of the earlier screens are gone (app restarted): never confirm or change without them.
            logger.debug("Passcode flow restarted: earlier passcodes are no longer available for $step")
            showToast(getString(R.string.wearable_passcode_start_again))
            exitFlow()
            return
        }

        val hasPreviousStep = when (step) {
            WearablePasscodeStep.CONFIRM_SETUP,
            WearablePasscodeStep.CHANGE_NEW,
            WearablePasscodeStep.CHANGE_CONFIRM -> true
            else -> false
        }

        if (hasPreviousStep) {
            requireActivity().onBackPressedDispatcher.addCallback(
                viewLifecycleOwner,
                object : OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() {
                        val navController = findNavController()
                        navController.previousBackStackEntry
                            ?.savedStateHandle
                            ?.set("clear_passcode", true)
                        navController.popBackStack()
                    }
                }
            )
        }
    }

    /**
     * Configures the toolbar title, profile icon visibility, and back navigation for the passcode screen.
     */
    private fun setupToolbar() {
        activity.supportActionBar?.setDisplayHomeAsUpEnabled(true)
        if (step == WearablePasscodeStep.VERIFY) {
            activity.setToolbarTitle(getString(step.titleRes))
            activity.binding.toolbar.profileIcon.visibility = View.GONE
        } else {
            activity.setToolbarTitle(getString(R.string.wearable_passcode_toolbar))
        }
    }

    /**
     * Configures the toolbar and checks whether the passcode should be cleared after returning to this screen.
     * Removes the saved state flag and clears the entered digits when required.
     */
    override fun onResume() {
        super.onResume()
        activity.binding.cardView.visibility = View.GONE
        setupToolbar()
        val navController = findNavController()
        val savedStateHandle = navController.currentBackStackEntry?.savedStateHandle
        val shouldClear = savedStateHandle?.get<Boolean>("clear_passcode") == true

        if (shouldClear) {
            savedStateHandle.remove<Boolean>("clear_passcode")
            clearDigits()
        }
    }

    /** Shows the main activity's card view again, which [onResume] hides while the passcode screen is visible. */
    override fun onPause() {
        super.onPause()
        activity.binding.cardView.visibility = View.VISIBLE
    }

    /**
     * Returns the four passcode digit input boxes.
     *
     * @return The digit boxes in display order.
     */
    private fun digitBoxes() =
        listOf(binding.etBox1, binding.etBox2, binding.etBox3, binding.etBox4)

    /**
     * Masks the digit boxes so that the entered digits are shown as asterisks.
     */
    private fun maskDigits() {
        digitBoxes().forEach { it.transformationMethod = AsteriskPasswordTransformationMethod() }
    }

    /**
     * Joins the text of the digit boxes into one string.
     *
     * @return The entered passcode.
     */
    private fun enteredPasscode(): String =
        digitBoxes().joinToString("") { it.text.toString().trim() }

    /**
     * Validates the input, then either advances the flow or sends the command for this step.
     */
    private fun onSubmit() {
        if (submitting) {
            return
        }
        clearError()
        val passcode = enteredPasscode()

        if (passcode.length != PASSCODE_DIGITS) {
            showError(getString(R.string.wearable_passcode_incomplete))
            return
        }

        // A passcode that will be provisioned has to satisfy the policy. Checking here keeps the
        // weak-passcode case off the secure element entirely.
        if (step.collectsNewPasscode && !PasscodePolicy.isValid(passcode)) {
            showError(getString(R.string.wearable_passcode_weak))
            clearDigits()
            return
        }

        // Confirm steps must match what was entered on the previous screen.
        if (!step.collectsNewPasscode && pendingPasscode != null && passcode != pendingPasscode) {
            showToast(getString(R.string.wearable_passcode_mismatch))
            clearDigits()
            return
        }

        // The new passcode must be different from the current one.
        if (step == WearablePasscodeStep.CHANGE_NEW && passcode == currentPasscode) {
            showToast(getString(R.string.wearable_passcode_same_as_old))
            clearDigits()
            return
        }

        if (step.sendsCommand) {
            sendCommand(passcode)
        } else {
            advance(passcode)
        }
    }

    /**
     * Moves to the next input step, keeping what has been entered in [PasscodeFlowStore].
     */
    private fun advance(passcode: String) {
        val nextStep = when (step) {
            WearablePasscodeStep.SETUP -> {
                PasscodeFlowStore.setPendingPasscode(passcode)
                WearablePasscodeStep.CONFIRM_SETUP
            }

            WearablePasscodeStep.CHANGE_CURRENT -> {
                PasscodeFlowStore.setCurrentPasscode(passcode)
                WearablePasscodeStep.CHANGE_NEW
            }

            WearablePasscodeStep.CHANGE_NEW -> {
                PasscodeFlowStore.setPendingPasscode(passcode)
                WearablePasscodeStep.CHANGE_CONFIRM
            }

            else -> {
                logger.debug("No next step defined for $step")
                return
            }
        }
        findNavController().navigate(R.id.wearablePasscodeFragment, argsFor(nextStep))
    }

    /**
     * Runs the secure-element command for this step and reports the outcome.
     *
     * BLE is ensured first, because every one of these commands needs a connected wearable.
     */
    private fun sendCommand(passcode: String) {
        ensureBleConnectedThenRun(
            onConnected = {
                submitting = true
                setBusy(true)
                lifecycleScope.launch {
                    logger.debug("sendCommand: step=$step")
                    val outcome = when (step) {
                        WearablePasscodeStep.CONFIRM_SETUP ->
                            CdcvmApi.setupPasscode(requireContext(), passcode)

                        WearablePasscodeStep.VERIFY ->
                              CdcvmApi.verifyPasscode(requireContext(), passcode)

                        WearablePasscodeStep.CHANGE_CURRENT ->
                            CdcvmApi.verifyPasscode(requireContext(), passcode)

                        WearablePasscodeStep.CHANGE_CONFIRM ->
                            CdcvmApi.changePasscode(
                                requireContext(),
                                currentPasscode.orEmpty(),
                                passcode
                            )

                        else -> CdcvmOutcome.Failed("unsupported step $step")
                    }
                    submitting = false
                    val isFinalSuccess = outcome is CdcvmOutcome.Success && step != WearablePasscodeStep.CHANGE_CURRENT
                    if (!isFinalSuccess) {
                        setBusy(false)
                    }
                    handleOutcome(outcome, passcode)
                }
            },
            onCancelled = {
                submitting = false
                setBusy(false)
            }
        )
    }

    /**
     * Turns an outcome into either a success exit or an inline error the user can act on.
     */
    private fun handleOutcome(outcome: CdcvmOutcome, passcode: String) {
        logger.debug("CDCVM $step: ${outcome.describe()}")
        when (outcome) {
            is CdcvmOutcome.Success -> {
                if (step == WearablePasscodeStep.CHANGE_CURRENT) {
                    advance(passcode)
                } else {
                    if (step == WearablePasscodeStep.CONFIRM_SETUP || step == WearablePasscodeStep.CHANGE_CONFIRM) {
                        val appCtx = requireContext().applicationContext
                        WatchPinSyncStore.save(appCtx, passcode)
                        PayCardProtocol.onAppPinSet(passcode)
                        WatchPinBleSync.scheduleSyncAfterConnect(appCtx)
                    }
                    // Only an explicit Unlock counts as unlocked on this phone; setup and change do not.
                    if (step == WearablePasscodeStep.VERIFY) {
                        CdcvmApi.activeDeviceId()?.let { CdcvmUnlockSession.markUnlocked(it) }
                    }
                    hideKeyboard(binding.root)
                    statusDialog(requireContext(), getString(successMessageRes())) {
                        exitFlow()
                    }
                }
            }

            is CdcvmOutcome.WrongPasscode -> {
                clearDigits()
                if (outcome.remainingRetries == 0) {
                    setDeviceBlockedState()
                    return
                }
                showToast(
                    if (outcome.remainingRetries > 0) {
                        getString(R.string.wearable_passcode_wrong, outcome.remainingRetries)
                    } else {
                        getString(R.string.wearable_passcode_wrong_generic)
                    }
                )
            }

            CdcvmOutcome.Blocked -> {
                clearDigits()
                setDeviceBlockedState()
            }

            CdcvmOutcome.NotProvisioned -> {
                showError(getString(R.string.wearable_passcode_not_provisioned))
            }

            CdcvmOutcome.OffBody -> {
                // Keep the typed digits: nothing was sent to the wearable, so the user only has to
                // put it on and press again.
                showError(getString(R.string.wearable_off_body_verify_blocked))
            }

            is CdcvmOutcome.NotConnected -> {
                showError(getString(R.string.wearable_passcode_not_connected))
            }

            is CdcvmOutcome.PolicyRejected -> {
                showError(getString(R.string.wearable_passcode_weak))
                clearDigits()
            }

            CdcvmOutcome.CredentialMismatch, is CdcvmOutcome.Failed -> {
                showError(getString(R.string.wearable_passcode_failed))
                clearDigits()
            }
        }
    }

    /**
     * Marks the active device as blocked in local storage and shows a dialog saying the device is locked. Tapping OK
     * returns to the card list.
     */
    private fun setDeviceBlockedState() {
        val seId = CdcvmApi.activeDeviceId()
        if (seId != null) {
            StorageRepository.saveBoolean(PreferenceKey.deviceBlockedSetKey(seId), true)
        }
        val dialogBinding = DialogCommonMessageBinding.inflate(layoutInflater)
        val dialog = Dialog(requireContext())
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(dialogBinding.root)
        dialog.setCancelable(false)
        dialogBinding.txtCancel.visibility = View.GONE

        dialogBinding.txtTitle.text = getString(R.string.dialog_title)
        dialogBinding.txtMessage.text = getString(R.string.wearable_clear_device_locked)
        dialogBinding.txtOK.setOnClickListener {
            dialog.dismiss()
            if (!findNavController().popBackStack(R.id.cardListFragment, false)) {
                findNavController().popBackStack()
            }
        }
        dialog.showSecure()

    }

    /**
     * Picks the success message for the current step.
     *
     * @return The string resource ID of the success message.
     */
    private fun successMessageRes(): Int = when (step) {
        WearablePasscodeStep.CONFIRM_SETUP -> R.string.wearable_passcode_setup_success
        WearablePasscodeStep.VERIFY -> R.string.wearable_passcode_verify_success
        else -> R.string.wearable_passcode_change_success
    }

    /**
     * Leaves the passcode flow once a step succeeded, returning to whatever launched it.
     */
    private fun exitFlow() {
        PasscodeFlowStore.clear()
        hideKeyboard(binding.root)
        if (navigateToSettings == true) {
            findNavController().navigate(R.id.wearableSettingFragment)
            return
        }
        if (step == WearablePasscodeStep.CONFIRM_SETUP) {
            if (!findNavController().popBackStack(R.id.cardListFragment, false)) {
                findNavController().popBackStack()
            }
            return
        }
        if (!findNavController().popBackStack(R.id.cardListFragment, false)) {
            findNavController().popBackStack()
        }
    }

    /**
     * Enables or disables the action button and shows or hides the loading indicator.
     *
     * @param busy true while a passcode command is in progress.
     */
    private fun setBusy(busy: Boolean) {
        binding.btnPasscode.isEnabled = !busy
        activity.showLoading(busy, getString(R.string.wearable_passcode_in_progress))
    }

    /**
     * Shows an error message below the digit boxes.
     *
     * @param message The error text to show.
     */
    private fun showError(message: String) {
        binding.tvError.text = message
        binding.tvError.visibility = View.VISIBLE
    }

    /**
     * Hides the error message below the digit boxes.
     */
    private fun clearError() {
        binding.tvError.visibility = View.INVISIBLE
    }

    /**
     * Clears all digit boxes, shows the keyboard and puts the focus on the first box.
     */
    private fun clearDigits() {
        digitBoxes().forEach { it.text?.clear() }
        UIHelper.showKeyboard(requireContext(), binding.etBox1)
        binding.etBox1.requestFocus()
    }
}

/** Number of digits in a wearable payment passcode. */
private const val PASSCODE_DIGITS = 4
