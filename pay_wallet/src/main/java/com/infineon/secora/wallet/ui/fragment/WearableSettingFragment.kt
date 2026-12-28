// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: WearableSettingFragment.kt is the settings screen for the wearable device itself rather than for one
 * card. Depending on the cardholder verification state read from the secure element, it offers setting up, changing or
 * clearing the wearable payment passcode, and clearing the device together with its cards.
 **/
package com.infineon.secora.wallet.ui.fragment

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.os.Bundle
import android.util.Base64
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.bumptech.glide.Glide
import com.infineon.secora.wallet.R
import com.infineon.secora.wallet.cdcvm.CdcvmApi
import com.infineon.secora.wallet.cdcvm.WearableCvmSummary
import com.infineon.secora.wallet.cdcvm.WearableStatus
import com.infineon.secora.wallet.cdcvm.WearableStatusChips
import com.infineon.secora.wallet.cdcvm.WearableStatusMonitor
import com.infineon.secora.wallet.client.data.models.DeleteScriptBase
import com.infineon.secora.wallet.client.data.models.card.common.CardDetails
import com.infineon.secora.wallet.client.data.models.common.UpdateCardStatusResponse
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import com.infineon.secora.wallet.databinding.DialogCommonMessageBinding
import com.infineon.secora.wallet.databinding.FragmentWearableSettingBinding
import com.infineon.secora.wallet.domain.walletsdk.WalletRepository
import com.infineon.secora.wallet.domain.walletsdk.WalletSdkResult
import com.infineon.secora.wallet.domain.wearable.ble.BluetoothStateManager
import com.infineon.secora.wallet.domain.wearable.ble.BluetoothUiStateManager
import com.infineon.secora.wallet.logger.ApplicationLogger
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import com.infineon.secora.wallet.ui.home.MainActivity
import com.infineon.secora.wallet.utils.CommonResponse
import com.infineon.secora.wallet.utils.constants.Constants.DELETED_STATUS
import com.infineon.secora.wallet.utils.constants.Constants.NO_PENDING_TASK
import com.infineon.secora.wallet.utils.constants.Constants.TOKEN_IS_ALREADY_IN_DELETED_STATE
import com.infineon.secora.wallet.utils.helper.showSecure
import com.infineon.secora.wallet.watch.WatchPinSyncStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Wearable configuration: the settings that belong to the device rather than to a card.
 *
 * Card settings stay with [DeviceDetailFragment]. This screen owns the cardholder verification
 * method — setting, changing and clearing the wearable payment passcode.
 *
 * The rows shown depend on the CVM state read from the secure element, so a device without a
 * passcode offers setup while a provisioned one offers change and clear. State is re-read in
 * [onResume] so returning from a passcode flow reflects what just happened.
 */
class WearableSettingFragment : BaseFragment() {

    private val logger: ApplicationLogger = getApplicationLogger(this::class.java.simpleName)
    private lateinit var binding: FragmentWearableSettingBinding
    private lateinit var activity: MainActivity

    /** Shared status pills (Bluetooth / on-body / payment). */
    private lateinit var statusChips: WearableStatusChips
    private var wearableAppInstanceId: String? = null
    private var seId: String? = null
    private var cardListDetail: List<CardDetails> = ArrayList()
    private lateinit var selectedCardForDelete: CardDetails
    private var currentPosition: Int = 0
    /** Shared poller driving the pills and the passcode rows from the live CVM state. */
    private val statusMonitor = WearableStatusMonitor(onUpdate = ::onWearableStatus)
    companion object {
        var isCardDeletionInProgress: Boolean = false
    }

