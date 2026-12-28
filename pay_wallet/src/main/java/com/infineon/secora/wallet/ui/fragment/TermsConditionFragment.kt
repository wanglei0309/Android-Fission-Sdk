// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: TermsConditionFragment.kt is the  final stage of the card digitization process.
 * It manages the complete flow from accepting terms digitizing the card
 * to synchronizing with the backend and maintaining the secure element.
 **/
package com.infineon.secora.wallet.ui.fragment
import com.infineon.secora.wallet.PayCardProtocol
import com.infineon.secora.wallet.PayHostFssSync
import com.infineon.secora.wallet.watch.PayCardWatchSync
import com.infineon.secora.wallet.watch.WatchCardListSyncCoordinator

import android.app.Activity
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.Base64
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.bumptech.glide.Glide
import com.google.gson.Gson
import com.infineon.secora.wallet.R
import com.infineon.secora.wallet.adapter.AuthMethodAdapter
import com.infineon.secora.wallet.client.data.models.DeleteScriptBase
import com.infineon.secora.wallet.client.data.models.FetchPendingTasksResponse
import com.infineon.secora.wallet.client.data.models.capturecard.CaptureCardDetailsResponse
import com.infineon.secora.wallet.client.data.models.common.ApduCommands
import com.infineon.secora.wallet.client.data.models.common.AuthenticationMethod
import com.infineon.secora.wallet.client.data.models.common.DigitizeCardResponse
import com.infineon.secora.wallet.client.data.models.common.GenerateAuthenticationCodeResponse
import com.infineon.secora.wallet.client.data.models.common.FetchProvisionedDataResponse
import com.infineon.secora.wallet.client.data.models.common.UpdateCardStatusResponse
import com.infineon.secora.wallet.client.data.models.common.VerifyAuthenticationCodeResponse
import com.infineon.secora.wallet.client.data.models.provision.ApduResponsesItem
import com.infineon.secora.wallet.client.operations.middleware.callbacks.UiCallback
import com.infineon.secora.wallet.client.util.AppDispatchers
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import com.infineon.secora.wallet.databinding.DialogCommonMessageBinding
import com.infineon.secora.wallet.databinding.FragmentWalletTermsConditionsBinding
import com.infineon.secora.wallet.domain.walletsdk.WalletRepository
import com.infineon.secora.wallet.domain.walletsdk.WalletSdkResult
import com.infineon.secora.wallet.domain.wearable.ble.BluetoothStateManager
import com.infineon.secora.wallet.domain.wearable.ble.BluetoothUiStateManager
import com.infineon.secora.wallet.domain.wearable.ble.script.ScriptHandler
import com.infineon.secora.wallet.domain.wearable.ble.WearableSession
import com.infineon.secora.wallet.firebase.AppEvent
import com.infineon.secora.wallet.firebase.EventBus
import com.infineon.secora.wallet.logger.ApplicationLogger
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import com.infineon.secora.wallet.ui.home.MainActivity
import com.infineon.secora.wallet.ui.widget.AsteriskPasswordTransformationMethod
import com.infineon.secora.wallet.utils.CommonResponse
import com.infineon.secora.wallet.utils.IDVType
import com.infineon.secora.wallet.utils.StringUtils.isEmptyString
import com.infineon.secora.wallet.utils.Utils.isNetworkAvailable
import com.infineon.secora.wallet.utils.constants.BundleKey
import com.infineon.secora.wallet.utils.helper.CardRedigitizeHelper
import com.infineon.secora.wallet.utils.constants.Constants
import com.infineon.secora.wallet.utils.constants.Constants.ACTION_CARD
import com.infineon.secora.wallet.utils.constants.Constants.ACTION_DEVICE_STATUS_UPDATE
import com.infineon.secora.wallet.utils.constants.Constants.CARD_PROVISION
import com.infineon.secora.wallet.utils.constants.Constants.DELETED_STATUS
import com.infineon.secora.wallet.utils.constants.Constants.DELETE_SCRIPT
import com.infineon.secora.wallet.utils.constants.Constants.EMAIL_TO_CARDHOLDER_ADDRESS
import com.infineon.secora.wallet.utils.constants.Constants.FAILED
import com.infineon.secora.wallet.utils.constants.Constants.PENDING
import com.infineon.secora.wallet.utils.constants.Constants.PNO_RUPAY
import com.infineon.secora.wallet.utils.constants.Constants.PNO_VTS
import com.infineon.secora.wallet.utils.constants.Constants.SCRIPT
import com.infineon.secora.wallet.utils.constants.Constants.SUCCESS
import com.infineon.secora.wallet.utils.constants.Constants.SUCCESS_MESSAGE
import com.infineon.secora.wallet.utils.constants.Constants.SUCCESS_VALUE
import com.infineon.secora.wallet.utils.constants.Constants.TEXT_TO_CARDHOLDER_NUMBER
import com.infineon.secora.wallet.utils.constants.JsonKey
import com.infineon.secora.wallet.utils.helper.AppToAppAuthHelper
import com.infineon.secora.wallet.utils.helper.CasdCertificateHelper
import com.infineon.secora.wallet.utils.helper.DigitizationDeleteFlowGate
import com.infineon.secora.wallet.utils.helper.NfcScriptExecutionTracker
import com.infineon.secora.wallet.utils.helper.ScriptDataParser
import com.infineon.secora.wallet.utils.helper.UIHelper
import com.infineon.secora.wallet.utils.helper.showSecure
import com.infineon.secora.wearable.nfc.ScriptExecutionCallback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * TermsConditionFragment : It handles the terms and conditions implementation
 *
 */
class TermsConditionFragment : BaseFragment() {

    private val logger: ApplicationLogger = getApplicationLogger(this::class.java.simpleName)
    private lateinit var binding: FragmentWalletTermsConditionsBinding
    private var paymentId: String? = null
    private var tokenRefNumber: String? = null
    private var decision: String? = null
    private var authCode: String? = null
    private lateinit var activity: MainActivity
    private var maskedNum: String? = null
    private var seId: String? = null
    private var digitizationReferenceNumberCancel: String? = null
    private var checkCancelBtn: Boolean = false
    private var cardProvisionDataApiTriggered: Boolean = false

    private var captureCardDetailsResponse: CaptureCardDetailsResponse? = null
    private var selectedMethod: AuthenticationMethod? = null
    private var eventCollectorJob: Job? = null
    private val isScriptRunning = AtomicBoolean(false)