    /**
     * Inflates the wearable settings screen, loads the stored wearable id, SE id, name and image, wires the
     * setup-passcode, change-passcode and clear-device rows, and registers a back handler that pops the back stack.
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
        binding = FragmentWearableSettingBinding.inflate(inflater, container, false)
        activity = requireActivity() as MainActivity
        statusChips = WearableStatusChips(binding.statusChips)
        wearableAppInstanceId = StorageRepository.readString(PreferenceKey.PAYMENT_APP_INSTANCE_ID)
        seId = StorageRepository.readString(PreferenceKey.DEVICE_SE_ID)

        binding.deviceDetails.textDeviceName.text =
            StorageRepository.readString(PreferenceKey.DEVICE_NAME).ifBlank {
                getString(R.string.app_name)
            }

        binding.rowSetupPasscode.setOnClickListener {
            openPasscodeFlow(WearablePasscodeStep.SETUP)
        }

        binding.rowChangePasscode.setOnClickListener {
            onChangePasscodeClicked()
        }

        binding.btnForgotPin.setOnClickListener { confirmForgotPin() }

        binding.rowClearDevice.setOnClickListener {
            showWearableResetConfirmDialog { fetchCards(requireContext()) }
        }

        getWearableImage(
            StorageRepository.readString(PreferenceKey.DEVICE_IMAGE)
        )

        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner, object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    findNavController().popBackStack()
                }
            })

        return binding.root
    }

    /**
     *  getWearableImage(): method is used to get the wearable image and displayed using Glide library
     *
     * @param image
     */
    fun getWearableImage(image: String) {
        try {
            val imageBytes = Base64.decode(image, Base64.DEFAULT)
            Glide.with(requireContext()).load(imageBytes).into(binding.deviceDetails.cardImageView)
        } catch (e: IllegalArgumentException) {
            logger.noStackTraceLog("GetWearableImage ", e)
        }
    }