    /**
     * Receives the result of App-to-App (A2A) authentication from the issuer application.
     */
    private val issuerAppLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            handleIssuerAppResult(result.resultCode, result.data)
        }

    /**
     * Initializes the activity reference after the view is created.
     * Safely casts the attached activity to MainActivity for further use.
     *
     * @param view The view returned by [onCreateView].
     * @param savedInstanceState Saved instance state bundle, if any.
     */
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        activity = (requireActivity() as MainActivity)
        activity.showLoading(false, "")
        updateBluetoothIconState()
    }

    /** Restores the "Add card" toolbar title when the screen resumes on the nickname step. */
    override fun onResume() {
        super.onResume()
        if (binding.llNickName.root.isVisible) {
            showAddCardTitle()
        }
    }

    /**
     * Shows the "Add card" toolbar title while the nickname step is visible.
     */
    private fun showAddCardTitle() {
        if (::activity.isInitialized) {
            activity.setToolbarTitle(getString(R.string.title_add_card))
        }
    }

    /**
     * Returns to the card list, or to the previous screen when the card list is not on the back stack.
     */
    private fun popToCardList() {
        if (!findNavController().popBackStack(R.id.cardListFragment, false)) {
            findNavController().popBackStack()
        }
    }

    /**
     * onCreateView method is used to inflate the layout for this fragment
     *
     * @param inflater
     * @param container
     * @param savedInstanceState
     * @return
     */
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = FragmentWalletTermsConditionsBinding.inflate(inflater, container, false)
        activity = requireActivity() as MainActivity

        digitizationReferenceNumberCancel = StorageRepository.readString(PreferenceKey.DIGI_REFERENCE_NUMBER_CANCEL)
        dismissKeyboardOnTap(requireActivity(), binding.llNickName.root)
        dismissKeyboardOnTap(requireActivity(), binding.root)

        captureCardDetailsResponse = arguments?.getSerializable(BundleKey.CAPTURED_CARD_DETAIL, CaptureCardDetailsResponse::class.java)
        maskedNum = captureCardDetailsResponse?.maskedCardNumber

        val status = arguments?.getString(BundleKey.PENDING_STATUS)
        logger.debug("status: $status")
        handleAuthMethodForPendingStatus(status)

        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (status == PENDING) {
                        findNavController().popBackStack()
                        return
                    }

                    if (binding.llNickName.root.isVisible) {
                        popToCardList()
                        return
                    }

                    if (abortIfOffline(digitizationReferenceNumberCancel.orEmpty())) return

                    if (!isNFC()) {
                        checkCancelBtn = true
                        deleteCard(
                            requireActivity() as MainActivity,
                            DELETED_STATUS,
                            digitizationReferenceNumberCancel.orEmpty()
                        )
                    } else {
                        Toast.makeText(
                            requireContext(),
                            getString(R.string.text_navigate_back_prohibited),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            })
        setupUI()
        validationForBankAuth()
        initListeners()
        setupListenersAndReceivers()
        return binding.root
    }

    /**
     * Shows OTP selection UI for a pending card and loads available authentication methods.
     *
     * @param pendingStatus Card pending status from navigation arguments.
     */
    private fun handleAuthMethodForPendingStatus(pendingStatus: String?) {
        if (PENDING == pendingStatus) {
            lifecycleScope.launch {
                val digitizationReferenceNumber = arguments?.getString(BundleKey.DIGITIZATION_REFERENCE_NUMBER).toString()
                val card = StorageRepository.getCardByDigitizationReferenceNumber(requireContext(), digitizationReferenceNumber)

                activity.showLoading(false, "")
                binding.llSelectOtp.root.visibility = View.VISIBLE
                setupAuthMethod(card?.authenticationMethods ?: arrayListOf())
            }
        }
    }

    /**
     * Subscribes to card-provision refresh events from the app event bus.
     */
    private fun setupListenersAndReceivers() {

        eventCollectorJob = viewLifecycleOwner.lifecycleScope.launch {
            EventBus.events.collect { event ->
                when (event.action) {
                    ACTION_CARD -> handleRefreshEvent(event)
                    ACTION_DEVICE_STATUS_UPDATE -> handleSuspendNotification(event)
                }
            }
        }
    }

    /**
     * Handles card-provision-related event from EventBus.
     */
    private fun handleRefreshEvent(event: AppEvent) {
        if (!isAdded) {
            logger.info("Fragment not attached to activity, ignoring event")
            return
        }
        val msgType = event.getStringExtra(BundleKey.MSG_TYPE)
        requireActivity().runOnUiThread {
            logger.debug("cardProvisionDataApiTriggered : $cardProvisionDataApiTriggered")
            logger.debug("msgType : $msgType")
            val isExactProvisionType = msgType.equals(CARD_PROVISION, ignoreCase = true) ||
                    Constants.REDIGITIZE_PROVISION_TYPES.any { it.equals(msgType, ignoreCase = true) }
            if (!cardProvisionDataApiTriggered && isExactProvisionType) {
                cardProvisionDataApiTriggered = true

                binding.llSelectOtp.root.visibility = View.GONE
                ContextCompat.getColor(requireContext(), R.color.white)
                    .let { it1 -> binding.loader.progressBar.setBackgroundColor(it1) }
                activity.showLoading(true, getString(R.string.text_verifying_identity))
                if (!isNFC())
                    fetchNotifyProvision()
                else fetchNFCNotifyProvision()
            }
        }
    }

    /**
     * Cleans up when the Fragment view is destroyed by cancelling event collection.
     */
    override fun onDestroyView() {
        super.onDestroyView()
        eventCollectorJob?.cancel()
        eventCollectorJob = null
        activeAlertDialog?.dismiss()
        activeAlertDialog = null
    }

    /**
     * initListeners() : It handles the click listeners
     *
     */
    private fun initListeners() {
        binding.llNickName.etCardHolderName.addTextChangedListener(object : TextWatcher {
            var previousText: String = ""

            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                previousText = s.toString()
            }

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

            override fun afterTextChanged(s: Editable?) {
                s?.let {
                    val nickname = it.toString()
                    val allowedPattern =
                        Regex("^[a-zA-Z0-9 _-]*$") // allow letters, digits, spaces, _ and -

                    if (!allowedPattern.matches(nickname)) {
                        val filtered = nickname.filter { ch ->
                            ch.isLetterOrDigit() || ch == '_' || ch == '-' || ch == ' '
                        }

                        if (filtered != nickname) {
                            binding.llNickName.etCardHolderName.removeTextChangedListener(this)
                            binding.llNickName.etCardHolderName.setText(filtered)
                            binding.llNickName.etCardHolderName.setSelection(filtered.length)
                            binding.llNickName.etCardHolderName.addTextChangedListener(this)

                            statusDialog(requireActivity(), getString(R.string.invalid_nickname))
                        }
                    }
                }
            }
        })
        binding.llNickName.etCardHolderName.inputType =
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
    }

    /**
     * setupUI() : It handles the UI click events
     * It handles the toolbar data
     *
     */
    private fun setupUI() {
        paymentId = StorageRepository.readString(PreferenceKey.PAYMENT_APP_INSTANCE_ID)
        seId = StorageRepository.readString(PreferenceKey.DEVICE_SE_ID)

        getWearableImage(
            StorageRepository.readString(
                PreferenceKey.DEVICE_IMAGE
            )
        )

        binding.selectedDevice.textDeviceName.text =
            StorageRepository.readString(PreferenceKey.DEVICE_NAME)
        tokenRefNumber = arguments?.getString(BundleKey.DIGITIZATION_REFERENCE_NUMBER).toString()
        val termsData = StorageRepository.readString(PreferenceKey.TERMS_DATA)
        binding.tvInfo.text = termsData
        logger.debug("Terms_Data: ${binding.tvInfo.text}")
        val status = arguments?.getString(BundleKey.PENDING_STATUS)
        logger.debug("Pending :: status: $status")
        binding.selectedDevice.root.visibility = View.GONE
        hideTermsAndConditionViewForPendingCard(status)
        setListeners()
    }

    /**
     * Wires terms, OTP, nickname, and navigation click listeners for this screen.
     */
    private fun setListeners() {

        binding.checkBox.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                binding.scrollView.post {
                    binding.scrollView.fullScroll(ScrollView.FOCUS_DOWN)
                }
                binding.llAccept.visibility = View.VISIBLE
                return@setOnCheckedChangeListener
            }
            binding.llAccept.visibility = View.GONE
        }

        binding.btnAccept.setOnClickListener {
            handleAcceptButtonClickEvent()
        }

        binding.btnCancel.setOnClickListener {
            handleCancelButtonClickEvent()
        }

        binding.llNickName.btnAddName.setOnClickListener {
            lifecycleScope.launch {
                handleAddNickNameEvent()
            }
        }

        binding.llBank.tvRequestCode.setOnClickListener {
            clearOtpBoxes()
            updateOtpUiAndRestart(selectedMethod!!)
            Toast.makeText(activity,getString(R.string.otp_send), Toast.LENGTH_SHORT).show()
        }

        binding.llBank.btnVerifyCode.setOnClickListener {
            val otpBoxes = listOf(
                binding.llBank.etBox1.text.toString().trim(),
                binding.llBank.etBox2.text.toString().trim(),
                binding.llBank.etBox3.text.toString().trim(),
                binding.llBank.etBox4.text.toString().trim(),
                binding.llBank.etBox5.text.toString().trim(),
                binding.llBank.etBox6.text.toString().trim()
            )

            val authenticationCode = otpBoxes.joinToString("")

            submitAuthenticationCode(authenticationCode)
        }

        binding.llBank.tvTryOtherMethod.setOnClickListener {
            requireActivity().onBackPressedDispatcher.onBackPressed()
        }

        binding.selectedDevice.imgDeviceSettings.setOnClickListener {
            navigateToSettings()
        }
    }

    /**
     * Submits the authentication code for verification.
     *
     * Updates the authentication UI and displays the verification progress
     * indicator before initiating the verification request. Displays a validation
     * message if the authentication code is not six characters long.
     *
     * @param authenticationCode Authentication code to be verified.
     */
    private fun submitAuthenticationCode(authenticationCode: String) {
        if (authenticationCode.length == Constants.A2A_AUTHENTICATION_CODE_LENGTH) {
            binding.llBank.root.visibility = View.GONE
            ContextCompat.getColor(requireContext(), R.color.white)
                .let { color -> binding.loader.progressBar.setBackgroundColor(color) }
            activity.showLoading(true, getString(R.string.text_verifying_identity))
            verifyAuthenticationCode(authenticationCode)
        } else {
            showToast(getString(R.string.text_valid_otp))
        }
    }


    /**
     * Initializes and configures the RecyclerView that displays
     * available authentication methods (e.g., Email, Mobile OTP).
     *
     * - Sets a LinearLayoutManager for vertical list display
     * - Attaches AuthMethodAdapter with authentication methods data
     * - Handles item click events via callback
     *
     * @param authenticationMethods Authentication methods returned by `digitizeCard`
     */
    private fun setupAuthMethod(authenticationMethods: ArrayList<AuthenticationMethod>) {
        binding.llSelectOtp.recyclerViewAuthMethod.layoutManager = LinearLayoutManager(activity)
        binding.llSelectOtp.recyclerViewAuthMethod.adapter = AuthMethodAdapter(
            authenticationMethods,
            { position, _ -> handleAuthMethodClick(authenticationMethods, position) })
    }
    /**
     * Handles user selection of an authentication method item.
     *
     * Determines whether the selected method is Email or Mobile OTP,
     * updates the current OTP method accordingly, and navigates to
     * the OTP screen while triggering OTP generation.
     *
     * @param authenticationMethods available authentication methods
     * @param position Position of the selected item in the list
     */
    private fun handleAuthMethodClick(
        authenticationMethods: ArrayList<AuthenticationMethod>, position: Int
    ) {
        val authenticationMethod = authenticationMethods[position]
        selectedMethod = authenticationMethod
        val type = IDVType.entries.firstOrNull { it.idvType == authenticationMethod.key }
        when (type) {
            IDVType.EMV_3DS, IDVType.CARDHOLDER_TO_VISIT_WEBSITE -> {
                val status = arguments?.getString(BundleKey.PENDING_STATUS)
                val isUrlExpired = isThreeDESAuthOlderThan15Minutes()
                logger.debug("status: $status")
                logger.debug("isUrlExpired: $isUrlExpired")
                if (status == PENDING || isUrlExpired) {
                    handleThreeDesExpiryFlow(authenticationMethod)
                } else {
                    launchIntent(Intent.ACTION_VIEW, authenticationMethod.value)

                    binding.llSelectOtp.root.visibility = View.GONE
                    ContextCompat.getColor(requireContext(), R.color.white)
                        .let { it1 -> binding.loader.progressBar.setBackgroundColor(it1) }
                    activity.showLoading(true, getString(R.string.text_verifying_identity))
                    handleVerifyAuthenticationCodeSuccessResponseFlow(45000)
                }
            }

            IDVType.OTP_SMS, IDVType.OTP_EMAIL, IDVType.OTP_ONLINE_BANKING, IDVType.TEXT_TO_CARDHOLDER_NUMBER,
            IDVType.EMAIL_TO_CARDHOLDER_ADDRESS, IDVType.OUTBOUND_CALL, IDVType.MASKED_MOBILE_PHONE_NUMBER -> {
                showOtpScreenAndGenerate(authenticationMethod)
            }

            IDVType.CUSTOMER_SERVICE, IDVType.CARDHOLDER_TO_CALL_AUTOMATED_NUMBER, IDVType.CARDHOLDER_TO_CALL_MANNED_NUMBER -> {
                launchIntent(Intent.ACTION_DIAL,"tel:${authenticationMethod.value}")
            }

            IDVType.APP_TO_APP, IDVType.CARDHOLDER_TO_USE_ISSUER_MOBILE_APP -> {
                launchAppToAppAuthentication(authenticationMethod)
            }

            else -> {
                showOtpScreenAndGenerate(authenticationMethod)
            }
        }
    }

    /**
     * Starts App-to-App (A2A) authentication for the selected authentication method.
     *
     * Launches the issuer application with the request payload. When the method value is
     * only a package name, opens its Play Store page instead. Shows an error dialog when
     * the value cannot be used.
     *
     * @param authenticationMethod Selected A2A authentication method.
     */
    private fun launchAppToAppAuthentication(authenticationMethod: AuthenticationMethod) {
        when (val target = AppToAppAuthHelper.resolveLaunchTarget(authenticationMethod.value)) {
            is AppToAppAuthHelper.LaunchTarget.IssuerApp ->
                launchIssuerApp(target.packageName, target.requestPayload)

            is AppToAppAuthHelper.LaunchTarget.PlayStore ->
                openPlayStore(target.packageName)

            AppToAppAuthHelper.LaunchTarget.Invalid -> {
                logger.error("A2A: Invalid authentication method configuration")
                showAlertDialog(
                    getString(R.string.text_secora_wallet),
                    getString(R.string.text_unable_to_process_app_to_app)
                )
            }
        }
    }

    /**
     * Launches the issuer application for A2A authentication.
     *
     * Opens the Play Store page of the issuer application when it is not installed
     * or cannot handle the request.
     *
     * @param packageName Package name of the issuer application.
     * @param requestPayload Base64-encoded authentication request payload.
     */
    private fun launchIssuerApp(packageName: String, requestPayload: String) {
        try {
            issuerAppLauncher.launch(AppToAppAuthHelper.buildIssuerAppIntent(packageName, requestPayload))
        } catch (_: ActivityNotFoundException) {
            logger.error("A2A: Issuer application cannot handle the authentication request")
            showToast(getString(R.string.text_issuer_app_cannot_handle_app_to_app))
        }
    }

    /**
     * Opens the Play Store page of the issuer application.
     *
     * @param packageName Package name of the issuer application.
     */
    private fun openPlayStore(packageName: String) {
        try {
            launchIntent(Intent.ACTION_VIEW, AppToAppAuthHelper.playStoreUri(packageName))
        } catch (_: ActivityNotFoundException) {
            logger.error("A2A: No application can open the Play Store page")
            showAlertDialog(
                getString(R.string.text_secora_wallet),
                getString(R.string.text_issuer_app_cannot_handle_app_to_app)
            )
        }
    }

    /**
     * Handles the result returned by the issuer application after A2A authentication.
     *
     * Verifies a valid six-digit authentication code. Tells the user when the
     * authentication was cancelled, failed or returned an invalid code.
     *
     * @param resultCode Result code returned by the issuer application.
     * @param data Result data returned by the issuer application.
     */
    private fun handleIssuerAppResult(resultCode: Int, data: Intent?) {
        when (resultCode) {
            Activity.RESULT_OK -> {
                val authenticationCode = data?.getStringExtra(Constants.A2A_EXTRA_RESPONSE)
                if (authenticationCode != null &&
                    AppToAppAuthHelper.isValidAuthenticationCode(authenticationCode)
                ) {
                    binding.llSelectOtp.root.visibility = View.GONE
                    submitAuthenticationCode(authenticationCode)
                } else {
                    logger.error("A2A: Invalid authentication code received from the issuer application")
                    showToast(getString(R.string.text_app_to_app_invalid_code))
                }
            }

            Activity.RESULT_CANCELED -> {
                logger.debug("A2A: Authentication cancelled: ${data?.getStringExtra(Constants.A2A_EXTRA_ERROR)}")
                showToast(getString(R.string.text_app_to_app_declined))
            }

            else -> {
                logger.error("A2A: Unexpected issuer application result: $resultCode")
                showToast(getString(R.string.text_app_to_app_failed))
            }
        }
    }

    /**
     * Regenerates a 3-D Secure activation URL when the stored link is expired or the card is pending.
     *
     * @param authenticationMethod Selected EMV 3DS authentication method.
     */
    private fun handleThreeDesExpiryFlow(authenticationMethod: AuthenticationMethod) {
        activity.showLoading(true, getString(R.string.text_please_wait))
        lifecycleScope.launch {
            authenticationMethod.apply {
                value = ""
            }
            val sdkResult = WalletRepository.generateAuthenticationCode(
                context = requireContext(),
                digitizationReferenceNumber = tokenRefNumber.toString(),
                wearableAppInstanceId = paymentId.toString(),
                authenticationMethod = authenticationMethod,
            )

            activity.showLoading(false, "")
            if (sdkResult.isSuccess) {
                sdkResult.response?.let { authenticationResponse ->
                    if (authenticationResponse.statusMessage.isNullOrEmpty()) {
                        return@launch
                    }
                    if (authenticationResponse.statusCode == SUCCESS_VALUE) {
                        handleThreeDesSuccessResponse(authenticationResponse, sdkResult.statusMessage)
                    }
                }
            } else {
                handleSessionOrError(sdkResult.errorMessage) {
                    activity.runOnUiThread {
                        Toast.makeText(requireContext(), sdkResult.errorMessage, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    /**
     * Opens the refreshed 3-D Secure authentication URL and continues the verification flow.
     *
     * @param authenticationResponse SDK authentication response containing the 3DS URL.
     * @param statusMessage      Status message returned by the wallet SDK.
     */
    private fun handleThreeDesSuccessResponse(authenticationResponse : GenerateAuthenticationCodeResponse, statusMessage : String) {
        if (authenticationResponse.threeDSActivationURL == null) {
            Toast.makeText(requireContext(),statusMessage, Toast.LENGTH_SHORT).show()
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(authenticationResponse.threeDSActivationURL))
        startActivity(intent)

        binding.llSelectOtp.root.visibility = View.GONE
        ContextCompat.getColor(requireContext(), R.color.white)
            .let { it1 -> binding.loader.progressBar.setBackgroundColor(it1) }
        activity.showLoading(true, getString(R.string.text_verifying_identity))
        handleVerifyAuthenticationCodeSuccessResponseFlow(45000)
    }

    /**
     * Returns whether the last stored 3-D Secure authentication timestamp is older than 15 minutes.
     *
     * @return `true` when a fresh 3DS URL must be requested.
     */
    private fun isThreeDESAuthOlderThan15Minutes(): Boolean {
        val loginTimeStr = StorageRepository.readString(PreferenceKey.THREE_DES_AUTH_TIME)
        if (isEmptyString(loginTimeStr)) return false

        val loginTime = LocalDateTime.parse(loginTimeStr)
        val currentTime = LocalDateTime.now()
        val minutesBetween = ChronoUnit.MINUTES.between(loginTime, currentTime)

        return minutesBetween >= 15
    }

    /**
     * Validates and persists the card nickname entered on the success screen.
     */
    private suspend fun handleAddNickNameEvent() {
        hideKeyboard(binding.llNickName.root)
        val enteredNickname =
            binding.llNickName.etCardHolderName.text.toString().trim()

        activity.supportActionBar?.setDisplayHomeAsUpEnabled(false)
        CardListFragment.isCardAdded = true

        val wearableAppInstanceId = StorageRepository.readString(PreferenceKey.PAYMENT_APP_INSTANCE_ID)
        val suffix = arguments?.getString(BundleKey.D_PAN_SUFFIX)
            ?: maskedNum.toString().takeLast(4)
        if (enteredNickname.isNotEmpty() && isNicknameDuplicate(enteredNickname, wearableAppInstanceId, suffix)) {

            showAlertDialog(
                getString(R.string.text_secora_wallet),
                getString(R.string.nickname_already_assigned)
            )
            return
        }

        StorageRepository.saveNicknameForCard(
            requireContext(),
            wearableAppInstanceId,
            suffix,
            enteredNickname
        )
        StorageRepository.updateLocalCardNicknameByDpan(
            requireContext(),
            wearableAppInstanceId,
            suffix,
            enteredNickname
        )
        arguments?.getString(BundleKey.DIGITIZATION_REFERENCE_NUMBER)?.trim()?.takeIf { it.isNotEmpty() }?.let { dRef ->
            StorageRepository.setLocalUserCardNickname(requireContext(), dRef, enteredNickname)
        }

        val digitizationRef = arguments?.getString(BundleKey.DIGITIZATION_REFERENCE_NUMBER).orEmpty().trim()
        WatchCardListSyncCoordinator.onLocalCardListChanged("add_card_nickname")

        val nicknameMap = if (digitizationRef.isNotEmpty()) {
            mapOf(digitizationRef to enteredNickname)
        } else {
            emptyMap()
        }

        val needsWatchSync = PayCardProtocol.transport != null && BluetoothStateManager.isConnected
        if (needsWatchSync) {
            activity.showLoading(true, getString(R.string.text_please_wait))
            val synced = PayCardWatchSync.refreshProvisionAndSyncToWatch(
                requireContext(),
                wearableAppInstanceId,
                nicknameMap,
            )
            activity.showLoading(false, "")
            if (!synced) {
                WatchCardListSyncCoordinator.markDirty("add_card_nickname_ack_failed")
                android.widget.Toast.makeText(
                    requireContext(),
                    getString(R.string.error_adding_mcm),
                    android.widget.Toast.LENGTH_LONG,
                ).show()
                return
            }
        }

        PayHostFssSync.onAddCardSuccess()
        showAlertDialog(
            title = getString(R.string.text_secora_wallet),
            message = getString(R.string.card_added_successfully)
        ) {
            popToCardList()
        }
    }

    /**
     * Handles Terms Accept: ensures wearable connectivity, then starts card digitization.
     */
    private fun handleAcceptButtonClickEvent() {
        checkCancelBtn = false
        if (!isNFC())
            ensureBleConnectedThenRun(
                onConnected = {
                    executeDigitizeCard()
                }
            )
        else
            ensureNfcReadyThenRun {
                executeDigitizeCard()
            }
        handleBackPressOnAcceptButtonClick()
    }

    /**
     * Handles Terms Cancel: triggers provision-abort cleanup and card deletion when required.
     */
    private fun handleCancelButtonClickEvent() {
        PayHostFssSync.onAddCardUserCancelled()
        checkCancelBtn = true
        if (!isNFC()) {
            ensureBleConnectedThenRun(
                onConnected = {
                    deleteCard(
                        requireActivity() as MainActivity,
                        DELETED_STATUS,
                        digitizationReferenceNumberCancel.toString()
                    )
                },
                onCancelled = {
                    abortProvisionCleanupWithoutBle(
                        digitizationReferenceNumberCancel.toString()
                    )
                }
            )
        } else {
            ensureNfcReadyThenRun {
                deleteCard(
                    requireActivity() as MainActivity,
                    DELETED_STATUS,
                    digitizationReferenceNumberCancel.toString()
                )
            }

        }
    }

    /**
     * Displays the OTP screen and initiates OTP generation based on the currently
     * selected authentication method (Mobile or Email).
     *
     * Note:
     * - Mobile and Email OTP flows share the same UI.
     * - When switching between methods, the OTP countdown must restart fresh
     *   to avoid resuming a previous timer from SharedPreferences.
     * - The notification text is updated to clearly reflect the active OTP method.
     *
     * This ensures a clear UX when using "Try Another Method" and prevents
     * confusion caused by reused timers or unchanged UI state.
     */
    private fun showOtpScreenAndGenerate(authenticationMethod: AuthenticationMethod) {
        binding.llSelectOtp.root.visibility = View.GONE
        binding.llBank.root.visibility = View.VISIBLE
        updateOtpUiAndRestart(authenticationMethod)
    }

    /**
     * Updates OTP-related UI elements and forcefully restarts the OTP flow.
     *
     * - Updates alert message based on the selected OTP method.
     * - Forces a fresh OTP countdown (ignores any existing stored expiry time).
     * - Triggers OTP generation for the newly selected method.
     *
     * This method is intentionally used when switching OTP methods to ensure
     * a fresh and predictable OTP experience.
     */
    private fun updateOtpUiAndRestart(authenticationMethod: AuthenticationMethod) {
        val messageRes = if (authenticationMethod.type.equals(TEXT_TO_CARDHOLDER_NUMBER)) {
            R.string.bank_alert_msg_mobile
        } else if (authenticationMethod.type.equals(EMAIL_TO_CARDHOLDER_ADDRESS)) {
            R.string.bank_alert_msg_email
        } else {
            R.string.bank_alert_msg_code
        }
        binding.llBank.tvBankNotification.setText(messageRes)
        prepareOtp(binding.llBank.tvTimer, true, binding.llBank.tvRequestCode)
        clearOtpBoxes()
        generateAuthenticationCode(authenticationMethod)
    }


    /**
     * Hides the Terms & Conditions UI when the card is in a pending state.
     *
     * This is required for the yellow card pending activation flow,
     * where Terms & Conditions should not be shown.
     */
    private fun hideTermsAndConditionViewForPendingCard(status: String?) {
        if (status == PENDING) {
            binding.tvConditions.visibility = View.GONE
            binding.scrollView.visibility = View.GONE
        }
    }

    /**
     * Hides digitization / T&C UI while a card removal runs so the user does not briefly
     * see terms again between delete scripts or during [fetchPendingTasks] calls.
     */
    private fun hideTermsUiForDeletionFlow() {
        binding.tvConditions.visibility = View.GONE
        binding.scrollView.visibility = View.GONE
        binding.llBank.root.visibility = View.GONE
        binding.llSelectOtp.root.visibility = View.GONE
        binding.llNickName.root.visibility = View.GONE
        binding.selectedDevice.root.visibility = View.GONE
    }

    /**
     * handleBackPressOnAcceptButtonClick() : It handles the hardware back button events.
     *
     */
    private fun handleBackPressOnAcceptButtonClick() {
        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (binding.llBank.root.isVisible) {
                        moveBackToOtpSelectionScreen()
                        return
                    }
                    if (binding.llNickName.root.isVisible) {
                        popToCardList()
                        return
                    }
                    if (abortIfOffline(digitizationReferenceNumberCancel.orEmpty())) return

                    checkCancelBtn = true
                    deleteCard(
                        requireActivity() as MainActivity,
                        DELETED_STATUS,
                        digitizationReferenceNumberCancel.toString()
                    )
                }
            }
        )
    }

    /**
     * moveBackToOtpSelectionScreen() : It navigates back to OTP selection screen.
     *
     */
    private fun moveBackToOtpSelectionScreen() {
        binding.llBank.etBox1.text?.clear()
        binding.llBank.etBox2.text?.clear()
        binding.llBank.etBox3.text?.clear()
        binding.llBank.etBox4.text?.clear()
        binding.llBank.etBox5.text?.clear()
        binding.llBank.etBox6.text?.clear()

        StorageRepository.saveString(PreferenceKey.OTP_EXPIRE_TIME, 0.toString())
        binding.llBank.root.visibility = View.GONE
        binding.llSelectOtp.root.visibility = View.VISIBLE
    }

    /**
     * navigateToSettings() : It navigates to card setting screen.
     *
     */
    private fun navigateToSettings() {
        val digitizationReferenceNumber = arguments?.getString(BundleKey.DIGITIZATION_REFERENCE_NUMBER).toString()
        lifecycleScope.launch {
            StorageRepository.saveString(PreferenceKey.DIGITIZATION_REFERENCE_NUMBER, digitizationReferenceNumber)
            val card = StorageRepository.getCardByDigitizationReferenceNumber(requireContext(), digitizationReferenceNumber)
            val bundle = Bundle().apply {
                putString(BundleKey.DEVICE_NAME, binding.selectedDevice.textDeviceName.text.toString())
                putString(BundleKey.PNO_TYPE, arguments?.getString(BundleKey.PNO_TYPE))
                putString(BundleKey.CARD_STATUS, arguments?.getString(BundleKey.PENDING_STATUS))
                putString(BundleKey.PAN_SUFFIX, arguments?.getString(BundleKey.D_PAN_SUFFIX))
                putString(BundleKey.CARD_NICK_NAME, StorageRepository.getNicknameForCard(
                    paymentId.toString(),
                    arguments?.getString(BundleKey.D_PAN_SUFFIX).orEmpty(),
                    requireContext()
                ))
                putString(BundleKey.DIGITIZATION_REFERENCE_NUMBER, digitizationReferenceNumber)
                putString(BundleKey.PAYMENT_APP_INSTANCE_ID, paymentId)
                putInt(BundleKey.DEFAULT_TAB_INDEX, 1) // Settings tab

                // Add other necessary fields if available
                putString(BundleKey.CONTACT_NUMBER, card?.contactNumber)
                putString(BundleKey.PRIVACY_POLICY_URL, card?.privacyPolicyURL)
                putString(BundleKey.CONTACT_WEBSITE, card?.contactWebsite)
                putString(BundleKey.TERMS_AND_CONDITIONS_URL, card?.termsAndConditionsURL)
                putString(BundleKey.CONTACT_EMAIL, card?.contactEmail)
                putString(BundleKey.BANK_NAME, card?.bankName)
                putString(BundleKey.CARD_EXP_DATE, card?.cardExpiry)
                putString(BundleKey.ASSET_ID, card?.cardAssetId)
            }
            findNavController().navigate(R.id.detailFragment, bundle)
        }
    }

    /**
     * Initiates the card digitization process using the SecoraWallet SDK.
     * This sends the card information to the SDK for digitization and handles callbacks.
     */
    private fun executeDigitizeCard() {
        lifecycleScope.launch {
            if (activity.isFinishing) return@launch

            activity.showLoading(true, getString(R.string.text_requesting_digital_card))
            val clientWalletAccountEmailAddress = StorageRepository.readString(PreferenceKey.EMAIL_ID)

            val digitizationRef = arguments?.getString(BundleKey.DIGITIZATION_REFERENCE_NUMBER).toString()
            val requiresVisaCasdCert = (pnoType() == PNO_VTS || pnoType() == PNO_RUPAY) && !isNFC()
            val casdCert = if (requiresVisaCasdCert) {
                CasdCertificateHelper.fetchCasdCertificate(activity.applicationContext, PNO_VTS)
            } else {
                null
            }
            if (requiresVisaCasdCert && casdCert.isNullOrBlank()) {
                activity.showLoading(false, "")
                deleteDialog(getString(R.string.error_adding_mcm), digitizationRef)
                return@launch
            }

            val sdScriptParam = arguments?.getString(BundleKey.SD_SCRIPT)

            val sdkResult = WalletRepository.digitizeCard(
                context = activity,
                digitizationReferenceNumber = digitizationRef,
                wearableAppInstanceId = arguments?.getString(BundleKey.PAYMENT_APP_INSTANCE_ID).toString(),
                clientWalletAccountEmailAddress = clientWalletAccountEmailAddress,
                sdScript = sdScriptParam,
                casdCert = casdCert,
            )

            handleDigitizeCardSdkResult(sdkResult)
        }
    }

    /**
     * Handles the wallet SDK digitize-card response and routes to success or failure flows.
     *
     * @param sdkResult Result wrapper from [WalletRepository.digitizeCard].
     */
    private fun handleDigitizeCardSdkResult(sdkResult: WalletSdkResult<DigitizeCardResponse>) {
        if (!sdkResult.isSuccess) {
            handleDigitizeFailure(sdkResult.errorMessage)
            return
        }
        val digitizeServerResponse = sdkResult.response ?: return
        if (SUCCESS != digitizeServerResponse.statusMessage) {
            handleDigitizeFailure(digitizeServerResponse.statusMessage)
            return
        }
        tokenRefNumber = digitizeServerResponse.digitizationReferenceNumber.toString()
        decision = digitizeServerResponse.decision.toString()
        CardRedigitizeHelper.markCompleted(tokenRefNumber)
        handleDecisionBasedFlow(digitizeServerResponse)
    }

    /**
     * Determines the next flow based on the card digitization decision.
     */
    private fun handleDecisionBasedFlow(digitizeServerResponseBody : DigitizeCardResponse) {
        if (decision == "APPROVED") {
            scheduleNotifyProvision()
        } else {
            StorageRepository.saveString(PreferenceKey.THREE_DES_AUTH_TIME, LocalDateTime.now().toString())
            showOtpSelection(digitizeServerResponseBody)
        }
    }

    /**
     * Delays the notifyProvision API call by 12 seconds to ensure
     * backend systems have processed the digitization data.
     */
    private fun scheduleNotifyProvision() {
        CoroutineScope(Dispatchers.IO).launch {
            delay(12000)
            if (cardProvisionDataApiTriggered) return@launch
            cardProvisionDataApiTriggered = true
            if (!isNFC())
                fetchNotifyProvision()
            else fetchNFCNotifyProvision()
        }
    }

    /**
     * Displays the OTP selection UI on the main thread.
     * This allows the user to choose a step-up authentication method.
     */
    private fun showOtpSelection(digitizeCardResponse : DigitizeCardResponse) {
        requireActivity().runOnUiThread {
            activity.showLoading(false, "")
            binding.tvConditions.visibility = View.GONE
            binding.scrollView.visibility = View.GONE
            binding.llSelectOtp.root.visibility = View.VISIBLE
            setupAuthMethod(digitizeCardResponse.authenticationMethods?:arrayListOf())
        }
    }

    /**
     * Handles digitization failure scenarios.
     *
     * Runs the same provision-abort cleanup as Cancel (updateCardStatus plus delete scripts).
     * Navigation is handled by [finishTermsProvisionAbortCleanup] after cleanup completes.
     *
     * @param errorMessage Optional error message from the digitize API response.
     */
    private fun handleDigitizeFailure(errorMessage: String? = null) {
        PayHostFssSync.onAddCardFailed()
        checkCancelBtn = true
        cardProvisionDataApiTriggered = false
        isScriptRunning.set(false)
        val tokenRef = resolveProvisionAbortTokenRef()
        activity.showLoading(false, "")
        if (abortIfOffline(tokenRef)) return
        if (!errorMessage.isNullOrBlank()) {
            handleSessionOrError(errorMessage) {
                statusDialog(activity, errorMessage)
            }
        }
        if (tokenRef.isBlank()) {
            finishTermsProvisionAbortCleanup("")
            return
        }
        if (!isNFC()) {
            ensureBleConnectedThenRun(
                onConnected = {
                    deleteCard(
                        requireActivity() as MainActivity,
                        DELETED_STATUS,
                        tokenRef
                    )
                },
                onCancelled = {
                    abortProvisionCleanupWithoutBle(tokenRef)
                }
            )
        } else {
            ensureNfcReadyThenRun {
                deleteCard(
                    requireActivity() as MainActivity,
                    DELETED_STATUS,
                    tokenRef
                )
            }
        }
    }

    /**
     * Resolves the digitization reference number used for provision-abort cleanup.
     *
     * @return Token reference from fragment arguments, or the cancel-flow fallback value.
     */
    private fun resolveProvisionAbortTokenRef(): String {
        return arguments?.getString(BundleKey.DIGITIZATION_REFERENCE_NUMBER)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: digitizationReferenceNumberCancel.toString().trim()
    }

    /**
     * fetchNotifyProvision() : It handles the call of fetchProvision API
     *
     */
    private fun fetchNotifyProvision() {
        val safeContext = context ?: return

        paymentId?.let {
            tokenRefNumber?.let { it1 ->

                lifecycleScope.launch {
                    val sdkResult = WalletRepository.fetchProvisionedData(
                        context = safeContext,
                        wearableAppInstanceId = it,
                        digitizationReferenceNumber = it1
                    )
                    if (sdkResult.isSuccess) {
                        sdkResult.response?.let { fetchProvisionedDataResponse ->
                            handleSuccessFlowProvisionedData(fetchProvisionedDataResponse)
                        }
                    } else {
                        activity.showLoading(false, "")
                        handleSessionOrError(sdkResult.errorMessage)
                    }
                }
            }
        }
    }

    /**
     * Continues notify-provision when APDU commands are present; otherwise shows MCM failure UI.
     *
     * @param response Notify-provision response from the wallet SDK.
     */
    private fun handleSuccessFlowProvisionedData(response: FetchProvisionedDataResponse) {
        val commandGroups = getProvisionApduCommandGroups(response)
        if (commandGroups.isNotEmpty()) {
            executeScriptForProvisionedData(commandGroups)
        } else {
            activity.showLoading(false, "")
            logger.debug("Failed Add MCM else null")
            deleteDialog(
                getString(R.string.failed_to_add_mcm), tokenRefNumber.toString()
            )
        }
    }

    /**
     * Executes every notify-provision APDU command group over BLE, in API response order,
     * then posts aggregated APDU results back to the SDK.
     *
     * @param commandGroups Non-empty [ApduCommands] groups from notify-provision.
     */
    private fun executeScriptForProvisionedData(commandGroups: List<ApduCommands>) {
        val tokenRef = tokenRefNumber ?: return

        if (!isScriptRunning.compareAndSet(false, true)) {
            logger.debug("Script already running — ignoring duplicate call")
            return
        }

        logger.debug(
            "Notify provision BLE: starting ${commandGroups.size} script group(s)"
        )
        executeProvisionScriptAtIndexBle(
            commandGroups = commandGroups,
            scriptIndex = 0,
            tokenRef = tokenRef,
            accumulatedResponses = mutableListOf()
        )
    }

    /**
     * Runs one notify-provision APDU group, then continues to the next until all succeed.
     *
     * @param commandGroups Ordered list of APDU command groups to execute.
     * @param scriptIndex Zero-based index of the group currently executing.
     * @param tokenRef Digitization reference for failure UI.
     * @param accumulatedResponses Aggregated APDU responses across groups for notify-status.
     */
    private fun executeProvisionScriptAtIndexBle(
        commandGroups: List<ApduCommands>,
        scriptIndex: Int,
        tokenRef: String,
        accumulatedResponses: MutableList<ApduResponsesItem>
    ) {
        if (scriptIndex >= commandGroups.size) {
            isScriptRunning.set(false)
            StorageRepository.clearString(key = PreferenceKey.INSTALL_SCRIPT)
            logger.debug(
                "Notify provision BLE: all ${commandGroups.size} script(s) succeeded, " +
                    "APDU responses: ${accumulatedResponses.size}"
            )
            callNotifyProvisionStatus(accumulatedResponses)
            return
        }

        val commandGroup = commandGroups[scriptIndex]
        val transformed = transformJsonBackFromBase64(commandGroup)
        if (transformed.isEmpty()) {
            isScriptRunning.set(false)
            StorageRepository.clearString(key = PreferenceKey.INSTALL_SCRIPT)
            activity.showLoading(false, "")
            logger.debug(
                "Notify provision BLE: empty payload for script ${scriptIndex + 1}/${commandGroups.size}"
            )
            activity.runOnUiThread {
                if (!isAdded) return@runOnUiThread
                handleNotifyProvisionScriptFailure(tokenRef)
            }
            return
        }

        StorageRepository.saveString(PreferenceKey.INSTALL_SCRIPT, transformed.contentToString())
        logger.debug(
            "Notify provision BLE: executing script ${scriptIndex + 1}/${commandGroups.size} " +
                "aid=${commandGroup.appletInstanceAID} lines=${commandGroup.apduLines?.size ?: 0}"
        )

        val scriptHandler = ScriptHandler(
            requireContext(),
            object : ScriptHandler.Callbacks {
                override fun showLoading(show: Boolean, msg: String) {
                    // Loading is owned by the fragment notify-provision flow.
                }

                override fun showToast(message: String) {
                    Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
                }

                override fun updateLogs(message: String) {
                    logger.debug("ScriptHandler$message")
                }
            }
        )

        scriptHandler.executeScript(transformed)
            .thenAccept { executionResult ->
                if (executionResult.success) {
                    accumulatedResponses += executionResult.apduResults.map { apduResult ->
                        ApduResponsesItem(
                            apduCommandId = apduResult.apduCommandId,
                            apduCommandResponse = apduResult.apduCommandResponse
                        )
                    }
                    logger.debug(
                        "Notify provision BLE: script ${scriptIndex + 1}/${commandGroups.size} success"
                    )
                    executeProvisionScriptAtIndexBle(
                        commandGroups = commandGroups,
                        scriptIndex = scriptIndex + 1,
                        tokenRef = tokenRef,
                        accumulatedResponses = accumulatedResponses
                    )
                } else {
                    isScriptRunning.set(false)
                    StorageRepository.clearString(key = PreferenceKey.INSTALL_SCRIPT)
                    logger.debug(
                        "Notify provision BLE: script ${scriptIndex + 1}/${commandGroups.size} failed"
                    )
                    activity.runOnUiThread {
                        if (!isAdded) return@runOnUiThread
                        handleNotifyProvisionScriptFailure(tokenRef)
                    }
                }
            }
            .exceptionally { throwable ->
                isScriptRunning.set(false)
                StorageRepository.clearString(key = PreferenceKey.INSTALL_SCRIPT)
                activity.showLoading(false, "")
                logger.debug(
                    "Notify provision BLE: script ${scriptIndex + 1}/${commandGroups.size} " +
                        "exception: ${throwable?.message}"
                )
                activity.runOnUiThread {
                    if (!isAdded) return@runOnUiThread
                    handleNotifyProvisionScriptFailure(tokenRef, throwable)
                }
                null
            }
    }

    /**
     * Cleans up state and shows the MCM failure dialog after notify-provision script execution fails.
     * BLE transport loss (e.g. could not write 'Request' characteristic) uses the same alert as
     * [CardListFragment.handleAddMCMFailure]; all other failures show [R.string.failed_to_add_mcm].
     *
     * @param tokenRef Digitization reference number for provision-abort cleanup.
     * @param throwable Optional script execution error from the exceptionally callback.
     */
    private fun handleNotifyProvisionScriptFailure(
        tokenRef: String,
        throwable: Throwable? = null
    ) {
        isScriptRunning.set(false)
        StorageRepository.clearString(key = PreferenceKey.INSTALL_SCRIPT)
        activity.showLoading(false, "")
        logger.debug(
            "Failed Add MCM: throwable=${throwable?.message}, " +
                "BluetoothStateManager.isConnected=${BluetoothStateManager.isConnected}"
        )
        if (!isNFC() && ScriptHandler.isBleTransportError(throwable)) {
            showProvisionScriptBleConnectionLostDialog {
                abortProvisionCleanupWithoutBle(tokenRef)
            }
            return
        }
        deleteDialog(getString(R.string.failed_to_add_mcm), tokenRef)
    }

    /**
     * Sends notify-provision status with executed APDU responses to the wallet SDK.
     *
     * @param apduResponses APDU command IDs and status words from script execution.
     */
    private fun callNotifyProvisionStatus(apduResponses: List<ApduResponsesItem>) {
        CoroutineScope(Dispatchers.IO).launch {
            if (activity.isFinishing) return@launch

            val sdkResult = WalletRepository.notifyProvisionStatus(
                context = activity,
                wearableAppInstanceId = paymentId!!,
                digitizationReferenceNumber = tokenRefNumber!!,
                apduResponses = apduResponses
            )

            if (sdkResult.isSuccess) {
                sdkResult.response?.let { notifyProvisionStatusResponse ->
                    logger.debug("FetchProvisionedDataResponse Response apduCommands: ${notifyProvisionStatusResponse.apduCommands.toString()}")
                    logger.debug("notify Response ${notifyProvisionStatusResponse.statusMessage.toString()}")

                    activity.runOnUiThread {
                        activity.showLoading(false, "")
                        CardListFragment.isCardAdded = true
                        binding.loader.root.visibility = View.GONE
                        binding.tvConditions.visibility = View.GONE
                        binding.scrollView.visibility = View.GONE
                        binding.selectedDevice.root.visibility = View.GONE
                        binding.llNickName.root.visibility = View.VISIBLE
                        showAddCardTitle()
                    }
                }
            } else {
                activity.showLoading(false, "")
                handleSessionOrError(sdkResult.errorMessage)
            }
        }
    }

    /**
     * validationForBankAuth(): It handles the otp validation for bank auth
     *
     */
    private fun validationForBankAuth() {
        val etBox1 = binding.llBank.etBox1
        val etBox2 = binding.llBank.etBox2
        val etBox3 = binding.llBank.etBox3
        val etBox4 = binding.llBank.etBox4
        val etBox5 = binding.llBank.etBox5
        val etBox6 = binding.llBank.etBox6

        authCode =
            etBox1.text.toString().trim() + etBox2.text.toString().trim() + etBox3.text.toString()
                .trim() + etBox4.text.toString().trim() + etBox5.text.toString()
                .trim() + etBox6.text.toString().trim()

        etBox1.transformationMethod = AsteriskPasswordTransformationMethod()
        etBox2.transformationMethod = AsteriskPasswordTransformationMethod()
        etBox3.transformationMethod = AsteriskPasswordTransformationMethod()
        etBox4.transformationMethod = AsteriskPasswordTransformationMethod()
        etBox5.transformationMethod = AsteriskPasswordTransformationMethod()
        etBox6.transformationMethod = AsteriskPasswordTransformationMethod()

        UIHelper.setupOtpInput(etBox1, etBox2)
        UIHelper.setupOtpBoxes(listOf(etBox1, etBox2, etBox3, etBox4, etBox5, etBox6))
    }

    /**
     * verifyAuthenticationCode(): It verifies the entered otp by calling verifyAuthenticationCode API
     *
     */
    private fun verifyAuthenticationCode(otp: String) {
        authCode?.let {

            lifecycleScope.launch {
                if (activity.isFinishing) return@launch
                val sdkResult = WalletRepository.verifyAuthenticationCode(
                    context = activity,
                    digitizationReferenceNumber = tokenRefNumber.toString(),
                    wearableAppInstanceId = paymentId.toString(),
                    authenticationCode = otp
                )
                if (sdkResult.isSuccess) {
                    sdkResult.response?.let { verifyAuthenticationCodeResponse ->
                        handleVerifyAuthenticationCodeResponseFlow(verifyAuthenticationCodeResponse)
                    }
                } else {
                    activity.showLoading(false, "")
                    activity.showVerifyingBankLoading(false)
                    handleSessionOrError(sdkResult.errorMessage) {
                        activity.runOnUiThread {
                            handleVerifyAuthenticationCodeErrors(sdkResult.errorMessage)
                        }
                    }
                }
            }
        }
    }

    /**
     * Continues the bank-auth flow after authentication code verification succeeds or fails.
     *
     * @param verifyAuthenticationCodeResponse Wallet SDK verify-authentication response.
     */
    private fun handleVerifyAuthenticationCodeResponseFlow(verifyAuthenticationCodeResponse : VerifyAuthenticationCodeResponse) {
        if (verifyAuthenticationCodeResponse.statusMessage.isNullOrEmpty()) {
            activity.showLoading(false, "")
            activity.showVerifyingBankLoading(false)
            return
        }
        if (verifyAuthenticationCodeResponse.statusCode == SUCCESS_VALUE) {
            handleVerifyAuthenticationCodeSuccessResponseFlow(12000)
        } else {
            activity.showLoading(false, "")
            activity.showVerifyingBankLoading(false)
            handleVerifyAuthenticationCodeErrors(verifyAuthenticationCodeResponse.statusMessage)
        }
    }

    /**
     * Handles the error usecase of verify authentication code response.
     *
     */
    private fun handleVerifyAuthenticationCodeErrors(message : String? = "") {
        Toast.makeText(activity,message, Toast.LENGTH_SHORT).show()
        binding.llSelectOtp.root.visibility = View.GONE
        binding.llBank.root.visibility = View.VISIBLE
        clearOtpBoxes()
    }

    /**
     * Schedules notify-provision after successful OTP or 3DS verification.
     */
    private fun handleVerifyAuthenticationCodeSuccessResponseFlow(timeMillis: Long) {
        CoroutineScope(Dispatchers.IO).launch {
            delay(timeMillis)
            if (cardProvisionDataApiTriggered) return@launch
            cardProvisionDataApiTriggered = true

            if (!isNFC())
                fetchNotifyProvision()
            else fetchNFCNotifyProvision()
        }
    }

    /**
     * Generates a One-Time Password (OTP) for the ongoing digitization process.
     * This method calls the SecoraWallet SDK to generate the OTP linked to the current payment ID.
     * It handles both success and error callbacks to update the UI accordingly.
     * @param authenticationMethod The authentication method selected for generating the authentication code.
     */
    private fun generateAuthenticationCode(authenticationMethod: AuthenticationMethod) {
        authCode?.let {
            lifecycleScope.launch {
                if (activity.isFinishing) return@launch
                val sdkResult = WalletRepository.generateAuthenticationCode(
                    context = activity,
                    digitizationReferenceNumber = tokenRefNumber.toString(),
                    wearableAppInstanceId = paymentId.toString(),
                    authenticationMethod = authenticationMethod,
                )
                if (sdkResult.isSuccess) {
                    sdkResult.response?.let { authenticationResponse ->
                        handleGenerateAuthenticationCodeResponseFlow(authenticationResponse)
                    }
                } else {
                    activity.showVerifyingBankLoading(false)
                    handleSessionOrError(sdkResult.errorMessage) {
                        Toast.makeText(activity,sdkResult.errorMessage, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    /**
     * Shows the authentication Code entry UI after a successful generateAuthenticationCode SDK response.
     *
     * @param authenticationResponse Wallet SDK authentication response for the selected method.
     */
    private fun handleGenerateAuthenticationCodeResponseFlow(authenticationResponse : GenerateAuthenticationCodeResponse) {
        if (authenticationResponse.statusMessage.isNullOrEmpty()) {
            activity.showVerifyingBankLoading(false)
            return
        }
        if (authenticationResponse.statusCode != SUCCESS_VALUE) {
            Toast.makeText(activity,authenticationResponse.statusMessage, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Decodes a Base64-encoded image string and displays it inside the card image view.
     * Used for showing the wearable card image after digitization or provisioning.
     *
     * @param image The Base64-encoded image string from backend or SDK response.
     */
    fun getWearableImage(image: String) {
        try {
            val imageBytes = Base64.decode(image, Base64.DEFAULT)
            Glide.with(requireContext())
                .load(imageBytes)
                .into(binding.selectedDevice.cardImageView)
        } catch (e: IllegalArgumentException) {
            logger.noStackTraceLog("GetWearableImage ", e)
        }
    }

    /**
     * Fetches any pending card-related tasks (e.g., suspend/delete operations) from the backend.
     *
     * This method checks whether the card has any pending actions that need user acknowledgment or system processing.
     * It makes two variants of API calls based on whether the `digitizeref` is available or not.
     *
     * @param seId The Secure Element ID of the connected device.
     * @param digitizeRef The digitization reference number of the card. If empty or "null", an alternate API is used.
     *
     * - Shows loading while fetching tasks.
     * - On success, processes any `deleteScriptList` from response.
     * - If tasks exist, invokes [acknowledgePendingTask] with the first scriptId and digitizeRef.
     * - On error or empty response, stops the loading and optionally shows a message.
     */
    private fun fetchPendingTasks(seId: String, digitizeRef: String, status: String) {

        runWhenDeviceReady(
            onReady = {
                handleFetchPendingTasksFlow(seId, digitizeRef, status)
            },
            onFailed = {

            })

    }

    /**
     * Processes the wallet SDK pending-task response for terms-screen delete or cleanup flows.
     *
     * @param response      Pending-task response from the wallet SDK.
     * @param seId          Secure element ID for the linked device.
     * @param digitizeRef   Digitization reference number for the card.
     * @param status        Current card or operation status.
     */
    private fun handleFetchPendingTasksFlow(
        seId: String,
        digitizeRef: String,
        status: String
    ) {
        lifecycleScope.launch {
            val sdkResult = WalletRepository.fetchPendingTasks(
                context = activity,
                seId = seId,
                digitizationReferenceNumber = sanitizeDigitizeRef(digitizeRef)
            )
            if (sdkResult.isSuccess) {
                sdkResult.response?.let { fetchPendingTasksResponse ->
                    if (fetchPendingTasksResponse.statusMessage.isNullOrEmpty()) return@launch
                    activity.runOnUiThread {
                        processPendingTaskResponse(fetchPendingTasksResponse, seId, status)
                    }
                }
            } else {
                handleSessionOrError(sdkResult.errorMessage)
            }
        }
    }

    /**
     * Sanitizes the digitization reference string by checking for blank or invalid values.
     *
     * @param digitizeRef The digitization reference number as a string.
     * @return The sanitized reference number, or null if it’s blank or equals "null".
     */
    private fun sanitizeDigitizeRef(digitizeRef: String): String? {
        return if (digitizeRef.isBlank() || digitizeRef.equals("null", ignoreCase = true)) {
            null
        } else {
            digitizeRef
        }
    }

    /**
     * Processes the `FetchPendingTasksResponse` from the SDK.
     * Determines the next step based on the response’s status message.
     *
     * @param response The pending task response.
     * @param seId Secure Element ID.
     * @param status Current status of the card or operation.
     */
    private fun processPendingTaskResponse(
        response: FetchPendingTasksResponse,
        seId: String,
        status: String
    ) {
        when (response.statusMessage) {
            CommonResponse.SUCCESS.response -> {
                handleSuccessfulPendingTask(response, seId, status)
            }

            else -> {
                logger.info("Response status message: ${response.statusMessage}")
            }
        }
    }

    /**
     * Handles a successful pending task response when delete scripts are available.
     * Extracts the script details and acknowledges the task to complete the flow.
     *
     * @param response The successful pending task response.
     * @param seId Secure Element ID.
     * @param status Current task status.
     */
    private fun handleSuccessfulPendingTask(
        response: FetchPendingTasksResponse,
        seId: String,
        status: String
    ) {
        if (response.deleteScriptList.isNotEmpty()) {
            val scriptId = response.deleteScriptList[0].scriptId
            val digitizeRef = response.deleteScriptList[0].digitizationReferenceNumber
            scriptId?.let { scriptIdInt ->
                acknowledgePendingTask(seId, scriptIdInt, digitizeRef.toString(), status)
            }
        }
    }

    /**
     * Acknowledges a pending task received from [fetchPendingTasks] for a card.
     *
     * This confirms that the pending operation (like deletion) can be completed, as per server request.
     *
     * @param seId The Secure Element ID of the connected device.
     * @param scriptId The script identifier provided by backend indicating which operation to acknowledge.
     * @param digitizeRef The digitization reference number of the card being operated upon.
     *
     * - Sends the acknowledgment to backend via SDK.
     * - Handles success and failure via [UiCallback].
     * - If response is successful, proceed silently.
     * - Otherwise, shows a user-friendly message.
     */
    private fun acknowledgePendingTask(
        seId: String,
        scriptId: Int,
        digitizeRef: String,
        status: String
    ) {
        lifecycleScope.launch {
            if (activity.isFinishing) return@launch
            val sdkResult = WalletRepository.acknowledgePendingTask(
                context = activity,
                seId = seId,
                scriptId = scriptId.toLong(),
                digitizationReferenceNumber = digitizeRef,
                provisionStatus = status
            )
            if (sdkResult.isSuccess) {
                sdkResult.response?.let { acknowledgePendingTaskResponse ->
                    when (acknowledgePendingTaskResponse.statusMessage) {
                        CommonResponse.SUCCESS.response -> {
                            // Success case - no action needed
                        }

                        else -> {
                            logger.info("Response status message: ${acknowledgePendingTaskResponse.statusMessage}")
                            // Handle other response cases
                        }
                    }
                }
            } else {
                handleSessionOrError(sdkResult.errorMessage)
            }
        }
    }

    /**
     * Returns every non-empty APDU command group from the notify-provision response,
     * preserving backend order so all scripts (1, 2, 3, ...) can be executed sequentially.
     *
     * @param response Notify-provision response from the wallet SDK.
     * @return List of [ApduCommands] groups that contain at least one APDU line.
     */
    private fun getProvisionApduCommandGroups(
        response: FetchProvisionedDataResponse
    ): List<ApduCommands> {
        return response.apduCommands
            .orEmpty()
            .filter { !it.apduLines.isNullOrEmpty() }
    }

    /**
     * Transforms one [ApduCommands] group into the JSON byte array consumed by
     * [com.infineon.secora.wallet.utils.scripthandler.ScriptHandler.executeScript].
     *
     * @param apduCommands One applet APDU command group from notify-provision.
     * @return A UTF-8 encoded JSON byte array ready for SE script execution.
     */
    fun transformJsonBackFromBase64(apduCommands: ApduCommands?): ByteArray {
        if (apduCommands == null || apduCommands.apduLines.isNullOrEmpty()) {
            logger.debug("apduCommands is null or empty, returning empty byte array")
            return ByteArray(0)
        }

        val scriptData = Gson().toJson(apduCommands)
        val input = JSONObject(scriptData)
        val apduList = input.getJSONArray(JsonKey.APDU_LINES)
        val newArray = JSONArray()

        for (i in 0 until apduList.length()) {
            val item = apduList.getJSONObject(i)
            val newItem = JSONObject().apply {
                put(JsonKey.APDU_SEQ_NO, i + 1)
                put(JsonKey.APDU, item.optString(JsonKey.APDU_COMMAND))
                put(JsonKey.COMMAND_DESCRIPTION, "")
            }
            newArray.put(newItem)
        }

        return JSONObject().apply {
            put(JsonKey.APDU_LIST, newArray)
        }.toString().toByteArray(Charsets.UTF_8)
    }

    /**
     * Deletes a digitized card from the wallet both locally and through the SecoraWallet SDK.
     * This method updates the card’s status (e.g., DELETED or DEVICE_STOLEN) and handles
     * retry logic for the delete script execution.
     *
     * @param activity The parent [MainActivity] context for UI operations.
     * @param status The new status for the card (e.g., "DELETED").
     * @param tokenRefNumber The digitization reference number identifying the card.
     */
    fun deleteCard(activity: MainActivity, status: String, tokenRefNumber: String) {
        alertDialog?.dismiss()
        val trimmedRef = tokenRefNumber.trim()
        if (status == DELETED_STATUS && trimmedRef.isNotEmpty()) {
            DigitizationDeleteFlowGate.markTermsClientDeleteStarted(trimmedRef)
        }
        activity.showLoading(true, activity.getString(R.string.text_please_wait))
        if (status == DELETED_STATUS && trimmedRef.isNotEmpty() && isAdded) {
            hideTermsUiForDeletionFlow()
        }

        if (!isNFC() &&
            !BluetoothStateManager.isBluetoothTurnedOn(activity)
        ) {
            abortProvisionCleanupWithoutBle(
                tokenRefNumber = tokenRefNumber,
                status = status,
                hostActivity = activity
            )
            return
        }

        runWhenDeviceReadyForProvisionAbort(
            onReady = {
                handleUpdateCardStatusFLow(
                    activity, status, tokenRefNumber, skipSeScriptsWhenDisconnected = false
                )
            },
            onProceedWithoutBle = {
                abortProvisionCleanupWithoutBle(tokenRefNumber, status, activity)
            }
        )
    }

    /**
     * Marks the card deleted on the backend without running SE delete scripts or acknowledgements
     * when BLE is unavailable (same navigation as terms Cancel).
     */
    private fun abortProvisionCleanupWithoutBle(
        tokenRefNumber: String,
        status: String = DELETED_STATUS,
        hostActivity: MainActivity = requireActivity() as MainActivity
    ) {
        if (!isAdded) return
        DigitizationDeleteFlowGate.clearTermsClientDelete()
        checkCancelBtn = true
        hostActivity.showLoading(true, hostActivity.getString(R.string.text_please_wait))
        lifecycleScope.launch {
            handleUpdateCardStatusFLow(
                hostActivity, status, tokenRefNumber, skipSeScriptsWhenDisconnected = true
            )
        }
    }

    /**
     * Starts update-card-status cleanup by fetching pending delete scripts for the card.
     *
     * @param tokenRefNumber Digitization reference number for provision abort cleanup.
     * @param status         Current card status passed from the cancel/abort flow.
     */
    private fun handleUpdateCardStatusFLow(
        activity: MainActivity,
        status: String,
        tokenRefNumber: String,
        skipSeScriptsWhenDisconnected: Boolean = false
    ) {

        // Run database operation and API call on background thread to avoid UI lag.
        // Use [activity] for Context, not [requireContext]: the BLE/script callback can resume
        // after the fragment is detached, in which case requireContext() throws.
        lifecycleScope.launch(AppDispatchers.IO) {
            if (activity.isFinishing) return@launch

            val selectedCard = StorageRepository.getLocalCardListForStatusApi(
                activity,
                tokenRefNumber,
                paymentId.toString()
            )
            val deviceDetails = DeviceDetails(
                connected = isNFC() || BluetoothStateManager.isConnected
            )

            val sdkResult = WalletRepository.updateCardStatus(
                context = activity,
                status = status,
                cardList = selectedCard,
                wearableAppInstanceId = paymentId.toString(),
                digitizationReferenceNumber = tokenRefNumber,
                pnoType = pnoType(),
                deviceDetails = deviceDetails
            )

            if (sdkResult.isSuccess) {
                handleUpdateCardStatusResponse(
                    sdkResult.response,
                    tokenRefNumber,
                    skipSeScriptsWhenDisconnected
                )
            } else {
                activity.runOnUiThread {
                    if (activity.isFinishing) return@runOnUiThread
                    cardProvisionDataApiTriggered = false
                    isScriptRunning.set(false)
                    if (skipSeScriptsWhenDisconnected || isOffline()) {
                        finishTermsProvisionAbortCleanup(tokenRefNumber)
                        return@runOnUiThread
                    }
                    DigitizationDeleteFlowGate.clearTermsClientDelete()
                    activity.showLoading(false, "")
                    handleSessionOrError(sdkResult.errorMessage) {
                        statusDialog(activity, sdkResult.errorMessage)
                    }
                }
            }
        }
    }


    /**
     * Executes delete scripts returned by update-card-status and acknowledges each step.
     *
     * @param response        Update-card-status response containing delete scripts.
     * @param tokenRefNumber  Digitization reference number for the card being cleaned up.
     * @param scriptIndex     Index of the current delete script in the response list.
     */
    private fun handleUpdateCardStatusResponse(
        updateCardStatusResponse: UpdateCardStatusResponse?,
        tokenRefNumber: String,
        skipSeScriptsWhenDisconnected: Boolean = false
    ) {
        if (updateCardStatusResponse == null) {
            if (skipSeScriptsWhenDisconnected || isOffline()) {
                finishTermsProvisionAbortCleanup(tokenRefNumber)
                return
            }
            DigitizationDeleteFlowGate.clearTermsClientDelete()
            activity.showLoading(false, "")
            return
        }

        when (updateCardStatusResponse.statusMessage) {
            CommonResponse.SUCCESS.response -> {
                if (skipSeScriptsWhenDisconnected || shouldSkipSeDeleteScriptAndAcknowledgement()) {
                    finishTermsProvisionAbortCleanup(tokenRefNumber)
                    return
                }
                // Execute each delete script from updateCardStatus sequentially (BLE or NFC)
                if (!isNFC()) {
                    executeDeleteScriptWithRetry(
                        updateCardStatusResponse, activity, tokenRefNumber, scriptIndex = 0, attemptIndex = 0
                    )
                } else {
                    executeDeleteScriptWithRetryNfc(
                        updateCardStatusResponse, activity, tokenRefNumber, scriptIndex = 0, attemptIndex = 0
                    )
                }
            }

            else -> {
                if (skipSeScriptsWhenDisconnected) {
                    finishTermsProvisionAbortCleanup(tokenRefNumber)
                    return
                }
                DigitizationDeleteFlowGate.clearTermsClientDelete()
                activity.showLoading(false, "")
            }
        }
    }

    /**
     * Runs main-thread follow-up after all terms-screen delete scripts complete.
     *
     * @param activity       Host activity for loading UI and pending-task refresh.
     * @param tokenRefNumber Digitization reference number for provision-abort cleanup.
     * @param response       Update-card-status response that owned the delete scripts.
     */
    private fun termsOnDeleteScriptListCompleteOnMainThread(
        activity: MainActivity,
        tokenRefNumber: String,
        response: UpdateCardStatusResponse
    ) {
        activity.runOnUiThread {
            activity.showLoading(true, activity.getString(R.string.text_please_wait))
            fetchPendingTasks(seId.toString(), tokenRefNumber, SUCCESS)
            if (isAdded) handleDeleteScriptResult(true, response, activity, tokenRefNumber)
            else DigitizationDeleteFlowGate.clearTermsClientDelete()
        }
    }

    /**
     * Creates a [ScriptHandler] configured for terms-screen delete-script execution.
     *
     * @param activity Host activity for BLE script callbacks.
     * @return Script handler used for delete-script execution on the terms screen.
     */
    private fun createTermsDeleteScriptHandler(activity: MainActivity): ScriptHandler {
        return ScriptHandler(
            activity,
            object : ScriptHandler.Callbacks {
                override fun showLoading(show: Boolean, msg: String) {
                    // Empty callback to avoid conflicts with centralized loading
                }

                override fun showToast(message: String) {
                    Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
                }

                override fun updateLogs(message: String) {
                    logger.debug("ScriptHandler: $message")
                }
            }
        )
    }

    /**
     * Handles successful BLE delete-script completion on the terms screen.
     *
     * @param success        Whether the delete script reported success.
     * @param activity       Host activity for loading UI and follow-up API calls.
     * @param response       Update-card-status response containing remaining scripts.
     * @param deleteList     Delete scripts returned by update-card-status.
     * @param scriptIndex    Index of the script that just completed.
     * @param attemptIndex   Zero-based attempt index for the current script.
     * @param tokenRefNumber Digitization reference number for the card.
     */
    private fun handleTermsBleDeleteHandlerPostedWork(
        success: Boolean,
        activity: MainActivity,
        response: UpdateCardStatusResponse,
        deleteList: List<DeleteScriptBase>,
        scriptIndex: Int,
        attemptIndex: Int,
        tokenRefNumber: String
    ) {
        StorageRepository.clearString(key = PreferenceKey.INSTALL_SCRIPT)

        if (success) {
            if (!shouldSkipSeDeleteScriptAndAcknowledgement()) {
                acknowledgeSingleUpdateCardDeleteScript(deleteList[scriptIndex], tokenRefNumber)
            }
            val next = scriptIndex + 1
            if (next < deleteList.size) {
                activity.showLoading(true, activity.getString(R.string.text_deleting_card))
                executeDeleteScriptWithRetry(response, activity, tokenRefNumber, next, 0)
            } else {
                activity.showLoading(true, activity.getString(R.string.text_please_wait))
                fetchPendingTasks(seId.toString(), tokenRefNumber, SUCCESS)
                DigitizationDeleteFlowGate.clearTermsClientDelete()
                handleDeleteScriptResult(true, response, activity, tokenRefNumber)
            }
            return
        }
        activity.showLoading(false, "")
        fetchPendingTasks(seId.toString(), tokenRefNumber, FAILED)
        handleDeleteScriptResult(
            false, response, activity, tokenRefNumber, scriptIndex, attemptIndex
        )
    }

    /**
     * Handles BLE delete-script failures on the terms screen, including one retry per script.
     *
     * @param throwable      Error thrown by delete-script execution.
     * @param attemptIndex   Zero-based attempt index for the current script.
     * @param response       Update-card-status response containing delete scripts.
     * @param activity       Host activity for dialogs and loading UI.
     * @param tokenRefNumber Digitization reference number for the card.
     * @param scriptIndex    Index of the failed script.
     */
    private fun handleTermsBleDeleteScriptExceptionally(
        throwable: Throwable,
        attemptIndex: Int,
        response: UpdateCardStatusResponse,
        activity: MainActivity,
        tokenRefNumber: String,
        scriptIndex: Int
    ) {
        logger.debug("delete card: Exception=${throwable.message} (attempt ${attemptIndex + 1})")
        StorageRepository.clearString(key = PreferenceKey.INSTALL_SCRIPT)

        if (attemptIndex == 0) {
            handleTheScriptExecutionRepeatedRetryFlow(
                response, activity, tokenRefNumber, scriptIndex, attemptIndex = 1
            )
            return
        }
        logger.debug("delete card: Final failure after retry")
        logger.debug(
            "delete card: Exception=${throwable.message}, " +
                "BluetoothStateManager.isConnected=${BluetoothStateManager.isConnected}"
        )
        activity.showLoading(false, "")
        DigitizationDeleteFlowGate.clearTermsClientDelete()
        statusDialog(
            activity,
            activity.getString(R.string.text_unable_to_delete)
        )
        fetchPendingTasks(seId.toString(), tokenRefNumber, SUCCESS_MESSAGE)
        if (isAdded) {
            navigateToPaymentFragment()
        }
    }

    /**
     * Handles successful NFC delete-script completion on the terms screen.
     *
     * @param response       Update-card-status response containing remaining scripts.
     * @param tokenRefNumber Digitization reference number for the card.
     * @param scriptIndex    Index of the script that just completed.
     */
    private fun handleTermsNfcDeleteSuccessPostedWork(
        activity: MainActivity,
        response: UpdateCardStatusResponse,
        deleteList: List<DeleteScriptBase>,
        scriptIndex: Int,
        tokenRefNumber: String
    ) {
        StorageRepository.clearString(key = PreferenceKey.INSTALL_SCRIPT)

        if (!shouldSkipSeDeleteScriptAndAcknowledgement()) {
            acknowledgeSingleUpdateCardDeleteScript(deleteList[scriptIndex], tokenRefNumber)
        }
        val next = scriptIndex + 1
        if (next < deleteList.size) {
            activity.showLoading(true, activity.getString(R.string.text_deleting_card))
            executeDeleteScriptWithRetryNfc(response, activity, tokenRefNumber, next, 0)
        } else {
            activity.showLoading(true, activity.getString(R.string.text_please_wait))
            fetchPendingTasks(seId.toString(), tokenRefNumber, SUCCESS)
            DigitizationDeleteFlowGate.clearTermsClientDelete()
            handleDeleteScriptResult(true, response, activity, tokenRefNumber)
        }
    }

    /**
     * Handles NFC delete-script errors on the terms screen.
     *
     * @param error          Error message from NFC script execution.
     * @param response       Update-card-status response containing delete scripts.
     * @param tokenRefNumber Digitization reference number for the card.
     * @param scriptIndex    Index of the failed script.
     * @param attemptIndex   Zero-based attempt index for the current script.
     */
    private fun handleTermsNfcDeleteOnError(
        activity: MainActivity,
        response: UpdateCardStatusResponse,
        deleteList: List<DeleteScriptBase>,
        scriptIndex: Int,
        attemptIndex: Int,
        tokenRefNumber: String,
        error: String
    ) {
        hideNfcSheet()
        logger.debug(
            "delete card NFC: Error=$error (script ${scriptIndex + 1}/${deleteList.size}, attempt ${attemptIndex + 1})"
        )
        StorageRepository.clearString(key = PreferenceKey.INSTALL_SCRIPT)

        if (attemptIndex == 0) {
            logger.debug("First NFC attempt failed, retrying same script...")
            executeDeleteScriptWithRetryNfc(
                response,
                activity,
                tokenRefNumber,
                scriptIndex,
                1
            )
            return
        }
        logger.debug("delete card NFC: Final failure")
        activity.showLoading(false, "")
        DigitizationDeleteFlowGate.clearTermsClientDelete()

        statusDialog(
            activity,
            activity.getString(R.string.text_unable_to_delete)
        )

        fetchPendingTasks(
            seId.toString(),
            tokenRefNumber,
            SUCCESS_MESSAGE
        )

        if (isAdded) {
            navigateToPaymentFragment()
        }
    }

    /**
     * Executes delete scripts from [updateCardStatus] response sequentially (one list entry at a time),
     * with one BLE retry per script ([attemptIndex] 0 then 1).
     */
    private fun executeDeleteScriptWithRetry(
        response: UpdateCardStatusResponse,
        activity: MainActivity,
        tokenRefNumber: String,
        scriptIndex: Int,
        attemptIndex: Int
    ) {
        val deleteList = response.deleteScriptList.orEmpty()
        if (deleteList.isEmpty()) {
            termsOnDeleteScriptListCompleteOnMainThread(activity, tokenRefNumber, response)
            return
        }

        if (scriptIndex >= deleteList.size) {
            termsOnDeleteScriptListCompleteOnMainThread(activity, tokenRefNumber, response)
            return
        }

        val jsonBytes = extractJsonBytes1(response, scriptIndex)
        StorageRepository.saveString(PreferenceKey.INSTALL_SCRIPT, jsonBytes.contentToString())

        if (jsonBytes == null || jsonBytes.isEmpty()) {
            activity.runOnUiThread {
                handleDeleteScriptFailure(response, activity, tokenRefNumber, scriptIndex, attemptIndex)
            }
            return
        }

        val scriptHandler = createTermsDeleteScriptHandler(activity)
        activity.showLoading(true, activity.getString(R.string.text_deleting_card))

        scriptHandler.deleteScriptOnTarget(seId, jsonBytes).thenAccept { success ->
            activity.runOnUiThread {
                logger.debug(
                    "delete card: Success=$success (script ${scriptIndex + 1}/${deleteList.size}, attempt ${attemptIndex + 1})"
                )

                Handler(Looper.getMainLooper()).post {
                    handleTermsBleDeleteHandlerPostedWork(
                        success,
                        activity,
                        response,
                        deleteList,
                        scriptIndex,
                        attemptIndex,
                        tokenRefNumber
                    )
                }
            }
        }.exceptionally { throwable ->
            activity.runOnUiThread {
                handleTermsBleDeleteScriptExceptionally(
                    throwable ?: Exception("unknown"),
                    attemptIndex,
                    response,
                    activity,
                    tokenRefNumber,
                    scriptIndex
                )
            }
            null
        }
    }

    /**
     * Retries the same delete script once before finalizing terms-screen delete failure.
     *
     * @param response       Update-card-status response containing delete scripts.
     * @param tokenRefNumber Digitization reference number for the card.
     * @param scriptIndex    Index of the script to retry.
     */
    private fun handleTheScriptExecutionRepeatedRetryFlow(
        response: UpdateCardStatusResponse,
        activity: MainActivity,
        tokenRefNumber: String,
        scriptIndex: Int,
        attemptIndex: Int
    ) {
        logger.debug("First attempt failed, retrying same script...")
        if (!isNFC()) {
            executeDeleteScriptWithRetry(response, activity, tokenRefNumber, scriptIndex, attemptIndex)
        } else {
            executeDeleteScriptWithRetryNfc(response, activity, tokenRefNumber, scriptIndex, attemptIndex)
        }
    }

    /**
     * Handles the result of a delete script execution.
     * If successful, navigate back to the Payment screen.
     * Otherwise, retries or handles failure depending on the attempt index.
     */
    private fun handleDeleteScriptResult(
        success: Boolean,
        response: UpdateCardStatusResponse,
        activity: MainActivity,
        tokenRefNumber: String,
        scriptIndex: Int = 0,
        attemptIndex: Int = 0
    ) {
        if (success) {
            if (isAdded) {
                activity.lifecycleScope.launch {
                    StorageRepository.removeNicknameForCard(activity, paymentId.toString(), tokenRefNumber)
                }
            }
            navigateToPaymentFragment()
        } else {
            handleDeleteScriptFailure(response, activity, tokenRefNumber, scriptIndex, attemptIndex)
        }
    }

    /**
     * Handles a failed delete script execution.
     * Retries the operation once for the same script; if the second attempt also fails,
     * it shows an error dialog and triggers pending task retrieval.
     */
    private fun handleDeleteScriptFailure(
        response: UpdateCardStatusResponse,
        activity: MainActivity,
        tokenRefNumber: String,
        scriptIndex: Int,
        attemptIndex: Int
    ) {
        if (attemptIndex == 0) {
            logger.debug("First attempt failed, retrying...")
            if (!isNFC()) {
                executeDeleteScriptWithRetry(response, activity, tokenRefNumber, scriptIndex, 1)
            } else {
                executeDeleteScriptWithRetryNfc(response, activity, tokenRefNumber, scriptIndex, 1)
            }
        } else {
            logger.debug("Delete card: Final failure after retry")
            StorageRepository.clearString(key = PreferenceKey.INSTALL_SCRIPT)

            DigitizationDeleteFlowGate.clearTermsClientDelete()
            statusDialog(
                activity,
                activity.getString(R.string.text_unable_to_delete)
            )
            fetchPendingTasks(seId.toString(), tokenRefNumber, SUCCESS_MESSAGE)
            navigateToPaymentFragment()
        }
    }

    /**
     * Extracts and decodes JSON byte data from a Base64-encoded delete script
     * in an [UpdateCardStatusResponse].
     *
     * @param scriptIndex Index into [UpdateCardStatusResponse.deleteScriptList] for multi-step deletes.
     */
    private fun extractJsonBytes1(response: UpdateCardStatusResponse, scriptIndex: Int): ByteArray? {
        return try {
            val scriptData = response.deleteScriptList?.getOrNull(scriptIndex)?.scriptData
            if (scriptData.isNullOrEmpty()) {
                logger.debug("scriptData is null or empty at index $scriptIndex")
                return null
            }

            ScriptDataParser.decodeToJsonBytes(scriptData)?.also {
                val decodedString = String(it, Charsets.UTF_8)
                logger.debug("Decoded scriptData -> $decodedString")
            }
        } catch (e: Exception) {
            logger.noStackTraceLog("extractJsonBytes1 ", e)
            null
        }
    }

    /**
     * Returns `true` when the device currently has no network connection.
     */
    private fun isOffline(): Boolean = !isNetworkAvailable(context ?: activity)

    /**
     * Aborts the terms-screen provisioning via [abortTermsProvisionOffline] when offline.
     *
     * @param tokenRefNumber Digitization reference number for the card being provisioned.
     * @return `true` when the device was offline and the flow was aborted, `false` otherwise.
     */
    private fun abortIfOffline(tokenRefNumber: String): Boolean {
        if (!isOffline()) return false
        abortTermsProvisionOffline(tokenRefNumber)
        return true
    }

    /**
     * Aborts the terms-screen provisioning when there is no network: tells the user why and leaves
     * the screen, so it never stays on a dead end (the backend cleanup is retried via get-pending-task).
     *
     * @param tokenRefNumber Digitization reference number for the aborted card.
     */
    private fun abortTermsProvisionOffline(tokenRefNumber: String) {
        checkCancelBtn = true
        cardProvisionDataApiTriggered = false
        isScriptRunning.set(false)
        showToast(getString(R.string.data_enable))
        finishTermsProvisionAbortCleanup(tokenRefNumber)
    }

    /**
     * Completes terms-screen provision-abort cleanup and navigates away from the flow.
     *
     * @param tokenRefNumber Digitization reference number for the aborted card.
     */
    private fun finishTermsProvisionAbortCleanup(tokenRefNumber: String) {
        DigitizationDeleteFlowGate.clearTermsClientDelete()
        activity.showLoading(false, "")
        lifecycleScope.launch {
            handleFetchPendingTasksFlow(seId.toString(), tokenRefNumber, SUCCESS_MESSAGE)
            if (isAdded) {
                navigateToPaymentFragment()
            }
        }
    }

    /**
     * Navigates to the payment fragment after successful terms-screen card provisioning.
     */
    private fun navigateToPaymentFragment() {
        if (::activity.isInitialized && !activity.isFinishing) {
            activity.showLoading(false, "")
        }
        if (!isAdded) return
        if (findNavController().currentDestination?.id != R.id.termsFragment) return
        try {
            val nav = findNavController()
            nav.getBackStackEntry(R.id.cardListFragment).savedStateHandle[
                DigitizationDeleteFlowGate.POST_TERMS_DELETE_REFRESH_KEY
            ] = true
            nav.popBackStack()
        } catch (e: Exception) {
            logger.debug("Navigation error: ${e.message}")
        }
    }

    /**
     * Displays a confirmation dialog before deleting a card.
     * The dialog only shows an OK button (no cancel) and executes [deleteCard] upon confirmation.
     *
     * @param message The message displayed inside the dialog.
     * @param digitizationReferenceNumberDelete The reference number of the card to delete.
     */
    fun deleteDialog(
        message: String,
        digitizationReferenceNumberDelete: String
    ) {
        requireActivity().runOnUiThread {
            val currentActivity = requireActivity()
            if (!currentActivity.isFinishing) {
                val dialogViewBinding = DialogCommonMessageBinding.inflate(layoutInflater)
                val alertDialog = Dialog(requireContext()).apply {
                    requestWindowFeature(Window.FEATURE_NO_TITLE)
                    setContentView(dialogViewBinding.root)
                    setCancelable(false)
                }

                dialogViewBinding.txtTitle.text = getString(R.string.text_secora_wallet)
                dialogViewBinding.txtMessage.text = message

                // Hide the cancel button
                dialogViewBinding.txtCancel.visibility = View.GONE

                // Center the OK button by adjusting its layout parameters
                dialogViewBinding.txtOK.let { okButton ->
                    val layoutParams = okButton.layoutParams
                    if (layoutParams is LinearLayout.LayoutParams) {
                        layoutParams.gravity = Gravity.CENTER_HORIZONTAL
                        layoutParams.width = LinearLayout.LayoutParams.WRAP_CONTENT
                        layoutParams.setMargins(0, 0, 0, 0)
                        okButton.layoutParams = layoutParams
                    }

                    // Set text alignment to center
                    okButton.gravity = Gravity.CENTER
                }

                dialogViewBinding.txtOK.setOnClickListener {
                    deleteCard(
                        requireActivity() as MainActivity,
                        DELETED_STATUS, digitizationReferenceNumberDelete
                    )
                    alertDialog.dismiss()
                }

                alertDialog.showSecure()
            }
        }
    }

    /**
     * Displays a generic non-cancelable alert dialog with a title and message.
     *
     * @param title The dialog title (e.g., app name or status).
     * @param message The dialog body text.
     * @param onOkClicked Optional action run after the dialog is dismissed with OK.
     */
    fun showAlertDialog(title: String, message: String, onOkClicked: (() -> Unit)? = null) {
        (activity as? Activity)?.runOnUiThread {
            val dialogViewBinding = DialogCommonMessageBinding.inflate(layoutInflater)
            val alertDialog = Dialog(requireContext()).apply {
                requestWindowFeature(Window.FEATURE_NO_TITLE)
                setContentView(dialogViewBinding.root)
                setCancelable(false)
                window?.setBackgroundDrawableResource(android.R.color.transparent)
            }

            dialogViewBinding.txtTitle.text = title
            dialogViewBinding.txtMessage.text = message
            dialogViewBinding.txtCancel.visibility = View.GONE
            dialogViewBinding.view.visibility = View.GONE

            dialogViewBinding.txtOK.setOnClickListener {
                alertDialog.dismiss()
                if (activeAlertDialog === alertDialog) {
                    activeAlertDialog = null
                }
                // The screen may be gone by now (e.g. a notification opened another one); skip navigation then.
                if (isAdded && view != null) {
                    onOkClicked?.invoke()
                }
            }
            activeAlertDialog = alertDialog
            alertDialog.showSecure()
        }
    }

    /**
     * Checks if a given nickname already exists for the same payment app instance.
     *
     * @param nickname The nickname to check for duplication.
     * @param wearableAppInstanceId The wearable app instance ID used to scope the nickname.
     * @return True if the nickname already exists for this instance, false otherwise.
     */
    private suspend fun isNicknameDuplicate(nickname: String, wearableAppInstanceId: String, cardId: String): Boolean {
        return StorageRepository.isNicknameDuplicate(
            context = requireContext(),
            nickname = nickname,
            paymentAppInstanceId = wearableAppInstanceId,
            cardId = cardId
        )
    }

    /**
     * Acknowledges one executed delete script from [UpdateCardStatusResponse] (multi-step delete).
     */
    private fun acknowledgeSingleUpdateCardDeleteScript(script: DeleteScriptBase, tokenRefNumber: String) {
        try {
            script.scriptId?.let { scriptId ->
                val digitizeRef = script.digitizationReferenceNumber
                    ?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
                    ?: tokenRefNumber
                acknowledgePendingTask(
                    seId.toString(),
                    scriptId,
                    digitizeRef,
                    SUCCESS_MESSAGE
                )
            }
        } catch (e: Exception) {
            logger.debug("Error acknowledging delete script success: ${e.message}")
        }
    }

    /** Dialog opened by [showAlertDialog]; dismissed in [onDestroyView] so the window is not leaked. */
    private var activeAlertDialog: Dialog? = null

    private val btStateListener: () -> Unit = {
        if (isAdded) {
            updateBluetoothIconState()
        }
    }

    /**
     * Lifecycle callback:
     * Registers Bluetooth UI state listener when Fragment becomes visible.
     */
    override fun onStart() {
        super.onStart()
        BluetoothUiStateManager.register(requireContext(), btStateListener)
    }

    /**
     * Lifecycle callback:
     * Unregisters Bluetooth UI listener to avoid leaks.
     */
    override fun onStop() {
        super.onStop()
        BluetoothUiStateManager.unregister(btStateListener)
    }

    /**
     * Updates Bluetooth icon: green when BT is on and the selected device (header) is connected, black when BT off or that device disconnected.
     */
    private fun updateBluetoothIconState() {
        val selectedSeId = StorageRepository.readString(PreferenceKey.DEVICE_SE_ID)
        val showConnected = BluetoothStateManager.isBluetoothTurnedOn(requireContext())
            && BluetoothStateManager.isDeviceConnected(selectedSeId, requireContext())
        val iconRes = if (isNFC())
            R.drawable.icon_nfc
        else if (showConnected) {
            R.drawable.ic_bluetooth_connected
        } else {
            R.drawable.ic_bluetooth_disconnected
        }
        binding.selectedDevice.imgBluetooth.setImageResource(iconRes)
        binding.selectedDevice.imgBluetooth.clearColorFilter()
    }

    /**
     * Clears all OTP input fields and resets the focus to the first OTP box.
     *
     * This method removes any existing text from the six OTP input fields
     * and ensures the cursor is placed back in the first field for fresh input.
     */
    private fun clearOtpBoxes() {
        val otpBoxes = listOf(
            binding.llBank.etBox1,
            binding.llBank.etBox2,
            binding.llBank.etBox3,
            binding.llBank.etBox4,
            binding.llBank.etBox5,
            binding.llBank.etBox6
        )

        otpBoxes.forEach { it.text?.clear() }
        otpBoxes.first().requestFocus()
    }

    /**
     * Fetches notify-provision data for NFC wearables and continues the MCM script flow.
     */
    private fun fetchNFCNotifyProvision() {
        val safeContext = context ?: return

        paymentId?.let {
            tokenRefNumber?.let { it1 ->

                lifecycleScope.launch {
                    val sdkResult = WalletRepository.fetchProvisionedData(
                        context = safeContext,
                        wearableAppInstanceId = it,
                        digitizationReferenceNumber = it1
                    )
                    if (sdkResult.isSuccess) {
                        sdkResult.response?.let { fetchProvisionedDataResponse ->
                            handleSuccessFlowNFCProvisionedData(fetchProvisionedDataResponse)
                        }
                    } else {
                        activity.showLoading(false, "")
                        handleSessionOrError(sdkResult.errorMessage)
                    }
                }
            }
        }
    }

    /**
     * Continues NFC notify-provision when APDU commands are present; otherwise shows MCM failure UI.
     *
     * @param response Notify-provision response from the wallet SDK.
     */
    private fun handleSuccessFlowNFCProvisionedData(response: FetchProvisionedDataResponse) {
        val commandGroups = getProvisionApduCommandGroups(response)
        if (commandGroups.isNotEmpty()) {
            executeScriptForNFCProvisionedData(commandGroups)
        } else {
            activity.showLoading(false, "")
            logger.debug("Failed Add MCM else null")
            deleteDialog(
                getString(R.string.failed_to_add_mcm), tokenRefNumber.toString()
            )
        }
    }

    /**
     * Executes every notify-provision APDU group over NFC (API list order), then posts combined results.
     *
     * @param commandGroups Non-empty APDU command groups from notify-provision.
     */
    private fun executeScriptForNFCProvisionedData(commandGroups: List<ApduCommands>) {
        if (!isScriptRunning.compareAndSet(false, true)) {
            logger.debug("NFC script already running — ignoring duplicate call")
            return
        }
        NfcScriptExecutionTracker.onNfcScriptStarted()
        showNfcSheet(parentFragmentManager, onCancelClick = {
            deleteCard(
                requireActivity() as MainActivity,
                DELETED_STATUS,
                digitizationReferenceNumberCancel.orEmpty()
            )
        })
        executeProvisionScriptAtIndexNfc(
            commandGroups = commandGroups,
            scriptIndex = 0,
            accumulatedResponses = mutableListOf()
        )
    }

    /**
     * Runs one notify-provision NFC script group, then continues with the next group on success.
     */
    private fun executeProvisionScriptAtIndexNfc(
        commandGroups: List<ApduCommands>,
        scriptIndex: Int,
        accumulatedResponses: MutableList<ApduResponsesItem>
    ) {
        val group = commandGroups.getOrNull(scriptIndex)
        if (group == null) {
            isScriptRunning.set(false)
            NfcScriptExecutionTracker.onNfcScriptFinished()
            StorageRepository.clearString(key = PreferenceKey.INSTALL_SCRIPT)
            requireActivity().runOnUiThread { hideNfcSheet() }
            activity.showLoading(false, "")
            deleteDialog(getString(R.string.failed_to_add_mcm), tokenRefNumber.toString())
            return
        }

        val nfcApduResponses = mutableListOf<ApduResponsesItem>()
        val transformed = transformJsonBackFromBase64(group)
        if (transformed.isEmpty()) {
            isScriptRunning.set(false)
            NfcScriptExecutionTracker.onNfcScriptFinished()
            StorageRepository.clearString(key = PreferenceKey.INSTALL_SCRIPT)
            requireActivity().runOnUiThread {
                hideNfcSheet()
                activity.showLoading(false, "")
                logger.debug(
                    "Notify provision NFC: empty payload for script " +
                        "${scriptIndex + 1}/${commandGroups.size}"
                )
                deleteDialog(
                    getString(R.string.failed_to_add_mcm),
                    tokenRefNumber.toString()
                )
            }
            return
        }

        StorageRepository.saveString(PreferenceKey.INSTALL_SCRIPT, transformed.contentToString())
        logger.debug(
            "Notify provision NFC: executing script ${scriptIndex + 1}/${commandGroups.size} " +
                "aid=${group.appletInstanceAID} lines=${group.apduLines?.size ?: 0}"
        )

        WearableSession.executeNfcOperation(
            requireActivity(),
            SCRIPT,
            transformed,
            null,
            null,
            object : ScriptExecutionCallback {
                override fun onSeidDetected(
                    seid: String?,
                    tagId: String?,
                    icTypeHex: String?,
                    oemIdHex: String?,
                    seGroupIdHex: String?,
                    wearableModelIdHex: String?
                ) {
                    handleNfcCplcCallback(seid, tagId, icTypeHex, oemIdHex, seGroupIdHex, wearableModelIdHex)
                    logger.debug("SE_ID: $seid")
                }

                override fun onApduProgress(request: String?, response: String?) {
                    logger.debug("APDU exchanged (reqLen=${request?.length ?: 0}, respLen=${response?.length ?: 0})")
                    if (!request.isNullOrBlank() && !response.isNullOrBlank()) {
                        nfcApduResponses.add(
                            ApduResponsesItem(
                                apduCommandId = (accumulatedResponses.size + nfcApduResponses.size + 1).toString(),
                                apduCommandResponse = response
                            )
                        )
                    }
                }

                override fun onSuccess(
                    responseItems: List<com.infineon.secora.wearable.apdu.ApduResponsesItem>?,
                    completed: Boolean
                ) {
                    if (!completed) {
                        logger.debug("Provision NFC progress callback received, waiting for completion")
                        return
                    }
                    val apduResponses =
                        responseItems.orEmpty().map { sdkItem ->
                            ApduResponsesItem(
                                apduCommandId = sdkItem.apduCommandId,
                                apduCommandResponse = sdkItem.apduCommandResponse
                            )
                        }.ifEmpty {
                            nfcApduResponses.toList()
                        }
                    accumulatedResponses.addAll(apduResponses)
                    logger.debug(
                        "Notify provision NFC script ${scriptIndex + 1}/${commandGroups.size} success; " +
                            "APDU responses this script=${apduResponses.size}, total=${accumulatedResponses.size}"
                    )

                    val nextIndex = scriptIndex + 1
                    if (nextIndex < commandGroups.size) {
                        executeProvisionScriptAtIndexNfc(
                            commandGroups = commandGroups,
                            scriptIndex = nextIndex,
                            accumulatedResponses = accumulatedResponses
                        )
                        return
                    }

                    isScriptRunning.set(false)
                    NfcScriptExecutionTracker.onNfcScriptFinished()
                    StorageRepository.clearString(key = PreferenceKey.INSTALL_SCRIPT)
                    requireActivity().runOnUiThread { hideNfcSheet() }
                    callNFCNotifyProvisionStatus(accumulatedResponses.toList())
                }

                override fun onError(error: String?) {
                    isScriptRunning.set(false)
                    NfcScriptExecutionTracker.onNfcScriptFinished()
                    StorageRepository.clearString(key = PreferenceKey.INSTALL_SCRIPT)
                    if (::activity.isInitialized && !activity.isFinishing) {
                        activity.runOnUiThread {
                            hideNfcSheet()
                            activity.showLoading(false, "")
                            logger.debug(
                                "Failed Add MCM NFC script ${scriptIndex + 1}/${commandGroups.size}: $error"
                            )
                            deleteDialog(
                                getString(R.string.failed_to_add_mcm),
                                tokenRefNumber.toString()
                            )
                        }
                    }
                }
            })
    }

    /**
     * Sends NFC notify-provision status with executed APDU responses to the wallet SDK.
     *
     * @param apduResponses APDU command IDs and status words from NFC script execution.
     */
    private fun callNFCNotifyProvisionStatus(apduResponses: List<ApduResponsesItem>) {
        CoroutineScope(Dispatchers.IO).launch {
            if (activity.isFinishing) return@launch

            val sdkResult = WalletRepository.notifyProvisionStatus(
                context = activity,
                wearableAppInstanceId = paymentId!!,
                digitizationReferenceNumber = tokenRefNumber!!,
                apduResponses = apduResponses
            )
            if (sdkResult.isSuccess) {
                sdkResult.response?.let { notifyProvisionStatusResponse ->
                    logger.debug("FetchProvisionedDataResponse Response apduCommands: ${notifyProvisionStatusResponse.apduCommands.toString()}")
                    logger.debug("notify Response ${notifyProvisionStatusResponse.statusMessage.toString()}")

                    activity.runOnUiThread {
                        activity.showLoading(false, "")
                        binding.loader.root.visibility = View.GONE
                        binding.tvConditions.visibility = View.GONE
                        binding.scrollView.visibility = View.GONE
                        binding.selectedDevice.root.visibility = View.GONE
                        binding.llNickName.root.visibility = View.VISIBLE
                        showAddCardTitle()
                    }
                }
            } else {
                activity.showLoading(false, "")
                handleSessionOrError(sdkResult.errorMessage)
            }
        }
    }

    /**
     * NFC: runs each entry in [UpdateCardStatusResponse.deleteScriptList] sequentially,
     * with one retry per script ([attemptIndex] 0 then 1).
     */
    private fun executeDeleteScriptWithRetryNfc(
        response: UpdateCardStatusResponse,
        activity: MainActivity,
        tokenRefNumber: String,
        scriptIndex: Int,
        attemptIndex: Int
    ) {
        val deleteList = response.deleteScriptList.orEmpty()
        if (deleteList.isEmpty()) {
            termsOnDeleteScriptListCompleteOnMainThread(activity, tokenRefNumber, response)
            return
        }

        if (scriptIndex >= deleteList.size) {
            termsOnDeleteScriptListCompleteOnMainThread(activity, tokenRefNumber, response)
            return
        }

        val jsonBytes = extractJsonBytes1(response, scriptIndex)
        StorageRepository.saveString(PreferenceKey.INSTALL_SCRIPT, jsonBytes.contentToString())

        if (jsonBytes == null || jsonBytes.isEmpty()) {
            activity.runOnUiThread {
                handleDeleteScriptFailure(response, activity, tokenRefNumber, scriptIndex, attemptIndex)
            }
            return
        }

        activity.showLoading(true, activity.getString(R.string.text_deleting_card))

        showNfcSheet(parentFragmentManager, onCancelClick = {
            navigateToPaymentFragment()
        })
        NfcScriptExecutionTracker.onNfcScriptStarted()
        WearableSession.executeNfcOperation(
            requireActivity(),
            DELETE_SCRIPT,
            jsonBytes,
            null,
            null,
            object : ScriptExecutionCallback {
                override fun onSeidDetected(
                    seid: String?,
                    tagId: String?,
                    icTypeHex: String?,
                    oemIdHex: String?,
                    seGroupIdHex: String?,
                    wearableModelIdHex: String?
                ) {
                    handleNfcCplcCallback(seid, tagId, icTypeHex, oemIdHex, seGroupIdHex, wearableModelIdHex)
                }

                override fun onApduProgress(request: String?, response: String?) {
                    logger.debug("APDU REQUEST=$request \n RESPONSE=$response")
                }

                override fun onSuccess(
                    responseItems: MutableList<com.infineon.secora.wearable.apdu.ApduResponsesItem>?,
                    completed: Boolean
                ) {
                    if (!completed) {
                        logger.debug("Delete NFC progress callback received, waiting for completion")
                        return
                    }
                    NfcScriptExecutionTracker.onNfcScriptFinished()
                    if (!isAdded) {
                        DigitizationDeleteFlowGate.clearTermsClientDelete()
                        return
                    }
                    activity.runOnUiThread {
                        hideNfcSheet()
                        Handler(Looper.getMainLooper()).post {
                            handleTermsNfcDeleteSuccessPostedWork(
                                activity,
                                response,
                                deleteList,
                                scriptIndex,
                                tokenRefNumber
                            )
                        }
                    }
                }

                override fun onError(error: String) {
                    NfcScriptExecutionTracker.onNfcScriptFinished()
                    activity.runOnUiThread {
                        handleTermsNfcDeleteOnError(
                            activity,
                            response,
                            deleteList,
                            scriptIndex,
                            attemptIndex,
                            tokenRefNumber,
                            error
                        )
                    }
                }
            },
            deleteTargetSeId = seId
        )
    }
}