    /** Attaches the wearable status monitor to the view lifecycle and refreshes the Bluetooth header state. */
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        statusMonitor.attach(viewLifecycleOwner, requireContext())
        updateBluetoothIconState()
    }

    private val btStateListener: () -> Unit = {
        if (isAdded) {
            updateBluetoothIconState()
        }
    }

    /** Registers the Bluetooth state listener so the header icon follows connection changes while visible. */
    override fun onStart() {
        super.onStart()
        BluetoothUiStateManager.register(requireContext(), btStateListener)
    }

    /** Requests a fresh wearable status poll and refreshes the Bluetooth header state on return to the screen. */
    override fun onResume() {
        super.onResume()
        statusMonitor.requestPoll()
        updateBluetoothIconState()
    }

    /** Unregisters the Bluetooth state listener registered in [onStart]. */
    override fun onStop() {
        super.onStop()
        BluetoothUiStateManager.unregister(btStateListener)
    }

    private fun confirmForgotPin() {
        val target = seId?.trim().orEmpty()
        if (target.isEmpty() || target != CdcvmApi.activeDeviceId()) {
            showToast(getString(R.string.wearable_passcode_not_connected))
            return
        }
        val prompt = DialogCommonMessageBinding.inflate(layoutInflater)
        val dialog = Dialog(requireContext())
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(prompt.root)
        prompt.txtTitle.setText(R.string.wearable_forgot_passcode_link)
        prompt.txtMessage.setText(R.string.wearable_forgot_passcode_confirm)
        prompt.txtCancel.visibility = View.VISIBLE
        prompt.txtCancel.setText(R.string.cancel)
        prompt.txtCancel.setOnClickListener { dialog.dismiss() }
        prompt.txtOK.setText(R.string.wearable_forgot_passcode_reset)
        prompt.txtOK.setOnClickListener {
            dialog.dismiss()
            ensureBleConnectedThenRun(onConnected = {
                if (isResumed && view != null) resetForgottenPin(target)
            })
        }
        dialog.showSecure()
    }

    private fun resetForgottenPin(target: String) {
        val ctx = requireContext()
        if (!binding.btnForgotPin.isEnabled) return
        if (target != CdcvmApi.activeDeviceId() || !CdcvmApi.isReady() ||
            !BluetoothStateManager.isDeviceConnected(target, ctx)) {
            showToast(getString(R.string.wearable_passcode_not_connected))
            return
        }
        binding.btnForgotPin.isEnabled = false
        activity.showLoading(true, getString(R.string.wearable_passcode_in_progress))
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val result = CdcvmApi.resetWearable(ctx, deviceName = target, clearBackend = true)
                val backendFailed = CdcvmApi.isBackendClearFailure(result)
                if (result.isSuccess || backendFailed) WatchPinSyncStore.clear(ctx)
                if (target != CdcvmApi.activeDeviceId()) return@launch
                if (result.isSuccess) {
                    currentCvm = null
                    applyState(null)
                    binding.btnForgotPin.visibility = View.GONE
                }
                showToast(getString(when {
                    result.isSuccess -> R.string.wearable_forgot_passcode_success
                    backendFailed -> R.string.wearable_forgot_backend_failed
                    else -> R.string.wearable_forgot_passcode_failed
                }))
                statusMonitor.requestPoll()
            } finally {
                binding.btnForgotPin.isEnabled = true
                activity.showLoading(false, "")
            }
        }
    }

    /** Latest CVM summary from the status poll; read by the change-passcode row click. */
    private var currentCvm: WearableCvmSummary? = null

    /**
     * Renders the shared status pills and updates which passcode rows are offered from each polled
     * [status]. A disconnected/NFC device shows the "not connected" status line and hides the pills.
     */
    private fun onWearableStatus(status: WearableStatus) {
        statusChips.setVisible(!status.isNfc)
        statusChips.render(status)
        updateBluetoothIconState()
        if (status.isNfc) return
        currentCvm = status.cvm
        if (!status.connected) {
            return
        }
        applyState(status.cvm)
    }

    /**
     * Updates Bluetooth icon and connection status text in the header.
     * When disconnected, the status row is clickable to reconnect.
     */
    private fun updateBluetoothIconState() {
        if (!::binding.isInitialized) return
        val selectedSeId = StorageRepository.readString(PreferenceKey.DEVICE_SE_ID)
        bindConnectionStatus(
            icon = binding.deviceDetails.imgBluetooth,
            label = binding.deviceDetails.textConnectionStatus,
            row = binding.deviceDetails.layoutConnectionStatus,
            seId = selectedSeId,
            onReconnect = {
                statusMonitor.requestPoll()
                updateBluetoothIconState()
            }
        )
    }

    /** True while the reset success alert dialog is active. */
    private var isResetSuccessAlertShown = false

    /**
     * Shows or hides the passcode rows according to the cardholder verification state. Setup is shown when no
     * passcode is set up, otherwise change and clear are shown.
     *
     * @param cvm The CVM summary read from the wearable, or null if it is not available.
     */
    private fun applyState(cvm: WearableCvmSummary?) {
        val isSetupNeeded = cvm == null || cvm.needsPasscodeSetup

        binding.setupPasscodeCard.visibility = if (isSetupNeeded) View.VISIBLE else View.GONE
        binding.changePasscodeCard.visibility = if (isSetupNeeded) View.GONE else View.VISIBLE
        binding.btnForgotPin.visibility = if (cvm?.needsPasscodeSetup == true) View.GONE else View.VISIBLE
        binding.clearWearableCard.visibility = if (isSetupNeeded) View.GONE else View.VISIBLE

        if (isSetupNeeded) {
            applySetupPasscodeCardState(SetupPasscodeCardState.of(isResetSuccessAlertShown))
        }
    }

    /**
     * Shows the setup passcode card in the given look: the icon, the text and the start margin of the text.
     *
     * @param state The look to apply, see [SetupPasscodeCardState].
     */
    private fun applySetupPasscodeCardState(state: SetupPasscodeCardState) {
        if (!::binding.isInitialized) return
        binding.imgSetupPasscode.visibility = if (state.showIcon) View.VISIBLE else View.GONE
        binding.tvSetupPasscode.setText(state.textRes)
        (binding.tvSetupPasscode.layoutParams as? ViewGroup.MarginLayoutParams)?.apply {
            marginStart = resources.getDimensionPixelSize(state.marginStartRes)
        }
        binding.tvSetupPasscode.requestLayout()
    }

    /**
     * Handles a tap on the change-passcode row, using the latest polled CVM state. When no passcode has been set up
     * it shows a dialog saying so, otherwise it opens the change-passcode flow.
     */
    private fun onChangePasscodeClicked() {
        ensureBleConnectedThenRun(
            onConnected = {
                val activeCvm = currentCvm
                if (activeCvm == null || activeCvm.needsPasscodeSetup) {
                    val dialogBinding = DialogCommonMessageBinding.inflate(layoutInflater)
                    val dialog = Dialog(requireContext())
                    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
                    dialog.setContentView(dialogBinding.root)
                    dialog.setCancelable(true)
                    dialogBinding.txtCancel.visibility = View.GONE

                    dialogBinding.txtTitle.text = getString(R.string.dialog_title)
                    dialogBinding.txtMessage.text = getString(R.string.wearable_clear_device_no_passcode_set_change_passcode)
                    dialogBinding.txtOK.setOnClickListener {
                        dialog.dismiss()
                    }
                    dialog.showSecure()
                } else {
                    findNavController().navigate(
                        R.id.wearablePasscodeFragment,
                        WearablePasscodeFragment.argsFor(WearablePasscodeStep.CHANGE_CURRENT)
                    )
                }
            }
        )
    }

    /**
     * Opens the wearable passcode screen for the given step. If no wearable is connected a toast is shown instead.
     *
     * @param step The passcode step to open.
     */
    private fun openPasscodeFlow(step: WearablePasscodeStep) {
        ensureBleConnectedThenRun(
            onConnected = {
                findNavController().navigate(
                    R.id.wearablePasscodeFragment,
                    WearablePasscodeFragment.argsFor(step)
                )
            }
        )
    }

    /**
     * Runs UC-09.
     *
     * No card-deletion handler is passed yet, so this clears the cardholder verification method
     * only. Wiring card deletion in is a separate step that needs the wallet backend calls.
     */
    private fun clearDevice() {
        ensureBleConnectedThenRun(
            onConnected = {
                lifecycleScope.launch {
                    // Also clears the CDCVM challenge the backend stored, before any local state is cleared.
                    val outcome = CdcvmApi.resetWearable(requireContext(), clearBackend = true)
                    logger.debug("Wearable settings: clear device - ${outcome.describe()}")
                    if (CdcvmApi.isBackendClearFailure(outcome)) {
                        // The server was not updated: keep the local state so the user can clear again.
                        activity.showLoading(false, "")
                        if (isAdded) showToast(getString(R.string.wearable_clear_device_backend_failed))
                        statusMonitor.requestPoll()
                        return@launch
                    }
                    StorageRepository.clearAllLocalCardData(requireContext(), clearUserNicknames = false)
                    CardListFragment.shouldForceApiRefresh = true
                    statusMonitor.requestPoll()
                    if (outcome.isSuccess) {
                        showResetSuccessDialog()
                    }
                }
            }
        )
    }

    /**
     * Shows a success dialog after the wearable wallet reset completes.
     */
    private fun showResetSuccessDialog() {
        if (!isAdded) return
        activity.showLoading(false, "")
        isResetSuccessAlertShown = true
        applySetupPasscodeCardState(SetupPasscodeCardState.RESET_SUCCESS)
        showWearableResetSuccessDialog {
            isResetSuccessAlertShown = false
            if (!findNavController().popBackStack(R.id.cardListFragment, false)) {
                findNavController().popBackStack()
            }
        }
    }

    /**
     * Starts clearing the wearable. It loads the cards stored locally for the wearable and starts deleting them one
     * by one, or clears the device directly when there are no cards.
     *
     * @param safeContext Context used to read the local card database.
     */
    private fun fetchCards(safeContext: Context) {

        ensureBleConnectedThenRun(
            onConnected = {
                activity.showLoading(true, getString(R.string.wearable_passcode_in_progress))
                lifecycleScope.launch {

                    val pid = wearableAppInstanceId?.takeIf { it.isNotBlank() }
                    if (pid != null) {
                        cardListDetail = StorageRepository.getUiCardListFromLocalDb(safeContext, pid)
                        if(cardListDetail.isNotEmpty()) {
                            currentPosition = 0
                            selectedCardForDelete = cardListDetail[currentPosition]
                            deleteCardFlow()
                        } else {
                            clearDevice()
                        }

                    } else {
                        activity.showLoading(false, "")
                        logger.debug("Payment Instance Id not available")
                    }
                }
            }
        )
    }

    /**
     * Starts the delete-card status update for the card that is currently selected for deletion, once the device is
     * ready.
     */
    private fun deleteCardFlow() {
        runWhenDeviceReady(
            onReady = {
                handleUpdateCardStatusFLow(activity, false)
            },
            onFailed = {

            })
    }

    /**
     * Sends the DELETED status for the currently selected card to the wallet backend and passes the result to the
     * success or failure handler. Does nothing if the activity is finishing.
     *
     * @param activity Host activity used for the SDK call.
     * @param showErrorDialog true to show an error dialog if deleting the card fails.
     */
    private fun handleUpdateCardStatusFLow(
        activity: MainActivity,
        showErrorDialog: Boolean = true
    ) {
        CoroutineScope(Dispatchers.IO).launch {
            if (activity.isFinishing) return@launch
            val selectedCard = StorageRepository.getLocalCardListForStatusApi(
                activity,
                selectedCardForDelete.digitizationReferenceNumber.toString(),
                wearableAppInstanceId.toString()
            )

            isCardDeletionInProgress = true

            val deviceDetails = DeviceDetails(
                connected = isNFC() || BluetoothStateManager.isConnected
            )
            val sdkResult = WalletRepository.updateCardStatus(
                context = activity,
                status = DELETED_STATUS,
                cardList = selectedCard,
                wearableAppInstanceId = wearableAppInstanceId.toString(),
                digitizationReferenceNumber = selectedCardForDelete.digitizationReferenceNumber.toString(),
                pnoType = selectedCardForDelete.pnoType.toString(),
                deviceDetails = deviceDetails
            )

            when {
                sdkResult.isSuccess ->
                    dispatchUpdateCardStatusSuccess(activity, sdkResult, selectedCardForDelete.digitizationReferenceNumber.toString(), showErrorDialog)

                else ->
                    dispatchUpdateCardStatusFailure(activity, sdkResult)
            }
        }
    }

    /**
     * Handles a successful card-status update. An empty status message just ends the deletion and hides the loader,
     * otherwise the response is passed to [handleDeleteCardResponse] on the UI thread.
     *
     * @param activity Host activity used for the loader.
     * @param sdkResult The result of the update-card-status call.
     * @param tokenRefNumber Digitization reference number of the card.
     * @param showErrorDialog true to show an error dialog if deleting the card fails.
     */
    private fun dispatchUpdateCardStatusSuccess(
        activity: MainActivity,
        sdkResult: WalletSdkResult<UpdateCardStatusResponse>,
        tokenRefNumber: String,
        showErrorDialog: Boolean
    ) {
        val body = sdkResult.response ?: return
        if (body.statusMessage.isNullOrEmpty()) {
            activity.runOnUiThread {
                if (!activity.isFinishing) {
                    isCardDeletionInProgress = false
                    activity.showLoading(false, "")
                }
            }
            return
        }
        activity.runOnUiThread {
            if (!activity.isFinishing) {
                activity.showLoading(true, getString(R.string.text_please_wait))
                handleDeleteCardResponse(
                    body.statusMessage,
                    tokenRefNumber,
                    body.deleteScriptList,
                    activity,
                    showErrorDialog
                )
            }
        }
    }

    /**
     * Handles a failed card-status update by hiding the loader, ending the deletion and showing the error through
     * the session or error handler.
     *
     * @param activity Host activity used for the loader and dialog.
     * @param sdkResult The failed result of the update-card-status call.
     */
    private fun dispatchUpdateCardStatusFailure(
        activity: MainActivity,
        sdkResult: WalletSdkResult<UpdateCardStatusResponse>
    ) {
        activity.runOnUiThread {
            if (activity.isFinishing) return@runOnUiThread
            activity.showLoading(false, "")

            isCardDeletionInProgress = false
            handleSessionOrError(sdkResult.errorMessage) {
                statusDialog(activity, sdkResult.errorMessage)
            }
        }
    }

    /**
     * Acts on the backend status after a card was set to deleted. On success it moves to the next card, or clears
     * the wearable device after the last one. A no-pending-task status removes the local copy of the card, and other
     * unrecognised statuses show an error dialog when requested.
     *
     * @param statusMessage Status message returned by the backend.
     * @param tokenRefNumber Digitization reference number of the card.
     * @param deleteScriptsList Delete scripts returned by the backend, or null.
     * @param activity Host activity used for the loader and dialog.
     * @param showErrorDialog true to show an error dialog on failure.
     */
    private fun handleDeleteCardResponse(
        statusMessage: String?,
        tokenRefNumber: String,
        deleteScriptsList: List<DeleteScriptBase>?,
        activity: MainActivity,
        showErrorDialog: Boolean
    ) {
        if (!isAdded) return
        when {
            statusMessage.equals(CommonResponse.SUCCESS.response) -> {
                // Execute script with retry logic
                activity.showLoading(true, getString(R.string.text_please_wait))
                if (cardListDetail.size > (currentPosition + 1)) {
                    currentPosition++
                    selectedCardForDelete = cardListDetail[currentPosition]
                    deleteCardFlow()
                } else {
                    isCardDeletionInProgress = false
                    clearDevice()

                }
            }

            statusMessage?.contains(TOKEN_IS_ALREADY_IN_DELETED_STATE) == true -> {
                activity.showLoading(true, getString(R.string.text_please_wait))
            }

            statusMessage?.contains(NO_PENDING_TASK, ignoreCase = true) == true ||
                (statusMessage == CommonResponse.SUCCESS.response && deleteScriptsList.isNullOrEmpty()) -> {
                lifecycleScope.launch {
                    activity.showLoading(false, "")
                    StorageRepository.deleteLocalCardByDigitizeRef(requireContext(), tokenRefNumber)
                    CardListFragment.shouldForceApiRefresh = true
                }
            }

            else -> {
                activity.showLoading(true, getString(R.string.text_please_wait))
                if (showErrorDialog) {
                    deleteDialog(
                        activity,
                        getString(R.string.text_card_deleted_error)
                    )
                }
            }
        }
    }

    /**
     * Displays a custom delete confirmation dialog and navigates back upon confirmation.
     *
     * @param context The context used to create and display the dialog.
     * @param message The message to be displayed in the dialog.
     */
    fun deleteDialog(context: Context, message: String?) {
        (context as? Activity)?.runOnUiThread {
            val alertDialog = Dialog(context)
            alertDialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
            alertDialog.setContentView(R.layout.dialog_common_message)
            alertDialog.setCancelable(false)

            val btnPasswordInfoOk = alertDialog.findViewById<TextView>(R.id.txtOK)
            val tvTitle = alertDialog.findViewById<TextView>(R.id.txtTitle)
            tvTitle.text = context.getString(R.string.text_secora_wallet)

            val txtMessage = alertDialog.findViewById<TextView>(R.id.txtMessage)
            txtMessage.text = message

            val txtCancel = alertDialog.findViewById<TextView>(R.id.txtCancel)
            txtCancel.visibility = View.GONE
            btnPasswordInfoOk.setOnClickListener {
                alertDialog.dismiss()
            }
            alertDialog.showSecure()
        }
    }

}
